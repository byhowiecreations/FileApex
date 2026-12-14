package com.fileapex.platform

import com.fileapex.util.cancellableCatching
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Registers the FileApex helper as a Firefox native messaging host for this user, so the extension can ask it for the app's port. */
object NativeHostRegistration {
    const val HOST_NAME = "com.fileapex.host"
    const val EXTENSION_ID = "fileapex@local.fileapex"
    private const val HELPER_NAME = "fileapex-host"
    private const val REGISTRY_ROOT = "HKCU\\Software\\Mozilla\\NativeMessagingHosts"

    fun manifest(helperPath: String): String = JsonObject(
        mapOf(
            "name" to JsonPrimitive(HOST_NAME),
            "description" to JsonPrimitive("FileApex port for the browser extension"),
            "path" to JsonPrimitive(helperPath),
            "type" to JsonPrimitive("stdio"),
            "allowed_extensions" to JsonArray(listOf(JsonPrimitive(EXTENSION_ID)))
        )
    ).toString()

    fun manifestDirectory(os: DesktopPlatformPaths.DesktopOs, home: File): File? = when (os) {
        DesktopPlatformPaths.DesktopOs.MacOs -> File(home, "Library/Application Support/Mozilla/NativeMessagingHosts")
        DesktopPlatformPaths.DesktopOs.Linux -> File(home, ".mozilla/native-messaging-hosts")
        else -> null
    }

    fun registryKey(): String = "$REGISTRY_ROOT\\$HOST_NAME"

    fun helperPath(os: DesktopPlatformPaths.DesktopOs, directory: File): File =
        File(directory, if (os == DesktopPlatformPaths.DesktopOs.Windows) "$HELPER_NAME.exe" else HELPER_NAME)

    fun writeManifest(directory: File, helperPath: String): File {
        directory.mkdirs()
        val file = File(directory, "$HOST_NAME.json")
        val temp = File(directory, "$HOST_NAME.json.tmp")
        try {
            temp.writeText(manifest(helperPath))
            java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
        return file
    }

    fun removeManifest(directory: File) {
        File(directory, "$HOST_NAME.json").delete()
    }

    fun registryCommand(manifest: File): List<String> =
        listOf("reg", "add", registryKey(), "/ve", "/t", "REG_SZ", "/d", manifest.absolutePath, "/f")

    /** Registers [helper] for this user when it exists; false when this build ships none (a source run, a Play-style package). */
    fun registerIfPresent(os: DesktopPlatformPaths.DesktopOs, home: File, helper: File): Boolean {
        if (!helper.isFile) return false
        when (os) {
            DesktopPlatformPaths.DesktopOs.Windows -> {
                val manifest = writeManifest(File(DesktopPlatformPaths.applicationSupportDirectory(), "native-host"), helper.absolutePath)
                val process = ProcessBuilder(registryCommand(manifest)).redirectErrorStream(true).start()
                process.inputStream.readBytes()
                check(process.waitFor() == 0) { "Registering the native messaging host failed" }
            }
            else -> writeManifest(manifestDirectory(os, home) ?: return false, helper.absolutePath)
        }
        return true
    }

    /** Called at launch, off the UI thread: keeps the registration pointing at the helper of the app that is running. */
    fun registerOnLaunch() {
        val helper = com.fileapex.tailscale.nativeHostHelper() ?: return
        cancellableCatching("NativeHostRegistration registerOnLaunch") {
            registerIfPresent(DesktopPlatformPaths.desktopOs, File(System.getProperty("user.home")), helper)
        }.onFailure { DesktopLifecycleLog.log("native messaging host registration failed: ${it.javaClass.simpleName}") }
    }
}
