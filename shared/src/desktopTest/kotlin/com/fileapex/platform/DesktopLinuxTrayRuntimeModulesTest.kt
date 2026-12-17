package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bundled runtime is linked from a fixed module list; dbus-java reads the user id through com.sun.security.auth, so a runtime without that module fails the Linux tray with NoClassDefFoundError. */
class DesktopLinuxTrayRuntimeModulesTest {
    @Test
    fun theBundledRuntimeHasTheModulesDbusJavaNeeds() {
        val script = File(System.getProperty("user.dir")).parentFile.resolve("composeApp/build.gradle.kts").readText()
        val list = script.substringAfter("private val fileapexJlinkModules = listOf(").substringBefore(")")
        for (module in listOf("jdk.security.auth", "jdk.net", "java.xml")) {
            assertTrue("jlink modules must include $module", list.contains("\"$module\""))
        }
    }
}
