import AppKit

/// Notices a file drag in any other app so Kotlin can open the Drop Files box under the pointer.
/// Uses an AppKit global monitor for mouse events only: key events would need the Accessibility permission, mouse
/// events do not (the tray's outside-click monitor works the same way). The drag pasteboard's change count moves
/// when a new drag begins and tells whether files are on it. Nothing runs between presses of the mouse button.
final class FileDragMonitor {
    static let shared = FileDragMonitor()

    enum Phase: Int32 {
        case started = 0
        case moved = 1
        case ended = 2
    }

    /// Called on the AppKit main thread for each movement of a file drag, with the pointer in screen points.
    var onFileDrag: ((_ phase: Phase, _ pointer: NSPoint, _ shiftHeld: Bool) -> Void)?

    private var monitor: Any?
    private var gate = FileDragStartGate()
    private var inFileDrag = false

    func start() {
        guard monitor == nil else { return }
        monitor = NSEvent.addGlobalMonitorForEvents(matching: [.leftMouseDown, .leftMouseDragged, .leftMouseUp]) { [weak self] event in
            self?.handle(event)
        }
    }

    func stop() {
        if let monitor {
            NSEvent.removeMonitor(monitor)
        }
        monitor = nil
        inFileDrag = false
        gate.release()
    }

    private func handle(_ event: NSEvent) {
        switch event.type {
        case .leftMouseDown:
            gate.press(changeCount: NSPasteboard(name: .drag).changeCount)
            inFileDrag = false
        case .leftMouseDragged:
            if inFileDrag {
                emit(.moved, event)
                return
            }
            let pasteboard = NSPasteboard(name: .drag)
            let starts = gate.check(changeCount: pasteboard.changeCount) {
                pasteboard.canReadObject(forClasses: [NSURL.self], options: [.urlReadingFileURLsOnly: true])
            }
            guard starts else { return }
            inFileDrag = true
            emit(.started, event)
        case .leftMouseUp:
            gate.release()
            if inFileDrag {
                inFileDrag = false
                emit(.ended, event)
            }
        default:
            break
        }
    }

    private func emit(_ phase: Phase, _ event: NSEvent) {
        onFileDrag?(phase, NSEvent.mouseLocation, event.modifierFlags.contains(.shift))
    }
}

/// Decides, one drag event at a time, whether a press has become a file drag. The drag source bumps the drag
/// pasteboard's change count when the drag begins but may write the file URLs a moment later, so a changed count
/// without files is looked at again on the next events instead of being taken as a drag with no files.
struct FileDragStartGate {
    /// A press that has not shown files after this many drag events is a window move, a selection or a text drag.
    static let maxChecks = 30

    private var changeCountAtPress = 0
    private var checksLeft = 0

    mutating func press(changeCount: Int) {
        changeCountAtPress = changeCount
        checksLeft = Self.maxChecks
    }

    /// True on the one drag event that starts a file drag.
    mutating func check(changeCount: Int, hasFileURLs: () -> Bool) -> Bool {
        guard checksLeft > 0 else { return false }
        checksLeft -= 1
        guard changeCount != changeCountAtPress, hasFileURLs() else { return false }
        checksLeft = 0
        return true
    }

    mutating func release() {
        checksLeft = 0
    }
}
