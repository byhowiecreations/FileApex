package com.fileapex.structure

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Google Play services finds the app on the other device by a resource it looks up by name, so nothing in the code refers to it.
 * The resource shrinker reads keep rules from res/raw only: one on a values file is ignored and the label is gone from the release.
 */
class WearCapabilityKeptTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun phoneAndWatchKeepTheirCapability() {
        listOf("composeApp/src/google/res", "wearApp/src/main/res").forEach { res ->
            val label = File(root, "$res/values/wear.xml").readText()
            assertTrue("name=\"android_wear_capabilities\"" in label, "$res declares no capability")
            val rules = File(root, "$res/raw").listFiles().orEmpty().filter { it.extension == "xml" }.map { it.readText() }
            assertTrue(rules.any { "tools:keep=\"@array/android_wear_capabilities\"" in it }, "$res/raw does not keep the capability")
        }
    }
}
