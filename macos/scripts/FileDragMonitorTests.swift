// Tests for FileDragStartGate and FileDragPasteboardTypes in macos/Tray/FileDragMonitor.swift.
import Foundation

@main
struct FileDragMonitorTests {
    static func main() {
        var failures = 0
        func check(_ ok: Bool, _ name: String) {
            if !ok { failures += 1; print("FAIL: \(name)") }
        }

        // 1. Normal drag starts once changeCount moves and droppable files appear.
        do {
            var gate = FileDragStartGate()
            gate.press(changeCount: 10, inDock: false)
            check(gate.isTracking, "press marks gate as tracking")
            check(!gate.check(changeCount: 10) { true }, "unchanged pasteboard count does not start drag")
            check(gate.check(changeCount: 11) { true }, "changed pasteboard count with files starts drag")
            check(!gate.check(changeCount: 12) { true }, "gate fires at most once per press")
        }

        // 2. Drag starting in the Dock is suppressed.
        do {
            var gate = FileDragStartGate()
            gate.press(changeCount: 20, inDock: true)
            check(!gate.check(changeCount: 21) { true }, "dock-origin drag never starts drop shelf")
        }

        // 3. Missed mouseDown: re-baseline on first drag event so stale pasteboard does not fire.
        do {
            var gate = FileDragStartGate()
            check(!gate.isTracking, "fresh gate is not tracking")
            gate.press(changeCount: 30, inDock: false)
            check(!gate.check(changeCount: 30) { true }, "re-baselined drag does not fire on stale count")
            check(gate.check(changeCount: 31) { true }, "subsequent count bump starts drag")
        }

        // 4. Release resets tracking and dock state.
        do {
            var gate = FileDragStartGate()
            gate.press(changeCount: 40, inDock: true)
            gate.release()
            check(!gate.isTracking, "release clears tracking")
            gate.press(changeCount: 40, inDock: false)
            check(gate.check(changeCount: 41) { true }, "non-dock drag after dock drag works")
        }

        // 5. Promised file pasteboard types are recognized alongside file URLs; plain text is not.
        check(
            FileDragPasteboardTypes.isDroppable(typeIdentifiers: ["public.file-url"]),
            "file URL type is droppable"
        )
        check(
            FileDragPasteboardTypes.isDroppable(typeIdentifiers: ["com.apple.pasteboard.promised-file-url"]),
            "promised file URL type is droppable"
        )
        check(
            FileDragPasteboardTypes.isDroppable(typeIdentifiers: ["Apple files promise pasteboard type"]),
            "Apple files promise type is droppable"
        )
        check(
            !FileDragPasteboardTypes.isDroppable(typeIdentifiers: ["public.utf8-plain-text"]),
            "plain text is not a file drag"
        )

        if failures > 0 { print("\(failures) failed"); exit(1) }
        print("file drag monitor: all passed")
    }
}
