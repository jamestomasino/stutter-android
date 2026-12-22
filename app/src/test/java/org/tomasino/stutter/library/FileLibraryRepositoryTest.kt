package org.tomasino.stutter.library

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileLibraryRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 100L
    private val root by lazy { File(folder.root, "library") }

    private fun repository() = FileLibraryRepository(root) { now }

    private fun content(id: String = "abc", cover: ByteArray? = null) = DocumentContent(
        id = id,
        title = "Title $id",
        author = null,
        languageTag = "en",
        kind = ItemKind.Epub,
        chapters = listOf(ChapterContent("One", "First ünïcode."), ChapterContent(null, "Second.")),
        cover = cover,
        sourceId = "gutenberg:84",
    )

    private fun bookmark(id: String, chapter: Int, word: Int) =
        Bookmark(id, ReadingPosition(chapter, word), 0.5f, "snippet $id", 7L)

    @Test
    fun storedItemSurvivesReload() = runBlocking {
        repository().apply {
            add(content(cover = byteArrayOf(1, 2)))
            markOpened("abc")
            updatePosition("abc", ReadingPosition(1, 42), 0.75f)
            addBookmark("abc", bookmark("late", 1, 5))
            addBookmark("abc", bookmark("early", 0, 9))
            addBookmark("abc", bookmark("duplicate", 0, 9))
        }

        val reloaded = repository().apply { refresh() }
        val item = reloaded.items.value.single()

        assertEquals("Title abc", item.title)
        assertNull(item.author)
        assertEquals("gutenberg:84", item.sourceId)
        assertEquals(listOf(ChapterInfo("One", 14), ChapterInfo(null, 7)), item.chapters)
        assertEquals(ReadingPosition(1, 42), item.position)
        assertEquals(0.75f, item.progress)
        assertEquals(100L, item.lastOpenedAt)
        assertEquals(listOf(bookmark("early", 0, 9), bookmark("late", 1, 5)), item.bookmarks)
        assertArrayEquals(byteArrayOf(1, 2), item.coverFile?.readBytes())
        assertEquals("First ünïcode.", reloaded.readChapter("abc", 0))
    }

    @Test
    fun addingTheSameBookAgainKeepsProgress() = runBlocking {
        val repository = repository()
        repository.add(content())
        repository.updatePosition("abc", ReadingPosition(1, 3), 0.6f)

        val again = repository.add(content())

        assertEquals(ReadingPosition(1, 3), again.position)
        assertEquals(1, repository.items.value.size)
    }

    @Test
    fun mostRecentlyOpenedComesFirst() = runBlocking {
        val repository = repository()
        repository.add(content("a"))
        repository.add(content("b"))
        repository.markOpened("b")
        now = 200L
        repository.markOpened("a")

        assertEquals(listOf("a", "b"), repository.items.value.map { it.id })
    }

    @Test
    fun corruptEntriesDoNotAffectOthers() = runBlocking {
        repository().apply {
            add(content("good"))
            add(content("badbook"))
            add(content("badstate"))
        }
        File(root, "badbook/book.json").writeText("{oops")
        File(root, "badstate/state.json").writeText("")
        File(root, "import-partial").mkdirs()

        val repository = repository().apply { refresh() }

        assertEquals(setOf("good", "badstate"), repository.items.value.map { it.id }.toSet())
        assertFalse(File(root, "import-partial").exists())
    }

    @Test
    fun deletedItemIsGoneAndLateWritesDoNotRecreateIt() = runBlocking {
        val repository = repository()
        repository.add(content())
        repository.delete("abc")
        repository.updatePosition("abc", ReadingPosition(1, 1), 0.5f)

        assertTrue(repository.items.value.isEmpty())
        assertFalse(File(root, "abc").exists())
    }

    @Test
    fun concurrentUpdatesAreAllKept() = runBlocking {
        val repository = repository()
        repository.add(content())
        (0 until 50).map { async { repository.addBookmark("abc", bookmark("b$it", 0, it)) } }.awaitAll()

        assertEquals(50, repository().apply { refresh() }.items.value.single().bookmarks.size)
    }

    @Test
    fun rejectsIdsThatCouldEscapeTheLibrary() {
        val result = runCatching { runBlocking { repository().delete("../other") } }
        assertTrue(result.exceptionOrNull() is IllegalArgumentException)
    }
}
