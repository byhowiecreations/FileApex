package com.fileapex.update

actual object PlatformUpdateInstaller {
    actual fun updateCacheDirectory(): String = ""

    actual val deviceAbis: List<String> = emptyList()

    actual fun selectAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? = null

    actual val opensReleasePage: Boolean get() = false

    actual fun installAndRelaunch(localFilePath: String, remoteVersion: String) {}
}
