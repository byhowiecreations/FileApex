import UIKit
import UniformTypeIdentifiers
import FileApexIos

/// The FileApex share sheet: lists the paired devices, sends the shared files to the chosen one from inside the sheet, and shows progress.
final class ShareViewController: UIViewController, UITableViewDataSource, UITableViewDelegate {
    private static let appGroup = "group.com.fileapex.ios"
    private let table = UITableView(frame: .zero, style: .insetGrouped)
    private let status = UILabel()
    private let progress = UIProgressView(progressViewStyle: .bar)
    private let bar = UINavigationBar()
    private var devices: [ShareDevice] = []
    private var stagingFolder: URL?
    private var staged: [String] = []
    private var stagingFailed = false
    private let staging = DispatchGroup()
    private var chosen = false
    private var handle: ShareSendHandle?
    private var finished = false
    private var dismissed = false
    private var missing = 0

    override func viewDidLoad() {
        super.viewDidLoad()
        ShareExtensionEntry.shared.start()
        view.backgroundColor = .systemGroupedBackground
        bar.translatesAutoresizingMaskIntoConstraints = false
        showBar(button: UIBarButtonItem(barButtonSystemItem: .cancel, target: self, action: #selector(cancel)))
        status.numberOfLines = 0
        status.textAlignment = .center
        status.font = .preferredFont(forTextStyle: .subheadline)
        status.textColor = .secondaryLabel
        status.translatesAutoresizingMaskIntoConstraints = false
        progress.translatesAutoresizingMaskIntoConstraints = false
        progress.isHidden = true
        table.dataSource = self
        table.delegate = self
        table.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(bar)
        view.addSubview(table)
        view.addSubview(progress)
        view.addSubview(status)
        NSLayoutConstraint.activate([
            bar.topAnchor.constraint(equalTo: view.topAnchor),
            bar.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            bar.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            table.topAnchor.constraint(equalTo: bar.bottomAnchor),
            table.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            table.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            table.bottomAnchor.constraint(equalTo: progress.topAnchor),
            progress.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 24),
            progress.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -24),
            progress.bottomAnchor.constraint(equalTo: status.topAnchor, constant: -8),
            status.leadingAnchor.constraint(equalTo: view.leadingAnchor, constant: 24),
            status.trailingAnchor.constraint(equalTo: view.trailingAnchor, constant: -24),
            status.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -12)
        ])
        if let path = groupContainer()?.path {
            devices = ShareExtensionEntry.shared.peers(groupPath: path)
        }
        beginStaging()
    }

    private func showBar(button: UIBarButtonItem) {
        let item = UINavigationItem(title: "Send with FileApex")
        item.leftBarButtonItem = button
        bar.items = [item]
    }

    private func groupContainer() -> URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Self.appGroup)
    }

    /// Copies the shared files now, while the user picks a device: the system removes its own copies when the provider callback returns.
    private func beginStaging() {
        let temp = FileManager.default.temporaryDirectory.path
        ShareExtensionEntry.shared.abandonedStaging(tempPath: temp).forEach { try? FileManager.default.removeItem(atPath: $0) }
        let folder = URL(fileURLWithPath: ShareExtensionEntry.shared.stagingFolder(tempPath: temp), isDirectory: true)
        guard (try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)) != nil else {
            stagingFailed = true
            status.text = "FileApex could not prepare the files."
            return
        }
        stagingFolder = folder
        status.text = "Preparing files"
        let items = extensionContext?.inputItems as? [NSExtensionItem] ?? []
        let providers = items.flatMap { $0.attachments ?? [] }
        let titles = items.flatMap { item in (item.attachments ?? []).map { _ in item.attributedTitle?.string ?? item.attributedContentText?.string } }
        let lock = NSLock()
        var copies: [Int: String] = [:]
        for (index, provider) in providers.enumerated() {
            let slot = folder.appendingPathComponent("\(index)", isDirectory: true)
            let keep: (String?) -> Void = { path in
                lock.lock()
                copies[index] = path
                lock.unlock()
            }
            guard let type = Self.fileType(of: provider) else {
                stageText(provider, title: titles[index], slot: slot, keep: keep)
                continue
            }
            staging.enter()
            provider.loadFileRepresentation(forTypeIdentifier: type) { url, _ in
                defer { self.staging.leave() }
                guard let url = url else { return }
                let target = slot.appendingPathComponent(url.lastPathComponent)
                guard (try? FileManager.default.createDirectory(at: slot, withIntermediateDirectories: true)) != nil,
                      (try? FileManager.default.copyItem(at: url, to: target)) != nil else { return }
                keep(target.path)
            }
        }
        staging.notify(queue: .main) {
            guard !self.finished else { return self.removeStaged() }
            self.staged = copies.keys.sorted().compactMap { copies[$0] }
            if self.staged.isEmpty {
                self.stagingFailed = true
                self.status.text = "Nothing here can be sent as a file."
            } else if self.staged.count < providers.count {
                self.missing = providers.count - self.staged.count
                self.status.text = "\(self.staged.count) of \(providers.count) items can be sent. FileApex could not read the rest."
            } else {
                self.status.text = self.devices.isEmpty ? "Open FileApex once to pair a device." : (self.staged.count == 1 ? "1 file ready" : "\(self.staged.count) files ready")
            }
            self.table.reloadData()
        }
    }

    /// The type to copy as a file, or nil for a link and for text that was selected rather than shared as a document (it has no name).
    private static func fileType(of provider: NSItemProvider) -> String? {
        let types = provider.registeredTypeIdentifiers.filter { id in
            guard let type = UTType(id) else { return false }
            return type.conforms(to: .data) && !type.conforms(to: .url)
        }
        let isText = provider.canLoadObject(ofClass: NSString.self) && types.allSatisfy { UTType($0)?.conforms(to: .text) == true }
        return isText && provider.suggestedName == nil ? nil : types.first
    }

    /// `loadItem` rather than `loadObject`: another app's text arrives here archived, which `loadObject` cannot turn into a string.
    private func stageText(_ provider: NSItemProvider, title: String?, slot: URL, keep: @escaping (String?) -> Void) {
        guard let type = [UTType.url, .text].first(where: { provider.hasItemConformingToTypeIdentifier($0.identifier) }) else { return }
        staging.enter()
        provider.loadItem(forTypeIdentifier: type.identifier, options: nil) { item, _ in
            defer { self.staging.leave() }
            let text: String
            switch item {
            case let url as URL where url.isFileURL:
                let target = slot.appendingPathComponent(url.lastPathComponent)
                try? FileManager.default.createDirectory(at: slot, withIntermediateDirectories: true)
                // A copy that fails leaves the item uncounted, which the sheet reports.
                if (try? FileManager.default.copyItem(at: url, to: target)) != nil { keep(target.path) }
                return
            case let url as URL: text = url.absoluteString
            case let string as String: text = string
            case let styled as NSAttributedString: text = styled.string
            case let data as Data: text = String(decoding: data, as: UTF8.self)
            default: return
            }
            keep(ShareExtensionEntry.shared.writeText(folderPath: slot.path, title: title == text ? nil : title, text: text))
        }
    }

    func numberOfSections(in tableView: UITableView) -> Int { 1 }

    func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
        stagingFailed || chosen ? 0 : devices.count
    }

    func tableView(_ tableView: UITableView, titleForHeaderInSection section: Int) -> String? {
        devices.isEmpty || chosen ? nil : "Send to"
    }

    func tableView(_ tableView: UITableView, cellForRowAt indexPath: IndexPath) -> UITableViewCell {
        let cell = UITableViewCell(style: .subtitle, reuseIdentifier: nil)
        cell.textLabel?.text = devices[indexPath.row].name
        cell.detailTextLabel?.text = devices[indexPath.row].platform
        cell.detailTextLabel?.textColor = .secondaryLabel
        return cell
    }

    func tableView(_ tableView: UITableView, didSelectRowAt indexPath: IndexPath) {
        tableView.deselectRow(at: indexPath, animated: true)
        guard !chosen, let path = groupContainer()?.path else { return }
        chosen = true
        let device = devices[indexPath.row]
        table.reloadData()
        progress.progress = 0
        progress.isHidden = false
        status.text = "Preparing files"
        staging.notify(queue: .main) { self.send(to: device, groupPath: path) }
    }

    private func send(to device: ShareDevice, groupPath: String) {
        status.text = "Sending to \(device.name)"
        handle = ShareExtensionEntry.shared.send(
            groupPath: groupPath,
            deviceId: device.id,
            filePaths: staged,
            onProgress: { sent, total in
                let fraction = total.int64Value > 0 ? Float(sent.int64Value) / Float(total.int64Value) : 0
                DispatchQueue.main.async { self.progress.setProgress(min(1, fraction), animated: true) }
            },
            onDone: { failure in
                DispatchQueue.main.async { self.done(device: device, failure: failure) }
            }
        )
    }

    private func done(device: ShareDevice, failure: String?) {
        guard !finished else { return }
        if let failure = failure {
            status.text = failure
            progress.isHidden = true
            showBar(button: UIBarButtonItem(barButtonSystemItem: .close, target: self, action: #selector(close)))
            return
        }
        progress.setProgress(1, animated: true)
        if missing > 0 {
            status.text = "Sent \(staged.count) to \(device.name). \(missing) could not be read and were not sent."
            showBar(button: UIBarButtonItem(barButtonSystemItem: .close, target: self, action: #selector(close)))
            return
        }
        status.text = "Sent to \(device.name)"
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { self.close() }
    }

    @objc private func cancel() {
        guard !finished else { return }
        guard let handle = handle else { return dismissCancelled() }
        finished = true
        bar.items?.first?.leftBarButtonItem?.isEnabled = false
        progress.isHidden = true
        status.text = "Cancelling"
        // iOS stops this process as soon as the sheet closes, so the receiver is told first; a peer that does not answer cannot hold it open.
        handle.cancel { DispatchQueue.main.async { self.dismissCancelled() } }
        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { self.dismissCancelled() }
    }

    private func dismissCancelled() {
        guard !dismissed else { return }
        cleanUp()
        extensionContext?.cancelRequest(withError: NSError(domain: NSCocoaErrorDomain, code: NSUserCancelledError))
    }

    @objc private func close() {
        guard !dismissed else { return }
        cleanUp()
        extensionContext?.completeRequest(returningItems: nil)
    }

    private func cleanUp() {
        finished = true
        dismissed = true
        ShareExtensionEntry.shared.stop()
        removeStaged()
    }

    private func removeStaged() {
        if let folder = stagingFolder { try? FileManager.default.removeItem(at: folder) }
    }
}
