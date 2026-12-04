package com.zeny.desktop.app.session

import com.zeny.desktop.app.account.MySessionsSource
import com.zeny.desktop.app.cashier.CashierSource
import com.zeny.desktop.app.checklists.ChecklistsSource
import com.zeny.desktop.app.checklists.RoomChoice
import com.zeny.desktop.app.endofday.EndOfDaySource
import com.zeny.desktop.app.folio.CardAuthorizationSource
import com.zeny.desktop.app.folio.ExpiringPreAuthorizationSource
import com.zeny.desktop.app.folio.FolioAccountSource
import com.zeny.desktop.app.folio.FolioCorrectionSource
import com.zeny.desktop.app.folio.FolioSource
import com.zeny.desktop.app.folio.PaymentSource
import com.zeny.desktop.app.folio.ReceiptRequestSource
import com.zeny.desktop.app.folio.RefundRequestSource
import com.zeny.desktop.app.folio.RoutingSource
import com.zeny.desktop.app.guests.CompanySource
import com.zeny.desktop.app.guests.GuestSource
import com.zeny.desktop.app.housekeeping.Housekeeper
import com.zeny.desktop.app.housekeeping.HousekeepingExecutionSource
import com.zeny.desktop.app.housekeeping.HousekeepingTasksSource
import com.zeny.desktop.app.housekeeping.OccurrencesSource
import com.zeny.desktop.app.housekeeping.housekeepersOf
import com.zeny.desktop.app.maintenance.MaintenanceSource
import com.zeny.desktop.app.management.AccessSource
import com.zeny.desktop.app.management.AuditSource
import com.zeny.desktop.app.management.ChecklistConfigSource
import com.zeny.desktop.app.management.ChildAgeBand
import com.zeny.desktop.app.management.FinanceRegistrySource
import com.zeny.desktop.app.management.FnrhSource
import com.zeny.desktop.app.management.GroupsSource
import com.zeny.desktop.app.management.HotelSettingsSource
import com.zeny.desktop.app.management.HousekeepingConfigSource
import com.zeny.desktop.app.management.PaymentProvidersSource
import com.zeny.desktop.app.management.PrintingSource
import com.zeny.desktop.app.management.PurgeSimulationSource
import com.zeny.desktop.app.management.RateCatalogSource
import com.zeny.desktop.app.management.RatePricingSource
import com.zeny.desktop.app.management.RateRegistrySource
import com.zeny.desktop.app.management.RoomRegistrySource
import com.zeny.desktop.app.management.StaffConfigSource
import com.zeny.desktop.app.management.childBandsOf
import com.zeny.desktop.app.notifications.NotificationsSource
import com.zeny.desktop.app.reception.CheckOutSource
import com.zeny.desktop.app.reception.DocumentPrintSource
import com.zeny.desktop.app.reception.DocumentTarget
import com.zeny.desktop.app.reception.GuestPick
import com.zeny.desktop.app.reception.HolderSummary
import com.zeny.desktop.app.reception.ReceptionSource
import com.zeny.desktop.app.reception.RegistrationCards
import com.zeny.desktop.app.reception.toGuestPick
import com.zeny.desktop.app.reception.toHolderSummary
import com.zeny.desktop.app.reports.ReportsSource
import com.zeny.desktop.app.reservations.AvailabilitySource
import com.zeny.desktop.app.reservations.NewReservationSource
import com.zeny.desktop.app.reservations.PendingSource
import com.zeny.desktop.app.reservations.ReservationCancelSource
import com.zeny.desktop.app.reservations.ReservationChangeSource
import com.zeny.desktop.app.reservations.ReservationConfirmSource
import com.zeny.desktop.app.reservations.ReservationConfirmations
import com.zeny.desktop.app.reservations.ReservationReactivateSource
import com.zeny.desktop.app.reservations.ReservationSearchSource
import com.zeny.desktop.app.rooms.NaturalOrder
import com.zeny.desktop.app.rooms.RoomsSource
import com.zeny.desktop.app.schedule.ScheduleSource
import com.zeny.desktop.app.traces.RoomOption
import com.zeny.desktop.app.traces.TracesSource
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AppNotification
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.ApprovalInput
import com.zeny.desktop.core.facade.ArchivedReport
import com.zeny.desktop.core.facade.AreaInput
import com.zeny.desktop.core.facade.AssignmentPlan
import com.zeny.desktop.core.facade.AttachmentContent
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.AttachmentUpload
import com.zeny.desktop.core.facade.AuditFilter
import com.zeny.desktop.core.facade.AuditPage
import com.zeny.desktop.core.facade.BlockKind
import com.zeny.desktop.core.facade.BlockPickUpInput
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.CancelInput
import com.zeny.desktop.core.facade.CancellationPolicyInput
import com.zeny.desktop.core.facade.CaptureInput
import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.core.facade.CardAuthorizationInput
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.core.facade.CardReceiptInput
import com.zeny.desktop.core.facade.CardResultInput
import com.zeny.desktop.core.facade.CashCount
import com.zeny.desktop.core.facade.CashMovementType
import com.zeny.desktop.core.facade.CashPointInput
import com.zeny.desktop.core.facade.CheckInInput
import com.zeny.desktop.core.facade.CheckOutResult
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ChecklistExecutionFilter
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.core.facade.ChecklistRoutineInput
import com.zeny.desktop.core.facade.ChecklistTemplateInput
import com.zeny.desktop.core.facade.CleaningType
import com.zeny.desktop.core.facade.CleaningTypeInput
import com.zeny.desktop.core.facade.CommonArea
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.facade.CompanyEdit
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.facade.CreateUserInput
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.DamageRequest
import com.zeny.desktop.core.facade.DamageReview
import com.zeny.desktop.core.facade.DayList
import com.zeny.desktop.core.facade.DayPanel
import com.zeny.desktop.core.facade.Department
import com.zeny.desktop.core.facade.DepositSettlementResult
import com.zeny.desktop.core.facade.DerivationInput
import com.zeny.desktop.core.facade.DocumentQuery
import com.zeny.desktop.core.facade.Employee
import com.zeny.desktop.core.facade.EmployeeInput
import com.zeny.desktop.core.facade.EndOfDayPending
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.ExportRequest
import com.zeny.desktop.core.facade.FailedItem
import com.zeny.desktop.core.facade.FnrhChoice
import com.zeny.desktop.core.facade.FnrhSettingsInput
import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.GenerateInput
import com.zeny.desktop.core.facade.GenerationResult
import com.zeny.desktop.core.facade.GuaranteePolicyInput
import com.zeny.desktop.core.facade.GuestDataExport
import com.zeny.desktop.core.facade.GuestDocumentInput
import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.GuestWriteResult
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.facade.HotelInput
import com.zeny.desktop.core.facade.HotelVersion
import com.zeny.desktop.core.facade.HousekeepingInspection
import com.zeny.desktop.core.facade.HousekeepingReport
import com.zeny.desktop.core.facade.HousekeepingTask
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.core.facade.InspectionCompletion
import com.zeny.desktop.core.facade.InspectionOutcome
import com.zeny.desktop.core.facade.LateCheckOutQuote
import com.zeny.desktop.core.facade.LocationHistoryEntry
import com.zeny.desktop.core.facade.LogoUpload
import com.zeny.desktop.core.facade.LostAndFoundItem
import com.zeny.desktop.core.facade.LostAndFoundRequest
import com.zeny.desktop.core.facade.MaintenanceReport
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.NewGuest
import com.zeny.desktop.core.facade.NewTrace
import com.zeny.desktop.core.facade.NotificationPreference
import com.zeny.desktop.core.facade.OutOfOrderEdit
import com.zeny.desktop.core.facade.OutOfOrderFilter
import com.zeny.desktop.core.facade.OutOfOrderInput
import com.zeny.desktop.core.facade.OutOfOrderVersion
import com.zeny.desktop.core.facade.OverbookingLimitInput
import com.zeny.desktop.core.facade.PackageInput
import com.zeny.desktop.core.facade.PasswordReset
import com.zeny.desktop.core.facade.PaymentInput
import com.zeny.desktop.core.facade.PaymentProviderUpdate
import com.zeny.desktop.core.facade.PaymentRequestStatus
import com.zeny.desktop.core.facade.PdfDocument
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.core.facade.PinReset
import com.zeny.desktop.core.facade.PlanChange
import com.zeny.desktop.core.facade.PlanPublication
import com.zeny.desktop.core.facade.PostingInput
import com.zeny.desktop.core.facade.PreAuthorizationInput
import com.zeny.desktop.core.facade.PreferenceChange
import com.zeny.desktop.core.facade.PriceValuesInput
import com.zeny.desktop.core.facade.PrintJobStatus
import com.zeny.desktop.core.facade.PrinterKind
import com.zeny.desktop.core.facade.ProviderRefundInput
import com.zeny.desktop.core.facade.PurgeSimulation
import com.zeny.desktop.core.facade.RatePlanInput
import com.zeny.desktop.core.facade.RateSelectionInput
import com.zeny.desktop.core.facade.ReceiptRequest
import com.zeny.desktop.core.facade.ReceiptRequestInput
import com.zeny.desktop.core.facade.ReceiptRequestPage
import com.zeny.desktop.core.facade.ReceiptRequestStatus
import com.zeny.desktop.core.facade.RecordEntriesInput
import com.zeny.desktop.core.facade.RefundInput
import com.zeny.desktop.core.facade.RefundRequest
import com.zeny.desktop.core.facade.RefusalReason
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.core.facade.ReportPeriod
import com.zeny.desktop.core.facade.ReservationCardToken
import com.zeny.desktop.core.facade.ReservationChangeInput
import com.zeny.desktop.core.facade.ReservationFilter
import com.zeny.desktop.core.facade.ReservationVersion
import com.zeny.desktop.core.facade.RestrictionChangeInput
import com.zeny.desktop.core.facade.RevealedDocument
import com.zeny.desktop.core.facade.RoleInput
import com.zeny.desktop.core.facade.RoomBlockChangeInput
import com.zeny.desktop.core.facade.RoomBlockInput
import com.zeny.desktop.core.facade.RoomFeatureInput
import com.zeny.desktop.core.facade.RoomInput
import com.zeny.desktop.core.facade.RoomMoveInput
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.core.facade.RoomStatusVersion
import com.zeny.desktop.core.facade.RoomTypeInput
import com.zeny.desktop.core.facade.RoomingListInput
import com.zeny.desktop.core.facade.RoutingRuleInput
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.facade.ScheduleEntry
import com.zeny.desktop.core.facade.SchedulePatternInput
import com.zeny.desktop.core.facade.SchedulePatternUpdateInput
import com.zeny.desktop.core.facade.ScheduledCleaningInput
import com.zeny.desktop.core.facade.ScheduledCleaningUpdateInput
import com.zeny.desktop.core.facade.SeasonInput
import com.zeny.desktop.core.facade.SensitiveDataInput
import com.zeny.desktop.core.facade.ShiftInput
import com.zeny.desktop.core.facade.ShiftUpdateInput
import com.zeny.desktop.core.facade.SplitPart
import com.zeny.desktop.core.facade.StatementAudience
import com.zeny.desktop.core.facade.TaskCompletion
import com.zeny.desktop.core.facade.TaskRequest
import com.zeny.desktop.core.facade.TefCardAuthorizationInput
import com.zeny.desktop.core.facade.TefReceiptInput
import com.zeny.desktop.core.facade.TemplateCompliance
import com.zeny.desktop.core.facade.TraceChange
import com.zeny.desktop.core.facade.TraceFilter
import com.zeny.desktop.core.facade.TraceVersion
import com.zeny.desktop.core.facade.TransactionCodeCreateInput
import com.zeny.desktop.core.facade.TransactionCodeUpdateInput
import com.zeny.desktop.core.facade.UserNames
import com.zeny.desktop.core.facade.VersionedFolio
import com.zeny.desktop.core.facade.WalkInInput
import com.zeny.desktop.core.facade.WorkOrderCompletion
import com.zeny.desktop.core.facade.WorkOrderEdit
import com.zeny.desktop.core.facade.WorkOrderFilter
import com.zeny.desktop.core.facade.WorkOrderOpenInput
import com.zeny.desktop.core.facade.WorkOrderUpload
import com.zeny.desktop.core.facade.WorkOrderVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.realtime.RealtimeStatus
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.model.AreaResponse
import com.zeny.desktop.sdk.model.AvailabilityResponse
import com.zeny.desktop.sdk.model.BookingResponse
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.CardPreAuthorizationResponse
import com.zeny.desktop.sdk.model.CashMovementResponse
import com.zeny.desktop.sdk.model.CashPointResponse
import com.zeny.desktop.sdk.model.CashierShiftReportResponse
import com.zeny.desktop.sdk.model.CashierShiftResponse
import com.zeny.desktop.sdk.model.CheckInResponse
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import com.zeny.desktop.sdk.model.ChecklistVersionSummaryResponse
import com.zeny.desktop.sdk.model.CleaningTypeResponse
import com.zeny.desktop.sdk.model.CompanyResponse
import com.zeny.desktop.sdk.model.ConsentResponse
import com.zeny.desktop.sdk.model.DepartmentResponse
import com.zeny.desktop.sdk.model.DepositShortfallResponse
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.EarlyLateQuoteResponse
import com.zeny.desktop.sdk.model.EmployeeResponse
import com.zeny.desktop.sdk.model.FnrhStatusResponse
import com.zeny.desktop.sdk.model.FnrhSubmissionResponse
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.FolioStatementResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.GuestAttachmentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.HotelResponse
import com.zeny.desktop.sdk.model.HousekeepingObservationResponse
import com.zeny.desktop.sdk.model.InventoryRecountResponse
import com.zeny.desktop.sdk.model.InventoryResponse
import com.zeny.desktop.sdk.model.OperationalSettingsDto
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import com.zeny.desktop.sdk.model.OverbookingLimitResponse
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.PaymentResponse
import com.zeny.desktop.sdk.model.PendingGuaranteeResponse
import com.zeny.desktop.sdk.model.PermissionResponse
import com.zeny.desktop.sdk.model.PolicySettingsDto
import com.zeny.desktop.sdk.model.PostingResponse
import com.zeny.desktop.sdk.model.PreAuthorizationCaptureResponse
import com.zeny.desktop.sdk.model.QuoteResponse
import com.zeny.desktop.sdk.model.RatePlanResponse
import com.zeny.desktop.sdk.model.RatePriceChangeResponse
import com.zeny.desktop.sdk.model.RatePricesResponse
import com.zeny.desktop.sdk.model.ReallocationRequiredResponse
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import com.zeny.desktop.sdk.model.ReservationHistoryResponse
import com.zeny.desktop.sdk.model.ReservationListItemResponse
import com.zeny.desktop.sdk.model.RestrictionChangeResponse
import com.zeny.desktop.sdk.model.RestrictionsResponse
import com.zeny.desktop.sdk.model.RoleResponse
import com.zeny.desktop.sdk.model.RoomAssignmentResponse
import com.zeny.desktop.sdk.model.RoomBlockResponse
import com.zeny.desktop.sdk.model.RoomDiscrepancyResponse
import com.zeny.desktop.sdk.model.RoomFeatureResponse
import com.zeny.desktop.sdk.model.RoomMoveResponse
import com.zeny.desktop.sdk.model.RoomResponse
import com.zeny.desktop.sdk.model.RoomStatusChangeResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomSuggestionResponse
import com.zeny.desktop.sdk.model.RoomTypeResponse
import com.zeny.desktop.sdk.model.RoutingRuleResponse
import com.zeny.desktop.sdk.model.SchedulePatternResponse
import com.zeny.desktop.sdk.model.ScheduledCleaningResponse
import com.zeny.desktop.sdk.model.SeasonResponse
import com.zeny.desktop.sdk.model.SessionResponse
import com.zeny.desktop.sdk.model.ShiftResponse
import com.zeny.desktop.sdk.model.TaxSettingsDto
import com.zeny.desktop.sdk.model.TraceResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import com.zeny.desktop.sdk.model.TransferResponse
import com.zeny.desktop.sdk.model.UndoCheckInResponse
import com.zeny.desktop.sdk.model.UserResponse
import com.zeny.desktop.sdk.model.WalkInResponse
import com.zeny.desktop.sdk.model.WorkOrderResponse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val GUEST_SEARCH_LIMIT = 20

