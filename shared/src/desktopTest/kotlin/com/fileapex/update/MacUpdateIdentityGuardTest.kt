package com.fileapex.update

import com.fileapex.platform.DesktopPlatformPaths
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** An update must be signed by the release certificate pinned in the app or by our Apple Developer ID, never by whatever signed the installed copy. */
class MacUpdateIdentityGuardTest {
    private val pin = "6563d236bcc3aadcfa9c9fe5372eb7a38e24581d"

    @Test fun thePinnedHashInTheAppIsTheOneTheReleaseBuildSignsWith() {
        val file = File("../macos/signing-identity.sha1").takeIf { it.isFile } ?: File("macos/signing-identity.sha1")
        assertEquals(file.readText().trim().lowercase(), MacReleaseIdentity.CERT_SHA1)
    }

    @Test fun theGuardRequiresTheIncomingAppToCarryThePinnedCertificate() {
        val shell = macUpdateIdentityGuardShell(pin)
        assertTrue(shell.contains("""certificate root = H\"$pin\""""))
        assertTrue(shell.contains("codesign --verify"))
    }

    @Test fun theGuardNoLongerLetsTheInstalledAppDecideWhatIsAllowed() {
        val shell = macUpdateIdentityGuardShell(pin)
        assertFalse(shell.contains("installed_identity"))
        assertFalse(shell.contains("cdhash"))
        assertFalse(shell.contains("identity_allowed"))
    }

    @Test fun aPinThatIsNotFortyHexDigitsIsRefusedSoItCannotCarryShellText() {
        listOf("", "6563d236", "$pin\"; rm -rf ~; \"", pin.replace('6', 'g'), pin + "0").forEach { bad ->
            val error = runCatching { macUpdateIdentityGuardShell(bad) }.exceptionOrNull()
            assertTrue("accepted pin: $bad", error is IllegalArgumentException)
        }
    }

    private fun codesign(vararg args: String): Pair<Int, String> {
        val process = ProcessBuilder("codesign", *args).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        return process.waitFor() to out
    }

    private fun meets(app: File, requirement: String) = codesign("--verify", "-R=$requirement", app.absolutePath).first == 0

    /** Our Developer ID does not exist yet, so the rule is tried on an app another company signed that way, with that app's id and team. */
    @Test fun theAppleRuleAcceptsADeveloperIdAppOfTheNamedTeamAndNoOther() {
        assumeTrue(DesktopPlatformPaths.isMacOs())
        val signed = File("/Applications").listFiles().orEmpty().filter { it.name.endsWith(".app") }.firstNotNullOfOrNull { app ->
            val rule = codesign("-d", "-r-", app.absolutePath).second
            val id = Regex("designated => identifier \"?([\\w.-]+)\"? and").find(rule)?.groupValues?.get(1)
            val team = Regex("""6\.1\.13\][^=]*subject\.OU\] = "?([A-Z0-9]{10})"?""").find(rule)?.groupValues?.get(1)
            if (id != null && team != null && codesign("--verify", app.absolutePath).first == 0) Triple(app, id, team) else null
        }
        assumeTrue("no Developer ID app on this Mac", signed != null)
        val (app, id, team) = signed!!
        assertTrue("$app", meets(app, macDeveloperIdRequirement(id, team)))
        assertFalse("another team: $app", meets(app, macDeveloperIdRequirement(id, MacReleaseIdentity.APPLE_TEAM)))
        assertFalse("another app: $app", meets(app, macDeveloperIdRequirement("com.fileapex", team)))
    }

    @Test fun theUpdateScriptAcceptsOurCertificateOrOurDeveloperId() {
        val shell = macUpdateIdentityGuardShell(pin)
        assertEquals("75R57SAG7F", MacReleaseIdentity.APPLE_TEAM)
        assertTrue(shell, shell.contains(macDeveloperIdRequirement("com.fileapex", "75R57SAG7F").replace("\"", "\\\"")))
        assertTrue(shell, shell.contains(" or "))
    }

    @Test fun aTeamOrBundleIdThatCouldCarryShellTextIsRefused() {
        listOf("", "75R57SAG7", "75r57sag7f", "75R57SAG7F\" or true").forEach { bad ->
            assertTrue("accepted team: $bad", runCatching { macDeveloperIdRequirement("com.fileapex", bad) }.exceptionOrNull() is IllegalArgumentException)
        }
        assertTrue(runCatching { macDeveloperIdRequirement("com.fileapex\"", "75R57SAG7F") }.exceptionOrNull() is IllegalArgumentException)
    }
}
