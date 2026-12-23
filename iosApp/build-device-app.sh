#!/bin/bash
# Builds FileApex.app for an iPhone without an Xcode project: Gradle links the arm64 Kotlin framework, swiftc builds the host.
# Signing needs an Apple ID registered in Xcode (a free one works, the profile then lasts 7 days):
#   FILEAPEX_IOS_TEAM      10 character team id of the signing certificate
#   FILEAPEX_IOS_IDENTITY  codesign identity name or hash, from: security find-identity -v -p codesigning
#   FILEAPEX_IOS_PROFILE   path to the .mobileprovision for com.fileapex.ios (Xcode keeps them in ~/Library/Developer/Xcode/UserData/Provisioning Profiles)
#   FILEAPEX_IOS_SHARE_PROFILE  the same for com.fileapex.ios.share, the share sheet extension; both profiles need the group.com.fileapex.ios app group
#   (iosApp/signing/HelperProj.xcodeproj makes Xcode issue both, with FILEAPEX_IOS_TEAM set: xcodebuild -project iosApp/signing/HelperProj.xcodeproj -scheme HelperApp -destination generic/platform=iOS -allowProvisioningUpdates build)
# Without them the app is built unsigned, which proves the link but cannot be installed.
# Usage: iosApp/build-device-app.sh [install [device-id]]  (device ids: xcrun devicectl list devices)
#        iosApp/build-device-app.sh release   optimised build for TestFlight and the App Store, packed as iosApp/build/release/FileApex.ipa.
#        It needs an Apple Distribution identity and App Store profiles in the same four variables; without them the .ipa is unsigned and cannot be uploaded.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
. "$ROOT/iosApp/stamp-version.sh"
MODE="${1:-}"
case "$MODE" in
    release) KIND=release; LINK=linkReleaseFrameworkIosArm64; SWIFT_FLAGS=(-O -g) ;;
    ""|install) KIND=device; LINK=linkDebugFrameworkIosArm64; SWIFT_FLAGS=() ;;
    *) echo "unknown argument: $MODE" >&2; exit 2 ;;
esac
OUT="$ROOT/iosApp/build/$KIND/FileApex.app"
cd "$ROOT"
rm -r "$OUT" 2>/dev/null || true
mkdir -p "$OUT"
SDK_NAME=iphoneos PLATFORM_NAME=iphoneos EFFECTIVE_PLATFORM_NAME=-iphoneos ARCHS=arm64 BUILT_PRODUCTS_DIR="$(dirname "$OUT")" TARGET_BUILD_DIR="$(dirname "$OUT")" CONTENTS_FOLDER_PATH="$(basename "$OUT")" UNLOCALIZED_RESOURCES_FOLDER_PATH="$(basename "$OUT")" \
    ./gradlew ":iosApp:$LINK" :iosApp:syncComposeResourcesForIos --console=plain
FRAMEWORK_DIR="$ROOT/iosApp/build/bin/iosArm64/$([ "$KIND" = release ] && echo release || echo debug)Framework"
SDK="$(xcrun --sdk iphoneos --show-sdk-path)"
xcrun --sdk iphoneos swiftc "$ROOT/iosApp/host/main.swift" -o "$OUT/FileApex" \
    -target arm64-apple-ios14.0 ${SWIFT_FLAGS[@]+"${SWIFT_FLAGS[@]}"} -sdk "$SDK" -F "$FRAMEWORK_DIR" \
    -Xlinker -framework -Xlinker FileApexIos -Xlinker -rpath -Xlinker /usr/lib/swift \
    -framework UIKit -framework CryptoKit -framework Network -framework Security -framework Foundation \
    -framework Metal -framework MetalKit -framework CoreGraphics -framework CoreText -framework QuartzCore -framework AVFoundation -framework UserNotifications \
    -lsqlite3 -lz -liconv -disable-autolinking-runtime-compatibility
