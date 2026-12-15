package com.savegram.app.data.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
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
 * Puts a video without sound and its soundtrack into one .mp4 without re-encoding. Media3 instead of Android's own muxer,
 * which takes AV1 from Android 14 on only and VP9 not at all.
 */
@OptIn(UnstableApi::class)
object AvJoiner {
    private class Track(val source: MediaExtractorCompat, val id: Int)

    fun join(context: Context, video: File, sound: File, output: File) {
        val sources = mutableListOf<MediaExtractorCompat>()
        try {
            Mp4Muxer.Builder(SeekableMuxerOutput.of(FileOutputStream(output))).build().use { muxer ->
                val tracks = listOf(video to "video/", sound to "audio/").map { (file, kind) ->
                    val source = MediaExtractorCompat(context).also(sources::add)
                    source.setDataSource(Uri.fromFile(file), 0)
                    val index = (0 until source.trackCount).firstOrNull {
                        MediaFormatUtil.createFormatFromMediaFormat(source.getTrackFormat(it)).sampleMimeType.orEmpty().startsWith(kind)
                    } ?: throw AppException(ErrorKind.PARSE, "no $kind track")
                    source.selectTrack(index)
                    // Sound often starts with a little lead-in before zero. The muxer would move all of it behind the picture.
                    while (source.sampleTrackIndex >= 0 && source.sampleTime < 0) source.advance()
                    Track(source, muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(source.getTrackFormat(index))))
                }
                var buffer = ByteBuffer.allocateDirect(1024 * 1024)
                while (true) {
                    // In the order they play, so that a player never has to jump back and forth in the file.
                    val track = tracks.filter { it.source.sampleTrackIndex >= 0 }.minByOrNull { it.source.sampleTime } ?: break
                    val size = track.source.sampleSize.toInt()
                    if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size * 2)
                    buffer.clear()
                    val read = track.source.readSampleData(buffer, 0)
                    buffer.position(0).limit(read)
                    val flags = if (track.source.sampleFlags and C.BUFFER_FLAG_KEY_FRAME != 0) C.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(track.id, buffer, BufferInfo(track.source.sampleTime, read, flags))
                    track.source.advance()
                }
            }
        } finally {
            sources.forEach { it.release() }
        }
    }
}
