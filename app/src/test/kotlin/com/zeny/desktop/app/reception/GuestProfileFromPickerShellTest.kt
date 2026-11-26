package com.zeny.desktop.app.reception

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.AppController
import com.zeny.desktop.app.AppRoot
import com.zeny.desktop.app.guests.FakeGuestSource
import com.zeny.desktop.app.guests.GuestSource
import com.zeny.desktop.app.guests.guest
import com.zeny.desktop.app.rooms.RoomsSource
import com.zeny.desktop.app.rooms.roomStatus
import com.zeny.desktop.app.rooms.roomType
import com.zeny.desktop.app.rooms.typeId
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.ProbeResult
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.CancellationTermsResponse
import com.zeny.desktop.sdk.model.CheckInResponse
import com.zeny.desktop.sdk.model.GuaranteeTermsResponse
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import com.zeny.desktop.sdk.model.ReservationListItemResponse
import com.zeny.desktop.sdk.model.ReservationResponse
import com.zeny.desktop.sdk.model.StayReservationResponse
import com.zeny.desktop.sdk.model.StayRoomResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.uuid.Uuid

internal val pfResId = Uuid.parse("20000000-0000-0000-0000-0000000000a1")
private val pfHolderId = Uuid.parse("30000000-0000-0000-0000-0000000000a1")
private val pfRoomA = Uuid.parse("50000000-0000-0000-0000-0000000000d1")
private val pfPlanId = Uuid.parse("40000000-0000-0000-0000-0000000000a1")
internal val pfPerms =
    setOf(
        "reservations.reservations.read",
        "frontdesk.stays.checkin",
        "reservations.assignments.manage",
        "guests.profiles.read",
        "rooms.status.read",
    )

private fun pfItem() =
    ReservationListItemResponse(
        adults = 1,
        arrival = "2026-11-13",
        arrivalOverdue = false,
        bookingCode = "B-A1",
        bookingId = Uuid.random(),
        channel = "DIRECT",
        children = 0,
        code = "R-A1",
        dayUse = false,
        departure = "2026-11-15",
        departureOverdue = false,
        folioId = Uuid.random(),
        holderGuestId = pfHolderId,
        id = pfResId,
        origin = "FRONT_DESK",
        ratePlanCategory = ReservationListItemResponse.RatePlanCategory.NORMAL,
        ratePlanId = pfPlanId,
        roomAssignment = Option.Undefined,
        roomTypeId = Uuid.parse(typeId(1)),
        segment = "LEISURE",
        status = "CONFIRMED",
        total = "500.00",
        version = 1,
    )

private fun pfDetail() =
    ReservationDetailResponse(
        bookingCode = "B-A1",
        holderGuestId = pfHolderId,
        reservation =
            ReservationResponse(
                additionalPackagesTotal = "0.00",
                adults = 1,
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
                code = "R-A1",
                createdAt = "2026-11-10T12:00:00Z",
                dayUse = false,
                departure = "2026-11-15",
                folioId = Uuid.random(),
                guaranteeTerms =
                    GuaranteeTermsResponse(name = "Sem garantia", policyId = Uuid.random(), type = "NONE", version = 1),
                guests = emptyList(),
                id = pfResId,
                nightlyRates = emptyList(),
                penaltiesCharged = "0.00",
                ratePlanCategory = ReservationResponse.RatePlanCategory.NORMAL,
                ratePlanId = pfPlanId,
                roomAssignment =
                    Option.Some(
                        com.zeny.desktop.sdk.model.RoomAssignmentResponse(
                            active = true,
                            assignedAt = "2026-11-13T15:00:00Z",
                            dayUse = false,
                            doNotMove = false,
                            endsOn = "2026-11-15",
                            id = Uuid.random(),
                            reason = "INITIAL",
                            reservationId = pfResId,
                            roomId = pfRoomA,
                            roomNumber = Option.Some("101"),
                            startsOn = "2026-11-13",
                        ),
                    ),
                roomTotal = "500.00",
                roomTypeId = Uuid.parse(typeId(1)),
                segment = "LEISURE",
                status = "CONFIRMED",
                total = "500.00",
                version = 1,
            ),
        restrictionAlerts = emptyList(),
    )

private fun pfResponse() =
    CheckInResponse(
        reservation =
            StayReservationResponse(
                adults = 1,
                arrival = "2026-11-13",
                bookingId = Uuid.random(),
                children = 0,
                code = "R-A1",
                dayUse = false,
                departure = "2026-11-15",
                folioId = Uuid.random(),
                guests = emptyList(),
                id = pfResId,
                roomTypeId = Uuid.random(),
                status = "CHECKED_IN",
                version = 2,
            ),
        restrictionAlerts = emptyList(),
        room =
            StayRoomResponse(
                housekeepingStatus = StayRoomResponse.HousekeepingStatus.INSPECTED,
                inspectionPending = false,
                number = "101",
                occupancy = StayRoomResponse.Occupancy.OCCUPIED,
                roomId = pfRoomA,
                version = 3,
            ),
    )

private fun pfSource() =
    FakeReceptionSource().apply {
        permissions = pfPerms
        businessDay = BusinessDay(BusinessDate.parse("2026-11-13"), ZoneId.of("America/Sao_Paulo"))
        types += roomType(typeId(1), "Standard")
        pages[DayList.ARRIVALS to null] = Page(listOf(pfItem()), null)
        reservations[pfResId.toString()] = pfDetail()
        ratePlans[pfPlanId.toString()] = "Tarifa Balcão"
        holders[pfHolderId.toString()] = HolderSummary("Ana Titular", "CPF ***.111.222-**")
        checkInResponse = pfResponse()
        roomStatusList += roomStatus(pfRoomA.toString(), "101").copy(readyForCheckIn = true)
    }

