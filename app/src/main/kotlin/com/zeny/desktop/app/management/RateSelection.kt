package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RatePeriod
import com.zeny.desktop.core.facade.RateSelectionInput
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.SeasonResponse
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Os nomes dos campos da seleção, como o contrato (as recusas locais e as do servidor usam os mesmos). */
internal const val SELECTION_ROOM_TYPES = "roomTypeIds"
internal const val SELECTION_FROM = "from"
internal const val SELECTION_TO = "to"
internal const val SELECTION_SEASON = "seasonId"
internal const val SELECTION_WEEKDAYS = "weekdays"
private const val MAX_PERIOD_DAYS = 366L

/** Como o período da seleção é dado: datas ou uma temporada. */
enum class PeriodMode { DATES, SEASON }

/** O rótulo em português do dia da semana. */
internal fun weekdayLabel(day: DayOfWeek): String =
    when (day) {
        DayOfWeek.MONDAY -> "Segunda"
        DayOfWeek.TUESDAY -> "Terça"
        DayOfWeek.WEDNESDAY -> "Quarta"
        DayOfWeek.THURSDAY -> "Quinta"
        DayOfWeek.FRIDAY -> "Sexta"
        DayOfWeek.SATURDAY -> "Sábado"
        DayOfWeek.SUNDAY -> "Domingo"
    }

/**
 * A seleção em massa por tipos de UH do plano × período (datas ou temporada) × dias da semana. Não conhece preços: quem
 * a usa (gravação e retirada de preços, restrições) pede [checked] e recebe a seleção do `core` ou `null`, com as
 * recusas por campo. "Todos os dias" é uma escolha explícita (lista vazia no pedido); nenhum dia marcado sem ela é
 * recusado, e nenhum tipo marcado também. Nas restrições, "Geral do plano" ([general]) é a escolha explícita que manda
 * a lista de tipos vazia; nenhum tipo marcado sem ela também é recusado.
 */
class RateSelectionState(
    val roomTypes: List<RoomTypeResponse>,
    seasons: List<SeasonResponse>,
) {
    /** Só as temporadas ativas se oferecem. */
    val seasons: List<SeasonResponse> = seasons.filter { it.active }

    var selectedRoomTypes by mutableStateOf<Set<String>>(emptySet())
        private set
    var mode by mutableStateOf(PeriodMode.DATES)
    var fromText by mutableStateOf("")
    var toText by mutableStateOf("")
    var seasonId by mutableStateOf("")

    /** "Todos os dias": o pedido leva a lista vazia. */
    var allDays by mutableStateOf(true)
        private set
    var days by mutableStateOf<Set<DayOfWeek>>(emptySet())
        private set

    /** "Geral do plano" (só as restrições): o pedido leva a lista de tipos vazia. */
    var general by mutableStateOf(false)
        private set

    fun toggleRoomType(id: String) {
        general = false
        selectedRoomTypes = if (id in selectedRoomTypes) selectedRoomTypes - id else selectedRoomTypes + id
    }

    /** Escolhe "Geral do plano": desmarca os tipos. */
    fun chooseGeneral() {
        general = true
        selectedRoomTypes = emptySet()
    }

    fun chooseAllDays() {
        allDays = true
        days = emptySet()
    }

    /** Marcar ou desmarcar um dia tira o "Todos os dias". */
    fun toggleDay(day: DayOfWeek) {
        allDays = false
        days = if (day in days) days - day else days + day
    }

    /**
     * A seleção do `core`, ou `null` com a recusa de cada campo em [errors]. Com [allowGeneral], "Geral do plano"
     * vale no lugar dos tipos; sem ele (os preços), tipo vazio é recusado.
     */
    fun checked(
        errors: MutableMap<String, String>,
        allowGeneral: Boolean = false,
    ): RateSelectionInput? {
        val types = roomTypes.map { it.id.toString() }.filter { it in selectedRoomTypes }
        if (types.isEmpty() &&
            !(allowGeneral && general)
        ) {
            errors[SELECTION_ROOM_TYPES] = RateRegistryText.BULK_ROOM_TYPES_REQUIRED
        }
        if (!allDays && days.isEmpty()) errors[SELECTION_WEEKDAYS] = RateRegistryText.BULK_WEEKDAYS_REQUIRED
        val period = checkedPeriod(errors)
        if (errors.isNotEmpty() || period == null) return null
        return RateSelectionInput(types, period, if (allDays) emptyList() else DayOfWeek.entries.filter { it in days })
    }

    private fun checkedPeriod(errors: MutableMap<String, String>): RatePeriod? =
        when (mode) {
            PeriodMode.SEASON -> {
                if (seasons.none { it.id.toString() == seasonId }) {
                    errors[SELECTION_SEASON] = RateRegistryText.BULK_SEASON_REQUIRED
                    null
                } else {
                    RatePeriod.Season(seasonId)
                }
            }

            PeriodMode.DATES -> {
                checkedDates(errors)
            }
        }

    private fun checkedDates(errors: MutableMap<String, String>): RatePeriod? {
        val from = dateOf(fromText, SELECTION_FROM, errors)
        val to = dateOf(toText, SELECTION_TO, errors)
        if (from == null || to == null) return null
        return when {
            to.isBefore(from) -> {
                errors[SELECTION_TO] = RateRegistryText.BULK_PERIOD_ORDER
                null
            }

            ChronoUnit.DAYS.between(from, to) + 1 > MAX_PERIOD_DAYS -> {
                errors[SELECTION_TO] = RateRegistryText.BULK_PERIOD_TOO_LONG
                null
            }

            else -> {
                RatePeriod.Dates(from, to)
            }
        }
    }

    private fun dateOf(
        text: String,
        field: String,
        errors: MutableMap<String, String>,
    ): LocalDate? =
        when (val parsed = DateInput.parse(text)) {
            is InputResult.Valid -> {
                parsed.value.value
            }

            else -> {
                errors[field] = RateRegistryText.INVALID_DATE
                null
            }
        }
}
