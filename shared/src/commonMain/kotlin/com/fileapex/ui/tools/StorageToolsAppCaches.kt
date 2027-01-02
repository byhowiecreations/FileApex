package com.fileapex.ui.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.UserFacingErrors
import com.fileapex.i18n.stringRes
import com.fileapex.platform.AppCacheClearAction
import com.fileapex.platform.AppCacheClearResult
import com.fileapex.platform.AppCacheEvents
import com.fileapex.platform.AppCacheSizeFilter
import com.fileapex.platform.AppCacheState
import com.fileapex.platform.availableClearActions
import com.fileapex.platform.clearAppCachesDirectly
import com.fileapex.platform.clearAppCachesViaShizuku
import com.fileapex.platform.computeFreedBytes
import com.fileapex.platform.filterAppCacheEntries
import com.fileapex.platform.launchSystemClearAppCache
import com.fileapex.platform.openAppStorageSettings
import com.fileapex.platform.queryAppCaches
import com.fileapex.platform.selectAllSelectableAppCaches
import com.fileapex.platform.selectLargeAppCaches
import com.fileapex.platform.startAccessibilityCacheClear
import com.fileapex.platform.totalAppCacheBytes
import com.fileapex.ui.EmptyState
import com.fileapex.ui.rememberKept
import com.fileapex.ui.rememberKeptList
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppCachesPage(
    state: AppCacheState?,
    loading: Boolean,
    scope: CoroutineScope,
    onRefresh: () -> Unit,
    onError: (String?) -> Unit,
) {
    val autoProgress by AppCacheEvents.progress.collectAsState()
    val lastResult by AppCacheEvents.lastResult.collectAsState()
    val exclusionsStore = remember {
        if (FileApexServices.isDatabaseReady()) FileApexServices.settings.appCacheExclusionsStore else null
    }
    val excluded by (exclusionsStore?.excluded?.collectAsState() ?: remember { mutableStateOf(emptySet()) })

    if (state == null || (loading && state.entries.isEmpty())) {
        CenteredNote(stringRes("storage_scanning"))
        return
    }
    val actions = remember(state) { availableClearActions(state) }
    val canSelect = AppCacheClearAction.DIRECT_CLEAR_SELECTED in actions ||
        AppCacheClearAction.SHIZUKU_CLEAR_ALL in actions ||
        AppCacheClearAction.ACCESSIBILITY_CLEAR_SELECTED in actions
    val tapHintKey = if (state.canDirectClear) "storage_app_caches_tap_hint_desktop" else "storage_app_caches_tap_hint"

    var sizeFilter by rememberKept("app-cache-filter") { mutableStateOf(AppCacheSizeFilter.ALL) }
    var selected by rememberKept("app-cache-selected", state.entries) { mutableStateOf(emptySet<String>()) }
    var working by rememberKept("app-cache-working") { mutableStateOf(false) }

    val visibleEntries = remember(state.entries, state.usageAccessGranted, sizeFilter) {
        if (state.usageAccessGranted) filterAppCacheEntries(state.entries, sizeFilter) else state.entries
    }
    val maxBytes = remember(visibleEntries) { visibleEntries.maxOfOrNull { it.cacheBytes } ?: 0L }

    Column(Modifier.fillMaxSize()) {
        AppCacheSummaryCard(
            totalBytes = totalAppCacheBytes(state.entries),
            appCount = state.entries.size,
            usageAccessGranted = state.usageAccessGranted,
            showSystemClear = AppCacheClearAction.SYSTEM_CLEAR_ALL in actions,
            busy = loading || working || autoProgress != null,
            onSystemClear = { launchSystemClearAppCache() },
            onRefresh = onRefresh,
        )

        if (!state.usageAccessGranted) {
            UsageAccessBanner()
        }
        autoProgress?.let { AutoClearProgressBanner(it) }
        lastResult?.let { ClearResultBanner(it) { AppCacheEvents.lastResult.value = null } }

        if (state.automationEligible && !state.shizukuReady && !state.accessibilityReady) {
            OptionalAutomationRow()
        }

        if (state.usageAccessGranted && state.entries.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AppCacheSizeFilter.entries.forEach { option ->
                    FilterChip(
                        selected = sizeFilter == option,
                        onClick = { sizeFilter = option },
                        label = { Text(stringRes(option.labelKey)) },
                    )
                }
            }
        }

        if (visibleEntries.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.CleaningServices,
                title = stringRes("storage_empty_list"),
                modifier = Modifier.fillMaxSize(),
            )
            return@Column
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringRes(tapHintKey),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (canSelect && state.usageAccessGranted) {
                TextButton(onClick = { selected = selectLargeAppCaches(visibleEntries, excluded) }) {
                    Text(stringRes("storage_app_caches_select_large"))
                }
            }
            if (canSelect) {
                val allSelectable = remember(visibleEntries, excluded) {
                    selectAllSelectableAppCaches(visibleEntries, excluded)
                }
                TextButton(onClick = {
                    selected = if (selected.containsAll(allSelectable) && allSelectable.isNotEmpty()) emptySet()
                    else allSelectable
                }) {
                    Text(stringRes("storage_select_all"))
                }
            }
        }

        LazyColumn(Modifier.weight(1f), rememberKeptList("app-caches-list")) {
            items(visibleEntries, key = { it.packageName }) { entry ->
                val isExcluded = entry.packageName in excluded
                val checked = entry.packageName in selected && !isExcluded
                AppCacheRow(
                    entry = entry,
                    maxBytes = maxBytes,
                    showSize = state.usageAccessGranted,
                    selectable = canSelect,
                    checked = checked,
                    excluded = isExcluded,
                    onToggleSelect = {
                        selected = if (checked) selected - entry.packageName else selected + entry.packageName
                    },
                    onToggleExclude = {
                        exclusionsStore?.toggle(entry.packageName)
                        if (!isExcluded) selected = selected - entry.packageName
                    },
                    onOpenInfo = { openAppStorageSettings(entry.packageName) },
                )
            }
        }

        if (canSelect && selected.isNotEmpty()) {
            val chosen = remember(state.entries, selected, excluded) {
                state.entries.filter { it.packageName in selected && it.packageName !in excluded }
            }
            if (chosen.isNotEmpty()) {
                AppCacheSelectionBar(
                    chosen = chosen,
                    showSize = state.usageAccessGranted,
                    actions = actions,
                    busy = working || autoProgress != null,
                    onClearDirect = {
                        working = true
                        runDirectCacheClear(scope, chosen, onError) {
                            selected = emptySet()
                            onRefresh()
                            working = false
                        }
                    },
                    onClearShizuku = {
                        working = true
                        runShizukuCacheClear(scope, state.entries, chosen, onError) {
                            selected = emptySet()
                            onRefresh()
                            working = false
                        }
                    },
                    onClearAccessibility = {
                        if (startAccessibilityCacheClear(chosen)) {
                            selected = emptySet()
                        }
                    },
                )
            }
        }
    }
}

