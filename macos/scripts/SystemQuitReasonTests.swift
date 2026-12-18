// Run with macos/scripts/test_system_quit_reason.sh. A quit caused by shutdown, restart or logout must never be cancelled.
import Foundation
var failures = 0
func check(_ ok: Bool, _ name: String) {
    if !ok { failures += 1; print("FAIL: \(name)") }
}

func code(_ s: String) -> UInt32 { s.utf8.reduce(0) { ($0 << 8) | UInt32($1) } }

check(isSystemQuitReason(code("shut")), "shutdown is a system quit")
check(isSystemQuitReason(code("rest")), "restart is a system quit")
check(isSystemQuitReason(code("rlgo")), "logout is a system quit")
check(!isSystemQuitReason(0), "no reason is a user quit")
check(!isSystemQuitReason(code("quia")), "quit all is a user quit")
check(!isSystemQuitReason(nil), "a missing reason is a user quit")

// Cmd-Q and the app menu Quit call terminate with no Quit AppleEvent, whatever the pointer or key event looks like by then.
// A Quit AppleEvent is the user's only when the Dock or the app itself sent it; another app's (a window-closing utility) is cancelled.
check(isUserRequestedQuit(hasAppleEvent: false, appleEventSenderIsDockOrSelf: false), "Cmd-Q or the menu has no Quit event and is a user quit")
check(isUserRequestedQuit(hasAppleEvent: true, appleEventSenderIsDockOrSelf: true), "Quit from the Dock menu or from the app itself is a user quit")
check(!isUserRequestedQuit(hasAppleEvent: true, appleEventSenderIsDockOrSelf: false), "a quit event from another app is not")

if failures > 0 { print("\(failures) failed"); exit(1) }
print("system quit reason: all passed")
