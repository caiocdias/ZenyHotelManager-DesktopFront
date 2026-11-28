package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RoomInput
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

@OptIn(ExperimentalCoroutinesApi::class)
class RoomRegistryRoomsStateTest {
    private val manage = setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE)

    private fun TestScope.state(
        source: FakeRoomRegistrySource,
        permissions: Set<String> = manage,
    ) = RoomRegistryRoomsState(source, backgroundScope, permissions).also { runCurrent() }

    private fun RoomRegistryRoomsState.fillValid() {
        number = "201"
        roomTypeId = TYPE_2
        floor = "2º andar"
        notes = "Vista para o mar"
    }

    @Test
    fun listIsByNumberWithInactiveAndTypeFilter() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.rooms.clear()
            source.rooms += roomResponse(ROOM_1, "101A", TYPE_1)
            source.rooms += roomResponse(ROOM_2, "9", TYPE_2)
            source.rooms += roomResponse(ROOM_3, "100", TYPE_1, active = false)
            val state = state(source)

            assertEquals(listOf("9", "101A"), state.visible.map { it.number })
            state.showInactive = true
            assertEquals(listOf("9", "100", "101A"), state.visible.map { it.number })
            state.typeFilter = TYPE_1
            assertEquals(listOf("100", "101A"), state.visible.map { it.number })
            assertEquals("Luxo", state.typeName(source.rooms[1]))
        }

    @Test
    fun createSendsEveryFieldAndReloads() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.fillValid()
            state.toggleFeature(FEATURE_2)

            state.save()
            runCurrent()

            assertEquals(
                RoomInput("201", TYPE_2, listOf(FEATURE_2), "2º andar", "Vista para o mar"),
                source.roomCreates.single(),
            )
            assertEquals(2, source.roomReads, "depois do sucesso a lista é relida")
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.number == "201" })
        }

    @Test
    fun createWithEmptyOptionalsSendsNullAndEmptyFeatures() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.number = "301"
            state.roomTypeId = TYPE_1
            state.save()
            runCurrent()

            assertEquals(RoomInput("301", TYPE_1, emptyList(), null, null), source.roomCreates.single())
        }

    @Test
    fun missingTypeIsALocalError() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.number = "301"
            state.save()
            runCurrent()

            assertNotNull(state.fieldErrors["roomTypeId"])
            assertTrue(source.roomCreates.isEmpty())
        }

    @Test
    fun duplicateNumberMarksTheNumberField() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.failWith = ApiError.Problem(409, "ROOM_NUMBER_ALREADY_IN_USE", null, emptyList())
            val state = state(source)
            state.startCreate()
            state.fillValid()
            state.number = "101a"
            state.save()
            runCurrent()

            assertEquals("Já existe uma UH com este número.", state.fieldErrors["number"])
            assertTrue(state.formOpen)
            assertEquals("101a", state.number)
            assertEquals("Vista para o mar", state.notes)
            assertFalse(state.saving)
        }

    @Test
    fun invalidNumberIsALocalError() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.fillValid()
            listOf("", "-101", "101/1", "12345678901").forEach { typed ->
                state.number = typed
                state.save()
                runCurrent()
                val refusal = assertNotNull(state.fieldErrors["number"], "'$typed' deveria ser recusado")
                assertFalse(typed.isNotEmpty() && refusal.contains(typed), "o valor digitado não vai à mensagem")
            }
            assertTrue(source.roomCreates.isEmpty(), "nada vai à rede")

            state.number = "1234567890"
            state.save()
            runCurrent()
            assertEquals(1, source.roomCreates.size, "dez caracteres valem")
        }

    @Test
    fun editKeepsTheReadFeaturesAndType() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.types += roomTypeResponse(TYPE_3, "OLD", "Antigo", active = false, displayOrder = 30)
            source.features += featureResponse(FEATURE_3, "VELHA", "Vista antiga", active = false)
            source.rooms.replaceAll {
                if (it.id.toString() == ROOM_1) {
                    roomResponse(ROOM_1, "101", TYPE_3, listOf(FEATURE_1, FEATURE_3), "1º andar", "Perto do elevador")
                } else {
                    it
                }
            }
            val state = state(source)
            state.edit(source.rooms.first())
            runCurrent()
            state.floor = "Ala norte"
            state.save()
            runCurrent()

            val (id, input, etag) = source.roomUpdates.single()
            assertEquals(ROOM_1, id)
            assertEquals("\"r1\"", etag)
            assertEquals(
                RoomInput("101", TYPE_3, listOf(FEATURE_1, FEATURE_3), "Ala norte", "Perto do elevador"),
                input,
                "tipo e características lidos voltam, mesmo inativos",
            )
        }

    @Test
    fun clearedOptionalsGoNullOnEdit() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.rooms.first())
            runCurrent()
            state.floor = ""
            state.notes = "  "
            state.save()
            runCurrent()

            val input = source.roomUpdates.single().second
            assertNull(input.floor)
            assertNull(input.notes)
        }

    @Test
    fun inactiveTypesAreNotOfferedForNewRooms() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.types += roomTypeResponse(TYPE_3, "OLD", "Antigo", active = false, displayOrder = 30)
            source.features += featureResponse(FEATURE_3, "VELHA", "Vista antiga", active = false)
            val state = state(source)

            state.startCreate()
            assertEquals(listOf(TYPE_1, TYPE_2), state.typeChoices.map { it.id.toString() })
            assertEquals(listOf(FEATURE_1, FEATURE_2), state.featureChoices.map { it.id.toString() })

            source.rooms.replaceAll {
                if (it.id.toString() == ROOM_1) {
                    roomResponse(ROOM_1, typeId = TYPE_3, featureIds = listOf(FEATURE_3))
                } else {
                    it
                }
            }
            state.reload()
            runCurrent()
            state.edit(source.rooms.first())
            runCurrent()
            assertEquals(listOf(TYPE_1, TYPE_2, TYPE_3), state.typeChoices.map { it.id.toString() })
            assertEquals(listOf(FEATURE_1, FEATURE_2, FEATURE_3), state.featureChoices.map { it.id.toString() })
            assertEquals(TYPE_3, state.roomTypeId)
        }

    @Test
    fun typeOrFeatureRefusalIsShown() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.fillValid()

            source.failWith = ApiError.Problem(422, "ROOM_TYPE_INACTIVE", null, emptyList())
            state.save()
            runCurrent()
            assertEquals("O tipo de UH está inativo.", state.message)
            assertTrue(state.formOpen)
            assertEquals("201", state.number)

            source.failWith = ApiError.Problem(422, "ROOM_FEATURE_INACTIVE", null, emptyList())
            state.save()
            runCurrent()
            assertEquals("A característica de UH está inativa.", state.message)
            assertTrue(state.formOpen)
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.rooms.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.floor = "Outro"
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            state.save()
            runCurrent()
            assertEquals(1, source.roomUpdates.size, "nada é regravado sozinho")

            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
            assertEquals(1, source.roomUpdates.size)
        }

    @Test
    fun deactivateAndReactivateAskConfirmationAndReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.askToggle(source.rooms.first())
            assertTrue(source.toggles.isEmpty())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$ROOM_1"), source.toggles)
            assertEquals(listOf("102"), state.visible.map { it.number })
            assertEquals(2, source.roomReads)

            state.showInactive = true
            state.askToggle(state.visible.first { !it.active })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$ROOM_1", source.toggles.last())
            assertEquals(3, source.roomReads)
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source, setOf(ROOMS_REGISTRY_READ))
            assertFalse(state.canManage)

            state.startCreate()
            assertFalse(state.formOpen)
            state.edit(source.rooms.first())
            runCurrent()
            assertFalse(state.formOpen)
            state.askToggle(source.rooms.first())
            state.confirmToggle()
            runCurrent()
            assertNull(state.pendingToggle)
            assertEquals(0, source.roomOneReads.size + source.roomCreates.size + source.toggles.size)
        }

    @Test
    fun featureReadFailureDoesNotHideTheRoomList() =
        runTest {
            val source =
                FakeRoomRegistrySource().apply {
                    featuresFail =
                        com.zeny.desktop.core.error.ApiError
                            .Unexpected(500)
                }
            val state =
                RoomRegistryRoomsState(source, backgroundScope, setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE))
            runCurrent()
            kotlin.test.assertNull(state.error)
            assertEquals(2, state.items.size)
            assertEquals(2, state.filterTypes.size, "os tipos vieram mesmo sem as características")
        }
}
