package com.zeny.desktop.seed.staff

import com.zeny.desktop.seed.SeedFailure
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.people.FakeIam
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Ataques ao seed do pessoal: a escrita (que regrava como `MANUAL`) só toca os colaboradores do roster e só a janela
 * de hoje a hoje+13; turno de outro setor com o mesmo nome não é reaproveitado; o vinculado relido pelo `409`
 * desativado fica fora; setor pré-carregado ausente falha com mensagem.
 */
class StaffSeederAtaqueTest {
    private val today = LocalDate.of(2026, 11, 27)
    private val users = DemoCatalog.build(today).users
    private val iam = FakeIam().also { fake -> users.forEach { fake.plant(it.login, "Senha-Fake-123") } }
    private val gateway = FakeStaffGateway()

    private fun userId(login: String) = iam.users.getValue(login).id

    private fun dep(key: DepartmentKey) = gateway.departments.getValue(key)

    private suspend fun seed(
        on: FakeStaffGateway = gateway,
        report: SeedReport = SeedReport(),
    ): SeedReport = report.also { StaffSeeder(on, iam, it).seed(users, today) }

    @Test
    fun scheduleWritesTouchOnlyRosterEmployeesAndOnlyTodayToTodayPlus13() =
        runTest {
            // Colaboradores do hotel fora do roster da demo: ativos, um ligado a outro usuário, um com nome parecido.
            gateway.employees += EmployeeFound("employee-real-1", "Camareira Efetiva", null)
            gateway.employees += EmployeeFound("employee-real-2", "Porteiro Efetivo", "user-fora-da-demo")
            gateway.employees += EmployeeFound("employee-real-3", "camareira ana demo", null)
            seed()

            val outside = setOf("employee-real-1", "employee-real-2", "employee-real-3")
            assertTrue(gateway.recorded.none { it.employeeId in outside }, "regravou a escala de quem não é da demo")
            val manager = gateway.employees.single { it.userId == userId("gerente") }.id
            assertTrue(gateway.recorded.none { it.employeeId == manager }, "o gerente, sem turno, recebeu escala")

            val last = today.plusDays(13)
            assertTrue(gateway.recorded.all { !it.from.isBefore(today) && !it.to.isAfter(last) }, "fora da janela")
            assertEquals(today, gateway.recorded.minOf { it.from })
            assertEquals(last, gateway.recorded.maxOf { it.to })
            // Cada colaborador da escala cobre a janela inteira, sem buraco nem sobreposição.
            gateway.recorded.groupBy { it.employeeId }.forEach { (_, runs) ->
                val days =
                    runs.flatMap { r -> generateSequence(r.from) { it.plusDays(1) }.takeWhile { !it.isAfter(r.to) } }
                assertEquals((0L..13L).map(today::plusDays), days.sorted(), "janela de um colaborador")
            }
            assertEquals(
                6,
                gateway.recorded
                    .map { it.employeeId }
                    .distinct()
                    .size,
            )
        }

    @Test
    fun sameShiftNameInAnotherDepartmentIsNotReused() =
        runTest {
            gateway.shifts += ShiftFound("shift-alheio", dep(DepartmentKey.MAINTENANCE), "Manhã")
            seed()

            assertTrue(gateway.recorded.none { it.shiftId == "shift-alheio" }, "usou o turno de outro setor")
            listOf(DepartmentKey.RECEPTION, DepartmentKey.HOUSEKEEPING).forEach { key ->
                assertTrue(gateway.createdShifts.any { it.departmentId == dep(key) && it.name == "Manhã" }, "$key")
            }
        }

    @Test
    fun linkedEmployeeReadBackAfterConflictInactiveIsWarnedAndLeftOff() =
        runTest {
            gateway.employees += EmployeeFound("employee-inativo", "Outro nome", userId("governanta"), active = false)
            // A primeira leitura não vê o vinculado: a criação recebe o 409 e a releitura acha o desativado.
            gateway.staleNextListings()
            val report = seed()

            assertTrue(gateway.createdEmployees.none { it.userId == userId("governanta") })
            assertTrue(gateway.recorded.none { it.employeeId == "employee-inativo" })
            assertTrue(
                report.lines().any { it.startsWith("aviso: Escala: um colaborador ligado") },
                "${report.lines()}",
            )
            assertEquals("Escala: 5 turnos, 7 colaboradores, 70 entradas", report.lines().first())
        }

    @Test
    fun missingPreloadedDepartmentFailsWithAMessageAndWritesNothing() =
        runTest {
            val partial =
                FakeStaffGateway(
                    DepartmentKey.entries.filter { it != DepartmentKey.MAINTENANCE }.associateWith { "dep-$it" },
                )
            val failure = assertFailsWith<SeedFailure> { seed(on = partial) }

            assertEquals("Escala: um setor pré-carregado não existe no servidor.", failure.message)
            assertTrue(partial.recorded.isEmpty(), "gravou escala antes de falhar")
        }
}
