package org.tomasino.stutter.reader

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tomasino.stutter.hyphenation.Hyphenator
import org.tomasino.stutter.library.ChapterInfo
import org.tomasino.stutter.library.ReadingPosition
import org.tomasino.stutter.scheduler.Scheduler
import org.tomasino.stutter.scheduler.SchedulerState
import org.tomasino.stutter.settings.PlaybackOptions
import org.tomasino.stutter.tokenizer.Token
import org.tomasino.stutter.tokenizer.Tokenizer
import org.tomasino.stutter.tokenizer.buildTokensForText
import org.tomasino.stutter.tokenizer.tokenIndexForWord
import java.io.IOException

/** Something that can be read. Chapter text is supplied on demand so that books stay out of memory. */
class OpenDocument(
    val title: String?,
    val author: String?,
    val languageTag: String?,
    val chapters: List<ChapterInfo>,
    /** Set only when the document lives in the library. */
    val itemId: String? = null,
    /** Encoded image bytes. */
    val cover: ByteArray? = null,
    val readChapter: suspend (Int) -> String,
)

data class SessionOptions(
    val playback: PlaybackOptions,
    val maxWordLength: Int,
    val languageTag: String?,
    val autoContinueChapters: Boolean,
    /** Fill [SessionState.chapterTimings], which takes reading the whole document. */
    val countWords: Boolean = false,
)

data class SessionState(
    val document: OpenDocument? = null,
    val chapterIndex: Int = 0,
    val tokens: List<Token> = emptyList(),
    val tokenIndex: Int = 0,
    /** True while words are shown and also while the next chapter is about to start by itself. */
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    /** By chapter index. Grows in the background after a document is opened. */
    val chapterTimings: Map<Int, ChapterTiming> = emptyMap(),
) {
    val progress: Float
        get() = documentProgress(document?.chapters.orEmpty(), chapterIndex, tokenIndex, tokens.size)
}

