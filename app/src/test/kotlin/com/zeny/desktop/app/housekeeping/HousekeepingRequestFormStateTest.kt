package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CleaningType
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A tarefa avulsa da aba "Tarefas": quem pede, as opções, o envio único, as recusas e o resultado desconhecido. */
@OptIn(ExperimentalCoroutinesApi::class)
class HousekeepingRequestFormStateTest {
    private val source = FakeHousekeepingTasksSource()
    private val created = mutableListOf<HousekeepingTask>()
    private var unknownOutcomes = 0

    /** A Recepcionista do seed: lê e pede as tarefas, lê os tipos (perfil de demo), as áreas e as UHs. */
    private val receptionist = setOf(TASKS_READ, TASKS_REQUEST, CONFIG_READ, REGISTRY_READ, STATUS_READ)

    private fun TestScope.form(permissions: Set<String> = receptionist): HousekeepingRequestFormState =
        HousekeepingRequestFormState(source, backgroundScope, permissions, { created += it }) { unknownOutcomes++ }
            .also { runCurrent() }

    private fun TestScope.opened(permissions: Set<String> = receptionist): HousekeepingRequestFormState =
        form(permissions).also {
            it.open(day(27))
            runCurrent()
        }

    @Test
    fun requestNeedsTheCleaningTypesRead() =
        runTest {
            val withoutTypes = form(setOf(TASKS_READ, TASKS_REQUEST, REGISTRY_READ, STATUS_READ))
            assertFalse(withoutTypes.offered)
            assertFalse(withoutTypes.offeredOn(day(27)))
            assertEquals(
                "Para pedir uma tarefa avulsa, o seu perfil precisa ler os tipos de limpeza.",
                withoutTypes.notice,
            )
            withoutTypes.open(day(27))
            runCurrent()
            assertFalse(withoutTypes.visible)

            val withoutRequest = form(setOf(TASKS_READ, CONFIG_READ, REGISTRY_READ, STATUS_READ))
            assertFalse(withoutRequest.offered)
            assertNull(withoutRequest.notice, "sem pedir, nem botão nem aviso")
            withoutRequest.open(day(27))
            runCurrent()
            assertFalse(withoutRequest.visible)

            assertEquals(0, source.typesRequests)
            assertEquals(0, source.businessDayRequests)
            assertTrue(source.requests.isEmpty())
        }

    @Test
    fun formOffersActiveTypesAndRoomsOrAreas() =
        runTest {
            source.cleaningTypes =
                listOf(
                    CleaningType(TOUCH_UP_TYPE, "Retoque", "TOUCH_UP", true),
                    CleaningType(OLD_TYPE, "Abertura de cama", "TURNDOWN", false),
                    CleaningType(CHECKOUT_TYPE, "Limpeza de saída", "CHECKOUT", true),
                )
            source.areas =
                listOf(
                    CommonArea(POOL, "Piscina", true),
                    CommonArea(CLOSED_AREA, "Academia", false),
                    CommonArea(LOBBY, "Lobby", true),
                )
            source.rooms = mapOf(ROOM_205 to "205", ROOM_101 to "101")
            val form = form()

            assertTrue(form.offered)
            assertNull(form.notice)
            assertTrue(form.offeredOn(day(27)), "a data operacional")
            assertTrue(form.offeredOn(afterToday(30)), "até +30")
            assertFalse(form.offeredOn(day(26)), "antes da data operacional")
            assertFalse(form.offeredOn(afterToday(31)), "depois de +30")
            assertFalse(form.offeredOn(null))

            form.open(day(27))
            runCurrent()
            assertTrue(form.visible)
            assertEquals(day(27), form.date)
            assertEquals(listOf("Limpeza de saída", "Retoque"), form.types.map { it.label }, "só ativos, por nome")
            assertEquals(listOf("UH 101", "UH 205"), form.rooms.map { it.label })
            assertEquals(listOf("Lobby", "Piscina"), form.areas.map { it.label }, "só ativas, por nome")
            assertEquals("Não escreva dado do hóspede (nome, documento, contato).", HousekeepingText.NOTES_WARNING)
            assertFalse(form.canSubmit, "sem tipo nem local")

            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            assertTrue(form.canSubmit)
            form.chooseArea(LOBBY)
            assertNull(form.roomId, "um local só")
            assertEquals(LOBBY, form.areaId)
            form.chooseRoom(ROOM_205)
            assertNull(form.areaId)

            // Sem rooms.status.read, nenhuma lista de UHs; sem rooms.registry.read, nenhuma de áreas.
            val onlyAreas = opened(setOf(TASKS_READ, TASKS_REQUEST, CONFIG_READ, REGISTRY_READ))
            assertTrue(onlyAreas.rooms.isEmpty())
            assertEquals(2, onlyAreas.areas.size)
            val onlyRooms = opened(setOf(TASKS_READ, TASKS_REQUEST, CONFIG_READ, STATUS_READ))
            assertTrue(onlyRooms.areas.isEmpty())
            assertEquals(2, onlyRooms.rooms.size)
            assertEquals(2, source.areasRequests)
            assertEquals(2, source.roomsRequests)
        }

