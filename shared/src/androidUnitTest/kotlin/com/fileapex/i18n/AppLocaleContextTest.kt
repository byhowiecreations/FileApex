package com.fileapex.i18n

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The language is the only thing the app overrides: everything else has to follow the screen the window is on. */
@RunWith(RobolectricTestRunner::class)
class AppLocaleContextTest {
    @Test
    fun theOverrideHoldsTheLanguageAndNothingElse() {
        val override = localeOverride(AppLocale.ES)
        assertEquals("es", override.locales[0].language)
        assertEquals(0, override.densityDpi)
        assertEquals(0, override.screenWidthDp)
        assertEquals(0, override.smallestScreenWidthDp)
        assertEquals(0, override.orientation)
        assertEquals(0f, override.fontScale, 0f)
        assertEquals(0, override.uiMode)
    }

    @Test
    fun theContextSpeaksTheChosenLanguage() {
        val context = ApplicationProvider.getApplicationContext<Context>().withAppLocale(AppLocale.ES)
        assertEquals("es", context.resources.configuration.locales[0].language)
        assertEquals(ApplicationProvider.getApplicationContext<Context>().resources.configuration.densityDpi, context.resources.configuration.densityDpi)
    }
}
