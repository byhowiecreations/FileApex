package com.fileapex.cloud

import com.fileapex.cloud.device.DeviceIdentity
import com.fileapex.domain.clipboard.ClipboardE2ee
import com.fileapex.cloud.diagnostics.DiagnosticsCloudRelay
import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.device.CloudSeedOutcome
import com.fileapex.data.device.DeviceDisplayNames
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.localDeviceHardwareProfile
import com.fileapex.util.NetworkUtils
import com.fileapex.util.TimeUtils
import com.fileapex.util.TimestampDiagnostics
import com.fileapex.util.cancellableCatching
import com.fileapex.update.currentAppVersionCode
import com.fileapex.update.currentAppVersionName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Opt-in Google Account linking + Firestore virtual device registry.
 * Cloud pairing seed feeds local [com.fileapex.data.device.DeviceRepository].
 *
 * [deviceName] is written to Firestore only from explicit user rename actions
 * ([publishUserRenamedDevice]). Presence fields publish on cold launch, link/restore, rename,
 * and every [LanPresenceTiming.FIRESTORE_PRESENCE_HEARTBEAT_MS] while the share server runs.
 *
 * Session teardown always drains Firestore listeners and session coroutines before Auth sign-out
 * or before a replacement session starts (avoids Firebase/SQLite "destroyed mutex" races).
 */
object GoogleLinkCoordinator {
    // Google sessions reach no Firestore path: enrol first; a refused device waits for a pairing (DeviceIdentity.onPaired).
    private val gate = Mutex()
    private val applyMutex = Mutex()

    /** Process-lifetime launcher for app-start restore only; never cancelled on unlink. */
    private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var sessionJob: Job = SupervisorJob()
    private var sessionScope: CoroutineScope = CoroutineScope(sessionJob + Dispatchers.Default)

    @Volatile
    private var sessionEpoch: Long = 0L

    @Volatile
    private var cloudOpsActive: Boolean = false

    @Volatile
    private var cachedCloudRecords: List<CloudDeviceRecord> = emptyList()

    fun cloudRecordFor(deviceId: String): CloudDeviceRecord? =
        cachedCloudRecords.find { it.deviceId == deviceId }

    /** Last presence successfully published (network fields only; ignores updatedAt). */
    @Volatile
    private var lastPublishedPresence: CloudDevicePresence? = null

    private var registryHandle: CloudRegistryHandle? = null

    /** Bounded re-attach of the device-registry listener after a terminal auth error. */
    @Volatile
    private var listenerRetryCount = 0
    private var listenerRetryJob: Job? = null

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    fun onAppLaunch() {
        bootstrapScope.launch {
            cancellableCatching { restoreSessionZeroTap() }
                .onFailure { error ->
                    _status.value = error.message ?: "Cloud link restore failed"
                    println("GoogleLinkCoordinator: restore failed - ${error.message}")
                }
        }
    }

    suspend fun publishSelfPresenceIfLinked() {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        if (!cloudOpsActive) return
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return
        cancellableCatching { patchSelfPresence(uid) }
            .onFailure { error ->
                println("GoogleLinkCoordinator: presence publish failed - ${error.message}")
            }
    }

    /**
     * Scheduled Firestore heartbeat, always refreshes `updatedAtEpochMs` even when LAN fields
     * are unchanged so peers can show Ready/Tap to wake from cloud last_seen.
     */
    suspend fun publishScheduledPresenceHeartbeat() {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        if (!cloudOpsActive) return
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return
        cancellableCatching {
            val next = buildSelfPresence()
            CloudAuthBackend.patchDevicePresence(uid, com.fileapex.cloud.seal.CloudRecordSeal.outgoing(next))
            lastPublishedPresence = next
        }.onFailure { error ->
            println("GoogleLinkCoordinator: scheduled heartbeat failed - ${error.message}")
        }
    }

    fun invalidatePublishedPresenceCache() {
        lastPublishedPresence = null
    }

    /** Force a Firestore roster read into Room (desktop poll gap / after reconnect). */
    fun refreshCloudRegistry() {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        bootstrapScope.launch {
            cancellableCatching { refreshCloudRegistryLocked() }
                .onFailure { error ->
                    println("GoogleLinkCoordinator: cloud registry refresh failed - ${error.message}")
                }
        }
    }

