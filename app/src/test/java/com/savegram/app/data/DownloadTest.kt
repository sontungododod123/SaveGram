package com.savegram.app.data

import com.savegram.app.data.download.FileDownloader
import com.savegram.app.data.download.FileKind
import com.savegram.app.data.download.HttpStatusException
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.parseCookieHeader
import com.savegram.app.domain.model.MediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.TimeUnit

class DownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val server = MockWebServer()
    private val data = ByteArray(1000) { (it % 251).toByte() }
    private val downloader = FileDownloader(OkHttpClient())
    private val part by lazy { folder.root.resolve("1.part") }
    private val url get() = server.url("/file").toString()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun body(bytes: ByteArray) = Buffer().write(bytes)
    private fun partial(from: Int, total: Int = data.size, bytes: ByteArray = data) = MockResponse.Builder().code(206)
        .addHeader("Content-Range", "bytes $from-${total - 1}/$total").body(body(bytes.copyOfRange(from, bytes.size))).build()
    private fun full(bytes: ByteArray = data) = MockResponse.Builder().body(body(bytes)).build()

    @Test fun downloadsFromScratch() = runBlocking {
        server.enqueue(full())
        var total = 0L
        downloader.download(url, part, onTotal = { total = it })
        assertArrayEquals(data, part.readBytes())
        assertEquals(1000, total)
        assertNull(server.takeRequest().headers["Range"])
    }

    @Test fun resumesWhereItStopped() = runBlocking {
        part.writeBytes(data.copyOf(400))
        server.enqueue(partial(400))
        downloader.download(url, part, expectedTotal = 1000)
        assertArrayEquals(data, part.readBytes())
        assertEquals("bytes=400-", server.takeRequest().headers["Range"])
    }

    @Test fun startsOverWhenTheServerIgnoresRanges() = runBlocking {
        part.writeBytes(ByteArray(400))
        server.enqueue(full())
        server.enqueue(full())
        downloader.download(url, part, expectedTotal = 1000)
        assertArrayEquals(data, part.readBytes())
    }

    @Test fun startsOverWhenTheFileChanged() = runBlocking {
        val other = ByteArray(700) { 7 }
        part.writeBytes(data.copyOf(400))
        server.enqueue(partial(400, total = 700, bytes = other))
        server.enqueue(full(other))
        downloader.download(url, part, expectedTotal = 1000)
        assertArrayEquals(other, part.readBytes())
    }

    @Test fun doesNotAskAgainForACompleteFile() = runBlocking {
        part.writeBytes(data)
        downloader.download(url, part, expectedTotal = 1000)
        assertEquals(0, server.requestCount)
    }

    @Test fun reportsErrorsAndKeepsThePartialFile() {
        part.writeBytes(data.copyOf(400))
        server.enqueue(MockResponse(code = 403))
        val e = assertThrows(HttpStatusException::class.java) { runBlocking { downloader.download(url, part, 1000) } }
        assertEquals(403, e.code)
        assertEquals(400, part.length())
    }

    @Test fun aCutConnectionIsAnError() {
        server.enqueue(MockResponse.Builder().addHeader("Content-Length", "1000").body(body(data))
            .onResponseBody(mockwebserver3.SocketEffect.CloseSocket()).build())
        assertThrows(IOException::class.java) { runBlocking { downloader.download(url, part) } }
        assertTrue(part.length() < 1000)
    }

    @Test fun cancellingStopsABlockedRead() = runBlocking {
        server.enqueue(MockResponse.Builder().body(body(data)).bodyDelay(30, TimeUnit.SECONDS).build())
        val job = async(Dispatchers.Default) { downloader.download(url, part) }
        server.takeRequest()
        delay(200)
        withTimeout(5_000) { job.cancelAndJoin() }
    }

    @Test fun aPictureIsNotAVideo() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals(FileKind.JPEG, FileKind.of(jpeg, MediaType.IMAGE))
        assertEquals("the gallery refuses it among the videos", null, FileKind.of(jpeg, MediaType.VIDEO))
    }

    @Test fun recognisesFilesByContent() {
        fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
        val mp4 = bytes(0, 0, 0, 32) + "ftypisom".toByteArray() + ByteArray(4)
        assertEquals(FileKind.JPEG, FileKind.of(bytes(0xFF, 0xD8, 0xFF, 0xE0), MediaType.IMAGE))
        assertEquals(FileKind.WEBP, FileKind.of("RIFF....WEBPVP8 ".toByteArray(), MediaType.IMAGE))
        assertEquals(FileKind.MP4, FileKind.of(mp4, MediaType.VIDEO))
        assertEquals(FileKind.M4A, FileKind.of(mp4, MediaType.AUDIO))
        assertEquals(FileKind.MP3, FileKind.of("ID3.............".toByteArray(), MediaType.AUDIO))
        assertNull(FileKind.of("<!DOCTYPE html><".toByteArray(), MediaType.VIDEO))
        assertNull(FileKind.of(ByteArray(0), MediaType.VIDEO))
    }

    @Test fun cookieHeader() =
        assertEquals(mapOf("a" to "1", "b" to "x=="), parseCookieHeader("a=1; b=x==; broken; =empty"))

    @Test fun logHidesSecrets() {
        val line = AppLog.redact("GET https://x.com/a?sig=SECRET1 sessionid=SECRET2; csrftoken: SECRET3 {\"password\":\"SECRET4\"}")
        assertFalse(line, "SECRET" in line)
        assertTrue(line.contains("https://x.com/a"))
    }
}
