@file:Suppress("TooManyFunctions") // detekt: a casca reúne a raiz e uma composição por área

package com.zeny.desktop.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.zeny.desktop.app.account.MySessionsDialog
import com.zeny.desktop.app.account.MySessionsState
import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.app.approval.LocalApprovalCoordinator
import com.zeny.desktop.app.approval.LocalApprovalCoordinatorOrNull
import com.zeny.desktop.app.cashier.CashierScreen
import com.zeny.desktop.app.cashier.CashierState
import com.zeny.desktop.app.checklists.ChecklistExecutionState
import com.zeny.desktop.app.checklists.ChecklistListState
import com.zeny.desktop.app.checklists.ChecklistReportsState
import com.zeny.desktop.app.checklists.ChecklistText
import com.zeny.desktop.app.checklists.ChecklistsScreen
import com.zeny.desktop.app.checklists.PhotoPort
import com.zeny.desktop.app.checklists.photoPortOf
import com.zeny.desktop.app.endofday.EndOfDayArea
import com.zeny.desktop.app.endofday.EndOfDaySession
import com.zeny.desktop.app.endofday.LocalEndOfDaySession
import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.ExpiringPreAuthorizationsScreen
import com.zeny.desktop.app.folio.ExpiringPreAuthorizationsState
import com.zeny.desktop.app.folio.FolioAccounts
import com.zeny.desktop.app.folio.FolioListScreen
import com.zeny.desktop.app.folio.FolioSource
import com.zeny.desktop.app.folio.FolioWiring
import com.zeny.desktop.app.folio.pdfKind
import com.zeny.desktop.app.folio.statementCards
import com.zeny.desktop.app.guests.CompanyArea
import com.zeny.desktop.app.guests.CompanySearchState
import com.zeny.desktop.app.guests.GuestApprovals
import com.zeny.desktop.app.guests.GuestFileTools
import com.zeny.desktop.app.guests.GuestProfileDialog
import com.zeny.desktop.app.guests.GuestSearchState
import com.zeny.desktop.app.guests.GuestText
import com.zeny.desktop.app.guests.GuestsScreen
import com.zeny.desktop.app.housekeeping.DamageReportsState
import com.zeny.desktop.app.housekeeping.HousekeepingExecutionSource
import com.zeny.desktop.app.housekeeping.HousekeepingPlanState
import com.zeny.desktop.app.housekeeping.HousekeepingRequestFormState
import com.zeny.desktop.app.housekeeping.HousekeepingTasksSource
import com.zeny.desktop.app.housekeeping.HousekeepingTasksState
import com.zeny.desktop.app.housekeeping.HousekeepingText
import com.zeny.desktop.app.housekeeping.LostAndFoundState
import com.zeny.desktop.app.housekeeping.OccurrencesSource
import com.zeny.desktop.app.housekeeping.OpenInspections
import com.zeny.desktop.app.login.LoginScreen
import com.zeny.desktop.app.login.LoginState
import com.zeny.desktop.app.login.PasswordChangeScreen
import com.zeny.desktop.app.login.PasswordChangeState
import com.zeny.desktop.app.maintenance.MaintenanceScreen
import com.zeny.desktop.app.maintenance.MaintenanceText
import com.zeny.desktop.app.maintenance.WorkOrdersState
import com.zeny.desktop.app.management.ManagementArea
import com.zeny.desktop.app.notifications.NotificationPreferencesDialog
import com.zeny.desktop.app.notifications.NotificationPreferencesState
import com.zeny.desktop.app.notifications.NotificationsBell
import com.zeny.desktop.app.notifications.NotificationsSource
import com.zeny.desktop.app.notifications.NotificationsState
import com.zeny.desktop.app.reception.CheckInSeed
import com.zeny.desktop.app.reception.CheckInState
import com.zeny.desktop.app.reception.DayPanelState
import com.zeny.desktop.app.reception.DocumentPrintState
import com.zeny.desktop.app.reception.DocumentTarget
import com.zeny.desktop.app.reception.GuestProfileOpener
import com.zeny.desktop.app.reception.PdfKind
import com.zeny.desktop.app.reception.ReceptionNotice
import com.zeny.desktop.app.reception.ReceptionScreen
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.app.reception.ReceptionTraces
import com.zeny.desktop.app.reception.RegistrationCardState
import com.zeny.desktop.app.reception.RegistrationCards
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.reception.RoomMoveState
import com.zeny.desktop.app.reception.StayDepositFollowUpState
import com.zeny.desktop.app.reception.StayDepositOptionState
import com.zeny.desktop.app.reception.UndoCheckInState
import com.zeny.desktop.app.reception.WalkInState
import com.zeny.desktop.app.reports.ReportsArea
import com.zeny.desktop.app.reservations.AvailabilityScreen
import com.zeny.desktop.app.reservations.AvailabilitySource
import com.zeny.desktop.app.reservations.AvailabilityState
import com.zeny.desktop.app.reservations.NewReservationState
import com.zeny.desktop.app.reservations.PendingListsState
import com.zeny.desktop.app.reservations.PendingSource
import com.zeny.desktop.app.reservations.PendingTab
import com.zeny.desktop.app.reservations.QuoteState
import com.zeny.desktop.app.reservations.QuotedStay
import com.zeny.desktop.app.reservations.ReservationCancelState
import com.zeny.desktop.app.reservations.ReservationChangeState
import com.zeny.desktop.app.reservations.ReservationConfirmState
import com.zeny.desktop.app.reservations.ReservationReactivateState
import com.zeny.desktop.app.reservations.ReservationSearchState
import com.zeny.desktop.app.reservations.ReservationsActions
import com.zeny.desktop.app.reservations.ReservationsScreen
import com.zeny.desktop.app.reservations.asCards
import com.zeny.desktop.app.reservations.rememberNewReservationHost
import com.zeny.desktop.app.rooms.ApproveBlock
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.HousekeepingTabs
import com.zeny.desktop.app.rooms.OutOfOrderFormState
import com.zeny.desktop.app.rooms.OutOfOrderListState
import com.zeny.desktop.app.rooms.RoomMapState
import com.zeny.desktop.app.rooms.RoomsSource
import com.zeny.desktop.app.schedule.ScheduleScreen
import com.zeny.desktop.app.schedule.ScheduleState
import com.zeny.desktop.app.schedule.ScheduleText
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.app.shell.Area
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.app.shell.ShellScreen
import com.zeny.desktop.app.shell.ShellState
import com.zeny.desktop.app.tef.LocalTefDesk
import com.zeny.desktop.app.tef.TefDesk
import com.zeny.desktop.app.tef.TefRecoveryNotices
import com.zeny.desktop.app.tef.TefStationMenu
import com.zeny.desktop.app.traces.TraceFormState
import com.zeny.desktop.app.traces.TracesListState
import com.zeny.desktop.app.traces.TracesSource
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.StatementAudience
import com.zeny.desktop.core.facade.StayDepositInput
import com.zeny.desktop.core.facade.StayDepositMode
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.design.approval.ApprovalDialog
import com.zeny.desktop.design.pdf.FileDialogOpenChooser
import com.zeny.desktop.design.pdf.FileDialogSaveChooser
import com.zeny.desktop.design.pdf.PdfActions
import com.zeny.desktop.design.pdf.PdfDocumentState
import com.zeny.desktop.design.pdf.SystemPrintDialog
import com.zeny.desktop.sdk.model.QuoteOfferResponse
import com.zeny.desktop.sdk.model.StayDepositResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.awt.EventQueue
import java.awt.Frame
import java.time.Clock
import java.util.concurrent.Executor

/** A janela do app, pai do diálogo nativo "Salvar como…" da ficha; nula fora da janela real (testes). */
val LocalWindowFrame = staticCompositionLocalOf<Frame?> { null }

/**
 * A fábrica das peças de arquivo do perfil de hóspede (a aba Anexos e a exportação do titular); o padrão é a nativa
 * ([guestFileTools], com os seletores do sistema). Os testes de casca a trocam por seletores falsos, porque o
 * `FileDialog` sem tela lança e com tela trava o teste.
 */
internal val LocalGuestFileToolsFactory = staticCompositionLocalOf<(Frame?) -> GuestFileTools> { ::guestFileTools }

/** Casca de desenvolvimento (áreas "(em breve)"): só com `ZENY_DEV_SHELL=1` ou `-Dzeny.devShell=true`. */
fun isShellDevMode(
    env: (String) -> String? = System::getenv,
    prop: (String) -> String? = System::getProperty,
): Boolean = env("ZENY_DEV_SHELL") == "1" || prop("zeny.devShell") == "true"

/**
 * Desenha a tela do `AppController`. Os estados das telas nascem a cada visita, com o escopo da raiz: a troca
 * de tela que o próprio login provoca não cancela o login em voo. Na casca, `LocalApprovalCoordinator` dá às
 * features o coordenador de aprovação da sessão.
 */
