package com.zeny.desktop.app.reception

import com.zeny.desktop.app.cashier.CashierSource
import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.FakePspAction
import com.zeny.desktop.app.folio.FolioSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.PaymentSource
import com.zeny.desktop.app.folio.ReceiptRequestSource
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefOperation
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSaleOutcome
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.facade.TefCardAuthorizationInput
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.design.input.MoneyInput
import com.zeny.desktop.sdk.model.ReservationListItemResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.URI
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val TAG = "Acerto ao vivo"
private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1")
private const val TERMINAL = "RECEPCAO_01"
private const val PAGE_LIMIT = 50
private const val CEILING_SECONDS = 150L
private const val STEP_MILLIS = 700L
private const val PAUSE_MILLIS = 4_000L
private const val CENTS_PER_UNIT = 100
private const val DEPOSIT_MIN_CENTS = 200_000
private const val PIX_MIN_CENTS = 150_000
private const val SPREAD = 90_000
private const val REASON = "Verificacao ao vivo do acerto da caucao"
private const val NO_STAY = "NEED_SEED: hospedagem sem caução nem Pix a acertar e com conta; rode o demo-seed"
private const val NO_POINT = "NEED_SEED: sem o ponto de caixa \"Recepção\" ativo; rode o demo-seed"
private const val IN_HOUSE = "IN_HOUSE"

/**
 * Verificação ao vivo do acerto da caução antes do check-out (M8 E13) contra o `zeny-front` com o provedor falso e o
 * simulador TEF, como a Recepcionista (`ZENY_LIVE_VIEWER_*`), pelo `CoreConnection` real e pelos estados reais
 * (`CheckOutState` e `DepositSettlementState`). Três cenários, cada um numa hospedagem limpa (sem caução nem Pix a
 * acertar) e que sai pelo check-out: (a) caução Smart POS `AUTHORIZED` e consumo menor: acerto, `aprovar captura` e
 * `aprovar liberacao` no mock e check-out concluído; (b) caução TEF (simulador): captura e liberação no terminal
 * pelo acerto e check-out concluído; (c) Pix pago acima do consumo: sugestão, devolução pedida com a aprovação
 * (`ZENY_LIVE_APPROVER_*`), `aprovar devolucao` no mock e check-out concluído.
 *
 * **Escreve na demonstração e não desfaz:** cada cenário faz o check-out de uma hospedagem e deixa cauções, Pix,
 * devolução e (sem turno) um turno aberto no ponto "Recepção". Só contra endereço local (as ações do mock são as do
 * notebook). Pulada sem `ZENY_LIVE_DEPOSIT_SETTLEMENT=1`; com ele, a falta de credencial **falha**. Nada de cartão,
 * NSU nem segredo vai à saída. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a;
 * ZENY_LIVE_DEPOSIT_SETTLEMENT=1 timeout 1500 ./gradlew :app:test --tests '*LiveDepositSettlementCheck*' --rerun)`
 */
class LiveDepositSettlementCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** A hospedagem escolhida: a reserva, o código e as contas. */
    private class Stay(
        val id: String,
        val folioIds: List<String>,
    )

    /** Tudo de um cenário: a conexão, as portas, o TEF da estação e as saídas do assistente. */
    private class Scene(
        val connection: CoreConnection,
        val scope: CoroutineScope,
    ) {
        val folios: FolioSource = checkNotNull(connection.folioSource()) { "a conexão não tem contas" }
        val payments: PaymentSource = checkNotNull(connection.paymentSource()) { "a conexão não tem pagamentos" }
        val receipts: ReceiptRequestSource = checkNotNull(connection.receiptRequestSource())
        val cards: CardAuthorizationSource = checkNotNull(connection.cardAuthorizationSource())
        val cashier: CashierSource = checkNotNull(connection.cashierSource())
        val dir = Files.createTempDirectory("zeny-live-settlement")
        val lock = checkNotNull(TefInstanceLock.acquire(dir)) { "a trava de instância do TEF" }
        val node: Preferences = Preferences.userRoot().node("com/zeny/desktop-live-${UUID.randomUUID()}")
        val simulator = TefSimulator(MemoryTefSimulatorStore())
        val flow = TefSaleFlow(RecordingTerminal(simulator), MemoryTefJournal(), scope)
        val desk = TefDesk(TefStation(node, { "true" }, lock).also { it.terminalId = TERMINAL }, simulator, flow, scope)
        var closings = 0
        var notice: String? = null

        fun close() {
            lock.close()
            node.removeNode()
            dir.toFile().deleteRecursively()
        }
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }
    private val usedAmounts = mutableSetOf<String>()

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_DEPOSIT_SETTLEMENT") == "1", "sem ZENY_LIVE_DEPOSIT_SETTLEMENT=1: pulada")
        assumeTrue(
            runCatching { URI(url.value).host }.getOrNull() in LOCAL_HOSTS,
            "ZENY_LIVE_URL não é local (localhost/127.0.0.1): pulada, a ação do operador é a do notebook",
        )
    }

    @Test
    fun smartPosDepositIsSettledCapturedAndReleasedByTheMockThenTheCheckOutConcludes() =
        scene { scene, stay ->
            val amount = randomAmount(DEPOSIT_MIN_CENTS)
            val requested =
                runBlocking {
                    scene.cards.requestSmartPos(
                        stay.folioIds.first(),
                        CardAuthorizationInput(Money.parse(amount), TERMINAL),
                        Intent(),
                    )
                }
            decide("preautorizacao", "ORD", amount)
            until("a caução Smart POS autorizada") {
                runBlocking { scene.cards.get(stay.folioIds.first(), requested.id) }.status == "AUTHORIZED"
            }
            println("$TAG: (a) caução Smart POS AUTHORIZED")
            val state = openAssistant(scene, stay)
            settle(state)
            drive(scene, state)
            conclude(scene, state)
            println("$TAG: (a) check-out concluído depois da captura e da liberação pelo mock")
        }

    @Test
    fun tefDepositIsCapturedAndReleasedOnTheTerminalThenTheCheckOutConcludes() =
        scene { scene, stay ->
            val folioId = stay.folioIds.first()
            val amount = Money.parse(randomAmount(DEPOSIT_MIN_CENTS))
            val requested = runBlocking { scene.cards.requestTef(folioId, TefCardAuthorizationInput(amount), Intent()) }
            val op = TefOperation(UUID.randomUUID().toString(), TefOperationKind.PRE_AUTHORIZATION, amount, TERMINAL)
            val outcome =
                runOnTerminal(scene) { scene.flow.runPreAuthorization(scene.cards, folioId, requested.id, op) }
            assertIs<TefSaleOutcome.Recorded>(outcome, "a pré-autorização TEF")
            println("$TAG: (b) caução TEF AUTHORIZED no simulador")
            val state = openAssistant(scene, stay)
            settle(state)
            drive(scene, state)
            conclude(scene, state)
            println("$TAG: (b) check-out concluído depois da captura e da liberação no terminal simulado")
        }

    @Test
    fun pixAboveTheConsumptionSuggestsARefundRequestedWithApprovalThenTheCheckOutConcludes() =
        scene { scene, stay ->
            val folioId = stay.folioIds.first()
            val amount = randomAmount(PIX_MIN_CENTS)
            val requested =
                runBlocking { scene.receipts.request(folioId, ReceiptRequestInput(Money.parse(amount)), Intent()) }
            val txid = assertNotNull(requested.pix, "o pedido não trouxe o Pix").txid
            FakePspAction.decide("aprovar", "pix", txid)
            until("o Pix registrado") { runBlocking { scene.receipts.get(folioId, requested.id) }.status == "RECORDED" }
            println("$TAG: (c) Pix de $amount RECORDED")
            val state = openAssistant(scene, stay)
            val settlement = settle(state)
            val suggestion =
                settlement.lines
                    .flatMap { it.items }
                    .filterIsInstance<SettlementItem.Suggestion>()
                    .firstOrNull()
                    ?: fail(
                        "o acerto não sugeriu devolução: ${settlement.lines.map { l ->
                            l.items.map { it.text }
                        }}",
                    )
            println("$TAG: (c) sugestão: ${suggestion.text}")
            until("os recebimentos da sugestão") { settlement.refund(suggestion) != null }
            val dialog = checkNotNull(settlement.refundDialog)
            assertEquals(MoneyInput.format(suggestion.amount), dialog.amount, "o diálogo não traz o valor da sugestão")
            dialog.reason = REASON
            dialog.confirm()
            until("o pedido de devolução") { dialog.requested || dialog.message != null }
            assertNull(dialog.message, "a devolução foi recusada: ${dialog.message}")
            FakePspAction.decide("aprovar", "devolucao", pendingRefundId(suggestion.amount.toApi()))
            until("a devolução registrada") { dialog.result == "Devolução registrada na conta." }
            until("o acerto relido sem a sugestão") {
                settlement.lines.none { line -> line.items.any { it is SettlementItem.Suggestion } } && settlement.done
            }
            settlement.closeRefund()
            conclude(scene, state)
            println("$TAG: (c) devolução RECORDED, acerto relido e check-out concluído")
        }

    private fun scene(block: (Scene, Stay) -> Unit) {
        val connection = login()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val scene = Scene(connection, scope)
        try {
            ensureShift(scene.cashier)
            block(scene, pickStay(connection, scene))
            assertIs<SessionState.Active>(connection.state.value, "a sessão da Recepcionista caiu")
        } finally {
            scope.cancel()
            scene.close()
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun openAssistant(
        scene: Scene,
        stay: Stay,
    ): CheckOutState {
        val connection = scene.connection
        val permissions = runBlocking { connection.me() }.permissions
        val refunds = checkNotNull(connection.refundRequestSource()) { "a conexão não tem devoluções" }
        val wiring =
            FolioWiring(
                scene.folios,
                permissions,
                { it.run(null) },
                null,
                null,
                payments = scene.payments,
                receipts = scene.receipts,
                cardAuthorizations = scene.cards,
                tef = scene.desk,
                refunds = refunds,
                approveProviderRefund = { action ->
                    try {
                        action.run(null)
                    } catch (required: ApiError.ApprovalRequired) {
                        println("$TAG: a devolução exigiu aprovação; aprovando com o aprovador do ambiente")
                        val input =
                            ApprovalInput(env("ZENY_LIVE_APPROVER_LOGIN"), env("ZENY_LIVE_APPROVER_PIN"), REASON)
                        action.run(connection.grant(required, input))
                    }
                },
            )
        val source = checkNotNull(connection.checkOutSource()) { "a conexão não tem check-out" }
        val state =
            CheckOutState(source, wiring, scene.scope, stay.id) { notice, _ ->
                scene.closings++
                scene.notice = notice
            }
        state.reload()
        until(
            "a conferência",
        ) { state.loaded && (state.error != null || state.settlement != null || state.canConclude) }
        assertNull(state.error, "a conferência falhou")
        assertNotNull(state.settlement, "a conferência não detectou o que acertar")
        assertTrue(!state.canConclude, "com o acerto pendente, \"Concluir\" ficou habilitado")
        return state
    }

    /** Envia o acerto e espera as linhas do servidor. */
    private fun settle(state: CheckOutState): DepositSettlementState {
        val settlement = checkNotNull(state.settlement)
        assertTrue(settlement.canSettle, "o acerto não pode ser enviado")
        settlement.settle()
        until("o acerto") { settlement.lines.isNotEmpty() || settlement.message != null || settlement.waiting != null }
        assertNull(settlement.message, "o acerto foi recusado: ${settlement.message}")
        println(
            "$TAG: acerto feito; ${settlement.lines.sumOf { it.items.size }} item(ns): ${settlement.lines.flatMap { l ->
                l.items.map { it.text }
            }}",
        )
        return settlement
    }

    /** Leva os itens pendentes até o fim: o mock aprova captura e liberação; o acerto aciona o terminal simulado. */
    private fun drive(
        scene: Scene,
        state: CheckOutState,
    ) {
        val settlement = checkNotNull(state.settlement)
        until("o acerto sem pendências") {
            if (settlement.done) return@until true
            approveSmartPosOrders()
            for (item in settlement.lines.flatMap { it.items }.filter { it.pending }) {
                when (item) {
                    is SettlementItem.Capture -> {
                        if (item.mode == "TEF") settlement.captureOnTerminal(item)
                    }

                    is SettlementItem.Release -> {
                        if (item.action ==
                            "TERMINAL_RELEASE"
                        ) {
                            settlement.releaseOnTerminal(item)
                        }
                    }

                    is SettlementItem.Suggestion -> {
                        Unit
                    }
                }
            }
            if (scene.simulator.prompt != null) scene.simulator.choose(true)
            settlement.done
        }
        assertTrue(state.canConclude, "o acerto acabou e \"Concluir\" não destravou: ${settlement.blockedReason}")
    }

    private fun conclude(
        scene: Scene,
        state: CheckOutState,
    ) {
        state.conclude()
        until("o check-out") { scene.closings > 0 || (!state.busy && state.message != null) }
        assertNull(state.message, "o check-out foi recusado: ${state.message}")
        assertEquals(1, scene.closings, "o assistente não fechou")
        assertEquals("Check-out concluído.", scene.notice)
    }

    /** Aprova no mock as capturas (`CAP`) e liberações (`LIB`) pendentes; as outras ordens ficam como estão. */
    private fun approveSmartPosOrders() {
        val listed = FakePspAction.run("listar").second
        for (line in listed.lines().map { it.trim() }) {
            val id = line.substringBefore(' ')
            when {
                id.startsWith("CAP") -> FakePspAction.run("aprovar", "captura", id)
                id.startsWith("LIB") -> FakePspAction.run("aprovar", "liberacao", id)
            }
        }
    }

    /** Espera a ordem [prefix] de valor [amount] chegar ao mock e a aprova como [kind]. */
    private fun decide(
        kind: String,
        prefix: String,
        amount: String,
    ) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        while (System.nanoTime() < end) {
            val listed = FakePspAction.run("listar").second
            val line =
                listed.lines().map { it.trim() }.firstOrNull {
                    it.startsWith(prefix) && Regex("""\bvalor ${Regex.escape(amount)}\b""").containsMatchIn(it)
                }
            if (line != null) {
                FakePspAction.decide("aprovar", kind, line.substringBefore(' '))
                return
            }
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("a ordem $kind de $amount não chegou ao mock em ${CEILING_SECONDS}s")
    }

    /** Roda a operação do flow e escolhe "Aprovar" no simulador assim que ele a recebe. */
    private fun runOnTerminal(
        scene: Scene,
        operation: suspend () -> TefSaleOutcome,
    ): TefSaleOutcome {
        val running = scene.scope.async { operation() }
        until("o simulador") { scene.simulator.prompt != null }
        scene.simulator.choose(true)
        return runBlocking { running.await() }
    }

    /** O id da devolução pendente no mock com este valor, assim que o job do servidor a envia. */
    private fun pendingRefundId(amount: String): String {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        while (System.nanoTime() < end) {
            val section = FakePspAction.run("listar").second.substringAfter("Devoluções pendentes", "")
            val line =
                section.lines().drop(1).takeWhile { it.startsWith(" ") }.firstOrNull {
                    Regex("""\bvalor ${Regex.escape(amount)}\b""").containsMatchIn(it)
                }
            if (line != null) return line.trim().substringBefore(' ')
            Thread.sleep(PAUSE_MILLIS)
        }
        fail("a devolução de $amount não chegou ao mock em ${CEILING_SECONDS}s")
    }

    /**
     * A primeira hospedagem com UH, conta, sem caução nem Pix a acertar, que não é saída do dia: as saídas do dia ficam
     * para a `LiveCheckOutCheck` do M4.
     */
    private fun pickStay(
        connection: CoreConnection,
        scene: Scene,
    ): Stay =
        runBlocking {
            val reception = connection.receptionSource()
            val date = reception.businessDay().date
            val departing = mutableSetOf<String>()
            var cursor: String? = null
            do {
                val page = reception.dayPage(DayList.DEPARTURES, date, cursor, PAGE_LIMIT)
                departing += page.items.map { it.id.toString() }
                cursor = page.nextCursor
            } while (cursor != null)
            do {
                val page = reception.dayPage(DayList.IN_HOUSE, date, cursor, PAGE_LIMIT)
                page.items
                    .filter { it.id.toString() !in departing }
                    .firstNotNullOfOrNull { stayOf(it, scene) }
                    ?.let { return@runBlocking it }
                cursor = page.nextCursor
            } while (cursor != null)
            fail(NO_STAY)
        }

    private suspend fun stayOf(
        item: ReservationListItemResponse,
        scene: Scene,
    ): Stay? {
        val room = (item.roomAssignment as? Option.Some)?.value
        if (item.status != IN_HOUSE || room == null || item.id.toString() in usedStays) return null
        val folioIds = scene.folios.reservationFolios(item.id.toString()).map { it.id.toString() }
        val clean =
            folioIds.all { id ->
                scene.cards
                    .page(id, null)
                    .items
                    .none { it.status == "PENDING" || it.status == "AUTHORIZED" } &&
                    scene.receipts
                        .page(id, ReceiptRequestStatus.RECORDED, null)
                        .items
                        .none { it.method == "PIX" }
            }
        return Stay(item.id.toString(), folioIds).takeIf { folioIds.isNotEmpty() && clean }?.also { usedStays += it.id }
    }

    private val usedStays = mutableSetOf<String>()

    private fun ensureShift(cashier: CashierSource) =
        runBlocking {
            if (cashier.currentShift() != null) return@runBlocking
            val point = cashier.cashPoints().firstOrNull { it.name == "Recepção" } ?: fail(NO_POINT)
            val shift = cashier.openShift(point.id.toString(), Money.parse("0.00"), Intent())
            println("$TAG: turno ${shift.number} aberto no ponto \"Recepção\"")
        }

    /** Espera [condition] a cada [STEP_MILLIS] até o teto; falha com [what]. */
    private fun until(
        what: String,
        condition: () -> Boolean,
    ) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(CEILING_SECONDS)
        while (!condition()) {
            if (System.nanoTime() >= end) fail("$what: sem o resultado em ${CEILING_SECONDS}s")
            Thread.sleep(STEP_MILLIS)
        }
    }

    private fun randomAmount(minCents: Int): String {
        while (true) {
            val cents = minCents + Random.nextInt(SPREAD)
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

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
