package com.fileapex.data.identity

import com.fileapex.platform.DesktopPlatformPaths
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalIdentityWriteTest {
    /** Another process that is saving at the same moment owns its own unfinished file; ours must not depend on that name. */
    @Test
    fun anUnfinishedWriteOfAnotherProcessDoesNotStopThisOne() {
        val target = DesktopPlatformPaths.identityPropertiesFile()
        val name = loadLocalIdentity().deviceName
        val others = File(target.path + ".tmp")
        others.delete()
        assertTrue(others.mkdirs())
        try {
            updateLocalDeviceName("Write test")
            assertEquals("Write test", loadLocalIdentity().deviceName)
            assertTrue("no temporary file stays behind", target.parentFile.listFiles().orEmpty().none { it.isFile && it.name.endsWith(".tmp") && it.name.startsWith(target.name) })
        } finally {
            others.delete()
            updateLocalDeviceName(name)
        }
    }
}
