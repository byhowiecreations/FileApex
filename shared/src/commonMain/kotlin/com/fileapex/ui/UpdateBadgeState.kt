package com.fileapex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.update.AppUpdateCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Where the "update available" dot sits now: Settings icon, then System & App group, then the Check for Updates row. */
object UpdateBadgeState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tracker = UpdateBadgeTracker()
    private val settingsOpen = MutableStateFlow(false)
    private val systemAppExpanded = MutableStateFlow(false)

    val spot: StateFlow<UpdateBadgeSpot> = combine(
        AppUpdateCoordinator.pendingUpdate,
        settingsOpen,
        systemAppExpanded
    ) { offer, open, expanded -> tracker.spot(offer != null, open, expanded) }
        .stateIn(scope, SharingStarted.Eagerly, UpdateBadgeSpot.None)

    fun setSettingsOpen(open: Boolean) {
        settingsOpen.value = open
    }

    fun setSystemAppExpanded(expanded: Boolean) {
        systemAppExpanded.value = expanded
    }
}

@Composable
fun rememberUpdateBadgeSpot(): State<UpdateBadgeSpot> = UpdateBadgeState.spot.collectAsState()

/** True while the dot belongs on the Settings icon of whichever navigation the theme draws. */
@Composable
fun settingsIconShowsUpdateDot(): Boolean = rememberUpdateBadgeSpot().value == UpdateBadgeSpot.SettingsIcon

@Composable
fun UpdateAvailableDot(modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(9.dp).background(MaterialTheme.colorScheme.error, CircleShape))
}
