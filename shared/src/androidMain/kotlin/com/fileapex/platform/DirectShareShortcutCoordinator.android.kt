package com.fileapex.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.settings.ShareTargetOrder
import com.fileapex.di.FileApexServices
import com.fileapex.platform.DirectShareShortcutIds.CATEGORY_SHARE_TARGET
import com.fileapex.platform.DirectShareShortcutIds.EXTRA_TARGET_DEVICE_ID
import com.fileapex.platform.DirectShareShortcutIds.EXTRA_OPEN_BULLETIN
import com.fileapex.platform.DirectShareShortcutIds.EXTRA_SHORTCUT_ID
import com.fileapex.platform.DirectShareShortcutIds.BULLETIN_SHORTCUT_ID
import com.fileapex.platform.DirectShareShortcutIds.shortcutId
import com.fileapex.platform.DirectShareShortcutIds.shortcutIdForTarget
import com.fileapex.platform.DirectShareShortcutIds.bulletinOpenUri
import com.fileapex.platform.DirectShareShortcutIds.deviceOpenUri
import com.fileapex.platform.DirectShareShortcutIds.SHORTCUT_PREFIX
import com.fileapex.platform.DirectShareShortcutIds.FRIEND_PREFIX
import com.fileapex.util.cancellableCatching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Android Direct Share device shortcuts.
 *
 * Long-lived shortcuts need resource (or properly granted URI) icons.
 * Do not use [ShortcutInfoCompat.setExcludedFromSurfaces] with
 * [ShortcutInfoCompat.SURFACE_LAUNCHER] when publishing via
 * [ShortcutManagerCompat], Compat strips those shortcuts before the
 * platform call, so the share sheet never sees device targets.
 */
object DirectShareShortcutCoordinator {
    private const val MAX_FRIEND_SHORTCUTS = 3
    private const val RATE_LIMIT_RETRY_MS = 30_000L
    /** Order-only changes (a peer went on or offline) wait this long since the last publish. */
    private const val REORDER_MIN_INTERVAL_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val publishMutex = Mutex()
    private var observeJob: Job? = null
    private var rateLimitRetryJob: Job? = null
    @Volatile
    private var pendingPublishPeers: List<PairedDeviceEntity>? = null
    @Volatile
    private var lastPublishedSignature: String? = null
    @Volatile
    private var lastPublishedMembership: String? = null
    @Volatile
    private var lastPublishedAtMs = 0L
    private lateinit var appContext: Context

    fun start(context: Context) {
        if (observeJob?.isActive == true) return
        appContext = context.applicationContext
        observeJob = scope.launch {
            // Publish once DB roster is ready, then when the roster, a name or the usage order changes.
            // Online state is not part of the order: a shortcut cannot show it, and the target is
            // checked against the roster when it is picked.
            FileApexServices.deviceRepository.observeDevices()
                .map { devices -> rankPeersForShare(devices) }
                .distinctUntilChanged { old, new ->
                    old.map { it.deviceId to it.deviceName } == new.map { it.deviceId to it.deviceName }
                }
                .collect { peers -> publishShortcuts(peers) }
        }
        scope.launch {
            FileApexServices.settings.sharing.shareTargetOrder
                .drop(1)
                .collect {
                    lastPublishedMembership = null
                    lastPublishedSignature = null
                    refreshFromPeerDiscovery()
                }
        }
        scope.launch {
            com.fileapex.friends.FriendsHub.friends
                .map { list -> list.map { it.friendKey to it.label } }
                .distinctUntilChanged()
                .collect { refreshFromPeerDiscovery() }
        }
        // Immediate pass after Application.onCreate once services are up.
        scope.launch {
            delay(750L)
            if (!FileApexServices.isDatabaseReady()) return@launch
            publishShortcuts(rankPeersForShare(FileApexServices.deviceRepository.listDevices()))
        }
    }

