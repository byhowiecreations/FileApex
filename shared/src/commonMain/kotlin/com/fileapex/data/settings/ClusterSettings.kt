package com.fileapex.data.settings

import com.fileapex.util.TimestampDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Counters and orderings the cluster keeps in step across devices. */
class ClusterSettings(private val store: SettingsKvStore) {
    private val deviceOrderIdsFlow = MutableStateFlow(store.getString(BaseAppSettings.KEY_DEVICE_ORDER, ""))

    private val deviceOrderUpdatedAt = MutableStateFlow(store.getLong(BaseAppSettings.KEY_DEVICE_ORDER_UPDATED_AT, 0L))

    private val clusterMembershipVersionFlow = MutableStateFlow(store.getLong(BaseAppSettings.KEY_CLUSTER_MEMBERSHIP_VERSION, 0L))

    private val membershipProtocolSinceFlow = MutableStateFlow(store.getLong(BaseAppSettings.KEY_MEMBERSHIP_PROTOCOL_SINCE, 0L))

    val deviceOrderIds: StateFlow<String> = deviceOrderIdsFlow.asStateFlow()

    val deviceOrderUpdatedAtEpochMs: StateFlow<Long> = deviceOrderUpdatedAt.asStateFlow()

    val membershipVersion: StateFlow<Long> = clusterMembershipVersionFlow.asStateFlow()

    val membershipProtocolSinceEpochMs: StateFlow<Long> = membershipProtocolSinceFlow.asStateFlow()

    fun setDeviceOrderIds(encodedOrder: String) {
        store.putString(BaseAppSettings.KEY_DEVICE_ORDER, encodedOrder)
        deviceOrderIdsFlow.value = encodedOrder
    }

    fun setDeviceOrderUpdatedAtEpochMs(epochMs: Long) {
        TimestampDiagnostics.logMutation("AppSettings.deviceOrderUpdatedAtEpochMs", epochMs)
        store.putLong(BaseAppSettings.KEY_DEVICE_ORDER_UPDATED_AT, epochMs)
        deviceOrderUpdatedAt.value = epochMs
    }

    fun setMembershipVersion(version: Long) {
        TimestampDiagnostics.logMutation("AppSettings.membershipVersion", version)
        store.putLong(BaseAppSettings.KEY_CLUSTER_MEMBERSHIP_VERSION, version)
        clusterMembershipVersionFlow.value = version
    }

    var lanScanBackoffState: String
        get() = store.getString(BaseAppSettings.KEY_LAN_SCAN_BACKOFF, "")
        set(value) = store.putString(BaseAppSettings.KEY_LAN_SCAN_BACKOFF, value)

    fun setMembershipProtocolSinceEpochMs(epochMs: Long) {
        TimestampDiagnostics.logMutation("AppSettings.membershipProtocolSince", epochMs)
        store.putLong(BaseAppSettings.KEY_MEMBERSHIP_PROTOCOL_SINCE, epochMs)
        membershipProtocolSinceFlow.value = epochMs
    }

    fun recordKeyJson(): String = store.getString(BaseAppSettings.KEY_CLUSTER_RECORD_KEY, "")

    fun setRecordKeyJson(value: String) = store.putString(BaseAppSettings.KEY_CLUSTER_RECORD_KEY, value.trim())

    fun kickHandledVersion(): Long = store.getLong(BaseAppSettings.KEY_KICK_HANDLED_VERSION, 0L)

    fun setKickHandledVersion(value: Long) = store.putLong(BaseAppSettings.KEY_KICK_HANDLED_VERSION, value)

    fun forgetInMemory() {
        deviceOrderIdsFlow.value = ""
        deviceOrderUpdatedAt.value = 0L
        clusterMembershipVersionFlow.value = 0L
        membershipProtocolSinceFlow.value = 0L
    }
}
