package com.nero.assist.tools

import com.nero.assist.data.QuickNotesStore
import kotlinx.serialization.json.JsonObject

class SaveQuickNoteTool : Tool(
    "save_quick_note",
    "Salva uma anotação rápida no arquivo privado local do Jarvis, sem precisar de internet.",
    schema("note" to str("Texto da anotação (até 2000 caracteres)"), required = listOf("note")),
) {
    override suspend fun run(ctx: ToolContext, args: JsonObject): String {
        ctx.notes.add(args.req("note"))
        return "Anotação rápida salva no aparelho."
    }
}

class ListQuickNotesTool : Tool(
    "list_quick_notes",
    "Lista as anotações rápidas que estão salvas localmente no aparelho.",
) {
    override suspend fun run(ctx: ToolContext, args: JsonObject): String {
        val notes = ctx.notes.items.value.sortedByDescending { it.createdAt }.take(20)
        if (notes.isEmpty()) return "Ainda não há anotações rápidas salvas."
        return notes.joinToString("\n") { "[${it.id}] ${it.text}" }
    }
}
