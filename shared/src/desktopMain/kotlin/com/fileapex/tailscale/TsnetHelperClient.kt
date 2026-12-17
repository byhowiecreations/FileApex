package com.fileapex.tailscale

import com.fileapex.util.cancellableCatching
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Pipes of the tailnet helper process. [waitFor] returns its exit code once it has ended. */
internal class TsnetHelperProcess(
    val input: InputStream,
    val output: OutputStream,
    val waitFor: () -> Int,
    val destroy: () -> Unit
)

internal data class TsnetReply(
    val id: Long = 0,
    val op: String = "",
    val ok: Boolean = false,
    val err: String = "",
    val ip: String = "",
    val backend: String = "",
    val keyExpired: Boolean = false,
    val authUrl: String = "",
    val port: Int = 0,
    val num: Int = 0,
    val text: String = ""
)

/**
 * The app's side of the tailnet helper: one JSON object per line over the helper's own stdin and stdout, which no other
 * process can reach. Only a start spawns the helper; every other call returns null while it is not running, so a disabled
 * switch never starts a process.
 */
internal class TsnetHelperClient(
    private val spawn: () -> TsnetHelperProcess?,
    private val note: (String) -> Unit,
    private val defaultTimeoutMs: Long = 30_000,
    private val readyTimeoutMs: Long = 10_000
) {
    private class Live(val process: TsnetHelperProcess, val ready: CompletableFuture<Boolean>) {
        val pending = ConcurrentHashMap<Long, CompletableFuture<TsnetReply?>>()
        val writeLock = Any()
        @Volatile var dead = false
    }

    private val lock = Any()
    private val ids = AtomicLong(0)
    @Volatile private var live: Live? = null
    @Volatile private var exitCode: Int? = null
    @Volatile private var forwardPort = 0

    fun running(): Boolean = live?.dead == false

    fun lastExitCode(): Int? = exitCode

    /** Sent to every helper right after it is ready, because a fresh process starts without it. */
    fun rememberForwardPort(port: Int) {
        forwardPort = port
    }

    fun call(
        op: String,
        fields: Map<String, Any> = emptyMap(),
        timeoutMs: Long = defaultTimeoutMs,
        spawnIfNeeded: Boolean = false
    ): TsnetReply? {
        val target = if (spawnIfNeeded) ensureStarted() else live?.takeUnless { it.dead }
        return target?.let { send(it, op, fields, timeoutMs) }
    }

    fun shutdown() {
        val target = synchronized(lock) { live.also { live = null } } ?: return
        cancellableCatching("TsnetHelperClient: closing the helper input") { target.process.output.close() }
        val code = waitBriefly(target)
        exitCode = code
        target.dead = true
        target.pending.values.forEach { it.complete(null) }
        note("tsnet: helper stopped, code $code")
    }

    private fun waitBriefly(target: Live): Int {
        val waiter = CompletableFuture.supplyAsync { target.process.waitFor() }
        return try {
            waiter.get(STOP_WAIT_MS, TimeUnit.MILLISECONDS)
        } catch (error: TimeoutException) {
            target.process.destroy()
            -1
        }
    }

    private fun ensureStarted(): Live? = synchronized(lock) {
        live?.takeUnless { it.dead }?.let { return it }
        val process = spawn() ?: return null
        val fresh = Live(process, CompletableFuture())
        live = fresh
        Thread({ readLoop(fresh) }, "tsnet-helper-reader").apply { isDaemon = true }.start()
        val ready = try {
            fresh.ready.get(readyTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (error: TimeoutException) {
            false
        } catch (error: java.util.concurrent.ExecutionException) {
            false
        }
        if (!ready) {
            note("tsnet: helper not ready")
            fresh.dead = true
            cancellableCatching("TsnetHelperClient: stopping a helper that was not ready") { process.destroy() }
            live = null
            return null
        }
        note("tsnet: helper ready")
        if (forwardPort > 0) send(fresh, "forwardPort", mapOf("port" to forwardPort), defaultTimeoutMs)
        fresh
    }

    private fun send(target: Live, op: String, fields: Map<String, Any>, timeoutMs: Long): TsnetReply? {
        val id = ids.incrementAndGet()
        val waiting = CompletableFuture<TsnetReply?>()
        target.pending[id] = waiting
        val line = encode(id, op, fields)
        try {
            synchronized(target.writeLock) {
                target.process.output.write((line + "\n").toByteArray(Charsets.UTF_8))
                target.process.output.flush()
            }
            return waiting.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (error: java.io.IOException) {
            return null
        } catch (error: TimeoutException) {
            note("tsnet: no reply to $op within ${timeoutMs / 1000} s")
            return null
        } finally {
            target.pending.remove(id)
        }
    }

    private fun readLoop(target: Live) {
        try {
            target.process.input.bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) handle(target, line)
            }
        } catch (error: java.io.IOException) {
            note("tsnet: helper output closed")
        }
        target.dead = true
        val code = cancellableCatching("TsnetHelperClient: waiting for the helper to exit") { target.process.waitFor() }.getOrDefault(-1)
        if (live === target) {
            exitCode = code
            note("tsnet: helper exited, code $code")
        }
        target.ready.complete(false)
        target.pending.values.forEach { it.complete(null) }
    }

    private fun handle(target: Live, line: String) {
        val reply = decode(line) ?: return
        if (reply.id == 0L) {
            if (reply.op == "ready") target.ready.complete(true)
            return
        }
        target.pending[reply.id]?.complete(reply)
    }

    private companion object {
        const val STOP_WAIT_MS = 4_000L

        fun encode(id: Long, op: String, fields: Map<String, Any>): String {
            val body = LinkedHashMap<String, JsonElement>()
            body["id"] = JsonPrimitive(id)
            body["op"] = JsonPrimitive(op)
            fields.forEach { (key, value) ->
                body[key] = when (value) {
                    is Number -> JsonPrimitive(value)
                    is Boolean -> JsonPrimitive(value)
                    else -> JsonPrimitive(value.toString())
                }
            }
            return JsonObject(body).toString()
        }

        fun decode(line: String): TsnetReply? {
            val obj = try {
                Json.parseToJsonElement(line) as? JsonObject
            } catch (error: kotlinx.serialization.SerializationException) {
                null
            } ?: return null
            fun text(key: String) = (obj[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull.orEmpty()
            fun number(key: String) = (obj[key] as? JsonPrimitive)?.intOrNull ?: 0
            return TsnetReply(
                id = (obj["id"] as? JsonPrimitive)?.longOrNull ?: 0,
                op = text("op"),
                ok = (obj["ok"] as? JsonPrimitive)?.booleanOrNull ?: false,
                err = text("err"),
                ip = text("ip"),
                backend = text("backend"),
                keyExpired = (obj["keyExpired"] as? JsonPrimitive)?.booleanOrNull ?: false,
                authUrl = text("authUrl"),
                port = number("port"),
                num = number("num"),
                text = text("text")
            )
        }
    }
}
