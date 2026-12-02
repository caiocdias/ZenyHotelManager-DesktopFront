package com.zeny.desktop.app.management

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.LocalGuestFileToolsFactory
import com.zeny.desktop.app.LocalWindowFrame
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.feedback.EmptyState
import java.util.UUID

/** As abas da seção "Hotel". */
private enum class HotelTab(
    val label: String,
) {
    DATA(HotelSettingsText.TAB_DATA),
    POLICIES(HotelSettingsText.TAB_POLICIES),
    PARAMETERS(HotelSettingsText.TAB_PARAMETERS),
    TAXES(HotelSettingsText.TAB_TAXES),
}

/** As seções da "Gestão" que esta versão tem. */
private enum class ManagementSection(
    val label: String,
) {
    HOTEL(HotelSettingsText.SECTION_HOTEL),
    ROOMS(RoomRegistryText.SECTION_ROOMS),
    RATES(RateRegistryText.SECTION_RATES),
    ROLES(RolesText.SECTION_ROLES),
    USERS(UsersText.SECTION_USERS),
    FINANCE(FinanceText.SECTION_FINANCE),
    HOUSEKEEPING_CONFIG(HousekeepingConfigText.SECTION),
    CHECKLIST_CONFIG(ChecklistConfigText.SECTION),
    STAFF(StaffConfigText.SECTION),
    GROUPS(GroupsText.SECTION_GROUPS),
    FNRH(FnrhText.SECTION_FNRH),
    PRINTING(PrintingText.SECTION),
    PAYMENTS(PaymentProvidersText.SECTION),
    AUDIT(AuditText.SECTION_AUDIT),
    PURGE_SIMULATION(PurgeSimulationText.SECTION),
}

/**
 * A área "Gestão": a seção "Hotel", com `hotel.settings.read`, em quatro abas ("Dados", "Políticas", "Parâmetros" e
 * "Taxas"), a seção "UHs", com `rooms.registry.read`, em quatro abas ("UHs", "Tipos", "Áreas" e "Características"), e
 * a seção "Tarifas", com `rates.plans.read`, em duas abas ("Temporadas" e "Planos"), e a seção "Perfis de acesso", com
 * `iam.roles.read`, e a seção "Usuários", com `iam.users.read`, e a seção "Financeiro", com `billing.codes.read` ou
 * `billing.cashpoints.manage` (abas "Caixas" e "Códigos"), e a seção "Grupos", com `reservations.blocks.read` ou
 * `reservations.availability.read` (aba "Inventário"), e a seção "FNRH", com `fnrh.submissions.read`,
 * `fnrh.settings.manage` ou `fnrh.domains.read` (abas "Fila de envio", "Configuração", "Solicitantes" e
 * "Domínios"), e a seção "Impressão", com `printing.agents.manage` ou `printing.jobs.read` (aba "Agentes", com o
 * primeiro), e a seção "Pagamentos", com `payments.settings.manage` ou `payments.integration.manage` (aba
 * "Configuração", com o primeiro), e a seção "Auditoria", com `audit.read`, e a seção "Expurgo de dados sensíveis", com
 * `guests.purge.simulate`, e a seção "Governança", com `housekeeping.config.read`
 * (abas "Tipos de limpeza" e "Faxinas programadas"), e a seção "Checklists", com `checklists.templates.read` ou
 * `checklists.routines.read` (abas "Modelos", com o primeiro, e "Rotinas", com o segundo), e a seção "Pessoal", com
 * `staff.employees.read` ou `staff.schedule.read` (abas "Setores" e "Turnos", com o primeiro); a escolha da seção
 * mostra só as que o perfil lê. As abas nascem com a chave da porta, do [sessionId] e das [permissions] da casca e
 * fecham ao sair da área, da casca ou da sessão.
 * Enquanto a sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio; sem nenhuma porta, só o
 * aviso; sem nenhuma leitura, `NO_SECTION`.
 * [onHotelChanged] é o que a aba "Dados" chama depois de salvar (a casca relê o nome e o logotipo do topo).
 */
