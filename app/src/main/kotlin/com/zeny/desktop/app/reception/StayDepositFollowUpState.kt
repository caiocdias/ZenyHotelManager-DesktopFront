package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.CardAuthorizationText
import com.zeny.desktop.app.folio.CardText
import com.zeny.desktop.app.folio.PIX_POLL_MILLIS
import com.zeny.desktop.app.folio.TefCautionRun
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val PENDING = "PENDING"
private const val CLOSE_WARNING =
    "Escolha no simulador antes de fechar: fechar agora cancela a caução no terminal. " +
        "Para pedir outra, use \"Caução TEF\" na conta."

/** O que o diálogo diz quando o check-in ou o walk-in pediu a caução mas não há como acompanhá-la. */
internal const val DEPOSIT_REQUESTED_TEXT = "Caução pedida; confira na conta."

/**
 * O acompanhamento da caução integrada pedida junto com o check-in ou o walk-in. No Smart POS, lê a caução
 * ([authorizationId], da conta [folioId]) e a relê a cada [PIX_POLL_MILLIS], uma leitura por vez, enquanto `PENDING`,
 * mostrando a [situationText] e o [guidance] (E10). No TEF, passa a pré-autorização de [amount] no terminal da
 * estação e a reporta, como a "Caução TEF" da conta: [tef] leva o simulador e o resultado (E11). [close] para a
 * releitura e descarta a que está em voo; a operação TEF segue a regra do [TefCautionRun] (antes da escolha cancela
 * no simulador; com o reporte em voo, termina). Nada daqui repete o check-in. O `toString()` não leva terminal,
 * bandeira, final nem valor (ADR 0017).
 */
@Suppress("LongParameterList") // a conta, a caução, o modo, as portas e o valor da pré-autorização
class StayDepositFollowUpState(
    private val folioId: String,
    private val authorizationId: String,
    private val mode: StayDepositMode,
    private val authorizations: CardAuthorizationSource,
    private val desk: TefDesk?,
    scope: CoroutineScope,
    private val amount: Money,
    private val onNotice: (String) -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var started = false
    private var closed = false
    private var current by mutableStateOf<CardAuthorization?>(null)
    private var warning by mutableStateOf<String?>(null)

    /** Recado da operação TEF (reporte retido ou desfeito): fica no acompanhamento e vai ao aviso da recepção. */
    private fun notify(text: String) {
        warning = text
        onNotice(text)
    }

    /**
     * O aviso de fechar com o simulador à espera da escolha: a pré-autorização no terminal é cancelada e a caução
     * pedida fica sem passar; `null` fora desse momento.
     */
    val closeWarning: String? get() = CLOSE_WARNING.takeIf { tef?.prompt != null }

    /** A operação TEF; `null` no Smart POS e sem TEF na estação. */
    val tef: TefCautionRun? =
        desk?.takeIf { mode == StayDepositMode.TEF }?.let {
            TefCautionRun(it, scope, TefOperationKind.PRE_AUTHORIZATION, onFinished = {}, onNotice = ::notify)
        }

    /** A situação da caução lida (Smart POS); `null` antes da primeira leitura e no TEF. */
    val situationText: String? get() = current?.let(CardAuthorizationText::situation)

    /** O que fazer e o que se passa com o terminal (a tabela do [CardAuthorizationText]); vazio sem leitura. */
    val guidance: List<String> get() = current?.let(CardAuthorizationText::guidance).orEmpty()

    /** O aviso da última leitura que falhou, ou o do TEF sem terminal; some na primeira leitura que dá certo. */
    val notice: String? get() = warning

    /** Começa o acompanhamento; chamar de novo não repete nada. */
    fun start() {
        if (started || closed) return
        started = true
        when (mode) {
            StayDepositMode.SMART_POS -> poll()
            StayDepositMode.TEF -> startTef()
        }
    }

    /** O diálogo fechou: para a releitura e descarta a em voo; a operação TEF segue a regra do [TefCautionRun]. */
    fun close() {
        closed = true
        current = null
        jobs.cancel()
        tef?.close()
    }

    private fun startTef() {
        val run = tef ?: return
        val op = run.newOperation(amount)
        if (op == null) {
            warning = CardText.TEF_NO_TERMINAL
            return
        }
        val flow = checkNotNull(desk).flow
        run.begin(op, { flow.retryAuthorizationReport(authorizations, op.operationId) }) {
            flow.runPreAuthorization(authorizations, folioId, authorizationId, op)
        }
    }

    /** Lê já e relê a cada intervalo, enquanto a caução está `PENDING` (ou ainda não foi lida). */
    private fun poll() {
        ownScope.launch {
            var first = true
            while (!closed && stillPending()) {
                if (!first) delay(PIX_POLL_MILLIS)
                first = false
                val read =
                    try {
                        authorizations.get(folioId, authorizationId)
                    } catch (
                        // A falha só avisa; a próxima leitura tenta de novo.
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        if (!closed) warning = CardText.POLL_FAILED
                        null
                    }
                currentCoroutineContext().ensureActive()
                if (closed) return@launch
                if (read != null) {
                    warning = null
                    current = read
                }
            }
        }
    }

    /** Ainda não leu, ou a última leitura segue `PENDING`. */
    private fun stillPending() = current.let { it == null || it.status == PENDING }

    override fun toString(): String = "StayDepositFollowUpState(mode=$mode, closed=$closed)"
}
