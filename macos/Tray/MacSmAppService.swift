import Foundation
import ServiceManagement

/// Manages the embedded LaunchAgent (Contents/Library/LaunchAgents/com.fileapex.service.plist) via SMAppService
/// in Developer ID builds. Returns unavailable (0) when the embedded plist is absent (self-signed builds).
private let fileapexServicePlistName = "com.fileapex.service.plist"

private func embeddedServicePlistExists() -> Bool {
    let plistUrl = Bundle.main.bundleURL
        .appendingPathComponent("Contents/Library/LaunchAgents", isDirectory: true)
        .appendingPathComponent(fileapexServicePlistName, isDirectory: false)
    return FileManager.default.fileExists(atPath: plistUrl.path)
}

@_cdecl("fileapex_sm_service_is_available")
public func fileapex_sm_service_is_available() -> Int32 {
    return embeddedServicePlistExists() ? 1 : 0
}

@_cdecl("fileapex_sm_service_is_enabled")
public func fileapex_sm_service_is_enabled() -> Int32 {
    guard embeddedServicePlistExists() else { return 0 }
    let service = SMAppService.agent(plistName: fileapexServicePlistName)
    return service.status == .enabled ? 1 : 0
}

/// Returns: 0 = ok, 2 = requires user approval in System Settings -> Login Items, 1 = error.
@_cdecl("fileapex_sm_service_set_enabled")
public func fileapex_sm_service_set_enabled(_ enable: Int32) -> Int32 {
    guard embeddedServicePlistExists() else { return 1 }
    let service = SMAppService.agent(plistName: fileapexServicePlistName)
    do {
        if enable != 0 {
            try service.register()
            return service.status == .requiresApproval ? 2 : 0
        } else {
            try service.unregister()
            return 0
        }
    } catch {
        NSLog("FileApex SMAppService setEnabled(%d) failed: %@", enable, error.localizedDescription)
        if enable != 0 && service.status == .requiresApproval {
            return 2
        }
        return 1
    }
}
