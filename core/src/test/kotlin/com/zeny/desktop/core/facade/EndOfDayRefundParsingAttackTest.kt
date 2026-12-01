package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Ataque ao parsing de `refundRequests` em `EndOfDayFacade.pending()`. */
class EndOfDayRefundParsingAttackTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(text: String): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { json(text) },
        )

    private fun withRefunds(refunds: String?) =
        """{"folios":[],"cashierShifts":[],"fnrhSubmissions":[],"receiptRequests":[]""" +
            refunds?.let { ""","refundRequests":$it""" }.orEmpty() + "}"

    private val refundItem =
        """{"refundRequestId":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a09","folioId":"0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01",
        "folioNumber":"F-1","amount":"80.00","method":"PIX","settledAt":"2026-11-27T13:00:00Z"}"""

    @Test
    fun refundRequestsNullIsIncompatible() =
        runTest {
            core(withRefunds("null")).use { c ->
                assertFailsWith<ApiError.IncompatibleResponse> { c.endOfDay.pending() }
            }
        }

    @Test
    fun refundRequestsWithWrongTypeIsIncompatible() =
        runTest {
            for (bad in listOf("\"x\"", "{}", "42", "true")) {
                core(withRefunds(bad)).use { c ->
                    assertFailsWith<ApiError.IncompatibleResponse>(bad) { c.endOfDay.pending() }
                }
            }
        }

    @Test
    fun refundItemMissingARequiredFieldIsIncompatible() =
        runTest {
            core(withRefunds("""[{"folioNumber":"F-1"}]""")).use { c ->
                assertFailsWith<ApiError.IncompatibleResponse> { c.endOfDay.pending() }
            }
        }

    @Test
    fun refundItemWithAWrongTypedFieldIsIncompatibleAndDoesNotLeakTheValue() =
        runTest {
            val bad = refundItem.replace("\"80.00\"", "[\"SEGREDO-4111111111111111\"]")
            val error =
                core(withRefunds("[$bad]")).use { c ->
                    assertFailsWith<ApiError.IncompatibleResponse> { c.endOfDay.pending() }
                }
            assertTrue(!error.userMessage.contains("4111"), error.userMessage)
            assertTrue(!error.toString().contains("4111"), error.toString())
        }

    @Test
    fun refundItemWithAnExtraFieldIsToleratedAndTheRestIsRead() =
        runTest {
            val extra = refundItem.trimEnd().removeSuffix("}") + ""","novo":{"a":1}}"""
            val pending = core(withRefunds("[$extra]")).use { it.endOfDay.pending() }
            assertEquals(emptyList(), pending.folios)
            assertEquals(emptyList(), pending.receipts)
            assertEquals("F-1", pending.refunds.single().folioNumber)
        }
}
