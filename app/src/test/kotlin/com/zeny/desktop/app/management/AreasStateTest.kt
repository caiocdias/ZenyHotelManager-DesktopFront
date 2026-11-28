package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.AreaResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AreasStateTest {
    private val manage = setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE)

    private fun TestScope.state(
        source: FakeRoomRegistrySource,
        permissions: Set<String> = manage,
    ) = AreasState(source, backgroundScope, permissions).also { runCurrent() }

    @Test
    fun listShowsActiveByDefaultAndInactiveOnDemand() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.areas += areaResponse(AREA_3, "Salão antigo", AreaResponse.Kind.HALL, active = false)
            val state = state(source)

            assertEquals(listOf("Piscina", "Cozinha"), state.visible.map { it.name })
            state.showInactive = true
            assertEquals(3, state.visible.size)
            assertEquals(1, source.areaReads)
        }

    @Test
    fun createIsSentOncePerClickWhileInFlight() =
        runTest {
            val source = FakeRoomRegistrySource().apply { createGate = CompletableDeferred() }
            val state = state(source)
            state.startCreate()
            state.name = "Lobby"
            state.kind = "LOBBY"
            state.description = ""

            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.areaCreates.size, "um clique, uma requisição")

            source.createGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.areaCreates.size)
            assertNull(source.areaCreates.single().description, "opcional vazio vai nulo, nunca \"\"")
            assertEquals(2, source.areaReads, "depois do sucesso a lista é relida")
            assertFalse(state.formOpen)
        }

    @Test
    fun editSendsTheReadEtagAndShowsTheNewVersion() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.areas.first())
            runCurrent()
            assertEquals("Piscina", state.name)
            assertEquals("POOL", state.kind)

            state.description = "Aquecida"
            state.save()
            runCurrent()
            val (id, input, etag) = source.areaUpdates.single()
            assertEquals(AREA_1, id)
            assertEquals("\"a1\"", etag)
            assertEquals("POOL", input.kind, "o tipo lido vai igual")
            assertEquals("Aquecida", input.description)
            assertEquals("Aquecida", state.description)

            state.name = "Piscina coberta"
            state.save()
            runCurrent()
            assertEquals("\"u1\"", source.areaUpdates.last().third)
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.areas.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            state.save()
            runCurrent()
            assertEquals(1, source.areaUpdates.size)

            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen)
        }

    @Test
    fun duplicateMarksTheField() =
        runTest {
            val error = ApiError.Problem(409, "AREA_NAME_ALREADY_IN_USE", null, emptyList())
            val source = FakeRoomRegistrySource().apply { failWith = error }
            val state = state(source)
            state.startCreate()
            state.name = "Piscina"
            state.kind = "POOL"
            state.save()
            runCurrent()

            assertEquals("Já existe uma área com este nome.", state.fieldErrors["name"])
            assertTrue(state.formOpen)
            assertEquals("Piscina", state.name)
        }

    @Test
    fun invalidCodeOrLengthIsALocalError() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.name = "x".repeat(81)
            state.kind = "POOL"
            state.description = "y".repeat(501)
            state.save()
            runCurrent()

            assertTrue("name" in state.fieldErrors)
            assertTrue("description" in state.fieldErrors)
            assertEquals(0, source.areaCreates.size)

            state.name = "Ok"
            state.description = ""
            state.kind = null
            state.save()
            runCurrent()
            assertTrue("kind" in state.fieldErrors, "o tipo é obrigatório")
            assertEquals(0, source.areaCreates.size)

            state.kind = "POOL"
            state.name = "x".repeat(80)
            state.save()
            runCurrent()
            assertEquals(1, source.areaCreates.size, "80 caracteres passam")
        }

    @Test
    fun areaKindIsShownByLabelAndUnknownIsPreserved() {
        assertEquals("Recepção/Lobby", areaKindLabel("LOBBY"))
        assertEquals("Piscina", areaKindLabel("POOL"))
        assertEquals("Cozinha", areaKindLabel("KITCHEN"))
        assertEquals("Salão", areaKindLabel("HALL"))
        assertEquals("Corredor", areaKindLabel("CORRIDOR"))
        assertEquals("Outra", areaKindLabel("OTHER"))
        assertEquals("Outro (SAUNA)", areaKindLabel("SAUNA"))
        assertEquals(listOf("LOBBY", "POOL", "KITCHEN", "HALL", "CORRIDOR", "OTHER"), AREA_KINDS)
    }

    @Test
    fun editingKeepsTheReadKindWhenTheScreenDoesNotChangeIt() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.areas.last())
            runCurrent()
            state.name = "Cozinha geral"
            state.save()
            runCurrent()
            assertEquals(
                "KITCHEN",
                source.areaUpdates
                    .single()
                    .second.kind,
            )
        }

    @Test
    fun deactivateAndReactivateAskConfirmationAndReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            val pool = source.areas.first()

            state.askToggle(pool)
            assertTrue(source.toggles.isEmpty())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$AREA_1"), source.toggles)
            assertEquals(2, source.areaReads)
            assertEquals(listOf("Cozinha"), state.visible.map { it.name })

            state.showInactive = true
            state.askToggle(state.visible.first { !it.active })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$AREA_1", source.toggles.last())
            assertEquals(3, source.areaReads)
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source, setOf(ROOMS_REGISTRY_READ))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
            state.edit(source.areas.first())
            state.askToggle(source.areas.first())
            state.confirmToggle()
            runCurrent()
            assertFalse(state.formOpen)
            assertNull(state.pendingToggle)
            assertEquals(0, source.areaOneReads.size + source.areaCreates.size + source.toggles.size)
        }
}
