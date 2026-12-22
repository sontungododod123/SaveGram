package com.savegram.app.data.download

import com.savegram.app.domain.model.MediaType
import java.io.File

/** Real type of a downloaded file, read from its first bytes: CDN headers and URL extensions are often wrong. */
enum class FileKind(val extension: String, val mime: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
    HEIC("heic", "image/heic"),
    MP4("mp4", "video/mp4"),
    M4A("m4a", "audio/mp4"),
    MP3("mp3", "audio/mpeg"),
    ;

    companion object {
        /** Null when the bytes are not media at all, e.g. an error page served with status 200. */
        fun of(file: File, type: MediaType): FileKind? {
            val head = ByteArray(16)
            val read = file.inputStream().use { it.read(head) }
            return of(head.copyOf(read.coerceAtLeast(0)), type)
        }

        /** Also null when it is media, but not of this [type]: the gallery keeps the three apart. */
        fun of(head: ByteArray, type: MediaType): FileKind? = detect(head, type)?.takeIf { it.mime.startsWith(type.name.lowercase() + "/") }

        private fun detect(head: ByteArray, type: MediaType): FileKind? {
            fun ascii(from: Int, to: Int) = if (head.size >= to) String(head, from, to - from, Charsets.ISO_8859_1) else ""
            fun byte(i: Int) = head.getOrElse(i) { 0 }.toInt() and 0xFF
            return when {
                byte(0) == 0xFF && byte(1) == 0xD8 -> JPEG
                ascii(1, 4) == "PNG" -> PNG
                ascii(0, 4) == "RIFF" && ascii(8, 12) == "WEBP" -> WEBP
                ascii(4, 8) == "ftyp" -> when {
                    type == MediaType.IMAGE && ascii(8, 12) in setOf("heic", "heix", "mif1", "msf1", "hevc") -> HEIC
                    type == MediaType.AUDIO -> M4A
                    else -> MP4
                }
                ascii(0, 3) == "ID3" || (byte(0) == 0xFF && byte(1) and 0xE0 == 0xE0) -> MP3
                else -> null
            }
        }
    }
}
