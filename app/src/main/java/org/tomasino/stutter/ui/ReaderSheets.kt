package org.tomasino.stutter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.tomasino.stutter.R
import org.tomasino.stutter.library.Bookmark
import org.tomasino.stutter.library.ChapterInfo
import org.tomasino.stutter.library.ReadingPosition

enum class ContentsTab { Chapters, Bookmarks }

/** @param bookmarks null when the document is temporary and cannot have any. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentsSheet(
    chapters: List<ChapterInfo>,
    currentChapter: Int,
    initialTab: ContentsTab,
    bookmarks: List<Bookmark>?,
    onJump: (ReadingPosition) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember { mutableStateOf(initialTab) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        if (bookmarks != null) {
            TabRow(selectedTabIndex = selectedTab.ordinal) {
                Tab(
                    selected = selectedTab == ContentsTab.Chapters,
                    onClick = { selectedTab = ContentsTab.Chapters },
                    text = { Text(stringResource(R.string.tab_chapters)) },
                )
                Tab(
                    selected = selectedTab == ContentsTab.Bookmarks,
                    onClick = { selectedTab = ContentsTab.Bookmarks },
                    text = { Text(stringResource(R.string.tab_bookmarks)) },
                )
            }
        }
        if (selectedTab == ContentsTab.Chapters || bookmarks == null) {
            ChapterList(chapters, currentChapter, onJump)
        } else {
            BookmarkList(chapters, bookmarks, onJump, onRemoveBookmark)
        }
    }
}

@Composable
private fun ChapterList(chapters: List<ChapterInfo>, currentChapter: Int, onJump: (ReadingPosition) -> Unit) {
    LazyColumn(
        state = rememberLazyListState(initialFirstVisibleItemIndex = currentChapter),
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(chapters) { index, _ ->
            val isCurrent = index == currentChapter
            Text(
                text = chapterTitle(chapters, index),
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = isCurrent) { onJump(ReadingPosition(index)) }
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun BookmarkList(
    chapters: List<ChapterInfo>,
    bookmarks: List<Bookmark>,
    onJump: (ReadingPosition) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        Text(stringResource(R.string.bookmarks_empty), modifier = Modifier.padding(24.dp))
        return
    }
    LazyColumn(modifier = Modifier.fillMaxWidth()) {
        items(bookmarks, key = { it.id }) { bookmark ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onJump(bookmark.position) }
                    .padding(start = 24.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(bookmark.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        text = chapterTitle(chapters, bookmark.position.chapterIndex) + " · " + percent(bookmark.progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { onRemove(bookmark.id) }) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.action_remove_item, bookmark.snippet))
                }
            }
        }
    }
}
