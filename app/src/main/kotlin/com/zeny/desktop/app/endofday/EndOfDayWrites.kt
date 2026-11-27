package com.zeny.desktop.app.endofday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.approval.ApprovalPendingException
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.EndOfDayRefusal
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.endOfDayRefusalOf
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val ALREADY_CLOSED = "END_OF_DAY_ALREADY_CLOSED"
private val REREAD_AFTER_RESUME = setOf("END_OF_DAY_RUN_IN_PROGRESS", "END_OF_DAY_RUN_NOT_RESUMABLE")

/** O que a aba "Execuções" faz depois de uma escrita; a lista, o detalhe e o tópico ficam com ela. */
internal interface EndOfDayRunsHost {
    /** A execução disparada, como a resposta a trouxe: relê a lista e a abre no detalhe, sem relê-la. */
    fun showStarted(run: EndOfDayRun)

    /** A execução retomada, como a resposta a trouxe: na linha e no detalhe aberto, se não for mais velha. */
    fun showResumed(run: EndOfDayRun)

    /** Relê a lista e abre a execução [runId]. */
    fun openRun(runId: String)

    /** Relê a primeira página e abre a execução da [date], se ela estiver lá. */
    fun openRunOf(date: BusinessDate)

    /** Relê a execução [runId] (a linha e o detalhe aberto). */
    fun rereadRun(runId: String)
}

/**
 * O disparo ("Fechar o dia") e a retomada ("Retomar") da aba "Execuções":
 *
 * - [askStart] relê a data operacional e abre a confirmação com ela; [confirmStart] relê a data de novo e, se ainda é
 *   a mostrada, envia exatamente essa data; se mudou (aqui ou pelo tópico, em [onBusinessDate]), o diálogo fecha sem
 *   enviar e avisa a data nova;
 * - cada confirmação e cada clique em "Retomar" levam uma `Intent` nova; com uma escrita em voo ([busy]) nada sai de
 *   novo, nem abre outra confirmação; o `APPROVAL_REQUIRED` passa pelo [approval] (a repetição aprovada sai uma vez,
 *   com o token; o PIN recusado fica no diálogo dele e não dispara de novo; cancelar não envia nada);
 * - o estado depois da escrita vem da resposta e, se `RUNNING`, do tópico (pela aba), nunca de outro `POST`;
 * - o resultado desconhecido (`classifyWriteFailure`) avisa para conferir e relê a lista e a execução da data (no
 *   disparo) ou a execução (na retomada), sem reenviar;
 * - `END_OF_DAY_RUN_EXISTS` abre a execução do `runId` ou, sem ele, a da data; `END_OF_DAY_ALREADY_CLOSED` abre a
 *   execução da data; `END_OF_DAY_DATE_MISMATCH` mostra a data corrente e relê a data; `END_OF_DAY_RUN_IN_PROGRESS` e
 *   `END_OF_DAY_RUN_NOT_RESUMABLE` relêem a execução; toda recusa mostra a mensagem do catálogo.
 *
 * Sem [approval] (fora da casca), a ação corre sem aprovação e o `APPROVAL_REQUIRED` é uma recusa como as outras. As
 * mutações correm no [scope] da aba, na thread da UI.
 */
