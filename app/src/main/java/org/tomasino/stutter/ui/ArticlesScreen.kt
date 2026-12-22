package org.tomasino.stutter.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.tomasino.stutter.R
import org.tomasino.stutter.reader.ArticlesState
import org.tomasino.stutter.reader.FeedDialog
import org.tomasino.stutter.samples.Article
import org.tomasino.stutter.samples.ArticleSource

/** Saving is offered only in library mode, where [savedSourceIds] and [saving] mean something. */
class ArticleSaving(
    val savedSourceIds: Set<String>,
    val saving: Set<String>,
    val onSave: (Article, ArticleSource) -> Unit,
    val onSaveAll: (List<Article>, ArticleSource) -> Unit,
)

/** Article lists, one section per source. Each source is contacted only after its own Load button. */
fun LazyListScope.articlesTab(
    sources: List<ArticleSource>,
    articles: Map<String, ArticlesState>,
    saving: ArticleSaving?,
    onLoad: (ArticleSource) -> Unit,
    onOpen: (Article, ArticleSource) -> Unit,
    onAddFeed: (() -> Unit)?,
    onRemoveFeed: (ArticleSource) -> Unit,
) {
    item {
        Note(stringResource(R.string.articles_note))
        if (saving != null) Note(stringResource(R.string.articles_save_note))
    }
    sources.forEach { source ->
        val state = articles[source.id]
        item(key = "source:${source.id}") {
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            val unsaved = (state as? ArticlesState.Loaded)?.articles.orEmpty().filter { article ->
                saving != null && article.sourceId !in saving.savedSourceIds && article.sourceId !in saving.saving
            }
            SourceHeader(
                source = source,
                state = state,
                onLoad = { onLoad(source) },
                onSaveAll = if (saving != null && unsaved.isNotEmpty()) ({ saving.onSaveAll(unsaved, source) }) else null,
                onRemove = { onRemoveFeed(source) },
            )
        }
        if (state is ArticlesState.Loaded) {
            items(state.articles, key = { "${source.id}:${it.sourceId}" }) { article ->
                ArticleRow(article, source, saving, onOpen = { onOpen(article, source) })
            }
        }
    }
    if (onAddFeed != null) {
        item {
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            AppButton(colors = ButtonDefaults.filledTonalButtonColors(), onClick = onAddFeed, modifier = Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Filled.Add, null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.action_add_feed), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun SourceHeader(
    source: ArticleSource,
    state: ArticlesState?,
    onLoad: () -> Unit,
    onSaveAll: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = source.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = source.feedHost,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state == null || state == ArticlesState.Failed) {
                AppButton(onClick = onLoad) {
                    Text(stringResource(if (state == null) R.string.action_load else R.string.action_retry))
                }
            }
            if (onSaveAll != null) {
                AppButton(colors = ButtonDefaults.filledTonalButtonColors(), onClick = onSaveAll) {
                    Icon(Icons.Filled.Download, null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.action_save_all), modifier = Modifier.padding(start = 6.dp))
                }
            }
            if (source.isUserFeed) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Delete, stringResource(R.string.action_remove_item, source.title))
                }
            }
        }
        if (state == ArticlesState.Loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        if (state == ArticlesState.Failed) {
            Text(stringResource(R.string.articles_failed), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ArticleRow(article: Article, source: ArticleSource, saving: ArticleSaving?, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            TitleAndAuthor(article.title, article.site.ifEmpty { null })
        }
        if (saving != null) {
            when (article.sourceId) {
                in saving.savedSourceIds -> Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.DownloadDone, stringResource(R.string.label_article_saved, article.title))
                }
                in saving.saving -> Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                }
                else -> IconButton(onClick = { saving.onSave(article, source) }) {
                    Icon(Icons.Filled.Download, stringResource(R.string.action_save_article, article.title))
                }
            }
        }
    }
}

@Composable
fun AddFeedDialog(dialog: FeedDialog, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    val submit = { if (address.isNotBlank()) onAdd(address) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.feed_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text(stringResource(R.string.feed_dialog_label)) },
                    singleLine = true,
                    enabled = !dialog.isChecking,
                    isError = dialog.notFound,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
                if (dialog.isChecking) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (dialog.notFound) {
                    Text(stringResource(R.string.feed_not_found), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = !dialog.isChecking && address.isNotBlank()) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) } },
    )
}

@Composable
fun RemoveFeedDialog(source: ArticleSource, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmRemoveDialog(
        title = stringResource(R.string.feed_remove_title),
        message = stringResource(R.string.feed_remove_message, source.title),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
