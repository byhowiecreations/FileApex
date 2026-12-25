# Sourced by build-device-app.sh: writes what a bundle is signed with, following the decoded profile it is signed for.
# A development profile allows a debugger and iOS refuses a build that says otherwise; a store profile forbids it,
# and TestFlight refuses a build without beta-reports-active, which only a store profile grants.
# The app gets a push address from Apple only with the aps-environment its profile names.
# write_entitlements <output> <decoded profile> <team id> <bundle id> [bundle id whose keys it may read as well]
write_entitlements() {
    local out="$1" profile="$2" team="$3" bundle="$4" shared="${5:-}" debuggable beta="" push="" environment keychain
    debuggable="$(plutil -extract Entitlements.get-task-allow raw -o - "$profile")" || { echo "no get-task-allow in $profile" >&2; return 1; }
    if [ "$(/usr/libexec/PlistBuddy -c 'Print :Entitlements:beta-reports-active' "$profile" 2>/dev/null)" = true ]; then
        beta="<key>beta-reports-active</key><true/>"
    fi
    environment="$(/usr/libexec/PlistBuddy -c 'Print :Entitlements:aps-environment' "$profile" 2>/dev/null)" || environment=""
    if [ -n "$environment" ]; then push="<key>aps-environment</key><string>$environment</string>"; fi
    keychain="<string>$team.$bundle</string>"
    if [ -n "$shared" ]; then keychain="$keychain<string>$team.$shared</string>"; fi
    cat > "$out" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>application-identifier</key><string>$team.$bundle</string>
    <key>com.apple.developer.team-identifier</key><string>$team</string>
    <key>com.apple.security.application-groups</key><array><string>group.com.fileapex.ios</string></array>
    <key>keychain-access-groups</key><array>$keychain</array>
    <key>get-task-allow</key><$debuggable/>
    $beta
    $push
</dict>
</plist>
PLIST
}
