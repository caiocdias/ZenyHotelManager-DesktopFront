package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.folio.CardAuthorizationText
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.FolioWrite
import com.zeny.desktop.app.folio.PIX_POLL_MILLIS
import com.zeny.desktop.app.folio.PaymentRow
import com.zeny.desktop.app.folio.ProviderRefundState
import com.zeny.desktop.app.folio.TefCautionRun
import com.zeny.desktop.app.folio.WriteOutcome
import com.zeny.desktop.app.folio.paymentRowOf
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundRequestStatuses
import com.zeny.desktop.core.facade.SettlementCapture
import com.zeny.desktop.core.facade.SettlementFolio
import com.zeny.desktop.core.facade.SettlementRelease
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val RECEIVE = "billing.payments.receive"
private const val CONFLICT = 409
private const val LATE_ALREADY_POSTED = "LATE_CHECK_OUT_ALREADY_POSTED"
private const val RECORDED = "RECORDED"
private const val SMART_POS = "SMART_POS"
private const val TEF = "TEF"
private const val SERVER_RELEASE = "SERVER_RELEASE"
private const val TERMINAL_RELEASE = "TERMINAL_RELEASE"
private val MOVING_AUTHORIZATIONS = setOf("PENDING", "AUTHORIZED")

/** O acerto de uma conta, como o servidor mandou: os itens e o que resta (nulo quando zero). O id nunca aparece. */
data class SettlementLine(
    val folioId: String,
    val number: String,
    val items: List<SettlementItem>,
    val remaining: String?,
)

/** Um item do acerto: o texto da linha e se ainda segura "Concluir check-out". Nenhum dado do cartão. */
sealed interface SettlementItem {
    val text: String
    val pending: Boolean

    /** Uma captura; [failed] quando ela foi recusada ou venceu ("Acertar de novo"). */
    data class Capture(
        val cardAuthorizationRequestId: String,
        val receiptRequestId: String,
        val folioId: String,
        val mode: String,
        val amount: Money,
        override val text: String,
        override val pending: Boolean,
        val failed: Boolean = false,
    ) : SettlementItem

    /** Uma liberação (pelo servidor ou no terminal TEF). */
    data class Release(
        val cardAuthorizationRequestId: String,
        val folioId: String,
        val mode: String,
        val action: String,
        override val text: String,
        override val pending: Boolean,
    ) : SettlementItem

    /** A devolução sugerida: só o texto; não segura "Concluir". */
    data class Suggestion(
        val folioId: String,
        val paymentId: String,
        val amount: Money,
        override val text: String,
    ) : SettlementItem {
        override val pending: Boolean get() = false
    }
}

/** O que o assistente de check-out dá ao acerto. */
internal class SettlementHooks(
    /** O assistente está conferido e parado (nenhuma leitura, diálogo ou check-out em curso). */
    val ready: () -> Boolean,
    /** O late do assistente agora (o da intenção nova). */
    val fee: () -> Money?,
    /** O acerto foi feito com este late. */
    val settled: (Money?) -> Unit,
    /** A recusa definitiva do acerto, com o `code` e o texto do catálogo. */
    val refused: (code: String, message: String?) -> Unit,
    /** "Abrir turno": fecha o assistente e abre o turno; nulo sem o atalho. */
    val openShift: (() -> Unit)?,
)

/**
 * O passo do acerto da caução no assistente de check-out, criado uma vez por abertura quando a conferência detecta
 * caução integrada `PENDING`/`AUTHORIZED` ou Pix `RECORDED` (ADR 0019); as releituras do assistente não o recriam.
 *
 * O acerto ([settle]) passa pelo `FolioWrite`: uma `Idempotency-Key` por intenção, a mesma (com o late guardado)
 * enquanto o resultado é desconhecido; resposta definitiva (feito, `IN_PROGRESS`, late já lançado ou recusa) faz a
 * próxima nascer com chave nova. O front não calcula nada: as linhas são as do servidor. Os itens pendentes são
 * relidos a cada [PIX_POLL_MILLIS], uma leitura por vez, só com o assistente aberto; a captura pelo pedido de
 * recebimento (`RECORDED`, ou recusada/vencida pelo `card.chargeStatus`), a liberação pela caução. [done] libera
 * "Concluir check-out" quando nenhum item conhecido está pendente. Nenhum dado do cartão é guardado.
 */
