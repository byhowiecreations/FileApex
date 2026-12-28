package com.fileapex.ui.explorer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Alignment.Companion.BottomCenter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.LocalAppTheme
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.peer.PeerPlatform
import com.fileapex.domain.browse.BrowsePlace
import com.fileapex.domain.browse.LocationMenuModel
import com.fileapex.domain.browse.LocationView
import com.fileapex.domain.browse.TrailMode
import com.fileapex.domain.browse.UsualFolder
import com.fileapex.i18n.stringRes
import com.fileapex.cloud.currentPlatformLabel
import com.fileapex.platform.ExternalFolders
import com.fileapex.platform.PlatformFeatures
import com.fileapex.platform.openPhotosOrExplain
import com.fileapex.platform.formatHostFileSize
import com.fileapex.platform.localPathInfo
import com.fileapex.platform.usesDesktopFileSelection
import com.fileapex.ui.rememberKept
import com.fileapex.ui.theme.CarouselPalette
import com.fileapex.ui.theme.fileApexAccent
import com.fileapex.data.settings.AppTheme
import com.fileapex.util.PathUtils
import com.fileapex.util.cancellableCatching
import com.fileapex.presentation.BrowseTarget
import com.fileapex.ui.theme.themedMenuShape

/** The places of the menu, read when it opens and again when the granted folders change while it is open. A device that stopped answering keeps the last ones. */
@Composable
internal fun rememberPlaces(open: Boolean, loadPlaces: suspend () -> List<BrowsePlace>): List<BrowsePlace> {
    val version by ExternalFolders.version.collectAsState()
    val places by produceState(emptyList<BrowsePlace>(), loadPlaces, open, version) {
        if (open) cancellableCatching("LocationMenu places") { loadPlaces() }.onSuccess { value = it }
    }
    return places
}

