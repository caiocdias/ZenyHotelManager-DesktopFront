package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.PaymentMethod
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.facade.StatementAudience
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.FolioStatementResponse
import com.zeny.desktop.sdk.model.PaymentResponse
import com.zeny.desktop.sdk.model.PostingResponse
import com.zeny.desktop.sdk.model.StatementDayResponse
import com.zeny.desktop.sdk.model.StatementLineResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val CREATE = "billing.postings.create"
private const val REVERSE = "billing.postings.reverse"
private const val RECEIVE = "billing.payments.receive"
private const val AUTHORIZED = "AUTHORIZED"
private const val TEF_MODE = "TEF"
private const val SMART_POS = "SMART_POS"
private const val MAX_RECEIPT_PAGES = 100
private const val PIX = "PIX"
private const val REFUND = "billing.payments.refund"
private const val MANAGE = "billing.folios.manage"
private const val REOPEN = "billing.folios.reopen"
private const val COMPANIES_READ = "guests.companies.read"
private const val READ = "billing.folios.read"
private const val REGULAR = "REGULAR"
private const val TRANSFER_IN = "TRANSFER_IN"
private const val PAYMENT = "PAYMENT"

/** As correções que mostram "Corrige: <descrição do original>". */
private val LINKED_CORRECTIONS = setOf("ADJUSTMENT", "REVERSAL")

/** O cabeçalho da conta: número, dono (rótulo do tipo), situação, saldo e limite como o servidor os devolve. */
data class FolioView(
    val number: String,
    val owner: String,
    val status: String,
    val balance: String,
    val creditLimit: String,
    val limitExceeded: Boolean,
    val closed: Boolean,
    /** A reserva dona da conta; nulo quando o dono não é uma reserva (o roteamento só vale nas de reserva). */
    val reservationId: String? = null,
) {
    /** O `toString()` não mostra o id da reserva. */
    override fun toString(): String = "FolioView(number=$number, status=$status, closed=$closed)"
}

/**
 * Um lançamento na tabela; o [id] serve às ações e nunca aparece. A taxa de serviço vem logo abaixo do item dela.
 * [serviceCharge]: a taxa que vem recuada sob o item dela. [reversible]: um `REGULAR` ainda não estornado (só esse
 * oferece "Estornar").
 *
 * As correções, só pelo que o servidor devolveu (a permissão é do estado): [remaining], o restante dele (nulo quando
 * ausente ou fora do formato, nunca inventado); [adjustable], um `REGULAR` não estornado com restante diferente de
 * zero; [serviceChargeRemovable], uma taxa de serviço (com o item dela) não estornada com restante diferente de zero;
 * [transferable], um `REGULAR` ou `TRANSFER_IN` que não é taxa, não estornado, com restante diferente de zero;
 * [corrects], a descrição do lançamento da conta que este ajuste ou estorno corrige.
 */
data class PostingRow(
    val id: String,
    val date: String,
    val description: String,
    val type: String,
    val quantity: String,
    val amount: String,
    val reversed: Boolean,
    val serviceCharge: Boolean,
    val reversible: Boolean,
    val remaining: Money? = null,
    val adjustable: Boolean = false,
    val serviceChargeRemovable: Boolean = false,
    val transferable: Boolean = false,
    val corrects: String? = null,
)

/**
 * Um pagamento na tabela, na ordem do servidor; o [id] serve às ações e nunca aparece. [method] é o rótulo da forma e
 * [methodCode] a forma reconhecida (nula quando desconhecida); [card] é "<bandeira> final <últimos>" quando vem e
 * [cardSale], a linha do cartão do servidor (modo, terminal e verificação, `CardText.sale`) quando vem;
 * [refunded], o reembolsado formatado só quando maior que zero; [refundable], o reembolsável do servidor só num
 * recebimento em que é maior que zero. [cardMode] é o `card.mode` do servidor (o recebimento integrado); [saleNsu] e
 * [saleTerminal], o NSU e o terminal da venda TEF, só para o estorno no terminal (ADR 0017); [capture], o recebimento
 * que capturou uma caução (o estorno pela order fica fora da E14). O `toString()` não mostra [card], [cardSale],
 * [saleNsu] nem [saleTerminal].
 */
data class PaymentRow(
    val id: String,
    val date: String,
    val type: String,
    val method: String,
    val methodCode: PaymentMethod?,
    val card: String?,
    val cardSale: String? = null,
    val amount: String,
    val refunded: String?,
    val refundable: Money?,
    val deposit: Boolean,
    val cardMode: String? = null,
    val saleNsu: String? = null,
    val saleTerminal: String? = null,
    val capture: Boolean = false,
) {
    override fun toString(): String = "PaymentRow(date=$date, type=$type, method=$method, amount=$amount)"
}

/** Uma linha do extrato: a descrição que o servidor escreveu e, só no `INTERNAL`, o motivo quando vem. */
data class StatementLineView(
    val date: String,
    val description: String,
    val kind: String,
    val amount: String,
    val reason: String?,
)

data class StatementDayView(
    val date: String,
    val lines: List<StatementLineView>,
    val charges: String,
    val payments: String,
    val balanceAtEnd: String,
)

/** O extrato como o servidor o devolve: os dias, os totais e o saldo, só formatados. */
data class StatementView(
    val audience: String,
    val days: List<StatementDayView>,
    val charges: String,
    val payments: String,
    val balance: String,
)

/**
 * A conta [folioId] na tela: o cabeçalho, os lançamentos (a taxa de serviço logo abaixo do item dela) e o extrato da
 * [audience] escolhida (padrão `INTERNAL`, só para a tela; o PDF tem os dois botões dele). O front não calcula nada:
 * saldo, limite, totais e saldo do dia são os do servidor. O [pdf] aberto é deste estado e fecha com ele. As leituras
 * correm no escopo da UI; [close] cancela o que é daqui, e a resposta que chega depois dele é descartada.
 *
 * "Lançar" ([startPosting], com `billing.postings.create`) e "Estornar" ([startReversal], com
 * `billing.postings.create` ou `billing.postings.reverse`, num `REGULAR` não estornado) abrem um diálogo por vez, com
 * a porta e a aprovação do [wiring], e nunca com a conta encerrada. Depois do sucesso, e no `FOLIO_CLOSED`, a conta é
 * relida; fechar um diálogo sem resultado conhecido também a relê, para conferir. O lançamento que o servidor roteou
 * para outra conta deixa o [notice] com o número dela. [onWritten] avisa quem lista as contas (a aba "Contas") depois
 * de cada releitura dessas, para a lista também reler saldo, limite e situação.
 *
 * Com a porta dos pagamentos no [wiring], os pagamentos são relidos junto da conta; a falha deles não esconde a conta.
 * "Receber" ([startPayment], com `billing.payments.receive` e a conta aberta) sugere o saldo do servidor quando
 * positivo. "Reembolsar" ([startRefund], com `billing.payments.receive` ou `billing.payments.refund`, num
 * recebimento com reembolsável e a conta aberta) passa pela aprovação do reembolso do [wiring]. O atalho "Abrir turno"
 * que os dois diálogos recebem fecha o diálogo antes de chamar o do [wiring].
 *
 * Com a mesma porta, as cauções ficam no [preAuthorizations] (o `PreAuthorizationsState`), relido junto da conta e
 * fechado com ela; o diálogo aberto dele conta como diálogo do painel, e o painel não abre outro.
 *
 * Com a porta das correções no [wiring], "Ajustar", "Remover a taxa", "Transferir" e "Dividir" ficam no
 * [corrections] (o `FolioCorrectionsState`), fechado com a conta; os diálogos dele também contam como diálogos do
 * painel.
 *
 * Com a porta do pagador e do limite no [wiring], "Pagador e limite" ([startAccount], com `billing.folios.manage` e a
 * conta aberta) abre o [account] (o `FolioAccountFormState`), que só escolhe a empresa com `guests.companies.read`.
 * Depois do sucesso, o diálogo sai, a conta e a lista são relidas e o aviso diz "Pagador e limite atualizados."; o
 * `412` e o resultado desconhecido também releem a conta, com o diálogo aberto.
 *
 * Com a mesma porta, "Reabrir conta" ([startReopen], com `billing.folios.manage` ou `billing.folios.reopen` e a conta
 * encerrada) abre o [reopen] (o `ReopenState`), que passa pela aprovação da reabertura do [wiring]. Depois do
 * sucesso, o diálogo sai, a conta e a lista são relidas e o aviso diz "Conta reaberta."; fechá-lo com o resultado
 * desconhecido relê a conta.
 */
