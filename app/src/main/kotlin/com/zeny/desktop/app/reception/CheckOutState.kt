package com.zeny.desktop.app.reception

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.folio.FolioSource
import com.zeny.desktop.app.folio.FolioText
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.FolioWrite
import com.zeny.desktop.app.folio.FolioWriteForm
import com.zeny.desktop.app.folio.PaymentFormState
import com.zeny.desktop.app.folio.PaymentSource
import com.zeny.desktop.app.folio.WriteOutcome
import com.zeny.desktop.app.folio.isCapturable
import com.zeny.desktop.app.folio.isCapturableStatus
import com.zeny.desktop.app.folio.moneyOrNull
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.FolioDue
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.CardPreAuthorizationResponse
import com.zeny.desktop.sdk.model.PaymentResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val RECEIVE = "billing.payments.receive"
private const val LATE_NOT_OFFERED = "EARLY_LATE_NOT_OFFERED"
private const val CONFLICT = 409
private const val LATE_ALREADY_POSTED = "LATE_CHECK_OUT_ALREADY_POSTED"
private const val PIX = "PIX"

/** As cauções integradas que pedem o acerto antes do check-out (ADR 0019). */
private val SETTLEABLE_AUTHORIZATIONS = setOf("PENDING", "AUTHORIZED")

/** A reserva já saiu (outra recepção fez o check-out) ou sumiu: o assistente fecha e o painel é relido. */
private val RESERVATION_GONE = setOf("RESERVATION_TRANSITION_NOT_ALLOWED", "RESERVATION_NOT_FOUND")

/** O que falta para sair, numa conta da reserva; o [folioId] serve às ações e nunca aparece. */
sealed interface CheckOutPending {
    val number: String
    val text: String
    val folioId: String

    /** A conta com saldo diferente de zero: "Falta receber <valor>" ou "Conta credora: <valor> a devolver". */
    data class Balance(
        override val number: String,
        override val text: String,
        override val folioId: String,
    ) : CheckOutPending

    /** Uma caução ainda capturável na conta. */
    data class PreAuthorization(
        override val number: String,
        override val text: String,
        override val folioId: String,
    ) : CheckOutPending
}

/**
 * Uma conta do saldo devido (`409 FOLIO_BALANCE_NOT_ZERO`), como o servidor a mandou: o número, o texto e, quando
 * "Receber" vale para ela, o rótulo do botão com o devido. O [folioId] nunca aparece.
 */
data class CheckOutDueLine(
    val folioId: String,
    val number: String,
    val text: String,
    val receive: String?,
)

/** A última conferência: o saldo de cada conta, uma pendência por caução capturável e se há o que acertar. */
private class PendingRead(
    val balances: List<FolioDue>,
    val preAuthorizations: List<CheckOutPending.PreAuthorization>,
    val settle: Boolean,
)

/**
 * O assistente de check-out da reserva [reservationId]. O [reload] confere o que falta (as contas da reserva e as
 * cauções de cada uma, pelas portas do [folios]) e lê a cotação do late; o front não calcula nada: saldo, devido,
 * total e late são os do servidor. Sem o [folios] ou sem a porta dos pagamentos, não lê pendências ([unreadable]) e
 * ainda conclui (o servidor confere os saldos e libera as cauções). A falha da conferência ([error]) e a caução
 * capturável ([blocked]) bloqueiam "Concluir check-out"; a falha da cotação, não.
 *
 * O check-out ([conclude]) passa pelo `FolioWrite`: uma `Idempotency-Key` por intenção, a mesma enquanto o resultado
 * é desconhecido (a caixa do late trava, e a repetição reenvia o valor guardado quando a intenção nasceu). O saldo
 * devido é resposta definitiva: o [due] mostra o devido por conta e cada conta devedora oferece "Receber", que abre o
 * recebimento ([payment]) com o devido sugerido. Depois de receber, o assistente relê, a conta mostra
 * "Recebido. Conclua o check-out." ([dueReceived]) e, se o devido incluía o late, a caixa trava ligada, até a próxima
 * resposta do check-out. [onClosed] é a única saída para o painel: o aviso e se o painel e o detalhe são relidos.
 * Depois dela (ou de [close]), nenhuma resposta tardia muda o estado.
 *
 * Com a porta das cauções integradas ou a dos pedidos de recebimento, a conferência também lê (todas as páginas, por
 * conta) se há caução `PENDING`/`AUTHORIZED` ou Pix `RECORDED`; havendo, nasce uma vez o [settlement], e "Concluir"
 * espera o acerto feito. O late do acerto feito trava a caixa e é o que o check-out envia.
 */