@Composable
fun AppRoot(
    controller: AppController,
    devMode: Boolean,
) = AppRoot(controller, devMode, insideShell = {})

/** `insideShell` é desenhado dentro da casca, com o `LocalApprovalCoordinator` da sessão (os testes o usam). */
@Composable
internal fun AppRoot(
    controller: AppController,
    devMode: Boolean,
    insideShell: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val screen by controller.screen.collectAsState()
    Surface(Modifier.fillMaxSize()) {
        when (screen) {
            Screen.Login -> {
                val state =
                    remember { LoginState(controller, controller.initialServer, controller.initialLogin, scope) }
                LoginScreen(state, controller.notice)
            }

            Screen.PasswordChange -> {
                val state =
                    remember {
                        PasswordChangeState(
                            change = { current, new -> controller.requireConnection().changePassword(current, new) },
                            retry = { controller.requireConnection().retryPasswordChangeRefresh() },
                            awaitingRefresh = {
                                val session = controller.connection?.state?.value
                                session is SessionState.Active && session.passwordChangeAwaitingRefresh
                            },
                            scope = scope,
                        )
                    }
                PasswordChangeScreen(state, onLogout = { scope.launch { controller.logout() } })
            }

            Screen.Shell -> {
                SessionShell(controller, devMode, scope, insideShell)
            }
        }
    }
}

/**
 * A casca da sessão vigente, com o que vive enquanto ela vive: o estado da casca, o coordenador de aprovação e as
 * escritas do fechamento do dia, recriados por outra sessão e fechados ao sair da casca.
 */
@Composable
private fun SessionShell(
    controller: AppController,
    devMode: Boolean,
    scope: CoroutineScope,
    insideShell: @Composable () -> Unit,
) {
    val connection = remember { controller.requireConnection() }
    // A casca e a aprovação são da sessão vigente: outra sessão, mesmo sem passar pelo login, as recria
    // e nunca mostra o nome nem o menu do usuário anterior. A área aberta segue só se o menu novo a tem.
    val sessionId by remember(connection) { connection.activeSessionIds() }
        .collectAsState(connection.state.value.activeSessionId())
    val previous = remember { PreviousShell() }
    val state =
        remember(sessionId) {
            ShellState(connection, devMode, scope, restoreArea = previous.shell?.selected)
                .also { previous.shell = it }
        }
    val approvals = remember(sessionId) { sessionApprovals(controller, scope) }
    // "Fechar o dia" e "Retomar" vivem com a sessão: a troca de área não os cancela.
    val endOfDay = remember(sessionId) { connection.endOfDaySource()?.let { EndOfDaySession(it, scope, approvals) } }
    // "Minhas sessões" vale para qualquer sessão ativa; outra sessão tem estado novo e sem a lista da anterior.
    val mySessions = remember(sessionId) { connection.mySessionsSource()?.let { MySessionsState(it, scope) } }
    // Sair da casca (logout, sessão encerrada) cancela a carga em voo, a aprovação pendente, o fechamento do dia
    // em voo e as sessões em leitura.
    DisposableEffect(state, approvals, endOfDay, mySessions) {
        onDispose {
            state.close()
            approvals.close()
            endOfDay?.close()
            mySessions?.close()
        }
    }
    CompositionLocalProvider(
        LocalApprovalCoordinator provides approvals,
        LocalApprovalCoordinatorOrNull provides approvals,
        LocalEndOfDaySession provides endOfDay,
    ) {
        // A área recebe o conjunto lido por esta casca e o `sessionId` dela (ADR 0013); a de caixa relê o
        // turno do topo depois de abrir ou fechar um turno.
        ShellScreen(
            state,
            onLogout = { scope.launch { controller.logout() } },
            notifications = rememberSessionBell(connection, sessionId, scope).withTefStation(),
            onMySessions = mySessions?.let { it::open },
        ) { area, permissions ->
            ShellArea(area, connection, sessionId, permissions, state)
        }
        mySessions?.let { MySessionsDialog(it) }
        TefRecoveryNotices()
        insideShell()
        ApprovalHost(approvals)
    }
}

/**
 * A área aberta na [state], com o que a casca entrega (ADR 0013): o conjunto e o usuário lidos por ela e o `sessionId`
 * dela; a de caixa relê o turno do topo, e o atalho "Abrir turno" abre "Contas e caixa".
 */
@Composable
private fun ShellArea(
    area: Area,
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    state: ShellState,
) {
    AreaContent(
        area,
        connection,
        sessionId,
        permissions,
        state::refreshShift,
        onOpenShift = { state.select(Area.ACCOUNTS) },
        user = state.user,
        onHotelChanged = state::refreshHotel,
        onNewerBusinessDate = state::refreshBusinessDate,
        businessDate = state.businessDate,
    )
}

/**
 * O sino da sessão [sessionId] para o topo da casca, com o diálogo de preferências que o painel abre: os estados nascem
 * com a chave da porta e da sessão (outra sessão tem estado e assinatura novos) e fecham ao sair da casca ou trocar de
 * sessão, o que cancela a assinatura e as chamadas em voo. Sem a porta, o sino não aparece; como nas áreas, também não
 * enquanto a sessão ativa da conexão não é a [sessionId] da casca.
 */
