package com.fileapex.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.fileapex.data.settings.AccentChoice

/** The three tones the light themes draw their accent in: fills, strong text and icons, and a pale tint behind selected items. */
data class AccentColors(val main: Color, val dark: Color, val container: Color)

/** Every accent keeps white text on [AccentColors.main] readable. */
val AccentChoice.colors: AccentColors
    get() = when (this) {
        AccentChoice.Blue -> AccentColors(Color(0xFF2459B2), Color(0xFF1A4388), Color(0xFFDCE8F8))
        AccentChoice.Teal -> AccentColors(Color(0xFF0F766E), Color(0xFF0A5C56), Color(0xFFDDF1EE))
        AccentChoice.Indigo -> AccentColors(Color(0xFF4338CA), Color(0xFF3730A3), Color(0xFFE2E0FA))
        AccentChoice.Violet -> AccentColors(Color(0xFF6D28D9), Color(0xFF5B21B6), Color(0xFFEDE5FB))
        AccentChoice.Rose -> AccentColors(Color(0xFFBE123C), Color(0xFF9F1239), Color(0xFFFCE4EA))
        AccentChoice.Orange -> AccentColors(Color(0xFFC2410C), Color(0xFF9A3412), Color(0xFFFDE8DA))
        AccentChoice.Green -> AccentColors(Color(0xFF15803D), Color(0xFF166534), Color(0xFFDDF3E4))
        AccentChoice.Slate -> AccentColors(Color(0xFF475569), Color(0xFF334155), Color(0xFFE5E9EF))
    }

val LocalAccent = staticCompositionLocalOf { AccentChoice.Teal.colors }

@Composable
fun fileApexAccent(): Color = LocalAccent.current.main

@Composable
fun fileApexAccentDark(): Color = LocalAccent.current.dark

@Composable
fun fileApexAccentContainer(): Color = LocalAccent.current.container
