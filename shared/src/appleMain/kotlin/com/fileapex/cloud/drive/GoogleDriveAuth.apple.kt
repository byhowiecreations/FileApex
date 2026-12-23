package com.fileapex.cloud.drive

actual object GoogleDriveAuth {
    actual fun hasGrant(): Boolean = false

    actual fun hasStoredAccess(): Boolean = false

    actual suspend fun accessToken(): String = ""

    actual suspend fun persistGrant(accessToken: String, refreshToken: String, expiresAtEpochMs: Long) {}

    actual fun markAccessVerified() {}

    actual suspend fun refreshOnUnauthorized(): Boolean = false

    actual fun clearGrant() {}
}
