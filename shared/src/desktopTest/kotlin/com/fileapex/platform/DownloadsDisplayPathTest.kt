package com.fileapex.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadsDisplayPathTest {
    @Test
    fun aSandboxedDeviceNamesTheFolderInsteadOfItsContainer() {
        assertEquals("FileApex/a.png", DownloadsPaths.displayPath("/var/mobile/Containers/Data/Application/5F/Documents/a.png", sandboxLabel = "FileApex"))
        assertEquals("/Users/me/Downloads/FileApex/a.png", DownloadsPaths.displayPath("/Users/me/Downloads/FileApex/a.png", sandboxLabel = null))
    }
}
