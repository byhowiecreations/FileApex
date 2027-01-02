package com.fileapex.update

import com.fileapex.i18n.AppI18n
import com.fileapex.platform.DesktopPlatformPaths
import java.io.File
import kotlin.text.Charsets
import kotlin.system.exitProcess
import com.fileapex.util.cancellableCatching

actual object PlatformUpdateInstaller {
    actual val opensReleasePage: Boolean
        get() = DesktopPlatformPaths.isLinux() && LinuxInstall.kind == LinuxInstallKind.Other

    actual fun updateCacheDirectory(): String {
        // The user's own app-data folder, owner-only: a shared temp folder lets another local user swap the download.
        val dir = File(DesktopPlatformPaths.applicationSupportDirectory(), "updates")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        cancellableCatching("PlatformUpdateInstaller.desktop: java.nio.file.Files.setPosixFilePermi") {
            java.nio.file.Files.setPosixFilePermissions(dir.toPath(), java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"))
        }
        return dir.absolutePath
    }

    private fun isWindows(): Boolean = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    actual val deviceAbis: List<String> = emptyList()

    actual fun selectAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
        if (isWindows()) {
            return assets.firstOrNull { it.name.endsWith(".exe", ignoreCase = true) }
        }
        if (DesktopPlatformPaths.isLinux()) {
            return linuxAssetFor(assets, LinuxInstall.kind, System.getProperty("os.arch").orEmpty().lowercase())
        }
        if (!DesktopPlatformPaths.isMacOs()) return null
        val arch = System.getProperty("os.arch").orEmpty().lowercase()
        val wantsSilicon = arch == "aarch64" || arch == "arm64"
        return macAssetFor(assets, wantsSilicon)
    }

    actual fun installAndRelaunch(localFilePath: String, remoteVersion: String) {
        val osName = System.getProperty("os.name").orEmpty().lowercase()
        if (osName.contains("win")) {
            val installer = File(localFilePath)
            check(installer.isFile) { AppI18n.t("update_file_missing") }
            ProcessBuilder("cmd", "/c", "start", "", installer.absolutePath).start()
            exitProcess(0)
        }
        if (osName.contains("linux")) {
            installOnLinux(File(localFilePath), remoteVersion)
            return
        }
        check(osName.contains("mac")) {
            AppI18n.t("update_mac_only")
        }
        val asset = File(localFilePath)
        check(asset.isFile) { AppI18n.t("update_file_missing") }

        val targetApp = resolveInstallTargetApp()
        val scriptFile = File(updateCacheDirectory(), "fileapex-apply-update.sh")
        scriptFile.writeText(
            buildMacUpdateScript(
                assetPath = asset.absolutePath,
                targetAppPath = targetApp.absolutePath,
                pinnedCertSha1 = MacReleaseIdentity.CERT_SHA1
            ),
            Charsets.UTF_8
        )
        scriptFile.setExecutable(true)

        println(
            "PlatformUpdateInstaller: spawning macOS update script for $remoteVersion → " +
                targetApp.absolutePath
        )
        ProcessBuilder("/bin/bash", scriptFile.absolutePath)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()

        // Clear the path so the replacement bundle can overwrite / relaunch.
        exitProcess(0)
    }

    private fun installOnLinux(downloaded: File, remoteVersion: String) {
        check(downloaded.isFile) { AppI18n.t("update_file_missing") }
        val safeVersion = remoteVersion.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val fileName = downloaded.name.removePrefix("$safeVersion-")
        if (LinuxInstall.replacesItself()) {
            val updated = replaceAppImage(checkNotNull(LinuxInstall.appImageFile()), downloaded, fileName)
            ProcessBuilder("/bin/sh", "-c", "sleep 3; exec \"\$0\"", updated.absolutePath)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            downloaded.delete()
            exitProcess(0)
        }
        val downloads = DesktopPlatformPaths.xdgUserDirectory("DOWNLOAD")?.takeIf { it.isDirectory }
            ?: File(System.getProperty("user.home") ?: ".", "Downloads")
        val saved = saveUpdateToFolder(downloaded, downloads, fileName)
        // A package opens in the system installer, which asks for the password itself; an AppImage is only shown, and so is
        // an Arch package, because Arch has no such installer and would open it as an archive.
        val toOpen = if (LinuxInstall.kind == LinuxInstallKind.AppImage || LinuxInstall.kind == LinuxInstallKind.Arch) downloads else saved
        ProcessBuilder("xdg-open", toOpen.absolutePath)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    }

    private fun resolveInstallTargetApp(): File {
        val resourcesDir = System.getProperty("compose.application.resources.dir")
        if (resourcesDir.isNullOrBlank()) {
            val message =
                "CRITICAL: cannot resolve FileApex.app bundle " +
                    "(compose.application.resources.dir is missing). Aborting update, " +
                    "refusing to fall back to /Applications/FileApex.app"
            System.err.println("PlatformUpdateInstaller: $message")
            error(message)
        }
        // …/FileApex.app/Contents/app  →  FileApex.app
        val appBundle = File(resourcesDir).parentFile?.parentFile
        if (appBundle == null || !appBundle.name.endsWith(".app") || !appBundle.isDirectory) {
            val message =
                "CRITICAL: cannot resolve FileApex.app from resources.dir=$resourcesDir. " +
                    "Aborting update, refusing to fall back to /Applications/FileApex.app"
            System.err.println("PlatformUpdateInstaller: $message")
            error(message)
        }
        return appBundle
    }

    private fun buildMacUpdateScript(assetPath: String, targetAppPath: String, pinnedCertSha1: String): String {
        val asset = shellQuote(assetPath)
        val target = shellQuote(targetAppPath)
        val d = Char(36).toString()
        return buildString {
            appendLine("#!/bin/bash")
            appendLine("set -euo pipefail")
            appendLine("sleep 1")
            appendLine("ASSET=$asset")
            appendLine("TARGET=$target")
            appendLine("TMP_DIR=\"${d}(mktemp -d /tmp/FileApexUpdate.XXXXXX)\"")
            appendLine("STAGE=''")
            appendLine("MOUNT=''")
            appendLine("cleanup() {")
            appendLine("  local status=${d}?")
            appendLine("  trap - EXIT")
            appendLine("  set +e")
            appendLine("  if [[ -d \"${d}STAGE/old.app\" && ! -e \"${d}TARGET\" ]]; then mv \"${d}STAGE/old.app\" \"${d}TARGET\"; fi")
            // The staging folder may hold the only copy of the app, so it goes only when the app is in place.
            appendLine("  if [[ -n \"${d}STAGE\" && -d \"${d}TARGET\" ]]; then rm -rf \"${d}STAGE\"; fi")
            appendLine("  if [[ -n \"${d}MOUNT\" ]]; then hdiutil detach \"${d}MOUNT\" -quiet; fi")
            appendLine("  rm -rf \"${d}TMP_DIR\"")
            appendLine("  if [[ ${d}status -ne 0 ]]; then open \"${d}TARGET\"; fi")
            appendLine("  exit ${d}status")
            appendLine("}")
            appendLine("trap cleanup EXIT")
            appendLine()
            appendLine(macUpdateIdentityGuardShell(pinnedCertSha1))
            appendLine()
            appendLine("verify_app() {")
            appendLine("  codesign --verify --deep --strict \"${d}1\" || { echo \"FileApex update: signature check failed\" >&2; return 1; }")
            appendLine(
                "  pinned_identity_ok \"${d}1\" || { echo \"FileApex update: signed by a different identity\" >&2; return 1; }"
            )
            appendLine(
                "  [[ \"${d}(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' \"${d}1/Contents/Info.plist\")\" == \"com.fileapex\" ]] " +
                    "|| { echo \"FileApex update: not a FileApex bundle\" >&2; return 1; }"
            )
            appendLine("}")
            appendLine()
            // Copying over the installed app would keep files only the old version had, which breaks the new signature.
            appendLine("replace_app() {")
            appendLine("  STAGE=\"${d}(mktemp -d \"${d}(dirname \"${d}TARGET\")/.FileApexUpdate.XXXXXX\")\"")
            appendLine("  ditto \"${d}1\" \"${d}STAGE/new.app\"")
            appendLine("  verify_app \"${d}STAGE/new.app\"")
            appendLine("  mv \"${d}TARGET\" \"${d}STAGE/old.app\"")
            appendLine("  mv \"${d}STAGE/new.app\" \"${d}TARGET\"")
            appendLine("  rm -rf \"${d}STAGE\"")
            appendLine("}")
            appendLine()
            appendLine("if [[ \"${d}ASSET\" == *.dmg ]]; then")
            appendLine("  ATTACH_OUT=\"${d}(hdiutil attach -nobrowse -readonly \"${d}ASSET\")\"")
            appendLine(
                "  MOUNT=\"${d}(printf '%s\\n' \"${d}ATTACH_OUT\" | " +
                    "awk -F'\\t' '/\\/Volumes\\//{print ${d}NF; exit}')\""
            )
            appendLine("  if [[ -z \"${d}MOUNT\" ]]; then")
            appendLine(
                "    MOUNT=\"${d}(printf '%s\\n' \"${d}ATTACH_OUT\" | " +
                    "grep -o '/Volumes/[^ ]*' | tail -1)\""
            )
            appendLine("  fi")
            appendLine(
                "  SRC_APP=\"${d}(find \"${d}MOUNT\" -maxdepth 3 -name '*.app' -print -quit)\""
            )
            appendLine("  if [[ -z \"${d}SRC_APP\" ]]; then")
            appendLine("    echo \"FileApex update: no .app found in DMG\" >&2")
            appendLine("    exit 1")
            appendLine("  fi")
            appendLine("  verify_app \"${d}SRC_APP\"")
            appendLine("  replace_app \"${d}SRC_APP\"")
            appendLine("elif [[ \"${d}ASSET\" == *.zip ]]; then")
            appendLine("  unzip -q \"${d}ASSET\" -d \"${d}TMP_DIR\"")
            appendLine(
                "  SRC_APP=\"${d}(find \"${d}TMP_DIR\" -maxdepth 4 -name '*.app' -print -quit)\""
            )
            appendLine("  if [[ -z \"${d}SRC_APP\" ]]; then")
            appendLine("    echo \"FileApex update: no .app found in ZIP\" >&2")
            appendLine("    exit 1")
            appendLine("  fi")
            appendLine("  verify_app \"${d}SRC_APP\"")
            appendLine("  replace_app \"${d}SRC_APP\"")
            appendLine("else")
            appendLine("  echo \"FileApex update: unsupported asset ${d}ASSET\" >&2")
            appendLine("  exit 1")
            appendLine("fi")
            appendLine()
            appendLine("open \"${d}TARGET\"")
        }
    }

    private fun shellQuote(value: String): String {
        return "'" + value.replace("'", "'\\''") + "'"
    }
}

private val siliconTags = listOf("silicon", "arm64", "aarch64")
private val intelTags = listOf("intel", "x86_64", "x64", "amd64")

/** The DMG built for this Mac's chip. A DMG tagged for the other chip is never chosen. */
internal fun macAssetFor(assets: List<GitHubReleaseAsset>, wantsSilicon: Boolean): GitHubReleaseAsset? {
    fun GitHubReleaseAsset.tagged(tags: List<String>) = tags.any { name.contains(it, ignoreCase = true) }
    val installers = assets.filter {
        it.name.endsWith(".dmg", ignoreCase = true) || it.name.endsWith(".zip", ignoreCase = true)
    }
    val own = if (wantsSilicon) siliconTags else intelTags
    val other = if (wantsSilicon) intelTags else siliconTags
    val matching = installers.filter { it.tagged(own) }.ifEmpty { installers.filter { !it.tagged(other) && !it.tagged(own) } }
    return matching.firstOrNull { it.name.endsWith(".dmg", ignoreCase = true) } ?: matching.firstOrNull()
}
