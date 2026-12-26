package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Arch package repackages the released .deb; the same recipe serves the GitHub file and the AUR. */
class ArchPackageTest {
    private val recipe = File("../linux/arch/PKGBUILD")
    private val script = File("../linux/arch/build.sh")

    @Test fun theRecipeTakesTheReleasedDebAndChecksItsHash() {
        val text = recipe.readText()
        assertTrue(text.contains("pkgname=fileapex-bin"))
        assertTrue(text.contains("https://github.com/byhowiecreations/FileApex/releases/download/v\$pkgver/FileApex-v\$pkgver-amd64.deb"))
        assertTrue("the script fills in version and hash", text.contains("pkgver=@VERSION@") && text.contains("sha256sums=('@SHA256@')"))
        assertFalse("a skipped hash accepts any file", text.contains("SKIP"))
        assertTrue(text.contains("license=('MIT')"))
    }

    @Test fun itReplacesASourcePackageButKeepsTheProgramsUntouched() {
        val text = recipe.readText()
        assertTrue(text.contains("provides=('fileapex')") && text.contains("conflicts=('fileapex')"))
        assertTrue("stripping would change the bundled Java and native libraries", text.contains("'!strip'"))
    }

    @Test fun theBuiltFileHasTheNameTheUpdaterLooksFor() {
        assertTrue(script.readText().contains("FileApex-v\$version-x86_64.pkg.tar.zst"))
    }

    @Test fun theLauncherNameMatchesTheOneOtherPackagesInstall() {
        assertEquals(1, recipe.readLines().count { "usr/share/applications/fileapex-FileApex.desktop" in it })
    }

    @Test fun itNeedsAFontBecauseTheAppStopsOnASystemWithNone() {
        assertTrue(recipe.readText().contains("'ttf-font'"))
    }

    @Test fun itIsBuiltWithTheMakepkgOfAnArchMachineNotInAContainer() {
        val text = script.readText()
        assertFalse(text.contains("docker"))
        assertTrue(text.contains("makepkg") && text.contains("FILEAPEX_ARCH_HOST"))
    }
}
