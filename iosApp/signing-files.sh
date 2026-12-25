# Sourced by scripts/build-fileapex.sh: finds what signs the iPhone app in the signing folder. Whatever is already set by hand wins.
# ios_signing_files <signing folder> <development|store>
#   development  installs on the owner's own devices; the certificate Xcode made is in the login keychain
#   store        TestFlight and the App Store; the certificate has its own keychain in the signing folder, else the login keychain
ios_signing_files() {
    local dir="$1" kind="$2" certificate="Apple Development" keychain="$1/fileapex-ios-signing.keychain-db"
    export FILEAPEX_IOS_PROFILE="${FILEAPEX_IOS_PROFILE:-$dir/com.fileapex.ios.$kind.mobileprovision}"
    export FILEAPEX_IOS_SHARE_PROFILE="${FILEAPEX_IOS_SHARE_PROFILE:-$dir/com.fileapex.ios.share.$kind.mobileprovision}"
    if [ "$kind" = store ]; then
        certificate="Apple Distribution"
        if [ -z "${FILEAPEX_IOS_IDENTITY:-}" ] && [ -z "${FILEAPEX_IOS_KEYCHAIN:-}" ] && [ -f "$keychain" ]; then
            export FILEAPEX_IOS_KEYCHAIN="$keychain"
        fi
    fi
    if [ -z "${FILEAPEX_IOS_IDENTITY:-}" ]; then
        FILEAPEX_IOS_IDENTITY="$(security find-identity -v -p codesigning ${FILEAPEX_IOS_KEYCHAIN:+"$FILEAPEX_IOS_KEYCHAIN"} | awk -v name="\"$certificate" 'index($0, name) {print $2; exit}')"
        export FILEAPEX_IOS_IDENTITY
    fi
    local file
    for file in "$FILEAPEX_IOS_PROFILE" "$FILEAPEX_IOS_SHARE_PROFILE"; do
        [ -f "$file" ] || { echo "missing $(basename "$file") in the signing folder" >&2; return 1; }
    done
    [ -n "$FILEAPEX_IOS_IDENTITY" ] || { echo "no \"$certificate\" certificate in the keychain" >&2; return 1; }
}
