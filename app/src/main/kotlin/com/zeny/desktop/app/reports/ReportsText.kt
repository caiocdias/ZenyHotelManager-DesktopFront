package com.zeny.desktop.app.reports

import com.zeny.desktop.app.folio.FolioText
import com.zeny.desktop.core.facade.DayPanelDay
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.HotelClock
import com.zeny.desktop.design.input.DateInput
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val INSTANT_FORMAT = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm")

/** Os textos de pessoa da área "Relatórios". */
object ReportsText {
    const val AREA = "Relatórios"
    const val UNAVAILABLE = "Relatórios indisponíveis nesta conexão."
    const val SECTION_DAY_PANEL = "Painel do dia"
    const val SECTION_ARCHIVE = "Arquivo do fechamento"
    const val DAYS = "Dias"
    const val ROOMS_TODAY = "UHs de hoje"
    const val BY_DAY = "Por dia"
    const val REFRESH = "Atualizar"
    const val RETRY = "Tentar de novo"
    const val SAVE_CSV = "Salvar CSV"
    const val SAVE_XLSX = "Salvar XLSX"
    const val DAY_PANEL_FILE_NAME = "painel-do-dia"
    const val ARCHIVE_DATE = "Data do fechamento"
    const val SEARCH = "Buscar"
    const val OPEN = "Abrir"
    const val NO_ARCHIVE = "Nenhum documento arquivado nesta data."
    const val INVALID_DATE = "Data inválida. Use dd/mm/aaaa."
    const val OTHER_DOCUMENT = "Outro documento"
    const val ARCHIVE_FILE_PREFIX = "relatorio-do-dia"
    const val SECTION_HOUSEKEEPING = "Governança"
    const val SECTION_MAINTENANCE = "Manutenção"
    const val FROM = "De"
    const val TO = "Até"
    const val APPLY = "Aplicar"
    const val NO_DATA = "Nenhum dado no período."
    const val NOT_IDENTIFIED = "Não identificado"
    const val HOUSEKEEPING_FILE_NAME = "governanca"
    const val MAINTENANCE_FILE_NAME = "manutencao"
    const val BY_ATTENDANT = "Por camareira"
    const val BY_CLEANING_TYPE = "Por tipo de limpeza e tipo de UH"
    const val BY_STATUS = "Por status"
    const val BY_CATEGORY = "Por categoria"
    const val COMPLETED_COSTS = "Concluídas e custos"
    private const val NO_VALUE = "—"

    private val statuses =
        mapOf(
            "OPEN" to "Aberta",
            "IN_PROGRESS" to "Em andamento",
            "ON_HOLD" to "Em espera",
            "DONE" to "Concluída",
            "CANCELLED" to "Cancelada",
        )
    private val categories =
        mapOf(
            "ELECTRICAL" to "Elétrica",
            "PLUMBING" to "Hidráulica",
            "AIR_CONDITIONING" to "Ar-condicionado",
            "FURNITURE" to "Mobiliário",
            "OTHER" to "Outros",
        )

    private val kinds = mapOf("DAY_REPORT" to "Relatório do dia")

    /** O aviso depois de salvar na [folder] escolhida: o arquivo sai do controle do app. */
    fun saved(folder: String): String =
        "Arquivo salvo em $folder. Ele fica fora do controle do app: guarde-o em local seguro."

    /** Percentual em pontos como veio (`12.5` vira `12,5%`); sem valor, "—". */
    fun percent(value: BigDecimal?): String = value?.let { it.toPlainString().replace('.', ',') + "%" } ?: NO_VALUE

    fun date(date: BusinessDate): String = DateInput.format(date)

    /** O tipo do documento arquivado; o desconhecido vira "Outro documento", nunca o código. */
    fun archiveKind(kind: String): String = kinds[kind] ?: OTHER_DOCUMENT

    /** O instante na hora local do hotel (`dd/MM/aaaa HH:mm`). */
    fun instant(
        at: Instant,
        zone: ZoneId,
    ): String = HotelClock(zone).local(at).format(INSTANT_FORMAT)

    /** Uma linha do painel: chegadas, saídas, hospedados e ocupação. */
    fun dayLine(day: DayPanelDay): String =
        "${date(day.date)} · Chegadas: ${day.arrivals} · Saídas: ${day.departures} · " +
            "Hospedados: ${day.hosted} · Ocupação: ${percent(day.occupancyPercent)}"

    /** O status da ordem de serviço; o desconhecido vira "Outro status", nunca o código. */
    fun maintenanceStatus(status: String): String = statuses[status] ?: "Outro status"

    /** A categoria da ordem de serviço; a desconhecida vira "Outra categoria", nunca o código. */
    fun maintenanceCategory(category: String): String = categories[category] ?: "Outra categoria"

    /** Uma média com uma casa e a [unit] (`32,5 min`); sem valor, "—". */
    fun average(
        value: Double?,
        unit: String,
    ): String = value?.let { String.format(Locale.forLanguageTag("pt-BR"), "%.1f %s", it, unit) } ?: NO_VALUE

    /** O custo decimal em R$ (`R$ 1.234,56`). */
    fun cost(value: BigDecimal): String = FolioText.money(value.toPlainString())
}
