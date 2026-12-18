package com.deptos.android.data.repository

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal fun JsonObjectBuilder.putDiff(name: String, current: String?, next: String?) {
    if (current != next) put(name, next?.let { JsonPrimitive(it) } ?: JsonNull)
}

internal fun JsonObjectBuilder.putDiffValue(name: String, current: String, next: String) {
    if (current != next) put(name, JsonPrimitive(next))
}

internal fun JsonObjectBuilder.putDiff(name: String, current: Int, next: Int) {
    if (current != next) put(name, JsonPrimitive(next))
}

internal fun JsonObjectBuilder.putDiff(name: String, current: Int?, next: Int?) {
    if (current != next) put(name, next?.let { JsonPrimitive(it) } ?: JsonNull)
}

internal fun JsonObjectBuilder.putDiff(name: String, current: Boolean, next: Boolean) {
    if (current != next) put(name, JsonPrimitive(next))
}

internal fun mergePatch(base: JsonObject?, delta: JsonObject): JsonObject = buildJsonObject {
    base?.forEach { (key, value) -> put(key, value) }
    delta.forEach { (key, value) -> put(key, value) }
}
