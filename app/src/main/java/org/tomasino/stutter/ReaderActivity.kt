package org.tomasino.stutter

import android.os.Bundle
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.tomasino.stutter.reader.ReaderView
import org.tomasino.stutter.settings.PlaybackOptions
import org.tomasino.stutter.ui.theme.StutterAndroidTheme
import kotlin.math.roundToInt
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import org.tomasino.stutter.reader.OpenRequest
import org.tomasino.stutter.reader.ReaderViewModel
import org.tomasino.stutter.reader.laterChaptersMs
import org.tomasino.stutter.reader.remainingTimesMs
import org.tomasino.stutter.reader.snippet
import org.tomasino.stutter.ui.ContentsSheet
import org.tomasino.stutter.ui.ContentsTab
import org.tomasino.stutter.ui.DocumentCover
import org.tomasino.stutter.ui.DocumentHeading
import org.tomasino.stutter.ui.DocumentProgressBar
import org.tomasino.stutter.library.Grouping
import org.tomasino.stutter.library.ItemFilter
import org.tomasino.stutter.library.LibraryItem
import org.tomasino.stutter.library.LibraryQuery
import org.tomasino.stutter.library.countByFilter
import org.tomasino.stutter.library.organize
import org.tomasino.stutter.samples.ArticleSource
import org.tomasino.stutter.ui.AddFeedDialog
import org.tomasino.stutter.ui.AppButton
import org.tomasino.stutter.ui.AppIconButton
import org.tomasino.stutter.ui.StyledPage
import org.tomasino.stutter.ui.face
import org.tomasino.stutter.ui.theme.ButtonRole
import org.tomasino.stutter.ui.theme.LocalAppStyle
import org.tomasino.stutter.ui.theme.appStyle
import org.tomasino.stutter.ui.theme.withStyle
import org.tomasino.stutter.ui.ArticleSaving
import org.tomasino.stutter.ui.BrowseScreen
import org.tomasino.stutter.ui.BrowseTab
import org.tomasino.stutter.ui.RemoveFeedDialog
import org.tomasino.stutter.ui.RemoveItemDialog
import org.tomasino.stutter.ui.articlesTab
import org.tomasino.stutter.ui.freeBooksTab
import org.tomasino.stutter.ui.savedTab
import org.tomasino.stutter.ui.ChapterRow
import org.tomasino.stutter.ui.KeepRow
import org.tomasino.stutter.ui.KeepDialog
import org.tomasino.stutter.ui.ModeRow
import org.tomasino.stutter.ui.TimeLeftRow
import org.tomasino.stutter.samples.gutenbergBooksFor
import androidx.compose.ui.platform.LocalConfiguration
import org.tomasino.stutter.ui.MessageDialog
import org.tomasino.stutter.ui.OpeningBookDialog

