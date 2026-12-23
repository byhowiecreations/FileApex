package com.fileapex.di

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.settings.initAndroidAppSettings
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
actual abstract class PlatformDatabaseTest actual constructor() {
    init {
        initAndroidAppSettings(ApplicationProvider.getApplicationContext<Context>())
    }
}
