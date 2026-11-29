package com.zeny.desktop.app.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A área "Relatórios" no menu: só com uma das quatro leituras de relatório, entre o fechamento e a gestão. */
class AreasReportsTest {
    private fun ids(permissions: Set<String>) =
        visibleAreas(permissions, IMPLEMENTED_AREAS, devMode = false).map { it.first }

    @Test
    fun reportsAreaNeedsAReportingPermission() {
        listOf(
            "reporting.dashboard.read",
            "reporting.housekeeping.read",
            "reporting.maintenance.read",
            "reporting.archive.read",
        ).forEach { assertEquals(listOf(Area.REPORTS), ids(setOf(it)), it) }
        // A Camareira do seed e quem só exporta as pendências do fechamento não a veem.
        val roomAttendant = setOf("housekeeping.tasks.execute", "checklists.executions.read", "reporting.pending.read")
        assertTrue(Area.REPORTS !in ids(roomAttendant))
        assertEquals(Area.MAINTENANCE.ordinal + 1, Area.REPORTS.ordinal)
        assertEquals(Area.MANAGEMENT.ordinal - 1, Area.REPORTS.ordinal)
        assertEquals("Relatórios", Area.REPORTS.label)
        assertTrue(Area.REPORTS in IMPLEMENTED_AREAS)
    }
}
