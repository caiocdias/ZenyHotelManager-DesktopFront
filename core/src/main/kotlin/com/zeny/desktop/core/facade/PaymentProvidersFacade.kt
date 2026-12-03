package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.sdk.client.PaymentsApi
import com.zeny.desktop.sdk.model.CardAuthorizationProviderRequestResponse
import com.zeny.desktop.sdk.model.ListCardAuthorizationProviderRequestsParamStatus
import com.zeny.desktop.sdk.model.ListPaymentProviderRequestsParamStatus
import com.zeny.desktop.sdk.model.PaymentProviderRequestResponse
import com.zeny.desktop.sdk.model.PaymentProviderSettingsRequest
import com.zeny.desktop.sdk.model.PaymentProviderSettingsResponse
import com.zeny.desktop.sdk.model.PaymentProviderStatusResponse
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val REQUESTS_PAGE_SIZE = 50
private const val CLIENT_SECRET_MAX = 500
private val PROVIDER_CODE = Regex("^[A-Z][A-Z0-9_]{0,29}$")

/** O ambiente do provedor que a tela escolhe; vai sempre explícito (ADR 0014 e ADR 0016). */
enum class PaymentEnvironment(
    internal val wire: PaymentProviderSettingsRequest.Environment,
) {
    HOMOLOGATION(PaymentProviderSettingsRequest.Environment.HOMOLOGATION),
    PRODUCTION(PaymentProviderSettingsRequest.Environment.PRODUCTION),
    ;

    companion object {
        /** O ambiente do texto do contrato; um valor que este cliente não conhece é `null`. */
        fun of(value: String): PaymentEnvironment? = entries.firstOrNull { it.name == value }
    }
}

/** As situações de um pedido ao provedor, para o filtro da lista. */
enum class PaymentRequestStatus(
    internal val wire: ListPaymentProviderRequestsParamStatus,
) {
    PENDING(ListPaymentProviderRequestsParamStatus.PENDING),
    SENT(ListPaymentProviderRequestsParamStatus.SENT),
    FAILED(ListPaymentProviderRequestsParamStatus.FAILED),
    DISMISSED(ListPaymentProviderRequestsParamStatus.DISMISSED),
    ;

    /** A mesma situação no filtro dos pedidos das pré-autorizações. */
    internal val authorizationWire: ListCardAuthorizationProviderRequestsParamStatus
        get() = ListCardAuthorizationProviderRequestsParamStatus.valueOf(name)
}

/** A configuração de um provedor; o segredo nunca vem, só se há um ([secretSet] e [webhookSecretSet]). */
data class PaymentProviderSettings(
    val code: String,
    val enabled: Boolean,
    val environment: String,
    val clientId: String?,
    val secretSet: Boolean,
    val webhookSecretSet: Boolean,
)

/**
 * A edição que a tela envia. [clientSecret] nulo é omitido (o servidor mantém o atual); [clientId] nulo vai como
 * `null`; [enabled] e [environment] vão sempre (ADR 0016).
 */
data class PaymentProviderUpdate(
    val enabled: Boolean,
    val environment: PaymentEnvironment,
    val clientId: String?,
    val clientSecret: String?,
) {
    /** Nunca mostra o segredo. */
    override fun toString(): String =
        "PaymentProviderUpdate(enabled=$enabled, environment=$environment, secretGiven=${clientSecret != null})"
}

/** O segredo do webhook (`zpw_…`), que só vem na resposta que o gera, com o `ETag` novo da configuração
 * (`null` se a resposta veio sem ele: o segredo já foi gerado e não se perde; quem recebe relê a versão). */
class IssuedWebhookSecret(
    val secret: String,
    val etag: String?,
) {
    /** Nunca mostra o segredo. */
    override fun toString(): String = "IssuedWebhookSecret(etag=$etag)"
}

/** O que o servidor sabe do provedor; [environment] e [lastFailureOutcome] são o texto do contrato. */
data class PaymentProviderStatus(
    val configured: Boolean,
    val enabled: Boolean,
    val environment: String,
    val lastSuccessAt: String?,
    val lastFailureAt: String?,
    val lastFailureOutcome: String?,
    val pending: Long,
    val sent: Long,
    val failed: Long,
    val dismissed: Long,
    val inFlight: Long,
)

