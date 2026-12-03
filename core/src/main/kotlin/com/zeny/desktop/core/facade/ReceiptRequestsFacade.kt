package com.zeny.desktop.core.facade

import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.core.types.toApi
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.model.CardRequest
import com.zeny.desktop.sdk.model.CardResponse
import com.zeny.desktop.sdk.model.CardResultRequest
import com.zeny.desktop.sdk.model.ListReceiptRequestsParamStatus
import com.zeny.desktop.sdk.model.ReceiptRequestPixResponse
import com.zeny.desktop.sdk.model.ReceiptRequestResponse
import com.zeny.desktop.sdk.model.RequestReceiptRequest
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import kotlin.uuid.Uuid

/** As situações de um pedido de recebimento que o filtro da lista aceita. */
enum class ReceiptRequestStatus(
    internal val wire: ListReceiptRequestsParamStatus,
) {
    AWAITING_PAYMENT(ListReceiptRequestsParamStatus.AWAITING_PAYMENT),
    UNALLOCATED(ListReceiptRequestsParamStatus.UNALLOCATED),
    RECORDED(ListReceiptRequestsParamStatus.RECORDED),
}

/** O pedido de Pix da recepção: o valor, o sinal e a validade em minutos (ADR 0014: sempre explícita). */
data class ReceiptRequestInput(
    val amount: Money,
    val deposit: Boolean = false,
    val expiresInMinutes: Int = DEFAULT_EXPIRY_MINUTES,
)

/** O que o pedido de Pix tem de errado; a tela escolhe o texto. */
enum class ReceiptRequestProblem { AMOUNT, EXPIRY }

/** Valor de 0,01 a 1.000.000,00 e validade de 1 a 10080 minutos: as regras da fachada, para a tela avisar antes. */
fun ReceiptRequestInput.problems(): Set<ReceiptRequestProblem> =
    buildSet {
        if (amount.amount < MIN_AMOUNT || amount.amount > MAX_AMOUNT) add(ReceiptRequestProblem.AMOUNT)
        if (expiresInMinutes !in MIN_EXPIRY_MINUTES..MAX_EXPIRY_MINUTES) add(ReceiptRequestProblem.EXPIRY)
    }

/** A cobrança Pix do pedido. O `toString()` não mostra o [copyAndPaste]. */
data class ReceiptRequestPix(
    val txid: String,
    val copyAndPaste: String?,
    val expiresAt: String,
    val chargeStatus: String,
    val requestStatus: String,
    val held: Boolean,
) {
    override fun toString(): String =
        "ReceiptRequestPix(txid=$txid, expiresAt=$expiresAt, chargeStatus=$chargeStatus, " +
            "requestStatus=$requestStatus, held=$held)"
}

/** A forma do pedido de cartão: crédito ou débito. */
enum class CardMethod(
    internal val wire: RequestReceiptRequest.Method,
) {
    CREDIT(RequestReceiptRequest.Method.CREDIT_CARD),
    DEBIT(RequestReceiptRequest.Method.DEBIT_CARD),
}

/** O pedido de cartão no terminal Smart POS: valor, forma, apelido do [terminal] (da lista do servidor) e sinal. */
data class CardReceiptInput(
    val amount: Money,
    val method: CardMethod,
    val terminal: String,
    val deposit: Boolean = false,
) {
    // O terminal é dado da tela (ADR 0017): o toString não o mostra.
    override fun toString(): String = "CardReceiptInput(method=$method, amount=$amount, deposit=$deposit)"
}

/** O que o pedido de cartão tem de errado; a tela escolhe o texto. */
enum class CardReceiptProblem { AMOUNT, TERMINAL }

/** Valor de 0,01 a 1.000.000,00 e terminal `^[A-Z0-9_-]{1,32}$`: as regras da fachada, para a tela avisar antes. */
fun CardReceiptInput.problems(): Set<CardReceiptProblem> =
    buildSet {
        if (amount.amount < MIN_AMOUNT || amount.amount > MAX_AMOUNT) add(CardReceiptProblem.AMOUNT)
        if (!TERMINAL_PATTERN.matches(terminal)) add(CardReceiptProblem.TERMINAL)
    }

