package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.core.types.HotelClock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val INSTANT_FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")
private val DAY_MONTH = DateTimeFormatter.ofPattern("dd/MM")

/** Os textos de pessoa das tarefas da Governança. */
object HousekeepingText {
    const val TAB_TASKS = "Tarefas"
    const val UNAVAILABLE = "Tarefas indisponíveis nesta conexão."
    const val REFRESH = "Atualizar"
    const val RETRY = "Tentar de novo"
    const val EMPTY = "Nenhuma tarefa nesta data."
    const val LOAD_MORE = "Carregar mais"
    const val CLOSE = "Fechar"
    const val PREVIOUS = "Dia anterior"
    const val NEXT = "Próximo dia"
    const val TODAY = "Hoje"
    const val DATE = "Data"
    const val NEEDS_DATE = "Informe a data."
    const val NOTES = "Observações"
    const val ROOM = "UH"
    const val AREA = "Área"
    const val CLEANING_TYPE = "Tipo de limpeza"
    const val HOUSEKEEPER = "Camareira"
    const val NO_HOUSEKEEPER = "Sem camareira"
    const val ARRIVAL = "Chegada prevista"
    const val NEW_REQUEST = "Nova tarefa avulsa"
    const val REQUEST_NEEDS_TYPES = "Para pedir uma tarefa avulsa, o seu perfil precisa ler os tipos de limpeza."
    const val NOTES_WARNING = "Não escreva dado do hóspede (nome, documento, contato)."
    const val NOTES_TOO_LONG = "As observações passam de 500 caracteres."
    const val REQUEST_INVALID = "Confira o tipo de limpeza, o local e as observações."
    const val REQUEST_DATE_FAILED = "Não foi possível ler a data operacional para a tarefa avulsa."
    const val UNKNOWN_OUTCOME = "Não foi possível confirmar o pedido. Atualize a lista antes de pedir de novo."
    const val CANCEL = "Cancelar"
    const val SUBMIT = "Pedir"
    const val TAB_PLAN = "Plano do dia"
    const val NO_PLAN = "Sem plano para esta data."
    const val SUGGEST = "Sugerir"
    const val PUBLISH = "Publicar"
    const val OUTSIDE = "Fora do plano"
    const val INCLUDE = "Incluir"
    const val MOVE = "Mover"
    const val MOVE_TO = "Mover para"
    const val REMOVE = "Retirar"
    const val TASK_UNAVAILABLE = "Tarefa indisponível"
    const val STALE_PLAN = "O plano mudou desde a última leitura. Confira e tente de novo."
    const val NO_SCHEDULE = "Sem acesso à escala da data."
    const val START = "Iniciar"
    const val PAUSE = "Pausar"
    const val RESUME = "Retomar"
    const val REFUSE = "Recusar"
    const val RETRY_TASK = "Tentar de novo"
    const val COMPLETE = "Concluir"
    const val START_INSPECTION = "Iniciar inspeção"
    const val APPROVE = "Aprovar"
    const val REJECT = "Reprovar"
    const val CONFIRM_REJECT = "Confirmar reprovação"
    const val REJECTED_ITEMS = "Itens reprovados"
    const val INSPECT_ROOM = "Inspecionar UH"
    const val OCCUPANCY = "Ocupação encontrada"
    const val NOT_INFORMED = "Não informar"
    const val VACANT = "Vaga"
    const val OCCUPIED = "Ocupada"
    const val GUESTS_FOUND = "Pessoas encontradas"
    const val GUESTS_RANGE = "Informe de 1 a 40 pessoas."
    const val STALE_TASK = "A tarefa mudou desde a última leitura. Confira e tente de novo."
    const val ACTION_UNCONFIRMED = "Não foi possível confirmar a ação. Confira a tarefa antes de tentar de novo."
    const val COMPLETE_NEEDS_CHECKLIST = "Para concluir esta tarefa, o seu perfil precisa ler os checklists."
    const val INSPECT_NEEDS_CHECKLIST = "Para inspecionar esta tarefa, o seu perfil precisa ler os checklists."
    const val INSPECTION_ELSEWHERE =
        "A inspeção desta tarefa já está aberta e não pode ser concluída por aqui. Conclua-a na sessão que a abriu."
    const val REJECT_NEEDS_ITEMS = "Marque pelo menos um item reprovado."
    const val CHECKLIST_UNREADABLE = "Não foi possível ler o checklist desta tarefa."
    const val TASK_READ_FAILED = "Não foi possível ler a tarefa."
    const val INSPECTION = "Inspeção"
    private const val NO_TIME = "—"

    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                "PENDING" to "Pendente",
                "ASSIGNED" to "Atribuída",
                "IN_PROGRESS" to "Em andamento",
                "PAUSED" to "Pausada",
                "AWAITING_INSPECTION" to "Aguardando inspeção",
                "REJECTED" to "Reprovada",
                "DONE" to "Concluída",
                "REFUSED" to "Recusada",
                "CANCELLED" to "Cancelada",
            ),
        )

    private val sources =
        ExtensibleEnumLabels(
            mapOf(
                "CHECKOUT" to "Saída",
                "ROOM_MOVE" to "Troca de UH",
                "STAYOVER" to "Permanência",
                "PRE_ARRIVAL" to "Pré-chegada",
                "SCHEDULED" to "Faxina programada",
                "AD_HOC" to "Avulsa",
            ),
        )

    private val refusals =
        ExtensibleEnumLabels(mapOf("DO_NOT_DISTURB" to "Não perturbe", "GUEST_REFUSED" to "Recusada pelo hóspede"))

    private val planStatuses = ExtensibleEnumLabels(mapOf("DRAFT" to "Rascunho", "PUBLISHED" to "Publicado"))

    private val notNotifiedReasons =
        ExtensibleEnumLabels(mapOf("NO_USER" to "Sem usuário no sistema", "NOT_DELIVERED" to "Aviso não entregue"))

    fun status(value: String): String = statuses.label(value)

    fun planStatus(value: String): String = planStatuses.label(value)

    fun notNotifiedReason(value: String): String = notNotifiedReasons.label(value)

    /** "1 camareira avisada" ou "N camareiras avisadas". */
    fun notified(count: Int): String = if (count == 1) "1 camareira avisada" else "$count camareiras avisadas"

    /** A tarefa de outra data no plano: "De dd/MM". */
    fun from(date: BusinessDate): String = "De ${date.value.format(DAY_MONTH)}"

    fun source(value: String): String = sources.label(value)

    fun refusal(value: String): String = refusals.label(value)

    fun priority(value: Int): String = "Prioridade $value"

    /** "1 crédito" ou "N créditos". */
    fun credits(value: Int): String = if (value == 1) "1 crédito" else "$value créditos"

    /** "UH <número>"; sem o número, "UH". */
    fun room(number: String?): String = number?.let { "$ROOM $it" } ?: ROOM

    /** O instante no fuso do hotel (dd/MM/aaaa HH:mm); sem o fuso, "—". */
    fun instant(
        at: Instant,
        zone: ZoneId?,
    ): String = zone?.let { HotelClock(it).local(at).format(INSTANT_FORMAT) } ?: NO_TIME
}
