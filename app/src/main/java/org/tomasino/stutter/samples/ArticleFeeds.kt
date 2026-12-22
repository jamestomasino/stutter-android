package org.tomasino.stutter.samples

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.tomasino.stutter.epub.EpubTextExtractor
import org.tomasino.stutter.epub.localName
import org.tomasino.stutter.fetcher.FetchResult
import org.tomasino.stutter.fetcher.Fetcher
import org.tomasino.stutter.library.contentHash
import java.net.URI
import java.net.URISyntaxException

enum class FeedFormat { Lobsters, HackerNews, Feed }

/** [site] names text posts that link nowhere else, [feedUrl] is the only address contacted for the list. */
data class ArticleSource(
    val id: String,
    val title: String,
    val feedUrl: String,
    val format: FeedFormat,
    val site: String,
) {
    /** Shown before loading, so that the reader knows who will be contacted. */
    val feedHost: String get() = hostOf(feedUrl) ?: feedUrl

    /** Added by the user, so it can be removed. */
    val isUserFeed: Boolean get() = id.startsWith(USER_FEED_PREFIX)

    companion object {
        val Lobsters = ArticleSource(
            id = "lobsters",
            title = "Lobsters",
            feedUrl = "https://lobste.rs/hottest.json",
            format = FeedFormat.Lobsters,
            site = "lobste.rs",
        )
        val HackerNews = ArticleSource(
            id = "hackernews",
            title = "Hacker News",
            feedUrl = "https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=30",
            format = FeedFormat.HackerNews,
            site = "news.ycombinator.com",
        )
        /** An example of a plain RSS feed. */
        val NewYorkPost = ArticleSource(
            id = "nypost",
            title = "New York Post",
            feedUrl = "https://nypost.com/feed/",
            format = FeedFormat.Feed,
            site = "nypost.com",
        )
        val BUILT_IN = listOf(Lobsters, HackerNews, NewYorkPost)

        private const val USER_FEED_PREFIX = "feed:"

        fun feed(feedUrl: String, title: String?): ArticleSource {
            val host = hostOf(feedUrl) ?: feedUrl
            return ArticleSource(USER_FEED_PREFIX + feedUrl, title?.takeIf { it.isNotBlank() } ?: host, feedUrl, FeedFormat.Feed, host)
        }
    }
}

data class Article(
    val title: String,
    /** Null for discussions that exist only as [text] on the source itself. */
    val url: String?,
    /** The whole article when not blank, so that it can be read without visiting [url]. */
    val text: String,
    val site: String,
) {
    /** Finds the article in the library once it has been saved. */
    val sourceId: String get() = "article:" + (url ?: contentHash(title + "\n" + text))
}

/** A feed that was found, with its first articles, which were fetched while looking for it. */
data class FoundFeed(val source: ArticleSource, val articles: List<Article>)

