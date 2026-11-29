package com.zeny.desktop.app.reception

import com.zeny.desktop.app.reservations.ArrivalTimeText
import com.zeny.desktop.app.rooms.roomType
import com.zeny.desktop.app.rooms.typeId
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.model.CancellationTermsResponse
import com.zeny.desktop.sdk.model.GuaranteeTermsResponse
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import com.zeny.desktop.sdk.model.ReservationHistoryResponse
import com.zeny.desktop.sdk.model.ReservationResponse
import com.zeny.desktop.sdk.model.ReservationStateResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.uuid.Uuid

private val atReservation = Uuid.parse("20000000-0000-0000-0000-0000000000c1")
private val atHolder = Uuid.parse("30000000-0000-0000-0000-0000000000c1")
private val atPlan = Uuid.parse("40000000-0000-0000-0000-0000000000c1")

private fun atDetail(time: Option<String?>) =
    ReservationDetailResponse(
        bookingCode = "B-1",
        holderGuestId = atHolder,
        reservation =
            ReservationResponse(
                additionalPackagesTotal = "0.00",
                adults = 2,
                arrival = "2026-11-13",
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
                code = "R-1",
                createdAt = "2026-11-10T12:00:00Z",
                dayUse = false,
                departure = "2026-11-15",
                expectedArrivalTime = time,
                folioId = Uuid.random(),
                guaranteeTerms =
                    GuaranteeTermsResponse(name = "Sem garantia", policyId = Uuid.random(), type = "NONE", version = 1),
                guests = emptyList(),
                id = atReservation,
                nightlyRates = emptyList(),
                penaltiesCharged = "0.00",
                ratePlanCategory = ReservationResponse.RatePlanCategory.COURTESY,
                ratePlanId = atPlan,
                roomTotal = "500.00",
                roomTypeId = Uuid.parse(typeId(1)),
                segment = "LEISURE",
                status = "CONFIRMED",
                total = "500.00",
                version = 1,
            ),
        restrictionAlerts = emptyList(),
    )

private fun atState(time: Option<String?>) =
    ReservationStateResponse(
        additionalPackagesTotal = "0.00",
        adults = 2,
        arrival = "2026-11-13",
        cancellationPolicyId = Uuid.random(),
        cancellationPolicyVersion = 1,
        childAges = emptyList(),
        departure = "2026-11-15",
        expectedArrivalTime = time,
        guaranteePolicyId = Uuid.random(),
        guaranteePolicyVersion = 1,
        hasSpecialRequests = false,
        nights = emptyList(),
        ratePlanId = atPlan,
        roomTotal = "500.00",
        roomTypeId = Uuid.parse(typeId(1)),
        segment = "LEISURE",
        status = "CONFIRMED",
        stayGuests = emptyList(),
        total = "500.00",
    )

private fun atEntry(
    before: Option<String?>,
    after: Option<String?>,
    fields: List<String> = listOf("expectedArrivalTime"),
) = ReservationHistoryResponse(
    actorId = Option.Some(Uuid.random()),
    after = atState(after),
    approvalId = Option.Undefined,
    before = atState(before),
    businessDate = "2026-11-13",
    changedFields = fields,
    id = Uuid.random(),
    kind = "CHANGE",
    occurredAt = "2026-11-12T18:00:00Z",
    version = 2,
)

/** A hora prevista de chegada no detalhe e no histórico da reserva (M6 E14). */
@OptIn(ExperimentalCoroutinesApi::class)
class ReservationDetailArrivalTimeTest {
    private val id = atReservation.toString()

    private fun source(
        time: Option<String?> = Option.Undefined,
        vararg history: ReservationHistoryResponse,
    ) = FakeReceptionSource().apply {
        businessDay = BusinessDay(BusinessDate.parse("2026-11-13"), ZoneId.of("America/Sao_Paulo"))
        types += roomType(typeId(1), "Standard")
        reservations[id] = atDetail(time)
        holders[atHolder.toString()] = HolderSummary("Maria Souza", "CPF ***.***.***-34")
        ratePlans[atPlan.toString()] = "Tarifa Balcão"
        histories[id] = history.toList()
    }

    private fun TestScope.opened(source: FakeReceptionSource) =
        ReservationDetailState(source, backgroundScope).also {
            it.open(id)
            runCurrent()
        }

    private fun TestScope.lastDetail(source: FakeReceptionSource) =
        assertNotNull(opened(source).view).history.last().detail

    @Test
    fun viewShowsTheTimeAsHhmm() =
        runTest {
            assertEquals("14:30", assertNotNull(opened(source(Option.Some("14:30:00"))).view).arrivalTime)
        }

    @Test
    fun viewWithoutTimeIsNotInformed() =
        runTest {
            listOf<Option<String?>>(Option.Undefined, Option.Some(null)).forEach {
                assertEquals(ArrivalTimeText.NOT_INFORMED, assertNotNull(opened(source(it)).view).arrivalTime)
            }
        }

    @Test
    fun historyShowsTheTimeChangeWithLabelAndHhmm() =
        runTest {
            val change = atEntry(Option.Some("14:30:00"), Option.Some("16:00:00"))
            val detail = lastDetail(source(history = arrayOf(change)))

            assertEquals("Alterou: hora prevista de chegada · Hora prevista de chegada: 14:30 → 16:00", detail)
            assertFalse(detail.contains("expectedArrivalTime"))
        }

    @Test
    fun historyShowsADashForNoTime() =
        runTest {
            val added = lastDetail(source(history = arrayOf(atEntry(Option.Some(null), Option.Some("14:30:00")))))
            val removed = lastDetail(source(history = arrayOf(atEntry(Option.Some("14:30:00"), Option.Undefined))))

            assertEquals("Alterou: hora prevista de chegada · Hora prevista de chegada: — → 14:30", added)
            assertEquals("Alterou: hora prevista de chegada · Hora prevista de chegada: 14:30 → —", removed)
        }

    @Test
    fun otherFieldChangesDoNotMentionTheTime() =
        runTest {
            val entry = atEntry(Option.Some("14:30:00"), Option.Some("14:30:00"), fields = listOf("adults"))

            assertEquals("Alterou: adultos", lastDetail(source(history = arrayOf(entry))))
        }
}