internal class PfSettings : LocalSettings {
    override var serverUrl: String? = null
    override var lastLogin: String? = null
    override val deviceId: String = "device-1"
}

internal class PfConn(
    private val reception: ReceptionSource,
    private val permissions: Set<String>,
    private val guests: GuestSource?,
    private val approvalToken: ((ApprovalInput) -> String)? = null,
) : ServerConnection {
    override val state = MutableStateFlow<SessionState>(SessionState.LoggedOut)

    override suspend fun login(
        login: String,
        password: String,
    ) {
        state.value = SessionState.Active("u-1", "s-1", false)
    }

    override suspend fun changePassword(
        current: String,
        new: String,
    ) = error("não usado")

    override suspend fun retryPasswordChangeRefresh() = Unit

    override suspend fun logout() {
        state.value = SessionState.LoggedOut
    }

    override suspend fun me(): Me = Me("u-1", "ana", "Ana Souza", permissions)

    override suspend fun hotel(): HotelInfo = HotelInfo("Hotel Mar Azul", configured = true)

    override suspend fun businessDate(): BusinessDate = BusinessDate(LocalDate.of(2026, 3, 7))

    override suspend fun grant(
        required: ApiError.ApprovalRequired,
        input: ApprovalInput,
    ): String = (approvalToken ?: error("não usado")).invoke(input)

    override fun roomsSource(): RoomsSource? = null

    override fun receptionSource(): ReceptionSource = reception

    override fun guestSource(): GuestSource? = guests

    override fun close() = Unit
}

private val pfOther = guest(fullName = "Maria Perfil")

internal fun pfGuests() = FakeGuestSource().apply { profiles[pfOther.id.toString()] = GuestVersion(pfOther, "\"1\"") }

internal fun pfReception() =
    pfSource().apply {
        guestsByName["Maria"] =
            listOf(GuestPick(pfOther.id.toString(), HolderSummary("Maria Perfil", "CPF ***.456.789-**")))
    }

/** O "Ver perfil" do seletor do check-in, pela casca real (AppRoot): o abridor vem da casca (fonte e leitura). */
@OptIn(ExperimentalTestApi::class)
class GuestProfileFromPickerShellTest {
    private fun shell(
        permissions: Set<String> = pfPerms,
        guests: GuestSource? = pfGuests(),
        after: ComposeUiTest.(FakeGuestSource?) -> Unit,
    ) = runComposeUiTest {
        val conn = PfConn(pfReception().apply { this.permissions = permissions }, permissions, guests)
        setContent {
            val scope = rememberCoroutineScope()
            val controller = remember { AppController(PfSettings(), { conn }, { ProbeResult.Ok("1.0") }, scope) }
            ZenyTheme { AppRoot(controller, devMode = false) }
        }
        onNodeWithTag("login-user").performTextInput("ana")
        onNodeWithTag("login-password").performTextInput("segredo-123")
        onNodeWithText("Entrar").performClick()
        waitForIdle()
        onNodeWithText("Recepção").performClick()
        waitForIdle()
        onNodeWithTag("row-$pfResId").performClick()
        waitForIdle()
        onNodeWithTag("open-check-in").performClick()
        waitForIdle()
        onNodeWithTag("swap-guest").performClick()
        // Sem `guests.profiles.read` o seletor não busca (só cadastra): não há campo de busca.
        if (onAllNodesWithTag("guest-query").fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithTag("guest-query").performTextInput("Maria")
            onNodeWithTag("guest-search").performClick()
            waitForIdle()
        }
        after(guests as? FakeGuestSource)
    }

    @Test
    fun checkInPickerOpensTheGuestProfile() =
        shell { guests ->
            onNodeWithTag("guest-view-profile-0").performScrollTo().performClick()
            waitForIdle()
            onNodeWithTag("guest-profile").assertExists()
            onNode(hasText("Maria Perfil") and hasAnyAncestor(hasTestTag("guest-profile")), useUnmergedTree = true)
                .assertExists()
            assertEquals(listOf(pfOther.id.toString()), assertNotNull(guests).profileCalls)

            onNodeWithTag("guest-close").performClick()
            waitForIdle()

            onNodeWithTag("guest-profile").assertDoesNotExist()
            onNodeWithTag("check-in-dialog").assertExists()
            onNodeWithTag("guest-result-0").assertExists()
            onNode(hasText("Ana Titular") and hasAnyAncestor(hasTestTag("check-in-dialog")), true).assertExists()
        }

    @Test
    fun viewProfileIsAbsentWithoutProfilesRead() =
        shell(permissions = pfPerms - "guests.profiles.read") {
            onNodeWithTag("guest-view-profile-0").assertDoesNotExist()
            onNodeWithText("Ver perfil").assertDoesNotExist()
        }

    @Test
    fun viewProfileIsAbsentWithoutTheGuestSource() =
        shell(guests = null) {
            onNodeWithTag("guest-result-0").assertExists()
            onNodeWithTag("guest-view-profile-0").assertDoesNotExist()
            onNodeWithText("Ver perfil").assertDoesNotExist()
        }
}
