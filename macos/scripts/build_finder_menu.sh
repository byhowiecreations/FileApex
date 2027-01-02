#!/usr/bin/env bash
# Build FileApexFinderMenu.appex (top-level "FileApex >" Finder right-click submenu) as a Universal binary.
# Built for BOTH Developer ID and self-signed modes.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
MACOS="$ROOT/macos"
SRC="$MACOS/FinderMenuExtension"
OUT="$MACOS/build/FinderMenu"
SDK="$(xcrun --sdk macosx --show-sdk-path)"
MODCACHE="$MACOS/build/finder-menu-module-cache"
mkdir -p "$OUT" "$MODCACHE"

APPEX="$OUT/FileApexFinderMenu.appex"
rm -rf "$APPEX"
mkdir -p "$APPEX/Contents/MacOS" "$APPEX/Contents/Resources"
cp "$SRC/Info.plist" "$APPEX/Contents/Info.plist"

SHARED_SOURCES=(
  "$MACOS/Shared/FileApexPaths.swift"
  "$MACOS/Shared/AppCopy.swift"
  "$MACOS/Shared/FileApexSendHandoff.swift"
)

ARM_BIN="$OUT/FileApexFinderMenu_arm64"
X64_BIN="$OUT/FileApexFinderMenu_x86_64"

for pair in "arm64:$ARM_BIN" "x86_64:$X64_BIN"; do
  arch="${pair%%:*}"
  bin="${pair#*:}"
  swiftc -O \
    -sdk "$SDK" \
    -target "${arch}-apple-macosx14.0" \
    -module-name FileApexFinderMenu \
    -module-cache-path "$MODCACHE" \
    -Xcc -fmodules-cache-path="$MODCACHE" \
    -application-extension \
    -parse-as-library \
    -framework FinderSync -framework AppKit -framework Foundation -framework UniformTypeIdentifiers \
    -Xlinker -e -Xlinker _NSExtensionMain \
    -o "$bin" \
    "$SRC/FileApexFinderMenu.swift" \
    "$SRC/FinderMenuTargets.swift" \
    "${SHARED_SOURCES[@]}"
done

lipo -create -output "$APPEX/Contents/MacOS/FileApexFinderMenu" "$ARM_BIN" "$X64_BIN"
rm -f "$ARM_BIN" "$X64_BIN"
rm -rf "$MODCACHE"
chmod -R a+rX "$APPEX"
codesign --force --sign - --entitlements "$SRC/FinderMenuExtension.entitlements" "$APPEX"
chmod -R a+rX "$APPEX"
echo "Built Universal FileApexFinderMenu.appex"