@Suppress("TooManyFunctions") // leitura, late, check-out, recebimento do devido e as saídas
class CheckOutState(
    private val source: CheckOutSource,
    private val folios: FolioWiring?,
    scope: CoroutineScope,
    private val reservationId: String,
    private val onClosed: (notice: String?, reloadPanel: Boolean) -> Unit,
) : FolioWriteForm {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val write =
        FolioWrite(ownScope, CheckOutText.UNCONFIRMED, CheckOutText.SERVER_UNCONFIRMED, null, ::refused)

    private var closed by mutableStateOf(false)
    private var generation = 0
    private var readingPending by mutableStateOf(false)
    private var readingQuote by mutableStateOf(false)
    private var read by mutableStateOf<PendingRead?>(null)
    private var charge by mutableStateOf(false)

    /** O late da intenção em curso (o que foi enviado quando ela nasceu). */
    private var sentFee: Money? = null

    /** O late enviado no check-out que devolveu o [due]. */
    private var dueFee: Money? = null

    /** O late que o devido recebido incluía: a caixa fica ligada com ele até a próxima resposta do check-out. */
    private var heldFee by mutableStateOf<Money?>(null)

    /** O late que o acerto lançou (nulo sem late): vale, com [settled], até o assistente fechar. */
    private var settledFee by mutableStateOf<Money?>(null)

    /** Houve um acerto feito nesta abertura: o check-out envia exatamente o [settledFee]. */
    private var settled by mutableStateOf(false)

    /** O late que o servidor já lançou (`LATE_CHECK_OUT_ALREADY_POSTED`), enquanto "Repetir" é oferecido. */
    private var postedFee by mutableStateOf<Money?>(null)

    /** A tentativa em curso é o "Repetir": um segundo late já lançado não oferece "Repetir" de novo. */
    private var retrying = false

    private val payments: PaymentSource? = folios?.payments
    private val canReceive = folios != null && RECEIVE in folios.permissions && payments != null

    /** Com a porta das cauções integradas ou a dos pedidos de recebimento, a conferência detecta o que acertar. */
    private val detects = folios != null && (folios.cardAuthorizations != null || folios.receipts != null)

    /** O passo do acerto: criado uma vez por abertura, quando a conferência detecta o que acertar; nunca trocado. */
    var settlement by mutableStateOf<DepositSettlementState?>(null)
        private set

    /** Sem o [folios] ou sem a porta dos pagamentos, o assistente não lê as pendências e diz isso. */
    val unreadable: String? = CheckOutText.UNREADABLE.takeIf { payments == null }

    /** A primeira conferência terminou (bem ou mal). */
    var loaded by mutableStateOf(false)
        private set

    /** A conferência falhou: "Concluir" fica bloqueado até a releitura ("Tentar de novo"). */
    var error by mutableStateOf<String?>(null)
        private set

    /** O late check-out oferecido; nulo sem oferta ou com a leitura falhando. */
    var quote by mutableStateOf<LateCheckOutQuote?>(null)
        private set

    /** O saldo devido da última resposta do check-out, só com as contas de saldo diferente de zero. */
    var due by mutableStateOf<CheckOutResult.BalanceDue?>(null)
        private set

    /** As contas com o devido recebido desde a última resposta do check-out. */
    var dueReceived by mutableStateOf<Set<String>>(emptySet())
        private set

    /** O recebimento do devido aberto (um diálogo por vez). */
    var payment by mutableStateOf<PaymentFormState?>(null)
        private set

    /** O aviso do último recebimento (com o troco do servidor). */
    var notice by mutableStateOf<String?>(null)
        private set

    /** O que falta, na ordem: os saldos e depois as cauções capturáveis. */
    val pending: List<CheckOutPending>
        get() {
            val last = read ?: return emptyList()
            val balances =
                last.balances.filter { it.balance.amount.signum() != 0 }.map {
                    CheckOutPending.Balance(it.number, balanceText(it), it.folioId)
                }
            return balances + last.preAuthorizations
        }

    /** Por que "Concluir" está bloqueado pela caução capturável. */
    val blocked: String?
        get() = CheckOutText.CAPTURE_FIRST.takeIf { read?.preAuthorizations?.isNotEmpty() == true }

    /** A caixa do late está travada: em voo, resultado desconhecido, fechado, com o late do devido ou do acerto. */
    val lateLocked: Boolean
        get() = write.locked || heldFee != null || settled || settlement?.sending == true

    /** "A saída tardia já foi lançada: <valor>."; nulo sem late já lançado a repetir. */
    val latePosted: String? get() = postedFee?.let(CheckOutText::latePosted)

    /** "Repetir com <valor>", enquanto [latePosted] é mostrado. */
    val retryLabel: String? get() = postedFee?.let(CheckOutText::retry)

    /** "Cobrar o late check-out": só liga com o late oferecido; mudar sem trava é outra intenção. */
    var chargeLate: Boolean
        get() = charge
        set(value) {
            val offered = !value || quote != null
            if (lateLocked || value == charge || !offered) return
            charge = value
            write.edited()
        }

    /** O late oferecido: "Late check-out até <HH:mm>: <valor>". */
    val lateOffer: String? get() = quote?.let(CheckOutText::lateOffer)

    /** A linha do late que o check-out vai lançar, acima do total; só com a caixa ligada. */
    val lateLine: String? get() = lateFee()?.let(CheckOutText::lateLine)

    /** As contas do [due], cada uma com o texto e, quando vale, "Receber <devido>". */
    val dueLines: List<CheckOutDueLine>
        get() =
            due?.folios.orEmpty().map {
                val received = it.folioId in dueReceived
                val receivable = canReceive && !received && it.balance.amount.signum() > 0
                CheckOutDueLine(
                    folioId = it.folioId,
                    number = it.number,
                    text = if (received) CheckOutText.DUE_RECEIVED else CheckOutText.balance(it.balance),
                    receive = it.balance.takeIf { receivable }?.let(CheckOutText::receive),
                )
            }

    /** O total devido que o servidor mandou. */
    val dueTotal: String? get() = due?.total?.let(CheckOutText::total)

    /** "Concluir check-out": conferido sem falha, sem caução capturável, sem leitura nem diálogo, acerto feito. */
    val canConclude: Boolean
        get() = idle() && write.canSend && blocked == null && settlement?.done != false

    /** Conferido sem falha, sem leitura nem diálogo em curso. */
    private fun idle(): Boolean =
        !closed && payment == null && loaded && !readingPending && !readingQuote && error == null

    /** O check-out ou o acerto em voo: "Fechar" espera a resposta. */
    override val busy: Boolean get() = write.busy || settlement?.busy == true

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    override val canConfirm: Boolean get() = canConclude

    override val closesOnEscape: Boolean
        get() = write.closesOnEscape && payment == null && settlement?.sending != true

    override fun confirm() = conclude()

    /** Relê as contas, as cauções e a cotação; a leitura anterior em voo é descartada. */
    fun reload() {
        if (closed) return
        val mine = ++generation
        readQuote(mine)
        readPending(mine)
    }

    /** "Abrir conta": nunca com o check-out em voo nem com o resultado desconhecido. */
    val openFolioEnabled: Boolean get() = !write.busy && !write.unconfirmed

    /** "Receber" abriria o recebimento: o critério do [receiveDue] (sem envio em voo nem resultado desconhecido). */
    val receiveEnabled: Boolean get() = canOpenPayment()

    /**
     * A conta da reserva, aberta por cima do assistente ("Abrir conta"), fechou: o saldo pode ter mudado fora do que o
     * assistente sabe, então o devido velho sai (com "Confira a conta e conclua de novo.") e o assistente é relido.
     */
    fun folioClosed() {
        if (closed) return
        dropStaleDue()
        reload()
    }

    /** Envia o check-out (ou repete a intenção em curso, com o late guardado nela). */
    fun conclude() {
        if (!canConclude) return
        send(if (write.unconfirmed) sentFee else lateFee())
    }

    /** "Repetir com <valor>": o check-out com o late que o servidor já lançou (zero, sem late), numa intenção nova. */
    fun retryWithPostedFee() {
        val posted = postedFee ?: return
        if (!canConclude || write.unconfirmed) return
        retrying = true
        send(posted.takeIf { it.amount.signum() != 0 })
    }

    private fun send(fee: Money?) {
        sentFee = fee
        notice = null
        postedFee = null
        write.send({ WriteOutcome.Done(source.checkOut(reservationId, fee, it)) }, ::concluded)
    }

    /** "Receber" na conta devedora [folioId] do [due], com o devido dela sugerido; fora das regras, nada. */
    fun receiveDue(folioId: String) {
        val receivable = dueLines.any { it.folioId == folioId && it.receive != null }
        val owed =
            due
                ?.folios
                .orEmpty()
                .firstOrNull { receivable && it.folioId == folioId }
                ?.balance
        val port = payments
        if (!canOpenPayment() || owed == null || port == null) return
        notice = null
        val shortcut = folios?.openShift?.let { open -> { closeThenOpenShift(open) } }
        payment = PaymentFormState(port, ownScope, folioId, owed, shortcut, { received(folioId, it) }, ::reload)
    }

    /** "Voltar" ou "Fechar" do recebimento; sem resultado conhecido, o assistente é relido. */
    fun finishPayment() {
        val form = payment ?: return
        if (form.busy) return
        form.close()
        payment = null
        if (form.unconfirmed || form.closeOnly) {
            // O servidor pode ter gravado o pagamento: o devido velho não oferece "Receber" de novo.
            dropStaleDue()
            reload()
        }
    }

    /**
     * Fecha o assistente; com um devido recebido e o check-out não concluído, o painel avisa. Em voo ou com o resultado
     * desconhecido, o servidor pode ter feito o check-out: o painel e o detalhe são relidos.
     */
    fun close() =
        finish(
            CheckOutText.PAID_NOT_CHECKED_OUT.takeIf { dueReceived.isNotEmpty() },
            write.busy || write.unconfirmed || write.closeOnly || settlement?.sending == true,
        )

    /** O devido que pode não valer mais sai da tela; o próximo "Concluir" traz o devido novo do servidor. */
    private fun dropStaleDue() {
        if (due == null) return
        due = null
        dueFee = null
        notice = CheckOutText.CHECK_AGAIN
    }

    /** Um diálogo por vez, nunca com o check-out em voo ou com o resultado desconhecido. */
    private fun canOpenPayment(): Boolean = !closed && payment == null && !write.locked

    private fun lateFee(): Money? =
        when {
            write.unconfirmed -> sentFee
            settled -> settledFee
            heldFee != null -> heldFee
            charge -> quote?.fee
            else -> null
        }

    private fun balanceText(due: FolioDue): String =
        if (due.folioId in dueReceived && due.balance.amount.signum() < 0) {
            CheckOutText.DUE_RECEIVED
        } else {
            CheckOutText.balance(due.balance)
        }

    private fun readQuote(mine: Int) {
        readingQuote = true
        ownScope.launch {
            val fresh =
                try {
                    source.lateCheckOutQuote(reservationId)
                } catch (
                    // Sem a cotação, nada de late aparece e o check-out segue sem ele.
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            currentCoroutineContext().ensureActive()
            if (mine != generation) return@launch
            quote = fresh
            readingQuote = false
            if (fresh == null && !lateLocked) charge = false
        }
    }

    private fun readPending(mine: Int) {
        val wiring = folios
        val port = payments
        if (wiring == null || port == null) {
            loaded = true
            return
        }
        readingPending = true
        ownScope.launch {
            val fresh =
                try {
                    readAll(wiring.source, port)
                } catch (
                    // A falha de qualquer leitura bloqueia "Concluir", com o texto e "Tentar de novo".
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            currentCoroutineContext().ensureActive()
            if (mine != generation) return@launch
            read = fresh
            if (fresh?.settle == true && settlement == null) settlement = newSettlement(wiring)
            error = if (fresh == null) CheckOutText.CHECK_FAILED else null
            loaded = true
            readingPending = false
        }
    }

    /** As contas da reserva e as cauções de cada uma; um saldo fora do formato do contrato é falha da leitura. */
    private suspend fun readAll(
        source: FolioSource,
        port: PaymentSource,
    ): PendingRead {
        val reservationFolios = source.reservationFolios(reservationId)
        val balances = reservationFolios.map { FolioDue(it.id.toString(), it.number, Money.parse(it.balance)) }
        val text = if (canReceive) CheckOutText.PRE_AUTHORIZATION_PENDING else CheckOutText.ASK_RECEIVER
        val preAuthorizations =
            reservationFolios.flatMap { folio ->
                val id = folio.id.toString()
                port
                    .preAuthorizations(id)
                    .filter { pendingCapture(it) }
                    .map { CheckOutPending.PreAuthorization(folio.number, text, id) }
            }
        // Todas as contas, todas as páginas: o `map` lê cada uma antes do `any`.
        val settle = detects && reservationFolios.map { needsSettlement(it.id.toString()) }.any { it }
        return PendingRead(balances, preAuthorizations, settle)
    }

    /** A conta tem caução integrada `PENDING`/`AUTHORIZED` ou Pix `RECORDED` (todas as páginas das duas listas). */
    private suspend fun needsSettlement(folioId: String): Boolean {
        var found = false
        folios?.cardAuthorizations?.let { port ->
            var cursor: String? = null
            do {
                val page = port.page(folioId, cursor)
                found = found || page.items.any { it.status in SETTLEABLE_AUTHORIZATIONS }
                cursor = page.nextCursor
            } while (cursor != null)
        }
        folios?.receipts?.let { port ->
            var cursor: String? = null
            do {
                val page = port.page(folioId, ReceiptRequestStatus.RECORDED, cursor)
                found = found || page.items.any { it.method == PIX && it.status == ReceiptRequestStatus.RECORDED.name }
                cursor = page.nextCursor
            } while (cursor != null)
        }
        return found
    }

    private fun newSettlement(wiring: FolioWiring) =
        DepositSettlementState(
            source,
            wiring,
            ownScope,
            reservationId,
            SettlementHooks(
                ready = { idle() && !write.locked },
                fee = ::lateFee,
                settled = ::settledWith,
                refused = ::settlementRefused,
                openShift = wiring.openShift?.let { open -> { closeThenOpenShift(open) } },
            ),
        )

    /** O acerto foi feito com [fee]: a caixa trava com ele, e o check-out o envia. */
    private fun settledWith(fee: Money?) {
        settled = true
        settledFee = fee
        charge = fee != null
    }

    /** A recusa definitiva do acerto: a reserva que saiu fecha o assistente; as outras o relêem. */
    private fun settlementRefused(
        code: String,
        message: String?,
    ) {
        if (code in RESERVATION_GONE) {
            finish(message, true)
            return
        }
        if (code == LATE_NOT_OFFERED) charge = false
        reload()
    }

    /**
     * A caução ainda capturável, pelo predicado da seção "Cauções". Numa situação capturável, o capturável fora do
     * formato do contrato é falha da leitura (bloqueia "Concluir"), nunca uma caução que some da conferência.
     */
    private fun pendingCapture(preAuthorization: CardPreAuthorizationResponse): Boolean {
        val capturable = moneyOrNull(preAuthorization.capturableAmount)
        check(capturable != null || !isCapturableStatus(preAuthorization.status)) {
            "capturável fora do formato numa caução capturável"
        }
        return isCapturable(preAuthorization.status, capturable)
    }

    private fun concluded(result: CheckOutResult) {
        val wasRetry = retrying
        responded()
        when (result) {
            CheckOutResult.Done -> {
                finish(CheckOutText.DONE, true)
            }

            is CheckOutResult.BalanceDue -> {
                due = result.copy(folios = result.folios.filter { it.balance.amount.signum() != 0 })
                dueFee = sentFee
                if (wasRetry) keepSentFee()
            }

            is CheckOutResult.LateAlreadyPosted -> {
                if (wasRetry) {
                    write.message = ErrorCatalog.userMessage(CONFLICT, LATE_ALREADY_POSTED, null)
                } else {
                    postedFee = result.postedFee
                }
            }
        }
    }

    /**
     * A recusa definitiva (o texto do catálogo já está em [message]): a reserva que já saiu ou sumiu fecha o assistente
     * e relê o painel; as outras (a reserva alterada, as recusas do late, o devido ilegível) relêem o assistente
     * inteiro, e o late não oferecido desliga a caixa. Nada é reenviado.
     */
    private fun refused(code: String) {
        responded()
        due = null
        dueFee = null
        if (code in RESERVATION_GONE) {
            finish(write.message, true)
            return
        }
        if (code == LATE_NOT_OFFERED) charge = false
        reload()
    }

    /** O "Repetir" respondido: o valor enviado vira o late da intenção seguinte (o da cotação não volta). */
    private fun keepSentFee() {
        val fee = sentFee
        when {
            settled -> settledFee = fee
            fee != null -> heldFee = fee
            else -> charge = false
        }
    }

    /** A resposta do check-out encerra o "recebido" e a trava do late que vinham do devido anterior. */
    private fun responded() {
        retrying = false
        heldFee = null
        dueReceived = emptySet()
    }

    /** O devido da conta [folioId] foi recebido: o aviso com o troco e a releitura do assistente. */
    private fun received(
        folioId: String,
        response: PaymentResponse,
    ) {
        payment?.close()
        payment = null
        dueReceived = dueReceived + folioId
        dueFee?.let {
            heldFee = it
            charge = true
        }
        val change = (response.change as? Option.Some)?.value?.let(::moneyOrNull)?.takeIf { it.amount.signum() > 0 }
        notice = FolioText.received(change?.let(MoneyInput::format))
        reload()
    }

    /** "Abrir turno" do recebimento: o diálogo e o assistente saem antes do atalho. */
    private fun closeThenOpenShift(open: () -> Unit) {
        finishPayment()
        close()
        open()
    }

    private fun finish(
        text: String?,
        reloadPanel: Boolean,
    ) {
        if (closed) return
        closed = true
        payment?.close()
        payment = null
        settlement?.close()
        write.close()
        jobs.cancel()
        onClosed(text, reloadPanel)
    }

    override fun toString(): String =
        "CheckOutState(loaded=$loaded, pending=${pending.size}, busy=$busy, unconfirmed=$unconfirmed)"
}
