package org.tomasino.stutter.settings

data class PlaybackOptions(
    val wpm: Int,
    val slowStartCount: Int,
    val paragraphDelay: Float,
    val sentenceDelay: Float,
    val otherPuncDelay: Float,
    val shortWordDelay: Float,
    val longWordDelay: Float,
    val numericDelay: Float,
    val skipCount: Int,
) {
    fun clamped(): PlaybackOptions {
        return copy(
            wpm = clampInt(wpm, MIN_WPM, MAX_WPM),
            slowStartCount = clampInt(slowStartCount, MIN_SLOW_START, MAX_SLOW_START),
            paragraphDelay = clampFloat(paragraphDelay, MIN_PARAGRAPH_DELAY, MAX_PARAGRAPH_DELAY),
            sentenceDelay = clampFloat(sentenceDelay, MIN_SENTENCE_DELAY, MAX_SENTENCE_DELAY),
            otherPuncDelay = clampFloat(otherPuncDelay, MIN_OTHER_PUNC_DELAY, MAX_OTHER_PUNC_DELAY),
            shortWordDelay = clampFloat(shortWordDelay, MIN_SHORT_WORD_DELAY, MAX_SHORT_WORD_DELAY),
            longWordDelay = clampFloat(longWordDelay, MIN_LONG_WORD_DELAY, MAX_LONG_WORD_DELAY),
            numericDelay = clampFloat(numericDelay, MIN_NUMERIC_DELAY, MAX_NUMERIC_DELAY),
            skipCount = clampInt(skipCount, MIN_SKIP_COUNT, MAX_SKIP_COUNT),
        )
    }

    companion object {
        const val MIN_WPM = 100
        const val MAX_WPM = 1200
        const val MIN_SLOW_START = 1
        const val MAX_SLOW_START = 10
        const val MIN_PARAGRAPH_DELAY = 1f
        const val MAX_PARAGRAPH_DELAY = 10f
        const val MIN_SENTENCE_DELAY = 1f
        const val MAX_SENTENCE_DELAY = 10f
        const val MIN_OTHER_PUNC_DELAY = 1f
        const val MAX_OTHER_PUNC_DELAY = 10f
        const val MIN_SHORT_WORD_DELAY = 1f
        const val MAX_SHORT_WORD_DELAY = 10f
        const val MIN_LONG_WORD_DELAY = 1f
        const val MAX_LONG_WORD_DELAY = 10f
        const val MIN_NUMERIC_DELAY = 1f
        const val MAX_NUMERIC_DELAY = 10f
        const val MIN_SKIP_COUNT = 0
        const val MAX_SKIP_COUNT = 100

        val DEFAULT = PlaybackOptions(
            wpm = 400,
            slowStartCount = 5,
            paragraphDelay = 1.8f,
            sentenceDelay = 2.5f,
            otherPuncDelay = 1.5f,
            shortWordDelay = 1.3f,
            longWordDelay = 1.4f,
            numericDelay = 1.8f,
            skipCount = 10,
        )
    }
}

data class TextHandlingOptions(
    val maxWordLength: Int,
    val showFlankers: Boolean,
    /** Fades everything but the text while it plays. */
    val dimUiDuringPlayback: Boolean,
) {
    fun clamped(): TextHandlingOptions {
        return copy(maxWordLength = clampInt(maxWordLength, MIN_MAX_WORD_LENGTH, MAX_MAX_WORD_LENGTH))
    }

    companion object {
        const val MIN_MAX_WORD_LENGTH = 5
        const val MAX_MAX_WORD_LENGTH = 50

        val DEFAULT = TextHandlingOptions(
            maxWordLength = 13,
            showFlankers = false,
            dimUiDuringPlayback = true,
        )
    }
}

data class LanguageOptions(
    val autoDetectFromHtml: Boolean,
    val defaultLanguageTag: String?,
) {
    fun normalized(): LanguageOptions {
        val normalizedTag = defaultLanguageTag?.trim()?.ifBlank { null }
        return copy(defaultLanguageTag = normalizedTag)
    }

    companion object {
        val DEFAULT = LanguageOptions(
            autoDetectFromHtml = true,
            defaultLanguageTag = null,
        )
    }
}

const val STYLE_CLASSIC = "classic"
const val DEFAULT_STYLE = "touch-grid"

data class AppearanceOptions(
    val baseTextSizeSp: Float,
    val centerScale: Float,
    val fontFamilyName: String?,
    val colorSchemeName: String?,
    val backgroundColor: Int,
    val leftColor: Int,
    val centerColor: Int,
    val remainderColor: Int,
    val flankerColor: Int,
    val buttonBackgroundColor: Int,
    val buttonTextColor: Int,
    val letterSpacingEm: Float,
    val paddingDp: Float,
    val boldCenter: Boolean,
    /** The look of the whole app. The colors above apply only to [STYLE_CLASSIC]. */
    val styleId: String,
) {
    companion object {
        val DEFAULT = AppearanceOptions(
            baseTextSizeSp = 36f,
            centerScale = 1.0f,
            fontFamilyName = "atkinson-hyperlegible",
            colorSchemeName = DEFAULT_COLOR_SCHEME_ID,
            backgroundColor = 0xFF000000.toInt(),
            leftColor = 0xFFFFFFFF.toInt(),
            centerColor = 0xFFFF3366.toInt(),
            remainderColor = 0xFFFFFFFF.toInt(),
            flankerColor = 0xFFB3B3B3.toInt(),
            buttonBackgroundColor = 0xFF3A3A3A.toInt(),
            buttonTextColor = 0xFFFFFFFF.toInt(),
            letterSpacingEm = 0f,
            paddingDp = 24f,
            boldCenter = false,
            styleId = DEFAULT_STYLE,
        )
    }
}

data class ReadingOptions(
    /** When on, nothing about what is read may be written to storage. */
    val incognito: Boolean,
    val autoContinueChapters: Boolean,
    val showProgressBar: Boolean,
    val showCover: Boolean,
    val showTimeLeft: Boolean = true,
    /** Names of the library screen's filter and grouping, which last across restarts. */
    val libraryFilter: String = "All",
    val libraryGrouping: String = "Recent",
) {
    companion object {
        val DEFAULT = ReadingOptions(
            incognito = false,
            autoContinueChapters = true,
            showProgressBar = false,
            showCover = true,
            showTimeLeft = true,
        )
    }
}

data class StutterOptions(
    val playback: PlaybackOptions,
    val textHandling: TextHandlingOptions,
    val language: LanguageOptions,
    val appearance: AppearanceOptions,
    val reading: ReadingOptions,
) {
    companion object {
        val DEFAULT = StutterOptions(
            playback = PlaybackOptions.DEFAULT,
            textHandling = TextHandlingOptions.DEFAULT,
            language = LanguageOptions.DEFAULT,
            appearance = AppearanceOptions.DEFAULT,
            reading = ReadingOptions.DEFAULT,
        )
    }
}

internal fun clampInt(value: Int, min: Int, max: Int): Int {
    return value.coerceIn(min, max)
}

internal fun clampFloat(value: Float, min: Float, max: Float): Float {
    return value.coerceIn(min, max)
}
