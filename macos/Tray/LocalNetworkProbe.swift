import Darwin
import Foundation
import Network

public typealias FileApexLanPeerCallback = @convention(c) (
    UnsafePointer<CChar>?,
    Int32,
    UnsafePointer<CChar>?
) -> Void

public typealias FileApexPairingCallback = @convention(c) (
    Int32,
    UnsafePointer<CChar>?,
    Int32,
    UnsafePointer<CChar>?,
    UnsafePointer<CChar>?
) -> Void

/// Advertise and browse `_fileapex-ln._tcp` so a Finder/Dock launch is evaluated
/// by Local Network Privacy. HTTP I/O stays on a background queue.
enum LocalNetworkProbe {
    static let policyType = "_fileapex-ln._tcp"
    private static let peerType = "_fileapex._tcp"
    private static let pairingType = "_fileapex-pair._tcp"
    private static var pairingBrowser: NWBrowser?
    private static var pairingCallback: FileApexPairingCallback?
    private static let policyDomain = "local."
    private static var peerBrowser: NWBrowser?
    private static var policyBrowser: NWBrowser?
    private static var listener: NWListener?
    private static let ioQueue = DispatchQueue(label: "com.fileapex.local-network-probe")
    private static let gate = NSLock()
    private static var peerCallback: FileApexLanPeerCallback?
    private static var resolving: [String: NWConnection] = [:]

    static func setPeerCallback(_ callback: FileApexLanPeerCallback?) {
        peerCallback = callback
        ioQueue.async {
            gate.lock()
            defer { gate.unlock() }
            startPolicyListener()
            startPolicyBrowser()
            if callback != nil {
                startPeerBrowser()
            }
        }
    }

    static func setPairingCallback(_ callback: FileApexPairingCallback?) {
        ioQueue.async {
            gate.lock()
            defer { gate.unlock() }
            pairingCallback = callback
            if callback == nil {
                pairingBrowser?.cancel()
                pairingBrowser = nil
            } else {
                startPairingBrowser()
            }
        }
    }

    static func start() {
        ioQueue.async {
            gate.lock()
            defer { gate.unlock() }
            startPolicyListener()
            startPolicyBrowser()
            triggerPrivacyAlert()
        }
    }

    private static func bonjourTcpParams() -> NWParameters {
        let tcp = NWProtocolTCP.Options()
        let params = NWParameters(tls: nil, tcp: tcp)
        params.includePeerToPeer = true
        params.allowLocalEndpointReuse = true
        return params
    }

    /// Advertise `_fileapex-ln._tcp` on `local.`, this is the evaluation the
    /// policy daemon needs for GUI-launched processes.
    private static func startPolicyListener() {
        if listener != nil { return }
        do {
            let instance = try NWListener(using: bonjourTcpParams())
            instance.service = NWListener.Service(
                name: "FileApex",
                type: policyType,
                domain: policyDomain
            )
            instance.stateUpdateHandler = { state in
                log("FileApex NWListener: \(String(describing: state))")
            }
            instance.serviceRegistrationUpdateHandler = { change in
                log("FileApex NWListener service: \(String(describing: change))")
            }
            instance.newConnectionHandler = { connection in
                connection.cancel()
            }
            instance.start(queue: ioQueue)
            listener = instance
            log("FileApex NWListener: advertising \(policyType) \(policyDomain)")
        } catch {
            log("FileApex NWListener: \(error.localizedDescription)")
        }
    }

    /// Matching browse cycle for the same type. Results must be observed or
    /// macOS treats the browser as idle and skips policy evaluation.
    private static func startPolicyBrowser() {
        if policyBrowser != nil { return }
        let params = NWParameters()
        params.includePeerToPeer = true
        let instance = NWBrowser(
            for: .bonjour(type: policyType, domain: policyDomain),
            using: params
        )
        instance.stateUpdateHandler = { state in
            log("FileApex LocalNetworkProbe policy: \(String(describing: state))")
        }
        instance.browseResultsChangedHandler = { results, _ in
            log("FileApex LocalNetworkProbe policy results=\(results.count)")
        }
        instance.start(queue: ioQueue)
        policyBrowser = instance
    }

    private static func startPeerBrowser() {
        if peerBrowser != nil { return }
        let params = NWParameters()
        params.includePeerToPeer = true
        let instance = NWBrowser(
            for: .bonjour(type: peerType, domain: policyDomain),
            using: params
        )
        instance.stateUpdateHandler = { state in
            switch state {
            case .failed(let error):
                log("FileApex LocalNetworkProbe: \(error.localizedDescription)")
            default:
                break
            }
        }
        instance.browseResultsChangedHandler = { results, _ in
            for result in results {
                resolve(result) { ip, port, name in
                    ip.withCString { ipPtr in
                        name.withCString { namePtr in
                            peerCallback?(ipPtr, port, namePtr)
                        }
                    }
                }
            }
        }
        instance.start(queue: ioQueue)
        peerBrowser = instance
        log("FileApex LocalNetworkProbe: browsing \(peerType)")
    }

