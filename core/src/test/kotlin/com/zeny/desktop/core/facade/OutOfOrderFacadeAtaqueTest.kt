package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val PERIOD = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val SECRET = "segredo-de-pessoa"

/** O `ETag` que não se monta a partir da `version` (3): quem o montasse mandaria outro `If-Match`. */
private const val OPAQUE_ETAG = "W/\"a1b2c3\""

/** Ataques à fachada de bloqueios: os erros do contrato que a suíte da Task 1 não fixa e o `If-Match` opaco. */
@Suppress("TooManyFunctions") // um ataque por comportamento
class OutOfOrderFacadeAtaqueTest {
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

    private fun period(
        kind: String = "OUT_OF_ORDER",
        returnStatus: String = "DIRTY",
        reason: String = "Vazamento",
    ) = """{"endsOn":"2026-12-03","id":"$PERIOD","kind":"$kind","openedAt":"2026-11-26T10:00:00Z",
        "reason":"$reason","responsible":"Maria","returnStatus":"$returnStatus","roomId":"$ROOM",
        "startsOn":"2026-12-01","updatedAt":"2026-11-26T10:00:00Z","version":3}"""

    private fun date(text: String) = BusinessDate.parse(text)

    private fun input() =
        OutOfOrderInput(
            BlockKind.OUT_OF_ORDER,
            date("2026-12-01"),
            date("2026-12-03"),
            "Vazamento",
            "Maria",
            ReturnHousekeeping.INSPECTED,
        )

    private fun edit(
        starts: String = "2026-12-01",
        ends: String = "2026-12-03",
        reason: String = "Vazamento",
        responsible: String = "Maria",
    ) = OutOfOrderEdit(date(starts), date(ends), reason, responsible, ReturnHousekeeping.DIRTY)

    private fun version(etag: String = OPAQUE_ETAG) = OutOfOrderVersion(Json.decodeFromString(period()), etag)

    private fun approvalRequired(action: String) =
        """{"code":"APPROVAL_REQUIRED","detail":"d","action":"$action",
        "permission":"rooms.outoforder.manage","resourceRef":"rooms.room:$ROOM"}"""

    @Test
    fun pageWithServerPeriodInvalidIsTyped() =
        runTest {
            core { problem(HttpStatusCode.BadRequest, "OUT_OF_ORDER_PERIOD_INVALID") }.use { core ->
                val error =
                    assertFailsWith<ApiError.Problem> {
                        core.outOfOrder.page(OutOfOrderFilter(date("2026-12-01"), null, null), null)
                    }
                assertEquals("OUT_OF_ORDER_PERIOD_INVALID", error.code)
                assertEquals(400, error.status)
                assertEquals("O período do bloqueio de manutenção está inválido.", error.userMessage)
            }
        }

    @Test
    fun pageSameDayRangeGoesToTheNetwork() =
        runTest {
            core { json("""{"items":[],"nextCursor":null}""") }.use { core ->
                val day = date("2026-12-01")
                val result = core.outOfOrder.page(OutOfOrderFilter(day, day, BlockKind.OUT_OF_ORDER), null)
                assertTrue(result.items.isEmpty())
                assertNull(result.nextCursor)
                assertEquals("OUT_OF_ORDER", requests.single().url.parameters["kind"])
            }
        }

