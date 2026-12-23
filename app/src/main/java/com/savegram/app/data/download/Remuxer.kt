package com.savegram.app.data.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.inspector.MediaExtractorCompat
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.SeekableMuxerOutput
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * When the frames of a video are shown, in microseconds and in the order they are stored. A part of the video can only begin at
 * one of [starts], the frames that do not build on earlier ones.
 */
class Frames(val times: List<Long>, val starts: List<Long>) {
    /** How long the video is. The last picture is shown about as long as the others. */
    val length: Long = (times.maxOrNull() ?: 0) * times.size / (times.size - 1).coerceAtLeast(1)
}

/**
 * Puts pictures and sound into new files without re-encoding: nothing gets worse, and it takes seconds. Media3 instead of Android's
 * own muxer, which takes AV1 from Android 14 on only and VP9 not at all.
 */
@OptIn(UnstableApi::class)
object Remuxer {
    private const val PICTURES = "video/"
    private const val SOUND = "audio/"

    /** One track of [file]. Nothing from [before] on is copied, and nothing behind the frame at [last]. */
    private class Input(val file: Uri, val kind: String, val before: Long = Long.MAX_VALUE, val last: Long = Long.MAX_VALUE)

    private class Track(val source: MediaExtractorCompat, val id: Int, val input: Input) {
        var over = false
        val open get() = !over && source.sampleTrackIndex >= 0 && source.sampleTime < input.before
    }

    /** A video that comes without its sound, and the sound. */
    fun join(context: Context, video: File, sound: File, output: File) =
        copy(context, listOf(Input(Uri.fromFile(video), PICTURES), Input(Uri.fromFile(sound), SOUND)), output)

    /** Only the pictures of [video]. */
    fun silent(context: Context, video: Uri, output: File) = copy(context, listOf(Input(video, PICTURES)), output)

    /** Only the sound of [video]. */
    fun sound(context: Context, video: Uri, output: File) {
        if (!hasSound(context, video)) throw AppException(ErrorKind.NO_AUDIO)
        copy(context, listOf(Input(video, SOUND)), output)
    }

    /** The part of [video] that begins with the frame at [from], one of the [Frames.starts], and ends before [to]. */
    fun cut(context: Context, video: Uri, frames: Frames, from: Long, to: Long, output: File) {
        // Frames are stored in the order they are decoded. One that is shown a little too late may be needed for one before it.
        val last = frames.times.last { it < to }
        val sound = Input(video, SOUND, before = to).takeIf { hasSound(context, video) }
        copy(context, listOfNotNull(Input(video, PICTURES, last = last), sound), output, from)
    }

    fun frames(context: Context, video: Uri): Frames {
        val (source) = open(context, video, PICTURES)
        try {
            val times = mutableListOf<Long>()
            val starts = mutableListOf<Long>()
            while (source.sampleTrackIndex >= 0) {
                times += source.sampleTime
                // What lies before zero is only there for the decoder, and [copy] leaves it out.
                if (source.sampleFlags and C.BUFFER_FLAG_KEY_FRAME != 0 && source.sampleTime >= 0) starts += source.sampleTime
                source.advance()
            }
            return Frames(times, starts)
        } finally {
            source.release()
        }
    }

    private fun hasSound(context: Context, video: Uri): Boolean {
        val source = MediaExtractorCompat(context)
        try {
            source.setDataSource(video, 0)
            return source.find(SOUND) != null
        } finally {
            source.release()
        }
    }

    private fun MediaExtractorCompat.find(kind: String): Pair<Int, Format>? = (0 until trackCount).asSequence()
        .map { it to MediaFormatUtil.createFormatFromMediaFormat(getTrackFormat(it)) }.find { (_, format) -> format.sampleMimeType.orEmpty().startsWith(kind) }

    /** With the track of this [kind] selected. */
    private fun open(context: Context, file: Uri, kind: String): Pair<MediaExtractorCompat, Format> {
        val source = MediaExtractorCompat(context)
        try {
            source.setDataSource(file, 0)
            val (index, format) = source.find(kind) ?: throw AppException(ErrorKind.PARSE, "no $kind track")
            source.selectTrack(index)
            return source to format
        } catch (e: Exception) {
            source.release()
            throw e
        }
    }

    /** [from] becomes the beginning. What is shown or heard before it is left out. */
    private fun copy(context: Context, inputs: List<Input>, output: File, from: Long = 0) {
        val sources = mutableListOf<MediaExtractorCompat>()
        try {
            // Otherwise 400 kB are kept free at the start of every file, more than many a sound has.
            Mp4Muxer.Builder(SeekableMuxerOutput.of(FileOutputStream(output))).setAttemptStreamableOutputEnabled(false).build().use { muxer ->
                val tracks = inputs.map { input ->
                    val (source, format) = open(context, input.file, input.kind)
                    sources += source
                    if (from > 0) source.seekTo(from, MediaExtractorCompat.SEEK_TO_PREVIOUS_SYNC)
                    Track(source, muxer.addTrack(format), input)
                }
                var buffer = ByteBuffer.allocateDirect(1024 * 1024)
                while (true) {
                    // In the order they play, so that a player never has to jump back and forth in the file.
                    val track = tracks.filter { it.open }.minByOrNull { it.source.sampleTime } ?: break
                    val source = track.source
                    val time = source.sampleTime
                    // Sound often starts with a little lead-in before zero. The muxer would move all of it behind the picture.
                    if (time >= from) {
                        val size = source.sampleSize.toInt()
                        if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size * 2)
                        buffer.clear()
                        val read = source.readSampleData(buffer, 0)
                        buffer.position(0).limit(read)
                        val flags = if (source.sampleFlags and C.BUFFER_FLAG_KEY_FRAME != 0) C.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(track.id, buffer, BufferInfo(time - from, read, flags))
                    }
                    if (time == track.input.last) track.over = true
                    source.advance()
                }
            }
        } finally {
            sources.forEach { it.release() }
        }
    }
}
