package com.fileapex.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.domain.browse.LocationView
import com.fileapex.i18n.stringRes
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.ui.SettingsScreenLayoutMode
import com.fileapex.ui.explorer.ManagePlacesFavorites
import com.fileapex.ui.explorer.ManagePlacesOptions
import com.fileapex.ui.explorer.ManagePlacesToggles

/** The same choices as the gear in the location menu, kept in one store so a change in either place is the same change. */
@Composable
internal fun ManagePlacesSettingsPage(layoutMode: SettingsScreenLayoutMode, onBack: () -> Unit) {
    val override by FileApexServices.settings.locationMenu.overrideOn.collectAsState()
    SettingsPageShell(title = stringRes("manage_places_title"), layoutMode = layoutMode, onBack = onBack) { contentModifier ->
        Column(modifier = contentModifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = stringRes("manage_places_page_intro"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            ManagePlacesOptions()
            if (override) {
                SectionHeader(stringRes("location_view_all"))
                ManagePlacesToggles(LocationView.LocalFiles, deviceIsPhone = !usesDesktopFileSelection())
            } else {
                SectionHeader(stringRes("location_view_local"))
                ManagePlacesToggles(LocationView.LocalFiles, deviceIsPhone = !usesDesktopFileSelection())
                SectionHeader(stringRes("location_view_remote"))
                ManagePlacesToggles(LocationView.Remote, deviceIsPhone = true)
                SectionHeader(stringRes("location_view_split"))
                ManagePlacesToggles(LocationView.SplitView, deviceIsPhone = true)
            }
            HorizontalDivider(Modifier.padding(top = 12.dp))
            ManagePlacesFavorites()
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    HorizontalDivider(Modifier.padding(top = 12.dp))
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}
