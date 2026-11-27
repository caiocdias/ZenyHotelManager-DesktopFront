package com.zeny.desktop.seed.staff

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.SeedFailure
import com.zeny.desktop.seed.data.DemoRole
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.data.UserSpec
import com.zeny.desktop.seed.people.UserGateway
import java.time.LocalDate
import java.time.LocalTime

private const val CONFLICT = 409
private const val SCHEDULE_DAYS = 14L

/** Um turno da demo num setor pré-carregado. */
private data class ShiftSpec(
    val department: DepartmentKey,
    val name: String,
    val start: LocalTime,
    val end: LocalTime,
)

/**
 * Um colaborador da demo: ligado ao usuário semeado do modelo [role] (com o nome dele) ou fictício, sem usuário, com
 * o [name]. Sem [shift], não entra na escala; [dayOff] é o dia de folga, contado a partir de hoje.
 */
private data class StaffMember(
    val department: DepartmentKey,
    val position: String,
    val shift: ShiftSpec?,
    val role: DemoRole? = null,
    val name: String? = null,
    val dayOff: Long? = null,
)

private val RECEPTION_MORNING = ShiftSpec(DepartmentKey.RECEPTION, "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0))
private val RECEPTION_NIGHT = ShiftSpec(DepartmentKey.RECEPTION, "Noite", LocalTime.of(23, 0), LocalTime.of(7, 0))
private val HOUSEKEEPING_MORNING =
    ShiftSpec(DepartmentKey.HOUSEKEEPING, "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0))
private val HOUSEKEEPING_AFTERNOON =
    ShiftSpec(DepartmentKey.HOUSEKEEPING, "Tarde", LocalTime.of(13, 0), LocalTime.of(21, 0))
private val MAINTENANCE_OFFICE =
    ShiftSpec(DepartmentKey.MAINTENANCE, "Comercial", LocalTime.of(8, 0), LocalTime.of(17, 0))

private val SHIFTS =
    listOf(RECEPTION_MORNING, RECEPTION_NIGHT, HOUSEKEEPING_MORNING, HOUSEKEEPING_AFTERNOON, MAINTENANCE_OFFICE)

private val ROSTER =
    listOf(
        StaffMember(DepartmentKey.RECEPTION, "Recepcionista", RECEPTION_MORNING, role = DemoRole.RECEPTIONIST),
        StaffMember(DepartmentKey.HOUSEKEEPING, "Governanta", HOUSEKEEPING_MORNING, role = DemoRole.HOUSEKEEPER),
        StaffMember(DepartmentKey.ADMINISTRATION, "Gerente", null, role = DemoRole.MANAGER),
        StaffMember(DepartmentKey.HOUSEKEEPING, "Camareira", HOUSEKEEPING_MORNING, name = "Camareira Ana Demo"),
        StaffMember(
            DepartmentKey.HOUSEKEEPING,
            "Camareira",
            HOUSEKEEPING_AFTERNOON,
            name = "Camareira Bia Demo",
            dayOff = 1,
        ),
        StaffMember(DepartmentKey.MAINTENANCE, "Técnico de manutenção", MAINTENANCE_OFFICE, name = "Técnico Caio Demo"),
        StaffMember(DepartmentKey.RECEPTION, "Recepcionista", RECEPTION_NIGHT, name = "Recepcionista Noite Demo"),
    )

/**
 * Semeia o pessoal da demo com a sessão do administrador, depois dos usuários: os turnos nos setores pré-carregados
 * (por nome e setor, sem diferenciar maiúsculas, como o servidor), os colaboradores (os ligados aos usuários semeados
 * pelo `userId`, os fictícios pelo nome, entre os ativos, sem e-mail nem telefone) e a escala de hoje a hoje+13,
 * gravada de novo a cada execução (o servidor substitui a entrada de cada data). O `409` de nome de turno ou de
 * usuário já vinculado é lido de volta como "já existe"; o ligado desativado vira aviso e fica fora da escala.
 */
class StaffSeeder(
    private val gateway: StaffGateway,
    private val users: UserGateway,
    private val report: SeedReport,
) {
    suspend fun seed(
        seededUsers: List<UserSpec>,
        today: LocalDate,
    ) {
        val departments = gateway.departmentIds()
        val shiftIds = ensureShifts(departments)
        val employeeIds = ensureEmployees(departments, seededUsers)
        val last = today.plusDays(SCHEDULE_DAYS - 1)
        var entries = 0
        ROSTER.forEach { member ->
            val shift = member.shift ?: return@forEach
            val employeeId = employeeIds.getValue(member) ?: return@forEach
            val dayOff = member.dayOff?.let(today::plusDays)
            entries += schedule(employeeId, shiftIds.getValue(shift), today, last, dayOff)
        }
        report.staff(SHIFTS.size, ROSTER.size, entries)
    }

    private suspend fun ensureShifts(departments: Map<DepartmentKey, String>): Map<ShiftSpec, String> {
        val existing = gateway.shifts()
        return SHIFTS.associateWith { spec ->
            val departmentId = departmentOf(departments, spec.department)
            // O servidor não diferencia maiúsculas no nome do turno: "manhã" já é o "Manhã" do setor.
            val matches = { shift: ShiftFound ->
                shift.departmentId == departmentId && shift.name.equals(spec.name, ignoreCase = true)
            }
            existing.firstOrNull(matches)?.id
                ?: createOrReadBack("SHIFT_NAME_ALREADY_IN_USE", { gateway.shifts().firstOrNull(matches)?.id }) {
                    gateway.createShift(departmentId, spec.name, spec.start, spec.end)
                }
        }
    }

    private suspend fun ensureEmployees(
        departments: Map<DepartmentKey, String>,
        seededUsers: List<UserSpec>,
    ): Map<StaffMember, String?> {
        val existing = gateway.employees()
        return ROSTER.associateWith { member ->
            val departmentId = departmentOf(departments, member.department)
            val role = member.role
            if (role == null) {
                // O desativado não recebe escala: sem um ativo com o nome, cria outro.
                val name = checkNotNull(member.name)
                existing.firstOrNull { it.name == name && it.active }?.id
                    ?: gateway.createEmployee(departmentId, name, member.position, null)
            } else {
                linkedEmployee(member, departmentId, seededUsers.firstOrNull { it.role == role }, existing)
            }
        }
    }

    /** O colaborador do usuário semeado; desativado, vira aviso e `null` (fica fora da escala, sem derrubar o seed). */
    private suspend fun linkedEmployee(
        member: StaffMember,
        departmentId: String,
        user: UserSpec?,
        existing: List<EmployeeFound>,
    ): String? {
        val userId = user?.let { users.findUser(it.login) }?.id ?: throw missingUser()
        val matches = { employee: EmployeeFound -> employee.userId == userId }
        val found =
            existing.firstOrNull(matches)
                ?: createOrReadBack("USER_ALREADY_LINKED", { gateway.employees().firstOrNull(matches) }) {
                    val id = gateway.createEmployee(departmentId, user.name, member.position, userId)
                    EmployeeFound(id, user.name, userId)
                }
        if (found.active) return found.id
        report.warn("Escala: um colaborador ligado a usuário da demo está desativado e ficou fora da escala.")
        return null
    }

    /** O turno em cada data de [from] a [to], com a folga em [dayOff], se houver; devolve quantas entradas gravou. */
    private suspend fun schedule(
        employeeId: String,
        shiftId: String,
        from: LocalDate,
        to: LocalDate,
        dayOff: LocalDate?,
    ): Int {
        if (dayOff == null) return gateway.recordEntries(employeeId, from, to, EntryKind.SHIFT, shiftId)
        var recorded = 0
        if (dayOff.isAfter(from)) {
            recorded += gateway.recordEntries(employeeId, from, dayOff.minusDays(1), EntryKind.SHIFT, shiftId)
        }
        recorded += gateway.recordEntries(employeeId, dayOff, dayOff, EntryKind.DAY_OFF, null)
        if (dayOff.isBefore(to)) {
            recorded += gateway.recordEntries(employeeId, dayOff.plusDays(1), to, EntryKind.SHIFT, shiftId)
        }
        return recorded
    }

    /** Cria; o `409` com [code] é lido de volta por [readBack], e sem o registro na leitura a recusa sobe. */
    private suspend fun <T : Any> createOrReadBack(
        code: String,
        readBack: suspend () -> T?,
        create: suspend () -> T,
    ): T =
        try {
            create()
        } catch (e: ApiError.Problem) {
            if (e.status != CONFLICT || e.code != code) throw e
            readBack() ?: throw e
        }

    private fun departmentOf(
        departments: Map<DepartmentKey, String>,
        key: DepartmentKey,
    ): String = departments[key] ?: throw SeedFailure("Escala: um setor pré-carregado não existe no servidor.")

    private fun missingUser() = SeedFailure("Escala: um usuário da demo não foi encontrado no servidor.")
}