/** O que o `app` usa de um servidor: a sessão e as fachadas do `core`. Os testes do `app` usam um falso. */
@Suppress("TooManyFunctions") // uma porta opcional por área do `core`
interface ServerConnection : AutoCloseable {
    val state: StateFlow<SessionState>

    suspend fun login(
        login: String,
        password: String,
    )

    suspend fun changePassword(
        current: String,
        new: String,
    )

    suspend fun retryPasswordChangeRefresh()

    suspend fun logout()

    suspend fun me(): Me

    suspend fun hotel(): HotelInfo

    suspend fun businessDate(): BusinessDate

    suspend fun grant(
        required: ApiError.ApprovalRequired,
        input: ApprovalInput,
    ): String

    /** As leituras e o stream do mapa de UHs; `null` quando a conexão não os oferece. */
    fun roomsSource(): RoomsSource? = null

    /** A execução de checklists; `null` quando a conexão não a oferece. */
    fun checklistsSource(): ChecklistsSource? = null

    /** As ordens de serviço da manutenção; `null` quando a conexão não as oferece. */
    fun maintenanceSource(): MaintenanceSource? = null

    /** As leituras da recepção do dia; `null` quando a conexão não as oferece. */
    fun receptionSource(): ReceptionSource? = null

    /** Os recados; `null` quando a conexão não os oferece. */
    fun tracesSource(): TracesSource? = null

    /** A escala do dia, os setores e o dia do hotel; `null` quando a conexão não os oferece. */
    fun scheduleSource(): ScheduleSource? = null

    /** As pendências antes de fechar o dia e o fuso do hotel; `null` quando a conexão não os oferece. */
    fun endOfDaySource(): EndOfDaySource? = null

    /** Os relatórios (painel do dia, arquivo do fechamento e exportações), ou nulo sem a porta nesta conexão. */
    fun reportsSource(): ReportsSource? = null

    /** A busca de reservas; `null` quando a conexão não a oferece. */
    fun reservationSearchSource(): ReservationSearchSource? = null

    /** A disponibilidade e a cotação; `null` quando a conexão não as oferece. */
    fun availabilitySource(): AvailabilitySource? = null

    /** A ficha de registro em PDF; `null` quando a conexão não a oferece. */
    fun registrationCards(): RegistrationCards? = null

    /** A criação de reserva a partir da cotação; `null` quando a conexão não a oferece. */
    fun newReservationSource(): NewReservationSource? = null

    /** A alteração de reserva; `null` quando a conexão não a oferece. */
    fun reservationChangeSource(): ReservationChangeSource? = null

    /** A confirmação da pré-reserva; `null` quando a conexão não a oferece. */
    fun reservationConfirmSource(): ReservationConfirmSource? = null

    /** A confirmação da reserva em PDF; `null` quando a conexão não a oferece. */
    fun reservationConfirmations(): ReservationConfirmations? = null

    /** O cancelamento de reserva; `null` quando a conexão não o oferece. */
    fun reservationCancelSource(): ReservationCancelSource? = null

    /** A reativação de reserva; `null` quando a conexão não a oferece. */
    fun reservationReactivateSource(): ReservationReactivateSource? = null

    /** As listas de pendências de reservas; `null` quando a conexão não as oferece. */
    fun pendingSource(): PendingSource? = null

    /** O turno de caixa; `null` quando a conexão não o oferece. */
    fun cashierSource(): CashierSource? = null

    /** As contas da hospedagem; `null` quando a conexão não as oferece. */
    fun folioSource(): FolioSource? = null

    /** Os pagamentos da conta; `null` quando a conexão não os oferece. */
    fun paymentSource(): PaymentSource? = null

    /** O check-out e a cotação do late check-out; `null` quando a conexão não os oferece. */
    fun checkOutSource(): CheckOutSource? = null

    /** As correções da conta (ajustar, remover a taxa, transferir, dividir); `null` quando a conexão não as oferece. */
    fun folioCorrectionSource(): FolioCorrectionSource? = null

    /** As cauções a vencer; `null` quando a conexão não as oferece. */
    fun expiringPreAuthorizationSource(): ExpiringPreAuthorizationSource? = null

    /**
     * O pagador, o limite e a reabertura da conta (leitura com o `ETag`, `PUT`, empresas e reabrir); `null` sem a
     * conexão que os ofereça.
     */
    fun folioAccountSource(): FolioAccountSource? = null

    /** O roteamento da conta (regras e a conta da empresa); `null` quando a conexão não o oferece. */
    fun routingSource(): RoutingSource? = null

    /** Os pedidos de recebimento (Pix e cartão) da conta; `null` quando a conexão não os oferece. */
    fun receiptRequestSource(): ReceiptRequestSource? = null

    /** As cauções por cartão integradas da conta; `null` quando a conexão não as oferece. */
    fun cardAuthorizationSource(): CardAuthorizationSource? = null

    /** Os pedidos de devolução pelo provedor da conta; `null` quando a conexão não os oferece. */
    fun refundRequestSource(): RefundRequestSource? = null

    /** A busca, o perfil e a edição de hóspedes; `null` quando a conexão não os oferece. */
    fun guestSource(): GuestSource? = null

    /** A busca, o cadastro e a edição de empresas; `null` quando a conexão não os oferece (a aba não existe). */
    fun companySource(): CompanySource? = null

    /** O sino e o painel de notificações; `null` quando a conexão não os oferece (o sino não aparece). */
    fun notificationsSource(): NotificationsSource? = null

    /** "Minhas sessões" da casca; `null` quando a conexão não as oferece (o botão não aparece). */
    fun mySessionsSource(): MySessionsSource? = null

    /** As tarefas de governança; `null` quando a conexão não as oferece (a aba "Tarefas" não existe). */
    fun housekeepingTasksSource(): HousekeepingTasksSource? = null

    /** A execução e a inspeção das tarefas; `null` quando a conexão não as oferece (o detalhe fica sem ações). */
    fun housekeepingExecutionSource(): HousekeepingExecutionSource? = null

    /** Os achados e perdidos da Governança; `null` quando a conexão não os oferece (a aba "Achados" não existe). */
    fun occurrencesSource(): OccurrencesSource? = null

    /** Os dados, os parâmetros e o logotipo do hotel; `null` quando a conexão não os oferece (a seção não existe). */
    fun hotelSettingsSource(): HotelSettingsSource? = null

    /** O cadastro de UHs, tipos, áreas e características; `null` quando a conexão não o oferece (sem a seção). */
    fun roomRegistrySource(): RoomRegistrySource? = null

    /** O cadastro de temporadas, planos, derivação, políticas e pacotes; `null` quando a conexão não o oferece. */
    fun rateRegistrySource(): RateRegistrySource? = null

    /** As políticas de cancelamento e de garantia; `null` quando a conexão não as oferece (sem as duas abas). */
    fun rateCatalogSource(): RateCatalogSource? = null

    /** Os pontos de caixa e os códigos de lançamento; `null` quando a conexão não os oferece (sem a seção). */
    fun financeRegistrySource(): FinanceRegistrySource? = null

    /** Os tipos de limpeza e as faxinas programadas; `null` quando a conexão não os oferece. */
    fun housekeepingConfigSource(): HousekeepingConfigSource? = null

    /** Os setores e os turnos; `null` quando a conexão não os oferece. */
    fun staffConfigSource(): StaffConfigSource? = null

    /** Os modelos de checklist; `null` quando a conexão não os oferece. */
    fun checklistConfigSource(): ChecklistConfigSource? = null

    /** O inventário por tipo de UH (e, depois, os bloqueios de grupo); `null` quando a conexão não o oferece. */
    fun groupsSource(): GroupsSource? = null

    /** O catálogo de permissões e os perfis de acesso; `null` quando a conexão não os oferece (sem a seção). */
    fun accessSource(): AccessSource? = null

    /** A trilha de auditoria; `null` quando a conexão não a oferece (sem a seção "Auditoria"). */
    fun auditSource(): AuditSource? = null

    /** A simulação do expurgo dos dados sensíveis; `null` quando a conexão não a oferece (sem a seção). */
    fun purgeSimulationSource(): PurgeSimulationSource? = null

    /** A fila de envio e o status da FNRH; `null` quando a conexão não os oferece (sem a seção "FNRH"). */
    fun fnrhSource(): FnrhSource? = null

    /** Os agentes de impressão; `null` quando a conexão não os oferece (sem a seção "Impressão"). */
    fun printingSource(): PrintingSource? = null

    /** Os provedores de pagamento; `null` quando a conexão não os oferece (sem a seção "Pagamentos"). */
    fun paymentProvidersSource(): PaymentProvidersSource? = null

    /** O envio da ficha, da confirmação e do extrato à impressora do hotel; `null` quando a conexão não o oferece. */
    fun documentPrintSource(): DocumentPrintSource? = null

    /** Os preços do plano (grade, gravação e retirada em massa); `null` quando a conexão não os oferece (sem a aba). */
    fun ratePricingSource(): RatePricingSource? = null
}

