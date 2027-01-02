import AppKit
import Foundation
import UniformTypeIdentifiers

public typealias FileApexBoolCallback = @convention(c) (Bool) -> Void
public typealias FileApexVoidCallback = @convention(c) () -> Void
public typealias FileApexClipboardCallback = @convention(c) (UnsafePointer<CChar>?) -> Void
public typealias FileApexTextCallback = @convention(c) (UnsafePointer<CChar>?) -> Void
public typealias FileApexFileDragCallback = @convention(c) (Int32, Double, Double, Int32) -> Void
public typealias FileApexDropEventCallback = @convention(c) (Int32, UnsafePointer<CChar>?) -> Void

private var popoverCallback: FileApexBoolCallback?
private var quitCallback: FileApexVoidCallback?
private var showMainWindowCallback: FileApexVoidCallback?
private var refreshDevicesCallback: FileApexVoidCallback?
private var openDropBoxCallback: FileApexTextCallback?
private var sendClipboardCallback: FileApexTextCallback?
private var checkBatteriesCallback: FileApexVoidCallback?
private var browseDeviceCallback: FileApexTextCallback?
private var postNoteCallback: FileApexTextCallback?
private var serviceSendFilesCallback: FileApexTextCallback?
private var fileDragCallback: FileApexFileDragCallback?
private var backgroundActivityToken: NSObjectProtocol?
private var clipboardCallback: FileApexClipboardCallback?
private var clipboardTimer: Timer?
private var lastPasteboardChangeCount = -1

/// Hop to AppKit main without blocking the caller. Never use main.sync from JNA:
/// Compose/AWT often runs on a different thread than NSThread.main, and sync then
/// stalls cold start for several seconds behind first-frame work.
private func onMainThread(_ block: @escaping () -> Void) {
    if Thread.isMainThread {
        block()
    } else {
        DispatchQueue.main.async(execute: block)
    }
}

/// For calls that return a value the caller reads right away: run on AppKit main and wait for it. A plain async hop
/// would return before the block ran, so a picker reported "cancelled" and the panel opened later, and a clipboard read
/// came back empty. Waits on a semaphore, not main.sync, so a busy main thread cannot stall the caller forever when a
/// timeout is given; the block writes only into Swift-owned captured variables, never into caller memory.
private func onMainThreadAndWait(timeout: TimeInterval?, _ block: @escaping () -> Void) -> Bool {
    if Thread.isMainThread {
        block()
        return true
    }
    let finished = DispatchSemaphore(value: 0)
    DispatchQueue.main.async {
        block()
        finished.signal()
    }
    guard let timeout else {
        finished.wait()
        return true
    }
    return finished.wait(timeout: .now() + timeout) == .success
}