/** O pedido de cartão no terminal TEF da estação: valor, forma e sinal; sem terminal (é o do reporte). */
data class TefReceiptInput(
    val amount: Money,
    val method: CardMethod,
    val deposit: Boolean = false,
)

/** Valor de 0,01 a 1.000.000,00: a regra da fachada, para a tela avisar antes. */
fun TefReceiptInput.problems(): Set<CardReceiptProblem> =
    buildSet { if (amount.amount < MIN_AMOUNT || amount.amount > MAX_AMOUNT) add(CardReceiptProblem.AMOUNT) }

/**
 * O resultado da venda no terminal TEF, como o `card-result` o recebe. Os campos opcionais nulos não vão no corpo.
 * Tudo, menos [approved] e [amount], é dado da tela (ADR 0017): o `toString()` não o mostra.
 */
@Suppress("LongParameterList") // espelha o `CardResultRequest` do contrato
data class CardResultInput(
    val terminalId: String,
    val approved: Boolean,
    val amount: Money,
    val nsu: String? = null,
    val authorizationCode: String? = null,
    val brand: String? = null,
    val last4: String? = null,
    val acquirer: String? = null,
    val declineCode: String? = null,
) {
    override fun toString(): String = "CardResultInput(approved=$approved, amount=$amount)"
}

/**
 * O cartão do pedido. [terminalId] e [acquirer] são dados da tela (ADR 0017): o `toString()` não os mostra.
 * Os textos são os do contrato.
 */
data class ReceiptRequestCard(
    val mode: String,
    val chargeStatus: String,
    val held: Boolean?,
    val requestStatus: String?,
    val terminalId: String?,
    val acquirer: String?,
    val verification: String?,
) {
    override fun toString(): String =
        "ReceiptRequestCard(mode=$mode, chargeStatus=$chargeStatus, held=$held, requestStatus=$requestStatus, " +
            "verification=$verification)"
}

/** Um pedido de recebimento; [status] e [method] são o texto do contrato. */
data class ReceiptRequest(
    val id: String,
    val folioId: String,
    val amount: Money,
    val deposit: Boolean,
    val method: String,
    val status: String,
    val requestedAt: String,
    val requestedBy: String,
    val confirmedAt: String?,
    val paymentId: String?,
    val pix: ReceiptRequestPix?,
    val card: ReceiptRequestCard? = null,
)

/** Uma página de pedidos; [nextCursor] nulo é a última. */
data class ReceiptRequestPage(
    val items: List<ReceiptRequest>,
    val nextCursor: String?,
)

internal const val DEFAULT_EXPIRY_MINUTES = 30

private const val PAGE_SIZE = 50
private const val MIN_EXPIRY_MINUTES = 1
private const val MAX_EXPIRY_MINUTES = 10080
internal val TERMINAL_PATTERN = Regex("^[A-Z0-9_-]{1,32}$")
private val RESULT_TERMINAL_PATTERN = Regex("^[A-Za-z0-9_-]{1,32}$")
private val RESULT_CODE_PATTERN = Regex("^[A-Za-z0-9]{1,20}$")
private val RESULT_BRAND_PATTERN = Regex("^[A-Za-z ]{1,20}$")
private val RESULT_LAST4_PATTERN = Regex("^\\d{4}$")
private val RESULT_ACQUIRER_PATTERN = Regex("^[A-Za-z0-9_]{1,30}$")
private val RESULT_DECLINE_PATTERN = Regex("^[A-Za-z0-9]{1,6}$")
private const val MAX_RESULT_DIGITS = 12
internal val MIN_AMOUNT = BigDecimal("0.01")
internal val MAX_AMOUNT = BigDecimal("1000000.00")

