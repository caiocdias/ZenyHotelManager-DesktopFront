package com.zeny.desktop.app.maintenance

import com.zeny.desktop.core.types.ExtensibleEnumLabels

/** Os textos de pessoa da área "Manutenção". Enum que esta versão não conhece aparece como "Outro (VALOR)". */
object MaintenanceText {
    const val TITLE = "Manutenção"
    const val UNAVAILABLE = "Manutenção indisponível nesta conexão."
    const val NO_GUEST_DATA = "Não escreva dado de hóspede."
    const val NO_LABEL = "—"
    const val REFRESH = "Atualizar"
    const val RETRY = "Tentar de novo"
    const val CLOSE = "Fechar"
    const val CANCEL = "Cancelar"
    const val EMPTY = "Nenhuma ordem de serviço."
    const val LOAD_MORE = "Carregar mais"
    const val NEW_ORDER = "Nova OS"
    const val SUBMIT = "Abrir"
    const val ALL = "Todas"
    const val STATUS = "Situação"
    const val PRIORITY = "Prioridade"
    const val CATEGORY = "Categoria"
    const val ORIGIN = "Origem"
    const val ROOM = "UH"
    const val AREA = "Área"
    const val ASSIGNEE = "Responsável"
    const val NO_ASSIGNEE = "Sem responsável"
    const val DESCRIPTION = "Descrição"
    const val DUE = "Prazo"
    const val DUE_DATE = "Prazo (dd/mm/aaaa)"
    const val DUE_TIME = "Hora (hh:mm)"
    const val LOCATION = "Local"
    const val NO_LOCATION_OPTIONS = "Sem acesso à lista de UHs e áreas; não é possível escolher o local."
    const val HOLD_REASON = "Motivo da pausa"
    const val CANCEL_REASON = "Motivo do cancelamento"
    const val COMPLETION_NOTES = "Notas da conclusão"
    const val NOTES = "Observações"
    const val NOTE = "Observação"
    const val ADD_NOTE = "Registrar observação"
    const val LABOR_COST = "Custo de mão de obra"
    const val PARTS_COST = "Custo de peças"
    const val THIRD_PARTY_COST = "Custo do terceiro"
    const val CONFIRM = "Confirmar"
    const val STALE = "A ordem de serviço mudou; confira e tente de novo."
    const val UNKNOWN_OUTCOME =
        "Não foi possível confirmar a operação. Confira a ordem de serviço antes de tentar de novo."
    const val INVALID = "Confira os campos da ordem de serviço."
    const val REASON_REQUIRED = "Informe o motivo."
    const val REASON_TOO_LONG = "O motivo pode ter no máximo 500 caracteres."
    const val DESCRIPTION_REQUIRED = "Informe a descrição."
    const val DESCRIPTION_TOO_LONG = "A descrição pode ter no máximo 2000 caracteres."
    const val NOTES_TOO_LONG = "As notas podem ter no máximo 2000 caracteres."
    const val NOTE_REQUIRED = "Informe a observação."
    const val NOTE_TOO_LONG = "A observação pode ter no máximo 1000 caracteres."
    const val COST_REQUIRED = "Informe o valor (0,00 se não houve custo)."
    const val COST_RANGE = "O custo vai de 0,00 a 99.999,99."
    const val INVALID_TIME = "Hora inválida. Use hh:mm."
    const val DUE_INCOMPLETE = "Informe a data e a hora do prazo."
    const val NO_ZONE = "Não foi possível ler o fuso do hotel para o prazo."
    const val START = "Iniciar"
    const val HOLD = "Pausar"
    const val RESUME = "Retomar"
    const val COMPLETE = "Concluir"
    const val CANCEL_ORDER = "Cancelar OS"

    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                "OPEN" to "Aberta",
                "IN_PROGRESS" to "Em andamento",
                "ON_HOLD" to "Em espera",
                "DONE" to "Concluída",
                "CANCELLED" to "Cancelada",
            ),
        )

    private val categories =
        ExtensibleEnumLabels(
            mapOf(
                "ELECTRICAL" to "Elétrica",
                "PLUMBING" to "Hidráulica",
                "AIR_CONDITIONING" to "Ar-condicionado",
                "FURNITURE" to "Mobiliário",
                "OTHER" to "Outra",
            ),
        )

    private val priorities =
        ExtensibleEnumLabels(
            mapOf("LOW" to "Baixa", "NORMAL" to "Normal", "HIGH" to "Alta", "URGENT" to "Urgente"),
        )

    private val origins =
        ExtensibleEnumLabels(
            mapOf(
                "RECEPTION" to "Recepção",
                "HOUSEKEEPING" to "Governança",
                "MAINTENANCE" to "Manutenção",
                "CHECKLIST" to "Checklist",
            ),
        )

    fun status(value: String): String = statuses.label(value)

    fun category(value: String): String = categories.label(value)

    fun priority(value: String): String = priorities.label(value)

    fun origin(value: String): String = origins.label(value)
}
