package com.fileapex.ui.tools

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderSizesTitleTest {
    @Test
    fun aComputerNamesTheFolderThatWasRead() {
        assertEquals("/home/me/Photos", folderSizesTitle("/home/me/Photos", root = "/home/me/Photos", wholePath = true))
        assertEquals("/home/me/Photos/2019", folderSizesTitle("/home/me/Photos/2019", root = "/home/me/Photos", wholePath = true))
    }

    @Test
    fun aWholeDriveKeepsItsSlash() {
        assertEquals("/", folderSizesTitle("", root = "", wholePath = true))
        assertEquals("C:/", folderSizesTitle("C:", root = "C:", wholePath = true))
    }

    @Test
    fun aPhoneShowsThePathInsideItsStorage() {
        assertEquals("/", folderSizesTitle("/storage/emulated/0", root = "/storage/emulated/0", wholePath = false))
        assertEquals("/DCIM", folderSizesTitle("/storage/emulated/0/DCIM", root = "/storage/emulated/0", wholePath = false))
    }
}
