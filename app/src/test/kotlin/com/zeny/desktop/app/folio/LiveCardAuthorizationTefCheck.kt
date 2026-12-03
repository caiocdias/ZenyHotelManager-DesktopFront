package com.zeny.desktop.app.folio

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefOperation
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.TefCardAuthorizationInput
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
import java.math.RoundingMode
import java.util.UUID
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.fail

private const val LIVE_TAG = "LiveCardAuthorizationTefCheck"
private const val TERMINAL = "TEF-VERIF"
private const val OPEN_PAGE_SIZE = 50
private const val PROMPT_WAIT_MILLIS = 10_000L
private const val POLL_MILLIS = 50L
private const val MIN_CENTS = 20_000
private const val CENTS_RANGE = 60_000
private const val CENTS_PER_UNIT = 100
private const val NO_FOLIO = "NEED_SEED: nenhuma conta aberta de reserva; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"
private const val NOT_ENABLED = "PAYMENT_TEF_NOT_ENABLED"
private val CAPTURE_SHARE = BigDecimal("0.6")

/**
 * Verificação ao vivo da caução TEF (M8 E11) contra o `zeny-front` com o TEF habilitado, como a Recepcionista
 * (`ZENY_LIVE_VIEWER_*`), pelo `core` e pelo simulador sem tela: (a) uma caução TEF aprovada no simulador tem o
 * reporte `RECORDED`, a caução `AUTHORIZED` e o simulador recebe `confirm`; (b) a captura parcial dela registra o
 * pagamento do valor capturado na conta e a deixa `CAPTURED`; (c) a liberação de outra dá `RECORDED`, a caução fica
 * `RELEASED` e nenhum pagamento nasce. Se o servidor recusar a caução com `PAYMENT_TEF_NOT_ENABLED`, a verificação
 * falha dizendo que a habilitação do TEF no hotel falta. Nada de NSU, autorização nem terminal é impresso.
 *
 * **Grava na demonstração:** duas cauções TEF e um pagamento por cartão na última conta aberta de reserva e, se não
 * houver, um turno de caixa aberto (deixado aberto). Pulada sem o opt-in `ZENY_LIVE_CARD_AUTH_TEF=1`; com ele, a falta
 * de credencial **falha**. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_CARD_AUTH_TEF=1
 * timeout 1200 ./gradlew :app:test --tests '*LiveCardAuthorizationTefCheck*' --rerun)`
 */
class LiveCardAuthorizationTefCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** O simulador sem tela, o terminal que registra as chamadas e o flow sobre eles. */
    private class Rig(
        scope: CoroutineScope,
    ) {
        val simulator = TefSimulator(MemoryTefSimulatorStore())
        val terminal = RecordingTerminal(simulator)
        val flow = TefSaleFlow(terminal, MemoryTefJournal(), scope)
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_CARD_AUTH_TEF") == "1", "sem ZENY_LIVE_CARD_AUTH_TEF=1: pulada")
    }

    @Test
    fun aTefAuthorizationIsCapturedPartiallyAndAnotherIsReleased() {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob())
        try {
            val source = checkNotNull(connection.cardAuthorizationSource()) { "a conexão não tem cauções" }
            val receipts = checkNotNull(connection.receiptRequestSource()) { "a conexão não tem pedidos" }
            val payments = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
            val folioId = prepare(connection)
            val rig = Rig(scope)

            val captured = authorize(rig, source, folioId)
            val toRelease = authorize(rig, source, folioId)

            capture(rig, source, receipts, payments, folioId, captured)
            release(rig, source, payments, folioId, toRelease)
        } finally {
            scope.cancel()
            close(connection)
        }
    }

    /** (a) O pedido TEF, a pré-autorização no simulador e o reporte `RECORDED`; a caução fica `AUTHORIZED`. */
    private fun authorize(
        rig: Rig,
        source: CardAuthorizationSource,
        folioId: String,
    ): CardAuthorization {
        val amount = Money.parse(randomAmount())
        val requested =
            try {
                runBlocking { source.requestTef(folioId, TefCardAuthorizationInput(amount), Intent()) }
            } catch (refused: ApiError.Problem) {
                if (refused.code == NOT_ENABLED) {
                    fail("H7: o servidor recusou a caução TEF com $NOT_ENABLED: falta habilitar o TEF no hotel")
                }
                throw refused
            }
        assertEquals("TEF", requested.mode, "a caução devia ser do modo TEF")
        println("$LIVE_TAG: caução TEF de ${amount.toApi()} pedida (${requested.status})")
        val op = operation(TefOperationKind.PRE_AUTHORIZATION, amount)
        val outcome = run(rig) { rig.flow.runPreAuthorization(source, folioId, requested.id, op) }
        assertIs<TefSaleOutcome.Recorded>(outcome, "o desfecho da pré-autorização")
        assertEquals(1, rig.terminal.confirms.count { it == "confirm:${op.operationId}" }, "o terminal confirma")
        val read = runBlocking { source.get(folioId, requested.id) }
        assertEquals("AUTHORIZED", read.status, "a caução depois do reporte")
        println("$LIVE_TAG: (a) caução TEF AUTHORIZED, reporte RECORDED, confirmada no terminal simulado")
        return read
    }

    /** (b) A captura parcial: o NSU lido, o pedido, o terminal e o reporte; o pagamento do capturado e `CAPTURED`. */
    @Suppress("LongParameterList") // o rig, as três portas, a conta e a caução
    private fun capture(
        rig: Rig,
        source: CardAuthorizationSource,
        receipts: ReceiptRequestSource,
        payments: PaymentSource,
        folioId: String,
        authorized: CardAuthorization,
    ) {
        val part =
            Money.parse(
                authorized.amount.amount
                    .multiply(CAPTURE_SHARE)
                    .setScale(2, RoundingMode.DOWN)
                    .toPlainString(),
            )
        val nsu = assertNotNull(runBlocking { source.authorizationNsu(folioId, authorized.id) }, "a leitura do NSU")
        val request = runBlocking { source.capture(folioId, authorized.id, part, Intent()) }
        val op = operation(TefOperationKind.CAPTURE, part)
        val outcome = run(rig) { rig.flow.runCapture(receipts, folioId, request.id, op, nsu) }
        assertIs<TefSaleOutcome.Recorded>(outcome, "o desfecho da captura")
        val recorded = runBlocking { receipts.get(folioId, request.id) }
        assertEquals("RECORDED", recorded.status, "o pedido de recebimento da captura")
        val paymentId = assertNotNull(recorded.paymentId, "o pedido RECORDED traz o pagamento")
        val payment =
            assertNotNull(
                runBlocking { payments.payments(folioId) }.firstOrNull { it.id.toString() == paymentId },
                "o pagamento da captura devia estar na conta",
            )
        assertEquals(part, Money.parse(payment.amount), "o pagamento é do valor capturado")
        val done = runBlocking { source.get(folioId, authorized.id) }
        assertEquals("CAPTURED", done.status, "a caução depois da captura")
        assertEquals(part, done.capturedAmount, "o capturado é o valor pedido")
        println("$LIVE_TAG: (b) captura parcial de ${part.toApi()}: pagamento na conta, caução CAPTURED")
    }

    /** (c) A liberação: o NSU lido, o terminal e o reporte; a caução fica `RELEASED` e nenhum pagamento nasce. */
    private fun release(
        rig: Rig,
        source: CardAuthorizationSource,
        payments: PaymentSource,
        folioId: String,
        authorized: CardAuthorization,
    ) {
        val before = runBlocking { payments.payments(folioId) }.map { it.id }.toSet()
        val nsu = assertNotNull(runBlocking { source.authorizationNsu(folioId, authorized.id) }, "a leitura do NSU")
        val op = operation(TefOperationKind.RELEASE, authorized.amount)
        val outcome = run(rig) { rig.flow.runRelease(source, folioId, authorized.id, op, nsu) }
        assertIs<TefSaleOutcome.Recorded>(outcome, "o desfecho da liberação")
        val done = runBlocking { source.get(folioId, authorized.id) }
        assertEquals("RELEASED", done.status, "a caução depois da liberação")
        assertEquals(before, runBlocking { payments.payments(folioId) }.map { it.id }.toSet(), "sem pagamento novo")
        println("$LIVE_TAG: (c) outra caução RELEASED, reporte RECORDED, sem pagamento novo")
    }

    private fun operation(
        kind: TefOperationKind,
        amount: Money,
    ) = TefOperation(UUID.randomUUID().toString(), kind, amount, TERMINAL)

    /** Roda a operação do flow e escolhe "Aprovar" no simulador assim que ele a recebe. */
    private fun run(
        rig: Rig,
        operation: suspend () -> TefSaleOutcome,
    ): TefSaleOutcome =
        runBlocking {
            val running = async { operation() }
            var waited = 0L
            while (rig.simulator.prompt == null) {
                if (waited >= PROMPT_WAIT_MILLIS) fail("o simulador não recebeu a operação em ${PROMPT_WAIT_MILLIS}ms")
                delay(POLL_MILLIS)
                waited += POLL_MILLIS
            }
            rig.simulator.choose(true)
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