class ReaderActivity : ComponentActivity() {
    private val viewModel: ReaderViewModel by viewModels()
    private val screenshotThemeOverrideState = mutableStateOf<Boolean?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        screenshotThemeOverrideState.value = extractScreenshotThemeOverride(intent)
        // A recreated activity gets its old intent again, but the view model already handled it.
        if (savedInstanceState == null) openFromIntent(intent)
        setContent {
            val screenshotThemeOverride = screenshotThemeOverrideState.value
            // Nothing is shown until the style is known, or the default one would flash first.
            val stored by viewModel.settings.storedOptions.collectAsState(initial = null)
            val options = stored ?: return@setContent
            StutterAndroidTheme(
                style = appStyle(options.appearance.styleId),
                darkTheme = screenshotThemeOverride ?: isSystemInDarkTheme(),
                dynamicColor = screenshotThemeOverride == null,
            ) {
                ReaderScreen(viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        screenshotThemeOverrideState.value = extractScreenshotThemeOverride(intent)
        openFromIntent(intent)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.controller.onBackground()
    }

    companion object {
        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_SCREENSHOT_DARK_THEME = "extra_screenshot_dark_theme"
        private const val EPUB_TYPE = "application/epub+zip"
    }

    private fun openFromIntent(intent: Intent?) {
        val epub = extractEpub(intent)
        val text = extractText(intent)
        when {
            epub != null -> viewModel.openEpub(epub)
            !text.isNullOrBlank() -> viewModel.open(OpenRequest.Text(text))
        }
    }

    private fun extractEpub(intent: Intent?): Uri? {
        if (intent?.type != EPUB_TYPE) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
    }

    private fun extractText(intent: Intent?): String? {
        if (intent == null) return null
        val explicit = intent.getStringExtra(EXTRA_TEXT)
        if (!explicit.isNullOrBlank()) return explicit
        if (intent.action == Intent.ACTION_SEND) {
            if (intent.type?.startsWith("text/") == true) {
                return intent.getStringExtra(Intent.EXTRA_TEXT)
            }
        }
        return null
    }

    private fun extractScreenshotThemeOverride(intent: Intent?): Boolean? {
        if (intent == null) return null
        if (!intent.hasExtra(EXTRA_SCREENSHOT_DARK_THEME)) return null
        return intent.getBooleanExtra(EXTRA_SCREENSHOT_DARK_THEME, false)
    }
}

@Composable
private fun ReaderScreen(viewModel: ReaderViewModel) {
    val repository = viewModel.settings
    val controller = viewModel.controller
    val session = controller.session
    val style = LocalAppStyle.current
    val storedOptions by repository.options.collectAsState()
    val options = remember(storedOptions, style) {
        storedOptions.copy(appearance = storedOptions.appearance.withStyle(style))
    }
    val isSettingsLoaded by repository.isLoaded.collectAsState()
    val uiState by controller.state.collectAsState()
    val reading by session.state.collectAsState()
    val libraryItems by viewModel.library.items.collectAsState()
    val userFeeds by viewModel.feeds.feeds.collectAsState()
    val scope = rememberCoroutineScope()
    val isDarkTheme = isSystemInDarkTheme()
    val context = LocalContext.current


    LaunchedEffect(isSettingsLoaded, isDarkTheme) {
        if (isSettingsLoaded) {
            repository.ensureInitialColorReset(storedOptions.appearance, isDarkTheme)
        }
    }

    val document = reading.document
    val tokens = reading.tokens
    val currentIndex = reading.tokenIndex
    var openContentsTab by rememberSaveable { mutableStateOf<ContentsTab?>(null) }
    val epubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::openEpub)
    }
    val pickEpub = {
        // Some file providers do not know the EPUB type. The parser rejects anything else.
        epubPicker.launch(arrayOf("application/epub+zip", "application/octet-stream"))
    }

    val current = tokens.getOrNull(currentIndex)
    val next = tokens.getOrNull(currentIndex + 1)
    val buttonContainerColor = Color(options.appearance.buttonBackgroundColor)
    val buttonContentColor = Color(options.appearance.buttonTextColor)
    val buttonColors = ButtonDefaults.buttonColors(
        containerColor = buttonContainerColor,
        contentColor = buttonContentColor,
        disabledContainerColor = buttonContainerColor.copy(alpha = 0.4f),
        disabledContentColor = buttonContentColor.copy(alpha = 0.4f),
    )
    val progress = tokenIndexToFraction(currentIndex, tokens.size)
    val paragraphBoundaryPositions = remember(tokens) {
        if (tokens.isEmpty()) {
            emptyList()
        } else {
            tokens.mapIndexedNotNull { index, token ->
                if (token.isParagraphEnd && index < tokens.lastIndex) {
                    (index + 1).toFloat() / tokens.size.toFloat()
                } else {
                    null
                }
            }
        }
    }

