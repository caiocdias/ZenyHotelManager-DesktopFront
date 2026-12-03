package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.TefOperation
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefSale
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptInput
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.TefReceiptInput
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.math.BigDecimal
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveCardRefundCheck"
private const val SMART_POS_TERMINAL = "RECEPCAO_01"
private const val TEF_TERMINAL = "TEF-VERIF"
private const val OPEN_PAGE_SIZE = 50
private const val CEILING_SECONDS = 120L
private const val PAUSE_MILLIS = 5_000L
private const val PROMPT_WAIT_MILLIS = 10_000L
private const val POLL_MILLIS = 50L
private const val MIN_CENTS = 3_000
private const val CENTS_RANGE = 9_000
private const val CENTS_PER_UNIT = 100
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"
private const val REASON = "Verificacao ao vivo do estorno de cartao"

/**
 * Verificação ao vivo do estorno de cartão pelo provedor (M8 E14) contra o `zeny-front` com o provedor falso e o TEF
 * habilitado, como a Recepcionista (`ZENY_LIVE_VIEWER_*`), numa conta aberta de reserva: (1) uma venda Smart POS
 * (aprovada pela ação do mock) é estornada pelo valor total; a ação aprova o estorno (`aprovar estorno <id>`) e o
 * pedido fica `RECORDED`, com o reembolso na conta e o saldo de volta ao de antes da venda; outra venda tem o estorno
 * recusado (`recusar estorno <id>`) e fica `FAILED`, com o texto em pt-BR sem código cru; (2) uma venda TEF pelo
 * simulador é estornada: o pedido volta `CLIENT_REPORT` com o prazo, o `TefSaleFlow` estorna no simulador pelo NSU da
 * venda lido no pagamento e reporta com o NSU do estorno; o reporte dá `RECORDED` e o pedido fica `RECORDED`. Se o
 * servidor pede aprovação, aprova com `ZENY_LIVE_APPROVER_*`. Nada de NSU, autorização nem terminal é impresso.
 *
 * **Grava na demonstração:** três vendas de cartão e três pedidos de devolução na última conta aberta de reserva e,
 * se não houver, um turno de caixa aberto. Só contra endereço local. Pulada sem o opt-in `ZENY_LIVE_CARD_REFUND=1`;
 * com ele, a falta de credencial **falha**. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a;
 * ZENY_LIVE_CARD_REFUND=1 timeout 900 ./gradlew :app:test --tests '*LiveCardRefundCheck*' --rerun)`
 */
class LiveCardRefundCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_CARD_REFUND") == "1", "sem ZENY_LIVE_CARD_REFUND=1: pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun aSmartPosRefundIsRecordedAndARefusedOneFails() {
        val connection = login()
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val refunds = checkNotNull(connection.refundRequestSource()) { "a conexão não tem devoluções" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val folioId = prepare(connection)

            val balanceBefore = BigDecimal(runBlocking { folios.folio(folioId) }.balance)
            val amount = randomAmount()
            val paymentId = sellSmartPos(receipts, folioId, amount)
            val row = paymentRow(payments, folioId, paymentId)
            assertEquals("SMART_POS", row.cardMode, "o pagamento devia ser da venda Smart POS")
            assertEquals(Money.parse(amount), row.refundable, "o reembolsável é o total da venda")

            val approved = requestRefund(connection, refunds, folioId, paymentId, amount)
            assertEquals("AWAITING_REFUND", approved.status)
            FakePspAction.decide("aprovar", "estorno", awaitListed("EST", amount))
            val recorded = await(refunds, folioId, approved.id, "estorno aprovado") { it.status == "RECORDED" }
            assertNotNull(recorded.refundPaymentId, "o estorno RECORDED devia trazer o reembolso")
            assertEquals(
                balanceBefore,
                BigDecimal(runBlocking { folios.folio(folioId) }.balance),
                "a venda e o estorno se anulam no saldo",
            )
            println("$LIVE_TAG: estorno Smart POS de $amount RECORDED; o saldo voltou ao de antes da venda")

            val refusedAmount = randomAmount()
            val refusedPayment = sellSmartPos(receipts, folioId, refusedAmount)
            val refused = requestRefund(connection, refunds, folioId, refusedPayment, refusedAmount)
            FakePspAction.decide("recusar", "estorno", awaitListed("EST", refusedAmount))
            val failed = await(refunds, folioId, refused.id, "estorno recusado") { it.status == "FAILED" }
            val text = assertNotNull(RefundRequestText.failure(failed.failureCode), "a recusa devia ter texto")
            assertFalse(failed.failureCode.orEmpty().let { it.isNotEmpty() && it in text }, "código cru: $text")
            assertEquals(Money.parse(refusedAmount), paymentRow(payments, folioId, refusedPayment).refundable)
            println("$LIVE_TAG: estorno Smart POS recusado FAILED: $text")
        } finally {
            close(connection)
        }
    }

    @Test
    fun aTefRefundIsReportedWithTheRefundNsuAndRecorded() {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val refunds = checkNotNull(connection.refundRequestSource()) { "a conexão não tem devoluções" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val folioId = prepare(connection)
            val simulator = TefSimulator(MemoryTefSimulatorStore())
            val flow = TefSaleFlow(simulator, MemoryTefJournal(), scope)

            val amount = randomAmount()
            val input = TefReceiptInput(Money.parse(amount), CardMethod.CREDIT)
            val requested = runBlocking { receipts.requestTef(folioId, input, Intent()) }
            val sale = TefSale(UUID.randomUUID().toString(), Money.parse(amount), CardMethod.CREDIT, TEF_TERMINAL)
            val sold = choose(simulator) { flow.run(receipts, folioId, requested.id, sale) }
            assertIs<TefSaleOutcome.Recorded>(sold, "a venda TEF")
            val paymentId = assertNotNull(runBlocking { receipts.get(folioId, requested.id) }.paymentId)
            val row = paymentRow(payments, folioId, paymentId)
            assertEquals("TEF", row.cardMode)
            val saleNsu = assertNotNull(row.saleNsu, "o pagamento TEF devia trazer o NSU da venda")
            println("$LIVE_TAG: venda TEF de $amount RECORDED")

            val pending = requestRefund(connection, refunds, folioId, paymentId, amount)
            assertEquals("CLIENT_REPORT", pending.provider?.sending, "o estorno TEF é reportado pelo cliente")
            assertNotNull(pending.provider?.expiresAt, "o estorno TEF devia trazer o prazo")

            val reports = mutableListOf<String?>()
            val spying = SpyingRefunds(refunds) { reports += it }
            val op = TefOperation(UUID.randomUUID().toString(), TefOperationKind.REFUND, pending.amount, TEF_TERMINAL)
            val outcome = choose(simulator) { flow.runRefund(spying, folioId, pending.id, op, saleNsu) }
            assertIs<TefSaleOutcome.Recorded>(outcome, "o estorno TEF reportado")
            assertTrue(reports.isNotEmpty() && reports.all { it != null && it != saleNsu }, "o NSU do estorno")
            val recorded = await(refunds, folioId, pending.id, "estorno TEF") { it.status == "RECORDED" }
            assertNotNull(recorded.refundPaymentId, "o estorno RECORDED devia trazer o reembolso")
            println("$LIVE_TAG: estorno TEF de $amount reportado (RECORDED) e registrado")
        } finally {
            scope.cancel()
            close(connection)
        }
    }

    /** A porta das devoluções que anota o NSU de cada reporte, sem imprimi-lo. */
    private class SpyingRefunds(
        private val delegate: RefundRequestSource,
        private val onReport: (String?) -> Unit,
    ) : RefundRequestSource by delegate {
        override suspend fun reportCardResult(
            folioId: String,
            refundRequestId: String,
            input: CardResultInput,
            intent: Intent,
        ): String {
            onReport(input.nsu)
            return delegate.reportCardResult(folioId, refundRequestId, input, intent)
        }
    }

    /** Roda [operation] e escolhe "Aprovar" no simulador assim que ele mostra a operação. */
    private fun choose(
        simulator: TefSimulator,
        operation: suspend () -> TefSaleOutcome,
    ): TefSaleOutcome =
        runBlocking {
            val running = async { operation() }
            var waited = 0L
            while (simulator.prompt == null) {
                if (waited >= PROMPT_WAIT_MILLIS) fail("o simulador não recebeu a operação em ${PROMPT_WAIT_MILLIS}ms")
                delay(POLL_MILLIS)
                waited += POLL_MILLIS
            }
            simulator.choose(true)
            running.await()
        }

    /** Vende no Smart POS, aprova pela ação do mock e devolve o id do pagamento. */
    private fun sellSmartPos(
        receipts: ReceiptRequestSource,
        folioId: String,
        amount: String,
    ): String {
        val input = CardReceiptInput(Money.parse(amount), CardMethod.CREDIT, SMART_POS_TERMINAL)
        val requested = runBlocking { receipts.requestCard(folioId, input, Intent()) }
        FakePspAction.decide("aprovar", "terminal", awaitListed("ORD", amount))
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last: ReceiptRequest = requested
        while (last.status != "RECORDED") {
            if (System.nanoTime() >= end) fail("venda: sem RECORDED em ${CEILING_SECONDS}s; última: ${last.status}")
            Thread.sleep(PAUSE_MILLIS)
            last = runBlocking { receipts.get(folioId, requested.id) }
        }
        println("$LIVE_TAG: venda Smart POS de $amount RECORDED")
        return assertNotNull(last.paymentId, "o pedido RECORDED devia trazer o pagamento")
    }

    private fun requestRefund(
        connection: CoreConnection,
        refunds: RefundRequestSource,
        folioId: String,
        paymentId: String,
        amount: String,
    ): RefundRequest {
        val action = refunds.request(folioId, paymentId, ProviderRefundInput(Money.parse(amount), REASON), Intent())
        val response =
            runBlocking {
                try {
                    action.run(null)
                } catch (required: ApiError.ApprovalRequired) {
                    println("$LIVE_TAG: o estorno exigiu aprovação; aprovando com o aprovador do ambiente")
                    val input = ApprovalInput(env("ZENY_LIVE_APPROVER_LOGIN"), env("ZENY_LIVE_APPROVER_PIN"), REASON)
                    action.run(connection.grant(required, input))
                }
            }
        println("$LIVE_TAG: estorno de $amount pedido (${response.value.status})")
        return response.value
    }

    /** A linha do pagamento como a conta a monta (`paymentRowOf`): o modo, o NSU e o reembolsável. */
    private fun paymentRow(
        payments: PaymentSource,
        folioId: String,
        paymentId: String,
    ): PaymentRow =
        paymentRowOf(
            assertNotNull(
                runBlocking { payments.payments(folioId) }.firstOrNull { it.id.toString() == paymentId },
                "o pagamento $paymentId não apareceu na conta",
            ),
        )

    private fun await(
        refunds: RefundRequestSource,
        folioId: String,
        id: String,
        what: String,
        done: (RefundRequest) -> Boolean,
    ): RefundRequest {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = runBlocking { refunds.get(folioId, id) }
        while (!done(last)) {
            if (System.nanoTime() >= end) fail("$what: sem a situação final em ${CEILING_SECONDS}s: ${last.status}")
            Thread.sleep(PAUSE_MILLIS)
            last = runBlocking { refunds.get(folioId, id) }
        }
        return last
    }

    /** O id do pedido pendente no mock ([prefix] `ORD` ou `EST`) com este valor, único por execução. */
    private fun awaitListed(
        prefix: String,
        amount: String,
    ): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var listed = ""
        while (System.nanoTime() < end) {
            listed = FakePspAction.run("listar").second
            val line =
                listed.lines().firstOrNull {
                    it.trim().startsWith(prefix) && Regex("""\bvalor ${Regex.escape(amount)}\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("o pedido $prefix de $amount não chegou ao mock em ${CEILING_SECONDS}s; a ação lista:\n$listed")
    }

    /** Garante o turno e devolve a **última** conta aberta de reserva. */
    private fun prepare(connection: CoreConnection): String {
        val cashier = checkNotNull(connection.cashierSource()) { "a conexão não tem caixa" }
        if (runBlocking { cashier.currentShift() } == null) {
            val point = runBlocking { cashier.cashPoints() }.firstOrNull { it.name == "Recepção" } ?: fail(NO_POINT)
            val shift = runBlocking { cashier.openShift(point.id.toString(), Money.parse("0.00"), Intent()) }
            println("$LIVE_TAG: turno ${shift.number} aberto com fundo zero")
        }
        val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
        return runBlocking {
            val pager = CursorPager(OPEN_PAGE_SIZE) { cursor, limit -> folios.openFolioPage(cursor, limit) }
            var last: FolioResponse? = null
            while (pager.hasMore) {
                last = pager.next().lastOrNull { it.owner.type == FolioOwnerDto.Type.RESERVATION } ?: last
            }
            (last ?: fail(NO_FOLIO)).id.toString()
        }
    }

    private fun randomAmount(): String {
        val cents = MIN_CENTS + Random.nextInt(CENTS_RANGE)
        return "${cents / CENTS_PER_UNIT}.${(cents % CENTS_PER_UNIT).toString().padStart(2, '0')}"
    }

    private fun login(): CoreConnection {
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        val refused =
            runCatching {
                runBlocking { connection.login(env("ZENY_LIVE_VIEWER_LOGIN"), env("ZENY_LIVE_VIEWER_PASSWORD")) }
            }.exceptionOrNull()
        if (connection.state.value is SessionState.Active) return connection
        connection.close()
        fail("o login da Recepcionista foi recusado (${refused?.javaClass?.simpleName}: ${refused?.message})")
    }

    private fun close(connection: CoreConnection) {
        runCatching { runBlocking { connection.logout() } }
        connection.close()
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
