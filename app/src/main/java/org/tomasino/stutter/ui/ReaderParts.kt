package org.tomasino.stutter.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.automirrored.filled.Toc
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.tomasino.stutter.R
import org.tomasino.stutter.library.ChapterInfo
import org.tomasino.stutter.reader.OpenDocument
import org.tomasino.stutter.reader.ReaderMessage
import org.tomasino.stutter.reader.hoursAndMinutes
import org.tomasino.stutter.ui.theme.ButtonRole
import org.tomasino.stutter.ui.theme.LocalAppStyle

/** The way to everything that can be read, and which mode is on. The mode is changed over there. */
@Composable
fun ModeRow(incognito: Boolean, enabled: Boolean, colors: ButtonColors, onBrowse: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppButton(
            onClick = onBrowse,
            enabled = enabled,
            colors = colors,
            contentPadding = COMPACT_PADDING,
            modifier = Modifier.weight(1f),
        ) {
            IconAndLabel(rememberVectorPainter(Icons.Filled.FolderOpen), stringResource(R.string.action_open))
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Quieter than the button beside it, because it only informs.
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                    IconAndLabel(modeIcon(incognito), modeName(incognito))
                }
            }
        }
    }
}

@Composable
internal fun modeIcon(incognito: Boolean): Painter = if (incognito) {
    painterResource(R.drawable.ic_incognito)
} else {
    rememberVectorPainter(Icons.AutoMirrored.Filled.LibraryBooks)
}

@Composable
internal fun modeName(incognito: Boolean): String =
    stringResource(if (incognito) R.string.label_incognito_short else R.string.library_title)

@Composable
private fun IconAndLabel(icon: Painter, label: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(modifier = Modifier.width(6.dp))
    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun DocumentHeading(title: String, progress: Float) {
    val bar = LocalAppStyle.current?.titleBar
    CompositionLocalProvider(LocalContentColor provides (bar?.content ?: LocalContentColor.current)) {
        Row(
            modifier = if (bar == null) Modifier else Modifier.face(bar).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(text = percent(progress), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What can be kept from the open document. Shows nothing when nothing may be stored. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KeepRow(
    canBookmark: Boolean,
    canSave: Boolean,
    colors: ButtonColors,
    onAddBookmark: () -> Unit,
    onShowBookmarks: () -> Unit,
    onSave: () -> Unit,
) {
    if (canBookmark) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton(onAddBookmark, colors = colors, contentPadding = COMPACT_PADDING) {
                IconAndLabel(rememberVectorPainter(Icons.Filled.BookmarkAdd), stringResource(R.string.action_add_bookmark))
            }
            // Saved text has a single chapter, so the chapter row is not there to lead to them.
            AppButton(onShowBookmarks, colors = colors, contentPadding = COMPACT_PADDING) {
                IconAndLabel(rememberVectorPainter(Icons.Filled.Bookmarks), stringResource(R.string.tab_bookmarks))
            }
        }
    } else if (canSave) {
        AppButton(onSave, colors = colors, contentPadding = COMPACT_PADDING) {
            IconAndLabel(rememberVectorPainter(Icons.Filled.LibraryAdd), stringResource(R.string.action_save_to_library))
        }
    }
}

/** [bookMs] is null while it is not known yet. A single chapter is the whole document. */
@Composable
fun TimeLeftRow(chapterMs: Long, bookMs: Long?, hasChapters: Boolean, color: Color, modifier: Modifier = Modifier) {
    val chapterTime = formatTime(chapterMs)
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(if (hasChapters) R.string.time_left_in_chapter else R.string.time_left, chapterTime),
            color = color,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
        if (hasChapters && bookMs != null) {
            Text(
                text = stringResource(R.string.time_left_in_book, formatTime(bookMs)),
                color = color,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun formatTime(ms: Long): String {
    val (hours, minutes) = hoursAndMinutes(ms)
    return when {
        hours > 0 -> stringResource(R.string.time_hours_minutes, hours, minutes)
        minutes == 0 && ms > 0L -> stringResource(R.string.time_under_a_minute)
        else -> stringResource(R.string.time_minutes, minutes)
    }
}

/** Previous and next chapter around the current one, which opens the full list. */
@Composable
fun ChapterRow(
    chapters: List<ChapterInfo>,
    chapterIndex: Int,
    colors: ButtonColors,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShowContents: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconButton(
            role = ButtonRole.Skip,
            onClick = onPrevious,
            enabled = chapterIndex > 0,
            colors = colors,
            modifier = Modifier.size(40.dp),
        ) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.action_previous_chapter)) }
        AppButton(
            onClick = onShowContents,
            colors = colors,
            contentPadding = COMPACT_PADDING,
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Toc,
                contentDescription = stringResource(R.string.action_show_contents),
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${chapterIndex + 1}/${chapters.size} · ${chapterTitle(chapters, chapterIndex)}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        AppIconButton(
            role = ButtonRole.Skip,
            onClick = onNext,
            enabled = chapterIndex < chapters.lastIndex,
            colors = colors,
            modifier = Modifier.size(40.dp),
        ) { Icon(Icons.Filled.SkipNext, stringResource(R.string.action_next_chapter)) }
    }
}

private val COMPACT_PADDING = PaddingValues(horizontal = 10.dp, vertical = 8.dp)

@Composable
fun DocumentCover(document: OpenDocument, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, document) {
        value = withContext(Dispatchers.Default) { document.cover?.let(::decodeImage) }
    }
    image?.let {
        Image(
            bitmap = it,
            contentDescription = stringResource(
                R.string.label_cover,
                document.title ?: stringResource(R.string.library_untitled),
            ),
            contentScale = ContentScale.Fit,
            modifier = modifier,
        )
    }
}

internal fun decodeImage(bytes: ByteArray): ImageBitmap? {
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
}

@Composable
fun DocumentProgressBar(progress: Float, color: Color, trackColor: Color, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.label_book_progress)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(trackColor)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
            },
    ) {
        Box(modifier = Modifier.fillMaxWidth(progress).fillMaxHeight().background(color))
    }
}

@Composable
fun OpeningBookDialog() {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        text = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator()
                Text(stringResource(R.string.status_opening_book))
            }
        },
    )
}

@Composable
fun MessageDialog(message: ReaderMessage, onDismiss: () -> Unit) {
    val text = when (message) {
        ReaderMessage.NotAnEpub -> R.string.error_not_an_epub
        ReaderMessage.DrmProtected -> R.string.error_drm
        ReaderMessage.NoReadableText -> R.string.error_no_text
        ReaderMessage.TooLarge -> R.string.error_too_large
        ReaderMessage.CannotOpenFile -> R.string.error_cannot_open
        ReaderMessage.DownloadFailed -> R.string.error_download
        ReaderMessage.StorageFailed -> R.string.error_storage
        ReaderMessage.ArticleSaveFailed -> R.string.error_save_article
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) } },
        text = { Text(stringResource(text)) },
    )
}

@Composable
internal fun chapterTitle(chapters: List<ChapterInfo>, index: Int): String {
    return chapters.getOrNull(index)?.title ?: stringResource(R.string.chapter_untitled, index + 1)
}

/** Rounds down, so that 100% means finished. */
@Composable
internal fun percent(progress: Float): String =
    stringResource(R.string.progress_percent, floor(progress * 100).toInt())
