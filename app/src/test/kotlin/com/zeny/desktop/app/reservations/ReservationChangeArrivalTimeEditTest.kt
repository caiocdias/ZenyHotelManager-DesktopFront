package com.zeny.desktop.app.reservations

import com.zeny.desktop.app.reception.ArrivalTimeText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private val etRes = Uuid.parse("20000000-0000-0000-0000-0000000000e5")
private const val ET_ETAG = "\"e1\""
private const val ET_NEW_ETAG = "\"e2\""

private fun etVersion(
    expectedArrivalTime: Option<String?>,
    status: String = "CONFIRMED",
    etag: String = ET_ETAG,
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
                id = etRes,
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

/** A hora prevista de chegada na alteração: lida em `HH:mm`, editável e retirável (M6 E14). */
@OptIn(ExperimentalCoroutinesApi::class)
class ReservationChangeArrivalTimeEditTest {
    private val id = etRes.toString()

    private suspend fun approve(
        action: ApprovableAction<ReservationDetailResponse>,
    ): ApiResponse<ReservationDetailResponse> = action.run(null)

    private fun source(read: ReservationVersion = etVersion(Option.Some("14:30:00"))) =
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

    private fun sent(source: FakeReservationChangeSource) = source.changeCalls.map { it.input.expectedArrivalTime }

    @Test
    fun loadShowsTheReadTimeAsHhmm() =
        runTest {
            assertEquals("14:30", started(source()).arrivalTime)
            assertEquals("", started(source(etVersion(Option.Some(null)))).arrivalTime)
            assertEquals("", started(source(etVersion(Option.Undefined))).arrivalTime)
        }

    @Test
    fun untouchedTimeSendsTheReadTextVerbatim() =
        runTest {
            val source = source()
            val state = started(source)
            state.departureText = "24/11/2026"
            confirmNow(state)

            assertEquals(listOf<String?>("14:30:00"), sent(source))
        }

    @Test
    fun typingTheSameTimeAgainIsNothingChanged() =
        runTest {
            val source = source()
            val state = started(source)
            state.arrivalTime = "14:30"
            confirmNow(state)

            assertEquals("Nada mudou.", state.validation)
            assertTrue(source.changeCalls.isEmpty())
        }

    @Test
    fun newTimeIsSentAsHhmm() =
        runTest {
            val source = source()
            val state = started(source)
            state.arrivalTime = "16:00"
            confirmNow(state)

            assertEquals(listOf<String?>("16:00"), sent(source))
            assertNotNull(state.done)
        }

    @Test
    fun retireAndBlankFieldSendNull() =
        runTest {
            val source = source()
            val state = started(source)
            state.retireArrivalTime()
            assertEquals("", state.arrivalTime)
            confirmNow(state)
            assertEquals(listOf<String?>(null), sent(source))

            val other = source()
            val blank = started(other)
            blank.arrivalTime = "  "
            confirmNow(blank)
            assertEquals(listOf<String?>(null), sent(other))
        }

    @Test
    fun addingATimeToAReservationWithoutOneSendsIt() =
        runTest {
            val source = source(etVersion(Option.Some(null)))
            val state = started(source)
            state.arrivalTime = "9:05"
            confirmNow(state)

            assertEquals(listOf<String?>("09:05"), sent(source))
        }

    @Test
    fun invalidTimeStaysLocalWithTheCatalogMessage() =
        runTest {
            val source = source()
            val state = started(source)
            state.arrivalTime = "25:00"
            confirmNow(state)

            assertEquals(ArrivalTimeText.INVALID, state.arrivalTimeError)
            assertTrue(source.changeCalls.isEmpty())
            state.arrivalTime = "10:00"
            assertNull(state.arrivalTimeError)
        }

    @Test
    fun serverFieldErrorOnTheTimeLandsInArrivalTimeError() =
        runTest {
            val source =
                source().apply {
                    changeOutcomes +=
                        ApiError.Problem(400, "X", "d", listOf(FieldError("expectedArrivalTime", "X", "Hora recusada")))
                }
            val state = started(source)
            state.arrivalTime = "16:00"
            confirmNow(state)

            assertEquals("Hora recusada", state.arrivalTimeError)
            assertFalse(state.fieldErrors.containsKey("expectedArrivalTime"))
        }

    @Test
    fun untouchedReadTimeOutsideHhmmIsStillSentAsRead() =
        runTest {
            val source = source(etVersion(Option.Some("14h30")))
            val state = started(source)
            assertEquals("14h30", state.arrivalTime)
            state.departureText = "24/11/2026"
            confirmNow(state)

            assertNull(state.arrivalTimeError)
            assertEquals(listOf<String?>("14h30"), sent(source))
        }

    @Test
    fun staleReloadResetsTheTypedTimeToTheNewRead() =
        runTest {
            val source = source().apply { changeOutcomes += ApiError.PreconditionFailed(null) }
            val state = started(source)
            state.arrivalTime = "16:00"
            source.versions[id] = etVersion(Option.Some("18:00:00"), etag = ET_NEW_ETAG)
            confirmNow(state)

            assertEquals("18:00", state.arrivalTime)
        }
}