/** The one place to jump from: the current path opens drives, usual folders, favorites and the way back up or recent folders. */
@Composable
internal fun ExplorerLocationMenu(
    target: BrowseTarget,
    view: LocationView,
    path: String,
    loadPlaces: suspend () -> List<BrowsePlace>,
    browseRoot: String,
    onJump: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val settings = FileApexServices.settings.locationMenu
    val shape = themedMenuShape()
    var open by remember { mutableStateOf(false) }
    var managing by rememberKept("places-manage") { mutableStateOf(false) }
    var photosRefused by rememberKept("photos-refused") { mutableStateOf(false) }
    val peer = rememberPeer(target)
    val local = target is BrowseTarget.Local
    val deviceIsPhone = if (local) !usesDesktopFileSelection() else LocationMenuModel.isPhonePlatform(peer?.platform.orEmpty())
    val rootLabel = if (local) PlatformFeatures.sandboxRootLabel(currentPlatformLabel()) else peer?.let { PeerPlatform.sandboxRootLabel(it.os, it.platform) }
    val changes by settings.changes.collectAsState()
    val savedFavorites by FileApexServices.settings.explorerFavoritesStore.favorites.collectAsState()
    val favorites = remember(savedFavorites, open) { savedFavorites.filter { localPathInfo(it)?.isDirectory == true } }
    val places = rememberPlaces(open || (!local && LocationMenuModel.needsDriveNames(path, browseRoot, rootLabel)), loadPlaces)
    LaunchedEffect(target.deviceId, path) { FileApexServices.locationRecents.record(target.deviceId, path) }
    val externalFolders = ExternalFolders.access
    val photosRoot = if (local) externalFolders?.photosRoot else places.firstOrNull { it.isPhotoLibrary }?.path
    val menu = remember(places, favorites, path, browseRoot, changes, open, deviceIsPhone, view, rootLabel) {
        LocationMenuModel.build(
            places = places,
            favorites = if (local) favorites else emptyList(),
            recents = FileApexServices.locationRecents.list(target.deviceId),
            current = path,
            browseRoot = browseRoot,
            driveRoots = places.filter { it.isDrive }.map { it.path },
            config = settings.config(view, deviceIsPhone),
            albumsAtRoot = photosRoot,
            rootListed = rootLabel != null
        )
    }
    val foldersVersion by ExternalFolders.version.collectAsState()
    val grantedRoots = remember(path, externalFolders, foldersVersion, places, local, rootLabel) {
        val drives = if (local) externalFolders?.openFolders().orEmpty().map { BrowsePlace(it.label, it.path, isDrive = true) } else places.filter { it.isDrive }
        LocationMenuModel.namedRoots(drives, photosRoot, rootLabel)
    }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f), shape)
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = LocationMenuModel.displayPath(path, browseRoot, rootLabel, grantedRoots),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier.widthIn(min = 300.dp),
            shape = shape
        ) {
            fun jump(to: String) {
                open = false
                onJump(to)
            }
            val here = PathUtils.normalize(path)
            val currentDrive = menu.drives.filter { PathUtils.isWithinRoot(here, it.path) }.maxByOrNull { it.path.length }
            if (rootLabel != null || menu.drives.isNotEmpty() || menu.folders.isNotEmpty()) SectionTitle(stringRes("location_quick_locations"))
            if (rootLabel != null) PlaceRow(rootLabel, Icons.Filled.Folder, current = here == PathUtils.normalize(browseRoot)) { jump(browseRoot) }
            val (external, internal) = menu.drives.partition { it.isRemovable }
            fun driveRow(drive: com.fileapex.domain.browse.BrowsePlace) = @Composable {
                PlaceRow(
                    drive.label,
                    driveIcon(drive.kind, drive.isRemovable),
                    current = drive == currentDrive,
                    trailing = drive.freeBytes.takeIf { free -> free >= 0 }?.let { free -> stringRes("location_free_space", formatHostFileSize(free)) },
                    onRemove = (if (local) externalFolders else null)?.let { access -> { open = false; access.forget(drive.path) } }
                ) { jump(drive.path) }
            }
            internal.forEach { driveRow(it)() }
            if (internal.isNotEmpty() && external.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 12.dp))
            external.forEach { driveRow(it)() }
            if (menu.drives.isNotEmpty() && menu.folders.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 12.dp))
            menu.folders.forEach { PlaceRow(it.label, folderIcon(it.label), current = PathUtils.normalize(it.path) == here) { jump(it.path) } }
            if (menu.favorites.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 12.dp))
                SectionTitle(stringRes("location_favorites"))
                menu.favorites.forEach { PlaceRow(it.label, Icons.Filled.Folder, current = PathUtils.normalize(it.path) == here, star = true) { jump(it.path) } }
            }
            if (menu.trail.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 12.dp))
                SectionTitle(stringRes(if (settings.trailMode() == TrailMode.Breadcrumb) "location_parent_folders" else "location_recent_paths"))
                menu.trail.forEach { PlaceRow(LocationMenuModel.displayPath(it.path, browseRoot, rootLabel, grantedRoots), Icons.Filled.Folder) { jump(it.path) } }
            }
            if (externalFolders != null && local) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 12.dp))
                DropdownMenuItem(
                    text = { Text(stringRes("location_add_folder")) },
                    leadingIcon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null, tint = locationTint(), modifier = Modifier.size(22.dp)) },
                    onClick = {
                        open = false
                        externalFolders.pickFolder()
                    }
                )
                if (places.none { it.path == photosRoot }) {
                    DropdownMenuItem(
                        text = { Text(stringRes("location_open_photos")) },
                        leadingIcon = { Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = locationTint(), modifier = Modifier.size(22.dp)) },
                        onClick = {
                            open = false
                            externalFolders.openPhotosOrExplain(onOpen = onJump) { photosRefused = true }
                        }
                    )
                }
            }
            if (!local || PlatformFeatures.managesLocalPlaces(currentPlatformLabel())) {
            HorizontalDivider(Modifier.padding(vertical = 4.dp, horizontal = 12.dp))
            DropdownMenuItem(
                text = { Text(stringRes("manage_places")) },
                leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null, tint = locationTint(), modifier = Modifier.size(22.dp)) },
                trailingIcon = { Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    open = false
                    managing = true
                }
            )
            }
        }
    }
    if (managing) ManagePlacesDialog(view, deviceIsPhone) { managing = false }
    if (photosRefused) PhotosRefusedDialog { photosRefused = false }
}

