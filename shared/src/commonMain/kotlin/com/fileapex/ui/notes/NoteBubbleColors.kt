package com.fileapex.ui.notes

import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import com.fileapex.data.settings.BulletinBoardStyle
import com.fileapex.ui.BrandCoolBlue
import com.fileapex.ui.IosModernApexBlue

/** Text and header colors a bubble uses; the paper and glass styles override the theme's own. */
internal data class NoteBubbleColors(val text: Color, val subText: Color, val header: Color) {
    companion object {
        fun resolve(
            style: BulletinBoardStyle,
            isMine: Boolean,
            isCustomGlass: Boolean,
            textColor: Color,
            subTextColor: Color,
            defaultAccent: Color
        ): NoteBubbleColors {
            val text = when (style) {
                BulletinBoardStyle.STICKY_NOTE, BulletinBoardStyle.TORN_LEDGER -> Color(0xFF1E2022)
                BulletinBoardStyle.IOS_MODERN -> if (isMine) Color.White else textColor
                BulletinBoardStyle.AERO_GLASS -> Color.White
                else -> textColor
            }
            val subText = when (style) {
                BulletinBoardStyle.STICKY_NOTE, BulletinBoardStyle.TORN_LEDGER -> Color(0xFF555960)
                BulletinBoardStyle.IOS_MODERN -> if (isMine) Color.White.copy(alpha = 0.85f) else subTextColor
                BulletinBoardStyle.AERO_GLASS -> Color.White.copy(alpha = 0.75f)
                else -> subTextColor
            }
            val header = when (style) {
                BulletinBoardStyle.DEFAULT -> if (isCustomGlass) Color(0xFF00E676) else defaultAccent
                BulletinBoardStyle.STICKY_NOTE -> Color(0xFFB71C1C)
                BulletinBoardStyle.TORN_LEDGER -> Color(0xFF1E5BB0)
                BulletinBoardStyle.IOS_MODERN -> if (isMine) Color.White else IosModernApexBlue
                BulletinBoardStyle.MATERIAL_YOU -> BrandCoolBlue
                BulletinBoardStyle.AERO_GLASS -> Color(0xFF4ADE80)
            }
            return NoteBubbleColors(text, subText, header)
        }
    }
}