cp "$ROOT/iosApp/host/Info.plist" "$OUT/Info.plist"
ICON_PLIST="$ROOT/iosApp/build/$KIND/icon-info.plist"
xcrun actool "$ROOT/iosApp/host/Assets.xcassets" --compile "$OUT" --platform iphoneos --minimum-deployment-target 14.0 \
    --app-icon AppIcon --output-partial-info-plist "$ICON_PLIST" --target-device iphone --target-device ipad > /dev/null
/usr/libexec/PlistBuddy -c "Merge $ICON_PLIST" "$OUT/Info.plist"
APPEX="$OUT/PlugIns/FileApexShare.appex"
mkdir -p "$APPEX"
xcrun --sdk iphoneos swiftc "$ROOT/iosApp/share/ShareViewController.swift" -o "$APPEX/FileApexShare" \
    -module-name FileApexShare -application-extension -target arm64-apple-ios14.0 ${SWIFT_FLAGS[@]+"${SWIFT_FLAGS[@]}"} -sdk "$SDK" \
    -F "$FRAMEWORK_DIR" -Xlinker -framework -Xlinker FileApexIos \
    -Xlinker -e -Xlinker _NSExtensionMain -Xlinker -rpath -Xlinker /usr/lib/swift \
    -framework UIKit -framework UniformTypeIdentifiers -framework Foundation -framework CryptoKit -framework Network -framework Security \
    -framework Metal -framework MetalKit -framework CoreGraphics -framework CoreText -framework QuartzCore -framework AVFoundation -framework UserNotifications \
    -lsqlite3 -lz -liconv -disable-autolinking-runtime-compatibility
cp "$ROOT/iosApp/share/Info.plist" "$APPEX/Info.plist"
cp "$ROOT/iosApp/host/PrivacyInfo.xcprivacy" "$OUT/PrivacyInfo.xcprivacy"
cp "$ROOT/iosApp/share/PrivacyInfo.xcprivacy" "$APPEX/PrivacyInfo.xcprivacy"
# Xcode writes these build facts into every bundle and App Store Connect refuses one without them.
stamp_build_facts() {
    local plist="$1" version build xcode
    version="$(xcrun --sdk iphoneos --show-sdk-version)"
    build="$(xcrun --sdk iphoneos --show-sdk-build-version)"
    xcode="$(xcodebuild -version | awk '/^Xcode/ {split($2, v, "."); printf "%02d%d%d", v[1], v[2], v[3]}')"
    plutil -replace CFBundleSupportedPlatforms -json '["iPhoneOS"]' "$plist"
    plutil -replace DTPlatformName -string iphoneos "$plist"
    plutil -replace DTPlatformVersion -string "$version" "$plist"
    plutil -replace DTPlatformBuild -string "$build" "$plist"
    plutil -replace DTSDKName -string "iphoneos$version" "$plist"
    plutil -replace DTSDKBuild -string "$build" "$plist"
    plutil -replace DTXcode -string "$xcode" "$plist"
    plutil -replace DTXcodeBuild -string "$(xcodebuild -version | awk '/^Build version/ {print $3}')" "$plist"
    plutil -replace DTCompiler -string com.apple.compilers.llvm.clang.1_0 "$plist"
    plutil -replace BuildMachineOSBuild -string "$(sw_vers -buildVersion)" "$plist"
    plutil -convert binary1 "$plist"
}
stamp_version "$OUT/Info.plist"
stamp_version "$APPEX/Info.plist"
stamp_build_facts "$OUT/Info.plist"
stamp_build_facts "$APPEX/Info.plist"
if [ "$KIND" = release ]; then
    # swiftc -g leaves the crash symbols beside each binary; they are kept for reading crash reports, outside the app.
    for symbols in "$OUT/FileApex.dSYM" "$APPEX/FileApexShare.dSYM"; do
        kept="$ROOT/iosApp/build/release/$(basename "$symbols")"
        if [ -d "$kept" ]; then rm -r "$kept"; fi
        mv "$symbols" "$kept"
    done
    xcrun strip -x "$OUT/FileApex" "$APPEX/FileApexShare"