@Suppress("TooManyFunctions", "LargeClass") // leitura, extrato, PDF e os diálogos de escrita
class FolioState(
    private val wiring: FolioWiring,
    scope: CoroutineScope,
    val folioId: String,
    private val onWritten: () -> Unit = {},
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var generation = 0
    private var statementGeneration = 0

    var loading by mutableStateOf(false)
        private set

    /** O texto de pessoa da falha da leitura da conta (com "Tentar de novo", [reload]). */
    var error by mutableStateOf<String?>(null)
        private set

    var view by mutableStateOf<FolioView?>(null)
        private set

    var postings by mutableStateOf<List<PostingRow>>(emptyList())
        private set

    var statement by mutableStateOf<StatementView?>(null)
        private set

    var statementLoading by mutableStateOf(false)
        private set

    var statementError by mutableStateOf<String?>(null)
        private set

    private var statementShown by mutableStateOf(false)
    private var chosenAudience by mutableStateOf(StatementAudience.INTERNAL)

    /**
     * A audiência do extrato na tela; trocá-la tira da tela o extrato da anterior (o interno traz o motivo) e, com o
     * extrato à vista, o relê na nova.
     */
    var audience: StatementAudience
        get() = chosenAudience
        set(value) {
            if (value == chosenAudience) return
            chosenAudience = value
            statementGeneration++
            statement = null
            statementError = null
            statementLoading = false
            if (statementShown) showStatement()
        }

    /** O aviso do último lançamento roteado para outra conta. */
    var notice by mutableStateOf<String?>(null)
        private set

    var payments by mutableStateOf<List<PaymentRow>>(emptyList())
        private set

    /** A primeira leitura dos pagamentos terminou (bem ou mal): antes dela, a tela não afirma que não há nenhum. */
    var paymentsLoaded by mutableStateOf(false)
        private set

    /** A falha da leitura dos pagamentos; a conta continua à vista. */
    var paymentsError by mutableStateOf<String?>(null)
        private set

    /** O diálogo "Receber" aberto. */
    var payment by mutableStateOf<PaymentFormState?>(null)
        private set

    /** O diálogo "Devolver pelo provedor" aberto. */
    var providerRefund by mutableStateOf<ProviderRefundState?>(null)
        private set

    /** Os ids dos pagamentos que entraram por um pedido de recebimento Pix `RECORDED` desta conta. */
    private var providerPixPayments by mutableStateOf<Set<String>>(emptySet())

    /** O diálogo "Reembolsar" aberto. */
    var refund by mutableStateOf<RefundState?>(null)
        private set

    /** O saldo da conta como o servidor o devolveu, para sugerir o valor do recebimento (nunca calculado). */
    private var balance: Money? = null

    /** O diálogo "Lançar" aberto. */
    var posting by mutableStateOf<PostingFormState?>(null)
        private set

    /** O diálogo "Estornar" aberto e o lançamento dele. */
    var reversal by mutableStateOf<ReversalState?>(null)
        private set

    var reversing by mutableStateOf<PostingRow?>(null)
        private set

    /** O diálogo "Pagador e limite" aberto. */
    var account by mutableStateOf<FolioAccountFormState?>(null)
        private set

    /** O diálogo "Reabrir conta" aberto. */
    var reopen by mutableStateOf<ReopenState?>(null)
        private set

    /** O diálogo "Pedir Pix" aberto. */
    var pix by mutableStateOf<PixRequestState?>(null)
        private set

    /** O diálogo "Cartão no terminal" aberto. */
    var card by mutableStateOf<CardRequestState?>(null)
        private set

    /** O diálogo "Caução no terminal" aberto. */
    var cardAuthorizationRequest by mutableStateOf<CardAuthorizationRequestState?>(null)
        private set

    /** O diálogo "Capturar" (caução integrada) aberto. */
    var cardAuthorizationCapture by mutableStateOf<CardAuthorizationCaptureState?>(null)
        private set

    /** A confirmação "Liberar" (caução integrada) aberta. */
    var cardAuthorizationRelease by mutableStateOf<CardAuthorizationReleaseState?>(null)
        private set

    /** O diálogo "Caução TEF" aberto. */
    var tefAuthorizationRequest by mutableStateOf<CardAuthorizationTefRequestState?>(null)
        private set

    /** O diálogo "Capturar" de uma caução TEF aberto. */
    var tefAuthorizationCapture by mutableStateOf<CardAuthorizationTefCaptureState?>(null)
        private set

    /** A confirmação "Liberar" de uma caução TEF aberta. */
    var tefAuthorizationRelease by mutableStateOf<CardAuthorizationTefReleaseState?>(null)
        private set

    /** O diálogo "Cartão TEF" aberto. */
    var tef by mutableStateOf<TefRequestState?>(null)
        private set

    /** Os apelidos dos terminais Smart POS que o servidor lista; lidos ao abrir a conta (falha = vazia). */
    var cardTerminals by mutableStateOf<List<String>>(emptyList())
        private set

    /** O diálogo "Roteamento" aberto. */
    var routing by mutableStateOf<RoutingState?>(null)
        private set

    private val canCreate = CREATE in wiring.permissions
    private val canReverseAny = canCreate || REVERSE in wiring.permissions

    private val canReceiveAny = RECEIVE in wiring.permissions && wiring.payments != null
    private val canRefundAny =
        (RECEIVE in wiring.permissions || REFUND in wiring.permissions) && wiring.payments != null

    /**
     * A seção "Cauções", com a porta dos pagamentos: relida junto da conta, fechada com ela e com o diálogo dela
     * contado no [dialogOpen] daqui.
     */
    val preAuthorizations: PreAuthorizationsState? =
        if (wiring.payments == null) {
            null
        } else {
            PreAuthorizationsState(
                wiring,
                ownScope,
                folioId,
                folioOpen = { view?.closed == false },
                otherDialogOpen = {
                    ownDialogOpen || corrections?.dialogOpen == true
                },
                notify = { notice = it },
                onChanged = ::rereadFolio,
            )
        }

    /** A seção "Pedidos de recebimento", com `billing.folios.read` e a porta dos pedidos: relida junto da conta. */
    val receiptRequests: ReceiptRequestsState? =
        wiring.receipts?.takeIf { READ in wiring.permissions }?.let { receipts ->
            val payments = wiring.payments
            ReceiptRequestsState(
                receipts,
                ownScope,
                folioId,
                RECEIVE in wiring.permissions,
                wiring.openShift,
                { payments?.let { hotelZone(it) } },
                { canReopen },
                ::rereadFolio,
            )
        }

    /**
     * A seção "Cauções integradas", com `billing.folios.read` e a porta das cauções: relida junto da conta, a cada 5 s
     * enquanto alguma caução muda sozinha. A falha da leitura fica nela e não toca a conta.
     */
    val cardAuthorizations: CardAuthorizationsState? =
        wiring.cardAuthorizations?.takeIf { READ in wiring.permissions }?.let { authorizations ->
            val payments = wiring.payments
            CardAuthorizationsState(
                authorizations,
                ownScope,
                folioId,
                { payments?.let { hotelZone(it) } },
                { canRequestCardAuthorization || canRequestTefAuthorization },
                wiring.receipts,
            )
        }

    /**
     * A seção "Pedidos de devolução", com `billing.folios.read` e a porta dos pedidos: relida junto da conta; "Alocar"
     * pede `billing.payments.refund`. Um pedido que passa a `RECORDED` relê a conta.
     */
    val refundRequests: RefundRequestsState? =
        wiring.refunds?.takeIf { READ in wiring.permissions }?.let { refunds ->
            RefundRequestsState(
                refunds,
                ownScope,
                folioId,
                REFUND in wiring.permissions,
                wiring.openShift,
                ::rereadFolio,
            )
        }

    /** As correções da conta, com a porta delas: fechadas com a conta e com os diálogos contados no [dialogOpen]. */
    val corrections: FolioCorrectionsState? =
        if (wiring.corrections == null) {
            null
        } else {
            FolioCorrectionsState(
                wiring,
                ownScope,
                folioId,
                folioOpen = { view?.closed == false },
                otherDialogOpen = {
                    ownDialogOpen || preAuthorizations?.dialogOpen == true
                },
                notify = { notice = it },
                onChanged = ::rereadAfterWrite,
                postings = { postings },
                clearNotice = { notice = null },
            )
        }

    /** Um dos diálogos que o próprio estado abre está aberto. */
    private val ownDialogOpen: Boolean
        get() =
            posting != null || reversal != null || payment != null || refund != null || providerRefund != null ||
                account != null ||
                reopen != null || routing != null || pix != null || card != null || tef != null ||
                cardAuthorizationRequest != null || cardAuthorizationCapture != null ||
                cardAuthorizationRelease != null || tefAuthorizationRequest != null ||
                tefAuthorizationCapture != null || tefAuthorizationRelease != null

    private val dialogOpen: Boolean
        get() = ownDialogOpen || preAuthorizations?.dialogOpen == true || corrections?.dialogOpen == true

    /** "Lançar": com `billing.postings.create` e a conta aberta. */
    val canPost: Boolean get() = !closed && canCreate && view?.closed == false

    /** "Estornar" na linha: um `REGULAR` não estornado, com uma das duas permissões e a conta aberta. */
    fun canReverse(row: PostingRow): Boolean = !closed && canReverseAny && view?.closed == false && row.reversible

    /** A seção "Pagamentos" existe: o [wiring] tem a porta deles. */
    val hasPayments: Boolean get() = wiring.payments != null

    /** "Receber": com a porta dos pagamentos, `billing.payments.receive` e a conta aberta. */
    val canReceive: Boolean get() = !closed && canReceiveAny && view?.closed == false

    /** "Pedir Pix": com a porta dos pedidos, `billing.payments.receive` e a conta aberta. */
    val canRequestPix: Boolean
        get() = !closed && RECEIVE in wiring.permissions && wiring.receipts != null && view?.closed == false

    /** "Cartão no terminal": como "Pedir Pix", e só com algum terminal na lista do servidor. */
    val canRequestCard: Boolean get() = canRequestPix && cardTerminals.isNotEmpty()

    /** "Caução no terminal": as mesmas condições do "Cartão no terminal"; não exige turno de caixa. */
    val canRequestCardAuthorization: Boolean get() = canRequestCard

    /** "Capturar" na linha: `AUTHORIZED`, com `billing.payments.receive` e a conta aberta; a captura exige turno. */
    fun canCaptureCardAuthorization(item: CardAuthorization): Boolean =
        !closed && RECEIVE in wiring.permissions && wiring.cardAuthorizations != null && wiring.receipts != null &&
            view?.closed == false && actionable(item)

    /** "Liberar" na linha: `AUTHORIZED`, com `billing.payments.receive`, também com a conta encerrada; sem turno. */
    fun canReleaseCardAuthorization(item: CardAuthorization): Boolean =
        !closed && RECEIVE in wiring.permissions && wiring.cardAuthorizations != null && actionable(item)

    /**
     * A caução `AUTHORIZED` sem liberação nem captura a caminho se captura ou se libera: a Smart POS sempre; a TEF só
     * com o TEF na estação, e com a captura pedida só se o pedido dela falhou ou venceu (o id nunca é limpo).
     */
    private fun actionable(item: CardAuthorization): Boolean =
        item.status == AUTHORIZED && item.releaseStatus == null &&
            when (item.mode) {
                SMART_POS -> item.captureReceiptRequestId == null
                TEF_MODE -> tefAvailable && (item.captureReceiptRequestId == null || tefCaptureFailed(item))
                else -> false
            }

    private val tefAvailable: Boolean get() = wiring.tef?.station?.available == true

    private fun tefCaptureFailed(item: CardAuthorization): Boolean =
        cardAuthorizations?.charge(item) in setOf("FAILED", "EXPIRED")

    /** O aviso da linha TEF `AUTHORIZED` numa estação sem o TEF: onde se captura e se libera. */
    fun cardAuthorizationHint(item: CardAuthorization): String? =
        CardAuthorizationText.TEF_ROW_NOTE.takeIf {
            item.mode == TEF_MODE && item.status == AUTHORIZED && item.releaseStatus == null && !tefAvailable
        }

    /** "Caução TEF": como "Cartão TEF", com a porta das cauções. */
    val canRequestTefAuthorization: Boolean get() = canRequestTef && wiring.cardAuthorizations != null

    /** "Cartão TEF": como "Pedir Pix", e só com o simulador ligado e o terminal da estação configurado. */
    val canRequestTef: Boolean get() = canRequestPix && wiring.tef?.station?.available == true

    /**
     * "Reembolsar" na linha: um recebimento manual com reembolsável, com uma das duas permissões e a conta aberta. Os
     * recebimentos com a devolução integrada (a venda Smart POS, a venda TEF que esta estação estorna e o Pix ligado a
     * pedido `RECORDED`) não têm o manual: o servidor o recusa com `REFUND_REQUIRES_PROVIDER` (E14). A venda TEF que
     * esta estação não estorna mantém o "Reembolsar", e o servidor decide (com o TEF desligado, o manual vale).
     */
    fun canRefund(row: PaymentRow): Boolean = refundableRow(row) && !integrated(row)

    /**
     * "Devolver pelo provedor" na linha: a mesma visibilidade do "Reembolsar" (sem exigir a permissão de reembolso: o
     * servidor pede aprovação), com a porta dos pedidos de devolução e reembolsável positivo, num recebimento
     * integrado: o Pix que é o `paymentId` de um pedido de recebimento Pix `RECORDED` da conta (a leitura que falha
     * não dá a ação a ninguém), a venda Smart POS, ou a venda TEF que esta estação estorna ([tefRefundHere]). A
     * captura de uma caução fica como antes.
     */
    fun canProviderRefund(row: PaymentRow): Boolean =
        refundableRow(row) && wiring.refunds != null && row.refundable?.amount?.signum() == 1 && integrated(row)

    /** A venda TEF com o NSU, o TEF desta estação e o terminal da estação igual ao da venda (ADR 0019, item 1). */
    private fun tefRefundHere(row: PaymentRow): Boolean {
        val station = wiring.tef?.station ?: return false
        val terminal = station.terminalId
        return station.available && row.saleNsu != null && terminal != null &&
            terminal.equals(row.saleTerminal, ignoreCase = true)
    }

    private fun refundableRow(row: PaymentRow): Boolean =
        !closed && canRefundAny && view?.closed == false && row.refundable != null

    private fun integrated(row: PaymentRow): Boolean =
        !row.capture &&
            when (row.cardMode) {
                SMART_POS -> true
                TEF_MODE -> tefRefundHere(row)
                else -> row.methodCode == PaymentMethod.PIX && row.id in providerPixPayments
            }

    /** "Pagador e limite": com a porta dele, `billing.folios.manage` e a conta aberta. */
    val canEditAccount: Boolean
        get() = !closed && MANAGE in wiring.permissions && wiring.account != null && view?.closed == false

    /** "Reabrir conta": com a porta da conta, `billing.folios.manage` ou `.reopen` e a conta encerrada. */
    val canReopen: Boolean
        get() =
            !closed && (MANAGE in wiring.permissions || REOPEN in wiring.permissions) &&
                wiring.account != null && view?.closed == true

    /** "Roteamento": com a porta dele, `billing.folios.read` e uma conta que é de uma reserva. */
    val canRoute: Boolean
        get() = !closed && READ in wiring.permissions && wiring.routing != null && view?.reservationId != null

    /** O extrato em PDF aberto (o visualizador da ficha). */
    var pdf by mutableStateOf<RegistrationCardState?>(null)
        private set

    val canOpenGuestPdf: Boolean get() = wiring.guestPdf != null
    val canOpenInternalPdf: Boolean get() = wiring.internalPdf != null

    fun start() {
        reload()
        readCardTerminals()
    }

    /** A lista de terminais, uma vez; a falha (rede, `403`) deixa a lista vazia, sem erro na conta. */
    private fun readCardTerminals() {
        val receipts = wiring.receipts
        if (receipts == null || RECEIVE !in wiring.permissions) return
        ownScope.launch {
            val read =
                try {
                    receipts.cardTerminals()
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    emptyList()
                }
            currentCoroutineContext().ensureActive()
            cardTerminals = read
        }
    }

    /** Relê a conta, os lançamentos, os pagamentos e as cauções; a leitura anterior em voo é descartada. */
    fun reload() {
        if (closed) return
        readFolio()
        preAuthorizations?.reload()
        receiptRequests?.reload()
        cardAuthorizations?.reread()
        refundRequests?.reload()
    }

    /** A conta, os lançamentos e os pagamentos. */
    private fun readFolio() {
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val folio = wiring.source.folio(folioId)
                currentCoroutineContext().ensureActive()
                val rows = wiring.source.postings(folioId)
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                view = viewOf(folio)
                balance = moneyOrNull(folio.balance)
                postings = rowsOf(rows)
                readPayments(mine)
                readProviderPayments(mine)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = apiErrorOf(e).userMessage
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** Os pagamentos, com a mesma geração da conta; a falha deles não esconde a conta já à vista. */
    private suspend fun readPayments(mine: Int) {
        val source = wiring.payments ?: return
        val read =
            try {
                source.payments(folioId).map(::paymentRowOf)
            } catch (
                // A conta já está à vista: a falha dos pagamentos só diz isso.
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                null
            }
        currentCoroutineContext().ensureActive()
        if (mine != generation) return
        payments = read.orEmpty()
        paymentsError = if (read == null) FolioText.PAYMENTS_FAILED else null
        paymentsLoaded = true
    }

    /** Os pagamentos de pedidos Pix `RECORDED` (todas as páginas); a falha deixa o conjunto vazio, sem erro. */
    private suspend fun readProviderPayments(mine: Int) {
        val receipts = wiring.receipts
        if (receipts == null || wiring.refunds == null) return
        val ids =
            try {
                providerPixIds(receipts)
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                emptySet()
            }
        currentCoroutineContext().ensureActive()
        if (mine == generation) providerPixPayments = ids
    }

    private suspend fun providerPixIds(receipts: ReceiptRequestSource): Set<String> {
        val ids = mutableSetOf<String>()
        var cursor: String? = null
        repeat(MAX_RECEIPT_PAGES) { _ ->
            val page = receipts.page(folioId, ReceiptRequestStatus.RECORDED, cursor)
            page.items.filter { it.method == PIX }.mapNotNullTo(ids) { it.paymentId }
            cursor = page.nextCursor ?: return ids
        }
        return ids
    }

    /** Lê o extrato da [audience] escolhida; o pedido anterior em voo é descartado. */
    fun showStatement() {
        if (closed) return
        val mine = ++statementGeneration
        val asked = chosenAudience
        statementShown = true
        statementLoading = true
        statementError = null
        ownScope.launch {
            try {
                val response = wiring.source.statement(folioId, asked)
                currentCoroutineContext().ensureActive()
                if (mine == statementGeneration) statement = statementViewOf(response, asked)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == statementGeneration) statementError = apiErrorOf(e).userMessage
            } finally {
                if (mine == statementGeneration) statementLoading = false
            }
        }
    }

    /** Abre o extrato em PDF da [audience] (independente da tela); sem a fábrica dela, nada. */
    fun openPdf(audience: StatementAudience) {
        val number = view?.number
        val make =
            when (audience) {
                StatementAudience.GUEST -> wiring.guestPdf
                StatementAudience.INTERNAL -> wiring.internalPdf
            }
        if (closed || number == null || make == null) return
        pdf?.close()
        pdf = make(folioId, number)
    }

    fun closePdf() {
        pdf?.close()
        pdf = null
    }

    /** Abre "Lançar"; com outro diálogo aberto, nada. */
    fun startPosting() {
        if (!canPost || dialogOpen) return
        notice = null
        posting =
            PostingFormState(wiring.source, ownScope, folioId, ::posted, onFolioClosed = ::rereadAfterWrite).also {
                it.start()
            }
    }

    /** "Voltar" ou "Fechar" do lançamento; sem resultado conhecido, a conta é relida para conferir. */
    fun dismissPosting() {
        val form = posting ?: return
        if (form.busy) return
        form.close()
        posting = null
        if (form.unconfirmed || form.closeOnly) rereadAfterWrite()
    }

    /** Abre "Estornar" para o lançamento [postingId] da tabela; fora das regras ou com outro diálogo aberto, nada. */
    fun startReversal(postingId: String) {
        val row = postings.firstOrNull { it.id == postingId }
        if (row == null || !canReverse(row) || dialogOpen) return
        reversing = row
        reversal = ReversalState(wiring.source, ownScope, folioId, postingId, wiring.approve, ::reversalChanged)
    }

    /** "Voltar" ou "Fechar" do estorno; sem resultado conhecido, a conta é relida para conferir. */
    fun dismissReversal() {
        val form = reversal ?: return
        if (form.busy) return
        form.close()
        reversal = null
        reversing = null
        if (form.unconfirmed || form.closeOnly) rereadAfterWrite()
    }

    /** Abre "Receber", com o saldo positivo da conta sugerido; com outro diálogo aberto, nada. */
    fun startPayment() {
        val source = wiring.payments
        if (!canReceive || dialogOpen || source == null) return
        notice = null
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishPayment, open) } }
        payment = PaymentFormState(source, ownScope, folioId, balance, shortcut, ::received, ::rereadAfterWrite)
    }

    /** "Voltar" ou "Fechar" do recebimento (e o atalho do turno); sem resultado conhecido, a conta é relida. */
    fun finishPayment() {
        val form = payment ?: return
        if (form.busy) return
        form.close()
        payment = null
        if (form.unconfirmed || form.closeOnly) rereadAfterWrite()
    }

    /** Abre "Pedir Pix"; com outro diálogo aberto, nada. */
    fun startPix() {
        val source = wiring.receipts
        if (!canRequestPix || dialogOpen || source == null) return
        notice = null
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishPix, open) } }
        val payments = wiring.payments
        pix =
            PixRequestState(
                source,
                ownScope,
                folioId,
                shortcut,
                { payments?.let { hotelZone(it) } },
                ::rereadAfterWrite,
                ::rereadAfterWrite,
                { receiptRequests?.reload() },
            )
    }

    /** "Voltar" ou "Fechar" de "Pedir Pix" (e o atalho do turno); sem resultado conhecido, a conta é relida. */
    fun finishPix() {
        val form = pix ?: return
        if (form.busy) return
        form.close()
        pix = null
        if (form.unconfirmed) rereadAfterWrite()
    }

    /** Abre "Cartão no terminal"; com outro diálogo aberto, nada. */
    fun startCard() {
        val source = wiring.receipts
        if (!canRequestCard || dialogOpen || source == null) return
        notice = null
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishCard, open) } }
        card =
            CardRequestState(
                source,
                ownScope,
                folioId,
                cardTerminals,
                shortcut,
                ::rereadAfterWrite,
                ::rereadAfterWrite,
                { receiptRequests?.reload() },
                { cardTerminals = it },
            )
    }

    /** "Voltar" ou "Fechar" de "Cartão no terminal" (e o atalho do turno); sem resultado conhecido, relê a conta. */
    fun finishCard() {
        val form = card ?: return
        if (form.busy) return
        form.close()
        card = null
        if (form.unconfirmed) rereadAfterWrite()
    }

    /** Abre "Caução no terminal"; com outro diálogo aberto ou sem a ação disponível, nada. */
    fun openCardAuthorizationRequest() {
        val ports = wiring.cardAuthorizations?.let { authorizations -> wiring.receipts?.let { authorizations to it } }
        if (!canRequestCardAuthorization || dialogOpen || ports == null) return
        val (authorizations, receipts) = ports
        notice = null
        cardAuthorizationRequest =
            CardAuthorizationRequestState(
                authorizations,
                receipts,
                ownScope,
                folioId,
                cardTerminals,
                { cardAuthorizations?.reread() },
                ::rereadAfterWrite,
                { cardTerminals = it },
            )
    }

    /** "Voltar" ou "Fechar" de "Caução no terminal": a seção das cauções é relida. */
    fun finishCardAuthorizationRequest() {
        val form = cardAuthorizationRequest ?: return
        if (form.busy) return
        form.close()
        cardAuthorizationRequest = null
        cardAuthorizations?.reread()
    }

    /** Abre "Capturar" para a caução [id] da seção; com outro diálogo aberto ou sem a ação disponível, nada. */
    fun openCardAuthorizationCapture(id: String) {
        val authorizations = wiring.cardAuthorizations
        val receipts = wiring.receipts
        val item = cardAuthorizations?.items?.firstOrNull { it.id == id }
        if (authorizations == null || receipts == null || item == null) return
        if (!canCaptureCardAuthorization(item) || dialogOpen) return
        notice = null
        if (item.mode == TEF_MODE) {
            openTefCapture(authorizations, receipts, item)
        } else {
            openSmartPosCapture(authorizations, receipts, item)
        }
    }

    private fun openSmartPosCapture(
        authorizations: CardAuthorizationSource,
        receipts: ReceiptRequestSource,
        item: CardAuthorization,
    ) {
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishCardAuthorizationCapture, open) } }
        cardAuthorizationCapture =
            CardAuthorizationCaptureState(
                authorizations,
                receipts,
                ownScope,
                folioId,
                item,
                shortcut,
                { cardAuthorizations?.reread() },
                ::rereadAfterWrite,
                { cardAuthorizations?.reread() },
                ::rereadAfterWrite,
            )
    }

    /** "Voltar" ou "Fechar" de "Capturar" (e o atalho do turno): a conta e a seção são relidas. */
    fun finishCardAuthorizationCapture() {
        val form = cardAuthorizationCapture ?: return
        if (form.busy) return
        form.close()
        cardAuthorizationCapture = null
        rereadAfterWrite()
    }

    /** Abre a confirmação "Liberar" da caução [id]; com outro diálogo aberto ou sem a ação disponível, nada. */
    fun releaseCardAuthorization(id: String) {
        val authorizations = wiring.cardAuthorizations
        val item = cardAuthorizations?.items?.firstOrNull { it.id == id }
        if (authorizations == null || item == null || dialogOpen) return
        if (!canReleaseCardAuthorization(item)) return
        notice = null
        if (item.mode == TEF_MODE) {
            openTefRelease(authorizations, item)
        } else {
            openSmartPosRelease(authorizations, item)
        }
    }

    private fun openSmartPosRelease(
        authorizations: CardAuthorizationSource,
        item: CardAuthorization,
    ) {
        cardAuthorizationRelease =
            CardAuthorizationReleaseState(
                authorizations,
                ownScope,
                folioId,
                item,
                ::cardAuthorizationReleased,
                { cardAuthorizations?.reread() },
            )
    }

    /** "Voltar" da confirmação "Liberar"; sem resultado conhecido, a seção é relida. */
    fun finishCardAuthorizationRelease() {
        val form = cardAuthorizationRelease ?: return
        if (form.busy) return
        form.close()
        cardAuthorizationRelease = null
        if (form.unconfirmed) cardAuthorizations?.reread()
    }

    /** A liberação foi pedida: o diálogo sai, a linha troca pela resposta e a seção é relida. */
    private fun cardAuthorizationReleased(item: CardAuthorization) {
        cardAuthorizationRelease?.close()
        cardAuthorizationRelease = null
        cardAuthorizations?.replace(item)
    }

    /** Abre "Caução TEF"; com outro diálogo aberto ou sem a ação disponível, nada. */
    fun startTefAuthorization() {
        val authorizations = wiring.cardAuthorizations
        val desk = wiring.tef
        if (!canRequestTefAuthorization || dialogOpen) return
        if (authorizations == null || desk == null) return
        notice = null
        tefAuthorizationRequest =
            CardAuthorizationTefRequestState(
                authorizations,
                ownScope,
                folioId,
                desk,
                { cardAuthorizations?.reread() },
                ::rereadAfterWrite,
                { notice = it },
            )
    }

    /** "Voltar" ou "Fechar" de "Caução TEF": a seção das cauções é relida. */
    fun finishTefAuthorizationRequest() {
        val form = tefAuthorizationRequest ?: return
        if (form.busy) return
        form.close()
        tefAuthorizationRequest = null
        cardAuthorizations?.reread()
    }

    private fun openTefCapture(
        authorizations: CardAuthorizationSource,
        receipts: ReceiptRequestSource,
        item: CardAuthorization,
    ) {
        val desk = wiring.tef ?: return
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishTefAuthorizationCapture, open) } }
        tefAuthorizationCapture =
            CardAuthorizationTefCaptureState(
                authorizations,
                receipts,
                ownScope,
                folioId,
                item,
                desk,
                shortcut,
                ::rereadFolio,
                ::rereadAfterWrite,
                { notice = it },
            )
    }

    /** "Voltar" ou "Fechar" de "Capturar" TEF (e o atalho do turno): a conta e a seção são relidas. */
    fun finishTefAuthorizationCapture() {
        val form = tefAuthorizationCapture ?: return
        if (form.busy) return
        form.close()
        tefAuthorizationCapture = null
        rereadFolio()
    }

    private fun openTefRelease(
        authorizations: CardAuthorizationSource,
        item: CardAuthorization,
    ) {
        val desk = wiring.tef ?: return
        tefAuthorizationRelease =
            CardAuthorizationTefReleaseState(
                authorizations,
                ownScope,
                folioId,
                item,
                desk,
                ::stillReleasable,
                { cardAuthorizations?.reread() },
                { notice = it },
            )
    }

    /** A caução lida agora no servidor ainda aceita liberação: a regra [actionable], com o pedido de captura lido. */
    private suspend fun stillReleasable(item: CardAuthorization): Boolean {
        val captureId = item.captureReceiptRequestId
        val charge =
            if (captureId == null) {
                null
            } else {
                wiring.receipts
                    ?.get(folioId, captureId)
                    ?.card
                    ?.chargeStatus
            }
        return item.status == AUTHORIZED && item.releaseStatus == null &&
            (captureId == null || charge in setOf("FAILED", "EXPIRED"))
    }

    /** "Voltar" ou "Fechar" da confirmação "Liberar" TEF: a seção é relida. */
    fun finishTefAuthorizationRelease() {
        val form = tefAuthorizationRelease ?: return
        if (form.busy) return
        form.close()
        tefAuthorizationRelease = null
        cardAuthorizations?.reread()
    }

    /** Abre "Cartão TEF"; com outro diálogo aberto, nada. */
    fun startTef() {
        val ports = wiring.receipts?.let { receipts -> wiring.tef?.let { receipts to it } }
        if (!canRequestTef || dialogOpen || ports == null) return
        val (source, desk) = ports
        notice = null
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishTef, open) } }
        tef =
            TefRequestState(
                source,
                ownScope,
                folioId,
                desk,
                shortcut,
                ::rereadAfterWrite,
                ::rereadAfterWrite,
                { receiptRequests?.reload() },
                { notice = it },
            )
    }

    /** "Voltar" ou "Fechar" de "Cartão TEF" (e o atalho do turno); sem resultado conhecido, relê a conta. */
    fun finishTef() {
        val form = tef ?: return
        if (form.busy) return
        form.close()
        tef = null
        if (form.unconfirmed) rereadAfterWrite()
    }

    /**
     * Abre "Reembolsar" para o recebimento [row], com o reembolsável sugerido; com outro diálogo aberto, nada. Com
     * [tefNotEnabled] (o servidor recusou a devolução integrada da venda TEF com `PAYMENT_TEF_NOT_ENABLED`), abre o
     * manual também na venda TEF.
     */
    fun startRefund(
        row: PaymentRow,
        tefNotEnabled: Boolean = false,
    ) {
        val source = wiring.payments
        val allowed = canRefund(row) || (tefNotEnabled && row.cardMode == TEF_MODE && refundableRow(row))
        if (!allowed || dialogOpen || source == null) return
        notice = null
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishRefund, open) } }
        refund =
            RefundState(source, ownScope, folioId, row, wiring.approveRefund, shortcut, ::refunded, ::rereadAfterWrite)
    }

    /** Abre "Devolver pelo provedor" para o recebimento integrado [row]; com outro diálogo aberto, nada. */
    fun startProviderRefund(row: PaymentRow) {
        val source = wiring.refunds
        if (!canProviderRefund(row) || dialogOpen || source == null) return
        notice = null
        val shortcut = wiring.openShift?.let { open -> { closeThenOpenShift(::finishProviderRefund, open) } }
        providerRefund =
            ProviderRefundState(
                source,
                ownScope,
                folioId,
                row,
                wiring.approveProviderRefund,
                shortcut,
                ::providerRefundSettled,
                ::rereadAfterWrite,
                { refundRequests?.reload() },
                tef = wiring.tef,
                readZone = { wiring.payments?.let { hotelZone(it) } },
                onManualRefund = { manualRefundAfterTefRefusal(row) },
            )
    }

    /** O "Reembolsar manualmente" da devolução TEF recusada com `PAYMENT_TEF_NOT_ENABLED`: troca de diálogo. */
    private fun manualRefundAfterTefRefusal(row: PaymentRow) {
        finishProviderRefund()
        if (providerRefund == null) startRefund(row, tefNotEnabled = true)
    }

    /** O pedido do diálogo chegou a `RECORDED` ou `FAILED`: a conta é relida uma vez, e a seção não a relê de novo. */
    private fun providerRefundSettled() {
        if (closed) return
        refundRequests?.skipNextFolioNotice()
        rereadAfterWrite()
    }

    /** "Voltar" ou "Fechar" da devolução pelo provedor (e o atalho do turno); sem resultado conhecido, relê a conta. */
    fun finishProviderRefund() {
        val form = providerRefund ?: return
        if (form.busy) return
        form.close()
        providerRefund = null
        if (form.unconfirmed || form.closeOnly) rereadAfterWrite()
    }

    /** "Voltar" ou "Fechar" do reembolso (e o atalho do turno); sem resultado conhecido, a conta é relida. */
    fun finishRefund() {
        val form = refund ?: return
        if (form.busy) return
        form.close()
        refund = null
        if (form.unconfirmed || form.closeOnly) rereadAfterWrite()
    }

    /** Abre "Pagador e limite"; com outro diálogo aberto, nada. */
    fun startAccount() {
        val source = wiring.account
        if (!canEditAccount || dialogOpen || source == null) return
        notice = null
        val canChoosePayer = COMPANIES_READ in wiring.permissions
        account =
            FolioAccountFormState(source, ownScope, folioId, canChoosePayer, ::accountSaved, ::rereadAfterWrite).also {
                it.start()
            }
    }

    /** "Voltar" de "Pagador e limite"; com o envio em curso, nada. */
    fun dismissAccount() {
        val form = account ?: return
        if (form.busy) return
        form.close()
        account = null
    }

    /** Abre "Reabrir conta"; com outro diálogo aberto, nada. */
    fun startReopen() {
        val source = wiring.account
        if (!canReopen || dialogOpen || source == null) return
        notice = null
        reopen = ReopenState(source, ownScope, folioId, wiring.approveReopen, ::reopened, ::rereadAfterWrite)
    }

    /** "Voltar" de "Reabrir conta"; com o envio em curso, nada; com o resultado desconhecido, relê a conta. */
    fun dismissReopen() {
        val form = reopen ?: return
        if (form.busy) return
        form.close()
        reopen = null
        if (form.unconfirmed) rereadAfterWrite()
    }

    /** Abre "Roteamento"; com outro diálogo aberto, nada. */
    fun startRouting() {
        if (!canRoute || dialogOpen) return
        val source = wiring.routing
        val reservation = view?.reservationId
        if (source == null || reservation == null) return
        notice = null
        routing =
            RoutingState(
                source,
                ownScope,
                folioId,
                reservation,
                wiring.permissions,
                sourceOpen = { view?.closed == false },
                onFolioClosed = ::rereadAfterWrite,
            ).also { it.start() }
    }

    /** "Fechar" do roteamento; com um envio em curso, nada. */
    fun dismissRouting() {
        val current = routing ?: return
        if (current.busy || current.form?.busy == true) return
        current.close()
        routing = null
    }

    fun close() {
        closed = true
        jobs.cancel()
        routing?.close()
        reopen?.close()
        account?.close()
        posting?.close()
        reversal?.close()
        payment?.close()
        refund?.close()
        providerRefund?.close()
        pix?.close()
        card?.close()
        cardAuthorizationRequest?.close()
        cardAuthorizationCapture?.close()
        cardAuthorizationRelease?.close()
        tefAuthorizationRequest?.close()
        tefAuthorizationCapture?.close()
        tefAuthorizationRelease?.close()
        tef?.close()
        preAuthorizations?.close()
        receiptRequests?.close()
        cardAuthorizations?.close()
        refundRequests?.close()
        corrections?.close()
        closePdf()
    }

    /** O diálogo sai antes do atalho: voltando à conta, não há diálogo morto. */
    private fun closeThenOpenShift(
        finish: () -> Unit,
        open: () -> Unit,
    ) {
        finish()
        open()
    }

    /** Pagador e limite trocados: o diálogo sai, a conta e a lista são relidas, e o aviso diz que foi feito. */
    private fun accountSaved() {
        account?.close()
        account = null
        rereadAfterWrite()
        notice = FolioText.ACCOUNT_SAVED
    }

    /** A conta foi reaberta: o diálogo sai, a conta e a lista são relidas, e o aviso diz que foi feito. */
    private fun reopened() {
        reopen?.close()
        reopen = null
        rereadAfterWrite()
        notice = FolioText.REOPEN_DONE
    }

    /** O reembolso deu certo: o diálogo sai, a conta e os pagamentos são relidos, e o aviso diz que foi feito. */
    private fun refunded() {
        refund?.close()
        refund = null
        rereadAfterWrite()
        notice = FolioText.REFUND_RECORDED
    }

    private suspend fun hotelZone(payments: PaymentSource): ZoneId? =
        try {
            payments.businessDay().zone
        } catch (
            // Sem o fuso, a validade cai para a data UTC.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    /** O recebimento deu certo: o diálogo sai, a conta é relida e o aviso traz o troco que o servidor devolveu. */
    private fun received(response: PaymentResponse) {
        payment?.close()
        payment = null
        rereadAfterWrite()
        val change = (response.change as? Option.Some)?.value?.let(::moneyOrNull)?.takeIf { it.amount.signum() > 0 }
        notice = FolioText.received(change?.let(MoneyInput::format))
    }

    /** O lançamento deu certo: o diálogo sai, a conta é relida e, roteado para outra conta, o aviso diz qual. */
    private fun posted(response: PostingResponse) {
        posting?.close()
        posting = null
        rereadAfterWrite()
        val target = response.folioId.toString()
        if (target != folioId) readRoutedNumber(target)
    }

    /** O estorno deu certo (o diálogo sai) ou a conta fechou (o diálogo fica com a mensagem): a conta é relida. */
    private fun reversalChanged() {
        val form = reversal
        if (form?.done == true) {
            form.close()
            reversal = null
            reversing = null
        }
        rereadAfterWrite()
    }

    /**
     * Depois de uma escrita (feita, recusada com a conta encerrada ou sem resultado conhecido): saldo, taxa e
     * lançamentos vêm do servidor, o extrato à vista é relido, e a lista das contas também.
     */
    private fun rereadAfterWrite() {
        if (closed) return
        reload()
        if (statementShown) showStatement()
        onWritten()
    }

    /** Depois de uma escrita das cauções (que já as relê): a conta, os pagamentos, o extrato à vista e a lista. */
    private fun rereadFolio() {
        if (closed) return
        readFolio()
        cardAuthorizations?.reread()
        if (statementShown) showStatement()
        onWritten()
    }

    private fun readRoutedNumber(target: String) {
        if (closed) return
        ownScope.launch {
            val text =
                try {
                    FolioText.routedTo(wiring.source.folio(target).number)
                } catch (
                    // A releitura falhou: o aviso diz só que foi para outra conta.
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    FolioText.ROUTED_ELSEWHERE
                }
            currentCoroutineContext().ensureActive()
            notice = text
        }
    }

    override fun toString() = "FolioState(loading=$loading, view=${view != null}, postings=${postings.size})"
}

