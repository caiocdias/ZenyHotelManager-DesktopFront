package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.FNRHApi
import com.zeny.desktop.sdk.model.FnrhDomainValueResponse
import com.zeny.desktop.sdk.model.FnrhDomainsRefreshResponse
import com.zeny.desktop.sdk.model.FnrhRequesterRequest
import com.zeny.desktop.sdk.model.FnrhRequesterResponse
import com.zeny.desktop.sdk.model.FnrhSettingsRequest
import com.zeny.desktop.sdk.model.FnrhSettingsResponse
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import com.zeny.desktop.sdk.model.ListFnrhSubmissionsParamStatus
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val FNRH_PAGE_SIZE = 50

/** As situações de uma submissão à FNRH, para o filtro da fila. */
enum class FnrhSubmissionStatus(
    internal val wire: ListFnrhSubmissionsParamStatus,
) {
    PENDING(ListFnrhSubmissionsParamStatus.PENDING),
    SENT(ListFnrhSubmissionsParamStatus.SENT),
    FAILED(ListFnrhSubmissionsParamStatus.FAILED),
    INVALID(ListFnrhSubmissionsParamStatus.INVALID),
    CANCELLED(ListFnrhSubmissionsParamStatus.CANCELLED),
    DISMISSED(ListFnrhSubmissionsParamStatus.DISMISSED),
}

/** O ambiente do Serpro que a tela escolhe; vai sempre explícito (ADR 0014). */
enum class FnrhEnvironment(
    internal val wire: FnrhSettingsRequest.Environment,
) {
    HOMOLOGATION(FnrhSettingsRequest.Environment.HOMOLOGATION),
    PRODUCTION(FnrhSettingsRequest.Environment.PRODUCTION),
    ;

    companion object {
        /** O ambiente do texto do contrato; um valor que este cliente não conhece é `null`. */
        fun of(value: String): FnrhEnvironment? = entries.firstOrNull { it.name == value }
    }
}

/**
 * A configuração que a tela envia. [password] nula é omitida (o servidor mantém a atual); [defaultRequesterCpf] nulo
 * é enviado como `null` (o servidor apaga o CPF padrão). [username], [enabled] e [environment] vão sempre.
 */
data class FnrhSettingsInput(
    val environment: FnrhEnvironment,
    val username: String?,
    val password: String?,
    val defaultRequesterCpf: String?,
    val enabled: Boolean,
) {
    /** Nunca mostra a senha nem o CPF. */
    override fun toString(): String = "FnrhSettingsInput(environment=$environment, enabled=$enabled)"
}

/** Uma página da fila, da mais antiga à mais nova; [nextCursor] nulo é a última. */
data class FnrhSubmissionPage(
    val items: List<FnrhSubmissionResponse>,
    val nextCursor: String?,
)

/** A FNRH: o status e a fila de envio (`fnrh.submissions.read`); `retry` e `dismiss` pedem `...manage`. */
@Suppress("TooManyFunctions") // uma função por operação da API da FNRH
class FnrhFacade internal constructor(
    private val fnrh: FNRHApi,
    private val executor: ApiExecutor,
) {
    suspend fun status(): FnrhStatusResponse = executor.execute { fnrh.getFnrhStatus(it.headers) }.value

    suspend fun submissions(
        status: FnrhSubmissionStatus?,
        cursor: String?,
        limit: Int = FNRH_PAGE_SIZE,
    ): FnrhSubmissionPage {
        val page =
            executor.execute { fnrh.listFnrhSubmissions(status?.wire, cursor, limit, it.headers) }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return FnrhSubmissionPage(page.items, next)
    }

    /** Devolve a submissão `FAILED` ou `INVALID` à fila; outra situação é `409 FNRH_SUBMISSION_NOT_RETRYABLE`. */
    suspend fun retry(id: String): FnrhSubmissionResponse {
        val uuid = Uuid.parse(id)
        return executor.execute { fnrh.retryFnrhSubmission(uuid, it.headers) }.value
    }

    /** Descarta a submissão `FAILED` ou `INVALID`; outra situação é `409 FNRH_SUBMISSION_NOT_DISMISSABLE`. */
    suspend fun dismiss(id: String): FnrhSubmissionResponse {
        val uuid = Uuid.parse(id)
        return executor.execute { fnrh.dismissFnrhSubmission(uuid, it.headers) }.value
    }

    /** A configuração com o `ETag` que o `PUT` e a limpeza devolvem no `If-Match`; exige `fnrh.settings.manage`. */
    suspend fun settings(): RegistryVersion<FnrhSettingsResponse> =
        versionOf(executor.execute { fnrh.getFnrhSettings(it.headers) })

    suspend fun updateSettings(
        etag: String,
        input: FnrhSettingsInput,
    ): RegistryVersion<FnrhSettingsResponse> {
        require(etag.isNotBlank()) { "etag inválido" }
        val request =
            FnrhSettingsRequest(
                defaultRequesterCpf = Option.Some(input.defaultRequesterCpf),
                enabled = input.enabled,
                environment = input.environment.wire,
                password = input.password?.let { Option.Some(it) } ?: Option.Undefined,
                username = Option.Some(input.username),
            )
        return versionOf(executor.execute { fnrh.updateFnrhSettings(etag, request, it.headers) })
    }

    /** Apaga usuário e senha e desliga a integração; o `412` é a configuração que mudou. */
    suspend fun clearCredentials(etag: String): RegistryVersion<FnrhSettingsResponse> {
        require(etag.isNotBlank()) { "etag inválido" }
        return versionOf(executor.execute { fnrh.clearFnrhCredentials(etag, it.headers) })
    }

    /** Os CPFs solicitantes, já mascarados pelo servidor. */
    suspend fun requesters(): List<FnrhRequesterResponse> =
        executor.execute { fnrh.listFnrhRequesters(it.headers) }.value

    suspend fun setRequester(
        userId: String,
        cpf: String,
    ): FnrhRequesterResponse {
        val id = Uuid.parse(userId)
        return executor.execute { fnrh.setFnrhRequester(id, FnrhRequesterRequest(cpf), it.headers) }.value
    }

    suspend fun deactivateRequester(userId: String) {
        val id = Uuid.parse(userId)
        executor.execute { fnrh.deactivateFnrhRequester(id, it.headers) }
    }

    /** Os valores de um dos domínios oficiais, pelo nome da API (`transport-modes`...); exige `fnrh.domains.read`. */
    suspend fun domainValues(domain: String): List<FnrhDomainValueResponse> =
        executor.execute { fnrh.listFnrhDomainValues(domain, it.headers) }.value

    /** Busca os dez domínios no Serpro e troca o cache; devolve a contagem de cada um. */
    suspend fun refreshDomains(): FnrhDomainsRefreshResponse =
        executor.execute { fnrh.refreshFnrhDomains(it.headers) }.value

    private fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> {
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return RegistryVersion(response.value, etag)
    }
}
