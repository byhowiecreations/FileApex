package com.fileapex.update

/** The certificate every official Mac build is signed with. Same value as macos/signing-identity.sha1; a test keeps them equal. */
internal object MacReleaseIdentity {
    const val CERT_SHA1 = "6563d236bcc3aadcfa9c9fe5372eb7a38e24581d"
}

/**
 * Shell function the Mac update script uses to keep the signing identity. A valid signature is not enough: any
 * self-signed app passes `codesign --verify`, and the installed copy can be ad-hoc signed or already replaced. The
 * incoming app must carry the release certificate pinned in this app, whatever signed the installed one.
 */
internal fun macUpdateIdentityGuardShell(pinnedCertSha1: String): String {
    require(Regex("[0-9a-fA-F]{40}").matches(pinnedCertSha1)) { "The pinned certificate hash must be 40 hex digits" }
    return """
pinned_identity_ok() {
  codesign --verify --strict -R="identifier \"com.fileapex\" and certificate root = H\"$pinnedCertSha1\"" "§1" >/dev/null 2>&1
}
""".trimIndent().replace('§', '$')
}
