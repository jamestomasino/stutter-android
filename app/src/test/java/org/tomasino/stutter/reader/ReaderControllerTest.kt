package org.tomasino.stutter.reader

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tomasino.stutter.epub.EpubBuilder
import org.tomasino.stutter.epub.EpubParser
import org.tomasino.stutter.extractor.BasicExtractor
import org.tomasino.stutter.fetcher.FetchResult
import org.tomasino.stutter.fetcher.Fetcher
import org.tomasino.stutter.fetcher.FileDownloader
import org.tomasino.stutter.hyphenation.PatternHyphenator
import org.tomasino.stutter.language.BasicLanguageResolver
import org.tomasino.stutter.library.FileLibraryRepository
import org.tomasino.stutter.library.ReadingPosition
import org.tomasino.stutter.samples.GutenbergBook
import org.tomasino.stutter.samples.ArticleFeeds
import org.tomasino.stutter.samples.Article
import org.tomasino.stutter.samples.ArticleSource
import org.tomasino.stutter.samples.FileFeedRepository
import org.tomasino.stutter.scheduler.MonotonicClock
import org.tomasino.stutter.scheduler.SchedulerImpl
import org.tomasino.stutter.settings.StutterOptions
import org.tomasino.stutter.tokenizer.IcuTokenizer
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ReaderControllerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val libraryDir by lazy { File(folder.root, "library") }
    private val tempDir by lazy { File(folder.root, "import") }
    private val requestedUrls = mutableListOf<String>()
    private var page: FetchResult = FetchResult.Error("offline")
    private var download: suspend (File) -> Unit = { throw IOException("offline") }
    private var now = 1L

    private val libraryMode = StutterOptions.DEFAULT
    private val incognito = libraryMode.copy(reading = libraryMode.reading.copy(incognito = true))

    private val feeds by lazy { FileFeedRepository(File(libraryDir, "feeds.json"), UnconfinedTestDispatcher()) }

    private fun TestScope.library() =
        FileLibraryRepository(libraryDir, StandardTestDispatcher(testScheduler)) { now++ }

    private fun TestScope.controller(repository: FileLibraryRepository = library()): ReaderController {
        val fetcher = object : Fetcher {
            override suspend fun fetch(url: String): FetchResult {
                requestedUrls += url
                return page
            }
        }
        return ReaderController(
            scope = backgroundScope,
            writeScope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            ioDispatcher = StandardTestDispatcher(testScheduler),
            library = repository,
            fetcher = fetcher,
            extractor = BasicExtractor(),
            downloader = object : FileDownloader {
                override suspend fun download(url: String, target: File, onProgress: (Float?) -> Unit) {
                    requestedUrls += url
                    onProgress(0.5f)
                    download(target)
                }
            },
            articleFeeds = ArticleFeeds(fetcher),
            feeds = feeds,
            languageResolver = BasicLanguageResolver(),
            deviceLanguageTag = { "en" },
            epubParser = EpubParser(),
            scaleCover = { it },
            tempDir = tempDir,
            sampleText = "Sample words",
            loadingText = "Loading",
        ) { onPosition, onReadError ->
            ReadingSession(
                backgroundScope,
                SchedulerImpl(
                    backgroundScope,
                    object : MonotonicClock {
                        override fun nowMs() = testScheduler.currentTime
                    },
                ),
                IcuTokenizer(),
                PatternHyphenator(),
                StandardTestDispatcher(testScheduler),
                onPosition,
                onReadError,
            )
        }
    }

    private fun epub(name: String) = OpenRequest.Epub { target -> buildEpub(name, target) }

    private fun buildEpub(name: String, target: File) {
        EpubBuilder().apply {
            metadata = "<dc:title>$name</dc:title><dc:language>de</dc:language>"
            chapter("a", "<p>$name one two three</p>")
            chapter("b", "<p>four five six</p>")
        }.build(target)
    }

    private val ReaderController.word
        get() = session.state.value.run { tokens.getOrNull(tokenIndex)?.text }

    private fun storedFiles() = folder.root.walkTopDown().filter { it.isFile }.toList()

    @Test
    fun firstLaunchShowsTheSample() = runTest {
        val controller = controller()
        controller.start(libraryMode, null)
        runCurrent()

        assertEquals("Sample", controller.word)
        assertFalse(controller.state.value.canSave)
        assertTrue(requestedUrls.isEmpty())
    }

    @Test
    fun importedBooksKeepSeparatePositionsAcrossRestarts() = runTest {
        controller().run {
            start(libraryMode, null)
            open(epub("Alpha"))
            runCurrent()
            session.jumpTo(ReadingPosition(1, 2))
            runCurrent()
            open(epub("Beta"))
            runCurrent()
            session.seekToToken(1)
            onBackground()
            runCurrent()
        }

        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, null)
        runCurrent()
        assertEquals("Beta", controller.session.state.value.document?.title)
        assertEquals("one", controller.word)

        controller.openItem(repository.items.value.first { it.title == "Alpha" }.id)
        runCurrent()
        assertEquals("six", controller.word)
        assertTrue(tempDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun incognitoWritesNothing() = runTest {
        val controller = controller()
        controller.start(incognito, null)
        runCurrent()
        controller.open(epub("Secret"))
        runCurrent()
        assertEquals("Secret", controller.word)
        assertFalse(controller.state.value.canSave)

        controller.session.togglePlay()
        advanceTimeBy(30_000)
        controller.session.jumpTo(ReadingPosition(1, 1))
        controller.saveToLibrary()
        assertFalse(controller.addBookmark())
        controller.openTextOrUrl("Private text")
        controller.onBackground()
        runCurrent()

        assertEquals(emptyList<File>(), storedFiles())
    }

    @Test
    fun incognitoHidesButKeepsTheLibrary() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, epub("Alpha"))
        runCurrent()
        controller.session.seekToToken(2)
        runCurrent()

        controller.applyOptions(incognito)
        runCurrent()
        assertEquals("Sample", controller.word)
        controller.openItem(repository.items.value.single().id)
        runCurrent()
        assertEquals("Sample", controller.word)

        controller.applyOptions(libraryMode)
        runCurrent()
        assertEquals("Alpha", controller.session.state.value.document?.title)
        assertEquals("two", controller.word)
    }

    @Test
    fun launchInIncognitoDoesNotOpenTheLastBook() = runTest {
        controller().run {
            start(libraryMode, epub("Alpha"))
            runCurrent()
        }
        val controller = controller()
        controller.start(incognito, null)
        runCurrent()

        assertEquals("Sample", controller.word)
    }

    @Test
    fun textIsStoredOnlyWhenSaved() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, OpenRequest.Text("First line here\nsecond"))
        runCurrent()
        assertEquals(emptyList<File>(), storedFiles())
        assertTrue(controller.state.value.canSave)

        controller.session.seekToToken(2)
        runCurrent()
        controller.saveToLibrary()
        runCurrent()

        val item = repository.items.value.single()
        assertEquals("First line here", item.title)
        assertEquals("here", controller.word)
        assertFalse(controller.state.value.canSave)
    }

    @Test
    fun urlUsesPageLanguageOnlyWhenDetectionIsOn() = runTest {
        page = FetchResult.Success("<html lang='de'><head><title>T</title></head><body><article><p>Hallo Welt</p></article></body></html>")
        val controller = controller()
        controller.start(libraryMode, OpenRequest.Text("https://example.com/a"))
        runCurrent()

        assertEquals("Hallo", controller.word)
        assertEquals("T", controller.session.state.value.document?.title)
        assertEquals("de", controller.session.state.value.document?.languageTag)
    }

    @Test
    fun failedUrlShowsTheErrorAndCannotBeSaved() = runTest {
        val controller = controller()
        controller.start(libraryMode, OpenRequest.Text("https://example.com/a"))
        runCurrent()

        assertEquals("offline", controller.word)
        assertFalse(controller.state.value.canSave)
    }

    @Test
    fun badFileReportsAnErrorAndKeepsWhatIsOpen() = runTest {
        val controller = controller()
        controller.start(libraryMode, OpenRequest.Epub { it.writeText("garbage") })
        runCurrent()
        assertEquals(ReaderMessage.NotAnEpub, controller.state.value.message)
        assertEquals("Sample", controller.word)

        controller.dismissMessage()
        controller.open(OpenRequest.Epub { throw IOException() })
        runCurrent()
        assertEquals(ReaderMessage.CannotOpenFile, controller.state.value.message)
        assertFalse(controller.state.value.isImporting)
    }

    @Test
    fun bookmarksRememberPositionAndText() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, epub("Alpha"))
        runCurrent()
        controller.session.seekToToken(1)
        runCurrent()
        assertTrue(controller.addBookmark())
        runCurrent()

        val bookmark = repository.items.value.single().bookmarks.single()
        assertEquals(ReadingPosition(0, 1), bookmark.position)
        assertEquals("one two three", bookmark.snippet)

        controller.removeBookmark(bookmark.id)
        runCurrent()
        assertTrue(repository.items.value.single().bookmarks.isEmpty())
    }

    @Test
    fun deletingTheOpenBookReturnsToTheSample() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, epub("Alpha"))
        runCurrent()
        controller.deleteItem(repository.items.value.single().id)
        runCurrent()

        assertEquals("Sample", controller.word)
        assertEquals(emptyList<File>(), storedFiles())
    }

    @Test
    fun gutenbergBookIsDownloadedOnceAndThenOpened() = runTest {
        val repository = library()
        val controller = controller(repository)
        val book = GutenbergBook(84, "Frankenstein", null)
        controller.start(libraryMode, null)
        controller.openGutenbergBook(book)
        runCurrent()
        assertEquals(ReaderMessage.DownloadFailed, controller.state.value.message)
        assertNull(controller.state.value.download)

        download = { buildEpub("Frankenstein", it) }
        controller.openGutenbergBook(book)
        runCurrent()
        assertEquals("Frankenstein", controller.word)

        controller.openGutenbergBook(book)
        runCurrent()
        assertEquals(2, requestedUrls.size)
        assertEquals("gutenberg:84", repository.items.value.single().sourceId)
    }

    @Test
    fun cancelledDownloadLeavesNothingBehind() = runTest {
        download = { target ->
            target.writeText("partial")
            awaitCancellation()
        }
        val controller = controller()
        controller.start(libraryMode, null)
        controller.openGutenbergBook(GutenbergBook(84, "Frankenstein", null))
        runCurrent()
        assertEquals(DownloadState(84, 0.5f), controller.state.value.download)

        controller.cancelDownload()
        runCurrent()
        assertNull(controller.state.value.download)
        assertNull(controller.state.value.message)
        assertEquals(emptyList<File>(), storedFiles())
    }

    @Test
    fun articleSitesAreContactedOnlyOnRequest() = runTest {
        val controller = controller()
        controller.start(incognito, null)
        controller.showBrowse()
        advanceTimeBy(60_000)
        assertTrue(requestedUrls.isEmpty())

        controller.loadArticles(ArticleSource.Lobsters)
        runCurrent()
        assertEquals(ArticlesState.Failed, controller.state.value.articles[ArticleSource.Lobsters.id])
        assertNull(controller.state.value.articles[ArticleSource.HackerNews.id])

        page = FetchResult.Success("""[{"title":"A","url":"","description_plain":"Body text"}]""")
        controller.loadArticles(ArticleSource.Lobsters)
        runCurrent()
        val loaded = controller.state.value.articles[ArticleSource.Lobsters.id] as ArticlesState.Loaded
        assertEquals(listOf("https://lobste.rs/hottest.json"), requestedUrls.distinct())

        controller.openArticle(loaded.articles.single(), ArticleSource.Lobsters)
        runCurrent()
        assertEquals(listOf("A", "Body", "text"), controller.session.state.value.tokens.map { it.text })
        assertFalse(controller.state.value.isBrowseOpen)
    }

    @Test
    fun openingAnythingClosesTheBrowseScreen() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, epub("Alpha"))
        runCurrent()
        controller.showBrowse()
        assertTrue(controller.state.value.isBrowseOpen)
        controller.openItem(repository.items.value.single().id)
        runCurrent()
        assertFalse(controller.state.value.isBrowseOpen)

        controller.showBrowse()
        controller.open(epub("Beta"))
        runCurrent()
        assertFalse(controller.state.value.isBrowseOpen)
    }

    private val articlePage =
        FetchResult.Success("<html><head><title>Page</title></head><body><article><p>Saved page words</p></article></body></html>")

    @Test
    fun articlesAreSavedWithoutOpeningAndOpenFromTheLibraryAfterwards() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, null)
        runCurrent()
        val linked = Article("Linked", "https://e.example/a", "", "e.example")
        val post = Article("Post", null, "Body text", "lobste.rs")

        controller.saveArticle(linked, ArticleSource.Lobsters)
        runCurrent()
        assertEquals(ReaderMessage.ArticleSaveFailed, controller.state.value.message)
        assertTrue(repository.items.value.isEmpty())

        page = articlePage
        controller.saveArticle(linked, ArticleSource.Lobsters)
        controller.saveArticle(post, ArticleSource.Lobsters)
        assertEquals(setOf(linked.sourceId, post.sourceId), controller.state.value.savingArticles)
        runCurrent()
        assertTrue(controller.state.value.savingArticles.isEmpty())
        assertEquals("Sample", controller.word)
        val saved = repository.items.value.associateBy { it.sourceId }
        assertEquals("Page", saved.getValue(linked.sourceId).title)
        assertEquals("Lobsters", saved.getValue(post.sourceId).origin)

        // Offline, the saved copy is what opens.
        page = FetchResult.Error("offline")
        val requests = requestedUrls.size
        controller.openArticle(linked, ArticleSource.Lobsters)
        runCurrent()
        assertEquals("Saved", controller.word)
        assertEquals(requests, requestedUrls.size)
    }

    @Test
    fun articleOpenedFromAListKeepsItsSourceWhenSaved() = runTest {
        page = articlePage
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, null)
        controller.openArticle(Article("Linked", "https://e.example/a", "", "e.example"), ArticleSource.NewYorkPost)
        runCurrent()
        controller.saveToLibrary()
        runCurrent()

        val item = repository.items.value.single()
        assertEquals("article:https://e.example/a", item.sourceId)
        assertEquals("New York Post", item.origin)
    }

    @Test
    fun feedsAreAddedOnlyInLibraryMode() = runTest {
        val controller = controller()
        controller.start(incognito, null)
        controller.showFeedDialog()
        controller.addFeed("https://e.example/feed")
        controller.saveArticle(Article("Post", null, "Body", "lobste.rs"), ArticleSource.Lobsters)
        runCurrent()
        assertNull(controller.state.value.feedDialog)
        assertEquals(emptyList<File>(), storedFiles())
        assertTrue(requestedUrls.isEmpty())

        controller.applyOptions(libraryMode)
        runCurrent()
        controller.showFeedDialog()
        controller.addFeed("e.example/feed")
        runCurrent()
        assertEquals(FeedDialog(notFound = true), controller.state.value.feedDialog)
        assertEquals(listOf("https://e.example/feed"), requestedUrls)

        page = FetchResult.Success(
            "<rss><channel><title>Blog</title><item><title>Hi</title><link>https://e.example/1</link></item></channel></rss>",
        )
        controller.addFeed("e.example/feed")
        runCurrent()
        assertNull(controller.state.value.feedDialog)
        val source = feeds.feeds.value.single()
        assertEquals("Blog", source.title)
        assertTrue(controller.state.value.articles[source.id] is ArticlesState.Loaded)

        controller.removeFeed(source)
        runCurrent()
        assertTrue(feeds.feeds.value.isEmpty())
        assertNull(controller.state.value.articles[source.id])
    }

    @Test
    fun saveAllSkipsSavedArticlesAndReportsFailuresOnce() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, null)
        runCurrent()
        val post = Article("Post", null, "Body text", "lobste.rs")
        val first = Article("First", "https://e.example/1", "", "e.example")
        val second = Article("Second", "https://e.example/2", "", "e.example")
        controller.saveArticle(post, ArticleSource.Lobsters)
        runCurrent()

        controller.saveArticles(listOf(post, first, second, first), ArticleSource.Lobsters)
        assertEquals(setOf(first.sourceId, second.sourceId), controller.state.value.savingArticles)
        runCurrent()
        assertEquals(listOf("https://e.example/1", "https://e.example/2"), requestedUrls)
        assertEquals(ReaderMessage.ArticleSaveFailed, controller.state.value.message)
        assertTrue(controller.state.value.savingArticles.isEmpty())
        assertEquals(1, repository.items.value.size)

        controller.dismissMessage()
        page = articlePage
        controller.saveArticles(listOf(post, first, second), ArticleSource.Lobsters)
        runCurrent()
        // Both pages extract to the same text, so they are one item.
        assertEquals(setOf(post.sourceId, first.sourceId), repository.items.value.mapNotNull { it.sourceId }.toSet())
        assertNull(controller.state.value.message)
    }

    @Test
    fun switchingModeKeepsTheBrowseScreenOpen() = runTest {
        val controller = controller()
        controller.start(libraryMode, epub("Alpha"))
        runCurrent()
        controller.showBrowse()

        controller.applyOptions(incognito)
        runCurrent()
        assertTrue(controller.state.value.isBrowseOpen)
        assertFalse(controller.state.value.hasUnsaved)
        assertEquals("Sample", controller.word)

        // The last book is loaded behind the browse screen.
        controller.applyOptions(libraryMode)
        runCurrent()
        assertTrue(controller.state.value.isBrowseOpen)
        assertEquals("Alpha", controller.session.state.value.document?.title)

        // Unsaved text stays open.
        controller.openTextOrUrl("Some pasted words")
        controller.showBrowse()
        controller.applyOptions(incognito)
        runCurrent()
        assertTrue(controller.state.value.isBrowseOpen)
        assertTrue(controller.state.value.hasUnsaved)
        assertEquals("Some", controller.word)
    }

    @Test
    fun leavingIncognitoKeepsTheOpenBookOnlyWhenAsked() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(incognito, epub("Alpha"))
        runCurrent()
        controller.session.jumpTo(ReadingPosition(1, 1))
        controller.showBrowse()
        runCurrent()

        controller.leaveIncognito(keep = true)
        assertEquals(emptyList<File>(), storedFiles())
        controller.applyOptions(libraryMode)
        runCurrent()

        assertEquals(ReadingPosition(1, 1), repository.items.value.single().position)
        assertEquals("five", controller.word)
        assertTrue(controller.state.value.isBrowseOpen)
        assertFalse(controller.state.value.hasUnsaved)
    }

    @Test
    fun leavingIncognitoWithDiscardReturnsToTheLastBook() = runTest {
        val repository = library()
        val controller = controller(repository)
        controller.start(libraryMode, epub("Alpha"))
        runCurrent()
        controller.applyOptions(incognito)
        controller.open(epub("Secret"))
        runCurrent()

        controller.leaveIncognito(keep = false)
        controller.applyOptions(libraryMode)
        runCurrent()

        assertEquals("Alpha", repository.items.value.single().title)
        assertEquals("Alpha", controller.session.state.value.document?.title)
        assertFalse(controller.state.value.hasUnsaved)
    }

    @Test
    fun leavingIncognitoStoresNothingWithoutAnAnswerForTheOpenText() = runTest {
        val controller = controller()
        controller.start(incognito, OpenRequest.Text("First text"))
        runCurrent()
        // The answer is about the first text, not about what is opened after it.
        controller.leaveIncognito(keep = true)
        controller.openTextOrUrl("Second text")
        controller.applyOptions(libraryMode)
        runCurrent()

        assertEquals("Second", controller.word)
        assertTrue(controller.state.value.canSave)
        assertEquals(emptyList<File>(), storedFiles())
    }

    @Test
    fun incognitoReadsEveryKindOfContentAndKeepsNone() = runTest {
        page = articlePage
        download = { buildEpub("Frankenstein", it) }
        val controller = controller()
        controller.start(incognito, null)

        controller.open(epub("Alpha"))
        runCurrent()
        assertEquals("Alpha", controller.word)
        controller.openTextOrUrl("Pasted words")
        runCurrent()
        assertEquals("Pasted", controller.word)
        controller.openTextOrUrl("https://e.example/a")
        runCurrent()
        assertEquals("Saved", controller.word)
        controller.openArticle(Article("Post", null, "Body text", "lobste.rs"), ArticleSource.Lobsters)
        runCurrent()
        assertEquals("Post", controller.word)
        controller.openGutenbergBook(GutenbergBook(84, "Frankenstein", null))
        runCurrent()
        assertEquals("Frankenstein", controller.word)

        controller.onBackground()
        runCurrent()
        assertEquals(emptyList<File>(), storedFiles())
    }

    @Test
    fun aSavedGutenbergBookStillOpensInIncognito() = runTest {
        download = { buildEpub("Frankenstein", it) }
        val book = GutenbergBook(84, "Frankenstein", null)
        val controller = controller()
        controller.start(libraryMode, null)
        controller.openGutenbergBook(book)
        runCurrent()
        controller.applyOptions(incognito)
        runCurrent()
        assertEquals("Sample", controller.word)

        controller.openGutenbergBook(book)
        runCurrent()
        assertEquals("Frankenstein", controller.word)
        assertNull(controller.session.state.value.document?.itemId)
        assertEquals(2, requestedUrls.size)
    }
}
