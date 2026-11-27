package com.zeny.desktop.seed.staff

import java.time.LocalDate
import java.time.LocalTime

/** Os setores pré-carregados que o seed usa, pela `key` do contrato. */
enum class DepartmentKey { RECEPTION, HOUSEKEEPING, MAINTENANCE, ADMINISTRATION }

/** Os tipos de entrada que o seed lança na escala. */
enum class EntryKind { SHIFT, DAY_OFF }

/** Um turno já gravado. */
data class ShiftFound(
    val id: String,
    val departmentId: String,
    val name: String,
)

/** Um colaborador já gravado; o desativado não recebe entrada na escala. O nome fica fora do `toString` (LGPD). */
data class EmployeeFound(
    val id: String,
    val name: String,
    val userId: String?,
    val active: Boolean = true,
) {
    override fun toString(): String = "EmployeeFound(id=$id, linked=${userId != null}, active=$active)"
}

/** O que o seed do pessoal e da escala precisa do servidor. */
interface StaffGateway {
    /** Os ids dos setores pré-carregados, pela `key`. */
    suspend fun departmentIds(): Map<DepartmentKey, String>

    /** Todos os turnos, de todos os setores. */
    suspend fun shifts(): List<ShiftFound>

    /** Cria o turno; o nome repetido no setor é `409 SHIFT_NAME_ALREADY_IN_USE`. */
    suspend fun createShift(
        departmentId: String,
        name: String,
        start: LocalTime,
        end: LocalTime,
    ): String

    /** Todos os colaboradores, ativos ou não. */
    suspend fun employees(): List<EmployeeFound>

    /** Cria o colaborador, sem e-mail nem telefone; o usuário já vinculado é `409 USER_ALREADY_LINKED`. */
    suspend fun createEmployee(
        departmentId: String,
        name: String,
        position: String,
        userId: String?,
    ): String

    /** Lança a entrada em cada data de [from] a [to] (a de cada data passa a ser esta) e devolve quantas gravou. */
    suspend fun recordEntries(
        employeeId: String,
        from: LocalDate,
        to: LocalDate,
        kind: EntryKind,
        shiftId: String?,
    ): Int
}
