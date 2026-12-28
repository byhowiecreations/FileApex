package com.fileapex.wear.link

import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the watch app and the phone app say to each other. The watch module compiles this folder too, so it holds plain
 * Kotlin only and must not reach into the rest of the app.
 */
object WearLink {
    const val PHONE_CAPABILITY = "fileapex_phone"
    const val WATCH_CAPABILITY = "fileapex_watch"

    const val BOARD = "/fileapex/board"
    const val UNREAD = "/fileapex/unread"
    const val NOTE = "/fileapex/note"
    const val CHECK = "/fileapex/check"
    const val RING = "/fileapex/ring"
    /** The one question the phone asks the watch, when someone checks the batteries. */
    const val LEVEL = "/fileapex/level"
    /** The only thing kept in the Data Layer: it has to wait there until the phone is back in reach. */
    const val BATTERY = "/fileapex/battery"

    /** Google Play services refuses messages over 100 KB. */
    const val MAX_BYTES = 90_000
    const val MAX_NOTE_CHARS = 4_000

    /** Marks the posts that come from a watch. The phone sends them, but they carry the name of the watch. */
    const val POST_ID_PREFIX = "watch-"

    fun isWatchPost(id: String): Boolean = id.startsWith(POST_ID_PREFIX)

    private val json = Json { ignoreUnknownKeys = true }

    fun <T> encode(serializer: SerializationStrategy<T>, value: T): ByteArray =
        json.encodeToString(serializer, value).encodeToByteArray()

    /** Null for anything that is missing, too large or not what was expected. */
    fun <T> decode(serializer: DeserializationStrategy<T>, bytes: ByteArray?): T? {
        if (bytes == null || bytes.isEmpty() || bytes.size > MAX_BYTES) return null
        return try {
            json.decodeFromString(serializer, bytes.decodeToString())
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

@Serializable
data class WatchBoard(val posts: List<WatchPost>, val devices: List<WatchDevice> = emptyList())

@Serializable
data class WatchPost(
    val id: String,
    val author: String,
    val text: String,
    val epochMs: Long,
    val unread: Boolean = false,
    /** Null for a post that is no checklist. */
    val checklist: List<WatchCheckLine>? = null
)

@Serializable
data class WatchCheckLine(val id: String, val text: String, val done: Boolean)

@Serializable
data class WatchDevice(val id: String, val name: String, val online: Boolean)

@Serializable
data class WatchUnread(val count: Int)

/** [id] is made on the watch, so a request that is sent twice makes one post. */
@Serializable
data class WatchNote(val id: String, val text: String, val name: String = "")

@Serializable
data class WatchCheck(val itemId: String, val done: Boolean)

@Serializable
data class WatchRing(val deviceId: String)

@Serializable
data class WatchAnswer(val ok: Boolean)

/** [cycle] numbers the discharge, so the phone knows which alert this is about. */
@Serializable
data class WatchBattery(val low: Boolean, val level: Int, val name: String, val cycle: Long)

@Serializable
data class WatchLevel(val name: String, val levelPercent: Int?, val charging: Boolean, val lowPower: Boolean = false)
