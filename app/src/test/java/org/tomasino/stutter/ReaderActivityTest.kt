package org.tomasino.stutter

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import org.tomasino.stutter.reader.loadTokensIntoScheduler
import org.tomasino.stutter.scheduler.ScheduledToken
import org.tomasino.stutter.scheduler.Scheduler
import org.tomasino.stutter.scheduler.SchedulerState
import org.tomasino.stutter.settings.PlaybackOptions
import org.tomasino.stutter.tokenizer.Token

class ReaderActivityTest {
    @Test
    fun reloadWhilePlayingStopsAtFirstToken() {
        val scheduler = FakeScheduler(SchedulerState.Playing)

        loadTokensIntoScheduler(
            scheduler = scheduler,
            tokens = listOf(token("replacement")),
            options = PlaybackOptions.DEFAULT,
        )

        assertEquals(
            listOf("load", "restart"),
            scheduler.calls,
        )
    }

    @Test
    fun reloadWhileNotPlayingKeepsPausedPreviewBehavior() {
        val scheduler = FakeScheduler(SchedulerState.Paused)

        loadTokensIntoScheduler(
            scheduler = scheduler,
            tokens = listOf(token("replacement")),
            options = PlaybackOptions.DEFAULT,
        )

        assertEquals(
            listOf("load", "restart"),
            scheduler.calls,
        )
    }

    @Test
    fun wordIsCentredInTheSpaceBelowTheCover() {
        fun layout(area: Float, cover: Boolean = true) =
            wordLayout(areaHeight = area, wordHeight = 80f, gap = 40f, minCoverHeight = 180f, showCover = cover)

        // Cover from 40 to 640, word in the middle of 640..1200.
        assertEquals(WordLayout(coverHeight = 600f, wordCenter = 920f), layout(1200f))
        assertEquals(WordLayout(coverHeight = 0f, wordCenter = 600f), layout(1200f, cover = false))
        // A short area keeps room for the word; with too little room, there is no cover.
        assertEquals(WordLayout(coverHeight = 220f, wordCenter = 380f), layout(500f))
        assertEquals(WordLayout(coverHeight = 0f, wordCenter = 200f), layout(400f))
    }

    private fun token(text: String): Token {
        return Token(
            text = text,
            isSentenceEnd = false,
            isOtherPunctuation = false,
            isNumeric = false,
            isShortWord = false,
            isLongWord = false,
            isParagraphEnd = false,
        )
    }
}

private class FakeScheduler(initialState: SchedulerState) : Scheduler {
    override val state = MutableStateFlow(initialState)
    override val events: Flow<ScheduledToken>
        get() = throw UnsupportedOperationException("Not used in these tests")

    val calls = mutableListOf<String>()

    override fun load(tokens: List<Token>, options: PlaybackOptions) {
        calls += "load"
        state.value = SchedulerState.Idle
    }

    override fun updateOptions(options: PlaybackOptions) = Unit

    override fun play() {
        calls += "play"
        state.value = SchedulerState.Playing
    }

    override fun pause() = Unit

    override fun resume() = Unit

    override fun restart() {
        calls += "restart"
        state.value = SchedulerState.Paused
    }

    override fun seekTo(index: Int) = Unit

    override fun skipForward() = Unit

    override fun skipBack() = Unit
}
