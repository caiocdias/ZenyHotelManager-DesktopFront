package com.zeny.desktop.seed

import com.zeny.desktop.core.error.ApiError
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
import com.zeny.desktop.seed.sdk.SdkChecklistGateway
import com.zeny.desktop.seed.sdk.SdkConfigGateway
import com.zeny.desktop.seed.sdk.SdkFolioGateway
import com.zeny.desktop.seed.sdk.SdkGuestCareGateway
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
            admin.checklists?.let { ChecklistSeeder(it, report).seed() }
            // Depois dos usuários: os colaboradores ligados a eles são achados pelo `userId`.
            admin.staff?.let { StaffSeeder(it, admin.users, report).seed(data.users, admin.businessDate()) }
            return report
        } finally {
            admin.session.shutDown()
        }
    }
}
