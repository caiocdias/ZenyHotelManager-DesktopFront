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
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
private const val NOT_UUID = "id-que-nao-e-uuid"
private const val ETAG = "\"ooo-3\""
private const val MAX_REASON = 500
private const val MAX_RESPONSIBLE = 120

/** As fachadas de bloqueio (OOO e OOS) contra o `MockEngine`, pelo `ZenyCore` real. */
@Suppress("TooManyFunctions") // um teste por critério de aceite
class OutOfOrderFacadeTest {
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
        reason: String = "Vazamento",
        responsible: String = "Maria",
    ) = """{"endsOn":"2026-12-03","id":"$PERIOD","kind":"$kind","openedAt":"2026-11-26T10:00:00Z",
        "reason":"$reason","responsible":"$responsible","returnStatus":"DIRTY","roomId":"$ROOM",
        "startsOn":"2026-12-01","updatedAt":"2026-11-26T10:00:00Z","version":3}"""

    private fun page(next: String?) =
        """{"items":[${period()}],"nextCursor":${if (next == null) "null" else "\"$next\""}}"""

    private fun date(text: String) = BusinessDate.parse(text)

    private fun input(
        reason: String = "  Vazamento  ",
        responsible: String = "  Maria ",
        starts: String = "2026-12-01",
        ends: String = "2026-12-03",
        kind: BlockKind = BlockKind.OUT_OF_ORDER,
    ) = OutOfOrderInput(kind, date(starts), date(ends), reason, responsible, ReturnHousekeeping.DIRTY)

    private fun edit(
        reason: String = "Vazamento",
        responsible: String = "Maria",
        starts: String = "2026-12-01",
        ends: String = "2026-12-03",
    ) = OutOfOrderEdit(date(starts), date(ends), reason, responsible, ReturnHousekeeping.CLEAN)

    private suspend fun bodyOf(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject

    private fun version(): OutOfOrderVersion = OutOfOrderVersion(Json.decodeFromString(period()), ETAG)

    @Test
    fun pageSendsTheFilters() =
        runTest {
            core { json(page("c2")) }.use { core ->
                val filter = OutOfOrderFilter(date("2026-12-01"), date("2026-12-31"), BlockKind.OUT_OF_SERVICE)
                val result = core.outOfOrder.page(filter, "c1", 20)
                assertEquals(1, result.items.size)
                assertEquals("c2", result.nextCursor)
                val url = requests.single().url
                assertEquals("2026-12-01", url.parameters["from"])
                assertEquals("2026-12-31", url.parameters["to"])
                assertEquals("OUT_OF_SERVICE", url.parameters["kind"])
                assertEquals("c1", url.parameters["cursor"])
                assertEquals("20", url.parameters["limit"])
                assertNull(url.parameters["roomId"])
            }
        }

    @Test
    fun pageOmitsFiltersNotGivenAndTreatsBlankCursorAsEnd() =
        runTest {
            core { json(page("  ")) }.use { core ->
                val result = core.outOfOrder.page(OutOfOrderFilter(null, null, null), null)
                assertNull(result.nextCursor)
                val url = requests.single().url
                listOf("from", "to", "kind", "roomId", "cursor").forEach { assertNull(url.parameters[it], it) }
            }
        }

    @Test
    fun pageRefusesInvertedRangeBeforeTheNetwork() =
        runTest {
            core { json(page(null)) }.use { core ->
                val filter = OutOfOrderFilter(date("2026-12-05"), date("2026-12-01"), null)
                assertFailsWith<LocalValidationException> { core.outOfOrder.page(filter, null) }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun periodVersionReturnsTheEtag() =
        runTest {
            core { json(period(), HttpStatusCode.OK, "ETag" to ETAG) }.use { core ->
                val read = core.outOfOrder.period(ROOM, PERIOD)
                assertEquals(ETAG, read.etag)
                assertEquals(PERIOD, read.period.id.toString())
                assertTrue(
                    requests
                        .single()
                        .url.encodedPath
                        .endsWith("/rooms/$ROOM/out-of-order/$PERIOD"),
                )
            }
        }

    @Test
    fun periodWithoutEtagIsIncompatible() =
        runTest {
            listOf(null, " ").forEach { etag ->
                val extra = if (etag == null) emptyArray() else arrayOf("ETag" to etag)
                core { json(period(), HttpStatusCode.OK, *extra) }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse> { core.outOfOrder.period(ROOM, PERIOD) }
                }
            }
        }

    @Test
    fun periodNotFoundIsTyped() =
        runTest {
            core { problem(HttpStatusCode.NotFound, "OUT_OF_ORDER_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.outOfOrder.period(ROOM, PERIOD) }
                assertEquals("OUT_OF_ORDER_NOT_FOUND", error.code)
            }
        }

    @Test
    fun openSendsEveryFieldExplicitly() =
        runTest {
            core { json(period(), HttpStatusCode.Created) }.use { core ->
                val done = core.outOfOrder.open(ROOM, input()).run("tok-gerente")
                assertEquals(PERIOD, done.value.id.toString())
                val request = requests.single()
                assertEquals(HttpMethod.Post, request.method)
                assertTrue(request.url.encodedPath.endsWith("/rooms/$ROOM/out-of-order"))
                assertEquals("tok-gerente", request.headers["X-Approval-Token"])
                assertNull(request.headers["Idempotency-Key"])
                val body = bodyOf(request)
                assertEquals("OUT_OF_ORDER", body.getValue("kind").jsonPrimitive.content)
                assertEquals("2026-12-01", body.getValue("startsOn").jsonPrimitive.content)
                assertEquals("2026-12-03", body.getValue("endsOn").jsonPrimitive.content)
                assertEquals("Vazamento", body.getValue("reason").jsonPrimitive.content)
                assertEquals("Maria", body.getValue("responsible").jsonPrimitive.content)
                assertEquals("DIRTY", body.getValue("returnStatus").jsonPrimitive.content)
            }
        }

    @Test
    fun openWithoutTokenSendsNone() =
        runTest {
            core { json(period("OUT_OF_SERVICE"), HttpStatusCode.Created) }.use { core ->
                core.outOfOrder.open(ROOM, input(kind = BlockKind.OUT_OF_SERVICE)).run(null)
                assertNull(requests.single().headers["X-Approval-Token"])
                assertEquals("OUT_OF_SERVICE", bodyOf(requests.single()).getValue("kind").jsonPrimitive.content)
            }
        }

    @Test
    fun openErrorsAreTyped() =
        runTest {
            val approval =
                """{"code":"APPROVAL_REQUIRED","detail":"d","action":"rooms.out-of-order.open",
                "permission":"rooms.outoforder.manage","resourceRef":"rooms.room:$ROOM"}"""
            core { json(approval, HttpStatusCode.Forbidden) }.use { core ->
                val required =
                    assertFailsWith<ApiError.ApprovalRequired> { core.outOfOrder.open(ROOM, input()).run(null) }
                assertEquals("rooms.out-of-order.open", required.action)
            }
            listOf(
                HttpStatusCode.Conflict to "OUT_OF_ORDER_OVERLAP",
                HttpStatusCode.UnprocessableEntity to "OUT_OF_ORDER_ROOM_OCCUPIED",
                HttpStatusCode.UnprocessableEntity to "OUT_OF_ORDER_PERIOD_IN_PAST",
            ).forEach { (status, code) ->
                core { problem(status, code) }.use { core ->
                    val error = assertFailsWith<ApiError.Problem> { core.outOfOrder.open(ROOM, input()).run(null) }
                    assertEquals(code, error.code)
                    assertEquals(status.value, error.status)
                }
            }
        }

    @Test
    fun updateSendsIfMatchAndTheWholeBody() =
        runTest {
            core { json(period(), HttpStatusCode.OK, "ETag" to "\"ooo-4\"") }.use { core ->
                core.outOfOrder.update(version(), edit(reason = " Novo motivo ")).run("tok")
                val request = requests.single()
                assertEquals(HttpMethod.Put, request.method)
                assertTrue(request.url.encodedPath.endsWith("/rooms/$ROOM/out-of-order/$PERIOD"))
                assertEquals(ETAG, request.headers["If-Match"])
                assertEquals("tok", request.headers["X-Approval-Token"])
                assertNull(request.headers["Idempotency-Key"])
                val body = bodyOf(request)
                assertEquals(setOf("startsOn", "endsOn", "reason", "responsible", "returnStatus"), body.keys)
                assertEquals("Novo motivo", body.getValue("reason").jsonPrimitive.content)
                assertEquals("CLEAN", body.getValue("returnStatus").jsonPrimitive.content)
            }
        }

    @Test
    fun updateWithBlankEtagFailsBeforeTheNetwork() =
        runTest {
            core { json(period()) }.use { core ->
                assertFailsWith<LocalValidationException> {
                    core.outOfOrder.update(version().copy(etag = "  "), edit())
                }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun updatePreconditionErrorsAreTyped() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.outOfOrder.update(version(), edit()).run(null) }
            }
            core { problem(HttpStatusCode.PreconditionRequired, "PRECONDITION_REQUIRED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.outOfOrder.update(version(), edit()).run(null) }
                assertEquals(HttpStatusCode.PreconditionRequired.value, error.status)
            }
        }

    @Test
    fun releaseSendsNoBody() =
        runTest {
            core { json(period(), HttpStatusCode.OK) }.use { core ->
                core.outOfOrder.release(ROOM, PERIOD).run("tok")
                val request = requests.single()
                assertEquals(HttpMethod.Post, request.method)
                assertTrue(request.url.encodedPath.endsWith("/rooms/$ROOM/out-of-order/$PERIOD/release"))
                assertEquals("tok", request.headers["X-Approval-Token"])
                assertNull(request.headers["If-Match"])
                assertNull(request.headers["Idempotency-Key"])
                assertEquals(0, request.body.toByteArray().size)
            }
        }

    @Test
    fun localRefusals() =
        runTest {
            core { json(period()) }.use { core ->
                val facade = core.outOfOrder
                assertFailsWith<IllegalArgumentException> { facade.open(NOT_UUID, input()) }
                assertFailsWith<IllegalArgumentException> { facade.release(ROOM, NOT_UUID) }
                assertFailsWith<IllegalArgumentException> { facade.release(NOT_UUID, PERIOD) }
                assertFailsWith<IllegalArgumentException> { facade.period(NOT_UUID, PERIOD) }
                val bad =
                    listOf(
                        input(reason = "  "),
                        input(responsible = ""),
                        input(reason = SECRET + "x".repeat(MAX_REASON)),
                        input(responsible = SECRET + "y".repeat(MAX_RESPONSIBLE)),
                        input(starts = "2026-12-05", ends = "2026-12-01"),
                        input(starts = "2026-01-01", ends = "2027-01-01"),
                    )
                bad.forEach { value ->
                    val error = assertFailsWith<LocalValidationException> { facade.open(ROOM, value) }
                    assertFalse(error.message.orEmpty().contains(SECRET))
                }
                assertFailsWith<LocalValidationException> { facade.update(version(), edit(reason = "")) }
                assertFailsWith<LocalValidationException> { facade.update(version(), edit(responsible = " ")) }
                assertFailsWith<LocalValidationException> {
                    facade.update(version(), edit(starts = "2026-12-05", ends = "2026-12-01"))
                }
                assertTrue(requests.isEmpty())
            }
        }

    @Test
    fun limitsAreInclusive() =
        runTest {
            core { json(period(), HttpStatusCode.Created) }.use { core ->
                val edge =
                    input(
                        starts = "2026-12-01",
                        ends = "2027-11-30",
                        reason = "r".repeat(MAX_REASON),
                        responsible = "p".repeat(MAX_RESPONSIBLE),
                    )
                core.outOfOrder.open(ROOM, edge).run(null)
                assertEquals(1, requests.size)
            }
        }

    @Test
    fun toStringHidesReasonAndResponsible() {
        val text =
            listOf(
                input(reason = SECRET, responsible = SECRET).toString(),
                edit(reason = SECRET, responsible = SECRET).toString(),
                OutOfOrderVersion(Json.decodeFromString(period(reason = SECRET, responsible = SECRET)), ETAG)
                    .toString(),
            )
        text.forEach { assertFalse(it.contains(SECRET), it) }
    }
}
