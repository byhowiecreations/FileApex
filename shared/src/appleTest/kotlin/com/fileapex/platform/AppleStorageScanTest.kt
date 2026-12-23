package com.fileapex.platform

import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.io.writeBytes
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppleStorageScanTest {
    @Test fun theDeviceUsageIsAPositiveCapacityWithSomeSpaceUsed() {
        val usage = platformStorageUsage()
        assertTrue(usage.totalBytes > 0)
        assertTrue(usage.usedBytes in 1..usage.totalBytes)
    }

    @Test fun filesAreGroupedByKindAndHiddenOnesAndTheTrashAreLeftOut() {
        val root = File(NSTemporaryDirectory() + NSUUID().UUIDString).also { it.mkdirs() }
        File(root.path + "/sub").mkdirs()
        File(root.path + "/p.jpg").writeBytes(ByteArray(10))
        File(root.path + "/sub/v.mov").writeBytes(ByteArray(30))
        File(root.path + "/sub/n.txt").writeBytes(ByteArray(20))
        File(root.path + "/.hidden.jpg").writeBytes(ByteArray(5))
        File(root.path + "/empty.jpg").writeBytes(ByteArray(0))
        val entries = walkStorageFiles(root)
        assertEquals(setOf("p.jpg", "v.mov", "n.txt"), entries.map { it.name }.toSet())
        assertEquals(30L, entries.first { it.name == "v.mov" }.sizeBytes)
        assertEquals(StorageCategory.Videos, StorageCategory.of("v.mov", null))
    }
}
