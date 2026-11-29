package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.IssuedWebhookSecret
import com.zeny.desktop.core.facade.PaymentEnvironment
import com.zeny.desktop.core.facade.PaymentProviderSettings
import com.zeny.desktop.core.facade.PaymentProviderStatus
import com.zeny.desktop.core.facade.PaymentProviderUpdate
import com.zeny.desktop.core.facade.RegistryVersion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val CODE = "code"
private const val CLIENT_ID = "clientId"
internal const val CLIENT_SECRET = "clientSecret"
private const val ENABLED = "enabled"
private const val ENVIRONMENT = "environment"
private const val SECRET_FOR_ENVIRONMENT = "PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE"
private const val SETTINGS_INCOMPLETE = "PAYMENT_PROVIDER_SETTINGS_INCOMPLETE"
private const val ENVIRONMENT_NOT_ALLOWED = "PAYMENT_PROVIDER_ENVIRONMENT_NOT_ALLOWED"
private const val PROVIDER_NOT_FOUND = "PAYMENT_PROVIDER_NOT_FOUND"
private const val HTTP_NOT_FOUND = 404
private const val SECRET_MAX = 500
private val WRITE_FIELDS = setOf(CLIENT_ID, CLIENT_SECRET)

/** O segredo do webhook que o diálogo mostra. Nunca aparece em `toString`. */
class ShownWebhookSecret(
    val provider: String,
    val value: String,
) {
    override fun toString(): String = "ShownWebhookSecret(provider=$provider)"
}

/** O status do provedor em texto de pessoa, com as datas no fuso do hotel. */
data class PaymentStatusView(
    val integration: String,
    val environment: String,
    val lastSuccess: String,
    val lastFailure: String,
)

internal fun paymentStatusView(
    read: PaymentProviderStatus,
    zone: ZoneId?,
) = PaymentStatusView(
    integration = PaymentProvidersText.integration(read.configured, read.enabled),
    environment = PaymentProvidersText.environment(read.environment),
    lastSuccess = PaymentProvidersText.lastSuccess(read.lastSuccessAt, zone),
    lastFailure = PaymentProvidersText.lastFailure(read.lastFailureAt, read.lastFailureOutcome, zone),
)

/**
 * A aba "Configuração" dos pagamentos. O segredo do cliente nunca vem preenchido (só "configurado" ou "não
 * configurado"), vazio quer dizer "manter o atual" (a chave não vai no `PUT`) e some depois de gravar, na falha e ao
 * cancelar. `clientId`, "Ligado" e o ambiente vão sempre com o valor da tela (o lido, se ninguém mexeu; ADR 0016); um
 * ambiente lido desconhecido obriga a escolher. O `PUT` e a limpeza levam o `ETag` lido no `If-Match`; o `412` relê a
 * configuração e avisa, e o que foi digitado fica, salvo o segredo. Uma leitura de outro código, que chega depois da
 * troca, é descartada. `404 PAYMENT_PROVIDER_NOT_FOUND` é um estado esperado, sem formulário. Só com
 * `payments.settings.manage`; o status, com `payments.integration.manage`.
 */
