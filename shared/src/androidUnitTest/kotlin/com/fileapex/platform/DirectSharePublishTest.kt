package com.fileapex.platform

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.settings.ShareTargetOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DirectSharePublishTest {

    @Test
    fun pairedDevicesRankAheadOfBulletinBoardAndStillIncludeBulletin() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val mac = PairedDeviceEntity(
            deviceId = "mac-1",
            deviceName = "MacBook Pro",
            lastKnownIp = "192.168.1.10",
            port = 17420,
            publicKeyHash = "hash-mac",
            rootPath = "/",
            platform = "desktop",
            os = "macos"
        )
        val fold = mac.copy(
            deviceId = "fold-1",
            deviceName = "Samsung Fold8",
            platform = "android",
            os = "android"
        )

        val entries = DirectShareShortcutCoordinator.buildPublishShortcutsForTest(
            context = context,
            peers = listOf(mac, fold),
            friends = emptyList()
        )
        assertEquals(3, entries.size)
        val macEntry = entries.first { it.id == DirectShareShortcutIds.shortcutId("mac-1") }
        val foldEntry = entries.first { it.id == DirectShareShortcutIds.shortcutId("fold-1") }
        val bulletinEntry = entries.first { it.id == DirectShareShortcutIds.BULLETIN_SHORTCUT_ID }

        assertTrue(macEntry.rank < bulletinEntry.rank)
        assertTrue(foldEntry.rank < bulletinEntry.rank)
        assertEquals(0, macEntry.rank)
        assertEquals(1, foldEntry.rank)
        assertEquals(2, bulletinEntry.rank)
    }

    @Test
    fun publishVerificationDetectsMissingDeviceShortcuts() {
        assertFalse(
            DirectShareShortcutCoordinator.isPublishComplete(
                ok = true,
                publishedIds = listOf(DirectShareShortcutIds.BULLETIN_SHORTCUT_ID),
                expectedPeerCount = 2
            )
        )
        assertTrue(
            DirectShareShortcutCoordinator.isPublishComplete(
                ok = true,
                publishedIds = listOf(
                    DirectShareShortcutIds.shortcutId("mac-1"),
                    DirectShareShortcutIds.BULLETIN_SHORTCUT_ID
                ),
                expectedPeerCount = 1
            )
        )
    }

    @Test
    fun buildPeerShortcutsSkipsSingleFailingBuilderAndKeepsOthers() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val mac = PairedDeviceEntity(
            deviceId = "mac-1",
            deviceName = "MacBook Pro",
            lastKnownIp = "192.168.1.10",
            port = 17420,
            publicKeyHash = "hash-mac",
            rootPath = "/",
            platform = "desktop",
            os = "macos"
        )
        val fold = mac.copy(deviceId = "fold-1", deviceName = "Samsung Fold8")

        val built = DirectShareShortcutCoordinator.buildPeerShortcutsSafely(
            peers = listOf(mac, fold),
            builder = { peer, rank ->
                if (peer.deviceId == "mac-1") error("boom")
                DirectShareShortcutCoordinator.buildShortcutForTest(context, peer, rank)
            }
        )
        assertEquals(1, built.size)
        assertEquals(DirectShareShortcutIds.shortcutId("fold-1"), built.single().id)
        assertEquals(0, built.single().rank)
    }

    @Test
    fun allPairedDevicesSortByLocalFrequencyAndPrioritizeOverFriends() {
        val base = PairedDeviceEntity(
            deviceId = "d-1",
            deviceName = "Device 1",
            lastKnownIp = "192.168.1.10",
            port = 17420,
            publicKeyHash = "h1",
            rootPath = "/",
            platform = "android",
            os = "android"
        )
        val peers = listOf(
            base.copy(deviceId = "d-low", deviceName = "Pixel 9"),
            base.copy(deviceId = "d-high", deviceName = "Mac Studio"),
            base.copy(deviceId = "d-mid", deviceName = "Samsung Fold8"),
            base.copy(deviceId = "d-zero", deviceName = "iPad Pro")
        )
        val usage = mapOf("d-high" to 9, "d-mid" to 3, "d-low" to 1, "d-zero" to 0)
        val plan = DirectShareShortcutCoordinator.planPublishShortcuts(
            peers = peers,
            friendCount = 3,
            maxDynamicCount = 4,
            usageCountFor = { usage[it] ?: 0 }
        )
        assertEquals(
            listOf("d-high", "d-mid", "d-low", "d-zero"),
            plan.pushPeers.map { it.deviceId }
        )
        assertTrue(plan.dynamicPeers.size >= 3)
        assertEquals("d-high", plan.dynamicPeers.first().deviceId)
    }

    @Test
    fun manifestShortcutsTakeSlotsFromTheDynamicBudget() {
        val base = PairedDeviceEntity(
            deviceId = "d",
            deviceName = "Peer",
            lastKnownIp = "192.168.1.10",
            port = 17420,
            publicKeyHash = "h1",
            rootPath = "/",
            platform = "android",
            os = "android"
        )
        val peers = (1..6).map { base.copy(deviceId = "d-$it", deviceName = "Peer $it") }
        val without = DirectShareShortcutCoordinator.planPublishShortcuts(peers = peers, friendCount = 0, maxDynamicCount = 5)
        val with = DirectShareShortcutCoordinator.planPublishShortcuts(
            peers = peers, friendCount = 0, maxDynamicCount = 5, manifestShortcutCount = 1
        )
        assertEquals(4, without.dynamicPeers.size)
        assertEquals(3, with.dynamicPeers.size)
    }

    @Test
    fun mainActivityShareIntentFiltersOmitCustomShareTargetCategory() {
        val manifest = java.io.File("../composeApp/src/androidMain/AndroidManifest.xml")
            .takeIf { it.isFile }
            ?: java.io.File("composeApp/src/androidMain/AndroidManifest.xml")
        val text = manifest.readText()
        assertFalse(
            "MainActivity intent-filter must not declare SHARE_TARGET category; shortcuts.xml owns it",
            text.contains("""<category android:name="com.fileapex.category.SHARE_TARGET" />""")
        )
    }

    @Test
    fun shortcutsXmlDeclaresExplicitMediaTypesAndDeviceShortcutPersonHasIcon() {
        val shortcutsFile = java.io.File("../composeApp/src/androidMain/res/xml/shortcuts.xml")
            .takeIf { it.isFile }
            ?: java.io.File("composeApp/src/androidMain/res/xml/shortcuts.xml")
        val xml = shortcutsFile.readText()
        listOf("text/plain", "image/*", "video/*", "audio/*", "application/*", "*/*").forEach { mime ->
            assertTrue("shortcuts.xml missing mimeType $mime", xml.contains("""android:mimeType="$mime""""))
        }

        val context = ApplicationProvider.getApplicationContext<Application>()
        val mac = PairedDeviceEntity(
            deviceId = "mac-1",
            deviceName = "MacBook Pro",
            lastKnownIp = "192.168.1.10",
            port = 17420,
            publicKeyHash = "hash-mac",
            rootPath = "/",
            platform = "desktop",
            os = "macos"
        )
        val shortcut = DirectShareShortcutCoordinator.buildShortcutForTest(context, mac, rank = 0)
        val person = DirectShareShortcutCoordinator.buildPeerPersonForTest(context, mac)
        assertEquals("MacBook Pro", person.name)
        assertEquals("mac-1", person.key)
        assertTrue(shortcut.icon != null)
        assertTrue(
            "Person attached to Direct Share shortcut should include an icon for modern sharesheet ranking",
            person.icon != null
        )
    }

    @Test
    fun normalShareRecordsLocalDirectShareUsageForSelectedRemotePeers() {
        val recorded = mutableListOf<String>()
        val remote = com.fileapex.domain.transfer.MultiCopyDeviceOption(
            deviceId = "mac-pro-1",
            deviceName = "MacBook Pro",
            host = "192.168.1.10",
            port = 17420,
            destinationRoot = "/",
            isLocal = false
        )
        val localOnly = com.fileapex.domain.transfer.MultiCopyDeviceOption(
            deviceId = "local",
            deviceName = "This Device",
            host = "127.0.0.1",
            port = 0,
            destinationRoot = "/",
            isLocal = true
        )
        com.fileapex.presentation.ShareSendUsageTracker.recordSuccessfulPeerSends(
            selected = listOf(localOnly, remote),
            failedDeviceIds = emptySet(),
            recorder = { recorded += it }
        )
        assertEquals(listOf("mac-pro-1"), recorded)

        recorded.clear()
        com.fileapex.presentation.ShareSendUsageTracker.recordSuccessfulPeerSends(
            selected = listOf(remote),
            failedDeviceIds = setOf("mac-pro-1"),
            recorder = { recorded += it }
        )
        assertTrue(recorded.isEmpty())
    }

    @Test
    fun aChosenOrderPublishesOnlyThoseDevicesInThatOrder() {
        fun device(id: String, name: String) = PairedDeviceEntity(
            deviceId = id, deviceName = name, lastKnownIp = "192.168.1.10", port = 17420,
            publicKeyHash = "hash-$id", rootPath = "/", platform = "desktop", os = "macos"
        )
        val peers = listOf(device("a", "Alpha"), device("b", "Bravo"), device("c", "Charlie"))
        val plan = DirectShareShortcutCoordinator.planPublishShortcuts(
            peers = peers,
            friendCount = 0,
            maxDynamicCount = 15,
            usageCountFor = { if (it == "a") 9 else 0 },
            chosenOrder = listOf("c", "a")
        )
        assertEquals(listOf("c", "a"), plan.dynamicPeers.map { it.deviceId })
        assertEquals(listOf("c", "a"), plan.pushPeers.map { it.deviceId })

        val automatic = DirectShareShortcutCoordinator.planPublishShortcuts(
            peers = peers,
            friendCount = 0,
            maxDynamicCount = 15,
            usageCountFor = { if (it == "a") 9 else 0 }
        )
        assertEquals(listOf("a", "b", "c"), automatic.dynamicPeers.map { it.deviceId })
    }

    private fun peer(id: String, name: String) = PairedDeviceEntity(
        deviceId = id, deviceName = name, lastKnownIp = "192.168.1.10", port = 17420,
        publicKeyHash = "hash-$id", rootPath = "/", platform = "desktop", os = "macos"
    )

    private fun plan(chosen: List<String>?, max: Int = 15, usage: Map<String, Int> = emptyMap()) =
        DirectShareShortcutCoordinator.planPublishShortcuts(
            peers = listOf(peer("a", "Alpha"), peer("b", "Bravo"), peer("c", "Charlie")),
            friendCount = 0,
            maxDynamicCount = max,
            usageCountFor = { usage[it] ?: 0 },
            chosenOrder = chosen
        )

    @Test
    fun theBoardIsPublishedAtItsChosenPlace() {
        assertEquals(0, plan(listOf(ShareTargetOrder.BULLETIN_BOARD, "c", "a")).bulletinRank)
        assertEquals(1, plan(listOf("c", ShareTargetOrder.BULLETIN_BOARD, "a")).bulletinRank)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entries = DirectShareShortcutCoordinator.buildPublishShortcutsForTest(
            context = context,
            peers = listOf(peer("c", "Charlie"), peer("a", "Alpha")),
            friends = emptyList(),
            bulletinRank = 1
        )
        assertEquals(
            listOf(DirectShareShortcutIds.shortcutId("c"), DirectShareShortcutIds.BULLETIN_SHORTCUT_ID, DirectShareShortcutIds.shortcutId("a")),
            entries.map { it.id }
        )
        assertEquals(listOf(0, 1, 2), entries.map { it.rank })
    }

    @Test
    fun aHiddenBoardIsNotPublishedGivesUpItsSlotAndCountsAsComplete() {
        val hidden = plan(listOf("a", "b", "c"), max = 3)
        assertEquals(null, hidden.bulletinRank)
        assertEquals(listOf("a", "b", "c"), hidden.dynamicPeers.map { it.deviceId })
        val shown = plan(listOf("a", "b", "c", ShareTargetOrder.BULLETIN_BOARD), max = 3)
        assertEquals(listOf("a", "b"), shown.dynamicPeers.map { it.deviceId })
        assertEquals(2, shown.bulletinRank)

        val context = ApplicationProvider.getApplicationContext<Application>()
        val entries = DirectShareShortcutCoordinator.buildPublishShortcutsForTest(context, listOf(peer("a", "Alpha")), emptyList(), bulletinRank = null)
        assertEquals(listOf(DirectShareShortcutIds.shortcutId("a")), entries.map { it.id })
        assertTrue(DirectShareShortcutCoordinator.isPublishComplete(ok = true, publishedIds = entries.map { it.id }, expectedPeerCount = 1, expectBulletin = false))
        assertTrue(DirectShareShortcutCoordinator.isPublishComplete(ok = true, publishedIds = emptyList(), expectedPeerCount = 0, expectBulletin = false))
    }

    @Test
    fun automaticRanksTheBoardByUseWithTheDevices() {
        assertEquals(3, plan(null).bulletinRank)
        assertEquals(0, plan(null, usage = mapOf(ShareTargetOrder.BULLETIN_BOARD to 5, "a" to 2)).bulletinRank)
        assertEquals(1, plan(null, usage = mapOf(ShareTargetOrder.BULLETIN_BOARD to 2, "a" to 5)).bulletinRank)
    }

    @Test
    fun targetsAreLabelledWithThePlainName() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val entries = DirectShareShortcutCoordinator.buildPublishShortcutsForTest(context, listOf(peer("a", "MacBook Pro")), emptyList())
        assertEquals("MacBook Pro", entries[0].longLabel.toString())
        assertEquals(entries[1].shortLabel.toString(), entries[1].longLabel.toString())
    }
}
