import Foundation
import Network
import Security

private let p256SpkiHeader: [UInt8] = [
    0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x02, 0x01,
    0x06, 0x08, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x03, 0x01, 0x07, 0x03, 0x42, 0x00
]

private func p256Spki(of key: SecKey) -> Data? {
    guard let attributes = SecKeyCopyAttributes(key) as? [CFString: Any],
          (attributes[kSecAttrKeyType] as? String) == (kSecAttrKeyTypeECSECPrimeRandom as String),
          (attributes[kSecAttrKeySizeInBits] as? Int) == 256,
          let raw = SecKeyCopyExternalRepresentation(key, nil) as Data?,
          raw.count == 65, raw.first == 0x04
    else { return nil }
    return Data(p256SpkiHeader) + raw
}

private func peerSpki(_ metadata: sec_protocol_metadata_t) -> Data? {
    var leaf: Data?
    var seen = false
    _ = sec_protocol_metadata_access_peer_certificate_chain(metadata) { certificate in
        if seen { return }
        seen = true
        let reference = sec_certificate_copy_ref(certificate).takeRetainedValue()
        if let key = SecCertificateCopyKey(reference) { leaf = p256Spki(of: key) }
    }
    return leaf
}

private enum Der {
    static func length(_ count: Int) -> [UInt8] {
        if count < 0x80 { return [UInt8(count)] }
        if count < 0x100 { return [0x81, UInt8(count)] }
        return [0x82, UInt8(count >> 8), UInt8(count & 0xFF)]
    }

    static func wrap(_ tag: UInt8, _ content: [UInt8]) -> [UInt8] { [tag] + length(content.count) + content }

    static func sequence(_ parts: [UInt8]...) -> [UInt8] { wrap(0x30, parts.flatMap { $0 }) }

    static func integer(_ bytes: [UInt8]) -> [UInt8] {
        var value = Array(bytes.drop { $0 == 0 })
        if value.isEmpty { value = [0] }
        if value[0] & 0x80 != 0 { value.insert(0, at: 0) }
        return wrap(0x02, value)
    }

    static func utcTime(_ date: Date) -> [UInt8] {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(identifier: "UTC")
        formatter.dateFormat = "yyMMddHHmmss'Z'"
        return wrap(0x17, Array(formatter.string(from: date).utf8))
    }

    static let ecdsaWithSha256: [UInt8] = sequence([0x06, 0x08, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02])

    static let name: [UInt8] = sequence(wrap(0x31, sequence([0x06, 0x03, 0x55, 0x04, 0x03], wrap(0x0C, Array("FileApex".utf8)))))
}

/// The notAfter of a certificate this file issued (version, serial, signature algorithm, issuer, then validity), as epoch milliseconds.
private func certificateNotAfter(_ der: Data) -> Int64 {
    let bytes = [UInt8](der)
    func read(_ at: Int) -> (tag: UInt8, start: Int, end: Int)? {
        guard at + 2 <= bytes.count else { return nil }
        var length = Int(bytes[at + 1])
        var start = at + 2
        if length & 0x80 != 0 {
            let count = length & 0x7F
            guard count > 0, count <= 3, start + count <= bytes.count else { return nil }
            length = 0
            for i in 0..<count { length = (length << 8) | Int(bytes[start + i]) }
            start += count
        }
        guard start + length <= bytes.count else { return nil }
        return (bytes[at], start, start + length)
    }
    guard let outer = read(0), let tbs = read(outer.start) else { return 0 }
    var cursor = tbs.start
    var index = 0
    while cursor < tbs.end, let element = read(cursor) {
        if element.tag == 0xA0 { cursor = element.end; continue }
        index += 1
        if index == 4, let validity = read(cursor), let notBefore = read(validity.start), let notAfter = read(notBefore.end) {
            let text = String(decoding: bytes[notAfter.start..<notAfter.end], as: UTF8.self)
            let digits = notAfter.tag == 0x17 ? 2 : 4
            guard text.count >= digits + 11 else { return 0 }
            func number(_ from: Int, _ count: Int) -> Int {
                let chars = Array(text)
                return Int(String(chars[from..<from + count])) ?? 0
            }
            var year = number(0, digits)
            if digits == 2 { year += year >= 50 ? 1900 : 2000 }
            var parts = DateComponents()
            parts.year = year; parts.month = number(digits, 2); parts.day = number(digits + 2, 2)
            parts.hour = number(digits + 4, 2); parts.minute = number(digits + 6, 2); parts.second = number(digits + 8, 2)
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = TimeZone(identifier: "UTC")!
            return Int64((calendar.date(from: parts)?.timeIntervalSince1970 ?? 0) * 1000)
        }
        cursor = element.end
    }
    return 0
}

