package org.tomasino.stutter.ui.theme

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import org.tomasino.stutter.R
import org.tomasino.stutter.settings.AppearanceOptions
import org.tomasino.stutter.settings.STYLE_CLASSIC

/** What a button is for. A style may give each its own color. */
enum class ButtonRole { Normal, Restart, Skip, Play, Settings }

enum class PagePattern { Grid, Waves, Dots }

/** A surface colored from [top] to [bottom]: with a hard edge in the middle if [isSplit], else blended. */
class Face(
    val top: Color,
    val bottom: Color,
    val content: Color,
    val shape: Shape,
    val border: BorderStroke? = null,
    val isSplit: Boolean = false,
    /** Molded plastic: a light upper rim, and a dark lower edge. */
    val isToy: Boolean = false,
    /** A light halo around the shape. */
    val hasGlow: Boolean = false,
)

/**
 * A complete look for the app, inspired by handheld consoles. All of it is drawn here: no logos,
 * characters or artwork from any console or game. The classic style is the absence of one, which
 * leaves Material and the user's own colors.
 */
class AppStyle(
    val id: String,
    @StringRes val label: Int,
    val isDark: Boolean,
    val colors: ColorScheme,
    val pageTop: Color,
    val pageBottom: Color,
    val pattern: PagePattern,
    val patternColor: Color,
    /** How much the page darkens while reading. */
    val dimming: Float,
    val titleBar: Face,
    val readingArea: Face,
    val centerLetter: Color,
    val flanker: Color,
    val button: (ButtonRole) -> Face,
)

/** Null in the classic style. */
val LocalAppStyle = staticCompositionLocalOf<AppStyle?> { null }

/** Null for the classic style. An unknown id, for example from a newer version, gives the first style. */
fun appStyle(id: String): AppStyle? =
    if (id == STYLE_CLASSIC) null else APP_STYLES.firstOrNull { it.id == id } ?: APP_STYLES.first()

/** The style's colors in place of the user's, which stay stored for the classic style. */
fun AppearanceOptions.withStyle(style: AppStyle?): AppearanceOptions = if (style == null) {
    this
} else {
    copy(
        backgroundColor = Color.Transparent.toArgb(),
        leftColor = style.readingArea.content.toArgb(),
        centerColor = style.centerLetter.toArgb(),
        remainderColor = style.readingArea.content.toArgb(),
        flankerColor = style.flanker.toArgb(),
        buttonBackgroundColor = style.button(ButtonRole.Normal).bottom.toArgb(),
        buttonTextColor = style.button(ButtonRole.Normal).content.toArgb(),
    )
}

