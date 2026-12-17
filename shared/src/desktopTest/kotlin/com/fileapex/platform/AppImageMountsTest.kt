package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppImageMountsTest {
    private val mountInfo = """
        46 28 0:37 / /sys/fs/fuse/connections rw,nosuid,nodev,noexec,relatime shared:19 - fusectl fusectl rw
        384 361 0:66 / /run/user/1000/doc rw,nosuid,nodev,relatime shared:962 - fuse.portal portal rw,user_id=1000,group_id=1000
        901 47 0:90 / /tmp/.mount_FileApkJemCp ro,nosuid,nodev,relatime shared:5 - fuse.FileApex.AppImage /home/u/FileApex.AppImage ro,user_id=1000,group_id=1000
        902 47 0:91 / /tmp/.mount_FileApIaLgBI ro,nosuid,nodev,relatime shared:6 - fuse.FileApex.AppImage /home/u/FileApex.AppImage ro,user_id=1000,group_id=1000
        903 47 0:92 / /tmp/.mount_OtherAppX1 ro,nosuid,nodev,relatime shared:7 - fuse.Other.AppImage /home/u/Other.AppImage ro,user_id=1000,group_id=1000
        904 47 0:93 / /tmp/.mount_FileApNotFuse rw,relatime shared:8 - tmpfs tmpfs rw
    """.trimIndent()

    private class Fake(var dead: Set<String> = emptySet()) {
        val unmounted = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var unmountWorks = true
    }

    private fun mounts(f: Fake, info: String = mountInfo, env: Map<String, String> = emptyMap()) = AppImageMounts(
        mountInfo = { info },
        isDisconnected = { it in f.dead },
        unmount = { f.unmounted += it; f.unmountWorks },
        removeDir = { f.removed += it },
        env = { env[it] }
    )

    @Test fun onlyFileApexAppImageFuseMountsAreCandidates() {
        assertEquals(listOf("/tmp/.mount_FileApkJemCp", "/tmp/.mount_FileApIaLgBI"), AppImageMounts.mountPoints(mountInfo))
    }

    @Test fun aSweepUnmountsAndRemovesOnlyTheMountsWhoseHelperIsGone() {
        val f = Fake(dead = setOf("/tmp/.mount_FileApkJemCp"))
        assertEquals(1, mounts(f).sweepStale())
        assertEquals(listOf("/tmp/.mount_FileApkJemCp"), f.unmounted)
        assertEquals(listOf("/tmp/.mount_FileApkJemCp"), f.removed)
    }

    @Test fun aMountThatCannotBeUnmountedIsLeftAndNotCounted() {
        val f = Fake(dead = setOf("/tmp/.mount_FileApkJemCp")).apply { unmountWorks = false }
        assertEquals(0, mounts(f).sweepStale())
        assertTrue(f.removed.isEmpty())
    }

    @Test fun aLiveMountIsNeverTouched() {
        val f = Fake()
        assertEquals(0, mounts(f).sweepStale())
        assertTrue(f.unmounted.isEmpty() && f.removed.isEmpty())
    }

    @Test fun theProcessDetachesItsOwnMountOnlyWhenAppDirIsOneOfTheseMounts() {
        val f = Fake()
        assertTrue(mounts(f, env = mapOf("APPDIR" to "/tmp/.mount_FileApIaLgBI")).detachOwn())
        assertEquals(listOf("/tmp/.mount_FileApIaLgBI"), f.unmounted)
        assertEquals(listOf("/tmp/.mount_FileApIaLgBI"), f.removed)
    }

    @Test fun anAppDirThatIsNotAFileApexAppImageMountIsNeverUnmounted() {
        listOf("/", "/home/u", "/tmp/.mount_OtherAppX1", "/tmp/.mount_FileApGone", "").forEach { dir ->
            val f = Fake()
            assertFalse(dir, mounts(f, env = mapOf("APPDIR" to dir)).detachOwn())
            assertTrue(dir, f.unmounted.isEmpty())
        }
        assertFalse(mounts(Fake()).detachOwn())
    }

    @Test fun anEscapedMountPointIsIgnored() {
        val info = "905 47 0:94 / /tmp/.mount_FileAp\\040x ro - fuse.FileApex.AppImage a ro"
        assertEquals(emptyList<String>(), AppImageMounts.mountPoints(info))
    }
}
