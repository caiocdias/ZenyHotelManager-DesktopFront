package com.zeny.desktop.app.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ataques à Task 3 (E04). Fixtures lidas dos `templates` dos modelos de role do servidor (somente leitura):
 * /home/caio/repos/ZenyHotelManager/src/main/kotlin/com/zeny/hotel/<modulo>/<Modulo>Permissions.kt
 * (frontdesk, reservations, billing, guests, rooms, iam, hotel, rates). Só entram as permissões que o menu
 * consulta ou que poderiam confundi-lo. Observação do servidor: iam.users.manage, iam.roles.manage e
 * hotel.settings.manage NÃO têm template (só o Administrador as recebe); rates.plans.manage é do Gerente.
 */
class AreasAtaqueTest {
    private val all = Area.entries.toSet()

    // Gerente real: sem iam.*.manage e sem hotel.settings.manage; com rates.plans.manage.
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
            "iam.users.read",
            "iam.roles.read",
            "hotel.settings.read",
            "rates.plans.read",
            "rates.plans.manage",
            "checklists.executions.read",
            "checklists.executions.execute",
            "checklists.templates.read",
            // StaffPermissions.kt do servidor: o Gerente tem staff.employees.read e staff.schedule.read (ALL).
            "staff.employees.read",
            "staff.schedule.read",
            // O Gerente tem maintenance.workorders.read, .request e .manage (ALL) no servidor.
            "maintenance.workorders.read",
            "maintenance.workorders.request",
            "maintenance.workorders.manage",
            // EndOfDayPermissions.kt e ReportingPermissions.kt do servidor: o Gerente tem as três.
            "endofday.runs.read",
            "endofday.runs.execute",
            "reporting.pending.read",
            // ReportingPermissions.kt do servidor: o Gerente (e o Financeiro, no arquivo) tem os quatro de Relatórios.
            "reporting.dashboard.read",
            "reporting.housekeeping.read",
            "reporting.maintenance.read",
            "reporting.archive.read",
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
            "hotel.settings.read",
            "rates.plans.read",
            "rates.discounts.apply",
            // Recepção, Financeiro e Gerente têm endofday.runs.read e reporting.pending.read no servidor.
            "endofday.runs.read",
            "reporting.pending.read",
        )

    private val housekeeper =
        setOf("frontdesk.traces.read", "rooms.status.read", "rooms.registry.read", "rooms.status.manage")

    // Financeiro: sem frontdesk.stays.*, sem rooms.status.read.
    private val finance =
        setOf(
            "reservations.reservations.read",
            "reservations.availability.read",
            "billing.folios.read",
            "billing.cashier.operate",
            "billing.shifts.read",
            "guests.profiles.read",
            "guests.companies.read",
            "hotel.settings.read",
            "rates.plans.read",
            "endofday.runs.read",
            "reporting.pending.read",
        )

    // Manutenção: traces.read, rooms.outoforder.read, rooms.outofservice.manage, rooms.offline.read.
    private val maintenance =
        setOf("frontdesk.traces.read", "rooms.outoforder.read", "rooms.outofservice.manage", "rooms.offline.read")

    private fun seen(
        permissions: Set<String>,
        devMode: Boolean = false,
    ) = visibleAreas(permissions, all, devMode).map { it.first }

    @Test
    fun managerSeesEveryAreaThroughRatesPlansManage() {
        assertEquals(Area.entries, seen(manager))
    }

    @Test
    fun onlyChecklistsExecutionsReadSeesOnlyChecklists() {
        // Manutenção e Garçom (escopo OWN) têm checklists.executions.read; traces.read não abre outra área.
        assertEquals(listOf(Area.CHECKLISTS), seen(setOf("checklists.executions.read")))
        assertEquals(listOf(Area.CHECKLISTS), seen(maintenance + "checklists.executions.read"))
        assertEquals(emptyList(), seen(setOf("checklists.executions.execute", "checklists.templates.read")))
    }

    @Test
    fun managerWithoutRatesPlansManageLosesManagement() {
        assertFalse(Area.MANAGEMENT in seen(manager - "rates.plans.manage"))
    }

    @Test
    fun financeSeesReservationsAccountsGuestsAndEndOfDayOnly() {
        assertEquals(listOf(Area.RESERVATIONS, Area.ACCOUNTS, Area.GUESTS, Area.END_OF_DAY), seen(finance))
    }

    @Test
    fun maintenanceSeesNoArea() {
        assertEquals(emptyList(), seen(maintenance))
    }

    @Test
    fun housekeeperSeesOnlyHousekeepingEvenWithManagePermissionOnRoomStatus() {
        assertEquals(listOf(Area.HOUSEKEEPING), seen(housekeeper))
    }

    @Test
    fun noNonAdministratorRoleSeesManagementWithoutAManagePermission() {
        val managePermissions = Area.MANAGEMENT.permissions
        listOf(receptionist, housekeeper, finance, maintenance, manager).forEach { role ->
            if (role.none { it in managePermissions }) {
                assertFalse(Area.MANAGEMENT in seen(role, devMode = true), "role $role")
            }
        }
    }

    @Test
    fun readPermissionsNeverOpenManagement() {
        val reads =
            setOf("iam.users.read", "iam.roles.read", "hotel.settings.read", "rates.plans.read", "iam.sessions.manage")

        assertEquals(emptyList(), seen(reads, devMode = true))
    }

    @Test
    fun permissionsWithDifferentCaseDoNotMatch() {
        assertEquals(
            emptyList(),
            seen(setOf("FRONTDESK.STAYS.CHECKIN", "Guests.Profiles.Read", "ROOMS.STATUS.READ")),
        )
    }

    @Test
    fun permissionsWithWhitespaceDoNotMatch() {
        assertEquals(
            emptyList(),
            seen(
                setOf(" frontdesk.stays.checkin", "guests.profiles.read ", "rooms.status.read\n", "iam.users.manage\t"),
            ),
        )
    }

    @Test
    fun emptyPermissionsShowNoAreaEvenInDevMode() {
        assertEquals(emptyList(), visibleAreas(emptySet(), all, devMode = false))
        assertEquals(emptyList(), visibleAreas(emptySet(), all, devMode = true))
    }

    @Test
    fun anySinglePermissionOfAnAreaOpensIt() {
        Area.entries.forEach { area ->
            area.permissions.forEach { permission ->
                assertEquals(listOf(area), seen(setOf(permission)), "permissão $permission")
            }
        }
    }

    @Test
    fun devModeWithAllPermissionsMarksEveryNotImplementedAreaAsComingSoon() {
        val result = visibleAreas(Area.entries.flatMap { it.permissions }.toSet(), emptySet(), devMode = true)

        assertEquals(Area.entries.map { it to false }, result)
    }

    @Test
    fun notImplementedAreasAreHiddenWithoutDevModeEvenWithPermission() {
        val everything = Area.entries.flatMap { it.permissions }.toSet()

        assertEquals(emptyList(), visibleAreas(everything, emptySet(), devMode = false))
    }

    @Test
    fun implementedAreaWithoutPermissionStaysHiddenInBothModes() {
        assertEquals(emptyList(), visibleAreas(emptySet(), setOf(Area.MANAGEMENT), devMode = false))
        assertEquals(emptyList(), visibleAreas(emptySet(), setOf(Area.MANAGEMENT), devMode = true))
    }

    @Test
    fun orderIsStableAcrossCallsAndInputOrder() {
        val permissions = Area.entries.flatMap { it.permissions }
        val first = visibleAreas(permissions.toSet(), all, devMode = true)
        val reversed = visibleAreas(permissions.reversed().toSet(), all, devMode = true)
        val ids = first.map { it.first.id }

        assertEquals(first, reversed)
        assertEquals(
            listOf(
                "recepcao",
                "reservas",
                "contas",
                "hospedes",
                "governanca",
                "checklists",
                "escala",
                "fechamento",
                "manutencao",
                "relatorios",
                "gestao",
            ),
            ids,
        )
    }

    @Test
    fun areaIdsAreUniqueAndLabelsNonBlank() {
        val ids = Area.entries.map { it.id }

        assertEquals(Area.entries.size, ids.toSet().size)
        assertTrue(Area.entries.all { it.label.isNotBlank() && it.permissions.isNotEmpty() })
    }

    @Test
    fun noPermissionBelongsToTwoAreas() {
        val flat = Area.entries.flatMap { it.permissions }

        assertEquals(flat.size, flat.toSet().size)
    }

    // Os modelos reais dão as execuções de checklist à Governanta (ALL), à Manutenção e ao Garçom (OWN), e os modelos
    // de checklist só à Governanta e ao Gerente (ChecklistsPermissions.kt do servidor). As fixtures acima são de antes
    // da E03 e não as têm; estas os acrescentam sem mudá-las.
    private val checklistsManager =
        setOf("checklists.executions.read", "checklists.executions.execute", "checklists.templates.read")
    private val checklistsExecutor = setOf("checklists.executions.read", "checklists.executions.execute")

    /** O conjunto da Governanta da E03, sem as permissões de staff (`staff.*`): o real, com elas, é o teste da E06. */
    @Test
    fun realHousekeeperSeesHousekeepingAndChecklists() {
        assertEquals(listOf(Area.HOUSEKEEPING, Area.CHECKLISTS), seen(housekeeper + checklistsManager))
    }

    /** O conjunto da Manutenção da E03, sem as permissões de staff (`staff.*`): o real, com elas, é o teste da E06. */
    @Test
    fun realMaintenanceSeesOnlyChecklists() {
        assertEquals(listOf(Area.CHECKLISTS), seen(maintenance + checklistsExecutor))
    }

    @Test
    fun checklistsExecuteOrTemplatesReadAloneDoNotOpenChecklists() {
        assertEquals(emptyList(), seen(setOf("checklists.executions.execute")))
        assertEquals(emptyList(), seen(setOf("checklists.templates.read")))
        // templates.manage abre a Gestão (E08), mas continua sem abrir a área de execução "Checklists".
        assertEquals(
            listOf(Area.MANAGEMENT),
            seen(setOf("checklists.templates.manage", "checklists.routines.read")),
        )
    }

    @Test
    fun checklistsRoutinesManageAloneOpensOnlyManagement() {
        assertEquals(listOf(Area.MANAGEMENT), seen(setOf("checklists.routines.manage")))
        assertFalse(Area.CHECKLISTS in seen(setOf("checklists.routines.manage", "checklists.templates.manage")))
    }

    @Test
    fun checklistsConfigReadAloneOpensNoArea() {
        assertEquals(emptyList(), seen(setOf("checklists.templates.read")))
        assertEquals(emptyList(), seen(setOf("checklists.routines.read")))
        assertEquals(emptyList(), seen(setOf("checklists.templates.read", "checklists.routines.read")))
    }

    // StaffPermissions.kt do servidor: Gerente e Governanta têm staff.employees.read e staff.schedule.read (ALL);
    // Camareira, Manutenção e Garçom têm staff.schedule.read (OWN, mesmo código); a Recepção não tem nenhuma.
    private val staffReaders = setOf("staff.employees.read", "staff.schedule.read")

    @Test
    fun staffScheduleReadAloneShowsOnlySchedule() {
        assertEquals(listOf(Area.SCHEDULE), seen(setOf("staff.schedule.read")))
        assertEquals(listOf(Area.SCHEDULE), seen(setOf("staff.schedule.read"), devMode = true))
    }

    @Test
    fun staffEmployeesReadOrScheduleManageAloneDoNotOpenSchedule() {
        assertEquals(emptyList(), seen(setOf("staff.employees.read")))
        val manageOnly = seen(setOf("staff.employees.manage", "staff.schedule.manage"))
        assertFalse(Area.SCHEDULE in manageOnly)
        assertEquals(listOf(Area.MANAGEMENT), manageOnly)
    }

    @Test
    fun receptionistDoesNotSeeSchedule() {
        assertFalse(Area.SCHEDULE in seen(receptionist, devMode = true))
        assertFalse(Area.SCHEDULE in seen(receptionist + checklistsExecutor, devMode = true))
    }

    @Test
    fun realHousekeeperSeesHousekeepingChecklistsAndSchedule() {
        assertEquals(
            listOf(Area.HOUSEKEEPING, Area.CHECKLISTS, Area.SCHEDULE),
            seen(housekeeper + checklistsManager + staffReaders),
        )
    }

    @Test
    fun realMaintenanceWithOwnScheduleSeesChecklistsAndSchedule() {
        assertEquals(
            listOf(Area.CHECKLISTS, Area.SCHEDULE),
            seen(maintenance + checklistsExecutor + "staff.schedule.read"),
        )
    }

    @Test
    fun endOfDayOpensWithEitherPermissionAloneAndOnlyThem() {
        assertEquals(listOf(Area.END_OF_DAY), seen(setOf("endofday.runs.read")))
        assertEquals(listOf(Area.END_OF_DAY), seen(setOf("reporting.pending.read")))
        assertEquals(listOf(Area.END_OF_DAY), seen(setOf("endofday.runs.read", "reporting.pending.read")))
        assertEquals(emptyList(), seen(setOf("endofday.runs.execute", "reporting.pending.manage")))
        assertEquals(emptyList(), seen(setOf("ENDOFDAY.RUNS.READ", " reporting.pending.read")))
    }

    @Test
    fun maintenanceAppearsOnlyWithWorkOrdersRead() {
        assertEquals(setOf("maintenance.workorders.read"), Area.MAINTENANCE.permissions)
        assertEquals("manutencao", Area.MAINTENANCE.id)
        assertEquals(listOf(Area.MAINTENANCE), seen(setOf("maintenance.workorders.read")))
        assertEquals(emptyList(), seen(setOf("maintenance.workorders.request", "maintenance.workorders.manage")))
        assertFalse(Area.MAINTENANCE in seen(manager - "maintenance.workorders.read"))
        assertTrue(Area.MAINTENANCE in IMPLEMENTED_AREAS)
    }

    @Test
    fun endOfDaySitsBetweenScheduleAndReportsAndReportsBeforeManagement() {
        val entries = Area.entries
        assertEquals(entries.indexOf(Area.SCHEDULE) + 1, entries.indexOf(Area.END_OF_DAY))
        assertEquals(entries.indexOf(Area.END_OF_DAY) + 1, entries.indexOf(Area.MAINTENANCE))
        assertEquals(entries.indexOf(Area.MAINTENANCE) + 1, entries.indexOf(Area.REPORTS))
        assertEquals(entries.indexOf(Area.REPORTS) + 1, entries.indexOf(Area.MANAGEMENT))
        assertEquals(setOf("endofday.runs.read", "reporting.pending.read"), Area.END_OF_DAY.permissions)
        assertEquals("Fechamento do dia", Area.END_OF_DAY.label)
    }

    @Test
    fun pendingReadAloneOpensEndOfDayButNotReports() {
        // reporting.pending.read é do Fechamento do dia; Relatórios exige os quatro reporting.* próprios.
        val result = seen(setOf("reporting.pending.read"))

        assertEquals(listOf(Area.END_OF_DAY), result)
        assertFalse(Area.REPORTS in result)
    }

    @Test
    fun endOfDayIsAnImplementedArea() {
        assertTrue(Area.END_OF_DAY in IMPLEMENTED_AREAS)
        val result = visibleAreas(setOf("endofday.runs.read"), IMPLEMENTED_AREAS, devMode = false)

        assertEquals(listOf(Area.END_OF_DAY to true), result)
    }
}
