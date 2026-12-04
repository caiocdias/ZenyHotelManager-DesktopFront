package com.zeny.desktop.seed

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.booking.FakeBookingGateway
import com.zeny.desktop.seed.checklist.FakeChecklistGateway
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.config.ConfigSeeder
import com.zeny.desktop.seed.config.FakeConfigGateway
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.frontdesk.FakeTraces
import com.zeny.desktop.seed.housekeeping.FakeHousekeepingGateway
import com.zeny.desktop.seed.pending.FakeFutureGateway
import com.zeny.desktop.seed.pending.FakePendingGateway
import com.zeny.desktop.seed.pending.FutureGateway
import com.zeny.desktop.seed.pending.PendingGateway
import com.zeny.desktop.seed.people.FakeIam
import com.zeny.desktop.seed.staff.FakeStaffGateway
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DemoSeedTest {
    private val date = LocalDate.of(2026, 11, 12)
    private val data = DemoCatalog.build(date)
    private val config =
        SeedConfig(
            server = ServerUrl.parse("http://localhost:8088")!!,
            adminLogin = "admin",
            adminPassword = Secret("Inicial-Admin-123"),
            adminNewPassword = Secret("Nova-Admin-12345"),
            managerPassword = Secret("Senha-Gerente-123"),
            receptionistPassword = Secret("Senha-Recepcao-123"),
            housekeeperPassword = Secret("Senha-Governanca-1"),
            managerPin = Secret("482913"),
        )

    private val configGateway = FakeConfigGateway()
    private val iam = FakeIam().also { it.plant("admin", "Inicial-Admin-123", mustChange = true) }
    private val bookings =
        FakeBookingGateway(
            runBlockingSeeded(),
            date,
        )
    private val traces = FakeTraces()
    private var adminSession: FakeIam.FakeSession? = null
    private var pending: PendingGateway? = null
    private var future: FutureGateway? = null
    private var withPair = false
    private var checklists: FakeChecklistGateway? = null
    private var staff: FakeStaffGateway? = null
    private var housekeeping: FakeHousekeepingGateway? = null
    private val lines = mutableListOf<String>()

    /** Os ids do falso de configuração são determinísticos: um falso descartável dá o `SeededConfig` esperado. */
    private fun runBlockingSeeded() =
        kotlinx.coroutines.runBlocking { ConfigSeeder(FakeConfigGateway(), SeedReport()).seed(data, date) }

    private suspend fun openAdmin(
        @Suppress("UNUSED_PARAMETER") cfg: SeedConfig,
    ): AdminContext {
        val session = iam.open().also { adminSession = it }
        session.signIn("admin", config.adminNewPassword ?: config.adminPassword)
        return AdminContext(session, { date }, configGateway, iam, bookings, traces, iam, pending, future)
            .also { if (withPair) it.duplicates = bookings }
            .also { it.checklists = checklists }
            .also { it.staff = staff }
            .also { it.housekeeping = housekeeping }
    }

    private val ticks = longArrayOf(1_000_000_000L, 2_500_000_000L)

    private suspend fun execute(open: suspend (SeedConfig) -> AdminContext = ::openAdmin): Int {
        val queue = ticks.toMutableList()
        return DemoSeed.run(config, open, { queue.removeFirst() }, { lines += it })
    }

    @Test
    fun happyPathPrintsCountsAndElapsed() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            assertEquals(0, execute())
            assertTrue(lines.any { it.startsWith("reservas: 11 criados, 0 já existiam") }, lines.toString())
            assertTrue(lines.any { it.startsWith("UHs: 20 criados") }, lines.toString())
            assertEquals("Concluído em 1,5 s.", lines.last())
        }

    @Test
    fun checklistTemplateIsSeededWhenThePortIsWired() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            val gateway = FakeChecklistGateway().also { checklists = it }
            assertEquals(0, execute())
            assertEquals(listOf("Vistoria da UH"), gateway.created.map { it.name })
            assertEquals(1, gateway.published.size)
            assertEquals("Modelo de checklist: criado e publicado", lines[lines.size - 2], lines.toString())
        }

    @Test
    fun staffIsSeededAfterTheUsersWhenThePortIsWired() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            val gateway = FakeStaffGateway().also { staff = it }
            assertEquals(0, execute())
            val linked = setOf("gerente", "recepcao", "governanta").map { iam.users.getValue(it).id }.toSet()
            assertEquals(linked, gateway.createdEmployees.mapNotNull { it.userId }.toSet())
            assertEquals("Escala: 5 turnos, 7 colaboradores, 84 entradas", lines[lines.size - 2], lines.toString())
        }

    @Test
    fun taskChecklistTemplatesFollowTheCheckoutTypeWhenBothPortsAreWired() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            val templates = FakeChecklistGateway().also { checklists = it }
            housekeeping = FakeHousekeepingGateway()
            assertEquals(0, execute())
            assertEquals(
                listOf("Vistoria da UH", "Limpeza da UH (demo)", "Inspeção da UH (demo)"),
                templates.created.map { it.name },
            )
            assertEquals(emptyList(), templates.restrictions["Vistoria da UH"])
            assertEquals(1, templates.restrictions["Limpeza da UH (demo)"]?.size)
            assertTrue("Modelo de checklist \"Inspeção da UH (demo)\": criado e publicado" in lines, lines.toString())
        }

    @Test
    fun housekeepingTasksAreSeededAfterTheReservationsWhenThePortIsWired() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            val gateway = FakeHousekeepingGateway().also { housekeeping = it }
            assertEquals(0, execute())
            val arrival = checkNotNull(bookings.reservations["DEMO-SEED-A1"]?.roomId)
            assertEquals(3, gateway.stored.size)
            assertEquals(arrival, gateway.stored.last().roomId, "a chegada alocada já existia ao pedir")
            assertEquals(setOf(date), gateway.stored.map { it.date }.toSet())
            assertEquals(
                "Tarefas de governança: 3 avulsas criadas, 0 já existiam",
                lines[lines.size - 2],
                lines.toString(),
            )
        }

    @Test
    fun secondRunPrintsOnlyKept() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            assertEquals(0, execute())
            lines.clear()
            assertEquals(0, execute())
            assertTrue(lines.any { it.startsWith("reservas: 0 criados, 11 já existiam") }, lines.toString())
            assertFalse(lines.any { Regex("""^[^:]+: [1-9]\d* criados""").containsMatchIn(it) }, lines.toString())
        }

    @Test
    fun seedFailureExitsOneWithMessage() =
        runTest {
            iam.roles.clear()
            assertEquals(1, execute())
            assertTrue(lines.any { it.contains("modelo de perfil") }, lines.toString())
            assertFalse(lines.any { it.startsWith("Concluído") })
        }

    @Test
    fun apiErrorPrintsUserMessageWithoutCause() =
        runTest {
            val secretUrl = "http://h/12345678000190"
            val code =
                execute { throw ApiError.Network(IllegalStateException(secretUrl)) }
            assertEquals(1, code)
            assertEquals(listOf("Falha: Não foi possível falar com o servidor. Confira o endereço e a rede."), lines)
        }

    @Test
    fun networkErrorExitsOneWithoutStackTrace() =
        runTest {
            val code = execute { throw ApiError.Network(java.net.ConnectException("Connection refused")) }
            assertEquals(1, code)
            val text = lines.joinToString("\n")
            assertFalse(text.contains("Exception"), text)
            assertFalse(Regex("""\bat com\.""").containsMatchIn(text), text)
        }

    @Test
    fun unexpectedErrorExitsOneWithoutMessageNorStack() =
        runTest {
            val code = execute { throw IllegalStateException("cpf 12345678909") }
            assertEquals(1, code)
            val text = lines.joinToString("\n")
            assertFalse(text.contains("12345678909"), text)
        }

    @Test
    fun sessionsClosedOnFailure() =
        runTest {
            iam.roles.clear()
            assertEquals(1, execute())
            val admin = checkNotNull(adminSession)
            assertTrue(admin.signedOut)
            assertTrue(admin.closed)
        }

    @Test
    fun sessionsClosedOnSuccess() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            assertEquals(0, execute())
            val admin = checkNotNull(adminSession)
            assertTrue(admin.signedOut && admin.closed)
        }

    @Test
    fun outputHasNoSecretsNorGuestData() =
        runTest {
            iam.users.getValue("admin").mustChange = false
            iam.users.getValue("admin").password = "Nova-Admin-12345"
            assertEquals(0, execute())
            val text = lines.joinToString("\n")
            val secrets =
                listOf(
                    config.adminPassword,
                    config.adminNewPassword!!,
                    config.managerPassword,
                    config.receptionistPassword,
                    config.housekeeperPassword,
                    config.managerPin,
                ).map { it.value }
            secrets.forEach { assertFalse(text.contains(it), "vazou segredo") }
            data.guests.forEach {
                assertFalse(text.contains(it.cpf), "vazou CPF")
                assertFalse(text.contains(it.fullName), "vazou nome")
            }
            data.companies.forEach { assertFalse(text.contains(it.cnpj), "vazou CNPJ") }
        }

    /** Delega ao falso e anota quantos recados já existiam quando o seeder de pendências começou a ler. */
    private class ObservedPending(
        private val inner: FakePendingGateway,
        private val tracesSoFar: () -> Int,
    ) : PendingGateway by inner {
        var tracesWhenFirstRead: Int? = null

        override suspend fun cancellationPolicyId(name: String): String? {
            if (tracesWhenFirstRead == null) tracesWhenFirstRead = tracesSoFar()
            return inner.cancellationPolicyId(name)
        }
    }

    private fun readyAdmin() {
        iam.users.getValue("admin").mustChange = false
        iam.users.getValue("admin").password = "Nova-Admin-12345"
    }

    @Test
    fun seedRunsPendingAfterTracesWhenPortIsPresent() =
        runTest {
            val fake =
                FakePendingGateway().apply {
                    cancellationPolicies[data.cancellationPolicy.name] = "cp-1"
                    guests[data.guests.first { it.key == "G12" }.cpf] = "guest-12"
                }
            val observed = ObservedPending(fake) { traces.traces.size }
            pending = observed
            readyAdmin()
            assertEquals(0, execute())

            assertTrue(traces.traces.isNotEmpty(), "os recados são criados")
            assertEquals(
                traces.traces.size,
                observed.tracesWhenFirstRead,
                "o seeder de pendências roda depois dos recados",
            )
            assertTrue(fake.calls.any { it == "createReservation DEMO-PEND-R1" }, fake.calls.toString())

            val without = DemoSeedTest().also { it.readyAdmin() }
            assertEquals(0, without.execute())
            assertEquals(without.lines, lines, "a saída impressa é a mesma de sem a porta")
            val recados = lines.indexOfFirst { it.startsWith("recados") }
            assertTrue(recados >= 0, lines.toString())
            assertTrue(lines[recados + 1].startsWith("Concluído"), lines.toString())
        }

    /** Delega ao falso e anota quantas escritas das pendências já existiam quando o seeder das futuras começou. */
    private class ObservedFuture(
        private val inner: FakeFutureGateway,
        private val pendingWrites: () -> Int,
    ) : FutureGateway by inner {
        var pendingWritesWhenFirstRead: Int? = null

        override suspend fun guestId(cpf: String): String? {
            if (pendingWritesWhenFirstRead == null) pendingWritesWhenFirstRead = pendingWrites()
            return inner.guestId(cpf)
        }
    }

    @Test
    fun seedRunsFutureAfterPendingWhenPortIsPresent() =
        runTest {
            val holderCpf = data.guests.first { it.key == "G12" }.cpf
            val fakePending =
                FakePendingGateway().apply {
                    cancellationPolicies[data.cancellationPolicy.name] = "cp-1"
                    guests[holderCpf] = "guest-12"
                }
            val fakeFuture = FakeFutureGateway().apply { guests[holderCpf] = "guest-12" }
            val observed = ObservedFuture(fakeFuture) { fakePending.calls.size }
            pending = fakePending
            future = observed
            readyAdmin()
            assertEquals(0, execute())

            assertTrue(fakePending.calls.isNotEmpty(), "as pendências são semeadas")
            assertEquals(
                fakePending.calls.size,
                observed.pendingWritesWhenFirstRead,
                "o seeder das futuras roda depois das pendências",
            )
            assertEquals(
                listOf("DEMO-FUT-F1", "DEMO-FUT-F2", "DEMO-FUT-C1"),
                fakeFuture.reservationSpecs.map { it.externalId },
            )

            pending =
                FakePendingGateway().apply {
                    cancellationPolicies[data.cancellationPolicy.name] = "cp-1"
                    guests[holderCpf] = "guest-12"
                }
            future = null
            val without = DemoSeedTest().also { it.readyAdmin() }
            without.pending = pending
            assertEquals(0, without.execute())
            assertEquals(without.lines, lines, "a saída impressa é a mesma de sem a porta")
        }

    @Test
    fun seedListsTheDuplicatePairWhenPortIsPresent() =
        runTest {
            val pair = data.duplicatePair
            withPair = true
            readyAdmin()
            assertEquals(0, execute())
            assertTrue("par de duplicados: criado" in lines, lines.toString())
            assertTrue(lines.any { it.startsWith("hóspedes: 14 criados") }, lines.toString())
            assertTrue(lines.any { it.startsWith("reservas: 12 criados") }, lines.toString())
            assertEquals(
                bookings.passports.getValue(pair.absorbed.passport to pair.absorbed.country),
                bookings.holders[pair.reservation.externalId],
            )
            val text = lines.joinToString("\n")
            listOf(pair.survivor.cpf, pair.absorbed.fullName, pair.absorbed.passport, pair.absorbed.email)
                .plus(pair.survivor.fullName)
                .forEach { assertFalse(it in text, "vazou um dado do par") }

            lines.clear()
            assertEquals(0, execute())
            assertTrue("par de duplicados: já existia" in lines, lines.toString())
            assertTrue("hóspedes: 0 criados, 14 já existiam" in lines, lines.toString())
            assertFalse(lines.any { Regex("""^[^:]+: [1-9]\d* criados""").containsMatchIn(it) }, lines.toString())
        }

    @Test
    fun aRefusedPairDoesNotStopTheOtherSeeders() =
        runTest {
            val holderCpf = data.guests.first { it.key == "G12" }.cpf
            val fakePending =
                FakePendingGateway().apply {
                    cancellationPolicies[data.cancellationPolicy.name] = "cp-1"
                    guests[holderCpf] = "guest-12"
                }
            val fakeFuture = FakeFutureGateway().apply { guests[holderCpf] = "guest-12" }
            pending = fakePending
            future = fakeFuture
            withPair = true
            bookings.passportCreateFailures += ApiError.Problem(422, "VALIDATION_FAILED", null, emptyList())
            readyAdmin()
            assertEquals(1, execute())
            assertTrue(traces.traces.isNotEmpty(), "os recados foram semeados")
            assertTrue(fakePending.calls.isNotEmpty(), "as pendências foram semeadas")
            assertEquals(3, fakeFuture.reservationSpecs.size, "as futuras foram semeadas")
            assertTrue(bookings.reservations.keys.none { it == data.duplicatePair.reservation.externalId })
        }

    private fun cli(args: List<String>): Triple<Int, String, String> {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = runCli(args, emptyMap(), PrintStream(out, true, "UTF-8"), PrintStream(err, true, "UTF-8"))
        return Triple(code, out.toString("UTF-8"), err.toString("UTF-8"))
    }

    @Test
    fun helpExitsZeroAndPrintsUsage() {
        val (code, out, _) = cli(listOf("--help"))
        assertEquals(0, code)
        assertTrue(out.contains("--server"))
    }

    @Test
    fun unknownOptionExitsTwoWithMessageAndUsageOnStderr() {
        val (code, out, err) = cli(listOf("--nada"))
        assertEquals(2, code)
        assertEquals("", out)
        assertTrue(err.contains("Opção desconhecida: --nada."), err)
        assertTrue(err.contains("Uso: demo-seed"), err)
    }
}
