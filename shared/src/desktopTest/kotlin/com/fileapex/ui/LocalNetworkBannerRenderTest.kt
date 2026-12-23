package com.fileapex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.platform.LocalNetworkAccess
import com.fileapex.ui.theme.FileApexTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The message is drawn only while the iPhone keeps FileApex off the local network. */
class LocalNetworkBannerRenderTest {
    private val background = 0xFF101418.toInt()

    @After
    fun reset() {
        LocalNetworkAccess.report(0)
        LocalNetworkAccess.openSettings = null
    }

    private fun drawnPixels(): Int {
        val scene = ImageComposeScene(width = 786, height = 400, density = Density(2f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                Box(Modifier.fillMaxSize().background(Color(background))) { LocalNetworkBanner() }
            }
        }
        try {
            val image = scene.render(0L)
            val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(image)
            return (0 until bitmap.height).sumOf { y -> (0 until bitmap.width).count { x -> bitmap.getColor(x, y) != background } }
        } finally {
            scene.close()
        }
    }

    @Test
    fun nothingIsDrawnWhileTheNetworkIsAllowed() = assertEquals(0, drawnPixels())

    @Test
    fun aRefusalIsDrawnAndGoesAwayOnceAllowed() {
        LocalNetworkAccess.openSettings = {}
        LocalNetworkAccess.report(-65570)
        assertTrue(drawnPixels() > 10_000)
        LocalNetworkAccess.report(0)
        assertEquals(0, drawnPixels())
    }
}
