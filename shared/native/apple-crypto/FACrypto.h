#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/** CryptoKit operations for the Kotlin side. Every method returns nil on bad input or a failed check; no key material is logged. */
@interface FACrypto : NSObject
+ (nullable NSData *)aesGcmSealWithKey:(NSData *)key nonce:(NSData *)nonce aad:(NSData *)aad data:(NSData *)data;
+ (nullable NSData *)aesGcmOpenWithKey:(NSData *)key nonce:(NSData *)nonce aad:(NSData *)aad data:(NSData *)data;
+ (nullable NSData *)ed25519PublicKeyWithSeed:(NSData *)seed;
+ (nullable NSData *)ed25519SignWithSeed:(NSData *)seed message:(NSData *)message;
+ (BOOL)ed25519VerifyWithPublicKey:(NSData *)publicKey message:(NSData *)message signature:(NSData *)signature;
+ (nullable NSData *)p256GeneratePkcs8;
+ (nullable NSData *)p256PublicSpkiWithPkcs8:(NSData *)pkcs8;
+ (nullable NSData *)p256SignWithPkcs8:(NSData *)pkcs8 message:(NSData *)message;
+ (nullable NSData *)x25519PrivateKey;
+ (nullable NSData *)x25519PublicKeyWithPrivateKey:(NSData *)privateKey;
+ (nullable NSData *)x25519SharedSecretWithPrivateKey:(NSData *)privateKey peerPublicKey:(NSData *)peerPublicKey;
+ (nullable NSData *)hkdfSha256WithIkm:(NSData *)ikm salt:(NSData *)salt info:(NSData *)info length:(int)length;
@end

NS_ASSUME_NONNULL_END
