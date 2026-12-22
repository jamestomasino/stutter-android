package org.tomasino.stutter.reader

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tomasino.stutter.hyphenation.PatternHyphenator
import org.tomasino.stutter.library.ChapterInfo
import org.tomasino.stutter.library.ReadingPosition
import org.tomasino.stutter.scheduler.MonotonicClock
import org.tomasino.stutter.scheduler.SchedulerImpl
import org.tomasino.stutter.settings.PlaybackOptions
import org.tomasino.stutter.tokenizer.IcuTokenizer
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ReadingSessionTest {
    private val saved = mutableListOf<Pair<ReadingPosition, Float>>()
    private var readErrors = 0

    private val options = SessionOptions(
        // One word per second and no other delays.
        playback = PlaybackOptions(60, 1, 1f, 1f, 1f, 1f, 1f, 1f, 2),
        maxWordLength = 50,
        languageTag = "en",
        autoContinueChapters = true,
    )

    private fun TestScope.session() = ReadingSession(
        scope = backgroundScope,
        scheduler = SchedulerImpl(
            backgroundScope,
            object : MonotonicClock {
                override fun nowMs() = testScheduler.currentTime
            },
        ),
        tokenizer = IcuTokenizer(),
        hyphenator = PatternHyphenator(),
        tokenizeDispatcher = StandardTestDispatcher(testScheduler),
        onPosition = { _, position, progress -> saved += position to progress },
        onReadError = { readErrors++ },
    )

    private fun document(vararg chapters: String) = OpenDocument(
        title = null,
        author = null,
        languageTag = null,
        chapters = chapters.map { ChapterInfo(null, it.length) },
        readChapter = { chapters[it] },
    )

    private val ReadingSession.word get() = state.value.run { tokens.getOrNull(tokenIndex)?.text }

    @Test
    fun opensPausedAtTheSavedPosition() = runTest {
        val session = session()
        session.open(document("a b", "c d e"), ReadingPosition(1, 2), options)
        runCurrent()

        assertEquals("e", session.word)
        assertFalse(session.state.value.isPlaying)
        advanceTimeBy(5_000)
        assertEquals("e", session.word)
    }

    @Test
    fun resumingContinuesWithTheNextWord() = runTest {
        val session = session()
        session.open(document("a b c d"), ReadingPosition(0, 1), options)
        runCurrent()
        session.togglePlay()
        advanceTimeBy(1_001)

        assertEquals("c", session.word)
    }

    @Test
    fun continuesIntoTheNextChapterAfterHoldingTheLastWord() = runTest {
        val session = session()
        session.open(document("a b", "c d"), ReadingPosition(), options)
        runCurrent()
        session.togglePlay()
        advanceTimeBy(1_001)
        assertEquals("b", session.word)

        advanceTimeBy(900)
        assertEquals("b", session.word)
        assertTrue(session.state.value.isPlaying)

        advanceTimeBy(200)
        assertEquals("c", session.word)
        assertTrue(session.state.value.isPlaying)

        advanceTimeBy(1_000)
        assertEquals("d", session.word)
        advanceTimeBy(5_000)
        assertFalse(session.state.value.isPlaying)
        assertEquals(1f, session.state.value.progress)
    }

    @Test
    fun waitsAtTheNextChapterWhenAutoContinueIsOff() = runTest {
        val session = session()
        session.open(document("a b", "c d"), ReadingPosition(), options.copy(autoContinueChapters = false))
        runCurrent()
        session.togglePlay()
        advanceTimeBy(10_000)

        assertEquals("c", session.word)
        assertFalse(session.state.value.isPlaying)

        session.togglePlay()
        advanceTimeBy(1_001)
        assertEquals("d", session.word)
    }

    @Test
    fun pausingDuringTheHoldStopsBeforeTheNextChapterPlays() = runTest {
        val session = session()
        session.open(document("a b", "c d"), ReadingPosition(), options)
        runCurrent()
        session.togglePlay()
        advanceTimeBy(1_500)
        session.togglePlay()
        advanceTimeBy(10_000)

        assertEquals("c", session.word)
        assertFalse(session.state.value.isPlaying)
    }

    @Test
    fun seekingBackDuringTheHoldStaysInTheChapter() = runTest {
        val session = session()
        session.open(document("a b", "c d"), ReadingPosition(), options)
        runCurrent()
        session.togglePlay()
        advanceTimeBy(1_500)
        session.seekToToken(0)
        advanceTimeBy(10_000)

        assertEquals("a", session.word)
        assertEquals(0, session.state.value.chapterIndex)
    }

    @Test
    fun changingMaxWordLengthKeepsTheWord() = runTest {
        val session = session()
        session.open(document("Some extraordinarily complicated sentence"), ReadingPosition(0, 3), options)
        runCurrent()
        assertEquals("sentence", session.word)

        session.configure(options.copy(maxWordLength = 5))
        runCurrent()

        assertTrue("sentence".startsWith(session.word!!.trimEnd('-')))
        assertEquals(ReadingPosition(0, 3), session.currentPosition())
    }

    @Test
    fun jumpingLoadsTheTargetChapterPaused() = runTest {
        val session = session()
        session.open(document("a b c", "d e"), ReadingPosition(), options)
        runCurrent()
        session.togglePlay()
        advanceTimeBy(500)
        session.jumpTo(ReadingPosition(1, 1))
        advanceTimeBy(5_000)
        assertEquals("e", session.word)
        assertFalse(session.state.value.isPlaying)

        session.jumpTo(ReadingPosition(1, 0))
        runCurrent()
        assertEquals("d", session.word)
    }

    @Test
    fun nextAndPreviousChapterKeepThePlayState() = runTest {
        val session = session()
        session.open(document("a b", "c d", "e f"), ReadingPosition(), options)
        runCurrent()
        session.previousChapter()
        runCurrent()
        assertEquals("a", session.word)

        session.nextChapter()
        session.nextChapter()
        session.nextChapter()
        runCurrent()
        assertEquals("e", session.word)
        assertFalse(session.state.value.isPlaying)

        session.togglePlay()
        runCurrent()
        session.previousChapter()
        advanceTimeBy(1_001)
        assertEquals("d", session.word)
        assertTrue(session.state.value.isPlaying)
    }

    @Test
    fun savesOnPauseAndPeriodicallyAndAfterSeeking() = runTest {
        val session = session()
        session.open(document(List(100) { "w$it" }.joinToString(" ")), ReadingPosition(), options)
        runCurrent()
        session.togglePlay()
        advanceTimeBy(10_500)
        // The periodic save and the tenth word fall on the same instant, in either order.
        assertTrue(saved.last().first.wordIndex in 9..10)

        advanceTimeBy(2_000)
        session.togglePlay()
        runCurrent()
        assertEquals(12, saved.last().first.wordIndex)

        session.seekToToken(50)
        session.seekToToken(60)
        val before = saved.size
        advanceTimeBy(501)
        assertEquals(before + 1, saved.size)
        assertEquals(60, saved.last().first.wordIndex)
    }

    @Test
    fun switchingDocumentsStoresThePositionOfTheFirst() = runTest {
        val session = session()
        session.open(document("a b c"), ReadingPosition(0, 1), options)
        runCurrent()
        session.seekToToken(2)
        runCurrent()
        session.open(document("x y"), ReadingPosition(), options)

        assertEquals(ReadingPosition(0, 2), saved.last().first)
    }

    @Test
    fun unreadableChapterIsReported() = runTest {
        val session = session()
        val broken = OpenDocument(null, null, null, listOf(ChapterInfo(null, 5))) { throw IOException() }
        session.open(broken, ReadingPosition(), options)
        runCurrent()

        assertEquals(1, readErrors)
        assertFalse(session.state.value.isLoading)
    }

    @Test
    fun progressCoversTheWholeDocument() {
        val chapters = listOf(ChapterInfo(null, 100), ChapterInfo(null, 300))
        assertEquals(0f, documentProgress(chapters, 0, 0, 11))
        assertEquals(0.125f, documentProgress(chapters, 0, 5, 11))
        assertEquals(0.25f, documentProgress(chapters, 1, 0, 11))
        assertEquals(1f, documentProgress(chapters, 1, 10, 11))
        assertEquals(0f, documentProgress(emptyList(), 0, 0, 0))
    }

    private val counting = options.copy(countWords = true)

    private fun ReadingSession.laterMs(playback: PlaybackOptions = options.playback) = state.value.run {
        laterChaptersMs(chapterTimings, chapterIndex, document!!.chapters.size, playback)
    }

    @Test
    fun countsAllChaptersInTheBackground() = runTest {
        val session = session()
        session.open(document("a b", "c d e", "f"), ReadingPosition(1), counting)
        assertEquals(null, session.laterMs())
        runCurrent()

        assertEquals(setOf(0, 1, 2), session.state.value.chapterTimings.keys)
        assertEquals(1_000L, session.laterMs())
        session.previousChapter()
        runCurrent()
        assertEquals(4_000L, session.laterMs())
    }

    @Test
    fun changingTheSpeedDoesNotReadTheBookAgain() = runTest {
        var reads = 0
        val document = OpenDocument(null, null, null, List(3) { ChapterInfo(null, 3) }) { reads++; "a b" }
        val session = session()
        session.open(document, ReadingPosition(), counting)
        runCurrent()
        val before = reads
        val faster = options.playback.copy(wpm = 120)
        session.configure(counting.copy(playback = faster))
        runCurrent()

        assertEquals(before, reads)
        assertEquals(4_000L, session.laterMs())
        assertEquals(2_000L, session.laterMs(faster))
    }

    @Test
    fun countsAgainWhenWordsAreSplitDifferently() = runTest {
        val session = session()
        session.open(document("a", "extraordinary-circumstances"), ReadingPosition(), counting.copy(maxWordLength = 50))
        runCurrent()
        val before = session.laterMs()!!
        session.configure(counting.copy(maxWordLength = 5))
        runCurrent()

        assertTrue(session.laterMs()!! > before)
    }

    @Test
    fun openingAnotherDocumentDropsTheCounts() = runTest {
        val session = session()
        session.open(document("a", "b c d"), ReadingPosition(), counting)
        runCurrent()
        session.open(document("a", "b"), ReadingPosition(), counting)
        assertTrue(session.state.value.chapterTimings.isEmpty())
        runCurrent()

        assertEquals(1_000L, session.laterMs())
    }

    @Test
    fun countsOnlyWhileTheSettingIsOn() = runTest {
        val session = session()
        session.open(document("a", "b"), ReadingPosition(), options)
        runCurrent()
        assertTrue(session.state.value.chapterTimings.isEmpty())
        session.configure(counting)
        runCurrent()
        assertEquals(1_000L, session.laterMs())
        session.configure(options)
        assertTrue(session.state.value.chapterTimings.isEmpty())
    }

    @Test
    fun countingSkipsUnreadableChaptersSilently() = runTest {
        val document = OpenDocument(null, null, null, List(3) { ChapterInfo(null, 1) }) {
            if (it == 1) throw IOException() else "a"
        }
        val session = session()
        session.open(document, ReadingPosition(), counting)
        runCurrent()

        assertEquals(1_000L, session.laterMs())
        assertEquals(0, readErrors)
    }
}
