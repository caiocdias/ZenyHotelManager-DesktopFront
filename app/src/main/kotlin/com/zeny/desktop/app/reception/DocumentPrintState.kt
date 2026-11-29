package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.management.PRINTING_JOBS_READ
import com.zeny.desktop.app.management.PrintingText
import com.zeny.desktop.app.management.asApiError
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.Printer
import com.zeny.desktop.core.facade.StatementAudience
import com.zeny.desktop.core.http.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** O documento que "Enviar à impressora do hotel" enfileira. */
sealed interface DocumentTarget {
    data class Registration(
        val reservationId: String,
    ) : DocumentTarget

    data class Confirmation(
        val reservationId: String,
    ) : DocumentTarget

    /** O extrato com a mesma audiência do PDF aberto. */
    data class Statement(
        val folioId: String,
        val audience: StatementAudience,
    ) : DocumentTarget
}

/** O que o envio usa do servidor: as impressoras e a operação do [DocumentTarget]. Erros vêm como `ApiError`. */
interface DocumentPrintSource {
    suspend fun printers(): List<Printer>

    /** Enfileira o documento na impressora; devolve o `printJobId`. */
    suspend fun send(
        target: DocumentTarget,
        printerId: String,
        intent: Intent,
    ): String
}

/** Uma impressora ativa na escolha: nome e tipo em pt-BR. */
data class PrinterOption(
    val id: String,
    val name: String,
    val label: String,
)

/**
 * "Enviar à impressora do hotel" de um documento aberto. Só existe com `printing.jobs.read` e ao menos uma
 * impressora ativa (a leitura que falha deixa a ação desabilitada, com o motivo). Uma [Intent] por intenção: repetir
 * depois de erro de rede reaproveita a chave; outra impressora ou novo envio depois do sucesso é outra intenção.
 */
class DocumentPrintState(
    private val source: DocumentPrintSource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val target: DocumentTarget,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val allowed = PRINTING_JOBS_READ in permissions
    private var intent: Intent? = null
    private var closed = false

    var options by mutableStateOf<List<PrinterOption>>(emptyList())
        private set
    var readFailure by mutableStateOf<String?>(null)
        private set
    var selectedId by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** A ação aparece: com a permissão e (uma impressora ativa ou a leitura falhou). */
    val visible: Boolean get() = allowed && (readFailure != null || options.isNotEmpty())

    val enabled: Boolean get() = visible && readFailure == null

    val disabledReason: String? get() = readFailure

    /** Lê as impressoras ativas; sem a permissão não chama o servidor. */
    fun start() {
        if (!allowed || closed) return
        ownScope.launch { reread() }
    }

    /** Relê as impressoras depois de uma leitura que falhou, sem reabrir o documento. */
    fun retry() {
        if (!allowed || closed || busy) return
        ownScope.launch { reread() }
    }

    fun choose(printerId: String) {
        if (busy || printerId == selectedId) return
        selectedId = printerId
        intent = null
        message = null
        error = null
    }

    fun send() {
        val printerId = selectedId ?: return
        if (!canSend(printerId)) return
        val name = options.first { it.id == printerId }.name
        val current = intent ?: Intent().also { intent = it }
        busy = true
        message = null
        error = null
        ownScope.launch {
            try {
                source.send(target, printerId, current)
                currentCoroutineContext().ensureActive()
                intent = null
                message = PrintingText.documentQueued(name)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                busy = false
            }
        }
    }

    private fun canSend(printerId: String) = enabled && !busy && !closed && options.any { it.id == printerId }

    fun close() {
        closed = true
        jobs.cancel()
    }

    private suspend fun fail(failure: ApiError) {
        // Resultado incerto (rede, 502/504, chave em uso) mantém a chave para repetir sem duplicar; uma resposta
        // guardada de 5xx também a mantém e pede para conferir a Fila; o resto encerra a tentativa.
        when (classifyWriteFailure(failure)) {
            WriteFailure.DEFINITIVE -> {
                error = failure.userMessage
                intent = null
            }

            WriteFailure.UNKNOWN -> {
                error = failure.userMessage
            }

            WriteFailure.UNKNOWN_STORED -> {
                error = PrintingText.SEND_UNCERTAIN
            }
        }
        val printerGone = failure is ApiError.Problem && failure.code in GONE_PRINTER
        if (printerGone) reread()
    }

    private suspend fun reread() {
        try {
            val active = source.printers().filter { it.active }
            currentCoroutineContext().ensureActive()
            options = active.map { PrinterOption(it.id, it.name, "${it.name} — ${PrintingText.kind(it.kind)}") }
            readFailure = null
            if (selectedId !in active.map { it.id }) {
                selectedId = null
                intent = null
            }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            readFailure = PrintingText.PRINTERS_UNAVAILABLE + " " + e.asApiError().userMessage
        }
    }

    override fun toString() = "DocumentPrintState(options=${options.size}, busy=$busy)"

    private companion object {
        val GONE_PRINTER = setOf("PRINTER_INACTIVE", "UNKNOWN_PRINTER")
    }
}