    private suspend fun refreshCloudRegistryLocked() {
        if (!cloudOpsActive) {
            restoreSessionAndListen()
            return
        }
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return
        val selfId = loadLocalIdentity().deviceId
        val epoch = sessionEpoch
        val records = CloudAuthBackend.fetchAllUserDevices(uid)
        applyRemoteDevices(records, selfId, epoch)
    }

    fun linkedPeerFcmTargets(selfDeviceId: String): List<FcmWakeTarget> =
        cachedCloudRecords.mapNotNull { it.toFcmTargetOrNull(selfDeviceId) }

    suspend fun publishClipboardPublicKey(publicKeyBase64: String) {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        if (!cloudOpsActive) return
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return
        val trimmed = publicKeyBase64.trim()
        if (trimmed.isEmpty()) return
        cancellableCatching {
            CloudAuthBackend.patchDeviceClipboardPublicKey(uid, loadLocalIdentity().deviceId, trimmed)
        }.onFailure { error ->
            println("GoogleLinkCoordinator: clipboard public key patch failed - ${error.message}")
        }
    }

    /**
     * Drive-relay FCM targets for [deviceIds]. Cache first, then a live Firestore read.
     * A token is enough, do not drop Honor/other Android rows whose platform string is not
     * exactly "Android". If the paired ID still has no token, wake every linked token;
     * retrieve stays scoped by ledger target.
     */
    suspend fun fcmTargetsForDevices(
        selfDeviceId: String,
        deviceIds: List<String>
    ): List<FcmWakeTarget> {
        val wanted = deviceIds.filter { it.isNotBlank() && it != selfDeviceId }.distinct()
        if (wanted.isEmpty()) {
            return linkedPeerFcmTargets(selfDeviceId).ifEmpty { fetchAllFcmTargets(selfDeviceId) }
        }
        val cached = linkedPeerFcmTargets(selfDeviceId).filter { it.deviceId in wanted }
        val missing = wanted.filter { id -> cached.none { it.deviceId == id } }
        if (missing.isEmpty()) return cached
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return cached.ifEmpty { linkedPeerFcmTargets(selfDeviceId) }
        val fetched = missing.mapNotNull { deviceId ->
            cancellableCatching("GoogleLinkCoordinator: CloudAuthBackend.fetchCloudDeviceRecord") { CloudAuthBackend.fetchCloudDeviceRecord(uid, deviceId) }.getOrNull()
                ?.toFcmTargetOrNull(selfDeviceId)
        }
        val found = (cached + fetched).distinctBy { it.deviceId }
        if (found.size == wanted.size) return found
        val all = fetchAllFcmTargets(selfDeviceId)
        val matched = all.filter { it.deviceId in wanted }
        return matched.ifEmpty { (found + all).distinctBy { it.deviceId } }
    }

    private suspend fun fetchAllFcmTargets(selfDeviceId: String): List<FcmWakeTarget> {
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return emptyList()
        val records = cancellableCatching("GoogleLinkCoordinator: CloudAuthBackend.fetchAllUserDevices") { CloudAuthBackend.fetchAllUserDevices(uid) }.getOrDefault(emptyList())
        if (records.isNotEmpty()) cachedCloudRecords = records
        return records.mapNotNull { it.toFcmTargetOrNull(selfDeviceId) }
    }

    private fun CloudDeviceRecord.toFcmTargetOrNull(selfDeviceId: String): FcmWakeTarget? {
        if (deviceId.isBlank() || deviceId == selfDeviceId) return null
        if (fcmToken.isBlank()) return null
        return FcmWakeTarget(deviceId, fcmToken, updatedAtEpochMs)
    }

    /**
     * Registers/refreshes this device's FCM token in Firestore when cloud-linked.
     * @return true when the token was written.
     */
    suspend fun patchSelfFcmToken(fcmToken: String): Boolean {
        val trimmed = fcmToken.trim()
        if (trimmed.isEmpty()) return false
        if (!FileApexServices.settings.googleAccount.linked.value) return false
        if (!cloudOpsActive) return false
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return false
        return cancellableCatching {
            CloudAuthBackend.patchDeviceFcmToken(uid, loadLocalIdentity().deviceId, trimmed)
            true
        }.getOrElse { error ->
            println("GoogleLinkCoordinator: FCM token patch failed - ${error.message}")
            false
        }
    }

