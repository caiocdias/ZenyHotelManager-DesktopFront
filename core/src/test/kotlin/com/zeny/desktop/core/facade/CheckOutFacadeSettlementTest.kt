package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val RES = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val FOLIO_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val FOLIO_B = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val AUTH_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val AUTH_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val RECEIPT_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val REFUND_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val PAYMENT_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"
private const val POSTING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a09"

/** O acerto da caução (`POST /reservations/{id}/deposit-settlement`) e o late já lançado, contra o `MockEngine`. */
class CheckOutFacadeSettlementTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    private val settled =
        """{"folios":[
        {"folioId":"$FOLIO_A","number":"F-1","balance":"-200.00","remaining":"0.00",
         "captures":[{"cardAuthorizationRequestId":"$AUTH_1","receiptRequestId":"$RECEIPT_1","mode":"SMART_POS",
           "amount":"300.00"}],
         "releases":[{"cardAuthorizationRequestId":"$AUTH_2","mode":"PROVIDER","action":"SERVER_RELEASE"}],
         "refundSuggestions":[]},
        {"folioId":"$FOLIO_B","number":"F-2","balance":"-50.00","remaining":"50.00","captures":[],"releases":[],
         "refundSuggestions":[{"paymentId":"$PAYMENT_1","amount":"50.00"}]}],
        "latePostingId":"$POSTING","postedChargeIds":[]}"""

    private fun conflict(
        code: String,
        extensions: String,
    ) = """{"code":"$code","detail":"detalhe","status":409$extensions}"""

    private suspend fun bodyText(request: HttpRequestData): String = request.body.toByteArray().decodeToString()

    @Test
    fun withoutLateGoesWithoutBodyOrContentType() =
        runTest {
            core { json(settled) }.use { core ->
                val intent = Intent()
                core.checkOut.settleDeposit(RES, null, intent)
                val request = requests.single()
                assertEquals(HttpMethod.Post, request.method)
                assertTrue(request.url.encodedPath.endsWith("/$RES/deposit-settlement"), request.url.encodedPath)
                assertEquals(listOf(intent.key), request.headers.getAll("Idempotency-Key"))
                assertEquals("", bodyText(request))
                assertNull(request.headers[HttpHeaders.ContentType])
                assertNull(request.body.contentType)
            }
        }

    @Test
    fun withLateSendsTheExactDecimal() =
        runTest {
            core { json(settled) }.use { core ->
                core.checkOut.settleDeposit(RES, Money.parse("92.50"), Intent())
                assertEquals("""{"lateCheckOutFee":"92.50"}""", bodyText(requests.single()))
            }
        }

    @Test
    fun settledMapsEveryField() =
        runTest {
            core { json(settled) }.use { core ->
                val result = core.checkOut.settleDeposit(RES, null, Intent())
                assertEquals(
                    DepositSettlementResult.Settled(
                        listOf(
                            SettlementFolio(
                                FOLIO_A,
                                "F-1",
                                Money.parse("-200.00"),
                                listOf(SettlementCapture(AUTH_1, RECEIPT_1, "SMART_POS", Money.parse("300.00"))),
                                listOf(SettlementRelease(AUTH_2, "PROVIDER", "SERVER_RELEASE")),
                                emptyList(),
                                Money.parse("0.00"),
                            ),
                            SettlementFolio(
                                FOLIO_B,
                                "F-2",
                                Money.parse("-50.00"),
                                emptyList(),
                                emptyList(),
                                listOf(RefundSuggestion(PAYMENT_1, Money.parse("50.00"))),
                                Money.parse("50.00"),
                            ),
                        ),
                        latePosted = true,
                    ),
                    result,
                )
            }
        }

    @Test
    fun withoutLatePostingIdIsNotLatePosted() =
        runTest {
            val body = settled.replace(""""latePostingId":"$POSTING",""", "")
            core { json(body) }.use { core ->
                val result = core.checkOut.settleDeposit(RES, null, Intent())
                assertFalse((result as DepositSettlementResult.Settled).latePosted)
            }
        }

    @Test
    fun unknownModeAndActionPassAsText() =
        runTest {
            val body = settled.replace("SMART_POS", "NOVO_MODO").replace("SERVER_RELEASE", "NOVA_ACAO")
            core { json(body) }.use { core ->
                val result = core.checkOut.settleDeposit(RES, null, Intent()) as DepositSettlementResult.Settled
                val folio = result.folios[0]
                assertEquals("NOVO_MODO", folio.captures.single().mode)
                assertEquals("NOVA_ACAO", folio.releases.single().action)
            }
        }

    @Test
    fun malformedMoneyInA200IsIncompatible() =
        runTest {
            core { json(settled.replace("300.00", "300,00")) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.checkOut.settleDeposit(RES, null, Intent()) }
            }
            core { json(settled.replace(""""remaining":"50.00"""", """"remaining":"muito"""")) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.checkOut.settleDeposit(RES, null, Intent()) }
            }
        }

    @Test
    fun inProgressCarriesTheThreeLists() =
        runTest {
            val extensions =
                ""","cardAuthorizationRequestIds":["$AUTH_1"],"receiptRequestIds":["$RECEIPT_1"],
                "refundRequestIds":["$REFUND_1"]"""
            core { json(conflict("DEPOSIT_SETTLEMENT_IN_PROGRESS", extensions), HttpStatusCode.Conflict) }.use { core ->
                assertEquals(
                    DepositSettlementResult.InProgress(listOf(AUTH_1), listOf(RECEIPT_1), listOf(REFUND_1)),
                    core.checkOut.settleDeposit(RES, null, Intent()),
                )
            }
        }

    @Test
    fun inProgressWithAbsentListsHasEmptyOnes() =
        runTest {
            val extensions = ""","receiptRequestIds":["$RECEIPT_1"]"""
            core { json(conflict("DEPOSIT_SETTLEMENT_IN_PROGRESS", extensions), HttpStatusCode.Conflict) }.use { core ->
                assertEquals(
                    DepositSettlementResult.InProgress(emptyList(), listOf(RECEIPT_1), emptyList()),
                    core.checkOut.settleDeposit(RES, null, Intent()),
                )
            }
        }

    @Test
    fun inProgressWithUnreadableIdsKeepsTheProblem() =
        runTest {
            val bad =
                listOf(
                    ""","cardAuthorizationRequestIds":["não-é-uuid"]""",
                    ""","receiptRequestIds":"$RECEIPT_1"""",
                    ""","refundRequestIds":[1]""",
                )
            for (extensions in bad) {
                val body = conflict("DEPOSIT_SETTLEMENT_IN_PROGRESS", extensions)
                core { json(body, HttpStatusCode.Conflict) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem>(extensions) {
                            core.checkOut.settleDeposit(RES, null, Intent())
                        }
                    assertEquals("DEPOSIT_SETTLEMENT_IN_PROGRESS", error.code)
                }
            }
        }

    @Test
    fun lateAlreadyPostedOnSettlementAndOnCheckOut() =
        runTest {
            for (posted in listOf("92.50", "0.00")) {
                val body = conflict("LATE_CHECK_OUT_ALREADY_POSTED", ""","postedFee":"$posted"""")
                core { json(body, HttpStatusCode.Conflict) }.use { core ->
                    val fee = Money.parse(posted)
                    assertEquals(
                        DepositSettlementResult.LateAlreadyPosted(fee),
                        core.checkOut.settleDeposit(RES, Money.parse("92.50"), Intent()),
                    )
                    assertEquals(
                        CheckOutResult.LateAlreadyPosted(fee),
                        core.checkOut.checkOut(RES, Money.parse("92.50"), Intent()),
                    )
                }
            }
        }

    @Test
    fun lateAlreadyPostedWithoutReadableFeeKeepsTheProblem() =
        runTest {
            for (extensions in listOf("", ""","postedFee":"9,50"""", ""","postedFee":92.5""")) {
                val body = conflict("LATE_CHECK_OUT_ALREADY_POSTED", extensions)
                core { json(body, HttpStatusCode.Conflict) }.use { core ->
                    assertEquals(
                        "LATE_CHECK_OUT_ALREADY_POSTED",
                        assertFailsWith<ApiError.Problem>(extensions) {
                            core.checkOut.settleDeposit(RES, null, Intent())
                        }.code,
                    )
                    assertFailsWith<ApiError.Problem>(extensions) { core.checkOut.checkOut(RES, null, Intent()) }
                }
            }
        }

    @Test
    fun toStringShowsOnlyIdsModeActionAndValues() =
        runTest {
            core { json(settled) }.use { core ->
                val text = core.checkOut.settleDeposit(RES, null, Intent()).toString()
                assertTrue("SMART_POS" in text && "SERVER_RELEASE" in text && "300" in text)
                for (forbidden in listOf("nsu", "brand", "last4", "terminal", "authorization code")) {
                    assertFalse(forbidden in text.lowercase(), forbidden)
                }
            }
        }

    @Test
    fun nonUuidIdFailsBeforeTheNetwork() =
        runTest {
            core { json(settled) }.use { core ->
                val error =
                    assertFailsWith<IllegalArgumentException> {
                        core.checkOut.settleDeposit("R-segredo", null, Intent())
                    }
                assertFalse(error.message.orEmpty().contains("R-segredo"))
                assertTrue(requests.isEmpty())
            }
        }
}
