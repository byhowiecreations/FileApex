package com.fileapex.di

import com.fileapex.concurrent.Lock
import com.fileapex.concurrent.withLock
import kotlin.concurrent.Volatile
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.bulletin.BulletinRefetch
import com.fileapex.data.bulletin.BulletinBoardMerge
import com.fileapex.data.bulletin.BulletinBoardRepository
import com.fileapex.data.bulletin.BulletinBoardSyncEngine
import com.fileapex.data.device.DeviceRepository
import com.fileapex.data.device.LocalDeviceRef
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.LocalDeviceNameStore
import com.fileapex.data.identity.DeviceNamePeerLabelsStore
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.data.note.NoteRepository
import com.fileapex.data.settings.AppSettings
import com.fileapex.data.settings.createAppSettings
import com.fileapex.data.transfer.FileTransferService
import com.fileapex.domain.pairing.PairingCoordinator
import com.fileapex.domain.presence.PeerPresenceMonitor
import com.fileapex.domain.transfer.TransferManager
import com.fileapex.domain.transfer.TransferQueueCoordinator
import com.fileapex.network.FileApexHttpClientFactory
import com.fileapex.network.FileApexClient
import com.fileapex.network.queryTransferState
import com.fileapex.util.NetworkUtils
import com.fileapex.util.cancellableCatching
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

object FileApexServices {
    private val monitor = Lock()
    private val bootstrapScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val bootstrapDeferred = CompletableDeferred<Unit>()

    @Volatile
    private var bootstrapStarted = false

    @Volatile
    private var database: FileApexDatabase? = null
    private val databaseOpened = kotlinx.coroutines.CompletableDeferred<Unit>()

    @Volatile
    private var bulletinInitialized = false
    private var legacyBulletinPath: String? = null

    @Volatile
    private var bulletinBoardRepositoryInstance: BulletinBoardRepository? = null

    @Volatile
    private var bulletinSyncEngineInstance: BulletinBoardSyncEngine? = null

    @Volatile
    private var deviceRepositoryInstance: DeviceRepository? = null

    @Volatile
    var isPlayStoreBuild: Boolean = false

    /** F-Droid flavor: no Firebase, FCM, Google sign-in or Drive, and F-Droid delivers updates. */
    @Volatile
    var isFdroidBuild: Boolean = false

    /** The iOS app, updated by the App Store or TestFlight. */
    @Volatile
    var isAppStoreBuild: Boolean = false

    /** The Play build is updated by Play, the F-Droid build by F-Droid and the iOS app by Apple. */
    val managedByStore: Boolean
        get() = isPlayStoreBuild || isFdroidBuild || isAppStoreBuild

    @Volatile
    var buildChannel: String = "GitHub"

    val deviceRepository: DeviceRepository
        get() = deviceRepositoryInstance
            ?: error("FileApexServices.init(database) must be called first")

    /** Process-wide Ktor client (pairing, transfers, updates, desktop cloud). */
    val httpClient: HttpClient by lazy { FileApexHttpClientFactory.create() }

    val transferService: FileTransferService by lazy { FileTransferService(client = client) }

    val noteRepository: NoteRepository by lazy { NoteRepository() }

    val bulletinBoardRepository: BulletinBoardRepository
        get() = bulletinBoardRepositoryInstance
            ?: error("FileApexServices.initBulletinBoard(database) must be called first")

    val bulletinSyncEngine: BulletinBoardSyncEngine
        get() = bulletinSyncEngineInstance
            ?: error("FileApexServices.initBulletinBoard(database) must be called first")

    fun bulletinSyncEngineOrNull(): BulletinBoardSyncEngine? = bulletinSyncEngineInstance

    private val bulletinUnreadHolder = kotlinx.coroutines.flow.MutableStateFlow<com.fileapex.data.bulletin.BulletinUnreadTracker?>(null)
    val bulletinUnread: kotlinx.coroutines.flow.StateFlow<com.fileapex.data.bulletin.BulletinUnreadTracker?> = bulletinUnreadHolder

    /** Outbound Multi Copy orchestration, single entry for UI and extension handoff. */
    val transferManager: TransferManager by lazy {
        TransferManager(
            deviceRepository = { deviceRepository },
            client = client,
            transferService = transferService,
            readinessCheck = { isDatabaseReady() },
            identityProvider = { loadLocalIdentity() },
            onlineDeviceIds = { presenceMonitor.onlineDeviceIds.value },
            presenceMonitor = { presenceMonitor }
        )
    }

