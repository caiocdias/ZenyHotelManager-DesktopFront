package com.zeny.desktop.app.reservations

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.ReservationVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.CancellationTermsResponse
import com.zeny.desktop.sdk.model.GuaranteeTermsResponse
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import com.zeny.desktop.sdk.model.ReservationResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val atRes = Uuid.parse("20000000-0000-0000-0000-0000000000e5")
private const val AT_ETAG = "\"e1\""
private const val AT_NEW_ETAG = "\"e2\""

private fun atVersion(
    expectedArrivalTime: Option<String?>,
    status: String = "CONFIRMED",
    etag: String = AT_ETAG,
) = ReservationVersion(
    ReservationDetailResponse(
        bookingCode = "B-E05",
        holderGuestId = Uuid.random(),
        reservation =
            ReservationResponse(
                additionalPackagesTotal = "0.00",
                adults = 2,
                arrival = if (status == "IN_HOUSE") "2026-11-12" else "2026-11-20",
                bookingId = Uuid.random(),
                cancellationTerms =
                    CancellationTermsResponse(
                        24,
                        "Flexível",
                        penaltyType = CancellationTermsResponse.PenaltyType.NIGHTS,
                        policyId = Uuid.random(),
                        version = 1,
                    ),
                childAges = emptyList(),
                code = "R-E05",
                createdAt = "2026-11-10T12:00:00Z",
                dayUse = false,
                departure = if (status == "IN_HOUSE") "2026-11-15" else "2026-11-23",
                expectedArrivalTime = expectedArrivalTime,
                folioId = Uuid.random(),
                guaranteeTerms =
                    GuaranteeTermsResponse(name = "Sem garantia", policyId = Uuid.random(), type = "NONE", version = 1),
                guests = emptyList(),
                id = atRes,
                nightlyRates = emptyList(),
                penaltiesCharged = "0.00",
                ratePlanCategory = ReservationResponse.RatePlanCategory.COURTESY,
                ratePlanId = Uuid.random(),
                roomTotal = "300.00",
                roomTypeId = Uuid.random(),
                segment = "LEISURE",
                specialRequests = Option.Some("Andar alto"),
                status = status,
                total = "300.00",
                version = 3,
            ),
        restrictionAlerts = emptyList(),
    ),
    etag,
)

/**
 * Ataque da etapa M0 E05 à hora prevista no `ReservationChangeState` (ADR 0016), nos caminhos que os testes da
 * Task 2 não percorrem: a hospedada (pedido com os valores travados), a releitura do `412` que **perde** a hora (a
 * nova leitura manda, mesmo nula) e o "Nada mudou." que a hora lida não pode transformar em envio.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ReservationChangeArrivalTimeEtapaAtaqueTest {
    private val id = atRes.toString()

    private suspend fun approve(
        action: ApprovableAction<ReservationDetailResponse>,
    ): ApiResponse<ReservationDetailResponse> = action.run(null)

    private fun source(read: ReservationVersion) =
        FakeReservationChangeSource().apply {
            versions[id] = read
            changeResponse = read.reservation
        }

    private fun TestScope.started(source: FakeReservationChangeSource): ReservationChangeState =
        ReservationChangeState(source, backgroundScope, id, true, ::approve) {}.also {
            it.start()
            runCurrent()
        }

    private fun TestScope.confirmNow(state: ReservationChangeState) {
        state.confirm()
        runCurrent()
    }

    @Test
    fun inHouseDepartureChangeResendsTheReadArrivalTime() =
        runTest {
            listOf("09:15:00", null).forEach { read ->
                val source = source(atVersion(Option.Some(read), status = "IN_HOUSE"))
                val state = started(source)
                state.departureText = "16/11/2026"
                confirmNow(state)

                assertTrue(state.inHouse)
                assertEquals(listOf(read), source.changeCalls.map { it.input.expectedArrivalTime }, "leitura $read")
            }
        }

    @Test
    fun staleReloadThatLostTheArrivalTimeResendsNullNotTheOldTime() =
        runTest {
            val source =
                source(atVersion(Option.Some("14:30:00"))).apply {
                    changeOutcomes += ApiError.PreconditionFailed(null)
                }
            val state = started(source)
            state.departureText = "24/11/2026"
            source.versions[id] = atVersion(Option.Some(null), etag = AT_NEW_ETAG)
            confirmNow(state)
            state.departureText = "24/11/2026"
            confirmNow(state)

            assertEquals(
                listOf("14:30:00" to AT_ETAG, null to AT_NEW_ETAG),
                source.changeCalls.map { it.input.expectedArrivalTime to it.etag },
            )
            assertNotNull(state.done)
        }

    @Test
    fun readArrivalTimeAloneDoesNotTurnNothingChangedIntoARequest() =
        runTest {
            val source = source(atVersion(Option.Some("14:30:00")))
            val state = started(source)
            confirmNow(state)

            assertEquals("Nada mudou.", state.validation)
            assertTrue(source.changeCalls.isEmpty())
        }
}
