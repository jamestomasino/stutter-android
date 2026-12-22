package org.tomasino.stutter.samples

import org.json.JSONObject

data class GutenbergBook(val id: Int, val title: String, val author: String?) {
    val sourceId: String get() = "gutenberg:$id"
    val downloadUrl: String get() = "https://www.gutenberg.org/ebooks/$id.epub3.images"
}

const val GUTENBERG_SAMPLE_COUNT = 10

/** Parses `res/raw/gutenberg_top.json`: lists of books by language. See RELEASE.md for refreshing it. */
fun parseGutenbergBooks(json: String): Map<String, List<GutenbergBook>> {
    val languages = JSONObject(json)
    return languages.keys().asSequence().associateWith { language ->
        val books = languages.getJSONArray(language)
        (0 until books.length()).map { index ->
            val book = books.getJSONObject(index)
            GutenbergBook(
                id = book.getInt("id"),
                title = book.getString("title"),
                author = book.optString("author").ifEmpty { null },
            )
        }
    }
}

/** Books in the reader's language, topped up with English ones where Gutenberg has too few. */
fun gutenbergBooksFor(languageTag: String, books: Map<String, List<GutenbergBook>>): List<GutenbergBook> {
    val language = when (val primary = languageTag.substringBefore('-').lowercase()) {
        "nb", "nn" -> "no"
        else -> primary
    }
    return (books[language].orEmpty() + books["en"].orEmpty())
        .distinctBy { it.id }
        .take(GUTENBERG_SAMPLE_COUNT)
}
