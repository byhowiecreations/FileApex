package com.fileapex.update

/**
 * The names of the phone APKs on a GitHub release. The plain name is the 64-bit APK of releases up to 0.24.10.
 * Watch, store and debug packages do not match.
 */
internal object AndroidReleaseApk {
    private const val ARM64 = "arm64-v8a"
    private const val ARM32 = "armeabi-v7a"

    private val NAME = Regex("^FileApex-(v[0-9]+\\.[0-9]+\\.[0-9]+[a-zA-Z]*)(?:-($ARM64|$ARM32))?(?: \\([0-9]+\\))?\\.apk$")

    fun version(fileName: String): String? = NAME.matchEntire(fileName.trim())?.groupValues?.get(1)

    fun abi(fileName: String): String? = NAME.matchEntire(fileName.trim())?.let { it.groupValues[2].ifEmpty { ARM64 } }

    /** The processor this phone takes its update for, from its own list in order of preference. */
    fun preferredAbi(deviceAbis: List<String>): String? = deviceAbis.firstOrNull { it == ARM64 || it == ARM32 }
}

/** The release APK for one of the phone's processors, never another kind of file. */
internal fun androidAssetFor(assets: List<GitHubReleaseAsset>, deviceAbis: List<String>): GitHubReleaseAsset? =
    deviceAbis.firstNotNullOfOrNull { wanted -> assets.firstOrNull { AndroidReleaseApk.abi(it.name) == wanted } }
