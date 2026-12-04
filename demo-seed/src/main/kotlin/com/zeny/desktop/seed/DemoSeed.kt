package com.zeny.desktop.seed

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DamageRequest
import com.zeny.desktop.core.facade.LostAndFoundRequest
import com.zeny.desktop.core.facade.TaskRequest
import com.zeny.desktop.core.http.CursorPager
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.seed.booking.BookingGateway
import com.zeny.desktop.seed.booking.BookingSeeder
import com.zeny.desktop.seed.booking.DuplicatePairGateway
import com.zeny.desktop.seed.booking.DuplicatePairSeeder
import com.zeny.desktop.seed.checklist.ChecklistGateway
import com.zeny.desktop.seed.checklist.ChecklistSeeder
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.config.ConfigGateway
import com.zeny.desktop.seed.config.ConfigSeeder
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.DemoRole
import com.zeny.desktop.seed.data.GuestCareCatalog
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.folio.FolioGateway
import com.zeny.desktop.seed.folio.FolioSeeder
import com.zeny.desktop.seed.frontdesk.TraceGateway
import com.zeny.desktop.seed.frontdesk.TraceSeeder
import com.zeny.desktop.seed.guestcare.GuestCareGateway
import com.zeny.desktop.seed.guestcare.GuestCareSeeder
import com.zeny.desktop.seed.housekeeping.AdHocTaskSpec
import com.zeny.desktop.seed.housekeeping.CleaningTypeFound
import com.zeny.desktop.seed.housekeeping.DamageSpec
import com.zeny.desktop.seed.housekeeping.FoundItemSpec
import com.zeny.desktop.seed.housekeeping.HousekeepingGateway
import com.zeny.desktop.seed.housekeeping.HousekeepingSeeder
import com.zeny.desktop.seed.housekeeping.OccurrenceGateway
import com.zeny.desktop.seed.housekeeping.OccurrenceSeeder
import com.zeny.desktop.seed.housekeeping.checkoutTypeOf
import com.zeny.desktop.seed.payments.CardTokenGateway
import com.zeny.desktop.seed.payments.CardTokenSeeder
import com.zeny.desktop.seed.payments.PaymentProviderGateway
import com.zeny.desktop.seed.payments.PaymentProviderSeeder
import com.zeny.desktop.seed.payments.ProviderSeedResult
import com.zeny.desktop.seed.pending.FutureGateway
import com.zeny.desktop.seed.pending.FutureSeeder
import com.zeny.desktop.seed.pending.PendingGateway
import com.zeny.desktop.seed.pending.PendingSeeder
import com.zeny.desktop.seed.people.AdminSignIn
import com.zeny.desktop.seed.people.SessionFactory
import com.zeny.desktop.seed.people.SessionPort
import com.zeny.desktop.seed.people.UserGateway
import com.zeny.desktop.seed.people.UserSeeder
import com.zeny.desktop.seed.people.shutDown
import com.zeny.desktop.seed.sdk.SdkBookingGateway
import com.zeny.desktop.seed.sdk.SdkCardTokenGateway
import com.zeny.desktop.seed.sdk.SdkChecklistGateway
import com.zeny.desktop.seed.sdk.SdkConfigGateway
import com.zeny.desktop.seed.sdk.SdkFolioGateway
import com.zeny.desktop.seed.sdk.SdkGuestCareGateway
import com.zeny.desktop.seed.sdk.SdkPaymentProviderGateway
import com.zeny.desktop.seed.sdk.SdkPendingGateway
import com.zeny.desktop.seed.sdk.SdkSessionFactory
import com.zeny.desktop.seed.sdk.SdkStaffGateway
import com.zeny.desktop.seed.sdk.SdkTraceGateway
import com.zeny.desktop.seed.sdk.SdkUserGateway
import com.zeny.desktop.seed.staff.StaffGateway
import com.zeny.desktop.seed.staff.StaffSeeder
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.util.Locale

/** A maior página das tarefas que o contrato aceita. */
private const val TASKS_PAGE = 200
private const val AD_HOC = "AD_HOC"