    /**
     * Complete link after platform OAuth / Credential Manager yields a Google ID token.
     * Android also stores a restore key for zero-tap sign-in on a new device.
     */
    suspend fun linkWithGoogleIdToken(idToken: String, emailHint: String?, startOver: Boolean = false): GoogleAuthSession {
        gate.withLock {
            require(CloudAuthBackend.isConfigured()) {
                "Set fileapex.google.web.client.id in ~/.gradle/gradle.properties (Google Web OAuth client ID)"
            }
            require(idToken.isNotBlank()) { "Missing Google ID token" }
            _status.value = "Signing in…"
            shutdownCloudSessionLocked()
            val session = CloudAuthBackend.signInWithGoogleIdToken(idToken)
            val email = session.email.ifBlank { emailHint.orEmpty() }
            val settings = FileApexServices.settings
            settings.googleAccount.setEmail(email)
            settings.googleAccount.setUid(session.firebaseUid)
            settings.googleAccount.setLinked(true)
            if (startOver) DeviceIdentity.startOver()
            val outcome = DeviceIdentity.ensureEnrolled(force = true)
            if (outcome.allowsCloud) {
                registerSelf(session.firebaseUid)
                startCloudSessionLocked(session.firebaseUid)
                _status.value = "Linked as ${email.ifBlank { session.firebaseUid }}"
            } else _status.value = DeviceIdentity.closedReason(outcome)
            RestoreCredentials.markProbedThisInstall()
            RestoreCredentials.createForSignedInUser(session.firebaseUid, email)
            return session.copy(email = email)
        }
    }

    suspend fun unlinkAndSignOut() {
        gate.withLock {
            _status.value = "Signing out…"
            val uid = FileApexServices.settings.googleAccount.uid.value
            val deviceId = loadLocalIdentity().deviceId
            // Drain listeners/workers before any Auth/Firestore mutation or sign-out.
            shutdownCloudSessionLocked()
            if (uid.isNotBlank()) {
                cancellableCatching("GoogleLinkCoordinator: DiagnosticsCloudRelay.syncCloudOptIn") {
                    DiagnosticsCloudRelay.syncCloudOptIn(uid, deviceId, enabled = false)
                }
                cancellableCatching("deleting this device's cloud record") { CloudAuthBackend.deleteDevice(uid, deviceId) }
            }
            cancellableCatching("GoogleLinkCoordinator: CloudAuthBackend.signOut") { CloudAuthBackend.signOut() }
            cancellableCatching("clearing the restore credentials") { RestoreCredentials.clear() }
            FileApexServices.settings.googleAccount.setEmail("")
            FileApexServices.settings.googleAccount.setUid("")
            FileApexServices.settings.googleAccount.setLinked(false)
            FileApexServices.settings.clipboard.setViaCellularEnabled(false)
            FileApexServices.settings.googleAccount.setRestorePending(false)
            FileApexServices.settings.googleAccount.setBackupEmailHint("")
            com.fileapex.cloud.drive.DriveRelayCoordinator.clearGrantOnUnlink()
            _status.value = "Google Account unlinked"
        }
    }

    suspend fun dismissPendingRestore() {
        val settings = FileApexServices.settings
        settings.googleAccount.setRestorePending(false)
        settings.googleAccount.setBackupEmailHint("")
        cancellableCatching("clearing the restore credentials") { RestoreCredentials.clear() }
    }

    suspend fun publishRemovedPeer(deviceId: String) {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        if (!cloudOpsActive) return
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return
        val cloudId = resolveCloudDeviceId(deviceId)
        DeviceIdentity.announceRemoval(cloudId)
        cancellableCatching { CloudAuthBackend.deleteDevice(uid, cloudId) }
            .onFailure { error -> println("GoogleLinkCoordinator: cloud remove failed - ${error.message}") }
    }

    /**
     * Explicit user rename → Firestore `deviceName` field patch only.
     * [deviceId] may be [LocalIdentity.LOCAL_DEVICE_ID] or a peer cloud/local device id.
     */
    suspend fun publishUserRenamedDevice(deviceId: String, newName: String) {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        if (!cloudOpsActive) return
        val uid = FileApexServices.settings.googleAccount.uid.value
        if (uid.isBlank()) return
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { AppI18n.t("device_name_empty") }
        val cloudDeviceId = resolveCloudDeviceId(deviceId)
        val (plainName, sealedName) = com.fileapex.cloud.seal.CloudRecordSeal.forRename(cloudDeviceId, trimmed)
        CloudAuthBackend.patchDeviceName(
            uid = uid,
            deviceId = cloudDeviceId, deviceName = plainName,
            updatedAtEpochMs = TimestampDiagnostics.mutatingNow("GoogleLinkCoordinator.publishUserRenamedDevice.updatedAtEpochMs"),
            sealed = sealedName
        )
    }

