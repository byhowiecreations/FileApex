package com.fileapex.tailscale

import java.io.File

internal object TsnetHelperLocator {
    enum class Platform { WINDOWS, LINUX, MAC }

    fun fileName(platform: Platform): String = if (platform == Platform.WINDOWS) "FileApexTsnet.exe" else "FileApexTsnet"

    fun resolve(platform: Platform, resourcesDir: String?, command: String?, userDir: String): File? =
        candidates(platform, resourcesDir, command, userDir).firstOrNull { it.isFile }

    fun candidates(platform: Platform, resourcesDir: String?, command: String?, userDir: String): List<File> {
        val name = fileName(platform)
        val user = File(userDir)
        val commandDir = command?.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
        return when (platform) {
            Platform.WINDOWS -> listOfNotNull(
                commandDir?.resolve(name),
                user.resolve(name),
                user.resolve("windows/build/Tsnet/$name"),
                user.parentFile?.resolve("windows/build/Tsnet/$name")
            )
            Platform.LINUX -> buildList {
                resourcesDir?.takeIf { it.isNotBlank() }?.let { add(File(it, name)) }
                var cursor = commandDir
                repeat(4) {
                    val current = cursor ?: return@repeat
                    add(File(current, "lib/app/$name"))
                    add(File(current, "lib/$name"))
                    add(File(current, name))
                    cursor = current.parentFile
                }
                add(user.resolve("linux/build/Tsnet/$name"))
                user.parentFile?.let { add(it.resolve("linux/build/Tsnet/$name")) }
            }
            Platform.MAC -> buildList {
                listOfNotNull(resourcesDir?.takeIf { it.isNotBlank() }?.let(::File), commandDir).forEachIndexed { index, start ->
                    var cursor: File? = start
                    repeat(if (index == 0) 6 else 10) {
                        val current = cursor ?: return@repeat
                        if (current.name.endsWith(".app")) add(File(current, "Contents/Helpers/$name"))
                        cursor = current.parentFile
                    }
                }
                add(user.resolve("macos/build/Tsnet/$name"))
                user.parentFile?.let { add(it.resolve("macos/build/Tsnet/$name")) }
            }
        }
    }
}