    @Test
    fun businessDateFailureShowsTheErrorAndARetryOffersTheButton() =
        runTest {
            source.businessDayFailure = ApiError.Network(IOException("fora"))
            val form = form()
            assertFalse(form.offeredOn(day(27)), "sem a data operacional, sem botão")
            assertEquals("Não foi possível ler a data operacional para a tarefa avulsa.", form.businessDateError)

            source.businessDayFailure = null
            form.reloadBusinessDate()
            runCurrent()
            assertTrue(form.offeredOn(day(27)))
            assertNull(form.businessDateError)

            val reads = source.businessDayRequests
            form.reloadBusinessDate()
            runCurrent()
            assertEquals(reads, source.businessDayRequests, "com a data já lida, não relê")
        }

    @Test
    fun withoutTheOfferTheBusinessDateIsNeverRead() =
        runTest {
            val form = form(setOf(TASKS_READ, TASKS_REQUEST))
            form.reloadBusinessDate()
            runCurrent()
            assertEquals(0, source.businessDayRequests)
            assertNull(form.businessDateError)
        }

    @Test
    fun outsideTheWindowTheFormDoesNotOpen() =
        runTest {
            val form = form()
            form.open(day(26))
            runCurrent()
            assertFalse(form.visible)
            assertEquals(0, source.typesRequests)
        }

    @Test
    fun submitSendsTheChoiceWithTheTabDate() =
        runTest {
            val form = opened()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseArea(LOBBY)
            form.notes = "  Toalhas extras  "
            form.submit()
            runCurrent()

            val sent = source.requests.single()
            assertEquals(CHECKOUT_TYPE, sent.cleaningTypeId)
            assertNull(sent.roomId)
            assertEquals(LOBBY, sent.areaId)
            assertEquals(day(27), sent.date)
            assertEquals("Toalhas extras", sent.notes)
            assertFalse(form.visible, "fecha ao criar")
            assertEquals(listOf(REQUESTED), created.map { it.id })

            val blank = opened()
            blank.chooseType(CHECKOUT_TYPE)
            blank.chooseRoom(ROOM_101)
            blank.notes = "   "
            blank.submit()
            runCurrent()
            assertNull(source.requests.last().notes, "notas vazias não vão")
        }

    @Test
    fun longNotesAreRefusedBeforeSending() =
        runTest {
            val form = opened()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.notes = "x".repeat(501)
            form.submit()
            runCurrent()

            assertTrue(source.requests.isEmpty())
            assertEquals("As observações passam de 500 caracteres.", form.error)
            assertTrue(form.visible)
        }

    @Test
    fun requestAppearsInTheListAtOnce() =
        runTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
            val tasks = HousekeepingTasksState(source, backgroundScope, receptionist).also { runCurrent() }
            val form =
                HousekeepingRequestFormState(source, backgroundScope, receptionist, tasks::add, tasks::refresh)
                    .also { runCurrent() }
            val readsBefore = source.listRequests.size

            form.open(assertNotNull(tasks.date))
            runCurrent()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.submit()
            runCurrent()

