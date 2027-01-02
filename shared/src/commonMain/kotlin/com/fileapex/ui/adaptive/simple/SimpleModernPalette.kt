package com.fileapex.ui.adaptive.simple

import com.fileapex.platform.PlatformFeatures
import com.fileapex.data.settings.ExplorerViewMode
import androidx.compose.ui.graphics.Color
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.DesktopNavPosition
import com.fileapex.data.settings.DesktopNavPositionPolicy
import com.fileapex.ui.adaptive.SimpleDestination
import com.fileapex.ui.adaptive.SimpleRailEntry

/**
 * Modern dark slate-obsidian palette with mint-teal accents for the redesigned Simple theme.
 */
object SimpleModernPalette {
    val BackgroundDark = Color(0xFF070C0F)
    val GlowTeal = Color(0xFF176156)
    val GlowMid = Color(0xFF0C2225)

    val ChromeSurface = Color(0xA6132529)
    val ChromeBorder = Color(0x4784B8B2)
    val ChromeContent = Color(0xFFF3F8F8)

    val CardSurface = Color(0x88122024)
    val CardBorder = Color(0x3D6E9395)
    val DropZoneTop = Color(0xBD1B524C)
    val DropZoneBottom = Color(0x8E102327)
    val DropZoneHover = Color(0x4033DFC4)

    val AccentMint = Color(0xFF33DFC4)
    val AccentMintSoft = Color(0xFF6AEBD6)
    val AccentOnMint = Color(0xFF06211E)
    val PillTint = Color(0x362DD4BF)
    val StatusGreenPill = Color(0x2B22C55E)
    val StatusGreenText = Color(0xFF4ADE80)
    val TextPrimary = Color(0xFFF3F8F8)
    val TextSecondary = Color(0xFFA7BDBE)
    val CounterPill = Color(0xFF1A2A2F)
}

enum class SimpleOverviewScreenMode {
    Welcome,
    ConnectedNotifSetup,
    ConnectedNotifActive
}

object SimpleOverviewStateResolver {
    fun resolve(
        hasAnyPairedDevice: Boolean,
        hasConnectedDevice: Boolean,
        notificationReady: Boolean
    ): SimpleOverviewScreenMode = when {
        !hasAnyPairedDevice || !hasConnectedDevice -> SimpleOverviewScreenMode.Welcome
        notificationReady -> SimpleOverviewScreenMode.ConnectedNotifActive
        else -> SimpleOverviewScreenMode.ConnectedNotifSetup
    }
}

object SimpleNavPlacementPolicy {
    fun resolve(
        isDesktop: Boolean,
        windowIsWide: Boolean,
        desktopPosition: DesktopNavPosition
    ): DesktopNavPosition = DesktopNavPositionPolicy.resolve(
        theme = AppTheme.SIMPLE,
        isDesktop = isDesktop,
        windowIsWide = windowIsWide,
        desktopPosition = desktopPosition
    )
}

object SimpleSplitViewPolicy {
    fun isSplitSupported(destination: SimpleDestination): Boolean =
        destination == SimpleDestination.LocalFiles || destination == SimpleDestination.Browse

    fun overviewSplitDestination(): SimpleDestination = SimpleDestination.Browse
}

object SimpleRailCatalog {
    fun primaryEntries(): List<SimpleRailEntry> = listOf(
        SimpleRailEntry.Home,
        SimpleRailEntry.LocalFiles,
        SimpleRailEntry.Browse,
        SimpleRailEntry.Settings
    )

    /** The side rail: a computer also has Drop Files, apart from the pages at the bottom. */
    fun railEntries(isDesktop: Boolean): List<SimpleRailEntry> =
        if (isDesktop) primaryEntries() + SimpleRailEntry.DropFiles else primaryEntries()

    fun labelKey(entry: SimpleRailEntry): String = when (entry) {
        SimpleRailEntry.Home -> "home"
        SimpleRailEntry.LocalFiles -> "local_files"
        SimpleRailEntry.Browse -> "split_view_label"
        SimpleRailEntry.DropFiles -> "drop_files"
        SimpleRailEntry.Clipboard -> "clipboard"
        SimpleRailEntry.BulletinBoard -> "bulletin_board"
        SimpleRailEntry.Settings -> "settings"
    }
}

object SimpleHeaderLayoutPolicy {
    fun fitsSideBySide(
        availableWidthPx: Float,
        leftWidthPx: Float,
        rightWidthPx: Float,
        minGapPx: Float
    ): Boolean = leftWidthPx + minGapPx + rightWidthPx <= availableWidthPx
}

