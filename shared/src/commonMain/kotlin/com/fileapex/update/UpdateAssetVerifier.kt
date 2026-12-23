package com.fileapex.update

import com.fileapex.security.crypto.constantTimeEquals
import com.fileapex.security.crypto.sha256
import com.fileapex.platform.fileDigest

/**
 * What an update download has to prove before it is installed: it comes from this repository's GitHub release page,
 * it lands on a GitHub storage host, and its SHA-256 equals the one GitHub computed for the upload (the release API's
 * `digest`) and, when the notes carry a checksum table, the one listed there. The hash guards against a swapped host,
 * a tampered download or a damaged file. It is read from the same release as the file, so it cannot protect against
 * someone who can edit the release itself.
 */
object UpdateAssetVerifier {
    private const val REPO_RELEASE_PATH = "/byhowiecreations/FileApex/releases/download/"
    private const val GITHUB_HOST = "github.com"
    private val STORAGE_HOSTS = setOf(
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )
    private val HTTPS_URL = Regex("""^https://([A-Za-z0-9.-]+)(/[A-Za-z0-9._~%/+-]*)?(\?[^\s#\\]*)?$""")
    private val SHA256_HEX = Regex("""`([0-9a-fA-F]{64})`""")
    private val GITHUB_DIGEST = Regex("""sha256:([0-9a-fA-F]{64})""")

    enum class Result { Verified, Mismatch, Conflict, NoPublishedHash, Unreadable }

    /** The URL the release API gives for an asset: https, GitHub, this repository's release downloads, no query. */
    fun isReleaseAssetUrl(url: String): Boolean {
        val parsed = parse(url) ?: return false
        return parsed.query == null && parsed.host == GITHUB_HOST && parsed.path.startsWith(REPO_RELEASE_PATH)
    }

    /** Where a download is allowed to end up after GitHub's redirects: the release page itself or GitHub's storage. */
    fun isTrustedDownloadLanding(url: String): Boolean {
        val parsed = parse(url) ?: return false
        return parsed.host in STORAGE_HOSTS || (parsed.host == GITHUB_HOST && parsed.path.startsWith(REPO_RELEASE_PATH))
    }

    /** The SHA-256 the release notes list for [assetName] in a table row, or null when it is missing, malformed or conflicting. */
    fun expectedSha256(releaseNotes: String?, assetName: String): String? {
        if (releaseNotes.isNullOrBlank() || assetName.isBlank()) return null
        val marked = "`$assetName`"
        val hashes = releaseNotes.lineSequence()
            .map { row -> row.split('|').map { it.trim() } }
            .filter { cells -> marked in cells }
            .flatMap { cells -> cells.asSequence().mapNotNull { SHA256_HEX.matchEntire(it)?.groupValues?.get(1)?.lowercase() } }
            .toSet()
        return hashes.singleOrNull()
    }

    /** The hash GitHub computed for the upload (`sha256:<hex>` in the release API), or null when absent or not a SHA-256. */
    fun apiSha256(assetDigest: String?): String? =
        assetDigest?.trim()?.let { GITHUB_DIGEST.matchEntire(it)?.groupValues?.get(1)?.lowercase() }

    /** GitHub's digest and the notes row each count when present; when both are there they must agree. */
    fun verify(filePath: String, assetDigest: String?, releaseNotes: String?, assetName: String): Result {
        val fromApi = apiSha256(assetDigest)
        val fromNotes = expectedSha256(releaseNotes, assetName)
        if (fromApi != null && fromNotes != null && fromApi != fromNotes) return Result.Conflict
        val expected = fromApi ?: fromNotes ?: return Result.NoPublishedHash
        val actual = fileDigest(filePath, -1L) ?: return Result.Unreadable
        return if (constantTimeEquals(expected.encodeToByteArray(), actual.lowercase().encodeToByteArray())) Result.Verified else Result.Mismatch
    }

    private class Parsed(val host: String, val path: String, val query: String?)

    private fun parse(url: String): Parsed? {
        val match = HTTPS_URL.matchEntire(url.trim()) ?: return null
        val path = match.groupValues[2]
        val lowered = path.lowercase()
        if (path.split('/').any { it == "." || it == ".." } || "%2e" in lowered || "%2f" in lowered || "%5c" in lowered) return null
        return Parsed(match.groupValues[1].lowercase(), path, match.groups[3]?.value)
    }
}
