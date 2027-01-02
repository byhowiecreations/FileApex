import AppIntents
import ExtensionFoundation
import Foundation

@main
struct FileApexIntentsExtension: AppIntentsExtension {}

struct PeerDeviceEntity: AppEntity, Identifiable {
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "FileApex Device"
    static var defaultQuery = PeerDeviceQuery()

    let id: String
    let name: String

    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)")
    }
}

struct PeerDeviceQuery: EntityQuery {
    func entities(for identifiers: [String]) async throws -> [PeerDeviceEntity] {
        let all = (try? await FileApexLocalApi.allDevices(openingTheAppIfNeeded: false)) ?? []
        let wanted = Set(identifiers)
        return all.filter { wanted.contains($0.deviceId) }.map { PeerDeviceEntity(id: $0.deviceId, name: $0.deviceName) }
    }

    func suggestedEntities() async throws -> [PeerDeviceEntity] {
        let all = (try? await FileApexLocalApi.allDevices(openingTheAppIfNeeded: false)) ?? []
        return all.map { PeerDeviceEntity(id: $0.deviceId, name: $0.deviceName) }
    }
}

struct SendFileToDeviceIntent: AppIntent {
    static var title: LocalizedStringResource = "Send File with FileApex"
    static var description = IntentDescription("Send a file to a paired FileApex device.")

    @Parameter(title: "File")
    var file: IntentFile

    @Parameter(title: "Device")
    var device: PeerDeviceEntity

    func perform() async throws -> some IntentResult & ProvidesDialog {
        guard let url = file.fileURL else {
            return .result(dialog: "FileApex needs a local file path to send.")
        }
        let reply = try await FileApexLocalApi.send(paths: [url.path], deviceIds: [device.id])
        return .result(dialog: "\(reply.message)")
    }
}

struct PostToBulletinIntent: AppIntent {
    static var title: LocalizedStringResource = "Post to FileApex Bulletin Board"
    static var description = IntentDescription("Post a note or file to your FileApex Bulletin Board.")

    @Parameter(title: "Note")
    var text: String

    @Parameter(title: "Attachment")
    var file: IntentFile?

    func perform() async throws -> some IntentResult & ProvidesDialog {
        let paths = file?.fileURL.map { [$0.path] } ?? []
        let reply = try await FileApexLocalApi.postBulletin(text: text, paths: paths)
        return .result(dialog: "\(reply.message)")
    }
}

struct SendClipboardToDeviceIntent: AppIntent {
    static var title: LocalizedStringResource = "Send Clipboard with FileApex"
    static var description = IntentDescription("Send this Mac's clipboard to a paired FileApex device.")

    @Parameter(title: "Device")
    var device: PeerDeviceEntity

    func perform() async throws -> some IntentResult & ProvidesDialog {
        let reply = try await FileApexLocalApi.sendClipboard(deviceId: device.id)
        return .result(dialog: "\(reply.message)")
    }
}

struct FileApexShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: SendClipboardToDeviceIntent(),
            phrases: ["Send clipboard with \(.applicationName)"],
            shortTitle: "Send Clipboard",
            systemImageName: "doc.on.clipboard"
        )
        AppShortcut(
            intent: PostToBulletinIntent(),
            phrases: ["Post to \(.applicationName) Bulletin Board"],
            shortTitle: "Post to Bulletin Board",
            systemImageName: "pin"
        )
    }
}
