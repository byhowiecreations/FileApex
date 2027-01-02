package com.fileapex.data.identity

import com.fileapex.platform.DesktopPlatformPaths
import com.fileapex.platform.defaultStorageRoot
import com.fileapex.platform.generateDeviceId
import com.fileapex.platform.platformDeviceName
import java.io.File
import java.util.Properties
import com.fileapex.util.cancellableCatching

actual fun loadLocalIdentity(): LocalIdentity {
    val props = loadProps()
    if (props.getProperty("sharePort").isNullOrBlank()) {
        settleFirstSharePort(props)
    }
    val deviceId = com.fileapex.security.LocalIdentityBinding.resolve(
        storedId = props.getProperty("deviceId"),
        fallbackId = ::generateDeviceId,
        persist = { id ->
            props.setProperty("deviceId", id)
            updateProps { fresh ->
                fresh.setProperty("deviceId", id)
                props.getProperty("previousDeviceId")?.let { fresh.setProperty("previousDeviceId", it) }
            }
        },
        remember = { previous -> props.setProperty("previousDeviceId", previous) },
        keptAcrossRotation = { props.getProperty("keptIdentity") }
    )
    val storedName = props.getProperty("deviceName")?.trim().orEmpty()
    return LocalIdentity(
        deviceId = deviceId,
        deviceName = storedName.ifBlank { platformDeviceName() },
        rootPath = defaultStorageRoot(),
        sharePort = com.fileapex.platform.SharePortSelection.parse(props.getProperty("sharePort")),
        previousDeviceId = props.getProperty("previousDeviceId")?.trim().orEmpty()
    )
}

/** The first time a port is needed one is drawn and written at once, so every later load, on any thread, sees the same one. */
private fun settleFirstSharePort(props: Properties) {
    updateProps { stored ->
        com.fileapex.platform.SharePortSelection.firstPortOrNull(stored.getProperty("sharePort"), com.fileapex.platform.SharePortSelection::randomPort)
            ?.let { stored.setProperty("sharePort", it.toString()) }
        stored.getProperty("sharePort")?.let { props.setProperty("sharePort", it) }
    }
}

actual fun clearPreviousDeviceId() {
    updateProps { it.remove("previousDeviceId") }
}

actual fun keepIdentityAcrossRotation(deviceId: String, publicKeyBase64: String) {
    updateProps { it.setProperty("keptIdentity", com.fileapex.security.KeptIdentity.encode(deviceId, publicKeyBase64)) }
}

fun storeLocalSharePort(port: Int) {
    require(com.fileapex.platform.SharePortSelection.isValid(port)) { "share port out of range" }
    updateProps { it.setProperty("sharePort", port.toString()) }
}

actual fun updateLocalDeviceName(newName: String) {
    val trimmed = newName.trim()
    require(trimmed.isNotEmpty()) { com.fileapex.i18n.AppI18n.t("device_name_empty") }
    updateProps { props ->
        if (props.getProperty("deviceId").isNullOrBlank()) {
            props.setProperty("deviceId", generateDeviceId())
        }
        props.setProperty("deviceName", trimmed)
    }
}

private fun identityFile(): File {
    DesktopPlatformPaths.applicationSupportDirectory()
    return DesktopPlatformPaths.identityPropertiesFile()
}

/** One lock for every read and write of the identity file, so a reader never sees a half written file or a lost update. */
private val identityFileLock = Any()

private fun updateProps(change: (Properties) -> Unit) {
    synchronized(identityFileLock) {
        val props = loadProps()
        change(props)
        persistProps(props)
    }
}

private fun loadProps(): Properties = synchronized(identityFileLock) { readProps() }

private fun readProps(): Properties {
    val props = Properties()
    for (candidate in identityLoadCandidates()) {
        if (!candidate.isFile) continue
        candidate.inputStream().use { props.load(it) }
        if (props.getProperty("deviceId") != null) {
            migrateIdentityIfNeeded(candidate)
            return props
        }
    }
    return props
}

private fun identityLoadCandidates(): List<File> {
    val primary = identityFile()
    return (listOf(primary) + DesktopPlatformPaths.legacyIdentityPropertiesCandidates())
        .distinctBy { it.absolutePath }
}

private fun migrateIdentityIfNeeded(loadedFrom: File) {
    val target = identityFile()
    if (loadedFrom.canonicalPath == target.canonicalPath) return
    cancellableCatching("LocalIdentity.desktop: DesktopPlatformPaths.applicationSupportDirector") {
        DesktopPlatformPaths.applicationSupportDirectory()
        loadedFrom.copyTo(target, overwrite = true)
    }
}

/** Written beside the file and moved over it, so a reader sees the old file or the new one, never a truncated one. */
private fun persistProps(props: Properties) = synchronized(identityFileLock) {
    DesktopPlatformPaths.applicationSupportDirectory()
    val target = identityFile().toPath()
    // A name of its own: the lock covers this process only, and another one may be saving at the same moment.
    val temp = java.nio.file.Files.createTempFile(target.parent, target.fileName.toString(), ".tmp")
    try {
        java.nio.file.Files.newOutputStream(temp).use { props.store(it, "FileApex identity") }
        java.nio.file.Files.move(temp, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    } finally {
        java.nio.file.Files.deleteIfExists(temp)
    }
}
