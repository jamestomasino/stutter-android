package org.tomasino.stutter.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tomasino.stutter.R
import org.tomasino.stutter.library.GroupKey
import org.tomasino.stutter.library.Grouping
import org.tomasino.stutter.library.ItemFilter
import org.tomasino.stutter.library.ItemGroup
import org.tomasino.stutter.library.ItemKind
import org.tomasino.stutter.library.LibraryItem
import org.tomasino.stutter.library.LibraryQuery
import org.tomasino.stutter.library.provider
import org.tomasino.stutter.reader.DownloadState
import org.tomasino.stutter.samples.GutenbergBook
import java.io.File
import java.util.Locale

/** What the user keeps: search, filters by kind, and headings for the chosen grouping. */
@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.savedTab(
    hasItems: Boolean,
    groups: List<ItemGroup>,
    counts: Map<ItemFilter, Int>,
    query: LibraryQuery,
    onQueryChange: (LibraryQuery) -> Unit,
    onOpen: (String) -> Unit,
    onRemove: (LibraryItem) -> Unit,
) {
    if (!hasItems) {
        item { Note(stringResource(R.string.library_empty)) }
        return
    }
    item { LibraryControls(counts, query, onQueryChange) }
    if (groups.isEmpty()) {
        item { Note(stringResource(R.string.library_no_match)) }
    }
    groups.forEach { group ->
        group.key?.let { key ->
            stickyHeader(key = "header:$key") { GroupHeader(groupName(key), group.items.size) }
        }
        items(group.items, key = { "${group.key}:${it.id}" }) { item ->
            ItemRow(item, onOpen = { onOpen(item.id) }, onRemove = { onRemove(item) })
        }
    }
}

@Composable
private fun LibraryControls(counts: Map<ItemFilter, Int>, query: LibraryQuery, onQueryChange: (LibraryQuery) -> Unit) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        OutlinedTextField(
            value = query.search,
            onValueChange = { onQueryChange(query.copy(search = it)) },
            placeholder = { Text(stringResource(R.string.label_search_library)) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (query.search.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange(query.copy(search = "")) }) {
                        Icon(Icons.Filled.Clear, stringResource(R.string.action_clear_input_text))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Kinds the library does not hold are left out, except the one that is selected.
            ItemFilter.entries.filter { it == ItemFilter.All || it == query.filter || counts[it] != 0 }.forEach { filter ->
                FilterChip(
                    selected = query.filter == filter,
                    onClick = { onQueryChange(query.copy(filter = filter)) },
                    label = { Text("${filterName(filter)} ${counts[filter] ?: 0}") },
                )
            }
        }
        GroupingMenu(query.grouping) { onQueryChange(query.copy(grouping = it)) }
    }
}