internal class EndOfDayWrites(
    private val source: EndOfDaySource,
    private val scope: CoroutineScope,
    private val approval: ApprovalCoordinator?,
    private val host: EndOfDayRunsHost,
) {
    /** A data operacional que a confirmação mostra e que vai ao servidor; nula com o diálogo fechado. */
    var confirming by mutableStateOf<BusinessDate?>(null)
        private set

    /** Há uma leitura da data para a confirmação ou uma escrita em voo. */
    var busy by mutableStateOf(false)
        private set

    /** O aviso da última escrita (a recusa, o resultado desconhecido ou a data que mudou). */
    var message by mutableStateOf<String?>(null)
        private set

    /** Conta as leituras da data: só a resposta da mais recente vale, e uma releitura velha não fecha a confirmação. */
    private var dateReads = 0

    fun askStart() {
        if (busy || confirming != null) return
        busy = true
        message = null
        scope.launch {
            try {
                confirming = businessDate() ?: return@launch
            } finally {
                busy = false
            }
        }
    }

    fun cancelStart() {
        confirming = null
    }

    fun confirmStart() {
        val date = confirming ?: return
        if (busy) return
        confirming = null
        busy = true
        message = null
        scope.launch {
            try {
                start(date)
            } finally {
                busy = false
            }
        }
    }

    fun resume(runId: String) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try {
                write({ source.resume(runId, Intent()) }) { onResumeFailure(it, runId) }?.let(host::showResumed)
            } finally {
                busy = false
            }
        }
    }

    /** A data operacional relida pela aba: com a confirmação aberta numa data outra, fecha sem enviar e avisa. */
    fun onBusinessDate(date: BusinessDate) {
        val shown = confirming ?: return
        if (date == shown) return
        confirming = null
        message = EndOfDayText.dateChanged(date)
    }

    /** Relê a data operacional (a cada evento do tópico); a falha e a resposta superada não mudam nada. */
    fun refreshBusinessDate() {
        val read = ++dateReads
        scope.launch {
            try {
                val date = source.businessDay().date
                if (read == dateReads) onBusinessDate(date)
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    private suspend fun start(date: BusinessDate) {
        val current = businessDate() ?: return
        if (current == date) {
            write({ source.start(date, Intent()) }) { onStartFailure(it, date) }?.let(host::showStarted)
        } else {
            message = EndOfDayText.dateChanged(current)
        }
    }

    /**
     * Roda a escrita pelo coordenador e devolve a execução da resposta, ou `null` se a aprovação foi cancelada ou a
     * escrita falhou (a falha vai ao [onFailure]; a aprovação pendente é uma falha daqui, sem nada enviado).
     */
    private suspend fun write(
        action: () -> ApprovableAction<EndOfDayRun>,
        onFailure: (ApiError) -> Unit,
    ): EndOfDayRun? =
        try {
            val prepared = action()
            val response = if (approval == null) prepared.run(null) else approval.run(prepared)
            currentCoroutineContext().ensureActive()
            response?.value
        } catch (e: ApprovalPendingException) {
            currentCoroutineContext().ensureActive()
            message = e.message
            null
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            onFailure(e as? ApiError ?: ApiError.Network(e))
            null
        }

    private fun onStartFailure(
        error: ApiError,
        date: BusinessDate,
    ) {
        if (classifyWriteFailure(error) != WriteFailure.DEFINITIVE) {
            message = EndOfDayText.UNCONFIRMED
            host.openRunOf(date)
            return
        }
        message = error.userMessage
        val refusal = endOfDayRefusalOf(error)
        if (refusal is EndOfDayRefusal.RunExists) {
            refusal.runId?.let(host::openRun) ?: host.openRunOf(date)
        } else if ((error as? ApiError.Problem)?.code == ALREADY_CLOSED) {
            host.openRunOf(date)
        } else if (refusal is EndOfDayRefusal.DateMismatch) {
            message = EndOfDayText.dateMismatch(error.userMessage, refusal.currentBusinessDate)
            refreshBusinessDate()
        }
    }

    private fun onResumeFailure(
        error: ApiError,
        runId: String,
    ) {
        if (classifyWriteFailure(error) != WriteFailure.DEFINITIVE) {
            message = EndOfDayText.UNCONFIRMED
            host.rereadRun(runId)
            return
        }
        message = error.userMessage
        if ((error as? ApiError.Problem)?.code in REREAD_AFTER_RESUME) host.rereadRun(runId)
    }

    /** A data operacional relida agora; a falha vira o aviso e devolve `null` (nada é enviado). */
    private suspend fun businessDate(): BusinessDate? =
        try {
            dateReads++
            source.businessDay().date.also { currentCoroutineContext().ensureActive() }
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = (e as? ApiError ?: ApiError.Network(e)).userMessage
            null
        }
}
