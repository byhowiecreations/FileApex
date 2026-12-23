package com.fileapex.network

import com.fileapex.util.TestPorts
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.identity.LocalIdentity
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The macOS Share Extension asks the app for its devices here. It gets ids and names, never addresses or folders. */
class WebDevicesRosterTest {
    private var server: FileApexServer? = null
    private var port = 0

    private fun device(id: String, name: String, removed: Boolean = false, client: String = "") = PairedDeviceEntity(
        deviceId = id, deviceName = name, lastKnownIp = "192.168.1.77", port = 8080, publicKeyHash = "hash-secret",
        rootPath = "/Users/private/Shared", isRemoved = removed, clientVersion = client
    )

    @Before
    fun start() {
        port = TestPorts.next()
        server = FileApexServer(
            port = port,
            identityProvider = { LocalIdentity(deviceId = "self-test", deviceName = "Test", rootPath = System.getProperty("java.io.tmpdir"), sharePort = port) },
            onListDevices = { listOf(device("d1", "Fold"), device("d2", "Gone", removed = true), device("d3", "Studio"), device("d4", "Backup", client = "docker")) },
            onlineDeviceIds = { setOf("d1") }
        ).also { it.start() }
        repeat(50) { if (runCatching { ServerSocket(port).use { } }.isFailure) return@repeat; Thread.sleep(100) }
    }

    @After fun stop() { server?.stop() }

    @Test
    fun theRosterHoldsIdsAndNamesOfLiveDevicesOnly() {
        val c = URI("http://127.0.0.1:$port/api/v1/web/devices").toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 3000
        val body = try { assertEquals(200, c.responseCode); c.inputStream.readBytes().decodeToString() } finally { c.disconnect() }
        assertTrue(body.contains("\"deviceId\":\"d1\"") && body.contains("\"deviceName\":\"Fold\""))
        assertTrue(body.contains("\"deviceId\":\"d3\""))
        assertFalse(body.contains("Gone"))
        listOf("192.168", "lastKnownIp", "8080", "hash-secret", "/Users/private", "rootPath").forEach { assertFalse("leaked $it: $body", body.contains(it)) }
    }

    @Test
    fun theRosterFlagsDockerNodesAndOnlineDevices() {
        val c = URI("http://127.0.0.1:$port/api/v1/web/devices").toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 3000; c.readTimeout = 3000
        val body = try { c.inputStream.readBytes().decodeToString() } finally { c.disconnect() }
        val rows = Json.parseToJsonElement(body).jsonArray.map { it.jsonObject }.associateBy { it["deviceId"]!!.jsonPrimitive.content }
        assertEquals(true, rows.getValue("d4")["docker"]!!.jsonPrimitive.boolean)
        assertEquals(false, rows.getValue("d1")["docker"]!!.jsonPrimitive.boolean)
        assertEquals(true, rows.getValue("d1")["online"]!!.jsonPrimitive.boolean)
        assertEquals(false, rows.getValue("d3")["online"]!!.jsonPrimitive.boolean)
    }
}
