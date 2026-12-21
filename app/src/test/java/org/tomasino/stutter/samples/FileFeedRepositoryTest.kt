package org.tomasino.stutter.samples

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileFeedRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "library/feeds.json") }

    @Test
    fun feedsSurviveARestartInTheOrderAdded() = runBlocking {
        val first = ArticleSource.feed("https://a.example/feed", "A")
        val second = ArticleSource.feed("https://b.example/rss", null)
        FileFeedRepository(file).run {
            add(first)
            add(second)
            add(first)
        }

        val reopened = FileFeedRepository(file)
        reopened.refresh()
        assertEquals(listOf(first, second), reopened.feeds.value)
        assertEquals("b.example", reopened.feeds.value[1].title)

        reopened.remove(first.id)
        assertEquals(listOf(second), reopened.feeds.value)
    }

    @Test
    fun damagedFileCountsAsNoFeeds() = runBlocking {
        file.parentFile!!.mkdirs()
        file.writeText("{not json")
        val repository = FileFeedRepository(file)
        repository.refresh()
        assertEquals(emptyList<ArticleSource>(), repository.feeds.value)
    }
}
