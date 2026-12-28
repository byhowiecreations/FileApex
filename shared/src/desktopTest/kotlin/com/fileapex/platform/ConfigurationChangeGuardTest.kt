package com.fileapex.platform

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Google Play's adaptive rules (April 2027): folding, rotating, resizing or attaching a keyboard must not start the app
 * over. The two screens of a foldable can also differ in density and color mode, so those belong to a plain fold too.
 */
class ConfigurationChangeGuardTest {
    private val needed = setOf(
        "orientation", "screenSize", "smallestScreenSize", "screenLayout", "density", "colorMode",
        "keyboard", "keyboardHidden", "navigation", "touchscreen", "uiMode", "fontScale"
    )

    private fun repoFile(path: String): File = File(path).takeIf { it.isFile } ?: File("..").resolve(path)

    private val activities by lazy {
        val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(repoFile("composeApp/src/androidMain/AndroidManifest.xml")).getElementsByTagName("activity")
        (0 until nodes.length).map { nodes.item(it).attributes }.associate { a ->
            a.getNamedItem("android:name").nodeValue to { key: String -> a.getNamedItem("android:$key")?.nodeValue }
        }
    }

    @Test
    fun ourActivitiesHandleEveryChangeOfScreenAndInputThemselves() {
        val own = activities.filterKeys { it.startsWith(".") }
        assertTrue(own.size >= 8)
        for ((name, attribute) in own) {
            val handled = attribute("configChanges").orEmpty().split('|').toSet()
            assertEquals(name, emptySet<String>(), needed - handled)
        }
    }

    @Test
    fun noActivityLocksItsOrientationOrShape() {
        for ((name, attribute) in activities) {
            assertTrue(name, attribute("screenOrientation") in setOf(null, "fullSensor", "unspecified"))
            assertTrue(name, attribute("resizeableActivity") != "false")
            assertEquals(name, null, attribute("maxAspectRatio"))
        }
    }
}