    private suspend fun restoreSessionZeroTap() {
        val settings = FileApexServices.settings
        val linked = settings.googleAccount.linked.value
        if (!linked) {
            // Clean install or unlinked. Do not auto-link or probe.
            val existing = CloudAuthBackend.currentSession()
            if (existing != null) {
                cancellableCatching("GoogleLinkCoordinator: CloudAuthBackend.signOut") { CloudAuthBackend.signOut() }
            }
            RestoreCredentials.markProbedThisInstall()
            return
        }

        val existing = CloudAuthBackend.currentSession()
        if (existing != null) {
            val linkedEmail = settings.googleAccount.email.value.trim()
            val linkedUid = settings.googleAccount.uid.value.trim()
            val sessionMatches = (linkedUid.isEmpty() || existing.firebaseUid == linkedUid) &&
                (linkedEmail.isEmpty() || existing.email.equals(linkedEmail, ignoreCase = true))

            if (sessionMatches) {
                restoreSessionAndListen()
                val email = existing.email.ifBlank { linkedEmail }
                RestoreCredentials.markProbedThisInstall()
                RestoreCredentials.createForSignedInUser(existing.firebaseUid, email)
                return
            } else {
                println("GoogleLinkCoordinator: cached Firebase session does not match linked settings - signing out")
                cancellableCatching("GoogleLinkCoordinator: CloudAuthBackend.signOut") { CloudAuthBackend.signOut() }
            }
        }

        val restoredIdToken: Boolean
        if (GoogleLinkRestorePolicy.shouldProbeRestoreKey(
                linkedFlag = linked,
                alreadyProbedThisInstall = RestoreCredentials.alreadyProbedThisInstall()
            )
        ) {
            val restored = RestoreCredentials.restoreGoogleIdToken()
            RestoreCredentials.markProbedThisInstall()
            if (restored != null) {
                val linkedEmail = settings.googleAccount.email.value.trim()
                if (linkedEmail.isBlank() || restored.second.equals(linkedEmail, ignoreCase = true)) {
                    linkWithGoogleIdToken(restored.first, restored.second)
                    return
                } else {
                    println("GoogleLinkCoordinator: restored token email ${restored.second} does not match linked $linkedEmail")
                }
            }
            restoredIdToken = false
        } else {
            restoredIdToken = false
        }
        if (GoogleLinkRestorePolicy.shouldClearLinkedFlag(
                linkedFlag = linked,
                hasFirebaseSession = false,
                restoredIdToken = restoredIdToken
            )
        ) {
            println("GoogleLinkCoordinator: linked flag without session or restore key - signing out")
            settings.googleAccount.setLinked(false)
            settings.clipboard.setViaCellularEnabled(false)
        }
    }

    private suspend fun restoreSessionAndListen() {
        gate.withLock {
            val session = CloudAuthBackend.currentSession()
                ?: error("No Firebase session, sign in again")
            val settings = FileApexServices.settings
            if (settings.googleAccount.email.value.isBlank() && session.email.isNotBlank()) {
                settings.googleAccount.setEmail(session.email)
            }
            settings.googleAccount.setUid(session.firebaseUid)
            shutdownCloudSessionLocked()
            DeviceIdentity.ensureEnrolled().takeUnless { it.allowsCloud }?.let { return@withLock run { _status.value = DeviceIdentity.closedReason(it) } }
            // Presence only on restore, never overwrite remote deviceName with stale local memory.
            cancellableCatching("GoogleLinkCoordinator: patchSelfPresence") { patchSelfPresence(session.firebaseUid) }
            startCloudSessionLocked(session.firebaseUid)
            _status.value = "Cloud registry active"
        }
    }


    /**
     * Invalidate epoch, detach Firestore listener, and join all session work
     * before Auth teardown or a new session attaches.
     */
    private suspend fun shutdownCloudSessionLocked() {
        sessionEpoch += 1L
        cloudOpsActive = false
        lastPublishedPresence = null
        cachedCloudRecords = emptyList()

        val previousHandle = registryHandle
        registryHandle = null
        previousHandle?.stop()
        previousHandle?.awaitIdle()

        DiagnosticsCloudRelay.stopInbox()

        val previousJob = sessionJob
        sessionJob = SupervisorJob()
        sessionScope = CoroutineScope(sessionJob + Dispatchers.Default)
        previousJob.cancelAndJoin()

        // Brief settle so native Firebase/SQLite mutexes are not reused mid-destroy.
        delay(SESSION_SETTLE_MS)
    }

