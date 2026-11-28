package com.zeny.desktop.seed.load

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

/**
 * O que o `Json.parseToJsonElement` da versão travada aceita e o JSON estrito recusa: valor sem aspas que não é número,
 * `true`, `false` nem `null` (`'texto'`, `Lavanderia`, `01`) e chave repetida no mesmo objeto (o parser fica com a
 * última). Roda sobre um texto que o parser já aceitou, então só precisa distinguir texto, chave, literal e estrutura.
 * A chave é comparada já decodificada (`"version"` repete `"version"`).
 */
internal object StrictJson {
    /** Um literal fora de aspas que não é JSON estrito, com a posição dele no texto. */
    class Malformed(
        val offset: Int,
    )

    private val LITERAL = Regex("^(-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?|true|false|null)$")
    private const val STRUCTURE = "{}[],:\""

    private sealed interface Frame

    private class ObjectFrame(
        val keys: MutableSet<String> = mutableSetOf(),
        var current: String = "",
        var expectsKey: Boolean = true,
    ) : Frame

    private class ArrayFrame(
        var index: Int = 0,
    ) : Frame

    /** O literal malformado, ou `null`; [repeated] recebe cada chave repetida, com o caminho dela. */
    fun check(
        text: String,
        repeated: MutableList<LoadError>,
    ): Malformed? {
        val frames = ArrayDeque<Frame>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '"' -> {
                    i = string(text, i, frames, repeated)
                }

                c in STRUCTURE -> {
                    structure(c, frames)
                }

                !c.isWhitespace() -> {
                    val end = literalEnd(text, i)
                    if (!LITERAL.matches(text.substring(i, end))) return Malformed(i)
                    i = end - 1
                }
            }
            i++
        }
        return null
    }

    /** Lê o texto que abre em [open]; se ele é uma chave, confere a repetição. Devolve o índice das aspas finais. */
    private fun string(
        text: String,
        open: Int,
        frames: ArrayDeque<Frame>,
        repeated: MutableList<LoadError>,
    ): Int {
        var end = open + 1
        while (text[end] != '"') end += if (text[end] == '\\') 2 else 1
        val top = frames.lastOrNull()
        if (top is ObjectFrame && top.expectsKey) {
            val key = Json.parseToJsonElement(text.substring(open, end + 1)).jsonPrimitive.content
            if (!top.keys.add(key)) repeated += LoadError(pathOf(frames) + ".$key", "Chave repetida no mesmo objeto.")
            top.current = key
            top.expectsKey = false
        }
        return end
    }

    private fun structure(
        c: Char,
        frames: ArrayDeque<Frame>,
    ) {
        when (c) {
            '{' -> {
                frames.addLast(ObjectFrame())
            }

            '[' -> {
                frames.addLast(ArrayFrame())
            }

            '}', ']' -> {
                frames.removeLast()
            }

            ',' -> {
                when (val top = frames.lastOrNull()) {
                    is ObjectFrame -> top.expectsKey = true
                    is ArrayFrame -> top.index++
                    null -> Unit
                }
            }
        }
    }

    private fun literalEnd(
        text: String,
        from: Int,
    ): Int {
        var end = from
        while (end < text.length && !text[end].isWhitespace() && text[end] !in STRUCTURE) end++
        return end
    }

    /** O caminho do objeto do topo: cada moldura abaixo dele contribui com a chave ou o índice corrente. */
    private fun pathOf(frames: ArrayDeque<Frame>): String =
        frames.dropLast(1).joinToString("", prefix = "$") { f ->
            when (f) {
                is ObjectFrame -> ".${f.current}"
                is ArrayFrame -> "[${f.index}]"
            }
        }
}
