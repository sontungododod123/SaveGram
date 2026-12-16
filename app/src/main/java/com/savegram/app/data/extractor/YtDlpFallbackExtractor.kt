package com.savegram.app.data.extractor

import android.content.Context
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.net.SessionCookieJar
import com.savegram.app.data.net.domain
import com.savegram.app.data.net.isValidCookiePart
import com.savegram.app.data.net.parseCookieHeader
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Second opinion for single posts, backed by the bundled yt-dlp. Slow to start, so it only runs after a failure. */
@Singleton
internal class YtDlpFallbackExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cookies: SessionCookieJar,
) : MediaExtractor {
    override fun supports(target: LinkTarget) = target is LinkTarget.Post

    override suspend fun extract(target: LinkTarget): List<MediaPost> = withContext(Dispatchers.IO) {
        target as LinkTarget.Post
        val session = cookies.all(target.platform)
        val jar = File.createTempFile("yt", ".txt", context.cacheDir)
        try {
            val request = YoutubeDLRequest(target.url).addOption("--dump-single-json").addOption("--no-warnings")
            if (session.isNotEmpty()) {
                val content = formatNetscapeCookies(target.platform, session)
                if (content.isNotEmpty()) {
                    jar.writeText(content)
                    request.addOption("--cookies", jar.path)
                }
            }
            val out = runInterruptible {
                YoutubeDL.getInstance().init(context)
                YoutubeDL.getInstance().execute(request).out
            }
            val json = parseJsonObject(out.substring(out.indexOf('{').coerceAtLeast(0)))
            json.list("entries").ifEmpty { listOfNotNull(json) }.firstNotNullOfOrNull { it.str("cookies") ?: it.list("formats").firstNotNullOfOrNull { f -> f.str("cookies") } }
                ?.let { cookies.adopt(target.platform, YtDlpParser.cookies(it)) }
            listOf(YtDlpParser.post(json, target) ?: throw AppException(ErrorKind.PARSE, "yt-dlp gave no media"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("yt-dlp", "failed", e)
            throw AppException(ErrorKind.UNKNOWN, "yt-dlp", e)
        } finally {
            runCatching { if (jar.exists()) jar.writeBytes(ByteArray(0)) }
            jar.delete()
        }
    }

    /** Fetches the current yt-dlp release from its GitHub page. Returns the version in use afterwards. */
    suspend fun update(): String? = withContext(Dispatchers.IO) {
        YoutubeDL.getInstance().init(context)
        YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
        YoutubeDL.getInstance().versionName(context)
    }

    companion object {
        fun formatNetscapeCookies(platform: Platform, values: Map<String, String>): String {
            val safe = values.filter { (name, value) -> isValidCookiePart(name, value) }
            if (safe.isEmpty()) return ""
            return buildString {
                appendLine("# Netscape HTTP Cookie File")
                safe.forEach { (name, value) -> appendLine(".${platform.domain}\tTRUE\t/\tTRUE\t0\t$name\t$value") }
            }
        }

        fun cleanupOrphanedCookieFiles(cacheDir: File) {
            cacheDir.listFiles { _, name -> name.startsWith("yt") && name.endsWith(".txt") }?.forEach { file ->
                runCatching {
                    if (file.isFile) {
                        file.writeBytes(ByteArray(0))
                        file.delete()
                    }
                }
            }
        }
    }
}

internal object YtDlpParser {
    private val ATTRIBUTES = setOf("domain", "path", "expires", "max-age", "samesite", "version", "comment")

    /** yt-dlp prints cookies as one Set-Cookie-like line. */
    fun cookies(line: String): Map<String, String> =
        parseCookieHeader(line).filterKeys { it.lowercase() !in ATTRIBUTES }.mapValues { it.value.trim('"') }

    fun post(json: JsonElement?, target: LinkTarget.Post): MediaPost? {
        val entries = json.list("entries").ifEmpty { listOfNotNull(json) }
        val head = entries.firstOrNull() ?: return null
        val user = target.username
            ?: listOf("channel", "uploader_id", "uploader").firstNotNullOfOrNull { head.str(it) ?: json.str(it) } ?: "unknown"
        val caption = json.str("description") ?: head.str("description").orEmpty()
        val takenAt = maxOf(json.long("timestamp"), head.long("timestamp"))
        val items = entries.mapIndexedNotNull { index, entry ->
            val variants = entry.list("formats").filter(::playable).map(::variant)
                .sortedWith(compareBy<MediaVariant> { it.watermark }.thenByDescending { it.width.toLong() * it.height }.thenByDescending { it.bitrate })
                .distinctBy { Triple(it.width, it.height, it.watermark) }
                .ifEmpty { listOfNotNull(entry.takeIf(::playable)?.let(::variant)) }
                .ifEmpty { return@mapIndexedNotNull null }
            MediaItem(
                target.platform, target.id, index, user, MediaType.VIDEO, variants, target.url,
                entry.str("thumbnail"), entry.int("duration"), takenAt, caption,
            )
        }
        if (items.isEmpty()) return null
        return MediaPost(target.platform, target.id, user, head.str("uploader").orEmpty(), caption, takenAt, target.url, items)
    }

    /** Only single HTTPS files with both picture and sound: there is no FFmpeg on board to merge separate tracks. */
    private fun playable(f: JsonElement): Boolean =
        f.str("url")?.startsWith("https://", ignoreCase = true) == true &&
            f.str("vcodec") != "none" && f.str("acodec") != "none" &&
            f.str("protocol").let { it == null || it.equals("https", ignoreCase = true) }

    private fun variant(f: JsonElement) = MediaVariant(
        f.str("url")!!, f.int("width"), f.int("height"), f.long("tbr") * 1000,
        maxOf(f.long("filesize"), f.long("filesize_approx")),
        watermark = "watermark" in f.str("format_note").orEmpty().lowercase() || f.str("format_id") == "download",
    )
}
