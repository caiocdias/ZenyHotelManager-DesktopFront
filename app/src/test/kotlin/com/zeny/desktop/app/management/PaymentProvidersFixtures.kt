package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.IssuedWebhookSecret
import com.zeny.desktop.core.facade.PaymentProviderRequest
import com.zeny.desktop.core.facade.PaymentProviderRequestPage
import com.zeny.desktop.core.facade.PaymentProviderSettings
import com.zeny.desktop.core.facade.PaymentProviderStatus
import com.zeny.desktop.core.facade.PaymentProviderUpdate
import com.zeny.desktop.core.facade.PaymentRequestStatus
import com.zeny.desktop.core.facade.RegistryVersion
import kotlinx.coroutines.CompletableDeferred
import java.time.ZoneId

internal const val PSP = "FAKE_PSP"
internal const val WEBHOOK_SECRET = "zpw_Marcador-Webhook-4417"

@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun paymentSettings(
    code: String = PSP,
    enabled: Boolean = true,
    environment: String = "HOMOLOGATION",
    clientId: String? = "cli-1",
    secretSet: Boolean = true,
    webhookSecretSet: Boolean = false,
) = PaymentProviderSettings(code, enabled, environment, clientId, secretSet, webhookSecretSet)

@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun paymentStatus(
    configured: Boolean = true,
    enabled: Boolean = true,
    environment: String = "HOMOLOGATION",
    lastSuccessAt: String? = "2026-11-10T12:00:00Z",
    lastFailureAt: String? = "2026-11-10T13:00:00Z",
    lastFailureOutcome: String? = "UNAVAILABLE",
) = PaymentProviderStatus(
    configured,
    enabled,
    environment,
    lastSuccessAt,
    lastFailureAt,
    lastFailureOutcome,
    pending = 1,
    sent = 2,
    failed = 3,
    dismissed = 4,
    inFlight = 0,
)

