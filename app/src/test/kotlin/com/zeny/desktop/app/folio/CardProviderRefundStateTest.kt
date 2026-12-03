package com.zeny.desktop.app.folio

import com.zeny.desktop.app.tef.MemoryTefJournal
import com.zeny.desktop.app.tef.MemoryTefSimulatorStore
import com.zeny.desktop.app.tef.RecordingTerminal
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefInstanceLock
import com.zeny.desktop.app.tef.TefOperationKind
import com.zeny.desktop.app.tef.TefSaleFlow
import com.zeny.desktop.app.tef.TefSimulator
import com.zeny.desktop.app.tef.TefStation
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.PaymentMethod
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefundRequestProvider
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.time.ZoneId
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SALE_NSU = "31415926"
private const val SALE_TERMINAL = "CAIXA_07"
private const val REASON = "Hóspede contestou a cobrança"

internal fun cardRow(
    mode: String,
    refundable: String = "150.00",
) = PaymentRow(
    id = REFUND_PAYMENT_ID,
    date = "18/11/2026",
    type = "Recebimento",
    method = "Cartão de crédito",
    methodCode = PaymentMethod.CREDIT_CARD,
    card = "VISA final 4242",
    cardSale = "$mode · $SALE_TERMINAL",
    amount = "R$ 150,00",
    refunded = null,
    refundable = Money.parse(refundable),
    deposit = false,
    cardMode = mode,
    saleNsu = SALE_NSU.takeIf { mode == "TEF" },
    saleTerminal = SALE_TERMINAL.takeIf { mode == "TEF" },
)

