package com.zeny.desktop.seed.load

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException
import java.util.Locale

/** Regras comuns às seções do arquivo. */
internal object LoadRules {
    /** Tamanho máximo de uma referência por chave natural (nome, número ou código de outro item). */
    const val REF_MAX = 120
    private val CODE = Regex("^[A-Z0-9_-]{1,20}$")
    private val DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
    private const val DATE_RULE = "Use a data AAAA-MM-DD, como 2026-11-30."

    /** Código obrigatório em maiúsculas: letras, dígitos, `_` e `-`, até 20. */
    fun code(
        f: Fields,
        key: String,
    ): String = f.matching(key, CODE, "Use maiúsculas, dígitos, _ e -, até 20.")

    /** Horário obrigatório `HH:mm`. */
    fun time(
        f: Fields,
        key: String,
    ): LocalTime =
        f
            .matching(key, TIME, "Use o horário HH:mm, como 07:00.")
            .takeIf { it.isNotEmpty() }
            ?.let(LocalTime::parse) ?: LocalTime.MIDNIGHT

    /** Data opcional `AAAA-MM-DD`, conferida no calendário (`2026-02-30` é erro). */
    fun date(
        f: Fields,
        key: String,
    ): LocalDate? =
        f.optionalMatching(key, DATE, DATE_RULE)?.let { raw ->
            try {
                LocalDate.parse(raw)
            } catch (
                @Suppress("SwallowedException") e: DateTimeParseException,
            ) {
                null.also { f.errors.add(f.at(key), DATE_RULE) }
            }
        }

    private const val PATH_KEY_MAX = 60
    private const val PATH_KEY_SHOWN = 40

    /** A chave como entra no caminho de um erro: a longa demais sai abreviada, para não ecoar o arquivo. */
    fun pathKey(key: String): String =
        if (key.length <= PATH_KEY_MAX) key else "${key.take(PATH_KEY_SHOWN)}… (${key.length} caracteres)"

    /** A chave natural comparada sem diferenciar maiúsculas. */
    fun normalized(key: String): String = key.lowercase(Locale.ROOT)
}

/**
 * Confere que cada chave natural aparece uma vez só; a repetição aponta o caminho da primeira, sem ecoar a chave. Uma
 * chave com parte vazia vem de um campo com erro (já registrado) e não é conferida.
 */
internal class UniqueKeys(
    private val errors: LoadErrors,
    private val what: String,
) {
    private val first = mutableMapOf<List<String>, String>()

    fun check(
        path: String,
        vararg parts: String,
    ) = check(path, parts.asList())

    fun check(
        path: String,
        parts: List<String>,
    ) {
        if (parts.any { it.isEmpty() }) return
        val previous = first.putIfAbsent(parts.map(LoadRules::normalized), path)
        if (previous != null) errors.add(path, "Repete $what de $previous.")
    }
}
