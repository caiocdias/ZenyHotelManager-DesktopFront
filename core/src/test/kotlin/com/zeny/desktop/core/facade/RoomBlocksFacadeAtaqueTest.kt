package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val BLOCK = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val TYPE_A = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02"
private const val PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c03"
private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c04"
private const val BOOKING = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c07"
private const val STAMP = "2026-11-12T10:00:00Z"

/** Ataques à fachada dos bloqueios: concorrência (If-Match, Idempotency-Key) e entradas recusadas antes da rede. */
class RoomBlocksFacadeAtaqueTest {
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

    private val booking =
        """{"channel":"DIRECT","code":"B-77","createdAt":"$STAMP","holderGuestId":"$GUEST","id":"$BOOKING",
        "origin":"PHONE","reservations":[],"restrictionAlerts":[],"version":1}"""

    private val from = LocalDate.of(2026, 12, 10)
    private val to = LocalDate.of(2026, 12, 12)
    private val stay = BlockReservationInput(TYPE_A, from, to, 2, emptyList(), null, null)
    private val allocation = BlockAllocationInput(TYPE_A, from, to, 5, BigDecimal("250.00"))
    private val change = RoomBlockChangeInput("X", LocalDate.of(2026, 12, 6), listOf(allocation))

    @Test
    fun staleIfMatchBecomesPreconditionFailed() =
        runTest {
            val stale = """{"code":"PRECONDITION_FAILED","detail":"x"}"""
            core { json(stale, HttpStatusCode.PreconditionFailed) }.use { core ->
                assertFailsWith<ApiError.PreconditionFailed> { core.roomBlocks.change(BLOCK, change, "\"1\"") }
            }
            assertEquals("\"1\"", requests.single().headers["If-Match"])
        }

    @Test
    fun anotherIntentSendsAnotherKeyForEachWrite() =
        runTest {
            core { json(booking, HttpStatusCode.Created) }.use { core ->
                val pick = BlockPickUpInput(null, "PHONE", stay)
                core.roomBlocks.pickUp(BLOCK, pick, Intent())
                core.roomBlocks.pickUp(BLOCK, pick, Intent())
                val list = RoomingListInput(null, "PHONE", listOf(stay))
                val kept = Intent()
                core.roomBlocks.roomingList(BLOCK, list, kept)
                core.roomBlocks.roomingList(BLOCK, list, kept)
            }
            val keys = requests.map { it.headers["Idempotency-Key"] }
            assertNotEquals(keys[0], keys[1])
            assertEquals(keys[2], keys[3])
            assertNotEquals(keys[1], keys[2])
        }

    @Test
    fun idempotentReplayedResponseIsSuccess() =
        runTest {
            core { json(booking, HttpStatusCode.Created, "Idempotent-Replayed" to "true") }.use { core ->
                val pick = core.roomBlocks.pickUp(BLOCK, BlockPickUpInput(null, "PHONE", stay), Intent())
                val list = core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "PHONE", listOf(stay)), Intent())
                assertEquals("B-77", pick.code)
                assertEquals("B-77", list.code)
            }
        }

    @Test
    fun roomingListOutsideOneToThirtyIsRefusedBeforeTheNetwork() =
        runTest {
            core { json(booking, HttpStatusCode.Created) }.use { core ->
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "PHONE", emptyList()), Intent())
                }
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "PHONE", List(31) { stay }), Intent())
                }
                core.roomBlocks.roomingList(BLOCK, RoomingListInput(null, "PHONE", List(30) { stay }), Intent())
            }
            assertEquals(1, requests.size)
        }

    @Test
    fun invalidIdOrOriginNeverReachesTheNetwork() =
        runTest {
            core { json(booking, HttpStatusCode.Created) }.use { core ->
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.pickUp("nao-uuid", BlockPickUpInput(null, "PHONE", stay), Intent())
                }
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.pickUp(BLOCK, BlockPickUpInput(null, "TELEPATIA", stay), Intent())
                }
                assertFailsWith<IllegalArgumentException> {
                    core.roomBlocks.roomingList(BLOCK, RoomingListInput("nao-uuid", "PHONE", listOf(stay)), Intent())
                }
                assertFailsWith<IllegalArgumentException> { core.roomBlocks.change("nao-uuid", change, "\"1\"") }
            }
            assertTrue(requests.isEmpty())
        }
}
