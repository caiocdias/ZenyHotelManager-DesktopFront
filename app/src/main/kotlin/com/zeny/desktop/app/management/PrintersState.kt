package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.PrintAgent
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.PrinterKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val NAME_MAX = 100
private const val ADDRESS_MAX = 255

/** Uma linha da lista: a impressora com tipo, agente e situação já em texto. */
data class PrinterRow(
    val id: String,
    val name: String,
    val kind: String,
    val address: String,
    val agentName: String,
    val active: Boolean,
    val situation: String,
)

/**
 * A aba "Impressoras" da "Impressão": a lista (com `printing.jobs.read`) e, com `printing.agents.manage`, cadastrar,
 * alterar e desativar. O agente se escolhe entre os ativos; nome e endereço são validados no campo, sem rede. A
 * alteração manda o `ETag` lido no `If-Match` e não manda o tipo (só leitura depois da criação); no `412` a
 * impressora é relida e a pessoa é avisada. Desativar pede confirmação. Duplo clique em "Salvar" manda uma requisição.
 */
@Suppress("TooManyFunctions") // uma função por ação da aba
class PrintersState(
    private val source: PrintingSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var etag: String? = null
    private var formGeneration = 0
    private var agentsReadFailed = false
    private var agents by mutableStateOf<List<PrintAgent>>(emptyList())

    val canManage = PRINTING_AGENTS_MANAGE in permissions

    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var rows by mutableStateOf<List<PrinterRow>>(emptyList())
        private set
    var formOpen by mutableStateOf(false)
        private set
    var editing by mutableStateOf<String?>(null)
        private set
    var pendingDeactivate by mutableStateOf<String?>(null)
        private set
    var nameError by mutableStateOf<String?>(null)
        private set
    var addressError by mutableStateOf<String?>(null)
        private set
    var agentError by mutableStateOf<String?>(null)
        private set

    var name by mutableStateOf("")
    var address by mutableStateOf("")
    var agentId by mutableStateOf("")
    private var kindValue by mutableStateOf(PrinterKind.THERMAL_ESCPOS.name)

    private val locked: Boolean get() = !canManage || busy || closed

    /** O tipo só se escolhe no cadastro; na alteração é só leitura. */
    val kindReadOnly: Boolean get() = editing != null

    /** O tipo em pt-BR ("Outro (VALOR)" para um tipo que o cliente não conhece). */
    val kindLabel: String get() = PrintingText.kind(kindValue)

    /** Os agentes que o formulário oferece: os ativos e, na alteração, o atual mesmo que tenha sido desativado. */
    val agentChoices: List<PrintAgent> get() = agents.filter { it.active || it.id == agentId }

    init {
        reload()
    }

    /** Relê as impressoras e, com `printing.agents.manage`, os agentes (que dão o nome do agente na lista). */
    fun reload() {
        if (closed) return
        loading = true
        error = null
        ownScope.launch {
            try {
                val printers = source.printers()
                val known = if (canManage) readAgents() else emptyList()
                currentCoroutineContext().ensureActive()
                agents = known
                rows = printers.map { it.toRow(known) }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                error = e.asApiError().userMessage
            }
            loading = false
        }
    }

    /** Lê os agentes; a falha (que não seja o cancelamento) fica marcada para o formulário avisar. */
    private suspend fun readAgents(): List<PrintAgent> =
        try {
            source.agents().also { agentsReadFailed = false }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            agentsReadFailed = true
            agents
        }

    fun chooseKind(kind: PrinterKind) {
        if (!kindReadOnly) kindValue = kind.name
    }

    /** Abre o formulário de cadastro, vazio. */
    fun startCreate() {
        if (!canManage || busy || closed) return
        clearForm()
        formOpen = true
    }

    /** Abre o formulário da impressora [id] com o valor e o `ETag` lidos agora. */
    fun startEdit(id: String) {
        if (!canManage || busy || closed) return
        clearForm()
        editing = id
        formOpen = true
        val mine = formGeneration
        ownScope.launch {
            try {
                fillFromServer(id, mine)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            }
        }
    }

    fun cancelForm() {
        clearForm()
        formOpen = false
    }

    /** Valida no campo e grava: cadastra, ou altera com o `ETag` lido. Uma requisição por vez. */
    fun save() {
        if (locked || !formOpen) return
        message = null
        val typedName = name.trim()
        val target = editing
        val version = etag
        val mine = formGeneration
        if (!fieldsAreValid(typedName) || (target != null && version == null)) return
        busy = true
        ownScope.launch {
            try {
                if (target == null) {
                    source.createPrinter(typedName, PrinterKind.valueOf(kindValue), address, agentId)
                } else {
                    source.updatePrinter(target, typedName, address, agentId, checkNotNull(version))
                }
                currentCoroutineContext().ensureActive()
                message = if (target == null) PrintingText.PRINTER_CREATED else PrintingText.PRINTER_SAVED
                clearForm()
                formOpen = false
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError(), target, mine)
            } finally {
                busy = false
            }
            reload()
        }
    }

    private fun fieldsAreValid(typedName: String): Boolean {
        nameError = PrintingText.NAME_INVALID.takeUnless { validName(typedName) }
        addressError = PrintingText.ADDRESS_INVALID.takeUnless { validAddress(address) }
        val agentChosen = agentChoices.any { agent -> agent.id == agentId }
        val agentText = if (agentsReadFailed) PrintingText.AGENTS_UNAVAILABLE else PrintingText.AGENT_REQUIRED
        agentError = agentText.takeUnless { agentChosen }
        return nameError == null && addressError == null && agentError == null
    }

    /** Pede a confirmação de desativar a impressora [id]. */
    fun requestDeactivate(id: String) {
        if (!canManage || busy || closed) return
        message = null
        pendingDeactivate = id
    }

    fun confirmDeactivate() {
        val id = pendingDeactivate ?: return
        pendingDeactivate = null
        if (!canManage || busy || closed) return
        busy = true
        ownScope.launch {
            try {
                source.deactivatePrinter(id)
                currentCoroutineContext().ensureActive()
                message = PrintingText.PRINTER_DEACTIVATED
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
        pendingDeactivate = null
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PrintersState(rows=${rows.size}, busy=$busy)"

    /** `412` relê o formulário e avisa; resposta perdida no cadastro (sem `Idempotency-Key`) avisa e não repete. */
    private suspend fun fail(
        failure: ApiError,
        target: String?,
        generation: Int,
    ) {
        if (failure is ApiError.PreconditionFailed && target != null) {
            message =
                try {
                    fillFromServer(target, generation)
                    PrintingText.PRINTER_CHANGED
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    e.asApiError().userMessage
                }
            return
        }
        val uncertain = classifyWriteFailure(failure) != WriteFailure.DEFINITIVE
        message = if (uncertain && target == null) PrintingText.CREATE_UNCONFIRMED else failure.userMessage
    }

    /** Preenche o formulário com a leitura, salvo se ele já for outro (cancelado, novo cadastro, outra alteração). */
    private suspend fun fillFromServer(
        id: String,
        generation: Int,
    ) {
        val read = source.printer(id)
        currentCoroutineContext().ensureActive()
        if (generation != formGeneration || editing != id) return
        etag = read.etag
        name = read.value.name
        address = read.value.address
        agentId = read.value.agentId
        kindValue = read.value.kind
        nameError = null
        addressError = null
        agentError = null
    }

    private fun clearForm() {
        formGeneration++
        editing = null
        etag = null
        name = ""
        address = ""
        agentId = ""
        kindValue = PrinterKind.THERMAL_ESCPOS.name
        nameError = null
        addressError = null
        agentError = null
    }

    private fun validName(text: String): Boolean =
        text.isNotEmpty() && text.length <= NAME_MAX && text.none { it.isISOControl() }

    private fun validAddress(text: String): Boolean =
        text.isNotEmpty() && text.length <= ADDRESS_MAX && text.none { it.isISOControl() || it.isWhitespace() }

    private fun Printer.toRow(known: List<PrintAgent>) =
        PrinterRow(
            id = id,
            name = name,
            kind = PrintingText.kind(kind),
            address = address,
            agentName = known.firstOrNull { it.id == agentId }?.name ?: PrintingText.UNKNOWN_AGENT,
            active = active,
            situation = if (active) PrintingText.PRINTER_ACTIVE else PrintingText.PRINTER_INACTIVE,
        )
}
