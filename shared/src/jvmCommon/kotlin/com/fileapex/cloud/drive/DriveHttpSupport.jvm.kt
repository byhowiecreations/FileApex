package com.fileapex.cloud.drive

import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import kotlinx.serialization.json.Json

internal const val DRIVE_FILES_URL = "https://www.googleapis.com/drive/v3/files"
internal const val DRIVE_UPLOAD_URL = "https://www.googleapis.com/upload/drive/v3/files"
internal const val DRIVE_MAX_RETRIES = 5

internal val driveJson = Json { ignoreUnknownKeys = true }

internal fun HttpRequestBuilder.driveApiTimeout(
    requestMs: Long = 45_000L,
    connectMs: Long = 15_000L
) {
    timeout {
        requestTimeoutMillis = requestMs
        connectTimeoutMillis = connectMs
        socketTimeoutMillis = requestMs
    }
}

internal fun isDriveAuthFailure(status: Int, body: String): Boolean {
    if (status == 401) return true
    if (status != 403) return false
    return "Invalid Credentials" in body ||
        "invalid_token" in body ||
        "authError" in body ||
        "UNAUTHENTICATED" in body
}

internal fun backoffMs(attempt: Int): Long {
    val base = 1_000L shl (attempt - 1).coerceAtMost(4)
    return base.coerceAtMost(16_000L)
}

internal fun jsonString(value: String): String {
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}