@Suppress("TooManyFunctions") // acerto, repetição, releitura e as saídas
class DepositSettlementState internal constructor(
    private val source: CheckOutSource,
    private val wiring: FolioWiring,
    scope: CoroutineScope,
    private val reservationId: String,
    private val hooks: SettlementHooks,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write =
        FolioWrite(
            ownScope,
            DepositSettlementText.UNCONFIRMED,
            DepositSettlementText.SERVER_UNCONFIRMED,
            hooks.openShift,
            ::refused,
        )
    private var closed = false
    private var polling: Job? = null

    /** O late da intenção em curso (o que foi enviado quando ela nasceu). */
    private var sentFee: Money? = null

    /** A tentativa em curso é o "Repetir": um segundo late já lançado não oferece "Repetir" de novo. */
    private var retrying = false
    private var posted by mutableStateOf<Money?>(null)
    private var settled by mutableStateOf(false)

    /** Uma devolução pedida ou feita depois do acerto: o acerto relido vale ("Acertar de novo"). */
    private var stale by mutableStateOf(false)

    /** Os recebimentos das contas com sugestão, lidos depois do acerto, por `<conta>/<pagamento>`. */
    private var payments: Map<String, PaymentRow> = emptyMap()

    /** As devoluções pedidas pelas sugestões que ainda aguardam o provedor, por `<conta>/<pagamento>`. */
    private var awaitingRefunds by mutableStateOf<Map<String, AwaitingRefund>>(emptyMap())

    /** A chave `<conta>/<pagamento>` do diálogo aberto: ele mesmo relê o pedido dele. */
    private var openRefundKey: String? = null
    private val terminal = DepositSettlementTerminal(wiring, ownScope, { closed }, ::notify)

    private val canReceive = RECEIVE in wiring.permissions

    /** O aviso fixo antes do acerto. */
    val warning: String = DepositSettlementText.WARNING

    /** As contas do último acerto feito. */
    var lines by mutableStateOf<List<SettlementLine>>(emptyList())
        private set

    /** Uma linha por tipo de pedido citado no `DEPOSIT_SETTLEMENT_IN_PROGRESS`; nulo fora dele. */
    var waiting by mutableStateOf<List<String>?>(null)
        private set

    /** O aviso da última ação TEF ou da devolução que não pôde seguir; nulo sem ele. */
    var note by mutableStateOf<String?>(null)
        private set

    /** O diálogo "Devolver pelo provedor" aberto por uma sugestão; nulo sem ele. */
    var refundDialog by mutableStateOf<ProviderRefundState?>(null)
        private set

    /** O TEF está disponível nesta estação: a captura e a liberação do terminal têm ação. */
    val tefAvailable: Boolean get() = terminal.available

    val busy: Boolean get() = write.busy

    val unconfirmed: Boolean get() = write.unconfirmed

    val closeOnly: Boolean get() = write.closeOnly

    val message: String? get() = write.message

    val offersOpenShift: Boolean get() = write.offersOpenShift

    /** O acerto em voo ou com resultado desconhecido: a caixa do late trava. */
    internal val sending: Boolean get() = write.busy || write.unconfirmed || write.closeOnly

    /** "A saída tardia já foi lançada: <valor>."; nulo sem late já lançado a repetir. */
    val postedFee: String? get() = posted?.let(CheckOutText::latePosted)

    /** "Repetir com <valor>", enquanto [postedFee] é mostrado. */
    val retryLabel: String? get() = posted?.let(CheckOutText::retry)

    /** Acertado, sem aguardando, sem captura nem liberação conhecida pendente e sem devolução aguardando o provedor. */
    val done: Boolean
        get() =
            settled && !sending && waiting == null && awaitingRefunds.isEmpty() &&
                lines.none { line -> line.items.any { it.pending } }

    /** Por que "Concluir" está bloqueado pelo acerto; nulo com ele feito. */
    val blockedReason: String?
        get() =
            when {
                done -> {
                    null
                }

                !canReceive -> {
                    DepositSettlementText.ASK_RECEIVER
                }

                settled && !tefAvailable &&
                    lines.any { line -> line.items.any { it.pending && terminal.isTerminalItem(it) } } -> {
                    DepositSettlementText.TEF_ONLY
                }

                settled && waiting == null && !failed() -> {
                    DepositSettlementText.WAIT_CONFIRMATION
                }

                else -> {
                    DepositSettlementText.SETTLE_FIRST
                }
            }

    /** O botão do acerto: o primeiro, a repetição do resultado desconhecido ou "Acertar de novo". */
    val settleLabel: String
        get() =
            when {
                write.unconfirmed -> DepositSettlementText.RETRY
                settled || waiting != null -> DepositSettlementText.SETTLE_AGAIN
                else -> DepositSettlementText.SETTLE
            }

    /** O acerto pode ser enviado: ainda não feito, aguardando, com captura recusada ou com o resultado desconhecido. */
    val canSettle: Boolean
        get() = writable() && posted == null && (write.unconfirmed || !settled || waiting != null || failed() || stale)

    /** Envia o acerto com o late do assistente (ou repete a intenção em curso, com o late guardado nela). */
    fun settle() {
        if (!canSettle) return
        send(if (write.unconfirmed) sentFee else hooks.fee())
    }

    /** "Repetir com <valor>": o acerto com o late que o servidor já lançou (zero, sem late), numa intenção nova. */
    fun retryWithPostedFee() {
        val fee = posted ?: return
        if (!writable() || write.unconfirmed) return
        retrying = true
        send(fee.takeIf { it.amount.signum() != 0 })
    }

    /** "Abrir turno" depois do `CASHIER_SHIFT_REQUIRED`. */
    fun openShift() {
        if (offersOpenShift) hooks.openShift?.invoke()
    }

    /** A captura TEF do [item] no terminal da estação (ADR 0017); sem o TEF, nada é chamado. */
    fun captureOnTerminal(item: SettlementItem.Capture) {
        if (canReceive) terminal.capture(item)
    }

    /** O botão do terminal vale para o [item]: o TEF da estação, o item pendente e sem operação em curso. */
    fun canActOnTerminal(item: SettlementItem): Boolean = canReceive && terminal.canStart(item)

    /** A liberação `TERMINAL_RELEASE` do [item] no terminal da estação; sem o TEF, nada é chamado. */
    fun releaseOnTerminal(item: SettlementItem.Release) {
        if (canReceive) terminal.release(item)
    }

    /** A operação do [item] no terminal (o simulador, o reporte e o resultado); nula antes dela. */
    fun terminalRun(item: SettlementItem): TefCautionRun? = terminal.run(item)

    /**
     * "Devolver pelo provedor" para a sugestão [item]: abre o diálogo da E04 com o recebimento e o valor dela. Sem a
     * porta, com outro diálogo aberto, com a devolução dela já pedida e aguardando o provedor ou com o recebimento
     * fora da lista da conta, nada abre (os dois últimos dizem por quê).
     */
    fun refund(item: SettlementItem.Suggestion): ProviderRefundState? {
        val port = wiring.refunds?.takeIf { canReceive && !closed && refundDialog == null } ?: return null
        val key = "${item.folioId}/${item.paymentId}"
        val row = payments[key]?.takeIf { key !in awaitingRefunds }
        note =
            when {
                key in awaitingRefunds -> DepositSettlementText.REFUND_AWAITING
                row == null -> DepositSettlementText.PAYMENT_NOT_FOUND
                else -> null
            }
        return row?.let {
            ProviderRefundState(
                port,
                ownScope,
                item.folioId,
                it,
                wiring.approveProviderRefund,
                hooks.openShift,
                ::refundSettled,
                ::closeRefund,
                suggested = item.amount,
                onRequest = { request -> tracked(key, item.folioId, request) },
            ).also { dialog ->
                openRefundKey = key
                refundDialog = dialog
            }
        }
    }

    /** "Voltar" ou "Fechar" do diálogo da devolução; o pedido feito (ou incerto) deixa "Acertar de novo". */
    fun closeRefund() {
        val form = refundDialog ?: return
        if (form.busy) return
        val moved = form.requested || form.unconfirmed || form.closeOnly
        form.close()
        refundDialog = null
        openRefundKey = null
        if (moved) stale = true
        if (awaitingRefunds.isNotEmpty()) poll()
    }

    internal fun close() {
        closed = true
        terminal.close()
        refundDialog?.close()
        refundDialog = null
        write.close()
        jobs.cancel()
    }

    private fun writable(): Boolean = canReceive && !closed && write.canSend && hooks.ready()

    private fun failed(): Boolean = lines.any { line -> line.items.any { it is SettlementItem.Capture && it.failed } }

    private fun notify(text: String?) {
        note = text
    }

    /** O pedido de devolução da sugestão [key], como o diálogo ou a releitura o viu: só `AWAITING_REFUND` segura. */
    private fun tracked(
        key: String,
        folioId: String,
        request: RefundRequest,
    ) {
        if (closed) return
        awaitingRefunds =
            if (request.status == RefundRequestStatuses.AWAITING_REFUND) {
                awaitingRefunds + (key to AwaitingRefund(folioId, request.id))
            } else {
                awaitingRefunds - key
            }
    }

    /** A devolução chegou a `RECORDED` ou `FAILED`: o acerto é relido, com chave nova e o mesmo late. */
    private fun refundSettled() {
        stale = true
        settle()
    }

    private fun send(fee: Money?) {
        sentFee = fee
        posted = null
        stale = false
        write.send({ WriteOutcome.Done(source.settleDeposit(reservationId, fee, it)) }, ::answered)
    }

    private fun answered(result: DepositSettlementResult) {
        val wasRetry = retrying
        retrying = false
        when (result) {
            is DepositSettlementResult.Settled -> {
                waiting = null
                settled = true
                lines = result.folios.map(::lineOf)
                loadPayments(result)
                hooks.settled(sentFee)
                poll()
            }

            is DepositSettlementResult.InProgress -> {
                waiting =
                    DepositSettlementText.waiting(
                        result.cardAuthorizationRequestIds.size,
                        result.receiptRequestIds.size,
                        result.refundRequestIds.size,
                    )
            }

            is DepositSettlementResult.LateAlreadyPosted -> {
                if (wasRetry) {
                    write.message = ErrorCatalog.userMessage(CONFLICT, LATE_ALREADY_POSTED, null)
                } else {
                    posted = result.postedFee
                }
            }
        }
    }

    /** Lê os recebimentos das contas com sugestão, para o diálogo da devolução; a falha deixa a linha dizendo. */
    private fun loadPayments(result: DepositSettlementResult.Settled) {
        val port = wiring.payments ?: return
        val folios = result.folios.filter { it.refundSuggestions.isNotEmpty() }.map { it.folioId }
        if (folios.isEmpty() || wiring.refunds == null) return
        ownScope.launch {
            val read = mutableMapOf<String, PaymentRow>()
            for (folioId in folios) {
                try {
                    port.payments(folioId).forEach { read["$folioId/${it.id}"] = paymentRowOf(it) }
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                }
            }
            if (!closed) payments = read
        }
    }

    private fun refused(code: String) {
        retrying = false
        hooks.refused(code, write.message)
    }

    private fun lineOf(folio: SettlementFolio) =
        SettlementLine(
            folioId = folio.folioId,
            number = folio.number,
            items =
                folio.captures.map { captureOf(folio.folioId, it) } +
                    folio.releases.map { releaseOf(folio.folioId, it) } +
                    folio.refundSuggestions.map {
                        SettlementItem.Suggestion(
                            folio.folioId,
                            it.paymentId,
                            it.amount,
                            DepositSettlementText.suggestion(it.amount),
                        )
                    },
            remaining = folio.remaining.takeIf { it.amount.signum() != 0 }?.let(DepositSettlementText::remaining),
        )

    private fun captureOf(
        folioId: String,
        capture: SettlementCapture,
    ): SettlementItem.Capture {
        val label = DepositSettlementText.captureLabel(capture.mode, capture.amount)
        val situation =
            when (capture.mode) {
                SMART_POS -> DepositSettlementText.CAPTURE_SENT
                TEF -> DepositSettlementText.CAPTURE_TERMINAL
                else -> null
            }
        return SettlementItem.Capture(
            capture.cardAuthorizationRequestId,
            capture.receiptRequestId,
            folioId,
            capture.mode,
            capture.amount,
            situation?.let { DepositSettlementText.line(label, it) } ?: DepositSettlementText.unknown(label),
            pending = situation != null,
        )
    }

    private fun releaseOf(
        folioId: String,
        release: SettlementRelease,
    ): SettlementItem.Release {
        val label = DepositSettlementText.releaseLabel(release.mode, release.action)
        val situation =
            when {
                release.mode != SMART_POS && release.mode != TEF -> null
                release.action == SERVER_RELEASE -> DepositSettlementText.RELEASE_SENT
                release.action == TERMINAL_RELEASE -> DepositSettlementText.RELEASE_TERMINAL
                else -> null
            }
        return SettlementItem.Release(
            release.cardAuthorizationRequestId,
            folioId,
            release.mode,
            release.action,
            situation?.let { DepositSettlementText.line(label, it) } ?: DepositSettlementText.unknown(label),
            pending = situation != null,
        )
    }

    /** Relê os itens pendentes a cada intervalo, uma leitura por vez, com pendente e o assistente aberto. */
    private fun poll() {
        polling?.cancel()
        polling =
            ownScope.launch {
                while (!closed && (anyPending() || polledRefunds().isNotEmpty())) {
                    delay(PIX_POLL_MILLIS)
                    reread()
                    if (rereadRefunds()) refundSettled()
                }
            }
    }

    private suspend fun reread() {
        val current = lines
        val fresh = current.map { line -> line.copy(items = line.items.map { if (it.pending) refreshed(it) else it }) }
        currentCoroutineContext().ensureActive()
        if (!closed && lines === current) lines = fresh
    }

    private fun anyPending(): Boolean = lines.any { line -> line.items.any { it.pending } }

    /** As devoluções aguardando que não estão no diálogo aberto (o diálogo relê a dele). */
    private fun polledRefunds(): Map<String, AwaitingRefund> = awaitingRefunds.filterKeys { it != openRefundKey }

    /** Relê as devoluções aguardando fora do diálogo; verdadeiro se alguma chegou a `RECORDED` ou `FAILED`. */
    private suspend fun rereadRefunds(): Boolean {
        val port = wiring.refunds ?: return false
        var finished = false
        for ((key, awaiting) in polledRefunds()) {
            val read =
                try {
                    port.get(awaiting.folioId, awaiting.refundRequestId)
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            currentCoroutineContext().ensureActive()
            if (closed || read == null || key !in awaitingRefunds) continue
            tracked(key, awaiting.folioId, read)
            finished = finished || read.status == RefundRequestStatuses.RECORDED ||
                read.status == RefundRequestStatuses.FAILED
        }
        return finished
    }

    /** O item relido; a leitura que falha o deixa como estava, e a próxima tenta de novo. */
    private suspend fun refreshed(item: SettlementItem): SettlementItem =
        try {
            when (item) {
                is SettlementItem.Capture -> captureRead(item)
                is SettlementItem.Release -> releaseRead(item)
                is SettlementItem.Suggestion -> item
            }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            item
        }

    private suspend fun captureRead(item: SettlementItem.Capture): SettlementItem {
        val port = wiring.receipts ?: return item
        val request = port.get(item.folioId, item.receiptRequestId)
        val label = DepositSettlementText.captureLabel(item.mode, item.amount)
        return when {
            request.status == RECORDED -> {
                item.copy(
                    text = DepositSettlementText.line(label, DepositSettlementText.CAPTURE_RECORDED),
                    pending = false,
                )
            }

            CardAuthorizationText.captureFailed(request.card?.chargeStatus) -> {
                item.copy(
                    text = DepositSettlementText.line(label, DepositSettlementText.CAPTURE_FAILED),
                    pending = false,
                    failed = true,
                )
            }

            else -> {
                item
            }
        }
    }

    private suspend fun releaseRead(item: SettlementItem.Release): SettlementItem {
        val port = wiring.cardAuthorizations ?: return item
        val authorization = port.get(item.folioId, item.cardAuthorizationRequestId)
        val label = DepositSettlementText.releaseLabel(item.mode, item.action)
        val situation = CardAuthorizationText.situation(authorization) + "."
        return item
            .takeIf { authorization.status in MOVING_AUTHORIZATIONS }
            ?: item.copy(text = DepositSettlementText.line(label, situation), pending = false)
    }

    /** Uma devolução pedida por sugestão e ainda aguardando o provedor: a conta e o pedido. */
    private data class AwaitingRefund(
        val folioId: String,
        val refundRequestId: String,
    )

    override fun toString(): String =
        "DepositSettlementState(lines=${lines.size}, done=$done, busy=$busy, unconfirmed=$unconfirmed)"
}
