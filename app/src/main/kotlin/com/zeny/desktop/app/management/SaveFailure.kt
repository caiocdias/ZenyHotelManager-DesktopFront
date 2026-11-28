package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError

/** A permissão de editar os dados e os parâmetros do hotel; sem ela, as abas ficam só leitura. */
internal const val HOTEL_SETTINGS_MANAGE = "hotel.settings.manage"

/** A permissão de ver a seção "Hotel". */
internal const val HOTEL_SETTINGS_READ = "hotel.settings.read"

/** Como a escrita de uma aba falhou, para o state dela mostrar. */
internal sealed interface SaveFailure {
    /** `412`: outra pessoa alterou o recurso; a aba mostra [message] e oferece "Recarregar", sem regravar. */
    data class Stale(
        val message: String,
    ) : SaveFailure

    /** A recusa do servidor: o erro de cada campo conhecido (pelo nome do contrato) e a [message] do que sobra. */
    data class Refused(
        val fieldErrors: Map<String, String>,
        val message: String?,
    ) : SaveFailure
}

/** O erro da chamada como `ApiError`; o que não é dele (tempo esgotado etc.) é falha de rede. */
internal fun Exception.asApiError(): ApiError = this as? ApiError ?: ApiError.Network(this)

/**
 * Classifica a falha de uma escrita. O `412` é [SaveFailure.Stale]. No `400` com `errors[]`, cada campo de [fields] vai
 * ao seu campo; a mensagem do catálogo só aparece quando algum erro não tem campo conhecido (ou não há `errors[]`).
 */
internal fun saveFailureOf(
    error: ApiError,
    fields: Set<String>,
): SaveFailure {
    if (error is ApiError.PreconditionFailed) return SaveFailure.Stale(error.userMessage)
    val errors = (error as? ApiError.Problem)?.fieldErrors.orEmpty()
    val known = errors.filter { it.field in fields }.associate { it.field to it.message }
    val message = if (known.isEmpty() || errors.any { it.field !in fields }) error.userMessage else null
    return SaveFailure.Refused(known, message)
}