/** O diálogo "Devolver pelo provedor" numa venda de cartão integrada: Smart POS e TEF (E14). */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalPathApi::class)
@Suppress("TooManyFunctions") // um teste por critério
class CardProviderRefundStateTest {
    private val base = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}")
    private val dir = Files.createTempDirectory("zeny-tef-refund")
    private val lock = checkNotNull(TefInstanceLock.acquire(dir))
    private val source = FakeRefundRequestSource()
    private var changes = 0
    private var manual = 0
    private val tokens = mutableListOf<String?>()
    private lateinit var terminal: RecordingTerminal
    private lateinit var simulator: TefSimulator

    @AfterTest
    fun cleanUp() {
        lock.close()
        base.removeNode()
        dir.deleteRecursively()
    }

    private suspend fun approve(action: ApprovableAction<RefundRequest>): ApiResponse<RefundRequest>? =
        try {
            action.run(null).also { tokens += null }
        } catch (_: ApiError.ApprovalRequired) {
            tokens += "tok"
            action.run("tok")
        }

    private fun TestScope.desk(stationTerminal: String = SALE_TERMINAL): TefDesk {
        simulator = TefSimulator(MemoryTefSimulatorStore())
        terminal = RecordingTerminal(simulator, MemoryTefJournal())
        val station = TefStation(base.node("tef"), { "true" }, lock).also { it.terminalId = stationTerminal }
        return TefDesk(station, simulator, TefSaleFlow(terminal, MemoryTefJournal(), backgroundScope), backgroundScope)
    }

    private fun TestScope.state(
        row: PaymentRow,
        tef: TefDesk? = null,
    ) = ProviderRefundState(
        source,
        backgroundScope,
        FOLIO_ID.toString(),
        row,
        ::approve,
        null,
        { changes++ },
        {},
        tef = tef,
        readZone = { ZoneId.of("America/Sao_Paulo") },
        onManualRefund = { manual++ },
    )

    private fun clientReport(status: String = "AWAITING_REFUND") =
        refundRequestOf(amount = "150.00", status = status, method = "CREDIT_CARD").copy(
            provider = RefundRequestProvider("REQUESTED", "CLIENT_REPORT", "2026-11-18T18:30:00Z"),
        )

    @Test
    fun theCardAmountIsTheWholeRefundableAndCannotBeEdited() =
        runTest {
            val state = state(cardRow("SMART_POS"))
            assertEquals("R$ 150,00", state.amount)
            assertTrue(state.amountLocked)
            state.amount = "10,00"
            assertEquals("R$ 150,00", state.amount)
            state.reason = REASON
            state.confirm()
            runCurrent()
            assertEquals(
                Money.parse("150.00"),
                source.requestCalls
                    .single()
                    .input.amount,
            )
        }

    @Test
    fun smartPosApprovalRequiredRepeatsWithTheToken() =
        runTest {
            source.request = { _, token ->
                if (token == null) throw ApiError.ApprovalRequired("a", "billing.payments.refund", "p", null, null)
                refundRequestOf(amount = "150.00", method = "CREDIT_CARD")
            }
            val state = state(cardRow("SMART_POS"))
            state.reason = REASON
            state.confirm()
            runCurrent()
            assertEquals(listOf(null, "tok"), source.approvalTokens)
            assertEquals("Aguardando o provedor", state.statusText)
            assertNull(state.deadline, "Smart POS não tem prazo de reporte")
        }

    @Test
    fun tefShowsTheDeadlineRefundsOnTheTerminalAndReportsTheRefundNsu() =
        runTest {
            source.request = { _, _ -> clientReport() }
            source.get = { clientReport(status = "RECORDED") }
            val state = state(cardRow("TEF"), desk())
            state.reason = REASON
            state.confirm()
            runCurrent()

            assertEquals("Prazo do estorno no terminal: 18/11/2026 15:30", state.deadline)
            val prompt = assertNotNull(state.tefPrompt)
            assertEquals(TefOperationKind.REFUND, prompt.kind)
            assertEquals(Money.parse("150.00"), prompt.amount)

            state.approveOnTerminal()
            runCurrent()

            assertEquals(listOf(SALE_NSU), terminal.authorizationNsus, "o terminal estorna a venda pelo NSU dela")
            val (requestId, input, _) = source.reportCalls.single()
            assertEquals(REFUND_REQUEST_ID, requestId)
            assertNotEquals(SALE_NSU, input.nsu, "o reporte leva o NSU do estorno")
            assertEquals(SALE_TERMINAL, input.terminalId, "o estorno é no terminal da venda")
            assertEquals(1, terminal.confirms.size)
            assertEquals("Devolvida", state.statusText)
            assertEquals(1, changes, "o RECORDED relê a conta")
            assertNotNull(state.tefResult)
            assertNull(state.deadline)
        }

    @Test
    fun aStationWithAnotherTerminalNeverSendsTheRefundToItsTerminal() =
        runTest {
            source.request = { _, _ -> clientReport() }
            val state = state(cardRow("TEF"), desk(stationTerminal = "CAIXA_01"))
            state.reason = REASON
            state.confirm()
            runCurrent()

            assertNull(state.tefPrompt)
            assertEquals(RefundRequestText.TEF_UNAVAILABLE, state.tefResult)
            assertTrue(terminal.calls.isEmpty())
            assertTrue(source.reportCalls.isEmpty())
        }

    @Test
    fun theTefRefundReportAfterA5xxUsesANewKeyAndAfterAConcurrentUpdateTheSame() =
        runTest {
            listOf(
                ApiError.Problem(503, null, null, emptyList()) to false,
                ApiError.Problem(409, "CONCURRENT_UPDATE", null, emptyList()) to true,
            ).forEach { (first, sameKey) ->
                source.reportCalls.clear()
                var calls = 0
                source.report = { _, _ -> if (calls++ == 0) throw first else "RECORDED" }
                source.request = { _, _ -> clientReport() }
                val state = state(cardRow("TEF"), desk())
                state.reason = REASON
                state.confirm()
                runCurrent()
                state.approveOnTerminal()
                advanceTimeBy(3_000)
                runCurrent()
                val keys = source.reportCalls.map { it.third.key }
                assertEquals(2, keys.size, "$first")
                assertEquals(sameKey, keys[0] == keys[1], "$first")
            }
        }

    @Test
    fun closingBeforeTheChoiceCancelsTheRefundAndNothingIsReported() =
        runTest {
            source.request = { _, _ -> clientReport() }
            val state = state(cardRow("TEF"), desk())
            state.reason = REASON
            state.confirm()
            runCurrent()
            assertNotNull(state.tefPrompt)

            state.close()
            runCurrent()

            assertTrue(source.reportCalls.isEmpty())
            assertTrue(terminal.confirms.isEmpty())
        }

    @Test
    fun tefNotEnabledOrNotIntegratedOffersTheManualRefund() =
        runTest {
            listOf("PAYMENT_TEF_NOT_ENABLED", "REFUND_REQUEST_NOT_INTEGRATED").forEachIndexed { index, code ->
                source.request = { _, _ -> throw ApiError.Problem(422, code, null, emptyList()) }
                val state = state(cardRow("TEF"), desk())
                state.reason = REASON
                state.confirm()
                runCurrent()

                assertTrue(state.offersManualRefund, code)
                assertEquals(ErrorCatalog.message(code), state.message)
                state.manualRefund()
                assertEquals(index + 1, manual)
            }
        }

    @Test
    fun smartPosNotEnabledNeverOffersTheManualRefund() =
        runTest {
            source.request = { _, _ -> throw ApiError.Problem(422, "PAYMENT_TEF_NOT_ENABLED", null, emptyList()) }
            val state = state(cardRow("SMART_POS"))
            state.reason = REASON
            state.confirm()
            runCurrent()
            assertFalse(state.offersManualRefund)
        }

    @Test
    fun cardRefusalsAreShownInPortugueseWithoutTheCode() =
        runTest {
            listOf("REFUND_PARTIAL_NOT_SUPPORTED", "REFUND_REQUIRES_PROVIDER").forEach { code ->
                source.request = { _, _ -> throw ApiError.Problem(422, code, null, emptyList()) }
                val state = state(cardRow("SMART_POS"))
                state.reason = REASON
                state.confirm()
                runCurrent()
                val text = assertNotNull(state.message, code)
                assertFalse(code in text, text)
                assertEquals(ErrorCatalog.message(code), text)
            }
            listOf("TEF_REFUND_EXPIRED", "REFUND_REQUEST_NOT_TEF").forEach { code ->
                val text = assertNotNull(RefundRequestText.failure(code))
                assertFalse(code in text, text)
                assertNotEquals(RefundRequestText.GENERIC_FAILURE, text, code)
            }
            assertTrue("reembolsável" in RefundRequestText.failure("TEF_REFUND_EXPIRED").orEmpty())
        }

    @Test
    fun theSaleNsuTerminalAndReasonNeverAppearInToString() =
        runTest {
            source.request = { _, _ -> clientReport() }
            val row = cardRow("TEF")
            val state = state(row, desk())
            state.reason = REASON
            state.confirm()
            runCurrent()
            state.approveOnTerminal()
            runCurrent()
            val input = source.reportCalls.single().second
            val texts = listOf(row.toString(), state.toString(), source.reportCalls.toString(), input.toString())
            texts.forEach { text ->
                listOf(SALE_NSU, SALE_TERMINAL, REASON, input.nsu.orEmpty(), input.last4.orEmpty()).forEach {
                    assertFalse(it.isNotEmpty() && it in text, text)
                }
            }
        }
}
