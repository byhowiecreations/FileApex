package com.fileapex.platform

import android.os.Environment
import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.settings.initAndroidAppSettings
import com.fileapex.di.FileApexServices
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class MediaInboxTest {
    private val dcim get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "FileApex")

    @Before
    fun setUp() = initAndroidAppSettings(ApplicationProvider.getApplicationContext())

    @After
    fun tearDown() = FileApexServices.settings.sharing.setSaveMediaToDcim(false)

    @Test
    fun switchedOffNoFolderIsMadeAndPicturesLandInTheReceiveFolder() {
        FileApexServices.settings.sharing.setSaveMediaToDcim(false)
        assertNull(DownloadsPaths.mediaInbox())
        assertEquals("/received", DownloadsPaths.landingFolder("photo.jpg", "/received"))
        assertFalse(dcim.exists())
    }

    @Test
    fun switchedOnOnlyPicturesAndVideosLandInDcim() {
        FileApexServices.settings.sharing.setSaveMediaToDcim(true)
        assertEquals(dcim.absolutePath, DownloadsPaths.landingFolder("photo.jpg", "/received"))
        assertEquals("/received", DownloadsPaths.landingFolder("notes.pdf", "/received"))
    }
}
