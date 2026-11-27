package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val DAMAGE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val DAMAGE_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d02"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d11"
private const val AREA = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d12"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d21"
private const val CODE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d31"
private const val RESERVATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d41"
private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d51"
private const val POSTING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d61"
private const val PATH = "/api/v1/damage-reports"
private const val DESCRIPTION = "Espelho SIGILO trincado"
private const val REASON = "Cortesia SIGILO"

/** Os danos contra o `MockEngine`: a lista, a leitura por id, o registro, a revisão, a cobrança e a dispensa. */
class DamageReportsFacadeTest {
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

    @Suppress("LongParameterList") // os campos do dano que os testes variam
    private fun damage(
        id: String = DAMAGE,
        room: String? = ROOM,
        area: String? = null,
        status: String = "REPORTED",
        estimated: String? = "120.50",
        final: String? = null,
        code: String? = null,
        reservation: String? = RESERVATION,
        folio: String? = null,
        posting: String? = null,
        reason: String? = null,
    ) = """{"id":"$id","roomId":${room.quoted()},"areaId":${area.quoted()},"description":"$DESCRIPTION",
        "estimatedCost":${estimated.quoted()},"finalAmount":${final.quoted()},"transactionCodeId":${code.quoted()},
        "reservationId":${reservation.quoted()},"folioId":${folio.quoted()},"postingId":${posting.quoted()},
        "status":"$status","source":"MANUAL","waiverReason":${reason.quoted()},"occurredAt":"2026-11-20T13:00:00Z",
        "reportedBy":"$USER","createdAt":"2026-11-20T13:00:00Z","updatedAt":"2026-11-20T13:00:00Z"}"""

    private fun String?.quoted() = this?.let { "\"$it\"" } ?: "null"

    private suspend fun bodyOf(request: HttpRequestData): JsonObject =
        Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject

    @Test
    fun damagesReadEveryPage() =
        runTest {
            val waived =
                damage(DAMAGE_2, null, AREA, "WAIVED", estimated = null, reservation = null, reason = REASON)
            core { request ->
                if (request.url.parameters["cursor"] == null) {
                    json("""{"items":[${damage()}],"nextCursor":"c2"}""")
                } else {
                    json("""{"items":[$waived],"nextCursor":null}""")
                }
            }.use { core ->
                val first = core.damages.damages(null, 50)
                val second = core.damages.damages(first.nextCursor, 50)

                assertEquals(listOf(DAMAGE), first.items.map { it.id })
                assertEquals("c2", first.nextCursor)
                assertEquals(listOf(DAMAGE_2), second.items.map { it.id })
                assertNull(second.nextCursor)
                requests.forEach {
                    assertEquals(HttpMethod.Get, it.method)
                    assertEquals(PATH, it.url.encodedPath)
                    assertEquals("50", it.url.parameters["limit"])
                }
                assertEquals("c2", requests[1].url.parameters["cursor"])
                val row = first.items.single()
                assertEquals(ROOM, row.roomId)
                assertNull(row.areaId)
                assertEquals(DESCRIPTION, row.description)
                assertEquals(Money(BigDecimal("120.50")), row.estimatedCost)
                assertNull(row.finalAmount)
                assertEquals(RESERVATION, row.reservationId)
                assertEquals("REPORTED", row.status)
                assertEquals("MANUAL", row.source)
                assertEquals(Instant.parse("2026-11-20T13:00:00Z"), row.occurredAt)
                assertNull(row.version, "a lista não tem versão por dano")
                val other = second.items.single()
                assertEquals(AREA, other.areaId)
                assertNull(other.estimatedCost)
                assertNull(other.reservationId)
                assertEquals(REASON, other.waiverReason)
            }
        }

