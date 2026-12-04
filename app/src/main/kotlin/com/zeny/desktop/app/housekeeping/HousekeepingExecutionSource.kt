package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.core.facade.HousekeepingInspection
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.InspectionCompletion
import com.zeny.desktop.core.facade.InspectionOutcome
import com.zeny.desktop.core.facade.RefusalReason
import com.zeny.desktop.core.facade.TaskCompletion

/**
 * O que a execução e a inspeção das tarefas usam do servidor: as ações da tarefa (`housekeeping.tasks.execute`), a
 * inspeção (`housekeeping.inspections.perform`), a tarefa relida com a versão (`housekeeping.tasks.read`), o checklist
 * aberto (`checklists.executions.read`) e o dia do hotel. Toda ação leva a versão conhecida e devolve a tarefa com a
 * versão nova; sem repetição (o contrato não tem chave). Os erros vêm como `ApiError`, menos os do checklist
 * (`ChecklistItemsMissing`, `ChecklistAnswersRejected`).
 */
@Suppress("TooManyFunctions") // uma operação por ação da execução e da inspeção
interface HousekeepingExecutionSource {
    suspend fun task(id: String): HousekeepingTask

    suspend fun businessDay(): BusinessDay

    suspend fun start(
        id: String,
        version: Long,
    ): HousekeepingTask

    suspend fun pause(
        id: String,
        version: Long,
    ): HousekeepingTask

    suspend fun resume(
        id: String,
        version: Long,
    ): HousekeepingTask

    suspend fun refuse(
        id: String,
        version: Long,
        reason: RefusalReason,
    ): HousekeepingTask

    suspend fun retry(
        id: String,
        version: Long,
    ): HousekeepingTask

    suspend fun complete(
        id: String,
        version: Long,
        input: TaskCompletion,
    ): HousekeepingTask

    suspend fun startInspection(
        id: String,
        version: Long,
    ): InspectionOutcome

    suspend fun completeInspection(
        id: String,
        version: Long,
        input: InspectionCompletion,
    ): InspectionOutcome

    /** O checklist aberto (o da tarefa ou o da inspeção), com a versão do modelo e as respostas. */
    suspend fun checklist(executionId: String): ChecklistExecutionVersion

    /** A inspeção voluntária de uma UH limpa sem pendência. */
    suspend fun inspectRoom(roomId: String): HousekeepingInspection
}
