package com.fileapex.ui.explorer

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.produceState
import androidx.compose.ui.text.style.TextOverflow
import com.fileapex.domain.browse.BrowsePlace
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.text.input.TextFieldValue
import com.fileapex.i18n.stringRes
import com.fileapex.ui.label
import com.fileapex.data.settings.LocalAppTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState

@Composable
internal fun ExplorerFilterBarWithSubfolders(
    frame: ExplorerFrame,
    leading: (@Composable (modifier: Modifier, compact: Boolean) -> Unit)? = null,
    loadPlaces: suspend () -> List<BrowsePlace> = { emptyList() },
    onOpenPlace: (String) -> Unit = {}
) {
    var placesStamp by remember { mutableStateOf(0) }
    val places by produceState(emptyList<BrowsePlace>(), loadPlaces, placesStamp) { value = loadPlaces() }
    frame.newFolderName?.let { name ->
        ItemNameDialog(
            titleKey = "new_folder",
            confirmKey = "create_action",
            text = name,
            onTextChange = { frame.newFolderName = it },
            onDismiss = { frame.newFolderName = null },
            onConfirm = {
                frame.newFolderName = null
                frame.onNewFolder?.invoke(name.text)
            }
        )
    }
    val hasChips = places.isNotEmpty() || frame.typeChips.isNotEmpty()
    val chipsBesideSearch = leading == null && ExplorerFilterBarPolicy.usesExpandableSearch(LocalAppTheme.current, hasLeading = false)
    val chips: @Composable () -> Unit = {
        FittingRow(spacing = 8.dp) {
            PlacesChip(places, onOpenPlace) { placesStamp++ }
            frame.typeChips.forEach { kind ->
                FilterChip(
                    selected = frame.typeFilter == kind,
                    onClick = { frame.typeFilter = if (frame.typeFilter == kind) null else kind },
                    label = { Text(kind.label()) }
                )
            }
        }
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        ExplorerFilterBar(
            query = frame.filterQuery,
            onQueryChange = { frame.filterQuery = it },
            sortMode = frame.sort.mode,
            onSortModeChange = frame.onSortSelect,
            sortReversed = frame.sort.reversed,
            showHidden = frame.showHidden,
            onShowHiddenChange = frame.onShowHiddenChange,
            onNewFolder = frame.onNewFolder?.let { { frame.newFolderName = TextFieldValue() } },
            gridSize = frame.gridSize,
            onGridSizeChange = frame.onGridSizeChange,
            leading = leading,
            chipsBesideSearch = if (chipsBesideSearch && hasChips) chips else null,
            searchHost = frame.searchHost
        )
        if (!chipsBesideSearch && hasChips) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp)) {
                chips()
            }
        }
        if (frame.canSearchSubfolders && frame.filterQuery.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = frame.searchSubfolders,
                    onClick = { frame.searchSubfolders = !frame.searchSubfolders },
                    label = { Text(stringRes("search_subfolders")) }
                )
                if (frame.searchSubfolders) {
                    val count = frame.visibleDirectories.size + frame.visibleFiles.size
                    Text(
                        text = stringRes("search_subfolders_count", count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PlacesChip(places: List<BrowsePlace>, onOpen: (String) -> Unit, onShown: () -> Unit) {
    if (places.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        AssistChip(
            onClick = {
                open = true
                onShown()
            },
            label = { Text(stringRes("places")) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp)) }
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            places.forEach { place ->
                DropdownMenuItem(
                    text = { Text(place.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(if (place.isDrive) Icons.Filled.Storage else Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    onClick = {
                        open = false
                        onOpen(place.path)
                    }
                )
            }
        }
    }
}

/** Places children in a row until one would not fit whole; that one and the rest are left out, so nothing is cut or reaches a neighbour. The first child is always placed. */
@Composable
private fun FittingRow(spacing: Dp, content: @Composable () -> Unit) {
    Layout(content = content) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity)
        val placeables = measurables.map { it.measure(loose) }
        var used = 0
        val shown = ArrayList<Placeable>()
        for (placeable in placeables) {
            val next = used + (if (shown.isEmpty()) 0 else gap) + placeable.width
            if (shown.isNotEmpty() && next > constraints.maxWidth) break
            shown += placeable
            used = next
        }
        val height = shown.maxOfOrNull { it.height } ?: 0
        layout(used.coerceAtMost(constraints.maxWidth), height) {
            var x = 0
            shown.forEach { placeable ->
                placeable.placeRelative(x, (height - placeable.height) / 2)
                x += placeable.width + gap
            }
        }
    }
}