@Composable
internal fun rememberSessionBell(
    connection: ServerConnection,
    sessionId: String?,
    scope: CoroutineScope,
): @Composable () -> Unit {
    val source = remember(connection) { connection.notificationsSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    return if (source != null && sessionId != null && sessionId == activeSessionId) {
        val bell = remember(source, sessionId) { SessionBell(source, scope) }
        DisposableEffect(bell) { onDispose { bell.close() } }
        val content: @Composable () -> Unit = {
            NotificationsBell(bell.notifications, onPreferences = bell.preferences::open)
            NotificationPreferencesDialog(bell.preferences)
        }
        content
    } else {
        {}
    }
}

/** O sino (quando há) e, com o simulador TEF ligado, o botão do terminal TEF da estação. */
private fun (@Composable () -> Unit).withTefStation(): @Composable () -> Unit {
    val bell = this
    return {
        bell()
        TefStationMenu()
    }
}

/** O sino e as preferências de uma sessão, fechados juntos. */
private class SessionBell(
    source: NotificationsSource,
    scope: CoroutineScope,
) {
    val notifications = NotificationsState(source, scope)
    val preferences = NotificationPreferencesState(source, scope)

    fun close() {
        notifications.close()
        preferences.close()
    }
}

/** A casca da sessão anterior, lida só ao criar a da seguinte (não é estado da composição). */
private class PreviousShell {
    var shell: ShellState? = null
}

/** O `sessionId` de cada sessão ativa, sem repetir; a saída da sessão não emite (a tela já deixa a casca). */
private fun ServerConnection.activeSessionIds(): Flow<String?> =
    state.mapNotNull { it.activeSessionId() }.distinctUntilChanged()

private fun SessionState.activeSessionId(): String? = (this as? SessionState.Active)?.sessionId

/**
 * A tela da área aberta na casca: a Recepção é o painel do dia; as Reservas, a busca de reservas; Contas e caixa, o
 * turno de caixa e, com `billing.folios.read`, a aba das contas abertas; os Hóspedes, a busca e o perfil; a
 * Governança, o mapa de UHs; os Checklists, as execuções do usuário; a Escala, a escala do dia; o Fechamento do dia,
 * as pendências antes de fechar; a Gestão, a seção "Hotel" ([onHotelChanged] avisa a casca para rereler o nome e o
 * logotipo do topo depois de salvar). [sessionId] e [permissions] são os da casca
 * (ADR 0013): a Recepção, as Reservas, o caixa, os Hóspedes, a Governança, os Checklists, a Escala e o Fechamento do
 * dia só desenham quando a sessão ativa da conexão é a mesma [sessionId]. [onShiftChanged] é o que o caixa chama
 * quando o turno muda (a casca relê o topo). [onOpenShift] é o atalho "Abrir turno" da conta na Recepção e nas
 * Reservas e "Ir para o caixa" no Fechamento do dia (a casca abre "Contas e caixa"); dentro de "Contas e caixa", o
 * atalho troca para a aba "Caixa". [user] é o usuário do `me` da casca (nulo num teste ou numa casca sem leitura),
 * que a Governança, os Checklists e o Fechamento do dia recebem. [onNewerBusinessDate] é o que a Governança chama ao
 * ver tarefa de data mais nova (a casca relê a data operacional do topo). [businessDate] é a do topo
 * (`dd/MM/aaaa`), de onde os Relatórios tiram a data padrão do arquivo.
 */
@Composable
@Suppress("LongParameterList") // a área, o que a casca entrega e os dois avisos dela
internal fun AreaContent(
    area: Area,
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    onShiftChanged: () -> Unit = {},
    onOpenShift: () -> Unit = {},
    user: SessionUser? = null,
    onHotelChanged: () -> Unit = {},
    onNewerBusinessDate: () -> Unit = {},
    businessDate: String = "",
) {
    when (area) {
        Area.RECEPTION -> ReceptionArea(connection, sessionId, permissions, onOpenShift)
        Area.RESERVATIONS -> ReservationsArea(connection, sessionId, permissions, onOpenShift)
        Area.ACCOUNTS -> CashierArea(connection, sessionId, permissions, onShiftChanged)
        Area.GUESTS -> GuestsArea(connection, sessionId, permissions)
        Area.HOUSEKEEPING -> HousekeepingArea(connection, sessionId, permissions, user, onNewerBusinessDate)
        Area.CHECKLISTS -> ChecklistsArea(connection, sessionId, permissions, user)
        Area.SCHEDULE -> ScheduleArea(connection, sessionId, permissions)
        Area.END_OF_DAY -> EndOfDayArea(connection, sessionId, permissions, onOpenShift, user)
        Area.MAINTENANCE -> MaintenanceArea(connection, sessionId, permissions, user)
        Area.REPORTS -> ReportsArea(connection, sessionId, permissions, businessDate)
        Area.MANAGEMENT -> ManagementArea(connection, sessionId, permissions, onHotelChanged)
    }
}

/**
 * O turno de caixa e, com o portador da conta, a aba "Contas" vivem enquanto a área está aberta na mesma sessão: nascem
 * com a chave do [sessionId] e das [permissions] da casca e fecham ao sair da área, da casca ou da sessão (o fechamento
 * descarta a leitura ou a abertura em voo). A aba "Caixa" continua a primeira e a padrão; a escolhida é lembrada aqui,
 * com o [sessionId], para o atalho "Abrir turno" da conta voltar a ela.
 * Enquanto a sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio: as [permissions] de uma sessão
 * nunca valem na outra.
 */
@Composable
private fun CashierArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    onShiftChanged: () -> Unit,
) {
    val source = remember(connection) { connection.cashierSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    val notify by rememberUpdatedState(onShiftChanged)
    when {
        source == null -> {
            Unavailable("Caixa indisponível nesta conexão.")
        }

        sessionId != null && sessionId == activeSessionId -> {
            val cashier =
                remember(source, sessionId, permissions) { CashierState(source, scope, permissions) { notify() } }
            // Um efeito por holder, com a chave dele, como na Recepção.
            DisposableEffect(cashier) {
                cashier.start()
                onDispose { cashier.close() }
            }
            var tab by remember(sessionId) { mutableStateOf(AccountsTab.CASHIER) }
            val wiring = rememberFolioWiring(connection, sessionId, permissions, scope) { tab = AccountsTab.CASHIER }
            val folios = wiring?.let { remember(it.source, sessionId, permissions) { FolioAccounts(it, scope) } }
            DisposableEffect(folios) { onDispose { folios?.close() } }
            val expiring =
                wiring?.let { w ->
                    remember(w.source, sessionId, permissions) {
                        val port = w.expiring
                        val payments = w.payments
                        if (port != null && payments != null) {
                            ExpiringPreAuthorizationsState(port, payments, scope)
                        } else {
                            null
                        }
                    }
                }
            DisposableEffect(expiring) { onDispose { expiring?.close() } }
            if (folios == null) {
                CashierScreen(cashier)
            } else {
                AccountsTabs(cashier, folios, expiring, tab) { tab = it }
            }
        }
    }
}

private enum class AccountsTab(
    val label: String,
) {
    CASHIER("Caixa"),
    FOLIOS("Contas"),
    EXPIRING("Cauções a vencer"),
}

/**
 * As abas da área: "Caixa" (a primeira e a padrão), "Contas" e, com a porta das cauções a vencer, "Cauções a vencer".
 * Os estados e a aba escolhida vivem na área; "Abrir conta" da terceira abre a conta na segunda.
 */
@Composable
private fun AccountsTabs(
    cashier: CashierState,
    folios: FolioAccounts,
    expiring: ExpiringPreAuthorizationsState?,
    chosen: AccountsTab,
    onSelect: (AccountsTab) -> Unit,
) {
    val tabs = AccountsTab.entries.filter { it != AccountsTab.EXPIRING || expiring != null }
    val selected = chosen.takeIf { it in tabs } ?: AccountsTab.CASHIER
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(selected)) {
            tabs.forEach {
                Tab(selected = selected == it, onClick = { onSelect(it) }, text = { Text(it.label) })
            }
        }
        Box(Modifier.weight(1f)) {
            when (selected) {
                AccountsTab.CASHIER -> {
                    CashierScreen(cashier)
                }

                AccountsTab.FOLIOS -> {
                    FolioListScreen(folios)
                }

                AccountsTab.EXPIRING -> {
                    expiring?.let {
                        ExpiringPreAuthorizationsScreen(it) { folioId ->
                            folios.select(folioId)
                            onSelect(AccountsTab.FOLIOS)
                        }
                    }
                }
            }
        }
    }
}

/**
 * O portador da conta de uma área, lembrado com a chave da porta, do [sessionId] e das [permissions] da casca (E06):
 * recompor a área não o recria. Nulo sem a porta ou sem `billing.folios.read`. O [openShift] mais recente é lido na
 * hora do atalho, sem entrar na chave.
 */
@Composable
internal fun rememberFolioWiring(
    connection: ServerConnection,
    sessionId: String,
    permissions: Set<String>,
    scope: CoroutineScope,
    openShift: () -> Unit,
): FolioWiring? {
    val source = remember(connection) { connection.folioSource() }
    val approval = LocalApprovalCoordinatorOrNull.current
    val window = LocalWindowFrame.current
    val latestOpenShift by rememberUpdatedState(openShift)
    val tef = LocalTefDesk.current
    return remember(source, sessionId, permissions, tef) {
        folioWiring(connection, permissions, scope, approval, window, tef) { latestOpenShift() }
    }
}

/**
 * O painel do dia e o detalhe da reserva vivem enquanto a Recepção está aberta na mesma sessão, como o mapa de UHs:
 * o painel nasce com a chave do [sessionId] da casca e das [permissions] dela (o cache de titulares é da sessão), o
 * detalhe só com a do [sessionId], e cada um fecha ao sair da área, da casca ou da sessão (o painel também com outro
 * conjunto), o que cancela a assinatura de tempo real. Enquanto a sessão ativa da conexão
 * não é a [sessionId] da casca, o quadro fica vazio de propósito: as [permissions] de uma sessão nunca valem na outra,
 * e uma assinatura aberta sem sessão esperaria pela próxima. O painel, o check-in, o walk-in e os recados usam o
 * conjunto da casca (ADR 0013). O ganho de foco da janela atualiza o painel e relê a reserva aberta; a perda só o
 * registra no painel.
 */