private fun colors(
    isDark: Boolean,
    accent: Color,
    onAccent: Color,
    page: Color,
    onPage: Color,
    surface: Color,
    onSurface: Color,
    raisedSurface: Color,
    quiet: Color,
    outline: Color,
): ColorScheme {
    val selected = lerp(surface, accent, 0.28f)
    return (if (isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = selected,
        onPrimaryContainer = onSurface,
        secondary = accent,
        onSecondary = onAccent,
        secondaryContainer = selected,
        onSecondaryContainer = onSurface,
        tertiary = accent,
        onTertiary = onAccent,
        background = page,
        onBackground = onPage,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = raisedSurface,
        onSurfaceVariant = quiet,
        surfaceTint = accent,
        outline = outline,
        outlineVariant = lerp(surface, outline, 0.5f),
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface,
        surfaceContainerHighest = raisedSurface,
    )
}

private val TouchGrid = AppStyle(
    id = "touch-grid",
    label = R.string.style_touch_grid,
    isDark = false,
    colors = colors(
        isDark = false,
        accent = Color(0xFF3F6088),
        onAccent = Color.White,
        page = Color(0xFFF3F5F7),
        onPage = Color(0xFF222B33),
        surface = Color.White,
        onSurface = Color(0xFF222B33),
        raisedSurface = Color(0xFFDCE3EA),
        quiet = Color(0xFF4A5865),
        outline = Color(0xFF7C8894),
    ),
    pageTop = Color(0xFFF3F5F7),
    pageBottom = Color(0xFFE9EDF1),
    pattern = PagePattern.Grid,
    patternColor = Color(0xFFD3D9DF),
    dimming = 0.35f,
    titleBar = Face(Color(0xFF55779E), Color(0xFF3F6088), Color.White, RoundedCornerShape(4.dp)),
    readingArea = Face(
        Color.White, Color.White, Color(0xFF222B33), RoundedCornerShape(4.dp), BorderStroke(2.dp, Color(0xFF8A96A3)),
    ),
    centerLetter = Color(0xFFC9480A),
    flanker = Color(0xFF7C8894),
    button = { role ->
        if (role == ButtonRole.Play) {
            Face(
                Color(0xFFFFB368), Color(0xFFEE7C17), Color(0xFF3A1A00), RoundedCornerShape(4.dp),
                BorderStroke(2.dp, Color(0xFF7C8894)), isSplit = true,
            )
        } else {
            Face(
                Color.White, Color(0xFFDCE3EA), Color(0xFF33414F), RoundedCornerShape(4.dp),
                BorderStroke(2.dp, Color(0xFF7C8894)), isSplit = true,
            )
        }
    },
)

private val TouchGridNight = AppStyle(
    id = "touch-grid-night",
    label = R.string.style_touch_grid_night,
    isDark = true,
    colors = colors(
        isDark = true,
        accent = Color(0xFF9DBCE0),
        onAccent = Color(0xFF0E1C2C),
        page = Color(0xFF14181D),
        onPage = Color(0xFFE3EAF1),
        surface = Color(0xFF1B2127),
        onSurface = Color(0xFFE3EAF1),
        raisedSurface = Color(0xFF2C353F),
        quiet = Color(0xFFAFBCC9),
        outline = Color(0xFF6F7F8F),
    ),
    pageTop = Color(0xFF171C22),
    pageBottom = Color(0xFF101418),
    pattern = PagePattern.Grid,
    patternColor = Color(0xFF242B33),
    dimming = 0.4f,
    titleBar = Face(Color(0xFF3F5E83), Color(0xFF2D4766), Color.White, RoundedCornerShape(4.dp)),
    readingArea = Face(
        Color(0xFF0B0E11), Color(0xFF0B0E11), Color(0xFFF0F4F8), RoundedCornerShape(4.dp),
        BorderStroke(2.dp, Color(0xFF5D6C7B)),
    ),
    centerLetter = Color(0xFFFF8A3D),
    flanker = Color(0xFF8492A0),
    button = { role ->
        if (role == ButtonRole.Play) {
            Face(
                Color(0xFFFFB368), Color(0xFFEE7C17), Color(0xFF3A1A00), RoundedCornerShape(4.dp),
                BorderStroke(2.dp, Color(0xFF5D6C7B)), isSplit = true,
            )
        } else {
            Face(
                Color(0xFF414D5A), Color(0xFF2C353F), Color(0xFFE3EAF1), RoundedCornerShape(4.dp),
                BorderStroke(2.dp, Color(0xFF6F7F8F)), isSplit = true,
            )
        }
    },
)

private val Wave = AppStyle(
    id = "wave",
    label = R.string.style_wave,
    isDark = true,
    colors = colors(
        isDark = true,
        accent = Color(0xFFFFE27A),
        onAccent = Color(0xFF2A2200),
        page = Color(0xFF071F57),
        onPage = Color.White,
        surface = Color(0xFF0B2560),
        onSurface = Color.White,
        raisedSurface = Color(0xFF1B3B80),
        quiet = Color(0xFFD5E2F8),
        outline = Color(0xFF8FB0E6),
    ),
    pageTop = Color(0xFF071F57),
    pageBottom = Color(0xFF2B5FAE),
    pattern = PagePattern.Waves,
    patternColor = Color.White.copy(alpha = 0.13f),
    dimming = 0.45f,
    titleBar = Face(Color.Transparent, Color.Transparent, Color.White, RoundedCornerShape(4.dp)),
    readingArea = Face(
        Color(0x66030D28), Color(0x66030D28), Color.White, RoundedCornerShape(8.dp),
    ),
    centerLetter = Color(0xFFFFE27A),
    flanker = Color(0xFFB9CBEB),
    // The outline is what makes these look like buttons: icons alone would not.
    button = { role ->
        val fill = Color.White.copy(alpha = 0.12f)
        if (role == ButtonRole.Play) {
            Face(fill, fill, Color.White, CircleShape, BorderStroke(2.dp, Color.White), hasGlow = true)
        } else {
            Face(fill, fill, Color.White, CircleShape, BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)))
        }
    },
)

private fun toy(color: Long, content: Color, shape: Shape = RoundedCornerShape(14.dp)) =
    Face(Color(color), Color(color), content, shape, isToy = true)

private val ToyBox = AppStyle(
    id = "toy-box",
    label = R.string.style_toy_box,
    isDark = false,
    colors = colors(
        isDark = false,
        accent = Color(0xFFC4211A),
        onAccent = Color.White,
        page = Color(0xFF5BB8F0),
        onPage = Color(0xFF14222C),
        surface = Color(0xFFFFF9E6),
        onSurface = Color(0xFF2B2B2B),
        raisedSurface = Color(0xFFFFE9A3),
        quiet = Color(0xFF33393D),
        outline = Color(0xFF6B5A2A),
    ),
    pageTop = Color(0xFF5BB8F0),
    pageBottom = Color(0xFF4AAEEA),
    pattern = PagePattern.Dots,
    patternColor = Color.White.copy(alpha = 0.25f),
    dimming = 0.55f,
    titleBar = toy(0xFFD0231B, Color.White, RoundedCornerShape(12.dp)),
    readingArea = Face(
        Color(0xFFFFF9E6), Color(0xFFFFF9E6), Color(0xFF2B2B2B), RoundedCornerShape(16.dp),
        BorderStroke(5.dp, Color(0xFFF5B70A)),
    ),
    centerLetter = Color(0xFFCF1C1C),
    flanker = Color(0xFF7D7460),
    button = { role ->
        when (role) {
            ButtonRole.Normal, ButtonRole.Settings -> toy(0xFFF9C80E, Color(0xFF4A2C00))
            ButtonRole.Restart -> toy(0xFF2A73D2, Color.White)
            ButtonRole.Skip -> toy(0xFF27873A, Color.White)
            ButtonRole.Play -> toy(0xFFD8281F, Color.White, CircleShape)
        }
    },
)

/** The first one is the default. */
val APP_STYLES = listOf(TouchGrid, TouchGridNight, Wave, ToyBox)