/** Adaptador sobre o `ZenyCore`: só repassa ao `SessionManager` e às fachadas. Fecha o `core` no `close()`. */
@Suppress("TooManyFunctions") // adaptador que repassa cada operação do `core`
class CoreConnection(
    private val core: ZenyCore,
) : ServerConnection {
    override val state: StateFlow<SessionState> get() = core.session.state

    override suspend fun login(
        login: String,
        password: String,
    ) {
        core.session.login(login, password)
    }

    override suspend fun changePassword(
        current: String,
        new: String,
    ) = core.session.changePassword(current, new)

    override suspend fun retryPasswordChangeRefresh() = core.session.retryPasswordChangeRefresh()

    override suspend fun logout() = core.session.logout()

    override suspend fun me(): Me = core.account.me()

    override suspend fun hotel(): HotelInfo = core.hotel.hotel()

    override suspend fun businessDate(): BusinessDate = core.hotel.businessDate()

    override suspend fun grant(
        required: ApiError.ApprovalRequired,
        input: ApprovalInput,
    ): String = core.approvals.grant(required, input)

    private val rooms =
        object : RoomsSource {
            override suspend fun statuses(): List<RoomStatusResponse> = core.rooms.statuses()

            override suspend fun roomTypes(): List<RoomTypeResponse> = core.rooms.roomTypes()

            override suspend fun room(id: String): RoomResponse = core.rooms.room(id)

            override suspend fun status(id: String): RoomStatusResponse = core.rooms.status(id)

            override suspend fun statusVersion(id: String): RoomStatusVersion = core.rooms.statusVersion(id)

            override suspend fun changeHousekeeping(
                current: RoomStatusVersion,
                transition: HousekeepingTransition,
                requiresInspection: Boolean,
            ): RoomStatusVersion = core.rooms.changeHousekeeping(current, transition, requiresInspection)

            override suspend fun recordObservation(
                id: String,
                occupancy: FoundOccupancy,
                guestCount: Int?,
            ): HousekeepingObservationResponse = core.rooms.recordObservation(id, occupancy, guestCount)

            override suspend fun setServiceFlag(
                id: String,
                flag: RoomServiceFlag,
            ): RoomStatusVersion = core.rooms.setServiceFlag(id, flag)

            override suspend fun historyPage(
                id: String,
                cursor: String?,
            ): Page<RoomStatusChangeResponse> = core.rooms.historyPage(id, cursor)

            override suspend fun discrepancies(): List<RoomDiscrepancyResponse> = core.rooms.discrepancies()

            override suspend fun outOfOrderPage(
                filter: OutOfOrderFilter,
                cursor: String?,
            ): Page<OutOfOrderResponse> = core.outOfOrder.page(filter, cursor)

            override suspend fun outOfOrderPeriod(
                roomId: String,
                periodId: String,
            ): OutOfOrderVersion = core.outOfOrder.period(roomId, periodId)

            override fun openOutOfOrder(
                roomId: String,
                input: OutOfOrderInput,
            ): ApprovableAction<OutOfOrderResponse> = core.outOfOrder.open(roomId, input)

            override fun updateOutOfOrder(
                current: OutOfOrderVersion,
                edit: OutOfOrderEdit,
            ): ApprovableAction<OutOfOrderResponse> = core.outOfOrder.update(current, edit)

            override fun releaseOutOfOrder(
                roomId: String,
                periodId: String,
            ): ApprovableAction<OutOfOrderResponse> = core.outOfOrder.release(roomId, periodId)

            override suspend fun userNames(): UserNames = core.account.userNames()

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override fun events(topics: Set<String>): Flow<RealtimeEvent> = core.realtime.subscribe(topics)

            override val realtimeStatus: StateFlow<RealtimeStatus> get() = core.realtime.status

            override val offersRoomInspection: Boolean get() = true

            override suspend fun inspectRoom(roomId: String): HousekeepingInspection =
                core.housekeepingExecution.inspectRoom(roomId)
        }

    /**
     * O mapa sobre `core.rooms`, `core.outOfOrder` (os bloqueios), `core.realtime`, `core.account` (os nomes dos
     * autores) e `core.hotel` (o fuso).
     */
    override fun roomsSource(): RoomsSource = rooms

    @Suppress("TooManyFunctions") // adaptador que repassa cada operação da porta ao `core`
    private val checklists =
        object : ChecklistsSource {
            override suspend fun templates(cursor: String?): Page<ChecklistTemplateSummaryResponse> =
                core.checklists.templates(cursor)

            override suspend fun executions(
                filter: ChecklistExecutionFilter,
                cursor: String?,
            ): Page<ChecklistExecutionSummaryResponse> = core.checklists.executions(filter, cursor)

            override suspend fun execution(id: String): ChecklistExecutionVersion = core.checklists.execution(id)

            override suspend fun start(templateId: String): ChecklistExecutionVersion =
                core.checklists.start(templateId)

            override suspend fun startScheduled(id: String): ChecklistExecutionVersion =
                core.checklists.startScheduled(id)

            override suspend fun replaceAnswers(
                current: ChecklistExecutionVersion,
                answers: List<ChecklistAnswer>,
            ): ChecklistExecutionVersion = core.checklists.replaceAnswers(current, answers)

            override suspend fun complete(id: String): ChecklistCompletion = core.checklists.complete(id)

            override suspend fun uploadPhoto(
                photo: PhotoUpload,
                clientFileId: String,
            ): String = core.checklists.uploadPhoto(photo, clientFileId)

            override suspend fun downloadPhoto(fileId: String): ByteArray = core.checklists.downloadPhoto(fileId)

            override suspend fun userNames(): UserNames = core.account.userNames()

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun compliance(period: ReportPeriod): List<TemplateCompliance> =
                core.checklistReports.compliance(period)

            override suspend fun failedItems(period: ReportPeriod): List<FailedItem> =
                core.checklistReports.failedItems(period)

            override suspend fun locationHistory(
                roomId: String,
                period: ReportPeriod,
                cursor: String?,
            ): Page<LocationHistoryEntry> = core.checklistReports.locationHistory(roomId, period, cursor)

            override suspend fun rooms(): List<RoomChoice> =
                core.rooms
                    .statuses()
                    .filter { it.active }
                    .sortedWith(compareBy(NaturalOrder) { it.number })
                    .map { RoomChoice(it.roomId.toString(), it.number) }
        }

    /**
     * A execução de checklists sobre `core.checklists`, `core.account` (os nomes) e `core.hotel` (o fuso); os
     * relatórios sobre `core.checklistReports` e as UHs do histórico sobre `core.rooms`.
     */
    override fun checklistsSource(): ChecklistsSource = checklists

    private val schedule =
        object : ScheduleSource {
            override suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry> = core.staff.scheduleOf(date)

            override suspend fun departments(): List<Department> = core.staff.departments()

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()
        }

    /** A escala sobre `core.staff` e o dia do hotel sobre `core.hotel`. */
    override fun scheduleSource(): ScheduleSource = schedule

    private val endOfDay =
        object : EndOfDaySource {
            override suspend fun pending(): EndOfDayPending = core.endOfDay.pending()

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone

            override suspend fun exportPending(format: ExportFormat): ExportFile =
                core.reports.export(ExportRequest.EndOfDayPending, format)

            override suspend fun runs(
                cursor: String?,
                limit: Int,
            ): Page<EndOfDayRun> = core.endOfDay.runs(cursor, limit)

            override suspend fun run(id: String): EndOfDayRun = core.endOfDay.run(id)

            override suspend fun issues(
                runId: String,
                cursor: String?,
                limit: Int,
            ): Page<RunIssue> = core.endOfDay.issues(runId, cursor, limit)

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override fun events(topics: Set<String>): Flow<RealtimeEvent> = core.realtime.subscribe(topics)

            override fun start(
                date: BusinessDate,
                intent: Intent,
            ): ApprovableAction<EndOfDayRun> = core.endOfDay.start(date, intent)

            override fun resume(
                id: String,
                intent: Intent,
            ): ApprovableAction<EndOfDayRun> = core.endOfDay.resume(id, intent)
        }

    /** O fechamento do dia sobre `core.endOfDay`, o dia do hotel sobre `core.hotel` e o stream, `core.realtime`. */
    override fun endOfDaySource(): EndOfDaySource = endOfDay

    private val reports =
        object : ReportsSource {
            override suspend fun dayPanel(days: Int): DayPanel = core.reports.dayPanel(days)

            override suspend fun archive(date: BusinessDate): List<ArchivedReport> = core.reports.archive(date)

            override suspend fun archivedPdf(fileId: String): PdfDocument = core.reports.archivedPdf(fileId)

            override suspend fun export(
                request: ExportRequest,
                format: ExportFormat,
            ): ExportFile = core.reports.export(request, format)

            override suspend fun housekeeping(
                from: BusinessDate,
                to: BusinessDate,
            ): HousekeepingReport = core.reports.housekeeping(from, to)

            override suspend fun maintenance(
                from: BusinessDate,
                to: BusinessDate,
            ): MaintenanceReport = core.reports.maintenance(from, to)

            override suspend fun cleaningTypeNames(): Map<String, String> =
                core.housekeeping.cleaningTypes().associate { it.id to it.name }

            override suspend fun roomTypeNames(): Map<String, String> =
                core.rooms.roomTypes().associate { it.id.toString() to it.name }

            override suspend fun employeeNames(): Map<String, String> =
                core.staff.employees().associate { it.id to it.name }

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone
        }

    /** Os relatórios sobre `core.reports` e o fuso do hotel sobre `core.hotel`. */
    override fun reportsSource(): ReportsSource = reports

    @Suppress("TooManyFunctions") // adaptador que repassa cada operação da porta ao `core`
    private val reception =
        object : ReceptionSource {
            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun dayPage(
                list: DayList,
                date: BusinessDate,
                cursor: String?,
                limit: Int,
            ): Page<ReservationListItemResponse> = core.reservations.dayPage(list, date, cursor, limit)

            override suspend fun reservation(id: String): ReservationDetailResponse = core.reservations.reservation(id)

            override suspend fun history(id: String): List<ReservationHistoryResponse> = core.reservations.history(id)

            override suspend fun roomAssignments(id: String): List<RoomAssignmentResponse> =
                core.reservations.roomAssignments(id)

            override suspend fun cardTokens(id: String): List<ReservationCardToken> = core.reservations.cardTokens(id)

            override suspend fun removeCardToken(
                id: String,
                tokenId: String,
                intent: Intent,
            ): ReservationCardToken = core.reservations.removeCardToken(id, tokenId, intent)

            override suspend fun holder(guestId: String): HolderSummary = core.guests.guest(guestId).toHolderSummary()

            override suspend fun guestPick(guestId: String): GuestPick = core.guests.guest(guestId).toGuestPick()

            override suspend fun ratePlanName(id: String): String = core.rates.ratePlan(id).name

            override suspend fun roomTypes(): List<RoomTypeResponse> = core.rooms.roomTypes()

            override suspend fun roomSuggestions(id: String): List<RoomSuggestionResponse> =
                core.reservations.roomSuggestions(id)

            override suspend fun roomStatuses(): List<RoomStatusResponse> = core.rooms.statuses()

            override suspend fun assignRoom(
                id: String,
                roomId: String,
                doNotMove: Boolean?,
            ): ReservationDetailResponse = core.reservations.assignRoom(id, roomId, doNotMove)

            override suspend fun unassignRoom(id: String): ReservationDetailResponse =
                core.reservations.unassignRoom(id)

            override suspend fun setDoNotMove(
                id: String,
                doNotMove: Boolean,
            ): ReservationDetailResponse = core.reservations.setDoNotMove(id, doNotMove)

            override suspend fun earlyLateQuote(id: String): EarlyLateQuoteResponse =
                core.reservations.earlyLateQuote(id)

            override fun checkIn(
                id: String,
                input: CheckInInput,
                intent: Intent,
            ): ApprovableAction<CheckInResponse> = core.reservations.checkIn(id, input, intent)

            override suspend fun reservationVersion(id: String): ReservationVersion =
                core.reservations.reservationVersion(id)

            override fun moveRoom(
                id: String,
                input: RoomMoveInput,
                etag: String,
                intent: Intent,
            ): ApprovableAction<RoomMoveResponse> = core.reservations.moveRoom(id, input, etag, intent)

            override fun undoCheckIn(id: String): ApprovableAction<UndoCheckInResponse> =
                core.reservations.undoCheckIn(id)

            override suspend fun quoteStay(
                arrival: BusinessDate,
                departure: BusinessDate,
                adults: Int,
                childAges: List<Int>,
            ): QuoteResponse = core.reservations.quoteStay(arrival, departure, adults, childAges)

            override suspend fun assignedRoomIds(
                from: BusinessDate,
                to: BusinessDate,
            ): Set<String> = core.reservations.assignedRoomIds(from, to)

            override fun walkIn(
                input: WalkInInput,
                intent: Intent,
            ): ApprovableAction<WalkInResponse> = core.reservations.walkIn(input, intent)

            override suspend fun searchGuests(name: String): List<GuestPick> =
                core.guests.searchByName(name, GUEST_SEARCH_LIMIT).map { it.toGuestPick() }

            override suspend fun searchGuestsByDocument(
                type: String,
                number: String,
                issuingCountry: String?,
            ): List<GuestPick> = core.guests.searchByDocument(type, number, issuingCountry).map { it.toGuestPick() }

            override suspend fun createGuest(input: NewGuest): GuestPick = core.guests.create(input).toGuestPick()

            override fun events(topics: Set<String>): Flow<RealtimeEvent> = core.realtime.subscribe(topics)
        }

    /** A recepção do dia sobre `core.reservations`, `core.guests`, `core.rates` e `core.realtime`. */
    override fun receptionSource(): ReceptionSource = reception

    @Suppress("TooManyFunctions") // adaptador que repassa cada operação da porta ao `core`
    private val traces =
        object : TracesSource {
            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun page(
                filter: TraceFilter,
                cursor: String?,
                limit: Int,
            ): Page<TraceResponse> = core.traces.page(filter, cursor, limit)

            override suspend fun trace(id: String): TraceVersion = core.traces.trace(id)

            override suspend fun create(input: NewTrace): TraceVersion = core.traces.create(input)

            override suspend fun update(
                id: String,
                change: TraceChange,
                etag: String,
            ): TraceVersion = core.traces.update(id, change, etag)

            override suspend fun resolve(id: String): TraceResponse = core.traces.resolve(id)

            override suspend fun departments(): List<Department> = core.traces.departments()

            override suspend fun reservationCode(id: String): String =
                core.reservations
                    .reservation(id)
                    .reservation.code

            override suspend fun rooms(): List<RoomOption> =
                core.rooms
                    .statuses()
                    .filter { it.active }
                    .sortedWith(compareBy(NaturalOrder) { it.number })
                    .map { RoomOption(it.roomId.toString(), it.number) }
        }

    /** Os recados sobre `core.traces`, `core.reservations`, `core.rooms`, `core.account` e `core.hotel`. */
    override fun tracesSource(): TracesSource = traces

    private val reservationSearch =
        object : ReservationSearchSource {
            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun search(
                filter: ReservationFilter,
                cursor: String?,
                limit: Int,
            ): Page<ReservationListItemResponse> = core.reservations.search(filter, cursor, limit)

            override suspend fun searchByDocument(
                query: DocumentQuery,
                statuses: Set<String>,
                cursor: String?,
                limit: Int,
            ): Page<ReservationListItemResponse> = core.reservations.searchByDocument(query, statuses, cursor, limit)

            override suspend fun holder(guestId: String): HolderSummary = core.guests.guest(guestId).toHolderSummary()

            override suspend fun roomTypes(): List<RoomTypeResponse> = core.rooms.roomTypes()
        }

    /** A busca de reservas sobre `core.hotel`, `core.reservations`, `core.guests` e `core.rooms`. */
    override fun reservationSearchSource(): ReservationSearchSource = reservationSearch

    private val availability =
        object : AvailabilitySource {
            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun availability(
                from: BusinessDate,
                to: BusinessDate,
            ): AvailabilityResponse = core.reservations.availability(from, to)

            override suspend fun quote(
                arrival: BusinessDate,
                departure: BusinessDate,
                adults: Int,
                childAges: List<Int>,
            ): QuoteResponse =
                core.reservations.quoteStay(arrival, departure, adults, childAges, includeUnavailable = true)
        }

    /** A disponibilidade e a cotação sobre `core.hotel` e `core.reservations`. */
    override fun availabilitySource(): AvailabilitySource = availability

    private val registrationCards = RegistrationCards { id -> core.documents.registrationCard(id) }

    /** A ficha de registro sobre `core.documents`. */
    override fun registrationCards(): RegistrationCards = registrationCards

    private val newReservation =
        NewReservationSource { input, intent -> core.bookings.createBooking(input, intent) }

    /** A criação de reserva sobre `core.bookings`. */
    override fun newReservationSource(): NewReservationSource = newReservation

    private val reservationChange =
        object : ReservationChangeSource {
            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun reservationVersion(id: String): ReservationVersion =
                core.reservations.reservationVersion(id)

            override suspend fun quote(
                arrival: BusinessDate,
                departure: BusinessDate,
                adults: Int,
                childAges: List<Int>,
            ): QuoteResponse = core.reservations.quoteStay(arrival, departure, adults, childAges)

            override fun changeReservation(
                id: String,
                input: ReservationChangeInput,
                etag: String,
            ): ApprovableAction<ReservationDetailResponse> = core.bookings.changeReservation(id, input, etag)
        }

    /** A alteração de reserva sobre `core.bookings`, `core.reservations` e `core.hotel`. */
    override fun reservationChangeSource(): ReservationChangeSource = reservationChange

    private val reservationConfirm =
        object : ReservationConfirmSource {
            override suspend fun reservation(id: String): ReservationDetailResponse = core.reservations.reservation(id)

            override suspend fun confirmReservation(
                id: String,
                guarantee: String,
                intent: Intent,
            ): ReservationDetailResponse = core.bookings.confirmReservation(id, guarantee, intent)
        }

    /** A confirmação da pré-reserva sobre `core.reservations` e `core.bookings`. */
    override fun reservationConfirmSource(): ReservationConfirmSource = reservationConfirm

    private val reservationConfirmations = ReservationConfirmations { id -> core.documents.reservationConfirmation(id) }

    /** A confirmação da reserva em PDF sobre `core.documents`. */
    override fun reservationConfirmations(): ReservationConfirmations = reservationConfirmations

    private val reservationCancel =
        object : ReservationCancelSource {
            override suspend fun reservation(id: String): ReservationDetailResponse = core.reservations.reservation(id)

            override fun cancelReservation(
                id: String,
                input: CancelInput,
                intent: Intent,
            ): ApprovableAction<ReservationDetailResponse> = core.bookings.cancelReservation(id, input, intent)
        }

    /** O cancelamento de reserva sobre `core.reservations` e `core.bookings`. */
    override fun reservationCancelSource(): ReservationCancelSource = reservationCancel

    private val reservationReactivate =
        ReservationReactivateSource { id, intent -> core.bookings.reactivateReservation(id, intent) }

    /** A reativação de reserva sobre `core.bookings`. */
    override fun reservationReactivateSource(): ReservationReactivateSource = reservationReactivate

    private val pending =
        object : PendingSource {
            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun pendingGuarantees(
                to: Instant,
                cursor: String?,
                limit: Int,
            ): Page<PendingGuaranteeResponse> = core.pending.pendingGuarantees(to, cursor, limit)

            override suspend fun depositShortfalls(): List<DepositShortfallResponse> = core.pending.depositShortfalls()

            override suspend fun expectedNoShows(
                cursor: String?,
                limit: Int,
            ): Page<ReservationListItemResponse> = core.pending.expectedNoShows(cursor, limit)

            override suspend fun reallocationRequired(
                cursor: String?,
                limit: Int,
            ): Page<ReallocationRequiredResponse> = core.pending.reallocationRequired(cursor, limit)

            override suspend fun holder(guestId: String): HolderSummary = core.guests.guest(guestId).toHolderSummary()
        }

    /** As listas de pendências sobre `core.pending`, `core.hotel` e `core.guests`. */
    override fun pendingSource(): PendingSource = pending

    private val cashier =
        object : CashierSource {
            override suspend fun cashPoints(): List<CashPointResponse> = core.cashier.cashPoints()

            override suspend fun currentShift(): CashierShiftResponse? = core.cashier.currentShift()

            override suspend fun openShift(
                cashPointId: String,
                openingFloat: Money,
                intent: Intent,
            ): CashierShiftResponse = core.cashier.openShift(cashPointId, openingFloat, intent)

            override suspend fun recordMovement(
                shiftId: String,
                type: CashMovementType,
                amount: Money,
                reason: String,
                intent: Intent,
            ): CashMovementResponse = core.cashier.recordMovement(shiftId, type, amount, reason, intent)

            override suspend fun closeShift(
                shiftId: String,
                counts: List<CashCount>,
                intent: Intent,
            ): CashierShiftReportResponse = core.cashier.closeShift(shiftId, counts, intent)

            override suspend fun report(shiftId: String): CashierShiftReportResponse = core.cashier.report(shiftId)
        }

    /** O turno de caixa sobre `core.cashier`. */
    override fun cashierSource(): CashierSource = cashier

    private val folios =
        object : FolioSource {
            override suspend fun openFolioPage(
                cursor: String?,
                limit: Int,
            ): Page<FolioResponse> = core.folios.openFolioPage(cursor, limit)

            override suspend fun reservationFolios(reservationId: String): List<FolioResponse> =
                core.folios.reservationFolios(reservationId)

            override suspend fun folio(folioId: String): FolioResponse = core.folios.folio(folioId)

            override suspend fun postings(folioId: String): List<PostingResponse> = core.folios.postings(folioId)

            override suspend fun transactionCodes(): List<TransactionCodeResponse> = core.folios.transactionCodes()

            override suspend fun post(
                folioId: String,
                input: PostingInput,
                intent: Intent,
            ): PostingResponse = core.folios.post(folioId, input, intent)

            override fun reverse(
                folioId: String,
                postingId: String,
                reason: String,
                intent: Intent,
            ): ApprovableAction<PostingResponse> = core.folios.reverse(folioId, postingId, reason, intent)

            override suspend fun statement(
                folioId: String,
                audience: StatementAudience,
            ): FolioStatementResponse = core.folios.statement(folioId, audience)

            override suspend fun statementPdf(
                folioId: String,
                audience: StatementAudience,
            ): PdfDocument = core.documents.folioStatement(folioId, audience)
        }

    /** As contas da hospedagem sobre `core.folios` e `core.documents`. */
    override fun folioSource(): FolioSource = folios

    private val payments =
        object : PaymentSource {
            override suspend fun payments(folioId: String): List<PaymentResponse> = core.payments.payments(folioId)

            override suspend fun receive(
                folioId: String,
                input: PaymentInput,
                intent: Intent,
            ): PaymentResponse = core.payments.receive(folioId, input, intent)

            override fun refund(
                folioId: String,
                paymentId: String,
                input: RefundInput,
                intent: Intent,
            ): ApprovableAction<PaymentResponse> = core.payments.refund(folioId, paymentId, input, intent)

            override suspend fun preAuthorizations(folioId: String): List<CardPreAuthorizationResponse> =
                core.payments.preAuthorizations(folioId)

            override suspend fun registerPreAuthorization(
                folioId: String,
                input: PreAuthorizationInput,
                intent: Intent,
            ): CardPreAuthorizationResponse = core.payments.registerPreAuthorization(folioId, input, intent)

            override suspend fun capturePreAuthorization(
                folioId: String,
                preAuthorizationId: String,
                input: CaptureInput,
                intent: Intent,
            ): PreAuthorizationCaptureResponse =
                core.payments.capturePreAuthorization(folioId, preAuthorizationId, input, intent)

            override suspend fun releasePreAuthorization(
                folioId: String,
                preAuthorizationId: String,
                intent: Intent,
            ): CardPreAuthorizationResponse = core.payments.releasePreAuthorization(folioId, preAuthorizationId, intent)

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()
        }

    private val expiring =
        ExpiringPreAuthorizationSource { to, cursor, limit ->
            core.payments.expiringPreAuthorizationPage(to, cursor, limit)
        }

    /** Os pagamentos e as cauções da conta sobre `core.payments`, e a data operacional sobre `core.hotel`. */
    override fun paymentSource(): PaymentSource = payments

    private val checkOut =
        object : CheckOutSource {
            override suspend fun lateCheckOutQuote(reservationId: String): LateCheckOutQuote? =
                core.checkOut.lateCheckOutQuote(reservationId)

            override suspend fun checkOut(
                reservationId: String,
                lateFee: Money?,
                intent: Intent,
            ): CheckOutResult = core.checkOut.checkOut(reservationId, lateFee, intent)

            override suspend fun settleDeposit(
                reservationId: String,
                lateFee: Money?,
                intent: Intent,
            ): DepositSettlementResult = core.checkOut.settleDeposit(reservationId, lateFee, intent)
        }

    /** O check-out e a cotação do late check-out sobre `core.checkOut`. */
    override fun checkOutSource(): CheckOutSource = checkOut

    private val corrections =
        object : FolioCorrectionSource {
            override fun adjust(
                folioId: String,
                postingId: String,
                amount: Money,
                reason: String,
                intent: Intent,
            ): ApprovableAction<PostingResponse> = core.folios.adjust(folioId, postingId, amount, reason, intent)

            override suspend fun removeServiceCharge(
                folioId: String,
                postingId: String,
                intent: Intent,
            ): PostingResponse = core.folios.removeServiceCharge(folioId, postingId, intent)

            override suspend fun transfer(
                folioId: String,
                postingIds: List<String>,
                targetFolioId: String,
                reason: String?,
                intent: Intent,
            ): TransferResponse = core.folios.transfer(folioId, postingIds, targetFolioId, reason, intent)

            override suspend fun split(
                folioId: String,
                postingId: String,
                parts: List<SplitPart>,
                reason: String?,
                intent: Intent,
            ): TransferResponse = core.folios.split(folioId, postingId, parts, reason, intent)
        }

    /** As correções da conta sobre `core.folios`. */
    override fun folioCorrectionSource(): FolioCorrectionSource = corrections

    /** As cauções a vencer sobre `core.payments`. */
    override fun expiringPreAuthorizationSource(): ExpiringPreAuthorizationSource = expiring

    private val account =
        object : FolioAccountSource {
            override suspend fun versionedFolio(folioId: String): VersionedFolio = core.folios.versionedFolio(folioId)

            override suspend fun updateFolio(
                folioId: String,
                etag: String,
                payerCompanyId: String?,
                creditLimit: Money?,
            ): VersionedFolio = core.folios.updateFolio(folioId, etag, payerCompanyId, creditLimit)

            override fun reopen(
                folioId: String,
                reason: String,
            ): ApprovableAction<FolioResponse> = core.folios.reopen(folioId, reason)

            override suspend fun activeCompanyPage(
                name: String?,
                cursor: String?,
                limit: Int,
            ): Page<CompanyChoice> = core.companies.activeCompanyPage(name, cursor, limit)

            override suspend fun company(companyId: String): CompanyChoice = core.companies.company(companyId)
        }

    /** O pagador, o limite e a reabertura da conta sobre `core.folios` e `core.companies`. */
    override fun folioAccountSource(): FolioAccountSource = account

    private val routing =
        object : RoutingSource {
            override suspend fun rules(sourceFolioId: String): List<RoutingRuleResponse> =
                core.folioRouting.rules(sourceFolioId)

            override suspend fun rule(id: String): RegistryVersion<RoutingRuleResponse> = core.folioRouting.rule(id)

            override suspend fun createRule(
                input: RoutingRuleInput,
                intent: Intent,
            ): RegistryVersion<RoutingRuleResponse> = core.folioRouting.createRule(input, intent)

            override suspend fun updateRule(
                id: String,
                etag: String,
                input: RoutingRuleInput,
            ): RegistryVersion<RoutingRuleResponse> = core.folioRouting.updateRule(id, etag, input)

            override suspend fun deactivateRule(id: String): RoutingRuleResponse = core.folioRouting.deactivateRule(id)

            override suspend fun reactivateRule(id: String): RoutingRuleResponse = core.folioRouting.reactivateRule(id)

            override suspend fun openCompanyFolio(
                reservationId: String,
                payerCompanyId: String,
                intent: Intent,
            ): FolioResponse = core.folioRouting.openCompanyFolio(reservationId, payerCompanyId, intent)

            override suspend fun reservationFolios(reservationId: String): List<FolioResponse> =
                core.folios.reservationFolios(reservationId)

            override suspend fun activeTransactionCodes(): List<TransactionCodeResponse> =
                core.financeRegistry.transactionCodes(activeOnly = true)

            override suspend fun businessDate(): BusinessDate = core.hotel.businessDate()

            override suspend fun activeCompanyPage(
                name: String?,
                cursor: String?,
                limit: Int,
            ): Page<CompanyChoice> = core.companies.activeCompanyPage(name, cursor, limit)
        }

    /** O roteamento da conta sobre `core.folioRouting`, `core.folios` e `core.companies`. */
    override fun routingSource(): RoutingSource = routing

    private val receiptRequests =
        object : ReceiptRequestSource {
            override suspend fun request(
                folioId: String,
                input: ReceiptRequestInput,
                intent: Intent,
            ): ReceiptRequest = core.receiptRequests.request(folioId, input, intent)

            override suspend fun cardTerminals(): List<String> = core.receiptRequests.cardTerminals()

            override suspend fun requestCard(
                folioId: String,
                input: CardReceiptInput,
                intent: Intent,
            ): ReceiptRequest = core.receiptRequests.requestCard(folioId, input, intent)

            override suspend fun requestTef(
                folioId: String,
                input: TefReceiptInput,
                intent: Intent,
            ): ReceiptRequest = core.receiptRequests.requestTef(folioId, input, intent)

            override suspend fun reportCardResult(
                folioId: String,
                receiptRequestId: String,
                input: CardResultInput,
                intent: Intent,
            ): String = core.receiptRequests.reportCardResult(folioId, receiptRequestId, input, intent)

            override suspend fun page(
                folioId: String,
                status: ReceiptRequestStatus?,
                cursor: String?,
            ): ReceiptRequestPage = core.receiptRequests.page(folioId, status, cursor)

            override suspend fun get(
                folioId: String,
                id: String,
            ): ReceiptRequest = core.receiptRequests.get(folioId, id)

            override suspend fun allocate(
                folioId: String,
                id: String,
                intent: Intent,
            ): ReceiptRequest = core.receiptRequests.allocate(folioId, id, intent)
        }

    /** Os pedidos de recebimento (Pix e cartão) da conta sobre `core.receiptRequests`. */
    override fun receiptRequestSource(): ReceiptRequestSource = receiptRequests

    private val cardAuthorizations =
        object : CardAuthorizationSource {
            override suspend fun page(
                folioId: String,
                cursor: String?,
            ): CardAuthorizationPage = core.cardAuthorizations.page(folioId, cursor)

            override suspend fun get(
                folioId: String,
                id: String,
            ): CardAuthorization = core.cardAuthorizations.get(folioId, id)

            override suspend fun requestSmartPos(
                folioId: String,
                input: CardAuthorizationInput,
                intent: Intent,
            ): CardAuthorization = core.cardAuthorizations.requestSmartPos(folioId, input, intent)

            override suspend fun capture(
                folioId: String,
                id: String,
                amount: Money,
                intent: Intent,
            ): ReceiptRequest = core.cardAuthorizations.capture(folioId, id, amount, intent)

            override suspend fun release(
                folioId: String,
                id: String,
                intent: Intent,
            ): CardAuthorization = core.cardAuthorizations.release(folioId, id, intent)

            override suspend fun requestTef(
                folioId: String,
                input: TefCardAuthorizationInput,
                intent: Intent,
            ): CardAuthorization = core.cardAuthorizations.requestTef(folioId, input, intent)

            override suspend fun authorizationNsu(
                folioId: String,
                id: String,
            ): String? = core.cardAuthorizations.authorizationNsu(folioId, id)

            override suspend fun reportAuthorizationResult(
                folioId: String,
                id: String,
                input: CardResultInput,
                intent: Intent,
            ): String = core.cardAuthorizations.reportAuthorizationResult(folioId, id, input, intent)

            override suspend fun reportReleaseResult(
                folioId: String,
                id: String,
                input: CardResultInput,
                intent: Intent,
            ): String = core.cardAuthorizations.reportReleaseResult(folioId, id, input, intent)
        }

    /** As cauções por cartão integradas da conta sobre `core.cardAuthorizations`. */
    override fun cardAuthorizationSource(): CardAuthorizationSource = cardAuthorizations

    private val refundRequests =
        object : RefundRequestSource {
            override fun request(
                folioId: String,
                paymentId: String,
                input: ProviderRefundInput,
                intent: Intent,
            ): ApprovableAction<RefundRequest> = core.refundRequests.request(folioId, paymentId, input, intent)

            override suspend fun list(folioId: String): List<RefundRequest> = core.refundRequests.list(folioId)

            override suspend fun get(
                folioId: String,
                refundRequestId: String,
            ): RefundRequest = core.refundRequests.get(folioId, refundRequestId)

            override suspend fun allocate(
                folioId: String,
                refundRequestId: String,
                intent: Intent,
            ): RefundRequest = core.refundRequests.allocate(folioId, refundRequestId, intent)

            override suspend fun reportCardResult(
                folioId: String,
                refundRequestId: String,
                input: CardResultInput,
                intent: Intent,
            ): String = core.refundRequests.reportCardResult(folioId, refundRequestId, input, intent)
        }

    /** Os pedidos de devolução pelo provedor da conta sobre `core.refundRequests`. */
    override fun refundRequestSource(): RefundRequestSource = refundRequests

    private val guests =
        object : GuestSource {
            override suspend fun searchByName(
                name: String,
                cursor: String?,
            ): Page<GuestResponse> = core.guests.searchPage(name, cursor)

            override suspend fun searchByDocument(
                type: String,
                number: String,
                issuingCountry: String?,
            ): List<GuestResponse> = core.guests.searchByDocument(type, number, issuingCountry)

            override suspend fun profile(id: String): GuestVersion = core.guests.profile(id)

            override suspend fun update(
                current: GuestVersion,
                edit: GuestProfileEdit,
            ): GuestVersion = core.guests.update(current, edit)

            override suspend fun activeCompanies(
                name: String?,
                cursor: String?,
            ): Page<CompanyChoice> = core.companies.activeCompanyPage(name, cursor)

            override suspend fun company(companyId: String): CompanyChoice = core.companies.company(companyId)

            override suspend fun addDocument(
                guestId: String,
                input: GuestDocumentInput,
            ): GuestVersion = core.guests.addDocument(guestId, input)

            override suspend fun removeDocument(
                guestId: String,
                documentId: String,
            ): GuestVersion = core.guests.removeDocument(guestId, documentId)

            override suspend fun revealDocument(
                guestId: String,
                documentId: String,
            ): RevealedDocument = core.guests.revealDocument(guestId, documentId)

            override suspend fun consents(guestId: String): List<ConsentResponse> = core.guestPrivacy.consents(guestId)

            override suspend fun grantConsent(
                guestId: String,
                purpose: String,
                source: String,
            ): ConsentResponse = core.guestPrivacy.grantConsent(guestId, purpose, source)

            override suspend fun revokeConsent(
                guestId: String,
                consentId: String,
                source: String,
            ): ConsentResponse = core.guestPrivacy.revokeConsent(guestId, consentId, source)

            override suspend fun recordSensitiveData(
                guestId: String,
                input: SensitiveDataInput,
            ): GuestVersion = core.guestPrivacy.recordSensitiveData(guestId, input)

            override suspend fun disabilityChoices(): List<FnrhChoice> = core.guestPrivacy.disabilityChoices()

            override suspend fun attachments(guestId: String): List<GuestAttachmentResponse> =
                core.guestAttachments.attachments(guestId)

            override suspend fun uploadAttachment(
                guestId: String,
                input: AttachmentUpload,
                intent: AttachmentIntent,
            ): GuestAttachmentResponse = core.guestAttachments.upload(guestId, input, intent)

            override suspend fun removeAttachment(
                guestId: String,
                fileId: String,
            ) = core.guestAttachments.remove(guestId, fileId)

            override suspend fun downloadAttachment(fileId: String): AttachmentContent =
                core.guestAttachments.download(fileId)

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun duplicateCandidates(cursor: String?): Page<DuplicateCandidateResponse> =
                core.guestCuration.duplicateCandidates(cursor)

            override suspend fun mergeGuests(
                survivor: GuestVersion,
                mergedGuestId: String,
                takeFromMerged: Set<String>,
            ): GuestWriteResult = core.guestCuration.merge(survivor, mergedGuestId, takeFromMerged)

            override suspend fun restrictGuest(
                guestId: String,
                reason: String,
            ): GuestWriteResult = core.guestCuration.restrict(guestId, reason)

            override suspend fun liftGuestRestriction(guestId: String): GuestWriteResult =
                core.guestCuration.liftRestriction(guestId)

            override fun exportGuestData(guestId: String): ApprovableAction<GuestDataExport> =
                core.guestRights.export(guestId)

            override fun anonymizeGuest(guestId: String): ApprovableAction<GuestVersion> =
                core.guestRights.anonymize(guestId)
        }

    /**
     * A busca, o perfil, a edição, os documentos, os dados sensíveis, os consentimentos, os anexos, os candidatos a
     * duplicado e a mesclagem de hóspedes sobre `core.guests`, `core.guestPrivacy`, `core.guestAttachments`,
     * `core.guestCuration`, `core.guestRights` e `core.hotel`.
     */
    override fun guestSource(): GuestSource = guests

    private val companies =
        object : CompanySource {
            override suspend fun search(
                name: String?,
                cnpj: String?,
                active: Boolean?,
                cursor: String?,
            ): Page<CompanyResponse> = core.companies.search(name, cnpj, active, cursor)

            override suspend fun profile(id: String): CompanyVersion = core.companies.profile(id)

            override suspend fun create(edit: CompanyEdit): CompanyVersion = core.companies.create(edit)

            override suspend fun update(
                current: CompanyVersion,
                edit: CompanyEdit,
            ): CompanyVersion = core.companies.update(current, edit)

            override suspend fun deactivate(id: String): CompanyVersion = core.companies.deactivate(id)

            override suspend fun reactivate(id: String): CompanyVersion = core.companies.reactivate(id)
        }

    /** A busca, o cadastro, a edição e a situação de empresas sobre `core.companies`. */
    override fun companySource(): CompanySource = companies

    private val notifications =
        object : NotificationsSource {
            override suspend fun page(
                unreadOnly: Boolean,
                cursor: String?,
            ): Page<AppNotification> = core.notifications.page(unreadOnly, cursor)

            override suspend fun unreadCount(): Int = core.notifications.unreadCount()

            override suspend fun notification(id: String): AppNotification = core.notifications.notification(id)

            override suspend fun read(id: String): AppNotification = core.notifications.read(id)

            override suspend fun readAll(): Int = core.notifications.readAll()

            override suspend fun preferences(): List<NotificationPreference> = core.notifications.preferences()

            override suspend fun updatePreferences(changes: List<PreferenceChange>): List<NotificationPreference> =
                core.notifications.updatePreferences(changes)

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override fun events(topics: Set<String>): Flow<RealtimeEvent> = core.realtime.subscribe(topics)
        }

    /** O sino e o painel sobre `core.notifications`, `core.hotel` (o fuso) e `core.realtime`. */
    override fun notificationsSource(): NotificationsSource = notifications

    private val mySessions =
        object : MySessionsSource {
            override suspend fun mySessions(): List<SessionResponse> = core.access.mySessions()

            override suspend fun revokeMySession(sessionId: String) = core.access.revokeMySession(sessionId)

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone
        }

    /** "Minhas sessões" sobre `core.access` e `core.hotel` (o fuso). */
    override fun mySessionsSource(): MySessionsSource = mySessions

    private val access =
        object : AccessSource {
            private val facade = core.access

            override suspend fun permissions(): List<PermissionResponse> = facade.permissions()

            override suspend fun roles(): List<RoleResponse> = facade.roles()

            override suspend fun role(id: String): RegistryVersion<RoleResponse> = facade.role(id)

            override fun createRole(input: RoleInput): ApprovableAction<RoleResponse> = facade.createRole(input)

            override fun updateRole(
                id: String,
                input: RoleInput,
                etag: String,
            ): ApprovableAction<RoleResponse> = facade.updateRole(id, input, etag)

            override fun duplicateRole(
                id: String,
                name: String,
                description: String?,
            ): ApprovableAction<RoleResponse> = facade.duplicateRole(id, name, description)

            override fun deactivateRole(id: String): ApprovableAction<RoleResponse> = facade.deactivateRole(id)

            override fun reactivateRole(id: String): ApprovableAction<RoleResponse> = facade.reactivateRole(id)

            override suspend fun users(): List<UserResponse> = facade.users()

            override suspend fun user(id: String): RegistryVersion<UserResponse> = facade.user(id)

            override suspend fun userSessions(userId: String): List<SessionResponse> = facade.userSessions(userId)

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone

            override fun createUser(input: CreateUserInput): ApprovableAction<UserResponse> = facade.createUser(input)

            override fun updateUserName(
                id: String,
                name: String,
                etag: String,
            ): ApprovableAction<UserResponse> = facade.updateUserName(id, name, etag)

            override fun setUserRoles(
                id: String,
                roleIds: List<String>,
                etag: String,
            ): ApprovableAction<UserResponse> = facade.setUserRoles(id, roleIds, etag)

            override fun deactivateUser(id: String): ApprovableAction<UserResponse> = facade.deactivateUser(id)

            override fun reactivateUser(id: String): ApprovableAction<UserResponse> = facade.reactivateUser(id)

            override fun resetPassword(
                id: String,
                reset: PasswordReset,
            ): ApprovableAction<Unit> = facade.resetPassword(id, reset)

            override fun resetPin(
                id: String,
                reset: PinReset,
            ): ApprovableAction<Unit> = facade.resetPin(id, reset)

            override suspend fun revokeUserSession(
                userId: String,
                sessionId: String,
            ) = facade.revokeUserSession(userId, sessionId)

            override fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T> = facade.versionOf(response)
        }

    /** Os perfis de acesso, os usuários e o catálogo de permissões sobre `core.access`. */
    override fun accessSource(): AccessSource = access

    private val audit =
        object : AuditSource {
            override suspend fun entries(
                filter: AuditFilter,
                cursor: String?,
                limit: Int,
            ): AuditPage = core.audit.entries(filter, cursor, limit)

            override suspend fun users(): List<UserResponse> = core.access.users()

            override suspend fun userNames(): UserNames = core.account.userNames()

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone
        }

    /** A trilha de auditoria sobre `core.audit`, com `core.access`, `core.account` e `core.hotel` (usuários e fuso). */
    override fun auditSource(): AuditSource = audit

    private val purgeSimulation =
        object : PurgeSimulationSource {
            override suspend fun simulation(): PurgeSimulation = core.guestPurge.simulation()

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone
        }

    /** A simulação do expurgo sobre `core.guestPurge`, com `core.hotel` (fuso). */
    override fun purgeSimulationSource(): PurgeSimulationSource = purgeSimulation

    private val fnrh =
        object : FnrhSource {
            override suspend fun status(): FnrhStatusResponse = core.fnrh.status()

            override suspend fun submissions(
                status: FnrhSubmissionStatus?,
                cursor: String?,
                limit: Int,
            ): FnrhSubmissionPage = core.fnrh.submissions(status, cursor, limit)

            override suspend fun retry(id: String): FnrhSubmissionResponse = core.fnrh.retry(id)

            override suspend fun dismiss(id: String): FnrhSubmissionResponse = core.fnrh.dismiss(id)

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone

            override suspend fun settings() = core.fnrh.settings()

            override suspend fun updateSettings(
                etag: String,
                input: FnrhSettingsInput,
            ) = core.fnrh.updateSettings(etag, input)

            override suspend fun clearCredentials(etag: String) = core.fnrh.clearCredentials(etag)

            override suspend fun requesters() = core.fnrh.requesters()

            override suspend fun setRequester(
                userId: String,
                cpf: String,
            ) = core.fnrh.setRequester(userId, cpf)

            override suspend fun deactivateRequester(userId: String) = core.fnrh.deactivateRequester(userId)

            override suspend fun domainValues(domain: String) = core.fnrh.domainValues(domain)

            override suspend fun refreshDomains() = core.fnrh.refreshDomains()

            override suspend fun users(): List<UserResponse> = core.access.users()

            override suspend fun userNames(): UserNames = core.account.userNames()
        }

    /** A fila de envio e o status da FNRH sobre `core.fnrh` (o fuso vem de `core.hotel`). */
    override fun fnrhSource(): FnrhSource = fnrh

    private val printing =
        object : PrintingSource {
            override suspend fun agents() = core.printing.agents()

            override suspend fun createAgent(name: String) = core.printing.createAgent(name)

            override suspend fun rotateToken(id: String) = core.printing.rotateToken(id)

            override suspend fun deactivateAgent(id: String) = core.printing.deactivateAgent(id)

            override suspend fun printers() = core.printing.printers()

            override suspend fun printer(id: String) = core.printing.printer(id)

            override suspend fun createPrinter(
                name: String,
                kind: PrinterKind,
                address: String,
                agentId: String,
            ) = core.printing.createPrinter(name, kind, address, agentId)

            override suspend fun updatePrinter(
                id: String,
                name: String,
                address: String,
                agentId: String,
                ifMatch: String,
            ) = core.printing.updatePrinter(id, name, address, agentId, ifMatch)

            override suspend fun deactivatePrinter(id: String) = core.printing.deactivatePrinter(id)

            override suspend fun jobs(
                status: PrintJobStatus?,
                printerId: String?,
                cursor: String?,
            ) = core.printing.jobs(status, printerId, cursor)

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone
        }

    /** Os agentes, as impressoras e a fila de impressão sobre `core.printing` (o fuso vem de `core.hotel`). */
    override fun printingSource(): PrintingSource = printing

    private val paymentProviders =
        object : PaymentProvidersSource {
            override suspend fun settings(code: String) = core.paymentProviders.settings(code)

            override suspend fun updateSettings(
                code: String,
                update: PaymentProviderUpdate,
                ifMatch: String,
            ) = core.paymentProviders.updateSettings(code, update, ifMatch)

            override suspend fun clearCredentials(
                code: String,
                ifMatch: String,
            ) = core.paymentProviders.clearCredentials(code, ifMatch)

            override suspend fun generateWebhookSecret(
                code: String,
                ifMatch: String,
            ) = core.paymentProviders.generateWebhookSecret(code, ifMatch)

            override suspend fun status(code: String) = core.paymentProviders.status(code)

            override suspend fun requests(
                status: PaymentRequestStatus?,
                cursor: String?,
            ) = core.paymentProviders.requests(status, cursor)

            override suspend fun retryRequest(id: String) = core.paymentProviders.retryRequest(id)

            override suspend fun dismissRequest(id: String) = core.paymentProviders.dismissRequest(id)

            override suspend fun authorizationRequests(
                status: PaymentRequestStatus?,
                cursor: String?,
            ) = core.paymentProviders.authorizationRequests(status, cursor)

            override suspend fun retryAuthorizationRequest(id: String) =
                core.paymentProviders.retryAuthorizationRequest(id)

            override suspend fun dismissAuthorizationRequest(id: String) =
                core.paymentProviders.dismissAuthorizationRequest(id)

            override suspend fun hotelZone(): ZoneId? = core.hotel.businessDay().zone
        }

    /** Os provedores de pagamento sobre `core.paymentProviders` (o fuso vem de `core.hotel`). */
    override fun paymentProvidersSource(): PaymentProvidersSource = paymentProviders

    private val documentPrint =
        object : DocumentPrintSource {
            override suspend fun printers() = core.printing.printers()

            override suspend fun send(
                target: DocumentTarget,
                printerId: String,
                intent: Intent,
            ) = when (target) {
                is DocumentTarget.Registration -> {
                    core.printing.printRegistrationCard(target.reservationId, printerId, intent)
                }

                is DocumentTarget.Confirmation -> {
                    core.printing.printConfirmation(target.reservationId, printerId, intent)
                }

                is DocumentTarget.Statement -> {
                    core.printing.printStatement(target.folioId, target.audience, printerId, intent)
                }
            }
        }

    /** O envio dos documentos à impressora do hotel sobre `core.printing`. */
    override fun documentPrintSource(): DocumentPrintSource = documentPrint

    private val housekeepingTasks =
        object : HousekeepingTasksSource {
            override suspend fun tasksOf(
                date: BusinessDate,
                cursor: String?,
                limit: Int,
            ): Page<HousekeepingTask> = core.housekeeping.tasksOf(date, cursor, limit)

            override suspend fun task(id: String): HousekeepingTask = core.housekeeping.task(id)

            override suspend fun cleaningTypes(): List<CleaningType> = core.housekeeping.cleaningTypes()

            override suspend fun areas(): List<CommonArea> = core.housekeeping.areas()

            override suspend fun request(input: TaskRequest): HousekeepingTask = core.housekeeping.request(input)

            override suspend fun plan(date: BusinessDate): AssignmentPlan? = core.housekeepingPlan.plan(date)

            override suspend fun suggest(
                date: BusinessDate,
                version: Long?,
            ): AssignmentPlan = core.housekeepingPlan.suggest(date, version)

            override suspend fun adjust(
                date: BusinessDate,
                version: Long,
                change: PlanChange,
            ): AssignmentPlan = core.housekeepingPlan.adjust(date, version, change)

            override suspend fun publish(
                date: BusinessDate,
                version: Long,
            ): PlanPublication = core.housekeepingPlan.publish(date, version)

            override suspend fun scheduledHousekeepers(date: BusinessDate): List<Housekeeper> =
                housekeepersOf(core.staff.scheduleOf(date), core.staff.departments())

            override suspend fun scheduledNames(date: BusinessDate): Map<String, String> =
                core.staff.scheduleOf(date).associate { it.employeeId to it.employeeName }

            override suspend fun roomNumbers(): Map<String, String> =
                core.rooms.statuses().associate { it.roomId.toString() to it.number }

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override fun events(topics: Set<String>): Flow<RealtimeEvent> = core.realtime.subscribe(topics)
        }

    /**
     * As tarefas sobre `core.housekeeping`, o plano sobre `core.housekeepingPlan`, a escala e os setores sobre
     * `core.staff`, os números das UHs sobre `core.rooms`, o dia do hotel sobre `core.hotel` e o stream,
     * `core.realtime`.
     */
    override fun housekeepingTasksSource(): HousekeepingTasksSource = housekeepingTasks

    @Suppress("TooManyFunctions") // adaptador que repassa cada operação da porta ao `core`
    private val housekeepingExecution =
        object : HousekeepingExecutionSource {
            override suspend fun task(id: String): HousekeepingTask = core.housekeeping.task(id)

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun start(
                id: String,
                version: Long,
            ): HousekeepingTask = core.housekeepingExecution.start(id, version)

            override suspend fun pause(
                id: String,
                version: Long,
            ): HousekeepingTask = core.housekeepingExecution.pause(id, version)

            override suspend fun resume(
                id: String,
                version: Long,
            ): HousekeepingTask = core.housekeepingExecution.resume(id, version)

            override suspend fun refuse(
                id: String,
                version: Long,
                reason: RefusalReason,
            ): HousekeepingTask = core.housekeepingExecution.refuse(id, version, reason)

            override suspend fun retry(
                id: String,
                version: Long,
            ): HousekeepingTask = core.housekeepingExecution.retry(id, version)

            override suspend fun complete(
                id: String,
                version: Long,
                input: TaskCompletion,
            ): HousekeepingTask = core.housekeepingExecution.complete(id, version, input)

            override suspend fun startInspection(
                id: String,
                version: Long,
            ): InspectionOutcome = core.housekeepingExecution.startInspection(id, version)

            override suspend fun completeInspection(
                id: String,
                version: Long,
                input: InspectionCompletion,
            ): InspectionOutcome = core.housekeepingExecution.completeInspection(id, version, input)

            override suspend fun checklist(executionId: String): ChecklistExecutionVersion =
                core.checklists.execution(executionId)

            override suspend fun inspectRoom(roomId: String): HousekeepingInspection =
                core.housekeepingExecution.inspectRoom(roomId)
        }

    /**
     * As ações sobre `core.housekeepingExecution`, a tarefa sobre `core.housekeeping` e o checklist sobre
     * `core.checklists`.
     */
    override fun housekeepingExecutionSource(): HousekeepingExecutionSource = housekeepingExecution

    private val occurrences =
        object : OccurrencesSource {
            override suspend fun items(
                expired: Boolean?,
                cursor: String?,
                limit: Int,
            ): Page<LostAndFoundItem> = core.lostAndFound.items(expired, cursor, limit)

            override suspend fun item(id: String): LostAndFoundItem = core.lostAndFound.item(id)

            override suspend fun register(input: LostAndFoundRequest): LostAndFoundItem =
                core.lostAndFound.register(input)

            override suspend fun changeStoragePlace(
                id: String,
                version: Long,
                storagePlace: String,
            ): LostAndFoundItem = core.lostAndFound.changeStoragePlace(id, version, storagePlace)

            override suspend fun returnItem(
                id: String,
                version: Long,
                returnedTo: String,
            ): LostAndFoundItem = core.lostAndFound.returnItem(id, version, returnedTo)

            override suspend fun discard(
                id: String,
                version: Long,
                reason: String,
            ): LostAndFoundItem = core.lostAndFound.discard(id, version, reason)

            override suspend fun donate(
                id: String,
                version: Long,
                reason: String,
            ): LostAndFoundItem = core.lostAndFound.donate(id, version, reason)

            override suspend fun damages(
                cursor: String?,
                limit: Int,
            ): Page<DamageReport> = core.damages.damages(cursor, limit)

            override suspend fun damage(id: String): DamageReport = core.damages.damage(id)

            override suspend fun registerDamage(input: DamageRequest): DamageReport = core.damages.register(input)

            override suspend fun review(
                id: String,
                version: Long,
                input: DamageReview,
            ): DamageReport = core.damages.review(id, version, input)

            override suspend fun charge(
                id: String,
                version: Long,
                folioId: String,
            ): DamageReport = core.damages.charge(id, version, folioId)

            override suspend fun waive(
                id: String,
                version: Long,
                reason: String,
            ): DamageReport = core.damages.waive(id, version, reason)

            override suspend fun transactionCodes(): List<TransactionCodeResponse> = core.folios.transactionCodes()

            override suspend fun openFolios(reservationId: String): List<FolioResponse> =
                core.folios.reservationFolios(reservationId).filter { it.status == FolioResponse.Status.OPEN }

            override suspend fun reservationCode(reservationId: String): String =
                core.reservations
                    .reservation(reservationId)
                    .reservation.code

            override suspend fun roomNumbers(): Map<String, String> =
                core.rooms.statuses().associate { it.roomId.toString() to it.number }

            override suspend fun areas(): List<CommonArea> = core.housekeeping.areas()

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()
        }

    /**
     * Os achados e perdidos sobre `core.lostAndFound`, os danos sobre `core.damages`, os códigos de lançamento e as
     * contas da reserva sobre `core.folios`, o código da reserva sobre `core.reservations`, os números das UHs sobre
     * `core.rooms`, as áreas sobre `core.housekeeping` e o dia do hotel (o fuso) sobre `core.hotel`.
     */
    override fun occurrencesSource(): OccurrencesSource = occurrences

    private val maintenance =
        object : MaintenanceSource {
            override suspend fun page(
                filter: WorkOrderFilter,
                cursor: String?,
                limit: Int,
            ): Page<WorkOrderResponse> = core.workOrders.page(filter, cursor, limit)

            override suspend fun workOrder(id: String): WorkOrderVersion = core.workOrders.workOrder(id)

            override suspend fun open(input: WorkOrderOpenInput): WorkOrderVersion = core.workOrders.open(input)

            override suspend fun update(
                current: WorkOrderVersion,
                edit: WorkOrderEdit,
            ): WorkOrderVersion = core.workOrders.update(current, edit)

            override suspend fun start(current: WorkOrderVersion): WorkOrderVersion = core.workOrders.start(current)

            override suspend fun hold(
                current: WorkOrderVersion,
                reason: String,
            ): WorkOrderVersion = core.workOrders.hold(current, reason)

            override suspend fun resume(current: WorkOrderVersion): WorkOrderVersion = core.workOrders.resume(current)

            override suspend fun complete(
                current: WorkOrderVersion,
                completion: WorkOrderCompletion,
            ): WorkOrderVersion = core.workOrders.complete(current, completion)

            override fun cancel(
                current: WorkOrderVersion,
                reason: String,
            ): ApprovableAction<WorkOrderVersion> = core.workOrders.cancel(current, reason)

            override fun blockRoom(
                current: WorkOrderVersion,
                kind: BlockKind,
                startsOn: BusinessDate,
                endsOn: BusinessDate,
            ): ApprovableAction<WorkOrderVersion> = core.workOrders.blockRoom(current, kind, startsOn, endsOn)

            override suspend fun addNote(
                current: WorkOrderVersion,
                text: String,
            ): WorkOrderVersion = core.workOrders.addNote(current, text)

            override suspend fun upload(
                current: WorkOrderVersion,
                input: WorkOrderUpload,
                intent: AttachmentIntent,
            ): WorkOrderVersion = core.workOrders.upload(current, input, intent)

            override suspend fun link(
                current: WorkOrderVersion,
                fileId: String,
            ): WorkOrderVersion = core.workOrders.link(current, fileId)

            override suspend fun detach(
                current: WorkOrderVersion,
                fileId: String,
            ): WorkOrderVersion = core.workOrders.detach(current, fileId)

            override suspend fun download(fileId: String): AttachmentContent = core.workOrders.download(fileId)

            override suspend fun employees(): List<Employee> = core.staff.employees()

            override suspend fun areas(): List<CommonArea> = core.housekeeping.areas()

            override suspend fun roomNumbers(): Map<String, String> =
                core.rooms.statuses().associate { it.roomId.toString() to it.number }

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()

            override suspend fun userNames(): UserNames = core.account.userNames()
        }

    /**
     * As ordens de serviço sobre `core.workOrders`; os colaboradores sobre `core.staff`, as áreas sobre
     * `core.housekeeping`, os números das UHs sobre `core.rooms`, o dia do hotel (o fuso) sobre `core.hotel` e os nomes
     * dos autores sobre `core.account`.
     */
    override fun maintenanceSource(): MaintenanceSource = maintenance

    private val hotelSettings =
        object : HotelSettingsSource {
            override suspend fun hotel(): HotelVersion<HotelResponse> = core.hotelSettings.hotel()

            override suspend fun updateHotel(
                input: HotelInput,
                etag: String,
            ): HotelVersion<HotelResponse> = core.hotelSettings.updateHotel(input, etag)

            override suspend fun operationalSettings(): HotelVersion<OperationalSettingsDto> =
                core.hotelSettings.operationalSettings()

            override suspend fun updateOperationalSettings(
                value: OperationalSettingsDto,
                etag: String,
            ): HotelVersion<OperationalSettingsDto> = core.hotelSettings.updateOperationalSettings(value, etag)

            override suspend fun policies(): HotelVersion<PolicySettingsDto> = core.hotelSettings.policies()

            override suspend fun updatePolicies(
                value: PolicySettingsDto,
                etag: String,
            ): HotelVersion<PolicySettingsDto> = core.hotelSettings.updatePolicies(value, etag)

            override suspend fun taxSettings(): HotelVersion<TaxSettingsDto> = core.hotelSettings.taxSettings()

            override suspend fun updateTaxSettings(
                value: TaxSettingsDto,
                etag: String,
            ): HotelVersion<TaxSettingsDto> = core.hotelSettings.updateTaxSettings(value, etag)

            override suspend fun uploadLogo(
                input: LogoUpload,
                clientFileId: String,
            ): String = core.hotelSettings.uploadLogo(input, clientFileId)

            override suspend fun downloadLogo(fileId: String): ByteArray = core.hotelSettings.downloadLogo(fileId)
        }

    /** Os dados e os parâmetros do hotel e o logotipo (também o do topo da casca) sobre `core.hotelSettings`. */
    override fun hotelSettingsSource(): HotelSettingsSource = hotelSettings

    @Suppress("TooManyFunctions") // um repasse por operação do cadastro
    private val roomRegistry =
        object : RoomRegistrySource {
            private val registry = core.roomRegistry

            override suspend fun rooms(): List<RoomResponse> = registry.rooms()

            override suspend fun room(id: String): RegistryVersion<RoomResponse> = registry.room(id)

            override suspend fun createRoom(input: RoomInput): RegistryVersion<RoomResponse> =
                registry.createRoom(input)

            override suspend fun updateRoom(
                id: String,
                input: RoomInput,
                etag: String,
            ): RegistryVersion<RoomResponse> = registry.updateRoom(id, input, etag)

            override suspend fun deactivateRoom(id: String): RoomResponse = registry.deactivateRoom(id)

            override suspend fun reactivateRoom(id: String): RoomResponse = registry.reactivateRoom(id)

            override suspend fun roomTypes(): List<RoomTypeResponse> = registry.roomTypes()

            override suspend fun roomType(id: String): RegistryVersion<RoomTypeResponse> = registry.roomType(id)

            override suspend fun createRoomType(input: RoomTypeInput): RegistryVersion<RoomTypeResponse> =
                registry.createRoomType(input)

            override suspend fun updateRoomType(
                id: String,
                input: RoomTypeInput,
                etag: String,
            ): RegistryVersion<RoomTypeResponse> = registry.updateRoomType(id, input, etag)

            override suspend fun deactivateRoomType(id: String): RoomTypeResponse = registry.deactivateRoomType(id)

            override suspend fun reactivateRoomType(id: String): RoomTypeResponse = registry.reactivateRoomType(id)

            override suspend fun areas(): List<AreaResponse> = registry.areas()

            override suspend fun area(id: String): RegistryVersion<AreaResponse> = registry.area(id)

            override suspend fun createArea(input: AreaInput): RegistryVersion<AreaResponse> =
                registry.createArea(input)

            override suspend fun updateArea(
                id: String,
                input: AreaInput,
                etag: String,
            ): RegistryVersion<AreaResponse> = registry.updateArea(id, input, etag)

            override suspend fun deactivateArea(id: String): AreaResponse = registry.deactivateArea(id)

            override suspend fun reactivateArea(id: String): AreaResponse = registry.reactivateArea(id)

            override suspend fun features(): List<RoomFeatureResponse> = registry.features()

            override suspend fun feature(id: String): RegistryVersion<RoomFeatureResponse> = registry.feature(id)

            override suspend fun createFeature(input: RoomFeatureInput): RegistryVersion<RoomFeatureResponse> =
                registry.createFeature(input)

            override suspend fun updateFeature(
                id: String,
                input: RoomFeatureInput,
                etag: String,
            ): RegistryVersion<RoomFeatureResponse> = registry.updateFeature(id, input, etag)

            override suspend fun deactivateFeature(id: String): RoomFeatureResponse = registry.deactivateFeature(id)

            override suspend fun reactivateFeature(id: String): RoomFeatureResponse = registry.reactivateFeature(id)
        }

    /** O cadastro de UHs, tipos, áreas e características sobre `core.roomRegistry`. */
    override fun roomRegistrySource(): RoomRegistrySource = roomRegistry

    private val rateRegistry =
        object : RateRegistrySource {
            private val registry = core.rateRegistry

            override suspend fun seasons(): List<SeasonResponse> = registry.seasons()

            override suspend fun season(id: String): RegistryVersion<SeasonResponse> = registry.season(id)

            override suspend fun createSeason(input: SeasonInput): RegistryVersion<SeasonResponse> =
                registry.createSeason(input)

            override suspend fun updateSeason(
                id: String,
                etag: String,
                input: SeasonInput,
            ): RegistryVersion<SeasonResponse> = registry.updateSeason(id, etag, input)

            override suspend fun deactivateSeason(id: String): SeasonResponse = registry.deactivateSeason(id)

            override suspend fun reactivateSeason(id: String): SeasonResponse = registry.reactivateSeason(id)

            override suspend fun ratePlans(): List<RatePlanResponse> = registry.ratePlans()

            override suspend fun ratePlan(id: String): RegistryVersion<RatePlanResponse> = registry.ratePlan(id)

            override suspend fun createRatePlan(input: RatePlanInput): RegistryVersion<RatePlanResponse> =
                registry.createRatePlan(input)

            override suspend fun updateRatePlan(
                id: String,
                etag: String,
                input: RatePlanInput,
            ): RegistryVersion<RatePlanResponse> = registry.updateRatePlan(id, etag, input)

            override suspend fun deactivateRatePlan(id: String): RatePlanResponse = registry.deactivateRatePlan(id)

            override suspend fun reactivateRatePlan(id: String): RatePlanResponse = registry.reactivateRatePlan(id)

            override fun setDerivation(
                id: String,
                etag: String,
                input: DerivationInput,
            ): ApprovableAction<RatePlanResponse> = registry.setDerivation(id, etag, input)

            override fun removeDerivation(
                id: String,
                etag: String,
            ): ApprovableAction<RatePlanResponse> = registry.removeDerivation(id, etag)

            override suspend fun cancellationPolicies(): List<CancellationPolicyResponse> =
                registry.cancellationPolicies()

            override suspend fun guaranteePolicies(): List<GuaranteePolicyResponse> = registry.guaranteePolicies()

            override suspend fun packages(): List<PackageResponse> = registry.packages()

            override suspend fun roomTypes(): List<RoomTypeResponse> = core.roomRegistry.roomTypes()
        }

    /** O cadastro de tarifas sobre `core.rateRegistry`. */
    override fun rateRegistrySource(): RateRegistrySource = rateRegistry

    private val rateCatalog =
        object : RateCatalogSource {
            private val catalog = core.rateCatalog

            override suspend fun cancellationPolicies(): List<CancellationPolicyResponse> =
                core.rateRegistry.cancellationPolicies()

            override suspend fun cancellationPolicy(id: String): RegistryVersion<CancellationPolicyResponse> =
                catalog.cancellationPolicy(id)

            override suspend fun createCancellationPolicy(
                input: CancellationPolicyInput,
            ): RegistryVersion<CancellationPolicyResponse> = catalog.createCancellationPolicy(input)

            override suspend fun updateCancellationPolicy(
                id: String,
                etag: String,
                input: CancellationPolicyInput,
            ): RegistryVersion<CancellationPolicyResponse> = catalog.updateCancellationPolicy(id, etag, input)

            override suspend fun deactivateCancellationPolicy(id: String): CancellationPolicyResponse =
                catalog.deactivateCancellationPolicy(id)

            override suspend fun reactivateCancellationPolicy(id: String): CancellationPolicyResponse =
                catalog.reactivateCancellationPolicy(id)

            override suspend fun guaranteePolicies(): List<GuaranteePolicyResponse> =
                core.rateRegistry.guaranteePolicies()

            override suspend fun guaranteePolicy(id: String): RegistryVersion<GuaranteePolicyResponse> =
                catalog.guaranteePolicy(id)

            override suspend fun createGuaranteePolicy(
                input: GuaranteePolicyInput,
            ): RegistryVersion<GuaranteePolicyResponse> = catalog.createGuaranteePolicy(input)

            override suspend fun updateGuaranteePolicy(
                id: String,
                etag: String,
                input: GuaranteePolicyInput,
            ): RegistryVersion<GuaranteePolicyResponse> = catalog.updateGuaranteePolicy(id, etag, input)

            override suspend fun deactivateGuaranteePolicy(id: String): GuaranteePolicyResponse =
                catalog.deactivateGuaranteePolicy(id)

            override suspend fun reactivateGuaranteePolicy(id: String): GuaranteePolicyResponse =
                catalog.reactivateGuaranteePolicy(id)

            override suspend fun packages(): List<PackageResponse> = core.rateRegistry.packages()

            override suspend fun packageVersion(id: String): RegistryVersion<PackageResponse> = catalog.`package`(id)

            override suspend fun createPackage(input: PackageInput): RegistryVersion<PackageResponse> =
                catalog.createPackage(input)

            override suspend fun updatePackage(
                id: String,
                etag: String,
                input: PackageInput,
            ): RegistryVersion<PackageResponse> = catalog.updatePackage(id, etag, input)

            override suspend fun deactivatePackage(id: String): PackageResponse = catalog.deactivatePackage(id)

            override suspend fun reactivatePackage(id: String): PackageResponse = catalog.reactivatePackage(id)

            override suspend fun transactionCodes(activeOnly: Boolean): List<TransactionCodeResponse> =
                core.financeRegistry.transactionCodes(activeOnly)
        }

    /** As políticas e os pacotes sobre `core.rateCatalog` (as listas, sobre `core.rateRegistry`). */
    override fun rateCatalogSource(): RateCatalogSource = rateCatalog

    private val financeRegistry =
        object : FinanceRegistrySource {
            private val finance = core.financeRegistry

            override suspend fun cashPoints(): List<CashPointResponse> = finance.cashPoints()

            override suspend fun cashPoint(id: String): RegistryVersion<CashPointResponse> = finance.cashPoint(id)

            override suspend fun createCashPoint(input: CashPointInput): RegistryVersion<CashPointResponse> =
                finance.createCashPoint(input)

            override suspend fun updateCashPoint(
                id: String,
                etag: String,
                input: CashPointInput,
            ): RegistryVersion<CashPointResponse> = finance.updateCashPoint(id, etag, input)

            override suspend fun deactivateCashPoint(id: String): CashPointResponse = finance.deactivateCashPoint(id)

            override suspend fun reactivateCashPoint(id: String): CashPointResponse = finance.reactivateCashPoint(id)

            override suspend fun transactionCodes(activeOnly: Boolean): List<TransactionCodeResponse> =
                finance.transactionCodes(activeOnly)

            override suspend fun transactionCode(id: String): RegistryVersion<TransactionCodeResponse> =
                finance.transactionCode(id)

            override suspend fun createTransactionCode(
                input: TransactionCodeCreateInput,
            ): RegistryVersion<TransactionCodeResponse> = finance.createTransactionCode(input)

            override suspend fun updateTransactionCode(
                id: String,
                etag: String,
                input: TransactionCodeUpdateInput,
            ): RegistryVersion<TransactionCodeResponse> = finance.updateTransactionCode(id, etag, input)

            override suspend fun deactivateTransactionCode(id: String): TransactionCodeResponse =
                finance.deactivateTransactionCode(id)

            override suspend fun reactivateTransactionCode(id: String): TransactionCodeResponse =
                finance.reactivateTransactionCode(id)
        }

    /** Os pontos de caixa e os códigos de lançamento sobre `core.financeRegistry`. */
    override fun financeRegistrySource(): FinanceRegistrySource = financeRegistry

    private val housekeepingConfig =
        object : HousekeepingConfigSource {
            private val config = core.housekeepingConfig

            override suspend fun cleaningTypes(activeOnly: Boolean): List<CleaningTypeResponse> =
                config.cleaningTypes(activeOnly)

            override suspend fun cleaningType(id: String): RegistryVersion<CleaningTypeResponse> =
                config.cleaningType(id)

            override suspend fun createCleaningType(input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse> =
                config.createCleaningType(input)

            override suspend fun updateCleaningType(
                id: String,
                etag: String,
                input: CleaningTypeInput,
            ): RegistryVersion<CleaningTypeResponse> = config.updateCleaningType(id, etag, input)

            override suspend fun deactivateCleaningType(id: String): CleaningTypeResponse =
                config.deactivateCleaningType(id)

            override suspend fun reactivateCleaningType(id: String): CleaningTypeResponse =
                config.reactivateCleaningType(id)

            override suspend fun housekeepingTemplates(): List<ChecklistTemplateSummaryResponse> =
                config.housekeepingTemplates()

            override suspend fun roomTypes(): List<RoomTypeResponse> = core.roomRegistry.roomTypes()

            override suspend fun scheduledCleanings(): List<ScheduledCleaningResponse> = config.scheduledCleanings()

            override suspend fun scheduledCleaning(id: String): RegistryVersion<ScheduledCleaningResponse> =
                config.scheduledCleaning(id)

            override suspend fun createScheduledCleaning(
                input: ScheduledCleaningInput,
            ): RegistryVersion<ScheduledCleaningResponse> = config.createScheduledCleaning(input)

            override suspend fun updateScheduledCleaning(
                id: String,
                etag: String,
                input: ScheduledCleaningUpdateInput,
            ): RegistryVersion<ScheduledCleaningResponse> = config.updateScheduledCleaning(id, etag, input)

            override suspend fun deactivateScheduledCleaning(id: String): ScheduledCleaningResponse =
                config.deactivateScheduledCleaning(id)

            override suspend fun reactivateScheduledCleaning(id: String): ScheduledCleaningResponse =
                config.reactivateScheduledCleaning(id)

            override suspend fun rooms(): List<RoomResponse> = core.roomRegistry.rooms()

            override suspend fun areas(): List<AreaResponse> = core.roomRegistry.areas()

            override suspend fun operationalDate(): LocalDate = core.hotel.businessDate().value
        }

    /** Os tipos de limpeza e as faxinas sobre `core.housekeepingConfig` (UHs e áreas, sobre `core.roomRegistry`). */
    override fun housekeepingConfigSource(): HousekeepingConfigSource = housekeepingConfig

    private val staffConfig =
        object : StaffConfigSource {
            private val config = core.staffConfig

            override suspend fun departments(): List<DepartmentResponse> = config.departments()

            override suspend fun department(id: String): RegistryVersion<DepartmentResponse> = config.department(id)

            override suspend fun createDepartment(name: String): RegistryVersion<DepartmentResponse> =
                config.createDepartment(name)

            override suspend fun updateDepartment(
                id: String,
                etag: String,
                name: String,
            ): RegistryVersion<DepartmentResponse> = config.updateDepartment(id, etag, name)

            override suspend fun shifts(departmentId: String?): List<ShiftResponse> = config.shifts(departmentId)

            override suspend fun shift(id: String): RegistryVersion<ShiftResponse> = config.shift(id)

            override suspend fun createShift(input: ShiftInput): RegistryVersion<ShiftResponse> =
                config.createShift(input)

            override suspend fun updateShift(
                id: String,
                etag: String,
                input: ShiftUpdateInput,
            ): RegistryVersion<ShiftResponse> = config.updateShift(id, etag, input)

            override suspend fun employees(
                departmentId: String?,
                active: Boolean?,
            ): List<EmployeeResponse> = config.employees(departmentId, active)

            override suspend fun employee(id: String): RegistryVersion<EmployeeResponse> = config.employee(id)

            override suspend fun createEmployee(input: EmployeeInput): RegistryVersion<EmployeeResponse> =
                config.createEmployee(input)

            override suspend fun updateEmployee(
                id: String,
                etag: String,
                input: EmployeeInput,
            ): RegistryVersion<EmployeeResponse> = config.updateEmployee(id, etag, input)

            override suspend fun deactivateEmployee(id: String): EmployeeResponse = config.deactivateEmployee(id)

            override suspend fun reactivateEmployee(id: String): EmployeeResponse = config.reactivateEmployee(id)

            override suspend fun schedulePatterns(employeeId: String?): List<SchedulePatternResponse> =
                config.schedulePatterns(employeeId)

            override suspend fun schedulePattern(id: String): RegistryVersion<SchedulePatternResponse> =
                config.schedulePattern(id)

            override suspend fun createSchedulePattern(
                input: SchedulePatternInput,
            ): RegistryVersion<SchedulePatternResponse> = config.createSchedulePattern(input)

            override suspend fun updateSchedulePattern(
                id: String,
                etag: String,
                input: SchedulePatternUpdateInput,
            ): RegistryVersion<SchedulePatternResponse> = config.updateSchedulePattern(id, etag, input)

            override suspend fun deactivateSchedulePattern(id: String): SchedulePatternResponse =
                config.deactivateSchedulePattern(id)

            override suspend fun generateSchedule(input: GenerateInput): GenerationResult =
                config.generateSchedule(input)

            override suspend fun recordEntries(input: RecordEntriesInput): List<ScheduleEntry> =
                config.recordEntries(input)

            override suspend fun businessDay(): BusinessDay = core.hotel.businessDay()
        }

    /** Os setores e os turnos sobre `core.staffConfig`. */
    override fun staffConfigSource(): StaffConfigSource = staffConfig

    private val checklistConfig =
        object : ChecklistConfigSource {
            private val config = core.checklistConfig

            override suspend fun templates(): List<ChecklistTemplateSummaryResponse> = config.templates()

            override suspend fun template(id: String): RegistryVersion<ChecklistTemplateResponse> = config.template(id)

            override suspend fun createTemplate(
                input: ChecklistTemplateInput,
            ): RegistryVersion<ChecklistTemplateResponse> = config.createTemplate(input)

            override suspend fun updateTemplate(
                id: String,
                etag: String,
                input: ChecklistTemplateInput,
            ): RegistryVersion<ChecklistTemplateResponse> = config.updateTemplate(id, etag, input)

            override suspend fun deactivateTemplate(id: String): ChecklistTemplateResponse =
                config.deactivateTemplate(id)

            override suspend fun reactivateTemplate(id: String): ChecklistTemplateResponse =
                config.reactivateTemplate(id)

            override suspend fun publishTemplate(
                id: String,
                etag: String,
            ): ChecklistVersionResponse = config.publishTemplate(id, etag)

            override suspend fun versions(id: String): List<ChecklistVersionSummaryResponse> = config.versions(id)

            override suspend fun version(
                id: String,
                number: Int,
            ): ChecklistVersionResponse = config.version(id, number)

            override suspend fun routines(): List<ChecklistRoutineResponse> = config.routines()

            override suspend fun routine(id: String): RegistryVersion<ChecklistRoutineResponse> = config.routine(id)

            override suspend fun createRoutine(
                input: ChecklistRoutineInput,
            ): RegistryVersion<ChecklistRoutineResponse> = config.createRoutine(input)

            override suspend fun updateRoutine(
                id: String,
                etag: String,
                input: ChecklistRoutineInput,
            ): RegistryVersion<ChecklistRoutineResponse> = config.updateRoutine(id, etag, input)

            override suspend fun deactivateRoutine(id: String): ChecklistRoutineResponse = config.deactivateRoutine(id)

            override suspend fun reactivateRoutine(id: String): ChecklistRoutineResponse = config.reactivateRoutine(id)

            override suspend fun departments(): List<Department> = core.staff.departments()

            override suspend fun rooms(): List<RoomResponse> = core.roomRegistry.rooms()

            override suspend fun roomTypes(): List<RoomTypeResponse> = core.roomRegistry.roomTypes()

            override suspend fun areas(): List<AreaResponse> = core.roomRegistry.areas()

            override suspend fun cleaningTypes(): List<CleaningTypeResponse> = core.housekeepingConfig.cleaningTypes()
        }

    /** Os modelos e as rotinas de checklist sobre `core.checklistConfig` (os apoios, sobre as outras portas). */
    override fun checklistConfigSource(): ChecklistConfigSource = checklistConfig

    private val groups =
        object : GroupsSource {
            private val inventory = core.roomInventory

            override suspend fun roomTypes(): List<RoomTypeResponse> =
                core.roomRegistry.roomTypes().filter { it.active }

            override suspend fun inventory(
                roomTypeId: String,
                from: LocalDate,
                to: LocalDate,
            ): InventoryResponse = inventory.inventory(roomTypeId, from, to)

            override suspend fun setOverbookingLimit(input: OverbookingLimitInput): OverbookingLimitResponse =
                inventory.setOverbookingLimit(input)

            override suspend fun recount(
                from: LocalDate,
                to: LocalDate,
            ): InventoryRecountResponse = inventory.recount(from, to)

            override suspend fun blocks(
                status: String?,
                cursor: String?,
                limit: Int,
            ): Page<RoomBlockResponse> = core.roomBlocks.blocks(status, cursor, limit)

            override suspend fun block(id: String): RegistryVersion<RoomBlockResponse> = core.roomBlocks.block(id)

            override suspend fun createBlock(
                input: RoomBlockInput,
                intent: Intent,
            ): RoomBlockResponse = core.roomBlocks.create(input, intent)

            override suspend fun changeBlock(
                id: String,
                input: RoomBlockChangeInput,
                etag: String,
            ): RegistryVersion<RoomBlockResponse> = core.roomBlocks.change(id, input, etag)

            override suspend fun pickUp(
                id: String,
                input: BlockPickUpInput,
                intent: Intent,
            ): BookingResponse = core.roomBlocks.pickUp(id, input, intent)

            override suspend fun roomingList(
                id: String,
                input: RoomingListInput,
                intent: Intent,
            ): BookingResponse = core.roomBlocks.roomingList(id, input, intent)

            override suspend fun ratePlans(): List<RatePlanResponse> =
                core.rateRegistry.ratePlans().filter { it.active }

            override suspend fun operationalDate(): LocalDate = core.hotel.businessDate().value

            override fun holderGuestSource(): ReceptionSource = reception

            override fun holderCompanySource(): GuestSource = guests
        }

    /** O inventário sobre `core.roomInventory`; os tipos de UH, sobre `core.roomRegistry`. */
    override fun groupsSource(): GroupsSource = groups

    private val ratePricing =
        object : RatePricingSource {
            private val pricing = core.ratePricing

            override suspend fun prices(
                ratePlanId: String,
                from: LocalDate,
                to: LocalDate,
                roomTypeId: String,
            ): RatePricesResponse = pricing.prices(ratePlanId, from, to, roomTypeId)

            override fun updatePrices(
                ratePlanId: String,
                selection: RateSelectionInput,
                values: PriceValuesInput,
            ): ApprovableAction<RatePriceChangeResponse> = pricing.updatePrices(ratePlanId, selection, values)

            override fun removePrices(
                ratePlanId: String,
                selection: RateSelectionInput,
            ): ApprovableAction<RatePriceChangeResponse> = pricing.removePrices(ratePlanId, selection)

            override suspend fun childAgeBands(): List<ChildAgeBand> = childBandsOf(core.hotelSettings.policies().value)

            override suspend fun restrictions(
                ratePlanId: String,
                from: LocalDate,
                to: LocalDate,
                roomTypeId: String,
            ): RestrictionsResponse = pricing.restrictions(ratePlanId, from, to, roomTypeId)

            override suspend fun updateRestrictions(
                ratePlanId: String,
                selection: RateSelectionInput,
                change: RestrictionChangeInput,
            ): RestrictionChangeResponse = pricing.updateRestrictions(ratePlanId, selection, change)
        }

    /** Os preços do plano sobre `core.ratePricing`; as faixas de criança, sobre `core.hotelSettings`. */
    override fun ratePricingSource(): RatePricingSource = ratePricing

    override fun close() = core.close()
}
