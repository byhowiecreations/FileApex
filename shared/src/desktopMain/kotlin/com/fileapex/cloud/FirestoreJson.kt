package com.fileapex.cloud

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A Firestore REST document body with [fields] in their typed form. */
internal fun firestoreDocument(fields: Map<String, Any>): JsonObject = buildJsonObject { put("fields", firestoreMap(fields)) }

private fun firestoreMap(fields: Map<*, *>): JsonObject = buildJsonObject {
    fields.forEach { (name, value) -> put(name.toString(), firestoreValue(value)) }
}

private fun firestoreValue(value: Any?): JsonObject = buildJsonObject {
    when (value) {
        is String -> put("stringValue", value)
        is Int, is Long -> put("integerValue", value.toString())
        is Map<*, *> -> put("mapValue", buildJsonObject { put("fields", firestoreMap(value)) })
        else -> error("No Firestore form for ${value?.let { it::class.simpleName }}")
    }
}

/** A field named here and absent from the body is deleted. */
internal fun CloudDeviceWrite.updateMask(): List<String> = (fields.keys + removed).toList()