private func issueCertificate(privateKey: SecKey, publicSpki: Data, validityDays: Int) -> SecCertificate? {
    var serial = [UInt8](repeating: 0, count: 8)
    guard SecRandomCopyBytes(kSecRandomDefault, serial.count, &serial) == errSecSuccess else { return nil }
    let now = Date()
    let validity = Der.sequence(
        Der.utcTime(now.addingTimeInterval(-86_400)),
        Der.utcTime(now.addingTimeInterval(Double(validityDays) * 86_400))
    )
    let tbs = Der.sequence(
        Der.wrap(0xA0, Der.integer([2])),
        Der.integer(serial),
        Der.ecdsaWithSha256,
        Der.name,
        validity,
        Der.name,
        Array(publicSpki)
    )
    guard let signature = SecKeyCreateSignature(privateKey, .ecdsaSignatureMessageX962SHA256, Data(tbs) as CFData, nil) as Data? else { return nil }
    let certificate = Der.sequence(tbs, Der.ecdsaWithSha256, Der.wrap(0x03, [0x00] + Array(signature)))
    return SecCertificateCreateWithData(nil, Data(certificate) as CFData)
}

@objc(FATlsIdentity)
public final class FATlsIdentity: NSObject {
    @objc public let spki: Data
    @objc public let certificateDER: Data
    let identity: SecIdentity

    /// When the certificate stops being valid; 0 when it cannot be read.
    @objc public var notAfterEpochMs: Int64 { certificateNotAfter(certificateDER) }

    /// ECDSA with SHA-256 by the identity's Keychain key, signature as X9.62 DER.
    @objc public func sign(_ message: Data) -> Data? {
        var key: SecKey?
        guard SecIdentityCopyPrivateKey(identity, &key) == errSecSuccess, let privateKey = key else { return nil }
        return SecKeyCreateSignature(privateKey, .ecdsaSignatureMessageX962SHA256, message as CFData, nil) as Data?
    }

    private init(spki: Data, certificateDER: Data, identity: SecIdentity) {
        self.spki = spki
        self.certificateDER = certificateDER
        self.identity = identity
    }

    private static func tag(_ label: String) -> Data { Data("com.fileapex.tls.\(label)".utf8) }

