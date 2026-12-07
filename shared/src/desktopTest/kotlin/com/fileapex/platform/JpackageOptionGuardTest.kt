package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** jpackage of JDK 27 refuses an option of another package type and an app image made by another jpackage version. */
class JpackageOptionGuardTest {
    private val build = File("../composeApp/build.gradle.kts").readText()

    @Test fun rpmLicenseOptionIsOnlyPassedForTheRpm() {
        assertTrue(Regex("""if \(type == "rpm"\) listOf\("--linux-rpm-license-type"""").containsMatchIn(build))
        assertTrue(build.contains("""else listOf("--linux-deb-maintainer", "ByHowieCreations")"""))
        assertFalse(Regex(""""ByHowieCreations",\s*"--linux-rpm-license-type"""").containsMatchIn(build))
    }

    @Test fun linuxPackagesRunTheJpackageThatMadeTheAppImage() {
        assertTrue(build.contains("""File(runtimeJdkHome, "bin/jpackage")"""))
        assertFalse(build.contains("""File(System.getProperty("java.home"), "bin/jpackage")"""))
    }
}
