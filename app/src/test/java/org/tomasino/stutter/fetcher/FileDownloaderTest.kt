package org.tomasino.stutter.fetcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class FileDownloaderTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val server = MockWebServer()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun followsRedirectsAndReportsProgress() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/real"))
        server.enqueue(MockResponse().setBody("x".repeat(100_000)))
        val target = folder.newFile()
        val progress = mutableListOf<Float?>()

        OkHttpFileDownloader().download(server.url("/start").toString(), target) { progress += it }

        assertEquals(100_000L, target.length())
        assertEquals(1f, progress.last())
    }

    @Test
    fun rejectsErrorsAndOversizedFilesWithAndWithoutDeclaredLength() {
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setBody("x".repeat(500)))
        server.enqueue(MockResponse().setChunkedBody("x".repeat(500), 50))
        repeat(3) {
            val result = runCatching {
                runBlocking {
                    OkHttpFileDownloader(maxBytes = 100).download(server.url("/").toString(), folder.newFile()) {}
                }
            }
            assertTrue(result.exceptionOrNull() is IOException)
        }
    }

    @Test(timeout = 10_000)
    fun cancellingAbortsAStalledRequest() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = async(Dispatchers.Default) {
            runCatching {
                OkHttpFileDownloader().download(server.url("/").toString(), folder.newFile()) {}
            }.exceptionOrNull()
        }
        delay(300)
        job.cancelAndJoin()

        assertTrue(job.isCancelled || job.await() is CancellationException)
    }
}
