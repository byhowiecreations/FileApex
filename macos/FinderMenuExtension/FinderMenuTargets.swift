import Foundation

/// Gives every device one tag for as long as the menu extension runs. Finder returns a copy of the clicked item, and the
/// tag is how the click finds its device again. Tags start at 1, because 0 is what an item without a tag has.
final class FinderMenuTargets: @unchecked Sendable {
    private let lock = NSLock()
    private var deviceIds: [String] = []

    func tag(for deviceId: String) -> Int {
        lock.withLock {
            if let index = deviceIds.firstIndex(of: deviceId) { return index + 1 }
            deviceIds.append(deviceId)
            return deviceIds.count
        }
    }

    func deviceId(forTag tag: Int) -> String? {
        lock.withLock { deviceIds.indices.contains(tag - 1) ? deviceIds[tag - 1] : nil }
    }
}
