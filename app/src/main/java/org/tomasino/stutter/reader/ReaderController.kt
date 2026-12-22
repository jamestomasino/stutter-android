package org.tomasino.stutter.reader

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tomasino.stutter.epub.EpubError
import org.tomasino.stutter.epub.EpubParser
import org.tomasino.stutter.epub.EpubResult
import org.tomasino.stutter.extractor.ExtractResult
import org.tomasino.stutter.extractor.Extractor
import org.tomasino.stutter.fetcher.FetchResult
import org.tomasino.stutter.fetcher.Fetcher
import org.tomasino.stutter.fetcher.FileDownloader
import org.tomasino.stutter.language.LanguageResolver
import org.tomasino.stutter.library.Bookmark
import org.tomasino.stutter.library.ChapterContent
import org.tomasino.stutter.library.ChapterInfo
import org.tomasino.stutter.library.DocumentContent
import org.tomasino.stutter.library.ItemKind
import org.tomasino.stutter.library.LibraryItem
import org.tomasino.stutter.library.LibraryRepository
import org.tomasino.stutter.library.ReadingPosition
import org.tomasino.stutter.library.GUTENBERG
import org.tomasino.stutter.library.contentHash
import org.tomasino.stutter.samples.Article
import org.tomasino.stutter.samples.ArticleFeeds
import org.tomasino.stutter.samples.ArticleSource
import org.tomasino.stutter.samples.FeedRepository
import org.tomasino.stutter.samples.GutenbergBook
import org.tomasino.stutter.settings.StutterOptions
import org.tomasino.stutter.tokenizer.Token
import java.io.File
import java.io.IOException
import java.util.UUID

enum class ReaderMessage {
    NotAnEpub, DrmProtected, NoReadableText, TooLarge, CannotOpenFile, DownloadFailed, StorageFailed, ArticleSaveFailed,
}

/** The dialog for adding a feed. [notFound] reports the last address that was tried. */
data class FeedDialog(val isChecking: Boolean = false, val notFound: Boolean = false)

sealed interface ArticlesState {
    data object Loading : ArticlesState
    data object Failed : ArticlesState
    data class Loaded(val articles: List<Article>) : ArticlesState
}

/** [fraction] is null while the size is unknown. */
data class DownloadState(val bookId: Int, val fraction: Float?)

data class ReaderUiState(
    val incognito: Boolean = true,
    /** The open document is temporary. It is lost unless the user keeps it. */
    val hasUnsaved: Boolean = false,
    /** Shows the screen for choosing the mode and what to read. */
    val isBrowseOpen: Boolean = false,
    val isImporting: Boolean = false,
    val download: DownloadState? = null,
    /** By source id. Sources that are missing have not been contacted. */
    val articles: Map<String, ArticlesState> = emptyMap(),
    /** Source ids of articles being saved for later. */
    val savingArticles: Set<String> = emptySet(),
    val feedDialog: FeedDialog? = null,
    val message: ReaderMessage? = null,
) {
    val canSave: Boolean get() = hasUnsaved && !incognito
}

/** What an intent asks the reader to open. */
sealed interface OpenRequest {
    data class Text(val text: String) : OpenRequest

    /** [copyTo] throws [IOException] when the source is unreadable. */
    class Epub(val copyTo: (File) -> Unit) : OpenRequest
}

/**
 * Decides what is open and what may be stored. Every write to the library goes through [write], so
 * that incognito mode has a single point of enforcement. Must be used from a single thread.
 *
 * @param writeScope outlives the screen so that the last position is stored when it closes.
 */
