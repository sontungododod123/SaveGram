package com.savegram.app.domain.link

import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Platform.INSTAGRAM
import com.savegram.app.domain.model.Platform.TIKTOK
import java.net.URI
import java.util.Base64

/** What a pasted link points at. */
sealed interface LinkTarget {
    data class Post(val platform: Platform, val id: String, val username: String?, val url: String) : LinkTarget

    /** [id] is null for "all current stories of this user". */
    data class Story(val platform: Platform, val username: String, val id: String?) : LinkTarget

    data class Highlight(val id: String) : LinkTarget

    data class Profile(val platform: Platform, val username: String) : LinkTarget

    /** Needs one redirect before it can be parsed. */
    data class ShortLink(val platform: Platform, val url: String) : LinkTarget

    /** A bare "@name": the user has to say which platform. */
    data class Handle(val username: String) : LinkTarget
}

object LinkParser {
    private val URL = Regex(
        """(?<![\w.@-])(?:https?://)?(?:[\w-]+\.)*(?:tiktok\.com|instagram\.com|instagr\.am)/[^\s"'<>]+""",
        RegexOption.IGNORE_CASE,
    )
    private val HANDLE = Regex("""@?[A-Za-z0-9_][A-Za-z0-9._]{1,29}""")
    private val IG_NAME = Regex("""[A-Za-z0-9._]{1,30}""")
    private val TT_NAME = Regex("""@[A-Za-z0-9._]{1,30}""")
    private val IG_CODE = Regex("""[A-Za-z0-9_-]{5,60}""")
    private val DIGITS = Regex("""\d{5,25}""")
    private val IG_RESERVED = setOf(
        "explore", "accounts", "direct", "about", "developer", "legal", "web", "api", "graphql", "static",
        "challenge", "privacy", "directory", "emails", "session", "qr", "ar", "archive", "nametag", "your_activity",
    )

    /** Every link or handle in [text], one or many per line, without duplicates and in order. */
    fun findAll(text: String): List<String> = text.lines().flatMap { line ->
        val urls = URL.findAll(line).map { it.value.trimEnd('.', ',', ')', ']', '!', ';') }.toList()
        urls.ifEmpty { listOfNotNull(line.trim().takeIf(HANDLE::matches)) }
    }.distinct()

    /** Links only, used for the clipboard prompt where a plain word must not count as a handle. */
    fun findLinks(text: String): List<String> =
        findAll(text).filter { parse(it).let { t -> t != null && t !is LinkTarget.Handle } }

    fun parse(input: String): LinkTarget? {
        val text = input.trim()
        if (HANDLE.matches(text) && !isKnownHost(text.lowercase())) return LinkTarget.Handle(text.removePrefix("@"))
        val uri = runCatching {
            URI(if (text.contains("://")) text else "https://$text")
        }.recoverCatching {
            // Queries copied from apps sometimes hold raw characters java.net.URI rejects; nothing we need is there,
            // except the story id handled below, which is always clean.
            URI(text.substringBefore('?').let { if (it.contains("://")) it else "https://$it" })
        }.getOrNull() ?: return null
        if (uri.scheme !in setOf("http", "https")) return null
        val host = uri.host?.lowercase() ?: return null
        val path = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        return when {
            host.isIn("tiktok.com") -> tiktok(host, path)
            host.isIn("instagram.com") || host.isIn("instagr.am") -> instagram(path, uri.path.orEmpty())
            else -> null
        }
    }

    private fun String.isIn(domain: String) = this == domain || endsWith(".$domain")

    private fun isKnownHost(text: String) = listOf("tiktok.com", "instagram.com", "instagr.am").any { text.isIn(it) }

    private fun tiktok(host: String, path: List<String>): LinkTarget? {
        val first = path.firstOrNull() ?: return null
        if (host.startsWith("vm.") || host.startsWith("vt.")) return LinkTarget.ShortLink(TIKTOK, "https://$host/$first/")
        if (first == "t" && path.size > 1) return LinkTarget.ShortLink(TIKTOK, "https://www.tiktok.com/t/${path[1]}/")

        if (TT_NAME.matches(first)) {
            val user = first.drop(1)
            val id = path.getOrNull(2)?.takeIf(DIGITS::matches)
            return when (path.getOrNull(1)) {
                null -> LinkTarget.Profile(TIKTOK, user)
                "video", "photo" -> id?.let { tiktokPost(user, it) }
                "story" -> LinkTarget.Story(TIKTOK, user, id)
                "live" -> null
                else -> LinkTarget.Profile(TIKTOK, user)
            }
        }
        // m.tiktok.com/v/ID.html, /embed/v2/ID, /embed/ID, /player/v1/ID, /share/video/ID
        if (first in setOf("v", "embed", "player", "share")) {
            return path.last().removeSuffix(".html").takeIf(DIGITS::matches)?.let { tiktokPost(null, it) }
        }
        return null
    }

    // TikTok serves photo posts under /video/ID too and ignores the name, so one canonical form is enough.
    private fun tiktokPost(user: String?, id: String) =
        LinkTarget.Post(TIKTOK, id, user, "https://www.tiktok.com/@${user ?: "_"}/video/$id")

    private fun instagram(path: List<String>, rawPath: String): LinkTarget? {
        val first = path.firstOrNull()?.lowercase() ?: return null
        when (first) {
            "p", "reel", "reels", "tv" -> return path.getOrNull(1)?.let { igPost(it, null, first) }
            "share" -> return if (path.size > 1) LinkTarget.ShortLink(INSTAGRAM, "https://www.instagram.com$rawPath") else null
            "stories" -> {
                val second = path.getOrNull(1) ?: return null
                if (second == "highlights") return path.getOrNull(2)?.takeIf(DIGITS::matches)?.let(LinkTarget::Highlight)
                if (!IG_NAME.matches(second)) return null
                return LinkTarget.Story(INSTAGRAM, second, path.getOrNull(2)?.takeIf(DIGITS::matches))
            }
            // Shared highlight: the path is base64 of "highlight:<id>".
            "s" -> return path.getOrNull(1)
                ?.let { runCatching { String(Base64.getUrlDecoder().decode(it.trimEnd('='))) }.getOrNull() }
                ?.substringAfter("highlight:", "")?.takeIf(DIGITS::matches)?.let(LinkTarget::Highlight)
        }
        val name = path.first()
        if (first in IG_RESERVED || !IG_NAME.matches(name)) return null
        val second = path.getOrNull(1)?.lowercase()
        if (second in setOf("p", "reel", "tv") && path.size > 2) return igPost(path[2], name, second!!)
        return LinkTarget.Profile(INSTAGRAM, name)
    }

    private fun igPost(code: String, user: String?, kind: String): LinkTarget? {
        if (!IG_CODE.matches(code)) return null
        val segment = if (kind == "reels") "reel" else kind
        return LinkTarget.Post(INSTAGRAM, code, user, "https://www.instagram.com/$segment/$code/")
    }
}