private fun runDirectCacheClear(
    scope: CoroutineScope,
    chosen: List<com.fileapex.platform.AppCacheEntry>,
    onError: (String?) -> Unit,
    onDone: () -> Unit,
) {
    scope.launch {
        val outcome = withContext(Dispatchers.IO) {
            cancellableCatching("AppCachesPage direct clear") {
                clearAppCachesDirectly(chosen.map { it.packageName })
            }
        }
        outcome.onSuccess { direct ->
            onError(null)
            AppCacheEvents.lastResult.value = AppCacheClearResult(
                requestedCount = chosen.size,
                clearedCount = direct.clearedEntries,
                freedBytes = direct.freedBytes,
                skippedFiles = direct.skippedFiles,
            )
        }.onFailure {
            onError(UserFacingErrors.message(it, "storage_scan_failed"))
        }
        onDone()
    }
}

private fun runShizukuCacheClear(
    scope: CoroutineScope,
    before: List<com.fileapex.platform.AppCacheEntry>,
    chosen: List<com.fileapex.platform.AppCacheEntry>,
    onError: (String?) -> Unit,
    onDone: () -> Unit,
) {
    val targets = chosen.map { it.packageName }
    scope.launch {
        val outcome = withContext(Dispatchers.IO) {
            cancellableCatching("AppCachesPage shizuku clear") {
                val cleared = clearAppCachesViaShizuku(targets)
                val after = queryAppCaches().entries
                cleared to computeFreedBytes(before, after, targets.toSet())
            }
        }
        outcome.onSuccess { (cleared, freed) ->
            onError(null)
            AppCacheEvents.lastResult.value = AppCacheClearResult(
                requestedCount = chosen.size,
                clearedCount = cleared,
                freedBytes = freed,
            )
        }.onFailure {
            onError(UserFacingErrors.message(it, "storage_scan_failed"))
        }
        onDone()
    }
}
