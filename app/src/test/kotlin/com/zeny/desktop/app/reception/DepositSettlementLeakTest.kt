package com.zeny.desktop.app.reception

import com.zeny.desktop.app.folio.AUTHORIZATION_ID
import com.zeny.desktop.app.folio.CAPTURE_RECEIPT_ID
import com.zeny.desktop.app.folio.FOLIO_ID
import com.zeny.desktop.app.folio.FakeCardAuthorizationSource
import com.zeny.desktop.app.folio.FakeFolioSource
import com.zeny.desktop.app.folio.FakePaymentSource
import com.zeny.desktop.app.folio.FakeReceiptRequestSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.cardAuthorizationOf
import com.zeny.desktop.app.folio.cardRequestOf
import com.zeny.desktop.app.folio.folioOf
import com.zeny.desktop.app.folio.paymentOf
import com.zeny.desktop.app.folio.refundRequestOf
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.RefundSuggestion
import com.zeny.desktop.core.facade.SettlementCapture
import com.zeny.desktop.core.facade.SettlementFolio
import com.zeny.desktop.core.facade.SettlementRelease
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val BRAND = "MASTERLEAK"
private const val LAST4 = "9137"
private const val TERMINAL = "TERMINAL_VAZADO_77"
private const val ACQUIRER = "ADQUIRENTE_VAZADO"
private const val RELEASE = "50000000-0000-0000-0000-0000000000b2"
private const val NSU = "998877665544"
private const val REASON = "motivo-vazado-da-devolucao"

/** O acerto com uma captura e uma liberação Smart POS pendentes. */
private fun settled() =
    DepositSettlementResult.Settled(
        listOf(
            SettlementFolio(
                FOLIO_ID.toString(),
                "F-0001",
                Money.parse("0.00"),
                listOf(SettlementCapture(AUTHORIZATION_ID, CAPTURE_RECEIPT_ID, "SMART_POS", Money.parse("300.00"))),
                listOf(SettlementRelease(RELEASE, "SMART_POS", "SERVER_RELEASE")),
                emptyList(),
                Money.parse("0.00"),
            ),
        ),
        latePosted = false,
    )

