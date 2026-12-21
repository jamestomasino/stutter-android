package org.tomasino.stutter.library

import java.net.URI
import java.net.URISyntaxException
import java.text.Collator
import java.util.Locale

/** Which kinds of item to show. */
enum class ItemFilter(val kinds: Set<ItemKind>) {
    All(ItemKind.entries.toSet()),
    Books(setOf(ItemKind.Epub)),
    Articles(setOf(ItemKind.Article)),
    Text(setOf(ItemKind.Text)),
}

enum class Grouping { Recent, Title, Author, Source, Progress, Language }

/** A heading in the library. The screen turns each one into words in the user's language. */
sealed interface GroupKey {
    /** A letter, an author or a provider, shown as it is. */
    data class Named(val name: String) : GroupKey
    data class Language(val tag: String) : GroupKey
    data object NoAuthor : GroupKey
    data object NoLanguage : GroupKey
    data object YourFiles : GroupKey
    data object PastedText : GroupKey
    data object NotStarted : GroupKey
    data object Reading : GroupKey
    data object Finished : GroupKey
}

/** [key] is null when the items are in one list without a heading. */
data class ItemGroup(val key: GroupKey?, val items: List<LibraryItem>)

data class LibraryQuery(
    val filter: ItemFilter = ItemFilter.All,
    val grouping: Grouping = Grouping.Recent,
    val search: String = "",
)

/** Items are expected most recently opened first, as the repository keeps them. */
fun organize(items: List<LibraryItem>, query: LibraryQuery, locale: Locale = Locale.getDefault()): List<ItemGroup> {
    val words = query.search.trim().lowercase(locale).split(' ').filter { it.isNotEmpty() }
    val shown = items.filter { item ->
        item.kind in query.filter.kinds && words.all { word -> item.searchText(locale).contains(word) }
    }
    val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
    val byTitle = compareBy(collator) { item: LibraryItem -> item.title.orEmpty() }
    return when (query.grouping) {
        Grouping.Recent -> listOf(ItemGroup(null, shown)).filter { it.items.isNotEmpty() }
        Grouping.Title -> shown.sortedWith(byTitle).groupBy { it.titleLetter(locale) }
            .map { (letter, group) -> ItemGroup(GroupKey.Named(letter), group) }
        Grouping.Author -> shown.groupBy { it.author?.trim()?.ifEmpty { null } }
            .toSortedGroups(collator) { author -> author?.let(GroupKey::Named) ?: GroupKey.NoAuthor }
        Grouping.Source -> shown.groupBy { it.provider() }
            .entries.sortedWith(compareBy<Map.Entry<GroupKey, List<LibraryItem>>> { UNNAMED_SOURCES.indexOf(it.key) }
                .thenBy(collator) { (it.key as? GroupKey.Named)?.name.orEmpty() })
            .map { ItemGroup(it.key, it.value) }
        Grouping.Progress -> listOf(GroupKey.Reading, GroupKey.NotStarted, GroupKey.Finished)
            .map { key -> ItemGroup(key, shown.filter { it.progressGroup() == key }) }
            .filter { it.items.isNotEmpty() }
        Grouping.Language -> shown.groupBy { it.languageTag?.substringBefore('-')?.lowercase(Locale.ROOT) }
            .toSortedGroups(collator) { tag -> tag?.let(GroupKey::Language) ?: GroupKey.NoLanguage }
    }
}

/** Counts per filter, so that the user can see what each one holds before choosing it. */
fun countByFilter(items: List<LibraryItem>): Map<ItemFilter, Int> =
    ItemFilter.entries.associateWith { filter -> items.count { it.kind in filter.kinds } }

/** Who provided the item. Items stored before origins were recorded fall back to their source. */
fun LibraryItem.provider(): GroupKey {
    origin?.takeIf { it.isNotBlank() }?.let { return GroupKey.Named(it) }
    val source = sourceId.orEmpty()
    return when {
        source.startsWith("gutenberg:") -> GroupKey.Named(GUTENBERG)
        source.startsWith("article:http") -> hostOf(source.removePrefix("article:"))?.let(GroupKey::Named)
            ?: GroupKey.PastedText
        kind == ItemKind.Epub -> GroupKey.YourFiles
        else -> GroupKey.PastedText
    }
}

const val GUTENBERG = "Project Gutenberg"

/** After the named providers, in this order. */
private val UNNAMED_SOURCES = listOf(GroupKey.YourFiles, GroupKey.PastedText)

private fun LibraryItem.progressGroup(): GroupKey = when {
    progress >= FINISHED -> GroupKey.Finished
    progress > 0f -> GroupKey.Reading
    else -> GroupKey.NotStarted
}

private fun LibraryItem.searchText(locale: Locale) =
    listOfNotNull(title, author, origin).joinToString(" ").lowercase(locale)

private fun LibraryItem.titleLetter(locale: Locale): String {
    val first = title?.trim()?.firstOrNull { it.isLetterOrDigit() } ?: return "#"
    return if (first.isLetter()) first.toString().uppercase(locale) else "#"
}

/** Named groups in alphabetical order, the group without a name last. */
private fun Map<String?, List<LibraryItem>>.toSortedGroups(
    collator: Collator,
    key: (String?) -> GroupKey,
): List<ItemGroup> = entries
    .sortedWith(compareBy<Map.Entry<String?, List<LibraryItem>>> { it.key == null }.thenBy(collator) { it.key.orEmpty() })
    .map { ItemGroup(key(it.key), it.value) }

private fun hostOf(url: String): String? = try {
    URI(url).host?.removePrefix("www.")
} catch (_: URISyntaxException) {
    null
}

/** Progress is stored as the share of words read; the last word does not always count. */
private const val FINISHED = 0.99f
