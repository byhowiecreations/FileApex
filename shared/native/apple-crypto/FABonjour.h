#import <Foundation/Foundation.h>

NS_ASSUME_NONNULL_BEGIN

/** Registers a Bonjour service for a port that another component already serves. */
@interface FABonjourAdvertiser : NSObject
/** Gets the system's answer (a DNSServiceErrorType) to each registration, on the Bonjour queue. */
@property (nonatomic, copy, nullable) void (^onReply)(int errorCode);
- (BOOL)startWithName:(NSString *)name type:(NSString *)type port:(int)port txt:(NSDictionary<NSString *, NSString *> *)txt;
- (void)stop;
@end

/** Browses for a service type; each instance is reported as an IPv4 address, a port, the instance name and its TXT record. */
@interface FABonjourBrowser : NSObject
- (instancetype)initWithOnFound:(void (^)(NSString *host, int port, NSString *name, NSDictionary<NSString *, NSString *> *txt))onFound
                         onLost:(void (^)(NSString *name))onLost;
- (BOOL)startWithType:(NSString *)type;
- (void)stop;
@end

NS_ASSUME_NONNULL_END