    /** [targetId] is a device id or [ShareTargetOrder.BULLETIN_BOARD]. */
    fun recordTargetUsed(targetId: String) {
        if (!::appContext.isInitialized || targetId.isBlank()) return
        DirectShareUsageStore.recordShare(appContext, targetId)
        ShortcutManagerCompat.reportShortcutUsed(appContext, shortcutIdForTarget(targetId))
        scope.launch {
            val peers = rankPeersForShare(FileApexServices.deviceRepository.listDevices())
            publishShortcuts(peers)
            if (FileApexServices.settings.sharing.shareTargetOrder.value != null) return@launch
            val shortcut = if (targetId == ShareTargetOrder.BULLETIN_BOARD) {
                buildBulletinBoardShortcut(appContext, rank = 0)
            } else {
                buildShortcut(appContext, peers.firstOrNull { it.deviceId == targetId } ?: return@launch, rank = 0)
            }
            cancellableCatching {
                ShortcutManagerCompat.pushDynamicShortcut(appContext, shortcut)
            }.onFailure { error ->
                println("DirectShareShortcutCoordinator: pushDynamicShortcut failed - ${error.message}")
            }
        }
    }

    fun purgeTarget(deviceId: String) {
        if (!::appContext.isInitialized || deviceId.isBlank()) return
        ShortcutManagerCompat.removeDynamicShortcuts(
            appContext,
            listOf(shortcutId(deviceId))
        )
        lastPublishedSignature = null
        lastPublishedMembership = null
        DirectShareUsageStore.clearShareCount(appContext, deviceId)
    }

    private fun buildFriendShortcut(
        context: Context,
        friend: com.fileapex.friends.FriendShareTarget,
        rank: Int
    ): ShortcutInfoCompat {
        val icon = ShortcutIconRenderer.friend(context, friend.label, friend.group)
        val person = Person.Builder().setName(friend.label).setKey(FRIEND_PREFIX + friend.key).setIcon(icon).setBot(false).setImportant(true).build()
        return ShortcutInfoCompat.Builder(context, FRIEND_PREFIX + friend.key)
            .setShortLabel(ShortcutLabel.of(friend.label, com.fileapex.i18n.AppI18n.t("paired_device"), SHORT_LABEL_MAX))
            .setLongLabel(ShortcutLabel.of(friend.label, com.fileapex.i18n.AppI18n.t("paired_device"), LONG_LABEL_MAX))
            .setIcon(icon)
            .setActivity(ComponentName(context.packageName, MAIN_ACTIVITY_CLASS))
            .setIntent(Intent(Intent.ACTION_MAIN).setClassName(context, MAIN_ACTIVITY_CLASS))
            .setCategories(setOf(CATEGORY_SHARE_TARGET))
            .setPerson(person)
            .setLongLived(true)
            .setRank(rank)
            .build()
    }

    /** Re-publish after peer discovery or roster changes outside the observe flow. */
    fun refreshFromPeerDiscovery() {
        if (!::appContext.isInitialized || !FileApexServices.isDatabaseReady()) return
        scope.launch {
            publishShortcuts(rankPeersForShare(FileApexServices.deviceRepository.listDevices()))
        }
    }

    private fun rankPeersForShare(devices: List<PairedDeviceEntity>): List<PairedDeviceEntity> {
        return devices.sortedWith(
            compareByDescending<PairedDeviceEntity> {
                DirectShareUsageStore.shareCount(appContext, it.deviceId)
            }
                .thenByDescending { if (isMacLike(it.deviceName)) 1 else 0 }
                .thenBy { it.deviceName.lowercase() }
        )
    }

    private fun isMacLike(name: String): Boolean {
        val lower = name.lowercase()
        return "macbook" in lower || "mac " in lower || lower.startsWith("mac")
    }

    private suspend fun publishShortcuts(peers: List<PairedDeviceEntity>) {
        if (!::appContext.isInitialized) return
        publishMutex.withLock {
            publishShortcutsLocked(peers)
        }
    }

