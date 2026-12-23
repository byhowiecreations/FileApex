package com.fileapex.security.tls

/** What the share sheet extension may do with this device's TLS key: use it. It never creates, renews or replaces it. */
object ShareExtensionIdentity {
    /** Called when the extension starts: its TLS dialling then fails instead of ever making or renewing a key. */
    fun restrictToReading() = AppleTlsIdentityStore.useReadOnly()
}
