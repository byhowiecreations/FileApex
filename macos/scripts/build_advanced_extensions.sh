#!/usr/bin/env bash
# Build Developer-ID-only macOS extensions (AppIntents, WidgetKit, Finder File Provider) as Universal .appex bundles.
# Skipped automatically when FILEAPEX_MAC_SIGN_MODE=self-signed.
set -euo pipefail

if [[ "${FILEAPEX_MAC_SIGN_MODE:-developer-id}" == "self-signed" ]]; then
  echo "Skipping advanced macOS extensions (FILEAPEX_MAC_SIGN_MODE=self-signed)."
  exit 0
fi

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
MACOS="$ROOT/macos"
OUT="$MACOS/build/AdvancedExtensions"
SDK="$(xcrun --sdk macosx --show-sdk-path)"
MODCACHE="$ROOT/macos/build/adv-module-cache"
mkdir -p "$OUT" "$MODCACHE"

SHARED_SOURCES=(
  "$MACOS/Shared/FileApexPaths.swift"
  "$MACOS/Shared/AppCopy.swift"
  "$MACOS/Shared/FileApexSendHandoff.swift"
)

build_universal_appex() {
  local name="$1"
  local src_dir="$2"
  local main_swift="$3"
  local ents_file="$4"
  shift 4
  local extra_flags=("$@")

  local appex="$OUT/${name}.appex"
  rm -rf "$appex"
  mkdir -p "$appex/Contents/MacOS" "$appex/Contents/Resources"
  cp "$src_dir/Info.plist" "$appex/Contents/Info.plist"

  local arm_bin="$OUT/${name}_arm64"
  local x64_bin="$OUT/${name}_x86_64"

  for pair in "arm64:$arm_bin" "x86_64:$x64_bin"; do
    local arch="${pair%%:*}"
    local bin="${pair#*:}"
    swiftc -O \
      -sdk "$SDK" \
      -target "${arch}-apple-macosx14.0" \
      -module-name "$name" \
      -module-cache-path "$MODCACHE" \
      -Xcc -fmodules-cache-path="$MODCACHE" \
      -application-extension \
      -parse-as-library \
      "${extra_flags[@]}" \
      -o "$bin" \
      "$main_swift" \
      "${SHARED_SOURCES[@]}"
  done

  lipo -create -output "$appex/Contents/MacOS/$name" "$arm_bin" "$x64_bin"
  rm -f "$arm_bin" "$x64_bin"
  chmod -R a+rX "$appex"
  codesign --force --sign - --entitlements "$ents_file" "$appex"
  chmod -R a+rX "$appex"
  echo "Built Universal $name.appex"
}

# 1. AppIntents extension (Shortcuts & Spotlight)
build_universal_appex \
  "FileApexIntentsExtension" \
  "$MACOS/IntentsExtension" \
  "$MACOS/IntentsExtension/FileApexIntentsExtension.swift" \
  "$MACOS/IntentsExtension/IntentsExtension.entitlements" \
  -framework AppIntents -framework AppKit -framework Foundation -framework UniformTypeIdentifiers \
  -Xlinker -e -Xlinker _EXExtensionMain -framework ExtensionFoundation

# 2. WidgetKit extension (Desktop & Notification Center widgets)
build_universal_appex \
  "FileApexWidgetExtension" \
  "$MACOS/WidgetExtension" \
  "$MACOS/WidgetExtension/FileApexWidgetBundle.swift" \
  "$MACOS/WidgetExtension/WidgetExtension.entitlements" \
  -framework WidgetKit -framework SwiftUI -framework AppKit -framework Foundation -framework UniformTypeIdentifiers \
  -Xlinker -e -Xlinker _NSExtensionMain

rm -rf "$MODCACHE"