@Composable
private fun ReceptionArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    onOpenShift: () -> Unit,
) {
    val source = remember(connection) { connection.receptionSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    when {
        source == null -> {
            Unavailable("Recepção indisponível nesta conexão.")
        }

        sessionId != null && sessionId == activeSessionId -> {
            val panel = remember(source, sessionId, permissions) { DayPanelState(source, scope, permissions) }
            val detail = remember(source, sessionId) { ReservationDetailState(source, scope) }
            // Um efeito por holder, com a chave dele: o conjunto novo fecha só o painel, e o detalhe da sessão segue.
            DisposableEffect(panel) { onDispose { panel.close() } }
            DisposableEffect(detail) { onDispose { detail.close() } }
            val traces = receptionTraces(connection.tracesSource(), sessionId, permissions, scope)
            val window = LocalWindowInfo.current
            LaunchedEffect(panel, detail, window) {
                snapshotFlow { window.isWindowFocused }.collect { focused ->
                    panel.onWindowFocus(focused)
                    if (focused) detail.reload()
                }
            }
            // Fora da casca (sem coordenador) o check-in segue sem aprovação: o servidor decide se pede.
            val approval = LocalApprovalCoordinatorOrNull.current
            val folioWiring = rememberFolioWiring(connection, sessionId, permissions, scope, onOpenShift)
            val deposit = StayDepositWiring(folioWiring, scope)
            ReceptionScreen(
                panel,
                detail,
                checkIn = checkInFactory(source, approval, panel, detail, deposit),
                walkIn = walkInFactory(source, approval, panel, deposit),
                roomMove = roomMoveFactory(source, scope, approval, panel, detail),
                undoCheckIn = undoCheckInFactory(source, approval, panel, detail, deposit),
                traces = traces,
                registrationCard = registrationCardFactory(connection, permissions, scope, LocalWindowFrame.current),
                folio = folioWiring,
                notice = deposit.notice,
                checkOut = remember(connection) { connection.checkOutSource() },
                guestProfile = rememberGuestProfileOpener(connection, permissions),
            )
        }
    }
}

/**
 * A busca de reservas e o detalhe somente leitura vivem enquanto a área está aberta na mesma sessão: nascem com a
 * chave do [sessionId] da casca (o cache de titulares é da sessão), a busca é iniciada ao entrar e os dois fecham ao
 * sair da área, da casca ou da sessão (o fechamento descarta a consulta, o cache e o documento mascarado). Enquanto a
 * sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio: as [permissions] de uma sessão nunca
 * valem na outra. O detalhe usa a porta da Recepção; sem ela a tela funciona sem painel. O ganho de foco da janela
 * relê a reserva aberta, sem refazer a busca.
 */
@Composable
private fun ReservationsArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    onOpenShift: () -> Unit,
) {
    val source = remember(connection) { connection.reservationSearchSource() }
    val receptionSource = remember(connection) { connection.receptionSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    when {
        source == null -> {
            Unavailable("Reservas indisponíveis nesta conexão.")
        }

        sessionId != null && sessionId == activeSessionId -> {
            val search = remember(source, sessionId) { ReservationSearchState(source, scope) }
            val detail =
                remember(receptionSource, sessionId) { receptionSource?.let { ReservationDetailState(it, scope) } }
            // Um efeito por holder, com a chave dele, como na Recepção.
            DisposableEffect(search) {
                search.start()
                onDispose { search.close() }
            }
            DisposableEffect(detail) { onDispose { detail?.close() } }
            val window = LocalWindowInfo.current
            LaunchedEffect(detail, window) {
                snapshotFlow { window.isWindowFocused }.collect { focused ->
                    if (focused) detail?.reload()
                }
            }
            ReservationsContent(connection, search, detail, sessionId, permissions, scope, onOpenShift)
        }
    }
}

/**
 * A busca e, com as portas e as [permissions] da casca, as ações do detalhe, a aba de disponibilidade e cotação com a
 * nova reserva e a aba das pendências: as ações pedem a porta da Recepção e a aba de disponibilidade, a porta dela e
 * `reservations.availability.read`; a aba das pendências só pede a porta delas. Sem nenhuma aba, a área é só a busca.
 */
@Composable
@Suppress("LongParameterList") // os estados da área e o que a casca entrega
private fun ReservationsContent(
    connection: ServerConnection,
    search: ReservationSearchState,
    detail: ReservationDetailState?,
    sessionId: String,
    permissions: Set<String>,
    scope: CoroutineScope,
    onOpenShift: () -> Unit,
) {
    val receptionSource = remember(connection) { connection.receptionSource() }
    val availabilitySource = remember(connection) { connection.availabilitySource() }
    val availability = reservationsAvailability(availabilitySource, permissions, sessionId, scope)
    val pending = reservationsPending(remember(connection) { connection.pendingSource() }, sessionId, scope)
    val approval = LocalApprovalCoordinatorOrNull.current
    val frame = LocalWindowFrame.current
    val confirmation =
        remember(
            connection,
            permissions,
            scope,
            frame,
        ) { confirmationCardFactory(connection, permissions, scope, frame) }
    val folio = rememberFolioWiring(connection, sessionId, permissions, scope, onOpenShift)
    val refreshDetailAndTable: () -> Unit = {
        detail?.reload()
        scope.launch { search.table.refresh() }
    }
    // Depois de confirmar: o detalhe, a busca e as quatro listas de pendências (a disponibilidade não muda).
    val refreshAfterConfirm: () -> Unit = {
        refreshDetailAndTable()
        pending?.refresh()
    }
    // Depois de alterar, cancelar ou reativar: o mesmo e o calendário (a disponibilidade muda).
    val refreshAfterChange: () -> Unit = {
        refreshAfterConfirm()
        availability?.calendar?.reload()
    }
    val actions =
        receptionSource?.let {
            ReservationsActions(
                permissions,
                change = changeFactory(connection, scope, approval, permissions, refreshAfterChange),
                confirm = confirmFactory(connection, scope, refreshAfterConfirm),
                confirmation = confirmation,
                cancel = cancelFactory(connection, scope, approval, refreshAfterChange),
                reactivate = reactivateFactory(connection, scope, approval, refreshAfterChange),
                folio = folio,
            )
        }
    if (availability == null && pending == null) {
        ReservationsScreen(search, detail, actions)
    } else {
        val newReservation =
            availability?.let {
                newReservationFactory(connection, receptionSource, scope, approval, permissions) {
                    it.calendar.reload()
                    refreshDetailAndTable()
                }
            }
        val guestProfile = rememberGuestProfileOpener(connection, permissions)
        ReservationsTabs(availability, pending, newReservation, confirmation, detail, actions, guestProfile) {
            ReservationsScreen(search, detail, actions)
        }
    }
}

private const val AVAILABILITY_READ = "reservations.availability.read"
private const val RESERVATIONS_MANAGE = "reservations.reservations.manage"
private const val FOLIOS_READ = "billing.folios.read"
private const val CASHIER_OPERATE = "billing.cashier.operate"

/** O calendário e a cotação de uma sessão; só existem com a permissão de leitura da disponibilidade. */
private class ReservationsAvailability(
    val calendar: AvailabilityState,
    val quote: QuoteState,
)

/**
 * A disponibilidade e a cotação da área Reservas, ou nulo se falta `reservations.availability.read` nas [permissions]
 * da casca ou se a conexão não tem a porta. Os dois estados nascem com a chave `(source, sessionId)` e fecham ao sair
 * da área.
 */
@Composable
private fun reservationsAvailability(
    source: AvailabilitySource?,
    permissions: Set<String>,
    sessionId: String,
    scope: CoroutineScope,
): ReservationsAvailability? {
    if (source == null || AVAILABILITY_READ !in permissions) return null
    val availability =
        remember(source, sessionId) {
            ReservationsAvailability(AvailabilityState(source, scope), QuoteState(source, scope))
        }
    DisposableEffect(availability) {
        onDispose {
            availability.calendar.close()
            availability.quote.close()
        }
    }
    return availability
}

/**
 * As pendências da sessão: o [state] e se a aba já o iniciou. [refresh] recarrega as quatro listas, porque a reserva
 * de uma ação pode estar em mais de uma, e só depois do [start]: sem a aba aberta, nada é lido (a entrada na aba
 * carrega as quatro listas de qualquer modo). A marca é só deste guarda; a tela não a lê.
 */
private class ReservationsPending(
    val state: PendingListsState,
) {
    private var started = false

    fun start() {
        started = true
        state.start()
    }

    fun refresh() {
        if (started) state.refreshAll()
    }
}

/**
 * As pendências da área Reservas, ou nulas sem a porta da conexão. O estado nasce com a chave `(source, sessionId)` e
 * fecha ao sair da área; quem o inicia é a aba, ao ser aberta. Não depende da porta da Recepção nem de permissão lida
 * aqui: o menu da área já exige `reservations.reservations.read`.
 */
@Composable
private fun reservationsPending(
    source: PendingSource?,
    sessionId: String,
    scope: CoroutineScope,
): ReservationsPending? {
    if (source == null) return null
    val pending =
        remember(source, sessionId) {
            ReservationsPending(PendingListsState(source, scope, Clock.systemUTC()::instant))
        }
    DisposableEffect(pending) { onDispose { pending.state.close() } }
    return pending
}

/** A alteração de reserva do detalhe, ou nula sem a porta; a aprovação é a do coordenador da sessão. */
private fun changeFactory(
    connection: ServerConnection,
    scope: CoroutineScope,
    approval: ApprovalCoordinator?,
    permissions: Set<String>,
    onChanged: () -> Unit,
): ((String) -> ReservationChangeState)? {
    val source = connection.reservationChangeSource() ?: return null
    val canQuote = AVAILABILITY_READ in permissions
    return { id -> ReservationChangeState(source, scope, id, canQuote, { approveAction(approval, it) }, onChanged) }
}

/** A confirmação da pré-reserva do detalhe, ou nula sem a porta (a confirmação não pede aprovação). */
private fun confirmFactory(
    connection: ServerConnection,
    scope: CoroutineScope,
    onChanged: () -> Unit,
): ((String) -> ReservationConfirmState)? {
    val source = connection.reservationConfirmSource() ?: return null
    return { id -> ReservationConfirmState(source, scope, id, onChanged) }
}

/** O cancelamento da reserva do detalhe, ou nulo sem a porta; a aprovação (da isenção da multa) é a da sessão. */
private fun cancelFactory(
    connection: ServerConnection,
    scope: CoroutineScope,
    approval: ApprovalCoordinator?,
    onChanged: () -> Unit,
): ((String) -> ReservationCancelState)? {
    val source = connection.reservationCancelSource() ?: return null
    return { id -> ReservationCancelState(source, scope, id, { approveAction(approval, it) }, onChanged) }
}

/** A reativação da reserva do detalhe, ou nula sem a porta; a aprovação é a do coordenador da sessão. */
private fun reactivateFactory(
    connection: ServerConnection,
    scope: CoroutineScope,
    approval: ApprovalCoordinator?,
    onChanged: () -> Unit,
): ((String, String) -> ReservationReactivateState)? {
    val source = connection.reservationReactivateSource() ?: return null
    return { id, code ->
        ReservationReactivateState(source, scope, id, code, { approveAction(approval, it) }, onChanged)
    }
}

/**
 * A nova reserva a partir de uma oferta da cotação. Só existe com `reservations.reservations.manage`, com a porta da
 * criação e com a da Recepção (a busca de titular); senão, nula.
 */
@Suppress("LongParameterList") // as dependências da área, como nas outras fábricas
private fun newReservationFactory(
    connection: ServerConnection,
    guests: ReceptionSource?,
    scope: CoroutineScope,
    approval: ApprovalCoordinator?,
    permissions: Set<String>,
    onChanged: () -> Unit,
): ((QuoteOfferResponse, QuotedStay) -> NewReservationState)? {
    val source = connection.newReservationSource()
    if (source == null || guests == null || RESERVATIONS_MANAGE !in permissions) return null
    return { offer, stay ->
        NewReservationState(
            source,
            guests,
            scope,
            offer,
            stay,
            permissions,
            { approveAction(approval, it) },
            onChanged,
        )
    }
}

private enum class ReservationsTab(
    val label: String,
) {
    SEARCH("Busca"),
    AVAILABILITY("Disponibilidade e cotação"),
    PENDING("Pendências"),
}

/**
 * As abas da área: "Busca", "Disponibilidade e cotação" (com a disponibilidade) e "Pendências" (com a porta delas).
 * A busca fica composta fora das abas só no estado: o conteúdo é recriado, mas os estados vivem acima. A aba das
 * pendências inicia o estado ao ser aberta e usa o mesmo detalhe e as mesmas ações da busca.
 */
@Composable
@Suppress("LongParameterList") // os estados e as fábricas da área, já resolvidos por quem a compõe
private fun ReservationsTabs(
    availability: ReservationsAvailability?,
    pending: ReservationsPending?,
    newReservation: ((QuoteOfferResponse, QuotedStay) -> NewReservationState)?,
    confirmation: ((reservationId: String, code: String) -> RegistrationCardState)?,
    detail: ReservationDetailState?,
    actions: ReservationsActions?,
    guestProfile: GuestProfileOpener?,
    search: @Composable () -> Unit,
) {
    var selected by remember { mutableStateOf(ReservationsTab.SEARCH) }
    val tabs =
        ReservationsTab.entries.filter {
            when (it) {
                ReservationsTab.SEARCH -> true
                ReservationsTab.AVAILABILITY -> availability != null
                ReservationsTab.PENDING -> pending != null
            }
        }
    val tab = selected.takeIf { it in tabs } ?: ReservationsTab.SEARCH
    val reserve = rememberNewReservationHost(newReservation, confirmation)
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(tab)) {
            tabs.forEach {
                Tab(selected = tab == it, onClick = { selected = it }, text = { Text(it.label) })
            }
        }
        Box(Modifier.weight(1f)) {
            when {
                tab == ReservationsTab.AVAILABILITY && availability != null -> {
                    LaunchedEffect(availability) { availability.calendar.start() }
                    AvailabilityScreen(
                        availability.calendar,
                        availability.quote,
                        Modifier.fillMaxSize().padding(16.dp),
                        onReserve = if (newReservation != null) reserve::open else null,
                    )
                }

                tab == ReservationsTab.PENDING && pending != null -> {
                    LaunchedEffect(pending) { pending.start() }
                    PendingTab(pending.state, detail, actions, Modifier.padding(16.dp))
                }

                else -> {
                    search()
                }
            }
        }
    }
    reserve.Show(guestProfile)
}

