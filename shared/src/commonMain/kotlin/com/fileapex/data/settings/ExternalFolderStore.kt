package com.fileapex.data.settings

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A folder the owner granted through the system picker; [bookmark] is the platform's base64 handle that reopens it. */
@Serializable
data class ExternalFolderEntry(val label: String, val bookmark: String)

class ExternalFolderStore(private val store: SettingsKvStore) {
    private val state = MutableStateFlow(read())
    val folders: StateFlow<List<ExternalFolderEntry>> = state.asStateFlow()

    fun add(entry: ExternalFolderEntry) = write(state.value + entry)

    fun remove(bookmark: String) = write(state.value.filter { it.bookmark != bookmark })

    fun replaceBookmark(old: String, new: String) =
        write(state.value.map { if (it.bookmark == old) it.copy(bookmark = new) else it })

    fun forgetInMemory() {
        state.value = emptyList()
    }

    private fun write(next: List<ExternalFolderEntry>) {
        state.value = next
        store.putString(BaseAppSettings.KEY_EXTERNAL_FOLDERS, json.encodeToString(serializer, next))
    }

    private fun read(): List<ExternalFolderEntry> {
        val text = store.getString(BaseAppSettings.KEY_EXTERNAL_FOLDERS, "")
        if (text.isBlank()) return emptyList()
        return try {
            json.decodeFromString(serializer, text)
        } catch (error: kotlinx.serialization.SerializationException) {
            println("ExternalFolderStore: stored folders unreadable - ${error::class.simpleName}")
            emptyList()
        }
    }

    private companion object {
        val json = Json
        val serializer = ListSerializer(ExternalFolderEntry.serializer())
    }
}
