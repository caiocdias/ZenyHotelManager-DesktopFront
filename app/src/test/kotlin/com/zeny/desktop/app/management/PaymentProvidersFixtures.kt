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
        return IssuedWebhookSecret(WEBHOOK_SECRET, etag)
    }

    override suspend fun status(code: String): PaymentProviderStatus {
        statusReads += code
        val answer = status
        statusGates[code]?.await()
        readFailure?.let { throw it }
        return answer
    }

    override suspend fun requests(
        status: PaymentRequestStatus?,
        cursor: String?,
    ): PaymentProviderRequestPage = PaymentProviderRequestPage(emptyList(), null)

    override suspend fun retryRequest(id: String): PaymentProviderRequest = error("não usado na aba Configuração")

    override suspend fun dismissRequest(id: String): PaymentProviderRequest = error("não usado na aba Configuração")

    override suspend fun hotelZone(): ZoneId? = zone

    private fun written(code: String): RegistryVersion<PaymentProviderSettings> {
        etag = "\"${etag.trim('"').toInt() + 1}\""
        return RegistryVersion(settings.copy(code = code), etag)
    }
}
