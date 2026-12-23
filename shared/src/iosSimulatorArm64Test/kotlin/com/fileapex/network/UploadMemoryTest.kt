@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package com.fileapex.network

import com.fileapex.applecrypto.FATlsIdentity
import com.fileapex.applecrypto.FATlsListener
import com.fileapex.io.File
import com.fileapex.io.RandomAccessFile
import com.fileapex.io.delete
import com.fileapex.io.tempDirectory
import com.fileapex.io.path
import com.fileapex.platform.fileDigest
import com.fileapex.security.crypto.toByteArray
import com.fileapex.security.tls.AppleTlsIdentityStore
import com.fileapex.security.tls.IosTlsFront
import com.fileapex.security.tls.PeerTlsRoutes
import com.fileapex.security.tls.TlsPeerDirectory
import com.fileapex.security.tls.TlsPinFormat
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.discard
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.integer_tVar
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** iOS ends a share sheet that uses about 120 MB, so sending a file far larger than that must not grow with its size. */
class UploadMemoryTest {
    private val label = "upload-memory-server"
    private val source = File(tempDirectory().path + "/upload-memory.bin")

    @AfterTest fun clean() {
        source.delete()
        FATlsIdentity.deleteWithLabel(label)
        AppleTlsIdentityStore.delete()
    }

    private fun footprint(): Long = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_vm_info_data_t>() / sizeOf<integer_tVar>()).toUInt()
        check(task_info(mach_task_self_, TASK_VM_INFO.toUInt(), info.ptr.reinterpret(), count.ptr) == KERN_SUCCESS)
        info.phys_footprint.toLong()
    }

    private fun sparseSource(): Long {
        RandomAccessFile(source, "rw").use { it.seek(TOTAL - 1); it.write(byteArrayOf(1), 0, 1) }
        return TOTAL
    }

    /** Megabytes the process grew by at its highest while [work] ran. */
    private suspend fun growthDuring(work: suspend CoroutineScope.() -> Unit): Long = coroutineScope {
        val before = footprint()
        var peak = before
        val sampler = launch(Dispatchers.Default) { while (true) { peak = maxOf(peak, footprint()); delay(20) } }
        try {
            work()
        } finally {
            sampler.cancelAndJoin()
        }
        (peak - before) / (1024 * 1024)
    }

    @Test fun fingerprintingALargeFileStaysBounded() = runBlocking {
        sparseSource()
        val grown = growthDuring { assertEquals(64, assertNotNull(fileDigest(source.path, -1L)).length) }
        assertTrue(grown < 30, "fingerprinting 600 MB grew memory by $grown MB")
    }

    /** Nothing here makes garbage of its own, so buffers that wait for Kotlin's collector show up. */
    @Test fun sendingToAQuietReceiverStaysBounded() = runBlocking {
        val total = sparseSource()
        FATlsIdentity.deleteWithLabel(label)
        val identity = assertNotNull(FATlsIdentity.createWithLabel(label, 730))
        val listener = FATlsListener(identity, 0) { true }
        assertTrue(listener.start())
        val hold = PeerTlsRoutes.holdRoute("server", setOf(TlsPinFormat.ofSpki(identity.spki.toByteArray())), "127.0.0.1", 1, listener.port)
        val grown = try {
            growthDuring {
                val receiver = async(Dispatchers.Default) {
                    openTlsStream(assertNotNull(listener.acceptWithTimeoutMs(5_000)), 10_000).use { stream ->
                        val buffer = ByteArray(64 * 1024)
                        var got = 0L
                        while (got < total) got += stream.read(buffer).also { check(it > 0) { "ended after $got" } }
                        stream.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".encodeToByteArray())
                        stream.read(buffer)
                    }
                }
                val answer = peerHttpUploadFromFile("127.0.0.1", 1, "/sink", "application/octet-stream", source.path, 0, total, 5_000, 30_000)
                assertEquals("ok", assertNotNull(answer).body)
                receiver.await()
            }
        } finally {
            hold.close()
            listener.close()
        }
        assertTrue(grown < 40, "sending 600 MB grew memory by $grown MB")
    }

    @Test fun aFileOf600MegabytesIsSentInBoundedMemory() = runBlocking {
        val total = sparseSource()
        FATlsIdentity.deleteWithLabel(label)
        val identity = assertNotNull(FATlsIdentity.createWithLabel(label, 730))
        val clientPin = TlsPinFormat.ofSpki(AppleTlsIdentityStore.getOrCreate().spki.toByteArray())
        val http = embeddedServer(CIO, host = "127.0.0.1", port = 0) {
            routing { post("/sink") { call.respondText(call.receiveChannel().discard().toString()) } }
        }
        http.start(wait = false)
        val port = http.engine.resolvedConnectors().first().port
        val front = IosTlsFront(identity, object : TlsPeerDirectory { override fun deviceIdForPin(pin: String) = "me".takeIf { pin == clientPin } }, 0, port, { false }) { _, _ -> }
        val hold = PeerTlsRoutes.holdRoute("server", setOf(TlsPinFormat.ofSpki(identity.spki.toByteArray())), "127.0.0.1", port, front.start())
        val grown = try {
            growthDuring {
                val part = total / 4
                val answers = (0 until 4).map { i ->
                    async(Dispatchers.Default) { peerHttpUploadFromFile("127.0.0.1", port, "/sink", "application/octet-stream", source.path, i * part, part, 5_000, 30_000) }
                }.awaitAll()
                answers.forEach { assertEquals(part.toString(), assertNotNull(it).body) }
            }
        } finally {
            hold.close()
            front.stop()
            http.stop(100, 500)
        }
        assertTrue(grown < 60, "sending 600 MB grew memory by $grown MB")
    }

    private companion object {
        const val TOTAL = 600L * 1024 * 1024
    }
}
