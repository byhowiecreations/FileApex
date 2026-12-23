package com.fileapex.di

import org.junit.After
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

class StoreManagedBuildTest {
    @After fun reset() { FileApexServices.isAppStoreBuild = false }

    @Test fun anAppStoreBuildIsUpdatedByItsStoreLikePlayAndFdroid() {
        assertFalse(FileApexServices.managedByStore)
        FileApexServices.isAppStoreBuild = true
        assertTrue(FileApexServices.managedByStore)
    }
}