/** Drives the scheduler through the chapters of one document. Must be used from a single thread. */
class ReadingSession(
    private val scope: CoroutineScope,
    private val scheduler: Scheduler,
    private val tokenizer: Tokenizer,
    private val hyphenator: Hyphenator,
    private val tokenizeDispatcher: CoroutineDispatcher,
    private val onPosition: (OpenDocument, ReadingPosition, Float) -> Unit,
    private val onReadError: () -> Unit,
) {
    private data class ChapterKey(
        val document: OpenDocument,
        val chapterIndex: Int,
        val maxWordLength: Int,
        val languageTag: String?,
    )

    private val mutableState = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = mutableState.asStateFlow()

    /** Language of the open document, as last configured. */
    val languageTag: String? get() = options?.languageTag

    private var options: SessionOptions? = null
    private var loadJob: Job? = null
    private var advanceJob: Job? = null
    private var saveJob: Job? = null
    private var prefetched: Pair<ChapterKey, Deferred<List<Token>?>>? = null

    private var countJob: Job? = null

    /** What the counts belong to, for any chapter index. */
    private var countedKey: ChapterKey? = null

    /** Where a load in progress will end up. */
    private var loadingPosition = ReadingPosition()

    /** Playback should start as soon as the pending load or chapter hold ends. */
    private var pendingPlay = false

    init {
        scope.launch {
            scheduler.events.collect { event ->
                // Events of the previous chapter may still be buffered when a new one is loaded.
                mutableState.update {
                    if (it.tokens.getOrNull(event.index) === event.token) it.copy(tokenIndex = event.index) else it
                }
            }
        }
        scope.launch {
            scheduler.state.collectLatest { schedulerState ->
                if (schedulerState == SchedulerState.Playing) {
                    pendingPlay = false
                    publishPlaying()
                    while (true) {
                        delay(SAVE_INTERVAL_MS)
                        save()
                    }
                }
                publishPlaying()
                save()
                if (schedulerState == SchedulerState.Finished) advanceAfterHold()
            }
        }
    }

    fun open(document: OpenDocument, position: ReadingPosition, options: SessionOptions) {
        save()
        this.options = options
        prefetched?.second?.cancel()
        prefetched = null
        stopCounting()
        mutableState.value = SessionState(document = document)
        load(position, play = false)
    }

    fun configure(newOptions: SessionOptions) {
        val old = options
        options = newOptions
        if (old == null || state.value.document == null) return
        if (old.playback != newOptions.playback) scheduler.updateOptions(newOptions.playback)
        if (old.maxWordLength != newOptions.maxWordLength || old.languageTag != newOptions.languageTag) {
            load(currentPosition(), play = false)
        } else if (!state.value.isLoading) {
            updateWordCounts()
        }
    }

    fun togglePlay() {
        val current = state.value
        when {
            pendingPlay -> {
                pendingPlay = false
                if (advanceJob?.isActive == true) {
                    load(ReadingPosition(current.chapterIndex + 1), play = false)
                }
                publishPlaying()
            }
            current.isLoading -> {
                pendingPlay = true
                publishPlaying()
            }
            scheduler.state.value == SchedulerState.Playing -> scheduler.pause()
            scheduler.state.value == SchedulerState.Paused -> scheduler.resume()
            scheduler.state.value == SchedulerState.Finished && hasNextChapter() ->
                load(ReadingPosition(current.chapterIndex + 1), play = true)
            else -> scheduler.play()
        }
    }

    fun restartChapter() = navigate { scheduler.restart() }

    fun nextChapter() = moveChapter(1)

    fun previousChapter() = moveChapter(-1)

    /** Keeps playing when it was playing. */
    private fun moveChapter(delta: Int) {
        val target = currentPosition().chapterIndex + delta
        if (target !in state.value.document?.chapters.orEmpty().indices) return
        load(ReadingPosition(target), play = state.value.isPlaying)
    }

    fun skipForward() = navigate { scheduler.skipForward() }

    fun skipBack() = navigate { scheduler.skipBack() }

    fun seekToToken(index: Int) = navigate {
        scheduler.seekTo(index)
        // The scheduler's event arrives later, and a save must not miss this position until then.
        mutableState.update { it.copy(tokenIndex = index.coerceIn(0, it.tokens.lastIndex.coerceAtLeast(0))) }
    }

    /** Goes to a chapter or bookmark and waits there. */
    fun jumpTo(position: ReadingPosition) {
        val current = state.value
        if (current.document == null) return
        if (current.isLoading || position.chapterIndex != current.chapterIndex) {
            load(position, play = false)
        } else {
            scheduler.pause()
            seekToToken(tokenIndexForWord(current.tokens, position.wordIndex))
        }
    }

    fun pause() {
        if (pendingPlay) togglePlay()
        scheduler.pause()
    }

    fun currentPosition(): ReadingPosition {
        val current = state.value
        if (current.isLoading) return loadingPosition
        return ReadingPosition(
            chapterIndex = current.chapterIndex,
            wordIndex = current.tokens.getOrNull(current.tokenIndex)?.wordIndex ?: 0,
        )
    }

    fun save() {
        saveJob?.cancel()
        val current = state.value
        val document = current.document ?: return
        if (current.isLoading || current.tokens.isEmpty()) return
        onPosition(document, currentPosition(), current.progress)
    }

    private fun navigate(action: () -> Unit) {
        if (state.value.isLoading) return
        advanceJob?.cancel()
        pendingPlay = false
        action()
        publishPlaying()
        // The slider produces many seeks in a row.
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SEEK_SAVE_DELAY_MS)
            save()
        }
    }

    private fun load(position: ReadingPosition, play: Boolean) {
        val document = state.value.document ?: return
        val sessionOptions = options ?: return
        loadJob?.cancel()
        advanceJob?.cancel()
        saveJob?.cancel()
        scheduler.pause()
        val chapterIndex = position.chapterIndex.coerceIn(0, document.chapters.lastIndex.coerceAtLeast(0))
        loadingPosition = position.copy(chapterIndex = chapterIndex)
        pendingPlay = play
        mutableState.update { it.copy(isLoading = true) }
        publishPlaying()

        loadJob = scope.launch {
            val key = document.key(chapterIndex, sessionOptions)
            val tokens = tokensFor(key)
            if (tokens == null) onReadError()
            val loaded = tokens.orEmpty()
            val tokenIndex = tokenIndexForWord(loaded, position.wordIndex)

            mutableState.update {
                it.copy(
                    chapterIndex = chapterIndex,
                    tokens = loaded,
                    tokenIndex = tokenIndex,
                    isLoading = false,
                )
            }
            val playback = (options ?: sessionOptions).playback
            if (tokenIndex > 0) {
                scheduler.load(loaded, playback)
                scheduler.seekTo(tokenIndex)
            } else {
                loadTokensIntoScheduler(scheduler, loaded, playback)
            }
            if (loaded.isEmpty()) pendingPlay = false
            if (pendingPlay) scheduler.play()
            publishPlaying()
            save()
            if (chapterIndex < document.chapters.lastIndex) {
                prefetch(document.key(chapterIndex + 1, sessionOptions))
            }
            updateWordCounts()
        }
    }

    /**
     * The scheduler finishes the moment the last word appears, so that word needs time on screen
     * before the next chapter replaces it.
     */
    private fun advanceAfterHold() {
        if (state.value.isLoading || !hasNextChapter()) return
        pendingPlay = options?.autoContinueChapters == true
        publishPlaying()
        advanceJob = scope.launch {
            delay(CHAPTER_HOLD_MS)
            advanceJob = null
            load(ReadingPosition(state.value.chapterIndex + 1), play = pendingPlay)
        }
    }

    private fun hasNextChapter(): Boolean {
        val current = state.value
        return current.chapterIndex < current.document?.chapters.orEmpty().lastIndex
    }

    private fun publishPlaying() {
        val isPlaying = pendingPlay || scheduler.state.value == SchedulerState.Playing
        mutableState.update { it.copy(isPlaying = isPlaying) }
    }

    private fun OpenDocument.key(chapterIndex: Int, options: SessionOptions) =
        ChapterKey(this, chapterIndex, options.maxWordLength, options.languageTag)

    private fun prefetch(key: ChapterKey) {
        if (prefetched?.first == key) return
        prefetched?.second?.cancel()
        prefetched = key to tokenizeAsync(key)
    }

    private suspend fun tokensFor(key: ChapterKey): List<Token>? {
        val ready = prefetched?.takeIf { it.first == key }?.second
        return (ready ?: tokenizeAsync(key)).await()
    }

    private fun tokenizeAsync(key: ChapterKey): Deferred<List<Token>?> =
        scope.async(tokenizeDispatcher) { tokenize(key) }

    /** Null when the chapter cannot be read. */
    private suspend fun tokenize(key: ChapterKey): List<Token>? {
        return try {
            buildTokensForText(
                text = key.document.readChapter(key.chapterIndex),
                languageTag = key.languageTag,
                maxWordLength = key.maxWordLength,
                tokenizer = tokenizer,
                hyphenator = hyphenator,
            )
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Counts the words of every chapter in the background, one chapter at a time so that loads can
     * get in between. Later chapters come first, because only they are needed until going back.
     */
    private fun updateWordCounts() {
        val document = state.value.document ?: return
        val current = options ?: return
        val isNeeded = current.countWords && document.chapters.size > 1
        val key = if (isNeeded) document.key(0, current) else null
        if (key == countedKey) return
        stopCounting()
        if (key == null) return
        countedKey = key
        val chapterIndex = state.value.chapterIndex
        countJob = scope.launch {
            for (index in (chapterIndex + 1..document.chapters.lastIndex) + (0..chapterIndex)) {
                val timing = withContext(tokenizeDispatcher) {
                    ChapterTiming(tokenize(key.copy(chapterIndex = index)).orEmpty())
                }
                mutableState.update { it.copy(chapterTimings = it.chapterTimings + (index to timing)) }
            }
        }
    }

    private fun stopCounting() {
        countJob?.cancel()
        countedKey = null
        mutableState.update { it.copy(chapterTimings = emptyMap()) }
    }

    companion object {
        const val CHAPTER_HOLD_MS = 1_000L
        const val SAVE_INTERVAL_MS = 10_000L
        const val SEEK_SAVE_DELAY_MS = 500L
    }
}

/** Fraction of the whole document that lies before the current word, weighted by chapter length. */
internal fun documentProgress(
    chapters: List<ChapterInfo>,
    chapterIndex: Int,
    tokenIndex: Int,
    tokenCount: Int,
): Float {
    val total = chapters.sumOf { it.length.toLong() }
    if (total <= 0L || chapterIndex !in chapters.indices) return 0f
    val before = chapters.take(chapterIndex).sumOf { it.length.toLong() }
    val withinChapter = if (tokenCount <= 1) 0.0 else tokenIndex.toDouble() / (tokenCount - 1)
    return ((before + chapters[chapterIndex].length * withinChapter) / total).toFloat().coerceIn(0f, 1f)
}

internal fun loadTokensIntoScheduler(
    scheduler: Scheduler,
    tokens: List<Token>,
    options: PlaybackOptions,
) {
    scheduler.load(tokens, options)
    scheduler.restart()
}
