package org.tomasino.stutter.reader

import org.junit.Assert.assertEquals
import org.junit.Test
import org.tomasino.stutter.hyphenation.PatternHyphenator
import org.tomasino.stutter.scheduler.wordDelayMs
import org.tomasino.stutter.settings.PlaybackOptions
import org.tomasino.stutter.tokenizer.IcuTokenizer
import org.tomasino.stutter.tokenizer.Token
import org.tomasino.stutter.tokenizer.buildTokensForText

class TimeLeftTest {
    private val text = "It was 1984, and the extraordinary clocks struck thirteen. Why? Nobody knew.\n\n" +
        "Winston, however, slipped quickly through the glass doors of Victory Mansions."

    private fun tokens(text: String) =
        buildTokensForText(text, "en", 13, IcuTokenizer(), PatternHyphenator())

    private fun exactMs(tokens: List<Token>, options: PlaybackOptions) =
        tokens.withIndex().sumOf { (index, token) -> wordDelayMs(token, options, index) }

    @Test
    fun chapterDurationMatchesPlayback() {
        val slowest = PlaybackOptions.DEFAULT.copy(wpm = 100, slowStartCount = PlaybackOptions.MAX_SLOW_START)
        for (sample in listOf(text, "Only three words.", "")) {
            val tokens = tokens(sample)
            for (options in listOf(PlaybackOptions.DEFAULT, slowest, slowest.copy(slowStartCount = 1))) {
                assertEquals(exactMs(tokens, options), ChapterTiming(tokens).durationMs(options))
            }
        }
    }

    @Test
    fun doubleSpeedHalvesTheTime() {
        val tokens = tokens(text)
        val timing = ChapterTiming(tokens)
        val normal = timing.durationMs(PlaybackOptions.DEFAULT.copy(wpm = 300))
        val fast = timing.durationMs(PlaybackOptions.DEFAULT.copy(wpm = 600))
        // Each word is cut to whole milliseconds.
        assertEquals(normal / 2.0, fast.toDouble(), tokens.size.toDouble())
    }

    @Test
    fun remainingTimeEndsAtZeroOnTheLastWord() {
        val tokens = tokens(text)
        val remaining = remainingTimesMs(tokens, PlaybackOptions.DEFAULT)
        assertEquals(exactMs(tokens.dropLast(1), PlaybackOptions.DEFAULT), remaining.first())
        assertEquals(0L, remaining.last())
        assertEquals(0, remainingTimesMs(emptyList(), PlaybackOptions.DEFAULT).size)
    }

    @Test
    fun laterChaptersAreUnknownUntilAllAreCounted() {
        val timing = ChapterTiming(tokens("a b"))
        val options = PlaybackOptions(60, 1, 1f, 1f, 1f, 1f, 1f, 1f, 2)
        assertEquals(null, laterChaptersMs(mapOf(1 to timing), 0, 3, options))
        assertEquals(4_000L, laterChaptersMs(mapOf(1 to timing, 2 to timing), 0, 3, options))
        assertEquals(0L, laterChaptersMs(emptyMap(), 2, 3, options))
    }

    @Test
    fun timeIsRoundedDownToMinutes() {
        assertEquals(HoursAndMinutes(0, 0), hoursAndMinutes(0))
        assertEquals(HoursAndMinutes(0, 0), hoursAndMinutes(59_999))
        assertEquals(HoursAndMinutes(0, 1), hoursAndMinutes(60_000))
        assertEquals(HoursAndMinutes(5, 40), hoursAndMinutes((5 * 60 + 40) * 60_000L + 30_000))
    }
}
