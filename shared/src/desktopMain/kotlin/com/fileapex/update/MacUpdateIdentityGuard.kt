package com.fileapex.update

/**
 * Who may sign an official Mac build. CERT_SHA1 is our own certificate, the same value as macos/signing-identity.sha1; a
 * test keeps them equal. APPLE_TEAM is our Apple Developer ID team: installed apps accept it before the first build is
 * signed that way, because an app that knows only the old certificate refuses such an update.
 */
internal object MacReleaseIdentity {
    const val CERT_SHA1 = "6563d236bcc3aadcfa9c9fe5372eb7a38e24581d"
    const val APPLE_TEAM = "75R57SAG7F"
}

/**
 * The code requirement macOS itself writes for a Developer ID app. The two numbered fields mark a certificate Apple
 * issued for Developer ID, so neither a homemade certificate naming the team nor the team's development one passes.
 */
internal fun macDeveloperIdRequirement(bundleId: String, team: String): String {
    require(Regex("[A-Za-z0-9.-]+").matches(bundleId)) { "Not a bundle id" }
    require(Regex("[A-Z0-9]{10}").matches(team)) { "An Apple team id is 10 letters and digits" }
    return "identifier \"$bundleId\" and anchor apple generic and certificate 1[field.1.2.840.113635.100.6.2.6] exists " +
        "and certificate leaf[field.1.2.840.113635.100.6.1.13] exists and certificate leaf[subject.OU] = \"$team\""
}

/**
 * Shell function the Mac update script uses to check the signer. A valid signature is not enough: any self-signed app
 * passes `codesign --verify`, and the installed copy can be ad-hoc signed or already replaced. The incoming app must
 * carry the release certificate pinned in this app or our Developer ID, whatever signed the installed one.
 */
internal fun macUpdateIdentityGuardShell(pinnedCertSha1: String): String {
    require(Regex("[0-9a-fA-F]{40}").matches(pinnedCertSha1)) { "The pinned certificate hash must be 40 hex digits" }
    val own = "identifier \"com.fileapex\" and certificate root = H\"$pinnedCertSha1\""
    val requirement = "($own) or (${macDeveloperIdRequirement("com.fileapex", MacReleaseIdentity.APPLE_TEAM)})".replace("\"", "\\\"")
    return """
pinned_identity_ok() {
  codesign --verify --strict -R="$requirement" "§1" >/dev/null 2>&1
}
""".trimIndent().replace('§', '$')
}