    val transferStallWatchdog: com.fileapex.domain.transfer.TransferStallWatchdog by lazy {
        com.fileapex.domain.transfer.TransferStallWatchdog(
            isNetworkAvailable = {
                com.fileapex.platform.isActiveLanConnectivity() || presenceMonitor.onlineDeviceIds.value.isNotEmpty()
            },
            probePeer = { transfer ->
                client.queryTransferState(transfer.host, transfer.port, transfer.transactionId)
            }
        )
    }

    val transferQueue: TransferQueueCoordinator by lazy {
        TransferQueueCoordinator(
            dao = database!!.pendingTransferDao(),
            deviceRepository = deviceRepository,
            transferManager = transferManager,
            presenceMonitor = presenceMonitor,
            scope = bootstrapScope,
            stagedFiles = com.fileapex.domain.share.StagedShareFiles(database!!),
            filePush = PushWiring.waiting
        )
    }

    val client: FileApexClient by lazy {
        FileApexClient(json = FileApexHttpClientFactory.defaultJson)
    }
    val settings: AppSettings get() = createAppSettings()
    val locationRecents = com.fileapex.domain.browse.LocationRecents()

    /** Custom device icons the user picked, sealed on disk. */
    val deviceIcons: com.fileapex.domain.devices.DeviceIconStore by lazy { com.fileapex.domain.devices.createDeviceIconStore() }
    val localIdentity: LocalIdentity
        get() = loadLocalIdentity()

    private val lanScanBackoff: com.fileapex.domain.presence.LanScanBackoff by lazy {
        com.fileapex.domain.presence.LanScanBackoff(
            com.fileapex.domain.presence.LanPresenceTiming.LAN_SCAN_BACKOFF_BASE_MS,
            com.fileapex.domain.presence.LanPresenceTiming.LAN_SCAN_BACKOFF_MAX_MS,
            com.fileapex.util.TimeUtils::now,
            settings.cluster.lanScanBackoffState,
            { settings.cluster.lanScanBackoffState = it }
        )
    }

    @Volatile
    private var membershipHubInstance: com.fileapex.membership.MembershipHub? = null

    /** True while Leave Cluster wipes a device that keeps running: no hub may be built from the old identity or the half-wiped tables. */
    @Volatile
    private var membershipPaused = false

    @Volatile
    private var membershipSchedule: Job? = null

    private var launchMembershipSchedule: () -> Job? = { MembershipWiring.start(bootstrapScope, { membershipHub }, presenceMonitor.onlineDeviceIds) }

    /** The master roster layer; null until the signing identity and the database exist, and while a Leave wipe runs. */
    val membershipHub: com.fileapex.membership.MembershipHub?
        get() = membershipHubInstance ?: monitor.withLock {
            if (membershipPaused) return@withLock null
            membershipHubInstance ?: database?.let { MembershipWiring.create(it, deviceRepository, client, pairSecretsOf(it)) }?.also { membershipHubInstance = it }
        }

    @Volatile
    private var pairSecretBook: Pair<FileApexDatabase, com.fileapex.membership.PairSecretBook>? = null

    /** The pair secrets messages are sealed with. It does not depend on the hub, so a paused hub never means a weaker lock; null until the database is open. */
    val pairSecrets: com.fileapex.membership.PairSecretBook?
        get() = database?.let(::pairSecretsOf)

    private fun pairSecretsOf(db: FileApexDatabase): com.fileapex.membership.PairSecretBook = monitor.withLock {
        pairSecretBook?.takeIf { it.first === db }?.second
            ?: com.fileapex.membership.PairSecretBook(db.pairSecretDao()).also { pairSecretBook = db to it }
    }

    /**
     * Leave Cluster on a platform that keeps running: the hub was built for the identity being wiped and caches its chain,
     * so it stops with its schedule before the wipe and is never applied over the wiped tables.
     */
    suspend fun pauseMembership() {
        monitor.withLock {
            membershipPaused = true
            membershipHubInstance = null
        }
        membershipSchedule?.cancelAndJoin()
        membershipSchedule = null
    }

    /** The wipe is done: the next hub is built for the new identity from the empty tables, and its schedule starts again. */
    fun resumeMembership() {
        monitor.withLock {
            membershipPaused = false
            membershipHubInstance = null
        }
        databaseOpened.complete(Unit)
        membershipSchedule = launchMembershipSchedule()
    }

