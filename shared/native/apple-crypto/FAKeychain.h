#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/** Generic password items in the Keychain, readable after the first unlock and never copied to another device. */
@interface FAKeychain : NSObject
/** The stored bytes, or nil when there is no item. [status] receives the OSStatus (0 or -25300 when absent). */
+ (nullable NSData *)readWithService:(NSString *)service account:(NSString *)account status:(int *)status;
/** Adds or replaces the item. Returns the OSStatus, 0 on success. */
+ (int)writeWithService:(NSString *)service account:(NSString *)account data:(NSData *)data;
+ (int)deleteWithService:(NSString *)service account:(NSString *)account;
@end

NS_ASSUME_NONNULL_END
