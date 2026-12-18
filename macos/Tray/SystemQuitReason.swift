import AppKit
import os

private let quitLog = OSLog(subsystem: "com.fileapex.tray", category: "quit")

private let reasonKeyword: AEKeyword = 0x7768793F // 'why?'
private let systemQuitReasons: Set<UInt32> = [
    0x73687574, // 'shut' shutdown
    0x72657374, // 'rest' restart
    0x726C676F  // 'rlgo' logout
]

func isSystemQuitReason(_ code: UInt32?) -> Bool {
    guard let code else { return false }
    return systemQuitReasons.contains(code)
}

/// True when the Quit event now being handled comes from shutdown, restart or logout.
/// The event is only valid while applicationShouldTerminate runs.
func currentQuitIsSystemSessionEnd() -> Bool {
    let event = NSAppleEventManager.shared().currentAppleEvent
    let code = event?.attributeDescriptor(forKeyword: reasonKeyword)?.enumCodeValue
    return isSystemQuitReason(code)
}

/// Cmd-Q and the app menu's Quit call terminate with no Quit AppleEvent, whatever the pointer or key event looks like by then.
/// A Quit AppleEvent is the user's only when the Dock or this app itself sent it; any other sender (another app that quits apps
/// once their windows close) must not end the tray app.
func isUserRequestedQuit(hasAppleEvent: Bool, appleEventSenderIsDockOrSelf: Bool) -> Bool {
    hasAppleEvent ? appleEventSenderIsDockOrSelf : true
}

func currentQuitIsUserRequested() -> Bool {
    let event = NSAppleEventManager.shared().currentAppleEvent
    let senderPid = event?.attributeDescriptor(forKeyword: AEKeyword(keySenderPIDAttr))?.int32Value
    let senderBundle = senderPid.flatMap { NSRunningApplication(processIdentifier: $0)?.bundleIdentifier }
    let fromDockOrSelf = senderBundle == "com.apple.dock" || senderPid == ProcessInfo.processInfo.processIdentifier
    let user = isUserRequestedQuit(hasAppleEvent: event != nil, appleEventSenderIsDockOrSelf: fromDockOrSelf)
    os_log("quit request: event=%{public}d sender=%{public}@ currentEvent=%{public}d user=%{public}d", log: quitLog, type: .default,
           event != nil ? 1 : 0, senderBundle ?? "none", NSApp.currentEvent.map { Int($0.type.rawValue) } ?? -1, user ? 1 : 0)
    return user
}
