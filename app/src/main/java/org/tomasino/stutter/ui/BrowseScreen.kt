package org.tomasino.stutter.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.OutlinedTextField
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.tomasino.stutter.R
import org.tomasino.stutter.ui.theme.LocalAppStyle

enum class BrowseTab { Saved, FreeBooks, Articles }

/**
 * The one screen for finding something to read, and for choosing whether it is kept. It looks the
 * same in both modes, except that incognito mode has no tab for saved items.
 */
@Composable
fun BrowseScreen(
    incognito: Boolean,
    onIncognitoChange: (Boolean) -> Unit,
    tabs: List<BrowseTab>,
    selected: BrowseTab,
    onSelect: (BrowseTab) -> Unit,
    onOpenEpub: () -> Unit,
    onRead: (String) -> Unit,
    onBack: () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        StyledPage(classicColor = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.systemBarsPadding()) {
                BrowseTopBar(onOpenEpub, onBack)
                ModeSwitch(incognito, onIncognitoChange)
                PasteBox(onRead)
                // Lists are read on a plain surface, not on the pattern of the page.
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.run { if (LocalAppStyle.current == null) background else surface },
                ) { TabbedList(tabs, selected, onSelect, content) }
            }
        }
    }
}

@Composable
private fun TabbedList(
    tabs: List<BrowseTab>,
    selected: BrowseTab,
    onSelect: (BrowseTab) -> Unit,
    content: LazyListScope.() -> Unit,
) {
    Column {
        TabRow(selectedTabIndex = tabs.indexOf(selected).coerceAtLeast(0)) {
            tabs.forEach { tab ->
                Tab(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    text = { Text(tabName(tab), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        // Each tab keeps its own scroll position.
        key(selected) {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), content = content)
        }
    }
}

/** The only place where the mode is chosen, with what it means in one line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitch(incognito: Boolean, onIncognitoChange: (Boolean) -> Unit) {
    val modes = listOf(false, true)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        modes.forEachIndexed { index, mode ->
            SegmentedButton(
                selected = mode == incognito,
                onClick = { if (mode != incognito) onIncognitoChange(mode) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                icon = { Icon(modeIcon(mode), contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text(modeName(mode), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
    Note(stringResource(if (incognito) R.string.text_incognito_help else R.string.text_library_help))
}

/** Asked when incognito mode ends while something is open. Dismissing it stays in incognito mode. */
@Composable
fun KeepDialog(name: String, onKeep: () -> Unit, onDiscard: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.keep_dialog_title)) },
        text = { Text(name, maxLines = 3, overflow = TextOverflow.Ellipsis) },
        confirmButton = { TextButton(onClick = onKeep) { Text(stringResource(R.string.action_keep)) } },
        dismissButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.action_discard)) } },
    )
}

/** Everything that is added by hand starts here: pasted text, or the address of a page. */
@Composable
private fun PasteBox(onRead: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    // Polled, because Android has no listener for other apps' clipboard changes.
    var canPaste by remember { mutableStateOf(false) }
    LaunchedEffect(clipboard) {
        while (isActive) {
            canPaste = clipboard.getText()?.text?.isNotBlank() == true
            delay(500)
        }
    }
    val read = {
        if (text.isNotBlank()) {
            onRead(text)
            text = ""
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.label_text_or_url)) },
            maxLines = 3,
            trailingIcon = {
                if (text.isNotEmpty()) {
                    IconButton(onClick = { text = "" }) {
                        Icon(Icons.Filled.Clear, stringResource(R.string.action_clear_input_text))
                    }
                } else {
                    IconButton(
                        enabled = canPaste,
                        onClick = { clipboard.getText()?.text?.takeIf { it.isNotBlank() }?.let { text = it } },
                    ) {
                        Icon(Icons.Filled.ContentPaste, stringResource(R.string.action_paste_from_clipboard))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { read() }),
            modifier = Modifier.weight(1f),
        )
        AppButton(onClick = read, enabled = text.isNotBlank()) { Text(stringResource(R.string.action_read)) }
    }
}

@Composable
private fun tabName(tab: BrowseTab) = stringResource(
    when (tab) {
        BrowseTab.Saved -> R.string.tab_saved
        BrowseTab.FreeBooks -> R.string.tab_free_books
        BrowseTab.Articles -> R.string.articles_title
    },
)

@Composable
private fun BrowseTopBar(onOpenEpub: () -> Unit, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back))
        }
        Text(
            text = stringResource(R.string.action_open),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        AppButton(onClick = onOpenEpub) { Text(stringResource(R.string.action_open_epub)) }
    }
}
