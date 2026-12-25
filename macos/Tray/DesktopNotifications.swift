import AppKit
import UserNotifications

public typealias NotificationOpen = @convention(c) (UnsafePointer<CChar>) -> Void

/// The one owner of the app's macOS notifications and of the permission for them.
final class DesktopNotifications: NSObject, UNUserNotificationCenterDelegate {
    static let shared = DesktopNotifications()
    /// Asked for in one go: macOS shows its question only once, so a badge-only request would leave banners off for good.
    private static let options: UNAuthorizationOptions = [.alert, .sound, .badge]
    var onOpen: NotificationOpen?
    private var pending = [String: UUID]()

    func requestPermission(then: @escaping () -> Void = {}) {
        UNUserNotificationCenter.current().requestAuthorization(options: Self.options) { _, error in
            if let error = error as NSError? { NSLog("Notification permission failed (%@:%ld)", error.domain, error.code) }
            then()
        }
    }

    func post(id: String, title: String, body: String, keep: Bool) {
        let token = UUID()
        pending[id] = token
        // Asking again is silent once the user has decided, and adds banners where only the badge was asked for before.
        requestPermission {
            UNUserNotificationCenter.current().getNotificationSettings { settings in
                DispatchQueue.main.async { self.add(id: id, title: title, body: body, keep: keep, token: token, settings: settings) }
            }
        }
    }

    private func add(id: String, title: String, body: String, keep: Bool, token: UUID, settings: UNNotificationSettings) {
        guard pending[id] == token else { return }
        guard settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional else {
            pending.removeValue(forKey: id)
            return
        }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: content, trigger: nil)) { error in
            if let error = error as NSError? { NSLog("Notification failed (%@:%ld)", error.domain, error.code) }
        }
        if keep { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 120) {
            if self.pending[id] == token { self.remove(id: id) }
        }
    }

    func remove(id: String) {
        pending.removeValue(forKey: id)
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: [id])
        center.removeDeliveredNotifications(withIdentifiers: [id])
    }

    /// 0 not asked yet, 1 allowed, 2 the user's settings show nothing.
    static func status() -> Int32 {
        let answered = DispatchSemaphore(value: 0)
        var result: Int32 = 0
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            switch settings.authorizationStatus {
            case .notDetermined: result = 0
            case .denied: result = 2
            default: result = settings.alertSetting == .enabled || settings.notificationCenterSetting == .enabled ? 1 : 2
            }
            answered.signal()
        }
        return answered.wait(timeout: .now() + 2) == .success ? result : 0
    }

    /// Whether a notification is wanted while the app is in front is decided before it is posted.
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let id = response.notification.request.identifier
        DispatchQueue.main.async {
            if self.pending.removeValue(forKey: id) != nil, response.actionIdentifier == UNNotificationDefaultActionIdentifier {
                id.withCString { self.onOpen?($0) }
            }
            completionHandler()
        }
    }
}

@_cdecl("fileapex_notifications_install")
public func installNotifications(_ callback: @escaping NotificationOpen) -> Int32 {
    guard Bundle.main.bundleIdentifier != nil else { return 0 }
    DispatchQueue.main.async {
        DesktopNotifications.shared.onOpen = callback
        let center = UNUserNotificationCenter.current()
        center.delegate = DesktopNotifications.shared
        // Left over from a run that did not end cleanly: a click on one could not open anything.
        center.removeAllDeliveredNotifications()
    }
    return 1
}

@_cdecl("fileapex_notifications_permission")
public func requestNotificationPermission() {
    DispatchQueue.main.async { DesktopNotifications.shared.requestPermission() }
}

@_cdecl("fileapex_notifications_status")
public func notificationStatus() -> Int32 {
    guard Bundle.main.bundleIdentifier != nil else { return 0 }
    return DesktopNotifications.status()
}

@_cdecl("fileapex_notifications_post")
public func postNotification(_ id: UnsafePointer<CChar>, _ title: UnsafePointer<CChar>, _ body: UnsafePointer<CChar>, _ keep: Int32) {
    let key = String(cString: id), heading = String(cString: title), text = String(cString: body)
    DispatchQueue.main.async { DesktopNotifications.shared.post(id: key, title: heading, body: text, keep: keep != 0) }
}

@_cdecl("fileapex_notifications_remove")
public func removeNotification(_ id: UnsafePointer<CChar>) {
    let key = String(cString: id)
    DispatchQueue.main.async { DesktopNotifications.shared.remove(id: key) }
}
