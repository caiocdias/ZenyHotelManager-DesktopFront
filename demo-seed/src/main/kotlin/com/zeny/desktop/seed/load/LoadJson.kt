package com.zeny.desktop.seed.load

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/** Os erros do arquivo, na ordem em que aparecem. */
internal class LoadErrors {
    private val list = mutableListOf<LoadError>()

    fun add(
        path: String,
        message: String,
    ) {
        list += LoadError(path, message)
    }

    fun addAll(errors: List<LoadError>) {
        list += errors
    }

    fun toList(): List<LoadError> = list.toList()
}

/**
 * Um objeto JSON no caminho [path]: recusa chave fora de [known] e dá acesso aos campos, com cada erro (e o caminho do
 * campo) em [errors]. As leituras dos valores estão em `FieldValues.kt`. Um campo obrigatório com erro lê um valor
 * neutro (`""`, `0`, `false`, lista vazia): como o erro já foi registrado, o arquivo é recusado e o valor não é
 * usado.
 */
internal class Fields(
    private val obj: JsonObject,
    val path: String,
    val errors: LoadErrors,
    known: Set<String>,
) {
    init {
        obj.keys.filterNot(known::contains).forEach { errors.add(at(LoadRules.pathKey(it)), "Chave desconhecida.") }
    }

    fun at(key: String) = "$path.$key"

    /** Se o campo está presente; `null` conta como ausente. */
    fun has(key: String) = present(key, required = false) != null

    /** O valor simples do campo, ou `null` se falta (erro quando [required]) ou se é lista ou objeto (erro). */
    fun primitive(
        key: String,
        required: Boolean,
    ): JsonPrimitive? =
        when (val value = present(key, required)) {
            null -> null
            is JsonPrimitive -> value
            else -> null.also { errors.add(at(key), "Deve ser um valor simples, não lista nem objeto.") }
        }

    /** Lista de objetos com as chaves [known] e o tamanho em [size]; ausente vale lista vazia (erro se [required]). */
    fun objects(
        key: String,
        size: IntRange,
        known: Set<String>,
        required: Boolean = false,
    ): List<Fields> =
        array(key, size, required).mapIndexedNotNull { i, element ->
            val itemPath = "${at(key)}[$i]"
            if (element is JsonObject) {
                Fields(element, itemPath, errors, known)
            } else {
                null.also { errors.add(itemPath, "Deve ser um objeto.") }
            }
        }

    /** Lista obrigatória de textos não vazios de até [max] caracteres, com o tamanho em [size]. */
    fun texts(
        key: String,
        size: IntRange,
        max: Int,
    ): List<String> =
        array(key, size, required = true).mapIndexed { i, element ->
            val itemPath = "${at(key)}[$i]"
            if (element is JsonPrimitive) {
                JsonValues.text(element, itemPath, max, blankOk = false, errors = errors).orEmpty()
            } else {
                "".also { errors.add(itemPath, JsonValues.NOT_TEXT) }
            }
        }

    private fun array(
        key: String,
        size: IntRange,
        required: Boolean,
    ): List<JsonElement> {
        val value = present(key, required)
        val problem =
            when {
                value == null -> null
                value !is JsonArray -> "Deve ser uma lista."
                value.size !in size -> JsonValues.sizeRule(size)
                else -> null
            }
        problem?.let { errors.add(at(key), it) }
        return (value as? JsonArray)?.takeIf { problem == null }.orEmpty()
    }

    /** O valor do campo; ausente e `null` contam como falta. */
    private fun present(
        key: String,
        required: Boolean,
    ): JsonElement? =
        obj[key]?.takeIf { it !is JsonNull }
            ?: null.also { if (required) errors.add(at(key), "Obrigatório.") }
}

/** Conversões de um valor simples do JSON, sem coerção entre tipos; o erro vai para `errors` com o caminho. */
internal object JsonValues {
    const val NOT_TEXT = "Deve ser um texto entre aspas."
    private val INTEGER = Regex("^-?\\d+$")

    fun text(
        value: JsonPrimitive,
        path: String,
        max: Int,
        blankOk: Boolean,
        errors: LoadErrors,
    ): String? {
        val problem =
            when {
                !value.isString -> NOT_TEXT
                !blankOk && value.content.isBlank() -> "Não pode ficar em branco."
                value.content.length > max -> "Até $max caracteres."
                else -> null
            }
        problem?.let { errors.add(path, it) }
        return value.content.takeIf { problem == null }
    }

    /** Texto que tem de casar com [pattern]; [rule] diz a regra ao operador, sem ecoar o valor. */
    fun matching(
        value: JsonPrimitive,
        path: String,
        pattern: Regex,
        rule: String,
        errors: LoadErrors,
    ): String? =
        text(value, path, Int.MAX_VALUE, blankOk = true, errors = errors)?.let { raw ->
            raw.takeIf(pattern::matches) ?: null.also { errors.add(path, rule) }
        }

    fun integer(
        value: JsonPrimitive,
        path: String,
        range: IntRange,
        errors: LoadErrors,
    ): Int? {
        val number = value.content.takeIf { !value.isString && INTEGER.matches(it) }?.toBigInteger()
        val problem =
            when {
                value.isString -> {
                    "Deve ser um número, sem aspas."
                }

                number == null -> {
                    "Deve ser um número inteiro."
                }

                number !in range.first.toBigInteger()..range.last.toBigInteger() -> {
                    "Deve ficar entre ${range.first} e ${range.last}."
                }

                else -> {
                    null
                }
            }
        problem?.let { errors.add(path, it) }
        return number?.takeIf { problem == null }?.toInt()
    }

    fun flag(
        value: JsonPrimitive,
        path: String,
        errors: LoadErrors,
    ): Boolean? {
        val result = if (value.isString) null else value.content.toBooleanStrictOrNull()
        if (result == null) {
            errors.add(path, if (value.isString) "Deve ser true ou false, sem aspas." else "Deve ser true ou false.")
        }
        return result
    }

    /** Decimal lido do texto do número (ou do texto entre aspas) para `BigDecimal`, sem passar por `Double`. */
    fun decimal(
        value: JsonPrimitive,
        path: String,
        pattern: Regex,
        rule: String,
        errors: LoadErrors,
    ): BigDecimal? = value.content.takeIf(pattern::matches)?.toBigDecimal() ?: null.also { errors.add(path, rule) }

    fun sizeRule(size: IntRange) =
        if (size.first == 0) "Até ${size.last} itens." else "De ${size.first} a ${size.last} itens."
}
