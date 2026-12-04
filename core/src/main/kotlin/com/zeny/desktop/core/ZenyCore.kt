package com.zeny.desktop.core

import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.AccessFacade
import com.zeny.desktop.core.facade.AccountFacade
import com.zeny.desktop.core.facade.ApprovalFacade
import com.zeny.desktop.core.facade.AuditFacade
import com.zeny.desktop.core.facade.BookingsFacade
import com.zeny.desktop.core.facade.CardAuthorizationsFacade
import com.zeny.desktop.core.facade.CashierFacade
import com.zeny.desktop.core.facade.CheckOutFacade
import com.zeny.desktop.core.facade.ChecklistConfigFacade
import com.zeny.desktop.core.facade.ChecklistReportsFacade
import com.zeny.desktop.core.facade.ChecklistsFacade
import com.zeny.desktop.core.facade.CompaniesFacade
import com.zeny.desktop.core.facade.DamageReportsFacade
import com.zeny.desktop.core.facade.DocumentsFacade
import com.zeny.desktop.core.facade.EndOfDayFacade
import com.zeny.desktop.core.facade.FinanceRegistryFacade
import com.zeny.desktop.core.facade.FnrhFacade
import com.zeny.desktop.core.facade.FolioRoutingFacade
import com.zeny.desktop.core.facade.FoliosFacade
import com.zeny.desktop.core.facade.GuestAttachmentsFacade
import com.zeny.desktop.core.facade.GuestCurationFacade
import com.zeny.desktop.core.facade.GuestPrivacyFacade
import com.zeny.desktop.core.facade.GuestPurgeFacade
import com.zeny.desktop.core.facade.GuestRightsFacade
import com.zeny.desktop.core.facade.GuestsFacade
import com.zeny.desktop.core.facade.HotelFacade
import com.zeny.desktop.core.facade.HotelSettingsFacade
import com.zeny.desktop.core.facade.HousekeepingConfigFacade
import com.zeny.desktop.core.facade.HousekeepingExecutionFacade
import com.zeny.desktop.core.facade.HousekeepingPlanFacade
import com.zeny.desktop.core.facade.HousekeepingTasksFacade
import com.zeny.desktop.core.facade.LostAndFoundFacade
import com.zeny.desktop.core.facade.NotificationsFacade
import com.zeny.desktop.core.facade.OutOfOrderFacade
import com.zeny.desktop.core.facade.PaymentProvidersFacade
import com.zeny.desktop.core.facade.PaymentsFacade
import com.zeny.desktop.core.facade.PendingFacade
import com.zeny.desktop.core.facade.PrintingFacade
import com.zeny.desktop.core.facade.RateCatalogFacade
import com.zeny.desktop.core.facade.RatePricingFacade
import com.zeny.desktop.core.facade.RateRegistryFacade
import com.zeny.desktop.core.facade.RatesFacade
import com.zeny.desktop.core.facade.ReceiptRequestsFacade
import com.zeny.desktop.core.facade.RefundRequestsFacade
import com.zeny.desktop.core.facade.ReportsFacade
import com.zeny.desktop.core.facade.ReservationsFacade
import com.zeny.desktop.core.facade.RoomBlocksFacade
import com.zeny.desktop.core.facade.RoomInventoryFacade
import com.zeny.desktop.core.facade.RoomRegistryFacade
import com.zeny.desktop.core.facade.RoomsFacade
import com.zeny.desktop.core.facade.StaffConfigFacade
import com.zeny.desktop.core.facade.StaffFacade
import com.zeny.desktop.core.facade.TracesFacade
import com.zeny.desktop.core.facade.WorkOrdersFacade
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.createCoreHttpClient
import com.zeny.desktop.core.http.createStorageHttpClient
import com.zeny.desktop.core.http.ogenBase
import com.zeny.desktop.core.realtime.RealtimeClient
import com.zeny.desktop.core.session.AuthPlugin
import com.zeny.desktop.core.session.Authenticator
import com.zeny.desktop.core.session.IamTokenRefresher
import com.zeny.desktop.core.session.SessionManager
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.session.TokenStore
import com.zeny.desktop.sdk.client.AuditApi
import com.zeny.desktop.sdk.client.BillingApi
import com.zeny.desktop.sdk.client.ChecklistsApi
import com.zeny.desktop.sdk.client.EndOfDayApi
import com.zeny.desktop.sdk.client.FNRHApi
import com.zeny.desktop.sdk.client.FilesApi
import com.zeny.desktop.sdk.client.FrontdeskApi
import com.zeny.desktop.sdk.client.GuestsApi
import com.zeny.desktop.sdk.client.HotelApi
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.client.IamApi
import com.zeny.desktop.sdk.client.MaintenanceApi
import com.zeny.desktop.sdk.client.MetaApi
import com.zeny.desktop.sdk.client.NotificationsApi
import com.zeny.desktop.sdk.client.PaymentsApi
import com.zeny.desktop.sdk.client.PrintingApi
import com.zeny.desktop.sdk.client.RatesApi
import com.zeny.desktop.sdk.client.ReportingApi
import com.zeny.desktop.sdk.client.ReservationsApi
import com.zeny.desktop.sdk.client.RoomsApi
import com.zeny.desktop.sdk.client.StaffApi
import com.zeny.desktop.sdk.client.StreamApi
import de.quati.ogen.client.ktor.HttpClientOgen
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.java.Java
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * O `core` montado para um servidor: cliente HTTP com o `AuthPlugin`, as operações geradas, o voo único do refresh,
 * a sessão e o tempo real. Trocar de servidor é criar outro `ZenyCore` e, no antigo, `session.logout()` e
 * `close()`. O `ZenyCore` é dono do `engine`, que o `close()` fecha.
 */
