package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.TefSale
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.TefReceiptInput
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LIVE_TAG = "LiveTefCheck"
private const val TERMINAL = "TEF-VERIF"
private const val OPEN_PAGE_SIZE = 50
private const val PROMPT_WAIT_MILLIS = 10_000L
private const val POLL_MILLIS = 50L
private const val RECORD_WAIT_MILLIS = 15_000L
private const val RECORD_POLL_MILLIS = 250L
private const val MIN_CENTS = 1_000
private const val CENTS_RANGE = 8_000
private const val CENTS_PER_UNIT = 100
private const val NSU_DIGITS = 9
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"

/** O pedido TEF feito: a conta, o pedido e o valor. */
private class Ordered(
    val folioId: String,
    val request: ReceiptRequest,
    val amount: String,
)

/**
 * Verificação ao vivo do cartão no terminal TEF (M8 E03) contra o `zeny-front` com o TEF habilitado, como a
 * Recepcionista (`ZENY_LIVE_VIEWER_*`), pelo `core` e pelo simulador sem tela: (1) aprovado, o `TefSaleFlow` dá
 * `RECORDED` e a conta tem o pagamento com `card.mode` `TEF` e `verification` `UNVERIFIED` ("não verificado");
 * (2) recusado, `DECLINED` e o saldo não muda; (3) o mesmo reporte repetido (mesmo NSU e terminal, chave nova) dá o
 * mesmo `outcome` e a conta tem um pagamento só dessa venda. Nada de NSU, autorização nem terminal é impresso.
 *
 * **Grava na demonstração:** dois pagamentos por cartão TEF e um pedido recusado na última conta aberta de reserva
 * e, se não houver, um turno de caixa aberto (deixado aberto). Pulada sem o opt-in `ZENY_LIVE_TEF=1`; com ele, a falta
 * de credencial **falha**. Credenciais só do ambiente, nunca impressas. Comando, só num subshell: `(set -a; . <arquivo
 * 600>; set +a; ZENY_LIVE_TEF=1 timeout 600 ./gradlew :app:test --tests '*LiveTefCheck*' --rerun)`
 */
class LiveTefCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_TEF") == "1", "sem ZENY_LIVE_TEF=1: verificação pulada")
    }

    @Test
    fun anApprovedSaleIsRecordedAsAnUnverifiedTefPayment() {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val folioId = prepare(connection)
            val amount = randomAmount()
            val requested = requestTef(receipts, folioId, amount).request

            val outcome = sell(scope, receipts, Ordered(folioId, requested, amount), approve = true)
            val recorded = assertIs<TefSaleOutcome.Recorded>(outcome, "o desfecho da venda aprovada")
            println("$LIVE_TAG: venda aprovada: RECORDED, confirmada no terminal simulado")

            val read = recordedRead(receipts, folioId, requested.id)
            assertEquals("RECORDED", read.status, "o pedido no servidor")
            val paymentId = assertNotNull(read.paymentId, "o pedido RECORDED devia trazer o pagamento")
            val payment =
                assertNotNull(
                    runBlocking { payments.payments(folioId) }.firstOrNull { it.id.toString() == paymentId },
                    "o pagamento $paymentId não apareceu na conta",
                )
            val card = assertNotNull((payment.card as? Option.Some)?.value, "o pagamento devia trazer o cartão")
            assertEquals("TEF", card.mode, "o modo do cartão")
            assertEquals("UNVERIFIED", (card.verification as? Option.Some)?.value, "a verificação")
            val sale = assertNotNull(CardText.sale(card))
            assertTrue("não verificado" in sale, "a linha da venda devia dizer isso: $sale")
            assertNotNull(recorded.brand)
            println("$LIVE_TAG: o pagamento está na conta (modo TEF, não verificado)")
        } finally {
            scope.cancel()
            close(connection)
        }
    }

    @Test
    fun aDeclinedSaleIsDeclinedAndLeavesTheBalance() {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val folioId = prepare(connection)
            val balanceBefore = runBlocking { folios.folio(folioId) }.balance
            val amount = randomAmount()
            val ordered = requestTef(receipts, folioId, amount)

            val outcome = sell(scope, receipts, ordered, approve = false)

            assertIs<TefSaleOutcome.Declined>(outcome, "o desfecho da venda recusada")
            assertEquals(balanceBefore, runBlocking { folios.folio(folioId) }.balance, "o saldo não muda")
            println("$LIVE_TAG: venda recusada: DECLINED, o saldo não mudou")
        } finally {
            scope.cancel()
            close(connection)
        }
    }

    @Test
    fun theSameReportRepeatedGivesTheSameOutcomeAndOnePayment() {
        val connection = login()
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val folioId = prepare(connection)
            val amount = randomAmount()
            val requested = requestTef(receipts, folioId, amount).request
            val nsu = (1..NSU_DIGITS).joinToString("") { Random.nextInt(10).toString() }
            val input =
                CardResultInput(
                    terminalId = TERMINAL,
                    approved = true,
                    amount = Money.parse(amount),
                    nsu = nsu,
                    authorizationCode = "A1B2C3",
                    brand = "VISA",
                    last4 = "4242",
                    acquirer = "SIMULADOR",
                )
            val before = runBlocking { payments.payments(folioId) }.size

            val first = runBlocking { receipts.reportCardResult(folioId, requested.id, input, Intent()) }
            val second = runBlocking { receipts.reportCardResult(folioId, requested.id, input, Intent()) }

            assertEquals("RECORDED", first, "o primeiro reporte")
            assertEquals(first, second, "o reporte repetido devia dar o mesmo outcome")
            val paymentId = assertNotNull(recordedRead(receipts, folioId, requested.id).paymentId)
            val after = runBlocking { payments.payments(folioId) }
            assertEquals(1, after.count { it.id.toString() == paymentId }, "um pagamento só dessa venda")
            assertEquals(before + 1, after.size, "só um pagamento novo na conta")
            println("$LIVE_TAG: o mesmo reporte repetido deu o mesmo outcome ($second) e um pagamento só")
        } finally {
            close(connection)
        }
    }

    /**
     * O pedido relido até sair de `AWAITING_PAYMENT`, com teto de [RECORD_WAIT_MILLIS]: o `card-result` devolve o
     * desfecho do `payments`, e o pedido de recebimento só fica `RECORDED` depois, quando o ouvinte do evento de
     * pagamento confirmado roda (fora da transação do reporte, `ReceiptRequestService.confirm` no servidor). Ler logo
     * depois do reporte pode ver o pedido ainda aguardando.
     */
    private fun recordedRead(
        receipts: ReceiptRequestSource,
        folioId: String,
        id: String,
    ): ReceiptRequest =
        runBlocking {
            var waited = 0L
            var read = receipts.get(folioId, id)
            while (read.status == "AWAITING_PAYMENT" && waited < RECORD_WAIT_MILLIS) {
                delay(RECORD_POLL_MILLIS)
                waited += RECORD_POLL_MILLIS
                read = receipts.get(folioId, id)
            }
            read
        }

    private fun requestTef(
        receipts: ReceiptRequestSource,
        folioId: String,
        amount: String,
    ): Ordered {
        val input = TefReceiptInput(Money.parse(amount), CardMethod.CREDIT)
        val requested = runBlocking { receipts.requestTef(folioId, input, Intent()) }
        assertEquals("TEF", requested.card?.mode, "o pedido devia ser de cartão TEF")
        println("$LIVE_TAG: pedido TEF de $amount feito (${requested.status})")
        return Ordered(folioId, requested, amount)
    }

    /** A venda pelo `TefSaleFlow` e o simulador sem tela: espera o `prompt` e escolhe "Aprovar" ou "Recusar". */
    private fun sell(
        scope: CoroutineScope,
        receipts: ReceiptRequestSource,
        ordered: Ordered,
        approve: Boolean,
    ): TefSaleOutcome =
        runBlocking {
            val simulator = TefSimulator(MemoryTefSimulatorStore())
            val flow = TefSaleFlow(simulator, MemoryTefJournal(), scope)
            val sale = TefSale(UUID.randomUUID().toString(), Money.parse(ordered.amount), CardMethod.CREDIT, TERMINAL)
            val running = async { flow.run(receipts, ordered.folioId, ordered.request.id, sale) }
            var waited = 0L
            while (simulator.prompt == null) {
                if (waited >= PROMPT_WAIT_MILLIS) fail("o simulador não recebeu a venda em ${PROMPT_WAIT_MILLIS}ms")
                delay(POLL_MILLIS)
                waited += POLL_MILLIS
            }
            simulator.choose(approve)
            running.await()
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
