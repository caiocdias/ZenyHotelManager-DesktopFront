package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a03"
private const val OPERATOR = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a04"
private const val RECEIPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a05"
private const val FOLIO_NUMBER = "F-SIGILO-0042"
private const val RESERVATION_CODE = "R-SIGILO-0099"

/** As pendências antes de fechar o dia contra o `MockEngine`; só dados fictícios. */
class EndOfDayFacadeTest {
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

    private fun folio(balance: String = "320.50") =
        """{"folioId":"$FOLIO","folioNumber":"$FOLIO_NUMBER","reservationId":"$RESERVATION",
        "reservationCode":"$RESERVATION_CODE","departure":"2026-11-27","balance":"$balance"}"""

    private fun shift() =
        """{"shiftId":"$SHIFT","shiftNumber":"T-7","cashPointName":"Recepção","openedOn":"2026-11-26",
        "openedAt":"2026-11-26T10:15:00Z","operatorId":"$OPERATOR"}"""

    private fun fnrh(code: String? = RESERVATION_CODE) =
        """{"reservationId":"$RESERVATION","reservationCode":${code?.let { "\"$it\"" } ?: "null"},
        "operation":"CHECK_IN","status":"FAILED","attempts":3,"lastFailure":"UNAVAILABLE",
        "createdAt":"2026-11-27T08:00:00Z"}"""

    private fun receipt(amount: String = "150.00") =
        """{"receiptRequestId":"$RECEIPT","folioId":"$FOLIO","folioNumber":"$FOLIO_NUMBER","amount":"$amount",
        "method":"PIX","confirmedAt":"2026-11-27T12:30:00Z"}"""

    private fun body(
        folios: String = folio(),
        shifts: String = shift(),
        fnrh: String = fnrh(),
        receipts: String = receipt(),
    ) = """{"folios":[$folios],"cashierShifts":[$shifts],"fnrhSubmissions":[$fnrh],"receiptRequests":[$receipts]}"""

    @Test
    fun pendingReadsTheFourLists() =
        runTest {
            val pending = core { json(body()) }.use { it.endOfDay.pending() }

            val request = requests.single()
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/reports/end-of-day-pending", request.url.encodedPath)
            assertTrue(request.url.parameters.isEmpty())
            assertEquals(
                PendingFolio(
                    FOLIO,
                    FOLIO_NUMBER,
                    RESERVATION,
                    RESERVATION_CODE,
                    BusinessDate(LocalDate.of(2026, 11, 27)),
                    Money(BigDecimal("320.50")),
                ),
                pending.folios.single(),
            )
            assertEquals(
                PendingCashierShift(
                    SHIFT,
                    "T-7",
                    "Recepção",
                    BusinessDate(LocalDate.of(2026, 11, 26)),
                    Instant.parse("2026-11-26T10:15:00Z"),
                    OPERATOR,
                ),
                pending.cashierShifts.single(),
            )
            assertEquals(
                PendingFnrhSubmission(
                    RESERVATION,
                    RESERVATION_CODE,
                    "CHECK_IN",
                    "FAILED",
                    3,
                    "UNAVAILABLE",
                    Instant.parse("2026-11-27T08:00:00Z"),
                ),
                pending.fnrhSubmissions.single(),
            )
            assertEquals(
                PendingReceipt(
                    RECEIPT,
                    FOLIO,
                    FOLIO_NUMBER,
                    Money(BigDecimal("150.00")),
                    "PIX",
                    Instant.parse("2026-11-27T12:30:00Z"),
                ),
                pending.receipts.single(),
            )
        }

    @Test
    fun emptyListsAndNullsAreValid() =
        runTest {
            val empty =
                core { json("""{"folios":[],"cashierShifts":[],"fnrhSubmissions":[],"receiptRequests":[]}""") }
                    .use { it.endOfDay.pending() }
            assertEquals(EndOfDayPending(emptyList(), emptyList(), emptyList(), emptyList()), empty)

            val noCode =
                core {
                    json(
                        body(
                            fnrh =
                                """{"reservationId":"$RESERVATION","reservationCode":null,"operation":"NO_SHOW",
                                "status":"PENDING","attempts":0,"lastFailure":null,
                                "createdAt":"2026-11-27T08:00:00Z"}""",
                        ),
                    )
                }.use { it.endOfDay.pending() }
            assertNull(noCode.fnrhSubmissions.single().reservationCode)
            assertNull(noCode.fnrhSubmissions.single().lastFailure)

            val negative = core { json(body(folios = folio(balance = "-12.50"))) }.use { it.endOfDay.pending() }
            assertEquals(Money(BigDecimal("-12.50")), negative.folios.single().balance)
        }

    @Test
    fun unreadableDecimalIsIncompatible() =
        runTest {
            listOf("12,50", "1e3", "12.505", "").forEach { bad ->
                core { json(body(folios = folio(balance = bad))) }.use { core ->
                    assertNoValue(assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.pending() }, bad)
                }
                core { json(body(receipts = receipt(amount = bad))) }.use { core ->
                    assertNoValue(assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.pending() }, bad)
                }
            }
        }

    @Test
    fun unreadableDateOrInstantIsIncompatible() =
        runTest {
            val badDate = folio().replace("2026-11-27", "27/11/2026")
            core { json(body(folios = badDate)) }.use { core ->
                assertNoValue(assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.pending() }, "27/11")
            }
            val badInstant = shift().replace("2026-11-26T10:15:00Z", "ontem")
            core { json(body(shifts = badInstant)) }.use { core ->
                assertNoValue(assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.pending() }, "ontem")
            }
        }

    @Test
    fun problemBecomesApiError() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "PERMISSION_DENIED") }.use { core ->
                assertFailsWith<ApiError.Problem> { core.endOfDay.pending() }
            }
        }

    @Test
    fun toStringHidesOperatorFolioNumberAndReservationCode() {
        val day = BusinessDate(LocalDate.of(2026, 11, 27))
        val at = Instant.parse("2026-11-27T12:30:00Z")
        val texts =
            listOf(
                PendingFolio(FOLIO, FOLIO_NUMBER, RESERVATION, RESERVATION_CODE, day, Money(BigDecimal.ONE)),
                PendingCashierShift(SHIFT, "T-7", "Recepção", day, at, OPERATOR),
                PendingFnrhSubmission(RESERVATION, RESERVATION_CODE, "CHECK_IN", "FAILED", 1, null, at),
                PendingReceipt(RECEIPT, FOLIO, FOLIO_NUMBER, Money(BigDecimal.ONE), "PIX", at),
            ).map { it.toString() }
        texts.forEach { text ->
            assertFalse(OPERATOR in text, text)
            assertFalse(FOLIO_NUMBER in text, text)
            assertFalse(RESERVATION_CODE in text, text)
        }
        val pending =
            EndOfDayPending(
                listOf(PendingFolio(FOLIO, FOLIO_NUMBER, RESERVATION, RESERVATION_CODE, day, Money(BigDecimal.ONE))),
                emptyList(),
                emptyList(),
                emptyList(),
            ).toString()
        assertFalse(FOLIO_NUMBER in pending, pending)
        assertFalse(RESERVATION_CODE in pending, pending)
    }

    private fun assertNoValue(
        error: Throwable,
        value: String,
    ) {
        if (value.isEmpty()) return
        var cause: Throwable? = error
        while (cause != null) {
            assertFalse(cause.message.orEmpty().contains(value), cause.message)
            cause = cause.cause
        }
    }
}