private func wireTrayManagerCallbacks() {
    MacTrayManager.shared.onPopoverVisibilityChanged = { visible in
        popoverCallback?(visible)
    }
    MacTrayManager.shared.onQuitRequested = {
        quitCallback?()
    }
    MacTrayManager.shared.onShowMainWindow = {
        showMainWindowCallback?()
    }
    MacTrayManager.shared.onRefreshDevices = {
        refreshDevicesCallback?()
    }
    MacTrayManager.shared.onOpenDropBox = { deviceIds in
        let json = (try? JSONEncoder().encode(deviceIds)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"
        json.withCString { openDropBoxCallback?($0) }
    }
    MacTrayManager.shared.onSendClipboard = { deviceId in
        deviceId.withCString { sendClipboardCallback?($0) }
    }
    MacTrayManager.shared.onCheckBatteries = {
        checkBatteriesCallback?()
    }
    MacTrayManager.shared.onBrowseDevice = { deviceId in
        deviceId.withCString { browseDeviceCallback?($0) }
    }
    MacTrayManager.shared.onPostNote = { text in
        text.withCString { postNoteCallback?($0) }
    }
    MacServicesProvider.shared.onSendFiles = { paths in
        let json = (try? JSONEncoder().encode(paths)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"
        json.withCString { serviceSendFilesCallback?($0) }
    }
    MacServicesProvider.shared.onPostBulletinText = { text in
        text.withCString { postNoteCallback?($0) }
    }
}

@_cdecl("fileapex_tray_register_callbacks")
public func fileapex_tray_register_callbacks(
    popoverVisible: FileApexBoolCallback?,
    quit: FileApexVoidCallback?,
    showMainWindow: FileApexVoidCallback?
) {
    popoverCallback = popoverVisible
    quitCallback = quit
    showMainWindowCallback = showMainWindow

    onMainThread {
        wireTrayManagerCallbacks()
    }
}

@_cdecl("fileapex_tray_set_refresh_devices_callback")
public func fileapex_tray_set_refresh_devices_callback(_ callback: FileApexVoidCallback?) {
    refreshDevicesCallback = callback
    onMainThread {
        MacTrayManager.shared.onRefreshDevices = {
            refreshDevicesCallback?()
        }
    }
}

@_cdecl("fileapex_tray_set_send_clipboard_callback")
public func fileapex_tray_set_send_clipboard_callback(_ callback: FileApexTextCallback?) {
    sendClipboardCallback = callback
}

@_cdecl("fileapex_tray_set_check_batteries_callback")
public func fileapex_tray_set_check_batteries_callback(_ callback: FileApexVoidCallback?) {
    checkBatteriesCallback = callback
}

@_cdecl("fileapex_tray_set_browse_device_callback")
public func fileapex_tray_set_browse_device_callback(_ callback: FileApexTextCallback?) {
    browseDeviceCallback = callback
}

@_cdecl("fileapex_tray_set_post_note_callback")
public func fileapex_tray_set_post_note_callback(_ callback: FileApexTextCallback?) {
    postNoteCallback = callback
}

@_cdecl("fileapex_tray_set_service_send_files_callback")
public func fileapex_tray_set_service_send_files_callback(_ callback: FileApexTextCallback?) {
    serviceSendFilesCallback = callback
}

@_cdecl("fileapex_tray_set_menu_style")
public func fileapex_tray_set_menu_style(_ simple: Int32) {
    TrayDeviceBridge.shared.setSimpleMenu(simple != 0)
}

@_cdecl("fileapex_tray_set_checking_batteries")
public func fileapex_tray_set_checking_batteries(_ checking: Int32) {
    TrayDeviceBridge.shared.setCheckingBatteries(checking != 0)
}

/// The menu bar's Drop Files button: Kotlin opens the one Drop Files box with the chosen device ids (a JSON array).
@_cdecl("fileapex_tray_set_open_dropbox_callback")
public func fileapex_tray_set_open_dropbox_callback(_ callback: FileApexTextCallback?) {
    openDropBoxCallback = callback
}

@_cdecl("fileapex_tray_hide_main_window")
public func fileapex_tray_hide_main_window() {
    DispatchQueue.main.async {
        MacTrayManager.shared.hideMainWindow()
    }
}

@_cdecl("fileapex_tray_install_app_lifecycle")
public func fileapex_tray_install_app_lifecycle() {
    onMainThread {
        MacTrayManager.shared.installApplicationLifecycle()
    }
}

@_cdecl("fileapex_tray_request_app_terminate")
public func fileapex_tray_request_app_terminate() {
    onMainThread {
        MacApplicationLifecycle.shared.permitTerminateForQuit()
        NSApp.terminate(nil)
    }
}

@_cdecl("fileapex_tray_setup")
public func fileapex_tray_setup() {
    DispatchQueue.main.async {
        MacTrayManager.shared.ensureTrayInstalled()
        wireTrayManagerCallbacks()
        LocalNetworkProbe.start()
    }
}

@_cdecl("fileapex_tray_start_local_network_probe")
public func fileapex_tray_start_local_network_probe() {
    LocalNetworkProbe.start()
}

@_cdecl("fileapex_tray_set_app_icon_path")
public func fileapex_tray_set_app_icon_path(_ path: UnsafePointer<CChar>?) {
    guard let path else { return }
    let iconPath = String(cString: path)
    DispatchQueue.main.async {
        MacTrayManager.shared.setAppIconPath(iconPath)
    }
}

@_cdecl("fileapex_tray_bind_main_window")
public func fileapex_tray_bind_main_window(nsWindowPtr: Int64) {
    guard nsWindowPtr != 0,
          let raw = UnsafeRawPointer(bitPattern: UInt(truncatingIfNeeded: nsWindowPtr)) else {
        return
    }
    let nsWindow = Unmanaged<NSWindow>.fromOpaque(raw).takeUnretainedValue()
    DispatchQueue.main.async {
        MacTrayManager.shared.bindMainWindow(nsWindow)
    }
}

@_cdecl("fileapex_tray_update_devices")
public func fileapex_tray_update_devices(_ json: UnsafePointer<CChar>?) {
    guard let json else { return }
    let payload = String(cString: json)
    DispatchQueue.main.async {
        TrayDeviceBridge.shared.replaceDevices(from: payload)
    }
}

@_cdecl("fileapex_tray_set_copy")
public func fileapex_tray_set_copy(_ json: UnsafePointer<CChar>?) {
    guard let json else { return }
    let payload = String(cString: json)
    AppCopy.shared.apply(json: payload)
}

@_cdecl("fileapex_tray_show_main_window")
public func fileapex_tray_show_main_window() {
    DispatchQueue.main.async {
        MacTrayManager.shared.showMainWindow()
    }
}

@_cdecl("fileapex_tray_show_toast")
public func fileapex_tray_show_toast(_ message: UnsafePointer<CChar>?) {
    guard let message else { return }
    let text = String(cString: message)
    DispatchQueue.main.async {
        NSApp.showNativeToast(message: text)
    }
}

@_cdecl("fileapex_tray_begin_background_activity")
public func fileapex_tray_begin_background_activity() {
    DispatchQueue.main.async {
        if backgroundActivityToken != nil { return }
        backgroundActivityToken = ProcessInfo.processInfo.beginActivity(
            options: [.userInitiated, .idleSystemSleepDisabled],
            reason: "FileApex file transfer"
        )
    }
}

@_cdecl("fileapex_tray_end_background_activity")
public func fileapex_tray_end_background_activity() {
    DispatchQueue.main.async {
        if let token = backgroundActivityToken {
            ProcessInfo.processInfo.endActivity(token)
            backgroundActivityToken = nil
        }
    }
}

private var openPanelBusy = false

@_cdecl("fileapex_pick_open_file")
public func fileapex_pick_open_file(
    _ title: UnsafePointer<CChar>?,
    _ initialDir: UnsafePointer<CChar>?,
    _ outPath: UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>
) -> Int32 {
    var picked: String?
    var skipped = false
    _ = onMainThreadAndWait(timeout: nil) {
        if openPanelBusy {
            skipped = true
            return
        }
        openPanelBusy = true
        defer { openPanelBusy = false }
        NSApp.activate(ignoringOtherApps: true)
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        panel.resolvesAliases = true
        panel.canCreateDirectories = false
        panel.allowedContentTypes = [.item]
        panel.prompt = AppCopy.shared.t("open")
        if let title {
            panel.title = String(cString: title)
        }
        if let initialDir {
            let dir = URL(fileURLWithPath: String(cString: initialDir), isDirectory: true)
            if FileManager.default.fileExists(atPath: dir.path) {
                panel.directoryURL = dir
            }
        }
        let result = panel.runModal()
        if result == .OK {
            picked = panel.url?.path
        }
        let drainUntil = Date().addingTimeInterval(0.08)
        while NSApp.nextEvent(
            matching: [.leftMouseDown, .leftMouseUp, .rightMouseDown, .rightMouseUp],
            until: drainUntil,
            inMode: .default,
            dequeue: true
        ) != nil {}
    }
    if skipped {
        outPath.pointee = nil
        return 0
    }
    guard let path = picked else {
        outPath.pointee = nil
        return 0
    }
    let count = path.utf8.count + 1
    let buf = UnsafeMutablePointer<CChar>.allocate(capacity: count)
    path.withCString { src in
        buf.initialize(from: src, count: count)
    }
    outPath.pointee = buf
    return 1
}

private func currentPasteboardText() -> String? {
    let pasteboard = NSPasteboard.general
    if let text = pasteboard.string(forType: .string)?.trimmingCharacters(in: .whitespacesAndNewlines),
       !text.isEmpty {
        return text
    }
    if let urls = pasteboard.readObjects(forClasses: [NSURL.self], options: nil) as? [URL],
       let first = urls.first {
        return first.absoluteString
    }
    return nil
}

private func strdupClipboard(_ text: String) -> UnsafeMutablePointer<CChar> {
    let count = text.utf8.count + 1
    let buf = UnsafeMutablePointer<CChar>.allocate(capacity: count)
    text.withCString { src in
        buf.initialize(from: src, count: count)
    }
    return buf
}

@_cdecl("fileapex_clipboard_start_watch")
public func fileapex_clipboard_start_watch(_ callback: FileApexClipboardCallback?) {
    clipboardCallback = callback
    DispatchQueue.main.async {
        clipboardTimer?.invalidate()
        lastPasteboardChangeCount = NSPasteboard.general.changeCount
        let timer = Timer(timeInterval: 0.45, repeats: true) { _ in
            let count = NSPasteboard.general.changeCount
            guard count != lastPasteboardChangeCount else { return }
            lastPasteboardChangeCount = count
            guard let text = currentPasteboardText(), !text.isEmpty else { return }
            // JNA must not run on the AppKit/AWT main thread, that SIGABRTs the JVM.
            DispatchQueue.global(qos: .userInitiated).async {
                guard let callback = clipboardCallback else { return }
                text.withCString { ptr in
                    callback(ptr)
                }
            }
        }
        clipboardTimer = timer
        RunLoop.main.add(timer, forMode: .common)
    }
}

@_cdecl("fileapex_clipboard_note_applied")
public func fileapex_clipboard_note_applied() {
    onMainThread {
        lastPasteboardChangeCount = NSPasteboard.general.changeCount
    }
}

@_cdecl("fileapex_clipboard_stop_watch")
public func fileapex_clipboard_stop_watch() {
    DispatchQueue.main.async {
        clipboardTimer?.invalidate()
        clipboardTimer = nil
    }
    clipboardCallback = nil
}

/// The type names on the general pasteboard, one per line, so the shared policy can tell a password manager's clip from an ordinary one.
@_cdecl("fileapex_clipboard_read_types")
public func fileapex_clipboard_read_types(
    _ outText: UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>
) -> Int32 {
    var names: [String] = []
    _ = onMainThreadAndWait(timeout: 1.0) {
        names = NSPasteboard.general.types?.map { $0.rawValue } ?? []
    }
    guard !names.isEmpty else {
        outText.pointee = nil
        return 0
    }
    outText.pointee = strdupClipboard(names.joined(separator: "\n"))
    return 1
}

@_cdecl("fileapex_clipboard_read_text")
public func fileapex_clipboard_read_text(
    _ outText: UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>
) -> Int32 {
    var result: String?
    _ = onMainThreadAndWait(timeout: 1.0) {
        result = currentPasteboardText()
    }
    guard let text = result, !text.isEmpty else {
        outText.pointee = nil
        return 0
    }
    outText.pointee = strdupClipboard(text)
    return 1
}

/// Where a Drop Files item's file is now, found by its device and file number through /.vol, so a rename or a move
/// on the same volume is followed even when another file took the old name. Opened for events only: never blocks an
/// unmount and reads no content.
@_cdecl("fileapex_file_path_by_id")
public func fileapex_file_path_by_id(
    _ device: Int64,
    _ fileNumber: Int64,
    _ outPath: UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>
) -> Int32 {
    outPath.pointee = nil
    let fd = open("/.vol/\(device)/\(fileNumber)", O_EVTONLY)
    guard fd >= 0 else { return 0 }
    defer { close(fd) }
    var buffer = [CChar](repeating: 0, count: Int(MAXPATHLEN))
    guard fcntl(fd, F_GETPATH, &buffer) != -1 else { return 0 }
    outPath.pointee = strdup(buffer)
    return 1
}

@_cdecl("fileapex_tray_set_file_drag_callback")
public func fileapex_tray_set_file_drag_callback(_ callback: FileApexFileDragCallback?) {
    fileDragCallback = callback
    onMainThread {
        FileDragMonitor.shared.onFileDrag = { phase, pointer, shiftHeld in
            fileDragCallback?(phase.rawValue, pointer.x, pointer.y, shiftHeld ? 1 : 0)
        }
    }
}

/// Watches for file drags only while drag opening is on, so nothing listens when it is off.
@_cdecl("fileapex_tray_set_file_drag_watch")
public func fileapex_tray_set_file_drag_watch(_ enabled: Int32) {
    onMainThread {
        if enabled != 0 {
            FileDragMonitor.shared.start()
        } else {
            FileDragMonitor.shared.stop()
        }
    }
}

private func appKitWindow(_ pointer: Int64) -> NSWindow? {
    guard pointer != 0, let raw = UnsafeRawPointer(bitPattern: UInt(truncatingIfNeeded: pointer)) else { return nil }
    return Unmanaged<NSWindow>.fromOpaque(raw).takeUnretainedValue()
}

/// Makes the Drop Files window float over other apps' windows on every Space and beside full-screen apps.
/// AWT's always-on-top alone stays on one Space and hides with the app.
@_cdecl("fileapex_tray_float_window")
public func fileapex_tray_float_window(_ nsWindowPtr: Int64) {
    guard let window = appKitWindow(nsWindowPtr) else { return }
    onMainThread {
        window.level = .floating
        window.hidesOnDeactivate = false
        window.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
    }
}

/// Lets the Drop Files window take promised files (Photos, Mail) into [holdingRoot]. Adding it twice does nothing.
@_cdecl("fileapex_drop_promises_attach")
public func fileapex_drop_promises_attach(
    _ nsWindowPtr: Int64,
    _ holdingRoot: UnsafePointer<CChar>?,
    _ callback: FileApexDropEventCallback?
) {
    guard let window = appKitWindow(nsWindowPtr), let holdingRoot, let callback else { return }
    let root = URL(fileURLWithPath: String(cString: holdingRoot), isDirectory: true)
    onMainThread {
        guard let content = window.contentView, !content.subviews.contains(where: { $0 is DropPromiseView }) else { return }
        let view = DropPromiseView(holdingRoot: root, onEvent: callback)
        view.frame = content.bounds
        content.addSubview(view, positioned: .above, relativeTo: nil)
    }
}

/// Shows the Drop Files window, taking focus only when [activate] (opened from the menu bar), or hides it.
@_cdecl("fileapex_tray_order_window")
public func fileapex_tray_order_window(_ nsWindowPtr: Int64, _ front: Int32, _ activate: Int32) {
    guard let window = appKitWindow(nsWindowPtr) else { return }
    onMainThread {
        if front == 0 {
            window.orderOut(nil)
        } else if activate != 0 {
            NSApp.activate(ignoringOtherApps: true)
            window.makeKeyAndOrderFront(nil)
        } else {
            window.orderFrontRegardless()
        }
    }
}
