import CryptoKit
import Foundation

@objc(FACrypto)
public final class FACrypto: NSObject {
    @objc public static func aesGcmSeal(withKey key: Data, nonce: Data, aad: Data, data: Data) -> Data? {
        guard key.count == 32, nonce.count == 12,
              let gcmNonce = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.seal(data, using: SymmetricKey(data: key), nonce: gcmNonce, authenticating: aad)
        else { return nil }
        return box.ciphertext + box.tag
    }

    @objc public static func aesGcmOpen(withKey key: Data, nonce: Data, aad: Data, data: Data) -> Data? {
        guard key.count == 32, nonce.count == 12, data.count >= 16,
              let gcmNonce = try? AES.GCM.Nonce(data: nonce),
              let box = try? AES.GCM.SealedBox(nonce: gcmNonce, ciphertext: data.prefix(data.count - 16), tag: data.suffix(16))
        else { return nil }
        return try? AES.GCM.open(box, using: SymmetricKey(data: key), authenticating: aad)
    }

    @objc public static func ed25519PublicKey(withSeed seed: Data) -> Data? {
        guard seed.count == 32, let key = try? Curve25519.Signing.PrivateKey(rawRepresentation: seed) else { return nil }
        return key.publicKey.rawRepresentation
    }

    @objc public static func ed25519Sign(withSeed seed: Data, message: Data) -> Data? {
        guard seed.count == 32, let key = try? Curve25519.Signing.PrivateKey(rawRepresentation: seed) else { return nil }
        return try? key.signature(for: message)
    }

    @objc public static func ed25519Verify(withPublicKey publicKey: Data, message: Data, signature: Data) -> Bool {
        guard publicKey.count == 32, signature.count == 64,
              let key = try? Curve25519.Signing.PublicKey(rawRepresentation: publicKey)
        else { return false }
        return key.isValidSignature(signature, for: message)
    }

    /// A new P-256 signing key as PKCS#8 DER, the encoding the JVM stores.
    @objc public static func p256GeneratePkcs8() -> Data? {
        P256.Signing.PrivateKey().derRepresentation
    }

    @objc public static func p256PublicSpki(withPkcs8 pkcs8: Data) -> Data? {
        guard let key = try? P256.Signing.PrivateKey(derRepresentation: pkcs8) else { return nil }
        return key.publicKey.derRepresentation
    }

    /// ECDSA with SHA-256, signature as X9.62 DER like SHA256withECDSA.
    @objc public static func p256Sign(withPkcs8 pkcs8: Data, message: Data) -> Data? {
        guard let key = try? P256.Signing.PrivateKey(derRepresentation: pkcs8),
              let signature = try? key.signature(for: message) else { return nil }
        return signature.derRepresentation
    }

    @objc public static func x25519PrivateKey() -> Data? {
        Curve25519.KeyAgreement.PrivateKey().rawRepresentation
    }

    @objc public static func x25519PublicKey(withPrivateKey privateKey: Data) -> Data? {
        guard privateKey.count == 32, let key = try? Curve25519.KeyAgreement.PrivateKey(rawRepresentation: privateKey) else { return nil }
        return key.publicKey.rawRepresentation
    }

    @objc public static func x25519SharedSecret(withPrivateKey privateKey: Data, peerPublicKey: Data) -> Data? {
        guard privateKey.count == 32, peerPublicKey.count == 32,
              let key = try? Curve25519.KeyAgreement.PrivateKey(rawRepresentation: privateKey),
              let peer = try? Curve25519.KeyAgreement.PublicKey(rawRepresentation: peerPublicKey),
              let secret = try? key.sharedSecretFromKeyAgreement(with: peer)
        else { return nil }
        return secret.withUnsafeBytes { Data($0) }
    }

    @objc public static func hkdfSha256(withIkm ikm: Data, salt: Data, info: Data, length: Int32) -> Data? {
        guard length >= 0, length <= 255 * 32 else { return nil }
        let derived = HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: ikm), salt: salt, info: info, outputByteCount: Int(length))
        return derived.withUnsafeBytes { Data($0) }
    }
}
