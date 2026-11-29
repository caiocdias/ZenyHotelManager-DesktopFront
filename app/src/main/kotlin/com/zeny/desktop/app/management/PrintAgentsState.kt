package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.IssuedAgentToken
import com.zeny.desktop.core.facade.PrintAgent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val NAME_MAX = 100

/** Uma linha da lista: o agente e o "visto por último" já em texto ("Nunca conectado" sem data). */
data class PrintAgentRow(
    val id: String,
    val name: String,
    val active: Boolean,
    val lastSeen: String,
)

/** O token que o diálogo mostra, com o nome do agente. Nunca aparece em `toString`. */
class ShownToken(
    val agentName: String,
    val value: String,
) {
    override fun toString(): String = "ShownToken(agentName=$agentName)"
}

/**
 * A aba "Agentes" da "Impressão". Cadastrar e trocar o token mostram o token uma única vez, num diálogo; fechá-lo
 * apaga o token do estado, que só o devolve a quem pede a cópia na hora do clique. O cadastro não tem
 * `Idempotency-Key` no contrato: o botão manda uma requisição por intenção (duplo clique = uma) e, se a resposta se
 * perde na rede, não repete: avisa e relê a lista. Trocar o token e desativar pedem confirmação. Só com
 * `printing.agents.manage`.
 */
@Suppress("TooManyFunctions") // uma função por ação da aba
class PrintAgentsState(
    private val source: PrintingSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false

    val canManage = PRINTING_AGENTS_MANAGE in permissions

    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var nameError by mutableStateOf<String?>(null)
        private set
    var rows by mutableStateOf<List<PrintAgentRow>>(emptyList())
        private set
    var pendingRotate by mutableStateOf<String?>(null)
        private set
    var pendingDeactivate by mutableStateOf<String?>(null)
        private set
    var token by mutableStateOf<ShownToken?>(null)
        private set

    var name by mutableStateOf("")

    init {
        reload()
    }

    /** Relê a lista de agentes. */
    fun reload() {
        if (closed) return
        loading = true
        error = null
        ownScope.launch {
            try {
                val agents = source.agents()
                val zone = readOr<ZoneId?>(null) { source.hotelZone() } ?: ZoneId.systemDefault()
                currentCoroutineContext().ensureActive()
                rows = agents.map { it.toRow(zone) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = e.asApiError().userMessage
            }
            loading = false
        }
    }

    /** Cadastra o agente do [name]; uma requisição por clique enquanto a anterior não responde. */
    fun create() {
        if (!canManage || busy || closed) return
        message = null
        val typed = name.trim()
        nameError = PrintingText.NAME_INVALID.takeUnless { validName(typed) }
        if (nameError != null) return
        busy = true
        ownScope.launch {
            try {
                val issued = source.createAgent(typed)
                currentCoroutineContext().ensureActive()
                name = ""
                show(issued)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError(), unconfirmed = PrintingText.CREATE_UNCONFIRMED)
            } finally {
                busy = false
            }
            reload()
        }
    }

    /** Pede a confirmação de trocar o token do agente [id]. */
    fun requestRotate(id: String) {
        if (!canManage || busy || closed) return
        message = null
        pendingDeactivate = null
        pendingRotate = id
    }

    fun confirmRotate() {
        val id = pendingRotate ?: return
        pendingRotate = null
        if (!canManage || busy || closed) return
        busy = true
        ownScope.launch {
            try {
                val issued = source.rotateToken(id)
                currentCoroutineContext().ensureActive()
                show(issued)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError(), unconfirmed = PrintingText.ROTATE_UNCONFIRMED)
            } finally {
                busy = false
            }
            reload()
        }
    }

    /** Pede a confirmação de desativar o agente [id]. */
    fun requestDeactivate(id: String) {
        if (!canManage || busy || closed) return
        message = null
        pendingRotate = null
        pendingDeactivate = id
    }

    fun confirmDeactivate() {
        val id = pendingDeactivate ?: return
        pendingDeactivate = null
        if (!canManage || busy || closed) return
        busy = true
        ownScope.launch {
            try {
                source.deactivateAgent(id)
                currentCoroutineContext().ensureActive()
                message = PrintingText.AGENT_DEACTIVATED
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            } finally {
                busy = false
            }
            reload()
        }
    }

    /** Cancela a confirmação pendente sem enviar nada. */
    fun cancel() {
        pendingRotate = null
        pendingDeactivate = null
    }

    /** Entrega o token a [copier] (a área de transferência), só quando a pessoa pede; sem token, nada. */
    fun copyToken(copier: (String) -> Unit) {
        token?.let { copier(it.value) }
    }

    /** Fecha o diálogo e apaga o token do estado. */
    fun closeToken() {
        token = null
    }

    fun close() {
        closed = true
        token = null
        jobs.cancel()
    }

    override fun toString(): String = "PrintAgentsState(rows=${rows.size}, busy=$busy)"

    private fun show(issued: IssuedAgentToken) {
        token = ShownToken(issued.agent.name, issued.token)
    }

    /** Resposta perdida (rede ou formato) deixa o resultado incerto: com [unconfirmed], avisa e não repete. */
    private fun fail(
        failure: ApiError,
        unconfirmed: String?,
    ) {
        val uncertain = classifyWriteFailure(failure) != WriteFailure.DEFINITIVE
        message = if (uncertain && unconfirmed != null) unconfirmed else failure.userMessage
    }

    private fun validName(text: String): Boolean =
        text.isNotEmpty() && text.length <= NAME_MAX && text.none { it.isISOControl() }

    private fun PrintAgent.toRow(zone: ZoneId) =
        PrintAgentRow(id, name, active, PrintingText.lastSeen(lastSeenAt, zone))
}
