@file:Suppress("MatchingDeclarationName") // o plano nomeia o arquivo Areas.kt; ele agrupa Area e as funções

package com.zeny.desktop.app.shell

/** Áreas do menu lateral; cada uma aparece com qualquer uma das suas permissões. */
enum class Area(
    val id: String,
    val label: String,
    val permissions: Set<String>,
) {
    RECEPTION("recepcao", "Recepção", setOf("frontdesk.stays.checkin", "frontdesk.stays.checkout")),
    RESERVATIONS("reservas", "Reservas", setOf("reservations.reservations.read")),
    ACCOUNTS("contas", "Contas e caixa", setOf("billing.folios.read", "billing.cashier.operate")),
    GUESTS("hospedes", "Hóspedes", setOf("guests.profiles.read", "guests.companies.read")),
    HOUSEKEEPING("governanca", "Governança", setOf("rooms.status.read", "housekeeping.tasks.read")),
    CHECKLISTS("checklists", "Checklists", setOf("checklists.executions.read")),
    SCHEDULE("escala", "Escala", setOf("staff.schedule.read")),
    END_OF_DAY("fechamento", "Fechamento do dia", setOf("endofday.runs.read", "reporting.pending.read")),
    MAINTENANCE("manutencao", "Manutenção", setOf("maintenance.workorders.read")),
    REPORTS(
        "relatorios",
        "Relatórios",
        setOf(
            "reporting.dashboard.read",
            "reporting.housekeeping.read",
            "reporting.maintenance.read",
            "reporting.archive.read",
        ),
    ),
    MANAGEMENT(
        "gestao",
        "Gestão",
        setOf(
            "iam.users.manage",
            "iam.roles.manage",
            "hotel.settings.manage",
            "rates.plans.manage",
            "rooms.registry.manage",
            "rates.prices.manage",
            "rates.restrictions.manage",
            "billing.cashpoints.manage",
            "billing.codes.manage",
            "reservations.blocks.manage",
            "reservations.blocks.pickup",
            "reservations.inventory.manage",
            "housekeeping.config.manage",
            "checklists.templates.manage",
            "checklists.routines.manage",
            "staff.employees.manage",
            "staff.schedule.manage",
            "audit.read",
            "guests.purge.simulate",
            "fnrh.settings.manage",
            "fnrh.domains.read",
            "fnrh.submissions.read",
            "fnrh.submissions.manage",
            "printing.agents.manage",
            "printing.jobs.read",
            "payments.settings.manage",
            "payments.integration.manage",
        ),
    ),
}

/**
 * Áreas já construídas: a Recepção, com o painel do dia (M2), as Reservas, com a busca (M3), Contas e caixa, com o
 * turno de caixa (M4), os Hóspedes, com a busca e o perfil (M5), a Governança, com o mapa de UHs (E06) e as tarefas
 * do dia (M6 E09), os Checklists, com a execução (M6 E03), a Escala, com a escala do dia (M6 E06), e o Fechamento do
 * dia, com as pendências antes de fechar (M6 E08), a Manutenção, com as ordens de serviço (M6 E12), os Relatórios,
 * com o painel do dia e o arquivo do fechamento (M6 E13), e a Gestão, com as seções "Hotel" (M7 E06), "UHs" (M7 E01) e
 * "Financeiro" (M7 E07) e "Grupos" (M7 E04) e "Auditoria" e "FNRH" (M7 E10) e "Governança" (M7 E13) e
 * "Checklists" (M7 E08) e "Pessoal" (M7 E09) e "Impressão" (M7 E12) e "Pagamentos" (M7 E14) e
 * "Expurgo de dados sensíveis" (M8 E07).
 */
val IMPLEMENTED_AREAS: Set<Area> =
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
    )

/**
 * Áreas que o usuário pode ver, na ordem do enum, com `true` quando já estão implementadas.
 * Fora do modo de desenvolvimento só aparecem as implementadas; nele, as demais vêm com `false` ("em breve").
 */
fun visibleAreas(
    permissions: Set<String>,
    implemented: Set<Area>,
    devMode: Boolean,
): List<Pair<Area, Boolean>> =
    Area.entries
        .filter { area -> area.permissions.any { it in permissions } }
        .map { it to (it in implemented) }
        .filter { (_, isImplemented) -> isImplemented || devMode }