    @objc public static func load(withLabel label: String) -> FATlsIdentity? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassIdentity, kSecAttrLabel: label, kSecReturnRef: true, kSecMatchLimit: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let found = item else { return nil }
        let identity = found as! SecIdentity
        var certificate: SecCertificate?
        var key: SecKey?
        guard SecIdentityCopyCertificate(identity, &certificate) == errSecSuccess, let cert = certificate,
              SecIdentityCopyPrivateKey(identity, &key) == errSecSuccess, let privateKey = key,
              let publicKey = SecKeyCopyPublicKey(privateKey), let publicSpki = p256Spki(of: publicKey)
        else { return nil }
        return FATlsIdentity(spki: publicSpki, certificateDER: SecCertificateCopyData(cert) as Data, identity: identity)
    }

    @objc public static func create(withLabel label: String, validityDays: Int32) -> FATlsIdentity? {
        guard load(withLabel: label) == nil else { return nil }
        let attributes: [CFString: Any] = [
            kSecAttrKeyType: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits: 256,
            kSecPrivateKeyAttrs: [
                kSecAttrIsPermanent: true,
                kSecAttrApplicationTag: tag(label),
                kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
            ] as [CFString: Any]
        ]
        guard let privateKey = SecKeyCreateRandomKey(attributes as CFDictionary, nil),
              let publicKey = SecKeyCopyPublicKey(privateKey), let publicSpki = p256Spki(of: publicKey)
        else { return nil }
        return store(privateKey: privateKey, publicSpki: publicSpki, label: label, validityDays: Int(validityDays))
    }

    @objc public static func reissue(withLabel label: String, validityDays: Int32) -> FATlsIdentity? {
        guard let current = load(withLabel: label) else { return nil }
        var key: SecKey?
        guard SecIdentityCopyPrivateKey(current.identity, &key) == errSecSuccess, let privateKey = key else { return nil }
        removeCertificate(label)
        return store(privateKey: privateKey, publicSpki: current.spki, label: label, validityDays: Int(validityDays))
    }

    /// Replaces the key under [label] with a new one. The new key is made in memory first and [beforeSwap] is called with
    /// its SPKI while the old key still exists, so the old key can sign the change; a nil answer abandons it with the old
    /// key untouched. Only then is the old key removed and the new one stored.
    @objc public static func replace(withLabel label: String, validityDays: Int32, beforeSwap: (Data) -> Bool) -> FATlsIdentity? {
        let attributes: [CFString: Any] = [kSecAttrKeyType: kSecAttrKeyTypeECSECPrimeRandom, kSecAttrKeySizeInBits: 256]
        guard let privateKey = SecKeyCreateRandomKey(attributes as CFDictionary, nil),
              let publicKey = SecKeyCopyPublicKey(privateKey), let publicSpki = p256Spki(of: publicKey),
              let certificate = issueCertificate(privateKey: privateKey, publicSpki: publicSpki, validityDays: Int(validityDays)),
              beforeSwap(publicSpki)
        else { return nil }
        _ = delete(withLabel: label)
        let addKey: [CFString: Any] = [
            kSecClass: kSecClassKey, kSecValueRef: privateKey, kSecAttrApplicationTag: tag(label),
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        let addCertificate: [CFString: Any] = [kSecClass: kSecClassCertificate, kSecValueRef: certificate, kSecAttrLabel: label]
        guard SecItemAdd(addKey as CFDictionary, nil) == errSecSuccess, SecItemAdd(addCertificate as CFDictionary, nil) == errSecSuccess else {
            _ = delete(withLabel: label)
            return nil
        }
        return load(withLabel: label)
    }

    @objc public static func delete(withLabel label: String) -> Bool {
        removeCertificate(label)
        let status = SecItemDelete([kSecClass: kSecClassKey, kSecAttrApplicationTag: tag(label)] as CFDictionary)
        return status == errSecSuccess || status == errSecItemNotFound
    }

    private static func removeCertificate(_ label: String) {
        SecItemDelete([kSecClass: kSecClassCertificate, kSecAttrLabel: label] as CFDictionary)
    }

    private static func store(privateKey: SecKey, publicSpki: Data, label: String, validityDays: Int) -> FATlsIdentity? {
        guard let certificate = issueCertificate(privateKey: privateKey, publicSpki: publicSpki, validityDays: validityDays) else { return nil }
        let add: [CFString: Any] = [kSecClass: kSecClassCertificate, kSecValueRef: certificate, kSecAttrLabel: label]
        guard SecItemAdd(add as CFDictionary, nil) == errSecSuccess else { return nil }
        return load(withLabel: label)
    }
}

private func tlsParameters(identity: FATlsIdentity, server: Bool, checkPeer: @escaping (Data) -> Bool, queue: DispatchQueue) -> NWParameters {
    let options = NWProtocolTLS.Options()
    let security = options.securityProtocolOptions
    sec_protocol_options_set_min_tls_protocol_version(security, .TLSv12)
    sec_protocol_options_set_max_tls_protocol_version(security, .TLSv13)
    sec_protocol_options_set_local_identity(security, sec_identity_create(identity.identity)!)
    if server { sec_protocol_options_set_peer_authentication_required(security, true) }
    sec_protocol_options_set_verify_block(security, { metadata, _, complete in
        if let key = peerSpki(metadata) { complete(checkPeer(key)) } else { complete(false) }
    }, queue)
    let tcp = NWProtocolTCP.Options()
    tcp.noDelay = true
    tcp.enableKeepalive = true
    return NWParameters(tls: options, tcp: tcp)
}

