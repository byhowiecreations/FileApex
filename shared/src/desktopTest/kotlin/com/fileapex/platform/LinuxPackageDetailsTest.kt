package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Ubuntu's App Center and `rpm -qi` show about the packages. */
class LinuxPackageDetailsTest {
    private val build = File("../composeApp/build.gradle.kts").readText()
    private val task = build.substringAfter("fun registerLinuxPackage").substringBefore("registerLinuxPackage(\"packageLinuxDeb\"")
    private val control = File("../composeApp/linux/control")

    @Test fun thePackagesNameTheWebsiteAndCarryTheLicenseText() {
        assertTrue("no homepage", task.contains("\"--about-url\", \"https://getfileapex.com\""))
        assertTrue("without the file the package says License: Unknown", task.contains("\"--license-file\", rootProject.file(\"LICENSE\").absolutePath"))
        assertTrue(File("../LICENSE").readText().startsWith("MIT License"))
    }

    @Test fun theRpmSaysMit() {
        assertTrue(task.contains("\"--linux-rpm-license-type\", \"MIT\""))
        assertFalse("FileApex is MIT licensed", build.contains("\"Proprietary\""))
    }

    @Test fun theSummarySaysWhatTheAppDoesAndIsTheSameInEveryPackage() {
        assertFalse("the summary only repeats the name", task.contains("\"--description\", \"FileApex\""))
        assertTrue(task.contains("\"--description\", linuxSummary"))
        assertTrue(build.contains(".replace(\"APPLICATION_DESCRIPTION\", linuxSummary)"))
    }

    @Test fun theControlFileKeepsEveryFieldJpackageFillsInAndAddsALongDescription() {
        assertTrue("the control template is missing", control.isFile)
        assertTrue("the .deb does not use it", task.contains("linux/control"))
        val lines = control.readLines()
        listOf(
            "Package: APPLICATION_PACKAGE", "Version: APPLICATION_VERSION_WITH_RELEASE", "Section: APPLICATION_SECTION",
            "Maintainer: APPLICATION_MAINTAINER", "Architecture: APPLICATION_ARCH", "Provides: APPLICATION_PACKAGE",
            "Description: APPLICATION_DESCRIPTION", "Depends: PACKAGE_DEFAULT_DEPENDENCIES PACKAGE_CUSTOM_DEPENDENCIES",
            "Installed-Size: APPLICATION_INSTALLED_SIZE", "APPLICATION_HOMEPAGE"
        ).forEach { assertTrue("$it is missing", it in lines) }
        val more = lines.drop(lines.indexOf("Description: APPLICATION_DESCRIPTION") + 1).takeWhile { it.startsWith(" ") }
        assertTrue("no long description", more.isNotEmpty())
        assertEquals("a blank line ends the package entry", emptyList<String>(), lines.filter { it.isBlank() })
    }

    @Test fun theLauncherHasOneMimeLineBecauseJpackageWritesAnEmptyOneForItsPlaceholder() {
        assertTrue(task.contains(".replace(\"DESKTOP_MIMES\\n\", \"\")"))
    }
}
