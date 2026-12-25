package com.fileapex.structure

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * On Android, Iroh reads the phone's DNS servers through the app context, which has to be installed before the first
 * endpoint is built. Without it Iroh logs a panic and does not use the DNS of the network the phone is on.
 */
class IrohAndroidContextGuardTest {
    private fun repoFile(path: String): File = File(path).takeIf { it.exists() } ?: File("..").resolve(path)

    @Test
    fun everyEndpointIsBuiltInTheOnePlaceThatPreparesThePlatformFirst() {
        val builders = repoFile("shared/src/irohMain").walkTopDown()
            .filter { it.isFile && it.extension == "kt" && Regex("""\bEndpointBuilder\(\)""").containsMatchIn(it.readText()) }.toList()
        assertEquals(listOf("IrohEndpointBuilder.kt"), builders.map { it.name })
        val text = builders.single().readText()
        val prepare = text.indexOf("prepareIrohPlatform()")
        assertTrue("the platform is not prepared before the builder", prepare in 0 until text.indexOf("return EndpointBuilder()"))
    }

    @Test
    fun androidInstallsTheAppContext() {
        val text = repoFile("shared/src/androidGoogle/kotlin/com/fileapex/iroh/IrohPlatform.kt").takeIf { it.isFile }?.readText().orEmpty()
        assertTrue(text.contains("fun prepareIrohPlatform()") && text.contains("IrohAndroid.installAndroidContext("))
    }
}
