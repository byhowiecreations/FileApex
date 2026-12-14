package com.fileapex.network

import com.fileapex.data.db.PairedDeviceEntity
import com.fileapex.data.files.LocalFileRepository
import com.fileapex.data.identity.LocalIdentity
import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.peer.PeerNodeState
import com.fileapex.domain.peer.PeerNodeStateMapper
import com.fileapex.i18n.AppI18n
import com.fileapex.i18n.AppLocale
import com.fileapex.network.routes.*
import com.fileapex.security.tls.TlsTransportPolicy
import com.fileapex.util.NetworkUtils
import com.fileapex.util.PathUtils
import com.fileapex.util.TimeUtils
import com.fileapex.util.cancellableCatching
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.application.serverConfig
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.connector
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.routing
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Persistent Ktor CIO host. Engine lifecycle is owned by the platform share controller
 * and is intentionally decoupled from individual request / pairing handler completion.
 */
class FileApexServer(
    private val port: Int,
    /** Loopback port fed by the TLS front; 0 when TLS is off, [EPHEMERAL_BRIDGE_PORT] to let the system pick one at bind time. */
    private val bridgePort: Int = 0,
    internal val identityProvider: () -> LocalIdentity = { loadLocalIdentity() },
    internal val onPairingRespond: suspend (PairedDeviceEntity) -> Unit = {},
    internal val onPairingRespondComplete: suspend (PairedDeviceEntity) -> Unit = {},
    /** True when the device id is an active member of this node's roster. */
    internal val isRosterMember: suspend (String) -> Boolean = { false },
    /** The app version a roster member last announced, blank when unknown. */
    internal val peerAppVersion: suspend (String) -> String = { "" },
    internal val onListDevices: suspend () -> List<PairedDeviceEntity> = { emptyList() },
    /** Devices this app currently sees as online; the browser extension only reads it. */
    internal val onlineDeviceIds: () -> Set<String> = { FileApexServices.presenceMonitor.onlineDeviceIds.value },
    /** This device's chain state, shown to a peer that proved who it is; null while no chain runs. */
    internal val chainStateOf: suspend () -> com.fileapex.membership.ChainStateField? = { FileApexServices.membershipHub?.chainState?.current() },
    /** A proven peer showed its own chain state with its request. */
    internal val onChainState: suspend (peerId: String, state: com.fileapex.membership.ChainStateField) -> Unit =
        { id, state -> com.fileapex.membership.ChainStateInbox.note(id, state) },
    /** A proven peer said it is leaving. */
    internal val onPresenceGoodbye: suspend (peerId: String) -> Unit =
        { id -> FileApexServices.presenceMonitor.onPeerGoodbye(id) },
    /** What the macOS Finder extensions ask of this app over 127.0.0.1; null where there are none. */
    internal val localExtension: LocalExtensionApi? = null,
    internal val deviceIconHost: DeviceIconSyncHost = DeviceIconSyncHost.Default,
    internal val isDeviceRevoked: suspend (deviceId: String, membershipVersion: Long) -> Boolean = { id, version ->
        FileApexServices.deviceRepository.isDeviceIdRevoked(id, version)
    },
    internal val onLog: (String, Throwable?) -> Unit = { message, error ->
        if (error != null) {
            println("FileApexServer: $message :: ${error.message}")
            error.printStackTrace()
        } else {
            println("FileApexServer: $message")
        }
    }
) {
    internal val pairingThrottle = AuthFailureThrottle(limit = 10, windowMs = 60_000L)
    private val unauthenticatedThrottle = AuthFailureThrottle(limit = 30, windowMs = 60_000L)
    private val webIntakeThrottle = AuthFailureThrottle(limit = 60, windowMs = 60_000L)
    private val rejectionLogged = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private val engineLock = Any()
    private var serverEngine: EmbeddedServer<*, *>? = null
    private var lifecycleJob: Job = SupervisorJob()
    internal var serverScope: CoroutineScope = CoroutineScope(Dispatchers.IO + lifecycleJob)
    internal val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    internal val localFiles = LocalFileRepository()

    val isRunning: Boolean
        get() = synchronized(engineLock) { serverEngine != null }

    /** The loopback port the TLS front pipes into, known once [start] returned; 0 when there is no bridge connector. */
    @Volatile
    var boundBridgePort: Int = bridgePort.coerceAtLeast(0)
        private set

    fun start() {
        synchronized(engineLock) {
            if (serverEngine != null) {
                onLog("start() ignored - engine already running on port $port", null)
                return
            }
            if (lifecycleJob.isCancelled) {
                lifecycleJob = SupervisorJob()
                serverScope = CoroutineScope(Dispatchers.IO + lifecycleJob)
            }

            val bindHost = LanInterfaceBinding.shareServerListenHost()
            val advertiseIp = LanInterfaceBinding.primaryLanIpv4OrNull()
            onLog(
                "Starting CIO engine on $bindHost:$port" +
                    (advertiseIp?.let { " (LAN $it)" }.orEmpty()),
                null
            )
            val httpPort = port
            val bridgeRequest = bridgePort
            val engine = embeddedServer(CIO, configure = {
                connector {
                    this.port = httpPort
                    this.host = bindHost
                }
                if (bridgeRequest != 0) {
                    connector {
                        this.port = bridgeRequest.coerceAtLeast(0)
                        this.host = "127.0.0.1"
                    }
                }
            }, rootConfig = serverConfig {
                // A failed bind is reported by start(); without this the same error also reaches the thread's uncaught handler.
                parentCoroutineContext = CoroutineExceptionHandler { _, error -> onLog("Share server engine error", error) }
                module {
                    install(StatusPages) {
                        exception<Throwable> { call, cause ->
                            onLog("Unhandled route exception", cause)
                            cancellableCatching("answering after an unhandled route error") {
                                call.respond(HttpStatusCode.InternalServerError, "Internal server error")
                            }
                        }
                    }

                    intercept(ApplicationCallPipeline.Call) {
                        val path = call.request.local.uri
                        val bridged = bridgedPeer(call)
                        if (bridged?.revokedOnly == true && !RevokedAccess.allows(call.request.local.method.value, path)) {
                            answerRevoked(call, bridged.deviceId, identityProvider().deviceId)
                            finish()
                            return@intercept
                        }
                        if (isBridgeConnection(call) && rejectBridgedRequest(call, bridged, path)) {
                            finish()
                            return@intercept
                        }
                        if (bridged == null && !isBridgeConnection(call) && TlsTransportPolicy.requiresTls(path)) {
                            val claimed = requesterDeviceId(call)
                            val claimedDevice = claimed.takeIf { it.isNotEmpty() }
                                ?.let { com.fileapex.util.cancellableCatching("FileApexServer: FileApexServices.deviceRepository.getDevice") { FileApexServices.deviceRepository.getDevice(it) }.getOrNull() }
                            if (claimedDevice != null && !claimedDevice.isRemoved && claimedDevice.tlsPin.isNotEmpty()) {
                                onLog("Rejected plain HTTP from pinned peer $claimed for ${path.substringBefore('?')} from ${com.fileapex.util.NetworkUtils.lastOctetLabel(call.request.local.remoteAddress.trim())}", null)
                                call.respond(HttpStatusCode.Forbidden, "tls_required")
                                finish()
                                return@intercept
                            }
                        }
                        // Default deny: apart from the few open routes (RouteAuthPolicy), a caller has to be a paired device
                        // that proved who it is. `from` is only a claim; the identity comes from the pinned TLS certificate
                        // (the TLS front, which the LAN and the tailnet both reach) or the Iroh bridge.
                        val remoteSource = call.request.local.remoteAddress.trim()
                        if (RouteAuthPolicy.accessFor(path) == RouteAccess.Peer) {
                            val authenticatedId = authenticatedPeerId(call)
                            if (authenticatedId != null && PeerVersionGate.requiresUpdate(peerAppVersion(authenticatedId))) {
                                call.respond(HttpStatusCode.UpgradeRequired, "peer_update_required")
                                finish()
                                return@intercept
                            }
                            if (authenticatedId == null && bridged?.revokedOnly != true) {
                                val tooMany = unauthenticatedThrottle.hitAndCheck(remoteSource, com.fileapex.util.TimeUtils.now())
                                if (!tooMany && rejectionLogged.putIfAbsent(remoteSource, true) == null) {
                                    onLog(
                                        "Rejected unauthenticated ${call.request.local.method.value} ${path.substringBefore('?')} from " +
                                            com.fileapex.util.NetworkUtils.lastOctetLabel(remoteSource),
                                        null
                                    )
                                }
                                call.respond(
                                    if (tooMany) HttpStatusCode.TooManyRequests else HttpStatusCode.Unauthorized,
                                    "authentication_required"
                                )
                                finish()
                                return@intercept
                            }
                        } else if (path.startsWith("/api/v1/web/") &&
                            webIntakeThrottle.hitAndCheck(remoteSource, com.fileapex.util.TimeUtils.now())
                        ) {
                            call.respond(HttpStatusCode.TooManyRequests, "slow_down")
                            finish()
                            return@intercept
                        }
                        if (!path.startsWith("/api/v1/pairing") && !path.startsWith("/api/v2/pairing") && !path.startsWith("/api/v1/auth") &&
                            RevokedAccess.gatedAsRevoked(call.request.local.method.value, path)
                        ) {
                            val from = bridged?.deviceId ?: call.request.queryParameters["from"]?.trim().orEmpty().ifEmpty {
                                call.request.headers["X-FileApex-Device-Id"]?.trim().orEmpty()
                            }
                            val membershipVersion = call.request.queryParameters["mv"]?.toLongOrNull()
                                ?: call.request.headers["X-FileApex-Membership-Version"]?.toLongOrNull()
                                ?: 0L
                            if (from.isNotEmpty()) {
                                val isRevoked = try {
                                    isDeviceRevoked(from, membershipVersion)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    // Not a "revoked" answer: that tells the caller it was removed and can make it wipe itself.
                                    onLog("Revocation gate failed for $from", error)
                                    call.respond(HttpStatusCode.ServiceUnavailable, "revocation_check_failed")
                                    finish()
                                    return@intercept
                                }
                                if (isRevoked) {
                                    answerRevoked(call, from, identityProvider().deviceId)
                                    finish()
                                    return@intercept
                                }
                            }
                        }
                        recordPairLink(call)
                        rememberInboundPeer(call)
                    }

                    routing {
                        registerIdentityRoutes(this@FileApexServer)
                        registerIrohRoutes(this@FileApexServer)
                        registerFileRoutes(this@FileApexServer)
                        registerFileThumbnailRoute(this@FileApexServer)
                        registerDeviceIconRoutes(this@FileApexServer)
                        registerClipboardRoutes(this@FileApexServer)
                        registerBulletinRoutes(this@FileApexServer)
                        registerDiagnosticRoutes(this@FileApexServer)
                        registerNotificationRoutes(this@FileApexServer)
                        registerTlsRoutes(this@FileApexServer)
                        registerChainRoutes(this@FileApexServer)
                        registerIdentityChangeRoutes(this@FileApexServer)
                        registerLocalExtensionRoutes(this@FileApexServer)
                        registerPresenceRoutes(this@FileApexServer)
                    }
                }
            })
            try {
                engine.start(wait = false)
                val connectors = runBlocking(Dispatchers.IO) {
                    withTimeout(START_TIMEOUT_MS) { engine.engine.resolvedConnectors() }
                }
                if (bridgeRequest != 0) boundBridgePort = connectors.last().port
            } catch (timeout: TimeoutCancellationException) {
                abandon(engine)
                onLog("Share server did not finish binding within ${START_TIMEOUT_MS / 1000} s", timeout)
                throw IllegalStateException("Share server did not finish binding", timeout)
            } catch (error: Exception) {
                abandon(engine)
                // The engine reports a failed bind as the cancellation of its own job; the bind error is the cause.
                val reason = generateSequence<Throwable>(error) { it.cause }.firstOrNull { it !is CancellationException }
                    ?: IllegalStateException("Share server was cancelled while starting", error)
                onLog("Share server could not bind port $port or its loopback bridge", reason)
                throw reason
            }
            serverEngine = engine

            serverScope.launch {
                onLog("CIO engine started and listening on port $port", null)
            }
        }
    }

    /** A start that failed leaves no half-started engine and no cancelled scope behind, so the next start begins clean. */
    private fun abandon(engine: EmbeddedServer<*, *>) {
        boundBridgePort = bridgePort.coerceAtLeast(0)
        cancellableCatching("FileApexServer: stopping an engine that failed to start") {
            engine.stop(gracePeriodMillis = 0, timeoutMillis = 250)
        }.onFailure { onLog("Stopping the failed engine also failed", it) }
    }

    fun stop(gracePeriodMillis: Long = 1_000, timeoutMillis: Long = 2_000) {
        synchronized(engineLock) {
            onLog("Stopping CIO engine", null)
            cancellableCatching {
                serverEngine?.stop(
                    gracePeriodMillis = gracePeriodMillis,
                    timeoutMillis = timeoutMillis
                )
            }.onFailure { error ->
                onLog("Error while stopping engine", error)
            }
            serverEngine = null
            lifecycleJob.cancel()
        }
    }

    internal suspend fun respondSelfPeerState(call: ApplicationCall) {
        val identity = identityProvider()
        val settings = FileApexServices.settings
        val full = PeerNodeStateMapper.selfState(
            identity = identity,
            pinRequired = settings.pinRequiredEnabled.value
        )
        // A stranger learns who answers and how to reach it; the shared folder's location is for paired devices only.
        val state = if (authenticatedPeerId(call) != null) full else PeerNodeStateMapper.forStranger(full)
        call.respondText(
            text = json.encodeToString(PeerNodeState.serializer(), state),
            contentType = ContentType.Application.Json
        )
    }

    /**
     * The `targetPath` of an upload-style request. `@inbox/<name>` means "your own receive folder" and is expanded here,
     * so the sender never needs to know this device's folders; null when missing or when it climbs out of the folder.
     */
    internal fun targetPathParam(call: ApplicationCall): String? {
        val raw = call.request.queryParameters["targetPath"] ?: return null
        return InboxTarget.resolve(raw.trim(), com.fileapex.platform.defaultDownloadsDir())
    }

    internal fun isPathAllowed(absolutePath: String): Boolean {
        val root = identityProvider().rootPath
        val normalized = PathUtils.normalize(absolutePath)
        if (normalized == PathUtils.normalize(root)) return true
        if (normalized == "/" || PathUtils.hasParentSegment(absolutePath)) return false
        // Resolved on disk, so a link must not lead out. The receive folder is this device's own choice and is always allowed.
        val inbox = com.fileapex.platform.defaultDownloadsDir()
        return PathUtils.isConfinedOnDisk(absolutePath, root) ||
            (inbox.isNotBlank() && PathUtils.normalize(inbox) != "/" && PathUtils.isConfinedOnDisk(absolutePath, inbox))
    }

    /** Strictly inside the shared root: the root itself, blank and "/" are never deletable. */
    internal fun isDeletablePath(absolutePath: String): Boolean {
        val root = identityProvider().rootPath
        if (PathUtils.normalize(absolutePath).let { it == "/" || it == PathUtils.normalize(root) }) return false
        return PathUtils.isConfinedOnDisk(absolutePath, root) && java.io.File(absolutePath).canonicalPath != java.io.File(root).canonicalPath
    }

    internal fun providedPin(call: ApplicationCall): String = call.request.headers[PeerPinHeader.NAME].orEmpty().trim()

    /**
     * TCP source IP is the route we can actually reply on, overwrite advertised lastKnownIp.
     */
    private fun rememberInboundPeer(call: ApplicationCall) {
        val from = call.request.queryParameters["from"]?.trim().orEmpty().ifEmpty {
            call.request.headers["X-FileApex-Device-Id"]?.trim().orEmpty()
        }
        if (from.isEmpty()) return
        val ip = inboundPeerLanIpv4(call) ?: return
        val selfId = cancellableCatching("reading this device id for a route") { identityProvider().deviceId }.getOrNull().orEmpty()
        if (from == selfId) return
        val now = TimeUtils.now()
        val previous = inboundPeerWrites[from]
        val persist = previous == null || previous.ip != ip || now - previous.epochMs >= INBOUND_PEER_WRITE_INTERVAL_MS
        if (persist) {
            inboundPeerWrites[from] = InboundPeerWrite(ip, now)
        }
        serverScope.launch {
            try {
                if (persist) {
                    val existing = FileApexServices.deviceRepository.getDevice(from) ?: return@launch
                    FileApexServices.deviceRepository.touchPeerLastSeen(
                        deviceId = from,
                        ip = ip,
                        port = existing.port
                    )
                }
                FileApexServices.presenceMonitor.notifyPassiveReachability(from)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onLog("Inbound peer bookkeeping failed for $from", error)
            }
        }
    }

    /**
     * Any request from a paired computer on mutual TLS may carry `companion`: 1 renews this phone's
     * notification grant, 0 stands it down. Plain HTTP and unpaired senders are ignored.
     */
    private data class InboundPeerWrite(val ip: String, val epochMs: Long)

    private val inboundPeerWrites = java.util.concurrent.ConcurrentHashMap<String, InboundPeerWrite>()

    /**
     * The paired device that proved who it is on this call, or null for an anonymous one. The proof is the pinned TLS
     * certificate (TLS front, which the LAN and the tailnet both reach) or the endpoint key of an Iroh stream. A claimed
     * `from` proves nothing.
     */
    internal suspend fun authenticatedPeerId(call: ApplicationCall): String? =
        bridgedPeer(call)?.deviceId?.takeIf { isRosterMember(it) }

    /** Certificate-derived id on the TLS front, else the claimed `from` (query or header). */
    internal fun requesterDeviceId(call: ApplicationCall): String =
        bridgedPeer(call)?.deviceId
            ?: call.request.queryParameters["from"]?.trim().orEmpty().ifEmpty {
                call.request.headers["X-FileApex-Device-Id"]?.trim().orEmpty()
            }

    private fun isBridgeConnection(call: ApplicationCall): Boolean =
        boundBridgePort > 0 && call.request.local.localPort == boundBridgePort

    /** The peer authenticated by the TLS front for this connection, or null for plain HTTP. */
    internal fun bridgedPeer(call: ApplicationCall): com.fileapex.security.tls.BridgedPeer? =
        if (isBridgeConnection(call)) {
            com.fileapex.security.tls.TlsBridgeRegistry.lookup(call.request.local.remotePort)
        } else {
            null
        }

    internal fun inboundPeerLanIpv4(call: ApplicationCall): String? {
        val raw = (bridgedPeer(call)?.remoteIp ?: call.request.local.remoteAddress).trim()
            .ifBlank { call.request.local.remoteHost.trim() }
        // Tailnet connections are spliced to this server from 127.0.0.1. That address
        // is not a peer and must not be stored or treated as a local shortcut.
        if (isSplicedLoopbackOrigin(raw)) return null
        val host = sanitizeInboundIpv4(raw) ?: return null
        if (isSplicedLoopbackOrigin(host)) return null
        return host.takeIf { NetworkUtils.isPrivateLanPeerHost(it) }
    }

    internal val pinGate = PeerPinGate()

    /**
     * Reads an upload body without hanging when the sender closes early or stalls.
     * URLSession clients send Content-Length; FileApex/Ktor senders may use chunked EOF.
     * Partial files are kept at [targetPath] so a later request can resume from disk length.
     */
    internal suspend fun receiveUploadBytes(
        channel: ByteReadChannel,
        targetPath: String,
        startOffset: Long,
        expectedLength: Long?,
        onBytesReceived: (Long) -> Unit = {}
    ): Long = withContext(TransferRuntime.inbound) {
        var received = 0L
        var idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
        SocketFileStreamer.openAppender(targetPath, startOffset).use { raf ->
            val buffer = ByteArray(SocketFileStreamer.BUFFER_BYTES)
            while (expectedLength == null || received < expectedLength) {
                if (TimeUtils.now() >= idleDeadlineMs) break
                val remaining = expectedLength?.minus(received)
                val want = if (remaining == null) {
                    buffer.size
                } else {
                    minOf(buffer.size.toLong(), remaining).toInt().coerceAtLeast(1)
                }
                val read = channel.readAvailable(buffer, 0, want)
                when {
                    read > 0 -> {
                        raf.write(buffer, 0, read)
                        received += read.toLong()
                        onBytesReceived(received)
                        idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
                    }
                    channel.isClosedForRead -> break
                    expectedLength != null && received >= expectedLength -> break
                    !awaitUploadContent(channel) -> break
                }
            }
        }
        received
    }

    /**
     * Writes one byte range of a segmented upload in place. Progress is flushed and recorded
     * in [RangeLedger] every [TransferRuntime.CHECKPOINT_BYTES] and when the request ends, so
     * a dropped connection only re-sends the unrecorded tail.
     */
    internal suspend fun receiveSegmentBytes(
        channel: ByteReadChannel,
        partPath: String,
        totalSize: Long,
        offset: Long,
        length: Long,
        onBytesReceived: (Long) -> Unit = {}
    ): Long = withContext(TransferRuntime.inbound) {
        var received = 0L
        var recorded = 0L
        var idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
        val file = java.io.File(partPath)
        file.parentFile?.mkdirs()
        java.io.RandomAccessFile(file, "rw").use { raf ->
            raf.seek(offset)
            val buffer = ByteArray(SocketFileStreamer.BUFFER_BYTES)
            try {
                while (received < length) {
                    if (TimeUtils.now() >= idleDeadlineMs) break
                    val want = minOf(buffer.size.toLong(), length - received).toInt()
                    val read = channel.readAvailable(buffer, 0, want)
                    when {
                        read > 0 -> {
                            raf.write(buffer, 0, read)
                            received += read.toLong()
                            onBytesReceived(received)
                            idleDeadlineMs = TimeUtils.now() + UPLOAD_IDLE_TIMEOUT_MS
                            if (received - recorded >= TransferRuntime.CHECKPOINT_BYTES) {
                                raf.channel.force(false)
                                RangeLedger.record(partPath, totalSize, ByteSpan(offset, offset + received))
                                recorded = received
                            }
                            InFlightSegmentBytes.update(partPath, offset, received - recorded)
                        }
                        channel.isClosedForRead -> break
                        !awaitUploadContent(channel) -> break
                    }
                }
            } finally {
                if (received > recorded) {
                    cancellableCatching("FileApexServer: raf.channel.force") {
                        raf.channel.force(false)
                        RangeLedger.record(partPath, totalSize, ByteSpan(offset, offset + received))
                    }
                }
                InFlightSegmentBytes.clear(partPath, offset)
            }
        }
        received
    }

    // A sender that stalls without closing must not pin a handler forever.
    private suspend fun awaitUploadContent(channel: ByteReadChannel): Boolean =
        withTimeoutOrNull(UPLOAD_IDLE_TIMEOUT_MS) { channel.awaitContent() } ?: false

    companion object {
        /** Ask for [bridgePort] to let the system choose the loopback bridge port when it binds, so no other process can take it first. */
        const val EPHEMERAL_BRIDGE_PORT = -1
        private const val START_TIMEOUT_MS = 10_000L
        private const val UPLOAD_IDLE_TIMEOUT_MS = 60_000L
        /** Every request carries `from`; one Room write per peer per interval is enough for presence grace. */
        private const val INBOUND_PEER_WRITE_INTERVAL_MS = 45_000L
        internal fun webShareHtml(): String {
            val i18n = buildJsonObject {
                put("title", AppI18n.t("web_share_title"))
                put("selectDevice", AppI18n.t("web_share_select_device"))
                put("textLabel", AppI18n.t("web_share_text_label"))
                put("placeholder", AppI18n.t("web_share_placeholder"))
                put("send", AppI18n.t("web_share_send"))
                put("loading", AppI18n.t("web_share_loading"))
                put("empty", AppI18n.t("no_paired_devices_found"))
                put("errorLoading", AppI18n.t("web_share_error_loading"))
                put("selectDest", AppI18n.t("web_share_select_dest"))
                put("enterText", AppI18n.t("web_share_enter_text"))
                put("sending", AppI18n.t("web_share_sending"))
                put("receivedBy", AppI18n.t("web_share_received_by", "{name}"))
                put("failed", AppI18n.t("web_share_failed"))
                put("errorSending", AppI18n.t("web_share_error_sending", "{err}"))
            }
            val lang = when (AppI18n.locale) {
                AppLocale.ES -> "es"
                AppLocale.ZH_HANS -> "zh-CN"
                else -> "en"
            }
            return """
            <!DOCTYPE html>
            <html lang="$lang">
            <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title></title>
            <style>
              body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; background: #0f172a; color: #f8fafc; margin: 0; padding: 20px; display: flex; justify-content: center; align-items: center; min-height: 100vh; }
              .card { background: #1e293b; border-radius: 16px; padding: 24px; max-width: 480px; width: 100%; box-shadow: 0 10px 25px rgba(0,0,0,0.5); border: 1px solid #334155; }
              h1 { font-size: 1.5rem; margin-top: 0; color: #38bdf8; text-align: center; }
              label { font-size: 0.9rem; color: #94a3b8; margin-top: 16px; display: block; }
              select, textarea, button { width: 100%; border-radius: 8px; border: 1px solid #475569; padding: 12px; margin-top: 6px; box-sizing: border-box; font-size: 1rem; background: #0f172a; color: #f8fafc; }
              textarea { height: 120px; resize: vertical; }
              button { background: #0284c7; border: none; font-weight: 600; cursor: pointer; margin-top: 20px; transition: background 0.2s; }
              button:hover { background: #0369a1; }
              .snackbar { visibility: hidden; min-width: 250px; background-color: #334155; color: #fff; text-align: center; border-radius: 8px; padding: 14px; position: fixed; z-index: 100; left: 50%; bottom: 30px; transform: translateX(-50%); font-size: 1rem; border: 1px solid #0284c7; box-shadow: 0 4px 12px rgba(0,0,0,0.3); }
              .snackbar.show { visibility: visible; animation: fadein 0.3s, fadeout 0.3s 2.7s; }
              @keyframes fadein { from { bottom: 0; opacity: 0; } to { bottom: 30px; opacity: 1; } }
              @keyframes fadeout { from { bottom: 30px; opacity: 1; } to { bottom: 0; opacity: 0; } }
            </style>
            </head>
            <body>
            <div class="card">
              <h1 id="pageTitle"></h1>
              <label id="deviceLabel" for="deviceSelect"></label>
              <select id="deviceSelect"></select>
              <label id="textLabel" for="shareText"></label>
              <textarea id="shareText"></textarea>
              <button id="sendBtn" onclick="sendClipboard()"></button>
            </div>
            <div id="snackbar" class="snackbar"></div>
            <script>
              const I18N = $i18n;
              document.title = I18N.title;
              document.getElementById("pageTitle").innerText = I18N.title;
              document.getElementById("deviceLabel").innerText = I18N.selectDevice;
              document.getElementById("textLabel").innerText = I18N.textLabel;
              document.getElementById("shareText").placeholder = I18N.placeholder;
              document.getElementById("sendBtn").innerText = I18N.send;
              document.getElementById("deviceSelect").innerHTML = '<option value="">' + I18N.loading + '</option>';
              let snackbarTimer;
              function showSnackbar(msg) {
                const sb = document.getElementById("snackbar");
                sb.innerText = msg;
                sb.className = "snackbar show";
                clearTimeout(snackbarTimer);
                snackbarTimer = setTimeout(() => { sb.className = "snackbar"; }, 3000);
              }
              async function loadDevices() {
                try {
                  const res = await fetch('/api/v1/web/devices');
                  const devices = await res.json();
                  const select = document.getElementById('deviceSelect');
                  select.innerHTML = '';
                  if (!devices || devices.length === 0) {
                    select.innerHTML = '<option value="">' + I18N.empty + '</option>';
                    return;
                  }
                  devices.forEach(d => {
                    const opt = document.createElement('option');
                    opt.value = d.deviceId;
                    opt.innerText = d.deviceName;
                    select.appendChild(opt);
                  });
                } catch (e) {
                  document.getElementById('deviceSelect').innerHTML = '<option value="">' + I18N.errorLoading + '</option>';
                }
              }
              async function sendClipboard() {
                const deviceId = document.getElementById('deviceSelect').value;
                const text = document.getElementById('shareText').value;
                if (!deviceId) { alert(I18N.selectDest); return; }
                if (!text.trim()) { alert(I18N.enterText); return; }
                showSnackbar(I18N.sending);
                try {
                  const res = await fetch('/api/v1/web/send-clipboard', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ targetDeviceId: deviceId, text: text })
                  });
                  const data = await res.json();
                  if (res.ok && data.status === 'ok') {
                    showSnackbar(I18N.receivedBy.replace('{name}', data.recipientDeviceName));
                    document.getElementById('shareText').value = '';
                  } else {
                    showSnackbar(data.message || I18N.failed);
                  }
                } catch (e) {
                  showSnackbar(I18N.errorSending.replace('{err}', e.message));
                }
              }
              loadDevices();
            </script>
            </body>
            </html>
            """.trimIndent()
        }
    }
}

/** Loopback is the splice address. It never grants a local-request shortcut. */
internal fun isSplicedLoopbackOrigin(raw: String): Boolean {
    var value = raw.trim().removePrefix("/").substringBefore('%').lowercase()
    if (value.startsWith("::ffff:")) {
        value = value.substringAfter("::ffff:")
    }
    if (value == "::1" || value.startsWith("[::1]") || value == "localhost") return true
    val host = if (value.startsWith("[")) {
        value.substringAfter("[").substringBefore("]")
    } else {
        value.substringBefore(':')
    }
    return host == "127.0.0.1" || host == "::1" || host == "localhost" || host == "0.0.0.0"
}
