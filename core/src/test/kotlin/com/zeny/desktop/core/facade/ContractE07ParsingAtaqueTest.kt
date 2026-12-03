package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.BusinessDate
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val ID = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val GUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
private const val SEGREDO = "valor-do-servidor-que-nao-pode-vazar-77"

/** Ataque da M0 E07 (parsing de entrada externa não confiável): respostas do contrato novo com valores hostis. */
class ContractE07ParsingAtaqueTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), MemorySettings(), MockEngine { handler(it) })

    private fun room(prefix: String) =
        """"reservation":{"adults":2,"arrival":"2026-11-14","bookingId":"$ID","children":0,"code":"R-1",
        "dayUse":false,"departure":"2026-11-15","folioId":"$ID","guests":[{"guestId":"$GUEST","primary":true}],
        "id":"$ID","roomId":"$ID","roomTypeId":"$ID","status":"CHECKED_IN","version":3},
        "room":{"housekeepingStatus":"INSPECTED","inspectionPending":false,"number":"101","occupancy":"OCCUPIED",
        "roomId":"$ID","version":4}$prefix"""

    private fun checkedIn(deposit: String?) =
        "{" + deposit?.let { "\"deposit\":$it," }.orEmpty() + "\"restrictionAlerts\":[]," + room("") + "}"

    private fun walkedIn(deposit: String?) =
        "{" + deposit?.let { "\"deposit\":$it," }.orEmpty() +
            """"bookingCode":"B-1","bookingId":"$ID","holderGuestId":"$GUEST","restrictionAlerts":[],""" +
            room(",\"total\":\"300.00\"") + "}"

    private fun checkInInput() = CheckInInput(listOf(CheckInGuest(GUEST, true)), 1, ID, null)

    private fun walkInInput() =
        WalkInInput(
            departure = BusinessDate.parse("2026-11-15"),
            adults = 2,
            childAges = emptyList(),
            ratePlanId = ID,
            roomTypeId = ID,
            roomId = ID,
            segment = "LEISURE",
            guests = listOf(CheckInGuest(GUEST, true)),
            guestCount = 1,
        )

    /** Sucesso ou [ApiError]: qualquer outra exceção é falha solta. */
    private suspend fun outcome(block: suspend () -> Unit): ApiError? =
        try {
            block()
            null
        } catch (e: ApiError) {
            e
        }

    private suspend fun checkIn(deposit: String?) =
        core { json(checkedIn(deposit)) }.use { it.reservations.checkIn(ID, checkInInput(), Intent()).run(null) }

    private suspend fun walkIn(deposit: String?) =
        core { json(walkedIn(deposit), HttpStatusCode.Created) }
            .use { it.reservations.walkIn(walkInInput(), Intent()).run(null) }

    private val hostileDeposits =
        listOf("\"texto\"", "42", "[]", "{\"folioId\":7}", "{\"folioId\":\"$ID\",\"method\":{\"x\":1}}", "true")

    @Test
    fun checkInWithNullDepositIsRead() =
        runTest { assertEquals("CHECKED_IN", checkIn("null").value.reservation.status) }

    @Test
    fun walkInWithNullDepositIsRead() = runTest { assertEquals("B-1", walkIn("null").value.bookingCode) }

    @Test
    fun checkInWithHostileDepositEndsInApiErrorOrSuccessNeverARawException() =
        runTest {
            for (deposit in hostileDeposits) {
                val error = outcome { checkIn(deposit) }
                if (error != null) assertFailsWith<ApiError.IncompatibleResponse>("deposit=$deposit") { throw error }
            }
        }

    @Test
    fun walkInWithHostileDepositEndsInApiErrorOrSuccessNeverARawException() =
        runTest {
            for (deposit in hostileDeposits) {
                val error = outcome { walkIn(deposit) }
                if (error != null) assertFailsWith<ApiError.IncompatibleResponse>("deposit=$deposit") { throw error }
            }
        }

    @Test
    fun incompatibleDepositDoesNotEchoTheServerValueInTheMessage() =
        runTest {
            val error = outcome { checkIn("{\"folioId\":\"$SEGREDO\",\"method\":{\"x\":1}}") }
            if (error != null) assertEquals(false, error.message.orEmpty().contains(SEGREDO), error.message)
        }

    private fun refundPage(provider: String) =
        """{"items":[{"amount":"50.00","approvalId":null,"approvedBy":null,"deposit":false,"failureCode":null,
        "folioId":"$ID","id":"$ID","method":"PIX","paymentId":"$ID","provider":$provider,"refundPaymentId":null,
        "requestedAt":"2026-11-30T15:00:00Z","requestedBy":"$ID","settledAt":null,"status":"AWAITING_REFUND"}],
        "nextCursor":null}"""

    private suspend fun refundOutcome(provider: String): Pair<ApiError?, RefundRequestProvider?> {
        var read: RefundRequestProvider? = null
        val error =
            outcome {
                core { json(refundPage(provider)) }.use {
                    read =
                        it.refundRequests
                            .list(ID)
                            .single()
                            .provider
                }
            }
        return error to read
    }

    @Test
    fun refundProviderWithExpiresAtNullOrAbsentIsRead() =
        runTest {
            for (p in listOf(
                """{"refundStatus":"REQUESTED","sending":"CLIENT_REPORT","expiresAt":null}""",
                """{"refundStatus":"REQUESTED","sending":"CLIENT_REPORT"}""",
            )) {
                val (error, read) = refundOutcome(p)
                assertNull(error, p)
                assertEquals(RefundRequestProvider("REQUESTED", "CLIENT_REPORT"), read, p)
            }
        }

    @Test
    fun refundProviderWithInvalidExpiresAtEndsInApiErrorOrSuccess() =
        runTest {
            for (v in listOf("\"ontem\"", "123", "\"2026-13-45T99:00:00Z\"", "{}", "\"\"")) {
                val provider = """{"refundStatus":"REQUESTED","sending":"CLIENT_REPORT","expiresAt":$v}"""
                val (error, read) = refundOutcome(provider)
                if (error != null) {
                    assertFailsWith<ApiError.IncompatibleResponse>(v) { throw error }
                } else {
                    assertNotNull(read)
                }
            }
        }

    @Test
    fun refundProviderWithUnknownOrOddSendingIsDomainOrApiError() =
        runTest {
            for (v in listOf("\"FUTURO\"", "\"\"", "7", "null", "[]")) {
                val (error, _) = refundOutcome("""{"refundStatus":"REQUESTED","sending":$v}""")
                if (error != null) assertFailsWith<ApiError.IncompatibleResponse>(v) { throw error }
            }
        }

    @Test
    fun providerRequestsWithUnknownOperationAreListedAsText() =
        runTest {
            val item =
                """{"attempts":0,"createdAt":"2026-11-10T12:00:00Z","id":"$ID","inFlight":false,"intentId":"$ID",
                "lastFailure":null,"nextAttemptAt":"2026-11-10T12:05:00Z","operation":"OPERACAO_DO_FUTURO","provider":"FAKE_PSP",
                "status":"PENDING","updatedAt":"2026-11-10T12:01:00Z"}"""
            core { json("""{"items":[$item],"nextCursor":null}""") }.use { core ->
                val page = core.paymentProviders.requests(null, null)
                assertEquals("OPERACAO_DO_FUTURO", page.items.single().operation)
            }
        }

    @Test
    fun providerRequestsWithNonTextOperationEndInApiError() =
        runTest {
            val item =
                """{"attempts":0,"createdAt":"2026-11-10T12:00:00Z","id":"$ID","inFlight":false,"intentId":"$ID",
                "lastFailure":null,"nextAttemptAt":"2026-11-10T12:05:00Z","operation":{"x":1},"provider":"FAKE_PSP",
                "status":"PENDING","updatedAt":"2026-11-10T12:01:00Z"}"""
            val page = """{"items":[$item],"nextCursor":null}"""
            val error = outcome { core { json(page) }.use { it.paymentProviders.requests(null, null) } }
            assertNotNull(error)
            assertFailsWith<ApiError.IncompatibleResponse> { throw error }
        }
}
