package com.savegram.app.data.extractor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Null-safe access to JSON whose shape changes without notice: a missing or retyped field reads as null. */
internal fun JsonElement?.at(vararg path: String): JsonElement? =
    path.fold(this) { node, key -> (node as? JsonObject)?.get(key) }

internal fun JsonElement?.str(vararg path: String): String? =
    (at(*path) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

internal fun JsonElement?.long(vararg path: String): Long = str(*path)?.toDoubleOrNull()?.toLong() ?: 0

internal fun JsonElement?.int(vararg path: String): Int = long(*path).toInt()

internal fun JsonElement?.bool(vararg path: String): Boolean = str(*path) == "true"

internal fun JsonElement?.list(vararg path: String): List<JsonElement> = at(*path) as? JsonArray ?: emptyList()

internal fun parseJsonObject(text: String): JsonObject? =
    runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

/** JSON that contains [text], from a web page or from an answer with one object per line. */
internal fun objects(page: String, text: String): Sequence<JsonObject> =
    blocks(page, "\"$text") + page.lineSequence().filter { text in it }.mapNotNull { parseJsonObject(it.removePrefix("for (;;);")) }

/** The JSON in those scripts of a web page that contain [text]. */
internal fun blocks(html: String?, text: String): Sequence<JsonObject> =
    html.orEmpty().splitToSequence("</script>").filter { text in it }
        .mapNotNull { parseJsonObject(it.substring(it.indexOf('>', it.lastIndexOf("<script")) + 1)) }

internal fun find(node: JsonElement, matches: (JsonObject) -> Boolean): JsonObject? = when (node) {
    is JsonObject -> if (matches(node)) node else node.values.firstNotNullOfOrNull { find(it, matches) }
    is JsonArray -> node.firstNotNullOfOrNull { find(it, matches) }
    else -> null
}

/** [node] and everything inside it, outermost first. */
internal fun walk(node: JsonElement?): Sequence<JsonObject> = sequence {
    when (node) {
        is JsonObject -> {
            yield(node)
            node.values.forEach { yieldAll(walk(it)) }
        }
        is JsonArray -> node.forEach { yieldAll(walk(it)) }
        else -> Unit
    }
}
