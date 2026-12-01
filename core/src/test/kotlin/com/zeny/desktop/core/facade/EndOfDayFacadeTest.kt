package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.createCoreHttpClient
import com.zeny.desktop.core.http.ogenBase
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.client.EndOfDayApi
import com.zeny.desktop.sdk.client.ReportingApi
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a02"
private const val SHIFT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a03"
private const val OPERATOR = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a04"
private const val REFUND = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a09"
private const val RECEIPT = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a05"
private const val FOLIO_NUMBER = "F-SIGILO-0042"
private const val RESERVATION_CODE = "R-SIGILO-0099"
private const val RUN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a06"
private const val RUN_OLDER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a07"
private const val ISSUE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a08"
private const val ISSUE_MESSAGE = "Turno T-SIGILO-7 do operador ainda aberto"
private const val LONG_TIMEOUT = 60_000L
private const val DEFAULT_TIMEOUT = 30_000L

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

    private fun refund() =
        """{"refundRequestId":"$REFUND","folioId":"$FOLIO","folioNumber":"$FOLIO_NUMBER","amount":"80.00",
        "method":"PIX","settledAt":"2026-11-27T13:00:00Z"}"""

    private fun body(
        folios: String = folio(),
        shifts: String = shift(),
        fnrh: String = fnrh(),
        receipts: String = receipt(),
        refunds: String = "",
    ) = """{"folios":[$folios],"cashierShifts":[$shifts],"fnrhSubmissions":[$fnrh],"receiptRequests":[$receipts],
        "refundRequests":[$refunds]}"""

    private fun step(
        name: String,
        position: Int,
        status: String = "COMPLETED",
        result: String? = "12 diárias lançadas",
        started: Boolean = true,
    ): String {
        val times =
            if (started) {
                """"startedAt":"2026-11-27T06:00:00Z","finishedAt":"2026-11-27T06:00:05Z""""
            } else {
                """"startedAt":null,"finishedAt":null"""
            }
        val resultJson = result?.let { "\"$it\"" } ?: "null"
        return """{"name":"$name","position":$position,"status":"$status","attempts":1,$times,"result":$resultJson}"""
    }

    private fun run(
        id: String = RUN,
        date: String = "2026-11-26",
        status: String = "COMPLETED",
        steps: String = step("Lançar diárias", 1),
        finishedAt: String = "\"2026-11-27T06:01:00Z\"",
    ) = """{"id":"$id","businessDate":"$date","status":"$status","trigger":"AUTOMATIC","triggeredBy":null,
        "startedAt":"2026-11-27T06:00:00Z","finishedAt":$finishedAt,"version":7,
        "steps":[$steps]}"""

    private fun issue(
        step: String? = "Conferir turnos",
        resolved: Boolean = false,
    ) = """{"id":"$ISSUE","runId":"$RUN","kind":"CASHIER_SHIFT_OPEN","message":"$ISSUE_MESSAGE",
        "stepName":${step?.let { "\"$it\"" } ?: "null"},"reference":"shift:T-SIGILO-7","resolved":$resolved,
        "createdAt":"2026-11-27T06:00:03Z"}"""

    private val today = BusinessDate(LocalDate.of(2026, 11, 27))

    private val approvalProblem =
        """{"code":"APPROVAL_REQUIRED","detail":"d","action":"endofday.run.start","permission":"endofday.runs.execute",
        "resourceRef":"endofday.business-date:2026-11-27"}"""

    private fun refusal(
        code: String,
        extension: String = "",
    ) = """{"code":"$code","detail":"detalhe"$extension}"""

    @Test
    fun startSendsTheBusinessDateWithAnIdempotencyKey() =
        runTest {
            core { json(run(date = "2026-11-27", status = "RUNNING", finishedAt = "null"), HttpStatusCode.Created) }
                .use { core ->
                    val intent = Intent()
                    val action = core.endOfDay.start(today, intent)
                    val started = action.run(null)
                    action.run(null)

                    assertEquals(201, started.status)
                    assertEquals(RUN, started.value.id)
                    assertEquals("RUNNING", started.value.status)
                    assertEquals(today, started.value.businessDate)
                    val first = requests.first()
                    assertEquals(HttpMethod.Post, first.method)
                    assertEquals("/api/v1/end-of-day/runs", first.url.encodedPath)
                    assertEquals(intent.key, first.headers["Idempotency-Key"])
                    assertNull(first.headers["X-Approval-Token"])
                    val body = Json.parseToJsonElement(first.body.toByteArray().decodeToString()).jsonObject
                    assertEquals(setOf("businessDate"), body.keys)
                    assertEquals("2026-11-27", body.getValue("businessDate").jsonPrimitive.content)
                    assertEquals(first.headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
                }

            requests.clear()
            core { request ->
                if (request.headers["X-Approval-Token"] == null) {
                    json(approvalProblem, HttpStatusCode.Forbidden)
                } else {
                    json(run(date = "2026-11-27"), HttpStatusCode.Created)
                }
            }.use { core ->
                val intent = Intent()
                val action = core.endOfDay.start(today, intent)
                assertFailsWith<ApiError.ApprovalRequired> { action.run(null) }
                action.run("tok-gerente")
                action.run(null)

                assertEquals(3, requests.size)
                assertNull(requests[0].headers["X-Approval-Token"])
                assertEquals("tok-gerente", requests[1].headers["X-Approval-Token"])
                assertNotEquals(requests[0].headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
                assertEquals(requests[1].headers["Idempotency-Key"], requests[2].headers["Idempotency-Key"])
                assertEquals("tok-gerente", requests[2].headers["X-Approval-Token"])
            }
        }

    @Test
    fun resumeSendsNoBody() =
        runTest {
            core { json(run(status = "RUNNING", finishedAt = "null")) }.use { core ->
                val intent = Intent()
                val action = core.endOfDay.resume(RUN, intent)
                val resumed = action.run(null)
                action.run(null)

                assertEquals("RUNNING", resumed.value.status)
                val first = requests.first()
                assertEquals(HttpMethod.Post, first.method)
                assertEquals("/api/v1/end-of-day/runs/$RUN/resume", first.url.encodedPath)
                assertTrue(first.body.toByteArray().isEmpty())
                assertNull(first.headers["If-Match"])
                assertEquals(intent.key, first.headers["Idempotency-Key"])
                assertEquals(first.headers["Idempotency-Key"], requests[1].headers["Idempotency-Key"])
            }
            core { error("não deveria chamar o servidor") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.resume("execucao-1", Intent()) }
            }
        }

    @Test
    fun startAndResumeUseTheLongerTimeout() =
        runTest {
            core { json(run(date = "2026-11-27"), HttpStatusCode.Created) }.use { core ->
                core.endOfDay.start(today, Intent()).run(null)
                core.endOfDay.resume(RUN, Intent()).run(null)
                core.endOfDay.run(RUN)
            }

            val (start, resume, read) = requests.map { assertNotNull(it.getCapabilityOrNull(HttpTimeoutCapability)) }
            listOf(start, resume).forEach {
                assertEquals(LONG_TIMEOUT, it.requestTimeoutMillis)
                assertEquals(LONG_TIMEOUT, it.socketTimeoutMillis)
            }
            assertEquals(DEFAULT_TIMEOUT, read.requestTimeoutMillis)
            assertEquals(DEFAULT_TIMEOUT, read.socketTimeoutMillis)
        }

    /** O prazo da chamada vale sobre o do cliente: com o padrão em 100 ms, a resposta de 300 ms ainda chega. */
    @Test
    fun startOutlivesTheClientDefaultTimeout() =
        runBlocking {
            val client =
                createCoreHttpClient(
                    MockEngine {
                        delay(300)
                        json(run(date = "2026-11-27"), HttpStatusCode.Created)
                    },
                ) { install(HttpTimeout) { requestTimeoutMillis = 100 } }
            client.use {
                val base = ogenBase(it, "http://servidor.teste")
                val facade = EndOfDayFacade(ReportingApi(base), EndOfDayApi(base), ApiExecutor())

                assertEquals(
                    RUN,
                    facade
                        .start(today, Intent())
                        .run(null)
                        .value.id,
                )
                assertEquals(
                    RUN,
                    facade
                        .resume(RUN, Intent())
                        .run(null)
                        .value.id,
                )
                assertFailsWith<ApiError.Network> { facade.run(RUN) }
            }
        }

    @Test
    fun runExistsExposesTheRunIdWhenPresent() =
        runTest {
            val withId = ""","runId":"$RUN""""
            listOf(withId to RUN, "" to null, ""","runId":"execucao-1"""" to null, ""","runId":null""" to null)
                .forEach { (extension, expected) ->
                    core { json(refusal("END_OF_DAY_RUN_EXISTS", extension), HttpStatusCode.Conflict) }.use { core ->
                        val error = assertFailsWith<ApiError.Problem> { core.endOfDay.start(today, Intent()).run(null) }
                        assertEquals(
                            "Já existe um fechamento em andamento ou com falha para esta data.",
                            error.userMessage,
                        )
                        assertEquals(EndOfDayRefusal.RunExists(expected), endOfDayRefusalOf(error))
                    }
                }
            core { json(refusal("END_OF_DAY_ALREADY_CLOSED", withId), HttpStatusCode.Conflict) }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.endOfDay.start(today, Intent()).run(null) }
                assertNull(endOfDayRefusalOf(error))
            }
            assertNull(endOfDayRefusalOf(ApiError.Unexpected(502)))
        }

    @Test
    fun dateMismatchExposesTheCurrentBusinessDate() =
        runTest {
            val cases =
                listOf(
                    ""","currentBusinessDate":"2026-11-28"""" to BusinessDate(LocalDate.of(2026, 11, 28)),
                    "" to null,
                    ""","currentBusinessDate":"28/11/2026"""" to null,
                    ""","currentBusinessDate":20261128""" to null,
                )
            cases.forEach { (extension, expected) ->
                core { json(refusal("END_OF_DAY_DATE_MISMATCH", extension), HttpStatusCode.Conflict) }.use { core ->
                    val error = assertFailsWith<ApiError.Problem> { core.endOfDay.start(today, Intent()).run(null) }
                    assertEquals("A data informada não é a data operacional atual.", error.userMessage)
                    assertEquals(EndOfDayRefusal.DateMismatch(expected), endOfDayRefusalOf(error))
                }
            }
        }

    @Test
    fun runsPageReadsTheCursor() =
        runTest {
            val page =
                core {
                    json("""{"items":[${run()},${run(RUN_OLDER, "2026-11-25", "FAILED")}],"nextCursor":"c2"}""")
                }.use { it.endOfDay.runs("c1", 50) }

            val request = requests.single()
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/end-of-day/runs", request.url.encodedPath)
            assertEquals("c1", request.url.parameters["cursor"])
            assertEquals("50", request.url.parameters["limit"])
            assertEquals("c2", page.nextCursor)
            assertEquals(listOf(RUN, RUN_OLDER), page.items.map { it.id })
            val first = page.items.first()
            assertEquals(BusinessDate(LocalDate.of(2026, 11, 26)), first.businessDate)
            assertEquals("COMPLETED", first.status)
            assertEquals("AUTOMATIC", first.trigger)
            assertEquals(Instant.parse("2026-11-27T06:00:00Z"), first.startedAt)
            assertEquals(Instant.parse("2026-11-27T06:01:00Z"), first.finishedAt)
            assertEquals(7L, first.version)
            assertEquals("FAILED", page.items.last().status)

            requests.clear()
            val last = core { json("""{"items":[]}""") }.use { it.endOfDay.runs(null, 50) }
            assertNull(requests.single().url.parameters["cursor"])
            assertNull(last.nextCursor)
            assertTrue(last.items.isEmpty())
        }

    @Test
    fun runReadsStepsInPositionOrder() =
        runTest {
            val steps =
                listOf(
                    step("Marcar não comparecimentos", 2, "PAUSED", null),
                    step("Lançar diárias", 1),
                    step("Avançar a data", 3, "PENDING", null, started = false),
                ).joinToString(",")
            val read =
                core { json(run(status = "RUNNING", steps = steps, finishedAt = "null")) }
                    .use { it.endOfDay.run(RUN) }

            assertEquals("/api/v1/end-of-day/runs/$RUN", requests.single().url.encodedPath)
            assertEquals("RUNNING", read.status)
            assertNull(read.finishedAt)
            assertEquals(listOf(1, 2, 3), read.steps.map { it.position })
            assertEquals(
                RunStep(
                    "Lançar diárias",
                    1,
                    "COMPLETED",
                    1,
                    Instant.parse("2026-11-27T06:00:00Z"),
                    Instant.parse("2026-11-27T06:00:05Z"),
                    "12 diárias lançadas",
                ),
                read.steps.first(),
            )
            assertEquals("PAUSED", read.steps[1].status)
            assertNull(read.steps[1].result)
            assertNull(read.steps[2].startedAt)
            assertNull(read.steps[2].finishedAt)

            core { problem(HttpStatusCode.NotFound, "END_OF_DAY_RUN_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.endOfDay.run(RUN) }
                assertEquals(404, error.status)
                assertEquals("END_OF_DAY_RUN_NOT_FOUND", error.code)
            }
            core { json(run().replace("2026-11-27T06:00:00Z", "cedo")) }.use { core ->
                assertNoValue(assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.run(RUN) }, "cedo")
            }
        }

    @Test
    fun issuesPageReadsTheCursor() =
        runTest {
            val page =
                core { json("""{"items":[${issue()},${issue(null, true)}],"nextCursor":"i2"}""") }
                    .use { it.endOfDay.issues(RUN, "i1", 50) }

            val request = requests.single()
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("/api/v1/end-of-day/runs/$RUN/issues", request.url.encodedPath)
            assertEquals("i1", request.url.parameters["cursor"])
            assertEquals("50", request.url.parameters["limit"])
            assertEquals("i2", page.nextCursor)
            assertEquals(
                RunIssue(
                    ISSUE,
                    "CASHIER_SHIFT_OPEN",
                    ISSUE_MESSAGE,
                    "Conferir turnos",
                    false,
                    Instant.parse("2026-11-27T06:00:03Z"),
                ),
                page.items.first(),
            )
            assertNull(page.items.last().stepName)
            assertTrue(page.items.last().resolved)
            page.items.forEach { assertFalse(ISSUE_MESSAGE in it.toString(), it.toString()) }
            assertFalse("SIGILO" in page.toString(), page.toString())

            core { problem(HttpStatusCode.NotFound, "END_OF_DAY_RUN_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.endOfDay.issues(RUN, null, 50) }
                assertEquals(404, error.status)
                assertEquals("END_OF_DAY_RUN_NOT_FOUND", error.code)
            }
        }

    @Test
    fun runIdOutsideUuidIsIncompatible() =
        runTest {
            core { error("não deveria chamar o servidor") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.run("execucao-1") }
                assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.issues("execucao-1", null, 50) }
            }
            assertTrue(requests.isEmpty())
        }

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
            val emptyBody =
                """{"folios":[],"cashierShifts":[],"fnrhSubmissions":[],"receiptRequests":[],"refundRequests":[]}"""
            val empty = core { json(emptyBody) }.use { it.endOfDay.pending() }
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
    fun pendingDeliversRefundRequestsWithoutChangingTheOtherLists() =
        runTest {
            val empty = core { json(body()) }.use { it.endOfDay.pending() }
            val withRefund = core { json(body(refunds = refund())) }.use { it.endOfDay.pending() }

            assertEquals(emptyList(), empty.refunds)
            assertEquals(empty.copy(refunds = withRefund.refunds), withRefund)
            assertEquals(
                PendingRefund(
                    refundRequestId = REFUND,
                    folioId = FOLIO,
                    folioNumber = FOLIO_NUMBER,
                    amount = Money(BigDecimal("80.00")),
                    method = "PIX",
                    settledAt = Instant.parse("2026-11-27T13:00:00Z"),
                ),
                withRefund.refunds.single(),
            )
            assertFalse(
                withRefund.refunds
                    .single()
                    .toString()
                    .contains(FOLIO_NUMBER),
            )
            assertFalse(
                withRefund.refunds
                    .single()
                    .toString()
                    .contains("80"),
            )
            assertEquals(FOLIO_NUMBER, withRefund.folios.single().folioNumber)
            assertEquals(1, withRefund.receipts.size)
        }

    @Test
    fun pendingWithoutRefundRequestsIsIncompatibleNotASerializationError() =
        runTest {
            val older = """{"folios":[],"cashierShifts":[],"fnrhSubmissions":[],"receiptRequests":[]}"""
            core { json(older) }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.endOfDay.pending() }
            }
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