/** Tudo o que o programa usa depois de abrir o administrador: a sessão e as portas ligadas a ela. */
data class AdminContext(
    val session: SessionPort,
    val businessDate: suspend () -> LocalDate,
    val config: ConfigGateway,
    val users: UserGateway,
    val bookings: BookingGateway,
    val traces: TraceGateway,
    val sessions: SessionFactory<SessionPort>,
    val pending: PendingGateway? = null,
    val future: FutureGateway? = null,
) {
    /**
     * A porta das contas fica fora do construtor, que termina em `pending` e `future` (travado por teste do
     * testador). Sem ela (`null`), o `DemoSeed` não semeia os consumos. Por estar no corpo da `data class`, o campo
     * fica fora de `copy()`, `equals` e `toString`: não sobrevive a um `copy`, que o devolve a `null`.
     */
    var folios: FolioGateway? = null

    /** A porta do par de duplicados, no corpo pelo mesmo motivo de [folios]; sem ela, o par não é semeado. */
    var duplicates: DuplicatePairGateway? = null

    /** A porta do cuidado com o cadastro, no corpo pelo mesmo motivo; sem ela, os três itens não são semeados. */
    var guestCare: GuestCareGateway? = null

    /** A porta dos modelos de checklist, no corpo pelo mesmo motivo; sem ela, o modelo da demo não é semeado. */
    var checklists: ChecklistGateway? = null

    /** A porta do pessoal e da escala, no corpo pelo mesmo motivo; sem ela, turnos, colaboradores e escala não vêm. */
    var staff: StaffGateway? = null

    /** A porta das tarefas de governança, no corpo pelo mesmo motivo; sem ela, as avulsas da demo não são semeadas. */
    var housekeeping: HousekeepingGateway? = null

    /** A porta do achado e do dano, no corpo pelo mesmo motivo; sem ela, os dois não são semeados. */
    var occurrences: OccurrenceGateway? = null

    /** A porta do provedor de pagamento, no corpo pelo mesmo motivo; sem ela, o `FAKE_PSP` não é ligado. */
    var paymentProvider: PaymentProviderGateway? = null

    /** A porta do token de cartão de garantia, no corpo pelo mesmo motivo; sem ela, o token da demo não é semeado. */
    var cardTokens: CardTokenGateway? = null
}

/** O achado e o dano do seed sobre `seed.core.lostAndFound` e `seed.core.damages`; lê todas as páginas. */
internal class CoreOccurrenceGateway(
    private val core: ZenyCore,
) : OccurrenceGateway {
    override suspend fun foundDescriptions(): Set<String> {
        val pager = CursorPager(TASKS_PAGE) { cursor, limit -> core.lostAndFound.items(null, cursor, limit) }
        val found = mutableSetOf<String>()
        while (pager.hasMore) pager.next().mapTo(found) { it.description }
        return found
    }

    override suspend fun damageDescriptions(): Set<String> {
        val pager = CursorPager(TASKS_PAGE) { cursor, limit -> core.damages.damages(cursor, limit) }
        val found = mutableSetOf<String>()
        while (pager.hasMore) pager.next().mapTo(found) { it.description }
        return found
    }

    override suspend fun registerFound(item: FoundItemSpec) {
        core.lostAndFound.register(LostAndFoundRequest(item.roomId, null, item.description, item.storagePlace))
    }

    override suspend fun registerDamage(damage: DamageSpec) {
        core.damages.register(DamageRequest(damage.roomId, null, damage.description, damage.estimatedCost))
    }
}

/** As avulsas do seed sobre `seed.core.housekeeping`: a fachada do `core` lê as tarefas e os tipos e pede a avulsa. */
internal class CoreHousekeepingGateway(
    private val core: ZenyCore,
) : HousekeepingGateway {
    override suspend fun cleaningTypes(): List<CleaningTypeFound> =
        core.housekeeping.cleaningTypes().map { CleaningTypeFound(it.id, it.key, it.active) }

    override suspend fun adHocRooms(
        date: LocalDate,
        cleaningTypeId: String,
    ): Set<String> {
        val day = BusinessDate(date)
        val pager = CursorPager(TASKS_PAGE) { cursor, limit -> core.housekeeping.tasksOf(day, cursor, limit) }
        val rooms = mutableSetOf<String>()
        while (pager.hasMore) {
            pager
                .next()
                .filter { it.source == AD_HOC && it.cleaningTypeId == cleaningTypeId }
                .mapNotNullTo(rooms) { it.roomId }
        }
        return rooms
    }

    override suspend fun request(task: AdHocTaskSpec) {
        val date = BusinessDate(task.date)
        core.housekeeping.request(TaskRequest(task.cleaningTypeId, task.roomId, null, date, task.notes))
    }
}

/** O programa: abre o administrador, semeia configuração, usuários e reservas e imprime o relatório. */
object DemoSeed {
    private const val FAILURE = 1
    private const val NANOS_PER_SECOND = 1_000_000_000.0

    suspend fun run(
        config: SeedConfig,
        out: (String) -> Unit = ::println,
    ): Int = run(config, ::openSdkAdmin, System::nanoTime, out)

    private suspend fun openSdkAdmin(config: SeedConfig): AdminContext {
        val factory = SdkSessionFactory(config.server)
        val session = AdminSignIn(factory).open(config)
        val seed = session.seed
        val pending = SdkPendingGateway(seed)
        val bookings = SdkBookingGateway(seed)
        return AdminContext(
            session = session,
            businessDate = {
                seed.core.hotel
                    .businessDate()
                    .value
            },
            config = SdkConfigGateway(seed),
            users = SdkUserGateway(seed),
            bookings = bookings,
            traces = SdkTraceGateway(seed),
            sessions = factory,
            pending = pending,
            future = pending,
        ).also {
            it.folios = SdkFolioGateway(seed)
            it.duplicates = bookings
            it.guestCare = SdkGuestCareGateway(seed)
            it.checklists = SdkChecklistGateway(seed)
            it.staff = SdkStaffGateway(seed)
            it.housekeeping = CoreHousekeepingGateway(seed.core)
            it.occurrences = CoreOccurrenceGateway(seed.core)
            it.paymentProvider = SdkPaymentProviderGateway(seed.core)
            it.cardTokens = SdkCardTokenGateway(seed)
        }
    }

