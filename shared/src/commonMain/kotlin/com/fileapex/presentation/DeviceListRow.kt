package com.fileapex.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import com.fileapex.domain.peer.DockerNode
import com.fileapex.domain.presence.RouteKind
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.LocalAppLocale
import com.fileapex.util.TimeUtils

/**
 * Stable list-cell model for the devices LazyColumn.
 */
@Immutable
data class DeviceListRow(
    val deviceId: String,
    val deviceName: String,
    val online: Boolean,
    val appVersion: String?,
    /** What the card shows as the version when it differs from [appVersion] (a Docker node's real version); never used for logic. */
    val displayVersion: String? = null,
    val appVersionCode: Int = 0,
    val lastSeenEpochMs: Long = 0L,
    val os: String = "",
    val platform: String = "",
    val deviceMake: String = "",
    val deviceModel: String = "",
    val cardPosX: Float? = null,
    val cardPosY: Float? = null,
    val cardSortOrder: Int = 0,
    val cardMenuOrder: String = "",
    val tilePosX: Float? = null,
    val tilePosY: Float? = null,
    val tileSortOrder: Int = 0,
    val tileMenuOrder: String = "",
    /** Set only for a pinned friend shown as a row: the group name. A friend row has the id `friend:<key>`. */
    val friendGroup: String? = null,
    val friendAutoAccept: Boolean = false,
    /** The route the last contact used; only meaningful while [online]. */
    val reachedBy: RouteKind? = null,
    /** A wake message can start this device (an Android phone a cloud message reaches), so offline may say "Tap to wake". */
    val canWake: Boolean = false,
    /** Set by [markBehind]: this device runs an older app version than the newest in the cluster. */
    val isBehind: Boolean = false
) {
    val title: String get() = deviceName

    val isFriend: Boolean get() = friendGroup != null

    val isDocker: Boolean get() = DockerNode.isClientVersion(appVersion)

    /** The version a line of text shows: the real one, never the Docker marker; null when none is known. */
    val shownVersion: String?
        get() = (displayVersion ?: appVersion)?.trim()?.takeIf { it.isNotEmpty() && !DockerNode.isClientVersion(it) }

    /** Green on the LAN (or a route not yet known), yellow over Tailscale or Iroh, red when not reachable. */
    val routeLight: RouteLight
        get() = when {
            !online -> RouteLight.Red
            reachedBy == RouteKind.Tailnet || reachedBy == RouteKind.Iroh -> RouteLight.Yellow
            else -> RouteLight.Green
        }

    /** What a card prints beside the traffic light: the version only when behind, the offline state when offline, else nothing. */
    val cardCaption: String?
        get() = when {
            !online -> offlineLabel(canWake)
            isBehind -> (displayVersion ?: appVersion)?.trim()?.takeIf { it.isNotEmpty() }?.let { "v$it" }
            else -> null
        }

    val subtitle: String get() = friendGroup ?: peerStatusSubtitle(
        online = online,
        appVersion = displayVersion ?: appVersion,
        lastSeenEpochMs = lastSeenEpochMs,
        reachedBy = reachedBy,
        canWake = canWake
    )

    companion object {
        /** Marks each peer whose version is below the newest of its peers and this device ([ownVersionName]). */
        fun markBehind(rows: List<DeviceListRow>, ownVersionName: String): List<DeviceListRow> {
            val versions = rows.map { versionKey(it.displayVersion ?: it.appVersion) }
            val newest = (versions + versionKey(ownVersionName)).filterNotNull().maxWithOrNull(VERSION_ORDER) ?: return rows
            return rows.mapIndexed { i, row ->
                val own = versions[i]
                row.copy(isBehind = own != null && VERSION_ORDER.compare(own, newest) < 0)
            }
        }

        private val VERSION_ORDER = Comparator<List<Int>> { a, b ->
            for (i in 0 until maxOf(a.size, b.size)) {
                val c = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
                if (c != 0) return@Comparator c
            }
            0
        }

        /** "0.21.10" becomes [0, 21, 10]; anything with a non-numeric part is unknown. */
        private fun versionKey(version: String?): List<Int>? =
            version?.trim()?.takeIf { it.isNotEmpty() }?.split('.')?.map { it.toIntOrNull() ?: return null }

        fun areItemsTheSame(oldItem: DeviceListRow, newItem: DeviceListRow): Boolean =
            oldItem.deviceId == newItem.deviceId

        fun areContentsTheSame(oldItem: DeviceListRow, newItem: DeviceListRow): Boolean {
            // Presence sweeps refresh lastSeen constantly while online; subtitle ignores it when Ready.
            if (oldItem.online && newItem.online) {
                return oldItem.copy(lastSeenEpochMs = 0L) == newItem.copy(lastSeenEpochMs = 0L)
            }
            return oldItem == newItem
        }

        fun peerStatusSubtitle(
            online: Boolean,
            appVersion: String?,
            lastSeenEpochMs: Long = 0L,
            reachedBy: RouteKind? = null,
            canWake: Boolean = false
        ): String {
            val status = if (online) onlineLabel(reachedBy) else offlineLabel(canWake)
            val version = appVersion?.trim()?.takeIf { it.isNotEmpty() }
            val versionLabel = version?.let { versionText -> "v$versionText" }
            if (online) {
                return if (versionLabel != null) "$status · $versionLabel" else status
            }
            val lastSeen = TimeUtils.formatLastSeenLabel(lastSeenEpochMs)
            val prefix = buildList {
                add(status)
                if (versionLabel != null) add(versionLabel)
            }.joinToString(" · ")
            return if (lastSeen != null) {
                if (prefix.isNotEmpty()) "$prefix\n$lastSeen" else lastSeen
            } else {
                prefix
            }
        }

        /** What an offline device says: "Tap to wake" only where a wake can really be sent, otherwise "Offline". */
        fun offlineLabel(canWake: Boolean): String = AppI18n.t(if (canWake) "tap_to_wake" else "offline")

        /** The short online status: the route name, or "Ready" before any route is known. */
        fun onlineLabel(reachedBy: RouteKind?): String = when (reachedBy) {
            RouteKind.Lan -> AppI18n.t("reach_lan")
            RouteKind.Tailnet -> AppI18n.t("reach_tailscale")
            RouteKind.Iroh -> AppI18n.t("reach_iroh")
            null -> AppI18n.t("ready")
        }

        /**
         * The status in the Send To picker: nothing there can be tapped to wake, so an offline device says so, and a
         * route says how it is reached (the LAN address, Tailscale, or whether Iroh is direct, relayed or on the custom relay).
         */
        fun pickerStatus(online: Boolean, reachedBy: RouteKind?, irohPath: String?, lanHost: String): String {
            if (!online) return AppI18n.t("offline")
            return when (reachedBy) {
                RouteKind.Lan -> AppI18n.t("reach_lan_ip", lanHost)
                RouteKind.Tailnet -> AppI18n.t("reach_tailscale")
                RouteKind.Iroh -> when (irohPath) {
                    "direct" -> AppI18n.t("reach_iroh_direct_short")
                    "relay" -> AppI18n.t("reach_iroh_relay_short")
                    "custom_relay" -> AppI18n.t("reach_iroh_custom_relay")
                    else -> AppI18n.t("reach_iroh")
                }
                null -> AppI18n.t("ready")
            }
        }

        /** The long form for Device Details; [irohPath] is `direct` or `relay` while an Iroh connection is open. */
        fun reachedByDetail(reachedBy: RouteKind, irohPath: String?): String = when (reachedBy) {
            RouteKind.Lan -> AppI18n.t("reached_lan_direct")
            RouteKind.Tailnet -> AppI18n.t("reached_tailscale")
            RouteKind.Iroh -> when (irohPath) {
                "relay" -> AppI18n.t("reached_iroh_relay")
                "custom_relay" -> AppI18n.t("reached_iroh_custom_relay")
                else -> AppI18n.t("reached_iroh_direct")
            }
        }

        fun reachedByDisplay(deviceId: String, reachedBy: RouteKind?, irohPath: String?): String = when {
            reachedBy != null -> reachedByDetail(reachedBy, irohPath)
            com.fileapex.domain.demo.DemoModeState.isDemoDeviceId(deviceId) -> AppI18n.t("reached_simulated_demo")
            else -> AppI18n.t("reached_unknown")
        }

        @Composable
        fun localizedOnlineLabel(reachedBy: RouteKind?): String {
            LocalAppLocale.current
            return onlineLabel(reachedBy)
        }

        @Composable
        fun localizedSubtitle(row: DeviceListRow): String {
            LocalAppLocale.current
            return row.subtitle
        }
    }
}
