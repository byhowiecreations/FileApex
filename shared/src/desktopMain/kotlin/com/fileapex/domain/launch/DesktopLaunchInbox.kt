package com.fileapex.domain.launch

import com.fileapex.domain.share.IncomingShareFile
import com.fileapex.domain.share.IncomingSharePayload
import java.io.File
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
data class DesktopLaunchRequest(
    val id: String = UUID.randomUUID().toString(),
    val args: List<String> = emptyList(),
    val cwd: String,
    val activate: Boolean = true,
    /** The display variables of the launcher, so a window opened inside the background service appears on the launcher's screen. */
    val display: Map<String, String> = emptyMap()
) {
    /** Sizes and flags only, so a refusal can be logged without paths, names or links. */
    fun shape(): String = "idLength=${id.length}, args=${args.size}, cwdLength=${cwd.length}, cwdAbsolute=${File(cwd).isAbsolute}, activate=$activate, display=${display.size}"
}

data class DesktopLaunchInput(val id: String, val share: IncomingSharePayload?, val uris: List<String>, val activate: Boolean)

/** Launch requests remain pending until presentation consumes them, including during database bootstrap. */
class DesktopLaunchInbox {
    private val queued = MutableStateFlow<List<DesktopLaunchInput>>(emptyList())
    val pending = queued.asStateFlow()
    private val accepted = LinkedHashSet<String>()

    /** Refuses only requests that are too large to hold; an argument that cannot be used is skipped so the app still starts. */
    @Synchronized fun offer(request: DesktopLaunchRequest): Boolean {
        if (request.id.length !in 1..64 || request.args.size > 1024) return false
        if (request.id in accepted) return true
        if (queued.value.size >= 32) return false
        val base = request.cwd.takeIf { it.length <= 16_384 && '\u0000' !in it && File(it).isAbsolute }
        val uris = mutableListOf<String>()
        val files = mutableListOf<IncomingShareFile>()
        var skipped = 0
        request.args.forEach { argument ->
            val usable = argument.length <= 16_384 && '\u0000' !in argument && try {
                if (argument.startsWith("fileapex:", true) || argument.startsWith("apex:", true)) {
                    URI(argument)
                    uris += argument
                    true
                } else {
                    val raw = if (argument.startsWith("file:", true)) File(URI(argument)) else File(argument)
                    val path = if (raw.isAbsolute) raw else base?.let { File(it, argument) }
                    if (path == null) false else {
                        val absolute = path.toPath().toAbsolutePath().normalize().toFile()
                        files += IncomingShareFile(absolute.name, absolute.path, if (absolute.isFile) absolute.length() else 0L)
                        true
                    }
                }
            } catch (_: IllegalArgumentException) { false }
            catch (_: java.net.URISyntaxException) { false }
            if (!usable) skipped++
        }
        if (skipped > 0) println("DesktopLaunchInbox: skipped $skipped of ${request.args.size} unusable launch arguments")
        queued.value = queued.value + DesktopLaunchInput(request.id, files.takeIf { it.isNotEmpty() }?.let { IncomingSharePayload(request.id, it) }, uris.toList(), request.activate)
        accepted += request.id
        while (accepted.size > 512) accepted.remove(accepted.first())
        return true
    }

    @Synchronized fun consume(id: String) { queued.value = queued.value.filterNot { it.id == id } }

    companion object { val live = DesktopLaunchInbox() }
}