class ReaderController(
    private val scope: CoroutineScope,
    private val writeScope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val library: LibraryRepository,
    private val fetcher: Fetcher,
    private val extractor: Extractor,
    private val downloader: FileDownloader,
    private val articleFeeds: ArticleFeeds,
    private val feeds: FeedRepository,
    private val languageResolver: LanguageResolver,
    private val deviceLanguageTag: () -> String,
    private val epubParser: EpubParser,
    private val scaleCover: (ByteArray) -> ByteArray?,
    private val tempDir: File,
    private val sampleText: String,
    private val loadingText: String,
    createSession: (
        onPosition: (OpenDocument, ReadingPosition, Float) -> Unit,
        onReadError: () -> Unit,
    ) -> ReadingSession,
) {
    private enum class Current { Nothing, Sample, Status, Temporary, Item }

    /** What the user chose for [content] when leaving incognito mode. */
    private class LeaveAnswer(val content: DocumentContent, val keep: Boolean)

    private val mutableState = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = mutableState.asStateFlow()

    val session: ReadingSession = createSession(::storePosition) { show(ReaderMessage.StorageFailed) }

    private var options = StutterOptions.DEFAULT
    private var current = Current.Nothing
    private var temporary: DocumentContent? = null
    private var leaveAnswer: LeaveAnswer? = null
    private var openJob: Job? = null
    private var feedJob: Job? = null
    /** Network work that belongs to the current mode, cancelled when it changes. */
    private val articleJobs = mutableListOf<Job>()

    /** Must be called once, with settings that were really read from storage. */
    suspend fun start(options: StutterOptions, request: OpenRequest?) {
        this.options = options
        mutableState.update { it.copy(incognito = options.reading.incognito) }
        withContext(ioDispatcher) { tempDir.deleteRecursively() }
        if (!options.reading.incognito) {
            library.refresh()
            feeds.refresh()
        }
        if (request != null) open(request) else openLastItemOrSample()
    }

    fun applyOptions(newOptions: StutterOptions) {
        options = newOptions
        if (newOptions.reading.incognito != state.value.incognito) switchIncognito(newOptions.reading.incognito)
        session.state.value.document?.let { session.configure(sessionOptions(it.languageTag)) }
    }

    fun open(request: OpenRequest) {
        when (request) {
            is OpenRequest.Text -> openTextOrUrl(request.text)
            is OpenRequest.Epub -> importEpub(sourceId = null, copyTo = request.copyTo)
        }
    }

    fun openTextOrUrl(input: String) {
        if (isUrl(input)) openUrl(input.trim()) else openText(input)
    }

    /** Opens the saved copy when there is one, then the text from the feed, then the web page. */
    fun openArticle(article: Article, source: ArticleSource) {
        savedItem(article.sourceId)?.let {
            openItem(it.id)
            return
        }
        if (article.text.isNotBlank() || article.url == null) {
            openJob?.cancel()
            openTemporary(article.toContent(source))
        } else {
            openUrl(article.url, origin = source.title)
        }
    }

    /** Stores [article] in the library without opening it, so that it can be read offline later. */
    fun saveArticle(article: Article, source: ArticleSource) = saveArticles(listOf(article), source)

    /**
     * Stores every article of [articles] that is not saved yet, one after another, so that a long
     * list does not open many connections at once. Reports one message for all failures.
     */
    fun saveArticles(articles: List<Article>, source: ArticleSource) {
        if (state.value.incognito) return
        val pending = articles.distinctBy { it.sourceId }
            .filter { it.sourceId !in state.value.savingArticles && savedItem(it.sourceId) == null }
        if (pending.isEmpty()) return
        mutableState.update { state -> state.copy(savingArticles = state.savingArticles + pending.map { it.sourceId }) }
        articleJobs += scope.launch {
            var message: ReaderMessage? = null
            try {
                for (article in pending) {
                    try {
                        val content = if (article.text.isNotBlank() || article.url == null) {
                            article.toContent(source)
                        } else {
                            fetchArticle(article.url, origin = source.title)
                        }
                        when {
                            content == null -> message = message ?: ReaderMessage.ArticleSaveFailed
                            // Incognito may have been switched on while the page was loading.
                            state.value.incognito -> return@launch
                            else -> library.add(content)
                        }
                    } catch (_: IOException) {
                        message = ReaderMessage.StorageFailed
                    } finally {
                        mutableState.update { it.copy(savingArticles = it.savingArticles - article.sourceId) }
                    }
                }
            } finally {
                mutableState.update { state -> state.copy(savingArticles = state.savingArticles - pending.map { it.sourceId }.toSet()) }
                message?.let(::show)
            }
        }
    }

    private fun savedItem(sourceId: String): LibraryItem? =
        if (state.value.incognito) null else library.items.value.firstOrNull { it.sourceId == sourceId }

    private fun Article.toContent(source: ArticleSource) = (title + "\n\n" + text).let { body ->
        DocumentContent(
            id = contentHash(body),
            title = title,
            author = null,
            languageTag = null,
            kind = ItemKind.Article,
            chapters = listOf(ChapterContent(null, body)),
            sourceId = sourceId,
            origin = source.title,
        )
    }

    private fun openText(text: String, title: String? = null) {
        openJob?.cancel()
        openTemporary(
            DocumentContent(
                id = contentHash(text),
                title = title ?: text.trim().lineSequence().first().take(MAX_TITLE_LENGTH).ifBlank { null },
                author = null,
                languageTag = null,
                kind = ItemKind.Text,
                chapters = listOf(ChapterContent(null, text)),
            ),
        )
    }

    private fun openUrl(url: String, origin: String? = null) {
        openJob?.cancel()
        mutableState.update { it.copy(isBrowseOpen = false) }
        openPlainText(loadingText, Current.Status)
        openJob = scope.launch {
            when (val result = extract(url)) {
                is ExtractResult.Error -> openPlainText(result.message, Current.Status)
                is ExtractResult.Success -> openTemporary(result.toContent(url, origin))
            }
        }
    }

    private suspend fun extract(url: String): ExtractResult = withContext(ioDispatcher) {
        when (val fetched = fetcher.fetch(url)) {
            is FetchResult.Error -> ExtractResult.Error(fetched.message)
            is FetchResult.Success -> extractor.extract(fetched.html)
        }
    }

    private suspend fun fetchArticle(url: String, origin: String?): DocumentContent? =
        (extract(url) as? ExtractResult.Success)?.toContent(url, origin)

    /** The source id matches [Article.sourceId], so that a page saved once is found again. */
    private fun ExtractResult.Success.toContent(url: String, origin: String?) = DocumentContent(
        id = contentHash(content.text),
        title = content.title ?: url,
        author = null,
        languageTag = content.languageTag,
        kind = ItemKind.Article,
        chapters = listOf(ChapterContent(null, content.text)),
        sourceId = "article:$url",
        origin = origin,
    )

    fun openGutenbergBook(book: GutenbergBook) {
        savedItem(book.sourceId)?.let {
            openItem(it.id)
            return
        }
        openJob?.cancel()
        mutableState.update { it.copy(download = DownloadState(book.id, null)) }
        openJob = scope.launch {
            try {
                withTempFile { file ->
                    downloader.download(book.downloadUrl, file) { fraction ->
                        mutableState.update { state ->
                            if (state.download?.bookId == book.id) {
                                state.copy(download = DownloadState(book.id, fraction))
                            } else {
                                state
                            }
                        }
                    }
                    openEpubFile(file, book.sourceId, GUTENBERG)
                }
            } catch (_: IOException) {
                show(ReaderMessage.DownloadFailed)
            } finally {
                mutableState.update { if (it.download?.bookId == book.id) it.copy(download = null) else it }
            }
        }
    }

    fun cancelDownload() {
        if (state.value.download == null) return
        openJob?.cancel()
        mutableState.update { it.copy(download = null) }
    }

    private fun importEpub(sourceId: String?, copyTo: (File) -> Unit) {
        openJob?.cancel()
        openJob = scope.launch {
            mutableState.update { it.copy(isImporting = true) }
            try {
                withTempFile { file ->
                    withContext(ioDispatcher) { copyTo(file) }
                    openEpubFile(file, sourceId)
                }
            } catch (_: IOException) {
                show(ReaderMessage.CannotOpenFile)
            } finally {
                mutableState.update { it.copy(isImporting = false) }
                // Launched from a file manager with an unreadable file: still show something.
                if (current == Current.Nothing) openLastItemOrSample()
            }
        }
    }

    private suspend fun openEpubFile(file: File, sourceId: String?, origin: String? = null) {
        val result = withContext(ioDispatcher) {
            when (val parsed = epubParser.parse(file)) {
                is EpubResult.Error -> parsed to null
                is EpubResult.Success -> parsed to DocumentContent(
                    id = contentHash(file),
                    title = parsed.book.title,
                    author = parsed.book.author,
                    languageTag = parsed.book.languageTag,
                    kind = ItemKind.Epub,
                    chapters = parsed.book.chapters.map { ChapterContent(it.title, it.text) },
                    cover = parsed.book.cover?.let(scaleCover),
                    sourceId = sourceId,
                    origin = origin,
                )
            }
        }
        val content = result.second
        if (content == null) {
            show((result.first as EpubResult.Error).reason.toMessage())
        } else if (state.value.incognito) {
            openTemporary(content)
        } else {
            addAndOpen(content, ReadingPosition())
        }
    }

    fun showBrowse() {
        session.pause()
        mutableState.update { it.copy(isBrowseOpen = true) }
    }

    /** Also cancels a download, which would otherwise replace the document being read. */
    fun hideBrowse() {
        cancelDownload()
        mutableState.update { it.copy(isBrowseOpen = false) }
    }

    fun openItem(id: String) {
        val item = library.items.value.firstOrNull { it.id == id } ?: return
        if (state.value.incognito) return
        openJob?.cancel()
        openJob = scope.launch { open(item) }
    }

    fun deleteItem(id: String) {
        if (session.state.value.document?.itemId == id) openSample()
        write { library.delete(id) }
    }

    /** Keeps the temporary document that is open, at its current position. */
    fun saveToLibrary() {
        val content = temporary ?: return
        if (state.value.incognito) return
        openJob?.cancel()
        openJob = scope.launch { addAndOpen(content, session.currentPosition()) }
    }

    fun addBookmark(): Boolean {
        val reading = session.state.value
        val itemId = reading.document?.itemId ?: return false
        if (reading.isLoading || reading.tokens.isEmpty()) return false
        val bookmark = Bookmark(
            id = UUID.randomUUID().toString(),
            position = session.currentPosition(),
            progress = reading.progress,
            snippet = snippet(reading.tokens, reading.tokenIndex),
            createdAt = System.currentTimeMillis(),
        )
        write { library.addBookmark(itemId, bookmark) }
        return true
    }

    fun removeBookmark(bookmarkId: String) {
        val itemId = session.state.value.document?.itemId ?: return
        write { library.removeBookmark(itemId, bookmarkId) }
    }

    fun loadArticles(source: ArticleSource) {
        if (source.isUserFeed && state.value.incognito) return
        if (state.value.articles[source.id] is ArticlesState.Loading) return
        setArticles(source.id, ArticlesState.Loading)
        articleJobs += scope.launch {
            val articles = withContext(ioDispatcher) { articleFeeds.topArticles(source) }
            setArticles(source.id, articles?.let(ArticlesState::Loaded) ?: ArticlesState.Failed)
        }
    }

    private fun setArticles(sourceId: String, articles: ArticlesState) =
        mutableState.update { it.copy(articles = it.articles + (sourceId to articles)) }

    fun showFeedDialog() {
        if (!state.value.incognito) mutableState.update { it.copy(feedDialog = FeedDialog()) }
    }

    fun hideFeedDialog() {
        feedJob?.cancel()
        mutableState.update { it.copy(feedDialog = null) }
    }

    /** Looks for a feed at [address]. Closes the dialog once the feed is stored. */
    fun addFeed(address: String) {
        if (state.value.incognito || state.value.feedDialog?.isChecking != false) return
        mutableState.update { it.copy(feedDialog = FeedDialog(isChecking = true)) }
        feedJob = scope.launch {
            val found = withContext(ioDispatcher) { articleFeeds.discover(address) }
            if (found == null) {
                mutableState.update { it.copy(feedDialog = FeedDialog(notFound = true)) }
                return@launch
            }
            if (state.value.incognito) return@launch
            try {
                feeds.add(found.source)
                setArticles(found.source.id, ArticlesState.Loaded(found.articles))
                mutableState.update { it.copy(feedDialog = null) }
            } catch (_: IOException) {
                mutableState.update { it.copy(feedDialog = FeedDialog()) }
                show(ReaderMessage.StorageFailed)
            }
        }
    }

    fun removeFeed(source: ArticleSource) {
        if (!source.isUserFeed) return
        mutableState.update { it.copy(articles = it.articles - source.id) }
        write {
            try {
                feeds.remove(source.id)
            } catch (_: IOException) {
                show(ReaderMessage.StorageFailed)
            }
        }
    }

    fun dismissMessage() = mutableState.update { it.copy(message = null) }

    fun onBackground() {
        session.pause()
        session.save()
    }

    /**
     * Records what happens to the open temporary document once incognito mode ends. Must be called
     * before the setting is written. Without an answer the document stays open and unsaved.
     */
    fun leaveIncognito(keep: Boolean) {
        leaveAnswer = temporary?.let { LeaveAnswer(it, keep) }
    }

    /** Leaves the browse screen as it is, because that is where the mode is chosen. */
    private fun switchIncognito(incognito: Boolean) {
        val unsaved = temporary
        val answer = leaveAnswer?.takeIf { it.content === unsaved }
        leaveAnswer = null
        openJob?.cancel()
        articleJobs.forEach { it.cancel() }
        articleJobs.clear()
        feedJob?.cancel()
        // Store the position before the gate closes.
        if (incognito) session.save()
        mutableState.update {
            it.copy(
                incognito = incognito,
                download = null,
                articles = emptyMap(),
                savingArticles = emptySet(),
                feedDialog = null,
            )
        }
        if (incognito) {
            if (current == Current.Item || current == Current.Status) openSample()
        } else {
            openJob = scope.launch {
                library.refresh()
                feeds.refresh()
                if (unsaved != null && answer?.keep == true) {
                    addAndOpen(unsaved, session.currentPosition(), closeBrowse = false)
                } else if (unsaved == null || answer != null) {
                    openLastItemOrSample(closeBrowse = false)
                }
            }
        }
    }

    private suspend fun addAndOpen(content: DocumentContent, position: ReadingPosition, closeBrowse: Boolean = true) {
        val item = try {
            library.add(content)
        } catch (_: IOException) {
            show(ReaderMessage.StorageFailed)
            if (temporary !== content) openTemporary(content)
            return
        }
        // Incognito may have been switched on while the book was being stored.
        if (state.value.incognito) return
        val isNew = item.lastOpenedAt == 0L
        open(if (isNew) item.copy(position = position) else item, closeBrowse)
    }

    private suspend fun open(item: LibraryItem, closeBrowse: Boolean = true) {
        val cover = item.coverFile?.let { file ->
            withContext(ioDispatcher) {
                try {
                    file.readBytes()
                } catch (_: IOException) {
                    null
                }
            }
        }
        current = Current.Item
        setTemporary(null)
        session.open(
            document = OpenDocument(
                title = item.title,
                author = item.author,
                languageTag = item.languageTag,
                chapters = item.chapters,
                itemId = item.id,
                cover = cover,
                readChapter = { library.readChapter(item.id, it) },
            ),
            position = item.position,
            options = sessionOptions(item.languageTag),
        )
        if (closeBrowse) mutableState.update { it.copy(isBrowseOpen = false) }
        write { library.markOpened(item.id) }
    }

    private suspend fun openLastItemOrSample(closeBrowse: Boolean = true) {
        val last = library.items.value.firstOrNull()?.takeIf { !state.value.incognito && it.lastOpenedAt > 0L }
        if (last != null) open(last, closeBrowse) else openSample()
    }

    private fun openSample() = openPlainText(sampleText, Current.Sample)

    private fun openPlainText(text: String, kind: Current) {
        current = kind
        setTemporary(null)
        val content = DocumentContent(
            id = "",
            title = null,
            author = null,
            languageTag = null,
            kind = ItemKind.Text,
            chapters = listOf(ChapterContent(null, text)),
        )
        session.open(content.toDocument(), ReadingPosition(), sessionOptions(null))
    }

    private fun openTemporary(content: DocumentContent) {
        current = Current.Temporary
        setTemporary(content.takeIf { it.chapters.any { chapter -> chapter.text.isNotBlank() } })
        mutableState.update { it.copy(isBrowseOpen = false) }
        session.open(content.toDocument(), ReadingPosition(), sessionOptions(content.languageTag))
    }

    private fun setTemporary(content: DocumentContent?) {
        temporary = content
        mutableState.update { it.copy(hasUnsaved = content != null) }
    }

    private fun DocumentContent.toDocument() = OpenDocument(
        title = title.takeIf { kind != ItemKind.Text },
        author = author,
        languageTag = languageTag,
        chapters = chapters.map { ChapterInfo(it.title, it.text.length) },
        cover = cover,
        readChapter = { chapters[it].text },
    )

    private fun sessionOptions(documentLanguageTag: String?) = SessionOptions(
        playback = options.playback,
        maxWordLength = options.textHandling.maxWordLength,
        languageTag = resolveLanguage(options, documentLanguageTag),
        autoContinueChapters = options.reading.autoContinueChapters,
        countWords = options.reading.showTimeLeft,
    )

    private fun resolveLanguage(options: StutterOptions, documentLanguageTag: String?): String? {
        return languageResolver.resolve(
            htmlLanguageTag = documentLanguageTag.takeIf { options.language.autoDetectFromHtml },
            userDefault = options.language.defaultLanguageTag,
            deviceLocaleTag = deviceLanguageTag(),
        )
    }

    private fun storePosition(document: OpenDocument, position: ReadingPosition, progress: Float) {
        val itemId = document.itemId ?: return
        write { library.updatePosition(itemId, position, progress) }
    }

    private fun write(action: suspend () -> Unit) {
        if (state.value.incognito) return
        writeScope.launch { action() }
    }

    private fun show(message: ReaderMessage) = mutableState.update { it.copy(message = message) }

    /** Zip archives can only be read from a file, so this is the one thing incognito mode writes. */
    private suspend fun withTempFile(block: suspend (File) -> Unit) {
        tempDir.mkdirs()
        val file = File(tempDir, UUID.randomUUID().toString())
        try {
            block(file)
        } finally {
            file.delete()
        }
    }

    private fun EpubError.toMessage() = when (this) {
        EpubError.NotAnEpub -> ReaderMessage.NotAnEpub
        EpubError.DrmProtected -> ReaderMessage.DrmProtected
        EpubError.NoReadableText -> ReaderMessage.NoReadableText
        EpubError.TooLarge -> ReaderMessage.TooLarge
    }

    private companion object {
        const val MAX_TITLE_LENGTH = 80
    }
}

internal fun isUrl(value: String): Boolean {
    val trimmed = value.trim()
    return trimmed.startsWith("http://") || trimmed.startsWith("https://")
}

/** A few words starting at [index], with hyphenated words put back together. */
internal fun snippet(tokens: List<Token>, index: Int, wordCount: Int = 12): String {
    if (index !in tokens.indices) return ""
    val firstWord = tokens[index].wordIndex
    return tokens.asSequence()
        .drop(tokenStart(tokens, index))
        .takeWhile { it.wordIndex < firstWord + wordCount }
        .groupBy { it.wordIndex }
        .values
        .joinToString(" ") { parts -> parts.joinToString("") { it.text } }
}

private fun tokenStart(tokens: List<Token>, index: Int): Int {
    var start = index
    while (start > 0 && tokens[start - 1].wordIndex == tokens[index].wordIndex) start--
    return start
}
