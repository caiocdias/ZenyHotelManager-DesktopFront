package com.zeny.desktop.seed.staff

import com.zeny.desktop.core.error.ApiError
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

private const val CONFLICT = 409

/** Um turno criado pelo seed no falso. */
data class CreatedShift(
    val departmentId: String,
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
)

/** Um colaborador criado pelo seed no falso. */
data class CreatedEmployee(
    val departmentId: String,
    val name: String,
    val position: String,
    val userId: String?,
)

/** Um lançamento na escala, como o seed pediu. */
data class Recorded(
    val employeeId: String,
    val from: LocalDate,
    val to: LocalDate,
    val kind: EntryKind,
    val shiftId: String?,
)

/**
 * O pessoal em memória, com as regras do servidor: nome de turno único no setor, sem diferenciar maiúsculas
 * (`409 SHIFT_NAME_ALREADY_IN_USE`), e
 * no máximo um colaborador por usuário (`409 USER_ALREADY_LINKED`). Depois de [staleNextListings], a próxima leitura de
 * turnos volta vazia e a de colaboradores, sem os vinculados a usuário, como se outra execução os tivesse criado entre
 * a leitura e a escrita (os fictícios, sem regra de unicidade no servidor, ficam visíveis).
 */
class FakeStaffGateway(
    val departments: Map<DepartmentKey, String> = DepartmentKey.entries.associateWith { "dep-${it.name}" },
) : StaffGateway {
    val shifts = mutableListOf<ShiftFound>()
    val employees = mutableListOf<EmployeeFound>()
    val createdShifts = mutableListOf<CreatedShift>()
    val createdEmployees = mutableListOf<CreatedEmployee>()
    val recorded = mutableListOf<Recorded>()
    private var staleShifts = false
    private var staleEmployees = false
    private var nextId = 1

    fun staleNextListings() {
        staleShifts = true
        staleEmployees = true
    }

    override suspend fun departmentIds(): Map<DepartmentKey, String> = departments

    override suspend fun shifts(): List<ShiftFound> =
        if (staleShifts) emptyList<ShiftFound>().also { staleShifts = false } else shifts.toList()

    override suspend fun createShift(
        departmentId: String,
        name: String,
        start: LocalTime,
        end: LocalTime,
    ): String {
        if (shifts.any { it.departmentId == departmentId && it.name.equals(name, ignoreCase = true) }) {
            throw conflict("SHIFT_NAME_ALREADY_IN_USE")
        }
        createdShifts += CreatedShift(departmentId, name, start, end)
        return "shift-${nextId++}".also { shifts += ShiftFound(it, departmentId, name) }
    }

    override suspend fun employees(): List<EmployeeFound> =
        if (staleEmployees) {
            employees.filter { it.userId == null }.also { staleEmployees = false }
        } else {
            employees.toList()
        }

    override suspend fun createEmployee(
        departmentId: String,
        name: String,
        position: String,
        userId: String?,
    ): String {
        if (userId != null && employees.any { it.userId == userId }) throw conflict("USER_ALREADY_LINKED")
        createdEmployees += CreatedEmployee(departmentId, name, position, userId)
        return "employee-${nextId++}".also { employees += EmployeeFound(it, name, userId) }
    }

    override suspend fun recordEntries(
        employeeId: String,
        from: LocalDate,
        to: LocalDate,
        kind: EntryKind,
        shiftId: String?,
    ): Int {
        recorded += Recorded(employeeId, from, to, kind, shiftId)
        return ChronoUnit.DAYS.between(from, to).toInt() + 1
    }

    private fun conflict(code: String) = ApiError.Problem(CONFLICT, code, "detalhe", emptyList())
}
