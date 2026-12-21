package org.tomasino.stutter.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.tomasino.stutter.ui.theme.ButtonRole
import org.tomasino.stutter.ui.theme.LocalAppStyle

/**
 * The button used for every filled action. The app style draws it according to its [role]. In the
 * classic style it is a plain Material button with the given [shape] and [colors].
 */
@Composable
fun AppButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.Normal,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val isPressed by interactions.collectIsPressedAsState()
    val face = LocalAppStyle.current?.button?.invoke(role)
    val container = if (enabled) colors.containerColor else colors.disabledContainerColor
    val contentColor = face?.content ?: if (enabled) colors.contentColor else colors.disabledContentColor
    val outline = face?.shape ?: shape

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .graphicsLayer {
                translationY = if (face != null && isPressed) 2.dp.toPx() else 0f
                alpha = if (face != null && !enabled) DISABLED_ALPHA else 1f
            }
            .then(if (face != null) Modifier.face(face) else Modifier.background(container, shape))
            .clip(outline)
            .indication(interactions, LocalIndication.current)
            // Centers the content on the upper part, above the thick lower edge.
            .padding(bottom = if (face?.isToy == true) TOY_EDGE / 2 else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                Row(
                    modifier = Modifier.defaultMinSize(minHeight = MIN_HEIGHT).padding(contentPadding),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    content = content,
                )
            }
        }
    }
}

/** An [AppButton] for a single icon. Its size comes from [modifier]. */
@Composable
fun AppIconButton(
    onClick: () -> Unit,
    colors: ButtonColors,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.Normal,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    content: @Composable RowScope.() -> Unit,
) = AppButton(onClick, modifier, role, enabled, shape, colors, PaddingValues(0.dp), content)

private val MIN_HEIGHT = 40.dp
private const val DISABLED_ALPHA = 0.4f
