import Foundation
import dnssd

private func ipv4(_ address: UnsafePointer<sockaddr>) -> String? {
    guard address.pointee.sa_family == sa_family_t(AF_INET) else { return nil }
    return address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { pointer in
        var addr = pointer.pointee.sin_addr
        var buffer = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
        guard inet_ntop(AF_INET, &addr, &buffer, socklen_t(INET_ADDRSTRLEN)) != nil else { return nil }
        return String(cString: buffer)
    }
}

/// Registers a service for a port that another component (the HTTP server) already listens on.
@objc(FABonjourAdvertiser)
public final class FABonjourAdvertiser: NSObject {
    private static let policyDenied: DNSServiceErrorType = -65570

    private struct Registration { let name: String; let type: String; let port: Int32; let txt: [String: String] }

    /// Gets the system's answer to each registration, on the Bonjour queue.
    @objc public var onReply: ((Int32) -> Void)?

    private var ref: DNSServiceRef?
    private var wanted: Registration?
    private var retryDelay = 1.0
    private let queue = DispatchQueue(label: "com.fileapex.bonjour.advertise")
    private let lock = NSLock()

    @objc public func start(withName name: String, type: String, port: Int32, txt: [String: String]) -> Bool {
        lock.lock(); wanted = Registration(name: name, type: type, port: port, txt: txt); lock.unlock()
        return register()
    }

    @objc public func stop() {
        lock.lock(); wanted = nil; lock.unlock()
        release()
    }

    private func release() {
        lock.lock(); let service = ref; ref = nil; lock.unlock()
        if let service { DNSServiceRefDeallocate(service) }
    }

    private func register() -> Bool {
        release()
        lock.lock(); let target = wanted; lock.unlock()
        guard let target else { return false }
        var created: DNSServiceRef?
        var record = TXTRecordRef()
        TXTRecordCreate(&record, 0, nil)
        defer { TXTRecordDeallocate(&record) }
        for (key, value) in target.txt {
            let bytes = Array(value.utf8)
            guard bytes.count <= 255, TXTRecordSetValue(&record, key, UInt8(bytes.count), bytes) == kDNSServiceErr_NoError else { return false }
        }
        let context = Unmanaged.passUnretained(self).toOpaque()
        let status = DNSServiceRegister(&created, 0, 0, target.name, target.type, nil, nil, UInt16(truncatingIfNeeded: target.port).bigEndian, TXTRecordGetLength(&record), TXTRecordGetBytesPtr(&record), { _, _, errorCode, _, _, _, context in
            guard let context else { return }
            Unmanaged<FABonjourAdvertiser>.fromOpaque(context).takeUnretainedValue().registrationReplied(errorCode: errorCode)
        }, context)
        guard status == kDNSServiceErr_NoError, let service = created else { return false }
        lock.lock(); ref = service; lock.unlock()
        return DNSServiceSetDispatchQueue(service, queue) == kDNSServiceErr_NoError
    }

    /** The system drops a registration when its connection goes defunct, for example after the app was suspended; it is made again. */
    private func registrationReplied(errorCode: DNSServiceErrorType) {
        onReply?(errorCode)
        if errorCode == kDNSServiceErr_NoError { lock.lock(); retryDelay = 1.0; lock.unlock(); return }
        // Name conflicts are renamed by the system, and a denied Local Network permission only the owner can change.
        if errorCode == kDNSServiceErr_NameConflict || errorCode == Self.policyDenied { return }
        lock.lock(); let delay = retryDelay; retryDelay = min(retryDelay * 2, 30.0); lock.unlock()
        queue.asyncAfter(deadline: .now() + delay) { [weak self] in
            guard let self else { return }
            self.lock.lock(); let stillWanted = self.wanted != nil; self.lock.unlock()
            if stillWanted { _ = self.register() }
        }
    }

    deinit { stop() }
}

private final class ResolveJob {
    let owner: FABonjourBrowser
    let name: String
    var resolveRef: DNSServiceRef?
    var addressRef: DNSServiceRef?
    var port: Int32 = 0
    var txt: [String: String] = [:]
    var done = false
    init(owner: FABonjourBrowser, name: String) { self.owner = owner; self.name = name }

    func finish() {
        if let r = resolveRef { DNSServiceRefDeallocate(r); resolveRef = nil }
        if let a = addressRef { DNSServiceRefDeallocate(a); addressRef = nil }
        owner.forget(self)
    }
}

private let addressReply: DNSServiceGetAddrInfoReply = { _, flags, _, status, _, address, _, context in
    guard let context else { return }
    let job = Unmanaged<ResolveJob>.fromOpaque(context).takeUnretainedValue()
    guard !job.done, status == kDNSServiceErr_NoError, flags & kDNSServiceFlagsAdd != 0,
          let address, let host = ipv4(address) else { return }
    job.done = true
    job.owner.report(host: host, port: job.port, name: job.name, txt: job.txt)
    job.finish()
}

