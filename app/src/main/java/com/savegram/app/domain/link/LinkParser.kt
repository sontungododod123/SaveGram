package com.savegram.app.domain.link

import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Platform.FACEBOOK
import com.savegram.app.domain.model.Platform.INSTAGRAM
import com.savegram.app.domain.model.Platform.TIKTOK
import java.net.URI
import java.util.Base64

/** What a pasted link points at. */
sealed interface LinkTarget {
    data class Post(val platform: Platform, val id: String, val username: String?, val url: String) : LinkTarget

    /** [id] is null for "all current stories of this user". On Facebook [username] is the number of the story tray, also for highlights. */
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
        """(?<![\w.@-])(?:https?://)?(?:[\w-]+\.)*(?:tiktok\.com|instagram\.com|instagr\.am|facebook\.com|fb\.com|fb\.watch)/[^\s"'<>]+""",
        RegexOption.IGNORE_CASE,
    )
    private val HANDLE = Regex("""@?[A-Za-z0-9_][A-Za-z0-9._]{1,29}""")
    private val IG_NAME = Regex("""[A-Za-z0-9._]{1,30}""")
    private val TT_NAME = Regex("""@[A-Za-z0-9._]{1,30}""")
    private val IG_CODE = Regex("""[A-Za-z0-9_-]{5,60}""")
    private val SHORT_CODE = Regex("""[A-Za-z0-9_-]{1,80}""")
    private val DIGITS = Regex("""\d{5,25}""")
    private val IG_RESERVED = setOf(
        "explore", "accounts", "direct", "about", "developer", "legal", "web", "api", "graphql", "static",
        "challenge", "privacy", "directory", "emails", "session", "qr", "ar", "archive", "nametag", "your_activity",
    )

    private val FB_NAME = Regex("""[\w.-]{2,100}""")
    private val FB_POST = Regex("""pfbid\w{20,100}|\d{5,25}""")
    private val FB_RESERVED = setOf(
        "groups", "watch", "marketplace", "gaming", "events", "login", "login.php", "help", "policies", "privacy", "settings",
        "hashtag", "search", "messages", "notifications", "friends", "bookmarks", "ads", "business", "recover", "checkpoint", "dialog",
        "plugins", "sharer", "sharer.php", "pages", "photo", "photo.php", "photos", "media", "permalink.php", "story.php", "stories",
        "reel", "reels", "share", "profile.php", "people", "l.php", "home.php", "public", "legal", "about", "careers", "video.php",
    )

    /**
     * Every link or handle in [text], one or many per line, without duplicates and in order. Links that lead nowhere only count
     * when there is nothing else: TikTok Lite adds one to its own advertisement to everything that is shared from it.
     */
    fun findAll(text: String): List<String> {
        val all = text.lines().flatMap { line ->
            val urls = URL.findAll(line).map { it.value.trimEnd('.', ',', ')', ']', '!', ';') }.toList()
            urls.ifEmpty { listOfNotNull(line.trim().takeIf(HANDLE::matches)) }
        }.distinct()
        return all.filter { parse(it) != null }.ifEmpty { all }
    }

    /** Links only, used for the clipboard prompt where a plain word must not count as a handle. */
    fun findLinks(text: String): List<String> =
        findAll(text).filter { parse(it).let { t -> t != null && t !is LinkTarget.Handle } }

    fun parse(input: String): LinkTarget? {
        val text = input.trim()
        if (HANDLE.matches(text) && !isKnownHost(text.lowercase())) {
            val handle = text.removePrefix("@")
            return if (isSafeSegment(handle)) LinkTarget.Handle(handle) else null
        }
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
            host.isIn("fb.watch") -> path.firstOrNull()?.takeIf(SHORT_CODE::matches)?.let { LinkTarget.ShortLink(FACEBOOK, "https://fb.watch/$it/") }
            host.isIn("facebook.com") || host.isIn("fb.com") -> facebook(path, query(uri.rawQuery), uri.path.orEmpty())
            else -> null
        }
    }

    private fun isSafeSegment(segment: String) = segment != "." && segment != ".." && segment.any { it != '.' }

    private fun String.isIn(domain: String) = this == domain || endsWith(".$domain")

    private fun isKnownHost(text: String) = listOf("tiktok.com", "instagram.com", "instagr.am", "facebook.com", "fb.com", "fb.watch").any { text.isIn(it) }

    private fun tiktok(host: String, path: List<String>): LinkTarget? {
        val first = path.firstOrNull() ?: return null
        if (host == "vm.tiktok.com" || host == "vt.tiktok.com") {
            return first.takeIf(SHORT_CODE::matches)?.let { LinkTarget.ShortLink(TIKTOK, "https://$host/$it/") }
        }
        if (first == "t" && path.size > 1) {
            return path[1].takeIf(SHORT_CODE::matches)?.let { LinkTarget.ShortLink(TIKTOK, "https://www.tiktok.com/t/$it/") }
        }

        if (TT_NAME.matches(first)) {
            val user = first.drop(1)
            if (!isSafeSegment(user)) return null
            val id = path.getOrNull(2)?.takeIf(DIGITS::matches)
            return when (path.getOrNull(1)) {
                null -> LinkTarget.Profile(TIKTOK, user)
                "video", "photo" -> id?.let { tiktokPost(user, it) }
                "story" -> LinkTarget.Story(TIKTOK, user, id)
                "live" -> null
                else -> LinkTarget.Profile(TIKTOK, user)
            }
        }
        // Some short links lead to an address without the name.
        if (first == "@") return path.getOrNull(2)?.takeIf { path[1] == "video" || path[1] == "photo" }?.takeIf(DIGITS::matches)?.let { tiktokPost(null, it) }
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
            // "/reels/audio/ID" is the page of a sound.
            "p", "reel", "reels", "tv" -> return path.getOrNull(1)?.takeIf { it != "audio" }?.let { igPost(it, null, first) }
            "share" -> {
                val rest = path.drop(1)
                if (rest.size !in 1..2 || !rest.all(SHORT_CODE::matches)) return null
                val suffix = if (rawPath.endsWith("/")) "/" else ""
                return LinkTarget.ShortLink(INSTAGRAM, "https://www.instagram.com/share/${rest.joinToString("/")}$suffix")
            }
            "stories" -> {
                val second = path.getOrNull(1) ?: return null
                if (second == "highlights") return path.getOrNull(2)?.takeIf(DIGITS::matches)?.let(LinkTarget::Highlight)
                if (!IG_NAME.matches(second) || !isSafeSegment(second)) return null
                return LinkTarget.Story(INSTAGRAM, second, path.getOrNull(2)?.takeIf(DIGITS::matches))
            }
            // Shared highlight: the path is base64 of "highlight:<id>".
            "s" -> return path.getOrNull(1)
                ?.let { runCatching { String(Base64.getUrlDecoder().decode(it.trimEnd('='))) }.getOrNull() }
                ?.substringAfter("highlight:", "")?.takeIf(DIGITS::matches)?.let(LinkTarget::Highlight)
        }
        val name = path.first()
        if (first in IG_RESERVED || !IG_NAME.matches(name) || !isSafeSegment(name)) return null
        val second = path.getOrNull(1)?.lowercase()
        if (second in setOf("p", "reel", "tv") && path.size > 2) return igPost(path[2], name, second!!)
        return LinkTarget.Profile(INSTAGRAM, name)
    }

    private fun igPost(code: String, user: String?, kind: String): LinkTarget? {
        if (!IG_CODE.matches(code)) return null
        val segment = if (kind == "reels") "reel" else kind
        return LinkTarget.Post(INSTAGRAM, code, user, "https://www.instagram.com/$segment/$code/")
    }

    private fun query(raw: String?): Map<String, String> =
        raw.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }

    private fun facebook(path: List<String>, query: Map<String, String>, rawPath: String): LinkTarget? {
        fun number(text: String?) = text?.takeIf(DIGITS::matches)
        fun post(text: String?) = text?.takeIf(FB_POST::matches)
        fun video(text: String?, user: String? = null) = number(text)?.let { fbPost(it, user, "watch/?v=$it") }
        fun photo(text: String?, user: String? = null) = number(text)?.let { fbPost(it, user, "photo/?fbid=$it") }
        val first = path.firstOrNull()?.lowercase() ?: return null
        when (first) {
            "share" -> {
                val rest = path.drop(1)
                if (rest.size !in 1..2 || !rest.all(SHORT_CODE::matches)) return null
                val suffix = if (rawPath.endsWith("/")) "/" else ""
                return LinkTarget.ShortLink(FACEBOOK, "https://www.facebook.com/share/${rest.joinToString("/")}$suffix")
            }
            "reel", "reels" -> return number(path.getOrNull(1))?.let { fbPost(it, null, "reel/$it/") }
            "watch", "video.php" -> return video(query["v"])
            "photo", "photo.php" -> return photo(query["fbid"])
            "stories" -> return number(path.getOrNull(1))?.let { LinkTarget.Story(FACEBOOK, it, path.getOrNull(2)?.let(::facebookStoryId)) }
            "permalink.php", "story.php" -> {
                val id = post(query["story_fbid"]) ?: return null
                val owner = number(query["id"]) ?: return null
                return fbPost(id, owner, "permalink.php?story_fbid=$id&id=$owner")
            }
            "media" -> return query["set"]?.removePrefix("pcb.")?.let(::number)?.let { fbPost(it, null, "media/set/?set=pcb.$it") }
            "groups" -> {
                val group = path.getOrNull(1)?.takeIf { FB_NAME.matches(it) && isSafeSegment(it) } ?: return null
                val id = if (path.size == 2) query["multi_permalinks"]?.substringBefore(',') else path.getOrNull(3)?.takeIf { path[2] == "posts" || path[2] == "permalink" }
                return post(id)?.let { fbPost(it, null, "groups/$group/posts/$it/") }
            }
            "profile.php" -> return number(query["id"])?.let { LinkTarget.Profile(FACEBOOK, it) }
            "people" -> return number(path.getOrNull(2))?.let { LinkTarget.Profile(FACEBOOK, it) }
        }
        val name = path.first()
        if (first in FB_RESERVED || !FB_NAME.matches(name) || !isSafeSegment(name)) return null
        // /name/posts/some-words/ID, /name/videos/some-words/ID and /name/photos/a.SET/ID all end with the id.
        return when (path.getOrNull(1)?.takeIf { path.size > 2 }) {
            "posts" -> post(path.last())?.let { fbPost(it, name, "$name/posts/$it") }
            "videos" -> video(path.last(), name)
            "photos" -> photo(path.last(), name)
            else -> LinkTarget.Profile(FACEBOOK, name)
        }
    }

    private fun fbPost(id: String, user: String?, path: String) = LinkTarget.Post(FACEBOOK, id, user, "https://www.facebook.com/$path")

    /** Facebook writes a story's id as base64 of "S:_ISC:number"; the number is enough to tell stories apart. */
    fun facebookStoryId(raw: String): String? = raw.takeIf(DIGITS::matches)
        ?: runCatching { String(Base64.getDecoder().decode(raw.trimEnd('='))) }.getOrNull()?.substringAfterLast(':')?.takeIf(DIGITS::matches)
}
