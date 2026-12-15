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
