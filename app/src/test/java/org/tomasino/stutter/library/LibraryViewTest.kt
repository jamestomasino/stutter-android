package org.tomasino.stutter.library

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class LibraryViewTest {
    private fun item(
        id: String,
        title: String?,
        author: String? = null,
        kind: ItemKind = ItemKind.Epub,
        sourceId: String? = null,
        origin: String? = null,
        language: String? = null,
        progress: Float = 0f,
    ) = LibraryItem(
        id = id, title = title, author = author, languageTag = language, kind = kind, sourceId = sourceId,
        origin = origin, chapters = listOf(ChapterInfo(null, 1)), coverFile = null, position = ReadingPosition(),
        progress = progress, lastOpenedAt = 0L, bookmarks = emptyList(),
    )

    // Most recently opened first, as the repository keeps them.
    private val items = listOf(
        item("1", "Émile", "Rousseau", sourceId = "gutenberg:1", language = "fr", progress = 0.4f),
        item("2", "Dracula", "Bram Stoker", origin = "Project Gutenberg", language = "en", progress = 1f),
        item("3", "Rust tips", kind = ItemKind.Article, sourceId = "article:https://www.blog.example/r", language = "en-US"),
        item("4", "Lobsters post", kind = ItemKind.Article, origin = "Lobsters"),
        item("5", "notes to self", kind = ItemKind.Text),
        item("6", "1984", "George Orwell", progress = 0.2f),
    )

    private fun keys(query: LibraryQuery) = organize(items, query, Locale.ENGLISH).map { it.key }
    private fun ids(query: LibraryQuery) = organize(items, query, Locale.ENGLISH).map { group -> group.items.map { it.id } }

    @Test
    fun recentIsOneListInOpeningOrder() {
        assertEquals(listOf(listOf("1", "2", "3", "4", "5", "6")), ids(LibraryQuery()))
        assertEquals(listOf(null), keys(LibraryQuery()))
    }

    @Test
    fun titlesAreGroupedByLetterIgnoringAccents() {
        val query = LibraryQuery(grouping = Grouping.Title)
        assertEquals(
            listOf("#", "D", "É", "L", "N", "R").map { GroupKey.Named(it) },
            keys(query),
        )
        assertEquals(listOf("6"), ids(query).first())
    }

    @Test
    fun sourcesNameTheProviderAndKeepTheRestLast() {
        val query = LibraryQuery(grouping = Grouping.Source)
        assertEquals(
            listOf(
                GroupKey.Named("blog.example"),
                GroupKey.Named("Lobsters"),
                GroupKey.Named("Project Gutenberg"),
                GroupKey.YourFiles,
                GroupKey.PastedText,
            ),
            keys(query),
        )
        assertEquals(listOf("1", "2"), ids(query)[2])
    }

    @Test
    fun progressLanguageAndAuthorGroups() {
        assertEquals(
            listOf(GroupKey.Reading, GroupKey.NotStarted, GroupKey.Finished),
            keys(LibraryQuery(grouping = Grouping.Progress)),
        )
        assertEquals(
            listOf(GroupKey.Language("en"), GroupKey.Language("fr"), GroupKey.NoLanguage),
            keys(LibraryQuery(grouping = Grouping.Language)),
        )
        assertEquals(GroupKey.NoAuthor, keys(LibraryQuery(grouping = Grouping.Author)).last())
    }

    @Test
    fun filtersAndSearchCombine() {
        assertEquals(listOf(listOf("3", "4")), ids(LibraryQuery(filter = ItemFilter.Articles)))
        assertEquals(listOf(listOf("2")), ids(LibraryQuery(search = "stoker DRAC")))
        assertEquals(listOf(listOf("4")), ids(LibraryQuery(search = "lobsters", filter = ItemFilter.Articles)))
        assertEquals(emptyList<List<String>>(), ids(LibraryQuery(search = "nothing")))
        assertEquals(
            mapOf(ItemFilter.All to 6, ItemFilter.Books to 3, ItemFilter.Articles to 2, ItemFilter.Text to 1),
            countByFilter(items),
        )
    }
}