/**
 * A fábrica da ficha de registro da recepção, ou nula sem porta de fichas nesta conexão. As portas reais (o diálogo
 * "Salvar como…" com a janela por pai e o de impressão do sistema) nascem aqui, a cada abertura; o diálogo de salvar
 * roda na thread de UI do AWT e a escrita e a impressão, fora dela.
 */
private fun registrationCardFactory(
    connection: ServerConnection,
    permissions: Set<String>,
    scope: CoroutineScope,
    window: Frame?,
): ((String, String) -> RegistrationCardState)? =
    connection.registrationCards()?.let {
        pdfFactory(
            it,
            PdfKind.REGISTRATION_CARD,
            scope,
            window,
            hotelPrint(connection, permissions, scope) { id ->
                DocumentTarget.Registration(id)
            },
        )
    }

/** A fábrica da confirmação da reserva em PDF (o visualizador da ficha), ou nula sem a porta nesta conexão. */
private fun confirmationCardFactory(
    connection: ServerConnection,
    permissions: Set<String>,
    scope: CoroutineScope,
    window: Frame?,
): ((String, String) -> RegistrationCardState)? =
    connection.reservationConfirmations()?.let {
        pdfFactory(
            it.asCards(),
            PdfKind.CONFIRMATION,
            scope,
            window,
            hotelPrint(connection, permissions, scope) { id ->
                DocumentTarget.Confirmation(id)
            },
        )
    }

/** O envio à impressora do hotel de cada documento aberto, ou nulo sem a porta nesta conexão. */
private fun hotelPrint(
    connection: ServerConnection,
    permissions: Set<String>,
    scope: CoroutineScope,
    target: (String) -> DocumentTarget,
): ((String) -> DocumentPrintState)? =
    connection.documentPrintSource()?.let { source ->
        { id -> DocumentPrintState(source, scope, permissions, target(id)) }
    }

/**
 * O portador da conta que as três entradas recebem (a aba "Contas", "Conta" na Recepção e nas Reservas), ou nulo sem a
 * porta nesta conexão ou sem `billing.folios.read` nas [permissions] da casca. A aprovação (do estorno e do reembolso)
 * é a do coordenador da sessão e os dois PDFs do extrato abrem no visualizador da ficha, cada um com a audiência e o
 * `PdfKind` dele. Os pagamentos usam a porta deles nesta conexão; o atalho [openShift] só vai com
 * `billing.cashier.operate` nas [permissions] (a decisão pelo conjunto é daqui, não da tela).
 */
@Suppress("LongParameterList") // o que a área entrega e o atalho do turno
internal fun folioWiring(
    connection: ServerConnection,
    permissions: Set<String>,
    scope: CoroutineScope,
    approval: ApprovalCoordinator?,
    window: Frame?,
    tef: TefDesk? = null,
    openShift: (() -> Unit)? = null,
): FolioWiring? {
    val source = connection.folioSource()
    if (source == null || FOLIOS_READ !in permissions) return null
    val payments = connection.paymentSource()
    val statementPrint = { audience: StatementAudience ->
        hotelPrint(connection, permissions, scope) { id -> DocumentTarget.Statement(id, audience) }
    }
    return FolioWiring(
        source = source,
        permissions = permissions,
        approve = { approveAction(approval, it) },
        guestPdf =
            statementPdfFactory(
                source,
                StatementAudience.GUEST,
                scope,
                window,
                statementPrint(StatementAudience.GUEST),
            ),
        internalPdf =
            statementPdfFactory(
                source,
                StatementAudience.INTERNAL,
                scope,
                window,
                statementPrint(StatementAudience.INTERNAL),
            ),
        payments = payments,
        approveRefund = { approveAction(approval, it) },
        approveProviderRefund = { approveAction(approval, it) },
        openShift = openShift?.takeIf { CASHIER_OPERATE in permissions },
        corrections = connection.folioCorrectionSource(),
        expiring = payments?.let { connection.expiringPreAuthorizationSource() },
        account = connection.folioAccountSource(),
        approveReopen = { approveAction(approval, it) },
        routing = connection.routingSource(),
        receipts = connection.receiptRequestSource(),
        cardAuthorizations = connection.cardAuthorizationSource(),
        refunds = connection.refundRequestSource(),
        tef = tef,
    )
}

private fun statementPdfFactory(
    source: FolioSource,
    audience: StatementAudience,
    scope: CoroutineScope,
    window: Frame?,
    hotelPrint: ((String) -> DocumentPrintState)?,
): (String, String) -> RegistrationCardState =
    pdfFactory(source.statementCards(audience), audience.pdfKind, scope, window, hotelPrint)

private fun pdfFactory(
    cards: RegistrationCards,
    kind: PdfKind,
    scope: CoroutineScope,
    window: Frame?,
    hotelPrint: ((String) -> DocumentPrintState)? = null,
): (String, String) -> RegistrationCardState {
    @Suppress("InjectDispatcher") // a escrita e a impressão vão para o pool de E/S, sem injeção nesta fábrica
    val io = Dispatchers.IO
    val awt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()
    return { id, code ->
        RegistrationCardState(
            source = cards,
            scope = scope,
            reservationId = id,
            reservationCode = code,
            newDocument = { bytes, documentScope -> PdfDocumentState(bytes, documentScope) },
            newActions = { bytes, name ->
                PdfActions(bytes, name, FileDialogSaveChooser(window), SystemPrintDialog(), awt, io)
            },
            kind = kind,
            hotelPrint = hotelPrint?.invoke(id),
        )
    }
}

