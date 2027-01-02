import AppKit
import Foundation

/// Handles macOS Services menu and Finder Quick Actions (NSServices in Info.plist) in both Developer ID and self-signed builds.
@objc final class MacServicesProvider: NSObject {
    static let shared = MacServicesProvider()

    var onSendFiles: (([String]) -> Void)?
    var onPostBulletinText: ((String) -> Void)?

    private override init() {
        super.init()
    }

    @objc func sendFilesService(
        _ pboard: NSPasteboard,
        userData: String?,
        error: AutoreleasingUnsafeMutablePointer<NSString?>
    ) {
        let paths = extractFilePaths(from: pboard)
        if paths.isEmpty {
            error.pointee = "No files found on pasteboard." as NSString
            return
        }
        onSendFiles?(paths)
    }

    @objc func postBulletinService(
        _ pboard: NSPasteboard,
        userData: String?,
        error: AutoreleasingUnsafeMutablePointer<NSString?>
    ) {
        let paths = extractFilePaths(from: pboard)
        if !paths.isEmpty {
            onSendFiles?(paths)
            return
        }
        if let text = pboard.string(forType: .string)?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty {
            onPostBulletinText?(text)
            return
        }
        error.pointee = "No text or files found on pasteboard." as NSString
    }

    private func extractFilePaths(from pboard: NSPasteboard) -> [String] {
        guard let urls = pboard.readObjects(
            forClasses: [NSURL.self],
            options: [.urlReadingFileURLsOnly: true]
        ) as? [URL] else {
            return []
        }
        return urls.map(\.path).filter { !$0.isEmpty }
    }
}
