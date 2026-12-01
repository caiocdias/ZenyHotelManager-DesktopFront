package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CardMethod
import com.zeny.desktop.core.facade.CardReceiptInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val LIVE_TAG = "LiveSmartPosCheck"
private const val TERMINAL = "RECEPCAO_01"
private const val OPEN_PAGE_SIZE = 50
private const val CEILING_SECONDS = 120L
private const val PAUSE_MILLIS = 3_000L
private const val MIN_CENTS = 1_000
private const val CENTS_RANGE = 8_000
private const val CENTS_PER_UNIT = 100
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"

/**
 * Verificação ao vivo do cartão no terminal Smart POS (M8 E02) contra o `zeny-front` com o provedor falso da E01,
 * como a Recepcionista (`ZENY_LIVE_VIEWER_*`): lê os terminais, pede um cartão de crédito no `RECEPCAO_01`, aprova
 * pela ação do operador (`tools/server-env/fake-psp.sh aprovar terminal <id>`, a mesma da `LiveFakePspCardCheck` do
 * `demo-seed`) e espera o pedido `RECORDED` (teto de 120 s); o pagamento da conta tem `card.terminalId`
 * `RECEPCAO_01` e `verification` `PROVIDER_CONFIRMED`, e `CardText.sale` diz "confirmado pelo provedor". Um
 * segundo pedido, recusado pela ação, fica com a cobrança `FAILED`, o texto da recusa com "Pedir de novo" e o saldo
 * da conta igual.
 *
 * **Grava na demonstração:** um pagamento por cartão na última conta aberta de reserva, um pedido recusado e,
 * se não houver, um turno de caixa aberto (deixado aberto), como as outras verificações ao vivo. Só contra endereço
 * local: a ação aprova pelo mock do notebook. Pulada sem o opt-in `ZENY_LIVE_SMARTPOS=1`; com ele, a falta de
 * credencial **falha**. Credenciais só do ambiente, nunca impressas. Comando, só num subshell: `(set -a; . <arquivo
 * 600>; set +a; ZENY_LIVE_SMARTPOS=1 timeout 600 ./gradlew :app:test --tests '*LiveSmartPosCheck*' --rerun)`
 */
class LiveSmartPosCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_SMARTPOS") == "1", "sem ZENY_LIVE_SMARTPOS=1: verificação pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun anApprovedSmartPosRequestIsRecordedWithTheCardOfTheTerminal() {
        val connection = login()
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val terminals = runBlocking { receipts.cardTerminals() }
            assertTrue(TERMINAL in terminals, "o servidor devia listar $TERMINAL; lista: $terminals")
            println("$LIVE_TAG: ${terminals.size} terminais listados; $TERMINAL na lista: ${TERMINAL in terminals}")
            val folioId = prepare(connection)

            val amount = randomAmount()
            val requested = requestCard(receipts, folioId, amount)
            assertEquals("AWAITING_PAYMENT", requested.status, "um pedido recém-feito espera o pagamento")
            val orderId = awaitOrder(amount)
            val startedAt = System.nanoTime()
            FakePspAction.decide("aprovar", "terminal", orderId)
            val recorded = await(receipts, folioId, requested.id, "pedido aprovado") { it.status == "RECORDED" }
            val waited = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - startedAt)
            println("$LIVE_TAG: pedido aprovado RECORDED ${waited}s depois da aprovação")

            val paymentId = assertNotNull(recorded.paymentId, "o pedido RECORDED devia trazer o pagamento")
            val payment =
                assertNotNull(
                    runBlocking { payments.payments(folioId) }.firstOrNull { it.id.toString() == paymentId },
                    "o pagamento $paymentId não apareceu na conta",
                )
            val card = assertNotNull((payment.card as? Option.Some)?.value, "o pagamento devia trazer o cartão")
            assertEquals(TERMINAL, (card.terminalId as? Option.Some)?.value, "o terminal do cartão")
            assertEquals("PROVIDER_CONFIRMED", (card.verification as? Option.Some)?.value, "a verificação")
            val sale = assertNotNull(CardText.sale(card))
            assertTrue("confirmado pelo provedor" in sale, "a linha da venda devia dizer isso: $sale")
            println("$LIVE_TAG: o pagamento está na conta (confirmado pelo provedor)")
        } finally {
            close(connection)
        }
    }

    @Test
    fun aRefusedSmartPosRequestFailsOffersAskAgainAndLeavesTheBalance() {
        val connection = login()
        try {
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val folioId = prepare(connection)
            val balanceBefore = runBlocking { folios.folio(folioId) }.balance

            val amount = randomAmount()
            val requested = requestCard(receipts, folioId, amount)
            val orderId = awaitOrder(amount)
            FakePspAction.decide("recusar", "terminal", orderId)
            val failed =
                await(receipts, folioId, requested.id, "pedido recusado") { it.card?.chargeStatus == "FAILED" }

            val situation = CardText.situation(failed, TERMINAL)
            assertTrue(situation.text.startsWith("A venda foi recusada no terminal"), "texto: ${situation.text}")
            assertTrue(situation.canAskAgain, "a recusa oferece \"Pedir de novo\"")
            assertEquals(balanceBefore, runBlocking { folios.folio(folioId) }.balance, "o saldo não muda")
            println("$LIVE_TAG: pedido recusado: cobrança FAILED, ${situation.text}")
        } finally {
            close(connection)
        }
    }

    private fun requestCard(
        receipts: ReceiptRequestSource,
        folioId: String,
        amount: String,
    ): ReceiptRequest {
        val input = CardReceiptInput(Money.parse(amount), CardMethod.CREDIT, TERMINAL)
        val requested = runBlocking { receipts.requestCard(folioId, input, Intent()) }
        println("$LIVE_TAG: pedido de cartão de $amount feito (${requested.status})")
        return requested
    }

    /** Relê o pedido a cada [PAUSE_MILLIS] até [done], no teto de [CEILING_SECONDS] s; falha com a última leitura. */
    private fun await(
        receipts: ReceiptRequestSource,
        folioId: String,
        id: String,
        what: String,
        done: (ReceiptRequest) -> Boolean,
    ): ReceiptRequest {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var last = runBlocking { receipts.get(folioId, id) }
        while (!done(last)) {
            if (System.nanoTime() >= end) fail("$what: sem a situação final em ${CEILING_SECONDS}s; última: $last")
            Thread.sleep(PAUSE_MILLIS)
            last = runBlocking { receipts.get(folioId, id) }
        }
        return last
    }

    /** O id da order pendente com este valor (único por execução), assim que o job do servidor a enviar ao mock. */
    private fun awaitOrder(amount: String): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        var listed = ""
        while (System.nanoTime() < end) {
            listed = FakePspAction.run("listar").second
            val line =
                listed.lines().firstOrNull {
                    it.trim().startsWith("ORD") && Regex("""\bvalor $amount\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("a order de $amount não chegou ao mock em ${CEILING_SECONDS}s; a ação lista:\n$listed")
    }

    /** Garante o turno e devolve a **última** conta aberta de reserva (as outras verificações usam a primeira). */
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
