package com.fileapex.cloud.drive

import com.fileapex.di.FileApexServices
import com.fileapex.util.cancellableCatching
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.File
import java.security.MessageDigest
import kotlin.math.min
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

actual object GoogleDriveClient {
    private const val ABOUT_URL = "https://www.googleapis.com/drive/v3/about"
    /**
     * Each range is one HTTPS round trip with its own auth check, so 512 KB pieces capped a download
     * near 1 MB/s no matter how fast the line was. Larger ranges keep resume-from-offset but stream.
     */
    private const val DOWNLOAD_CHUNK_BYTES = 32L * 1024 * 1024
    private const val DOWNLOAD_REQUEST_TIMEOUT_MS = 5 * 60 * 1000L

    private const val RELAY_FOLDER_NAME = "FileApex Relay"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"

    private val ledgerFileMutex = Mutex()
    private var cachedFolderId: String? = null
    private var cachedLogFileId: String? = null

    actual suspend fun uploadResumable(
        localAbsolutePath: String,
        fileName: String,
        mimeType: String,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)?,
        existingSessionUrl: String?,
        onSessionStarted: ((sessionUrl: String) -> Unit)?
    ): DriveUploadedFile {
        val file = File(localAbsolutePath)
        require(file.isFile) { "File not found: $localAbsolutePath" }
        driveLog("resumable upload size=${file.length()} resume=${existingSessionUrl != null}")
        val size = file.length()
        val hash = sha256Hex(file)
        var sessionUrl = existingSessionUrl
        var startOffset = 0L
        var finishedId: String? = null
        if (sessionUrl != null) {
            when (val probe = authorized { token -> DriveResumableUpload.probeSession(sessionUrl!!, token, size) }) {
                is DriveResumableSession.Probe.Resume -> startOffset = probe.offset
                is DriveResumableSession.Probe.Complete -> finishedId = authorized { token -> DriveResumableUpload.resolveUploadedId(token, fileName) }
                else -> sessionUrl = null
            }
            driveLog("resumable upload probe resume=${sessionUrl != null} offset=$startOffset")
        }
        val remoteId = finishedId ?: run {
            val url = sessionUrl ?: authorized { token ->
                val folderId = resolveRelayFolderId(token)
                DriveResumableUpload.initiate(token, fileName, mimeType, size, folderId)
            }.also { onSessionStarted?.invoke(it) }
            authorized { token -> DriveResumableUpload.putChunks(url, token, file, fileName, size, startOffset, onProgress) }
        }
        return DriveUploadedFile(id = remoteId, sizeBytes = size, contentHash = hash)
    }

    actual suspend fun downloadToPath(
        driveFileId: String,
        destAbsolutePath: String,
        expectedSizeBytes: Long
    ) {
        val dest = File(destAbsolutePath)
        dest.parentFile?.mkdirs()
        var offset = if (dest.isFile) dest.length() else 0L
        if (expectedSizeBytes > 0L && offset > expectedSizeBytes) {
            dest.delete()
            offset = 0L
        }
        if (expectedSizeBytes > 0L && offset == expectedSizeBytes) {
            driveLog("download already complete bytes=$offset")
            return
        }
        driveLog("download start id=$driveFileId offset=$offset expected=$expectedSizeBytes")
        while (expectedSizeBytes <= 0L || offset < expectedSizeBytes) {
            val chunkEnd = if (expectedSizeBytes > 0L) {
                min(offset + DOWNLOAD_CHUNK_BYTES - 1, expectedSizeBytes - 1)
            } else {
                offset + DOWNLOAD_CHUNK_BYTES - 1
            }
            val wrote = authorized { token ->
                retryOnRateLimit {
                    writeDownloadChunk(token, driveFileId, dest, offset, chunkEnd)
                }
            }
            val next = dest.length()
            if (wrote <= 0L || next <= offset) break
            offset = next
            driveLog("download progress bytes=$offset expected=$expectedSizeBytes")
            if (expectedSizeBytes <= 0L && wrote < DOWNLOAD_CHUNK_BYTES) break
        }
        if (expectedSizeBytes > 0L && dest.length() != expectedSizeBytes) {
            throw DriveHttpException(
                0,
                "incomplete download have=${dest.length()} expected=$expectedSizeBytes"
            )
        }
        driveLog("download complete bytes=${dest.length()}")
    }

    actual suspend fun storageFreeBytes(): Long? = authorized { token ->
        retryOnRateLimit {
            val response = FileApexServices.httpClient.get(ABOUT_URL) {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter("fields", "storageQuota(limit,usage)")
                driveApiTimeout()
            }
            throwIfDriveFailed(response, "Drive storage quota")
            val quota = driveJson.parseToJsonElement(response.bodyAsText()).jsonObject["storageQuota"]?.jsonObject
            val limit = quota?.get("limit")?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            val usage = quota?.get("usage")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            limit?.let { (it - usage).coerceAtLeast(0L) }
        }
    }

    actual suspend fun verifyRelayAccess() {
        authorized { token ->
            retryOnRateLimit {
                resolveRelayFolderId(token)
            }
        }
    }

    actual suspend fun purgeRelayFolder(): Int {
        return authorized { token ->
            val folderId = resolveRelayFolderId(token)
            val ids = listChildrenIds(token, folderId)
            var deleted = 0
            for (id in ids) {
                val response = FileApexServices.httpClient.delete("$DRIVE_FILES_URL/$id") {
                    header(HttpHeaders.Authorization, "Bearer $token")
                    driveApiTimeout()
                }
                when (response.status.value) {
                    401 -> throw DriveUnauthorizedException("Drive purge unauthorized")
                    404 -> deleted += 1
                    else -> {
                        if (!response.status.isSuccess()) {
                            throw DriveHttpException(response.status.value, response.bodyAsText())
                        }
                        deleted += 1
                    }
                }
            }
            cachedLogFileId = null
            resolveLogFileId(token, allowCreate = true)
            deleted
        }
    }

    actual suspend fun deleteFile(driveFileId: String) {
        if (driveFileId.isBlank()) return
        authorized { token ->
            val response = FileApexServices.httpClient.delete("$DRIVE_FILES_URL/$driveFileId") {
                header(HttpHeaders.Authorization, "Bearer $token")
                driveApiTimeout()
            }
            if (response.status.value == 401) throw DriveUnauthorizedException("Drive delete unauthorized")
            if (response.status.value == 404) return@authorized
            if (!response.status.isSuccess()) {
                throw DriveHttpException(response.status.value, response.bodyAsText())
            }
        }
    }

    actual suspend fun loadLedger(ifNoneMatch: String?): DriveLedgerSnapshot {
        return authorized { token ->
            retryOnRateLimit {
                val logId = resolveLogFileId(token, allowCreate = true)
                val snapshot = readLedgerFile(token, logId, ifNoneMatch)
                if (snapshot != null) return@retryOnRateLimit snapshot
                cachedLogFileId = null
                val recovered = resolveLogFileId(token, allowCreate = true)
                readLedgerFile(token, recovered, ifNoneMatch = null)
                    ?: DriveLedgerSnapshot(DriveLedger(), null, recovered)
            }
        }
    }

    actual suspend fun saveLedger(
        ledger: DriveLedger,
        ifMatchEtag: String?
    ): DriveLedgerSnapshot {
        val markdown = DriveLedgerCodec.render(ledger)
        val bytes = markdown.toByteArray(Charsets.UTF_8)
        return authorized { token ->
            retryOnRateLimit {
                val preferred = cachedLogFileId
                if (!preferred.isNullOrBlank()) {
                    val first = patchLedgerFile(token, preferred, bytes, ifMatchEtag)
                    if (!first.missing) {
                        return@retryOnRateLimit DriveLedgerSnapshot(ledger, first.etag, preferred)
                    }
                    cachedLogFileId = null
                }
                val listed = listLogFiles(token)
                if (listed.isNotEmpty()) {
                    val logId = pickCanonicalLogId(listed, preferred)
                    cachedLogFileId = logId
                    val patched = patchLedgerFile(token, logId, bytes, ifMatchEtag = null)
                    if (!patched.missing) {
                        return@retryOnRateLimit DriveLedgerSnapshot(ledger, patched.etag, logId)
                    }
                }
                val created = createLogFile(token)
                val seeded = patchLedgerFile(
                    token,
                    created,
                    bytes,
                    ifMatchEtag = null,
                    skipExistsCheck = true
                )
                if (seeded.missing) {
                    throw DriveHttpException(404, "Drive ledger write failed")
                }
                DriveLedgerSnapshot(ledger, seeded.etag, created)
            }
        }
    }

    private suspend fun writeDownloadChunk(
        token: String,
        driveFileId: String,
        dest: File,
        offset: Long,
        chunkEnd: Long
    ): Long {
        val response = FileApexServices.httpClient.get("$DRIVE_FILES_URL/$driveFileId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("alt", "media")
            driveApiTimeout(requestMs = DOWNLOAD_REQUEST_TIMEOUT_MS, connectMs = 20_000L)
            header(HttpHeaders.Range, "bytes=$offset-$chunkEnd")
        }
        when (response.status.value) {
            401 -> throw DriveUnauthorizedException("Drive download unauthorized")
            404 -> throw DriveHttpException(404, "Drive file missing")
            416 -> return 0L
        }
        if (!response.status.isSuccess() && response.status != HttpStatusCode.PartialContent) {
            throw DriveHttpException(response.status.value, response.bodyAsText())
        }
        if (response.status == HttpStatusCode.OK && offset > 0L) {
            dest.delete()
        }
        dest.parentFile?.mkdirs()
        val append = dest.isFile && dest.length() == offset &&
            response.status == HttpStatusCode.PartialContent
        var written = 0L
        java.io.FileOutputStream(dest, append).use { output ->
            val channel: ByteReadChannel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            while (!channel.isClosedForRead) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read > 0) {
                    output.write(buffer, 0, read)
                    written += read
                }
            }
        }
        return written
    }

    private suspend fun listChildrenIds(token: String, folderId: String): List<String> {
        val ids = mutableListOf<String>()
        var pageToken: String? = null
        do {
            val listed = FileApexServices.httpClient.get(DRIVE_FILES_URL) {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter("q", "'$folderId' in parents and trashed=false")
                parameter("pageSize", "100")
                parameter("fields", "files(id),nextPageToken")
                if (!pageToken.isNullOrBlank()) {
                    parameter("pageToken", pageToken)
                }
                driveApiTimeout()
            }
            throwIfDriveFailed(listed, "Drive purge list")
            val obj = driveJson.parseToJsonElement(listed.bodyAsText()).jsonObject
            obj["files"]?.jsonArray.orEmpty().forEach { element ->
                val id = element.jsonObject["id"]?.jsonPrimitive?.contentOrNull
                if (!id.isNullOrBlank()) ids += id
            }
            pageToken = obj["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (!pageToken.isNullOrBlank())
        return ids
    }

    private suspend fun resolveRelayFolderId(token: String): String {
        cachedFolderId?.let { return it }
        val existing = findFileId(
            token,
            "name='$RELAY_FOLDER_NAME' and mimeType='$FOLDER_MIME' and trashed=false"
        )
        if (!existing.isNullOrBlank()) {
            cachedFolderId = existing
            return existing
        }
        val metadata = """{"name":"$RELAY_FOLDER_NAME","mimeType":"$FOLDER_MIME"}"""
        val create = FileApexServices.httpClient.post(DRIVE_FILES_URL) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            driveApiTimeout()
            setBody(metadata)
        }
        throwIfDriveFailed(create, "Drive folder create")
        val id = driveJson.parseToJsonElement(create.bodyAsText())
            .jsonObject["id"]
            ?.jsonPrimitive
            ?.contentOrNull
            ?: throw DriveHttpException(create.status.value, "Drive folder missing id")
        cachedFolderId = id
        return id
    }

    private suspend fun resolveLogFileId(token: String, allowCreate: Boolean): String {
        return ledgerFileMutex.withLock {
            val cached = cachedLogFileId
            if (!cached.isNullOrBlank()) {
                val meta = getFileMetadata(token, cached, ifNoneMatch = null)
                if (meta.status != 404) return@withLock cached
                cachedLogFileId = null
            }
            var existing = listLogFiles(token)
            if (existing.isEmpty() && allowCreate) {
                delay(400)
                existing = listLogFiles(token)
            }
            if (existing.isNotEmpty()) {
                return@withLock adoptCanonicalLogFile(token, existing, cached)
            }
            if (!allowCreate) {
                throw DriveHttpException(404, "Drive ledger not found")
            }
            createLogFile(token)
        }
    }

    private fun pickCanonicalLogId(files: List<DriveLogFile>, preferId: String?): String {
        val preferred = preferId?.takeIf { id -> files.any { it.id == id } }
        if (!preferred.isNullOrBlank()) return preferred
        return files.minWith(compareBy<DriveLogFile> { it.createdTime }.thenBy { it.id }).id
    }

    private suspend fun listLogFiles(token: String): List<DriveLogFile> {
        val folderId = resolveRelayFolderId(token)
        val files = mutableListOf<DriveLogFile>()
        var pageToken: String? = null
        do {
            val listed = FileApexServices.httpClient.get(DRIVE_FILES_URL) {
                header(HttpHeaders.Authorization, "Bearer $token")
                parameter(
                    "q",
                    "name='${DriveLedgerCodec.LOG_FILE_NAME}' and '$folderId' in parents and trashed=false"
                )
                parameter("pageSize", "100")
                parameter("fields", "files(id,createdTime),nextPageToken")
                if (!pageToken.isNullOrBlank()) {
                    parameter("pageToken", pageToken)
                }
                driveApiTimeout()
            }
            throwIfDriveFailed(listed, "Drive log list")
            val obj = driveJson.parseToJsonElement(listed.bodyAsText()).jsonObject
            obj["files"]?.jsonArray.orEmpty().forEach { element ->
                val id = element.jsonObject["id"]?.jsonPrimitive?.contentOrNull
                if (id.isNullOrBlank()) return@forEach
                val created = element.jsonObject["createdTime"]?.jsonPrimitive?.contentOrNull.orEmpty()
                files += DriveLogFile(id, created)
            }
            pageToken = obj["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (!pageToken.isNullOrBlank())
        return files
    }

    private suspend fun adoptCanonicalLogFile(
        token: String,
        files: List<DriveLogFile>,
        preferId: String?
    ): String {
        val canonicalId = pickCanonicalLogId(files, preferId)
        cachedLogFileId = canonicalId
        val extras = files.filter { it.id != canonicalId }
        if (extras.isNotEmpty()) {
            driveLog("collapsing ${extras.size} extra log.md onto $canonicalId")
            for (extra in extras) {
                cancellableCatching { deleteFileById(token, extra.id) }
                    .onFailure { error -> driveLogError("failed to remove extra log.md", error) }
            }
        }
        return canonicalId
    }

    private suspend fun createLogFile(token: String): String {
        val folderId = resolveRelayFolderId(token)
        val metadata =
            """{"name":"${DriveLedgerCodec.LOG_FILE_NAME}","parents":[${jsonString(folderId)}]}"""
        val create = FileApexServices.httpClient.post(DRIVE_FILES_URL) {
            header(HttpHeaders.Authorization, "Bearer $token")
            contentType(ContentType.Application.Json)
            driveApiTimeout()
            setBody(metadata)
        }
        throwIfDriveFailed(create, "Drive create")
        val id = driveJson.parseToJsonElement(create.bodyAsText())
            .jsonObject["id"]
            ?.jsonPrimitive
            ?.contentOrNull
            ?: throw DriveHttpException(create.status.value, "Drive create missing file id")
        cachedLogFileId = id
        val seed = DriveLedgerCodec.render(DriveLedger()).toByteArray(Charsets.UTF_8)
        val media = FileApexServices.httpClient.patch("$DRIVE_UPLOAD_URL/$id") {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("uploadType", "media")
            driveApiTimeout()
            contentType(ContentType.parse("text/markdown"))
            setBody(seed)
        }
        throwIfDriveFailed(media, "Drive ledger seed")
        return id
    }

    private suspend fun readLedgerFile(
        token: String,
        logId: String,
        ifNoneMatch: String?
    ): DriveLedgerSnapshot? {
        val meta = getFileMetadata(token, logId, ifNoneMatch)
        if (meta.status == 304) {
            return DriveLedgerSnapshot(
                ledger = DriveLedger(),
                etag = ifNoneMatch,
                logFileId = logId,
                notModified = true
            )
        }
        if (meta.status == 404) return null
        val media = FileApexServices.httpClient.get("$DRIVE_FILES_URL/$logId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("alt", "media")
            driveApiTimeout()
        }
        throwIfDriveFailed(media, "Drive ledger")
        if (media.status.value == 404) return null
        return DriveLedgerSnapshot(
            ledger = DriveLedgerCodec.parse(media.bodyAsText()),
            etag = meta.etag,
            logFileId = logId
        )
    }

    private suspend fun patchLedgerFile(
        token: String,
        logId: String,
        bytes: ByteArray,
        ifMatchEtag: String?,
        skipExistsCheck: Boolean = false
    ): LedgerPatchResult {
        if (!skipExistsCheck) {
            val meta = getFileMetadata(token, logId, ifNoneMatch = null)
            if (meta.status == 404) return LedgerPatchResult(missing = true, etag = null)
        }
        val match = ifMatchEtag?.takeIf { it.isNotBlank() }
        val patch = FileApexServices.httpClient.patch("$DRIVE_UPLOAD_URL/$logId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("uploadType", "media")
            driveApiTimeout()
            if (!match.isNullOrBlank()) {
                header(HttpHeaders.IfMatch, match)
            }
            contentType(ContentType.parse("text/markdown"))
            setBody(bytes)
        }
        when (patch.status.value) {
            401 -> throw DriveUnauthorizedException("Drive ledger save unauthorized")
            404 -> return LedgerPatchResult(missing = true, etag = null)
            412 -> throw DriveHttpException(412, "Ledger etag mismatch")
            429 -> throw DriveHttpException(429, patch.bodyAsText())
        }
        if (!patch.status.isSuccess()) {
            throw DriveHttpException(patch.status.value, patch.bodyAsText())
        }
        val etag = patch.headers[HttpHeaders.ETag]
            ?: getFileMetadata(token, logId, ifNoneMatch = null).etag
        return LedgerPatchResult(missing = false, etag = etag)
    }

    private suspend fun deleteFileById(token: String, fileId: String) {
        if (fileId.isBlank()) return
        val response = FileApexServices.httpClient.delete("$DRIVE_FILES_URL/$fileId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            driveApiTimeout()
        }
        if (response.status.value == 401) throw DriveUnauthorizedException("Drive delete unauthorized")
        if (response.status.value == 404) return
        if (!response.status.isSuccess()) {
            throw DriveHttpException(response.status.value, response.bodyAsText())
        }
    }

    private suspend fun findFileId(token: String, query: String): String? {
        val listed = FileApexServices.httpClient.get(DRIVE_FILES_URL) {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("q", query)
            parameter("pageSize", "1")
            parameter("fields", "files(id)")
            driveApiTimeout()
        }
        throwIfDriveFailed(listed, "Drive list")
        return driveJson.parseToJsonElement(listed.bodyAsText())
            .jsonObject["files"]
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("id")
            ?.jsonPrimitive
            ?.contentOrNull
    }

    private data class DriveLogFile(val id: String, val createdTime: String)

    private data class LedgerPatchResult(val missing: Boolean, val etag: String?)

    private data class DriveMeta(val status: Int, val etag: String?)

    private suspend fun getFileMetadata(
        token: String,
        fileId: String,
        ifNoneMatch: String?
    ): DriveMeta {
        val response = FileApexServices.httpClient.get("$DRIVE_FILES_URL/$fileId") {
            header(HttpHeaders.Authorization, "Bearer $token")
            parameter("fields", "id,headRevisionId")
            driveApiTimeout()
            if (!ifNoneMatch.isNullOrBlank()) {
                header(HttpHeaders.IfNoneMatch, ifNoneMatch)
            }
        }
        when (response.status.value) {
            401 -> throw DriveUnauthorizedException("Drive metadata unauthorized")
            429 -> throw DriveHttpException(429, response.bodyAsText())
            304 -> return DriveMeta(304, ifNoneMatch)
            404 -> return DriveMeta(404, null)
        }
        if (!response.status.isSuccess()) {
            throw DriveHttpException(response.status.value, response.bodyAsText())
        }
        val headerEtag = response.headers[HttpHeaders.ETag]
        val bodyEtag = driveJson.parseToJsonElement(response.bodyAsText())
            .jsonObject["etag"]
            ?.jsonPrimitive
            ?.contentOrNull
        return DriveMeta(response.status.value, headerEtag ?: bodyEtag)
    }

    private suspend fun throwIfDriveFailed(response: HttpResponse, label: String) {
        val status = response.status.value
        if (status == 304 || status == 404) return
        if (response.status.isSuccess()) return
        val body = response.bodyAsText()
        driveLogError("$label HTTP $status ${body.take(180)}")
        if (isDriveAuthFailure(status, body)) {
            throw DriveUnauthorizedException("$label unauthorized")
        }
        if (status == 429) throw DriveHttpException(429, body.take(400))
        throw DriveHttpException(status, body.take(400))
    }

    private suspend fun <T> retryOnRateLimit(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (error: DriveHttpException) {
                if (error.status != 429 && error.status !in 500..599) throw error
                attempt += 1
                if (attempt > DRIVE_MAX_RETRIES) throw error
                delay(backoffMs(attempt))
            }
        }
    }

    private suspend fun <T> authorized(block: suspend (token: String) -> T): T {
        val first = GoogleDriveAuth.accessToken()
        return try {
            block(first)
        } catch (_: DriveUnauthorizedException) {
            if (!GoogleDriveAuth.refreshOnUnauthorized()) {
                throw DriveUnauthorizedException("Drive token refresh failed")
            }
            block(GoogleDriveAuth.accessToken())
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte ->
            ((byte.toInt() and 0xff) + 0x100).toString(16).substring(1)
        }
    }

}