    private fun startCloudSessionLocked(uid: String) {
        cloudOpsActive = true
        FcmTokenRegistrar.start()
        val epoch = sessionEpoch
        val selfId = loadLocalIdentity().deviceId
        val scope = sessionScope

        scope.launch { if (isSessionLive(epoch)) publishClipboardPublicKey(ClipboardE2ee.publicKeyBase64()) }

        scope.launch {
            if (!isSessionLive(epoch)) return@launch
            cancellableCatching {
                reconcileAndSyncDevices(uid)
                FileApexServices.deviceRepositoryOrNull()?.reconcileDuplicateEndpoints()
                val records = CloudAuthBackend.fetchAllUserDevices(uid)
                applyRemoteDevices(records, selfId, epoch)
            }.onFailure { error ->
                println("GoogleLinkCoordinator: reconcile failed - ${error.message}")
            }
        }

        registryHandle = CloudAuthBackend.observeUserDevices(
            uid = uid,
            onDevices = { records ->
                if (!isSessionLive(epoch)) return@observeUserDevices
                listenerRetryCount = 0
                scope.launch {
                    if (!isSessionLive(epoch)) return@launch
                    applyRemoteDevices(records, selfId, epoch)
                }
            },
            onError = { error ->
                if (isSessionLive(epoch)) {
                    _status.value = error.message ?: "Cloud registry error"
                    println("GoogleLinkCoordinator: observe error - ${error.message}")
                    scheduleListenerRetryIfAuthError(error, epoch)
                }
            }
        )

        scope.launch {
            if (!isSessionLive(epoch)) return@launch
            refreshDiagnosticsCloudRelay(uid, selfId)
        }
    }

    /**
     * Firestore ends a snapshot listener on UNAUTHENTICATED / PERMISSION_DENIED (e.g. expired token
     * mid-stream) and never restarts it. Re-attach at most [LISTENER_RETRY_MAX] times with backoff;
     * the counter resets on the next successful snapshot.
     */
    private fun scheduleListenerRetryIfAuthError(error: Throwable, epoch: Long) {
        val text = error.message.orEmpty()
        if (!text.contains("UNAUTHENTICATED", ignoreCase = true) &&
            !text.contains("PERMISSION_DENIED", ignoreCase = true)
        ) return
        if (listenerRetryCount >= LISTENER_RETRY_MAX) return
        val attempt = ++listenerRetryCount
        listenerRetryJob?.cancel()
        listenerRetryJob = bootstrapScope.launch {
            delay(LISTENER_RETRY_BASE_MS * (1L shl (attempt - 1)))
            if (!isSessionLive(epoch)) return@launch
            cancellableCatching { restoreSessionAndListen() }
                .onFailure { println("GoogleLinkCoordinator: listener retry $attempt failed - ${it.message}") }
        }
    }