private fun viewOf(folio: FolioResponse): FolioView {
    val ownerId = (folio.owner.id as? Option.Some)?.value?.toString()
    val reservationId = ownerId.takeIf { folio.owner.type == FolioOwnerDto.Type.RESERVATION }
    return FolioView(
        number = folio.number,
        owner = FolioText.owner(folio.owner.type),
        status = FolioText.status(folio.status),
        balance = FolioText.money(folio.balance),
        creditLimit = (folio.creditLimit as? Option.Some)?.value?.let(FolioText::money) ?: FolioText.NO_LIMIT,
        limitExceeded = folio.creditLimitExceeded,
        closed = folio.status == FolioResponse.Status.CLOSED,
        reservationId = reservationId,
    )
}

/**
 * Os lançamentos na ordem do servidor, com cada taxa de serviço logo abaixo do item a que pertence. Os itens do topo
 * são os que não são taxa de um lançamento presente; a taxa que aponta outra taxa (ou um lançamento ausente) fica no
 * topo, nunca some.
 */
private fun rowsOf(postings: List<PostingResponse>): List<PostingRow> {
    val ids = postings.map { it.id }.toSet()
    val descriptions = postings.associate { it.id.toString() to it.description }
    val items = postings.filter { it.chargedItem() !in ids }.map { it.id }.toSet()
    val charges = postings.filter { it.chargedItem() in items }.groupBy { it.chargedItem() }
    return postings
        .filter { it.chargedItem() !in items }
        .flatMap { item ->
            listOf(rowOf(item, nested = false, descriptions)) +
                charges[item.id].orEmpty().map { rowOf(it, nested = true, descriptions) }
        }
}