/**
 * Os recados da recepção, ou nulo sem porta de recados nesta conexão. A lista da aba nasce com a chave do `sessionId`
 * e das [permissions] da casca, é iniciada ao entrar e fecha no `onDispose`, como o painel; a seção de cada reserva e
 * o formulário são criados pela tela com estas fábricas, com o mesmo conjunto.
 */
@Composable
private fun receptionTraces(
    source: TracesSource?,
    sessionId: String,
    permissions: Set<String>,
    scope: CoroutineScope,
): ReceptionTraces? {
    source ?: return null
    val list = remember(source, sessionId, permissions) { TracesListState(source, scope, permissions) }
    DisposableEffect(list) {
        list.start()
        onDispose { list.close() }
    }
    return remember(list) {
        ReceptionTraces(
            list = list,
            forReservation = { id -> TracesListState(source, scope, permissions, id) },
            form = { target, onSaved ->
                TraceFormState(source, scope, target, list.departments, list.departmentsDenied, onSaved)
            },
        )
    }
}

/** O check-in do detalhe: a aprovação é a do coordenador; depois dele a lista e o detalhe se refazem. */
private fun checkInFactory(
    source: ReceptionSource,
    approval: ApprovalCoordinator?,
    panel: DayPanelState,
    detail: ReservationDetailState,
    deposit: StayDepositWiring,
): (CheckInSeed) -> CheckInState =
    { seed ->
        val scope = deposit.scope
        CheckInState(
            source,
            scope,
            seed,
            panel.permissions,
            { approveAction(approval, it) },
            Clock.systemUTC()::instant,
            deposit.option(panel.permissions),
            deposit.followUps(),
        ) {
            panel.refresh()
            detail.reload()
        }
    }

/** As portas da caução integrada da recepção (opção e acompanhamento), com o escopo da tela. */
private class StayDepositWiring(
    private val folio: FolioWiring?,
    val scope: CoroutineScope,
) {
    /** O aviso do acompanhamento da caução (reporte retido ou desfeito) que a recepção mostra no cabeçalho. */
    val notice = ReceptionNotice()

    /** A opção, já carregada; `null` sem as portas (terminais e cauções) no [FolioWiring]. */
    fun option(permissions: Set<String>): StayDepositOptionState? =
        stayDepositOption(folio, permissions, scope)?.also { it.load() }

    /** O acompanhamento; `null` sem a porta das cauções. */
    fun followUps(): ((StayDepositResponse, StayDepositInput) -> StayDepositFollowUpState?)? =
        folio?.cardAuthorizations?.let { authorizations ->
            stayDepositFollowUps(authorizations, folio.tef, scope) { notice.text = it }
        }
}

/** A opção "Caução no terminal" da recepção; só com as portas (terminais e cauções) no [FolioWiring]. */
private fun stayDepositOption(
    folio: FolioWiring?,
    permissions: Set<String>,
    scope: CoroutineScope,
): StayDepositOptionState? =
    folio
        ?.takeIf { it.cardAuthorizations != null && it.receipts != null }
        ?.let { StayDepositOptionState(permissions, it.receipts, it.tef?.station?.available == true, scope) {} }

/** O acompanhamento da caução pedida com o check-in: Smart POS pela releitura, TEF pela estação. */
internal fun stayDepositFollowUps(
    authorizations: CardAuthorizationSource,
    tef: TefDesk?,
    scope: CoroutineScope,
    onNotice: (String) -> Unit = {},
): (StayDepositResponse, StayDepositInput) -> StayDepositFollowUpState? =
    { response, input ->
        val id = (response.cardAuthorizationRequestId as? Option.Some)?.value
        val reachable = input.mode != StayDepositMode.TEF || tef != null
        if (id != null && response.method == "CARD" && reachable) {
            StayDepositFollowUpState(
                response.folioId.toString(),
                id.toString(),
                input.mode,
                authorizations,
                tef,
                scope,
                input.amount,
                onNotice,
            )
        } else {
            null
        }
    }

/** O walk-in do cabeçalho, com a mesma aprovação; depois dele só a lista se refaz. */
private fun walkInFactory(
    source: ReceptionSource,
    approval: ApprovalCoordinator?,
    panel: DayPanelState,
    deposit: StayDepositWiring,
): () -> WalkInState =
    {
        WalkInState(
            source,
            deposit.scope,
            panel.permissions,
            { approveAction(approval, it) },
            deposit.option(panel.permissions),
            deposit.followUps(),
        ) { panel.refresh() }
    }

/** A troca de UH do detalhe: a aprovação é a do coordenador; depois dela a lista e o detalhe se refazem. */
private fun roomMoveFactory(
    source: ReceptionSource,
    scope: CoroutineScope,
    approval: ApprovalCoordinator?,
    panel: DayPanelState,
    detail: ReservationDetailState,
): (String) -> RoomMoveState =
    { id ->
        RoomMoveState(source, scope, id, { approveAction(approval, it) }) {
            panel.refresh()
            detail.reload()
        }
    }

/** O desfazer check-in do detalhe, com a mesma aprovação e o mesmo refresh da troca. */
private fun undoCheckInFactory(
    source: ReceptionSource,
    approval: ApprovalCoordinator?,
    panel: DayPanelState,
    detail: ReservationDetailState,
    deposit: StayDepositWiring,
): (String) -> UndoCheckInState =
    { id ->
        UndoCheckInState(
            source,
            deposit.scope,
            id,
            { approveAction(approval, it) },
            deposit.option(panel.permissions),
        ) {
            panel.refresh()
            detail.reload()
        }
    }

/**
 * A aprovação pelo coordenador da sessão. Só sem coordenador (fora da casca) a ação corre sem aprovação; o
 * cancelamento da aprovação devolve `null` e nunca refaz a ação.
 */
private suspend fun <T : Any> approveAction(
    approval: ApprovalCoordinator?,
    action: ApprovableAction<T>,
): ApiResponse<T>? = if (approval == null) action.run(null) else approval.run(action)

private const val ROOMS_STATUS_READ = "rooms.status.read"
private const val HOUSEKEEPING_TASKS_READ = "housekeeping.tasks.read"
private const val HOUSEKEEPING_ASSIGNMENTS_MANAGE = "housekeeping.assignments.manage"
private const val OCCURRENCES_REPORT = "housekeeping.occurrences.report"
private const val LOSTFOUND_MANAGE = "housekeeping.lostfound.manage"
private const val DAMAGES_MANAGE = "housekeeping.damages.manage"

/**
 * A Governança: as abas do mapa (com `rooms.status.read` e a porta do mapa) e a aba "Tarefas" (com
 * `housekeeping.tasks.read` e a porta das tarefas), com o formulário da avulsa, que nasce e fecha com ela (a tarefa
 * criada entra na lista; o resultado desconhecido a relê), e o "Plano do dia" (também com
 * `housekeeping.assignments.manage`), na data da aba "Tarefas", que nasce e fecha com ela; com
 * `housekeeping.occurrences.report` ou `housekeeping.lostfound.manage` e a porta das ocorrências, "Achados", e com
 * `housekeeping.occurrences.report` ou `housekeeping.damages.manage` e a mesma porta, "Danos" (a área continua com a
 * regra da E09: aparece só com `rooms.status.read` ou `housekeeping.tasks.read`); a primeira visível é a padrão, e sem
 * nenhuma, só o aviso.
 * Os estados vivem enquanto a área está aberta na mesma sessão: nascem com a chave da porta, do [sessionId] da casca e
 * das [permissions] dela, e fecham ao sair da área, da casca ou da sessão (o `retry` de um mapa que sobrevivesse
 * reassinaria na sessão nova). Sem `rooms.status.read`, o mapa nem nasce (ele lê e assina ao nascer). Enquanto a
 * sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio de propósito, como nas outras áreas: uma
 * assinatura aberta sem sessão esperaria pela próxima e mostraria a ela um estado nascido na anterior, e as
 * [permissions] de uma sessão nunca valem na outra. Corre no escopo da composição, numa thread só.
 */
