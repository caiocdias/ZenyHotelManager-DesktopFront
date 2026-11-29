package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.EmployeeInput
import com.zeny.desktop.core.facade.GenerateInput
import com.zeny.desktop.core.facade.GenerationResult
import com.zeny.desktop.core.facade.RecordEntriesInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.SchedulePatternInput
import com.zeny.desktop.core.facade.SchedulePatternUpdateInput
import com.zeny.desktop.core.facade.ShiftInput
import com.zeny.desktop.core.facade.ShiftUpdateInput
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.SchedulePatternResponse
import com.zeny.desktop.sdk.model.ShiftResponse

/** A permissão de ver setores, turnos e colaboradores (as abas "Setores", "Turnos" e "Colaboradores"). */
internal const val STAFF_EMPLOYEES_READ = "staff.employees.read"

/** A permissão de criar e alterar setores, turnos e colaboradores. */
internal const val STAFF_EMPLOYEES_MANAGE = "staff.employees.manage"

/** A permissão de ver os padrões de escala e a escala. */
internal const val STAFF_SCHEDULE_READ = "staff.schedule.read"

/** A permissão de gerar a escala, lançar entradas e escrever os padrões. */
internal const val STAFF_SCHEDULE_MANAGE = "staff.schedule.manage"

/**
 * O que a seção "Pessoal" da "Gestão" usa do servidor: setores, turnos, colaboradores e padrões. A lista vem inteira;
 * cada leitura, criação e alteração traz o `ETag`, que a alteração devolve no `If-Match`. Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // uma função por operação de cada cadastro
interface StaffConfigSource {
    /** Os setores na ordem de criação do servidor. */
    suspend fun departments(): List<DepartmentResponse>

    suspend fun department(id: String): RegistryVersion<DepartmentResponse>

    suspend fun createDepartment(name: String): RegistryVersion<DepartmentResponse>

    suspend fun updateDepartment(
        id: String,
        etag: String,
        name: String,
    ): RegistryVersion<DepartmentResponse>

    /** Os turnos; com [departmentId], só os do setor. */
    suspend fun shifts(departmentId: String? = null): List<ShiftResponse>

    suspend fun shift(id: String): RegistryVersion<ShiftResponse>

    suspend fun createShift(input: ShiftInput): RegistryVersion<ShiftResponse>

    suspend fun updateShift(
        id: String,
        etag: String,
        input: ShiftUpdateInput,
    ): RegistryVersion<ShiftResponse>

    /** Os colaboradores; com [departmentId] e [active], só os que casam. */
    suspend fun employees(
        departmentId: String? = null,
        active: Boolean? = null,
    ): List<EmployeeResponse>

    suspend fun employee(id: String): RegistryVersion<EmployeeResponse>

    suspend fun createEmployee(input: EmployeeInput): RegistryVersion<EmployeeResponse>

    suspend fun updateEmployee(
        id: String,
        etag: String,
        input: EmployeeInput,
    ): RegistryVersion<EmployeeResponse>

    suspend fun deactivateEmployee(id: String): EmployeeResponse

    suspend fun reactivateEmployee(id: String): EmployeeResponse

    /** Os padrões de escala; com [employeeId], só os do colaborador. */
    suspend fun schedulePatterns(employeeId: String? = null): List<SchedulePatternResponse>

    suspend fun schedulePattern(id: String): RegistryVersion<SchedulePatternResponse>

    suspend fun createSchedulePattern(input: SchedulePatternInput): RegistryVersion<SchedulePatternResponse>

    suspend fun updateSchedulePattern(
        id: String,
        etag: String,
        input: SchedulePatternUpdateInput,
    ): RegistryVersion<SchedulePatternResponse>

    /** Padrão só se desativa; o contrato não tem reativar. */
    suspend fun deactivateSchedulePattern(id: String): SchedulePatternResponse

    /** Gera a escala do período a partir dos padrões ativos (`staff.schedule.manage`). */
    suspend fun generateSchedule(input: GenerateInput): GenerationResult

    /** Lança a entrada avulsa em cada data do período (`staff.schedule.manage`). */
    suspend fun recordEntries(input: RecordEntriesInput): List<ScheduleEntry>

    /** O dia operacional do hotel, para recusar no campo um início de geração no passado. */
    suspend fun businessDay(): BusinessDay
}
