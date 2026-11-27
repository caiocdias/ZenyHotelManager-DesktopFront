package com.zeny.desktop.seed.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeedReportTest {
    @Test
    fun linesHaveCountsPerItem() {
        val report = SeedReport()
        report.created(SeedItem.ROOM)
        report.created(SeedItem.ROOM)
        report.kept(SeedItem.ROOM)
        report.kept(SeedItem.USER)
        assertEquals(2, report.createdCount(SeedItem.ROOM))
        assertEquals(1, report.keptCount(SeedItem.ROOM))
        assertEquals(0, report.createdCount(SeedItem.GUEST))
        assertEquals(listOf("UHs: 2 criados, 1 já existiam", "usuários: 0 criados, 1 já existiam"), report.lines())
    }

    @Test
    fun emptyReportHasNoLines() {
        assertTrue(SeedReport().lines().isEmpty())
    }

    @Test
    fun reportLinesHaveOnlyCounts() {
        val data = DemoCatalog.build(java.time.LocalDate.of(2026, 11, 12))
        val report = SeedReport()
        SeedItem.entries.forEach { report.created(it) }
        val text = report.lines().joinToString("\n")
        val secrets =
            data.guests.flatMap { listOf(it.fullName, it.cpf) } +
                data.companies.flatMap { listOf(it.legalName, it.tradeName, it.cnpj) } +
                data.hotel.cnpj
        secrets.forEach { assertFalse(text.contains(it), "vazou: $it") }
        assertTrue(text.lines().all { Regex("[^\\d]+: \\d+ criados, \\d+ já existiam").matches(it) })
    }

    @Test
    fun toStringIsDeterministicLabelsAndCountsOnly() {
        val report = SeedReport()
        assertEquals("SeedReport()", report.toString())
        report.created(SeedItem.GUEST)
        report.created(SeedItem.GUEST)
        report.kept(SeedItem.RESERVATION)
        val text = report.toString()
        assertEquals(
            "SeedReport(hóspedes: 2 criados, 0 já existiam; reservas: 0 criados, 1 já existiam)",
            text,
        )
        assertEquals(setOf('2', '0', '1'), text.filter { it.isDigit() }.toSet())
        assertEquals(text, report.toString())
    }

    @Test
    fun duplicatePairLineSaysCreatedOrKeptAfterTheItemsAndBeforeWarnings() {
        val report = SeedReport()
        report.created(SeedItem.GUEST)
        report.warn("algo")
        report.duplicatePair(created = true)
        assertEquals(
            listOf("hóspedes: 1 criados, 0 já existiam", "par de duplicados: criado", "aviso: algo"),
            report.lines(),
        )
        val again = SeedReport()
        again.duplicatePair(created = false)
        assertEquals(listOf("par de duplicados: já existia"), again.lines())
    }

    @Test
    fun staffLineComesAfterTheChecklistTemplateAndBeforeWarnings() {
        val report = SeedReport()
        report.warn("algo")
        report.staff(shifts = 5, employees = 7, entries = 84)
        report.checklistTemplate(created = false, published = false)
        assertEquals(
            listOf(
                "Modelo de checklist: já existia",
                "Escala: 5 turnos, 7 colaboradores, 84 entradas",
                "aviso: algo",
            ),
            report.lines(),
        )
        assertTrue(SeedItem.entries.none { it.label.startsWith("Escala") }, "linha própria, nunca SeedItem")
    }

    @Test
    fun housekeepingTasksLineComesAfterTheStaffAndBeforeWarnings() {
        val report = SeedReport()
        report.warn("algo")
        report.housekeepingTasks(created = 2, kept = 1)
        report.staff(shifts = 5, employees = 7, entries = 84)
        assertEquals(
            listOf(
                "Escala: 5 turnos, 7 colaboradores, 84 entradas",
                "Tarefas de governança: 2 avulsas criadas, 1 já existiam",
                "aviso: algo",
            ),
            report.lines(),
        )
        assertTrue(SeedItem.entries.none { it.label.startsWith("Tarefas") }, "linha própria, nunca SeedItem")
    }
}