@Composable
private fun HousekeepingArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    user: SessionUser?,
    onNewerBusinessDate: () -> Unit,
) {
    val source = remember(connection) { connection.roomsSource() }
    val tasksSource = remember(connection) { connection.housekeepingTasksSource() }
    val executionSource = remember(connection) { connection.housekeepingExecutionSource() }
    val photos = rememberChecklistPhotos(connection)
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    val roomsSource = source?.takeIf { ROOMS_STATUS_READ in permissions }
    val tasksPort = tasksSource?.takeIf { HOUSEKEEPING_TASKS_READ in permissions }
    val lostAndFoundPort = remember(connection, permissions) { lostAndFoundPortOf(connection, permissions) }
    val damagesPort = remember(connection, permissions) { damagesPortOf(connection, permissions) }
    when {
        listOfNotNull(roomsSource, tasksPort, lostAndFoundPort, damagesPort).isEmpty() -> {
            val onlyTasks = HOUSEKEEPING_TASKS_READ in permissions && ROOMS_STATUS_READ !in permissions
            Unavailable(if (onlyTasks) HousekeepingText.UNAVAILABLE else "Mapa indisponível nesta conexão.")
        }

        sessionId != null && sessionId == activeSessionId -> {
            val rooms = roomsSource?.let { rememberHousekeepingRooms(it, sessionId, permissions, user, scope) }
            val tasks = rememberTasks(tasksPort, sessionId, permissions, onNewerBusinessDate, executionSource, photos)
            val request =
                remember(tasks) {
                    if (tasksPort == null || tasks == null) {
                        null
                    } else {
                        HousekeepingRequestFormState(tasksPort, scope, permissions, tasks::add, tasks::refresh)
                    }
                }
            val plan =
                remember(tasks) {
                    if (tasksPort == null || tasks == null || HOUSEKEEPING_ASSIGNMENTS_MANAGE !in permissions) {
                        null
                    } else {
                        HousekeepingPlanState(tasksPort, scope, permissions) { tasks.date }
                    }
                }
            val lostAndFound = rememberLostAndFound(lostAndFoundPort, sessionId, permissions, scope)
            val damages = rememberDamages(damagesPort, sessionId, permissions, scope)
            DisposableEffect(tasks) { onDispose { tasks?.close() } }
            DisposableEffect(request) { onDispose { request?.close() } }
            DisposableEffect(plan) { onDispose { plan?.close() } }
            HousekeepingTabs(
                rooms?.map,
                roomsSource,
                sessionId,
                permissions,
                rooms?.authors,
                rooms?.blocks,
                rooms?.form,
                tasks,
                request,
                plan,
                lostAndFound,
                damages,
            )
        }
    }
}

/**
 * O estado da aba "Tarefas" na [port] (nula: sem a aba), com as ações do detalhe pela [execution] e o registro das
 * inspeções abertas da [sessionId]; nasce com a chave da porta, da sessão e das [permissions].
 */
@Composable
@Suppress("LongParameterList") // a porta, a sessão e o que a aba recebe da casca
private fun rememberTasks(
    port: HousekeepingTasksSource?,
    sessionId: String,
    permissions: Set<String>,
    onNewerBusinessDate: () -> Unit,
    execution: HousekeepingExecutionSource?,
    photos: PhotoPort?,
): HousekeepingTasksState? {
    val scope = rememberCoroutineScope()
    return remember(port, sessionId, permissions) {
        port?.let {
            HousekeepingTasksState(
                it,
                scope,
                permissions,
                onNewerBusinessDate,
                execution,
                photos,
                OpenInspections.forSession(sessionId),
            )
        }
    }
}

/** A foto dos itens do checklist da tarefa, pelo seletor da janela; nula sem a porta dos checklists. */
@Composable
private fun rememberChecklistPhotos(connection: ServerConnection): PhotoPort? {
    val checklistsSource = remember(connection) { connection.checklistsSource() }
    val window = LocalWindowFrame.current
    val fileTools = LocalGuestFileToolsFactory.current
    val files = remember(window, fileTools) { fileTools(window) }
    return remember(checklistsSource, files) {
        checklistsSource?.let { photoPortOf(it, files.open, files.ui, files.io) }
    }
}

/** A porta das ocorrências, só com `housekeeping.occurrences.report` ou `housekeeping.lostfound.manage`. */
private fun lostAndFoundPortOf(
    connection: ServerConnection,
    permissions: Set<String>,
): OccurrencesSource? =
    connection.occurrencesSource()?.takeIf { OCCURRENCES_REPORT in permissions || LOSTFOUND_MANAGE in permissions }

/** A porta das ocorrências para os danos, só com `housekeeping.occurrences.report` ou `housekeeping.damages.manage`. */
private fun damagesPortOf(
    connection: ServerConnection,
    permissions: Set<String>,
): OccurrencesSource? =
    connection.occurrencesSource()?.takeIf { OCCURRENCES_REPORT in permissions || DAMAGES_MANAGE in permissions }

/**
 * O estado da aba "Danos" na [port] (nula: sem a aba), nascido com a chave da porta, do [sessionId] e das
 * [permissions] e fechado ao sair da área, da casca ou da sessão.
 */
@Composable
private fun rememberDamages(
    port: OccurrencesSource?,
    sessionId: String,
    permissions: Set<String>,
    scope: CoroutineScope,
): DamageReportsState? {
    val state = remember(port, sessionId, permissions) { port?.let { DamageReportsState(it, scope, permissions) } }
    DisposableEffect(state) { onDispose { state?.close() } }
    return state
}

/**
 * O estado da aba "Achados" na [port] (nula: sem a aba), nascido com a chave da porta, do [sessionId] e das
 * [permissions] e fechado ao sair da área, da casca ou da sessão.
 */
@Composable
private fun rememberLostAndFound(
    port: OccurrencesSource?,
    sessionId: String,
    permissions: Set<String>,
    scope: CoroutineScope,
): LostAndFoundState? {
    val state = remember(port, sessionId, permissions) { port?.let { LostAndFoundState(it, scope, permissions) } }
    DisposableEffect(state) { onDispose { state?.close() } }
    return state
}

/** Os estados das abas do mapa, compartilhados por elas. */
private class HousekeepingRooms(
    val map: RoomMapState,
    val authors: AuthorNames,
    val blocks: OutOfOrderListState,
    val form: OutOfOrderFormState,
)

/**
 * O mapa, os autores, a lista de bloqueios e o formulário do bloqueio da sessão [sessionId]. As ações do painel
 * seguem as [permissions]. Os autores do histórico, das divergências e dos bloqueios ([AuthorNames], com o [user] da
 * casca como "o próprio usuário") nascem com a chave da porta, do [sessionId], das [permissions] e do [user],
 * compartilhados pelas abas. A lista de bloqueios nasce com a chave da porta, do [sessionId], das [permissions] e dos
 * autores, fecha ao sair, e libera pela aprovação do coordenador da casca. O formulário do bloqueio ("Bloquear UH" no
 * painel, "Editar" na lista) nasce com a chave da porta, do [sessionId] e das [permissions], escreve pela mesma
 * aprovação, refaz a lista mostrada ao terminar (o aviso dele sai quando a lista se atualiza) e fecha ao sair.
 */
@Composable
private fun rememberHousekeepingRooms(
    source: RoomsSource,
    sessionId: String,
    permissions: Set<String>,
    user: SessionUser?,
    scope: CoroutineScope,
): HousekeepingRooms {
    val approval = LocalApprovalCoordinatorOrNull.current
    val map = remember(source, sessionId, permissions) { RoomMapState(source, scope) }
    val authors = remember(source, sessionId, permissions, user) { AuthorNames(source, permissions, user) }
    // A lista nasce depois do formulário (o "Editar" dela o abre); o fim do formulário refaz a lista da vez.
    val shownBlocks = remember(source, sessionId, permissions) { mutableStateOf<OutOfOrderListState?>(null) }
    val form =
        remember(source, sessionId, permissions) {
            val approve: ApproveBlock = { approveAction(approval, it) }
            OutOfOrderFormState(source, scope, permissions, map::roomNumber, approve) {
                shownBlocks.value?.reload()
            }
        }
    val blocks =
        remember(source, sessionId, permissions, authors) {
            val approve: ApproveBlock = { approveAction(approval, it) }
            OutOfOrderListState(
                source,
                scope,
                permissions,
                authors,
                map::roomNumber,
                approve,
                form::edit,
                form::dismissNotice,
            )
        }
    SideEffect { shownBlocks.value = blocks }
    DisposableEffect(map) { onDispose { map.close() } }
    DisposableEffect(blocks) { onDispose { blocks.close() } }
    DisposableEffect(form) { onDispose { form.close() } }
    return HousekeepingRooms(map, authors, blocks, form)
}

/**
 * A lista das execuções e a execução aberta vivem enquanto "Checklists" está aberta na mesma sessão: nascem com a
 * chave da porta, do [sessionId] da casca e das [permissions] dela (a execução também com o [user], o executor que
 * responde e conclui) e fecham ao sair da área, da casca ou da sessão. Os executores ([AuthorNames]) nascem com a
 * chave da porta, do [sessionId], das [permissions] e do [user]. A foto dos itens é escolhida pelo seletor das peças de
 * arquivo da casca (as mesmas dos anexos do hóspede), lida no despachante de E/S e enviada e baixada pela porta. A
 * lista lê ao abrir a área. Os relatórios (a aba "Relatórios", com `checklists.reports.read`) nascem com a chave da
 * porta, do [sessionId], das [permissions] e dos executores da área, fecham como a lista e leem ao abrir a aba.
 * Enquanto a sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio; sem a porta, só o aviso.
 */