    /** `clock` em nanossegundos. Falhas viram uma linha em pt-BR e o código 1, nunca pilha nem a causa do erro. */
    @Suppress("TooGenericExceptionCaught") // última fronteira: nenhum erro, nem Error, chega ao operador como pilha
    internal suspend fun run(
        config: SeedConfig,
        openAdmin: suspend (SeedConfig) -> AdminContext,
        clock: () -> Long,
        out: (String) -> Unit,
    ): Int {
        val start = clock()
        return try {
            val report = seedAll(config, openAdmin)
            report.lines().forEach(out)
            val seconds = String.format(Locale.of("pt", "BR"), "%.1f", (clock() - start) / NANOS_PER_SECOND)
            out("Concluído em $seconds s.")
            0
        } catch (e: CancellationException) {
            throw e
        } catch (e: SeedFailure) {
            out(e.message.orEmpty())
            FAILURE
        } catch (e: ApiError) {
            out("Falha: " + printable(e))
            FAILURE
        } catch (e: Throwable) {
            // sem a mensagem: pode ecoar dado de hóspede ou segredo
            out("Falha inesperada (${e::class.simpleName}).")
            FAILURE
        }
    }

    /**
     * Sem mensagem de catálogo, a `userMessage` de um `Problem` é o `detail` cru do servidor, que pode ecoar
     * dado de hóspede (LGPD): nesse caso só o status é impresso.
     */
    private fun printable(e: ApiError): String =
        if (e is ApiError.Problem && e.userMessage == e.detail) {
            "o servidor recusou a operação (HTTP ${e.status})."
        } else {
            e.userMessage
        }

    private suspend fun seedAll(
        config: SeedConfig,
        openAdmin: suspend (SeedConfig) -> AdminContext,
    ): SeedReport {
        val admin = openAdmin(config)
        try {
            val data = DemoCatalog.build(admin.businessDate())
            val report = SeedReport()
            val seeded = ConfigSeeder(admin.config, report).seed(data, admin.businessDate())
            val passwords =
                mapOf(
                    DemoRole.MANAGER to config.managerPassword,
                    DemoRole.RECEPTIONIST to config.receptionistPassword,
                    DemoRole.HOUSEKEEPER to config.housekeeperPassword,
                )
            UserSeeder(admin.users, admin.sessions, report).seed(data.users, passwords, config.managerPin)
            BookingSeeder(admin.bookings, report).seed(data, seeded)
            admin.folios?.let { FolioSeeder(it, report).seed(data, seeded) }
            TraceSeeder(admin.traces, admin.bookings, report).seed(seeded, admin.businessDate())
            admin.pending?.let { PendingSeeder(it).seed(data, seeded, admin.businessDate()) }
            admin.future?.let { FutureSeeder(it).seed(data, seeded, admin.businessDate()) }
            // Por último: uma recusa no par não impede as contas, os recados, as pendências e as futuras.
            admin.duplicates?.let { DuplicatePairSeeder(it, report).seed(data.duplicatePair, seeded) }
            // Depois do par: o anexo recusado só avisa, e uma recusa antes dele não desfaz o que já foi semeado.
            admin.guestCare?.let { GuestCareSeeder(it, report).seed(GuestCareCatalog.build()) }
            admin.checklists?.let { gateway ->
                val seeder = ChecklistSeeder(gateway, report)
                seeder.seed()
                // Os modelos da tarefa só valem para o tipo de limpeza de saída, o mesmo das avulsas (sem a porta das
                // tarefas, não há como achar o tipo, e eles ficam de fora).
                admin.housekeeping?.let { seeder.seedTaskTemplates(checkoutTypeOf(it.cleaningTypes())) }
            }
            // Depois dos usuários: os colaboradores ligados a eles são achados pelo `userId`.
            admin.staff?.let { StaffSeeder(it, admin.users, report).seed(data.users, admin.businessDate()) }
            // Depois das reservas: a chegada alocada já existe quando a avulsa nasce.
            admin.housekeeping?.let {
                HousekeepingSeeder(it, admin.bookings, report).seed(data, seeded, admin.businessDate())
            }
            // Depois das reservas e das hospedagens: o dano nasce vinculado à reserva hospedada na UH.
            admin.occurrences?.let { OccurrenceSeeder(it, report).seed(data, seeded) }
            // Por último: um servidor sem o provedor falso só pula, e o resto já foi semeado.
            val provider = admin.paymentProvider?.let { PaymentProviderSeeder(it, report).seed() }
            // Depois do provedor, nas reservas futuras: sem o provedor ligado o servidor recusa o token.
            admin.cardTokens?.let { CardTokenSeeder(it, report).seed(provider ?: ProviderSeedResult.SKIPPED) }
            return report
        } finally {
            admin.session.shutDown()
        }
    }
}