    /**
     * Fingerprint match first, then one-time deviceName fallback for legacy docs.
     * Keep the most recently active record, write it under local deviceId, delete dupes.
     * Inactive docs older than 14 days are removed (except self).
     */
    suspend fun reconcileAndSyncDevices(uid: String) {
        if (uid.isBlank()) return
        val selfId = loadLocalIdentity().deviceId
        val selfFingerprint = com.fileapex.platform.localHardwareFingerprint()
        val selfName = LocalDeviceNameStore.current().ifBlank { loadLocalIdentity().deviceName }
        val now = TimeUtils.now()
        val fourteenDaysMs = 14L * 24 * 3600 * 1000L
        val staleCutoffMs = now - fourteenDaysMs

        cancellableCatching {
            val allRecords = CloudAuthBackend.fetchAllUserDevices(uid)
            if (allRecords.isEmpty()) {
                registerSelf(uid)
                return
            }

            val locallyPairedIds = FileApexServices.deviceRepositoryOrNull()
                ?.listDevices()
                ?.map { it.deviceId }
                ?.toSet()
                .orEmpty()

            val activeRecords = mutableListOf<CloudDeviceRecord>()
            for (record in allRecords) {
                val isStale = record.updatedAtEpochMs > 0L && record.updatedAtEpochMs < staleCutoffMs
                val keepForLocalRoster = record.deviceId in locallyPairedIds
                if (isStale && record.deviceId != selfId && !keepForLocalRoster) {
                    println("GoogleLinkCoordinator: Pruning 14-day stale device doc ${record.deviceId}")
                    CloudAuthBackend.deleteDevice(uid, record.deviceId)
                } else {
                    activeRecords.add(record)
                }
            }

            val primaryMatches = activeRecords.filter { record ->
                val fp = record.hardwareFingerprint
                fp.isNotEmpty() &&
                    fp["manufacturer"] == selfFingerprint["manufacturer"] &&
                    fp["model"] == selfFingerprint["model"] &&
                    fp["device"] == selfFingerprint["device"] &&
                    fp["board"] == selfFingerprint["board"]
            }

            val fallbackMatches = if (primaryMatches.isEmpty()) {
                activeRecords.filter { record ->
                    record.deviceName.isNotBlank() &&
                        record.deviceName.equals(selfName.trim(), ignoreCase = true)
                }
            } else {
                emptyList()
            }

            val matchingRecords = if (primaryMatches.isNotEmpty()) primaryMatches else fallbackMatches

            if (matchingRecords.isNotEmpty()) {
                val sortedMatches = matchingRecords.sortedByDescending { it.updatedAtEpochMs }
                val bestMatch = sortedMatches.first()

                val duplicates = activeRecords.filter { record ->
                    record.deviceId != selfId &&
                        (matchingRecords.any { it.deviceId == record.deviceId } ||
                            (record.deviceName.isNotBlank() && record.deviceName.equals(selfName.trim(), ignoreCase = true)))
                }.filter { it.deviceId != bestMatch.deviceId }

                for (duplicate in duplicates) {
                    println("GoogleLinkCoordinator: Deleting duplicate document ${duplicate.deviceId}")
                    CloudAuthBackend.deleteDevice(uid, duplicate.deviceId)
                }

                if (bestMatch.deviceId != selfId) {
                    println("GoogleLinkCoordinator: Migrating old doc ${bestMatch.deviceId} -> $selfId")
                    CloudAuthBackend.deleteDevice(uid, bestMatch.deviceId)
                }

                val consolidatedRecord = buildSelfRecord().copy(
                    deviceName = bestMatch.deviceName.ifBlank { selfName }
                )
                CloudAuthBackend.registerDevice(uid, com.fileapex.cloud.seal.CloudRecordSeal.outgoing(consolidatedRecord))
                lastPublishedPresence = buildSelfPresence().copy(
                    updatedAtEpochMs = consolidatedRecord.updatedAtEpochMs
                )
            } else {
                // First-time registration
                registerSelf(uid)
            }
        }.onFailure { error ->
            println("GoogleLinkCoordinator: reconcileAndSyncDevices error - ${error.message}")
        }
    }

    /** Sync diagnostics relay opt-in + inbox when cloud session is active. */
    suspend fun refreshDiagnosticsCloudRelay(uid: String, selfDeviceId: String? = null) {
        if (!FileApexServices.settings.googleAccount.linked.value) return
        if (!cloudOpsActive) return
        if (uid.isBlank()) return
        val deviceId = selfDeviceId ?: loadLocalIdentity().deviceId
        val enabled = FileApexServices.settings.cellular.deviceDetailsAllowOverCellular.value
        cancellableCatching {
            DiagnosticsCloudRelay.syncCloudOptIn(uid, deviceId, enabled)
        }.onFailure { error ->
            println("GoogleLinkCoordinator: diagnostics cloud sync failed - ${error.message}")
        }
        if (enabled) {
            DiagnosticsCloudRelay.startInbox(uid, deviceId)
        } else {
            DiagnosticsCloudRelay.stopInbox()
        }
    }

    private fun isSessionLive(epoch: Long): Boolean =
        cloudOpsActive && epoch == sessionEpoch && FileApexServices.isDatabaseReady()

    private suspend fun registerSelf(uid: String) {
        val record = buildSelfRecord()
        CloudAuthBackend.registerDevice(uid, com.fileapex.cloud.seal.CloudRecordSeal.outgoing(record))
        lastPublishedPresence = buildSelfPresence().copy(
            updatedAtEpochMs = record.updatedAtEpochMs
        )
    }

