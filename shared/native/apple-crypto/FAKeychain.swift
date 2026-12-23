import Foundation
import Security

@objc(FAKeychain)
public final class FAKeychain: NSObject {
    private static func query(_ service: String, _ account: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account]
    }

    @objc public static func read(withService service: String, account: String, status: UnsafeMutablePointer<Int32>) -> Data? {
        var q = query(service, account)
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let code = SecItemCopyMatching(q as CFDictionary, &result)
        status.pointee = code
        return code == errSecSuccess ? result as? Data : nil
    }

    @objc public static func write(withService service: String, account: String, data: Data) -> Int32 {
        var attributes = query(service, account)
        let update = SecItemUpdate(attributes as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if update != errSecItemNotFound { return update }
        attributes[kSecValueData as String] = data
        attributes[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(attributes as CFDictionary, nil)
    }

    @objc public static func delete(withService service: String, account: String) -> Int32 {
        let code = SecItemDelete(query(service, account) as CFDictionary)
        return code == errSecItemNotFound ? errSecSuccess : code
    }
}