class ZenyCore internal constructor(
    val serverUrl: ServerUrl,
    settings: LocalSettings,
    private val engine: HttpClientEngine,
    dispatcher: CoroutineDispatcher,
) : AutoCloseable {
    @Suppress("InjectDispatcher") // Refresh e stream são E/S; só os testes do `core` trocam o dispatcher.
    constructor(
        serverUrl: ServerUrl,
        settings: LocalSettings,
        engine: HttpClientEngine = Java.create(),
    ) : this(serverUrl, settings, engine, Dispatchers.IO)

    /**
     * Escopo do voo único do refresh e das conexões do tempo real; o `SupervisorJob` isola a falha de um job dos
     * demais.
     */
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val store = TokenStore()

    /** O `AuthPlugin` pede o `Authenticator` a cada requisição, então o cliente nasce antes dele. */
    private val http: HttpClient = createCoreHttpClient(engine) { install(AuthPlugin) { authenticator = { auth } } }

    /** O cliente das URLs diretas ao armazenamento: sem a sessão nem outro cabeçalho do `core`. */
    private val storageHttp: HttpClient = createStorageHttpClient(engine)
    internal val sdkApis = Apis(ogenBase(http, serverUrl.value))
    internal val sdkExecutor = ApiExecutor()
    private val auth: Authenticator =
        Authenticator(store, IamTokenRefresher(sdkApis.iam, sdkExecutor), scope) { code, sessionId ->
            session.sessionEnded(code, sessionId)
        }

    val session: SessionManager = SessionManager(sdkApis.iam, sdkExecutor, store, auth, settings)

    val account: AccountFacade = AccountFacade(sdkApis.iam, sdkExecutor)
    val access: AccessFacade = AccessFacade(sdkApis.iam, sdkExecutor)
    val hotel: HotelFacade = HotelFacade(sdkApis.hotel, sdkExecutor)
    val hotelSettings: HotelSettingsFacade =
        HotelSettingsFacade(sdkApis.hotel, sdkApis.files, sdkExecutor, storageHttp)
    val audit: AuditFacade = AuditFacade(sdkApis.audit, sdkExecutor)
    val fnrh: FnrhFacade = FnrhFacade(sdkApis.fnrh, sdkExecutor)
    val printing: PrintingFacade =
        PrintingFacade(sdkApis.printing, sdkApis.frontdesk, sdkApis.reservations, sdkApis.billing, sdkExecutor)
    val paymentProviders: PaymentProvidersFacade = PaymentProvidersFacade(sdkApis.payments, sdkExecutor)
    val approvals: ApprovalFacade = ApprovalFacade(sdkApis.iam, sdkExecutor)
    val rooms: RoomsFacade = RoomsFacade(sdkApis.rooms, sdkExecutor)
    val roomRegistry: RoomRegistryFacade = RoomRegistryFacade(sdkApis.rooms, sdkExecutor)
    val rateRegistry: RateRegistryFacade = RateRegistryFacade(sdkApis.rates, sdkExecutor)
    val rateCatalog: RateCatalogFacade = RateCatalogFacade(sdkApis.rates, sdkExecutor)
    val ratePricing: RatePricingFacade = RatePricingFacade(sdkApis.rates, sdkExecutor)
    val outOfOrder: OutOfOrderFacade = OutOfOrderFacade(sdkApis.rooms, sdkExecutor)
    val workOrders: WorkOrdersFacade = WorkOrdersFacade(sdkApis.maintenance, sdkApis.files, sdkExecutor, storageHttp)
    val reservations: ReservationsFacade = ReservationsFacade(sdkApis.reservations, sdkApis.frontdesk, sdkExecutor)
    val roomInventory: RoomInventoryFacade = RoomInventoryFacade(sdkApis.reservations, sdkExecutor)
    val roomBlocks: RoomBlocksFacade = RoomBlocksFacade(sdkApis.reservations, sdkExecutor)
    val bookings: BookingsFacade = BookingsFacade(sdkApis.reservations, sdkExecutor)
    val pending: PendingFacade = PendingFacade(sdkApis.reservations, sdkExecutor)
    val guests: GuestsFacade = GuestsFacade(sdkApis.guests, sdkExecutor)
    val guestPrivacy: GuestPrivacyFacade = GuestPrivacyFacade(sdkApis.guests, sdkApis.fnrh, sdkExecutor)
    val guestAttachments: GuestAttachmentsFacade = GuestAttachmentsFacade(sdkApis.guests, sdkApis.files, sdkExecutor)
    val guestCuration: GuestCurationFacade = GuestCurationFacade(sdkApis.guests, sdkExecutor)
    val guestRights: GuestRightsFacade = GuestRightsFacade(sdkApis.guests, sdkExecutor)
    val guestPurge: GuestPurgeFacade = GuestPurgeFacade(sdkApis.guests, sdkExecutor)
    val rates: RatesFacade = RatesFacade(sdkApis.rates, sdkExecutor)
    val traces: TracesFacade = TracesFacade(sdkApis.frontdesk, sdkApis.staff, sdkExecutor)
    val documents: DocumentsFacade =
        DocumentsFacade(sdkApis.frontdesk, sdkApis.reservations, sdkApis.billing, sdkExecutor)
    val cashier: CashierFacade = CashierFacade(sdkApis.billing, sdkExecutor)
    val financeRegistry: FinanceRegistryFacade = FinanceRegistryFacade(sdkApis.billing, sdkExecutor)
    val folios: FoliosFacade = FoliosFacade(sdkApis.billing, sdkExecutor)
    val folioRouting: FolioRoutingFacade = FolioRoutingFacade(sdkApis.billing, sdkExecutor)
    val payments: PaymentsFacade = PaymentsFacade(sdkApis.billing, sdkExecutor)
    val receiptRequests: ReceiptRequestsFacade = ReceiptRequestsFacade(sdkApis.billing, sdkExecutor)
    val cardAuthorizations: CardAuthorizationsFacade = CardAuthorizationsFacade(sdkApis.billing, sdkExecutor)
    val refundRequests: RefundRequestsFacade = RefundRequestsFacade(sdkApis.billing, sdkExecutor)
    val checkOut: CheckOutFacade = CheckOutFacade(sdkApis.frontdesk, sdkExecutor)
    val companies: CompaniesFacade = CompaniesFacade(sdkApis.guests, sdkExecutor)
    val checklists: ChecklistsFacade = ChecklistsFacade(sdkApis.checklists, sdkApis.files, sdkExecutor, storageHttp)
    val checklistConfig: ChecklistConfigFacade = ChecklistConfigFacade(sdkApis.checklists, sdkExecutor)
    val checklistReports: ChecklistReportsFacade = ChecklistReportsFacade(sdkApis.checklists, sdkExecutor)
    val notifications: NotificationsFacade = NotificationsFacade(sdkApis.notifications, sdkExecutor)
    val staff: StaffFacade = StaffFacade(sdkApis.staff, sdkExecutor)
    val staffConfig: StaffConfigFacade = StaffConfigFacade(sdkApis.staff, sdkExecutor)
    val reports: ReportsFacade = ReportsFacade(sdkApis.reporting, sdkApis.files, sdkExecutor)
    val endOfDay: EndOfDayFacade = EndOfDayFacade(sdkApis.reporting, sdkApis.endOfDay, sdkExecutor)
    val housekeeping: HousekeepingTasksFacade =
        HousekeepingTasksFacade(sdkApis.housekeeping, sdkApis.rooms, sdkExecutor)
    val housekeepingExecution: HousekeepingExecutionFacade =
        HousekeepingExecutionFacade(sdkApis.housekeeping, sdkExecutor)
    val housekeepingConfig: HousekeepingConfigFacade =
        HousekeepingConfigFacade(sdkApis.housekeeping, sdkApis.checklists, sdkExecutor)
    val housekeepingPlan: HousekeepingPlanFacade = HousekeepingPlanFacade(sdkApis.housekeeping, sdkExecutor)
    val lostAndFound: LostAndFoundFacade = LostAndFoundFacade(sdkApis.housekeeping, sdkExecutor)
    val damages: DamageReportsFacade = DamageReportsFacade(sdkApis.housekeeping, sdkExecutor)

    /**
     * O stream da sessão corrente: cada conexão leva o `Bearer` da sessão aberta quando ela abre. Sair de uma sessão
     * (logout, `Ended` ou troca de `sessionId`) encerra as assinaturas abertas sob ela.
     */
    val realtime: RealtimeClient = RealtimeClient(sdkApis.stream, scope) { session.state.value.sessionId() }

    init {
        // Síncrono, na própria transição: nenhuma sessão que sai escapa, nem a que o `StateFlow` juntaria. Ordem de
        // lock: sessão → tempo real; a sessão corrente acima é lida sem lock, então o inverso nunca acontece.
        session.onSessionExit = realtime::endSession
    }

    private fun SessionState.sessionId(): String? = (this as? SessionState.Active)?.sessionId

    /** Executa as operações cruas; as features usam as fachadas do `core` (ADR 0008). */
    @RawSdkAccess
    val executor: ApiExecutor get() = sdkExecutor

    /** As operações geradas do `sdk`; as features usam as fachadas do `core` (ADR 0008). */
    @RawSdkAccess
    val apis: Apis get() = sdkApis

    /**
     * Fecha localmente: pede o cancelamento do escopo do refresh e do tempo real, sem esperar que os jobs terminem,
     * e fecha o cliente e o `engine`. As assinaturas completam e os corpos abertos do stream se soltam à medida que
     * os jobs cancelados terminam, o que pode ser depois de o `close()` voltar. Não faz logout nem avisa o
     * servidor; para trocar de servidor, chame `session.logout()` e depois `close()`. Chamadas feitas depois do
     * `close()`, ou em curso durante ele, terminam em `CancellationException`, não em `ApiError`.
     */
    override fun close() {
        scope.cancel()
        http.close()
        storageHttp.close()
        engine.close()
    }
}

