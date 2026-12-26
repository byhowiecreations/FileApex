package com.fileapex.ui.adaptive.simple

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.domain.diagnostics.BatteryDiagnostics
import com.fileapex.domain.diagnostics.NetworkDiagnostics
import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics
import com.fileapex.domain.diagnostics.StorageDiagnostics
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.domain.presence.RouteKind
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.RouteLight
import com.fileapex.ui.adaptive.SimpleDestination
import com.fileapex.ui.explorer.ExplorerHeaderCommandsPolicy
import com.fileapex.ui.explorer.ExplorerSplitPolicy
import com.fileapex.ui.explorer.ExplorerWindowExpansionPolicy
import com.fileapex.ui.theme.FileApexTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SimpleHomeUpdatePolicyTest {

    @Test
    fun `drawer uses push-reflow on wide or desktop and bottom sheets on slab phone`() {
        assertTrue(SimpleDrawerLayoutPolicy.useSidePanels(isWide = true, isDesktop = false))
        assertTrue(SimpleDrawerLayoutPolicy.useSidePanels(isWide = false, isDesktop = true))
        assertFalse(SimpleDrawerLayoutPolicy.useSidePanels(isWide = false, isDesktop = false))

        assertTrue(SimpleDrawerLayoutPolicy.shouldHideNavBar(leftDrawerOpen = true, rightPanelOpen = false, useSidePanels = true))
        assertTrue(SimpleDrawerLayoutPolicy.shouldHideNavBar(leftDrawerOpen = false, rightPanelOpen = true, useSidePanels = false))
        assertFalse(SimpleDrawerLayoutPolicy.shouldHideNavBar(leftDrawerOpen = false, rightPanelOpen = true, useSidePanels = true))
        assertFalse(SimpleDrawerLayoutPolicy.shouldHideNavBar(leftDrawerOpen = false, rightPanelOpen = false, useSidePanels = false))
    }

    @Test
    fun `opening opposite drawer auto-closes partner when center content would drop below 420dp`() {
        assertTrue(SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp = 960f))
        assertFalse(SimpleDrawerLayoutPolicy.shouldCloseOppositePanel(windowWidthDp = 1200f))
    }

    @Test
    fun `drawer device row actions match mobile, desktop, docker, and friend capabilities`() {
        val mobile = DeviceListRow(deviceId = "m1", deviceName = "Phone", online = true, appVersion = "0.21.11", os = "Android")
        val desktop = DeviceListRow(deviceId = "d1", deviceName = "Mac", online = true, appVersion = "0.21.11", os = "macOS")
        val docker = DeviceListRow(deviceId = "k1", deviceName = "Unraid", online = true, appVersion = "docker", displayVersion = "0.21.11", os = "Linux")
        val friend = DeviceListRow(deviceId = "friend:abc", deviceName = "Alex", online = true, appVersion = "0.21.11", friendGroup = "Friends")

        assertEquals(SimpleDrawerDeviceActions(info = true, clipboard = true, ring = true), SimpleDrawerDeviceActionsPolicy.actionsFor(mobile))
        assertEquals(SimpleDrawerDeviceActions(info = true, clipboard = true, ring = false), SimpleDrawerDeviceActionsPolicy.actionsFor(desktop))
        assertEquals(SimpleDrawerDeviceActions(info = true, clipboard = false, ring = false), SimpleDrawerDeviceActionsPolicy.actionsFor(docker))
        assertEquals(SimpleDrawerDeviceActions(info = false, clipboard = false, ring = false), SimpleDrawerDeviceActionsPolicy.actionsFor(friend))
    }

    @Test
    fun `device details actions and type label respect peer platform and docker marker`() {
        val mobile = DeviceListRow(deviceId = "m1", deviceName = "Phone", online = true, appVersion = "0.21.11", os = "Android")
        val desktop = DeviceListRow(deviceId = "d1", deviceName = "Mac", online = true, appVersion = "0.21.11", os = "Windows")
        val docker = DeviceListRow(deviceId = "k1", deviceName = "OMV", online = true, appVersion = "docker", displayVersion = "0.21.11", os = "Linux")

        assertEquals("device_type_phone", SimpleDeviceDetailsPolicy.typeLabelKey(mobile))
        assertEquals("device_type_desktop", SimpleDeviceDetailsPolicy.typeLabelKey(desktop))
        assertEquals("device_type_docker", SimpleDeviceDetailsPolicy.typeLabelKey(docker))

        assertTrue(SimpleDeviceDetailsPolicy.canSendClip(mobile))
        assertTrue(SimpleDeviceDetailsPolicy.canRing(mobile))
        assertTrue(SimpleDeviceDetailsPolicy.canSendClip(desktop))
        assertFalse(SimpleDeviceDetailsPolicy.canRing(desktop))
        assertFalse(SimpleDeviceDetailsPolicy.canSendClip(docker))
        assertFalse(SimpleDeviceDetailsPolicy.canRing(docker))
    }

    @Test
    fun `file inspector hides sha256 and share link for remote files and keeps Send to device consistent`() {
        val apk = RemoteFileItem(name = "app.apk", absolutePath = "/tmp/app.apk", sizeBytes = 1024L, lastModified = 0L, isDirectory = false, mimeType = "application/vnd.android.package-archive")
        val dir = RemoteFileItem(name = "Docs", absolutePath = "/tmp/Docs", sizeBytes = 0L, lastModified = 0L, isDirectory = true, mimeType = "")

        assertTrue(SimpleFileInspectorPolicy.showSha256(isRemote = false, isDirectory = false))
        assertFalse(SimpleFileInspectorPolicy.showSha256(isRemote = true, isDirectory = false))
        assertFalse(SimpleFileInspectorPolicy.showSha256(isRemote = false, isDirectory = true))

        assertTrue(SimpleFileInspectorPolicy.showShareLink(isRemote = false, isDirectory = false, guestLinkAvailable = true))
        assertFalse(SimpleFileInspectorPolicy.showShareLink(isRemote = true, isDirectory = false, guestLinkAvailable = true))
        assertFalse(SimpleFileInspectorPolicy.showShareLink(isRemote = false, isDirectory = true, guestLinkAvailable = true))

        assertEquals("send_to_device_named", SimpleFileInspectorPolicy.primaryActionKey(apk))
        assertEquals("send_to_device_named", SimpleFileInspectorPolicy.primaryActionKey(dir))
    }

    @Test
    fun `header quit buttons are removed from shared header files`() {
        val base = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive")
        for (name in listOf("simple/SimpleTopBar.kt", "CompactPrimaryShell.kt", "FluxGlassHeader.kt", "AdaptiveWideHome.kt")) {
            val source = java.io.File(base, name).readText()
            assertFalse("$name must not render FileApexPowerButton in header", source.contains("FileApexPowerButton("))
        }
        assertNull(SimpleNavDockToggleHelper.closeDrawerAndKeepBar(drawerOpen = true))
    }

    @Test
    fun `new SimpleHome drawer, devices popover, and top bar render cleanly`() {
        val rows = listOf(
            DeviceListRow(deviceId = "m1", deviceName = "moto signature", online = true, appVersion = "0.21.11", os = "Android"),
            DeviceListRow(deviceId = "d1", deviceName = "Docker OMV", online = true, appVersion = "docker", displayVersion = "0.21.11", os = "Linux")
        )
        var drawerPaired = 0
        var drawerJoined = 0
        val drawerScene = ImageComposeScene(width = 236, height = 720, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                SimpleLeftDrawerContent(
                    destination = SimpleDestination.Home,
                    bulletinUnreadCount = 2,
                    rows = rows,
                    activeDeviceId = "m1",
                    onSelectDestination = {},
                    onOpenSplitView = {},
                    onOpenNotes = {},
                    onCheckBatteries = {},
                    onSelectDevice = {},
                    onInspectDevice = {},
                    onSendClipboardTo = {},
                    onRingDevice = {},
                    onAddDevice = { drawerPaired++ },
                    onJoinDevice = { drawerJoined++ }
                )
            }
        }
        try {
            drawerScene.render(0L).close()
            drawerScene.sendPointerEvent(PointerEventType.Press, Offset(60f, 690f), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = 100L)
            drawerScene.sendPointerEvent(PointerEventType.Release, Offset(60f, 690f), type = PointerType.Mouse, timeMillis = 110L)
            drawerScene.render(120_000_000L).close()
            drawerScene.sendPointerEvent(PointerEventType.Press, Offset(175f, 690f), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = 200L)
            drawerScene.sendPointerEvent(PointerEventType.Release, Offset(175f, 690f), type = PointerType.Mouse, timeMillis = 210L)
            drawerScene.render(220_000_000L).close()
            assertEquals("Left drawer bottom row must trigger Pair", 1, drawerPaired)
            assertEquals("Left drawer bottom row must trigger Join", 1, drawerJoined)
        } finally {
            drawerScene.close()
        }

        var popoverPaired = 0
        var popoverJoined = 0
        val popoverScene = ImageComposeScene(width = 600, height = 700, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                SimpleDevicesPopover(
                    rows = rows,
                    activeDeviceId = "m1",
                    onSelectDevice = {},
                    onAddDevice = { popoverPaired++ },
                    onJoinDevice = { popoverJoined++ },
                    onDismiss = {}
                )
            }
        }
        try {
            popoverScene.render(0L).close()
            var time = 100L
            for (y in 200..260 step 10) {
                popoverScene.sendPointerEvent(PointerEventType.Press, Offset(470f, y.toFloat()), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = time)
                popoverScene.sendPointerEvent(PointerEventType.Release, Offset(470f, y.toFloat()), type = PointerType.Mouse, timeMillis = time + 10)
                popoverScene.render((time + 20) * 1_000_000L).close()
                time += 30
                popoverScene.sendPointerEvent(PointerEventType.Press, Offset(400f, y.toFloat()), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = time)
                popoverScene.sendPointerEvent(PointerEventType.Release, Offset(400f, y.toFloat()), type = PointerType.Mouse, timeMillis = time + 10)
                popoverScene.render((time + 20) * 1_000_000L).close()
                time += 30
                if (popoverPaired > 0 && popoverJoined > 0) break
            }
            assertTrue("Devices popover must expose Pair button", popoverPaired > 0)
            assertTrue("Devices popover must expose Join button", popoverJoined > 0)
        } finally {
            popoverScene.close()
        }

        val topBarScene = ImageComposeScene(width = 80, height = 60, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                TopBarBulletinButton(
                    unreadCount = 2,
                    tint = SimpleModernPalette.ChromeContent,
                    onClick = {}
                )
            }
        }
        try {
            topBarScene.render(0L).close()
        } finally {
            topBarScene.close()
        }
    }

    @Test
    fun `SimpleTopBar uses icon-only Message Bulletin button and omits SplitViewHeaderButton`() {
        val topBarSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleTopBar.kt").readText()
        assertFalse("SimpleTopBar must not render SplitViewHeaderButton", topBarSrc.contains("SplitViewHeaderButton("))
        assertTrue("SimpleTopBar must use AutoMirrored Message icon for Bulletin Board", topBarSrc.contains("Icons.AutoMirrored.Outlined.Message"))
        assertFalse("SimpleTopBar must not use PushPin", topBarSrc.contains("PushPin"))
        assertFalse("TopBarBulletinButton must be icon-only with no showLabel pill", topBarSrc.contains("showLabel"))

        val drawerSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleLeftDrawer.kt").readText()
        assertTrue("SimpleLeftDrawer must use AutoMirrored Message icon for Bulletin Board", drawerSrc.contains("Icons.AutoMirrored.Outlined.Message"))

        val destSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleDestinationContent.kt").readText()
        assertTrue("SimpleHome LocalFiles must disable split hosting", destSrc.contains("hostSplit = false"))
    }

    @Test
    fun `LocalFiles keeps 2-pane folder tree while pickers stay single pane without expanding desktop window`() {
        assertTrue(
            ExplorerSplitPolicy.showFolderPane(
                layoutExpanded = true,
                isPrimaryPane = true,
                isPicker = false,
                splitOpen = false
            )
        )
        assertFalse(
            ExplorerSplitPolicy.showFolderPane(
                layoutExpanded = true,
                isPrimaryPane = false,
                isPicker = false,
                splitOpen = false
            )
        )
        assertFalse(
            ExplorerSplitPolicy.showFolderPane(
                layoutExpanded = true,
                isPrimaryPane = true,
                isPicker = true,
                splitOpen = false
            )
        )
        assertFalse(
            ExplorerSplitPolicy.showFolderPane(
                layoutExpanded = false,
                isPrimaryPane = true,
                isPicker = false,
                splitOpen = false
            )
        )
        assertFalse(
            ExplorerSplitPolicy.showFolderPane(
                layoutExpanded = true,
                isPrimaryPane = true,
                isPicker = false,
                splitOpen = true
            )
        )
        assertTrue(ExplorerWindowExpansionPolicy.shouldExpandDesktopWindow(isPicker = false))
        assertFalse(ExplorerWindowExpansionPolicy.shouldExpandDesktopWindow(isPicker = true))
    }

    @Test
    fun `Compact traffic chip drops Online and transport labels and opens Device Details at drawer-open width`() {
        val row = DeviceListRow(
            deviceId = "peer-1",
            deviceName = "MacBook Pro",
            online = true,
            appVersion = "0.21.12",
            os = "Android"
        )
        val diag = PeerDeviceDiagnostics(
            collectedAtEpochMs = 1L,
            battery = BatteryDiagnostics(levelPercent = 53),
            storage = StorageDiagnostics(
                totalBytes = 1000L * 1024 * 1024 * 1024,
                usedBytes = 266L * 1024 * 1024 * 1024
            ),
            network = NetworkDiagnostics(interfaceType = "Wi-Fi")
        )
        assertEquals(RouteLight.Green, resolveLiveRouteLight(row, RouteKind.Lan))
        assertEquals(RouteLight.Green, resolveLiveRouteLight(row, null))
        assertEquals(RouteLight.Yellow, resolveLiveRouteLight(row, RouteKind.Tailnet))
        assertEquals(RouteLight.Yellow, resolveLiveRouteLight(row, RouteKind.Iroh))
        assertEquals(RouteLight.Red, resolveLiveRouteLight(row.copy(online = false), RouteKind.Lan))

        val chipText = buildCompactTrafficChipText(row, diag)
        assertFalse("Chip must omit Online: $chipText", chipText.contains("Online"))
        assertFalse("Chip must omit LAN: $chipText", chipText.contains("LAN"))
        assertFalse("Chip must omit Wi-Fi: $chipText", chipText.contains("Wi-Fi"))
        assertTrue("Chip must include battery pct: $chipText", chipText.contains("53%"))
        assertTrue("Chip must include free space: $chipText", chipText.contains("788.1 GB"))
        assertEquals("53%", buildCompactTrafficChipText(row, diag.copy(storage = StorageDiagnostics())))
        assertEquals("", buildCompactTrafficChipText(row, null))
        assertEquals("Offline", buildCompactTrafficChipText(row.copy(online = false), null))

        assertTrue(SimpleOverviewCardPolicy.twoColumns(isDesktopHost = true, contentWidthDp = 340f))
        assertTrue(SimpleOverviewCardPolicy.twoColumns(isDesktopHost = true, contentWidthDp = 360f))
        assertFalse(SimpleOverviewCardPolicy.twoColumns(isDesktopHost = true, contentWidthDp = 300f))
        assertTrue(SimpleOverviewCardPolicy.twoColumns(isDesktopHost = false, contentWidthDp = 360f))
        assertTrue(SimpleOverviewCardPolicy.useCompactSendRow(isDesktopHost = true, shareBesideDrop = false))
        assertFalse(SimpleOverviewCardPolicy.useCompactSendRow(isDesktopHost = true, shareBesideDrop = true))
        assertTrue(SimpleOverviewCardPolicy.useCompactSendRow(isDesktopHost = false, shareBesideDrop = false))

        var detailsOpened = 0
        val scene = ImageComposeScene(width = 360, height = 680, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                SimpleConnectedOverview(
                    active = row,
                    snapshot = diag,
                    reachedVia = RouteKind.Lan,
                    irohPath = null,
                    isRefreshingStatus = false,
                    dropHover = false,
                    clipboardSharingEnabled = true,
                    clipboardPromptHint = null,
                    onRefreshStatus = {},
                    onChooseFilesToSend = {},
                    onBrowseDevice = {},
                    onOpenSplitView = {},
                    onShareAsLink = {},
                    onClipboardAction = {},
                    onLocatePhone = {},
                    onOpenDevices = {},
                    onAddDevice = {},
                    notificationContent = {},
                    onOpenDeviceDetails = { detailsOpened++ },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        try {
            scene.render(0L).close()
            var detailsFromLabel = 0
            var t = 100L
            for (x in 180..350 step 15) {
                val prev = detailsOpened
                scene.sendPointerEvent(PointerEventType.Press, Offset(x.toFloat(), 10f), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = t)
                scene.sendPointerEvent(PointerEventType.Release, Offset(x.toFloat(), 10f), type = PointerType.Mouse, timeMillis = t + 10)
                scene.render((t + 20) * 1_000_000L).close()
                t += 30
                if (detailsOpened > prev) {
                    detailsFromLabel++
                    break
                }
            }
            var detailsFromChip = 0
            for (x in 200..325 step 15) {
                val prev = detailsOpened
                scene.sendPointerEvent(PointerEventType.Press, Offset(x.toFloat(), 36f), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = t)
                scene.sendPointerEvent(PointerEventType.Release, Offset(x.toFloat(), 36f), type = PointerType.Mouse, timeMillis = t + 10)
                scene.render((t + 20) * 1_000_000L).close()
                t += 30
                if (detailsOpened > prev) {
                    detailsFromChip++
                    break
                }
            }
            assertTrue("Clicking Device details & stats > must open Device Details", detailsFromLabel > 0)
            assertTrue("Clicking single-row traffic-light status chip must open Device Details", detailsFromChip > 0)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `Devices card Pair pill invokes onAddDevice`() {
        var paired = 0
        var devices = 0
        val row = DeviceListRow(deviceId = "peer-1", deviceName = "moto signature", online = true, appVersion = "0.21.11", os = "Android")
        val scene = ImageComposeScene(width = 640, height = 700, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                SimpleConnectedOverview(
                    active = row,
                    snapshot = null,
                    reachedVia = null,
                    irohPath = null,
                    isRefreshingStatus = false,
                    dropHover = false,
                    clipboardSharingEnabled = false,
                    clipboardPromptHint = null,
                    onRefreshStatus = {},
                    onChooseFilesToSend = {},
                    onBrowseDevice = {},
                    onOpenSplitView = {},
                    onShareAsLink = {},
                    onClipboardAction = {},
                    onLocatePhone = {},
                    onOpenDevices = { devices++ },
                    onAddDevice = { paired++ },
                    notificationContent = {},
                    onOpenDeviceDetails = {},
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        try {
            scene.render(0L).close()
            var time = 100L
            for (y in 120..420 step 10) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(590f, y.toFloat()), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = time)
                scene.sendPointerEvent(PointerEventType.Release, Offset(590f, y.toFloat()), type = PointerType.Mouse, timeMillis = time + 10)
                scene.render((time + 20) * 1_000_000L).close()
                time += 30
                if (paired > 0) break
            }
            assertTrue("Expected tapping + Pair pill on Devices card to invoke onAddDevice (paired=$paired, devices=$devices)", paired > 0)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `SimpleHome drop highlight stays inset outside fadeBottomEdge and top bar Refresh and Bulletin match 28dp tiles`() {
        assertFalse(SimpleShellFadePolicy.fadeOuterContent(SimpleDestination.Home))
        assertTrue(SimpleShellFadePolicy.fadeOuterContent(SimpleDestination.LocalFiles))
        assertTrue(SimpleShellFadePolicy.fadeOuterContent(SimpleDestination.Browse))
        assertTrue(SimpleShellFadePolicy.fadeOuterContent(SimpleDestination.Info))
        assertTrue(SimpleShellFadePolicy.fadeOuterContent(SimpleDestination.Settings))

        val insets = SimpleOverviewDropHighlightPolicy.insetsDp()
        assertTrue(insets.bottom >= 10f && insets.start > 0f && insets.end > 0f && insets.top > 0f)

        val overviewSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleOverview.kt").readText()
        assertTrue("SimpleOverview must fade its inner scroll column instead of its outer drop border", overviewSrc.contains(".fadeBottomEdge()"))
        assertTrue("SimpleOverview must size its drop highlight from SimpleOverviewDropHighlightPolicy", overviewSrc.contains("SimpleOverviewDropHighlightPolicy.insetsDp()"))

        val topBarSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleTopBar.kt").readText()
        assertTrue("SimpleTopBar Refresh and Bulletin buttons must use JadedRaisedTile on tiled chrome", topBarSrc.contains("JadedRaisedTile(tileSize = 28.dp)"))
        assertTrue("SimpleTopBar must define TopBarRefreshButton matching other header tiles", topBarSrc.contains("private fun TopBarRefreshButton("))
        assertTrue("TopBarBulletinButton must adapt to isFileApexTiledChrome()", topBarSrc.contains("isFileApexTiledChrome()"))
    }

    @Test
    fun `the file views leave the Bulletin Board button out of the top bar`() {
        val with = SimpleDestination.entries.filter(SimpleTopBarPolicy::showBulletinButton)
        assertEquals(listOf(SimpleDestination.Home, SimpleDestination.Info, SimpleDestination.Settings), with)
    }

    @Test
    fun `Left hamburger hidden without deletion, CheckBox Select across themes, Device details above chip, and large device name`() {
        assertFalse(SimpleTopBarPolicy.showLeftMenuButton)
        val topBarSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleTopBar.kt").readText()
        assertTrue("Hamburger menu rendering must remain preserved behind flag", topBarSrc.contains("SimpleTopBarPolicy.showLeftMenuButton") && topBarSrc.contains("Icons.Outlined.Menu"))
        assertTrue("SimpleTopBar must use SelectHeaderButton instead of Select TextButton", topBarSrc.contains("SelectHeaderButton("))

        val wideTopBarSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/WideTopBarParts.kt").readText()
        assertTrue("WideTopBarParts must use SelectHeaderButton", wideTopBarSrc.contains("SelectHeaderButton("))

        val filterBarSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/explorer/ExplorerFilterBar.kt").readText()
        assertTrue("ExplorerFilterBar must use SelectHeaderButton", filterBarSrc.contains("SelectHeaderButton("))

        val headerButtonSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/HeaderIconButton.kt").readText()
        assertTrue("SelectHeaderButton must use Icons.Outlined.CheckBox", headerButtonSrc.contains("Icons.Outlined.CheckBox"))

        val overviewSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/adaptive/simple/SimpleConnectedOverview.kt").readText()
        assertTrue("OverviewDeviceHeaderRow must render device_details_stats above chip", overviewSrc.contains("stringRes(\"device_details_stats\")"))
        assertTrue("OverviewDeviceHeaderRow must enlarge device name to headlineSmall", overviewSrc.contains("MaterialTheme.typography.headlineSmall"))
    }

    @Test
    fun `Selection mode exposes Cancel and checkbox toggle off, and clears on leaving explorer`() {
        var entered = 0
        var exited = 0
        var pasted = 0
        var openedTools = 0
        var openedFavs = 0

        val normal = ExplorerHeaderCommandsPolicy.build(
            isSelectionMode = false,
            selectedCount = 0,
            canPaste = true,
            toolsAvailable = true,
            favoritesAvailable = true,
            onEnterSelection = { entered++ },
            onExitSelection = { exited++ },
            onPaste = { pasted++ },
            onOpenTools = { openedTools++ },
            onOpenFavorites = { openedFavs++ }
        )
        assertFalse(normal.isSelectionMode)
        assertNull(normal.onCancelSelection)
        normal.onSelect()
        normal.onPaste?.invoke()
        normal.onOpenTools?.invoke()
        normal.onOpenFavorites?.invoke()
        assertEquals(1, entered)
        assertEquals(0, exited)
        assertEquals(1, pasted)
        assertEquals(1, openedTools)
        assertEquals(1, openedFavs)

        val selecting = ExplorerHeaderCommandsPolicy.build(
            isSelectionMode = true,
            selectedCount = 2,
            canPaste = true,
            toolsAvailable = true,
            favoritesAvailable = true,
            onEnterSelection = { entered++ },
            onExitSelection = { exited++ },
            onPaste = { pasted++ },
            onOpenTools = { openedTools++ },
            onOpenFavorites = { openedFavs++ }
        )
        assertTrue(selecting.isSelectionMode)
        assertEquals(2, selecting.selectedCount)
        assertNull(selecting.onPaste)
        assertNull(selecting.onOpenTools)
        assertNull(selecting.onOpenFavorites)
        selecting.onCancelSelection?.invoke()
        assertEquals(1, exited)
        selecting.onSelect()
        assertEquals(2, exited)

        var headerCanceled = 0
        var headerToggled = 0
        val headerScene = ImageComposeScene(width = 240, height = 64, density = Density(1f)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = AppTheme.SIMPLE) {
                SimpleExplorerHeaderActions(
                    commands = ExplorerHeaderCommandsPolicy.build(
                        isSelectionMode = true,
                        selectedCount = 1,
                        canPaste = false,
                        toolsAvailable = false,
                        favoritesAvailable = false,
                        onEnterSelection = {},
                        onExitSelection = {
                            headerToggled++
                            headerCanceled++
                        },
                        onPaste = {},
                        onOpenTools = {},
                        onOpenFavorites = {}
                    ),
                    tint = SimpleModernPalette.ChromeContent
                )
            }
        }
        try {
            headerScene.render(0L).close()
            var t = 100L
            for (x in 8..160 step 12) {
                headerScene.sendPointerEvent(PointerEventType.Press, Offset(x.toFloat(), 32f), type = PointerType.Mouse, buttons = PointerButtons(isPrimaryPressed = true), timeMillis = t)
                headerScene.sendPointerEvent(PointerEventType.Release, Offset(x.toFloat(), 32f), type = PointerType.Mouse, timeMillis = t + 10)
                headerScene.render((t + 20) * 1_000_000L).close()
                t += 30
            }
            assertTrue("Clicking Cancel or active Select checkbox must exit selection mode", headerCanceled >= 2 && headerToggled >= 2)
        } finally {
            headerScene.close()
        }

        val effectsSrc = java.io.File("src/commonMain/kotlin/com/fileapex/ui/explorer/ExplorerEffects.kt").readText()
        assertTrue("ExplorerEffects must exit selection mode when leaving the explorer screen", effectsSrc.contains("DisposableEffect(viewModel)") && effectsSrc.contains("viewModel.exitSelectionMode()"))
    }
}