    /// Pairing services carry their fields in the TXT record; the address is resolved by connecting, like peers.
    private static func startPairingBrowser() {
        if pairingBrowser != nil { return }
        let params = NWParameters()
        params.includePeerToPeer = true
        let instance = NWBrowser(
            for: .bonjour(type: pairingType, domain: policyDomain),
            using: params
        )
        instance.stateUpdateHandler = { state in
            if case .failed(let error) = state {
                log("FileApex LocalNetworkProbe pairing: \(error.localizedDescription)")
            }
        }
        instance.browseResultsChangedHandler = { _, changes in
            for change in changes {
                switch change {
                case .added(let result):
                    let txt = txtJson(result)
                    resolve(result) { ip, port, name in
                        ip.withCString { ipPtr in
                            name.withCString { namePtr in
                                txt.withCString { txtPtr in
                                    pairingCallback?(1, ipPtr, port, namePtr, txtPtr)
                                }
                            }
                        }
                    }
                case .removed(let result):
                    if case .service(let name, _, _, _) = result.endpoint {
                        name.withCString { namePtr in
                            pairingCallback?(2, nil, 0, namePtr, nil)
                        }
                    }
                default:
                    break
                }
            }
        }
        instance.start(queue: ioQueue)
        pairingBrowser = instance
        log("FileApex LocalNetworkProbe: browsing \(pairingType)")
    }

    private static func txtJson(_ result: NWBrowser.Result) -> String {
        guard case .bonjour(let record) = result.metadata else { return "{}" }
        var fields: [String: String] = [:]
        for (key, value) in record.dictionary { fields[key] = value }
        guard let data = try? JSONSerialization.data(withJSONObject: fields),
              let text = String(data: data, encoding: .utf8) else { return "{}" }
        return text
    }

    private static func resolve(_ result: NWBrowser.Result, deliver: @escaping (String, Int32, String) -> Void) {
        guard case .service(let name, _, _, _) = result.endpoint else { return }
        gate.lock()
        if resolving[name] != nil {
            gate.unlock()
            return
        }
        let connection = NWConnection(to: result.endpoint, using: bonjourTcpParams())
        resolving[name] = connection
        gate.unlock()

        var completed = false
        func cleanup() {
            gate.lock()
            guard !completed else {
                gate.unlock()
                return
            }
            completed = true
            connection.cancel()
            connection.stateUpdateHandler = nil
            resolving[name] = nil
            gate.unlock()
        }

        connection.stateUpdateHandler = { [weak connection] state in
            guard let connection = connection else {
                cleanup()
                return
            }
            switch state {
            case .ready:
                deliverIfPossible(serviceName: name, connection: connection, deliver: deliver)
                cleanup()
            case .failed, .cancelled:
                cleanup()
            default:
                break
            }
        }
        connection.start(queue: ioQueue)

        ioQueue.asyncAfter(deadline: .now() + 5.0) {
            cleanup()
        }
    }

    private static func deliverIfPossible(serviceName: String, connection: NWConnection, deliver: (String, Int32, String) -> Void) {
        guard case .hostPort(let host, let port) = connection.currentPath?.remoteEndpoint else {
            return
        }
        let ip: String
        switch host {
        case .ipv4(let address):
            ip = String(describing: address).components(separatedBy: "%").first ?? String(describing: address)
        default:
            return
        }
        let portValue = Int32(port.rawValue)
        guard portValue > 0, !ip.isEmpty else { return }
        deliver(ip, portValue, serviceName)
    }

    /// TN3179: connected UDP to link-local IPv6 triggers the Local Network alert
    /// without sending traffic. Runs off the main thread.
    private static func triggerPrivacyAlert() {
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifaddr) == 0, let start = ifaddr else { return }
        defer { freeifaddrs(start) }
        var cursor: UnsafeMutablePointer<ifaddrs>? = start
        while let ptr = cursor {
            defer { cursor = ptr.pointee.ifa_next }
            let flags = Int32(bitPattern: ptr.pointee.ifa_flags)
            guard (flags & IFF_BROADCAST) != 0, (flags & IFF_LOOPBACK) == 0 else { continue }
            guard let sa = ptr.pointee.ifa_addr, sa.pointee.sa_family == sa_family_t(AF_INET6) else {
                continue
            }
            var addr6 = sa.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { $0.pointee }
            let b0 = addr6.sin6_addr.__u6_addr.__u6_addr8.0
            let b1 = addr6.sin6_addr.__u6_addr.__u6_addr8.1
            guard b0 == 0xfe, (b1 & 0xc0) == 0x80 else { continue }
            addr6.sin6_port = UInt16(9).bigEndian
            let fd = socket(AF_INET6, SOCK_DGRAM, 0)
            guard fd >= 0 else { continue }
            defer { close(fd) }
            _ = withUnsafePointer(to: &addr6) { ptr6 in
                ptr6.withMemoryRebound(to: sockaddr.self, capacity: 1) { saPtr in
                    connect(fd, saPtr, socklen_t(MemoryLayout<sockaddr_in6>.size))
                }
            }
        }
        log("FileApex LocalNetworkProbe: privacy alert probe sent")
    }

    private static func log(_ message: String) {
        if ProcessInfo.processInfo.environment["FILEAPEX_DEBUG_LAN_HTTP"] != nil {
            NSLog("%@", message)
        }
    }
}

@_cdecl("fileapex_lan_set_peer_callback")
public func fileapex_lan_set_peer_callback(_ callback: FileApexLanPeerCallback?) {
    LocalNetworkProbe.setPeerCallback(callback)
}

@_cdecl("fileapex_lan_set_pairing_callback")
public func fileapex_lan_set_pairing_callback(_ callback: FileApexPairingCallback?) {
    LocalNetworkProbe.setPairingCallback(callback)
}