    val pairingCoordinator: PairingCoordinator by lazy {
        PairingCoordinator(
            repository = deviceRepository,
            client = client,
            identityProvider = { loadLocalIdentity() },
            onPassiveReachability = { deviceIds, epochMs ->
                presenceMonitor.notifyPassiveReachability(*deviceIds.toTypedArray(), epochMs = epochMs)
            }
        )
    }

    val presenceMonitor: PeerPresenceMonitor by lazy {
        PeerPresenceMonitor(
            repository = deviceRepository,
            client = client,
            lanScanBackoff = lanScanBackoff
        )
    }

    fun init(database: FileApexDatabase) {
        val existing = this.database
        if (existing != null) {
            check(existing === database) {
                "FileApexServices.init must not replace an active Room database instance"
            }
            return
        }
        this.database = database
        this.deviceRepositoryInstance = DeviceRepository(
            deviceDao = database.deviceDao(),
            localDeviceProvider = {
                val identity = loadLocalIdentity()
                LocalDeviceRef(
                    deviceId = identity.deviceId,
                    endpoints = NetworkUtils.shareEndpoints(identity)
                )
            },
            pins = com.fileapex.data.db.RoomTlsPinStore(database.tlsPinDao())
        )
        // A "401 revoked" answer is a hint: only a pinned peer (tied by its TLS route, never by an address) is asked for the chain.
        client.onRevocationDetected = { host, port ->
            val peerId = com.fileapex.security.tls.PeerTlsRoutes.lookup(host, port)?.deviceId
            com.fileapex.domain.pairing.KickedByPeer.onRevoked(peerId, deviceRepository.listDevices())
        }
        client.membershipVersionProvider = { 0L }
        client.chainStateProvider = { membershipHub?.chainState?.current() }
        membershipSchedule = launchMembershipSchedule()
        // Routes must exist before the first request, or a pinned peer could be reached over HTTP.
        kotlinx.coroutines.runBlocking(Dispatchers.IO) {
            deviceRepository.listDevices().also {
                loadLocalIdentity().let { id -> com.fileapex.security.IdentityChangeNotice.report(id.previousDeviceId, id.deviceId, com.fileapex.security.IdentityChangeNotice.hasCluster(it)) { com.fileapex.data.identity.clearPreviousDeviceId() } }
                com.fileapex.security.tls.PeerTlsRoutes.update(it)
                com.fileapex.domain.clipboard.PeerE2eeVersions.update(it)
                com.fileapex.domain.presence.PeerRefusals.updateRoster(it.associate { d -> d.lastKnownIp to d.deviceId })
            }
        }
        bootstrapScope.launch {
            deviceRepository.observeDevices().collect {
                com.fileapex.security.tls.PeerTlsRoutes.update(it)
                com.fileapex.domain.clipboard.PeerE2eeVersions.update(it)
                com.fileapex.domain.presence.PeerRefusals.updateRoster(it.associate { d -> d.lastKnownIp to d.deviceId })
            }
        }
        com.fileapex.security.tls.TlsPinAnnouncer(
            repository = deviceRepository,
            client = client,
            onlineDeviceIds = { presenceMonitor.onlineDeviceIds.value },
            scope = bootstrapScope
        ).ensureStarted()
        com.fileapex.cloud.seal.CloudRecordResealer.start(bootstrapScope)
        LocalDeviceNameStore.ensureLoaded()
        DeviceNamePeerLabelsStore.ensureLoaded()
        presenceMonitor.ensureOnlineSnapshotWatcher()
        presenceMonitor.ensureLanPollLoop()
        transferQueue.ensureDrainWatcher()
        transferStallWatchdog.ensureStarted(bootstrapScope)
        com.fileapex.domain.clipboard.ClipboardShareCoordinator.ensureStarted()
        bootstrapScope.launch(Dispatchers.IO) {
            cancellableCatching("FileApexServices: com.fileapex.tailscale.TailscaleNodeRuntime.attach") { com.fileapex.tailscale.TailscaleNodeRuntime.attach() }
        }
        com.fileapex.iroh.IrohRuntime.attach()
        com.fileapex.friends.FriendsHub.attach(database)
        markBootstrapComplete()
    }