    private suspend fun publishShortcutsLocked(peers: List<PairedDeviceEntity>) {
        if (!FileApexServices.isDatabaseReady()) {
            println("DirectShareShortcutCoordinator: skip publish - database not ready")
            return
        }
        if (ShortcutManagerCompat.isRateLimitingActive(appContext)) {
            println("DirectShareShortcutCoordinator: rate limited - scheduling retry")
            pendingPublishPeers = peers
            scheduleRateLimitRetry()
            return
        }

        val maxCount = ShortcutManagerCompat.getMaxShortcutCountPerActivity(appContext)
            .coerceAtLeast(1)
        val friendsAvailable = com.fileapex.friends.FriendsHub.shareTargets(MAX_FRIEND_SHORTCUTS)
        val plan = planPublishShortcuts(
            peers = peers,
            friendCount = friendsAvailable.size,
            maxDynamicCount = maxCount,
            manifestShortcutCount = ShortcutManagerCompat.getShortcuts(appContext, ShortcutManagerCompat.FLAG_MATCH_MANIFEST).size,
            usageCountFor = { DirectShareUsageStore.shareCount(appContext, it) },
            chosenOrder = FileApexServices.settings.sharing.shareTargetOrder.value
        )
        val peersToPublish = plan.dynamicPeers
        val friendsToPublish = friendsAvailable.take(plan.friendSlots)
        val friendSignature = friendsToPublish.joinToString(separator = "|") { "${it.key}\u0000${it.label}\u0000${it.group}" }
        val pushSignature = plan.pushPeers.joinToString(separator = "|") { peer ->
            "${peer.deviceId}\u0000${peer.deviceName}\u0000${DirectShareUsageStore.shareCount(appContext, peer.deviceId)}"
        }
        val signature = "$pushSignature#$friendSignature#${plan.bulletinRank}"
        val currentDynamic = ShortcutManagerCompat.getDynamicShortcuts(appContext)
        val hasDynamicPeers = peersToPublish.isEmpty() || currentDynamic.any { it.id.startsWith(SHORTCUT_PREFIX) }
        val bulletinAsPlanned = (plan.bulletinRank != null) == currentDynamic.any { it.id == BULLETIN_SHORTCUT_ID }
        if (signature == lastPublishedSignature && hasDynamicPeers && bulletinAsPlanned) {
            return
        }
        val membership = plan.pushPeers
            .map { "${it.deviceId}\u0000${it.deviceName}" }
            .sorted()
            .joinToString(separator = "|") + "#" + friendSignature + "#" + (plan.bulletinRank != null)
        val sinceLastPublishMs = System.currentTimeMillis() - lastPublishedAtMs
        if (membership == lastPublishedMembership && sinceLastPublishMs < REORDER_MIN_INTERVAL_MS && hasDynamicPeers && bulletinAsPlanned) {
            pendingPublishPeers = peers
            scheduleRateLimitRetry(REORDER_MIN_INTERVAL_MS - sinceLastPublishMs)
            return
        }
        val shortcuts = buildShortcutsForPublish(
            context = appContext,
            peersToPublish = peersToPublish,
            friendsToPublish = friendsToPublish,
            bulletinRank = plan.bulletinRank
        )
        val expectedPeerCount = peersToPublish.size
        val activePeerShortcutIds = plan.pushPeers.map { shortcutId(it.deviceId) }.toSet()
        val activeFriendShortcutIds = friendsToPublish.map { "$FRIEND_PREFIX${it.key}" }.toSet()

        val staleIds = currentDynamic
            .map { it.id }
            .filter {
                (it.startsWith(SHORTCUT_PREFIX) && it !in activePeerShortcutIds) ||
                    (it.startsWith(FRIEND_PREFIX) && it !in activeFriendShortcutIds) ||
                    (it == BULLETIN_SHORTCUT_ID && plan.bulletinRank == null)
            }
        if (staleIds.isNotEmpty()) {
            ShortcutManagerCompat.removeDynamicShortcuts(appContext, staleIds)
        }

        val ok = cancellableCatching {
            ShortcutManagerCompat.setDynamicShortcuts(appContext, shortcuts)
        }.getOrElse { error ->
            println("DirectShareShortcutCoordinator: setDynamicShortcuts threw - ${error.message}")
            false
        }
        val publishedIds = ShortcutManagerCompat.getDynamicShortcuts(appContext).map { it.id }
        val hasBulletin = BULLETIN_SHORTCUT_ID in publishedIds
        val deviceCount = publishedIds.count { it.startsWith(SHORTCUT_PREFIX) }
        if (!isPublishComplete(ok, publishedIds, expectedPeerCount, expectBulletin = plan.bulletinRank != null)) {
            println(
                "DirectShareShortcutCoordinator: publish failed " +
                    "(ok=$ok, bulletin=$hasBulletin, devices=$deviceCount/$expectedPeerCount) - retry later"
            )
            pendingPublishPeers = peers
            scheduleRateLimitRetry()
            return
        }

        pendingPublishPeers = null
        rateLimitRetryJob?.cancel()
        markPublished(signature, membership)

        println(
            "DirectShareShortcutCoordinator: published dynamic=$deviceCount " +
                "(bulletin=$hasBulletin, rank=${plan.bulletinRank}, max=$maxCount): " +
                peersToPublish.joinToString { it.deviceName }
        )
    }

