package com.fileapex.platform

import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.UserPrincipal
import java.io.IOException
import com.fileapex.util.cancellableCatching

/** Writes `local-api.json` for the macOS extensions: written new, owner-only, then moved into place. */
object LocalApiFile {
    private const val MAC_APP_GROUP_ID = "75R57SAG7F.group.com.fileapex"

    fun publish(payload: String) {
        val mirror = if (DesktopPlatformPaths.isMacOs()) {
            val home = System.getProperty("user.home").orEmpty()
            if (home.isNotBlank()) File(home, "Library/Group Containers/$MAC_APP_GROUP_ID/local-api.json") else null
        } else {
            null
        }
        publish(DesktopPlatformPaths.localApiFile(), payload, mirror = mirror)
    }

    internal fun publish(file: File, payload: String, mirror: File? = null) {
        writeAtomicallyOwnerOnly(file, payload)
        if (mirror != null) {
            cancellableCatching("LocalApiFile publish mirror") {
                writeAtomicallyOwnerOnly(mirror, payload)
            }
        }
    }

    private fun writeAtomicallyOwnerOnly(file: File, payload: String) {
        val dir = file.absoluteFile.parentFile.also { it.mkdirs() }
        if (cancellableCatching("LocalApiFile publish") { file.isFile && file.readText() == payload && ownerOnly(file) }.getOrDefault(false)) return
        val ownerOnly = privateAttribute(dir)
        val temp = Files.createTempFile(dir.toPath(), "${file.name}.", ".tmp", ownerOnly)
        try {
            Files.writeString(temp, payload)
            Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun privateAttribute(dir: File): FileAttribute<*> {
        val store = Files.getFileStore(dir.toPath())
        if (store.supportsFileAttributeView("posix")) return PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
        if (!store.supportsFileAttributeView("acl")) throw IOException("Private local files are unsupported on this filesystem")
        val entries = privatePrincipals(Files.getOwner(dir.toPath()), processUser()).map { principal ->
            AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(principal)
                .setPermissions(java.util.EnumSet.allOf(AclEntryPermission::class.java)).build()
        }
        return object : FileAttribute<List<AclEntry>> {
            override fun name() = "acl:acl"
            override fun value() = entries
        }
    }

    /** An elevated first run owns the folder as Administrators, so the account that started the process is granted too. */
    internal fun privatePrincipals(owner: UserPrincipal, user: UserPrincipal): List<UserPrincipal> = listOf(owner, user).distinct()

    internal fun isPrivateAcl(entries: List<AclEntry>, owner: UserPrincipal, user: UserPrincipal): Boolean =
        entries.isNotEmpty() && entries.all { it.type() == AclEntryType.ALLOW && it.principal() in privatePrincipals(owner, user) }

    private fun processUser(): UserPrincipal =
        FileSystems.getDefault().userPrincipalLookupService.lookupPrincipalByName(System.getProperty("user.name"))

    internal fun ownerOnly(file: File): Boolean {
        if (Files.getFileStore(file.toPath()).supportsFileAttributeView("posix"))
            return Files.getPosixFilePermissions(file.toPath()) == PosixFilePermissions.fromString("rw-------")
        val acl = Files.getFileAttributeView(file.toPath(), AclFileAttributeView::class.java) ?: return false
        return isPrivateAcl(acl.acl, acl.owner, processUser())
    }
}

/**
 * The old share handoff staged full copies of the files you shared and wrote job files with paths and note text. Nothing
 * writes them any more, so any that an older version left are removed at start.
 */
object LegacyHandoffCleanup {
    private val folders = listOf("send-jobs", "send-staging", "bulletin-jobs")
    private val files = listOf("ready-device-ids.json")

    fun run(supportDirectory: File) {
        folders.forEach { cancellableCatching("LocalApiFile run") { File(supportDirectory, it).deleteRecursively() } }
        files.forEach { cancellableCatching("LocalApiFile run 2") { File(supportDirectory, it).delete() } }
    }

    fun run() = run(DesktopPlatformPaths.applicationSupportDirectory())
}
