package com.zeny.desktop.app.notifications

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PreferenceChange
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val MANDATORY = 0
private const val ROOM_RELEASED = 1
private const val TASK_ASSIGNED = 2

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationPreferencesStateTest {
    private fun catalog() = FakeNotificationsSource().apply { preferences = CATALOG_PREFERENCES }

    private fun TestScope.opened(source: FakeNotificationsSource) =
        NotificationPreferencesState(source, backgroundScope).also {
            it.open()
            runCurrent()
        }

    private fun NotificationPreferencesState.channels() = rows.map { it.inApp to it.push }

    private fun NotificationPreferencesState.channels(index: Int) = rows[index].let { it.inApp to it.push }

    private fun problem(
        status: Int,
        code: String,
    ) = ApiError.Problem(status, code, "detalhe do servidor", emptyList())

    @Test
    fun listsEveryTypeWithItsDescription() =
        runTest {
            val source = catalog()
            val state = NotificationPreferencesState(source, backgroundScope)
            assertFalse(state.visible)

            state.open()
            assertTrue(state.visible)
            assertTrue(state.loading)
            runCurrent()

            assertFalse(state.loading)
            assertEquals(1, source.preferencesCalls)
            assertEquals(
                listOf("Falha de integração", "UH liberada", "Tarefa atribuída a você"),
                state.rows.map { it.description },
                "todos os tipos, na ordem do servidor",
            )
            assertEquals(listOf(true to true, true to true, true to false), state.channels())
            assertNull(state.message)
            assertTrue(state.canSave)
        }

    @Test
    fun mandatoryKeepsThePanelOn() =
        runTest {
            val state = opened(catalog())
            val mandatory = state.rows[MANDATORY]
            assertTrue(mandatory.mandatory)
            assertTrue(mandatory.inApp)
            assertFalse(mandatory.inAppEditable, "\"No painel\" desabilitado no obrigatório")
            assertTrue(mandatory.pushEditable, "o push do obrigatório é escolha do usuário")
            assertTrue(state.rows[ROOM_RELEASED].inAppEditable)
            assertFalse(state.rows[ROOM_RELEASED].mandatory)

            state.setInApp(MANDATORY, false)
            assertTrue(state.rows[MANDATORY].inApp, "o painel do obrigatório fica ligado")

            state.setPush(MANDATORY, false)
            assertEquals(true to false, state.channels(MANDATORY))
        }

    @Test
    fun pushNeedsThePanel() =
        runTest {
            val state = opened(catalog())

            state.setInApp(ROOM_RELEASED, false)
            assertEquals(false to false, state.channels(ROOM_RELEASED), "desligar o painel desliga o push")
            assertFalse(state.rows[ROOM_RELEASED].pushEditable)

            state.setPush(ROOM_RELEASED, true)
            assertEquals(false to false, state.channels(ROOM_RELEASED), "push só com o painel ligado")

            state.setInApp(ROOM_RELEASED, true)
            assertEquals(true to false, state.channels(ROOM_RELEASED), "ligar o painel não liga o push")
            assertTrue(state.rows[ROOM_RELEASED].pushEditable)
            state.setPush(ROOM_RELEASED, true)
            assertEquals(true to true, state.channels(ROOM_RELEASED))
        }

    @Test
    fun saveSendsOnlyTheChangedTypes() =
        runTest {
            val source = catalog()
            val state = opened(source)

            // Muda e volta: esse tipo não foi mudado.
            state.setPush(ROOM_RELEASED, false)
            state.setPush(ROOM_RELEASED, true)
            state.setPush(TASK_ASSIGNED, true)
            state.setPush(MANDATORY, false)
            state.save()
            runCurrent()

            assertEquals(
                listOf(
                    listOf(
                        PreferenceChange("notifications.integration-failure", inApp = true, push = false),
                        PreferenceChange("notifications.task-assigned", inApp = true, push = true),
                    ),
                ),
                source.updateCalls,
            )
            assertFalse(state.visible, "o diálogo fecha depois de gravar")
            assertFalse(state.saving)
            assertNull(state.message)

            state.open()
            runCurrent()
            state.save()
            runCurrent()
            assertEquals(1, source.updateCalls.size, "nada mudado, nada enviado")
            assertFalse(state.visible)
        }

    @Test
    fun savedPreferencesComeBackOnReopen() =
        runTest {
            val source = catalog()
            val state = opened(source)
            state.setInApp(ROOM_RELEASED, false)
            state.save()
            runCurrent()
            assertFalse(state.visible)

            state.open()
            runCurrent()

            assertEquals(2, source.preferencesCalls, "reabrir lê do servidor")
            assertEquals(listOf(true to true, false to false, true to false), state.channels())

            // Uma mudança feita por fora (outro aparelho) também aparece ao reabrir.
            state.cancel()
            assertFalse(state.visible)
            source.preferences = source.preferences.map { it.copy(push = false) }
            state.open()
            runCurrent()
            assertEquals(listOf(true to false, false to false, true to false), state.channels())
        }

    @Test
    fun invalidPreferencesAreRefusedLocallyAndByTheServer() =
        runTest {
            val source = catalog()
            val state = opened(source)

            // Recusado no diálogo, antes da rede: o painel do obrigatório e o push sem painel.
            state.setInApp(MANDATORY, false)
            state.setInApp(TASK_ASSIGNED, false)
            state.setPush(TASK_ASSIGNED, true)
            assertEquals(listOf(true to true, true to true, false to false), state.channels())
            state.save()
            runCurrent()
            assertEquals(
                listOf(listOf(PreferenceChange("notifications.task-assigned", inApp = false, push = false))),
                source.updateCalls,
                "só o que o diálogo aceitou vai à rede",
            )

            val refusals =
                listOf(
                    problem(422, "NOTIFICATION_TYPE_MANDATORY") to
                        "Este tipo de notificação é obrigatório e não pode ser desligado.",
                    problem(400, "NOTIFICATION_PREFERENCE_INVALID") to "A preferência de notificação é inválida.",
                    problem(400, "UNKNOWN_NOTIFICATION_TYPE") to "O tipo de notificação informado não existe.",
                )
            for ((error, text) in refusals) {
                state.open()
                runCurrent()
                source.updateError = error
                state.setPush(ROOM_RELEASED, false)
                val reads = source.preferencesCalls
                state.save()
                runCurrent()

                assertEquals(text, state.message, "a mensagem do catálogo, não o detalhe cru")
                assertTrue(state.visible, "a recusa deixa o diálogo aberto")
                assertFalse(state.saving)
                assertFalse(state.rows[ROOM_RELEASED].push, "a escolha fica na tela")
                assertEquals(reads, source.preferencesCalls, "a recusa definitiva não relê")
                state.cancel()
                assertNull(state.message)
            }
        }

    @Test
    fun unknownSaveResultWarnsAndRereads() =
        runTest {
            val source = catalog()
            val state = opened(source)
            source.updateError = networkError()

            state.setPush(ROOM_RELEASED, false)
            state.save()
            runCurrent()

            assertEquals("Não foi possível confirmar as preferências.", state.message)
            assertTrue(state.visible)
            assertFalse(state.saving)
            assertEquals(2, source.preferencesCalls, "o resultado desconhecido relê")
            assertTrue(state.rows[ROOM_RELEASED].push, "a tela mostra o que o servidor tem")

            // A releitura que falha mantém o aviso.
            source.preferencesError = networkError()
            state.setPush(ROOM_RELEASED, false)
            state.save()
            runCurrent()
            assertEquals("Não foi possível confirmar as preferências.", state.message)
            assertFalse(state.saving)
        }

    @Test
    fun noDoubleSubmitWhileSaving() =
        runTest {
            val source = catalog()
            val state = opened(source)
            source.holdUpdate = true

            state.setPush(ROOM_RELEASED, false)
            state.save()
            runCurrent()
            assertTrue(state.saving)
            assertFalse(state.canSave)

            state.save()
            state.setPush(TASK_ASSIGNED, true)
            state.cancel()
            runCurrent()
            assertEquals(1, source.updateCalls.size, "sem envio duplo")
            assertFalse(state.rows[TASK_ASSIGNED].push, "nada muda enquanto grava")
            assertTrue(state.visible, "nem fecha")

            source.heldUpdate.removeAt(0).complete(Unit)
            runCurrent()
            assertFalse(state.saving)
            assertFalse(state.visible)
        }

    @Test
    fun readFailureShowsTheMessageAndCloseStopsEverything() =
        runTest {
            val source = catalog()
            source.preferencesError = networkError()
            val state = opened(source)

            assertEquals("Não foi possível falar com o servidor. Confira o endereço e a rede.", state.message)
            assertTrue(state.rows.isEmpty())
            assertFalse(state.loading)
            assertFalse(state.canSave)

            source.preferencesError = null
            state.open()
            runCurrent()
            assertNull(state.message)
            assertEquals(3, state.rows.size)

            state.close()
            assertFalse(state.visible)
            val reads = source.preferencesCalls
            state.open()
            runCurrent()
            assertFalse(state.visible, "fechado, não abre de novo")
            assertEquals(reads, source.preferencesCalls)
        }
}