    internal data class DirectSharePublishPlan(
        val dynamicPeers: List<PairedDeviceEntity>,
        val pushPeers: List<PairedDeviceEntity>,
        val friendSlots: Int,
        /** The Bulletin Board's place among [dynamicPeers]; null when the owner hid it. */
        val bulletinRank: Int?
    )

    internal fun planPublishShortcuts(
        peers: List<PairedDeviceEntity>,
        friendCount: Int,
        maxDynamicCount: Int,
        manifestShortcutCount: Int = 0,
        usageCountFor: (String) -> Int = { deviceId ->
            if (this::appContext.isInitialized) DirectShareUsageStore.shareCount(appContext, deviceId) else 0
        },
        chosenOrder: List<String>? = null
    ): DirectSharePublishPlan {
        val byUse = peers.sortedWith(
            compareByDescending<PairedDeviceEntity> { usageCountFor(it.deviceId) }
                .thenByDescending { isMacLike(it.deviceName) }
                .thenBy { it.deviceName.lowercase() }
                .thenBy { it.deviceId }
        )
        val bulletinUses = usageCountFor(ShareTargetOrder.BULLETIN_BOARD)
        val (aheadOfBulletin, behindBulletin) = byUse.partition { usageCountFor(it.deviceId) >= bulletinUses }
        val rankedIds = aheadOfBulletin.map { it.deviceId } + ShareTargetOrder.BULLETIN_BOARD + behindBulletin.map { it.deviceId }
        val ranked = ShareTargetOrder.arrange(chosenOrder, rankedIds) { it }
        val bulletinIndex = ranked.indexOf(ShareTargetOrder.BULLETIN_BOARD).takeIf { it >= 0 }
        val peersById = byUse.associateBy { it.deviceId }
        val rankedPeers = ranked.mapNotNull { peersById[it] }
        // The per-activity limit counts manifest shortcuts (Local Files) too; a shown Bulletin Board always keeps a slot.
        val bulletinSlots = if (bulletinIndex == null) 0 else 1
        val peerBudget = (maxDynamicCount - manifestShortcutCount - bulletinSlots).coerceAtLeast(0)
        val dynamicPeers = rankedPeers.take(peerBudget)
        val remainingForFriends = (peerBudget - dynamicPeers.size)
            .coerceAtLeast(0)
            .coerceAtMost(minOf(MAX_FRIEND_SHORTCUTS, friendCount))
        val pushPeers = rankedPeers.take(MAX_PUSH_SHORTCUTS)
        return DirectSharePublishPlan(
            dynamicPeers = dynamicPeers,
            pushPeers = pushPeers,
            friendSlots = remainingForFriends,
            bulletinRank = bulletinIndex?.coerceAtMost(dynamicPeers.size)
        )
    }

