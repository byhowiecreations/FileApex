#!/bin/bash
# Builds FileApex.app for the iOS simulator without an Xcode project: Gradle links the Kotlin framework, swiftc builds the host, the bundle is ad-hoc signed.
# No developer account is needed. Simulator entitlements (Keychain access group) go into a Mach-O section like Xcode does; the simulator refuses them as a code signature entitlement, so the bundle is signed ad hoc without. Usage: iosApp/build-simulator-app.sh [release] [install]
# release: optimised like the store build. A Simulator below iOS 26 needs it, because the debug framework refers to every Apple function, also those the older system lacks.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
. "$ROOT/iosApp/stamp-version.sh"
KIND=Debug
if [ "${1:-}" = "release" ]; then KIND=Release; shift; fi
OUT="$ROOT/iosApp/build/simulator/FileApex.app"
cd "$ROOT"
rm -r "$OUT" 2>/dev/null || true
mkdir -p "$OUT"
# The sync task reads Xcode's build environment, so it is given the same variables.
SDK_NAME=iphonesimulator PLATFORM_NAME=iphonesimulator EFFECTIVE_PLATFORM_NAME=-iphonesimulator ARCHS=arm64 BUILT_PRODUCTS_DIR="$(dirname "$OUT")" TARGET_BUILD_DIR="$(dirname "$OUT")" CONTENTS_FOLDER_PATH="$(basename "$OUT")" UNLOCALIZED_RESOURCES_FOLDER_PATH="$(basename "$OUT")" \
    ./gradlew :iosApp:link${KIND}FrameworkIosSimulatorArm64 :iosApp:syncComposeResourcesForIos --console=plain
FRAMEWORK_DIR="$ROOT/iosApp/build/bin/iosSimulatorArm64/$([ "$KIND" = Release ] && echo release || echo debug)Framework"
SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"
xcrun --sdk iphonesimulator swiftc "$ROOT/iosApp/host/main.swift" "$ROOT/iosApp/host/ContinuedTransferTask.swift" -module-name FileApex -o "$OUT/FileApex" \
    -target arm64-apple-ios15.0-simulator -sdk "$SDK" -F "$FRAMEWORK_DIR" \
    -Xlinker -framework -Xlinker FileApexIos -Xlinker -rpath -Xlinker /usr/lib/swift \
    -framework UIKit -framework CryptoKit -framework Network -framework Security -framework Foundation \
    -framework Metal -framework MetalKit -framework CoreGraphics -framework CoreText -framework QuartzCore -framework AVFoundation -framework BackgroundTasks -framework UserNotifications \
    -Xlinker -sectcreate -Xlinker __TEXT -Xlinker __entitlements -Xlinker "$ROOT/iosApp/host/simulator.entitlements" \
    -lsqlite3 -lz -liconv -disable-autolinking-runtime-compatibility
cp "$ROOT/iosApp/host/Info.plist" "$OUT/Info.plist"
cp -R "$ROOT/iosApp/host/"*.lproj "$OUT/"
APPEX="$OUT/PlugIns/FileApexShare.appex"
mkdir -p "$APPEX"
xcrun --sdk iphonesimulator swiftc "$ROOT/iosApp/share/ShareViewController.swift" -o "$APPEX/FileApexShare" \
    -module-name FileApexShare -application-extension -target arm64-apple-ios15.0-simulator -sdk "$SDK" \
    -F "$FRAMEWORK_DIR" -Xlinker -framework -Xlinker FileApexIos \
    -Xlinker -e -Xlinker _NSExtensionMain -Xlinker -rpath -Xlinker /usr/lib/swift \
    -framework UIKit -framework UniformTypeIdentifiers -framework Foundation -framework CryptoKit -framework Network -framework Security \
    -framework Metal -framework MetalKit -framework CoreGraphics -framework CoreText -framework QuartzCore -framework AVFoundation -framework UserNotifications \
    -Xlinker -sectcreate -Xlinker __TEXT -Xlinker __entitlements -Xlinker "$ROOT/iosApp/share/simulator.entitlements" \
    -lsqlite3 -lz -liconv -disable-autolinking-runtime-compatibility
cp "$ROOT/iosApp/share/Info.plist" "$APPEX/Info.plist"
cp "$ROOT/iosApp/host/PrivacyInfo.xcprivacy" "$OUT/PrivacyInfo.xcprivacy"
cp "$ROOT/iosApp/share/PrivacyInfo.xcprivacy" "$APPEX/PrivacyInfo.xcprivacy"
stamp_version "$OUT/Info.plist"
stamp_version "$APPEX/Info.plist"
codesign --force --sign - "$APPEX"
codesign --force --sign - "$OUT"
echo "built $OUT"
if [ "${1:-}" = "install" ]; then
    xcrun simctl install booted "$OUT"
    xcrun simctl launch booted com.fileapex.ios
fi
