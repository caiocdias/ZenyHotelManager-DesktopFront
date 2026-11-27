package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CleaningType
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.TaskRequest
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.flow.Flow

/**
 * O que as tarefas da Governança usam do servidor: as tarefas de uma data e uma tarefa com a versão
 * (`housekeeping.tasks.read`), os nomes dos tipos de limpeza (`housekeeping.config.read`), das áreas comuns
 * (`rooms.registry.read`) e os números das UHs (`rooms.status.read`), a tarefa avulsa (`housekeeping.tasks.request`),
 * o dia do hotel e o stream de tempo real. Os erros vêm como `ApiError`. [events] é frio: coletar assina os tópicos
 * e cancelar sai.
 */
interface HousekeepingTasksSource {
    /** Uma página das tarefas de [date], na ordem do servidor; as linhas vêm com a versão nula. */
    suspend fun tasksOf(
        date: BusinessDate,
        cursor: String?,
        limit: Int,
    ): Page<HousekeepingTask>

    /** A tarefa [id] com a versão do `ETag`. */
    suspend fun task(id: String): HousekeepingTask

    suspend fun cleaningTypes(): List<CleaningType>

    suspend fun areas(): List<CommonArea>

    /** Pede a tarefa avulsa e devolve a criada, com a versão do `ETag`; sem repetição (o contrato não tem chave). */
    suspend fun request(input: TaskRequest): HousekeepingTask

    /** Id da UH → número. */
    suspend fun roomNumbers(): Map<String, String>

    suspend fun businessDay(): BusinessDay

    fun events(topics: Set<String>): Flow<RealtimeEvent>
}