private fun PostingResponse.chargedItem() = (serviceChargeForPostingId as? Option.Some)?.value

/** A linha do lançamento; [descriptions] são as da conta, para o "Corrige: …" do ajuste e do estorno. */
private fun rowOf(
    posting: PostingResponse,
    nested: Boolean,
    descriptions: Map<String, String>,
): PostingRow {
    val remaining = (posting.remainingAmount as? Option.Some)?.value?.let(::moneyOrNull)
    val open = !posting.isReversed() && remaining != null && remaining.amount.signum() != 0
    val charge = posting.chargedItem() != null
    val corrected = (posting.correctsId as? Option.Some)?.value?.takeIf { posting.type in LINKED_CORRECTIONS }
    return PostingRow(
        id = posting.id.toString(),
        date = FolioText.date(posting.businessDate),
        description = posting.description,
        type = FolioText.postingType(posting.type),
        quantity = FolioText.quantity(posting.quantity),
        amount = FolioText.money(posting.amount),
        reversed = posting.isReversed(),
        serviceCharge = nested,
        reversible = posting.type == REGULAR && !posting.isReversed(),
        remaining = remaining,
        adjustable = open && posting.type == REGULAR,
        serviceChargeRemovable = open && charge,
        transferable = open && !charge && (posting.type == REGULAR || posting.type == TRANSFER_IN),
        corrects = corrected?.let { descriptions[it.toString()] },
    )
}

