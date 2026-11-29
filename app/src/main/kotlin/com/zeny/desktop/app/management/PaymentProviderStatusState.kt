package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val PROVIDER_NOT_FOUND = "PAYMENT_PROVIDER_NOT_FOUND"
private const val HTTP_NOT_FOUND = 404

/** O status do provedor para a aba "Status": a situação, o ambiente, as últimas chamadas e as contagens. */
data class PaymentStatusPanel(
    val integration: String,
    val environment: String,
    val calls: List<String>,
    val counts: List<String>,
)

/**
 * A aba "Status" dos pagamentos: lê o status do provedor escolhido (o código vem da seção, que o guarda entre as
 * abas). "Atualizar" relê; uma leitura de outro código, que chega depois da troca, é descartada.
 * `404 PAYMENT_PROVIDER_NOT_FOUND` é um estado esperado. Só com `payments.integration.manage`.
 */
class PaymentProviderStatusState(
    private val source: PaymentProvidersSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    initialCode: String,
    private val onCodeOpened: (String) -> Unit,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var closed = false

    val canView = PAYMENTS_INTEGRATION_MANAGE in permissions

    var code by mutableStateOf(initialCode)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** "Este servidor não tem integração com o provedor CÓDIGO." quando o servidor responde `404`. */
    var notFound by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf<PaymentStatusPanel?>(null)
        private set
    var codeError by mutableStateOf<String?>(null)
        private set

    /** O texto de "Outro código", que [openOther] abre. */
    var otherCode by mutableStateOf("")

    init {
        if (canView) read()
    }

    /** Abre um dos provedores conhecidos. */
    fun select(provider: String) = open(provider)

    /** Abre o código de "Outro código", se ele tem o padrão do contrato; senão, recusa no campo, sem rede. */
    fun openOther() {
        val typed = otherCode.trim()
        if (PAYMENT_PROVIDER_CODE.matches(typed)) {
            open(typed)
        } else if (canView) {
            codeError = PaymentProvidersText.INVALID_CODE
        }
    }

    /** Relê o status do provedor aberto. */
    fun refresh() = read()

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PaymentProviderStatusState(code=$code, loading=$loading)"

    private fun open(provider: String) {
        if (!canView || closed) return
        code = provider
        onCodeOpened(provider)
        read()
    }

    private fun read() {
        if (!canView || closed) return
        val mine = ++generation
        val provider = code
        codeError = null
        status = null
        notFound = null
        error = null
        loading = true
        ownScope.launch {
            try {
                val read = source.status(provider)
                val zone = readOr<ZoneId?>(null) { source.hotelZone() } ?: ZoneId.systemDefault()
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    status =
                        PaymentStatusPanel(
                            integration = PaymentProvidersText.integration(read.configured, read.enabled),
                            environment = PaymentProvidersText.environment(read.environment),
                            calls =
                                PaymentProvidersText.calls(
                                    read.lastSuccessAt,
                                    read.lastFailureAt,
                                    read.lastFailureOutcome,
                                    zone,
                                ),
                            counts =
                                PaymentProvidersText.counts(
                                    read.pending,
                                    read.sent,
                                    read.failed,
                                    read.dismissed,
                                    read.inFlight,
                                ),
                        )
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) failed(provider, e.asApiError())
            }
            if (mine == generation) loading = false
        }
    }

    private fun failed(
        provider: String,
        failure: ApiError,
    ) {
        if (failure is ApiError.Problem && failure.status == HTTP_NOT_FOUND && failure.code == PROVIDER_NOT_FOUND) {
            notFound = PaymentProvidersText.notFoundDetail(provider)
        } else {
            error = failure.userMessage
        }
    }
}
