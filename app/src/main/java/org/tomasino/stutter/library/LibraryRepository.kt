package org.tomasino.stutter.library

import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

/** On-device storage for the documents a user chose to keep. */
interface LibraryRepository {
    /** Most recently opened first. */
    val items: StateFlow<List<LibraryItem>>

    suspend fun refresh()

    /** Saves [content], or returns the existing entry with its position and bookmarks intact. */
    @Throws(IOException::class)
    suspend fun add(content: DocumentContent): LibraryItem

    @Throws(IOException::class)
    suspend fun readChapter(id: String, chapterIndex: Int): String

    suspend fun markOpened(id: String)
    suspend fun updatePosition(id: String, position: ReadingPosition, progress: Float)
    suspend fun addBookmark(id: String, bookmark: Bookmark)
    suspend fun removeBookmark(id: String, bookmarkId: String)
    suspend fun delete(id: String)
}
