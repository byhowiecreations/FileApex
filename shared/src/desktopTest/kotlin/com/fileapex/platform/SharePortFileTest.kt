package com.fileapex.platform

import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class SharePortFileTest {
    private lateinit var dir: File

    @Before fun setUp() { dir = Files.createTempDirectory("share-port").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    @Test
    fun theDescriptorHoldsTheLivePortAndNothingElse() {
        val obj = Json.parseToJsonElement(SharePortFile.payload(24680)).jsonObject
        assertEquals(setOf("port"), obj.keys)
        assertEquals("24680", obj["port"]!!.jsonPrimitive.content)
    }

    @Test
    fun anInvalidPortIsNeverPublished() {
        assertThrows(IllegalArgumentException::class.java) { SharePortFile.payload(80) }
        assertThrows(IllegalArgumentException::class.java) { SharePortFile.payload(70000) }
    }

    @Test
    fun aMovedPortRewritesTheFileInPlace() {
        val file = File(dir, "share-port.json")
        SharePortFile.publish(file, 24680)
        assertEquals("""{"port":24680}""", file.readText())
        SharePortFile.publish(file, 27100)
        assertEquals("""{"port":27100}""", file.readText())
        assertEquals(listOf("share-port.json"), dir.list()!!.toList())
    }

    @Test
    fun theHelperReadsTheSamePortBack() {
        val file = File(dir, "share-port.json")
        SharePortFile.publish(file, 31999)
        assertEquals(31999, SharePortFile.read(file))
    }

    @Test
    fun aMissingOrCorruptFileReadsAsNoPort() {
        val file = File(dir, "share-port.json")
        assertEquals(null, SharePortFile.read(file))
        file.writeText("{not json")
        assertEquals(null, SharePortFile.read(file))
        file.writeText("""{"port":80}""")
        assertEquals(null, SharePortFile.read(file))
    }
}