    private suspend fun patchSelfPresence(uid: String) {
        if (!cloudOpsActive) return
        val next = buildSelfPresence()
        val previous = lastPublishedPresence
        if (previous != null && previous.sameNetworkFieldsAs(next)) {
            // No LAN/identity change, skip Firestore write so listeners (and UIs) stay quiet.
            return
        }
        CloudAuthBackend.patchDevicePresence(uid, com.fileapex.cloud.seal.CloudRecordSeal.outgoing(next))
        lastPublishedPresence = next
    }

    private fun buildSelfRecord(): CloudDeviceRecord {
        val presence = buildSelfPresence()
        val name = LocalDeviceNameStore.current().ifBlank { loadLocalIdentity().deviceName }
        return CloudDeviceRecord(
            deviceId = presence.deviceId,
            deviceName = name,
            lastKnownIp = presence.lastKnownIp,
            port = presence.port,
            publicKeyHash = presence.publicKeyHash,
            rootPath = presence.rootPath,
            platform = presence.platform,
            clientVersion = presence.clientVersion,
            clientVersionCode = presence.clientVersionCode,
            updatedAtEpochMs = presence.updatedAtEpochMs,
            hardwareFingerprint = presence.hardwareFingerprint,
            membershipVersion = presence.membershipVersion,
            membershipProtocol = presence.membershipProtocol
        )
    }

    private fun buildSelfPresence(): CloudDevicePresence {
        val identity = loadLocalIdentity()
        // Stable pick: sorted IPv4 list so heartbeats do not flip between interfaces.
        val host = NetworkUtils.preferredLanIpv4()
        return CloudDevicePresence(
            deviceId = identity.deviceId,
            lastKnownIp = host,
            port = identity.sharePort,
            publicKeyHash = com.fileapex.security.IdentityBinding.localHash(identity.deviceId),
            rootPath = identity.rootPath,
            platform = currentPlatformLabel(),
            clientVersion = currentAppVersionName(),
            clientVersionCode = currentAppVersionCode(),
            updatedAtEpochMs = TimestampDiagnostics.mutatingNow(
                "GoogleLinkCoordinator.buildSelfPresence.updatedAtEpochMs"
            ),
            hardwareFingerprint = com.fileapex.platform.localHardwareFingerprint(),
            membershipVersion = 0L,
            membershipProtocol = 0
        )
    }

