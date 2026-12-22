package org.tomasino.stutter.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearanceSchemesTest {
    private fun scheme(isDark: Boolean) = applyColorScheme(AppearanceOptions.DEFAULT, COLOR_SCHEME_DEFAULT, isDark)

    @Test
    fun defaultButtonsAreEasyToRead() {
        for (isDark in listOf(true, false)) {
            val options = scheme(isDark)
            val lights = listOf(options.buttonBackgroundColor, options.buttonTextColor).map { Color(it).luminance() }
            val contrast = (lights.max() + 0.05f) / (lights.min() + 0.05f)
            assertTrue("dark=$isDark contrast=$contrast", contrast >= 7f)
        }
    }

    @Test
    fun oldDefaultButtonColorsAreReplacedAndOthersKept() {
        val oldDark = scheme(true).copy(buttonBackgroundColor = 0xFF222222.toInt(), buttonTextColor = 0xFF666666.toInt())
        val oldLight = scheme(false).copy(buttonBackgroundColor = 0xFFF0F0F0.toInt(), buttonTextColor = 0xFF555555.toInt())
        assertEquals(scheme(true), oldDark.withoutOldButtonColors())
        assertEquals(scheme(false), oldLight.withoutOldButtonColors())

        val custom = oldDark.copy(buttonTextColor = 0xFF00FF00.toInt())
        assertEquals(custom, custom.withoutOldButtonColors())
    }
}
