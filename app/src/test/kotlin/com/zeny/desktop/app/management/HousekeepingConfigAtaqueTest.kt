package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.RoomTypeResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataque da M7 E13: concorrência, ADR 0016 sob falha de leitura de apoio e regressão da base `RegistryListState`. */
@OptIn(ExperimentalCoroutinesApi::class)
class HousekeepingConfigAtaqueTest {
    private val manage = setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE, CHECKLIST_TEMPLATES_READ)
    private val scheduleManage = setOf(HOUSEKEEPING_CONFIG_READ, HOUSEKEEPING_CONFIG_MANAGE, ROOMS_REGISTRY_READ)
    private val roomsManage = setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE)

    @Test
    fun creditsSurviveThePutWhenTheRoomTypesReadFails() =
        runTest {
            val fake = FakeHousekeepingConfigSource()
            fake.types[0] =
                cleaningTypeResponse(
                    credits = listOf(ROOM_TYPE_STANDARD to 3, ROOM_TYPE_SUITE to 4),
                    template = TEMPLATE_CLEANING,
                )
            val source =
                object : HousekeepingConfigSource by fake {
                    override suspend fun roomTypes(): List<RoomTypeResponse> = error("sem permissão")
                }
            val state = CleaningTypesState(source, backgroundScope, manage)
            runCurrent()
            state.edit(fake.types.first())
            runCurrent()
            state.name = "Saída nova"
            state.save()
            runCurrent()
            val sent = fake.updates.single().third
            assertEquals(
                listOf(ROOM_TYPE_STANDARD to 3, ROOM_TYPE_SUITE to 4),
                sent.credits.map { it.roomTypeId to it.credits }.sortedBy { it.first },
                "ADR 0016: nenhum crédito lido pode sumir do PUT",
            )
            assertEquals(TEMPLATE_CLEANING, sent.checklistTemplateId)
        }

    @Test
    fun saveInFlightBlocksToggleAndSecondSave() =
        runTest {
            val source = FakeHousekeepingConfigSource().apply { gate = CompletableDeferred() }
            val state = CleaningTypesState(source, backgroundScope, manage)
            runCurrent()
            state.startCreate()
            state.code = "retoque"
            state.name = "Retoque"
            state.save()
            runCurrent()
            state.askToggle(source.types.first())
            state.confirmToggle()
            state.save()
            runCurrent()
            assertTrue(source.toggles.isEmpty(), "desativar com um envio em voo não manda requisição")
            assertEquals(1, source.creates.size)
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.creates.size)
        }

    @Test
    fun afterPreconditionFailedReloadAndSaveSendsTheFreshEtag() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = CleaningTypesState(source, backgroundScope, manage)
            runCurrent()
            state.edit(source.types.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            assertFalse(state.canSave, "com o 412 a aba não regrava sozinha")
            source.failWith = null
            state.reload()
            runCurrent()
            state.edit(source.types.first())
            runCurrent()
            state.save()
            runCurrent()
            assertEquals(listOf("\"ct1\"", "\"ct2\""), source.updates.map { it.second })
        }

    @Test
    fun scheduleTogglingInFlightBlocksSaveAndEdit() =
        runTest {
            val source = FakeHousekeepingConfigSource().apply { schedules += scheduledResponse() }
            val state = ScheduledCleaningsState(source, backgroundScope, scheduleManage)
            runCurrent()
            state.edit(source.schedules.first())
            runCurrent()
            state.askToggle(source.schedules.first())
            state.confirmToggle()
            state.save()
            runCurrent()
            assertEquals(1, source.scheduleToggles.size)
            assertTrue(source.scheduleUpdates.isEmpty(), "salvar com a troca em voo não manda PUT")
        }

    @Test
    fun scheduleEditKeepsAnInactiveTypeInThePut() =
        runTest {
            val source =
                FakeHousekeepingConfigSource().apply { schedules += scheduledResponse(type = CLEANING_TYPE_TURNDOWN) }
            val state = ScheduledCleaningsState(source, backgroundScope, scheduleManage)
            runCurrent()
            state.edit(source.schedules.first())
            runCurrent()
            state.frequency = "10"
            state.save()
            runCurrent()
            val sent = source.scheduleUpdates.single().third
            assertEquals(CLEANING_TYPE_TURNDOWN, sent.cleaningTypeId)
            assertEquals(10, sent.frequencyDays)
        }

    @Test
    fun scheduleServerRefusalOfAnyStatusMarksTheFieldWithoutStale() =
        runTest {
            val source = FakeHousekeepingConfigSource()
            val state = ScheduledCleaningsState(source, backgroundScope, scheduleManage)
            runCurrent()
            state.startCreate()
            state.chooseRoom(ROOM_1)
            state.chooseType(CLEANING_TYPE_CHECKOUT)
            source.failWith = ApiError.Problem(422, "CLEANING_TYPE_INACTIVE", null, emptyList())
            state.save()
            runCurrent()
            assertEquals(HousekeepingConfigText.refusal("CLEANING_TYPE_INACTIVE"), state.fieldErrors["cleaningTypeId"])
            assertFalse(state.staleOffered)
            assertTrue(state.formOpen)
            assertFalse(state.saving)
        }

    @Test
    fun unmappedConflictCodeInRoomsTabStillShowsTheMessageNotAField() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.failWith = ApiError.Problem(409, "SOMETHING_ELSE", null, emptyList())
            val state = RoomRegistryRoomsState(source, backgroundScope, roomsManage)
            runCurrent()
            state.startCreate()
            state.number = "201"
            state.roomTypeId = TYPE_2
            state.save()
            runCurrent()
            assertNull(state.fieldErrors["number"], "código fora do mapa não marca o campo")
            assertTrue(state.message != null)
            assertTrue(state.formOpen)
            assertFalse(state.staleOffered)
            assertNull(state.fieldErrors["roomTypeId"])
        }

    @Test
    fun mappedCodeInTheRoomsTabStillMarksTheFieldOn409() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.failWith = ApiError.Problem(409, "ROOM_NUMBER_ALREADY_IN_USE", null, emptyList())
            val state = RoomRegistryRoomsState(source, backgroundScope, roomsManage)
            runCurrent()
            state.startCreate()
            state.number = "201"
            state.roomTypeId = TYPE_2
            state.save()
            runCurrent()
            assertEquals("Já existe uma UH com este número.", state.fieldErrors["number"])
        }
}
