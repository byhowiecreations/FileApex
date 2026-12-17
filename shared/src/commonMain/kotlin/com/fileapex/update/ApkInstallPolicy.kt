package com.fileapex.update

enum class ApkInstallRoute { None, Package, FileApexUpdate }

enum class ApkTapAction { InstallPackage, ExplainInstall, Ignore, Open }

/**
 * Where an Android package in the file browser goes. Store builds have no install permission (Play policy, and
 * F-Droid updates the app itself), so they never offer Install. FileApex's own package installs only through the
 * update checks (same package, same signing key, newer version) and only on an explicit Install, never on a tap.
 */
object ApkInstallPolicy {
    fun route(fileName: String, isLocal: Boolean, isAndroid: Boolean, managedByStore: Boolean): ApkInstallRoute = when {
        !isLocal || !isAndroid || managedByStore || !isPackage(fileName) -> ApkInstallRoute.None
        BulletinApkUpdatePolicy.matchesAutoUpdateApk(fileName) -> ApkInstallRoute.FileApexUpdate
        else -> ApkInstallRoute.Package
    }

    fun onTap(fileName: String, managedByStore: Boolean): ApkTapAction {
        val fileApex = BulletinApkUpdatePolicy.matchesAutoUpdateApk(fileName)
        return when {
            fileApex && managedByStore -> ApkTapAction.Ignore
            fileApex -> ApkTapAction.ExplainInstall
            BulletinApkUpdatePolicy.installsOnUserTap(fileName) && !managedByStore -> ApkTapAction.InstallPackage
            else -> ApkTapAction.Open
        }
    }

    private fun isPackage(fileName: String): Boolean = fileName.trim().endsWith(".apk", ignoreCase = true)
}