/**
 * Um pedido ao provedor (de uma intenção de pagamento ou de uma pré-autorização); [operation], [status] e
 * [lastFailure] são o texto do contrato.
 */
data class PaymentProviderRequest(
    val id: String,
    val provider: String,
    val operation: String,
    val status: String,
    val attempts: Int,
    val inFlight: Boolean,
    val lastFailure: String?,
    val nextAttemptAt: String,
    val sentAt: String?,
    val createdAt: String,
    val updatedAt: String,
)

/** Uma página de pedidos; [nextCursor] nulo é a última. */
data class PaymentProviderRequestPage(
    val items: List<PaymentProviderRequest>,
    val nextCursor: String?,
)

/**
 * Os provedores de pagamento integrados: a configuração (`payments.settings.manage`, com `ETag` no `If-Match` do
 * `PUT`, da limpeza e do segredo do webhook) e o status e os pedidos ao provedor (`payments.integration.manage`), os
 * das intenções de pagamento e os das pré-autorizações (M8 E15), cada um na sua rota.
 * Código fora de `^[A-Z][A-Z0-9_]{0,29}$` e segredo só com espaços lançam [LocalValidationException] antes da rede.
 */
@Suppress("TooManyFunctions") // uma função por operação da API de provedores
class PaymentProvidersFacade internal constructor(
    private val payments: PaymentsApi,
    private val executor: ApiExecutor,
) {
    suspend fun settings(code: String): RegistryVersion<PaymentProviderSettings> {
        val provider = validCode(code)
        return versionOf(executor.execute { payments.getPaymentProviderSettings(provider, it.headers) })
    }

    /** O `PUT` com o `ETag` do `GET`. `412`: a configuração mudou. Sem segredo, a chave `clientSecret` não vai. */
    suspend fun updateSettings(
        code: String,
        update: PaymentProviderUpdate,
        ifMatch: String,
    ): RegistryVersion<PaymentProviderSettings> {
        val provider = validCode(code)
        val version = validVersion(ifMatch)
        val request =
            PaymentProviderSettingsRequest(
                clientId = Option.Some(update.clientId),
                clientSecret = update.clientSecret?.let { Option.Some(validSecret(it)) } ?: Option.Undefined,
                enabled = update.enabled,
                environment = update.environment.wire,
            )
        return versionOf(
            executor.execute { payments.updatePaymentProviderSettings(provider, version, request, it.headers) },
        )
    }

    /** Apaga o identificador, o segredo e o segredo do webhook e desliga o provedor; o ambiente fica. */
    suspend fun clearCredentials(
        code: String,
        ifMatch: String,
    ): RegistryVersion<PaymentProviderSettings> {
        val provider = validCode(code)
        val version = validVersion(ifMatch)
        return versionOf(
            executor.execute { payments.clearPaymentProviderCredentials(provider, version, it.headers) },
        )
    }

    /**
     * Gera o segredo do webhook; o anterior deixa de valer. Sem `Idempotency-Key` (o contrato): repetir gera outro,
     * então quem chama não repete sozinho. O segredo só vem nesta resposta.
     */
    suspend fun generateWebhookSecret(
        code: String,
        ifMatch: String,
    ): IssuedWebhookSecret {
        val provider = validCode(code)
        val version = validVersion(ifMatch)
        val response =
            executor.execute { payments.generatePaymentProviderWebhookSecret(provider, version, it.headers) }
        return IssuedWebhookSecret(response.value.secret, response.etag?.takeIf { it.isNotBlank() })
    }

    suspend fun status(code: String): PaymentProviderStatus {
        val provider = validCode(code)
        return executor.execute { payments.getPaymentProviderStatus(provider, it.headers) }.value.toDomain()
    }

    suspend fun requests(
        status: PaymentRequestStatus?,
        cursor: String?,
        limit: Int = REQUESTS_PAGE_SIZE,
    ): PaymentProviderRequestPage {
        val page =
            executor.execute { payments.listPaymentProviderRequests(status?.wire, cursor, limit, it.headers) }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return PaymentProviderRequestPage(page.items.map { it.toDomain() }, next)
    }

    /** Devolve o pedido `FAILED` à fila; outra situação é `409 PAYMENT_REQUEST_INVALID_TRANSITION`. */
    suspend fun retryRequest(id: String): PaymentProviderRequest {
        val uuid = uuidOf(id)
        return executor.execute { payments.retryPaymentProviderRequest(uuid, it.headers) }.value.toDomain()
    }

    /** Encerra o pedido `FAILED`; outra situação é `409 PAYMENT_REQUEST_INVALID_TRANSITION`. */
    suspend fun dismissRequest(id: String): PaymentProviderRequest {
        val uuid = uuidOf(id)
        return executor.execute { payments.dismissPaymentProviderRequest(uuid, it.headers) }.value.toDomain()
    }

    /** Os pedidos ao provedor de cartão das pré-autorizações (o início e o cancelamento da order). */
    suspend fun authorizationRequests(
        status: PaymentRequestStatus?,
        cursor: String?,
        limit: Int = REQUESTS_PAGE_SIZE,
    ): PaymentProviderRequestPage {
        val page =
            executor
                .execute {
                    payments.listCardAuthorizationProviderRequests(status?.authorizationWire, cursor, limit, it.headers)
                }.value
        return PaymentProviderRequestPage(page.items.map { it.toDomain() }, optionOf(page.nextCursor))
    }

    /** Devolve à fila o pedido `FAILED` da pré-autorização; outra situação é `409 …_INVALID_TRANSITION`. */
    suspend fun retryAuthorizationRequest(id: String): PaymentProviderRequest {
        val uuid = uuidOf(id)
        return executor
            .execute { payments.retryCardAuthorizationProviderRequest(uuid, it.headers) }
            .value
            .toDomain()
    }

    /** Encerra o pedido `FAILED` da pré-autorização; outra situação é `409 PAYMENT_REQUEST_INVALID_TRANSITION`. */
    suspend fun dismissAuthorizationRequest(id: String): PaymentProviderRequest {
        val uuid = uuidOf(id)
        return executor
            .execute { payments.dismissCardAuthorizationProviderRequest(uuid, it.headers) }
            .value
            .toDomain()
    }

    private fun validCode(code: String): String {
        if (!PROVIDER_CODE.matches(code)) throw LocalValidationException("código do provedor inválido")
        return code
    }

    private fun validVersion(ifMatch: String): String {
        if (ifMatch.isBlank()) throw LocalValidationException("versão da configuração sem ETag")
        return ifMatch
    }

    private fun validSecret(secret: String): String {
        if (secret.isBlank() || secret.length > CLIENT_SECRET_MAX) throw LocalValidationException("segredo inválido")
        return secret
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id inválido")

    private fun requireEtag(response: ApiResponse<*>): String =
        response.etag?.takeIf { it.isNotBlank() }
            ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))

    private fun versionOf(response: ApiResponse<PaymentProviderSettingsResponse>) =
        RegistryVersion(response.value.toDomain(), requireEtag(response))
}

