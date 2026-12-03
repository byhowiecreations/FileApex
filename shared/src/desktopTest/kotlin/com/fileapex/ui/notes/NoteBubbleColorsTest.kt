package com.fileapex.ui.notes

import androidx.compose.ui.graphics.Color
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.ui.BrandCoolBlue
import com.fileapex.ui.IosModernApexBlue
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteBubbleColorsTest {
    private val text = Color(0xFF111111)
    private val sub = Color(0xFF222222)
    private val accent = Color(0xFF123456)

    private fun resolve(style: BulletinBoardStyle, isMine: Boolean = false, glass: Boolean = false) =
        NoteBubbleColors.resolve(style, isMine, glass, text, sub, accent)

    @Test
    fun paperStylesUseDarkInkWhoeverSentIt() {
        listOf(BulletinBoardStyle.STICKY_NOTE, BulletinBoardStyle.TORN_LEDGER).forEach { style ->
            listOf(true, false).forEach { mine ->
                val colors = resolve(style, mine)
                assertEquals(Color(0xFF1E2022), colors.text)
                assertEquals(Color(0xFF555960), colors.subText)
            }
        }
    }

    @Test
    fun iosModernOwnBubblesAreWhiteAndOthersKeepTheThemeText() {
        assertEquals(Color.White, resolve(BulletinBoardStyle.IOS_MODERN, isMine = true).text)
        assertEquals(Color.White.copy(alpha = 0.85f), resolve(BulletinBoardStyle.IOS_MODERN, isMine = true).subText)
        assertEquals(text, resolve(BulletinBoardStyle.IOS_MODERN, isMine = false).text)
        assertEquals(sub, resolve(BulletinBoardStyle.IOS_MODERN, isMine = false).subText)
    }

    @Test
    fun aeroGlassIsAlwaysWhiteText() {
        assertEquals(Color.White, resolve(BulletinBoardStyle.AERO_GLASS).text)
        assertEquals(Color.White.copy(alpha = 0.75f), resolve(BulletinBoardStyle.AERO_GLASS).subText)
    }

    @Test
    fun defaultAndMaterialYouKeepTheThemeText() {
        listOf(BulletinBoardStyle.DEFAULT, BulletinBoardStyle.MATERIAL_YOU).forEach { style ->
            assertEquals(text, resolve(style).text)
            assertEquals(sub, resolve(style).subText)
        }
    }

    @Test
    fun headerColorPerStyle() {
        assertEquals(accent, resolve(BulletinBoardStyle.DEFAULT).header)
        assertEquals(Color(0xFF00E676), resolve(BulletinBoardStyle.DEFAULT, glass = true).header)
        assertEquals(Color(0xFFB71C1C), resolve(BulletinBoardStyle.STICKY_NOTE).header)
        assertEquals(Color(0xFF1E5BB0), resolve(BulletinBoardStyle.TORN_LEDGER).header)
        assertEquals(Color.White, resolve(BulletinBoardStyle.IOS_MODERN, isMine = true).header)
        assertEquals(IosModernApexBlue, resolve(BulletinBoardStyle.IOS_MODERN, isMine = false).header)
        assertEquals(BrandCoolBlue, resolve(BulletinBoardStyle.MATERIAL_YOU).header)
        assertEquals(Color(0xFF4ADE80), resolve(BulletinBoardStyle.AERO_GLASS).header)
    }
}
