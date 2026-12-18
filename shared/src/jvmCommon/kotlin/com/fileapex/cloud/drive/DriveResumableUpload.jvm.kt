package com.fileapex.cloud.drive

import com.fileapex.di.FileApexServices
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The resumable-upload conversation with Drive: open a session, probe it, send ranges and find the finished file. */
internal object DriveResumableUpload {
    private const val CHUNK_BYTES = 256 * 1024 * 8

    internal suspend fun initiate(
        token: String,
        fileName: String,
        mimeType: String,
        size: Long,
        folderId: String
    ): String {
        val metadata =
            """{"name":${jsonString(fileName)},"parents":[${jsonString(folderId)}]}"""
        val response = FileApexServices.httpClient.post(DRIVE_UPLOAD_URL) {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("uploadType", "resumable")
            header("X-Upload-Content-Type", mimeType)
            header("X-Upload-Content-Length", size.toString())
            contentType(ContentType.Application.Json)
            driveApiTimeout()
            setBody(metadata)
        }
        if (isDriveAuthFailure(response.status.value, "")) {
            throw DriveUnauthorizedException("Drive upload init unauthorized")
        }
        if (!response.status.isSuccess()) {
            val body = response.bodyAsText()
            driveLogError("upload init HTTP ${response.status.value} ${body.take(180)}")
            if (isDriveAuthFailure(response.status.value, body)) {
                throw DriveUnauthorizedException("Drive upload init unauthorized")
            }
            throw DriveHttpException(response.status.value, body.take(400))
        }
        return response.headers[HttpHeaders.Location]
            ?: throw DriveHttpException(response.status.value, "Missing resumable session URL")
    }

    internal suspend fun putChunks(
        sessionUrl: String,
        token: String,
        file: File,
        remoteName: String,
        size: Long,
        startOffset: Long,
        onProgress: ((Long, Long) -> Unit)?
    ): String {
        var offset = startOffset
        var uploadedId: String? = null
        RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(CHUNK_BYTES)
            while (offset < size) {
                val toRead = min(CHUNK_BYTES.toLong(), size - offset).toInt()
                raf.seek(offset)
                raf.readFully(buffer, 0, toRead)
                val chunk = buffer.copyOf(toRead)
                val end = offset + toRead - 1
                var attempt = 0
                while (true) {
                    val response = FileApexServices.httpClient.put(sessionUrl) {
                        header(HttpHeaders.Authorization, "Bearer $token")
                        header(HttpHeaders.ContentLength, toRead.toString())
                        header(HttpHeaders.ContentRange, "bytes $offset-$end/$size")
                        contentType(ContentType.Application.OctetStream)
                        driveApiTimeout(requestMs = 120_000L, connectMs = 20_000L)
                        setBody(chunk)
                    }
                    when {
                        isDriveAuthFailure(response.status.value, "") ->
                            throw DriveUnauthorizedException("Drive chunk unauthorized")
                        response.status.value == 308 -> {
                            offset = parseNextOffset(response, offset + toRead)
                            onProgress?.invoke(offset, size)
                            break
                        }
                        response.status.isSuccess() -> {
                            uploadedId = driveJson.parseToJsonElement(response.bodyAsText())
                                .jsonObject["id"]
                                ?.jsonPrimitive
                                ?.contentOrNull
                            offset = size
                            break
                        }
                        response.status.value in 500..599 || response.status.value == 429 -> {
                            attempt += 1
                            if (attempt > DRIVE_MAX_RETRIES) {
                                throw DriveHttpException(response.status.value, response.bodyAsText())
                            }
                            delay(backoffMs(attempt))
                        }
                        else -> {
                            val body = response.bodyAsText()
                            driveLogError("chunk HTTP ${response.status.value} ${body.take(180)}")
                            if (isDriveAuthFailure(response.status.value, body)) {
                                throw DriveUnauthorizedException("Drive chunk unauthorized")
                            }
                            throw DriveHttpException(response.status.value, body.take(400))
                        }
                    }
                }
            }
        }
        return uploadedId ?: resolveUploadedId(token, remoteName)
    }

    private fun parseNextOffset(response: HttpResponse, fallback: Long): Long =
        DriveResumableSession.nextOffset(response.headers["Range"], fallback)

    /** Asks Drive how much of an earlier session it holds, so an upload carries on after a restart. */
    internal suspend fun probeSession(sessionUrl: String, token: String, size: Long): DriveResumableSession.Probe {
        val response = FileApexServices.httpClient.put(sessionUrl) {
            header(HttpHeaders.Authorization, "Bearer $token")
            header(HttpHeaders.ContentLength, "0")
            header(HttpHeaders.ContentRange, "bytes */$size")
            driveApiTimeout()
        }
        if (isDriveAuthFailure(response.status.value, "")) throw DriveUnauthorizedException("Drive session probe unauthorized")
        val probe = DriveResumableSession.interpretProbe(response.status.value, response.headers["Range"], size)
        if (probe == DriveResumableSession.Probe.Retry) throw DriveHttpException(response.status.value, "Drive session probe failed")
        return probe
    }

    internal suspend fun resolveUploadedId(token: String, fileName: String): String {
        val listed = FileApexServices.httpClient.get(DRIVE_FILES_URL) {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("q", "name=${jsonString(fileName)} and trashed=false")
            parameter("orderBy", "createdTime desc")
            parameter("pageSize", "1")
            parameter("fields", "files(id)")
            driveApiTimeout()
        }
        if (listed.status.isSuccess()) {
            val id = driveJson.parseToJsonElement(listed.bodyAsText())
                .jsonObject["files"]
                ?.jsonArray
                ?.firstOrNull()
                ?.jsonObject
                ?.get("id")
                ?.jsonPrimitive
                ?.contentOrNull
            if (!id.isNullOrBlank()) return id
        }
        throw DriveHttpException(listed.status.value, "Uploaded Drive file id not found")
    }
}
