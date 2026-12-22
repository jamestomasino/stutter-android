package org.tomasino.stutter.library

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Stores each item in its own directory under [rootDir]:
 * `book.json` and `chapters/` never change after import, `state.json` holds reading progress.
 */
class FileLibraryRepository(
    private val rootDir: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = System::currentTimeMillis,
) : LibraryRepository {
    private val mutex = Mutex()
    private val mutableItems = MutableStateFlow<List<LibraryItem>>(emptyList())
    override val items: StateFlow<List<LibraryItem>> = mutableItems.asStateFlow()

    override suspend fun refresh() = locked {
        val directories = rootDir.listFiles { file -> file.isDirectory }.orEmpty()
        // Left behind only if the app died in the middle of an import.
        directories.filter { it.name.startsWith(TEMP_PREFIX) }.forEach { it.deleteRecursively() }
        publish(directories.filterNot { it.name.startsWith(TEMP_PREFIX) }.mapNotNull(::readItem))
    }

    override suspend fun add(content: DocumentContent): LibraryItem = locked {
        val target = directoryFor(content.id)
        readItem(target)?.let { existing ->
            replace(existing)
            return@locked existing
        }

        val temp = File(rootDir, TEMP_PREFIX + content.id)
        temp.deleteRecursively()
        try {
            val chaptersDir = File(temp, CHAPTERS_DIR)
            if (!chaptersDir.mkdirs()) throw IOException("Cannot create ${chaptersDir.name}")
            content.chapters.forEachIndexed { index, chapter ->
                File(chaptersDir, "$index.txt").writeText(chapter.text)
            }
            content.cover?.let { File(temp, COVER_FILE).writeBytes(it) }
            File(temp, BOOK_FILE).writeText(content.toJson().toString())
            // Only an unreadable leftover can still be here.
            target.deleteRecursively()
            if (!temp.renameTo(target)) throw IOException("Cannot store item")
        } finally {
            temp.deleteRecursively()
        }
        val item = readItem(target) ?: throw IOException("Cannot read stored item")
        replace(item)
        item
    }

    override suspend fun readChapter(id: String, chapterIndex: Int): String = withContext(dispatcher) {
        File(directoryFor(id), "$CHAPTERS_DIR/$chapterIndex.txt").readText()
    }

    override suspend fun markOpened(id: String) = update(id) { it.copy(lastOpenedAt = nowMs()) }

    override suspend fun updatePosition(id: String, position: ReadingPosition, progress: Float) =
        update(id) { it.copy(position = position, progress = progress) }

    override suspend fun addBookmark(id: String, bookmark: Bookmark) = update(id) { item ->
        if (item.bookmarks.any { it.position == bookmark.position }) return@update item
        item.copy(
            bookmarks = (item.bookmarks + bookmark)
                .sortedWith(compareBy({ it.position.chapterIndex }, { it.position.wordIndex })),
        )
    }

    override suspend fun removeBookmark(id: String, bookmarkId: String) = update(id) { item ->
        item.copy(bookmarks = item.bookmarks.filterNot { it.id == bookmarkId })
    }

    override suspend fun delete(id: String) = locked {
        directoryFor(id).deleteRecursively()
        publish(mutableItems.value.filterNot { it.id == id })
    }

    private suspend fun update(id: String, transform: (LibraryItem) -> LibraryItem) = locked {
        val current = mutableItems.value.firstOrNull { it.id == id } ?: return@locked
        val updated = transform(current)
        if (updated == current) return@locked
        try {
            writeAtomically(File(directoryFor(id), STATE_FILE), updated.stateToJson().toString())
        } catch (_: IOException) {
            // For example a full disk. Keep the in-memory state so that the next write can retry.
        }
        replace(updated)
    }

    private suspend fun <T> locked(block: () -> T): T = mutex.withLock {
        withContext(dispatcher) { block() }
    }

    private fun replace(item: LibraryItem) {
        publish(mutableItems.value.filterNot { it.id == item.id } + item)
    }

    private fun publish(items: List<LibraryItem>) {
        mutableItems.value = items.sortedByDescending { it.lastOpenedAt }
    }

    private fun directoryFor(id: String): File {
        require(id.isNotEmpty() && id.all { it.isLetterOrDigit() }) { "Invalid item id" }
        return File(rootDir, id)
    }

    private fun writeAtomically(file: File, text: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.outputStream().use { output ->
            output.write(text.toByteArray())
            output.fd.sync()
        }
        if (!temp.renameTo(file)) throw IOException("Cannot replace ${file.name}")
    }

    private fun readItem(directory: File): LibraryItem? {
        val book = readJson(File(directory, BOOK_FILE)) ?: return null
        // Losing progress is better than losing the book.
        val state = readJson(File(directory, STATE_FILE)) ?: JSONObject()
        return try {
            val chapters = book.getJSONArray("chapters").objects().map {
                ChapterInfo(it.stringOrNull("title"), it.getInt("length"))
            }
            if (chapters.isEmpty()) return null
            LibraryItem(
                id = directory.name,
                title = book.stringOrNull("title"),
                author = book.stringOrNull("author"),
                languageTag = book.stringOrNull("language"),
                kind = ItemKind.entries.firstOrNull { it.name == book.optString("kind") } ?: ItemKind.Text,
                sourceId = book.stringOrNull("sourceId"),
                origin = book.stringOrNull("origin"),
                chapters = chapters,
                coverFile = File(directory, COVER_FILE).takeIf { it.isFile },
                position = state.position(),
                progress = state.optDouble("progress", 0.0).toFloat(),
                lastOpenedAt = state.optLong("lastOpenedAt", 0L),
                bookmarks = state.optJSONArray("bookmarks")?.objects().orEmpty().map {
                    Bookmark(
                        id = it.getString("id"),
                        position = it.position(),
                        progress = it.optDouble("progress", 0.0).toFloat(),
                        snippet = it.optString("snippet"),
                        createdAt = it.optLong("createdAt", 0L),
                    )
                },
            )
        } catch (_: JSONException) {
            null
        }
    }

    private fun readJson(file: File): JSONObject? {
        return try {
            JSONObject(file.readText())
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    private fun DocumentContent.toJson() = JSONObject()
        .put("title", title)
        .put("author", author)
        .put("language", languageTag)
        .put("kind", kind.name)
        .put("sourceId", sourceId)
        .put("origin", origin)
        .put(
            "chapters",
            JSONArray().also { array ->
                chapters.forEach {
                    array.put(JSONObject().put("title", it.title).put("length", it.text.length))
                }
            },
        )

    private fun LibraryItem.stateToJson() = JSONObject()
        .putPosition(position)
        .put("progress", progress.toDouble())
        .put("lastOpenedAt", lastOpenedAt)
        .put(
            "bookmarks",
            JSONArray().also { array ->
                bookmarks.forEach {
                    array.put(
                        JSONObject()
                            .put("id", it.id)
                            .putPosition(it.position)
                            .put("progress", it.progress.toDouble())
                            .put("snippet", it.snippet)
                            .put("createdAt", it.createdAt),
                    )
                }
            },
        )

    private fun JSONObject.putPosition(position: ReadingPosition) =
        put("chapter", position.chapterIndex).put("word", position.wordIndex)

    private fun JSONObject.position() = ReadingPosition(
        chapterIndex = optInt("chapter", 0).coerceAtLeast(0),
        wordIndex = optInt("word", 0).coerceAtLeast(0),
    )

    private fun JSONObject.stringOrNull(name: String): String? =
        if (isNull(name)) null else optString(name).ifEmpty { null }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private companion object {
        const val TEMP_PREFIX = "import-"
        const val BOOK_FILE = "book.json"
        const val STATE_FILE = "state.json"
        const val COVER_FILE = "cover.jpg"
        const val CHAPTERS_DIR = "chapters"
    }
}