@Composable
fun ManagementArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    onHotelChanged: () -> Unit,
) {
    val sources = rememberSources(connection, permissions)
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val offered =
        listOfNotNull(
            ManagementSection.HOTEL.takeIf { sources.hotel != null && HOTEL_SETTINGS_READ in permissions },
            ManagementSection.ROOMS.takeIf { sources.rooms != null },
            ManagementSection.RATES.takeIf { sources.rates != null },
            ManagementSection.ROLES.takeIf { sources.access != null && IAM_ROLES_READ in permissions },
            ManagementSection.USERS.takeIf { sources.access != null && IAM_USERS_READ in permissions },
            ManagementSection.FINANCE.takeIf { sources.finance != null },
            ManagementSection.HOUSEKEEPING_CONFIG.takeIf { sources.housekeepingConfig != null },
            ManagementSection.CHECKLIST_CONFIG.takeIf { sources.checklistConfig != null },
            ManagementSection.STAFF.takeIf { sources.staffConfig != null },
            ManagementSection.GROUPS.takeIf { sources.groups != null },
            ManagementSection.FNRH.takeIf { sources.fnrh != null },
            ManagementSection.PRINTING.takeIf { sources.printing != null },
            ManagementSection.PAYMENTS.takeIf { sources.payments != null },
            ManagementSection.AUDIT.takeIf { sources.audit != null },
            ManagementSection.PURGE_SIMULATION.takeIf { sources.purgeSimulation != null },
        )
    when {
        sources.none -> {
            Notice(HotelSettingsText.UNAVAILABLE)
        }

        sessionId == null || sessionId != activeSessionId -> {
            Unit
        }

        offered.isEmpty() -> {
            EmptyState(HotelSettingsText.NO_SECTION)
        }

        else -> {
            Sections(offered, sources, sessionId, permissions, onHotelChanged)
        }
    }
}

/** As portas que a conexão oferece; as de cadastro só com a permissão de leitura da seção (sem ela, nem se pede). */
@Composable
private fun rememberSources(
    connection: ServerConnection,
    permissions: Set<String>,
): Sources {
    val hotelSource = remember(connection) { connection.hotelSettingsSource() }
    val readsRooms = ROOMS_REGISTRY_READ in permissions
    val roomsSource = remember(connection, readsRooms) { if (readsRooms) connection.roomRegistrySource() else null }
    val readsRates = RATES_PLANS_READ in permissions
    val ratesSource = remember(connection, readsRates) { if (readsRates) connection.rateRegistrySource() else null }
    val catalogSource = remember(connection, readsRates) { if (readsRates) connection.rateCatalogSource() else null }
    val pricingSource = remember(connection, readsRates) { if (readsRates) connection.ratePricingSource() else null }
    val readsAccess = IAM_ROLES_READ in permissions || IAM_USERS_READ in permissions
    val accessSource = remember(connection, readsAccess) { if (readsAccess) connection.accessSource() else null }
    val readsFinance = readsFinance(permissions)
    val financeSource =
        remember(connection, readsFinance) { if (readsFinance) connection.financeRegistrySource() else null }
    val readsHousekeepingConfig = readsHousekeepingConfig(permissions)
    val housekeepingConfigSource =
        remember(connection, readsHousekeepingConfig) {
            if (readsHousekeepingConfig) connection.housekeepingConfigSource() else null
        }
    val readsChecklistConfig = readsChecklistConfig(permissions)
    val checklistConfigSource =
        remember(connection, readsChecklistConfig) {
            if (readsChecklistConfig) connection.checklistConfigSource() else null
        }
    val readsStaffConfig = readsStaffConfig(permissions)
    val staffConfigSource =
        remember(connection, readsStaffConfig) { if (readsStaffConfig) connection.staffConfigSource() else null }
    val readsGroups = readsGroups(permissions)
    val groupsSource = remember(connection, readsGroups) { if (readsGroups) connection.groupsSource() else null }
    val readsAudit = AUDIT_READ in permissions
    val auditSource = remember(connection, readsAudit) { if (readsAudit) connection.auditSource() else null }
    val purgeSource = rememberPurgeSimulation(connection, permissions)
    val (fnrhSource, fnrhDetail) = rememberFnrh(connection, permissions)
    val readsPrinting = readsPrinting(permissions)
    val printingSource =
        remember(connection, readsPrinting) { if (readsPrinting) connection.printingSource() else null }
    val paymentsSource = rememberPayments(connection, permissions)
    return Sources(
        hotelSource,
        roomsSource,
        ratesSource,
        catalogSource,
        pricingSource,
        accessSource,
        financeSource,
        housekeepingConfigSource,
        checklistConfigSource,
        staffConfigSource,
        groupsSource,
        auditSource,
        fnrhSource,
        fnrhDetail,
        printingSource,
        paymentsSource,
        purgeSource,
    )
}

