package com.zeny.desktop.app.management

import com.zeny.desktop.app.folio.moneyOrNull

private val HOUR_MINUTE = Regex("""^([01]\d|2[0-3]):[0-5]\d$""")
private val WITH_SECONDS = Regex("""^(\d{2}:\d{2}):00$""")
private val WHOLE_NUMBER = Regex("""^\d{1,9}$""")

/** O horário do contrato sem os segundos (`03:00:00` → `03:00`); fora desse formato, o texto como veio. */
internal fun hourMinute(time: String): String = WITH_SECONDS.matchEntire(time)?.groupValues?.get(1) ?: time

/** O horário digitado em `HH:mm`, ou `null` com o erro em [field]. */
internal fun typedTime(
    field: String,
    text: String,
    errors: MutableMap<String, String>,
): String? {
    val typed = text.trim()
    if (HOUR_MINUTE.matches(typed)) return typed
    errors[field] = HotelSettingsText.INVALID_TIME
    return null
}

/** O inteiro sem sinal digitado, ou `null` com o erro em [field]. */
internal fun typedWhole(
    field: String,
    text: String,
    errors: MutableMap<String, String>,
): Int? {
    val typed = wholeOrNull(text)
    if (typed == null) errors[field] = HotelSettingsText.INVALID_NUMBER
    return typed
}

/** O inteiro sem sinal digitado, ou `null` se o texto não for um. */
internal fun wholeOrNull(text: String): Int? = text.trim().takeIf { WHOLE_NUMBER.matches(it) }?.toInt()

/** O valor em reais do contrato como a tela mostra (vírgula); fora do formato, o texto como veio. */
internal fun moneyText(amount: String): String =
    moneyOrNull(amount.trim())?.amount?.toPlainString()?.replace('.', ',') ?: amount