            val lines = assertNotNull(tasks.tasks)
            assertEquals(listOf(REQUESTED, TASK_A), lines.map { it.id }, "a avulsa entra sem esperar o tópico")
            assertEquals(readsBefore, source.listRequests.size, "sem reler a lista")
        }

    @Test
    fun alreadyExistsShowsTheCatalogMessage() =
        runTest {
            source.requestFailure =
                ApiError.Problem(409, "HOUSEKEEPING_TASK_ALREADY_EXISTS", "detalhe do servidor", emptyList())
            val form = opened()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.submit()
            runCurrent()

            assertEquals("Já existe uma tarefa igual para este local e esta data.", form.error)
            assertTrue(form.visible)
            assertFalse(form.sending)
            assertTrue(created.isEmpty())
            assertEquals(0, unknownOutcomes, "a recusa é conhecida: não relê")
            assertEquals(1, source.requests.size)
        }

    @Test
    fun unknownOutcomeRereadsWithoutResending() =
        runTest {
            source.pages[day(27) to null] = Page(listOf(hkTask(TASK_A)), null)
            val tasks = HousekeepingTasksState(source, backgroundScope, receptionist).also { runCurrent() }
            val form =
                HousekeepingRequestFormState(source, backgroundScope, receptionist, tasks::add, tasks::refresh)
                    .also { runCurrent() }
            source.requestFailure = ApiError.Network(IOException("caiu no meio"))
            val readsBefore = source.listRequests.size

            form.open(day(27))
            runCurrent()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.submit()
            runCurrent()

            assertEquals("Não foi possível confirmar o pedido. Atualize a lista antes de pedir de novo.", form.error)
            assertEquals(1, source.requests.size, "nenhum segundo POST")
            assertEquals(readsBefore + 1, source.listRequests.size, "a lista foi relida")
            assertFalse(form.sending)
        }

    @Test
    fun serverErrorAndEndedSessionAreUnknownOutcomes() =
        runTest {
            // Sem Idempotency-Key, um 5xx com corpo ou a sessão que caiu no meio não dizem se a tarefa foi criada.
            listOf(
                ApiError.Problem(500, "INTERNAL_ERROR", "detalhe do servidor", emptyList()),
                ApiError.SessionEnded("SESSION_EXPIRED"),
            ).forEach { failure ->
                source.requestFailure = failure
                val before = unknownOutcomes
                val form = opened()
                form.chooseType(CHECKOUT_TYPE)
                form.chooseRoom(ROOM_101)
                form.submit()
                runCurrent()

                assertEquals(HousekeepingText.UNKNOWN_OUTCOME, form.error, failure::class.simpleName)
                assertEquals(before + 1, unknownOutcomes)
            }
            assertEquals(2, source.requests.size, "nenhum reenvio")
        }

    @Test
    fun doubleClickRequestsOnce() =
        runTest {
            val held = CompletableDeferred<Unit>()
            source.heldRequests += held
            val form = opened()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)

            form.submit()
            form.submit()
            runCurrent()
            assertTrue(form.sending)
            assertFalse(form.canSubmit, "o botão fica desabilitado em voo")
            form.cancel()
            assertTrue(form.visible, "não cancela com o pedido em voo")
            form.submit()
            runCurrent()
            held.complete(Unit)
            runCurrent()

            assertEquals(1, source.requests.size)
            assertEquals(1, created.size)
        }

    @Test
    fun cancelClosesWithoutSending() =
        runTest {
            val form = opened()
            form.chooseType(CHECKOUT_TYPE)
            form.chooseRoom(ROOM_101)
            form.cancel()

            assertFalse(form.visible)
            assertTrue(source.requests.isEmpty())
        }

    @Test
    fun optionsFailureShowsTheMessage() =
        runTest {
            source.namesFailure = ApiError.Network(IOException("fora"))
            val form = opened()

            assertTrue(form.visible)
            assertEquals("Não foi possível falar com o servidor. Confira o endereço e a rede.", form.error)
            assertFalse(form.loading)
            assertFalse(form.canSubmit)
        }

    @Test
    fun toStringHidesTheNotes() =
        runTest {
            val form = opened()
            form.notes = NOTES

            assertFalse("SIGILO" in form.toString(), form.toString())
        }
}

/** A data operacional dos testes (27/11) mais [days] dias. */
private fun afterToday(days: Long) = BusinessDate(day(27).value.plusDays(days))
