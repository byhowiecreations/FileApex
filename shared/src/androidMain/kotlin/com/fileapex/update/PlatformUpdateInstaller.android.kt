package com.fileapex.update

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.i18n.AppI18n
import com.fileapex.platform.FileApexFileProvider
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import com.fileapex.util.cancellableCatching

actual object PlatformUpdateInstaller {
    actual val opensReleasePage: Boolean = false

    actual fun updateCacheDirectory(): String {
        val context = requireContext()
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir.absolutePath
    }

    actual fun selectAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
        val apks = assets.filter {
            it.name.endsWith(".apk", ignoreCase = true) &&
                !it.name.contains("debug", ignoreCase = true)
        }
        return apks.firstOrNull { asset ->
            val lower = asset.name.lowercase()
            lower.contains("arm64v8a") || lower.contains("arm64-v8a")
        } ?: apks.firstOrNull { asset ->
            val lower = asset.name.lowercase()
            !lower.contains("armv7") &&
                !lower.contains("armeabi") &&
                !lower.contains("x86")
        } ?: apks.firstOrNull()
    }

    actual fun installAndRelaunch(localFilePath: String, remoteVersion: String) {
        val context = requireContext()
        val apkFile = File(localFilePath)
        check(apkFile.isFile) { AppI18n.t("update_file_missing") }
        validateApkFile(apkFile)

        // Never launch system Settings from install/update paths (BAL). Read-only check only.
        if (!PlatformInstallPermission.canRequestPackageInstalls()) {
            error(AppI18n.t("update_allow_unknown_apps"))
        }

        PendingUpdateStore.setLastAttemptedInstallTimestamp(com.fileapex.util.TimeUtils.now())
        println(
            "PlatformUpdateInstaller: launching system installer for $remoteVersion " +
                "(${apkFile.name}, ${apkFile.length()} bytes)"
        )
        launchSystemInstaller(apkFile)
    }

    /** A package the user tapped in the explorer or a notification: the system installer shows its own confirmation. */
    fun installUserSelectedPackage(apkFile: File) {
        check(apkFile.isFile) { AppI18n.t("update_file_missing") }
        validatePackageStructure(apkFile)
        if (!PlatformInstallPermission.canRequestPackageInstalls()) {
            error(AppI18n.t("update_allow_unknown_apps"))
        }
        launchSystemInstaller(apkFile)
    }

    private fun launchSystemInstaller(apkFile: File) {
        val context = requireContext()
        val uri = FileProvider.getUriForFile(
            context,
            FileApexFileProvider.authority(context),
            apkFile
        )
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
        grantUriToResolvers(viewIntent, uri)
        context.startActivity(viewIntent)
    }

    private fun grantUriToResolvers(intent: Intent, uri: android.net.Uri) {
        val context = requireContext()
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PackageManager.MATCH_DEFAULT_ONLY
        } else {
            0
        }
        val matches = context.packageManager.queryIntentActivities(intent, flags)
        for (resolve in matches) {
            val packageName = resolve.activityInfo?.packageName ?: continue
            cancellableCatching("PlatformUpdateInstaller.android: context.grantUriPermission") {
                context.grantUriPermission(
                    packageName,
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
    }

    private fun validatePackageStructure(apkFile: File) {
        check(apkFile.length() > 1_024L) {
            AppI18n.t("update_too_small")
        }
        RandomAccessFile(apkFile, "r").use { raf ->
            val magic = ByteArray(4)
            check(raf.read(magic) == 4) { AppI18n.t("update_invalid_package") }
            val isZip =
                magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    (magic[2] == 0x03.toByte() || magic[2] == 0x05.toByte() || magic[2] == 0x07.toByte())
            check(isZip) {
                AppI18n.t("update_html_download")
            }
        }
        val context = androidAppContextOrNull() ?: return
        val archiveInfo = context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags())
        check(archiveInfo != null) {
            AppI18n.t("update_invalid_package")
        }
    }

    private fun validateApkFile(apkFile: File) {
        validatePackageStructure(apkFile)
        val context = androidAppContextOrNull()
        if (context != null) {
            val pm = context.packageManager
            val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, archiveFlags())
            check(archiveInfo != null) {
                AppI18n.t("update_invalid_package")
            }
            val installed = pm.getPackageInfo(context.packageName, installedFlags())
            val verdict = ApkUpdateVerdict.judge(
                archivePackage = archiveInfo.packageName,
                ownPackage = context.packageName,
                archiveVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo),
                installedVersionCode = PackageInfoCompat.getLongVersionCode(installed),
                signaturesMatch = signaturesMatch(archiveInfo, installed)
            )
            check(verdict == ApkUpdateVerdict.ACCEPT) {
                AppI18n.t(verdict.messageKey ?: "update_invalid_package")
            }
        }
    }

    private fun archiveFlags(): Int =
        PackageManager.GET_ACTIVITIES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

    private fun installedFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

    /** Android 8 and 8.1 cannot read an archive's signers without a deprecated API; the system installer checks them there. */
    private fun signaturesMatch(archive: PackageInfo, installed: PackageInfo): Boolean? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val archiveSigning = archive.signingInfo ?: return null
        val installedSigning = installed.signingInfo ?: return null
        val archiveDigests = (archiveSigning.apkContentsSigners.orEmpty().toList() + archiveSigning.signingCertificateHistory.orEmpty().toList())
            .map(::certificateDigest).toSet()
        val installedDigests = installedSigning.apkContentsSigners.orEmpty().map(::certificateDigest)
        return installedDigests.isNotEmpty() && installedDigests.all { it in archiveDigests }
    }

    private fun certificateDigest(signature: Signature): String =
        MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun requireContext() =
        androidAppContextOrNull()
            ?: error(AppI18n.t("initialization_incomplete"))
}
