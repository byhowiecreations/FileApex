package com.fileapex.push

import com.fileapex.util.cancellableCatching
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Asks the FileApex relay (`POST /api/push`), which holds the Apple key, to show the one notification it knows. It is
 * given the push address and this device's name, and nothing about the file.
 */
internal class PushRelayClient(
    private val httpClient: () -> HttpClient,
    private val senderName: () -> String,
    private val endpoint: String = DEFAULT_ENDPOINT
) {
    suspend fun fileWaiting(address: PushAddress): PushResult = cancellableCatching {
        val response = httpClient().post(endpoint) {
            timeout { requestTimeoutMillis = TIMEOUT_MS }
            contentType(ContentType.Application.Json)
            setBody(
                buildJsonObject {
                    put("token", address.token)
                    put("sandbox", address.sandbox)
                    put("name", senderName().ifBlank { "FileApex" })
                }.toString()
            )
        }
        when {
            response.status.isSuccess() -> PushResult.Sent
            response.status == HttpStatusCode.Gone -> PushResult.Dead
            else -> PushResult.Failed.also { println("PushRelayClient: relay refused (${response.status.value})") }
        }
    }.getOrElse {
        println("PushRelayClient: relay not reached (${it::class.simpleName})")
        PushResult.Failed
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://fileapex.pages.dev/api/push"
        private const val TIMEOUT_MS = 15_000L
    }
}