    /**
     * Remote snapshot seeds peers into Room via [com.fileapex.data.device.DeviceRepository.applyCloudSeed].
     * The only Firestore write is deleting documents of peers removed after their last refresh.
     *
     * This device's display name is owned locally after a rename. A factory/hardware
     * name may still be replaced by a cloud custom name so an APK update cannot
     * lose a rename that never landed in local prefs.
     */
    private suspend fun applyRemoteDevices(
        records: List<CloudDeviceRecord>,
        selfId: String,
        epoch: Long
    ) {
        com.fileapex.cloud.seal.CloudRecordSeal.replaceVersions(records)
        val superseded = applyMutex.withLock {
            if (!isSessionLive(epoch)) return
            val repo = FileApexServices.deviceRepositoryOrNull() ?: return
            cachedCloudRecords = records
            val stale = mutableListOf<String>()
            // Apply peers with usable LAN endpoints first so blank-IP stubs merge into them
            // instead of temporarily winning and deleting the good row.
            records.asSequence()
                .filter { it.deviceId.isNotBlank() }
                .sortedBy { record ->
                    val ip = record.lastKnownIp.trim()
                    if (ip.isEmpty() || ip == "127.0.0.1" || ip == "0.0.0.0") 1 else 0
                }
                .forEach { remote ->
                    if (!isSessionLive(epoch)) return
                    if (remote.deviceId == selfId) {
                        adoptCloudNameIfLocalIsFactory(remote.deviceName)
                        return@forEach
                    }
                    val local = repo.getDevice(remote.deviceId)
                    val mergedIp = remote.lastKnownIp.trim().ifBlank { local?.lastKnownIp.orEmpty() }
                    val mergedPort = remote.port.takeIf { it > 0 } ?: local?.port ?: 0
                    val fingerprintMake = remote.hardwareFingerprint["manufacturer"].orEmpty()
                    val fingerprintModel = remote.hardwareFingerprint["model"].orEmpty()
                    cancellableCatching {
                        if (!isSessionLive(epoch)) return@cancellableCatching
                        val outcome = repo.applyCloudSeed(
                            PairedDeviceEntity(
                                deviceId = remote.deviceId,
                                deviceName = remote.deviceName.ifBlank { local?.deviceName ?: "Cloud device" },
                                lastKnownIp = mergedIp,
                                port = mergedPort,
                                publicKeyHash = remote.publicKeyHash,
                                publicKey = remote.clipboardPublicKey.trim().ifBlank {
                                    local?.publicKey.orEmpty()
                                },
                                e2eeEnabled = remote.clipboardPublicKey.isNotBlank() ||
                                    local?.publicKey?.isNotBlank() == true,
                                rootPath = remote.rootPath.ifBlank { "/" },
                                clientVersion = remote.clientVersion.ifBlank {
                                    local?.clientVersion.orEmpty()
                                },
                                clientVersionCode = remote.clientVersionCode.takeIf { it > 0 }
                                    ?: local?.clientVersionCode
                                    ?: 0,
                                platform = remote.platform.ifBlank { local?.platform.orEmpty() },
                                deviceMake = fingerprintMake.ifBlank { local?.deviceMake.orEmpty() },
                                deviceModel = fingerprintModel.ifBlank { local?.deviceModel.orEmpty() },
                                // Presence is never taken from the cloud; this device's own sweep sets it.
                                lastSeenEpochMs = local?.lastSeenEpochMs ?: 0L
                            ),
                            membershipVersion = remote.membershipVersion,
                            membershipProtocol = remote.membershipProtocol,
                            docUpdatedAtEpochMs = remote.updatedAtEpochMs
                        )
                        if (outcome == CloudSeedOutcome.Superseded) stale += remote.deviceId
                        if (outcome == CloudSeedOutcome.Skipped || outcome == CloudSeedOutcome.Superseded) {
                            return@cancellableCatching
                        }
                        val hasLanEndpoint = mergedIp.isNotEmpty() &&
                            mergedIp != "127.0.0.1" &&
                            mergedPort > 0
                        if (hasLanEndpoint &&
                            remote.updatedAtEpochMs > 0L &&
                            FileApexServices.isDatabaseReady()
                        ) {
                            FileApexServices.presenceMonitor.notifyPassiveReachability(
                                remote.deviceId,
                                epochMs = remote.updatedAtEpochMs
                            )
                        }
                    }.onFailure { error ->
                        println(
                            "GoogleLinkCoordinator: skip Room upsert after teardown - ${error.message}"
                        )
                    }
                }
            cancellableCatching("GoogleLinkCoordinator: repo.reconcileDuplicateEndpoints") { repo.reconcileDuplicateEndpoints() }
            stale
        }
        for (deviceId in superseded) {
            if (!isSessionLive(epoch)) return
            println("GoogleLinkCoordinator: deleting cloud document of removed peer $deviceId")
            publishRemovedPeer(deviceId)
        }
    }

    private suspend fun adoptCloudNameIfLocalIsFactory(cloudName: String) {
        val trimmed = cloudName.trim()
        if (trimmed.isEmpty()) return
        val hardware = localDeviceHardwareProfile()
        val current = LocalDeviceNameStore.current().ifBlank { loadLocalIdentity().deviceName }
        if (!DeviceDisplayNames.isFactory(current, hardware.deviceMake, hardware.deviceModel)) return
        if (DeviceDisplayNames.isFactory(trimmed, hardware.deviceMake, hardware.deviceModel)) return
        LocalDeviceNameStore.apply(trimmed)
        cancellableCatching("announcing this device after a rename") { FileApexServices.pairingCoordinator.broadcastSelfIdentity(FileApexServices.presenceMonitor.onlineDeviceIds.value) }
    }

    private fun resolveCloudDeviceId(deviceId: String): String {
        if (deviceId == LocalIdentity.LOCAL_DEVICE_ID) {
            return loadLocalIdentity().deviceId
        }
        return deviceId
    }

    private fun CloudDevicePresence.sameNetworkFieldsAs(other: CloudDevicePresence): Boolean =
        deviceId == other.deviceId &&
            lastKnownIp == other.lastKnownIp &&
            port == other.port &&
            publicKeyHash == other.publicKeyHash &&
            rootPath == other.rootPath &&
            platform == other.platform &&
            clientVersion == other.clientVersion &&
            clientVersionCode == other.clientVersionCode &&
            membershipVersion == other.membershipVersion

    private const val SESSION_SETTLE_MS = 50L
    private const val LISTENER_RETRY_MAX = 3
    private const val LISTENER_RETRY_BASE_MS = 30_000L
}

expect fun currentPlatformLabel(): String
