import AppKit
import FinderSync
import Foundation

/// Top-level "FileApex >" right-click submenu in Finder (works in both Developer ID and self-signed builds).
@objc(FileApexFinderMenu)
final class FileApexFinderMenu: FIFinderSync {
    private let targets = FinderMenuTargets()
    private let lock = NSLock()
    private var cachedDevices: [FileApexLocalApi.DeviceRow] = []
    private var lastRefresh: Date = .distantPast

    override init() {
        super.init()
        FIFinderSyncController.default().directoryURLs = [URL(fileURLWithPath: "/")]
        refreshDevicesAsync(force: true)
    }

    override func menu(for menuKind: FIMenuKind) -> NSMenu? {
        guard menuKind == .contextualMenuForItems || menuKind == .contextualMenuForContainer else {
            return nil
        }
        var devices = snapshotDevices()
        if devices.isEmpty {
            devices = fetchDevicesQuickly()
        } else {
            refreshDevicesAsync(force: false)
        }

        let rootMenu = NSMenu(title: "")
        let submenu = NSMenu(title: "FileApex")

        if !devices.isEmpty {
            let sorted = devices.sorted { lhs, rhs in
                if lhs.ready != rhs.ready { return lhs.ready && !rhs.ready }
                return lhs.deviceName.localizedCaseInsensitiveCompare(rhs.deviceName) == .orderedAscending
            }
            for device in sorted {
                let title = device.ready ? "Send to \(device.deviceName)" : "Send to \(device.deviceName) (offline)"
                let item = NSMenuItem(
                    title: title,
                    action: #selector(sendToSpecificDevice(_:)),
                    keyEquivalent: ""
                )
                item.target = self
                item.tag = targets.tag(for: device.deviceId)
                item.image = NSImage(
                    systemSymbolName: device.ready ? "paperplane.fill" : "clock",
                    accessibilityDescription: nil
                )
                submenu.addItem(item)
            }
            submenu.addItem(NSMenuItem.separator())
        }

        let sendItem = NSMenuItem(
            title: "Send with FileApex...",
            action: #selector(sendWithFileApex(_:)),
            keyEquivalent: ""
        )
        sendItem.target = self
        sendItem.image = NSImage(systemSymbolName: "square.and.arrow.up", accessibilityDescription: nil)
        submenu.addItem(sendItem)

        let bulletinItem = NSMenuItem(
            title: "Post to Bulletin Board",
            action: #selector(postToBulletinBoard(_:)),
            keyEquivalent: ""
        )
        bulletinItem.target = self
        bulletinItem.image = NSImage(systemSymbolName: "pin", accessibilityDescription: nil)
        submenu.addItem(bulletinItem)

        submenu.addItem(NSMenuItem.separator())

        let openItem = NSMenuItem(
            title: "Open FileApex",
            action: #selector(openFileApex(_:)),
            keyEquivalent: ""
        )
        openItem.target = self
        openItem.image = NSImage(systemSymbolName: "arrow.up.forward.app", accessibilityDescription: nil)
        submenu.addItem(openItem)

        let parentItem = NSMenuItem(title: "FileApex", action: nil, keyEquivalent: "")
        parentItem.image = NSImage(systemSymbolName: "arrow.left.arrow.right.circle", accessibilityDescription: nil)
        parentItem.submenu = submenu
        rootMenu.addItem(parentItem)
        return rootMenu
    }

    private func selectedFileURLs() -> [URL] {
        let controller = FIFinderSyncController.default()
        if let items = controller.selectedItemURLs(), !items.isEmpty {
            return items
        }
        if let target = controller.targetedURL() {
            return [target]
        }
        return []
    }

    /// Paths of the selected files. The app checks and reads them; this sandboxed extension has no grant to look at them.
    private func selectedFilePaths() -> [String] {
        selectedFileURLs().filter { $0.isFileURL && !$0.hasDirectoryPath }.map(\.path)
    }

    @objc private func sendToSpecificDevice(_ sender: NSMenuItem) {
        guard let deviceId = targets.deviceId(forTag: sender.tag) else {
            showFailure(AppCopy.shared.t("send_failed"))
            return
        }
        submitSelection { try await FileApexLocalApi.send(paths: $0, deviceIds: [deviceId]) }
    }

