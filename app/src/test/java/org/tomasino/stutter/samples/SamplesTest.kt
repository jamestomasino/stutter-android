package org.tomasino.stutter.samples

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tomasino.stutter.fetcher.OkHttpFetcher
import java.io.File

class SamplesTest {
    private val server = MockWebServer()
    private val bundled by lazy { parseGutenbergBooks(File("src/main/res/raw/gutenberg_top.json").readText()) }

    @After
    fun tearDown() = server.shutdown()

    private fun load(source: ArticleSource, body: String, code: Int = 200) = runBlocking {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
        ArticleFeeds(OkHttpFetcher()) { server.url("/feed").toString() }.topArticles(source)
    }

    @Test
    fun lobstersKeepsArticlesAndTextPostsAndSkipsMedia() {
        val articles = load(
            ArticleSource.Lobsters,
            """[
            {"title":"Video","url":"https://v.example","tags":["video"],"description_plain":""},
            {"title":"Tube","url":"https://www.youtube.com/watch?v=1","tags":["c"],"description_plain":""},
            {"title":"Paper","url":"https://p.example/x.pdf","tags":["pdf"]},
            {"title":"Post","url":"https://www.blog.example/a","tags":["c"],"description_plain":""},
            {"title":"Ask","url":"","tags":["ask"],"description_plain":"Question?"},
            {"title":"Nothing","url":"","tags":[],"description_plain":""}]""",
        )

        assertEquals(
            listOf(
                Article("Post", "https://www.blog.example/a", "", "blog.example"),
                Article("Ask", null, "Question?", "lobste.rs"),
            ),
            articles,
        )
    }

    @Test
    fun hackerNewsIsOrderedByPointsWithReadableText() {
        val articles = load(
            ArticleSource.HackerNews,
            """{"hits":[
            {"title":"Low","url":"https://low.example/","points":5},
            {"title":"Ask HN","url":null,"points":50,"story_text":"It&#x27;s one.<p>Two <i>words</i>."},
            {"title":"Thesis [pdf]","url":"https://t.example/t","points":900},
            {"title":"High","url":"https://high.example/","points":100,"story_text":null}]}""",
        )

        assertEquals(listOf("High", "Ask HN", "Low"), articles?.map { it.title })
        assertEquals(Article("Ask HN", null, "It's one.\n\nTwo words.", "news.ycombinator.com"), articles?.get(1))
    }

    @Test
    fun returnsAtMostTen() {
        val stories = (1..25).joinToString(",") { """{"title":"$it","url":"https://e.example/$it"}""" }
        assertEquals((1..10).map { "$it" }, load(ArticleSource.Lobsters, "[$stories]")?.map { it.title })
    }

    @Test
    fun failuresAreNull() {
        for (source in ArticleSource.BUILT_IN) {
            assertNull(load(source, "<html>maintenance</html>"))
            assertNull(load(source, "error", code = 503))
        }
    }

    private fun feedAt(path: String) = server.url(path).toString()

    private val longText = (1..200).joinToString(" ") { "word$it" }

    @Test
    fun rssKeepsWholeArticlesAndLinksForSummaries() {
        val articles = load(
            ArticleSource.NewYorkPost,
            """<?xml version="1.0"?>
            <rss version="2.0" xmlns:content="http://purl.org/rss/1.0/modules/content/" xmlns:atom="http://www.w3.org/2005/Atom">
            <channel><title>Example</title><atom:link href="https://e.example/feed" rel="self"/>
            <item><title>Short</title><atom:link href="" rel="self"/><link>https://e.example/a</link>
              <description><![CDATA[<p>Only a <b>teaser</b>.</p>]]></description></item>
            <item><title>Whole</title><link>/b</link>
              <content:encoded><![CDATA[<p>$longText</p><p>End.</p>]]></content:encoded></item>
            <item><title>Clip</title><link>https://www.youtube.com/watch?v=1</link></item>
            <item><title>Short again</title><link>https://e.example/a</link></item>
            </channel></rss>""",
        )

        assertEquals(listOf("Short", "Whole"), articles?.map { it.title })
        assertEquals(Article("Short", "https://e.example/a", "", "e.example"), articles?.get(0))
        assertEquals("$longText\n\nEnd.", articles?.get(1)?.text)
        assertEquals(server.url("/b").toString(), articles?.get(1)?.url)
    }