/**
 * Os pedidos de recebimento de uma conta (Pix e cartão): os pedidos, os terminais, a página (com filtro e cursor),
 * a leitura e a alocação. As escritas levam `Idempotency-Key` pela `Intent`. O Pix tem a validade sempre explícita;
 * o cartão é sempre `SMART_POS` e sem validade.
 * Valor fora de 0,01 a 1.000.000,00, validade fora de 1 a 10080 minutos e `id` que não é UUID lançam
 * [LocalValidationException] antes da rede, sem o valor na mensagem. O copia e cola só vem na leitura e nunca sai
 * em `toString()`: quem o recebe não o loga.
 */
class ReceiptRequestsFacade internal constructor(
    private val billing: BillingApi,
    private val executor: ApiExecutor,
) {
    suspend fun request(
        folioId: String,
        input: ReceiptRequestInput,
        intent: Intent,
    ): ReceiptRequest {
        val folio = idOf(folioId, "conta")
        val problems = input.problems()
        if (problems.isNotEmpty()) throw LocalValidationException("pedido de recebimento inválido: $problems")
        val body =
            RequestReceiptRequest(
                amount = input.amount.toApi(),
                deposit = Option.Some(input.deposit),
                expiresInMinutes = Option.Some(input.expiresInMinutes),
                method = RequestReceiptRequest.Method.PIX,
            )
        return executor
            .execute(intent) { billing.requestReceipt(folio, it.requireIdempotencyKey(), body, it.headers) }
            .value
            .toDomain()
    }

    /** O pedido de cartão no terminal Smart POS; a validade é a do modo no servidor (sem `expiresInMinutes`). */
    suspend fun requestCard(
        folioId: String,
        input: CardReceiptInput,
        intent: Intent,
    ): ReceiptRequest {
        val folio = idOf(folioId, "conta")
        val problems = input.problems()
        if (problems.isNotEmpty()) throw LocalValidationException("pedido de cartão inválido: $problems")
        val body =
            RequestReceiptRequest(
                amount = input.amount.toApi(),
                card =
                    Option.Some(
                        CardRequest(mode = CardRequest.Mode.SMART_POS, terminal = Option.Some(input.terminal)),
                    ),
                deposit = Option.Some(input.deposit),
                method = input.method.wire,
            )
        return executor
            .execute(intent) { billing.requestReceipt(folio, it.requireIdempotencyKey(), body, it.headers) }
            .value
            .toDomain()
    }

    /** O pedido de cartão no terminal TEF da estação (`card.mode` `TEF`, sem `terminal` nem validade). */
    suspend fun requestTef(
        folioId: String,
        input: TefReceiptInput,
        intent: Intent,
    ): ReceiptRequest {
        val folio = idOf(folioId, "conta")
        val problems = input.problems()
        if (problems.isNotEmpty()) throw LocalValidationException("pedido de cartão inválido: $problems")
        val body =
            RequestReceiptRequest(
                amount = input.amount.toApi(),
                card = Option.Some(CardRequest(mode = CardRequest.Mode.TEF)),
                deposit = Option.Some(input.deposit),
                method = input.method.wire,
            )
        return executor
            .execute(intent) { billing.requestReceipt(folio, it.requireIdempotencyKey(), body, it.headers) }
            .value
            .toDomain()
    }

    /**
     * Reporta o resultado da venda no terminal TEF e devolve o `outcome` do contrato como veio (valor desconhecido
     * passa). As falhas são o `ApiError` do executor, sem reclassificar.
     */
    suspend fun reportCardResult(
        folioId: String,
        receiptRequestId: String,
        input: CardResultInput,
        intent: Intent,
    ): String {
        val folio = idOf(folioId, "conta")
        val request = idOf(receiptRequestId, "pedido")
        if (!input.isValid()) throw LocalValidationException("resultado de cartão inválido")
        val body =
            CardResultRequest(
                acquirer = input.acquirer.toOption(),
                amount = input.amount.toApi(),
                approved = input.approved,
                authorizationCode = input.authorizationCode.toOption(),
                brand = input.brand.toOption(),
                declineCode = input.declineCode.toOption(),
                last4 = input.last4.toOption(),
                nsu = input.nsu.toOption(),
                terminalId = input.terminalId,
            )
        return executor
            .execute(intent) {
                billing.reportCardResult(folio, request, it.requireIdempotencyKey(), body, it.headers)
            }.value
            .outcome
    }

    /** Os apelidos dos terminais Smart POS, na ordem do servidor; vazia sem provedor de cartão. */
    suspend fun cardTerminals(): List<String> =
        executor.execute { billing.listCardTerminals(it.headers) }.value.map { it.terminal }

    suspend fun page(
        folioId: String,
        status: ReceiptRequestStatus?,
        cursor: String? = null,
    ): ReceiptRequestPage {
        val folio = idOf(folioId, "conta")
        val page =
            executor
                .execute { billing.listReceiptRequests(folio, status?.wire, cursor, PAGE_SIZE, it.headers) }
                .value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return ReceiptRequestPage(page.items.map { it.toDomain() }, next)
    }

    suspend fun get(
        folioId: String,
        id: String,
    ): ReceiptRequest {
        val folio = idOf(folioId, "conta")
        val request = idOf(id, "pedido")
        return executor.execute { billing.getReceiptRequest(folio, request, it.headers) }.value.toDomain()
    }

    /** Registra o pedido `UNALLOCATED` na conta, no turno aberto de quem aloca; sem corpo. */
    suspend fun allocate(
        folioId: String,
        id: String,
        intent: Intent,
    ): ReceiptRequest {
        val folio = idOf(folioId, "conta")
        val request = idOf(id, "pedido")
        return executor
            .execute(intent) {
                billing.allocateReceiptRequest(folio, request, it.requireIdempotencyKey(), it.headers)
            }.value
            .toDomain()
    }

    private fun idOf(
        id: String,
        what: String,
    ): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")
}

