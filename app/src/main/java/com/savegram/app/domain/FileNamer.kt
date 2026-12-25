package com.savegram.app.domain

import com.savegram.app.domain.model.Platform
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Builds file names (without extension) from the user's template. */
object FileNamer {
    const val DEFAULT_TEMPLATE = "{platform}_{username}_{date}_{id}_{index}"
    private const val MAX_LENGTH = 120
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")
    private val DEFAULT_NAME = Regex("""^(${Platform.entries.joinToString("|") { it.label }})_(.+?)_\d{8}_""")
    private val ILLEGAL = Regex("""[\\/:*?"<>|\p{Cntrl}]+""")

    /** [takenAt] and [now] are epoch seconds; [index] is zero-based and printed from 1. */
    fun name(
        template: String,
        platform: Platform,
        username: String,
        takenAt: Long,
        id: String,
        index: Int,
        now: Long = Instant.now().epochSecond,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val date = DATE.format(Instant.ofEpochSecond(if (takenAt > 0) takenAt else now).atZone(zone))
        val values = mapOf(
            "platform" to platform.label,
            "username" to username,
            "date" to date,
            "id" to id,
            "index" to (index + 1).toString(),
        )
        // One pass, so a username that itself contains "{id}" is never expanded.
        val raw = Regex("""\{(\w+)\}""").replace(template) { values[it.groupValues[1]] ?: it.value }
        return sanitize(raw).ifEmpty { sanitize("${platform.label}_${id}_${index + 1}") }
    }

    /** Whose file this is, if its name was built from the [DEFAULT_TEMPLATE]. */
    fun owner(name: String): Pair<Platform, String>? {
        val (label, username) = DEFAULT_NAME.find(name)?.destructured ?: return null
        return Platform.entries.first { it.label == label } to username
    }

    /** Safe as a single path segment: no separators, no leading dots (hidden or ".."), bounded length. */
    fun sanitize(raw: String): String =
        raw.replace(ILLEGAL, "_").trim().trimStart('.').take(MAX_LENGTH).trim().trimEnd('.')
}
