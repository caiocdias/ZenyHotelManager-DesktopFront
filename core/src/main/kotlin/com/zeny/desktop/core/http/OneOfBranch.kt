package com.zeny.desktop.core.http

import com.zeny.desktop.core.error.ApiError
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Um ramo de um `oneOf` sem discriminador: a propriedade obrigatória que só este ramo exige, o serializer gerado do
 * modelo e a conversão para o resultado que a fachada devolve.
 */
internal class OneOfBranch<T, out R>(
    val exclusiveProperty: String,
    private val serializer: DeserializationStrategy<T>,
    private val convert: (T) -> R,
) {
    fun decode(body: JsonObject): R = convert(CoreJson.decodeFromJsonElement(serializer, body))
}

/**
 * Escolhe e decodifica o ramo de uma resposta `oneOf` sem discriminador (ADR 0010): o ramo cuja propriedade exclusiva
 * está no corpo, decodificado com o mesmo `Json` do `sdk`. Falha fechado, sem palpite nem dependência da ordem: corpo
 * que não é objeto, nenhum ramo ou mais de um casando, ou o escolhido que não decodifica, lançam
 * `ApiError.IncompatibleResponse`, cuja causa leva só o tipo da falha (nada do corpo).
 */
internal fun <R> decodeOneOf(
    body: JsonElement,
    vararg branches: OneOfBranch<*, R>,
): R {
    val fields = body as? JsonObject
    // `singleOrNull` dá nulo com nenhum ramo e com mais de um: os dois casos falham fechado.
    val branch = fields?.let { candidate -> branches.singleOrNull { it.exclusiveProperty in candidate } }
    if (fields == null || branch == null) throw incompatible(IllegalStateException("nenhum ramo ou mais de um"))
    return try {
        branch.decode(fields)
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        // Qualquer falha do serializer ou da conversão falha fechado; a mensagem dela ecoa o corpo e fica de fora.
        throw incompatible(e)
    }
}

private fun incompatible(e: Exception): ApiError = ApiError.IncompatibleResponse(ResponseFormatException(e))