    internal fun buildPublishShortcutsForTest(
        context: Context,
        peers: List<PairedDeviceEntity>,
        friends: List<com.fileapex.friends.FriendShareTarget>,
        bulletinRank: Int? = peers.size
    ): List<ShortcutInfoCompat> = buildShortcutsForPublish(
        context = context.applicationContext,
        peersToPublish = peers,
        friendsToPublish = friends,
        bulletinRank = bulletinRank
    )

    internal fun buildShortcutForTest(
        context: Context,
        peer: PairedDeviceEntity,
        rank: Int
    ): ShortcutInfoCompat = buildShortcut(context.applicationContext, peer, rank)

    internal fun buildPeerPersonForTest(
        context: Context,
        peer: PairedDeviceEntity
    ): Person = buildPeerPerson(peer, ShortcutIconRenderer.device(context.applicationContext, peer))

    internal fun isPublishComplete(
        ok: Boolean,
        publishedIds: List<String>,
        expectedPeerCount: Int,
        expectBulletin: Boolean = true
    ): Boolean {
        if (!ok || (expectBulletin && BULLETIN_SHORTCUT_ID !in publishedIds)) return false
        return expectedPeerCount == 0 || publishedIds.any { it.startsWith(SHORTCUT_PREFIX) }
    }

    internal fun buildPeerShortcutsSafely(
        peers: List<PairedDeviceEntity>,
        builder: (PairedDeviceEntity, Int) -> ShortcutInfoCompat
    ): List<ShortcutInfoCompat> {
        val result = ArrayList<ShortcutInfoCompat>(peers.size)
        for (peer in peers) {
            cancellableCatching {
                builder(peer, result.size)
            }.onSuccess { shortcut ->
                result += shortcut
            }.onFailure { error ->
                println("DirectShareShortcutCoordinator: skipped peer shortcut - ${error.message}")
            }
        }
        return result
    }

    private fun buildShortcutsForPublish(
        context: Context,
        peersToPublish: List<PairedDeviceEntity>,
        friendsToPublish: List<com.fileapex.friends.FriendShareTarget>,
        bulletinRank: Int?
    ): List<ShortcutInfoCompat> {
        val peerShortcuts = buildPeerShortcutsSafely(peersToPublish) { peer, index ->
            buildShortcut(context, peer, rank = if (bulletinRank != null && index >= bulletinRank) index + 1 else index)
        }
        val ownShortcuts = if (bulletinRank == null) {
            peerShortcuts
        } else {
            val place = bulletinRank.coerceAtMost(peerShortcuts.size)
            peerShortcuts.take(place) + buildBulletinBoardShortcut(context, rank = place) + peerShortcuts.drop(place)
        }
        val friendShortcuts = friendsToPublish.mapIndexedNotNull { index, friend ->
            cancellableCatching {
                buildFriendShortcut(context, friend, rank = ownShortcuts.size + index)
            }.onFailure { error ->
                println("DirectShareShortcutCoordinator: skipped friend shortcut - ${error.message}")
            }.getOrNull()
        }
        return ownShortcuts + friendShortcuts
    }

