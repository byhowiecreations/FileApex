import Darwin
import Foundation

/// Shared on-disk locations for the FileApex macOS app and its extensions.
/// Uses Application Support, not App Groups, so ad-hoc builds can share the roster DB.
public enum FileApexPaths {
    public static let mainBundleId = "com.fileapex"
    public static let shareExtensionBundleId = "com.fileapex.ShareExtension"
    public static let databaseFileName = "fileapex.db"
    public static let localApiFileName = "local-api.json"

    /// Real user home from the passwd database, never the App Extension container home.
    /// `FileManager.homeDirectoryForCurrentUser` / `NSHomeDirectory()` resolve inside
    /// `~/Library/Containers/<bundle-id>/Data` when App Sandbox is on.
    public static var realUserHomeDirectory: URL {
        if let pw = getpwuid(getuid()), let dir = pw.pointee.pw_dir {
            return URL(fileURLWithPath: String(cString: dir), isDirectory: true)
        }
        // Fallbacks that still avoid Containers when possible.
        if let env = ProcessInfo.processInfo.environment["HOME"],
           !env.contains("/Library/Containers/") {
            return URL(fileURLWithPath: env, isDirectory: true)
        }
        return URL(fileURLWithPath: "/Users/\(NSUserName())", isDirectory: true)
    }

    /// Forced global path: `~/Library/Application Support/com.fileapex/fileapex.db`
    /// Always under the real user home from passwd, never a sandboxed container.
    public static var databaseURL: URL {
        let url = realUserHomeDirectory
            .appendingPathComponent("Library/Application Support", isDirectory: true)
            .appendingPathComponent(mainBundleId, isDirectory: true)
            .appendingPathComponent(databaseFileName, isDirectory: false)
        precondition(
            !url.path.contains("/Library/Containers/"),
            "FileApexPaths.databaseURL must not resolve inside an App Extension container"
        )
        return url
    }

    public static let appGroupId = "75R57SAG7F.group.com.fileapex"

    /// Where the running app says which 127.0.0.1 port serves the extensions. Holds the port and the token for the local routes.
    /// Prefers the Developer ID App Group container when present, falling back to Application Support for self-signed builds.
    public static var localApiURL: URL {
        if let groupRoot = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroupId) {
            let candidate = groupRoot.appendingPathComponent(localApiFileName, isDirectory: false)
            if FileManager.default.fileExists(atPath: candidate.path) {
                return candidate
            }
        }
        return databaseURL.deletingLastPathComponent().appendingPathComponent(localApiFileName)
    }

    /// Landing folder for files received by this Mac (matches Kotlin `defaultDownloadsDir`).
    public static var downloadsFileApexURL: URL {
        realUserHomeDirectory.appendingPathComponent("Downloads/FileApex", isDirectory: true)
    }
}
