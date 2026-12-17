package com.fileapex.platform

import com.fileapex.network.PeerHttpHeaders
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.fileapex.network.PeerBoundHttpResponse
import java.io.File
import java.util.concurrent.Executors

/**
 * JNA loader for `libFileApexTray.dylib` (NSStatusItem + NSPopover + SwiftUI tray).
 * Loads and invokes native code **only on macOS**; all entry points no-op elsewhere.
 */
object DesktopMacTrayBridge {
    @Volatile
    internal var native: FileApexTrayNative? = null

    // Strong refs, JNA discards unretained callback proxies and native calls become no-ops.
    @Volatile
    private var popoverCallback: PopoverCallback? = null
    @Volatile
    private var quitCallback: QuitCallback? = null
    @Volatile
    private var showMainWindowCallback: ShowMainWindowCallback? = null
    @Volatile
    private var refreshDevicesCallback: VoidTrayCallback? = null
    @Volatile
    private var openDropBoxCallback: TextTrayCallback? = null
    private var sendClipboardCallback: TextTrayCallback? = null
    private var checkBatteriesCallback: VoidTrayCallback? = null
    private var browseDeviceCallback: TextTrayCallback? = null
    private var postNoteCallback: TextTrayCallback? = null
    @Volatile
    private var lanPeerCallback: LanPeerCallback? = null
    @Volatile
    private var lanPeerListener: ((String, Int, String?) -> Unit)? = null
    @Volatile
    private var clipboardCallback: ClipboardTextCallback? = null
    @Volatile
    private var dropPromiseCallback: DropPromiseCallback? = null
    private val clipboardCallbackExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "fileapex-clipboard-native").apply { isDaemon = true }
    }

    val isLoaded: Boolean
        get() = DesktopPlatformPaths.isMacOs() && native != null

    fun preload() {
        if (!DesktopPlatformPaths.isMacOs()) return
        Thread({ load() }, "FileApex-TrayPreload").apply {
            isDaemon = true
            start()
        }
    }

    @Synchronized
    fun load(): Boolean {
        if (!DesktopPlatformPaths.isMacOs()) return false
        native?.let { return true }
        val dylib = resolveDylib() ?: run {
            println("DesktopMacTrayBridge: libFileApexTray.dylib not found")
            return false
        }
        // Native.load only, never call AppKit here. fileapex_tray_install_app_lifecycle
        // uses DispatchQueue.main.sync; invoking that from a background preload/IO thread
        // stalls behind Compose's first frames (~6s+) and made Mac cold start feel broken.
        return com.fileapex.util.cancellableCatching("DesktopMacTrayBridge load") {
            val lib = Native.load(dylib.absolutePath, FileApexTrayNative::class.java)
            // Published only after the TLS identity and route table are in the native client; a request
            // that got there first would be sent as plain HTTP to a pinned peer.
            installLanTls(lib)
            native = lib
            println("DesktopMacTrayBridge: loaded ${dylib.name}")
            true
        }.getOrElse { error ->
            println("DesktopMacTrayBridge: load failed :: ${error.message}")
            false
        }
    }

    /**
     * The native client dials pinned peers over TLS itself. It gets this device's identity once and the
     * peer table on every roster change. Without the identity it refuses to talk to a pinned peer.
     */
    private fun installLanTls(lib: FileApexTrayNative) {
        pushLanTlsIdentity(lib)
        com.fileapex.security.tls.TlsIdentityRenewal.afterRenewal += { pushLanTlsIdentity(lib) }
        com.fileapex.security.tls.PeerTlsRoutes.onChange = { pushLanTlsRoutes(lib, it) }
        pushLanTlsRoutes(lib, com.fileapex.security.tls.PeerTlsRoutes.snapshot())
    }

    private fun pushLanTlsIdentity(lib: FileApexTrayNative) {
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge pushLanTlsIdentity") {
            val identity = com.fileapex.security.tls.DesktopTlsIdentity.store().getOrCreate()
            val password = java.util.UUID.randomUUID().toString()
            val p12 = com.fileapex.security.tls.TlsPkcs12.export(identity, password.toCharArray())
            val memory = Memory(p12.size.toLong()).also { it.write(0, p12, 0, p12.size) }
            val rc = lib.fileapex_lan_tls_set_identity(memory, p12.size, password)
            if (rc != 0) println("DesktopMacTrayBridge: native TLS identity rejected")
        }.onFailure { error ->
            println("DesktopMacTrayBridge: native TLS identity unavailable :: ${error.message}")
        }
    }

    /** The native client refused a pinned peer; if it saw a different key, ask the user about it. */
    internal fun reportNativeTlsMismatch(url: String) {
        val lib = native ?: return
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge reportNativeTlsMismatch") {
            val uri = java.net.URI(url)
            val host = uri.host ?: return
            val port = uri.port
            val route = com.fileapex.security.tls.PeerTlsRoutes.lookup(host, port) ?: return
            val buffer = Memory(128)
            if (lib.fileapex_lan_tls_take_mismatch(host, port, buffer, 128) != 0) return
            val pin = buffer.getString(0).lowercase()
            if (pin.length != 64) return
            com.fileapex.security.tls.PeerTlsStatus.keyChangeObserved(route.deviceId, pin, route.tlsPort)
        }
    }

    private fun pushLanTlsRoutes(lib: FileApexTrayNative, entries: List<com.fileapex.security.tls.PeerTlsEndpoint>) {
        val json = entries.joinToString(prefix = "[", postfix = "]", separator = ",") { entry ->
            val pins = entry.route.pins.joinToString(prefix = "[", postfix = "]", separator = ",") { "\"$it\"" }
            "{\"host\":\"${entry.host}\",\"port\":${entry.httpPort},\"tlsPort\":${entry.route.tlsPort},\"pins\":$pins}"
        }
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge pushLanTlsRoutes") { lib.fileapex_lan_tls_set_routes(json) }
            .onFailure { println("DesktopMacTrayBridge: native TLS routes failed :: ${it.message}") }
    }

    fun startLocalNetworkProbe() {
        if (!DesktopPlatformPaths.isMacOs()) return
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge startLocalNetworkProbe") { native?.fileapex_tray_start_local_network_probe() }
    }

    fun installAppLifecycle() {
        if (!DesktopPlatformPaths.isMacOs()) return
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge installAppLifecycle") { native?.fileapex_tray_install_app_lifecycle() }
    }

    fun requestAppTerminate() {
        if (!DesktopPlatformPaths.isMacOs()) return
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge requestAppTerminate") { native?.fileapex_tray_request_app_terminate() }
    }

    /**
     * Native Bonjour resolve, Finder/Dock Local Network permission applies here, not to Java sockets.
     */
    fun setLanPeerDiscoveredListener(listener: ((host: String, port: Int, serviceName: String?) -> Unit)?) {
        if (!DesktopPlatformPaths.isMacOs()) return
        lanPeerListener = listener
        if (listener == null) {
            com.fileapex.util.cancellableCatching("DesktopMacTrayBridge setLanPeerDiscoveredListener") { native?.fileapex_lan_set_peer_callback(null) }
            lanPeerCallback = null
            return
        }
        val lib = native ?: return
        val callback = LanPeerCallback { hostPtr, port, namePtr ->
            val host = hostPtr?.getString(0).orEmpty()
            val name = namePtr?.getString(0)
            if (host.isNotBlank() && port > 0) {
                lanPeerListener?.invoke(host, port, name)
            }
        }
        lanPeerCallback = callback
        lib.fileapex_lan_set_peer_callback(callback)
    }

    fun lanHttp(
        method: String,
        url: String,
        contentType: String?,
        body: ByteArray?,
        timeoutMs: Long
    ): PeerBoundHttpResponse? {
        val lib = native ?: return null
        val status = IntByReference()
        val bodyPtr = PointerByReference()
        val bodyLen = IntByReference()
        val headersPtr = PointerByReference()
        val headersLen = IntByReference()
        val bodyMem = body?.takeIf { it.isNotEmpty() }?.let { bytes ->
            Memory(bytes.size.toLong()).also { memory -> memory.write(0, bytes, 0, bytes.size) }
        }
        val rc = com.fileapex.util.cancellableCatching("DesktopMacTrayBridge lanHttp") {
            lib.fileapex_lan_http_execute_headers(
                method,
                url,
                contentType,
                bodyMem,
                body?.size ?: 0,
                timeoutMs.coerceIn(250L, 600_000L).toInt(),
                status,
                bodyPtr,
                bodyLen,
                headersPtr,
                headersLen
            )
        }.getOrElse { error ->
            println("DesktopMacLanHttp: $method $url failed - ${error.message}")
            return null
        }
        if (rc != 0) {
            reportNativeTlsMismatch(url)
            return null
        }
        return readNativeHttp(lib, status, bodyPtr, bodyLen, headersPtr, headersLen)
    }

    fun lanHttpUploadFile(
        url: String,
        contentType: String?,
        filePath: String,
        offsetBytes: Long = 0L,
        lengthBytes: Long = -1L,
        timeoutMs: Long,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null
    ): PeerBoundHttpResponse? {
        val lib = native ?: return null
        val status = IntByReference()
        val bodyPtr = PointerByReference()
        val bodyLen = IntByReference()
        val progressCallback = onProgress?.let { callback ->
            UploadProgressCallback { sentBytes, totalBytes ->
                callback(sentBytes, totalBytes)
            }
        }
        val timeout = timeoutMs.coerceIn(250L, 600_000L).toInt()
        val rc = com.fileapex.util.cancellableCatching("DesktopMacTrayBridge lanHttpUploadFile") {
            if (lengthBytes >= 0L) {
                lib.fileapex_lan_http_upload_file_range(
                    url,
                    contentType,
                    filePath,
                    offsetBytes,
                    lengthBytes,
                    timeout,
                    progressCallback,
                    status,
                    bodyPtr,
                    bodyLen
                )
            } else {
                lib.fileapex_lan_http_upload_file(
                    url,
                    contentType,
                    filePath,
                    offsetBytes,
                    timeout,
                    progressCallback,
                    status,
                    bodyPtr,
                    bodyLen
                )
            }
        }.getOrElse { error ->
            println("DesktopMacLanHttp: upload $url failed - ${error.message}")
            return null
        }
        if (rc != 0) {
            reportNativeTlsMismatch(url)
            return null
        }
        return readNativeHttp(lib, status, bodyPtr, bodyLen)
    }

    fun lanHttpDownloadFile(
        url: String,
        destinationPath: String,
        timeoutMs: Long
    ): Int? {
        val lib = native ?: return null
        val status = IntByReference()
        val rc = com.fileapex.util.cancellableCatching("DesktopMacTrayBridge lanHttpDownloadFile") {
            lib.fileapex_lan_http_download_file(
                url,
                destinationPath,
                timeoutMs.coerceIn(250L, 600_000L).toInt(),
                status
            )
        }.getOrElse { error ->
            println("DesktopMacLanHttp: download $url failed - ${error.message}")
            return null
        }
        if (rc != 0) {
            reportNativeTlsMismatch(url)
            return null
        }
        val code = status.value
        return code.takeIf { it > 0 }
    }

    private fun readNativeHttp(
        lib: FileApexTrayNative,
        status: IntByReference,
        bodyPtr: PointerByReference,
        bodyLen: IntByReference,
        headersPtr: PointerByReference? = null,
        headersLen: IntByReference? = null
    ): PeerBoundHttpResponse? {
        val code = status.value
        if (code <= 0) return null
        val text = takeNativeText(lib, bodyPtr, bodyLen).trim()
        val headers = if (headersPtr != null && headersLen != null) PeerHttpHeaders.parseLines(takeNativeText(lib, headersPtr, headersLen)) else emptyMap()
        return PeerBoundHttpResponse(statusCode = code, body = text, headers = headers)
    }

    private fun takeNativeText(lib: FileApexTrayNative, ptr: PointerByReference, len: IntByReference): String {
        val pointer = ptr.value
        return try {
            val length = len.value.coerceAtLeast(0)
            if (pointer == null || length <= 0) "" else String(pointer.getByteArray(0, length), Charsets.UTF_8)
        } finally {
            if (pointer != null) com.fileapex.util.cancellableCatching("DesktopMacTrayBridge takeNativeText") { lib.fileapex_lan_http_free(pointer) }
        }
    }

    fun registerCallbacks(
        onPopoverVisible: (Boolean) -> Unit,
        onRefreshDevices: () -> Unit,
        onOpenDropBox: (deviceIdsJson: String) -> Unit,
        onSendClipboard: (deviceId: String) -> Unit,
        onBrowseDevice: (deviceId: String) -> Unit,
        onPostNote: (text: String) -> Unit,
        onCheckBatteries: () -> Unit,
        onQuit: () -> Unit,
        onShowMainWindow: () -> Unit
    ) {
        if (!DesktopPlatformPaths.isMacOs()) return
        val lib = native ?: return
        popoverCallback = PopoverCallback { visible -> onPopoverVisible(visible) }
        quitCallback = QuitCallback { onQuit() }
        showMainWindowCallback = ShowMainWindowCallback { onShowMainWindow() }
        refreshDevicesCallback = VoidTrayCallback { onRefreshDevices() }
        openDropBoxCallback = TextTrayCallback { ids -> onOpenDropBox(ids?.getString(0).orEmpty()) }
        sendClipboardCallback = TextTrayCallback { deviceId ->
            val id = deviceId?.getString(0).orEmpty()
            if (id.isNotBlank()) onSendClipboard(id)
        }
        checkBatteriesCallback = VoidTrayCallback { onCheckBatteries() }
        browseDeviceCallback = TextTrayCallback { deviceId ->
            val id = deviceId?.getString(0).orEmpty()
            if (id.isNotBlank()) onBrowseDevice(id)
        }
        postNoteCallback = TextTrayCallback { text -> onPostNote(text?.getString(0).orEmpty()) }

        lib.fileapex_tray_register_callbacks(
            popoverCallback,
            quitCallback,
            showMainWindowCallback
        )
        lib.fileapex_tray_set_refresh_devices_callback(refreshDevicesCallback)
        lib.fileapex_tray_set_open_dropbox_callback(openDropBoxCallback)
        lib.fileapex_tray_set_send_clipboard_callback(sendClipboardCallback)
        lib.fileapex_tray_set_check_batteries_callback(checkBatteriesCallback)
        lib.fileapex_tray_set_browse_device_callback(browseDeviceCallback)
        lib.fileapex_tray_set_post_note_callback(postNoteCallback)
    }

    fun setup() {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_setup()
        resolveAppIconPath()?.let { path ->
            native?.fileapex_tray_set_app_icon_path(path)
        }
    }

    fun bindMainWindow(nsWindowPtr: Long) {
        if (!DesktopPlatformPaths.isMacOs() || nsWindowPtr == 0L) return
        native?.fileapex_tray_bind_main_window(nsWindowPtr)
    }

    fun hasNativeOpenPanel(): Boolean {
        if (!DesktopPlatformPaths.isMacOs()) return false
        if (native == null) load()
        return native != null
    }

    fun pickOpenFile(title: String, initialDirectory: String?): String? {
        if (!DesktopPlatformPaths.isMacOs()) return null
        if (java.awt.EventQueue.isDispatchThread()) {
            println("DesktopMacTrayBridge: refusing NSOpenPanel on AWT main")
            return null
        }
        if (native == null) load()
        val lib = native ?: return null
        val outPath = PointerByReference()
        val ok = com.fileapex.util.cancellableCatching("DesktopMacTrayBridge pickOpenFile") {
            lib.fileapex_pick_open_file(title, initialDirectory, outPath)
        }.getOrElse { error ->
            println("DesktopMacTrayBridge: NSOpenPanel failed :: ${error.message}")
            0
        }
        if (ok == 0) return null
        val pointer = outPath.value ?: return null
        return try {
            pointer.getString(0)
        } finally {
            lib.fileapex_lan_http_free(pointer)
        }
    }

    fun hideMainWindow() {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_hide_main_window()
    }

    fun updateDevices(json: String) {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_update_devices(json)
    }

    fun setCopyJson(json: String) {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_set_copy(json)
    }

    fun showMainWindow() {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_show_main_window()
    }

    fun setCheckingBatteries(checking: Boolean) {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_set_checking_batteries(checking.toNativeFlag())
    }

    fun showToast(message: String) {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_show_toast(message)
    }

    fun beginBackgroundActivity() {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_begin_background_activity()
    }

    fun endBackgroundActivity() {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_tray_end_background_activity()
    }

    /** Lets the Drop Files window float on every Space; call once after its first show. */
    fun setTrayMenuStyle(style: com.fileapex.data.settings.TrayMenuStyle) {
        native?.fileapex_tray_set_menu_style((style == com.fileapex.data.settings.TrayMenuStyle.Simple).toNativeFlag())
    }

    fun floatDropFilesWindow(window: java.awt.Window) {
        val pointer = DesktopMacNativeWindow.appKitWindowPointer(window) ?: return
        native?.fileapex_tray_float_window(pointer)
    }

    fun orderDropFilesWindow(window: java.awt.Window, front: Boolean, activate: Boolean) {
        val pointer = DesktopMacNativeWindow.appKitWindowPointer(window) ?: return
        native?.fileapex_tray_order_window(pointer, front.toNativeFlag(), activate.toNativeFlag())
    }

    /**
     * Lets the Drop Files window take promised files (Photos, Mail) into [holdingRoot]: [onDragOver] while such a
     * drag is over it, [onFile] with each file once it landed, [onFailed] for one that could not be received.
     * The callbacks run on a native thread.
     */
    fun attachDropPromises(
        window: java.awt.Window,
        holdingRoot: File,
        onDragOver: (Boolean) -> Unit,
        onFile: (String) -> Unit,
        onFailed: () -> Unit
    ) {
        val pointer = DesktopMacNativeWindow.appKitWindowPointer(window) ?: return
        val lib = native ?: return
        val callback = dropPromiseCallback ?: DropPromiseCallback { event, path ->
            when (event) {
                0 -> onDragOver(true)
                1 -> onDragOver(false)
                2 -> path?.getString(0)?.takeIf { it.isNotBlank() }?.let(onFile)
                3 -> onFailed()
            }
        }.also { dropPromiseCallback = it }
        lib.fileapex_drop_promises_attach(pointer, holdingRoot.path, callback)
    }

    fun startClipboardWatch(onText: (String) -> Unit): Boolean {
        if (!DesktopPlatformPaths.isMacOs()) return false
        if (native == null) load()
        val lib = native ?: return false
        val callback = ClipboardTextCallback { pointer ->
            val text = com.fileapex.util.cancellableCatching("DesktopMacTrayBridge startClipboardWatch") { pointer?.getString(0).orEmpty() }.getOrDefault("")
            if (text.isBlank()) return@ClipboardTextCallback
            clipboardCallbackExecutor.execute {
                com.fileapex.util.cancellableCatching("DesktopMacTrayBridge startClipboardWatch 2") { onText(text) }
            }
        }
        clipboardCallback = callback
        return com.fileapex.util.cancellableCatching("DesktopMacTrayBridge startClipboardWatch 3") {
            lib.fileapex_clipboard_start_watch(callback)
            true
        }.getOrElse { error ->
            println("DesktopMacTrayBridge: clipboard watch unavailable - ${error.message}")
            clipboardCallback = null
            false
        }
    }

    fun cancelLanTransfers() {
        if (!DesktopPlatformPaths.isMacOs()) return
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge cancelLanTransfers") { native?.fileapex_lan_http_cancel_transfers() }
    }

    fun noteClipboardApplied() {
        if (!DesktopPlatformPaths.isMacOs()) return
        com.fileapex.util.cancellableCatching("DesktopMacTrayBridge noteClipboardApplied") { native?.fileapex_clipboard_note_applied() }
    }

    fun stopClipboardWatch() {
        if (!DesktopPlatformPaths.isMacOs()) return
        native?.fileapex_clipboard_stop_watch()
        clipboardCallback = null
    }

    fun readClipboardText(): String? = readNativeText { lib, out -> lib.fileapex_clipboard_read_text(out) }

    /** Where the file with this [device] and [fileNumber] is now, or null when it is gone. Reads the disk: never on the UI thread. */
    fun filePathById(device: Long, fileNumber: Long): String? =
        readNativeText { lib, out -> lib.fileapex_file_path_by_id(device, fileNumber, out) }

    /** Runs a native call that answers with text the library allocated, and frees it. */
    private fun readNativeText(call: (FileApexTrayNative, PointerByReference) -> Int): String? {
        if (!DesktopPlatformPaths.isMacOs()) return null
        if (native == null) load()
        val lib = native ?: return null
        val outText = PointerByReference()
        val ok = com.fileapex.util.cancellableCatching("DesktopMacTrayBridge native text") { call(lib, outText) }.getOrDefault(0)
        val pointer = outText.value ?: return null
        return try {
            if (ok == 0) null else pointer.getString(0)?.takeIf { it.isNotBlank() }
        } finally {
            lib.fileapex_lan_http_free(pointer)
        }
    }

    internal fun resolveDylib(): File? {
        val fromBundle = resolveRunningAppBundle()?.let { bundle ->
            File(bundle, "Contents/Frameworks/libFileApexTray.dylib").takeIf { it.isFile }
        }
        if (fromBundle != null) return fromBundle

        val devTree = File(System.getProperty("user.dir"), "macos/build/Tray/libFileApexTray.dylib")
        if (devTree.isFile) return devTree

        val parentDev = File(System.getProperty("user.dir")).parentFile
            ?.resolve("macos/build/Tray/libFileApexTray.dylib")
            ?.takeIf { it.isFile }
        return parentDev
    }

    private fun resolveAppIconPath(): String? {
        val fromBundle = resolveRunningAppBundle()?.let { bundle ->
            File(bundle, "Contents/Resources/FileApex.icns")
                .takeIf { it.isFile }
                ?.absolutePath
        }
        if (fromBundle != null) return fromBundle

        val userDir = File(System.getProperty("user.dir"))
        val candidatePaths = listOf(
            File(userDir, "composeApp/icons/FileApex.icns"),
            File(userDir, "icons/FileApex.icns"),
            File(userDir.parentFile, "composeApp/icons/FileApex.icns")
        )
        return candidatePaths.firstOrNull { it.isFile }?.absolutePath
    }

    private fun resolveRunningAppBundle(): File? {
        val resourcesDir = System.getProperty("compose.application.resources.dir")
        if (!resourcesDir.isNullOrBlank()) {
            var resCursor: File? = File(resourcesDir)
            repeat(6) {
                val current = resCursor ?: return@repeat
                if (current.name.endsWith(".app")) return current
                resCursor = current.parentFile
            }
        }
        val command = ProcessHandle.current().info().command().orElse(null)
        if (!command.isNullOrBlank()) {
            var cursor: File? = File(command).canonicalFile.parentFile
            repeat(10) {
                val current = cursor ?: return@repeat
                if (current.name.endsWith(".app")) return current
                cursor = current.parentFile
            }
        }
        val userDir = File(System.getProperty("user.dir"))
        var dirCursor: File? = userDir
        repeat(10) {
            val current = dirCursor ?: return@repeat
            if (current.name.endsWith(".app")) return current
            dirCursor = current.parentFile
        }
        return null
    }
}
