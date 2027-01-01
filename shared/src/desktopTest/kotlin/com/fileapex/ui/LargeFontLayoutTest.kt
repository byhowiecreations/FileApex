package com.fileapex.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.fileapex.data.settings.AppTheme
import com.fileapex.data.settings.DesktopUiStyle
import com.fileapex.domain.model.RemoteFileItem
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.BackgroundPersistenceUiState
import com.fileapex.presentation.DeviceListRow
import com.fileapex.presentation.ExplorerUiState
import com.fileapex.presentation.SettingsUiState
import com.fileapex.ui.adaptive.SimpleDestination
import com.fileapex.ui.adaptive.simple.SetupBannerCard
import com.fileapex.ui.adaptive.simple.SimpleCompactBottom
import com.fileapex.ui.adaptive.simple.SimpleConnectedOverview
import com.fileapex.ui.adaptive.simple.SimpleWelcomeOverview
import com.fileapex.ui.devices.FileApexBottomBar
import com.fileapex.ui.theme.FileApexTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pages a phone shows at Android's largest font size (200%), and what they leave out when a feature is missing. */
@OptIn(ExperimentalComposeUiApi::class)
class LargeFontLayoutTest {
    private fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)

    private fun render(name: String, width: Int, height: Int, fontScale: Float, theme: AppTheme = AppTheme.SIMPLE, content: @Composable () -> Unit, check: (List<SemanticsNode>) -> Unit) {
        val scene = ImageComposeScene(width = width * 2, height = height * 2, density = Density(2f, fontScale)) {
            FileApexTheme(uiStyle = DesktopUiStyle.Standard, appTheme = theme) { content() }
        }
        try {
            repeat(4) { scene.render(it * 16_000_000L).close() }
            File("build/tmp/$name.png").also { it.parentFile.mkdirs() }.writeBytes(scene.render(80_000_000L).encodeToData()!!.bytes)
            check(scene.semanticsOwners.flatMap { all(it.unmergedRootSemanticsNode) })
        } finally {
            scene.close()
        }
    }

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    private fun SemanticsNode.textLayout(): TextLayoutResult =
        mutableListOf<TextLayoutResult>().also { config[SemanticsActions.GetTextLayoutResult].action!!.invoke(it) }.single()

    /** Compared by measured width: the overflow flags also report a pixel of rounding. */
    private fun TextLayoutResult.isShortened(): Boolean =
        multiParagraph.didExceedMaxLines || (lineCount == 1 && multiParagraph.intrinsics.maxIntrinsicWidth > size.width + 2f)

    private fun List<SemanticsNode>.withText(text: String) = first { text in it.texts() }

    @Test
    fun theSetupCardGivesItsTextTheWholeWidth() {
        for (scale in listOf(1.3f, 2f)) render("setup-card-$scale", 384, 800, scale, content = {
            SetupBannerCard(bodyKey = "post_pair_setup_body", onReviewSetup = {}, onDismiss = {})
        }) { nodes ->
            val title = nodes.withText(AppI18n.t("post_pair_setup_title"))
            val action = nodes.withText(AppI18n.t("post_pair_setup_action"))
            assertTrue("at $scale the button must sit under the text", action.boundsInRoot.top >= title.boundsInRoot.bottom)
            assertTrue("at $scale the title breaks inside a word", title.textLayout().lineCount <= 2)
        }
    }

    @Test
    fun bottomBarLabelsNeverBreakAWordOrLeaveTheBar() {
        val bars = listOf<Pair<AppTheme, @Composable () -> Unit>>(
            AppTheme.SIMPLE to { SimpleCompactBottom(SimpleDestination.Home) {} }
        ) + AppTheme.entries.filter { it != AppTheme.SIMPLE }.map { theme ->
            theme to @Composable { FileApexBottomBar(HomeTab.Devices, {}, {}, {}) }
        }
        for ((theme, bar) in bars) for (width in listOf(320, 360, 412)) for (scale in listOf(1f, 2f)) {
            render("bar-$theme-$width-$scale", width, 200, scale, theme, content = bar) { nodes ->
                for (node in nodes.filter { SemanticsActions.GetTextLayoutResult in it.config }) {
                    val at = "$theme ${width}dp x$scale '${node.texts()}'"
                    val layout = node.textLayout()
                    val text = layout.layoutInput.text.text
                    for (line in 0 until layout.lineCount - 1) {
                        val end = layout.getLineEnd(line)
                        assertTrue("$at breaks inside a word", text[end - 1] == ' ' || text[end] == ' ')
                    }
                    assertFalse("$at is cut off", layout.isShortened())
                    assertEquals("$at is clipped by the bar", node.size.height.toFloat(), node.boundsInRoot.height, 1f)
                }
            }
        }
    }

    @Test
    fun theSettingsListEndsAboveTheVersionLine() {
        for (scale in listOf(1f, 2f)) render("settings-$scale", 384, 700, scale, content = {
            SettingsRootPage(
                appVersionName = "9.9.9",
                showBackNavigation = false,
                onBack = {},
                state = SettingsUiState(),
                layoutMode = SettingsScreenLayoutMode.FullScreen,
                onOpenPage = {},
                scrollState = rememberScrollState(),
                onToggleSection = {},
                onShowAdvancedChange = {},
                onVersionNumberEasterEgg = {},
                backgroundPersistence = BackgroundPersistenceUiState(),
                exactAlarmWarningActive = false
            )
        }) { nodes ->
            val version = nodes.first { node -> node.texts().any { it.startsWith("FileApex v9.9.9") } }
            val list = nodes.first { SemanticsProperties.VerticalScrollAxisRange in it.config }
            assertTrue("at $scale the version line lies on the list", list.boundsInRoot.bottom <= version.boundsInRoot.top)
            assertEquals("the version line is cut off", version.size.height.toFloat(), version.boundsInRoot.height, 1f)
        }
    }

    @Test
    fun theWelcomePageOffersALinkOnlyWhereOneCanBeMade() {
        for (share in listOf<(() -> Unit)?>({}, null)) render("welcome-share-${share != null}", 384, 900, 1f, content = {
            SimpleWelcomeOverview({}, {}, {}, onShareAsLink = share, onOpenBulletinBoard = {}, isDesktopOverride = false)
        }) { nodes ->
            assertEquals(share != null, nodes.any { AppI18n.t("share_link_title") in it.texts() })
        }
    }

    @Test
    fun aFolderThatCouldNotBeReadIsNotCalledEmpty() {
        val state = ExplorerUiState(listingError = "cannot open")
        for (wide in listOf(false, true)) render("unreadable-$wide", 800, 600, 1f, content = {
            Box(Modifier.width(800.dp)) {
                val none = emptyList<RemoteFileItem>()
                AdaptiveExplorerView(
                    isWideDisplay = wide, viewMode = state.viewMode, panePath = "", paneDirectories = none, contentDirectories = none,
                    contentFiles = none, selectedFolderPath = null, canNavigateUp = false, isSelectionMode = false, selectedFileIds = emptySet(),
                    listingError = state.listingError, onNavigateUp = {}, onPaneFolderClick = {}, onContentDirectoryClick = {}, onFileOpen = {}, onFileLongPress = {}
                )
            }
        }) { nodes ->
            val texts = nodes.flatMap { it.texts() }
            assertTrue("wide=$wide: $texts", "cannot open" in texts)
            for (empty in listOf("folder_empty", "no_folders", "select_folder_or_browse")) assertFalse("wide=$wide: $texts", AppI18n.t(empty) in texts)
        }
    }

    @Test
    fun noTextOnTheHomePagesIsCutThroughItsHeight() {
        val peer = DeviceListRow(deviceId = "peer-1", deviceName = "Samsung Fold8", online = true, appVersion = "0.24.10", os = "Android")
        val pages = mapOf<String, @Composable () -> Unit>(
            "welcome" to { SimpleWelcomeOverview({}, {}, {}, onShareAsLink = {}, onOpenBulletinBoard = {}, isDesktopOverride = false) },
            "connected" to {
                SimpleConnectedOverview(
                    active = peer, snapshot = null, reachedVia = null, irohPath = null, isRefreshingStatus = false, dropHover = false,
                    clipboardSharingEnabled = true, clipboardPromptHint = null, onRefreshStatus = {}, onChooseFilesToSend = {}, onBrowseDevice = {},
                    onOpenSplitView = {}, onShareAsLink = {}, onClipboardAction = {}, onLocatePhone = {}, notificationContent = {}, onOpenDeviceDetails = {}
                )
            }
        )
        val cut = mutableListOf<String>()
        for ((name, page) in pages) render("home-$name", 384, 2000, 2f, content = page) { nodes ->
            for (node in nodes.filter { SemanticsActions.GetTextLayoutResult in it.config }) {
                val layout = node.textLayout()
                val needed = listOf(peer.deviceName, AppI18n.t("devices"), AppI18n.t("clipboard"))
                if (node.texts().any { it in needed } && layout.isShortened()) cut += "$name ${node.texts()} is shortened"
                if (layout.multiParagraph.height > layout.size.height + 2f || node.size.height > node.boundsInRoot.height + 2f) cut += "$name ${node.texts()}"
            }
        }
        assertEquals(emptyList<String>(), cut)
    }

    /** Every place that opens the link dialog has to ask first whether this build and the owner allow links. */
    @Test
    fun everyLinkEntryPointAsksWhetherLinksAreOffered() {
        val ui = File("src/commonMain/kotlin/com/fileapex/ui")
        val menuHost = "ItemDialogHost.kt"
        val ungated = ui.walkTopDown().filter { it.extension == "kt" && it.name != menuHost }
            .filter { file -> file.readText().let { "GuestDropDialog(" in it && "guestLinkOffered()" !in it } }.map { it.name }.toList()
        assertEquals(emptyList<String>(), ungated)
    }
}