object SimplePopoverPlacementPolicy {
    fun maxContentHeightPx(windowHeightPx: Float, marginPx: Float = 8f): Float =
        (windowHeightPx - marginPx * 2f).coerceAtLeast(0f)

    fun computeVerticalOffsetPx(
        anchorTopPx: Float,
        windowHeightPx: Float,
        contentHeightPx: Float,
        marginPx: Float = 8f
    ): Float {
        val available = maxContentHeightPx(windowHeightPx, marginPx)
        val fittedHeight = contentHeightPx.coerceAtMost(available)
        val maxTop = (windowHeightPx - fittedHeight - marginPx).coerceAtLeast(marginPx)
        return anchorTopPx.coerceIn(marginPx, maxTop)
    }
}

object SimpleRailLabelPolicy {
    /** Rail labels wrap past this width so they keep a margin inside the rail capsule. */
    const val MAX_LABEL_WIDTH_DP = 68
}

object SimpleRailCapsulePaddingPolicy {
    const val topPaddingDp = 8
    const val bottomPaddingDp = 16
}

object SimpleTopBarHomeStyle {
    val activeContainerColor = SimpleModernPalette.PillTint
    val activeIconColor = SimpleModernPalette.AccentMintSoft
    val activeBorderColor = SimpleModernPalette.AccentMint.copy(alpha = 0.45f)
}

/**
 * Tracks a temporary Split View override when launched from Overview's Browse Device button
 * so the remembered ExplorerViewMode for SimpleRail (Browse / Local Files) stays intact.
 */
class SimpleHomeSplitState {
    private var savedNonSplitMode: ExplorerViewMode? = null

    fun launchFromHome(
        currentMode: ExplorerViewMode,
        setViewMode: (ExplorerViewMode) -> Unit
    ): SimpleDestination {
        if (currentMode != ExplorerViewMode.Split) {
            savedNonSplitMode = currentMode
            setViewMode(ExplorerViewMode.Split)
        }
        return SimpleSplitViewPolicy.overviewSplitDestination()
    }

    fun onViewModeChanged(newMode: ExplorerViewMode) {
        if (newMode != ExplorerViewMode.Split) {
            savedNonSplitMode = null
        }
    }

    fun onNavigateAway(
        currentMode: ExplorerViewMode,
        setViewMode: (ExplorerViewMode) -> Unit
    ) {
        val restore = savedNonSplitMode ?: return
        savedNonSplitMode = null
        if (currentMode == ExplorerViewMode.Split) {
            setViewMode(restore)
        }
    }
}

object SimpleOverviewAutoRefreshPolicy {
    fun shouldAutoFetchDetails(
        deviceId: String?,
        online: Boolean,
        cachedDetailsDeviceId: String?,
        hasCachedSnapshot: Boolean,
        alreadyLoading: Boolean
    ): Boolean = deviceId != null &&
        online &&
        !alreadyLoading &&
        (cachedDetailsDeviceId != deviceId || !hasCachedSnapshot)
}

object SimpleBottomBarLayoutPolicy {
    const val labelMaxLines = 2
    const val curvedBarHeightDp = 76
    const val edgeSpacerDp = 4
    const val showTopActionPills = false

    /** Room for both label lines when the text is larger. */
    fun barHeightDp(fontScale: Float): Float = curvedBarHeightDp + LABEL_LINE_HEIGHT * labelMaxLines * (fontScale - 1f).coerceAtLeast(0f)

    const val LABEL_LINE_HEIGHT = 12

    fun tabs(): List<SimpleRailEntry> = listOf(
        SimpleRailEntry.Home,
        SimpleRailEntry.LocalFiles,
        SimpleRailEntry.Browse,
        SimpleRailEntry.Settings
    )
}

object SimpleDropBoxPolicy {
    /** The box for dropped files, only where files can be dropped and someone can receive them. */
    fun offered(platformLabel: String, hasReceiver: Boolean): Boolean =
        hasReceiver && PlatformFeatures.dragGestures(platformLabel)
}

enum class OverviewCard { Browse, Share, Clipboard, Locate, Devices }

object SimpleOverviewCardPolicy {
    fun clipboardStatusInline(twoColumns: Boolean): Boolean = !twoColumns

    fun twoColumns(isDesktopHost: Boolean, contentWidthDp: Float): Boolean =
        contentWidthDp >= if (isDesktopHost) 320f else 340f

