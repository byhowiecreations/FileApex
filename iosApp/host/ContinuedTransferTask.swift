import BackgroundTasks
import FileApexIos
import UIKit

/// Runs a transfer on after the owner leaves the app. The system shows its progress in a Live Activity of its own, with a stop button (iOS 26 and later).
final class ContinuedTransferTask: NSObject, SharedContinuedTransferPresenter {
    /// Listed as `com.fileapex.ios.transfer.*` in Info.plist. A handler can be registered only once per name, so every task gets its own.
    private static let prefix = "com.fileapex.ios.transfer."
    private static let progressUnits: Int64 = 1000

    private let queue = DispatchQueue(label: "com.fileapex.ios.transfer")
    private let lock = NSLock()
    private var current: BGTask?
    private var closing = UIBackgroundTaskIdentifier.invalid

    func begin(title: String, detail: String, onExpired: @escaping () -> Void) -> Bool {
        guard #available(iOS 26.0, *) else { return false }
        let name = Self.prefix + UUID().uuidString
        let answered = DispatchSemaphore(value: 0)
        let attempt = Attempt()
        let registered = BGTaskScheduler.shared.register(forTaskWithIdentifier: name, using: queue) { [weak self] task in
            guard let self, let task = task as? BGContinuedProcessingTask, attempt.claim() else {
                task.setTaskCompleted(success: false)
                return
            }
            task.progress.totalUnitCount = Self.progressUnits
            task.expirationHandler = { [weak self] in self?.expired(onExpired) }
            self.lock.withLock { self.current = task }
            answered.signal()
        }
        guard registered else {
            print("ContinuedTransferTask: the system does not know \(Self.prefix)*")
            return false
        }
        let request = BGContinuedProcessingTaskRequest(identifier: name, title: title, subtitle: detail)
        // Queued, it could begin after the owner left; the transfer then stops with the app as it does without a task.
        request.strategy = .fail
        do {
            try BGTaskScheduler.shared.submit(request)
        } catch {
            print("ContinuedTransferTask: not started, \(error)")
            return false
        }
        if answered.wait(timeout: .now() + 3) == .success { return true }
        // A handler that comes after this finds the attempt closed; one that came just before it is running and counts.
        guard attempt.claim() else { return true }
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: name)
        print("ContinuedTransferTask: the system did not start it in time")
        return false
    }

    func update(title: String, detail: String, fraction: Float) {
        guard #available(iOS 26.0, *), let task = lock.withLock({ current }) as? BGContinuedProcessingTask else { return }
        task.progress.completedUnitCount = Int64((Double(fraction) * Double(Self.progressUnits)).rounded(.down))
        task.updateTitle(title, subtitle: detail)
    }

    func finish(completed: Bool) {
        let (task, hold) = lock.withLock { () -> (BGTask?, UIBackgroundTaskIdentifier) in
            defer { current = nil; closing = .invalid }
            return (current, closing)
        }
        if completed, #available(iOS 26.0, *), let task = task as? BGContinuedProcessingTask {
            task.progress.completedUnitCount = Self.progressUnits
        }
        task?.setTaskCompleted(success: completed)
        if hold != .invalid { UIApplication.shared.endBackgroundTask(hold) }
    }

    /// The system wants its task back at once, while stopping the transfer and saying goodbye to the other devices takes a moment more.
    private func expired(_ onExpired: () -> Void) {
        let hold = UIApplication.shared.beginBackgroundTask(withName: "transfer stopped") { [weak self] in self?.finish(completed: false) }
        let task = lock.withLock { () -> BGTask? in
            defer { current = nil; closing = hold }
            return current
        }
        task?.setTaskCompleted(success: false)
        onExpired()
    }

    /// Decides once whether the system or the time limit was first.
    private final class Attempt {
        private let lock = NSLock()
        private var open = true
        func claim() -> Bool { lock.withLock { defer { open = false }; return open } }
    }
}