    private fun buildBulletinBoardShortcut(context: Context, rank: Int): ShortcutInfoCompat {
        val launchIntent = launcherOpenIntent(context, bulletinOpenUri()) {
            putExtra(EXTRA_OPEN_BULLETIN, true)
        }
        val icon = ShortcutIconRenderer.bulletinBoard(context)
        val person = Person.Builder()
            .setName(com.fileapex.i18n.AppI18n.t("bulletin_board"))
            .setKey(BULLETIN_SHORTCUT_ID)
            .setIcon(icon)
            .setBot(false)
            .setImportant(true)
            .build()
        return ShortcutInfoCompat.Builder(context, BULLETIN_SHORTCUT_ID)
            .setShortLabel(com.fileapex.i18n.AppI18n.t("bulletin_board"))
            .setLongLabel(com.fileapex.i18n.AppI18n.t("bulletin_board"))
            .setIcon(icon)
            .setActivity(ComponentName(context.packageName, MAIN_ACTIVITY_CLASS))
            .setIntent(launchIntent)
            .setCategories(setOf(CATEGORY_SHARE_TARGET))
            .setPerson(person)
            .setLongLived(true)
            .setRank(rank)
            .build()
    }

    private fun markPublished(signature: String, membership: String) {
        lastPublishedSignature = signature
        lastPublishedMembership = membership
        lastPublishedAtMs = System.currentTimeMillis()
    }

    private fun scheduleRateLimitRetry(delayMs: Long = RATE_LIMIT_RETRY_MS) {
        if (rateLimitRetryJob?.isActive == true) return
        rateLimitRetryJob = scope.launch {
            delay(delayMs)
            if (!isActive) return@launch
            val pending = pendingPublishPeers ?: return@launch
            publishShortcuts(pending)
        }
    }

    private fun launcherOpenIntent(context: Context, uri: Uri, extras: Intent.() -> Unit): Intent {
        return Intent(Intent.ACTION_VIEW).apply {
            setClassName(context, MAIN_ACTIVITY_CLASS)
            data = uri
            extras()
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
    }

    private fun buildPeerPerson(peer: PairedDeviceEntity, icon: androidx.core.graphics.drawable.IconCompat): Person =
        Person.Builder()
            .setName(peer.deviceName)
            .setKey(peer.deviceId)
            .setIcon(icon)
            .setBot(false)
            .setImportant(true)
            .build()

    private fun buildShortcut(context: Context, peer: PairedDeviceEntity, rank: Int): ShortcutInfoCompat {
        // Launcher long-press uses this VIEW + fileapex://open/… intent.
        // Direct Share still starts ACTION_SEND with EXTRA_SHORTCUT_ID from
        // shortcuts.xml, it does not use setIntent().
        val launchIntent = launcherOpenIntent(context, deviceOpenUri(peer.deviceId)) {
            putExtra(EXTRA_TARGET_DEVICE_ID, peer.deviceId)
        }
        val icon = ShortcutIconRenderer.device(context, peer)
        val person = buildPeerPerson(peer, icon)
        // Do NOT call setExcludedFromSurfaces(SURFACE_LAUNCHER): ShortcutManagerCompat
        // silently drops those shortcuts from setDynamicShortcuts / addDynamicShortcuts,
        // so the platform stores nothing (share sheet then shows only "FileApex").
        return ShortcutInfoCompat.Builder(context, shortcutId(peer.deviceId))
            .setShortLabel(ShortcutLabel.of(peer.deviceName, com.fileapex.i18n.AppI18n.t("paired_device"), SHORT_LABEL_MAX))
            .setLongLabel(ShortcutLabel.of(peer.deviceName, com.fileapex.i18n.AppI18n.t("paired_device"), LONG_LABEL_MAX))
            .setIcon(icon)
            .setActivity(ComponentName(context.packageName, MAIN_ACTIVITY_CLASS))
            .setIntent(launchIntent)
            .setCategories(setOf(CATEGORY_SHARE_TARGET))
            .setPerson(person)
            .setLongLived(true)
            .setRank(rank)
            .build()
    }

    private const val MAX_PUSH_SHORTCUTS = 15
    private const val SHORT_LABEL_MAX = 25
    private const val LONG_LABEL_MAX = 50

    private const val MAIN_ACTIVITY_CLASS = "com.fileapex.MainActivity"
}

fun initAndroidDirectShareShortcuts(context: Context) {
    DirectShareShortcutCoordinator.start(context)
}
