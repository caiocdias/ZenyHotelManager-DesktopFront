package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.checklists.FakePhotoPort
import com.zeny.desktop.app.checklists.detail
import com.zeny.desktop.app.checklists.execution
import com.zeny.desktop.app.checklists.item
import com.zeny.desktop.app.checklists.versionOf
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.RefusalReason
import com.zeny.desktop.sdk.model.ChecklistItemDto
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

/** As ações do detalhe da tarefa: execução, conclusão com checklist, recusa, inspeção e as regras de versão. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por regra das ações e da inspeção
class HousekeepingExecutionStateTest {
    private val assigned = hkTask(status = "ASSIGNED", employee = HOUSEKEEPER, notes = NOTES, version = 3)
    private val source = FakeHousekeepingExecutionSource(assigned)
    private val photos = FakePhotoPort()
    private val inspections = OpenInspections()
    private val written = mutableListOf<HousekeepingTask>()

    private val taskChecklist =
        detail(
            execution(1),
            versionOf(
                item("bed", ChecklistItemDto.Type.CHECK, required = true),
                item("towels", ChecklistItemDto.Type.QUANTITY, unit = "un"),
            ),
        )
    private val inspectionChecklist =
        detail(
            execution(2),
            versionOf(
                item("bed", ChecklistItemDto.Type.CHECK, required = true),
                item("minibar", ChecklistItemDto.Type.CHECK),
            ),
        )

    private fun TestScope.state(
        task: HousekeepingTask = source.current,
        permissions: Set<String> = EXECUTOR,
    ): HousekeepingExecutionState =
        HousekeepingExecutionState(source, backgroundScope, permissions, task, photos, inspections) { written += it }
            .also { runCurrent() }

    @Test
    fun actionsFollowTheStatus() =
        runTest {
            val cases =
                mapOf(
                    "ASSIGNED" to listOf(ExecutionAction.START, ExecutionAction.REFUSE),
                    "REJECTED" to listOf(ExecutionAction.START),
                    "IN_PROGRESS" to listOf(ExecutionAction.PAUSE, ExecutionAction.COMPLETE),
                    "PAUSED" to listOf(ExecutionAction.RESUME),
                    "REFUSED" to listOf(ExecutionAction.RETRY),
                    "AWAITING_INSPECTION" to listOf(ExecutionAction.START_INSPECTION),
                    "DONE" to emptyList(),
                    "PENDING" to emptyList(),
                    "BLOCKED" to emptyList(),
                )
            for ((status, actions) in cases) {
                assertEquals(actions, state(assigned.copy(status = status)).actions, status)
            }
            val receptionist = state(assigned, GOVERNESS)
            assertEquals(emptyList(), receptionist.actions)
            val inspectorOnly = state(assigned.copy(status = "AWAITING_INSPECTION"), GOVERNESS + INSPECT)
            assertEquals(emptyList(), inspectorOnly.actions)
            assertEquals(HousekeepingText.INSPECT_NEEDS_CHECKLIST, inspectorOnly.permissionNotice)
        }

    @Test
    fun startOnlyUntilTheBusinessDate() =
        runTest {
            val future = state(assigned.copy(date = day(28)))
            assertEquals(listOf(ExecutionAction.REFUSE), future.actions)
        }

    @Test
    fun startPauseResumeComplete() =
        runTest {
            source.checklists[TASK_EXECUTION] = taskChecklist
            val state = state()

            state.start()
            runCurrent()
            assertEquals("IN_PROGRESS", state.task.status)
            assertEquals(4L, state.task.version)
            assertEquals(TASK_EXECUTION, state.task.checklistExecutionId)

            state.pause()
            runCurrent()
            assertEquals("PAUSED", state.task.status)
            state.resume()
            runCurrent()
            assertEquals("IN_PROGRESS", state.task.status)

            state.beginComplete()
            runCurrent()
            val form = assertNotNull(state.completion)
            val checklist = assertNotNull(form.checklist)
            checklist.setCheck("bed", ChecklistCheck.OK)
            checklist.setInput("towels", "2")
            state.setOccupancy(FoundOccupancy.VACANT)
            state.submitComplete()
            runCurrent()

            assertEquals("AWAITING_INSPECTION", state.task.status)
            assertNull(state.completion)
            val sent = assertNotNull(source.lastCompletion)
            assertEquals(listOf("bed", "towels"), sent.answers?.map { it.itemKey })
            assertEquals(FoundOccupancy.VACANT, sent.foundOccupancy)
            assertNull(sent.foundGuestCount)
            assertEquals(listOf(3L, 4L, 5L, 6L), source.versions)
            assertEquals(
                listOf("IN_PROGRESS", "PAUSED", "IN_PROGRESS", "AWAITING_INSPECTION"),
                written.map { it.status },
            )
        }

    @Test
    fun completionWithoutInspectionEndsDone() =
        runTest {
            source.requiresInspection = false
            val state = state(assigned.copy(status = "IN_PROGRESS"))
            source.current = state.task
            state.beginComplete()
            assertNull(assertNotNull(state.completion).checklist)
            state.submitComplete()
            runCurrent()
            assertEquals("DONE", state.task.status)
            assertNull(assertNotNull(source.lastCompletion).answers, "answers numa tarefa sem checklist")
        }

    @Test
    fun missingRequiredItemsLandOnTheItems() =
        runTest {
            source.checklists[TASK_EXECUTION] = taskChecklist
            val task = assigned.copy(status = "IN_PROGRESS", checklistExecutionId = TASK_EXECUTION)
            source.current = task
            val state = state(task)
            state.beginComplete()
            runCurrent()
            val checklist = assertNotNull(state.completion?.checklist)

            // O obrigatório do modelo é conferido antes da rede.
            state.submitComplete()
            runCurrent()
            assertNotNull(checklist.items.first { it.key == "bed" }.error)
            assertTrue(source.calls.isEmpty())

            // O servidor exige "towels" (CHECKLIST_REQUIRED_ITEMS_MISSING): o erro vai ao item, e nada muda.
            source.required = setOf("bed", "towels")
            checklist.setCheck("bed", ChecklistCheck.OK)
            state.submitComplete()
            runCurrent()
            assertEquals(listOf("complete"), source.calls)
            assertNotNull(checklist.items.first { it.key == "towels" }.error)
            assertEquals("IN_PROGRESS", state.task.status)
            assertEquals("IN_PROGRESS", source.current.status)
            assertNotNull(state.completion, "o formulário fica com as respostas")
            assertEquals(ChecklistCheck.OK, checklist.items.first { it.key == "bed" }.check)
        }

    @Test
    fun guestCountIsCheckedBeforeTheNetwork() =
        runTest {
            val task = assigned.copy(status = "IN_PROGRESS")
            source.current = task
            val state = state(task)
            state.beginComplete()
            state.setOccupancy(FoundOccupancy.OCCUPIED)
            state.setGuestCount("41")
            state.submitComplete()
            runCurrent()
            assertEquals(HousekeepingText.GUESTS_RANGE, state.completion?.occupancyError)
            assertTrue(source.calls.isEmpty())

            state.setGuestCount("2")
            state.submitComplete()
            runCurrent()
            assertEquals(2, source.lastCompletion?.foundGuestCount)
            assertEquals(FoundOccupancy.OCCUPIED, source.lastCompletion?.foundOccupancy)
        }

    @Test
    fun areaTaskSendsNoOccupancy() =
        runTest {
            val task = assigned.copy(status = "IN_PROGRESS", roomId = null, areaId = LOBBY)
            source.current = task
            val state = state(task)
            state.beginComplete()
            assertFalse(assertNotNull(state.completion).roomTask)
            state.setOccupancy(FoundOccupancy.OCCUPIED)
            state.submitComplete()
            runCurrent()
            assertNull(source.lastCompletion?.foundOccupancy)
        }

    @Test
    fun refuseAndRetry() =
        runTest {
            val state = state()
            state.openRefuse()
            assertTrue(state.refusing)
            state.refuse(RefusalReason.DO_NOT_DISTURB)
            runCurrent()
            assertEquals("REFUSED", state.task.status)
            assertEquals("DO_NOT_DISTURB", state.task.refusalReason)
            assertEquals(listOf("refuse:DO_NOT_DISTURB"), source.calls)
            assertEquals(listOf(ExecutionAction.RETRY), state.actions)

            state.retry()
            runCurrent()
            assertEquals("ASSIGNED", state.task.status)
        }

    @Test
    fun staleVersionRereadsTheTask() =
        runTest {
            val state = state()
            // Outra sessão pausou: a versão do servidor passou.
            source.current = source.current.copy(status = "IN_PROGRESS", version = 5)
            state.start()
            runCurrent()
            assertEquals(HousekeepingText.STALE_TASK, state.notice)
            assertEquals(1, source.calls.size, "não repete a ação")
            assertEquals(1, source.reads)
            assertEquals("IN_PROGRESS", state.task.status)
            assertEquals(5L, state.task.version)
        }

    @Test
    fun preconditionRequiredAlsoRereads() =
        runTest {
            val state = state()
            source.failure = ApiError.Problem(428, "PRECONDITION_REQUIRED", null, emptyList())
            state.start()
            runCurrent()
            assertEquals(HousekeepingText.STALE_TASK, state.notice)
            assertEquals(1, source.reads)
        }

    @Test
    fun transitionRefusedShowsTheCatalogAndRereads() =
        runTest {
            val state = state()
            source.current = source.current.copy(status = "PAUSED")
            state.start()
            runCurrent()
            assertEquals("Esta ação não é permitida para a situação atual da tarefa.", state.error)
            assertEquals(1, source.reads)
        }

    @Test
    fun unknownOutcomeRereadsWithoutResending() =
        runTest {
            val state = state()
            source.failure = ApiError.Network(IOException("caiu"))
            state.start()
            runCurrent()
            assertEquals(HousekeepingText.ACTION_UNCONFIRMED, state.notice)
            assertEquals(listOf("start"), source.calls)
            assertEquals(1, source.reads)
        }

    @Test
    fun writesAreDisabledInFlight() =
        runTest {
            val state = state()
            val gate = CompletableDeferred<Unit>()
            source.held = gate
            state.start()
            runCurrent()
            assertTrue(state.busy)
            state.start()
            state.openRefuse()
            assertFalse(state.refusing)
            gate.complete(Unit)
            runCurrent()
            assertFalse(state.busy)
            assertEquals(listOf("start"), source.calls)
        }

    @Test
    fun actionKeepsTheNotesOfTheLastRead() =
        runTest {
            val state = state()
            state.start()
            runCurrent()
            assertNull(written.single().notes, "a resposta não traz as observações")
            assertEquals(NOTES, state.task.notes)
        }

    @Test
    fun otherSessionChangeUpdatesTheActions() =
        runTest {
            val state = state(assigned.copy(status = "IN_PROGRESS"))
            state.beginComplete()
            state.update(assigned.copy(status = "IN_PROGRESS", version = 2))
            assertEquals(3L, state.task.version, "versão menor não regride")
            state.update(assigned.copy(status = "PAUSED", version = 4))
            assertEquals("PAUSED", state.task.status)
            assertEquals(listOf(ExecutionAction.RESUME), state.actions)
            assertNull(state.completion, "fora de IN_PROGRESS não há conclusão")
        }

    @Test
    fun checklistNeedsTheChecklistRead() =
        runTest {
            val task = assigned.copy(status = "IN_PROGRESS", checklistExecutionId = TASK_EXECUTION)
            val state = state(task, GOVERNESS + EXECUTE)
            assertEquals(listOf(ExecutionAction.PAUSE), state.actions)
            assertEquals(HousekeepingText.COMPLETE_NEEDS_CHECKLIST, state.permissionNotice)
        }

    @Test
    fun inspectionWithChecklistRejectsWithTheItems() =
        runTest {
            source.checklists[INSPECTION_EXECUTION] = inspectionChecklist
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            val state = state(awaiting)

            state.startInspection()
            runCurrent()
            val form = assertNotNull(state.inspection)
            assertEquals(INSPECTION_ID, inspections.of(TASK_A)?.id)
            assertEquals(emptyList(), state.actions, "a inspeção aberta tira \"Iniciar inspeção\"")
            val checklist = assertNotNull(form.checklist)
            checklist.setCheck("bed", ChecklistCheck.NOT_OK)
            state.beginReject()
            assertTrue(form.rejecting)
            assertEquals(setOf("bed"), form.rejected, "o item Não OK já vem marcado")

            state.toggleRejected("bed")
            state.confirmReject()
            assertEquals(HousekeepingText.REJECT_NEEDS_ITEMS, form.rejectError)
            assertEquals(listOf("inspection/start"), source.calls, "sem item, não vai à rede")

            state.toggleRejected("bed")
            state.toggleRejected("minibar")
            state.confirmReject()
            runCurrent()
            assertEquals("REJECTED", state.task.status)
            assertEquals(listOf("bed", "minibar"), state.task.rejectedItems)
            assertEquals(listOf("bed", "minibar"), written.last().rejectedItems)
            assertNull(state.inspection)
            assertNull(inspections.of(TASK_A))

            // Iniciar de novo refaz a limpeza.
            assertEquals(listOf(ExecutionAction.START), state.actions)
            state.start()
            runCurrent()
            assertEquals("IN_PROGRESS", state.task.status)
        }

    @Test
    fun inspectionApprovedCompletesTheTask() =
        runTest {
            source.checklists[INSPECTION_EXECUTION] = inspectionChecklist
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            val state = state(awaiting)
            state.startInspection()
            runCurrent()
            state.approve()
            runCurrent()
            assertTrue(source.calls.none { it.startsWith("inspection/complete") }, "obrigatório sem resposta")
            assertNotNull(
                state.inspection
                    ?.checklist
                    ?.items
                    ?.first { it.key == "bed" }
                    ?.error,
            )

            state.inspection?.checklist?.setCheck("bed", ChecklistCheck.OK)
            state.approve()
            runCurrent()
            assertEquals("DONE", state.task.status)
            val sent = assertNotNull(source.lastInspection)
            assertEquals(emptyList(), sent.rejectedItems)
            assertEquals(listOf("bed"), sent.answers?.map { it.itemKey })
        }

    @Test
    fun inspectionWithoutChecklistIsOneStep() =
        runTest {
            source.inspectionChecklist = false
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            val state = state(awaiting)
            state.startInspection()
            runCurrent()
            assertNull(assertNotNull(state.inspection).checklist)
            state.beginReject()
            runCurrent()
            assertEquals("REJECTED", state.task.status)
            assertEquals(emptyList(), source.lastInspection?.rejectedItems)
            assertNull(source.lastInspection?.answers)
        }

    @Test
    fun reopeningTheDetailResumesTheOpenInspection() =
        runTest {
            source.checklists[INSPECTION_EXECUTION] = inspectionChecklist
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            val first = state(awaiting)
            first.startInspection()
            runCurrent()
            first.close()

            val again = state(source.current)
            val form = assertNotNull(again.inspection, "retoma pelo registro da sessão")
            assertEquals(INSPECTION_ID, form.inspection.id)
            assertNotNull(form.checklist)
            assertEquals(listOf("inspection/start"), source.calls, "não abre outra inspeção")
        }

    @Test
    fun alreadyOpenElsewhereShowsTheNoticeAndNeverCompletesWithoutChecklist() =
        runTest {
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            source.openInspection =
                com.zeny.desktop.core.facade.HousekeepingInspection(
                    INSPECTION_ID,
                    TASK_A,
                    ROOM_101,
                    "IN_PROGRESS",
                    null,
                    emptyList(),
                    INSPECTION_EXECUTION,
                )
            val state = state(awaiting)
            state.startInspection()
            runCurrent()
            assertTrue(state.inspectionElsewhere)
            assertNull(state.inspection)
            assertEquals(emptyList(), state.actions)
            state.approve()
            state.beginReject()
            runCurrent()
            assertTrue(source.calls.none { it.startsWith("inspection/complete") })
        }

    @Test
    fun inspectionNeedsThePermissions() =
        runTest {
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            assertEquals(emptyList(), state(awaiting, GOVERNESS + EXECUTE + CHECKLIST_READ).actions)
        }

    @Test
    fun inspectionStaleVersionRereads() =
        runTest {
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting.copy(version = 9)
            val state = state(awaiting)
            state.startInspection()
            runCurrent()
            assertEquals(HousekeepingText.STALE_TASK, state.notice)
            assertEquals(9L, state.task.version)
            assertNull(inspections.of(TASK_A))
        }

    @Test
    fun toStringHasNoNotesNorAnswers() =
        runTest {
            val state = state()
            assertFalse(NOTES in state.toString())
            assertFalse("SIGILO" in inspections.toString())
        }

    @Test
    fun inspectionChecklistFailureRetriesWithoutReopening() =
        runTest {
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            val state = state(awaiting)
            state.startInspection()
            runCurrent()
            assertNull(state.inspection)
            assertNotNull(state.error, "o checklist da inspeção não veio")
            assertEquals(listOf(ExecutionAction.START_INSPECTION), state.actions)

            source.checklists[INSPECTION_EXECUTION] = inspectionChecklist
            state.startInspection()
            runCurrent()
            assertNotNull(state.inspection?.checklist)
            assertEquals(listOf("inspection/start"), source.calls, "não abre outra inspeção")
        }

    @Test
    fun closingWithTheInspectionStartInFlightKeepsItInTheSession() =
        runTest {
            source.checklists[INSPECTION_EXECUTION] = inspectionChecklist
            val awaiting = assigned.copy(status = "AWAITING_INSPECTION")
            source.current = awaiting
            val first = state(awaiting)
            val gate = CompletableDeferred<Unit>()
            source.held = gate
            first.startInspection()
            runCurrent()
            first.close()
            gate.complete(Unit)
            runCurrent()
            assertEquals(INSPECTION_ID, inspections.of(TASK_A)?.id, "a inspeção aberta entra no registro")
            assertEquals(4L, written.last().version, "a tarefa escrita volta à lista")

            val again = state(source.current)
            assertNotNull(again.inspection?.checklist, "reabrir retoma a inspeção")
            assertFalse(again.inspectionElsewhere)
        }

    @Test
    fun olderWrittenTaskDoesNotRegressTheActions() =
        runTest {
            val state = state()
            val gate = CompletableDeferred<Unit>()
            source.held = gate
            state.start()
            runCurrent()
            // Outra sessão já levou a tarefa adiante: o evento chega antes da resposta desta ação.
            state.update(assigned.copy(status = "PAUSED", version = 7))
            gate.complete(Unit)
            runCurrent()
            assertEquals(7L, state.task.version)
            assertEquals("PAUSED", state.task.status)
        }
}