private func metadataSpki(_ connection: NWConnection) -> Data? {
    guard let tls = connection.metadata(definition: NWProtocolTLS.definition) as? NWProtocolTLS.Metadata else { return nil }
    return peerSpki(tls.securityProtocolMetadata)
}

@objc(FATlsConnection)
public final class FATlsConnection: NSObject {
    private let connection: NWConnection
    private let queue = DispatchQueue(label: "com.fileapex.tls.connection")
    private let lock = NSLock()
    private var failureText = ""
    @objc public private(set) var peerSpki: Data?

    @objc public var failure: String { lock.lock(); defer { lock.unlock() }; return failureText }

    @objc public var remoteHost: String {
        guard case let .hostPort(host, _)? = connection.currentPath?.remoteEndpoint else { return "" }
        switch host {
        case .ipv4(let address): return "\(address)".split(separator: "%").first.map(String.init) ?? ""
        case .ipv6(let address): return "\(address)".split(separator: "%").first.map(String.init) ?? ""
        case .name(let name, _): return name
        @unknown default: return ""
        }
    }

    private func fail(_ text: String) { lock.lock(); if failureText.isEmpty { failureText = text }; lock.unlock() }

    @objc public init(host: String, port: Int32, identity: FATlsIdentity, checkPeer: @escaping (Data) -> Bool) {
        let queue = DispatchQueue(label: "com.fileapex.tls.verify")
        let parameters = tlsParameters(identity: identity, server: false, checkPeer: checkPeer, queue: queue)
        connection = NWConnection(host: NWEndpoint.Host(host), port: NWEndpoint.Port(rawValue: UInt16(port)) ?? .any, using: parameters)
        super.init()
    }

    init(accepted: NWConnection) {
        connection = accepted
        super.init()
    }

    func awaitReady(timeoutMs: Int32) -> Bool {
        let ready = DispatchSemaphore(value: 0)
        var finished = false
        connection.stateUpdateHandler = { [weak self] state in
            guard let self else { return }
            switch state {
            case .ready:
                if !finished { finished = true; ready.signal() }
            case .failed(let error):
                self.fail("connection failed: \(error)")
                if !finished { finished = true; ready.signal() }
            case .waiting(let error):
                self.fail("connection waiting: \(error)")
                if !finished { finished = true; ready.signal() }
            case .cancelled:
                self.fail("connection cancelled")
                if !finished { finished = true; ready.signal() }
            default: break
            }
        }
        connection.start(queue: queue)
        guard ready.wait(timeout: .now() + .milliseconds(Int(timeoutMs))) == .success else {
            fail("connect timed out")
            connection.cancel()
            return false
        }
        guard failure.isEmpty else { connection.cancel(); return false }
        peerSpki = metadataSpki(connection)
        return peerSpki != nil
    }

    @objc public func connect(withTimeoutMs timeoutMs: Int32) -> Bool { awaitReady(timeoutMs: timeoutMs) }

    @objc public func sendData(_ data: Data) -> Bool {
        let done = DispatchSemaphore(value: 0)
        var ok = true
        connection.send(content: data, completion: .contentProcessed { [weak self] error in
            if let error { self?.fail("send failed: \(error)"); ok = false }
            done.signal()
        })
        done.wait()
        return ok
    }

    @objc public func receiveMaxLength(_ maxLength: Int32, timeoutMs: Int32) -> Data? {
        let done = DispatchSemaphore(value: 0)
        var result: Data?
        var finished = false
        connection.receive(minimumIncompleteLength: 1, maximumLength: Int(maxLength)) { [weak self] data, _, isComplete, error in
            if let error { self?.fail("receive failed: \(error)") }
            else if let data, !data.isEmpty { result = data }
            else if isComplete { result = Data() }
            finished = true
            done.signal()
        }
        if timeoutMs > 0 {
            if done.wait(timeout: .now() + .milliseconds(Int(timeoutMs))) == .timedOut {
                fail("receive timed out")
                connection.cancel()
                done.wait()
                return nil
            }
        } else {
            done.wait()
        }
        _ = finished
        return result
    }

