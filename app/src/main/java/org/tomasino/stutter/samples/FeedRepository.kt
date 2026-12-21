package org.tomasino.stutter.samples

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

/** Feeds the user added, in the order they were added. */
interface FeedRepository {
    val feeds: StateFlow<List<ArticleSource>>

    suspend fun refresh()

    @Throws(IOException::class)
    suspend fun add(source: ArticleSource)

    @Throws(IOException::class)
    suspend fun remove(id: String)
}

/** Keeps the list in one JSON file. A damaged file counts as an empty list. */
class FileFeedRepository(
    private val file: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FeedRepository {
    private val mutex = Mutex()
    private val mutableFeeds = MutableStateFlow<List<ArticleSource>>(emptyList())
    override val feeds: StateFlow<List<ArticleSource>> = mutableFeeds.asStateFlow()

    override suspend fun refresh() = locked { mutableFeeds.value = read() }

    override suspend fun add(source: ArticleSource) = locked {
        val current = read()
        if (current.none { it.id == source.id }) write(current + source)
    }

    override suspend fun remove(id: String) = locked { write(read().filterNot { it.id == id }) }

    private suspend fun locked(block: () -> Unit) = mutex.withLock { withContext(dispatcher) { block() } }

    private fun read(): List<ArticleSource> = try {
        val array = JSONArray(file.readText())
        (0 until array.length()).map { array.getJSONObject(it) }.map {
            ArticleSource.feed(it.getString("url"), it.optString("title"))
        }
    } catch (_: IOException) {
        emptyList()
    } catch (_: JSONException) {
        emptyList()
    }

    private fun write(feeds: List<ArticleSource>) {
        val json = JSONArray().also { array ->
            feeds.forEach { array.put(JSONObject().put("url", it.feedUrl).put("title", it.title)) }
        }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(json.toString())
        if (!temp.renameTo(file)) throw IOException("Cannot store feeds")
        mutableFeeds.value = feeds
    }
}
