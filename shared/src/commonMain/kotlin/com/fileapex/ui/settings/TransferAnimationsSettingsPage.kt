package com.fileapex.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.ArrivalEdge
import com.fileapex.data.settings.ArrivalStyle
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.stringRes
import com.fileapex.platform.isDesktopHost
import com.fileapex.platform.previewTransferArrivalEffect
import com.fileapex.ui.SettingsScreenLayoutMode

private data class StyleOption(
    val style: ArrivalStyle,
    val titleKey: String,
    val descKey: String
)

private val STYLE_OPTIONS = listOf(
    StyleOption(ArrivalStyle.NotchIsland, "transfer_effects_style_notch_island", "transfer_effects_style_notch_island_desc"),
    StyleOption(ArrivalStyle.DropIn, "transfer_effects_style_drop_in", "transfer_effects_style_drop_in_desc"),
    StyleOption(ArrivalStyle.WarpDissolve, "transfer_effects_style_warp_dissolve", "transfer_effects_style_warp_dissolve_desc"),
    StyleOption(ArrivalStyle.LightField, "transfer_effects_style_light_field", "transfer_effects_style_light_field_desc"),
    StyleOption(ArrivalStyle.OrbitalSlingshot, "transfer_effects_style_orbital", "transfer_effects_style_orbital_desc")
)

internal fun arrivalStyleTitleKey(style: ArrivalStyle): String = when (style) {
    ArrivalStyle.DropIn -> "transfer_effects_style_drop_in"
    ArrivalStyle.LightField -> "transfer_effects_style_light_field"
    ArrivalStyle.WarpDissolve -> "transfer_effects_style_warp_dissolve"
    ArrivalStyle.OrbitalSlingshot -> "transfer_effects_style_orbital"
    ArrivalStyle.NotchIsland -> "transfer_effects_style_notch_island"
    ArrivalStyle.NotchTuck -> "transfer_effects_style_notch_tuck"
    ArrivalStyle.Minimal -> "transfer_effects_style_minimal"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TransferAnimationsSettingsPage(
    layoutMode: SettingsScreenLayoutMode,
    onBack: () -> Unit
) {
    val fx = FileApexServices.settings.transferEffects
    val enabled by fx.arrivalAnimationEnabled.collectAsState()
    val style by fx.arrivalStyle.collectAsState()
    val edge by fx.arrivalEdge.collectAsState()
    val soundEnabled by fx.arrivalSoundEnabled.collectAsState()
    val hapticsEnabled by fx.hapticFeedbackEnabled.collectAsState()

    SettingsPageShell(
        title = stringRes("transfer_animations_title"),
        layoutMode = layoutMode,
        onBack = onBack
    ) { contentModifier ->
        Column(
            modifier = contentModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringRes("transfer_effects_arrival_animation"), style = MaterialTheme.typography.titleMedium)
                Switch(checked = enabled, onCheckedChange = fx::setArrivalAnimationEnabled)
            }

            if (enabled) {
                Text(
                    text = stringRes("transfer_effects_arrival_style"),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                STYLE_OPTIONS.forEach { option ->
                    val isSelected = style == option.style
                    StyleDemoCard(
                        option = option,
                        selected = isSelected,
                        onSelect = { fx.setArrivalStyle(option.style) }
                    )
                }

                if (isDesktopHost() && (style == ArrivalStyle.LightField || style == ArrivalStyle.OrbitalSlingshot)) {
                    val effectiveEdge = if (style == ArrivalStyle.LightField && edge == ArrivalEdge.TopNotch) ArrivalEdge.RightEdge else edge
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text(stringRes("transfer_effects_arrival_edge"), style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (style == ArrivalStyle.OrbitalSlingshot) {
                            FilterChip(
                                selected = effectiveEdge == ArrivalEdge.TopNotch,
                                onClick = { fx.setArrivalEdge(ArrivalEdge.TopNotch) },
                                label = { Text(stringRes("transfer_effects_edge_top")) }
                            )
                        }
                        FilterChip(
                            selected = effectiveEdge == ArrivalEdge.LeftEdge,
                            onClick = { fx.setArrivalEdge(ArrivalEdge.LeftEdge) },
                            label = { Text(stringRes("transfer_effects_edge_left")) }
                        )
                        FilterChip(
                            selected = effectiveEdge == ArrivalEdge.RightEdge,
                            onClick = { fx.setArrivalEdge(ArrivalEdge.RightEdge) },
                            label = { Text(stringRes("transfer_effects_edge_right")) }
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stringRes("transfer_effects_arrival_sound"), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = soundEnabled, onCheckedChange = fx::setArrivalSoundEnabled)
            }
            if (!isDesktopHost()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(stringRes("transfer_effects_haptics"), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = hapticsEnabled, onCheckedChange = fx::setHapticFeedbackEnabled)
                }
            }

            if (enabled) {
                FilledTonalButton(
                    onClick = { previewTransferArrivalEffect() },
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
                ) {
                    Text(stringRes("transfer_effects_preview"))
                }
            }
        }
    }
}

@Composable
private fun StyleDemoCard(option: StyleOption, selected: Boolean, onSelect: () -> Unit) {
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        border = border
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TransferAnimationMiniDemo(style = option.style, selected = selected)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = stringRes(option.titleKey), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringRes(option.descKey),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}
