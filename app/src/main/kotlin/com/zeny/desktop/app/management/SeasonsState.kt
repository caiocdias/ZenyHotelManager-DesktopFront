package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.SeasonInput
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.input.DateInput
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.SeasonResponse
import kotlinx.coroutines.CoroutineScope
import java.time.temporal.ChronoUnit

private const val SEASON_NAME = "name"
private const val SEASON_STARTS_ON = "startsOn"
private const val SEASON_ENDS_ON = "endsOn"
private const val SEASON_MAX_DAYS = 366L

/**
 * A aba "Temporadas" da seção "Tarifas": nome, início e fim (`dd/mm/aaaa`, enviados em ISO). O período vai de 1 a 366
 * dias contando o início e o fim (fim igual ao início é um dia); fim antes do início ou período maior é recusado
 * antes da rede, com o fim marcado, como o servidor faz (`SEASON_INVALID`). O nome é único
 * (`409 SEASON_NAME_ALREADY_IN_USE` marca `name`). Escreve com `rates.prices.manage`.
 */
class SeasonsState(
    private val source: RateRegistrySource,
    scope: CoroutineScope,
    permissions: Set<String>,
) : RegistryListState<SeasonResponse, SeasonInput>(
        scope,
        permissions,
        RATES_PRICES_MANAGE,
        setOf(SEASON_NAME, SEASON_STARTS_ON, SEASON_ENDS_ON),
        mapOf("SEASON_NAME_ALREADY_IN_USE" to SEASON_NAME),
    ) {
    var name by mutableStateOf("")
    var startsOn by mutableStateOf("")
    var endsOn by mutableStateOf("")

    override val createdText = RateRegistryText.SEASON_CREATED
    override val savedText = RateRegistryText.SEASON_SAVED
    override val deactivatedText = RateRegistryText.SEASON_DEACTIVATED
    override val reactivatedText = RateRegistryText.SEASON_REACTIVATED

    init {
        reload()
    }

    override suspend fun fetchAll(): List<SeasonResponse> = source.seasons()

    override suspend fun fetchOne(id: String): RegistryVersion<SeasonResponse> = source.season(id)

    override suspend fun create(input: SeasonInput): RegistryVersion<SeasonResponse> = source.createSeason(input)

    override suspend fun update(
        id: String,
        input: SeasonInput,
        etag: String,
    ): RegistryVersion<SeasonResponse> = source.updateSeason(id, etag, input)

    override suspend fun setActive(
        item: SeasonResponse,
        active: Boolean,
    ): SeasonResponse =
        if (active) source.reactivateSeason(item.id.toString()) else source.deactivateSeason(item.id.toString())

    override fun idOf(item: SeasonResponse): String = item.id.toString()

    override fun isActive(item: SeasonResponse): Boolean = item.active

    override fun nameOf(item: SeasonResponse): String = item.name

    override fun fill(item: SeasonResponse?) {
        name = item?.name.orEmpty()
        startsOn = item?.let { displayDate(it.startsOn) }.orEmpty()
        endsOn = item?.let { displayDate(it.endsOn) }.orEmpty()
    }

    override fun checked(errors: MutableMap<String, String>): SeasonInput? {
        val typedName = name.trim()
        if (typedName.isEmpty()) {
            errors[SEASON_NAME] = RoomRegistryText.REQUIRED
        } else if (typedName.length > REGISTRY_NAME_MAX) {
            errors[SEASON_NAME] = RoomRegistryText.NAME_TOO_LONG
        }
        val start = dateOf(startsOn, SEASON_STARTS_ON, errors)
        val end = dateOf(endsOn, SEASON_ENDS_ON, errors)
        if (start != null && end != null) {
            val days = ChronoUnit.DAYS.between(start.value, end.value) + 1
            if (days < 1) {
                errors[SEASON_ENDS_ON] = RateRegistryText.SEASON_ENDS_BEFORE_START
            } else if (days > SEASON_MAX_DAYS) {
                errors[SEASON_ENDS_ON] = RateRegistryText.SEASON_TOO_LONG
            }
        }
        if (errors.isNotEmpty() || start == null || end == null) return null
        return SeasonInput(typedName, start.value, end.value)
    }

    private fun dateOf(
        text: String,
        field: String,
        errors: MutableMap<String, String>,
    ): BusinessDate? =
        when (val parsed = DateInput.parse(text)) {
            is InputResult.Valid -> {
                parsed.value
            }

            else -> {
                errors[field] = RateRegistryText.INVALID_DATE
                null
            }
        }
}

/** A data ISO do contrato como `dd/mm/aaaa`; o que não é data fica como veio. */
internal fun displayDate(iso: String): String =
    runCatching { DateInput.format(BusinessDate.parse(iso)) }.getOrDefault(iso)