private fun optionOf(value: Option<String?>): String? = (value as? Option.Some)?.value?.takeIf { it.isNotBlank() }

private fun PaymentProviderSettingsResponse.toDomain() =
    PaymentProviderSettings(code, enabled, environment, optionOf(clientId), secretSet, webhookSecretSet)

private fun PaymentProviderStatusResponse.toDomain() =
    PaymentProviderStatus(
        configured,
        enabled,
        environment,
        optionOf(lastSuccessAt),
        optionOf(lastFailureAt),
        optionOf(lastFailureOutcome),
        requests.pending,
        requests.sent,
        requests.failed,
        requests.dismissed,
        requests.inFlight,
    )

private fun PaymentProviderRequestResponse.toDomain() =
    PaymentProviderRequest(
        id.toString(),
        provider,
        operation,
        status,
        attempts,
        inFlight,
        optionOf(lastFailure),
        nextAttemptAt,
        optionOf(sentAt),
        createdAt,
        updatedAt,
    )

/** O pedido da pré-autorização; o `authorizationId` não é mapeado: a tela não o mostra. */
private fun CardAuthorizationProviderRequestResponse.toDomain() =
    PaymentProviderRequest(
        id.toString(),
        provider,
        operation,
        status,
        attempts,
        inFlight,
        optionOf(lastFailure),
        nextAttemptAt,
        optionOf(sentAt),
        createdAt,
        updatedAt,
    )
