package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** `share-port.json`: the port the running app serves on, which the browser extension's helper reads. It never holds a token or key. */
object SharePortFile {
    fun payload(port: Int): String {
        require(SharePortSelection.isValid(port)) { "share port out of range" }
        return """{"port":$port}"""
    }

    fun publish(port: Int) = publish(DesktopPlatformPaths.sharePortFile(), port)

    internal fun publish(file: File, port: Int) = LocalApiFile.publish(file, payload(port))

    internal fun read(file: File): Int? {
        val text = cancellableCatching("SharePortFile: reading the port file") { file.readText() }.getOrNull() ?: return null
        val port = cancellableCatching("SharePortFile: parsing the port file") { Json.parseToJsonElement(text).jsonObject["port"]?.jsonPrimitive?.int }.getOrNull()
        return port?.takeIf(SharePortSelection::isValid)
    }
}
