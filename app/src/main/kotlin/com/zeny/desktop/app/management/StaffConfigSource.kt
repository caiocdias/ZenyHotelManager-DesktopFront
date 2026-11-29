package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ShiftInput
import com.zeny.desktop.core.facade.ShiftUpdateInput
import com.zeny.desktop.sdk.model.DepartmentResponse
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
 * O que a seção "Pessoal" da "Gestão" usa do servidor: os setores e os turnos. A lista vem inteira; cada leitura,
 * criação e alteração traz o `ETag`, que a alteração devolve no `If-Match`. Os erros vêm como `ApiError`.
 */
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
}
