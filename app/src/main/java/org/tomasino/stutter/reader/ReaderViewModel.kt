package org.tomasino.stutter.reader

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.tomasino.stutter.R
import org.tomasino.stutter.epub.EpubLimits
import org.tomasino.stutter.epub.EpubParser
import org.tomasino.stutter.extractor.BasicExtractor
import org.tomasino.stutter.fetcher.OkHttpFetcher
import org.tomasino.stutter.fetcher.OkHttpFileDownloader
import org.tomasino.stutter.hyphenation.PatternHyphenator
import org.tomasino.stutter.language.BasicLanguageResolver
import org.tomasino.stutter.library.FileLibraryRepository
import org.tomasino.stutter.library.LibraryRepository
import org.tomasino.stutter.library.ReadingPosition
import org.tomasino.stutter.library.scaleCover
import org.tomasino.stutter.samples.ArticleFeeds
import org.tomasino.stutter.samples.FeedRepository
import org.tomasino.stutter.samples.FileFeedRepository
import org.tomasino.stutter.samples.GutenbergBook
import org.tomasino.stutter.samples.parseGutenbergBooks
import org.tomasino.stutter.scheduler.SchedulerImpl
import org.tomasino.stutter.settings.SettingsRepository
import org.tomasino.stutter.settings.settingsDataStore
import org.tomasino.stutter.tokenizer.IcuTokenizer
import java.io.File
import java.io.IOException
import java.util.Locale

/** Wires [ReaderController] to Android and keeps it alive across configuration changes. */
class ReaderViewModel(application: Application) : AndroidViewModel(application) {
    val settings = SettingsRepository(application.settingsDataStore, viewModelScope)

    val library: LibraryRepository = FileLibraryRepository(File(application.filesDir, LIBRARY_DIR))

    /** Inside the library directory, so that it is left out of cloud backups too. */
    val feeds: FeedRepository = FileFeedRepository(File(application.filesDir, "$LIBRARY_DIR/feeds.json"))

    val gutenbergBooks: Map<String, List<GutenbergBook>> by lazy {
        parseGutenbergBooks(
            application.resources.openRawResource(R.raw.gutenberg_top).bufferedReader().use { it.readText() },
        )
    }

    private val fetcher = OkHttpFetcher()

    val controller = ReaderController(
        scope = viewModelScope,
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        ioDispatcher = Dispatchers.IO,
        library = library,
        fetcher = fetcher,
        extractor = BasicExtractor(),
        downloader = OkHttpFileDownloader(),
        articleFeeds = ArticleFeeds(fetcher),
        feeds = feeds,
        languageResolver = BasicLanguageResolver(),
        deviceLanguageTag = { Locale.getDefault().toLanguageTag() },
        epubParser = EpubParser(),
        scaleCover = ::scaleCover,
        tempDir = File(application.cacheDir, "import"),
        sampleText = application.getString(R.string.sample_text),
        loadingText = application.getString(R.string.status_loading),
        createSession = ::createSession,
    )

    private var isStarted = false
    private var requestBeforeStart: OpenRequest? = null

    init {
        viewModelScope.launch {
            val stored = settings.storedOptions.first()
            isStarted = true
            controller.start(stored, requestBeforeStart)
            settings.storedOptions.collect(controller::applyOptions)
        }
    }

    fun open(request: OpenRequest) {
        if (isStarted) controller.open(request) else requestBeforeStart = request
    }

    fun openEpub(uri: Uri) = open(OpenRequest.Epub { target -> copy(uri, target) })

    private fun copy(uri: Uri, target: File) {
        val resolver = getApplication<Application>().contentResolver
        try {
            val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open document")
            input.use { source ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(32_768)
                    var copied = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        // The parser reports files over the limit, so copying more is pointless.
                        if (copied > EpubLimits().maxFileBytes) break
                    }
                }
            }
        } catch (ex: SecurityException) {
            // The permission granted with an intent does not outlive the task that received it.
            throw IOException("No permission to read document", ex)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun createSession(
        onPosition: (OpenDocument, ReadingPosition, Float) -> Unit,
        onReadError: () -> Unit,
    ) = ReadingSession(
        scope = viewModelScope,
        scheduler = SchedulerImpl(viewModelScope),
        tokenizer = IcuTokenizer(),
        hyphenator = PatternHyphenator(),
        tokenizeDispatcher = Dispatchers.Default.limitedParallelism(1),
        onPosition = onPosition,
        onReadError = onReadError,
    )

    private companion object {
        const val LIBRARY_DIR = "library"
    }
}
