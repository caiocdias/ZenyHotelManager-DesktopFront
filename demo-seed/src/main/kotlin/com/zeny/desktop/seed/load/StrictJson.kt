package com.zeny.desktop.seed.load

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

/**
 * O que o `Json.parseToJsonElement` da versão travada aceita e o JSON estrito recusa: valor sem aspas que não é número,
 * `true`, `false` nem `null` (`'texto'`, `Lavanderia`, `01`), caractere de controle cru (U+0000 a U+001F) dentro de
 * texto, que a RFC 8259 §7 só admite escapado, e chave repetida no mesmo objeto (o parser fica com a última). Roda
 * sobre um texto que o parser já aceitou, então só precisa distinguir texto, chave, literal e estrutura.
 * A chave é comparada já decodificada (`"version"` repete `"version"`).
 */
internal object StrictJson {
    /** Um literal fora de aspas ou um caractere de controle cru que não é JSON estrito, com a posição no texto. */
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
        var malformed: Malformed? = null
        var i = 0
        while (i < text.length && malformed == null) {
            val c = text[i]
            when {
                c == '"' -> {
                    val end = string(text, i, frames, repeated)
                    malformed = controlCharacter(text, i, end)?.let(::Malformed)
                    i = end
                }

                c in STRUCTURE -> {
                    structure(c, frames)
                }

                !c.isWhitespace() -> {
                    val end = literalEnd(text, i)
                    if (!LITERAL.matches(text.substring(i, end))) malformed = Malformed(i)
                    i = end - 1
                }
            }
            i++
        }
        return malformed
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
            if (!top.keys.add(key)) {
                repeated +=
                    LoadError(pathOf(frames) + ".${LoadRules.pathKey(key)}", "Chave repetida no mesmo objeto.")
            }
            top.current = key
            top.expectsKey = false
        }
        return end
    }

    /** A posição do primeiro caractere de controle cru entre as aspas [open] e [close], ou `null`. */
    private fun controlCharacter(
        text: String,
        open: Int,
        close: Int,
    ): Int? = (open + 1 until close).firstOrNull { text[it] < ' ' }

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
                is ObjectFrame -> ".${LoadRules.pathKey(f.current)}"
                is ArrayFrame -> "[${f.index}]"
            }
        }
}
