package com.fileapex.drop

import kotlinx.io.Source
import com.fileapex.io.*
import com.fileapex.domain.transfer.TransferActivityGuard
import com.fileapex.friends.transfer.FriendsWire
import com.fileapex.iroh.IrohStream
import kotlinx.io.IOException
import com.fileapex.util.sha256Hex
import com.fileapex.security.crypto.constantTimeEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * What a browser and the sender say on a drop stream. The browser sends one request frame. The sender answers with one frame,
 * `ok`, size, name, and then exactly that many raw bytes, or `no` and a reason. After the last byte the browser sends one
 * receipt byte, so the sender knows it may close. A `v2` request names an offset and the file token from the first try; the
 * sender then sends the file from that byte, or says `changed` when the file is not the one the token names.
 */
/** A resume request: where the guest's saved bytes end, and the file token it was given on the first try ("" when it has none). */
data class DropResume(val offset: Long, val token: String)

data class DropRequest(val id: String, val secret: String, val resume: DropResume?)

object GuestDropWire {
    private val ID = Regex("[0-9a-f]{32}")
    private val TOKEN = Regex("[0-9a-f]{64}")

    /** What the browser sends once it holds every byte. */
    val RECEIPT = byteArrayOf('k'.code.toByte())

    fun encodeRequest(id: String, secret: String): ByteArray = "v1\n$id\n$secret".encodeToByteArray()

    /** Null for anything but a well-formed request. */
    fun decodeRequest(bytes: ByteArray): Pair<String, String>? {
        val p = bytes.decodeToString().split("\n")
        if (p.size != 3 || p[0] != "v1" || !ID.matches(p[1]) || !ID.matches(p[2])) return null
        return p[1] to p[2]
    }

    /** `v2` asks for the file from [offset]; offset 0 with no token is a first try that also asks for the file token. */
    fun encodeResumeRequest(id: String, secret: String, offset: Long, token: String): ByteArray =
        "v2\n$id\n$secret\n$offset\n$token".encodeToByteArray()

    /** Null for anything that is not a well-formed `v1` or `v2` request. */
    fun parseRequest(bytes: ByteArray): DropRequest? {
        val p = bytes.decodeToString().split("\n")
        return when (p.firstOrNull()) {
            "v1" -> decodeRequest(bytes)?.let { DropRequest(it.first, it.second, null) }
            "v2" -> {
                if (p.size != 5 || !ID.matches(p[1]) || !ID.matches(p[2])) return null
                val offset = p[3].toLongOrNull()?.takeIf { it >= 0 } ?: return null
                if (p[4].isNotEmpty() && !TOKEN.matches(p[4])) return null
                DropRequest(p[1], p[2], DropResume(offset, p[4]))
            }
            else -> null
        }
    }

    /** Names the file as it was when the link was made, so a resume can tell the file changed. Empty when no modified time is known. */
    fun fileToken(id: String, sizeBytes: Long, lastModifiedMs: Long): String =
        sha256Hex("fileapex-guest-drop-resume-v1|$id|$sizeBytes|$lastModifiedMs".encodeToByteArray())

    /** The reply to a `v2` request. The name is last, so it can hold anything. */
    fun encodeOkResume(sizeBytes: Long, startOffset: Long, token: String, name: String): ByteArray =
        "ok\n$sizeBytes\n$startOffset\n$token\n$name".encodeToByteArray()

    fun encodeOk(sizeBytes: Long, name: String): ByteArray = "ok\n$sizeBytes\n$name".encodeToByteArray()

    fun encodeNo(code: String): ByteArray = "no\n$code".encodeToByteArray()
}

sealed interface DropServe {
    data object Served : DropServe
    data class Refused(val reason: DropRefusal) : DropServe
    data class Failed(val why: String) : DropServe
    data object BadRequest : DropServe
}

object GuestDropServer {
    private const val CHUNK = 256 * 1024
    private const val GONE = "gone"
    private const val CHANGED = "changed"
    private const val BAD = "bad"