    /**
     * Starts the Bulletin Board on the merged database. [legacyBulletinPath] is the old
     * `bulletin_board.db`; its rows are copied in once (see [BulletinBoardMerge]).
     */
    fun initBulletinBoard(legacyBulletinPath: String) {
        val database = checkNotNull(this.database) { "FileApexServices.init must run before initBulletinBoard" }
        if (bulletinInitialized) return
        bulletinInitialized = true
        this.legacyBulletinPath = legacyBulletinPath
        val repository = BulletinBoardRepository(database)
        bulletinBoardRepositoryInstance = repository
        val syncEngine = BulletinBoardSyncEngine(database, repository, bootstrapScope)
        bulletinSyncEngineInstance = syncEngine
        noteRepository.attachBulletinBoard(repository, syncEngine, bootstrapScope)
        bulletinUnreadHolder.value = com.fileapex.data.bulletin.BulletinUnreadTracker(settings, repository, bootstrapScope)
        bootstrapScope.launch(Dispatchers.IO) {
            cancellableCatching {
                when (val result = BulletinBoardMerge.run(legacyBulletinPath, database)) {
                    BulletinBoardMerge.Result.NothingToMerge -> Unit
                    is BulletinBoardMerge.Result.Merged -> println("FileApexServices: bulletin merge copied $result")
                    is BulletinBoardMerge.Result.Mismatch ->
                        println("FileApexServices: bulletin merge stopped, old file kept - $result")
                }
            }.onFailure { error ->
                println("FileApexServices: bulletin merge skipped - ${error.message}")
            }
            cancellableCatching("FileApexServices sweepStagedShares") { repository.sweepStagedShares() }
            // The engine starts only after the copy so it never syncs from a half-filled table.
            cancellableCatching("BulletinRefetch") { BulletinRefetch.whenPostsAreBlank(database.messageDao(), settings.bulletin) }
            syncEngine.ensureStarted()
        }
    }

    /**
     * Desktop cold start: open Room on a background dispatcher while Compose creates the window.
     * Android continues to call [init] synchronously from [com.fileapex.FileApexApplication].
     */
    fun beginBootstrap(
        createDatabase: () -> FileApexDatabase,
        legacyBulletinPath: String
    ) {
        if (isDatabaseReady()) {
            markBootstrapComplete()
            return
        }
        if (bootstrapStarted) return
        bootstrapStarted = true
        bootstrapScope.launch(Dispatchers.IO) {
            cancellableCatching {
                init(createDatabase())
                initBulletinBoard(legacyBulletinPath)
            }.onFailure { error ->
                println("FileApexServices: bootstrap failed - ${error.message}")
                markBootstrapComplete()
            }
        }
    }

    suspend fun awaitBootstrap() {
        bootstrapDeferred.await()
    }

    val isBootstrapComplete: Boolean
        get() = bootstrapDeferred.isCompleted

    private fun markBootstrapComplete() {
        if (!bootstrapDeferred.isCompleted) {
            bootstrapDeferred.complete(Unit)
        }
    }

    /** Waits until [init] ran; a window can open before it. */
    suspend fun awaitDatabase() = databaseOpened.await()

    fun isDatabaseReady(): Boolean = database != null && deviceRepositoryInstance != null

    fun deviceRepositoryOrNull(): DeviceRepository? = deviceRepositoryInstance

    /** Tests install a roster and hub so the chain routes and the revocation gate can run without bootstrapping the app. */
    internal fun installMembershipForTest(repository: DeviceRepository?, hub: com.fileapex.membership.MembershipHub?, database: FileApexDatabase? = this.database) {
        deviceRepositoryInstance = repository
        membershipHubInstance = hub
        membershipPaused = false
        launchMembershipSchedule = { null }
        this.database = database
    }

    /** A device the cluster removed keeps its friends and settings but none of the cluster's data, old Bulletin file included. */
    suspend fun purgeClusterData() {
        database?.let { com.fileapex.data.db.clearClusterData(it) }
        settings.bulletin.clearDeltaCursors()
        legacyBulletinPath?.let { BulletinBoardMerge.deleteLegacyFiles(it) }
    }

    suspend fun purgeDatabases() {
        database?.let { db ->
            cancellableCatching("FileApexServices: com.fileapex.data.db.clearClusterData") { com.fileapex.data.db.clearClusterData(db) }
            println("FileApexServices: every table is cleared (Leave Cluster or a wipe)")
            settings.bulletin.clearDeltaCursors()
            cancellableCatching("FileApexServices: db.clearAllTables") { db.clearAllTables() }
        }
        // A wipe must not leave the old Bulletin file (or its merge backup) behind to be copied in again.
        legacyBulletinPath?.let { BulletinBoardMerge.deleteLegacyFiles(it) }
    }
}