    /** Text above this scale needs more room than a card or the header was drawn for. */
    private const val ROOMY_FONT_SCALE = 1.3f

    /** The width the cards really have: larger text uses it up sooner. */
    fun layoutWidthDp(contentWidthDp: Float, fontScale: Float): Float = contentWidthDp / (fontScale / ROOMY_FONT_SCALE).coerceAtLeast(1f)

    /** The device name keeps a line of its own when the details beside it would push it out. */
    fun stackedHeader(contentWidthDp: Float, fontScale: Float): Boolean =
        fontScale > ROOMY_FONT_SCALE && layoutWidthDp(contentWidthDp, fontScale) < 340f

    fun isCompactDensity(contentWidthDp: Float): Boolean = contentWidthDp < 460f

    fun useCompactSendRow(isDesktopHost: Boolean): Boolean = !isDesktopHost

    fun useCompactSendRow(isDesktopHost: Boolean, shareBesideDrop: Boolean): Boolean =
        !isDesktopHost || !shareBesideDrop

    fun compactDropRowVerticalPaddingDp(): Int = 11

    /** A desktop window wide enough for two card columns puts Share as a link in the right half of the drop row. */
    fun shareBesideDrop(isDesktopHost: Boolean, contentWidthDp: Float): Boolean =
        isDesktopHost && contentWidthDp >= SHARE_BESIDE_DROP_MIN_WIDTH_DP

    private const val SHARE_BESIDE_DROP_MIN_WIDTH_DP = 420f

    /** Width weights of the split row: the drop area keeps two thirds, Share as a link a small card beside it. */
    fun dropRowWeights(): Pair<Float, Float> = 2f to 1f

    /** The cards under the drop area, row by row. Devices is always one of them: the rail has no Devices entry. */
    fun cardRows(
        isPhonePeer: Boolean,
        twoColumns: Boolean,
        shareBesideDrop: Boolean,
        shareOffered: Boolean = true
    ): List<List<OverviewCard>> = when {
        twoColumns && !shareOffered -> listOfNotNull(
            OverviewCard.Browse,
            OverviewCard.Clipboard,
            OverviewCard.Locate.takeIf { isPhonePeer },
            OverviewCard.Devices
        ).chunked(2)
        !twoColumns -> listOfNotNull(
            OverviewCard.Browse,
            OverviewCard.Share.takeIf { shareOffered },
            OverviewCard.Clipboard,
            OverviewCard.Devices,
            OverviewCard.Locate.takeIf { isPhonePeer }
        ).map { listOf(it) }
        shareBesideDrop -> listOf(
            listOf(OverviewCard.Browse, OverviewCard.Devices),
            if (isPhonePeer) listOf(OverviewCard.Clipboard, OverviewCard.Locate) else listOf(OverviewCard.Clipboard)
        )
        isPhonePeer -> listOf(
            listOf(OverviewCard.Browse, OverviewCard.Share),
            listOf(OverviewCard.Clipboard, OverviewCard.Locate),
            listOf(OverviewCard.Devices)
        )
        else -> listOf(
            listOf(OverviewCard.Browse, OverviewCard.Share),
            listOf(OverviewCard.Clipboard, OverviewCard.Devices)
        )
    }

    fun browseDeviceLabel(
        deviceName: String,
        formattedLabel: String,
        fallbackLabel: String
    ): String = if (deviceName.isNotBlank()) formattedLabel else fallbackLabel
}

enum class SimpleOverviewBodyState {
    Loading,
    Welcome,
    Connected
}

object SimpleOverviewContentPolicy {
    fun resolve(hasConnectedDevice: Boolean, isInitialLoadComplete: Boolean): SimpleOverviewBodyState = when {
        hasConnectedDevice -> SimpleOverviewBodyState.Connected
        isInitialLoadComplete -> SimpleOverviewBodyState.Welcome
        else -> SimpleOverviewBodyState.Loading
    }
}

object SimpleBackNavigationPolicy {
    fun shouldInterceptSystemBack(
        destination: SimpleDestination,
        hasBrowseTarget: Boolean,
        hasOpenPopover: Boolean
    ): Boolean = hasOpenPopover || when (destination) {
        SimpleDestination.Home,
        SimpleDestination.LocalFiles -> false
        SimpleDestination.Info,
        SimpleDestination.Settings -> true
        SimpleDestination.Browse -> !hasBrowseTarget
    }
}
