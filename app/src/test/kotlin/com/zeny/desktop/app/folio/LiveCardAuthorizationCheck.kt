package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.FolioOwnerDto
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.math.BigDecimal
import java.math.RoundingMode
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
private const val LIVE_TAG = "LiveCardAuthorizationCheck"
private const val TERMINAL = "RECEPCAO_01"
private const val OPEN_PAGE_SIZE = 50
private const val CEILING_SECONDS = 150L
private const val PAUSE_MILLIS = 3_000L
private const val MIN_CENTS = 20_000
private const val CENTS_RANGE = 60_000
private const val CENTS_PER_UNIT = 100
private const val CAPTURE_PERCENT = 60
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"

/**
 * Verificação ao vivo da caução por cartão integrada no Smart POS (M8 E10) contra o `zeny-front` com o provedor
 * falso, como a Recepcionista (`ZENY_LIVE_VIEWER_*`), pelas mesmas portas da tela. (a) A caução aprovada pela ação
 * `aprovar preautorizacao` aparece `AUTHORIZED` na leitura, com `validUntil`, bandeira e 4 últimos, e o saldo da
 * conta não muda; (b) a captura parcial dela, aprovada por `aprovar captura`, registra um pagamento do valor capturado
 * e a caução fica `CAPTURED` com capturado + liberado = valor, e a liberação de outra, aprovada por `aprovar
 * liberacao`, a deixa `RELEASED` sem pagamento novo; (c) a recusada por `recusar preautorizacao` fica `DECLINED`,
 * "Recusada", e "Caução no terminal" continua disponível na conta. As esperas têm teto de [CEILING_SECONDS] s.
 *
 * **Grava na demonstração:** três cauções na última conta aberta de reserva, um pagamento por cartão e, se não houver,
 * um turno de caixa aberto (deixado aberto). Só contra endereço local: a ação aprova pelo mock do notebook. Pulada sem
 * o opt-in `ZENY_LIVE_CARD_AUTH=1`; com ele, a falta de credencial **falha**. Nada de cartão (bandeira, final,
 * terminal) vai à saída. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_CARD_AUTH=1 timeout
 * 1200 ./gradlew :app:test --tests '*LiveCardAuthorizationCheck*' --rerun)`
 */
class LiveCardAuthorizationCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }
    private val usedAmounts = mutableSetOf<String>()

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_CARD_AUTH") == "1", "sem ZENY_LIVE_CARD_AUTH=1: verificação pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun anApprovedAuthorizationIsCapturedPartiallyAnotherIsReleasedAndARefusedOneIsDeclined() {
        val connection = login()
        try {
            val source = checkNotNull(connection.cardAuthorizationSource()) { "a conexão não tem cauções" }
            val folios = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val folioId = prepare(connection)

            val captured = authorize(source, folios, folioId, "aprovar")
            val toRelease = authorize(source, folios, folioId, "aprovar")
            val declined = authorize(source, folios, folioId, "recusar")

            assertAuthorizedOnTheSectionRead(source, folioId, captured)
            partialCapture(source, receipts, payments, folioId, captured)
            release(source, payments, folioId, toRelease)
            assertDeclined(connection, source, folioId, declined)
        } finally {
            close(connection)
        }
    }

    /** (a) A leitura da seção traz a caução `AUTHORIZED` com validade, bandeira e 4 últimos (sem imprimi-los). */
    private fun assertAuthorizedOnTheSectionRead(
        source: CardAuthorizationSource,
        folioId: String,
        authorized: CardAuthorization,
    ) {
        val row = runBlocking { source.page(folioId, null) }.items.firstOrNull { it.id == authorized.id }
        val item = assertNotNull(row, "a caução devia estar na leitura da seção")
        assertEquals("AUTHORIZED", item.status)
        assertTrue(!item.validUntil.isNullOrBlank(), "a caução autorizada traz validUntil")
        assertTrue(!item.brand.isNullOrBlank(), "a caução autorizada traz a bandeira")
        assertTrue(!item.last4.isNullOrBlank(), "a caução autorizada traz os 4 últimos")
        assertEquals("Autorizada", CardAuthorizationText.situation(item))
        println("$LIVE_TAG: (a) a leitura da seção traz a caução AUTHORIZED com validade, bandeira e final")
    }

    /** (b) A captura parcial registra um pagamento do valor capturado; capturado + liberado = valor. */
    private fun partialCapture(
        source: CardAuthorizationSource,
        receipts: ReceiptRequestSource,
        payments: PaymentSource,
        folioId: String,
        authorized: CardAuthorization,
    ) {
        val amount = partOf(authorized.amount.amount)
        usedAmounts += amount
        val request = runBlocking { source.capture(folioId, authorized.id, Money.parse(amount), Intent()) }
        println("$LIVE_TAG: (b) captura parcial de $amount pedida (${request.status})")
        assertEquals("AWAITING_PAYMENT", request.status)
        val orderId = awaitListed("CAP", amount)
        FakePspAction.decide("aprovar", "captura", orderId)
        val done =
            await("captura") { runBlocking { source.get(folioId, authorized.id) } }.until {
                it.status ==
                    "CAPTURED"
            }
        assertEquals(Money.parse(amount), done.capturedAmount, "o capturado é o valor pedido")
        assertTrue(done.releasedAmount.amount > BigDecimal.ZERO, "a captura parcial libera a sobra")
        assertEquals(
            done.amount.amount,
            done.capturedAmount.amount + done.releasedAmount.amount,
            "capturado + liberado = valor da caução",
        )
        val receiptId = done.captureReceiptRequestId ?: request.id
        val recorded: ReceiptRequest =
            await("pagamento da captura") { runBlocking { receipts.get(folioId, receiptId) } }
                .until { it.status == "RECORDED" }
        val paymentId = assertNotNull(recorded.paymentId, "o pedido RECORDED traz o pagamento")
        val payment =
            assertNotNull(
                runBlocking { payments.payments(folioId) }.firstOrNull { it.id.toString() == paymentId },
                "o pagamento da captura devia estar na conta",
            )
        assertEquals(Money.parse(amount), Money.parse(payment.amount), "o pagamento é do valor capturado")
        println("$LIVE_TAG: (b) caução CAPTURED; capturado + liberado = valor; pagamento de $amount na conta")
    }

    /** (b) A liberação, aprovada pela ação, deixa a caução `RELEASED` e não cria pagamento. */
    private fun release(
        source: CardAuthorizationSource,
        payments: PaymentSource,
        folioId: String,
        authorized: CardAuthorization,
    ) {
        val paymentsBefore = runBlocking { payments.payments(folioId) }.map { it.id }.toSet()
        runBlocking { source.release(folioId, authorized.id, Intent()) }
        val orderId = awaitListed("LIB", authorized.amount.toApi())
        FakePspAction.decide("aprovar", "liberacao", orderId)
        val done =
            await("liberação") { runBlocking { source.get(folioId, authorized.id) } }.until {
                it.status ==
                    "RELEASED"
            }
        assertEquals(done.amount, done.releasedAmount, "o valor inteiro foi liberado")
        val paymentsAfter = runBlocking { payments.payments(folioId) }.map { it.id }.toSet()
        assertEquals(paymentsBefore, paymentsAfter, "a liberação não cria pagamento")
        println("$LIVE_TAG: (b) outra caução RELEASED sem pagamento novo")
    }

    /** (c) A recusada fica `DECLINED`, "Recusada", e a ação de pedir segue disponível na conta. */
    private fun assertDeclined(
        connection: CoreConnection,
        source: CardAuthorizationSource,
        folioId: String,
        declined: CardAuthorization,
    ) {
        assertEquals("DECLINED", declined.status)
        assertEquals("Recusada", CardAuthorizationText.situation(declined))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val wiring =
                FolioWiring(
                    checkNotNull(connection.folioSource()),
                    runBlocking { connection.me() }.permissions,
                    { it.run(null) },
                    null,
                    null,
                    payments = connection.paymentSource(),
                    receipts = connection.receiptRequestSource(),
                    cardAuthorizations = source,
                )
            val state = FolioState(wiring, scope, folioId).also { it.start() }
            try {
                await("a conta com a ação de pedir") { state }.until {
                    it.view != null && it.cardAuthorizations?.loaded == true && it.canRequestCardAuthorization
                }
                val row = state.cardAuthorizations?.items?.firstOrNull { it.id == declined.id }
                assertEquals("DECLINED", assertNotNull(row, "a recusada devia estar na seção").status)
            } finally {
                state.close()
            }
            println("$LIVE_TAG: (c) caução DECLINED, \"Recusada\", e \"Caução no terminal\" segue disponível")
        } finally {
            scope.cancel()
        }
    }

    /** Pede a caução Smart POS, decide pela ação e espera o `AUTHORIZED` (aprovar) ou o `DECLINED` (recusar). */
    private fun authorize(
        source: CardAuthorizationSource,
        folios: FolioSource,
        folioId: String,
        verb: String,
    ): CardAuthorization {
        val amount = randomAmount()
        val balanceBefore = runBlocking { folios.folio(folioId) }.balance
        val requested =
            runBlocking {
                source.requestSmartPos(
                    folioId,
                    CardAuthorizationInput(Money.parse(amount), TERMINAL),
                    Intent(),
                )
            }
        println("$LIVE_TAG: caução de $amount pedida (${requested.status})")
        assertEquals("PENDING", requested.status)
        val orderId = awaitListed("ORD", amount)
        FakePspAction.decide(verb, "preautorizacao", orderId)
        val wanted = if (verb == "aprovar") "AUTHORIZED" else "DECLINED"
        val decided =
            await("caução $verb") { runBlocking { source.get(folioId, requested.id) } }.until {
                it.status ==
                    wanted
            }
        assertEquals(balanceBefore, runBlocking { folios.folio(folioId) }.balance, "a caução não muda o saldo da conta")
        println("$LIVE_TAG: caução $wanted depois de $verb; o saldo da conta não mudou")
        return decided
    }

    /** O valor 60% (para baixo, 2 casas) da caução: a captura parcial, nunca zero nem o total. */
    private fun partOf(amount: BigDecimal): String =
        amount
            .multiply(BigDecimal(CAPTURE_PERCENT))
            .divide(BigDecimal(CENTS_PER_UNIT), 2, RoundingMode.DOWN)
            .toPlainString()

    private class Awaiting<T>(
        private val what: String,
        private val read: () -> T,
    ) {
        /** Relê a cada [PAUSE_MILLIS] até [done], no teto de [CEILING_SECONDS] s; falha com a última situação. */
        fun until(done: (T) -> Boolean): T {
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
            var last = read()
            while (!done(last)) {
                if (System.nanoTime() >= end) fail("$what: sem a situação final em ${CEILING_SECONDS}s")
                Thread.sleep(PAUSE_MILLIS)
                last = read()
            }
            return last
        }
    }

    private fun <T> await(
        what: String,
        read: () -> T,
    ) = Awaiting(what, read)

    /** O id (com o prefixo [prefix]) da order pendente com este valor, assim que o servidor a enviar ao mock. */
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

    /** Um valor de 200,00 a 799,99 que esta execução ainda não usou (a ação acha a order pelo valor). */
    private fun randomAmount(): String {
        while (true) {
            val cents = MIN_CENTS + Random.nextInt(CENTS_RANGE)
            val text = "${cents / CENTS_PER_UNIT}.${(cents % CENTS_PER_UNIT).toString().padStart(2, '0')}"
            if (usedAmounts.add(text)) return text
        }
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
