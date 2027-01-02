import SwiftUI
import WidgetKit

@main
struct FileApexWidgetBundle: WidgetBundle {
    var body: some Widget {
        PairedDevicesWidget()
        BulletinBoardWidget()
    }
}

struct DevicesTimelineEntry: TimelineEntry {
    let date: Date
    let devices: [FileApexLocalApi.DeviceRow]
}

struct DevicesTimelineProvider: TimelineProvider {
    func placeholder(in context: Context) -> DevicesTimelineEntry {
        DevicesTimelineEntry(date: Date(), devices: [
            FileApexLocalApi.DeviceRow(deviceId: "placeholder", deviceName: "Paired Device", ready: true)
        ])
    }

    func getSnapshot(in context: Context, completion: @escaping (DevicesTimelineEntry) -> Void) {
        Task {
            let rows = (try? await FileApexLocalApi.allDevices(openingTheAppIfNeeded: false)) ?? []
            completion(DevicesTimelineEntry(date: Date(), devices: rows))
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<DevicesTimelineEntry>) -> Void) {
        Task {
            let rows = (try? await FileApexLocalApi.allDevices(openingTheAppIfNeeded: false)) ?? []
            let entry = DevicesTimelineEntry(date: Date(), devices: rows)
            let next = Calendar.current.date(byAdding: .minute, value: 5, to: Date()) ?? Date().addingTimeInterval(300)
            completion(Timeline(entries: [entry], policy: .after(next)))
        }
    }
}

struct PairedDevicesWidget: Widget {
    let kind = "com.fileapex.widget.devices"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: DevicesTimelineProvider()) { entry in
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("FileApex Devices")
                        .font(.headline)
                    Spacer()
                    Text("\(entry.devices.filter(\.ready).count) online")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                if entry.devices.isEmpty {
                    Text("Open FileApex to see paired devices.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(entry.devices.prefix(4), id: \.deviceId) { device in
                        HStack(spacing: 6) {
                            Circle()
                                .fill(device.ready ? Color.green : Color.secondary.opacity(0.4))
                                .frame(width: 7, height: 7)
                            Text(device.deviceName)
                                .font(.subheadline)
                                .lineLimit(1)
                        }
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .containerBackground(.fill.tertiary, for: .widget)
            .widgetURL(URL(string: "fileapex://home"))
        }
        .configurationDisplayName("FileApex Devices")
        .description("View paired device status and open FileApex quickly.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

struct BulletinTimelineEntry: TimelineEntry {
    let date: Date
    let items: [FileApexLocalApi.BulletinItemRow]
}

struct BulletinTimelineProvider: TimelineProvider {
    func placeholder(in context: Context) -> BulletinTimelineEntry {
        BulletinTimelineEntry(date: Date(), items: [
            FileApexLocalApi.BulletinItemRow(id: "p1", text: "Recent Bulletin Board note", senderName: "Mac", createdEpochMs: 0, fileName: nil)
        ])
    }

    func getSnapshot(in context: Context, completion: @escaping (BulletinTimelineEntry) -> Void) {
        Task {
            let items = (try? await FileApexLocalApi.recentBulletin(limit: 4, openingTheAppIfNeeded: false)) ?? []
            completion(BulletinTimelineEntry(date: Date(), items: items))
        }
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<BulletinTimelineEntry>) -> Void) {
        Task {
            let items = (try? await FileApexLocalApi.recentBulletin(limit: 4, openingTheAppIfNeeded: false)) ?? []
            let entry = BulletinTimelineEntry(date: Date(), items: items)
            let next = Calendar.current.date(byAdding: .minute, value: 5, to: Date()) ?? Date().addingTimeInterval(300)
            completion(Timeline(entries: [entry], policy: .after(next)))
        }
    }
}

struct BulletinBoardWidget: Widget {
    let kind = "com.fileapex.widget.bulletin"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: BulletinTimelineProvider()) { entry in
            VStack(alignment: .leading, spacing: 6) {
                Text("Bulletin Board")
                    .font(.headline)
                if entry.items.isEmpty {
                    Text("No recent notes.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(entry.items.prefix(4), id: \.id) { item in
                        VStack(alignment: .leading, spacing: 1) {
                            Text(item.senderName)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                            Text(item.fileName ?? item.text)
                                .font(.subheadline)
                                .lineLimit(1)
                        }
                    }
                }
                Spacer(minLength: 0)
            }
            .padding(12)
            .containerBackground(.fill.tertiary, for: .widget)
            .widgetURL(URL(string: "fileapex://bulletin"))
        }
        .configurationDisplayName("FileApex Bulletin Board")
        .description("See recent notes and files on your Bulletin Board.")
        .supportedFamilies([.systemMedium, .systemLarge])
    }
}