    @objc private func sendWithFileApex(_ sender: Any?) {
        let urls = selectedFileURLs()
        guard !urls.isEmpty else {
            openFileApex(sender)
            return
        }
        guard let appURL = NSWorkspace.shared.urlForApplication(withBundleIdentifier: FileApexPaths.mainBundleId) else {
            return
        }
        let config = NSWorkspace.OpenConfiguration()
        config.activates = true
        NSWorkspace.shared.open(urls, withApplicationAt: appURL, configuration: config, completionHandler: nil)
    }

    @objc private func postToBulletinBoard(_ sender: Any?) {
        submitSelection { try await FileApexLocalApi.postBulletin(text: "", paths: $0) }
    }

    private func submitSelection(_ submit: @escaping ([String]) async throws -> FileApexLocalApi.Reply) {
        let paths = selectedFilePaths()
        guard !paths.isEmpty else {
            showFailure(AppCopy.shared.t("handoff_no_files"))
            return
        }
        Task {
            do {
                let reply = try await submit(paths)
                if !reply.ok {
                    showFailure(reply.message.isEmpty ? AppCopy.shared.t("send_failed") : reply.message)
                }
            } catch {
                showFailure(error.localizedDescription)
            }
        }
    }

    private func showFailure(_ message: String) {
        NSLog("FileApexFinderMenu: \(message)")
        DispatchQueue.main.async {
            let alert = NSAlert()
            alert.alertStyle = .warning
            alert.messageText = "FileApex"
            alert.informativeText = message
            NSApplication.shared.activate(ignoringOtherApps: true)
            alert.runModal()
        }
    }

    @objc private func openFileApex(_ sender: Any?) {
        guard let appURL = NSWorkspace.shared.urlForApplication(withBundleIdentifier: FileApexPaths.mainBundleId) else {
            return
        }
        let config = NSWorkspace.OpenConfiguration()
        config.activates = true
        NSWorkspace.shared.openApplication(at: appURL, configuration: config, completionHandler: nil)
    }

    private func snapshotDevices() -> [FileApexLocalApi.DeviceRow] {
        lock.withLock { cachedDevices }
    }

    private func storeDevices(_ rows: [FileApexLocalApi.DeviceRow]) {
        lock.withLock { cachedDevices = rows }
    }

    /// Bounded synchronous fallback for the very first right-click before the background refresh completes.
    private func fetchDevicesQuickly() -> [FileApexLocalApi.DeviceRow] {
        guard let endpoint = FileApexLocalApi.readEndpoint(),
              let url = URL(string: "http://127.0.0.1:\(endpoint.port)/api/v1/local/devices") else {
            return []
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.timeoutInterval = 0.35
        request.cachePolicy = .reloadIgnoringLocalCacheData
        request.setValue(endpoint.token, forHTTPHeaderField: FileApexLocalApi.tokenHeader)

        let semaphore = DispatchSemaphore(value: 0)
        let box = LockedDeviceBox()
        let task = URLSession.shared.dataTask(with: request) { data, response, _ in
            if (response as? HTTPURLResponse)?.statusCode == 200,
               let data,
               let rows = try? JSONDecoder().decode([FileApexLocalApi.DeviceRow].self, from: data) {
                box.set(rows)
            }
            semaphore.signal()
        }
        task.resume()
        _ = semaphore.wait(timeout: .now() + 0.35)
        let rows = box.get()
        if !rows.isEmpty {
            storeDevices(rows)
        }
        return rows
    }

    private func refreshDevicesAsync(force: Bool) {
        let shouldRefresh = lock.withLock { () -> Bool in
            let needed = force || Date().timeIntervalSince(lastRefresh) > 5
            if needed { lastRefresh = Date() }
            return needed
        }
        guard shouldRefresh else { return }

        Task {
            let rows = (try? await FileApexLocalApi.allDevices(openingTheAppIfNeeded: false)) ?? []
            self.storeDevices(rows)
        }
    }
}

private final class LockedDeviceBox: @unchecked Sendable {
    private let lock = NSLock()
    private var rows: [FileApexLocalApi.DeviceRow] = []
    func set(_ value: [FileApexLocalApi.DeviceRow]) { lock.withLock { rows = value } }
    func get() -> [FileApexLocalApi.DeviceRow] { lock.withLock { rows } }
}