    @Test
    fun damageReadsWithItsVersion() =
        runTest {
            val charged =
                damage(status = "CHARGED", final = "150.00", code = CODE, folio = FOLIO, posting = POSTING)
            core { json(charged, HttpStatusCode.OK, HttpHeaders.ETag to "\"7\"") }.use { core ->
                val read = core.damages.damage(DAMAGE)

                assertEquals(DAMAGE, read.id)
                assertEquals(7L, read.version)
                assertEquals(Money(BigDecimal("150.00")), read.finalAmount)
                assertEquals(CODE, read.transactionCodeId)
                assertEquals(FOLIO, read.folioId)
                assertEquals(POSTING, read.postingId)
                assertEquals("$PATH/$DAMAGE", requests.single().url.encodedPath)
            }
            listOf<String?>(null, "W/\"7\"", "\"sete\"").forEach { etag ->
                core {
                    if (etag == null) json(damage()) else json(damage(), HttpStatusCode.OK, HttpHeaders.ETag to etag)
                }.use { core -> assertFailsWith<ApiError.IncompatibleResponse> { core.damages.damage(DAMAGE) } }
            }
            core { problem(HttpStatusCode.NotFound, "HOUSEKEEPING_DAMAGE_NOT_FOUND") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.damages.damage(DAMAGE) }
                assertEquals(404, error.status)
                assertEquals("O registro de dano não foi encontrado.", error.userMessage)
            }
            listOf(damage().replace("2026-11-20T13", "ontem"), damage(estimated = "12,50")).forEach { broken ->
                core { json("""{"items":[$broken]}""") }.use { core ->
                    assertFailsWith<ApiError.IncompatibleResponse> { core.damages.damages(null, 50) }
                }
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                assertFailsWith<ApiError.IncompatibleResponse> { core.damages.damage("dano-1") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun registerSendsTheCostAsDecimalText() =
        runTest {
            core { json(damage(), HttpStatusCode.Created, HttpHeaders.ETag to "\"1\"") }.use { core ->
                val created =
                    core.damages.register(DamageRequest(ROOM, null, "  $DESCRIPTION  ", Money(BigDecimal("1234.5"))))
                core.damages.register(DamageRequest(null, AREA, DESCRIPTION, null))
                core.damages.register(DamageRequest(ROOM, null, DESCRIPTION, Money(BigDecimal("0"))))
                core.damages.register(DamageRequest(ROOM, null, DESCRIPTION, Money(BigDecimal("99999.99"))))

                assertEquals(DAMAGE, created.id)
                assertEquals(1L, created.version, "a versão do ETag no 201")
                assertEquals(RESERVATION, created.reservationId, "o vínculo vem da resposta")
                requests.forEach {
                    assertEquals(HttpMethod.Post, it.method)
                    assertEquals(PATH, it.url.encodedPath)
                    assertNull(it.headers["Idempotency-Key"], "o contrato não tem Idempotency-Key")
                }
                val inRoom = bodyOf(requests[0])
                assertEquals(setOf("roomId", "description", "estimatedCost"), inRoom.keys)
                assertEquals(ROOM, inRoom.getValue("roomId").jsonPrimitive.content)
                assertEquals(DESCRIPTION, inRoom.getValue("description").jsonPrimitive.content, "aparada")
                val cost = inRoom.getValue("estimatedCost").jsonPrimitive
                assertTrue(cost.isString, "texto, não número")
                assertEquals("1234.5", cost.content, "decimal com ponto, sem milhar")
                assertEquals(setOf("areaId", "description"), bodyOf(requests[1]).keys, "sem custo, ausente")
                assertEquals("0", bodyOf(requests[2]).getValue("estimatedCost").jsonPrimitive.content)
                assertEquals("99999.99", bodyOf(requests[3]).getValue("estimatedCost").jsonPrimitive.content)
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                listOf(
                    DamageRequest(ROOM, AREA, DESCRIPTION, null),
                    DamageRequest(null, null, DESCRIPTION, null),
                    DamageRequest(ROOM, null, "   ", null),
                    DamageRequest(ROOM, null, "SIGILO" + "x".repeat(495), null),
                    DamageRequest(ROOM, null, DESCRIPTION, Money(BigDecimal("-0.01"))),
                    DamageRequest(ROOM, null, DESCRIPTION, Money(BigDecimal("100000"))),
                    DamageRequest(ROOM, null, DESCRIPTION, Money(BigDecimal("1.234"))),
                    DamageRequest("uh-SIGILO", null, DESCRIPTION, null),
                ).forEach { input ->
                    val error = assertFailsWith<LocalValidationException> { core.damages.register(input) }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                    assertFalse("1.234" in error.message.orEmpty() || "100000" in error.message.orEmpty())
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun reviewSendsTheReservationAsGiven() =
        runTest {
            val reviewed = damage(status = "REVIEWED", final = "150.00", code = CODE)
            core { json(reviewed, HttpStatusCode.OK, HttpHeaders.ETag to "\"4\"") }.use { core ->
                val kept = core.damages.review(DAMAGE, 3, DamageReview(Money(BigDecimal("150.00")), CODE, RESERVATION))
                core.damages.review(DAMAGE, 4, DamageReview(Money(BigDecimal("0.01")), CODE, null))

                assertEquals("REVIEWED", kept.status)
                assertEquals(4L, kept.version)
                requests.forEach {
                    assertEquals(HttpMethod.Post, it.method)
                    assertEquals("$PATH/$DAMAGE/review", it.url.encodedPath)
                }
                assertEquals(listOf("\"3\"", "\"4\""), requests.map { it.headers[HttpHeaders.IfMatch] })
                val keep = bodyOf(requests[0])
                assertEquals(setOf("finalAmount", "transactionCodeId", "reservationId"), keep.keys)
                assertTrue(keep.getValue("finalAmount").jsonPrimitive.isString)
                assertEquals("150.00", keep.getValue("finalAmount").jsonPrimitive.content)
                assertEquals(CODE, keep.getValue("transactionCodeId").jsonPrimitive.content)
                assertEquals(RESERVATION, keep.getValue("reservationId").jsonPrimitive.content, "o vínculo atual")
                val unlink = bodyOf(requests[1])
                assertTrue("reservationId" in unlink.keys, "retirar manda o campo")
                assertEquals(JsonNull, unlink.getValue("reservationId"), "nulo explícito ao retirar")
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                listOf(
                    DamageReview(Money(BigDecimal("0")), CODE, RESERVATION),
                    DamageReview(Money(BigDecimal("0.00")), CODE, RESERVATION),
                    DamageReview(Money(BigDecimal("100000.00")), CODE, RESERVATION),
                    DamageReview(Money(BigDecimal("1.234")), CODE, RESERVATION),
                    DamageReview(Money(BigDecimal("10")), "codigo-SIGILO", RESERVATION),
                    DamageReview(Money(BigDecimal("10")), CODE, "reserva-SIGILO"),
                ).forEach { input ->
                    val error = assertFailsWith<LocalValidationException> { core.damages.review(DAMAGE, 1, input) }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun chargeAndWaiveSendIfMatchAndTheirBody() =
        runTest {
            core { request ->
                val body =
                    if (request.url.encodedPath.endsWith("/charge")) {
                        damage(status = "CHARGED", final = "150.00", code = CODE, folio = FOLIO, posting = POSTING)
                    } else {
                        damage(status = "WAIVED", reason = REASON)
                    }
                json(body, HttpStatusCode.OK, HttpHeaders.ETag to "\"9\"")
            }.use { core ->
                val charged = core.damages.charge(DAMAGE, 5, FOLIO)
                val waived = core.damages.waive(DAMAGE, 6, "  $REASON  ")

                assertEquals("CHARGED", charged.status)
                assertEquals(FOLIO, charged.folioId)
                assertEquals(POSTING, charged.postingId)
                assertEquals("WAIVED", waived.status)
                assertEquals(REASON, waived.waiverReason)
                listOf(charged, waived).forEach { assertEquals(9L, it.version) }
                assertEquals(
                    listOf(
                        HttpMethod.Post to "$PATH/$DAMAGE/charge",
                        HttpMethod.Post to "$PATH/$DAMAGE/waive",
                    ),
                    requests.map { it.method to it.url.encodedPath },
                )
                assertEquals(listOf("\"5\"", "\"6\""), requests.map { it.headers[HttpHeaders.IfMatch] })
                requests.forEach { assertNull(it.headers["Idempotency-Key"]) }
                assertEquals(mapOf("folioId" to FOLIO), bodyOf(requests[0]).texts())
                assertEquals(mapOf("reason" to REASON), bodyOf(requests[1]).texts(), "aparado")
            }
            requests.clear()
            core { error("não deveria chamar o servidor") }.use { core ->
                val refusals =
                    listOf<suspend () -> Unit>(
                        { core.damages.charge(DAMAGE, 1, "conta-SIGILO") },
                        { core.damages.waive(DAMAGE, 1, "  ") },
                        { core.damages.waive(DAMAGE, 1, "SIGILO" + "x".repeat(495)) },
                    )
                refusals.forEach { call ->
                    val error = assertFailsWith<LocalValidationException> { call() }
                    assertFalse("SIGILO" in error.message.orEmpty(), error.message)
                }
                assertFailsWith<ApiError.IncompatibleResponse> { core.damages.waive("dano-1", 1, REASON) }
            }
            assertTrue(requests.isEmpty())
            core { json(damage(status = "WAIVED"), HttpStatusCode.OK, HttpHeaders.ETag to "\"2\"") }.use { core ->
                core.damages.waive(DAMAGE, 1, " " + "x".repeat(500) + " ")
            }
            assertEquals(1, requests.size, "500 caracteres depois de aparar cabem")
        }

    @Test
    fun refusalsAreTyped() =
        runTest {
            core { problem(HttpStatusCode.PreconditionFailed, "PRECONDITION_FAILED") }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.damages.charge(DAMAGE, 1, FOLIO) }
            }
            val refusals =
                mapOf(
                    "PRECONDITION_REQUIRED" to (428 to "Recarregue o registro antes de alterá-lo."),
                    "HOUSEKEEPING_DAMAGE_NOT_REVIEWED" to (409 to "O dano precisa ser revisado antes desta ação."),
                    "HOUSEKEEPING_DAMAGE_NO_RESERVATION" to
                        (409 to "Sem reserva vinculada, o dano só pode ser dispensado."),
                    "HOUSEKEEPING_DAMAGE_UNKNOWN_FOLIO" to (400 to "A conta informada para o dano não existe."),
                    "HOUSEKEEPING_DAMAGE_FOLIO_INVALID" to
                        (409 to "A conta escolhida está encerrada ou é de outra reserva."),
                    "HOUSEKEEPING_DAMAGE_TRANSITION_NOT_ALLOWED" to
                        (409 to "Esta ação não é permitida para a situação atual do dano."),
                    "HOUSEKEEPING_DAMAGE_UNKNOWN_TRANSACTION_CODE" to
                        (400 to "O código de lançamento informado não existe."),
                    "HOUSEKEEPING_DAMAGE_TRANSACTION_CODE_INVALID" to
                        (409 to "O código de lançamento escolhido não serve para cobrar."),
                    "HOUSEKEEPING_DAMAGE_UNKNOWN_RESERVATION" to
                        (400 to "A reserva informada para o dano não existe."),
                    "HOUSEKEEPING_DAMAGE_RESERVATION_INVALID" to
                        (409 to "A reserva escolhida para o dano não está hospedada."),
                    "TRANSACTION_CODE_INACTIVE" to (422 to "O código de transação está inativo."),
                    "ROUTING_TARGET_CLOSED" to (409 to "A conta de destino do roteamento está fechada."),
                    "FOLIO_CLOSED" to (409 to "A conta já está fechada."),
                    "HOUSEKEEPING_OCCURRENCE_UNKNOWN_LOCATION" to
                        (400 to "O local informado para a ocorrência não existe."),
                )
            refusals.forEach { (code, expected) ->
                val (status, message) = expected
                core { problem(HttpStatusCode.fromValue(status), code) }.use { core ->
                    val calls =
                        listOf<suspend () -> Unit>(
                            { core.damages.charge(DAMAGE, 1, FOLIO) },
                            { core.damages.review(DAMAGE, 1, DamageReview(Money(BigDecimal("1")), CODE, null)) },
                            { core.damages.waive(DAMAGE, 1, REASON) },
                            { core.damages.register(DamageRequest(ROOM, null, DESCRIPTION, null)) },
                        )
                    calls.forEach { call ->
                        val error = assertFailsWith<ApiError.Problem> { call() }
                        assertEquals(status, error.status)
                        assertEquals(code, error.code)
                        assertEquals(message, error.userMessage)
                    }
                }
            }
        }

    @Test
    fun toStringHidesTheTexts() {
        val damage =
            DamageReport(
                id = DAMAGE,
                roomId = ROOM,
                areaId = null,
                description = DESCRIPTION,
                estimatedCost = null,
                finalAmount = Money(BigDecimal("150.00")),
                transactionCodeId = CODE,
                reservationId = RESERVATION,
                folioId = FOLIO,
                postingId = POSTING,
                status = "WAIVED",
                source = "MANUAL",
                waiverReason = REASON,
                occurredAt = Instant.parse("2026-11-20T13:00:00Z"),
                version = 2,
            )
        val input = DamageRequest(ROOM, null, DESCRIPTION, null)

        assertFalse("SIGILO" in damage.toString(), damage.toString())
        assertTrue(DAMAGE in damage.toString())
        assertFalse("SIGILO" in input.toString(), input.toString())
        assertTrue(ROOM in input.toString())
    }

    private fun JsonObject.texts(): Map<String, String> = mapValues { it.value.jsonPrimitive.content }
}