/** Article lists. A source is contacted only when the reader asks for its list. */
class ArticleFeeds(
    private val fetcher: Fetcher,
    private val feedUrl: (ArticleSource) -> String = ArticleSource::feedUrl,
) {
    /** Null when the list cannot be loaded. Blocks, like [Fetcher.fetch]. */
    suspend fun topArticles(source: ArticleSource): List<Article>? {
        val url = feedUrl(source)
        val body = fetch(url) ?: return null
        val articles = try {
            when (source.format) {
                FeedFormat.Lobsters -> parseLobsters(body)
                FeedFormat.HackerNews -> parseHackerNews(body)
                FeedFormat.Feed -> parseFeed(body, url)?.second ?: return null
            }
        } catch (_: JSONException) {
            return null
        }
        return articles.readable()
    }

    /**
     * Finds the RSS or Atom feed at [address], which may also be a web page that links to its feed.
     * Null when there is none.
     */
    suspend fun discover(address: String): FoundFeed? {
        val url = normalizeAddress(address) ?: return null
        val body = fetch(url) ?: return null
        parseFeed(body, url)?.let { (title, articles) ->
            return FoundFeed(ArticleSource.feed(url, title), articles.readable())
        }
        val linked = Jsoup.parse(body, url)
            .select("link[rel~=(?i)alternate][type~=(?i)application/(rss|atom)\\+xml]")
            .firstNotNullOfOrNull { link -> link.absUrl("href").takeIf { isWebAddress(it) } }
            ?: return null
        val linkedBody = fetch(linked) ?: return null
        val (title, articles) = parseFeed(linkedBody, linked) ?: return null
        return FoundFeed(ArticleSource.feed(linked, title), articles.readable())
    }

    private suspend fun fetch(url: String): String? = when (val result = fetcher.fetch(url)) {
        is FetchResult.Error -> null
        is FetchResult.Success -> result.html
    }

    private fun List<Article>.readable() = filter { it.url != null || it.text.isNotBlank() }
        .filterNot { it.text.isBlank() && it.site in UNREADABLE_SITES }
        // Feeds repeat stories, and the list needs each one once.
        .distinctBy { it.sourceId }
        .take(COUNT)

    private fun parseLobsters(body: String): List<Article> = JSONArray(body).objects()
        .filterNot { story ->
            val tags = story.optJSONArray("tags") ?: JSONArray()
            (0 until tags.length()).any { tags.optString(it) in UNREADABLE_TAGS }
        }
        .map { article(ArticleSource.Lobsters, it, it.optString("description_plain")) }

    private fun parseHackerNews(body: String): List<Article> = JSONObject(body).getJSONArray("hits").objects()
        .filterNot { UNREADABLE_TITLE.containsMatchIn(it.getString("title")) }
        .sortedByDescending { it.optInt("points") }
        .map { article(ArticleSource.HackerNews, it, hackerNewsText(it.stringOrEmpty("story_text"))) }

    /** For a link, the text of a story is a comment about it, not the article. */
    private fun article(source: ArticleSource, story: JSONObject, text: String): Article {
        val url = story.stringOrEmpty("url").takeIf(::isWebAddress)
        return Article(
            title = story.getString("title"),
            url = url,
            text = if (url == null) text else "",
            site = url?.let(::hostOf) ?: source.site,
        )
    }

    /** Hacker News separates paragraphs with bare `<p>` tags. */
    private fun hackerNewsText(html: String): String = html.split("<p>")
        .map { Jsoup.parse(it).text() }
        .filter { it.isNotBlank() }
        .joinToString("\n\n")

    /** RSS 2.0, RSS 1.0 and Atom. Null when [body] is none of them. */
    private fun parseFeed(body: String, baseUrl: String): Pair<String?, List<Article>>? {
        val document = Jsoup.parse(body, baseUrl, Parser.xmlParser())
        val root = document.children().firstOrNull() ?: return null
        return when (root.localName()) {
            "rss" -> {
                val channel = root.childNamed("channel") ?: return null
                channel.textOf("title") to channel.childrenNamed("item").map { rssItem(it, baseUrl) }
            }
            // RSS 1.0 keeps its items next to the channel, not inside it.
            "rdf" -> root.childNamed("channel")?.textOf("title") to root.childrenNamed("item").map { rssItem(it, baseUrl) }
            "feed" -> root.textOf("title") to root.childrenNamed("entry").map { atomEntry(it, baseUrl) }
            else -> null
        }
    }

    private fun rssItem(item: Element, baseUrl: String): Article {
        val permalink = item.childNamed("guid")?.takeIf { it.attr("isPermaLink") != "false" }?.text()
        val url = (item.textOf("link") ?: permalink)?.let { resolve(baseUrl, it) }
        val html = item.childNamed("encoded")?.text() ?: item.textOf("description").orEmpty()
        return feedArticle(item.textOf("title"), url, html)
    }

    private fun atomEntry(entry: Element, baseUrl: String): Article {
        val link = entry.childrenNamed("link").firstOrNull { it.attr("rel").ifEmpty { "alternate" } == "alternate" }
        val url = link?.attr("href")?.let { resolve(baseUrl, it) }
        val content = entry.childNamed("content") ?: entry.childNamed("summary")
        val html = when (content?.attr("type")) {
            null -> ""
            "xhtml" -> content.html()
            "text", "" -> Parser.unescapeEntities(content.text(), false).let { "<p>" + it.escapeHtml() + "</p>" }
            else -> content.text()
        }
        return feedArticle(entry.textOf("title"), url, html)
    }

    /** Keeps the text only when it is the whole article, not a summary that leads to it. */
    private fun feedArticle(title: String?, url: String?, html: String): Article {
        val text = htmlToText(html)
        val isWhole = url == null || text.split(' ', '\n').count { it.isNotBlank() } >= FULL_TEXT_MIN_WORDS
        return Article(
            title = title ?: url ?: "",
            url = url,
            text = if (isWhole) text else "",
            site = url?.let(::hostOf).orEmpty(),
        )
    }

    private fun htmlToText(html: String): String =
        EpubTextExtractor.extract(Jsoup.parse(html)).blocks.joinToString("\n\n")

    private fun resolve(baseUrl: String, href: String): String? = try {
        URI(baseUrl).resolve(href.trim()).toString().takeIf(::isWebAddress)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: URISyntaxException) {
        null
    }

    private fun Element.childNamed(name: String): Element? = children().firstOrNull { it.localName() == name }

    private fun Element.childrenNamed(name: String): List<Element> =
        children().asSequence().filter { it.localName() == name }.toList()

    /** The first non-empty one, because RSS items can also hold an empty `atom:link`. */
    private fun Element.textOf(name: String): String? =
        childrenNamed(name).firstNotNullOfOrNull { it.text().trim().ifEmpty { null } }

    private fun String.escapeHtml() = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun JSONObject.stringOrEmpty(name: String) = if (isNull(name)) "" else optString(name)

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    companion object {
        const val COUNT = 10
        private const val FULL_TEXT_MIN_WORDS = 150
        private val UNREADABLE_TAGS = setOf("video", "pdf", "audio")
        private val UNREADABLE_TITLE = Regex("""\[(pdf|video|audio)]""", RegexOption.IGNORE_CASE)

        /** Video, or readable only when signed in. */
        private val UNREADABLE_SITES = setOf("youtube.com", "youtu.be", "vimeo.com", "x.com", "twitter.com")
    }
}

/** Adds `https://` to an address typed without one. Null when it is not a web address. */
internal fun normalizeAddress(address: String): String? {
    val trimmed = address.trim()
    if (trimmed.isEmpty() || trimmed.any(Char::isWhitespace)) return null
    val url = if ("://" in trimmed) trimmed else "https://$trimmed"
    return url.takeIf { isWebAddress(it) && hostOf(it) != null }
}

private fun isWebAddress(url: String) = url.startsWith("http://") || url.startsWith("https://")

private fun hostOf(url: String): String? = try {
    URI(url).host?.removePrefix("www.")
} catch (_: URISyntaxException) {
    null
}
