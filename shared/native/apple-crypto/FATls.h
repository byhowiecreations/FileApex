#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/** Decides whether the peer's P-256 SubjectPublicKeyInfo (91 bytes) is acceptable. Called on a network queue during the handshake. */
typedef BOOL (^FAPeerKeyCheck)(NSData *spki);

/** This device's TLS key and self-signed certificate, held in the Keychain (after first unlock, this device only). */
@interface FATlsIdentity : NSObject
@property (nonatomic, readonly) NSData *spki;
@property (nonatomic, readonly) NSData *certificateDER;
/** When the certificate stops being valid, epoch milliseconds; 0 when unreadable. */
@property (nonatomic, readonly) int64_t notAfterEpochMs;
/** ECDSA with SHA-256 by the Keychain key, X9.62 DER. */
- (nullable NSData *)sign:(NSData *)message;
/** A new key replaces the one under the label. beforeSwap gets the new SPKI while the old key still exists and returns NO to abandon the swap. */
+ (nullable FATlsIdentity *)replaceWithLabel:(NSString *)label validityDays:(int)validityDays beforeSwap:(BOOL (^)(NSData *newSpki))beforeSwap;
+ (nullable FATlsIdentity *)loadWithLabel:(NSString *)label;
+ (nullable FATlsIdentity *)createWithLabel:(NSString *)label validityDays:(int)validityDays;
/** A new certificate on the same key, so the pin is unchanged. */
+ (nullable FATlsIdentity *)reissueWithLabel:(NSString *)label validityDays:(int)validityDays;
+ (BOOL)deleteWithLabel:(NSString *)label;
@end

/** One established TLS 1.2/1.3 connection with blocking send and receive. Use off the main thread. */
@interface FATlsConnection : NSObject
@property (nonatomic, readonly, copy) NSString *failure;
/** The peer's SPKI once the handshake is done. */
@property (nonatomic, readonly, nullable) NSData *peerSpki;
/** The remote IP address without a scope id, empty when unknown. */
@property (nonatomic, readonly, copy) NSString *remoteHost;
- (instancetype)initWithHost:(NSString *)host port:(int)port identity:(FATlsIdentity *)identity checkPeer:(FAPeerKeyCheck)checkPeer;
- (BOOL)connectWithTimeoutMs:(int)timeoutMs;
- (BOOL)sendData:(NSData *)data;
/** The bytes read, an empty NSData at the end of the stream, or nil on failure or timeout (see failure). */
- (nullable NSData *)receiveMaxLength:(int)maxLength timeoutMs:(int)timeoutMs;
/**
 * The same two calls on the caller's own memory. An NSData given to or taken from Kotlin lives until Kotlin's collector
 * runs, which counts only the small wrapper, so a long transfer over NSData can hold hundreds of megabytes.
 */
- (BOOL)sendBytes:(const void *)bytes length:(int)length;
/** The number of bytes placed in buffer, 0 at the end of the stream, or -1 on failure or timeout (see failure). */
- (int)receiveInto:(void *)buffer maxLength:(int)maxLength timeoutMs:(int)timeoutMs;
- (void)shutdownOutput;
- (void)close;
@end

@interface FATlsListener : NSObject
@property (nonatomic, readonly) int port;
@property (nonatomic, readonly, copy) NSString *failure;
- (instancetype)initWithIdentity:(FATlsIdentity *)identity port:(int)port checkPeer:(FAPeerKeyCheck)checkPeer;
- (BOOL)start;
/** The next connection whose handshake passed the check, or nil after the timeout or once closed. */
- (nullable FATlsConnection *)acceptWithTimeoutMs:(int)timeoutMs;
- (void)close;
@end

NS_ASSUME_NONNULL_END