    /**
     * Answers one stream. The link is spent when the last byte and the end of the stream were written. The stream is then
     * held open until the browser's receipt arrives or [receiptTimeoutMs] passes, because closing the endpoint at once would
     * cut bytes that are written but not yet delivered. [onGranted] runs once when a request is accepted, before any byte; [onSpent] runs when the last byte went out, before the wait for the receipt.
     * A running download counts as a transfer for the app, which holds the wake and Wi-Fi locks while it lasts.
     */
    suspend fun serve(
        stream: IrohStream,
        drops: GuestDrops,
        requestTimeoutMs: Long = 5_000L,
        receiptTimeoutMs: Long = 30_000L,
        onGranted: suspend () -> Unit = {},
        onSpent: suspend () -> Unit = {}
    ): DropServe {
        val request = try {
            GuestDropWire.parseRequest(FriendsWire.readFrame(stream, requestTimeoutMs))
        } catch (_: IOException) {
            null
        }
        if (request == null) {
            stream.abort()
            return DropServe.BadRequest
        }
        val lease = when (val begin = drops.begin(request.id, request.secret)) {
            is DropBegin.Refused -> return refuse(stream, begin.reason.code, DropServe.Refused(begin.reason))
            is DropBegin.Granted -> begin.lease
        }
        var spent = false
        var counted = false
        try {
            val file = File(lease.path)
            val intact = withContext(Dispatchers.IO) { file.isFile && file.length() == lease.sizeBytes && unchanged(file, lease) }
            if (!intact) return refuse(stream, GONE, DropServe.Failed("file changed"))
            val token = lease.lastModifiedMs?.let { GuestDropWire.fileToken(lease.id, lease.sizeBytes, it) }.orEmpty()
            val start = request.resume?.offset ?: 0L
            if (start > 0L && (token.isEmpty() || !constantTimeEquals(token.encodeToByteArray(), request.resume!!.token.encodeToByteArray()))) {
                return refuse(stream, CHANGED, DropServe.Failed(CHANGED))
            }
            if (start > lease.sizeBytes) return refuse(stream, BAD, DropServe.BadRequest)
            onGranted()
            FriendsWire.writeFrame(
                stream,
                if (request.resume == null) GuestDropWire.encodeOk(lease.sizeBytes, lease.name)
                else GuestDropWire.encodeOkResume(lease.sizeBytes, start, token, lease.name)
            )
            TransferActivityGuard.beginTransfer(fileName = lease.name, streamKey = guardKey(lease), startedByPeer = true)
            counted = true
            val sent = withContext(Dispatchers.IO) {
                file.openSource().use { input ->
                    input.skip(start)
                    push(stream, file, input, lease, start)
                }
            }
            if (sent != null) {
                stream.abort()
                return DropServe.Failed(sent)
            }
            stream.finish()
            lease.complete()
            spent = true
            onSpent()
            awaitReceipt(stream, receiptTimeoutMs)
            return DropServe.Served
        } catch (_: IOException) {
            stream.abort()
            return DropServe.Failed("connection")
        } finally {
            if (counted) TransferActivityGuard.endTransfer(streamKey = guardKey(lease))
            if (!spent) lease.release()
        }
    }

    private fun guardKey(lease: DropLease) = "drop:${lease.id}:${lease.serial}"

    private fun unchanged(file: File, lease: DropLease): Boolean = lease.lastModifiedMs?.let { it == file.lastModified() } ?: true

    /** Null when every byte went out; otherwise the reason it stopped. */
    private suspend fun push(stream: IrohStream, file: File, input: Source, lease: DropLease, start: Long): String? {
        val buffer = ByteArray(CHUNK)
        var left = lease.sizeBytes - start
        while (left > 0) {
            if (lease.expired()) return "time limit"
            val n = input.readFully(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n < 0) return "file changed"
            FriendsWire.writeRaw(stream, buffer.copyOf(n))
            left -= n
            lease.touch()
            TransferActivityGuard.updateProgress(lease.sizeBytes - left, lease.sizeBytes, streamKey = guardKey(lease))
        }
        if (!unchanged(file, lease)) return "file changed"
        return null
    }

    private suspend fun awaitReceipt(stream: IrohStream, timeoutMs: Long) {
        withTimeoutOrNull(timeoutMs) {
            try {
                stream.read(1)
            } catch (_: IOException) {
                null
            }
        }
    }

    private suspend fun refuse(stream: IrohStream, code: String, result: DropServe): DropServe {
        try {
            FriendsWire.writeFrame(stream, GuestDropWire.encodeNo(code))
            stream.finish()
        } catch (_: IOException) {
            stream.abort()
        }
        return result
    }
}
