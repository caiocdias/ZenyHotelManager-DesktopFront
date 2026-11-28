package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.PriceValuesInput
import com.zeny.desktop.core.facade.RateSelectionInput
import com.zeny.desktop.core.facade.RestrictionChangeInput
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import com.zeny.desktop.sdk.model.RatePricesResponse
import com.zeny.desktop.sdk.model.RestrictionChangeResponse
import com.zeny.desktop.sdk.model.RestrictionsResponse
import java.time.LocalDate

/** Uma faixa de idade de criança do hotel (de [minAge] a [maxAge], inclusive), com o rótulo que a tela mostra. */
data class ChildAgeBand(
    val minAge: Int,
    val maxAge: Int,
    val label: String,
)

/** O rótulo da faixa de idade ("0 a 5 anos"). */
internal fun childBandLabel(
    minAge: Int,
    maxAge: Int,
): String = "$minAge a $maxAge anos"

/** O resumo em pt-BR do que a gravação ou a retirada em massa fez. */
internal fun bulkResultText(
    created: Int,
    changed: Int,
    removed: Int,
    derivedPlans: Int,
): String {
    val base = "Preços: $created criados, $changed alterados, $removed retirados."
    return if (derivedPlans > 0) "$base $derivedPlans planos derivados mudaram junto." else base
}

/**
 * As faixas de criança atuais do hotel, como a gravação de preços as pede: as do hotel (rótulo do servidor) ou, se ele
 * não diferencia, a faixa única de 0 à idade limite.
 */
internal fun childBandsOf(policies: PolicySettingsDto): List<ChildAgeBand> =
    policies.childAgeBands.map { ChildAgeBand(it.minAge, it.maxAge, it.label) }.ifEmpty {
        listOf(ChildAgeBand(0, policies.childMaxAge, childBandLabel(0, policies.childMaxAge)))
    }

/**
 * O que a aba "Preços" da seção "Tarifas" usa do servidor: a leitura dos preços de um mês de um tipo de UH, a
 * gravação e a retirada em massa (que podem pedir aprovação: a repetição leva o mesmo corpo) e as faixas de criança
 * atuais do hotel; e, para a aba "Restrições", a leitura de um mês de um tipo de UH e a gravação em massa (sem
 * aprovação). Os erros vêm como `ApiError`.
 */
interface RatePricingSource {
    suspend fun prices(
        ratePlanId: String,
        from: LocalDate,
        to: LocalDate,
        roomTypeId: String,
    ): RatePricesResponse

    fun updatePrices(
        ratePlanId: String,
        selection: RateSelectionInput,
        values: PriceValuesInput,
    ): ApprovableAction<RatePriceChangeResponse>

    fun removePrices(
        ratePlanId: String,
        selection: RateSelectionInput,
    ): ApprovableAction<RatePriceChangeResponse>

    /** As faixas atuais (de `hotel.settings.read`); lança `ApiError` se não conseguir lê-las. */
    suspend fun childAgeBands(): List<ChildAgeBand>

    suspend fun restrictions(
        ratePlanId: String,
        from: LocalDate,
        to: LocalDate,
        roomTypeId: String,
    ): RestrictionsResponse

    suspend fun updateRestrictions(
        ratePlanId: String,
        selection: RateSelectionInput,
        change: RestrictionChangeInput,
    ): RestrictionChangeResponse
}
