package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CleaningLocation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduledCleaningsStateTest {
    private val manage =
        setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE, ROOMS_REGISTRY_READ)

    private fun seeded() = FakeHousekeepingConfigSource().apply { schedules += scheduledResponse() }

    private fun TestScope.state(
        source: FakeHousekeepingConfigSource,
        permissions: Set<String> = manage,
    ) = ScheduledCleaningsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun ScheduledCleaningsState.fillNew(
        freq: String = "7",
        lastDone: String = "",
    ) {
        startCreate()
        chooseRoom(ROOM_1)
        chooseType(CLEANING_TYPE_CHECKOUT)
        frequency = freq
        lastDoneText = lastDone
    }

    private fun problem(
        status: Int,
        code: String,
    ) = ApiError.Problem(status, code, null, emptyList())

    @Test
    fun createdScheduleShowsServerNextDue() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew(freq = "10", lastDone = "01/11/2026")
            state.save()
            runCurrent()
            val sent = source.scheduleCreates.single()
            assertEquals(CleaningLocation.Room(ROOM_1), sent.location)
            assertEquals(LocalDate.parse("2026-11-01"), sent.lastDoneOn)
            assertEquals(HousekeepingConfigText.SCHEDULE_CREATED, state.message)
            assertFalse(state.formOpen)
            assertEquals("2026-11-11", state.visible.single().nextDueOn)
        }

    @Test
    fun neverDoneScheduleShowsTheServerOperationalDate() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            state.save()
            runCurrent()
            assertNull(source.scheduleCreates.single().lastDoneOn)
            assertEquals("2026-11-12", state.visible.single().nextDueOn)
        }

    @Test
    fun editFrequencyShowsTheRecalculatedNextDue() =
        runTest {
            val source = seeded()
            val state = state(source)
            state.edit(source.schedules.first())
            runCurrent()
            assertEquals("7", state.frequency)
            state.frequency = "14"
            state.save()
            runCurrent()
            val (id, etag, sent) = source.scheduleUpdates.single()
            assertEquals(SCHEDULE_1, id)
            assertEquals("\"sc1\"", etag)
            assertEquals(14, sent.frequencyDays)
            assertEquals(HousekeepingConfigText.SCHEDULE_SAVED, state.message)
            assertEquals("2026-11-24", state.visible.single().nextDueOn)
        }

    @Test
    fun locationAndLastDoneAreReadOnlyWhenEditing() =
        runTest {
            val source = seeded()
            val state = state(source)
            state.edit(source.schedules.first())
            runCurrent()
            assertTrue(state.editing)
            assertEquals("UH 101", state.locationLabel)
            assertEquals("10/11/2026", state.lastDoneText)
            state.chooseArea(AREA_1)
            state.lastDoneText = "01/01/2020"
            state.save()
            runCurrent()
            val sent = source.scheduleUpdates.single().third
            assertEquals(CLEANING_TYPE_CHECKOUT, sent.cleaningTypeId)
            assertEquals(7, sent.frequencyDays)
            assertTrue(source.scheduleCreates.isEmpty())
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = seeded()
            val state = state(source)
            state.edit(source.schedules.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.frequency = "30"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.scheduleUpdates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            state.edit(source.schedules.first())
            runCurrent()
            assertEquals("7", state.frequency, "o formulário relido volta ao que o servidor tem")
            assertEquals(2, source.scheduleOneReads.size)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeHousekeepingConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.scheduleCreates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.scheduleCreates.size)
        }

    @Test
    fun doubleClickOnConfirmTogglesOnce() =
        runTest {
            val source = seeded()
            val state = state(source)
            state.askToggle(source.schedules.first())
            state.confirmToggle()
            state.confirmToggle()
            runCurrent()
            assertEquals(1, source.scheduleToggles.size)
        }

    @Test
    fun afterDeactivatingTheScheduleTheTypeDeactivates() =
        runTest {
            val source = seeded()
            val schedules = state(source)
            val types = CleaningTypesState(source, backgroundScope, manage + CHECKLIST_TEMPLATES_READ)
            runCurrent()
            types.askToggle(source.types.first())
            types.confirmToggle()
            runCurrent()
            assertEquals(
                ApiError.Problem(422, "CLEANING_TYPE_HAS_ACTIVE_SCHEDULES", null, emptyList()).userMessage,
                types.message,
            )
            assertTrue(source.types.first().active)
            schedules.askToggle(source.schedules.first())
            schedules.confirmToggle()
            runCurrent()
            assertEquals(HousekeepingConfigText.SCHEDULE_DEACTIVATED, schedules.message)
            types.askToggle(source.types.first())
            types.confirmToggle()
            runCurrent()
            assertFalse(source.types.first().active)
        }

    @Test
    fun reactivateKeepsServerNextDue() =
        runTest {
            val source =
                FakeHousekeepingConfigSource().apply {
                    schedules += scheduledResponse(active = false, nextDue = "2026-10-01")
                }
            val state = state(source)
            state.showInactive = true
            state.askToggle(source.schedules.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(HousekeepingConfigText.SCHEDULE_REACTIVATED, state.message)
            val row = state.visible.single()
            assertTrue(row.active)
            assertEquals("2026-10-01", row.nextDueOn)
        }

    @Test
    fun exactlyOneLocationIsRequired() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew()
            state.roomId = null
            state.save()
            assertEquals(HousekeepingConfigText.LOCATION_REQUIRED, state.fieldErrors["location"])
            state.roomId = ROOM_1
            state.areaId = AREA_1
            state.save()
            assertEquals(HousekeepingConfigText.LOCATION_REQUIRED, state.fieldErrors["location"])
            runCurrent()
            assertTrue(source.scheduleCreates.isEmpty())
            state.chooseArea(AREA_1)
            assertNull(state.roomId)
            state.save()
            runCurrent()
            assertEquals(CleaningLocation.Area(AREA_1), source.scheduleCreates.single().location)
        }

    @Test
    fun frequencyOutsideOneTo365OrDecimalIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            for (typed in listOf("0", "366", "1.5", "7,5", "", "-1", "abc")) {
                state.fillNew(freq = typed)
                state.save()
                runCurrent()
                assertEquals(HousekeepingConfigText.FREQUENCY_INVALID, state.fieldErrors["frequencyDays"], typed)
            }
            assertTrue(source.scheduleCreates.isEmpty())
            state.fillNew(freq = "365")
            state.save()
            runCurrent()
            assertEquals(365, source.scheduleCreates.single().frequencyDays)
        }

    @Test
    fun lastDoneAfterOperationalDateIsRefusedInTheField() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            state.fillNew(lastDone = "13/11/2026")
            state.save()
            runCurrent()
            assertEquals(
                ApiError.Problem(422, "SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE", null, emptyList()).userMessage,
                state.fieldErrors["lastDoneOn"],
            )
            state.lastDoneText = "31/02/2026"
            state.save()
            assertEquals("Data inválida. Use dd/mm/aaaa.", state.fieldErrors["lastDoneOn"])
            assertTrue(source.scheduleCreates.isEmpty())
            state.lastDoneText = "12/11/2026"
            state.save()
            runCurrent()
            assertEquals(1, source.scheduleCreates.size, "o próprio dia operacional vale")
        }

    @Test
    fun withoutOperationalDateTheServerDecidesTheFutureDate() =
        runTest {
            val source = FakeHousekeepingConfigSource().apply { operationalFails = true }
            val state = state(source)
            state.fillNew(lastDone = "13/11/2026")
            source.failWith = problem(422, "SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE")
            state.save()
            runCurrent()
            assertEquals(1, source.scheduleCreates.size)
            assertEquals(
                HousekeepingConfigText.refusal("SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE"),
                state.fieldErrors["lastDoneOn"],
            )
        }

    @Test
    fun serverRefusalsShowInPortuguese() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = state(source)
            val expected =
                mapOf(
                    "SCHEDULED_CLEANING_ALREADY_EXISTS" to (409 to "cleaningTypeId"),
                    "CLEANING_TYPE_INACTIVE" to (422 to "cleaningTypeId"),
                    "SCHEDULED_CLEANING_LOCATION_INACTIVE" to (422 to "location"),
                )
            for ((code, pair) in expected) {
                state.fillNew()
                source.failWith = problem(pair.first, code)
                state.save()
                runCurrent()
                assertEquals(HousekeepingConfigText.refusal(code), state.fieldErrors[pair.second], code)
                assertTrue(state.formOpen)
            }
        }

    @Test
    fun onlyActiveTypesAreOffered() =
        runTest {
            val source =
                FakeHousekeepingConfigSource().apply {
                    schedules += scheduledResponse(type = CLEANING_TYPE_TURNDOWN)
                }
            val state = state(source)
            state.startCreate()
            assertEquals(listOf(CLEANING_TYPE_CHECKOUT), state.offeredTypes.map { it.id.toString() })
            state.edit(source.schedules.first())
            runCurrent()
            assertEquals(
                listOf(CLEANING_TYPE_CHECKOUT, CLEANING_TYPE_TURNDOWN),
                state.offeredTypes.map { it.id.toString() },
                "o tipo lido continua visível, mesmo inativo",
            )
        }

    @Test
    fun locationsOfferActiveRoomsAndAreasAndRowsShowTheirNames() =
        runTest {
            val source =
                seeded().apply {
                    schedules +=
                        scheduledResponse(SCHEDULE_2, room = null, area = AREA_1, nextDue = "2026-11-20")
                }
            val state = state(source)
            assertEquals(listOf(ROOM_1), state.offeredRooms.map { it.id.toString() })
            assertEquals(listOf(AREA_1), state.offeredAreas.map { it.id.toString() })
            assertEquals(listOf("UH 101", "Área Piscina"), state.visible.map(state::locationOf))
            assertEquals(listOf("2026-11-17", "2026-11-20"), state.visible.map { it.nextDueOn })
        }

    @Test
    fun withoutRoomsReadSaysWhyLocationsAreMissing() =
        runTest {
            val source = seeded()
            val state = state(source, setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE))
            assertFalse(state.canListLocations)
            assertTrue(state.offeredRooms.isEmpty())
            assertEquals("UH ${ROOM_1.take(8)}", state.locationOf(source.schedules.first()))
            state.startCreate()
            assertEquals(HousekeepingConfigText.LOCATIONS_NO_READ, state.locationsNote)
        }

    @Test
    fun withoutManagePermissionTheListIsReadOnly() =
        runTest {
            val source = seeded()
            val state = state(source, setOf(HOUSEKEEPING_CONFIG_READ, ROOMS_REGISTRY_READ))
            assertFalse(state.canManage)
            state.startCreate()
            state.edit(source.schedules.first())
            runCurrent()
            assertFalse(state.formOpen)
            assertTrue(source.scheduleOneReads.isEmpty())
            assertEquals(1, state.visible.size)
        }

    @Test
    fun forbiddenIsShownInPortuguese() =
        runTest {
            val source = seeded()
            val state = state(source)
            val forbidden = problem(403, "FORBIDDEN")
            source.failWith = forbidden
            state.fillNew()
            state.save()
            runCurrent()
            assertTrue(state.formOpen)
            assertEquals(forbidden.userMessage, state.message)
            assertEquals(false, state.message.orEmpty().contains("FORBIDDEN"), "o código cru não aparece")
            assertEquals(false, state.message.isNullOrBlank())
        }

    @Test
    fun failingTypesReadIsSaidInTheForm() =
        runTest {
            val source = seeded().apply { cleaningTypesFail = true }
            val state = state(source)
            assertFalse(state.typesRead)
            assertTrue(state.offeredTypes.isEmpty())
            val healthy = state(seeded())
            assertTrue(healthy.typesRead)
        }
}