/**
 * Bandeira, 4 últimos, terminal e adquirente das releituras do acerto, o NSU da pré-autorização lido para a captura e
 * a liberação TEF e o motivo digitado na devolução sugerida não vão a `toString`, log nem preferências.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DepositSettlementLeakTest {
    private var rig: SettlementRig? = null

    @AfterTest
    fun cleanUp() {
        rig?.cleanUp()
    }

    private class Capture : Handler() {
        val lines = mutableListOf<String>()

        override fun publish(record: LogRecord) {
            lines += listOfNotNull(record.message, record.parameters?.joinToString()).joinToString(" ")
        }

        override fun flush() = Unit

        override fun close() = Unit
    }

    /** As chaves e os valores das preferências do app (a árvore `com/zeny`), para comparar antes e depois. */
    private fun preferences(): String {
        val root = Preferences.userRoot()
        if (!root.nodeExists("com/zeny")) return ""

        fun dump(node: Preferences): String =
            node.keys().joinToString(" ") { "$it=${node.get(it, "")}" } +
                node.childrenNames().joinToString(" ") { dump(node.node(it)) }
        return dump(root.node("com/zeny"))
    }

    /** Roda [block] capturando o log, a saída padrão e as preferências; confere que nenhum de [secrets] vaza. */
    private fun watched(
        secrets: List<String>,
        block: () -> String,
    ) {
        val root = Logger.getLogger("")
        val capture = Capture().apply { level = Level.ALL }
        val previousLevel = root.level
        val out = ByteArrayOutputStream()
        val (oldOut, oldErr) = System.out to System.err
        val before = preferences()
        root.addHandler(capture)
        root.level = Level.ALL
        System.setOut(PrintStream(out, true))
        System.setErr(PrintStream(out, true))
        val texts =
            try {
                block()
            } finally {
                System.setOut(oldOut)
                System.setErr(oldErr)
                root.removeHandler(capture)
                root.level = previousLevel
            }
        val logged = capture.lines.joinToString("\n") + out.toString()
        val stored = preferences()
        assertTrue(texts.isNotBlank())
        secrets.forEach {
            assertFalse(it in texts, "$it no toString ou nos textos")
            assertFalse(it in logged, "$it no log")
            assertFalse(it in stored && it !in before, "$it nas preferências")
        }
    }

    @Test
    fun theNsuReadForTheTefCaptureAndReleaseNeverLeaks() =
        runTest {
            val r = SettlementRig(backgroundScope).also { rig = it }
            r.cards.authorizationNsu = { NSU }
            r.source.settle = { settlementOf(listOf(TEF_CAPTURE), listOf(TEF_RELEASE)) }
            watched(listOf(NSU)) {
                r.state.reload()
                runCurrent()
                r.settlement.settle()
                runCurrent()
                val items =
                    r.settlement.lines
                        .single()
                        .items
                r.settlement.captureOnTerminal(items.filterIsInstance<SettlementItem.Capture>().single())
                runCurrent()
                r.simulator.choose(true)
                runCurrent()
                r.settlement.releaseOnTerminal(items.filterIsInstance<SettlementItem.Release>().single())
                runCurrent()
                r.simulator.prompt?.let { r.simulator.choose(true) }
                runCurrent()
                check(r.cards.nsuCalls.isNotEmpty()) { "o NSU foi lido" }
                listOf(
                    r.state.toString(),
                    r.settlement.toString(),
                    r.settlement.lines.toString(),
                    items.mapNotNull { r.settlement.terminalRun(it) }.joinToString(),
                    r.settlement.note.orEmpty(),
                ).joinToString("\n")
            }
        }

    @Test
    fun theReasonTypedForASuggestedRefundNeverLeaks() =
        runTest {
            val r = SettlementRig(backgroundScope).also { rig = it }
            r.cards.page = { CardAuthorizationPage(listOf(cardAuthorizationOf()), null) }
            r.payments.payments = {
                listOf(paymentOf(id = Uuid.parse(SETTLEMENT_PAYMENT), method = "PIX", amount = "100.00"))
            }
            r.source.settle = {
                settlementOf(suggestions = listOf(RefundSuggestion(SETTLEMENT_PAYMENT, Money.parse("20.00"))))
            }
            r.refunds.request = { _, _ -> refundRequestOf(paymentId = SETTLEMENT_PAYMENT, amount = "20.00") }
            watched(listOf(REASON)) {
                r.state.reload()
                runCurrent()
                r.settlement.settle()
                runCurrent()
                val suggestion =
                    r.settlement.lines
                        .single()
                        .items
                        .filterIsInstance<SettlementItem.Suggestion>()
                        .single()
                val dialog = checkNotNull(r.settlement.refund(suggestion))
                dialog.reason = REASON
                dialog.confirm()
                runCurrent()
                check(r.refunds.requestCalls.isNotEmpty()) { "a devolução foi pedida" }
                listOf(
                    r.state.toString(),
                    r.settlement.toString(),
                    dialog.toString(),
                    r.refunds.requestCalls.toString(),
                ).joinToString("\n")
            }
        }

    @Test
    fun cardDataReadInTheRereadsNeverLeaks() =
        runTest {
            val root = Logger.getLogger("")
            val capture = Capture().apply { level = Level.ALL }
            val previousLevel = root.level
            val out = ByteArrayOutputStream()
            val (oldOut, oldErr) = System.out to System.err
            val before = preferences()
            root.addHandler(capture)
            root.level = Level.ALL
            System.setOut(PrintStream(out, true))
            System.setErr(PrintStream(out, true))
            val texts =
                try {
                    exercise()
                } finally {
                    System.setOut(oldOut)
                    System.setErr(oldErr)
                    root.removeHandler(capture)
                    root.level = previousLevel
                }
            val logged = capture.lines.joinToString("\n") + out.toString()
            val stored = preferences()
            assertTrue(texts.isNotBlank())
            listOf(BRAND, LAST4, TERMINAL, ACQUIRER).forEach {
                assertFalse(it in texts, "$it no toString ou nos textos")
                assertFalse(it in logged, "$it no log")
                assertFalse(it in stored && it !in before, "$it nas preferências")
            }
        }

    private fun TestScope.exercise(): String {
        val card = { id: String, status: String ->
            cardAuthorizationOf(id = id, status = status, brand = BRAND, last4 = LAST4, terminal = TERMINAL)
        }
        val cards =
            FakeCardAuthorizationSource().apply {
                page = { CardAuthorizationPage(listOf(card(AUTHORIZATION_ID, "AUTHORIZED")), null) }
                get = { card(it, "AUTHORIZED") }
            }
        val receipts =
            FakeReceiptRequestSource().apply {
                get = { cardRequestOf(id = it, terminalId = TERMINAL, acquirer = ACQUIRER) }
            }
        val source =
            FakeCheckOutSource().apply {
                settle = { settled() }
            }
        val wiring =
            FolioWiring(
                FakeFolioSource().apply { byReservation = { listOf(folioOf(id = FOLIO_ID, balance = "0.00")) } },
                setOf("billing.folios.read", "billing.payments.receive"),
                { null },
                null,
                null,
                payments = FakePaymentSource(),
                receipts = receipts,
                cardAuthorizations = cards,
            )
        val state = CheckOutState(source, wiring, backgroundScope, "20000000-0000-0000-0000-0000000000e1") { _, _ -> }
        state.reload()
        runCurrent()
        val settlement = checkNotNull(state.settlement)
        settlement.settle()
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()
        val shown =
            listOf(
                state.toString(),
                settlement.toString(),
                settlement.lines.toString(),
                settlement.lines.flatMap { it.items }.joinToString { it.text + it },
                settlement.warning,
                settlement.blockedReason.orEmpty(),
                settlement.waiting.orEmpty().joinToString(),
                settlement.message.orEmpty(),
            ).joinToString("\n")
        state.close()
        return shown
    }
}
