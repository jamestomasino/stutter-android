package org.tomasino.stutter.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tomasino.stutter.settings.AppearanceOptions
import org.tomasino.stutter.settings.DEFAULT_STYLE
import org.tomasino.stutter.settings.STYLE_CLASSIC

class AppStylesTest {
    private fun contrast(a: Color, b: Color): Float {
        val lights = listOf(a.luminance(), b.luminance())
        return (lights.max() + 0.05f) / (lights.min() + 0.05f)
    }

    private fun assertReadable(name: String, text: Color, background: Color, atLeast: Float = 4.5f) {
        val value = contrast(text, background)
        assertTrue("$name has contrast $value", value >= atLeast)
    }

    private fun AppStyle.check(name: String, face: Face, text: Color = face.content, atLeast: Float = 4.5f) {
        for (page in listOf(pageTop, pageBottom)) {
            assertReadable("$id $name top", text, face.top.compositeOver(page), atLeast)
            assertReadable("$id $name bottom", text, face.bottom.compositeOver(page), atLeast)
        }
    }

    @Test
    fun everyStyleIsEasyToRead() {
        for (style in APP_STYLES) {
            style.check("title", style.titleBar)
            style.check("word", style.readingArea)
            style.check("center letter", style.readingArea, style.centerLetter)
            style.check("flanker", style.readingArea, style.flanker, atLeast = 3f)
            for (role in ButtonRole.entries) style.check("$role", style.button(role), atLeast = 4f)
            style.colors.run {
                assertReadable("${style.id} accent", onPrimary, primary)
                assertReadable("${style.id} accent text", primary, surface)
                assertReadable("${style.id} list", onSurface, surface)
                assertReadable("${style.id} quiet", onSurfaceVariant, surface)
                assertReadable("${style.id} heading", onSurface, surfaceVariant)
                assertReadable("${style.id} selected", onSecondaryContainer, secondaryContainer)
                assertReadable("${style.id} page", onBackground, style.pageBottom)
                assertReadable("${style.id} quiet on page", onSurfaceVariant, style.pageTop)
            }
        }
    }

    @Test
    fun idsAreUniqueAndUnknownOnesGiveTheDefault() {
        assertEquals(APP_STYLES.size, APP_STYLES.map { it.id }.toSet().size)
        assertEquals(DEFAULT_STYLE, APP_STYLES.first().id)
        assertEquals(DEFAULT_STYLE, appStyle("from the future")?.id)
        assertNull(appStyle(STYLE_CLASSIC))
    }

    @Test
    fun classicKeepsTheColorsOfTheUser() {
        val own = AppearanceOptions.DEFAULT.copy(centerColor = 0xFF123456.toInt())
        assertEquals(own, own.withStyle(null))
        assertEquals(own.baseTextSizeSp, own.withStyle(APP_STYLES.first()).baseTextSizeSp)
    }
}
