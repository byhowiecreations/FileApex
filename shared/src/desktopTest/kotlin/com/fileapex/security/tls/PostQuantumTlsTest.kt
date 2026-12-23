package com.fileapex.security.tls

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Mac dials peers with Apple's own TLS, which has post-quantum groups from macOS 26 on; the other desktops use the JDK's. */
class PostQuantumTlsTest {
    @Test
    fun aStackWithoutAGroupIsNeverPostQuantum() {
        assertFalse(desktopPostQuantumTls(jdk = false, mac = false, osVersion = "6.8"))
        assertFalse(desktopPostQuantumTls(jdk = false, mac = true, osVersion = "26.1"))
    }

    @Test
    fun windowsAndLinuxGoByTheJdk() = assertTrue(desktopPostQuantumTls(jdk = true, mac = false, osVersion = "10.0"))

    @Test
    fun theMacNeedsVersion26() {
        assertTrue(desktopPostQuantumTls(jdk = true, mac = true, osVersion = "26.0"))
        assertTrue(desktopPostQuantumTls(jdk = true, mac = true, osVersion = "27.3.0"))
        assertFalse(desktopPostQuantumTls(jdk = true, mac = true, osVersion = "15.6.1"))
        assertFalse(desktopPostQuantumTls(jdk = true, mac = true, osVersion = ""))
    }
}