private fun PostingResponse.isReversed() = (reversedBy as? Option.Some)?.value != null

internal fun paymentRowOf(payment: PaymentResponse): PaymentRow {
    val brand = (payment.cardBrand as? Option.Some)?.value?.takeIf { it.isNotBlank() }
    val last4 = (payment.cardLast4 as? Option.Some)?.value?.takeIf { it.isNotBlank() }
    val cardResponse = (payment.card as? Option.Some)?.value
    val tef = cardResponse?.mode == TEF_MODE
    val refunded =
        (payment.refundedAmount as? Option.Some)?.value?.let(::moneyOrNull)?.takeIf { it.amount.signum() > 0 }
    val refundable =
        (payment.refundableAmount as? Option.Some)?.value?.let(::moneyOrNull)?.takeIf {
            payment.type == PAYMENT && it.amount.signum() > 0
        }
    return PaymentRow(
        id = payment.id.toString(),
        date = FolioText.date(payment.businessDate),
        type = FolioText.paymentType(payment.type),
        method = FolioText.paymentMethod(payment.method),
        methodCode = PaymentMethod.entries.firstOrNull { it.name == payment.method },
        card = listOfNotNull(brand, last4?.let { "final $it" }).joinToString(" ").takeIf { it.isNotEmpty() },
        cardSale = CardText.sale(cardResponse),
        amount = FolioText.money(payment.amount),
        refunded = refunded?.let(MoneyInput::format),
        refundable = refundable,
        deposit = payment.deposit,
        cardMode = cardResponse?.mode,
        saleNsu = (payment.nsu as? Option.Some)?.value?.takeIf { tef && it.isNotBlank() },
        saleTerminal = (cardResponse?.terminalId as? Option.Some)?.value?.takeIf { tef && it.isNotBlank() },
        capture = (payment.cardPreAuthorizationId as? Option.Some)?.value != null,
    )
}

