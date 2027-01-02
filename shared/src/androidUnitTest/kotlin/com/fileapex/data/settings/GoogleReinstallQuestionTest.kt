package com.fileapex.data.settings

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.fileapex.cloud.GoogleLinkCoordinator
import com.fileapex.di.FileApexServices
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class GoogleReinstallQuestionTest {
    /** The backup file is what raises the question at a start, so a declined question must not leave the old link in it. */
    @Test
    fun decliningTheQuestionAfterAReinstallClearsTheLinkItCameFrom() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val backup = context.getSharedPreferences("fileapex_google_backup", Context.MODE_PRIVATE)
        backup.edit()
            .putBoolean(BaseAppSettings.KEY_GOOGLE, true)
            .putString(BaseAppSettings.KEY_GOOGLE_EMAIL, "a@example.com")
            .putString(BaseAppSettings.KEY_GOOGLE_UID, "uid-1")
            .commit()
        initAndroidAppSettings(context)
        assertTrue(FileApexServices.settings.googleAccount.restorePending.value)

        // Android answers the credential call on the main thread, so that thread keeps running while the work is done elsewhere.
        val work = CoroutineScope(Dispatchers.Default).launch { GoogleLinkCoordinator.dismissPendingRestore() }
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!work.isCompleted && System.nanoTime() < end) shadowOf(Looper.getMainLooper()).idle()
        work.cancel()

        assertFalse(FileApexServices.settings.googleAccount.restorePending.value)
        assertFalse(backup.getBoolean(BaseAppSettings.KEY_GOOGLE, true))
        assertEquals("", backup.getString(BaseAppSettings.KEY_GOOGLE_EMAIL, null))
    }
}