@Composable
private fun GroupingMenu(grouping: Grouping, onChange: (Grouping) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { isOpen = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, null, modifier = Modifier.size(18.dp))
            Text(
                text = stringResource(R.string.label_group_by, groupingName(grouping)),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            Grouping.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(groupingName(option)) },
                    onClick = {
                        isOpen = false
                        onChange(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun GroupHeader(title: String, count: Int) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f).semantics { heading() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(count.toString(), style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun filterName(filter: ItemFilter) = stringResource(
    when (filter) {
        ItemFilter.All -> R.string.filter_all
        ItemFilter.Books -> R.string.filter_books
        ItemFilter.Articles -> R.string.articles_title
        ItemFilter.Text -> R.string.filter_text
    },
)

@Composable
private fun groupingName(grouping: Grouping) = stringResource(
    when (grouping) {
        Grouping.Recent -> R.string.group_recent
        Grouping.Title -> R.string.group_title
        Grouping.Author -> R.string.group_author
        Grouping.Source -> R.string.group_source
        Grouping.Progress -> R.string.group_progress
        Grouping.Language -> R.string.group_language
    },
)

@Composable
private fun groupName(key: GroupKey): String = when (key) {
    is GroupKey.Named -> key.name
    is GroupKey.Language -> Locale.forLanguageTag(key.tag).let { locale ->
        locale.getDisplayName(locale).replaceFirstChar { it.titlecase(locale) }.ifEmpty { key.tag }
    }
    GroupKey.NoAuthor -> stringResource(R.string.group_no_author)
    GroupKey.NoLanguage -> stringResource(R.string.group_no_language)
    GroupKey.YourFiles -> stringResource(R.string.group_your_files)
    GroupKey.PastedText -> stringResource(R.string.group_pasted)
    GroupKey.NotStarted -> stringResource(R.string.group_not_started)
    GroupKey.Reading -> stringResource(R.string.group_reading)
    GroupKey.Finished -> stringResource(R.string.group_finished)
}

/** Free books to download. */
fun LazyListScope.freeBooksTab(
    samples: List<GutenbergBook>,
    savedSourceIds: Set<String>,
    download: DownloadState?,
    onOpenSample: (GutenbergBook) -> Unit,
    onCancelDownload: () -> Unit,
) {
    item {
        Text(
            text = stringResource(R.string.gutenberg_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).semantics { heading() },
        )
        Note(stringResource(R.string.gutenberg_note))
        HorizontalDivider()
    }
    items(samples, key = { it.sourceId }) { book ->
        SampleRow(
            book = book,
            isSaved = book.sourceId in savedSourceIds,
            download = download?.takeIf { it.bookId == book.id },
            onOpen = { onOpenSample(book) },
            onCancel = onCancelDownload,
        )
    }
}

@Composable
fun RemoveItemDialog(item: LibraryItem, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmRemoveDialog(
        title = stringResource(R.string.library_remove_title),
        message = stringResource(R.string.library_remove_message, item.displayTitle()),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** Every removal asks first, in the same words. */
@Composable
internal fun ConfirmRemoveDialog(title: String, message: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.action_remove)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
    )
}

@Composable
private fun LibraryItem.displayTitle() = title ?: stringResource(R.string.library_untitled)

@Composable
internal fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun ItemRow(item: LibraryItem, onOpen: () -> Unit, onRemove: () -> Unit) {
    val title = item.displayTitle()
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(item.coverFile, item.kind)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val details = listOfNotNull(item.author, groupName(item.provider()).takeIf { it != item.author })
            TitleAndAuthor(title, details.joinToString(" · ").ifEmpty { null })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(progress = { item.progress }, modifier = Modifier.weight(1f))
                Text(percent(item.progress), style = MaterialTheme.typography.bodySmall)
            }
        }
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Delete, stringResource(R.string.action_remove_item, title))
        }
    }
}

@Composable
private fun SampleRow(
    book: GutenbergBook,
    isSaved: Boolean,
    download: DownloadState?,
    onOpen: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = download == null, onClick = onOpen)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TitleAndAuthor(book.title, book.author)
            if (download != null) DownloadProgress(download.fraction)
        }
        if (download != null) {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, stringResource(R.string.dialog_cancel))
            }
        } else {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                // Decorative: the row itself is the action.
                Icon(if (isSaved) Icons.AutoMirrored.Filled.MenuBook else Icons.Filled.Download, null)
            }
        }
    }
}

@Composable
internal fun DownloadProgress(fraction: Float?) {
    if (fraction == null) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    } else {
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
internal fun TitleAndAuthor(title: String, author: String?) {
    Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (author != null) {
        Text(
            text = author,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Thumbnail(file: File?, kind: ItemKind) {
    val image by produceState<ImageBitmap?>(null, file) {
        value = file?.let { withContext(Dispatchers.IO) { decodeThumbnail(it) } }
    }
    Box(modifier = Modifier.size(width = 40.dp, height = 60.dp), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Fit)
        } else {
            val icon = when (kind) {
                ItemKind.Epub -> Icons.AutoMirrored.Filled.MenuBook
                ItemKind.Article -> Icons.AutoMirrored.Filled.Article
                ItemKind.Text -> Icons.AutoMirrored.Filled.Notes
            }
            Icon(icon, null)
        }
    }
}

private fun decodeThumbnail(file: File): ImageBitmap? {
    // Stored covers are at most about 2000 px on the long side.
    val options = BitmapFactory.Options().apply { inSampleSize = 4 }
    return BitmapFactory.decodeFile(file.path, options)?.asImageBitmap()
}