/** A porta do "Expurgo de dados sensíveis"; sem `guests.purge.simulate`, nem se pede. */
@Composable
private fun rememberPurgeSimulation(
    connection: ServerConnection,
    permissions: Set<String>,
): PurgeSimulationSource? {
    val reads = GUESTS_PURGE_SIMULATE in permissions
    return remember(connection, reads) { if (reads) connection.purgeSimulationSource() else null }
}

/** A porta dos "Pagamentos"; sem `payments.settings.manage` nem `payments.integration.manage`, nem se pede. */
@Composable
private fun rememberPayments(
    connection: ServerConnection,
    permissions: Set<String>,
): PaymentProvidersSource? {
    val readsPayments = readsPayments(permissions)
    return remember(connection, readsPayments) { if (readsPayments) connection.paymentProvidersSource() else null }
}

/** A porta da "FNRH" e, com a fila e `reservations.reservations.read`, o detalhe da reserva que o código abre. */
@Composable
private fun rememberFnrh(
    connection: ServerConnection,
    permissions: Set<String>,
): Pair<FnrhSource?, ReservationDetailState?> {
    val readsFnrh = readsFnrh(permissions)
    val source = remember(connection, readsFnrh) { if (readsFnrh) connection.fnrhSource() else null }
    val scope = rememberCoroutineScope()
    val readsReservation =
        source != null && FNRH_SUBMISSIONS_READ in permissions && DETAIL_RESERVATIONS_READ in permissions
    val reception =
        remember(connection, readsReservation) { if (readsReservation) connection.receptionSource() else null }
    val detail = remember(reception) { reception?.let { ReservationDetailState(it, scope) } }
    DisposableEffect(detail) { onDispose { detail?.close() } }
    return source to detail
}

/** As portas de cada seção; `null` onde a conexão não a oferece. */
@Suppress("LongParameterList") // uma porta por seção
private class Sources(
    val hotel: HotelSettingsSource?,
    val rooms: RoomRegistrySource?,
    val rates: RateRegistrySource?,
    val catalog: RateCatalogSource?,
    val pricing: RatePricingSource?,
    val access: AccessSource?,
    val finance: FinanceRegistrySource?,
    val housekeepingConfig: HousekeepingConfigSource?,
    val checklistConfig: ChecklistConfigSource?,
    val staffConfig: StaffConfigSource?,
    val groups: GroupsSource?,
    val audit: AuditSource?,
    val fnrh: FnrhSource?,
    val fnrhDetail: ReservationDetailState?,
    val printing: PrintingSource?,
    val payments: PaymentProvidersSource?,
    val purgeSimulation: PurgeSimulationSource?,
) {
    /** Nenhuma seção tem porta. */
    val none: Boolean get() =
        hotel == null && rooms == null && rates == null && access == null && finance == null &&
            housekeepingConfig == null && checklistConfig == null && staffConfig == null && groups == null &&
            audit == null && fnrh == null && printing == null && payments == null && purgeSimulation == null
}