/** O decimal do servidor como `Money`; fora do formato do contrato, nulo. */
internal fun moneyOrNull(decimal: String): Money? =
    try {
        Money.parse(decimal)
    } catch (_: IllegalArgumentException) {
        null
    }

private fun statementViewOf(
    response: FolioStatementResponse,
    audience: StatementAudience,
) = StatementView(
    audience = FolioText.audience(audience),
    days = response.days.map(::dayOf),
    charges = FolioText.money(response.chargesTotal),
    payments = FolioText.money(response.paymentsTotal),
    balance = FolioText.money(response.balance),
)

private fun dayOf(day: StatementDayResponse) =
    StatementDayView(
        date = FolioText.date(day.businessDate),
        lines = day.lines.map(::lineOf),
        charges = FolioText.money(day.charges),
        payments = FolioText.money(day.payments),
        balanceAtEnd = FolioText.money(day.balanceAtEnd),
    )

/** Só o motivo do bloco interno vem à tela: usuários, aprovadores e demais ids nunca. */
private fun lineOf(line: StatementLineResponse) =
    StatementLineView(
        date = FolioText.date(line.businessDate),
        description = line.description,
        kind = FolioText.statementKind(line.kind),
        amount = FolioText.money(line.amount),
        reason = ((line.internal as? Option.Some)?.value?.reason as? Option.Some)?.value?.takeIf { it.isNotBlank() },
    )

private fun apiErrorOf(e: Throwable): ApiError = e as? ApiError ?: ApiError.Network(e)