    @Test
    fun pageWithKindOutsideTheContractIsIncompatible() =
        runTest {
            core { json("""{"items":[${period(kind = "BROKEN")}],"nextCursor":null}""") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.outOfOrder.page(OutOfOrderFilter(null, null, null), null)
                }
            }
            core { json("""{"items":[${period(returnStatus = "WET")}],"nextCursor":null}""") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> {
                    core.outOfOrder.page(OutOfOrderFilter(null, null, null), null)
                }
            }
        }

    @Test
    fun releaseApprovalRequiredAndNotFoundAreTyped() =
        runTest {
            core { json(approvalRequired("rooms.out-of-order.release"), HttpStatusCode.Forbidden) }.use { core ->
                val required =
                    assertFailsWith<ApiError.ApprovalRequired> { core.outOfOrder.release(ROOM, PERIOD).run(null) }
                assertEquals("rooms.out-of-order.release", required.action)
            }
            core { problem(HttpStatusCode.NotFound, "OUT_OF_ORDER_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.outOfOrder.release(ROOM, PERIOD).run("tok") }
                assertEquals("OUT_OF_ORDER_NOT_FOUND", error.code)
                assertEquals(404, error.status)
            }
            core { problem(HttpStatusCode.Forbidden, "PERMISSION_DENIED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.outOfOrder.release(ROOM, PERIOD).run(null) }
                assertEquals("PERMISSION_DENIED", error.code)
            }
        }

    @Test
    fun updateContractErrorsAreTyped() =
        runTest {
            listOf(
                HttpStatusCode.UnprocessableEntity to "OUT_OF_ORDER_RELEASED",
                HttpStatusCode.UnprocessableEntity to "OUT_OF_ORDER_PERIOD_IN_PAST",
                HttpStatusCode.UnprocessableEntity to "OUT_OF_ORDER_ROOM_OCCUPIED",
                HttpStatusCode.Conflict to "OUT_OF_ORDER_OVERLAP",
                HttpStatusCode.NotFound to "OUT_OF_ORDER_NOT_FOUND",
            ).forEach { (status, code) ->
                core { problem(status, code) }.use { core ->
                    val error =
                        assertFailsWith<ApiError.Problem> { core.outOfOrder.update(version(), edit()).run(null) }
                    assertEquals(code, error.code)
                    assertEquals(status.value, error.status)
                }
            }
            core { json(approvalRequired("rooms.out-of-order.update"), HttpStatusCode.Forbidden) }.use { core ->
                val required =
                    assertFailsWith<ApiError.ApprovalRequired> { core.outOfOrder.update(version(), edit()).run(null) }
                assertEquals("rooms.out-of-order.update", required.action)
            }
        }

    @Test
    fun preconditionRequiredWithoutBodyIsUnexpected428() =
        runTest {
            core { respond("", HttpStatusCode.PreconditionRequired) }.use { core ->
                val error = assertFailsWith<ApiError.Unexpected> { core.outOfOrder.update(version(), edit()).run(null) }
                assertEquals(428, error.status)
            }
        }

    @Test
    fun ifMatchIsTheEtagReadNeverOneBuiltFromTheVersion() =
        runTest {
            core { json(period()) }.use { core ->
                core.outOfOrder.update(version(), edit()).run(null)
                assertEquals(OPAQUE_ETAG, requests.single().headers["If-Match"])
            }
        }

    @Test
    fun approvedRepeatSendsOnlyTheTokenWithTheSameBody() =
        runTest {
            var calls = 0
            core {
                calls++
                if (calls == 1) {
                    json(approvalRequired("rooms.out-of-order.open"), HttpStatusCode.Forbidden)
                } else {
                    json(period(), HttpStatusCode.Created)
                }
            }.use { core ->
                val action = core.outOfOrder.open(ROOM, input())
                assertFailsWith<ApiError.ApprovalRequired> { action.run(null) }
                action.run("tok-gerente")
                assertEquals(2, requests.size)
                val (first, second) = requests
                assertNull(first.headers["X-Approval-Token"])
                assertEquals("tok-gerente", second.headers["X-Approval-Token"])
                requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
                assertEquals(
                    first.body.toByteArray().decodeToString(),
                    second.body.toByteArray().decodeToString(),
                    "a repetição aprovada mudou o corpo",
                )
                assertTrue(
                    first.body
                        .toByteArray()
                        .decodeToString()
                        .contains("\"returnStatus\":\"INSPECTED\""),
                )
            }
        }

    @Test
    fun updateRefusesTooLongPeriodAndTextsBeforeTheNetwork() =
        runTest {
            core { json(period()) }.use { core ->
                val facade = core.outOfOrder
                listOf(
                    edit(starts = "2026-01-01", ends = "2027-01-01"),
                    edit(reason = SECRET + "x".repeat(500)),
                    edit(responsible = SECRET + "y".repeat(120)),
                ).forEach { value ->
                    val error = assertFailsWith<LocalValidationException> { facade.update(version(), value) }
                    assertFalse(error.message.orEmpty().contains(SECRET))
                }
                // 365 dias contando as duas pontas ainda vão.
                facade.update(version(), edit(starts = "2026-12-01", ends = "2027-11-30")).run(null)
                assertEquals(1, requests.size)
            }
        }

    @Test
    fun localValidationMessagesNeverCarryTheReason() =
        runTest {
            core { json(period()) }.use { core ->
                val bad = input().copy(reason = " ", responsible = SECRET)
                val error = assertFailsWith<LocalValidationException> { core.outOfOrder.open(ROOM, bad) }
                assertFalse(error.message.orEmpty().contains(SECRET))
                assertFalse(bad.toString().contains(SECRET))
                assertTrue(requests.isEmpty())
            }
        }
}
