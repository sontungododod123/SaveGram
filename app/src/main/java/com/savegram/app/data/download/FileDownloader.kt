package com.savegram.app.data.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** Streams one URL into a file and picks up where an earlier attempt stopped. */
class FileDownloader(private val client: Call.Factory) {

    /**
     * Appends to [part] if it already holds the start of the same file. [expectedTotal] is the full size seen on the
     * earlier attempt (0 if unknown): a server offering a different size has a different file, so that one starts over.
     */
    suspend fun download(
        url: String,
        part: File,
        expectedTotal: Long = 0,
        maxBytes: Long = 0,
        onTotal: suspend (Long) -> Unit = {},
        onBytes: (read: Int, done: Long, total: Long) -> Unit = { _, _, _ -> },
    ): Unit = withContext(Dispatchers.IO) {
        if (maxBytes > 0 && expectedTotal > maxBytes) throw IOException("file exceeds limit")
        val have = if (expectedTotal > 0) part.length() else 0
        if (maxBytes > 0 && have > maxBytes) throw IOException("file exceeds limit")
        if (have > 0 && have == expectedTotal) return@withContext
        if (have in 1 until expectedTotal) {
            val resumed = fetch(url, have) { response ->
                if (response.code == 206 && continues(response, have, expectedTotal)) {
                    copy(response, part, have, expectedTotal, maxBytes, onBytes)
                    true
                } else if (response.isSuccessful || response.code == 416) {
                    false // ranges not supported, or not the same file any more
                } else {
                    throw HttpStatusException(response.code)
                }
            }
            if (resumed) return@withContext
        }
        fetch(url, 0) { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            val total = response.body.contentLength().coerceAtLeast(0)
            if (maxBytes > 0 && total > maxBytes) throw IOException("file exceeds limit")
            onTotal(total)
            copy(response, part, 0, total, maxBytes, onBytes)
        }
    }

    /** Content-Range looks like "bytes 100-999/1000". */
    private fun continues(response: Response, from: Long, total: Long): Boolean {
        val range = response.header("Content-Range").orEmpty()
        return range.substringAfter("bytes ", "").substringBefore('-').toLongOrNull() == from &&
            range.substringAfter('/', "").toLongOrNull() == total
    }

    private suspend fun copy(response: Response, part: File, start: Long, total: Long, maxBytes: Long, onBytes: (Int, Long, Long) -> Unit) {
        val context = currentCoroutineContext()
        var done = start
        FileOutputStream(part, start > 0).use { out ->
            val input = response.body.byteStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                context.ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                done += read
                if (maxBytes > 0 && done > maxBytes) throw IOException("file exceeds limit")
                out.write(buffer, 0, read)
                onBytes(read, done, total)
            }
        }
        if (total > 0 && done != total) throw IOException("connection closed at $done of $total bytes")
        if (done == 0L) throw IOException("empty file")
    }

    /** Runs a blocking call that a coroutine cancellation interrupts at once, even in the middle of a read. */
    private suspend fun <T> fetch(url: String, from: Long, use: suspend (Response) -> T): T = coroutineScope {
        val request = Request.Builder().url(url).apply { if (from > 0) header("Range", "bytes=$from-") }.build()
        val call = client.newCall(request)
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { use(it) }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            watcher.cancel()
        }
    }
}
