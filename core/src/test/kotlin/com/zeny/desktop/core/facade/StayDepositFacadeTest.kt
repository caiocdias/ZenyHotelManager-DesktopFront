package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.problem
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val RES = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val ROOM = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9a01"
private const val PLAN = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9d01"
private const val TERMINAL = "POS-1"
private const val AMOUNT = "150.00"

/** A caução integrada (`deposit`) no check-in e no walk-in: o corpo enviado, as regras e o `toString`. */
class StayDepositFacadeTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private suspend fun sentBody(call: suspend (ZenyCore) -> Unit): JsonObject {
        requests.clear()
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                problem(HttpStatusCode.UnprocessableEntity, "VALIDATION_FAILED")
            },
        ).use { core ->
            try {
                call(core)
            } catch (_: ApiError.Problem) {
                // a recusa é o esperado: o teste olha só o corpo enviado
            }
        }
        val bytes = requests.single().body.toByteArray()
        val text = bytes.decodeToString()
        return Json.parseToJsonElement(text).jsonObject
    }

    private fun smartPos() = StayDepositInput(Money.parse(AMOUNT), StayDepositMode.SMART_POS, TERMINAL)

    private fun tef() = StayDepositInput(Money.parse(AMOUNT), StayDepositMode.TEF, null)

    private fun checkIn(deposit: StayDepositInput?) =
        CheckInInput(listOf(CheckInGuest(GUEST, true)), null, null, null, deposit)

    private fun walkIn(deposit: StayDepositInput?) =
        WalkInInput(
            departure = BusinessDate.parse("2026-11-15"),
            adults = 2,
            childAges = emptyList(),
            ratePlanId = PLAN,
            roomTypeId = null,
            roomId = ROOM,
            segment = "LEISURE",
            guests = listOf(CheckInGuest(GUEST, true)),
            guestCount = null,
            deposit = deposit,
        )

    private suspend fun checkInBody(deposit: StayDepositInput?) =
        sentBody { it.reservations.checkIn(RES, checkIn(deposit), Intent()).run(null) }

    private suspend fun walkInBody(deposit: StayDepositInput?) =
        sentBody { it.reservations.walkIn(walkIn(deposit), Intent()).run(null) }

    private fun expected(card: String) = """{"amount":"150.00","method":"CARD","card":$card}"""

    private fun JsonObject.depositJson() = getValue("deposit")

    @Test
    fun withoutDepositTheBodyHasNoDepositKey() =
        runTest {
            assertFalse("deposit" in checkInBody(null))
            assertFalse("deposit" in walkInBody(null))
        }

    @Test
    fun smartPosDepositSendsAmountMethodModeAndTerminal() =
        runTest {
            val json = Json.parseToJsonElement(expected("""{"mode":"SMART_POS","terminal":"POS-1"}"""))
            assertEquals(json, checkInBody(smartPos()).depositJson())
            assertEquals(json, walkInBody(smartPos()).depositJson())
        }

    @Test
    fun tefDepositSendsModeWithoutTerminal() =
        runTest {
            val json = Json.parseToJsonElement(expected("""{"mode":"TEF"}"""))
            assertEquals(json, checkInBody(tef()).depositJson())
            assertEquals(json, walkInBody(tef()).depositJson())
        }

    @Test
    fun depositNeverSendsPreAuthorizationNorExpiry() =
        runTest {
            val deposit = checkInBody(smartPos()).depositJson().jsonObject
            assertNull(deposit["preAuthorization"])
            assertNull(deposit["expiresInMinutes"])
        }

    @Test
    fun tefWithTerminalFailsBeforeTheNetwork() =
        runTest {
            val bad = StayDepositInput(Money.parse(AMOUNT), StayDepositMode.TEF, TERMINAL)
            ZenyCore(
                checkNotNull(ServerUrl.parse("http://servidor.teste")),
                MemorySettings(),
                MockEngine { error("não devia ir à rede") },
            ).use { core ->
                assertFailsWith<IllegalArgumentException> { core.reservations.checkIn(RES, checkIn(bad), Intent()) }
                assertFailsWith<IllegalArgumentException> { core.reservations.walkIn(walkIn(bad), Intent()) }
            }
        }

    @Test
    fun smartPosWithoutTerminalFailsBeforeTheNetwork() =
        runTest {
            val bad = StayDepositInput(Money.parse(AMOUNT), StayDepositMode.SMART_POS, null)
            ZenyCore(
                checkNotNull(ServerUrl.parse("http://servidor.teste")),
                MemorySettings(),
                MockEngine { error("não devia ir à rede") },
            ).use { core ->
                assertFailsWith<IllegalArgumentException> { core.reservations.checkIn(RES, checkIn(bad), Intent()) }
                assertFailsWith<IllegalArgumentException> { core.reservations.walkIn(walkIn(bad), Intent()) }
            }
        }

    @Test
    fun toStringHidesTerminalAndAmount() {
        for (text in listOf(smartPos().toString(), checkIn(smartPos()).toString(), walkIn(smartPos()).toString())) {
            assertFalse(TERMINAL in text, text)
            assertFalse("150" in text, text)
        }
        assertTrue(smartPos().toString().startsWith("StayDepositInput("))
    }
}
