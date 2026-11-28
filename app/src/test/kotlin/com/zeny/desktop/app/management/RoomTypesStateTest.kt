package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RoomTypeInput
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomTypesStateTest {
    private val manage = setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE)

    private fun TestScope.state(
        source: FakeRoomRegistrySource,
        permissions: Set<String> = manage,
    ) = RoomTypesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun RoomTypesState.fillValid() {
        code = "SUP"
        name = "Superior"
        description = "Com varanda"
        bedSetup = "2 solteiro"
        displayOrder = "5"
        standardAdults = "2"
        standardChildren = "1"
        maxAdults = "3"
        maxChildren = "2"
    }

    @Test
    fun listIsInDisplayOrderAndInactiveOnDemand() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.types.clear()
            source.types += roomTypeResponse(TYPE_1, "B", "Segundo", displayOrder = 20)
            source.types += roomTypeResponse(TYPE_2, "A", "Primeiro", displayOrder = 10)
            source.types += roomTypeResponse(TYPE_3, "C", "Velho", active = false, displayOrder = 5)
            val state = state(source)

            assertEquals(listOf("Primeiro", "Segundo"), state.visible.map { it.name })
            state.showInactive = true
            assertEquals(listOf("Velho", "Primeiro", "Segundo"), state.visible.map { it.name })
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
                RoomTypeInput("SUP", "Superior", "Com varanda", "2 solteiro", 5, listOf(FEATURE_2), 2, 1, 3, 2),
                source.typeCreates.single(),
            )
            assertEquals(2, source.typeReads, "depois do sucesso a lista é relida")
            assertFalse(state.formOpen)
            assertTrue(state.visible.any { it.code == "SUP" })
        }

    @Test
    fun createWithDefaultsSendsExplicitOrderAndEmptyFeatures() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.code = "SIM"
            state.name = "Simples"
            state.save()
            runCurrent()

            val sent = source.typeCreates.single()
            assertEquals(0, sent.displayOrder)
            assertEquals(emptyList(), sent.featureIds)
            assertNull(sent.description, "vazio vai null, nunca \"\"")
            assertNull(sent.bedSetup)
        }

    @Test
    fun editKeepsTheReadFeaturesAndDisplayOrder() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.features += featureResponse(FEATURE_3, "VELHA", "Vista antiga", active = false)
            source.types.replaceAll {
                if (it.id.toString() == TYPE_1) {
                    roomTypeResponse(TYPE_1, featureIds = listOf(FEATURE_1, FEATURE_3), displayOrder = 7)
                } else {
                    it
                }
            }
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            state.name = "Standard Plus"
            state.save()
            runCurrent()

            val (id, input, etag) = source.typeUpdates.single()
            assertEquals(TYPE_1, id)
            assertEquals("\"t1\"", etag)
            assertEquals("Standard Plus", input.name)
            assertEquals(listOf(FEATURE_1, FEATURE_3), input.featureIds, "inclui a característica inativa atribuída")
            assertEquals(7, input.displayOrder)
            assertEquals("1 casal", input.bedSetup)
            assertEquals("Quarto simples", input.description)
            assertEquals(2, input.standardAdults)
            assertEquals(3, input.maxAdults)
        }

    @Test
    fun inactiveFeaturesAreNotOfferedForNewChoice() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.features += featureResponse(FEATURE_3, "VELHA", "Vista antiga", active = false)
            val state = state(source)

            state.startCreate()
            assertEquals(listOf(FEATURE_1, FEATURE_2), state.featureChoices.map { it.id.toString() })

            val withOld = roomTypeResponse(TYPE_2, featureIds = listOf(FEATURE_3))
            source.types.replaceAll { if (it.id.toString() == TYPE_2) withOld else it }
            state.reload()
            runCurrent()
            state.edit(source.types.first { it.id.toString() == TYPE_2 })
            runCurrent()
            assertEquals(
                listOf(FEATURE_1, FEATURE_2, FEATURE_3),
                state.featureChoices.map { it.id.toString() },
                "a atribuída aparece, marcada como inativa",
            )
            assertTrue(FEATURE_3 in state.selectedFeatures)
        }

    @Test
    fun occupancyOutOfRangeIsALocalError() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.fillValid()

            state.standardAdults = "0"
            state.maxAdults = "21"
            state.standardChildren = "-1"
            state.displayOrder = "10000"
            state.maxChildren = "abc"
            state.save()
            runCurrent()

            listOf("standardAdults", "maxAdults", "standardChildren", "displayOrder", "maxChildren").forEach {
                assertTrue(it in state.fieldErrors, it)
            }
            assertFalse(state.fieldErrors.values.any { "abc" in it || "10000" in it }, "sem o valor digitado")
            assertEquals(0, source.typeCreates.size)
            assertTrue(state.formOpen)
        }

    @Test
    fun occupancyBoundsAreAccepted() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.fillValid()
            state.standardAdults = "1"
            state.standardChildren = "0"
            state.maxAdults = "20"
            state.maxChildren = "20"
            state.displayOrder = "9999"
            state.save()
            runCurrent()
            assertEquals(1, source.typeCreates.size)
        }

    @Test
    fun invalidCodeAndLengthsAreLocalErrors() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.fillValid()
            state.code = "com espaço"
            state.name = " "
            state.description = "d".repeat(1001)
            state.bedSetup = "b".repeat(201)
            state.save()
            runCurrent()

            listOf("code", "name", "description", "bedSetup").forEach { assertTrue(it in state.fieldErrors, it) }
            assertEquals(0, source.typeCreates.size)
        }

    @Test
    fun occupancyRefusalIsShown() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.failWith = ApiError.Problem(400, "ROOM_TYPE_OCCUPANCY_INVALID", null, emptyList())
            val state = state(source)
            state.startCreate()
            state.fillValid()
            state.maxAdults = "1"
            state.save()
            runCurrent()

            assertEquals("A ocupação do tipo de UH está inválida.", state.message)
            assertTrue(state.formOpen)
            assertEquals("Superior", state.name)
            assertEquals("1", state.maxAdults)
            assertFalse(state.saving)
        }

    @Test
    fun duplicateCodeMarksTheCodeField() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.failWith = ApiError.Problem(409, "ROOM_TYPE_CODE_ALREADY_IN_USE", null, emptyList())
            val state = state(source)
            state.startCreate()
            state.fillValid()
            state.save()
            runCurrent()

            assertEquals("Já existe um tipo de UH com este código.", state.fieldErrors["code"])
            assertTrue(state.formOpen)
            assertEquals("SUP", state.code)
        }

    @Test
    fun deactivatingATypeWithActiveRoomsShowsTheRefusal() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            source.failWith = ApiError.Problem(422, "ROOM_TYPE_HAS_ACTIVE_ROOMS", null, emptyList())

            state.askToggle(source.types.first())
            state.confirmToggle()
            runCurrent()

            assertEquals("O tipo de UH ainda tem UHs ativas.", state.message)
            assertTrue(state.items.first { it.id.toString() == TYPE_1 }.active, "o tipo continua ativo")
            assertEquals(1, source.typeReads)
        }

    @Test
    fun deactivateAndReactivateAskConfirmationAndReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.askToggle(source.types.first())
            assertTrue(source.toggles.isEmpty())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$TYPE_1"), source.toggles)
            assertEquals(listOf("Luxo"), state.visible.map { it.name })

            state.showInactive = true
            state.askToggle(state.visible.first { !it.active })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$TYPE_1", source.toggles.last())
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.types.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro"
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            state.save()
            runCurrent()
            assertEquals(1, source.typeUpdates.size, "nada é regravado sozinho")

            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
            assertEquals(1, source.typeUpdates.size)
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source, setOf(ROOMS_REGISTRY_READ))
            assertFalse(state.canManage)

            state.startCreate()
            assertFalse(state.formOpen)
            state.edit(source.types.first())
            runCurrent()
            assertFalse(state.formOpen)
            state.askToggle(source.types.first())
            state.confirmToggle()
            runCurrent()
            assertNull(state.pendingToggle)
            assertEquals(0, source.typeOneReads.size + source.typeCreates.size + source.toggles.size)
        }

    @Test
    fun featureReadFailureDoesNotHideTheTypeList() =
        runTest {
            val source =
                FakeRoomRegistrySource().apply {
                    featuresFail =
                        com.zeny.desktop.core.error.ApiError
                            .Unexpected(500)
                }
            val state = RoomTypesState(source, backgroundScope, setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE))
            runCurrent()
            kotlin.test.assertNull(state.error)
            assertEquals(2, state.items.size)
        }
}
