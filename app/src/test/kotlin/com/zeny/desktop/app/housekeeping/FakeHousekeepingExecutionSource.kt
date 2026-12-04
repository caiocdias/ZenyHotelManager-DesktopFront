package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.core.facade.ChecklistItemsMissing
import com.zeny.desktop.core.facade.HousekeepingInspection
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.InspectionCompletion
import com.zeny.desktop.core.facade.InspectionOutcome
import com.zeny.desktop.core.facade.InspectionResult
import com.zeny.desktop.core.facade.RefusalReason
import com.zeny.desktop.core.facade.TaskCompletion
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred

internal const val TASK_EXECUTION = "0190f000-0000-7000-8000-0000000c1001"
internal const val INSPECTION_EXECUTION = "0190f000-0000-7000-8000-0000000c1002"
internal const val INSPECTION_ID = "0190f000-0000-7000-8000-0000000c2001"
internal const val EXECUTE = "housekeeping.tasks.execute"
internal const val INSPECT = "housekeeping.inspections.perform"
internal const val CHECKLIST_READ = "checklists.executions.read"

/** A Governanta com a execução, a inspeção e a leitura dos checklists. */
internal val EXECUTOR = GOVERNESS + setOf(EXECUTE, INSPECT, CHECKLIST_READ)

/**
 * Um servidor em memória das ações da tarefa: a tarefa por id com a versão, as transições do contrato (status de
 * partida errado: `409 HOUSEKEEPING_TASK_TRANSITION_NOT_ALLOWED`; versão diferente: `412`), os obrigatórios do
 * checklist ([required]) e a inspeção (com o checklist [INSPECTION_EXECUTION] quando [inspectionChecklist]). As
 * chamadas ficam em [calls]; [failure] é lançada na próxima ação; [held] prende a próxima ação até o teste soltar.
 */
@Suppress("TooManyFunctions") // uma operação por ação da porta
internal class FakeHousekeepingExecutionSource(
    initial: HousekeepingTask,
) : HousekeepingExecutionSource {
    var current: HousekeepingTask = initial
    var businessDate: BusinessDate = day(27)
    val checklists = mutableMapOf<String, ChecklistExecutionVersion>()
    var required: Set<String> = emptySet()
    var inspectionChecklist = true
    var requiresInspection = true
    var failure: Exception? = null
    var held: CompletableDeferred<Unit>? = null
    val calls = mutableListOf<String>()
    val versions = mutableListOf<Long>()
    var lastCompletion: TaskCompletion? = null
    var lastInspection: InspectionCompletion? = null
    var reads = 0
    var openInspection: HousekeepingInspection? = null

    override suspend fun task(id: String): HousekeepingTask {
        reads++
        return current
    }

    override suspend fun businessDay(): BusinessDay = BusinessDay(businessDate, SAO_PAULO)

    override suspend fun start(
        id: String,
        version: Long,
    ) = transition("start", version, setOf("ASSIGNED", "REJECTED"), "IN_PROGRESS") {
        it.copy(checklistExecutionId = TASK_EXECUTION.takeIf { checklists.containsKey(TASK_EXECUTION) })
    }

    override suspend fun pause(
        id: String,
        version: Long,
    ) = transition("pause", version, setOf("IN_PROGRESS"), "PAUSED")

    override suspend fun resume(
        id: String,
        version: Long,
    ) = transition("resume", version, setOf("PAUSED"), "IN_PROGRESS")

    override suspend fun refuse(
        id: String,
        version: Long,
        reason: RefusalReason,
    ) = transition("refuse:${reason.name}", version, setOf("ASSIGNED"), "REFUSED") {
        it.copy(refusalReason = reason.name)
    }

    override suspend fun retry(
        id: String,
        version: Long,
    ) = transition("retry", version, setOf("REFUSED"), "ASSIGNED") { it.copy(refusalReason = null) }

    override suspend fun complete(
        id: String,
        version: Long,
        input: TaskCompletion,
    ): HousekeepingTask {
        lastCompletion = input
        val next = if (requiresInspection) "AWAITING_INSPECTION" else "DONE"
        return transition("complete", version, setOf("IN_PROGRESS"), next) {
            checkRequired(input.answers)
            it
        }
    }

    override suspend fun startInspection(
        id: String,
        version: Long,
    ): InspectionOutcome {
        if (openInspection != null) {
            calls += "inspection/start"
            throw ApiError.Problem(409, "HOUSEKEEPING_INSPECTION_ALREADY_OPEN", null, emptyList())
        }
        val task = transition("inspection/start", version, setOf("AWAITING_INSPECTION"), "AWAITING_INSPECTION")
        val inspection =
            HousekeepingInspection(
                INSPECTION_ID,
                id,
                ROOM_101,
                "IN_PROGRESS",
                null,
                emptyList(),
                INSPECTION_EXECUTION.takeIf { inspectionChecklist },
            )
        openInspection = inspection
        return InspectionOutcome(inspection, task, null)
    }

    override suspend fun completeInspection(
        id: String,
        version: Long,
        input: InspectionCompletion,
    ): InspectionOutcome {
        lastInspection = input
        val approved = input.result == InspectionResult.APPROVED
        val task =
            transition(
                "inspection/complete:${input.result.name}",
                version,
                setOf("AWAITING_INSPECTION"),
                if (approved) "DONE" else "REJECTED",
            ) {
                checkRequired(input.answers)
                it
            }
        val inspection =
            checkNotNull(openInspection).copy(
                status = "COMPLETED",
                result = input.result.name,
                rejectedItems = input.rejectedItems,
            )
        openInspection = null
        current = current.copy(rejectedItems = inspection.rejectedItems)
        // Como o `core`: a tarefa devolvida leva os itens reprovados da inspeção.
        return InspectionOutcome(inspection, task.copy(rejectedItems = inspection.rejectedItems), true)
    }

    override suspend fun checklist(executionId: String): ChecklistExecutionVersion =
        checklists[executionId] ?: throw ApiError.Problem(404, "CHECKLIST_EXECUTION_NOT_FOUND", null, emptyList())

    override suspend fun inspectRoom(roomId: String): HousekeepingInspection =
        HousekeepingInspection(INSPECTION_ID, null, roomId, "COMPLETED", "APPROVED", emptyList(), null)

    private fun refusalOf(
        version: Long,
        from: Set<String>,
    ): ApiError? =
        when {
            version != current.version -> {
                ApiError.PreconditionFailed(null)
            }

            current.status !in from -> {
                ApiError.Problem(
                    409,
                    "HOUSEKEEPING_TASK_TRANSITION_NOT_ALLOWED",
                    null,
                    emptyList(),
                )
            }

            else -> {
                null
            }
        }

    private fun checkRequired(answers: List<ChecklistAnswer>?) {
        val missing = required - answers.orEmpty().map { it.itemKey }.toSet()
        if (missing.isNotEmpty()) throw ChecklistItemsMissing(missing.toList())
    }

    private suspend fun transition(
        name: String,
        version: Long,
        from: Set<String>,
        to: String,
        change: (HousekeepingTask) -> HousekeepingTask = { it },
    ): HousekeepingTask {
        calls += name
        versions += version
        held?.let {
            held = null
            it.await()
        }
        failure?.let {
            failure = null
            throw it
        }
        refusalOf(version, from)?.let { throw it }
        current = change(current).copy(status = to, version = version + 1)
        // A resposta das ações não traz as observações nem os itens reprovados.
        return current.copy(notes = null, rejectedItems = emptyList())
    }
}