/** As `<Tag>Api` geradas usadas pelo `core` e pelo `demo-seed`, sobre a mesma base, criadas no primeiro uso. */
class Apis(
    base: HttpClientOgen,
) {
    val iam: IamApi by lazy { IamApi(base) }
    val meta: MetaApi by lazy { MetaApi(base) }
    val hotel: HotelApi by lazy { HotelApi(base) }
    val rooms: RoomsApi by lazy { RoomsApi(base) }
    val frontdesk: FrontdeskApi by lazy { FrontdeskApi(base) }
    val reservations: ReservationsApi by lazy { ReservationsApi(base) }
    val stream: StreamApi by lazy { StreamApi(base) }
    val rates: RatesApi by lazy { RatesApi(base) }
    val guests: GuestsApi by lazy { GuestsApi(base) }
    val fnrh: FNRHApi by lazy { FNRHApi(base) }
    val staff: StaffApi by lazy { StaffApi(base) }
    val billing: BillingApi by lazy { BillingApi(base) }
    val files: FilesApi by lazy { FilesApi(base) }
    val maintenance: MaintenanceApi by lazy { MaintenanceApi(base) }
    val checklists: ChecklistsApi by lazy { ChecklistsApi(base) }
    val notifications: NotificationsApi by lazy { NotificationsApi(base) }
    val endOfDay: EndOfDayApi by lazy { EndOfDayApi(base) }
    val reporting: ReportingApi by lazy { ReportingApi(base) }
    val housekeeping: HousekeepingApi by lazy { HousekeepingApi(base) }
    val audit: AuditApi by lazy { AuditApi(base) }
    val printing: PrintingApi by lazy { PrintingApi(base) }
    val payments: PaymentsApi by lazy { PaymentsApi(base) }
}
