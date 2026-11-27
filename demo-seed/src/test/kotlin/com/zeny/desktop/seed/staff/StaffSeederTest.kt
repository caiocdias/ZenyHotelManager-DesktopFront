package com.zeny.desktop.seed.staff

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.people.FakeIam
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** O pessoal da demo: turnos, colaboradores e as duas semanas de escala, contra falsos em memória. */
class StaffSeederTest {
    private val today = LocalDate.of(2026, 11, 27)
    private val users = DemoCatalog.build(today).users
    private val iam = FakeIam().also { fake -> users.forEach { fake.plant(it.login, "Senha-Fake-123") } }
    private val gateway = FakeStaffGateway()

    private fun userId(login: String) = iam.users.getValue(login).id

    private fun dep(key: DepartmentKey) = gateway.departments.getValue(key)

    private fun employeeId(name: String) = gateway.employees.single { it.name == name }.id

    private fun shiftId(
        key: DepartmentKey,
        name: String,
    ) = gateway.shifts.single { it.departmentId == dep(key) && it.name == name }.id

    private suspend fun seed(report: SeedReport = SeedReport()): SeedReport =
        report.also { StaffSeeder(gateway, iam, it).seed(users, today) }

    @Test
    fun seedsTheShiftsInThePreloadedDepartments() =
        runTest {
            seed()
            assertEquals(
                listOf(
                    CreatedShift(dep(DepartmentKey.RECEPTION), "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0)),
                    CreatedShift(dep(DepartmentKey.RECEPTION), "Noite", LocalTime.of(23, 0), LocalTime.of(7, 0)),
                    CreatedShift(dep(DepartmentKey.HOUSEKEEPING), "Manhã", LocalTime.of(7, 0), LocalTime.of(15, 0)),
                    CreatedShift(dep(DepartmentKey.HOUSEKEEPING), "Tarde", LocalTime.of(13, 0), LocalTime.of(21, 0)),
                    CreatedShift(dep(DepartmentKey.MAINTENANCE), "Comercial", LocalTime.of(8, 0), LocalTime.of(17, 0)),
                ),
                gateway.createdShifts,
            )
        }

    @Test
    fun seedsLinkedAndFictitiousEmployees() =
        runTest {
            seed()
            assertEquals(
                setOf(
                    CreatedEmployee(
                        dep(DepartmentKey.RECEPTION),
                        "Recepção da Demo",
                        "Recepcionista",
                        userId("recepcao"),
                    ),
                    CreatedEmployee(
                        dep(DepartmentKey.HOUSEKEEPING),
                        "Governanta da Demo",
                        "Governanta",
                        userId("governanta"),
                    ),
                    CreatedEmployee(dep(DepartmentKey.ADMINISTRATION), "Gerente da Demo", "Gerente", userId("gerente")),
                    CreatedEmployee(dep(DepartmentKey.HOUSEKEEPING), "Camareira Ana Demo", "Camareira", null),
                    CreatedEmployee(dep(DepartmentKey.HOUSEKEEPING), "Camareira Bia Demo", "Camareira", null),
                    CreatedEmployee(dep(DepartmentKey.MAINTENANCE), "Técnico Caio Demo", "Técnico de manutenção", null),
                    CreatedEmployee(dep(DepartmentKey.RECEPTION), "Recepcionista Noite Demo", "Recepcionista", null),
                ),
                gateway.createdEmployees.toSet(),
            )
            assertEquals(7, gateway.createdEmployees.size)
        }

    @Test
    fun seedsTwoWeeksOfScheduleWithTheDayOff() =
        runTest {
            val report = seed()
            val last = today.plusDays(13)
            val reception = shiftId(DepartmentKey.RECEPTION, "Manhã")
            val night = shiftId(DepartmentKey.RECEPTION, "Noite")
            val morning = shiftId(DepartmentKey.HOUSEKEEPING, "Manhã")
            val afternoon = shiftId(DepartmentKey.HOUSEKEEPING, "Tarde")
            val bia = employeeId("Camareira Bia Demo")
            assertEquals(
                setOf(
                    Recorded(employeeId("Recepção da Demo"), today, last, EntryKind.SHIFT, reception),
                    Recorded(employeeId("Recepcionista Noite Demo"), today, last, EntryKind.SHIFT, night),
                    Recorded(employeeId("Governanta da Demo"), today, last, EntryKind.SHIFT, morning),
                    Recorded(employeeId("Camareira Ana Demo"), today, last, EntryKind.SHIFT, morning),
                    Recorded(bia, today, today, EntryKind.SHIFT, afternoon),
                    Recorded(bia, today.plusDays(1), today.plusDays(1), EntryKind.DAY_OFF, null),
                    Recorded(bia, today.plusDays(2), last, EntryKind.SHIFT, afternoon),
                    Recorded(
                        employeeId("Técnico Caio Demo"),
                        today,
                        last,
                        EntryKind.SHIFT,
                        shiftId(DepartmentKey.MAINTENANCE, "Comercial"),
                    ),
                ),
                gateway.recorded.toSet(),
            )
            assertEquals(8, gateway.recorded.size)
            assertTrue(gateway.recorded.none { it.employeeId == employeeId("Gerente da Demo") }, "sem turno no setor")
            assertEquals(listOf("Escala: 5 turnos, 7 colaboradores, 84 entradas"), report.lines())
        }

    @Test
    fun staffSeedIsIdempotent() =
        runTest {
            seed()
            val shifts = gateway.createdShifts.toList()
            val employees = gateway.createdEmployees.toList()
            val firstEntries = gateway.recorded.toList()
            gateway.recorded.clear()
            val report = seed()
            assertEquals(shifts, gateway.createdShifts, "a segunda execução não cria turno")
            assertEquals(employees, gateway.createdEmployees, "a segunda execução não cria colaborador")
            assertEquals(firstEntries, gateway.recorded, "a escala é gravada de novo, igual")
            assertEquals(listOf("Escala: 5 turnos, 7 colaboradores, 84 entradas"), report.lines())
        }

    @Test
    fun conflictsAreReadBackAsExisting() =
        runTest {
            seed()
            val shifts = gateway.createdShifts.size
            val employees = gateway.createdEmployees.size
            // A leitura antes da escrita não vê os turnos nem os vinculados: cada criação recebe o 409 e o seed relê.
            gateway.staleNextListings()
            val firstEntries = gateway.recorded.toList()
            gateway.recorded.clear()
            val report = seed()
            assertEquals(shifts, gateway.createdShifts.size)
            assertEquals(employees, gateway.createdEmployees.size)
            assertEquals(firstEntries, gateway.recorded, "os ids relidos são os de antes")
            assertEquals(listOf("Escala: 5 turnos, 7 colaboradores, 84 entradas"), report.lines())
        }

    @Test
    fun employeeAlreadyLinkedToTheUserIsReused() =
        runTest {
            gateway.employees += EmployeeFound("employee-antigo", "Outro nome", userId("recepcao"))
            seed()
            assertTrue(gateway.createdEmployees.none { it.userId == userId("recepcao") })
            assertTrue(gateway.recorded.any { it.employeeId == "employee-antigo" })
        }

    @Test
    fun shiftNamesMatchWithoutCase() =
        runTest {
            gateway.shifts += ShiftFound("shift-antigo", dep(DepartmentKey.RECEPTION), "manhã")
            seed()
            val reception = dep(DepartmentKey.RECEPTION)
            assertTrue(gateway.createdShifts.none { it.departmentId == reception && it.name == "Manhã" })
            assertTrue(gateway.recorded.any { it.shiftId == "shift-antigo" })
        }

    @Test
    fun shiftConflictWithOtherCaseIsReadBack() =
        runTest {
            gateway.shifts += ShiftFound("shift-antigo", dep(DepartmentKey.RECEPTION), "MANHÃ")
            // A leitura antes da escrita não vê o turno: a criação recebe o 409 e a releitura o acha.
            gateway.staleNextListings()
            val report = seed()
            assertTrue(gateway.recorded.any { it.shiftId == "shift-antigo" })
            assertEquals(listOf("Escala: 5 turnos, 7 colaboradores, 84 entradas"), report.lines())
        }

    @Test
    fun inactiveFictitiousEmployeeIsNotReused() =
        runTest {
            gateway.employees += EmployeeFound("employee-inativo", "Camareira Ana Demo", null, active = false)
            seed()
            assertTrue(gateway.createdEmployees.any { it.name == "Camareira Ana Demo" })
            assertTrue(gateway.recorded.none { it.employeeId == "employee-inativo" })
            gateway.recorded.clear()
            seed()
            assertEquals(1, gateway.createdEmployees.count { it.name == "Camareira Ana Demo" }, "prefere o ativo")
        }

    @Test
    fun inactiveLinkedEmployeeIsWarnedAndLeftOffTheSchedule() =
        runTest {
            gateway.employees += EmployeeFound("employee-inativo", "Outro nome", userId("recepcao"), active = false)
            val report = seed()
            assertTrue(gateway.createdEmployees.none { it.userId == userId("recepcao") })
            assertTrue(gateway.recorded.none { it.employeeId == "employee-inativo" })
            assertEquals(
                listOf(
                    "Escala: 5 turnos, 7 colaboradores, 70 entradas",
                    "aviso: Escala: um colaborador ligado a usuário da demo está desativado e ficou fora da escala.",
                ),
                report.lines(),
            )
        }

    @Test
    fun otherRefusalsAreNotSwallowed() =
        runTest {
            val refusing =
                object : StaffGateway by gateway {
                    override suspend fun createShift(
                        departmentId: String,
                        name: String,
                        start: LocalTime,
                        end: LocalTime,
                    ): String = throw ApiError.Problem(409, "OTHER_CONFLICT", "detalhe", emptyList())
                }
            assertFailsWith<ApiError.Problem> { StaffSeeder(refusing, iam, SeedReport()).seed(users, today) }
        }

    @Test
    fun conflictWithoutTheShiftOnReadBackIsNotSwallowed() =
        runTest {
            val lying =
                object : StaffGateway by gateway {
                    override suspend fun createShift(
                        departmentId: String,
                        name: String,
                        start: LocalTime,
                        end: LocalTime,
                    ): String = throw ApiError.Problem(409, "SHIFT_NAME_ALREADY_IN_USE", "detalhe", emptyList())
                }
            assertFailsWith<ApiError.Problem> { StaffSeeder(lying, iam, SeedReport()).seed(users, today) }
        }
}
