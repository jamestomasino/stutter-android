package org.tomasino.stutter.fetcher

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

interface FileDownloader {
    /**
     * Writes the response body to [target]. [onProgress] receives a fraction, or null when the
     * server does not announce a size, and is called on a background thread.
     */
    @Throws(IOException::class)
    suspend fun download(url: String, target: File, onProgress: (Float?) -> Unit)
}

class OkHttpFileDownloader(
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FileDownloader {
    private val client = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    override suspend fun download(url: String, target: File, onProgress: (Float?) -> Unit) {
        withContext(dispatcher) {
            coroutineScope {
                val call = client.newCall(Request.Builder().url(url).build())
                val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        call.cancel()
                    }
                }
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        val body = response.body ?: throw IOException("Empty response")
                        val total = body.contentLength()
                        if (total > maxBytes) throw IOException("Response too large")
                        target.outputStream().use { output ->
                            val input = body.byteStream()
                            val buffer = ByteArray(CHUNK_SIZE)
                            var written = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                written += read
                                if (written > maxBytes) throw IOException("Response too large")
                                output.write(buffer, 0, read)
                                onProgress(if (total > 0) written.toFloat() / total else null)
                            }
                        }
                    }
                } catch (ex: IOException) {
                    // A cancelled call surfaces as an IOException.
                    ensureActive()
                    throw ex
                } finally {
                    canceller.cancel()
                }
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 200_000_000L
        private const val TIMEOUT_SECONDS = 20L
        private const val CHUNK_SIZE = 32_768
    }
}
