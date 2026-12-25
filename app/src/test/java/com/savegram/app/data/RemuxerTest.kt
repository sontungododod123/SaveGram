package com.savegram.app.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.SeekableMuxerOutput
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.data.download.Remuxer
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.noDownloads
import com.savegram.app.ui.LibraryTest.Gallery
import com.savegram.app.ui.LibraryTest.Row
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@OptIn(UnstableApi::class)
class RemuxerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Two seconds of a NASA video as Facebook serves them, VP9 and AAC. */
    private fun clip(name: String): File {
        val data = javaClass.getResource("/av_$name.mp4")!!.readBytes()
        return file(name).apply { writeBytes(data) }
    }

    private fun file(name: String) = File(context.cacheDir, "$name.mp4")

    /** Time in milliseconds and size of everything in one track. */
    private fun samples(file: File, track: Int): List<Pair<Long, Long>> = MediaExtractorCompat(context).run {
        setDataSource(Uri.fromFile(file), 0)
        selectTrack(track)
        generateSequence { if (sampleTrackIndex < 0) null else ((sampleTime + 500) / 1000 to sampleSize).also { advance() } }.toList().also { release() }
    }

    private fun tracks(file: File) = MediaExtractorCompat(context).run {
        setDataSource(Uri.fromFile(file), 0)
        trackCount.also { release() }
    }

    /**
     * Six seconds with ten frames each. Every twentieth is a complete picture. The others are stored in pairs with the later one
     * first, as encoders do when a frame builds on one that is shown after it; the very last before a complete picture follows that.
     */
    private fun long(): File {
        val format = MediaExtractorCompat(context).run {
            setDataSource(Uri.fromFile(clip("video")), 0)
            MediaFormatUtil.createFormatFromMediaFormat(getTrackFormat(0)).also { release() }
        }
        val order = buildList {
            for (first in 0 until 60 step 20) {
                add(first)
                if (first > 0) add(first - 1)
                for (pair in first + 1 until first + 18 step 2) { add(pair + 1); add(pair) }
            }
        }
        return file("long").also { output ->
            Mp4Muxer.Builder(SeekableMuxerOutput.of(FileOutputStream(output))).build().use { muxer ->
                val track = muxer.addTrack(format)
                order.forEach {
                    val data = ByteBuffer.allocateDirect(100 + it)
                    muxer.writeSampleData(track, data, BufferInfo(it * 100_000L, data.capacity(), if (it % 20 == 0) C.BUFFER_FLAG_KEY_FRAME else 0))
                }
            }
        }
    }

    @Test fun theSoundOfAVideoIsTakenOutUnchanged() {
        val both = file("both").also { Remuxer.join(context, clip("video"), clip("sound"), it) }
        val sound = file("only").also { Remuxer.sound(context, Uri.fromFile(both), it) }
        assertEquals(1, tracks(sound))
        val before = samples(both, 1)
        val after = samples(sound, 0)
        assertTrue(before.size > 20)
        assertEquals(before.map { it.second }, after.map { it.second })
        before.zip(after).forEach { (a, b) -> assertTrue("without the short silence at the start: $a, $b", abs(a.first - before[0].first - b.first) <= 1) }
        val silent = assertThrows(AppException::class.java) { Remuxer.sound(context, Uri.fromFile(clip("video")), file("none")) }
        assertEquals(ErrorKind.NO_AUDIO, silent.kind)
    }

    @Test fun aPartOfAVideoBeginsAtACompletePictureAndKeepsWhatItNeeds() {
        val video = Uri.fromFile(long())
        val frames = Remuxer.frames(context, video)
        assertEquals(59, frames.times.size) // the last one has no picture after it
        assertEquals(listOf(0L, 2_000_000L, 4_000_000L), frames.starts)
        val part = file("part").also { Remuxer.cut(context, video, frames, 2_000_000, 2_950_000, it) }
        val stored = samples(part, 0)
        assertEquals("1.9 s belongs to the part before", listOf(0L, 200L, 100L, 400L, 300L, 600L, 500L, 800L, 700L, 1000L, 900L), stored.map { it.first })
        assertEquals("the very same frames", listOf(120L, 122L, 121L, 124L, 123L, 126L, 125L, 128L, 127L, 130L, 129L), stored.map { it.second })
        assertEquals(listOf(0L), Remuxer.frames(context, Uri.fromFile(part)).starts)
    }

    @Test fun whatIsMadeOfAVideoIsSavedNextToIt() = runBlocking {
        Gallery.source = file("both").also { Remuxer.join(context, long(), clip("sound"), it) }
        Gallery.rows = mutableListOf(Row(3, "video", "/storage/emulated/0/Movies/SaveGram/TikTok/demo/three.mp4", 100, 9_000))
        Robolectric.buildContentProvider(Gallery::class.java).create("media")
        val settings = object : SettingsRepository {
            override val settings = flowOf(AppSettings())
            override suspend fun update(change: (AppSettings) -> AppSettings) = error("not used")
        }
        val saver = MediaSaver(context, settings, noDownloads)
        val video = Uri.parse("content://media/external/video/media/3")
        val written = File(context.cacheDir, "written")
        try {
            val sound = saver.saveSound(video)
            assertEquals("three.m4a" to "audio/mp4", sound.name to sound.mime)
            assertEquals("Music/SaveGram", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
            assertEquals(1, tracks(written))
            written.delete()
            val cut = saver.saveCut(video, saver.frames(video), 2_000_000, 3_000_000)
            assertEquals("three_2000-3000ms.mp4" to "video/mp4", cut.name to cut.mime)
            assertEquals("DCIM/SaveGram", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
            assertEquals(0L, samples(written, 0).first().first)
            assertEquals("nothing is left behind", emptyList<String>(), context.cacheDir.list()!!.filter { it.startsWith("made") })
        } finally {
            Gallery.source = null
        }
    }

    @Test fun theSoundIsCutAlongWithThePicture() {
        val both = file("both").also { Remuxer.join(context, long(), clip("sound"), it) }
        val video = Uri.fromFile(both)
        val frames = Remuxer.frames(context, video)
        val start = file("start").also { Remuxer.cut(context, video, frames, 0, 1_000_000, it) }
        assertEquals(2, tracks(start))
        val sound = samples(start, 1)
        assertEquals(samples(both, 1).filter { it.first < 1_000 }, sound)
        assertTrue("${sound.last()}", sound.last().first in 900..999)
        // The sound is two seconds long, so nothing of it is left here.
        val rest = file("rest").also { Remuxer.cut(context, video, frames, 4_000_000, 5_000_000, it) }
        assertEquals(1, tracks(rest))
        assertEquals(0L, samples(rest, 0).first().first)
    }
}