@Composable
private fun ChecklistsArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    user: SessionUser?,
) {
    val source = remember(connection) { connection.checklistsSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    val window = LocalWindowFrame.current
    val fileTools = LocalGuestFileToolsFactory.current
    val files = remember(window, fileTools) { fileTools(window) }
    when {
        source == null -> {
            Unavailable(ChecklistText.UNAVAILABLE)
        }

        sessionId != null && sessionId == activeSessionId -> {
            val authors = remember(source, sessionId, permissions, user) { AuthorNames(source, permissions, user) }
            val photos = remember(source, files) { photoPortOf(source, files.open, files.ui, files.io) }
            val list =
                remember(source, sessionId, permissions, authors) {
                    ChecklistListState(source, scope, permissions, authors)
                }
            val execution =
                remember(source, sessionId, permissions, user, authors, photos) {
                    ChecklistExecutionState(source, scope, permissions, user, authors, photos, list::refresh)
                }
            val reports =
                remember(source, sessionId, permissions, authors) {
                    ChecklistReportsState(source, scope, permissions, authors)
                }
            LaunchedEffect(list) { list.open() }
            DisposableEffect(list) { onDispose { list.close() } }
            DisposableEffect(execution) { onDispose { execution.close() } }
            DisposableEffect(reports) { onDispose { reports.close() } }
            ChecklistsScreen(list, execution, reports)
        }
    }
}

/**
 * As ordens de serviço da manutenção vivem enquanto "Manutenção" está aberta na mesma sessão: a lista (com a abertura e
 * o detalhe) nasce com a chave da porta, do [sessionId] da casca, das [permissions] dela e do [user] (os autores das
 * observações), lê ao nascer e fecha ao sair da área, da casca ou da sessão. O cancelamento e o bloqueio pedem a
 * aprovação pelo coordenador da casca. Enquanto a sessão ativa da conexão não é a [sessionId] da casca, o quadro fica
 * vazio; sem a porta, só o aviso.
 */
@Composable
private fun MaintenanceArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
    user: SessionUser?,
) {
    val source = remember(connection) { connection.maintenanceSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    val approval = LocalApprovalCoordinatorOrNull.current
    val window = LocalWindowFrame.current
    val fileTools = LocalGuestFileToolsFactory.current
    val files = remember(window, fileTools) { fileTools(window) }
    when {
        source == null -> {
            Unavailable(MaintenanceText.UNAVAILABLE)
        }

        sessionId != null && sessionId == activeSessionId -> {
            val orders =
                remember(source, sessionId, permissions, user, files) {
                    val authors = AuthorNames(source, permissions, user)
                    WorkOrdersState(source, scope, permissions, authors, files) { approveAction(approval, it) }
                }
            DisposableEffect(orders) { onDispose { orders.close() } }
            MaintenanceScreen(orders)
        }
    }
}

/**
 * A escala vive enquanto "Escala" está aberta na mesma sessão: nasce com a chave da porta, do [sessionId] e das
 * [permissions] da casca, lê a data operacional ao nascer e fecha ao sair da área, da casca ou da sessão. Enquanto a
 * sessão ativa da conexão não é a [sessionId] da casca, o quadro fica vazio; sem a porta, só o aviso.
 */
@Composable
private fun ScheduleArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
) {
    val source = remember(connection) { connection.scheduleSource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    when {
        source == null -> {
            Unavailable(ScheduleText.UNAVAILABLE)
        }

        sessionId != null && sessionId == activeSessionId -> {
            val state = remember(source, sessionId, permissions) { ScheduleState(source, scope, permissions) }
            DisposableEffect(state) { onDispose { state.close() } }
            ScheduleScreen(state)
        }
    }
}

/**
 * A busca e o perfil de hóspedes e, com `guests.companies.read` e a porta na conexão, a aba Empresas, com as
 * [permissions] da casca. Os estados nascem com a chave da porta, do [sessionId] e das [permissions] e fecham ao sair
 * da área ou da sessão; enquanto a sessão ativa da conexão não é a [sessionId] da
 * casca, o quadro fica vazio. Sem a porta na conexão, só o aviso.
 */
@Composable
private fun GuestsArea(
    connection: ServerConnection,
    sessionId: String?,
    permissions: Set<String>,
) {
    val source = remember(connection) { connection.guestSource() }
    val companySource = remember(connection) { connection.companySource() }
    val session by connection.state.collectAsState()
    val activeSessionId = (session as? SessionState.Active)?.sessionId
    val scope = rememberCoroutineScope()
    val window = LocalWindowFrame.current
    val fileTools = LocalGuestFileToolsFactory.current
    val files = remember(window, fileTools) { fileTools(window) }
    val approval = LocalApprovalCoordinatorOrNull.current
    val approvals = remember(approval) { guestApprovals(approval) }
    when {
        source == null -> {
            Unavailable(GuestText.UNAVAILABLE)
        }

        sessionId != null && sessionId == activeSessionId -> {
            val search =
                remember(source, sessionId, permissions) {
                    if (GUESTS_PROFILES_READ in permissions) GuestSearchState(source, permissions, scope) else null
                }
            DisposableEffect(search) { onDispose { search?.close() } }
            val companies =
                remember(companySource, sessionId, permissions) {
                    companySource
                        ?.takeIf { CompanySearchState.offered(permissions) }
                        ?.let { CompanyArea(CompanySearchState(it, permissions, scope), it) }
                }
            DisposableEffect(companies) { onDispose { companies?.search?.close() } }
            if (search == null && companies == null) {
                Unavailable(GuestText.UNAVAILABLE)
            } else {
                GuestsScreen(search, source, permissions, files, approvals, companies)
            }
        }
    }
}

private const val GUESTS_PROFILES_READ = "guests.profiles.read"

/**
 * O abridor do perfil do hóspede para o seletor da recepção (ADR 0013): as permissões e as peças de arquivo da janela
 * vêm da casca. Nulo sem a fonte de hóspedes na conexão ou sem `guests.profiles.read`: o "Ver perfil" nem aparece.
 */
@Composable
private fun rememberGuestProfileOpener(
    connection: ServerConnection,
    permissions: Set<String>,
): GuestProfileOpener? {
    val source = remember(connection) { connection.guestSource() }
    val window = LocalWindowFrame.current
    val fileTools = LocalGuestFileToolsFactory.current
    val files = remember(window, fileTools) { fileTools(window) }
    val approval = LocalApprovalCoordinatorOrNull.current
    val approvals = remember(approval) { guestApprovals(approval) }
    return remember(source, permissions, files, approvals) {
        source?.takeIf { GUESTS_PROFILES_READ in permissions }?.let { guests ->
            GuestProfileOpener { guestId, onClosedAfterSave, onClose ->
                GuestProfileDialog(guests, guestId, permissions, onClosedAfterSave, files, approvals, onClose)
            }
        }
    }
}

/** A aprovação de superior das ações do titular: uma função por tipo de resultado, as duas pelo mesmo coordenador. */
private fun guestApprovals(approval: ApprovalCoordinator?) =
    GuestApprovals(
        export = { approveAction(approval, it) },
        anonymize = { approveAction(approval, it) },
    )

/** As peças de arquivo da aba Anexos com a janela: os seletores nativos, o pool de E/S e a EDT, como na ficha. */
internal fun guestFileTools(window: Frame?): GuestFileTools {
    @Suppress("InjectDispatcher") // a leitura do arquivo escolhido vai para o pool de E/S, sem injeção nesta fábrica
    val io = Dispatchers.IO
    val awt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()
    return GuestFileTools(
        open = FileDialogOpenChooser(window, "Enviar arquivo"),
        save = FileDialogSaveChooser(window, "Salvar anexo"),
        io = io,
        ui = awt,
        saveExport = FileDialogSaveChooser(window, "Salvar os dados do titular"),
    )
}

@Composable
private fun Unavailable(message: String) {
    Text(
        message,
        Modifier.padding(24.dp),
        color = MaterialTheme.colorScheme.error,
    )
}

/**
 * Um coordenador de aprovação por sessão, com a conexão dela. A sessão acaba para ele quando a tela sai da casca:
 * `SessionState.Ended`, logout ou troca de servidor (que só acontece a partir do login).
 */
internal fun sessionApprovals(
    controller: AppController,
    scope: CoroutineScope,
): ApprovalCoordinator {
    val connection = controller.requireConnection()
    return ApprovalCoordinator(
        grant = connection::grant,
        sessionEnded = controller.screen.filter { it != Screen.Shell }.map { },
        scope = scope,
    )
}

/** Desenha o diálogo de aprovação enquanto o coordenador tem uma pendência. */
@Composable
internal fun ApprovalHost(coordinator: ApprovalCoordinator) {
    val model = coordinator.dialog ?: return
    ApprovalDialog(
        model = model,
        onLogin = { coordinator.login = it },
        onPin = { coordinator.pin = it },
        onReason = { coordinator.reason = it },
        onConfirm = coordinator::confirm,
        onDismiss = coordinator::cancel,
    )
}

private fun AppController.requireConnection(): ServerConnection = checkNotNull(connection) { "sem conexão" }
