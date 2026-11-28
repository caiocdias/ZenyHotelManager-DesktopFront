package com.zeny.desktop.app.management

private const val ISO_PARTS = 3

/** Os textos de pessoa da seção "Grupos" da "Gestão". */
object GroupsText {
    const val SECTION_GROUPS = "Grupos"
    const val TAB_BLOCKS = "Bloqueios"
    const val TAB_INVENTORY = "Inventário"
    const val NO_TAB = "Nenhuma aba de grupos disponível para o seu perfil."

    const val ROOM_TYPE = "Tipo de UH"
    const val ROOM_TYPES = "Tipos de UH"
    const val FROM = "De (dd/mm/aaaa)"
    const val TO = "Até (dd/mm/aaaa)"
    const val SEARCH = "Consultar"
    const val NO_ROOM_TYPES = "Nenhum tipo de UH ativo para consultar."
    const val ROOM_TYPE_REQUIRED = "Escolha um tipo de UH."
    const val ROOM_TYPES_REQUIRED = "Escolha ao menos um tipo de UH."
    const val INVALID_DATE = "Data inválida. Use dd/mm/aaaa."
    const val PERIOD_ORDER = "O fim não pode ser antes do início."
    const val PERIOD_TOO_LONG = "O período pode ter no máximo 366 dias."
    const val EMPTY = "Sem datas de inventário neste período."
    const val OVERSOLD = "Sobrevendido"

    const val COLUMN_DATE = "Data"
    const val COLUMN_TOTAL = "Total"
    const val COLUMN_SOLD = "Vendidas"
    const val COLUMN_BLOCKED = "Bloqueadas"
    const val COLUMN_OUT_OF_ORDER = "Em OOO"
    const val COLUMN_LIMIT = "Limite de overbooking"
    const val COLUMN_AVAILABLE = "Disponível"

    const val READ_ONLY = "Você pode consultar o inventário, mas não alterá-lo."
    const val LIMIT_TITLE = "Definir limite de overbooking"
    const val LIMIT_FIELD = "Limite (0 a 50)"
    const val LIMIT_INVALID = "O limite deve ser um número inteiro de 0 a 50."
    const val LIMIT_SAVE = "Definir limite"
    const val WEEKDAYS = "Dias da semana"
    const val ALL_DAYS = "Todos os dias"
    const val WEEKDAYS_REQUIRED = "Marque ao menos um dia da semana ou escolha Todos os dias."

    const val RECOUNT_TITLE = "Recontar inventário"
    const val RECOUNT_HINT = "Sem datas, o servidor decide o período."
    const val RECOUNT = "Recontar"

    /** O resultado do limite: as linhas mudadas e as datas atingidas. */
    fun limitResult(
        changedRows: Int,
        matchedDates: Int,
    ): String =
        "Limite definido: $changedRows ${plural(changedRows, "linha mudada", "linhas mudadas")} em " +
            "$matchedDates ${plural(matchedDates, "data", "datas")}."

    /** O resultado da recontagem: as linhas mudadas, o período e os tipos recontados. */
    fun recountResult(
        changedRows: Int,
        from: String,
        to: String,
        roomTypes: Int,
    ): String =
        "Recontagem de ${displayIso(from)} a ${displayIso(to)}: $changedRows " +
            "${plural(changedRows, "linha mudada", "linhas mudadas")}, " +
            "$roomTypes ${plural(roomTypes, "tipo recontado", "tipos recontados")}."

    private fun plural(
        count: Int,
        one: String,
        many: String,
    ) = if (count == 1) one else many

    private fun displayIso(date: String): String =
        date
            .split('-')
            .takeIf { it.size == ISO_PARTS }
            ?.reversed()
            ?.joinToString("/") ?: date
}
