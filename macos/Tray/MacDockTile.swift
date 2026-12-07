import AppKit
import UserNotifications

private final class DockTileView: NSView {
    var progress: Double = 0
    var ring = false

    override func draw(_ dirtyRect: NSRect) {
        NSApp.applicationIconImage?.draw(in: bounds)
        if ring { drawRing() } else { drawBar() }
    }

    private func drawBar() {
        let height = bounds.height * 0.11
        let track = NSRect(x: bounds.width * 0.1, y: bounds.height * 0.06, width: bounds.width * 0.8, height: height)
        let radius = height / 2
        NSColor.black.withAlphaComponent(0.55).setFill()
        NSBezierPath(roundedRect: track.insetBy(dx: -2, dy: -2), xRadius: radius + 2, yRadius: radius + 2).fill()
        NSColor.white.withAlphaComponent(0.35).setFill()
        NSBezierPath(roundedRect: track, xRadius: radius, yRadius: radius).fill()
        var fill = track
        fill.size.width = max(height, track.width * CGFloat(progress))
        NSColor.systemBlue.setFill()
        NSBezierPath(roundedRect: fill, xRadius: radius, yRadius: radius).fill()
    }

    private func drawRing() {
        let center = NSPoint(x: bounds.midX, y: bounds.midY)
        let radius = bounds.width * 0.28
        NSColor.black.withAlphaComponent(0.55).setFill()
        NSBezierPath(ovalIn: NSRect(x: center.x - radius * 1.35, y: center.y - radius * 1.35, width: radius * 2.7, height: radius * 2.7)).fill()
        let line = bounds.width * 0.07
        let track = NSBezierPath()
        track.appendArc(withCenter: center, radius: radius, startAngle: 0, endAngle: 360)
        track.lineWidth = line
        NSColor.white.withAlphaComponent(0.3).setStroke()
        track.stroke()
        let arc = NSBezierPath()
        arc.appendArc(withCenter: center, radius: radius, startAngle: 90, endAngle: 90 - 360 * CGFloat(progress), clockwise: true)
        arc.lineWidth = line
        arc.lineCapStyle = .round
        NSColor.systemBlue.setStroke()
        arc.stroke()
    }
}

/// The Dock tile: the app icon with a transfer bar or ring on it, plus a plain count badge.
final class MacDockTile {
    static let shared = MacDockTile()

    private let view = DockTileView()
    private var lastProgress: Double = -1
    private var lastRing = false
    private var lastBadge = -1

    func apply(ring: Bool, progress: Double, badgeCount: Int) {
        let tile = NSApp.dockTile
        if progress < 0 {
            if lastProgress >= 0 {
                tile.contentView = nil
                tile.display()
            }
        } else if progress != lastProgress || ring != lastRing {
            view.frame = NSRect(origin: .zero, size: tile.size)
            view.progress = min(max(progress, 0), 1)
            view.ring = ring
            tile.contentView = view
            tile.display()
        }
        lastProgress = progress
        lastRing = ring
        if badgeCount != lastBadge {
            // The JVM leaves the tile with the badge switched off, so a label alone is never drawn.
            tile.showsApplicationBadge = true
            tile.badgeLabel = badgeCount > 0 ? String(badgeCount) : nil
            lastBadge = badgeCount
        }
    }
}

/// macOS draws a Dock badge only for an app allowed to badge in Notifications; until asked, the app is not even listed there.
@_cdecl("fileapex_tray_request_dock_badge_permission")
public func fileapex_tray_request_dock_badge_permission() {
    guard Bundle.main.bundleIdentifier != nil else { return }
    DispatchQueue.main.async {
        UNUserNotificationCenter.current().requestAuthorization(options: [.badge]) { _, error in
            if let error = error as NSError? { NSLog("Dock badge permission failed (%@:%ld)", error.domain, error.code) }
        }
    }
}

@_cdecl("fileapex_tray_set_dock_state")
public func fileapex_tray_set_dock_state(_ style: Int32, _ progress: Double, _ badgeCount: Int32) {
    DispatchQueue.main.async {
        MacDockTile.shared.apply(ring: style == 1, progress: progress, badgeCount: Int(badgeCount))
    }
}
