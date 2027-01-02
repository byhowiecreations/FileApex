#!/usr/bin/env bash
# Sign a finished FileApex.app, or the DMG that holds it, in place with the Apple Developer ID, ready to be notarized.
#
# Usage: sign_developer_id.sh <FileApex.app | file.dmg>
#        sign_developer_id.sh --check <FileApex.app>   Is it signed the way installed apps want an update to be?
# FILEAPEX_DEVID_IDENTITY / _KEYCHAIN / _TIMESTAMP replace the Developer ID certificate in tests.

DEVID_TEAM=75R57SAG7F
DEVID_RULE='identifier "com.fileapex" and anchor apple generic and certificate 1[field.1.2.840.113635.100.6.2.6] exists and certificate leaf[field.1.2.840.113635.100.6.1.13] exists and certificate leaf[subject.OU] = "75R57SAG7F"'

developer_id_hash() {
    security find-identity -v -p codesigning | awk -v team="($DEVID_TEAM)\"" '/"Developer ID Application: / && index($0, team) {print $2; exit}'
}

# Prints every Mach-O file below a folder, or every Mach-O entry of a jar, one per line.
mach_o() {
    /usr/bin/python3 -I - "$1" <<'PY'
import os, sys, zipfile
ONE_CHIP = {b"\xcf\xfa\xed\xfe", b"\xce\xfa\xed\xfe"}
SEVERAL_CHIPS = {b"\xca\xfe\xba\xbe", b"\xca\xfe\xba\xbf"}
def is_program(file):
    head = file.read(8)
    # A Java class shares the second kind's first bytes; its next number is a version of 45 or more, not a count of chips.
    return head[:4] in ONE_CHIP or (head[:4] in SEVERAL_CHIPS and int.from_bytes(head[4:8], "big") < 40)
target = sys.argv[1]
if os.path.isdir(target):
    for folder, _, names in os.walk(target):
        for name in names:
            path = os.path.join(folder, name)
            if not os.path.islink(path):
                with open(path, "rb") as file:
                    if is_program(file): print(path)
else:
    with zipfile.ZipFile(target) as jar:
        for entry in jar.infolist():
            if not entry.is_dir():
                with jar.open(entry) as file:
                    if is_program(file): print(entry.filename)
PY
}

[[ "${BASH_SOURCE[0]}" == "$0" ]] || return 0
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
if [[ "$1" == --check ]]; then
    /usr/bin/codesign --verify --deep --strict "$2"
    /usr/bin/codesign --verify --strict -R="$DEVID_RULE" "$2" || { echo "Not signed with the Developer ID of team $DEVID_TEAM: $2" >&2; exit 1; }
    exit 0
fi
TARGET="$1"
case "$TARGET" in *.app|*.dmg) ;; *) echo "Not a Mac app or DMG: $TARGET" >&2; exit 1 ;; esac
IDENTITY="${FILEAPEX_DEVID_IDENTITY:-$(developer_id_hash)}"
[[ -n "$IDENTITY" ]] || { echo "No Developer ID Application certificate of team $DEVID_TEAM in the keychain" >&2; exit 1; }
SIGN=(/usr/bin/codesign --force --sign "$IDENTITY" --options runtime)
if [[ "${FILEAPEX_DEVID_TIMESTAMP:-}" == none ]]; then SIGN+=(--timestamp=none); else SIGN+=(--timestamp); fi
[[ -z "${FILEAPEX_DEVID_KEYCHAIN:-}" ]] || SIGN+=(--keychain "$FILEAPEX_DEVID_KEYCHAIN")

if [[ "$TARGET" == *.dmg ]]; then
    "${SIGN[@]}" "$TARGET"
    /usr/bin/codesign --verify --strict "$TARGET"
    echo "Signed with the Developer ID: $(basename "$TARGET")"
    exit 0
fi

WORK="$(mktemp -d "${TMPDIR:-/tmp}/fileapex-devid.XXXXXX")"
trap 'rm -rf "$WORK"' EXIT

sign_jar() {
    local jar="$1" folder="$WORK/jar" entries entry
    entries="$(mach_o "$jar")"
    [[ -n "$entries" ]] || return 0
    rm -rf "$folder"; mkdir "$folder"
    while IFS= read -r entry; do
        (cd "$folder" && unzip -q "$jar" "$entry")
        "${SIGN[@]}" "$folder/$entry"
        (cd "$folder" && zip -q -X "$jar" "$entry")
    done <<<"$entries"
    echo "Signed the native code in $(basename "$jar")"
}

APP="$(cd "$TARGET" && pwd)"

# From the inside out: a signature covers everything below it.
while IFS= read -r jar; do sign_jar "$jar"; done < <(find "$APP" -name '*.jar')
mach_o "$APP" >"$WORK/programs"
while IFS= read -r program; do
    case "$program" in "$APP"/Contents/PlugIns/*|"$APP"/Contents/MacOS/FileApex) ;; *) "${SIGN[@]}" "$program" ;; esac
done <"$WORK/programs"
"${SIGN[@]}" "$APP/Contents/runtime"
ENTITLEMENTS="$APP/Contents/Resources/ExtensionEntitlements"
"${SIGN[@]}" --entitlements "$ENTITLEMENTS/ShareExtension.entitlements" "$APP/Contents/PlugIns/FileApexShareExtension.appex"
"${SIGN[@]}" --entitlements "$ENTITLEMENTS/BulletinShareExtension.entitlements" "$APP/Contents/PlugIns/FileApexBulletinShareExtension.appex"
if [[ -d "$APP/Contents/PlugIns/FileApexFinderMenu.appex" ]]; then
    "${SIGN[@]}" --entitlements "$ENTITLEMENTS/FinderMenuExtension.entitlements" "$APP/Contents/PlugIns/FileApexFinderMenu.appex"
fi
if [[ -d "$APP/Contents/PlugIns/FileApexIntentsExtension.appex" ]]; then
    "${SIGN[@]}" --entitlements "$ENTITLEMENTS/IntentsExtension.entitlements" "$APP/Contents/PlugIns/FileApexIntentsExtension.appex"
fi
if [[ -d "$APP/Contents/PlugIns/FileApexWidgetExtension.appex" ]]; then
    "${SIGN[@]}" --entitlements "$ENTITLEMENTS/WidgetExtension.entitlements" "$APP/Contents/PlugIns/FileApexWidgetExtension.appex"
fi
"${SIGN[@]}" --entitlements "$ROOT/composeApp/macos/FileApexHardened.entitlements" "$APP"

/usr/bin/codesign --verify --deep --strict "$APP"
[[ -n "${FILEAPEX_DEVID_IDENTITY:-}" ]] || "$0" --check "$APP"
echo "Signed with the Developer ID: $(basename "$APP")"
