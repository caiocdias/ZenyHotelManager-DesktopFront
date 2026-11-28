package com.zeny.desktop.seed.load

import java.math.BigDecimal

// Leituras dos valores de um [Fields]. As obrigatórias devolvem o valor neutro quando o campo falta ou tem erro (o erro
// já está registrado); as opcionais devolvem `null` quando o campo falta (ou tem erro).

internal fun Fields.text(
    key: String,
    max: Int,
    blankOk: Boolean = false,
): String = primitive(key, required = true)?.let { JsonValues.text(it, at(key), max, blankOk, errors) }.orEmpty()

internal fun Fields.optionalText(
    key: String,
    max: Int,
): String? =
    primitive(key, required = false)?.let {
        JsonValues.text(it, at(key), max, blankOk = false, errors = errors)
    }

internal fun Fields.integer(
    key: String,
    range: IntRange,
): Int = primitive(key, required = true)?.let { JsonValues.integer(it, at(key), range, errors) } ?: 0

internal fun Fields.optionalInteger(
    key: String,
    range: IntRange,
): Int? = primitive(key, required = false)?.let { JsonValues.integer(it, at(key), range, errors) }

internal fun Fields.flag(key: String): Boolean =
    primitive(key, required = true)?.let { JsonValues.flag(it, at(key), errors) } ?: false

internal fun Fields.optionalFlag(key: String): Boolean? =
    primitive(key, required = false)?.let { JsonValues.flag(it, at(key), errors) }

/** Decimal opcional, conferido por [pattern] sobre o texto do valor; [rule] diz a regra ao operador. */
internal fun Fields.decimal(
    key: String,
    pattern: Regex,
    rule: String,
): BigDecimal? = primitive(key, required = false)?.let { JsonValues.decimal(it, at(key), pattern, rule, errors) }

/** Texto obrigatório que tem de ser um de [allowed]. */
internal fun Fields.choice(
    key: String,
    allowed: List<String>,
): String {
    val value = primitive(key, required = true)?.let { JsonValues.text(it, at(key), Int.MAX_VALUE, true, errors) }
    if (value == null || value in allowed) return value.orEmpty()
    errors.add(at(key), "Use um de: ${allowed.joinToString()}.")
    return ""
}

/** Texto obrigatório que tem de casar com [pattern]; [rule] diz a regra ao operador, sem ecoar o valor. */
internal fun Fields.matching(
    key: String,
    pattern: Regex,
    rule: String,
): String = primitive(key, required = true)?.let { JsonValues.matching(it, at(key), pattern, rule, errors) }.orEmpty()

internal fun Fields.optionalMatching(
    key: String,
    pattern: Regex,
    rule: String,
): String? = primitive(key, required = false)?.let { JsonValues.matching(it, at(key), pattern, rule, errors) }
