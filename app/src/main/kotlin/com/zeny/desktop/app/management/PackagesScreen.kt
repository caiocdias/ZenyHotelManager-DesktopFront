package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.facade.PackagePostingRhythm
import com.zeny.desktop.core.facade.PackagePricing
import com.zeny.desktop.design.input.MoneyField
import com.zeny.desktop.sdk.model.PackageResponse

private val PACKAGE_TEXTS = RegistryListTexts("packages", PackagesText.NEW, PackagesText.READ_ONLY)

/** A aba "Pacotes": a lista com a cobrança e o preço e o formulário do pacote. */
@Composable
fun PackagesScreen(state: PackagesState) {
    RegistryListScreen(
        state = state,
        texts = PACKAGE_TEXTS,
        rowText = { it.name },
        rowDetail = ::packageSummary,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = PACKAGE_TEXTS.tag
            val enabled = !state.opening && !state.saving
            val errors = state.fieldErrors
            RegistryField(tag, "code", PackagesText.CODE_FIELD, state.code, errors["code"], enabled) { state.code = it }
            RegistryField(tag, "name", RoomRegistryText.NAME, state.name, errors["name"], enabled) { state.name = it }
            MoneyField(
                value = state.price,
                onValueChange = { state.price = it },
                label = PackagesText.PRICE,
                error = errors["price"],
                modifier = Modifier.testTag("$tag-price"),
                enabled = enabled,
            )
            PackageChoices(state, enabled)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = state.includedInRate,
                    onCheckedChange = { state.includedInRate = it },
                    enabled = enabled,
                    modifier = Modifier.testTag("$tag-included"),
                )
                Text(PackagesText.INCLUDED_IN_RATE)
            }
            PackageCodes(state, enabled)
            RegistryFormActions(state, tag)
        }
    }
}

@Composable
private fun PackageChoices(
    state: PackagesState,
    enabled: Boolean,
) {
    val tag = PACKAGE_TEXTS.tag
    Text(PackagesText.PRICING, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PackagePricing.entries.forEach {
            FilterChip(
                selected = state.pricing == it,
                onClick = { state.choosePricing(it) },
                label = { Text(PackagesText.pricing(it.value)) },
                enabled = enabled && state.unknownPricingLabel == null,
                modifier = Modifier.testTag("$tag-pricing-${it.value}"),
            )
        }
    }
    state.unknownPricingLabel?.let { Text(it, modifier = Modifier.testTag("$tag-pricing-unknown")) }
    Text(PackagesText.POSTING_RHYTHM, style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PackagePostingRhythm.entries.forEach {
            FilterChip(
                selected = state.postingRhythm == it,
                onClick = { state.choosePostingRhythm(it) },
                label = { Text(PackagesText.postingRhythm(it.value)) },
                enabled = enabled && state.unknownRhythmLabel == null && state.canChooseRhythm(it),
                modifier = Modifier.testTag("$tag-rhythm-${it.value}"),
            )
        }
    }
    state.unknownRhythmLabel?.let { Text(it, modifier = Modifier.testTag("$tag-rhythm-unknown")) }
    state.fieldErrors["pricing"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    state.fieldErrors["postingRhythm"]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
private fun PackageCodes(
    state: PackagesState,
    enabled: Boolean,
) {
    val tag = PACKAGE_TEXTS.tag
    Text(PackagesText.TRANSACTION_CODE, style = MaterialTheme.typography.labelLarge)
    state.codesWarning?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-warning-codes"))
    }
    if (state.noChargeCodes) Text(PackagesText.NO_CHARGE_CODES, modifier = Modifier.testTag("$tag-no-codes"))
    if (state.keepsUnlistedCode) Text(PackagesText.CODE_KEPT, modifier = Modifier.testTag("$tag-code-kept"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        state.codeChoices.forEach { code ->
            val id = code.id.toString()
            FilterChip(
                selected = state.transactionCodeId == id,
                onClick = { state.chooseCode(id) },
                label = { Text("${code.code} · ${code.name}") },
                enabled = enabled,
                modifier = Modifier.testTag("$tag-code-$id"),
            )
        }
    }
    state.fieldErrors["transactionCodeId"]?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("$tag-error-transactionCodeId"))
    }
}

/** A cobrança, o ritmo e o preço do pacote em pt-BR ("Por diária · Todo dia · R$ 35,50 · adicional"). */
private fun packageSummary(item: PackageResponse): String =
    listOf(
        item.code,
        PackagesText.pricing(item.pricing.value),
        PackagesText.postingRhythm(item.postingRhythm.value),
        "R$ ${moneyText(item.price)}",
        if (item.includedInRate) PackagesText.INCLUDED_YES else PackagesText.INCLUDED_NO,
    ).joinToString(" · ")
