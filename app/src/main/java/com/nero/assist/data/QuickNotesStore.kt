package com.nero.assist.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class QuickNote(
    val id: String = UUID.randomUUID().toString().take(8),
    val text: String,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Notas locais no armazenamento privado do app; não dependem de rede nem entram em backup. */
class QuickNotesStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "quick-notes.json"))
    private val json = Json { encodeDefaults = true }
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<QuickNote>> = _items

    @Synchronized
    fun add(text: String): QuickNote {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "A anotação está vazia." }
        require(clean.length <= MAX_NOTE_LENGTH) { "A anotação deve ter até $MAX_NOTE_LENGTH caracteres." }
        val note = QuickNote(text = clean)
        persist(_items.value + note)
        return note
    }

    @Synchronized
    fun delete(id: String) {
        persist(_items.value.filterNot { it.id == id })
    }

    private fun load(): List<QuickNote> {
        if (!file.baseFile.exists()) return emptyList()
        return json.decodeFromString(ListSerializer(QuickNote.serializer()), file.baseFile.readText())
    }

    private fun persist(items: List<QuickNote>) {
        val stream = file.startWrite()
        try {
            stream.write(json.encodeToString(ListSerializer(QuickNote.serializer()), items).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
            _items.value = items
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    companion object {
        const val MAX_NOTE_LENGTH = 2000
    }
}
