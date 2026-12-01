package com.zeny.desktop.app.tef

import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TefSimulatorTest {
    @Test
    fun doubleApproveCreatesASingleSale() =
        runTest {
            val store = MemoryTefSimulatorStore()
            val simulator = TefSimulator(store, Random(1))
            val sale = tefSale()

            val result = async { simulator.sell(sale) }
            runCurrent()
            assertEquals(sale, simulator.prompt)
            simulator.choose(true)
            simulator.choose(true)
            simulator.choose(false)

            assertIs<TefSaleResult.Approved>(result.await())
            assertNull(simulator.prompt)
            assertEquals(listOf(TefSimulatorSale(sale.saleId, sale.amount, TERMINAL_ID)), store.all())
        }

    @Test
    fun declineReturnsCode05AndStoresNothing() =
        runTest {
            val store = MemoryTefSimulatorStore()
            val simulator = TefSimulator(store)

            val result = async { simulator.sell(tefSale()) }
            runCurrent()
            simulator.choose(false)

            assertEquals(TefSaleResult.Declined("05"), result.await())
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun cancelBeforeTheChoiceReturnsCancelled() =
        runTest {
            val store = MemoryTefSimulatorStore()
            val simulator = TefSimulator(store)

            val result = async { simulator.sell(tefSale()) }
            runCurrent()
            simulator.cancel()
            simulator.choose(true)

            assertEquals(TefSaleResult.Cancelled, result.await())
            assertNull(simulator.prompt)
            assertTrue(store.all().isEmpty())
        }

    @Test
    fun cancellingASaleBeforeItReachesTheTerminalReturnsCancelledWithoutAPrompt() =
        runTest {
            val store = MemoryTefSimulatorStore()
            val simulator = TefSimulator(store)
            simulator.cancel("venda-fechada")

            assertEquals(TefSaleResult.Cancelled, simulator.sell(tefSale(saleId = "venda-fechada")))
            assertNull(simulator.prompt)

            val next = async { simulator.sell(tefSale(saleId = "venda-seguinte")) }
            runCurrent()
            assertEquals("venda-seguinte", simulator.prompt?.saleId)
            simulator.choose(true)
            assertIs<TefSaleResult.Approved>(next.await())
        }

    @Test
    fun cancellingBySaleIdOnlyCancelsThatSale() =
        runTest {
            val simulator = TefSimulator(MemoryTefSimulatorStore())
            val result = async { simulator.sell(tefSale(saleId = "venda-1")) }
            runCurrent()

            simulator.cancel("outra-venda")
            assertEquals("venda-1", simulator.prompt?.saleId)
            simulator.cancel("venda-1")

            assertEquals(TefSaleResult.Cancelled, result.await())
            assertNull(simulator.prompt)
        }

    @Test
    fun confirmAndUndoForgetTheSaleAndUnknownSalesDoNotThrow() =
        runTest {
            val store = MemoryTefSimulatorStore()
            val simulator = TefSimulator(store)
            listOf("a", "b").forEach { id ->
                val result = async { simulator.sell(tefSale(saleId = id)) }
                runCurrent()
                simulator.choose(true)
                result.await()
            }

            simulator.confirm("a")
            simulator.undo("b")
            simulator.confirm("desconhecida")
            simulator.undo("desconhecida")

            assertTrue(store.all().isEmpty())
        }

    @Test
    fun generatedCardDataFollowsTheContractIn1000Sales() =
        runTest {
            val simulator = TefSimulator(MemoryTefSimulatorStore(), Random(2026))
            val lengths = mutableSetOf<Int>()
            repeat(1000) { i ->
                val result = async { simulator.sell(tefSale(saleId = "venda-$i")) }
                runCurrent()
                simulator.choose(true)
                val approved = assertIs<TefSaleResult.Approved>(result.await())
                assertTrue(Regex("[0-9]{6,12}").matches(approved.nsu), "nsu com ${approved.nsu.length} caracteres")
                assertTrue(Regex("[A-Z0-9]{6}").matches(approved.authorizationCode))
                assertTrue(approved.brand in setOf("VISA", "MASTERCARD", "ELO"))
                assertTrue(Regex("[0-9]{4}").matches(approved.last4))
                assertEquals("SIMULADOR", approved.acquirer)
                lengths += approved.nsu.length
            }
            assertEquals((6..12).toSet(), lengths)
        }

    @Test
    fun preferencesStoreKeepsTheNewest50SalesAcrossInstances() {
        val node = Preferences.userRoot().node("com/zeny/desktop-test-${UUID.randomUUID()}/tef/simulator")
        try {
            val store = PreferencesTefSimulatorStore(node)
            repeat(52) { store.put(TefSimulatorSale("venda-$it", Money.parse("10.00"), TERMINAL_ID)) }

            val reopened = PreferencesTefSimulatorStore(node).all()

            assertEquals((2 until 52).map { "venda-$it" }, reopened.map { it.saleId })
            assertEquals(TefSimulatorSale("venda-51", Money.parse("10.00"), TERMINAL_ID), reopened.last())
            store.remove("venda-2")
            store.remove("desconhecida")
            assertEquals(49, PreferencesTefSimulatorStore(node).all().size)
        } finally {
            node.parent()?.parent()?.removeNode()
        }
    }
}