    @objc public func sendBytes(_ bytes: UnsafeRawPointer, length: Int32) -> Bool {
        autoreleasepool { sendData(Data(bytes: bytes, count: Int(length))) }
    }

    @objc public func receiveInto(_ buffer: UnsafeMutableRawPointer, maxLength: Int32, timeoutMs: Int32) -> Int32 {
        autoreleasepool {
            guard let data = receiveMaxLength(maxLength, timeoutMs: timeoutMs) else { return -1 }
            data.copyBytes(to: buffer.assumingMemoryBound(to: UInt8.self), count: data.count)
            return Int32(data.count)
        }
    }

    @objc public func shutdownOutput() {
        connection.send(content: nil, contentContext: .finalMessage, isComplete: true, completion: .contentProcessed { _ in })
    }

    @objc public func close() { connection.cancel() }
}

@objc(FATlsListener)
public final class FATlsListener: NSObject {
    private let identity: FATlsIdentity
    private let requestedPort: Int32
    private let checkPeer: (Data) -> Bool
    private let queue = DispatchQueue(label: "com.fileapex.tls.listener")
    private let lock = NSLock()
    private let arrivals = DispatchSemaphore(value: 0)
    private var ready: [FATlsConnection] = []
    private var listener: NWListener?
    private var closed = false
    private var failureText = ""
    @objc public private(set) var port: Int32 = 0

    @objc public var failure: String { lock.lock(); defer { lock.unlock() }; return failureText }

    @objc public init(identity: FATlsIdentity, port: Int32, checkPeer: @escaping (Data) -> Bool) {
        self.identity = identity
        requestedPort = port
        self.checkPeer = checkPeer
        super.init()
    }

    @objc public func start() -> Bool {
        let parameters = tlsParameters(identity: identity, server: true, checkPeer: checkPeer, queue: queue)
        parameters.allowLocalEndpointReuse = true
        guard let created = try? NWListener(using: parameters, on: NWEndpoint.Port(rawValue: UInt16(requestedPort)) ?? .any) else {
            lock.lock(); failureText = "listener could not be created"; lock.unlock()
            return false
        }
        let started = DispatchSemaphore(value: 0)
        var finished = false
        created.stateUpdateHandler = { [weak self] state in
            switch state {
            case .ready:
                if !finished { finished = true; started.signal() }
            case .failed(let error):
                self?.lock.lock(); self?.failureText = "listener failed: \(error)"; self?.lock.unlock()
                if !finished { finished = true; started.signal() }
            default: break
            }
        }
        created.newConnectionHandler = { [weak self] accepted in
            guard let self else { accepted.cancel(); return }
            DispatchQueue.global().async {
                let connection = FATlsConnection(accepted: accepted)
                if connection.awaitReady(timeoutMs: 10_000) {
                    self.lock.lock(); self.ready.append(connection); self.lock.unlock()
                    self.arrivals.signal()
                }
            }
        }
        created.start(queue: queue)
        guard started.wait(timeout: .now() + 5) == .success, failure.isEmpty, let bound = created.port else {
            created.cancel()
            return false
        }
        listener = created
        port = Int32(bound.rawValue)
        return true
    }

    @objc public func acceptWithTimeoutMs(_ timeoutMs: Int32) -> FATlsConnection? {
        guard arrivals.wait(timeout: .now() + .milliseconds(Int(timeoutMs))) == .success else { return nil }
        lock.lock(); defer { lock.unlock() }
        return ready.isEmpty ? nil : ready.removeFirst()
    }

    @objc public func close() {
        lock.lock()
        closed = true
        let pending = ready
        ready = []
        lock.unlock()
        listener?.cancel()
        pending.forEach { $0.close() }
        arrivals.signal()
    }
}