@Suppress("TooManyFunctions") // uma função por ação da aba
class PaymentProviderSettingsState(
    private val source: PaymentProvidersSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    initialCode: String = KNOWN_PAYMENT_PROVIDER_CODES.first(),
    private val onCodeOpened: (String) -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var version by mutableStateOf<RegistryVersion<PaymentProviderSettings>?>(null)
    private var generation = 0
    private var closed = false

    val canManage = PAYMENTS_SETTINGS_MANAGE in permissions
    private val readsStatus = PAYMENTS_INTEGRATION_MANAGE in permissions

    /** O provedor aberto. */
    var code by mutableStateOf(initialCode)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** "Este servidor não tem integração com o provedor CÓDIGO." quando o servidor responde `404`. */
    var notFound by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var status by mutableStateOf<PaymentStatusView?>(null)
        private set
    var confirmingClear by mutableStateOf(false)
        private set
    var confirmingWebhook by mutableStateOf(false)
        private set

    /** O segredo do webhook, só até "Fechar". */
    var webhookSecret by mutableStateOf<ShownWebhookSecret?>(null)
        private set

    /** O texto de "Outro código", que [openOther] abre. */
    var otherCode by mutableStateOf("")
    var enabled by mutableStateOf(false)
    var environment by mutableStateOf<PaymentEnvironment?>(null)
    var clientId by mutableStateOf("")
    var clientSecret by mutableStateOf("")

    val hasForm: Boolean get() = version != null

    val secretSummary: String
        get() =
            if (version?.value?.secretSet ==
                true
            ) {
                PaymentProvidersText.SECRET_SET
            } else {
                PaymentProvidersText.SECRET_UNSET
            }

    /** "Atual: Outro (X)" quando o servidor devolve um ambiente que este cliente não conhece. */
    val unknownEnvironment: String?
        get() =
            version?.value?.environment?.takeIf { environment == null }?.let {
                PaymentProvidersText.CURRENT_PREFIX + PaymentProvidersText.environment(it)
            }

    val canSave: Boolean
        get() = canManage && !loading && !saving && version != null && !confirmingClear && !confirmingWebhook

    /** Por que "Gerar segredo do webhook" está desligado (edição pendente), ou `null`. */
    val webhookBlockedReason: String?
        get() = PaymentProvidersText.WEBHOOK_PENDING_EDITS.takeIf { hasPendingEdits() }

    init {
        if (canManage) open(code)
    }

    /** Abre um dos provedores conhecidos. */
    fun select(provider: String) {
        if (canManage) open(provider)
    }

    /** Abre o código de "Outro código", se ele tem o padrão do contrato; senão, recusa no campo, sem rede. */
    fun openOther() {
        if (!canManage) return
        val typed = otherCode.trim()
        if (PAYMENT_PROVIDER_CODE.matches(typed)) {
            open(typed)
        } else {
            generation++
            reset(typed)
            fieldErrors = mapOf(CODE to PaymentProvidersText.INVALID_CODE)
        }
    }

    /** Relê a configuração e o status do provedor aberto; [notice] aparece depois da leitura. */
    fun reload(notice: String? = null) {
        if (canManage) open(code, notice)
    }

    fun save() {
        if (!canSave) return
        message = null
        checked()?.let(::submit)
    }

    /** "Limpar credencial": pede a confirmação. */
    fun requestClear() {
        if (!canSave) return
        message = null
        confirmingClear = true
    }

    /** "Gerar segredo do webhook": com um segredo já gravado, pede a confirmação; o primeiro vai direto. */
    fun requestWebhookSecret() {
        if (!canSave || hasPendingEdits()) return
        message = null
        if (version?.value?.webhookSecretSet == true) confirmingWebhook = true else generateWebhookSecret()
    }

    fun confirmWebhook() {
        if (!confirmingWebhook) return
        confirmingWebhook = false
        if (canSave) generateWebhookSecret()
    }

    /** Entrega o segredo a [copier] (a área de transferência), só quando a pessoa pede; sem segredo, nada. */
    fun copyWebhookSecret(copier: (String) -> Unit) {
        webhookSecret?.let { copier(it.value) }
    }

    /** Fecha o diálogo e apaga o segredo do estado. */
    fun closeWebhookSecret() {
        webhookSecret = null
    }

    fun confirm() {
        if (!confirmingClear) return
        confirmingClear = false
        clear()
    }

    /** Cancela a confirmação sem enviar nada; o segredo digitado some. */
    fun cancel() {
        confirmingClear = false
        confirmingWebhook = false
        clientSecret = ""
    }

    fun close() {
        closed = true
        clientSecret = ""
        webhookSecret = null
        jobs.cancel()
    }

    /** Nunca mostra o segredo digitado. */
    override fun toString(): String = "PaymentProviderSettingsState(code=$code, loading=$loading, saving=$saving)"

    /** Há o que digitar ou mudar na tela que ainda não foi gravado (ou o ambiente lido é desconhecido e a tela não). */
    private fun hasPendingEdits(): Boolean {
        val read = version?.value ?: return false
        return clientSecret.isNotEmpty() ||
            enabled != read.enabled ||
            environment != PaymentEnvironment.of(read.environment) ||
            clientId.trim() != read.clientId.orEmpty()
    }

    private fun reset(provider: String) {
        code = provider
        version = null
        notFound = null
        error = null
        message = null
        status = null
        confirmingClear = false
        confirmingWebhook = false
        fieldErrors = emptyMap()
        enabled = false
        environment = null
        clientId = ""
        clientSecret = ""
        loading = false
    }

    private fun open(
        provider: String,
        notice: String? = null,
        keepTyped: Boolean = false,
    ) {
        if (closed) return
        onCodeOpened(provider)
        val mine = ++generation
        if (!keepTyped) reset(provider)
        loading = true
        error = null
        notFound = null
        ownScope.launch {
            try {
                val fresh = source.settings(provider)
                if (mine != generation) return@launch
                show(fresh, keepTyped)
                message = notice
                readStatus(provider, mine)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) readFailed(provider, e.asApiError())
            }
            if (mine == generation) loading = false
        }
    }

    private fun readFailed(
        provider: String,
        failure: ApiError,
    ) {
        if (failure.isNotFound()) {
            notFound = PaymentProvidersText.notFoundDetail(provider)
        } else {
            error = failure.userMessage
        }
    }

    private fun show(
        fresh: RegistryVersion<PaymentProviderSettings>,
        keepTyped: Boolean,
    ) {
        version = fresh
        confirmingClear = false
        clientSecret = ""
        if (keepTyped) return
        val read = fresh.value
        environment = PaymentEnvironment.of(read.environment)
        clientId = read.clientId.orEmpty()
        enabled = read.enabled
        fieldErrors = emptyMap()
        message = null
    }

    private suspend fun readStatus(
        provider: String,
        mine: Int,
    ) {
        if (!readsStatus) return
        val read = readOr(null) { source.status(provider) } ?: return
        val zone = readOr(null) { source.hotelZone() } ?: ZoneId.systemDefault()
        currentCoroutineContext().ensureActive()
        if (mine == generation) status = paymentStatusView(read, zone)
    }

    /** Confere o que a tela sabe conferir sem rede; com alguma recusa, ela fica no campo e devolve `null`. */
    private fun checked(): PaymentProviderUpdate? {
        val errors = mutableMapOf<String, String>()
        val chosen = environment
        if (chosen == null) errors[ENVIRONMENT] = PaymentProvidersText.ENVIRONMENT_REQUIRED
        if (clientSecret.isNotEmpty() && clientSecret.isBlank()) {
            errors[CLIENT_SECRET] = PaymentProvidersText.SECRET_BLANK
        }
        if (clientSecret.length > SECRET_MAX) errors[CLIENT_SECRET] = PaymentProvidersText.SECRET_TOO_LONG
        fieldErrors = errors
        if (errors.isNotEmpty() || chosen == null) return null
        return PaymentProviderUpdate(
            enabled = enabled,
            environment = chosen,
            clientId = clientId.trim().ifEmpty { null },
            clientSecret = clientSecret.takeIf { it.isNotEmpty() },
        )
    }

    private fun submit(update: PaymentProviderUpdate) {
        val etag = version?.etag ?: return
        write { source.updateSettings(code, update, etag) to PaymentProvidersText.SETTINGS_SAVED }
    }

    private fun clear() {
        val etag = version?.etag ?: return
        write { source.clearCredentials(code, etag) to PaymentProvidersText.CREDENTIAL_CLEARED }
    }

    /**
     * Sem `Idempotency-Key` no contrato: uma requisição por intenção e, se a resposta se perde, não repete (repetir
     * invalidaria o segredo anterior): relê a configuração e avisa se o `ETag` mudou. O segredo gerado aparece mesmo
     * que a pessoa tenha trocado de código no meio (senão se perderia); só a versão de outro código é descartada.
     */
    private fun generateWebhookSecret() {
        val before = version?.etag ?: return
        val mine = generation
        val provider = code
        saving = true
        ownScope.launch {
            try {
                val issued = source.generateWebhookSecret(provider, before)
                currentCoroutineContext().ensureActive()
                webhookSecret = ShownWebhookSecret(provider, issued.secret)
                if (mine == generation) adopt(issued, provider, mine)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) webhookFailed(e.asApiError(), before, provider, mine)
            } finally {
                saving = false
            }
        }
    }

    /** O `ETag` novo vale na próxima gravação; sem ele na resposta, a versão é relida (o segredo já foi gerado). */
    private suspend fun adopt(
        issued: IssuedWebhookSecret,
        provider: String,
        mine: Int,
    ) {
        val current = version ?: return
        val etag = issued.etag
        if (etag != null) {
            version = RegistryVersion(current.value.copy(webhookSecretSet = true), etag)
            return
        }
        val reread = readOr(null) { source.settings(provider) }
        currentCoroutineContext().ensureActive()
        if (mine == generation && reread != null) show(reread, keepTyped = true)
    }

    private suspend fun webhookFailed(
        failure: ApiError,
        before: String,
        provider: String,
        mine: Int,
    ) {
        if (classifyWriteFailure(failure) == WriteFailure.DEFINITIVE) {
            fail(failure)
            return
        }
        val reread = readOr(null) { source.settings(provider) }
        currentCoroutineContext().ensureActive()
        if (mine != generation) return
        reread?.let { show(it, keepTyped = true) }
        message =
            if (reread == null || reread.etag != before) {
                PaymentProvidersText.WEBHOOK_UNCONFIRMED
            } else {
                PaymentProvidersText.WEBHOOK_NOT_GENERATED
            }
    }

    /** Uma escrita por vez; o segredo digitado some ao enviar, e a resposta de outro código é descartada. */
    private fun write(call: suspend () -> Pair<RegistryVersion<PaymentProviderSettings>, String>) {
        val mine = generation
        val provider = code
        clientSecret = ""
        saving = true
        ownScope.launch {
            try {
                val (saved, notice) = call()
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                show(saved, keepTyped = false)
                message = notice
                readStatus(provider, mine)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) fail(e.asApiError())
            } finally {
                saving = false
            }
        }
    }

    private fun fail(failure: ApiError) {
        if (failure.isNotFound()) {
            readFailed(code, failure)
            return
        }
        when (val outcome = saveFailureOf(failure, WRITE_FIELDS)) {
            is SaveFailure.Stale -> {
                open(code, PaymentProvidersText.SETTINGS_CHANGED, keepTyped = true)
            }

            is SaveFailure.Refused -> {
                val field = refusedField((failure as? ApiError.Problem)?.code)
                fieldErrors =
                    if (field != null) outcome.fieldErrors + (field to failure.userMessage) else outcome.fieldErrors
                message = if (field != null) null else outcome.message
            }
        }
    }

    private fun refusedField(problemCode: String?): String? =
        when (problemCode) {
            SECRET_FOR_ENVIRONMENT -> CLIENT_SECRET
            SETTINGS_INCOMPLETE -> ENABLED
            ENVIRONMENT_NOT_ALLOWED -> ENVIRONMENT
            else -> null
        }

    private fun ApiError.isNotFound(): Boolean =
        this is ApiError.Problem && status == HTTP_NOT_FOUND && code == PROVIDER_NOT_FOUND
}
