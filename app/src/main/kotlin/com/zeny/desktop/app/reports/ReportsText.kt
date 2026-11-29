package com.zeny.desktop.app.reports

import com.zeny.desktop.core.facade.DayPanelDay
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.HotelClock
import com.zeny.desktop.design.input.DateInput
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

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
    private const val NO_VALUE = "—"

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
}