internal class FakePaymentProvidersSource(
    var settings: PaymentProviderSettings = paymentSettings(),
    var status: PaymentProviderStatus = paymentStatus(),
    var zone: ZoneId? = ZoneId.of("America/Sao_Paulo"),
) : PaymentProvidersSource {
    var etag = "\"1\""
    val reads = mutableListOf<String>()
    val statusReads = mutableListOf<String>()
    val updates = mutableListOf<Triple<String, PaymentProviderUpdate, String>>()
    val clears = mutableListOf<Pair<String, String>>()
    val webhookGenerations = mutableListOf<Pair<String, String>>()
    var readFailure: Exception? = null

    /** Com um portão por código, a leitura do status só responde quando o teste o libera. */
    val statusGates = mutableMapOf<String, CompletableDeferred<Unit>>()
    var writeFailure: Exception? = null

    /** Com um portão por código, a leitura da configuração só responde quando o teste o libera. */
    val readGates = mutableMapOf<String, CompletableDeferred<Unit>>()

    /** Com um portão, `updateSettings` e `clearCredentials` só respondem quando o teste o libera. */
    var writeGate: CompletableDeferred<Unit>? = null

    /** Com um portão, `generateWebhookSecret` só responde quando o teste o libera. */
    var webhookGate: CompletableDeferred<Unit>? = null

    /** A geração do segredo do webhook que falha depois de o servidor tê-la feito (a resposta se perdeu). */
    var webhookFailureAfterWrite = false

    /** A resposta `201` do segredo do webhook veio sem `ETag`. */
    var webhookEtagMissing = false

    override suspend fun settings(code: String): RegistryVersion<PaymentProviderSettings> {
        reads += code
        readGates[code]?.await()
        readFailure?.let { throw it }
        return RegistryVersion(settings.copy(code = code), etag)
    }

    override suspend fun updateSettings(
        code: String,
        update: PaymentProviderUpdate,
        ifMatch: String,
    ): RegistryVersion<PaymentProviderSettings> {
        updates += Triple(code, update, ifMatch)
        writeGate?.await()
        writeFailure?.let { throw it }
        settings =
            settings.copy(
                enabled = update.enabled,
                environment = update.environment.name,
                clientId = update.clientId,
                secretSet = settings.secretSet || update.clientSecret != null,
            )
        status = status.copy(enabled = update.enabled, environment = update.environment.name)
        return written(code)
    }

    override suspend fun clearCredentials(
        code: String,
        ifMatch: String,
    ): RegistryVersion<PaymentProviderSettings> {
        clears += code to ifMatch
        writeGate?.await()
        writeFailure?.let { throw it }
        settings = settings.copy(enabled = false, clientId = null, secretSet = false, webhookSecretSet = false)
        status = status.copy(enabled = false)
        return written(code)
    }

    override suspend fun generateWebhookSecret(
        code: String,
        ifMatch: String,
    ): IssuedWebhookSecret {
        webhookGenerations += code to ifMatch
        webhookGate?.await()
        if (!webhookFailureAfterWrite) writeFailure?.let { throw it }
        settings = settings.copy(webhookSecretSet = true)
        written(code)
        writeFailure?.takeIf { webhookFailureAfterWrite }?.let { throw it }
        return IssuedWebhookSecret(WEBHOOK_SECRET, etag.takeUnless { webhookEtagMissing })
    }

    override suspend fun status(code: String): PaymentProviderStatus {
        statusReads += code
        val answer = status
        statusGates[code]?.await()
        readFailure?.let { throw it }
        return answer
    }

    /** Os pedidos, do mais antigo ao mais novo; a página tem [requestPageSize] itens e o cursor é o índice. */
    var requestItems: List<PaymentProviderRequest> = emptyList()
    var requestPageSize = 50
    val requestReads = mutableListOf<Pair<PaymentRequestStatus?, String?>>()
    val retries = mutableListOf<String>()
    val dismissals = mutableListOf<String>()
    var requestsFailure: Exception? = null
    var actionFailure: Exception? = null

    /** Com um portão, `retryRequest` e `dismissRequest` só respondem quando o teste o libera. */
    var actionGate: CompletableDeferred<Unit>? = null

    override suspend fun requests(
        status: PaymentRequestStatus?,
        cursor: String?,
    ): PaymentProviderRequestPage {
        requestReads += status to cursor
        requestsFailure?.let { throw it }
        val all = requestItems.filter { status == null || it.status == status.name }
        val from = cursor?.toInt() ?: 0
        val items = all.drop(from).take(requestPageSize)
        return PaymentProviderRequestPage(items, (from + items.size).takeIf { it < all.size }?.toString())
    }

    override suspend fun retryRequest(id: String): PaymentProviderRequest {
        retries += id
        return act(id, "PENDING")
    }

    override suspend fun dismissRequest(id: String): PaymentProviderRequest {
        dismissals += id
        return act(id, "DISMISSED")
    }

    private suspend fun act(
        id: String,
        status: String,
    ): PaymentProviderRequest {
        actionGate?.await()
        actionFailure?.let { throw it }
        val changed = requestItems.first { it.id == id }.copy(status = status)
        requestItems = requestItems.map { if (it.id == id) changed else it }
        return changed
    }

    /** Os pedidos das pré-autorizações, na mesma forma dos pedidos das intenções; cada fila tem o seu registro. */
    var authorizationItems: List<PaymentProviderRequest> = emptyList()
    val authorizationReads = mutableListOf<Pair<PaymentRequestStatus?, String?>>()
    val authorizationRetries = mutableListOf<String>()
    val authorizationDismissals = mutableListOf<String>()

    override suspend fun authorizationRequests(
        status: PaymentRequestStatus?,
        cursor: String?,
    ): PaymentProviderRequestPage {
        authorizationReads += status to cursor
        requestsFailure?.let { throw it }
        val all = authorizationItems.filter { status == null || it.status == status.name }
        val from = cursor?.toInt() ?: 0
        val items = all.drop(from).take(requestPageSize)
        return PaymentProviderRequestPage(items, (from + items.size).takeIf { it < all.size }?.toString())
    }

    override suspend fun retryAuthorizationRequest(id: String): PaymentProviderRequest {
        authorizationRetries += id
        return actOnAuthorization(id, "PENDING")
    }

    override suspend fun dismissAuthorizationRequest(id: String): PaymentProviderRequest {
        authorizationDismissals += id
        return actOnAuthorization(id, "DISMISSED")
    }

    private suspend fun actOnAuthorization(
        id: String,
        status: String,
    ): PaymentProviderRequest {
        actionGate?.await()
        actionFailure?.let { throw it }
        val changed = authorizationItems.first { it.id == id }.copy(status = status)
        authorizationItems = authorizationItems.map { if (it.id == id) changed else it }
        return changed
    }

    override suspend fun hotelZone(): ZoneId? = zone

    private fun written(code: String): RegistryVersion<PaymentProviderSettings> {
        etag = "\"${etag.trim('"').toInt() + 1}\""
        return RegistryVersion(settings.copy(code = code), etag)
    }
}

@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun paymentRequest(
    n: Int,
    status: String = "FAILED",
    operation: String = "CREATE_PIX_CHARGE",
    provider: String = PSP,
    attempts: Int = 2,
    inFlight: Boolean = false,
    lastFailure: String? = "UNAVAILABLE",
    sentAt: String? = null,
) = PaymentProviderRequest(
    id = "00000000-0000-0000-0000-${n.toString().padStart(12, '0')}",
    provider = provider,
    operation = operation,
    status = status,
    attempts = attempts,
    inFlight = inFlight,
    lastFailure = lastFailure,
    nextAttemptAt = "2026-11-10T15:00:00Z",
    sentAt = sentAt,
    createdAt = "2026-11-10T12:00:00Z",
    updatedAt = "2026-11-10T12:30:00Z",
)

internal fun paymentRequestId(n: Int) = paymentRequest(n).id
