#import "SurfaceApplePlugin.h"
#import <CoreNFC/CoreNFC.h>

@interface SurfaceNDEF : NSObject <NFCNDEFReaderSessionDelegate>
@property(nonatomic, strong) NFCNDEFReaderSession *session;
@property(nonatomic, copy) SurfaceCompletion pending;
@property(nonatomic, copy) NSString *operation;
@property(nonatomic, strong) NFCNDEFMessage *message;
@property(nonatomic) BOOL busy;
@end

@implementation SurfaceNDEF
- (void)finish:(id)value error:(NSString *)error {
    if (!self.pending) return;
    SurfaceCompletion done = self.pending;
    self.pending = nil;
    [self.session invalidateSession];
    self.session = nil;
    self.message = nil;
    self.busy = NO;
    done(value, error);
}
- (void)readerSession:(NFCNDEFReaderSession *)session didInvalidateWithError:(NSError *)error {
    if (session == self.session) [self finish:nil error:error.localizedDescription];
}
- (void)received:(NFCNDEFMessage *)message {
    NSString *kind = message.records.count ? @"other" : @"empty";
    NSString *text = nil;
    for (NFCNDEFPayload *record in message.records) {
        NSLocale *locale = nil;
        text = [record wellKnownTypeTextPayloadWithLocale:&locale];
        if (text) { kind = @"text"; break; }
        if (record.wellKnownTypeURIPayload) kind = @"uri";
    }
    if ([self.operation isEqualToString:@"inspect"]) {
        [self finish:@{@"kind":kind, @"records":@(message.records.count),
            @"textBytes":@([text lengthOfBytesUsingEncoding:NSUTF8StringEncoding])} error:nil];
    } else [self finish:text error:text ? nil : @"No NDEF text record"];
}
- (void)readerSession:(NFCNDEFReaderSession *)session didDetectNDEFs:(NSArray<NFCNDEFMessage *> *)messages {
    if (session != self.session) return;
    if (self.message) [self finish:nil error:@"Tag cannot be written"];
    else [self received:messages.firstObject];
}
- (void)readerSession:(NFCNDEFReaderSession *)session didDetectTags:(NSArray<id<NFCNDEFTag>> *)tags {
    if (session != self.session || self.busy) return;
    if (tags.count != 1) { [self finish:nil error:@"Present one NFC tag"]; return; }
    self.busy = YES;
    id<NFCNDEFTag> tag = tags.firstObject;
    [session connectToTag:tag completionHandler:^(NSError *error) {
        if (session != self.session) return;
        if (error) { [self finish:nil error:error.localizedDescription]; return; }
        if (!self.message) {
            [tag readNDEFWithCompletionHandler:^(NFCNDEFMessage *message, NSError *failure) {
                if (session != self.session) return;
                if (failure) [self finish:nil error:failure.localizedDescription];
                else [self received:message];
            }];
            return;
        }
        [tag queryNDEFStatusWithCompletionHandler:^(NFCNDEFStatus status, NSUInteger capacity, NSError *failure) {
            if (session != self.session) return;
            if (failure || status != NFCNDEFStatusReadWrite || self.message.length > capacity) {
                [self finish:nil error:failure.localizedDescription ?: @"Tag read-only or too small"]; return;
            }
            [tag writeNDEF:self.message completionHandler:^(NSError *writeError) {
                if (session == self.session) [self finish:@YES error:writeError.localizedDescription];
            }];
        }];
    }];
}
@end

SURFACE_APPLE_PLUGIN(nfc, ^(NSString *op, NSDictionary *args, SurfaceCompletion done) {
    static SurfaceNDEF *reader;
    if ([op isEqualToString:@"available"]) { done(@(NFCNDEFReaderSession.readingAvailable), nil); return; }
    if ([op isEqualToString:@"cancel"]) {
        [reader finish:nil error:@"NFC cancelled"]; done(@YES, nil); return;
    }
    if (!NFCNDEFReaderSession.readingAvailable || reader.pending) { done(nil, @"NFC unavailable or busy"); return; }
    if (!reader) reader = [SurfaceNDEF new];
    if ([op isEqualToString:@"write"]) {
        NSString *text = args[@"text"];
        if (![text isKindOfClass:NSString.class] || !text.length || [text lengthOfBytesUsingEncoding:NSUTF8StringEncoding] > 32000) {
            done(nil, @"Invalid NDEF text"); return;
        }
        NFCNDEFPayload *record = [NFCNDEFPayload wellKnownTypeTextPayloadWithString:text locale:NSLocale.currentLocale];
        if (!record) { done(nil, @"Invalid NDEF encoding"); return; }
        reader.message = [[NFCNDEFMessage alloc] initWithNDEFRecords:@[record]];
    } else if (![op isEqualToString:@"read"] && ![op isEqualToString:@"inspect"]) {
        done(nil, @"Unknown NFC operation"); return;
    } else if ([op isEqualToString:@"inspect"] && ![args[@"includeId"] isEqual:@NO]) {
        done(nil, @"NDEF sessions do not expose tag identifiers"); return;
    }
    reader.operation = op;
    reader.pending = done;
    reader.session = [[NFCNDEFReaderSession alloc] initWithDelegate:reader queue:dispatch_get_main_queue()
        invalidateAfterFirstRead:NO];
    reader.session.alertMessage = @"Hold your iPhone near the NFC tag.";
    [reader.session beginSession];
})