    val isPlaybackActive = reading.isPlaying
    // Everything but the text fades while reading. Read while drawing, so that the fade itself does
    // not recompose the screen.
    val isDimmed = isPlaybackActive && options.textHandling.dimUiDuringPlayback
    val chromeAlpha = animateFloatAsState(if (isDimmed) DIMMED_ALPHA else 1f, tween(FADE_MS), label = "chrome")
    val coverAlpha = animateFloatAsState(if (isDimmed) DIMMED_COVER_ALPHA else 1f, tween(FADE_MS), label = "cover")
    val chromeFade = Modifier.graphicsLayer { alpha = chromeAlpha.value }
    val coverFade = Modifier.graphicsLayer { alpha = coverAlpha.value }
    val view = LocalView.current

    DisposableEffect(view, isPlaybackActive) {
        val previousKeepScreenOn = view.keepScreenOn
        view.keepScreenOn = previousKeepScreenOn || isPlaybackActive
        onDispose {
            view.keepScreenOn = previousKeepScreenOn
        }
    }

    val pageDimming = animateFloatAsState(if (isDimmed) 1f else 0f, tween(FADE_MS), label = "page")

    StyledPage(classicColor = Color(options.appearance.backgroundColor), dimming = { pageDimming.value }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(WindowInsets.systemBars.asPaddingValues())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(chromeFade)
                    .animateContentSize(),
                shape = RoundedCornerShape(16.dp),
                color = if (style == null) MaterialTheme.colorScheme.surface else Color.Transparent,
                contentColor = MaterialTheme.colorScheme.run { if (style == null) onSurface else onBackground },
            ) {
                Column(
                    modifier = Modifier.padding(if (style == null) 12.dp else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ModeRow(
                        incognito = uiState.incognito,
                        enabled = !isPlaybackActive,
                        colors = buttonColors,
                        onBrowse = controller::showBrowse,
                    )
                    document?.title?.let { DocumentHeading(title = it, progress = reading.progress) }
                    KeepRow(
                        colors = buttonColors,
                        canBookmark = document?.itemId != null,
                        canSave = uiState.canSave,
                        onAddBookmark = {
                            if (controller.addBookmark()) {
                                Toast.makeText(context, R.string.status_bookmark_added, Toast.LENGTH_SHORT).show()
                            }
                        },
                        onShowBookmarks = { openContentsTab = ContentsTab.Bookmarks },
                        onSave = controller::saveToLibrary,
                    )
                }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // The area stays bright while reading, only its border fades.
                    .then(if (style == null) Modifier else Modifier.face(style.readingArea) { chromeAlpha.value }),
            ) {
                val density = LocalDensity.current
                val wordHeight = with(density) {
                    (options.appearance.baseTextSizeSp * options.appearance.centerScale).sp.toPx()
                } * WORD_HEIGHT_RATIO
                val areaHeight = constraints.maxHeight.toFloat()
                val wantsCover = options.reading.showCover && document?.cover != null
                val layout = wordLayout(
                    areaHeight = areaHeight,
                    wordHeight = wordHeight,
                    gap = with(density) { COVER_GAP.toPx() },
                    minCoverHeight = with(density) { MIN_COVER_HEIGHT.toPx() },
                    showCover = wantsCover,
                )
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context -> ReaderView(context) },
                    update = { view ->
                        view.setAppearance(options.appearance)
                        view.setShowFlankers(options.textHandling.showFlankers)
                        view.setLanguageTag(session.languageTag)
                        view.setCenterY(layout.wordCenter)
                        if (current != null) {
                            view.setWord(current.text, next?.text)
                        } else {
                            view.setWord("", null)
                        }
                    },
                )
                if (wantsCover && layout.coverHeight > 0f && document != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = COVER_GAP)
                            .height(with(density) { layout.coverHeight.toDp() })
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        DocumentCover(document = document, modifier = Modifier.fillMaxHeight().then(coverFade))
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(chromeFade)
                    .height(20.dp),
            ) {
                Slider(
                    value = progress,
                    onValueChange = { fraction ->
                        if (tokens.isEmpty()) return@Slider
                        val targetIndex = fractionToTokenIndex(fraction, tokens.size)
                        if (targetIndex != currentIndex) {
                            session.seekToToken(targetIndex)
                        }
                    },
                    valueRange = 0f..1f,
                    enabled = tokens.isNotEmpty(),
                    colors = SliderDefaults.colors(
                        activeTrackColor = Color(options.appearance.centerColor),
                        inactiveTrackColor = Color(options.appearance.remainderColor).copy(alpha = 0.25f),
                        thumbColor = buttonContentColor,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxSize()
                        .padding(horizontal = 10.dp)
                        .clipToBounds(),
                ) {
                    val centerY = size.height / 2f
                    val tickHeightPx = 4f
                    paragraphBoundaryPositions.forEach { fraction ->
                        val x = size.width * fraction.coerceIn(0f, 1f)
                        drawLine(
                            color = Color(options.appearance.remainderColor).copy(alpha = 0.75f),
                            start = Offset(x, centerY - (tickHeightPx / 2f)),
                            end = Offset(x, centerY + (tickHeightPx / 2f)),
                            strokeWidth = 1.dp.toPx(),
                        )
                    }
                }
            }
            if (options.reading.showTimeLeft && document != null && tokens.isNotEmpty()) {
                val remaining = remember(tokens, options.playback) { remainingTimesMs(tokens, options.playback) }
                val laterMs = remember(reading.chapterTimings, reading.chapterIndex, options.playback) {
                    laterChaptersMs(
                        timings = reading.chapterTimings,
                        chapterIndex = reading.chapterIndex,
                        chapterCount = document.chapters.size,
                        options = options.playback,
                    )
                }
                val chapterMs = remaining[currentIndex.coerceIn(remaining.indices)]
                TimeLeftRow(
                    chapterMs = chapterMs,
                    bookMs = laterMs?.let { chapterMs + it },
                    hasChapters = document.chapters.size > 1,
                    color = if (style == null) {
                        Color(contrastTextColor(options.appearance.backgroundColor))
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                    modifier = chromeFade,
                )
            }
            if (document != null && document.chapters.size > 1) {
                ChapterRow(
                    chapters = document.chapters,
                    chapterIndex = reading.chapterIndex,
                    colors = buttonColors,
                    onPrevious = session::previousChapter,
                    onNext = session::nextChapter,
                    onShowContents = { openContentsTab = ContentsTab.Chapters },
                    modifier = chromeFade,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(96.dp).then(chromeFade),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconButton(
                    role = ButtonRole.Restart,
                    onClick = { session.restartChapter() },
                    modifier = Modifier.size(40.dp),
                    colors = buttonColors,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Replay,
                        contentDescription = stringResource(R.string.action_restart),
                    )
                }
                AppButton(onClick = { session.skipBack() }, role = ButtonRole.Skip, colors = buttonColors) {
                    Icon(
                        imageVector = Icons.Filled.FastRewind,
                        contentDescription = stringResource(R.string.action_skip_back),
                    )
                }
                AppIconButton(
                    modifier = Modifier.size(72.dp),
                    role = ButtonRole.Play,
                    onClick = session::togglePlay,
                    colors = buttonColors,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    if (isPlaybackActive) {
                        Icon(
                            imageVector = Icons.Filled.Pause,
                            contentDescription = stringResource(R.string.action_pause),
                            modifier = Modifier.size(48.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.action_play),
                            modifier = Modifier.size(48.dp),
                        )
                    }
                }
                AppButton(onClick = { session.skipForward() }, role = ButtonRole.Skip, colors = buttonColors) {
                    Icon(
                        imageVector = Icons.Filled.FastForward,
                        contentDescription = stringResource(R.string.action_skip_forward),
                    )
                }
                AppIconButton(
                    role = ButtonRole.Settings,
                    onClick = {
                        context.startActivity(Intent(context, MainActivity::class.java))
                    },
                    colors = buttonColors,
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.action_open_settings),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().then(chromeFade),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .then(
                            if (style == null) {
                                Modifier.background(buttonContainerColor, RoundedCornerShape(16.dp))
                            } else {
                                Modifier.face(style.readingArea)
                            },
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.label_wpm),
                            color = buttonContentColor,
                        )
                        Text(
                            options.playback.wpm.toString(),
                            color = buttonContentColor,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AppIconButton(
                            onClick = {
                                val nextWpm = (options.playback.wpm - WPM_STEP)
                                    .coerceIn(PlaybackOptions.MIN_WPM, PlaybackOptions.MAX_WPM)
                                scope.launch {
                                    repository.setPlaybackOptions(
                                        options.playback.copy(wpm = nextWpm)
                                    )
                                }
                            },
                            enabled = options.playback.wpm > PlaybackOptions.MIN_WPM,
                            colors = buttonColors,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Remove,
                                contentDescription = stringResource(R.string.action_decrease_wpm),
                            )
                        }
                        Slider(
                            value = options.playback.wpm.toFloat(),
                            onValueChange = { newValue ->
                                val snappedWpm = snapWpmToStep(newValue)
                                scope.launch {
                                    repository.setPlaybackOptions(
                                        options.playback.copy(wpm = snappedWpm)
                                    )
                                }
                            },
                            valueRange = PlaybackOptions.MIN_WPM.toFloat()..PlaybackOptions.MAX_WPM.toFloat(),
                            steps = ((PlaybackOptions.MAX_WPM - PlaybackOptions.MIN_WPM) / WPM_STEP) - 1,
                            colors = SliderDefaults.colors(
                                activeTrackColor = buttonContentColor,
                                inactiveTrackColor = buttonContentColor.copy(alpha = 0.35f),
                                thumbColor = buttonContentColor,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        AppIconButton(
                            onClick = {
                                val nextWpm = (options.playback.wpm + WPM_STEP)
                                    .coerceIn(PlaybackOptions.MIN_WPM, PlaybackOptions.MAX_WPM)
                                scope.launch {
                                    repository.setPlaybackOptions(
                                        options.playback.copy(wpm = nextWpm)
                                    )
                                }
                            },
                            enabled = options.playback.wpm < PlaybackOptions.MAX_WPM,
                            colors = buttonColors,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.action_increase_wpm),
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        if (options.reading.showProgressBar) {
            DocumentProgressBar(
                progress = reading.progress,
                color = Color(options.appearance.centerColor),
                trackColor = Color(options.appearance.remainderColor).copy(alpha = 0.25f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .then(chromeFade),
            )
        }
        if (uiState.isBrowseOpen) {
            Browse(
                viewModel = viewModel,
                libraryItems = libraryItems,
                userFeeds = userFeeds,
                onOpenEpub = pickEpub,
            )
        }
    }

    val contentsTab = openContentsTab
    if (contentsTab != null && document != null) {
        LaunchedEffect(Unit) { session.pause() }
        ContentsSheet(
            chapters = document.chapters,
            currentChapter = reading.chapterIndex,
            initialTab = contentsTab,
            bookmarks = libraryItems.firstOrNull { it.id == document.itemId }?.bookmarks,
            onJump = {
                openContentsTab = null
                session.jumpTo(it)
            },
            onRemoveBookmark = controller::removeBookmark,
            onDismiss = { openContentsTab = null },
        )
    }
    if (uiState.isImporting) OpeningBookDialog()
    uiState.message?.let { MessageDialog(it, onDismiss = controller::dismissMessage) }
}

private fun contrastTextColor(backgroundColor: Int): Int {
    val red = AndroidColor.red(backgroundColor) / 255.0
    val green = AndroidColor.green(backgroundColor) / 255.0
    val blue = AndroidColor.blue(backgroundColor) / 255.0
    val linearRed = if (red <= 0.03928) red / 12.92 else Math.pow((red + 0.055) / 1.055, 2.4)
    val linearGreen = if (green <= 0.03928) green / 12.92 else Math.pow((green + 0.055) / 1.055, 2.4)
    val linearBlue = if (blue <= 0.03928) blue / 12.92 else Math.pow((blue + 0.055) / 1.055, 2.4)
    val luminance = 0.2126 * linearRed + 0.7152 * linearGreen + 0.0722 * linearBlue
    return if (luminance > 0.5) AndroidColor.BLACK else AndroidColor.WHITE
}

private fun snapWpmToStep(value: Float): Int {
    val stepOffset = ((value - PlaybackOptions.MIN_WPM) / WPM_STEP.toFloat()).roundToInt()
    val snapped = PlaybackOptions.MIN_WPM + (stepOffset * WPM_STEP)
    return snapped.coerceIn(PlaybackOptions.MIN_WPM, PlaybackOptions.MAX_WPM)
}

private fun tokenIndexToFraction(index: Int, totalTokens: Int): Float {
    if (totalTokens <= 1) return 0f
    val clampedIndex = index.coerceIn(0, totalTokens - 1)
    return clampedIndex.toFloat() / (totalTokens - 1).toFloat()
}

private fun fractionToTokenIndex(fraction: Float, totalTokens: Int): Int {
    if (totalTokens <= 1) return 0
    val clamped = fraction.coerceIn(0f, 1f)
    return (clamped * (totalTokens - 1).toFloat()).roundToInt()
}

private const val WPM_STEP = 25
private const val FADE_MS = 400
private const val DIMMED_ALPHA = 0.22f
/** Covers are often bright and sit right above the word. */
private const val DIMMED_COVER_ALPHA = 0.12f
private val MIN_COVER_HEIGHT = 72.dp
private val COVER_GAP = 16.dp

/** The height of a word, as a share of its text size, for common fonts (ascent plus descent). */
private const val WORD_HEIGHT_RATIO = 1.2f

/** [coverHeight] is 0 when there is no cover or no room for one. Both are in pixels from the area's top. */
internal data class WordLayout(val coverHeight: Float, val wordCenter: Float)

/**
 * With a cover, it takes the top part of the word area and the word sits in the middle of the
 * space between the cover and the bottom of the area. Without one, the word is in the middle.
 */
internal fun wordLayout(
    areaHeight: Float,
    wordHeight: Float,
    gap: Float,
    minCoverHeight: Float,
    showCover: Boolean,
): WordLayout {
    val centred = WordLayout(coverHeight = 0f, wordCenter = areaHeight / 2)
    if (!showCover) return centred
    // The cover gets what is left after keeping room for the word with a gap above and below it.
    val coverHeight = minOf(areaHeight * COVER_SHARE, areaHeight - gap * 3 - wordHeight * 2)
    if (coverHeight < minCoverHeight) return centred
    val coverBottom = gap + coverHeight
    return WordLayout(coverHeight = coverHeight, wordCenter = coverBottom + (areaHeight - coverBottom) / 2)
}

/** The largest share of the word area the cover may take. */
private const val COVER_SHARE = 0.5f

/** Connects the browse screen to the controller. In incognito mode it offers no way to save. */
@Composable
private fun Browse(
    viewModel: ReaderViewModel,
    libraryItems: List<LibraryItem>,
    userFeeds: List<ArticleSource>,
    onOpenEpub: () -> Unit,
) {
    val controller = viewModel.controller
    val uiState by controller.state.collectAsState()
    val incognito = uiState.incognito
    var tab by rememberSaveable { mutableStateOf(BrowseTab.Saved) }
    val options by viewModel.settings.options.collectAsState()
    val scope = rememberCoroutineScope()
    // Filter and grouping last across restarts; the search lasts only while the app is open.
    val filter = ItemFilter.entries.firstOrNull { it.name == options.reading.libraryFilter } ?: ItemFilter.All
    val grouping = Grouping.entries.firstOrNull { it.name == options.reading.libraryGrouping } ?: Grouping.Recent
    var search by rememberSaveable { mutableStateOf("") }
    var itemToRemove by remember { mutableStateOf<LibraryItem?>(null) }
    var feedToRemove by remember { mutableStateOf<ArticleSource?>(null) }

    val query = LibraryQuery(filter, grouping, search)
    val groups = remember(libraryItems, query) { organize(libraryItems, query) }
    // Empty in incognito mode, so that the marks do not reveal what the library holds.
    val savedSourceIds = remember(libraryItems, incognito) {
        if (incognito) emptySet() else libraryItems.mapNotNull { it.sourceId }.toSet()
    }
    val shownTab = if (incognito && tab == BrowseTab.Saved) BrowseTab.Articles else tab
    var isAskingToKeep by rememberSaveable { mutableStateOf(false) }
    val setIncognito = { value: Boolean -> scope.launch { viewModel.settings.setIncognito(value) } }
    val samples = gutenbergBooksFor(LocalConfiguration.current.locales[0].toLanguageTag(), viewModel.gutenbergBooks)

    BrowseScreen(
        incognito = incognito,
        onIncognitoChange = { if (!it && uiState.hasUnsaved) isAskingToKeep = true else setIncognito(it) },
        tabs = if (incognito) BrowseTab.entries - BrowseTab.Saved else BrowseTab.entries,
        selected = shownTab,
        onSelect = { tab = it },
        onOpenEpub = onOpenEpub,
        onRead = controller::openTextOrUrl,
        onBack = controller::hideBrowse,
    ) {
        when (shownTab) {
            BrowseTab.Saved -> savedTab(
                hasItems = libraryItems.isNotEmpty(),
                groups = groups,
                counts = countByFilter(libraryItems),
                query = query,
                onQueryChange = {
                    search = it.search
                    if (it.filter != filter || it.grouping != grouping) {
                        scope.launch { viewModel.settings.setLibraryView(it.filter.name, it.grouping.name) }
                    }
                },
                onOpen = controller::openItem,
                onRemove = { itemToRemove = it },
            )
            BrowseTab.FreeBooks -> freeBooksTab(
                samples = samples,
                savedSourceIds = savedSourceIds,
                download = uiState.download,
                onOpenSample = controller::openGutenbergBook,
                onCancelDownload = controller::cancelDownload,
            )
            BrowseTab.Articles -> articlesTab(
                sources = ArticleSource.BUILT_IN + if (incognito) emptyList() else userFeeds,
                articles = uiState.articles,
                saving = if (incognito) null else ArticleSaving(savedSourceIds, uiState.savingArticles, controller::saveArticle, controller::saveArticles),
                onLoad = controller::loadArticles,
                onOpen = controller::openArticle,
                onAddFeed = if (incognito) null else controller::showFeedDialog,
                onRemoveFeed = { feedToRemove = it },
            )
        }
    }

    if (isAskingToKeep) {
        val reading by controller.session.state.collectAsState()
        val leave = { keep: Boolean ->
            isAskingToKeep = false
            controller.leaveIncognito(keep)
            setIncognito(false)
        }
        KeepDialog(
            name = reading.document?.title ?: snippet(reading.tokens, 0),
            onKeep = { leave(true) },
            onDiscard = { leave(false) },
            onDismiss = { isAskingToKeep = false },
        )
    }
    itemToRemove?.let { item ->
        RemoveItemDialog(
            item = item,
            onConfirm = {
                itemToRemove = null
                controller.deleteItem(item.id)
            },
            onDismiss = { itemToRemove = null },
        )
    }
    feedToRemove?.let { source ->
        RemoveFeedDialog(
            source = source,
            onConfirm = {
                feedToRemove = null
                controller.removeFeed(source)
            },
            onDismiss = { feedToRemove = null },
        )
    }
    uiState.feedDialog?.let { dialog ->
        AddFeedDialog(dialog, onAdd = controller::addFeed, onDismiss = controller::hideFeedDialog)
    }
}
