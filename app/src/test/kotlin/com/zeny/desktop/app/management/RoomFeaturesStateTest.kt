package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoomFeaturesStateTest {
    private val manage = setOf(ROOMS_REGISTRY_READ, ROOMS_REGISTRY_MANAGE)

    private fun TestScope.state(
        source: FakeRoomRegistrySource,
        permissions: Set<String> = manage,
    ) = RoomFeaturesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun duplicate() = ApiError.Problem(409, "ROOM_FEATURE_CODE_ALREADY_IN_USE", null, emptyList())

    @Test
    fun listShowsActiveByDefaultAndInactiveOnDemand() =
        runTest {
            val source = FakeRoomRegistrySource()
            source.features += featureResponse(FEATURE_3, "VELHA", "Vista antiga", active = false)
            val state = state(source)

            assertEquals(listOf("Vista", "Acessível"), state.visible.map { it.name })
            state.showInactive = true
            assertEquals(listOf("Vista", "Acessível", "Vista antiga"), state.visible.map { it.name })
            assertEquals(1, source.featureReads, "uma leitura traz ativos e inativos")
        }

    @Test
    fun createIsSentOncePerClickWhileInFlight() =
        runTest {
            val source = FakeRoomRegistrySource().apply { createGate = CompletableDeferred() }
            val state = state(source)
            state.startCreate()
            state.code = "WIFI"
            state.name = "Wi-Fi"

            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.featureCreates.size, "um clique, uma requisição")
            assertTrue(state.saving)

            source.createGate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.featureCreates.size)
            assertEquals("WIFI", source.featureCreates.single().code)
            assertEquals(2, source.featureReads, "depois do sucesso a lista é relida")
            assertFalse(state.formOpen)
            assertFalse(state.saving)
            assertTrue(state.visible.any { it.code == "WIFI" })
        }

    @Test
    fun editSendsTheReadEtagAndShowsTheNewVersion() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.features.first())
            runCurrent()
            assertEquals("VISTA", state.code)
            assertEquals("Vista", state.name)

            state.name = "Vista para o lago"
            state.save()
            runCurrent()
            val (id, input, etag) = source.featureUpdates.single()
            assertEquals(FEATURE_1, id)
            assertEquals("\"f1\"", etag, "o ETag da leitura vai no If-Match")
            assertEquals("Vista para o lago", input.name)
            assertEquals("Vista para o lago", state.name)
            assertTrue(state.formOpen, "a edição continua aberta com a nova versão")

            state.name = "Vista para a serra"
            state.save()
            runCurrent()
            assertEquals("\"u1\"", source.featureUpdates.last().third, "o ETag da resposta é a nova versão")
        }

    @Test
    fun preconditionFailedOffersReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.edit(source.features.first())
            runCurrent()
            source.failWith = ApiError.PreconditionFailed(null)
            state.name = "Outro nome"
            state.save()
            runCurrent()

            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            state.save()
            runCurrent()
            assertEquals(1, source.featureUpdates.size, "nada é regravado sozinho")

            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertFalse(state.formOpen, "recarregar descarta a edição")
            assertEquals(2, source.featureReads)
            assertEquals(1, source.featureUpdates.size)
        }

    @Test
    fun duplicateMarksTheField() =
        runTest {
            val source = FakeRoomRegistrySource().apply { failWith = duplicate() }
            val state = state(source)
            state.startCreate()
            state.code = "VISTA"
            state.name = "Outra vista"
            state.save()
            runCurrent()

            assertEquals("Já existe uma característica de UH com este código.", state.fieldErrors["code"])
            assertTrue(state.formOpen)
            assertEquals("VISTA", state.code)
            assertEquals("Outra vista", state.name)
            assertFalse(state.saving)
        }

    @Test
    fun serverFieldErrorsMarkTheNamedField() =
        runTest {
            val error =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(FieldError("name", "SIZE", "Nome longo")),
                )
            val source = FakeRoomRegistrySource().apply { failWith = error }
            val state = state(source)
            state.startCreate()
            state.code = "WIFI"
            state.name = "Wi-Fi"
            state.save()
            runCurrent()

            assertEquals("Nome longo", state.fieldErrors["name"])
            assertTrue(state.formOpen)
        }

    @Test
    fun invalidCodeOrLengthIsALocalError() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.code = "com espaço"
            state.name = "x".repeat(81)
            state.save()
            runCurrent()

            assertTrue("code" in state.fieldErrors)
            assertTrue("name" in state.fieldErrors)
            assertFalse(state.fieldErrors.values.any { "espaço" in it || "xxx" in it }, "sem o valor digitado")
            assertEquals(0, source.featureCreates.size)

            state.code = "WIFI"
            state.name = "  "
            state.save()
            runCurrent()
            assertTrue("name" in state.fieldErrors)
            assertNull(state.fieldErrors["code"])
            assertEquals(0, source.featureCreates.size)
        }

    @Test
    fun deactivateAndReactivateAskConfirmationAndReload() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            val vista = source.features.first()

            state.askToggle(vista)
            assertEquals(vista, state.pendingToggle)
            assertTrue(source.toggles.isEmpty(), "nada sai antes de confirmar")
            state.cancelToggle()
            assertNull(state.pendingToggle)
            assertTrue(source.toggles.isEmpty())

            state.askToggle(vista)
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$FEATURE_1"), source.toggles)
            assertEquals(2, source.featureReads)
            assertNull(state.pendingToggle)
            assertEquals(listOf("Acessível"), state.visible.map { it.name })

            state.showInactive = true
            state.askToggle(state.visible.first { !it.active })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$FEATURE_1", source.toggles.last())
            assertEquals(3, source.featureReads)
        }

    @Test
    fun readOnlyWithoutManagePermission() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source, setOf(ROOMS_REGISTRY_READ))
            assertFalse(state.canManage)

            state.startCreate()
            assertFalse(state.formOpen)
            state.edit(source.features.first())
            runCurrent()
            assertFalse(state.formOpen)
            state.askToggle(source.features.first())
            state.confirmToggle()
            runCurrent()
            assertNull(state.pendingToggle)
            assertEquals(0, source.featureOneReads.size + source.featureCreates.size + source.toggles.size)
        }

    @Test
    fun readFailureOffersRetry() =
        runTest {
            val source = FakeRoomRegistrySource().apply { failWith = null }
            val state = RoomFeaturesState(FailingList(source), backgroundScope, manage).also { runCurrent() }
            assertEquals(ApiError.Unexpected(500).userMessage, state.error?.userMessage)
            assertTrue(state.visible.isEmpty())
        }

    @Test
    fun openingACreateFormDiscardsAnEditReadStillInFlight() =
        runTest {
            val source = FakeRoomRegistrySource().apply { oneGate = CompletableDeferred() }
            val state = state(source)
            state.edit(source.features.first())
            runCurrent()
            state.startCreate()
            source.oneGate?.complete(Unit)
            runCurrent()

            assertEquals("", state.code, "a leitura atrasada não preenche o formulário de criação")
            state.code = "WIFI"
            state.name = "Wi-Fi"
            state.save()
            runCurrent()
            assertEquals(1, source.featureCreates.size)
            assertEquals(0, source.featureUpdates.size, "nunca um PUT no registro que ficou para trás")
        }

    @Test
    fun rereadFailureAfterASavedWriteKeepsTheListAndShowsBothMessages() =
        runTest {
            val source = FakeRoomRegistrySource()
            val state = state(source)
            state.startCreate()
            state.code = "WIFI"
            state.name = "Wi-Fi"
            source.featuresFail = ApiError.Unexpected(500)
            state.save()
            runCurrent()

            assertEquals(2, state.items.size, "a lista anterior fica")
            assertNull(state.error, "a aba não vira tela de erro")
            val message = state.message.orEmpty()
            assertTrue(RoomRegistryText.FEATURE_CREATED in message, message)
            assertTrue(ApiError.Unexpected(500).userMessage in message, message)
        }

    private class FailingList(
        private val delegate: FakeRoomRegistrySource,
    ) : RoomRegistrySource by delegate {
        override suspend fun features() = throw ApiError.Unexpected(500)
    }
}