@Composable
private fun rememberPeer(target: BrowseTarget): PairedDeviceEntity? {
    val peer by produceState<PairedDeviceEntity?>(null, target.deviceId) {
        value = if (target is BrowseTarget.Local) null else FileApexServices.deviceRepository.getDevice(target.deviceId)
    }
    return peer
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

private fun folderIcon(label: String): ImageVector = when (label.lowercase()) {
    "desktop" -> Icons.Filled.DesktopWindows
    "documents" -> Icons.Filled.Description
    "downloads", "download" -> Icons.Filled.Download
    "pictures" -> Icons.Filled.Image
    "music" -> Icons.Filled.MusicNote
    "videos", "movies" -> Icons.Filled.VideoLibrary
    "camera" -> Icons.Filled.PhotoCamera
    "screenshots" -> Icons.Filled.Screenshot
    "screen recordings" -> Icons.Filled.Videocam
    else -> Icons.Filled.Folder
}

/** Folders and drives wear the same accent as the file list, so every theme draws them the way it draws its own folders. */
@Composable
private fun locationTint(): Color =
    if (LocalAppTheme.current == AppTheme.CAROUSEL) CarouselPalette.accent else fileApexAccent()

@Composable
private fun PlaceRow(
    label: String,
    icon: ImageVector,
    current: Boolean = false,
    star: Boolean = false,
    trailing: String? = null,
    onRemove: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val tint = locationTint()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (current) tint.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(if (star) Icons.Filled.Star else icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringRes("location_remove_folder"), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun ManagePlacesDialog(view: LocationView, deviceIsPhone: Boolean, onClose: () -> Unit) {
    val scroll = rememberScrollState()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringRes("manage_places_title")) },
        text = {
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    ManagePlacesOptions()
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    ManagePlacesToggles(view, deviceIsPhone)
                    ManagePlacesFavorites()
                }
                if (scroll.canScrollForward) {
                    Box(
                        modifier = Modifier
                            .align(BottomCenter)
                            .fillMaxWidth()
                            .height(48.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, AlertDialogDefaults.containerColor))),
                        contentAlignment = BottomCenter
                    ) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringRes("location_more_below"), modifier = Modifier.size(28.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringRes("done")) } }
    )
}

/** The choices that are not tied to one view: the override and breadcrumb or recent. Shared by the menu's gear and the Settings page. */
@Composable
internal fun ManagePlacesOptions() {
    val settings = FileApexServices.settings.locationMenu
    val changes by settings.changes.collectAsState()
    val override by settings.overrideOn.collectAsState()
    val mode = remember(changes) { settings.trailMode() }
    SwitchRow(stringRes("location_use_for_all_views"), stringRes("location_use_for_all_views_desc"), override) { settings.setOverride(it) }
    Text(
        text = stringRes("location_trail_title"),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
    )
    TrailMode.entries.forEach { option ->
        Row(
            Modifier.fillMaxWidth().clickable { settings.setTrailMode(option) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = mode == option, onClick = { settings.setTrailMode(option) })
            Text(stringRes(if (option == TrailMode.Breadcrumb) "location_trail_breadcrumb" else "location_trail_recent"))
        }
    }
}

/** One view's show or hide switches. With the override on, every view reads the same set. */
@Composable
internal fun ManagePlacesToggles(view: LocationView, deviceIsPhone: Boolean) {
    val settings = FileApexServices.settings.locationMenu
    val changes by settings.changes.collectAsState()
    val config = remember(changes, view, deviceIsPhone) { settings.config(view, deviceIsPhone) }
    UsualFolder.entries.forEach { folder ->
        SwitchRow(stringRes(folder.labelKey()), null, folder !in config.hiddenFolders) { settings.setVisible(view, folder, it) }
    }
}

/** Which favorite folders the menu lists. Collapsed by default so a long list does not crowd the page. */
@Composable
internal fun ManagePlacesFavorites() {
    val settings = FileApexServices.settings.locationMenu
    val changes by settings.changes.collectAsState()
    val saved by FileApexServices.settings.explorerFavoritesStore.favorites.collectAsState()
    val folders = remember(saved) { saved.filter { localPathInfo(it)?.isDirectory == true } }
    val hidden = remember(changes) { settings.config(LocationView.LocalFiles, false).hiddenFavorites }
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringRes("location_favorites") + " (" + folders.count { it !in hidden } + "/" + folders.size + ")",
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
    }
    if (expanded) {
        if (folders.isEmpty()) {
            Text(stringRes("location_favorites_none"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        folders.forEach { path ->
            SwitchRow(path.trimEnd('/').substringAfterLast('/').ifEmpty { path }, path, path !in hidden) { settings.setFavoriteShown(path, it) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

internal fun UsualFolder.labelKey(): String = when (this) {
    UsualFolder.Desktop -> "folder_desktop"
    UsualFolder.Documents -> "folder_documents"
    UsualFolder.Downloads -> "folder_downloads"
    UsualFolder.Pictures -> "folder_pictures"
    UsualFolder.Screenshots -> "folder_screenshots"
    UsualFolder.Music -> "folder_music"
    UsualFolder.Videos -> "folder_videos"
    UsualFolder.Camera -> "folder_camera"
    UsualFolder.ScreenRecordings -> "folder_screen_recordings"
}
