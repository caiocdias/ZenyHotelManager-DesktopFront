package com.zeny.desktop.app.reservations

/** O resultado de ler o texto digitado da hora prevista de chegada. */
sealed interface ArrivalTimeParse {
    /** Campo vazio: sem hora. */
    data object Blank : ArrivalTimeParse

    /** Hora válida, já em `HH:mm`. */
    data class Valid(
        val hhmm: String,
    ) : ArrivalTimeParse

    data object Invalid : ArrivalTimeParse
}

/** A hora prevista de chegada na tela: hora local do hotel, `HH:mm`, sem conversão de fuso. */
object ArrivalTimeText {
    const val LABEL = "Hora prevista de chegada"
    const val INVALID = "Informe a hora no formato HH:mm, de 00:00 a 23:59."
    const val NOT_INFORMED = "Não informada"

    private const val FIELD = "expectedArrivalTime"
    private val TYPED = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val SERVER = Regex("""(\d{2}:\d{2})(?::\d{2})?""")
    private const val SECONDS_GROUP = 3
    private const val MAX_HOUR = 23
    private const val MAX_MINUTE = 59

    fun parse(typed: String): ArrivalTimeParse {
        val text = typed.trim()
        val match = TYPED.matchEntire(text)
        return when {
            text.isEmpty() -> ArrivalTimeParse.Blank
            match == null -> ArrivalTimeParse.Invalid
            else -> validTime(match.groupValues[1], match.groupValues[2], match.groupValues[SECONDS_GROUP])
        }
    }

    private fun validTime(
        hour: String,
        minute: String,
        second: String,
    ): ArrivalTimeParse {
        val valid =
            hour.toInt() <= MAX_HOUR && minute.toInt() <= MAX_MINUTE &&
                (second.isEmpty() || second.toInt() <= MAX_MINUTE)
        return if (valid) ArrivalTimeParse.Valid(hour.padStart(2, '0') + ":" + minute) else ArrivalTimeParse.Invalid
    }

    /** `HH:mm` para `HH:mm` ou `HH:mm:ss`; `null` para nulo ou em branco; o próprio texto se não casar. */
    fun display(value: String?): String? {
        if (value == null || value.isBlank()) return null
        return SERVER.matchEntire(value.trim())?.groupValues?.get(1) ?: value
    }

    fun isArrivalTimeField(field: String): Boolean = field == FIELD || field.endsWith(".$FIELD")
}
