package org.tomasino.stutter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.tomasino.stutter.R
import org.tomasino.stutter.settings.STYLE_CLASSIC
import org.tomasino.stutter.ui.theme.APP_STYLES
import org.tomasino.stutter.ui.theme.AppStyle
import org.tomasino.stutter.ui.theme.ButtonRole
import org.tomasino.stutter.ui.theme.Face
import org.tomasino.stutter.ui.theme.LocalAppStyle
import org.tomasino.stutter.ui.theme.PagePattern
import org.tomasino.stutter.ui.theme.appStyle

/**
 * The background of a whole screen, drawn once in its own layer. [classicColor] is for the classic
 * style. [dimming] goes from 0 to 1 and is read while drawing.
 */
@Composable
fun StyledPage(classicColor: Color, dimming: () -> Float = { 0f }, content: @Composable BoxScope.() -> Unit) {
    val style = LocalAppStyle.current
    Box(modifier = Modifier.fillMaxSize()) {
        if (style == null) {
            Box(modifier = Modifier.fillMaxSize().background(classicColor))
        } else {
            Box(modifier = Modifier.fillMaxSize().graphicsLayer().page(style))
            Box(modifier = Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = style.dimming * dimming()) })
        }
        content()
    }
}

internal fun Modifier.page(style: AppStyle) = clipToBounds().drawBehind {
    drawRect(Brush.verticalGradient(listOf(style.pageTop, style.pageBottom)))
    when (style.pattern) {
        PagePattern.Grid -> drawGrid(style.patternColor)
        PagePattern.Dots -> drawDots(style.patternColor)
        PagePattern.Waves -> {
            drawWave(style.patternColor, start = 0.62f, end = 0.50f, bend = 0.16f)
            drawWave(style.patternColor, start = 0.70f, end = 0.64f, bend = -0.14f)
        }
    }
}

private fun DrawScope.drawGrid(color: Color) {
    val step = 14.dp.toPx()
    var x = step
    while (x < size.width) {
        drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.dp.toPx())
        x += step
    }
    var y = step
    while (y < size.height) {
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
        y += step
    }
}

private fun DrawScope.drawDots(color: Color) {
    val step = 28.dp.toPx()
    var y = step / 2
    while (y < size.height + step) {
        var x = step / 2
        while (x < size.width + step) {
            drawCircle(color, radius = 6.dp.toPx(), center = Offset(x, y))
            x += step
        }
        y += step
    }
}

/** A curve across the page, filled downwards. Heights are fractions of the page. */
private fun DrawScope.drawWave(color: Color, start: Float, end: Float, bend: Float) {
    val path = Path().apply {
        moveTo(0f, size.height * start)
        cubicTo(
            size.width * 0.35f, size.height * (start - bend),
            size.width * 0.65f, size.height * (end + bend),
            size.width, size.height * end,
        )
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
    }
    drawPath(path, Brush.verticalGradient(listOf(color, Color.Transparent), startY = size.height * minOf(start, end)))
}

/** Draws [face] as the background. [borderAlpha] is read while drawing. */
fun Modifier.face(face: Face, borderAlpha: () -> Float = { 1f }): Modifier {
    val filled = drawBehind {
        if (face.isToy) {
            drawToy(face)
            return@drawBehind
        }
        if (face.hasGlow) drawGlow(face.content)
        val brush = when {
            face.top == face.bottom -> SolidColor(face.top)
            face.isSplit -> Brush.verticalGradient(0f to face.top, 0.5f to face.top, 0.5f to face.bottom, 1f to face.bottom)
            else -> Brush.verticalGradient(listOf(face.top, face.bottom))
        }
        drawOutline(face.shape.createOutline(size, layoutDirection, this), brush)
    }
    val border = face.border ?: return filled
    return filled.innerBorder(face, border, borderAlpha)
}

/** The border is stroked inside the shape, so that nothing is drawn outside the bounds. */
private fun Modifier.innerBorder(face: Face, border: BorderStroke, alpha: () -> Float) = drawBehind {
    val width = border.width.toPx()
    val inner = Size(size.width - width, size.height - width)
    if (inner.width <= 0f || inner.height <= 0f) return@drawBehind
    translate(width / 2, width / 2) {
        drawOutline(
            outline = face.shape.createOutline(inner, layoutDirection, this),
            brush = border.brush,
            alpha = alpha(),
            style = Stroke(width),
        )
    }
}

internal val TOY_EDGE = 5.dp

private fun DrawScope.drawToy(face: Face) {
    val edge = TOY_EDGE.toPx()
    val rim = 2.5.dp.toPx()
    drawOutline(face.shape.createOutline(size, layoutDirection, this), lerp(face.top, Color.Black, 0.32f))
    val upper = Size(size.width, size.height - edge)
    drawOutline(face.shape.createOutline(upper, layoutDirection, this), lerp(face.top, Color.White, 0.55f))
    val middle = Size(size.width, size.height - edge - rim)
    translate(top = rim) { drawOutline(face.shape.createOutline(middle, layoutDirection, this), face.top) }
}

private fun DrawScope.drawGlow(color: Color) {
    val radius = size.maxDimension / 2 + 12.dp.toPx()
    drawCircle(
        brush = Brush.radialGradient(
            0f to color.copy(alpha = 0f),
            0.72f to color.copy(alpha = 0f),
            0.78f to color.copy(alpha = 0.45f),
            1f to color.copy(alpha = 0f),
            radius = radius,
        ),
        radius = radius,
    )
}

/** Shows every style as a small picture of itself. */
@Composable
fun StylePicker(selectedId: String, onSelect: (String) -> Unit) {
    val selected = appStyle(selectedId)?.id ?: STYLE_CLASSIC
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.label_style))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            APP_STYLES.forEach { style ->
                StyleCard(stringResource(style.label), style.id == selected, { onSelect(style.id) }) {
                    val play = style.button(ButtonRole.Play)
                    Box(modifier = Modifier.fillMaxSize().page(style), contentAlignment = Alignment.Center) {
                        Box(modifier = Modifier.size(44.dp).face(play), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, null, tint = play.content)
                        }
                    }
                }
            }
            StyleCard(stringResource(R.string.style_classic), selected == STYLE_CLASSIC, { onSelect(STYLE_CLASSIC) }) {
                Box(
                    modifier = Modifier.fillMaxSize().background(Color(0xFF121212)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier.size(44.dp).background(Color(0xFF3A3A3A), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun StyleCard(name: String, isSelected: Boolean, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Column(
        modifier = Modifier.selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shape = RoundedCornerShape(12.dp)
        val frame = MaterialTheme.colorScheme.run { if (isSelected) primary else outlineVariant }
        Box(
            modifier = Modifier
                .size(width = 104.dp, height = 76.dp)
                .border(if (isSelected) 4.dp else 1.dp, frame, shape)
                .padding(if (isSelected) 6.dp else 1.dp)
                .clip(shape),
        ) { picture() }
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
    }
}
