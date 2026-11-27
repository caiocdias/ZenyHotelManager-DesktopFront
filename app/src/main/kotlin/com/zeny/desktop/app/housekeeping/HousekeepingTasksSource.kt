package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.core.facade.AssignmentPlan
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CleaningType
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.PlanChange
import com.zeny.desktop.core.facade.PlanPublication
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.ScheduleKind
import com.zeny.desktop.core.facade.TaskRequest
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.flow.Flow

/** O setor da governança pela chave fixa da carga inicial. */
private const val HOUSEKEEPING_KEY = "HOUSEKEEPING"

/** Uma camareira escalada na data; o nome fica fora do `toString` (LGPD). */
data class Housekeeper(
    val employeeId: String,
    val name: String,
) {
    override fun toString(): String = "Housekeeper(employeeId=$employeeId)"
}

/**
 * As camareiras da escala de uma data: quem tem turno (`SHIFT` ou `SWAP`; folga, falta e férias ficam fora) num setor
 * de chave `HOUSEKEEPING` dos [departments], sem repetir, na ordem das [entries].
 */
fun housekeepersOf(
    entries: List<ScheduleEntry>,
    departments: List<Department>,
): List<Housekeeper> {
    val sector = departments.filter { it.key == HOUSEKEEPING_KEY }.map { it.id }.toSet()
    return entries
        .filter { (it.kind == ScheduleKind.SHIFT || it.kind == ScheduleKind.SWAP) && it.departmentId in sector }
        .distinctBy { it.employeeId }
        .map { Housekeeper(it.employeeId, it.employeeName) }
}

/**
 * O que as tarefas da Governança usam do servidor: as tarefas de uma data e uma tarefa com a versão
 * (`housekeeping.tasks.read`), os nomes dos tipos de limpeza (`housekeeping.config.read`), das áreas comuns
 * (`rooms.registry.read`) e os números das UHs (`rooms.status.read`), a tarefa avulsa (`housekeeping.tasks.request`),
 * o plano do dia (a leitura com `housekeeping.tasks.read`; a sugestão, o ajuste e a publicação com
 * `housekeeping.assignments.manage`), a escala da data (`staff.schedule.read`; as camareiras, também com a chave do
 * setor, `staff.employees.read`), o dia do hotel e o stream de tempo real. Os erros vêm como `ApiError`. [events] é
 * frio: coletar assina os tópicos e cancelar sai.
 */
@Suppress("TooManyFunctions") // uma operação por leitura e escrita da porta, mais o stream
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

    /** O plano de [date] com a versão; sem plano, `null`. */
    suspend fun plan(date: BusinessDate): AssignmentPlan?

    /** Refaz o rascunho de [date]; o `If-Match` só com a [version] do plano existente. */
    suspend fun suggest(
        date: BusinessDate,
        version: Long?,
    ): AssignmentPlan

    /** Manda só a [change], com o `If-Match` da [version]. */
    suspend fun adjust(
        date: BusinessDate,
        version: Long,
        change: PlanChange,
    ): AssignmentPlan

    /** Publica o plano de [date] com o `If-Match` da [version]. */
    suspend fun publish(
        date: BusinessDate,
        version: Long,
    ): PlanPublication

    /** As camareiras escaladas em [date] ([housekeepersOf] sobre a escala e os setores). */
    suspend fun scheduledHousekeepers(date: BusinessDate): List<Housekeeper>

    /** Id do colaborador → nome, de todos os setores na escala de [date]. */
    suspend fun scheduledNames(date: BusinessDate): Map<String, String>

    /** Id da UH → número. */
    suspend fun roomNumbers(): Map<String, String>

    suspend fun businessDay(): BusinessDay

    fun events(topics: Set<String>): Flow<RealtimeEvent>
}
