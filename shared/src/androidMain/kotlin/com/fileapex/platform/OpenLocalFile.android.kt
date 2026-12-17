package com.fileapex.platform

import android.content.Intent
import android.content.pm.PackageManager
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.fileapex.data.settings.androidAppContextOrNull
import com.fileapex.i18n.AppI18n
import com.fileapex.update.ApkInstallPolicy
import com.fileapex.update.ApkInstallRoute
import com.fileapex.update.ApkTapAction
import com.fileapex.update.BulletinApkUpdatePolicy
import com.fileapex.update.PlatformUpdateInstaller
import com.fileapex.util.cancellableCatching
import java.io.File

actual fun openLocalFile(absolutePath: String, displayName: String) {
    val context = androidAppContextOrNull() ?: return
    val file = File(absolutePath)
    if (!file.isFile) return

    val fileName = displayName.ifBlank { file.name }

    // A tap never installs FileApex itself: a received update installs on the receive path, a browsed one only on Install.
    when (ApkInstallPolicy.onTap(fileName, com.fileapex.di.FileApexServices.managedByStore)) {
        ApkTapAction.InstallPackage -> return installTappedPackage(context, file)
        ApkTapAction.ExplainInstall -> return BriefToast.show(AppI18n.t("apk_update_use_install"))
        ApkTapAction.Ignore -> return
        ApkTapAction.Open -> Unit
    }

    val uri = cancellableCatching("OpenLocalFile openLocalFile") {
        FileProvider.getUriForFile(
            context,
            FileApexFileProvider.authority(context),
            file
        )
    }.getOrElse { error ->
        println("openLocalFile: ${error.message}")
        BriefToast.show(AppI18n.t("unable_to_open_file"))
        return
    }
    val mimeType = resolveMimeType(fileName)

    val testIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, mimeType)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    val resolveInfo = cancellableCatching("OpenLocalFile openLocalFile 2") {
        context.packageManager.resolveActivity(testIntent, PackageManager.MATCH_DEFAULT_ONLY)
    }.getOrNull()

    if (resolveInfo != null) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        cancellableCatching("OpenLocalFile openLocalFile 3") {
            context.startActivity(viewIntent)
        }.onFailure {
            val chooser = Intent.createChooser(viewIntent, fileName).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            cancellableCatching("OpenLocalFile openLocalFile 4") { context.startActivity(chooser) }
        }
    } else {
        val downloadsDir = defaultDownloadsDir()
        val targetPath = if (!file.absolutePath.startsWith(downloadsDir)) {
            val destPath = UniqueFileNames.resolveInDirectory(downloadsDir, fileName)
            cancellableCatching("OpenLocalFile openLocalFile 5") {
                file.copyTo(File(destPath), overwrite = true)
                destPath
            }.getOrDefault(file.absolutePath)
        } else {
            file.absolutePath
        }
        val targetName = File(targetPath).name
        BriefToast.show(AppI18n.t("no_handler_saved_to_storage", targetName))
    }
}

actual fun installLocalPackage(absolutePath: String) {
    val context = androidAppContextOrNull() ?: return
    val file = File(absolutePath)
    if (!file.isFile) return
    val route = ApkInstallPolicy.route(
        file.name, isLocal = true, isAndroid = true, managedByStore = com.fileapex.di.FileApexServices.managedByStore
    )
    when (route) {
        ApkInstallRoute.Package -> installTappedPackage(context, file)
        ApkInstallRoute.FileApexUpdate -> installWithPermission(context, "OpenLocalFile installFileApexUpdate") {
            // The update installer refuses another package, another signing key or an older version, with the reason.
            val version = BulletinApkUpdatePolicy.extractVersionFromApkName(file.name) ?: file.name
            PlatformUpdateInstaller.installAndRelaunch(file.absolutePath, version)
        }
        ApkInstallRoute.None -> Unit
    }
}

private fun installTappedPackage(context: android.content.Context, file: File) {
    installWithPermission(context, "OpenLocalFile installTappedPackage") {
        PlatformUpdateInstaller.installUserSelectedPackage(file)
    }
}

private fun installWithPermission(context: android.content.Context, label: String, install: () -> Unit) {
    cancellableCatching(label) {
        if (!com.fileapex.update.PlatformInstallPermission.canRequestPackageInstalls()) {
            BriefToast.show(AppI18n.t("update_allow_unknown_apps"))
            context.startActivity(
                Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    "package:${context.packageName}".toUri()
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } else {
            install()
        }
    }.onFailure { error ->
        println("$label: install failed :: ${error.message}")
        BriefToast.show(error.message ?: AppI18n.t("unable_to_open_file"))
    }
}

fun resolveMimeType(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase().trim()
    if (ext.isEmpty()) return "*/*"
    val mapped = cancellableCatching("OpenLocalFile resolveMimeType") {
        MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
    }.getOrNull()
    if (!mapped.isNullOrBlank()) return mapped
    return when (ext) {
        "csv" -> "text/csv"
        "log" -> "text/plain"
        "json" -> "application/json"
        "sql" -> "application/sql"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "xml" -> "text/xml"
        "zip" -> "application/zip"
        "apk" -> "application/vnd.android.package-archive"
        else -> "*/*"
    }
}

actual fun openLocalFileWith(absolutePath: String) {
    val context = androidAppContextOrNull() ?: return
    val file = File(absolutePath)
    val uri = fileProviderUri(context, file) ?: return
    val view = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, resolveMimeType(file.name))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startChooser(context, view, file.name)
}

actual fun shareLocalFiles(absolutePaths: List<String>) {
    val context = androidAppContextOrNull() ?: return
    val files = absolutePaths.map(::File).filter { it.isFile }
    val uris = files.mapNotNull { fileProviderUri(context, it) }
    if (uris.isEmpty()) return
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.single())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.type = files.map { resolveMimeType(it.name) }.distinct().singleOrNull() ?: "*/*"
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startChooser(context, send, AppI18n.t("share_action"))
}

actual fun showInSystemFileManager(absolutePath: String) {
    revealInFolder(absolutePath)
}

actual fun systemFileManagerLabelKey(): String = "show_in_folder"

private fun fileProviderUri(context: android.content.Context, file: File): android.net.Uri? =
    cancellableCatching("OpenLocalFile fileProviderUri") {
        FileProvider.getUriForFile(context, FileApexFileProvider.authority(context), file)
    }.getOrElse {
        BriefToast.show(AppI18n.t("unable_to_open_file"))
        null
    }

private fun startChooser(context: android.content.Context, intent: Intent, title: String) {
    val chooser = Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    cancellableCatching("OpenLocalFile startChooser") { context.startActivity(chooser) }
        .onFailure { BriefToast.show(AppI18n.t("unable_to_open_file")) }
}
