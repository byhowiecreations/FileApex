#!/usr/bin/env bash
# Embed FileApex Share extensions into FileApex.app/Contents/PlugIns.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APP_BUNDLE="${1:-}"
CONFIGURATION="${2:-Release}"

if [[ -z "$APP_BUNDLE" || ! -d "$APP_BUNDLE" ]]; then
  echo "Usage: $0 /path/to/FileApex.app [Release|Debug]"
  exit 1
fi

PRODUCTS="$ROOT/macos/build/DerivedData/Build/Products/$CONFIGURATION"
SHARE_APPEX="$PRODUCTS/FileApexShareExtension.appex"
BULLETIN_APPEX="$PRODUCTS/FileApexBulletinShareExtension.appex"

echo "Rebuilding Share extensions…"
# Always rebuild. Reusing DerivedData .appex left Contents/Resources empty
# (Xcode skipped the resource phase; embed then ditto'd the stale bundle).
bash "$ROOT/macos/scripts/build_extensions.sh" "$CONFIGURATION"

PLUGINS="$APP_BUNDLE/Contents/PlugIns"
mkdir -p "$PLUGINS"
rm -rf \
  "$PLUGINS/FileApexFinderSync.appex" \
  "$PLUGINS/FileApexFinderMenu.appex" \
  "$PLUGINS/FileApexShareExtension.appex" \
  "$PLUGINS/FileApexBulletinShareExtension.appex" \
  "$PLUGINS/FileApexIntentsExtension.appex" \
  "$PLUGINS/FileApexWidgetExtension.appex" \
  "$PLUGINS/FileApexFileProviderExtension.appex"
mv "$SHARE_APPEX" "$PLUGINS/FileApexShareExtension.appex"
mv "$BULLETIN_APPEX" "$PLUGINS/FileApexBulletinShareExtension.appex"
rm -rf "$ROOT/macos/build/DerivedData"
chmod -R a+rX \
  "$PLUGINS/FileApexShareExtension.appex" \
  "$PLUGINS/FileApexBulletinShareExtension.appex"

SIGN_MODE="${FILEAPEX_MAC_SIGN_MODE:-developer-id}"
SHARE_ENTS="$ROOT/macos/ShareExtension/ShareExtension.entitlements"
BULLETIN_ENTS="$ROOT/macos/BulletinShareExtension/BulletinShareExtension.entitlements"
FINDER_MENU_ENTS="$ROOT/macos/FinderMenuExtension/FinderMenuExtension.entitlements"
if [[ "$SIGN_MODE" != "self-signed" ]]; then
  if [[ -f "$ROOT/macos/ShareExtension/ShareExtensionDeveloperId.entitlements" ]]; then
    SHARE_ENTS="$ROOT/macos/ShareExtension/ShareExtensionDeveloperId.entitlements"
  fi
  if [[ -f "$ROOT/macos/BulletinShareExtension/BulletinShareExtensionDeveloperId.entitlements" ]]; then
    BULLETIN_ENTS="$ROOT/macos/BulletinShareExtension/BulletinShareExtensionDeveloperId.entitlements"
  fi
  if [[ -f "$ROOT/macos/FinderMenuExtension/FinderMenuExtensionDeveloperId.entitlements" ]]; then
    FINDER_MENU_ENTS="$ROOT/macos/FinderMenuExtension/FinderMenuExtensionDeveloperId.entitlements"
  fi
fi
HOST_ENTS="$ROOT/composeApp/macos/FileApex.entitlements"

codesign --force --sign - --entitlements "$SHARE_ENTS" "$PLUGINS/FileApexShareExtension.appex"
codesign --force --sign - --entitlements "$BULLETIN_ENTS" "$PLUGINS/FileApexBulletinShareExtension.appex"

ENTS_RES="$APP_BUNDLE/Contents/Resources/ExtensionEntitlements"
mkdir -p "$ENTS_RES"
rm -f \
  "$ENTS_RES/FinderSync.entitlements" \
  "$ENTS_RES/FinderMenuExtension.entitlements" \
  "$ENTS_RES/IntentsExtension.entitlements" \
  "$ENTS_RES/WidgetExtension.entitlements" \
  "$ENTS_RES/FileProviderExtension.entitlements"
cp "$SHARE_ENTS" "$ENTS_RES/ShareExtension.entitlements"
cp "$BULLETIN_ENTS" "$ENTS_RES/BulletinShareExtension.entitlements"
cp "$HOST_ENTS" "$ENTS_RES/FileApex.entitlements"

if [[ -f "$ROOT/macos/scripts/build_finder_menu.sh" ]]; then
  bash "$ROOT/macos/scripts/build_finder_menu.sh"
  mv "$ROOT/macos/build/FinderMenu/FileApexFinderMenu.appex" "$PLUGINS/FileApexFinderMenu.appex"
  chmod -R a+rX "$PLUGINS/FileApexFinderMenu.appex"
  cp "$FINDER_MENU_ENTS" "$ENTS_RES/FinderMenuExtension.entitlements"
  codesign --force --sign - --entitlements "$ENTS_RES/FinderMenuExtension.entitlements" "$PLUGINS/FileApexFinderMenu.appex"
fi

if [[ "$SIGN_MODE" != "self-signed" && -f "$ROOT/macos/scripts/build_advanced_extensions.sh" ]]; then
  bash "$ROOT/macos/scripts/build_advanced_extensions.sh"
  ADV_OUT="$ROOT/macos/build/AdvancedExtensions"
  for pair in \
    "FileApexIntentsExtension:IntentsExtension" \
    "FileApexWidgetExtension:WidgetExtension"; do
    appex_name="${pair%%:*}"
    dir_name="${pair#*:}"
    if [[ -d "$ADV_OUT/${appex_name}.appex" ]]; then
      mv "$ADV_OUT/${appex_name}.appex" "$PLUGINS/${appex_name}.appex"
      chmod -R a+rX "$PLUGINS/${appex_name}.appex"
      cp "$ROOT/macos/${dir_name}/${dir_name}.entitlements" "$ENTS_RES/${dir_name}.entitlements"
      codesign --force --sign - --entitlements "$ENTS_RES/${dir_name}.entitlements" "$PLUGINS/${appex_name}.appex"
    fi
  done
fi

codesign --force --sign - --entitlements "$HOST_ENTS" "$APP_BUNDLE"
xattr -cr "$APP_BUNDLE" || true
codesign --force --sign - --entitlements "$HOST_ENTS" "$APP_BUNDLE"

echo "Embedded + re-signed extensions into $PLUGINS (mode=$SIGN_MODE)"
ls -la "$PLUGINS"
