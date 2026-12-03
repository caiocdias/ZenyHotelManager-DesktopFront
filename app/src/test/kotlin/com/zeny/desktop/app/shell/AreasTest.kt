package com.zeny.desktop.app.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AreasTest {
    // Fixtures lidas dos `templates = mapOf(RoleTemplate.X to ...)` dos modelos de role do servidor
    // (somente leitura):
    // /home/caio/repos/ZenyHotelManager/src/main/kotlin/com/zeny/hotel/<modulo>/<Modulo>Permissions.kt
    // (frontdesk, reservations, billing, guests, rooms, iam, hotel, rates). Só entram as permissões que
    // o menu consulta ou que poderiam confundi-lo (as de leitura vizinhas); o Administrador recebe todas.
    // O Gerente real não tem iam.users.manage, iam.roles.manage nem hotel.settings.manage (só o Administrador):
    // ele chega a Gestão por rates.plans.manage (RatesPermissions.kt; IamPermissions.kt só lhe dá as leituras).
    private val everyMenuPermission = Area.entries.flatMap { it.permissions }.toSet()

    private val administrator =
        everyMenuPermission +
            setOf("frontdesk.traces.read", "hotel.settings.read", "rates.plans.read", "rooms.registry.read")

    private val manager =
        setOf(
            "frontdesk.stays.checkin",
            "frontdesk.stays.checkout",
            "frontdesk.traces.read",
            "reservations.reservations.read",
            "billing.folios.read",
            "billing.cashier.operate",
            "guests.profiles.read",
            "rooms.status.read",
            "rooms.registry.read",
            "iam.permissions.read",
            "iam.roles.read",
            "iam.users.read",
            "iam.sessions.manage",
            "rates.plans.manage",
            "hotel.settings.read",
            "checklists.executions.read",
            "checklists.executions.execute",
            "checklists.templates.read",
            "staff.employees.read",
            "staff.schedule.read",
            "endofday.runs.read",
            "endofday.runs.execute",
            "reporting.pending.read",
        )

    private val receptionist =
        setOf(
            "frontdesk.stays.checkin",
            "frontdesk.stays.checkout",
            "frontdesk.traces.read",
            "reservations.reservations.read",
            "billing.folios.read",
            "billing.cashier.operate",
            "guests.profiles.read",
            "rooms.status.read",
            "rooms.registry.read",
            "housekeeping.tasks.read",
            "housekeeping.tasks.request",
            "hotel.settings.read",
            "rates.plans.read",
            "endofday.runs.read",
            "reporting.pending.read",
        )

    private val housekeeper =
        setOf(
            "frontdesk.traces.read",
            "rooms.status.read",
            "rooms.registry.read",
            "housekeeping.tasks.read",
            "housekeeping.assignments.manage",
            "checklists.executions.read",
            "checklists.executions.execute",
            "checklists.templates.read",
            "staff.employees.read",
            "staff.schedule.read",
        )

    private fun ids(result: List<Pair<Area, Boolean>>) = result.map { it.first }

    @Test
    fun adminSeesEveryArea() {
        val result = visibleAreas(administrator, Area.entries.toSet(), devMode = false)

        assertEquals(Area.entries, ids(result))
        assertTrue(result.all { it.second })
    }

    @Test
    fun receptionistSeesFrontOfficeNotManagement() {
        val seen = ids(visibleAreas(receptionist, Area.entries.toSet(), devMode = false))

        assertEquals(
            listOf(
                Area.RECEPTION,
                Area.RESERVATIONS,
                Area.ACCOUNTS,
                Area.GUESTS,
                Area.HOUSEKEEPING,
                Area.END_OF_DAY,
            ),
            seen,
        )
        assertFalse(Area.MANAGEMENT in seen)
    }

    @Test
    fun managementIsImplementedButReadAloneDoesNotOpenIt() {
        assertTrue(Area.MANAGEMENT in IMPLEMENTED_AREAS)
        assertEquals(emptyList(), ids(visibleAreas(setOf("hotel.settings.read"), IMPLEMENTED_AREAS, devMode = false)))
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("rates.plans.manage"), IMPLEMENTED_AREAS, devMode = false)),
        )
    }

    @Test
    fun roomsRegistryManageOpensManagementButReadAloneDoesNot() {
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("rooms.registry.manage"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertEquals(emptyList(), ids(visibleAreas(setOf("rooms.registry.read"), IMPLEMENTED_AREAS, devMode = false)))
        assertTrue("rooms.registry.manage" in Area.MANAGEMENT.permissions)
        assertFalse("rooms.registry.read" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun ratesPricesManageOpensManagementButRatesPlansReadAloneDoesNot() {
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("rates.prices.manage"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertEquals(emptyList(), ids(visibleAreas(setOf("rates.plans.read"), IMPLEMENTED_AREAS, devMode = false)))
        assertTrue("rates.prices.manage" in Area.MANAGEMENT.permissions)
        assertFalse("rates.plans.read" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun restrictionsManageOpensManagement() {
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("rates.restrictions.manage"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertTrue("rates.restrictions.manage" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun cashPointsManageAndCodesManageOpenManagementButCodesReadAloneDoesNot() {
        for (permission in listOf("billing.cashpoints.manage", "billing.codes.manage")) {
            assertEquals(
                listOf(Area.MANAGEMENT),
                ids(visibleAreas(setOf(permission), IMPLEMENTED_AREAS, devMode = false)),
                permission,
            )
            assertTrue(permission in Area.MANAGEMENT.permissions)
        }
        assertEquals(emptyList(), ids(visibleAreas(setOf("billing.codes.read"), IMPLEMENTED_AREAS, devMode = false)))
        assertFalse("billing.codes.read" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun groupsPermissionsOpenManagement() {
        for (permission in listOf(
            "reservations.blocks.manage",
            "reservations.blocks.pickup",
            "reservations.inventory.manage",
        )) {
            assertEquals(
                listOf(Area.MANAGEMENT),
                ids(visibleAreas(setOf(permission), IMPLEMENTED_AREAS, devMode = false)),
                permission,
            )
            assertTrue(permission in Area.MANAGEMENT.permissions)
        }
    }

    @Test
    fun auditReadAloneOpensManagement() {
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("audit.read"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertTrue("audit.read" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun purgeSimulateAloneOpensManagementAndOldRolesSeeTheSameAreas() {
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("guests.purge.simulate"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertTrue("guests.purge.simulate" in Area.MANAGEMENT.permissions)
        val receptionist = setOf("frontdesk.stays.checkin", "reservations.reservations.read")
        val oldManager = setOf("audit.read", "hotel.settings.manage")
        listOf(receptionist, oldManager).forEach { role ->
            assertTrue("guests.purge.simulate" !in role)
            assertEquals(
                ids(visibleAreas(role, IMPLEMENTED_AREAS, devMode = false)),
                ids(visibleAreas(role - "guests.purge.simulate", IMPLEMENTED_AREAS, devMode = false)),
                role.toString(),
            )
        }
        assertTrue(Area.MANAGEMENT !in ids(visibleAreas(receptionist, IMPLEMENTED_AREAS, devMode = false)))
        assertTrue(Area.MANAGEMENT in ids(visibleAreas(oldManager, IMPLEMENTED_AREAS, devMode = false)))
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("audit.read"), IMPLEMENTED_AREAS, devMode = false)),
        )
    }

    @Test
    fun eachStaffManagePermissionAloneOpensManagement() {
        listOf("staff.employees.manage", "staff.schedule.manage").forEach {
            assertEquals(listOf(Area.MANAGEMENT), ids(visibleAreas(setOf(it), IMPLEMENTED_AREAS, devMode = false)), it)
            assertTrue(it in Area.MANAGEMENT.permissions)
        }
    }

    @Test
    fun housekeepingConfigManageAloneOpensManagement() {
        assertEquals(
            listOf(Area.MANAGEMENT),
            ids(visibleAreas(setOf("housekeeping.config.manage"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertTrue("housekeeping.config.manage" in Area.MANAGEMENT.permissions)
    }

    @Test
    fun eachChecklistConfigManagePermissionAloneOpensManagement() {
        listOf("checklists.templates.manage", "checklists.routines.manage").forEach {
            assertEquals(
                listOf(Area.MANAGEMENT),
                ids(visibleAreas(setOf(it), IMPLEMENTED_AREAS, devMode = false)),
                it,
            )
            assertTrue(it in Area.MANAGEMENT.permissions)
        }
        listOf("checklists.templates.read", "checklists.routines.read").forEach {
            assertEquals(emptyList(), ids(visibleAreas(setOf(it), IMPLEMENTED_AREAS, devMode = false)), it)
        }
    }

    @Test
    fun eachFnrhPermissionAloneOpensManagement() {
        listOf(
            "fnrh.settings.manage",
            "fnrh.submissions.read",
            "fnrh.submissions.manage",
            "fnrh.domains.read",
        ).forEach {
            assertEquals(
                listOf(Area.MANAGEMENT),
                ids(visibleAreas(setOf(it), IMPLEMENTED_AREAS, devMode = false)),
                it,
            )
        }
    }

    @Test
    fun eachPrintingPermissionAloneOpensManagement() {
        listOf("printing.agents.manage", "printing.jobs.read").forEach {
            assertEquals(
                listOf(Area.MANAGEMENT),
                ids(visibleAreas(setOf(it), IMPLEMENTED_AREAS, devMode = false)),
                it,
            )
        }
    }

    @Test
    fun eachPaymentsPermissionAloneOpensManagement() {
        listOf("payments.settings.manage", "payments.integration.manage").forEach {
            assertEquals(
                listOf(Area.MANAGEMENT),
                ids(visibleAreas(setOf(it), IMPLEMENTED_AREAS, devMode = false)),
                it,
            )
        }
    }

    @Test
    fun managerSeesManagement() {
        assertTrue(Area.MANAGEMENT in ids(visibleAreas(manager, Area.entries.toSet(), devMode = false)))
        val withoutPlans = manager - "rates.plans.manage"
        assertFalse(Area.MANAGEMENT in ids(visibleAreas(withoutPlans, Area.entries.toSet(), devMode = false)))
    }

    @Test
    fun guestsAreaIsOfferedWithCompaniesReadAlone() {
        assertEquals(
            listOf(Area.GUESTS),
            ids(visibleAreas(setOf("guests.companies.read"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(
            listOf(Area.GUESTS),
            ids(visibleAreas(setOf("guests.profiles.read"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(
            emptyList(),
            ids(visibleAreas(setOf("guests.companies.manage"), Area.entries.toSet(), devMode = false)),
        )
    }

    @Test
    fun housekeeperDoesNotSeeReception() {
        val seen = ids(visibleAreas(housekeeper, Area.entries.toSet(), devMode = false))

        assertEquals(listOf(Area.HOUSEKEEPING, Area.CHECKLISTS, Area.SCHEDULE), seen)
    }

    /** A Camareira, a Manutenção e o Garçom executam os checklists deles: a área vem só com a leitura das execuções. */
    @Test
    fun checklistsAreOfferedWithExecutionsRead() {
        assertEquals(
            listOf(Area.CHECKLISTS),
            ids(visibleAreas(setOf("checklists.executions.read"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(
            emptyList(),
            ids(visibleAreas(setOf("checklists.executions.execute"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(Area.HOUSEKEEPING.ordinal + 1, Area.CHECKLISTS.ordinal, "fora da ordem do menu")
        assertEquals("Checklists", Area.CHECKLISTS.label)
    }

    /** A escala vem com a leitura da escala (`ALL` ou `OWN`); a leitura dos colaboradores sozinha não a oferece. */
    @Test
    fun scheduleIsOfferedWithScheduleRead() {
        assertEquals(
            listOf(Area.SCHEDULE),
            ids(visibleAreas(setOf("staff.schedule.read"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(
            emptyList(),
            ids(visibleAreas(setOf("staff.employees.read"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(Area.CHECKLISTS.ordinal + 1, Area.SCHEDULE.ordinal, "fora da ordem do menu")
        assertEquals("Escala", Area.SCHEDULE.label)
    }

    /** O fechamento vem com qualquer uma das duas leituras; executar sozinho não o oferece. */
    @Test
    fun endOfDayIsOfferedWithEitherRead() {
        listOf("endofday.runs.read", "reporting.pending.read").forEach {
            assertEquals(listOf(Area.END_OF_DAY), ids(visibleAreas(setOf(it), Area.entries.toSet(), devMode = false)))
        }
        assertEquals(
            emptyList(),
            ids(visibleAreas(setOf("endofday.runs.execute"), Area.entries.toSet(), devMode = false)),
        )
        assertEquals(Area.SCHEDULE.ordinal + 1, Area.END_OF_DAY.ordinal, "fora da ordem do menu")
        assertEquals(Area.MAINTENANCE.ordinal - 1, Area.END_OF_DAY.ordinal, "fora da ordem do menu")
        assertEquals("fechamento", Area.END_OF_DAY.id)
        assertEquals("Fechamento do dia", Area.END_OF_DAY.label)
    }

    /**
     * A Governança vem com o mapa ou com a leitura das tarefas (a Recepção, a Governanta e o Gerente); a Camareira, só
     * com a execução das tarefas dela, não a vê (ADR 0015).
     */
    @Test
    fun housekeepingIsOfferedWithStatusOrTasksRead() {
        listOf("rooms.status.read", "housekeeping.tasks.read").forEach {
            assertEquals(
                listOf(Area.HOUSEKEEPING),
                ids(visibleAreas(setOf(it), Area.entries.toSet(), devMode = false)),
            )
        }
        val roomAttendant = setOf("housekeeping.tasks.execute", "checklists.executions.read")
        assertEquals(listOf(Area.CHECKLISTS), ids(visibleAreas(roomAttendant, Area.entries.toSet(), devMode = false)))
        listOf("housekeeping.tasks.request", "housekeeping.assignments.manage", "housekeeping.config.read").forEach {
            assertEquals(emptyList(), ids(visibleAreas(setOf(it), Area.entries.toSet(), devMode = false)))
        }
    }

    @Test
    fun unknownPermissionsAreIgnored() {
        val result = visibleAreas(setOf("nao.existe.nada", "frontdesk.traces.read"), Area.entries.toSet(), false)

        assertEquals(emptyList(), result)
    }

    @Test
    fun notImplementedHiddenOutsideDevMode() {
        val implemented = setOf(Area.RESERVATIONS)

        assertEquals(
            listOf(Area.RESERVATIONS to true),
            visibleAreas(administrator, implemented, devMode = false),
        )
        val dev = visibleAreas(administrator, implemented, devMode = true)
        assertEquals(Area.entries, ids(dev))
        assertEquals(Area.entries.map { it in implemented }, dev.map { it.second })
    }

    @Test
    fun devModeStillHidesAreasWithoutPermission() {
        assertEquals(
            listOf(Area.HOUSEKEEPING to false, Area.CHECKLISTS to false, Area.SCHEDULE to false),
            visibleAreas(housekeeper, emptySet(), devMode = true),
        )
    }

    @Test
    fun orderFollowsEnum() {
        val shuffled = administrator.toList().shuffled(kotlin.random.Random(7)).toSet()

        assertEquals(Area.entries, ids(visibleAreas(shuffled, Area.entries.toSet(), devMode = true)))
    }

    @Test
    fun everyAreaIsImplemented() {
        assertEquals(
            setOf(
                Area.RECEPTION,
                Area.RESERVATIONS,
                Area.ACCOUNTS,
                Area.GUESTS,
                Area.HOUSEKEEPING,
                Area.CHECKLISTS,
                Area.SCHEDULE,
                Area.END_OF_DAY,
                Area.MAINTENANCE,
                Area.REPORTS,
                Area.MANAGEMENT,
            ),
            IMPLEMENTED_AREAS,
        )
    }

    @Test
    fun maintenanceSitsBetweenEndOfDayAndReportsAndIsImplemented() {
        val entries = Area.entries
        assertEquals(entries.indexOf(Area.END_OF_DAY) + 1, entries.indexOf(Area.MAINTENANCE))
        assertEquals(entries.indexOf(Area.MAINTENANCE) + 1, entries.indexOf(Area.REPORTS))
        assertEquals("manutencao", Area.MAINTENANCE.id)
        assertEquals("Manutenção", Area.MAINTENANCE.label)
        assertEquals(setOf("maintenance.workorders.read"), Area.MAINTENANCE.permissions)
        assertTrue(Area.MAINTENANCE in IMPLEMENTED_AREAS)
        assertEquals(
            listOf(Area.MAINTENANCE),
            ids(visibleAreas(setOf("maintenance.workorders.read"), IMPLEMENTED_AREAS, devMode = false)),
        )
        assertEquals(emptyList(), ids(visibleAreas(setOf("maintenance.workorders.request"), IMPLEMENTED_AREAS, false)))
    }
}
