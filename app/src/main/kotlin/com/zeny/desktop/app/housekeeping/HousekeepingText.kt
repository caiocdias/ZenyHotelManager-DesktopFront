package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.core.types.HotelClock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val INSTANT_FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")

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

    fun status(value: String): String = statuses.label(value)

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
