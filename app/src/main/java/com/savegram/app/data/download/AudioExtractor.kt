package com.savegram.app.data.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import java.io.File
import java.nio.ByteBuffer

/** Copies the soundtrack of a video into an .m4a file without re-encoding, so nothing is lost and no codec is needed. */
object AudioExtractor {
    fun extract(video: File, output: File) {
        val source = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            source.setDataSource(video.path)
            val track = (0 until source.trackCount).firstOrNull {
                source.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: throw AppException(ErrorKind.NO_AUDIO)
            val format = source.getTrackFormat(track)
            source.selectTrack(track)
            val target = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val outTrack = target.addTrack(format)
            target.start()
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buffer = ByteBuffer.allocate(maxOf(size, 256 * 1024))
            val info = MediaCodec.BufferInfo()
            while (true) {
                info.size = source.readSampleData(buffer, 0)
                if (info.size < 0) break
                info.offset = 0
                info.presentationTimeUs = source.sampleTime
                info.flags = if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                target.writeSampleData(outTrack, buffer, info)
                source.advance()
            }
            target.stop()
        } finally {
            source.release()
            muxer?.release()
        }
    }
}