    @Test
    fun atomAndRss1AreRead() {
        val atom = load(
            ArticleSource.NewYorkPost,
            """<feed xmlns="http://www.w3.org/2005/Atom"><title>A</title>
            <entry><title>One</title><link rel="replies" href="https://e.example/c"/>
              <link href="https://e.example/1"/><summary>Teaser</summary></entry>
            <entry><title>Two</title><link rel="alternate" href="https://e.example/2"/>
              <content type="xhtml"><div xmlns="http://www.w3.org/1999/xhtml"><p>$longText</p></div></content></entry>
            </feed>""",
        )
        assertEquals(listOf("https://e.example/1", "https://e.example/2"), atom?.map { it.url })
        assertEquals(listOf("", longText), atom?.map { it.text })

        val rdf = load(
            ArticleSource.NewYorkPost,
            """<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns="http://purl.org/rss/1.0/">
            <channel><title>R</title></channel>
            <item><title>Old</title><link>https://e.example/old</link></item></rdf:RDF>""",
        )
        assertEquals(listOf("Old"), rdf?.map { it.title })
        assertNull(load(ArticleSource.NewYorkPost, "<html><body>No feed</body></html>"))
    }

    private fun discover(address: String) = runBlocking { ArticleFeeds(OkHttpFetcher()).discover(address) }

    @Test
    fun feedsAreFoundDirectlyOrThroughTheirPage() {
        val feed = """<rss version="2.0"><channel><title>Blog</title>
            <item><title>Post</title><link>https://e.example/p</link></item></channel></rss>"""
        server.enqueue(MockResponse().setBody(feed))
        val direct = discover(feedAt("/rss"))
        assertEquals(ArticleSource.feed(feedAt("/rss"), "Blog"), direct?.source)
        assertEquals(listOf("Post"), direct?.articles?.map { it.title })

        server.enqueue(
            MockResponse().setBody(
                """<html><head><link rel="alternate" type="application/rss+xml" href="/feed.xml"></head></html>""",
            ),
        )
        server.enqueue(MockResponse().setBody(feed))
        val linked = discover(feedAt("/blog"))
        assertEquals(feedAt("/feed.xml"), linked?.source?.feedUrl)
        assertTrue(linked!!.source.isUserFeed)

        server.enqueue(MockResponse().setBody("<html><head></head></html>"))
        assertNull(discover(feedAt("/plain")))
        assertNull(discover("not an address"))
    }

    @Test
    fun addressesWithoutSchemeGetHttps() {
        assertEquals("https://e.example/feed", normalizeAddress(" e.example/feed "))
        assertEquals("http://e.example", normalizeAddress("http://e.example"))
        assertNull(normalizeAddress("ftp://e.example"))
        assertNull(normalizeAddress(""))
    }

    @Test
    fun savedArticlesAreRecognisedByAddressOrText() {
        assertEquals("article:https://e.example/a", Article("T", "https://e.example/a", "", "e.example").sourceId)
        val post = Article("T", null, "Body", "lobste.rs")
        assertEquals(post.sourceId, post.copy(site = "other").sourceId)
        assertTrue(post.sourceId != post.copy(text = "Other").sourceId)
    }

    @Test
    fun bundledGutenbergListsAreValid() {
        assertEquals(10, bundled.getValue("en").size)
        bundled.forEach { (language, books) ->
            assertTrue(language, books.size in 1..10)
            assertEquals(language, books.size, books.distinctBy { it.id }.size)
        }
        assertEquals("https://www.gutenberg.org/ebooks/84.epub3.images", GutenbergBook(84, "F", null).downloadUrl)
    }

    @Test
    fun samplesFollowTheSystemLanguageAndFillUpWithEnglish() {
        fun books(vararg ids: Int) = ids.map { GutenbergBook(it, "$it", null) }
        val lists = mapOf(
            "en" to books(*(1..10).toList().toIntArray()),
            "de" to books(*(21..30).toList().toIntArray()),
            "no" to books(41, 42),
        )

        assertEquals((21..30).toList(), gutenbergBooksFor("de-AT", lists).map { it.id })
        assertEquals(listOf(41, 42) + (1..8), gutenbergBooksFor("nb-NO", lists).map { it.id })
        assertEquals((1..10).toList(), gutenbergBooksFor("xx", lists).map { it.id })
    }
}
