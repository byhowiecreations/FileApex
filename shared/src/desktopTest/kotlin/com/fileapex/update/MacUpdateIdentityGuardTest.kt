package com.fileapex.update

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An update must be signed by the release certificate pinned in the app, never by whatever signed the installed copy. */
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
}
