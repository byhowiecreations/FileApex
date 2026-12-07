package com.fileapex.platform

import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tailscale 1.106.3 is the first release that adds the ML-KEM-768 step to the WireGuard handshake between updated nodes. */
class TailscaleVersionGuardTest {
    @Test fun tsnetRequiresATailscaleWithThePostQuantumHandshake() {
        val line = Regex("""(?m)^\s*tailscale\.com v(\d+)\.(\d+)\.(\d+)\s*$""").find(File("../native/tsnet/go.mod").readText())
        assertNotNull("native/tsnet/go.mod must require tailscale.com", line)
        val (major, minor, patch) = line!!.groupValues.drop(1).map { it.toInt() }
        val required = Triple(1, 106, 3)
        assertTrue("tailscale.com v$major.$minor.$patch is older than v1.106.3", Triple(major, minor, patch).let {
            it.first > required.first || (it.first == required.first && (it.second > required.second || (it.second == required.second && it.third >= required.third)))
        })
    }
}
