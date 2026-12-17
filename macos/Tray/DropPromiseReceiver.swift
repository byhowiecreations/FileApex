import AppKit

/// Event kinds sent to Kotlin from the Drop Files window: a drag with promised files entered or left the box, a
/// promised file landed in the holding folder (its path follows), or one could not be received.
enum DropPromiseEvent: Int32 {
    case dragEntered = 0
    case dragExited = 1
    case fileReceived = 2
    case fileFailed = 3
}

/// A see-through view over the Drop Files window that takes only drags carrying file promises (Photos, Mail).
/// Plain file drags do not match its types, so they still reach the Compose box under it; clicks pass through.
/// Each drop is received into its own new folder inside the holding folder Kotlin owns.
final class DropPromiseView: NSView {
    private let holdingRoot: URL
    private let onEvent: FileApexDropEventCallback
    private let queue: OperationQueue = {
        let queue = OperationQueue()
        queue.qualityOfService = .userInitiated
        queue.name = "fileapex.drop-promises"
        return queue
    }()

    init(holdingRoot: URL, onEvent: @escaping FileApexDropEventCallback) {
        self.holdingRoot = holdingRoot
        self.onEvent = onEvent
        super.init(frame: .zero)
        autoresizingMask = [.width, .height]
        registerForDraggedTypes(NSFilePromiseReceiver.readableDraggedTypes.map { NSPasteboard.PasteboardType($0) })
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    override func hitTest(_ point: NSPoint) -> NSView? { nil }

    override func draggingEntered(_ sender: NSDraggingInfo) -> NSDragOperation {
        send(.dragEntered)
        return .copy
    }

    override func draggingUpdated(_ sender: NSDraggingInfo) -> NSDragOperation { .copy }

    override func draggingExited(_ sender: NSDraggingInfo?) { send(.dragExited) }

    override func draggingEnded(_ sender: NSDraggingInfo) { send(.dragExited) }

    override func performDragOperation(_ sender: NSDraggingInfo) -> Bool {
        let receivers = sender.draggingPasteboard.readObjects(forClasses: [NSFilePromiseReceiver.self], options: nil) as? [NSFilePromiseReceiver] ?? []
        guard !receivers.isEmpty else { return false }
        let folder = holdingRoot.appendingPathComponent(UUID().uuidString, isDirectory: true)
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        } catch {
            send(.fileFailed)
            return false
        }
        for receiver in receivers {
            receiver.receivePromisedFiles(atDestination: folder, options: [:], operationQueue: queue) { [weak self] url, error in
                if error != nil {
                    self?.send(.fileFailed)
                } else {
                    self?.send(.fileReceived, path: url.path)
                }
            }
        }
        return true
    }

    private func send(_ event: DropPromiseEvent, path: String? = nil) {
        if let path {
            path.withCString { onEvent(event.rawValue, $0) }
        } else {
            onEvent(event.rawValue, nil)
        }
    }
}
