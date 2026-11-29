package com.zeny.desktop.app.management

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Uma linha "campo: valor" dos valores antes ou depois de uma entrada da trilha. [masked] marca o `"***"` que o
 * servidor manda no lugar de segredo: a tela mostra "•••" e nunca o trata como valor. Sem [path] (a linha de
 * truncamento), só o [text].
 */
data class AuditValueLine(
    val path: String,
    val text: String,
    val masked: Boolean = false,
) {
    val display: String get() = if (path.isEmpty()) text else "$path: $text"
}

/**
 * Achata o `before`/`after` da trilha, um JSON de forma arbitrária e não confiável, em linhas "campo: valor": objeto
 * aninhado vira caminho com ponto, lista vira `[i]`, `null` e número viram texto, e nunca sai JSON cru. Profundidade
 * acima de [MAX_DEPTH] ou mais de [MAX_LINES] linhas param com [MORE]; texto longo é cortado.
 */
object AuditValues {
    const val MAX_DEPTH = 8
    const val MAX_LINES = 200
    const val MORE = "… (mais campos)"
    const val MASK = "•••"
    const val EMPTY = "vazio"
    const val NULL = "nulo"
    private const val SERVER_MASK = "***"
    private const val MAX_TEXT = 500
    private const val MAX_KEY = 100

    fun flatten(json: JsonElement?): List<AuditValueLine> {
        if (json == null || json.isEmptyContainer()) return emptyList()
        val walk = Walk()
        walk.visit("", json, 0)
        if (walk.truncated) walk.lines += AuditValueLine("", MORE)
        return walk.lines
    }

    private fun JsonElement.isEmptyContainer(): Boolean =
        (this is JsonObject && isEmpty()) || (this is JsonArray && isEmpty())

    private class Walk {
        val lines = mutableListOf<AuditValueLine>()
        var truncated = false

        fun visit(
            path: String,
            element: JsonElement,
            depth: Int,
        ) {
            when {
                truncated -> Unit
                element is JsonObject -> container(path, depth, element.isEmpty()) { visitObject(path, element, depth) }
                element is JsonArray -> container(path, depth, element.isEmpty()) { visitArray(path, element, depth) }
                else -> leaf(path, element)
            }
        }

        private fun container(
            path: String,
            depth: Int,
            empty: Boolean,
            expand: () -> Unit,
        ) {
            when {
                empty -> leafLine(path, AuditValueLine(path, EMPTY))
                depth >= MAX_DEPTH -> truncated = true
                else -> expand()
            }
        }

        private fun visitObject(
            path: String,
            obj: JsonObject,
            depth: Int,
        ) {
            for ((key, value) in obj) {
                if (truncated) return
                val name = key.cutAt(MAX_KEY)
                visit(if (path.isEmpty()) name else "$path.$name", value, depth + 1)
            }
        }

        private fun visitArray(
            path: String,
            array: JsonArray,
            depth: Int,
        ) {
            array.forEachIndexed { index, value ->
                if (truncated) return
                visit("$path[$index]", value, depth + 1)
            }
        }

        private fun leaf(
            path: String,
            element: JsonElement,
        ) {
            val line =
                when {
                    element is JsonNull -> {
                        AuditValueLine(path, NULL)
                    }

                    element is JsonPrimitive && element.isString && element.content == SERVER_MASK -> {
                        AuditValueLine(path, MASK, masked = true)
                    }

                    element is JsonPrimitive -> {
                        AuditValueLine(path, element.content.cut())
                    }

                    else -> {
                        AuditValueLine(path, NULL)
                    }
                }
            leafLine(path, line)
        }

        private fun leafLine(
            path: String,
            line: AuditValueLine,
        ) {
            if (lines.size >= MAX_LINES) {
                truncated = true
            } else {
                lines += line.copy(path = path)
            }
        }

        private fun String.cut(): String = if (length > MAX_TEXT) cutAt(MAX_TEXT) + "…" else this

        /** Os primeiros [max] caracteres, sem deixar a metade de um par surrogate (emoji) no fim. */
        private fun String.cutAt(max: Int): String {
            if (length <= max) return this
            val end = if (this[max - 1].isHighSurrogate()) max - 1 else max
            return substring(0, end)
        }
    }
}