private fun String?.toOption(): Option<String?> = if (this == null) Option.Undefined else Option.Some(this)

private fun CardResultInput.isValid(): Boolean =
    RESULT_TERMINAL_PATTERN.matches(terminalId) &&
        TefReceiptInput(amount, CardMethod.CREDIT).problems().isEmpty() &&
        (nsu == null || isCode(nsu)) &&
        (authorizationCode == null || isCode(authorizationCode)) &&
        (brand == null || RESULT_BRAND_PATTERN.matches(brand)) &&
        (last4 == null || RESULT_LAST4_PATTERN.matches(last4)) &&
        (acquirer == null || RESULT_ACQUIRER_PATTERN.matches(acquirer)) &&
        (declineCode == null || RESULT_DECLINE_PATTERN.matches(declineCode))

private fun isCode(text: String): Boolean =
    RESULT_CODE_PATTERN.matches(text) && text.count { it.isDigit() } <= MAX_RESULT_DIGITS

private fun <T> Option<T?>.value(): T? = (this as? Option.Some)?.value

private fun ReceiptRequestPixResponse.toDomain() =
    ReceiptRequestPix(
        txid = txid,
        copyAndPaste = copyAndPaste.value()?.takeIf { it.isNotBlank() },
        expiresAt = expiresAt,
        chargeStatus = chargeStatus,
        requestStatus = requestStatus,
        held = held,
    )

private fun CardResponse.toDomain() =
    ReceiptRequestCard(
        mode = mode,
        chargeStatus = chargeStatus,
        held = held.value(),
        requestStatus = requestStatus.value(),
        terminalId = terminalId.value(),
        acquirer = acquirer.value(),
        verification = verification.value(),
    )

internal fun ReceiptRequestResponse.toDomain() =
    ReceiptRequest(
        id = id.toString(),
        folioId = folioId.toString(),
        amount = Money.parse(amount),
        deposit = deposit,
        method = method,
        status = status,
        requestedAt = requestedAt,
        requestedBy = requestedBy.toString(),
        confirmedAt = confirmedAt.value(),
        paymentId = paymentId.value()?.toString(),
        pix = pix.value()?.toDomain(),
        card = card.value()?.toDomain(),
    )