@Composable
private fun Sections(
    offered: List<ManagementSection>,
    sources: Sources,
    sessionId: String,
    permissions: Set<String>,
    onHotelChanged: () -> Unit,
) {
    var chosen by remember(sessionId) { mutableStateOf(offered.first()) }
    val section = chosen.takeIf { it in offered } ?: offered.first()
    Column(Modifier.fillMaxSize()) {
        Text(
            "${HotelSettingsText.AREA} · ${section.label}",
            Modifier.padding(start = 16.dp, top = 16.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            offered.forEach {
                FilterChip(
                    selected = section == it,
                    onClick = { chosen = it },
                    label = { Text(it.label) },
                    modifier = Modifier.testTag("management-section-${it.name}"),
                )
            }
        }
        SectionBody(section, sources, sessionId, permissions, onHotelChanged)
    }
}

@Composable
@Suppress("LongParameterList", "CyclomaticComplexMethod") // a seção escolhida, as portas e um ramo por seção
private fun SectionBody(
    section: ManagementSection,
    sources: Sources,
    sessionId: String,
    permissions: Set<String>,
    onHotelChanged: () -> Unit,
) {
    when {
        section == ManagementSection.HOTEL && sources.hotel != null -> {
            HotelSection(sources.hotel, sessionId, permissions, onHotelChanged)
        }

        section == ManagementSection.ROOMS && sources.rooms != null -> {
            RoomsSection(sources.rooms, sessionId, permissions)
        }

        section == ManagementSection.RATES && sources.rates != null -> {
            RatesSection(sources.rates, sources.catalog, sources.pricing, sessionId, permissions)
        }

        section == ManagementSection.ROLES && sources.access != null -> {
            RolesSection(sources.access, sessionId, permissions)
        }

        section == ManagementSection.USERS && sources.access != null -> {
            UsersSection(sources.access, sessionId, permissions)
        }

        section == ManagementSection.FINANCE && sources.finance != null -> {
            FinanceSection(sources.finance, sessionId, permissions)
        }

        section == ManagementSection.HOUSEKEEPING_CONFIG && sources.housekeepingConfig != null -> {
            HousekeepingConfigSection(sources.housekeepingConfig, sessionId, permissions)
        }

        section == ManagementSection.CHECKLIST_CONFIG && sources.checklistConfig != null -> {
            ChecklistConfigSection(sources.checklistConfig, sessionId, permissions)
        }

        section == ManagementSection.STAFF && sources.staffConfig != null -> {
            StaffConfigSection(sources.staffConfig, sessionId, permissions, sources.access)
        }

        section == ManagementSection.GROUPS && sources.groups != null -> {
            GroupsSection(sources.groups, sessionId, permissions)
        }

        section == ManagementSection.FNRH && sources.fnrh != null -> {
            FnrhSection(sources.fnrh, sources.fnrhDetail, sessionId, permissions)
        }

        section == ManagementSection.PRINTING && sources.printing != null -> {
            PrintingSection(sources.printing, sessionId, permissions)
        }

        section == ManagementSection.PAYMENTS && sources.payments != null -> {
            PaymentsSection(sources.payments, sessionId, permissions)
        }

        section == ManagementSection.AUDIT && sources.audit != null -> {
            AuditSection(sources.audit, sessionId)
        }

        section == ManagementSection.PURGE_SIMULATION && sources.purgeSimulation != null -> {
            PurgeSimulationSection(sources.purgeSimulation, sessionId)
        }
    }
}

@Composable
private fun HotelSection(
    source: HotelSettingsSource,
    sessionId: String,
    permissions: Set<String>,
    onHotelChanged: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val frame = LocalWindowFrame.current
    val factory = LocalGuestFileToolsFactory.current
    val files = remember(frame, factory) { factory(frame) }
    val notify by rememberUpdatedState(onHotelChanged)
    val data =
        remember(source, sessionId, permissions) {
            HotelDataState(
                source,
                scope,
                permissions,
                pickLogo = { pickLogoFrom(files.open, files.ui, files.io) },
                onHotelChanged = { notify() },
                newClientFileId = { UUID.randomUUID().toString() },
            )
        }
    DisposableEffect(data) { onDispose { data.close() } }
    val policies = remember(source, sessionId, permissions) { HotelPoliciesState(source, scope, permissions) }
    DisposableEffect(policies) { onDispose { policies.close() } }
    val operational = remember(source, sessionId, permissions) { HotelOperationalState(source, scope, permissions) }
    DisposableEffect(operational) { onDispose { operational.close() } }
    val taxes = remember(source, sessionId, permissions) { HotelTaxState(source, scope, permissions) }
    DisposableEffect(taxes) { onDispose { taxes.close() } }
    var tab by remember(sessionId) { mutableStateOf(HotelTab.DATA) }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab.ordinal) {
            HotelTab.entries.forEach {
                Tab(
                    selected = tab == it,
                    onClick = { tab = it },
                    text = { Text(it.label) },
                    modifier = Modifier.testTag("management-tab-${it.name}"),
                )
            }
        }
        when (tab) {
            HotelTab.DATA -> HotelDataScreen(data)
            HotelTab.POLICIES -> HotelPoliciesScreen(policies)
            HotelTab.PARAMETERS -> HotelOperationalScreen(operational)
            HotelTab.TAXES -> HotelTaxScreen(taxes)
        }
    }
}

@Composable
private fun Notice(message: String) {
    Text(message, Modifier.padding(24.dp), color = MaterialTheme.colorScheme.error)
}