private func parseTxt(_ length: UInt16, _ bytes: UnsafePointer<UInt8>?) -> [String: String] {
    guard let bytes, length > 0 else { return [:] }
    var result: [String: String] = [:]
    for index in 0..<TXTRecordGetCount(length, bytes) {
        var key = [CChar](repeating: 0, count: 256)
        var valueLength: UInt8 = 0
        var valuePointer: UnsafeRawPointer?
        guard TXTRecordGetItemAtIndex(length, bytes, index, 256, &key, &valueLength, &valuePointer) == kDNSServiceErr_NoError else { continue }
        let value = valuePointer.map { String(decoding: UnsafeRawBufferPointer(start: $0, count: Int(valueLength)), as: UTF8.self) } ?? ""
        result[String(cString: key)] = value
    }
    return result
}

private let resolveReply: DNSServiceResolveReply = { sdRef, _, interface, status, _, hostTarget, port, txtLength, txtRecord, context in
    guard let context else { return }
    let job = Unmanaged<ResolveJob>.fromOpaque(context).takeUnretainedValue()
    guard status == kDNSServiceErr_NoError, let hostTarget, job.addressRef == nil else { return }
    job.port = Int32(UInt16(bigEndian: port))
    job.txt = parseTxt(txtLength, txtRecord)
    var address: DNSServiceRef?
    let result = DNSServiceGetAddrInfo(&address, 0, interface, DNSServiceProtocol(kDNSServiceProtocol_IPv4), hostTarget, addressReply, context)
    guard result == kDNSServiceErr_NoError, let started = address else { job.finish(); return }
    job.addressRef = started
    DNSServiceSetDispatchQueue(started, job.owner.queue)
    if let r = job.resolveRef { DNSServiceRefDeallocate(r); job.resolveRef = nil }
}

private let browseReply: DNSServiceBrowseReply = { _, flags, interface, status, name, type, domain, context in
    guard let context, status == kDNSServiceErr_NoError, let name, let type, let domain else { return }
    let owner = Unmanaged<FABonjourBrowser>.fromOpaque(context).takeUnretainedValue()
    guard flags & kDNSServiceFlagsAdd != 0 else { owner.lose(name: String(cString: name)); return }
    owner.resolve(name: String(cString: name), type: String(cString: type), domain: String(cString: domain), interface: interface)
}

/// Browses for a service type and reports each instance as an IPv4 address, a port, the instance name and its TXT record.
@objc(FABonjourBrowser)
public final class FABonjourBrowser: NSObject {
    let queue = DispatchQueue(label: "com.fileapex.bonjour.browse")
    private let onFound: (String, Int32, String, [String: String]) -> Void
    private let onLost: (String) -> Void
    private var browseRef: DNSServiceRef?
    private var jobs: [ObjectIdentifier: ResolveJob] = [:]
    private let lock = NSLock()

    @objc(initWithOnFound:onLost:) public init(onFound: @escaping (String, Int32, String, [String: String]) -> Void, onLost: @escaping (String) -> Void) {
        self.onFound = onFound
        self.onLost = onLost
    }

    @objc public func start(withType type: String) -> Bool {
        stop()
        var created: DNSServiceRef?
        let status = DNSServiceBrowse(&created, 0, 0, type, nil, browseReply, Unmanaged.passUnretained(self).toOpaque())
        guard status == kDNSServiceErr_NoError, let service = created else { return false }
        lock.lock(); browseRef = service; lock.unlock()
        return DNSServiceSetDispatchQueue(service, queue) == kDNSServiceErr_NoError
    }

    @objc public func stop() {
        lock.lock()
        let service = browseRef
        browseRef = nil
        let pending = Array(jobs.values)
        jobs.removeAll()
        lock.unlock()
        if let service { DNSServiceRefDeallocate(service) }
        // A browse that is stopped must not leave resolves that could still call back into this object.
        queue.sync { pending.forEach { job in job.done = true; if let r = job.resolveRef { DNSServiceRefDeallocate(r) }; if let a = job.addressRef { DNSServiceRefDeallocate(a) }; job.resolveRef = nil; job.addressRef = nil } }
    }

    deinit { stop() }

    fileprivate func resolve(name: String, type: String, domain: String, interface: UInt32) {
        let job = ResolveJob(owner: self, name: name)
        lock.lock(); jobs[ObjectIdentifier(job)] = job; lock.unlock()
        var created: DNSServiceRef?
        let status = DNSServiceResolve(&created, 0, interface, name, type, domain, resolveReply, Unmanaged.passUnretained(job).toOpaque())
        guard status == kDNSServiceErr_NoError, let started = created else { forget(job); return }
        job.resolveRef = started
        DNSServiceSetDispatchQueue(started, queue)
    }

    fileprivate func forget(_ job: ResolveJob) {
        lock.lock(); jobs.removeValue(forKey: ObjectIdentifier(job)); lock.unlock()
    }

    fileprivate func report(host: String, port: Int32, name: String, txt: [String: String]) { onFound(host, port, name, txt) }

    fileprivate func lose(name: String) { onLost(name) }
}
