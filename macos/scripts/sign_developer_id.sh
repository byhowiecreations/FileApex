#!/usr/bin/env bash
# Make the Apple-signed copy of a finished Mac DMG, ready to be notarized. The input DMG is never changed: installed apps
# before 0.24.4 only accept our own certificate, so that file stays the one they update from.
#
# Usage: sign_developer_id.sh <FileApex-v…-Silicon.dmg | FileApex-v…-Intel.dmg> <output folder> [path for a copy of the app]
# FILEAPEX_DEVID_IDENTITY / _KEYCHAIN / _TIMESTAMP replace the Developer ID certificate in tests.

DEVID_TEAM=75R57SAG7F
DEVID_RULE='identifier "com.fileapex" and anchor apple generic and certificate 1[field.1.2.840.113635.100.6.2.6] exists and certificate leaf[field.1.2.840.113635.100.6.1.13] exists and certificate leaf[subject.OU] = "75R57SAG7F"'

# Installed apps take the DMG whose name says silicon, arm64, intel, x64 or x86_64. These names must contain none of them.
official_dmg_name() {
    case "$1" in
        *-Silicon.dmg) echo "${1%-Silicon.dmg}-Mac-M-series.dmg" ;;
        *-Intel.dmg) echo "${1%-Intel.dmg}-Mac-x86.dmg" ;;
        *) echo "Not a FileApex Mac DMG: $1" >&2; return 1 ;;
    esac
}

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
DMG="$1" OUT_DIR="$2" APP_COPY="${3:-}"
NAME="$(official_dmg_name "$(basename "$DMG")")"
IDENTITY="${FILEAPEX_DEVID_IDENTITY:-$(developer_id_hash)}"
[[ -n "$IDENTITY" ]] || { echo "No Developer ID Application certificate of team $DEVID_TEAM in the keychain" >&2; exit 1; }
SIGN=(/usr/bin/codesign --force --sign "$IDENTITY" --options runtime)
if [[ "${FILEAPEX_DEVID_TIMESTAMP:-}" == none ]]; then SIGN+=(--timestamp=none); else SIGN+=(--timestamp); fi
[[ -z "${FILEAPEX_DEVID_KEYCHAIN:-}" ]] || SIGN+=(--keychain "$FILEAPEX_DEVID_KEYCHAIN")

WORK="$(mktemp -d "${TMPDIR:-/tmp}/fileapex-devid.XXXXXX")"
MOUNTED=""
cleanup() {
    local status=$?
    trap - EXIT
    [[ -z "$MOUNTED" ]] || hdiutil detach "$WORK/mnt" -quiet || exit 1
    rm -rf "$WORK"
    exit "$status"
}
trap cleanup EXIT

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

mkdir "$WORK/mnt"
hdiutil convert "$DMG" -format UDRW -o "$WORK/rw.dmg" -quiet
# Apple's signatures are larger than our own.
hdiutil resize -size "$(($(stat -f %z "$WORK/rw.dmg") / 1048576 + 32))m" "$WORK/rw.dmg"
hdiutil attach "$WORK/rw.dmg" -nobrowse -noautoopen -mountpoint "$WORK/mnt" -quiet
MOUNTED=1
APP="$WORK/FileApex.app"
ditto "$WORK/mnt/FileApex.app" "$APP"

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
"${SIGN[@]}" --entitlements "$ROOT/composeApp/macos/FileApexHardened.entitlements" "$APP"

/usr/bin/codesign --verify --deep --strict "$APP"
if [[ -z "${FILEAPEX_DEVID_IDENTITY:-}" ]]; then
    /usr/bin/codesign --verify --strict -R="$DEVID_RULE" "$APP" || { echo "The update check would refuse this app" >&2; exit 1; }
fi

rm -rf "$WORK/mnt/FileApex.app"
ditto "$APP" "$WORK/mnt/FileApex.app"
/usr/bin/codesign --verify --deep --strict "$WORK/mnt/FileApex.app"
hdiutil detach "$WORK/mnt" -quiet
MOUNTED=""
hdiutil convert "$WORK/rw.dmg" -format UDZO -imagekey zlib-level=9 -o "$WORK/$NAME" -quiet
"${SIGN[@]}" "$WORK/$NAME"
/usr/bin/codesign --verify --strict "$WORK/$NAME"
mkdir -p "$OUT_DIR"
mv -f "$WORK/$NAME" "$OUT_DIR/$NAME"
if [[ -n "$APP_COPY" ]]; then
    mkdir -p "$(dirname "$APP_COPY")"
    rm -rf "$APP_COPY"
    ditto "$APP" "$APP_COPY"
fi
echo "Apple-signed, not yet notarized: $NAME"