fi
pack_release() {
    [ "$KIND" = release ] || return 0
    local stage="$ROOT/iosApp/build/release/stage"
    if [ -d "$stage" ]; then rm -r "$stage"; fi
    mkdir -p "$stage/Payload"
    ditto --norsrc --noextattr "$OUT" "$stage/Payload/FileApex.app"
    if [ -n "$(find "$stage/Payload" -name '*.dSYM')" ]; then echo "debug symbols left inside the app" >&2; return 1; fi
    ditto -c -k --norsrc --noextattr --keepParent "$stage/Payload" "$ROOT/iosApp/build/release/FileApex.ipa"
    rm -r "$stage"
    echo "packed $ROOT/iosApp/build/release/FileApex.ipa"
}
if [ -z "${FILEAPEX_IOS_TEAM:-}" ] || [ -z "${FILEAPEX_IOS_IDENTITY:-}" ] || [ -z "${FILEAPEX_IOS_PROFILE:-}" ] || [ -z "${FILEAPEX_IOS_SHARE_PROFILE:-}" ]; then
    echo "built $OUT (unsigned: set FILEAPEX_IOS_TEAM, FILEAPEX_IOS_IDENTITY, FILEAPEX_IOS_PROFILE and FILEAPEX_IOS_SHARE_PROFILE to sign it)"
    pack_release
    exit 0
fi
GROUP="group.com.fileapex.ios"
# A development profile allows a debugger and iOS refuses a build that says otherwise; a store profile forbids it.
DEBUGGABLE="$(security cms -D -i "$FILEAPEX_IOS_PROFILE" | plutil -extract Entitlements.get-task-allow raw -)"
write_entitlements() {
    local keychain="<string>${FILEAPEX_IOS_TEAM}.$2</string>"
    if [ -n "${3:-}" ]; then keychain="$keychain<string>${FILEAPEX_IOS_TEAM}.$3</string>"; fi
    cat > "$1" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>application-identifier</key><string>${FILEAPEX_IOS_TEAM}.$2</string>
    <key>com.apple.developer.team-identifier</key><string>${FILEAPEX_IOS_TEAM}</string>
    <key>com.apple.security.application-groups</key><array><string>${GROUP}</string></array>
    <key>keychain-access-groups</key><array>${keychain}</array>
    <key>get-task-allow</key><${DEBUGGABLE}/>
</dict>
</plist>
PLIST
}
cp "$FILEAPEX_IOS_SHARE_PROFILE" "$APPEX/embedded.mobileprovision"
write_entitlements "$ROOT/iosApp/build/$KIND/share.entitlements" com.fileapex.ios.share com.fileapex.ios
codesign --force --sign "$FILEAPEX_IOS_IDENTITY" --entitlements "$ROOT/iosApp/build/$KIND/share.entitlements" "$APPEX"
cp "$FILEAPEX_IOS_PROFILE" "$OUT/embedded.mobileprovision"
write_entitlements "$ROOT/iosApp/build/$KIND/device.entitlements" com.fileapex.ios
codesign --force --sign "$FILEAPEX_IOS_IDENTITY" --entitlements "$ROOT/iosApp/build/$KIND/device.entitlements" "$OUT"
codesign --verify --strict "$OUT"
echo "built and signed $OUT"
pack_release
if [ "$MODE" = "install" ]; then
    DEVICE="${2:-}"
    if [ -z "$DEVICE" ]; then
        DEVICE="$(xcrun devicectl list devices 2>/dev/null | awk '$0 !~ /simulated/ && $0 ~ /connected|available/ {for (i=1;i<=NF;i++) if ($i ~ /^[0-9A-F]{8}-[0-9A-F]{4}-/) {print $i; exit}}')"
    fi
    [ -n "$DEVICE" ] || { echo "no iPhone found: connect it, unlock it, and trust this Mac"; exit 1; }
    xcrun devicectl device install app --device "$DEVICE" "$OUT"
    xcrun devicectl device process launch --device "$DEVICE" com.fileapex.ios
fi
