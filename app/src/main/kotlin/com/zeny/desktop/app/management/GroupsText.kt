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
    const val RECOUNT_HINT = "O período começa na data operacional e vai a 30 dias depois; ajuste se precisar."
    const val RECOUNT = "Recontar"

    const val FILTER_ACTIVE = "Ativos"
    const val FILTER_RELEASED = "Liberados"
    const val FILTER_ALL = "Todos"
    const val STATUS_ACTIVE = "Ativo"
    const val STATUS_RELEASED = "Liberado"
    const val STATUS_OTHER = "Outra situação"
    const val HOLDER_GUEST = "Hóspede"
    const val HOLDER_COMPANY = "Empresa"
    const val HOLDER_NONE = "Sem titular"
    const val ROOM_TYPE_UNKNOWN = "Tipo de UH inativo"
    const val ROOM_TYPE_NOT_LOADED = "Tipo de UH não carregado"
    const val ROOM_TYPES_UNREADABLE =
        "Não foi possível ler os tipos de UH (o perfil precisa ler o cadastro de UHs)."
    const val BLOCKS_EMPTY = "Nenhum bloqueio neste filtro."
    const val BLOCKS_READ_ONLY = "Você pode consultar os bloqueios, mas não criá-los nem alterá-los."
    const val LOAD_MORE = "Carregar mais"
    const val OPEN = "Abrir"
    const val COMPANY_SEARCH_LABEL = "Buscar empresa pelo nome"
    const val COMPANY_SEARCH = "Buscar"
    const val COMPANY_NONE = "Nenhuma empresa ativa encontrada."
    const val NEW_BLOCK = "Novo bloqueio"
    const val EDIT_BLOCK = "Editar"
    const val BACK_TO_LIST = "Voltar à lista"
    const val COLUMN_CODE = "Código"
    const val COLUMN_NAME = "Nome"
    const val COLUMN_HOLDER = "Titular"
    const val COLUMN_CUTOFF = "Data de corte"
    const val COLUMN_STATUS = "Situação"
    const val COLUMN_UNITS = "Contratadas / convertidas"
    const val COLUMN_CONTRACTED = "Contratadas"
    const val COLUMN_PICKED_UP = "Convertidas"
    const val COLUMN_RELEASED = "Liberadas"
    const val COLUMN_REMAINING = "Restantes"
    const val COLUMN_RATE = "Tarifa (R$)"
    const val MASTER_ACCOUNT = "Conta master do grupo aberta no financeiro."

    const val FORM_NEW_TITLE = "Novo bloqueio de grupo"
    const val FORM_EDIT_TITLE = "Alterar bloqueio de grupo"
    const val FORM_EDIT_HINT = "Só as noites a partir da data operacional podem ser alteradas."
    const val BLOCK_NAME = "Nome do grupo"
    const val HOLDER = "Titular"
    const val HOLDER_PICK_GUEST = "Titular hóspede"
    const val HOLDER_PICK_COMPANY = "Titular empresa"
    const val HOLDER_CLEAR = "Trocar titular"
    const val RATE_PLAN = "Plano tarifário"
    const val CUTOFF = "Data de corte (dd/mm/aaaa)"
    const val UNITS = "Unidades"
    const val ADD_LINE = "Adicionar linha"
    const val REMOVE_LINE = "Remover linha"
    const val QUANTITY = "Quantidade por noite (1 a 50)"
    const val RATE = "Tarifa do grupo por UH e noite"
    const val SAVE = "Salvar"
    const val CANCEL = "Cancelar"
    const val NAME_INVALID = "Informe o nome do grupo (até 200 caracteres)."
    const val HOLDER_REQUIRED = "Escolha o titular: um hóspede ou uma empresa."
    const val PLAN_REQUIRED = "Escolha o plano tarifário."
    const val LINES_REQUIRED = "Informe ao menos uma linha de unidades."
    const val QUANTITY_INVALID = "A quantidade deve ser um número inteiro de 1 a 50."
    const val RATE_INVALID = "Tarifa inválida. Use o formato 1.234,56."
    const val UNCONFIRMED =
        "Não foi possível confirmar o resultado. Salve de novo sem mudar nada; o servidor não duplica o bloqueio."
    const val UNCONFIRMED_STORED =
        "O servidor não confirmou o resultado. Confira a lista de bloqueios antes de tentar de novo."
    const val STALE = "O cadastro mudou; relido. Confira e salve de novo."

    const val PICK_UP = "Converter"
    const val ROOMING_LIST = "Rooming list"
    const val PICK_UP_TITLE = "Converter unidade do bloqueio em reserva"
    const val ROOMING_TITLE = "Rooming list do bloqueio"
    const val ORIGIN = "Origem"
    const val PICK_UP_HOLDER = "Titular da reserva agrupadora"
    const val PICK_UP_HOLDER_HINT = "Sem escolher, vale o hóspede titular do bloqueio."
    const val PICK_UP_CHOOSE_HOLDER = "Escolher titular"
    const val RESERVATION = "Reserva"
    const val ARRIVAL = "Chegada (dd/mm/aaaa)"
    const val DEPARTURE = "Saída (dd/mm/aaaa)"
    const val ADULTS = "Adultos"
    const val CHILD_AGES = "Idades das crianças (separadas por vírgula)"
    const val SPECIAL_REQUESTS = "Pedidos especiais"
    const val STAY_GUEST = "Hóspede da reserva (opcional)"
    const val STAY_GUEST_CHOOSE = "Escolher hóspede"
    const val STAY_GUEST_CLEAR = "Tirar hóspede"
    const val ADD_ROW = "Adicionar reserva"
    const val REMOVE_ROW = "Remover reserva"
    const val CONVERT = "Converter"
    const val CREATE_LIST = "Criar reservas"
    const val CLOSE = "Fechar"
    const val DEPARTURE_AFTER_ARRIVAL = "A saída deve ser depois da chegada (não há day use)."
    const val DATES_OUTSIDE_BLOCK = "As noites da reserva devem estar nas noites do bloqueio para este tipo de UH."
    const val ADULTS_INVALID = "Informe de 1 a 99 adultos."
    const val CHILD_AGES_INVALID = "Use idades de 0 a 17 anos, separadas por vírgula."
    const val SPECIAL_REQUESTS_TOO_LONG = "Os pedidos especiais têm no máximo 1000 caracteres."
    const val HOLDER_REQUIRED_FOR_COMPANY = "Num bloqueio de empresa, escolha o hóspede titular da reserva."
    const val ROWS_MAX = "A rooming list tem no máximo 30 reservas."
    const val PICK_UP_UNCONFIRMED =
        "Não foi possível confirmar o resultado. Converta de novo sem mudar nada; o servidor não duplica a reserva."
    const val ROOMING_UNCONFIRMED =
        "Não foi possível confirmar o resultado. Crie de novo sem mudar nada; o servidor não duplica as reservas."
    const val PICK_UP_UNCONFIRMED_STORED =
        "O servidor não confirmou o resultado. Confira o detalhe do bloqueio antes de tentar de novo."

    /** O resultado do pick-up e da rooming list: o código da reserva agrupadora. */
    fun bookingCreated(code: String): String = "Reserva criada: $code."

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
