import AppKit
import CoreGraphics
import UniformTypeIdentifiers

/// Notices a file drag in any other app so Kotlin can open the Drop Files box under the pointer.
/// Uses an AppKit global monitor for mouse events only: key events would need the Accessibility permission, mouse
/// events do not (the tray's outside-click monitor works the same way). The drag pasteboard's change count moves
/// when a new drag begins and tells whether files (or promised files) are on it. Nothing runs between presses.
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
    private var watchdogTimer: Timer?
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
        stopWatchdog()
        inFileDrag = false
        gate.release()
    }

    private func handle(_ event: NSEvent) {
        switch event.type {
        case .leftMouseDown:
            stopWatchdog()
            gate.press(changeCount: NSPasteboard(name: .drag).changeCount, inDock: isDockEvent(event))
            inFileDrag = false
        case .leftMouseDragged:
            // macOS window-server moves can swallow .leftMouseDown; re-baseline on the first drag event
            // so a stale drag pasteboard from an earlier drag never triggers on window moves.
            if !gate.isTracking {
                gate.press(changeCount: NSPasteboard(name: .drag).changeCount, inDock: isDockEvent(event))
                return
            }
            if inFileDrag {
                emit(.moved, event)
                return
            }
            let pasteboard = NSPasteboard(name: .drag)
            let starts = gate.check(changeCount: pasteboard.changeCount) {
                FileDragPasteboardTypes.hasDroppableFiles(pasteboard)
            }
            guard starts else { return }
            inFileDrag = true
            startWatchdog()
            emit(.started, event)
        case .leftMouseUp:
            endDrag(event: event)
        default:
            break
        }
    }

    private func endDrag(event: NSEvent?) {
        stopWatchdog()
        gate.release()
        if inFileDrag {
            inFileDrag = false
            if let event {
                emit(.ended, event)
            } else {
                onFileDrag?(.ended, NSEvent.mouseLocation, NSEvent.modifierFlags.contains(.shift))
            }
        }
    }

    private func startWatchdog() {
        guard watchdogTimer == nil else { return }
        watchdogTimer = Timer.scheduledTimer(withTimeInterval: 0.15, repeats: true) { [weak self] _ in
            guard let self else { return }
            if (NSEvent.pressedMouseButtons & 1) == 0 {
                self.endDrag(event: nil)
            }
        }
    }

    private func stopWatchdog() {
        watchdogTimer?.invalidate()
        watchdogTimer = nil
    }

    private func isDockEvent(_ event: NSEvent) -> Bool {
        let windowNumber = event.windowNumber
        guard windowNumber > 0 else { return false }
        guard let infoList = CGWindowListCopyWindowInfo([.optionIncludingWindow], CGWindowID(windowNumber)) as? [[String: Any]],
              let ownerName = infoList.first?[kCGWindowOwnerName as String] as? String
        else { return false }
        return ownerName == "Dock"
    }

    private func emit(_ phase: Phase, _ event: NSEvent) {
        onFileDrag?(phase, NSEvent.mouseLocation, event.modifierFlags.contains(.shift))
    }
}

/// Single owner of the pasteboard type set that qualifies a drag as a file or promised-file drag.
enum FileDragPasteboardTypes {
    static let droppableTypeIdentifiers: Set<String> = {
        var types: Set<String> = [
            NSPasteboard.PasteboardType.fileURL.rawValue,
            "NSFilenamesPboardType",
            UTType.fileURL.identifier,
            "Apple files promise pasteboard type",
            "com.apple.pasteboard.promised-file-url",
            "com.apple.pasteboard.promised-file-content-type"
        ]
        for promised in NSFilePromiseReceiver.readableDraggedTypes {
            types.insert(promised)
        }
        return types
    }()

    static func isDroppable(typeIdentifiers: [String]) -> Bool {
        typeIdentifiers.contains { droppableTypeIdentifiers.contains($0) }
    }

    static func hasDroppableFiles(_ pasteboard: NSPasteboard) -> Bool {
        if pasteboard.canReadObject(forClasses: [NSURL.self], options: [.urlReadingFileURLsOnly: true]) {
            return true
        }
        let types = pasteboard.types?.map(\.rawValue) ?? []
        return isDroppable(typeIdentifiers: types)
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
    private(set) var isTracking = false
    private(set) var beganInDock = false

    mutating func press(changeCount: Int, inDock: Bool = false) {
        changeCountAtPress = changeCount
        checksLeft = Self.maxChecks
        isTracking = true
        beganInDock = inDock
    }

    /// True on the one drag event that starts a file drag.
    mutating func check(changeCount: Int, hasFileURLs: () -> Bool) -> Bool {
        guard isTracking, !beganInDock, checksLeft > 0 else { return false }
        checksLeft -= 1
        guard changeCount != changeCountAtPress, hasFileURLs() else { return false }
        checksLeft = 0
        return true
    }

    mutating func release() {
        checksLeft = 0
        isTracking = false
        beganInDock = false
    }
}
