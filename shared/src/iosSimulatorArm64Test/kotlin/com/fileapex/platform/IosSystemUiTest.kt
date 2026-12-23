package com.fileapex.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.NSURL
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.writeToFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
class IosSystemUiTest {
    init { keyWindow = { null } }

    private fun tempFile(): String {
        val path = NSTemporaryDirectory() + "sysui-" + NSUUID().UUIDString + ".txt"
        @Suppress("CAST_NEVER_SUCCEEDS")
        (("x" as NSString).writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null))
        return path
    }

    @Test fun onlyPathsThatExistBecomeShareableUrls() {
        val real = tempFile()
        val urls = existingFileUrls(listOf(real, NSTemporaryDirectory() + "no-such-file"))
        assertEquals(1, urls.size)
        assertTrue(urls.single().fileURL)
        NSFileManager.defaultManager.removeItemAtPath(real, null)
    }

    @Test fun nothingIsPresentedWithoutAWindowOrFiles() {
        assertFalse(presentShareSheet(emptyList()))
        assertFalse(presentShareSheet(listOf(tempFile())))
    }

    @Test fun aToastWithoutAWindowIsDroppedWithoutCrashing() {
        BriefToast.show("hello")
    }

    @Test fun anUnknownSchemeIsNotOpened() {
        assertFalse(isOpenableWebUrl("file:///etc/passwd"))
        assertFalse(isOpenableWebUrl("javascript:alert(1)"))
        assertTrue(isOpenableWebUrl("https://fileapex.com/x"))
    }
}
