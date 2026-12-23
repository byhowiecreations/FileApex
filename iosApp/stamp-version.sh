# Sourced by the iOS build scripts: writes the version of version.md, the same one the app itself reports, into a bundle's Info.plist.
stamp_version() {
    local plist="$1" file="$ROOT/version.md" name code
    name="$(sed -n 's/^name=//p' "$file")"
    code="$(sed -n 's/^code=//p' "$file")"
    if [ -z "$name" ] || [ -z "$code" ]; then echo "no version in $file" >&2; return 1; fi
    plutil -replace CFBundleShortVersionString -string "$name" "$plist"
    plutil -replace CFBundleVersion -string "$code" "$plist"
}
