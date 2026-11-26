package com.zeny.desktop.seed

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.booking.FakeBookingGateway
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.config.ConfigSeeder
import com.zeny.desktop.seed.config.FakeConfigGateway
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.GuestCareCatalog
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.frontdesk.FakeTraces
import com.zeny.desktop.seed.guestcare.FakeGuestCareGateway
import com.zeny.desktop.seed.guestcare.GuestCareGateway
import com.zeny.desktop.seed.people.FakeIam
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val ECHO = "Hóspede Fictício Restrito CPF 52998224725"

/** Ataque à fiação do `GuestCareSeeder` no `DemoSeed.run`: a ordem das linhas, a saída e o código de saída. */
class DemoSeedGuestCareAtaqueTest {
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
    private val iam = FakeIam().also { it.plant("admin", "Nova-Admin-12345") }
    private val lines = mutableListOf<String>()

    private fun seeded() =
        kotlinx.coroutines.runBlocking { ConfigSeeder(FakeConfigGateway(), SeedReport()).seed(data, date) }

    private fun context(
        care: GuestCareGateway?,
        withPair: Boolean = true,
    ): AdminContext {
        val s = iam.open()
        kotlinx.coroutines.runBlocking { s.signIn("admin", Secret("Nova-Admin-12345")) }
        val bookings = FakeBookingGateway(seeded(), date)
        return AdminContext(s, { date }, FakeConfigGateway(), iam, bookings, FakeTraces(), iam).also {
            if (withPair) it.duplicates = bookings
            it.guestCare = care
        }
    }

    private suspend fun execute(open: () -> AdminContext): Int {
        val ticks = mutableListOf(0L, 1_000_000_000L)
        return DemoSeed.run(config, { open() }, { ticks.removeFirst() }, { lines += it })
    }

    @Test
    fun theThreeNewLinesComeAfterThePairAndBeforeTheWarnings() =
        runTest {
            val care = FakeGuestCareGateway().also { it.attachFailure = ApiError.Problem(403, "X", null, emptyList()) }
            assertEquals(0, execute { context(care) })
            val pair = lines.indexOf("par de duplicados: criado")
            val toAnonymize = lines.indexOf("hóspede para anonimizar: criado")
            val restricted = lines.indexOf("hóspede na lista de restrição: criado")
            val warning = lines.indexOfFirst { it.startsWith("aviso: o anexo do hóspede restrito") }
            assertTrue(pair >= 0 && toAnonymize > pair && restricted > toAnonymize, lines.toString())
            assertTrue(warning > restricted, "o aviso vem depois das linhas: $lines")
            assertEquals("Concluído em 1,0 s.", lines.last())
        }

    @Test
    fun withTheAttachmentSentTheLineFollowsTheTwoGuestLines() =
        runTest {
            assertEquals(0, execute { context(FakeGuestCareGateway()) })
            val restricted = lines.indexOf("hóspede na lista de restrição: criado")
            assertEquals("anexo de hóspede: criado", lines[restricted + 1], lines.toString())
            assertEquals(restricted - 2, lines.indexOf("par de duplicados: criado"), lines.toString())
            assertTrue(lines.none { it.startsWith("aviso") }, lines.toString())
        }

    @Test
    fun withoutThePortNoCareLineIsPrintedAndTheGuestCountIsTwoLower() =
        runTest {
            assertEquals(0, execute { context(null) })
            val without = lines.toList()
            lines.clear()
            iam.users.clear()
            val fresh = DemoSeedGuestCareAtaqueTest()
            assertEquals(0, fresh.execute { fresh.context(FakeGuestCareGateway()) })
            assertTrue(without.none { it.startsWith("anexo de hóspede") || "restrição" in it }, without.toString())

            fun guests(output: List<String>): Int {
                val line = output.first { it.startsWith("hóspedes:") }
                return Regex("""^hóspedes: (\d+) criados""").find(line)!!.groupValues[1].toInt()
            }

            assertEquals(guests(without) + 2, guests(fresh.lines), "$without / ${fresh.lines}")
        }

    @Test
    fun refusedRestrictExitsOneWithoutTheServerDetailAndPrintsNoCareLine() =
        runTest {
            val inner = FakeGuestCareGateway()
            val care =
                object : GuestCareGateway by inner {
                    override suspend fun restrict(
                        guestId: String,
                        reason: String,
                    ): Unit = throw ApiError.Problem(403, null, ECHO, emptyList())
                }
            assertEquals(1, execute { context(care) })
            val text = lines.joinToString("\n")
            assertFalse("52998224725" in text, text)
            assertTrue(lines.none { it.startsWith("hóspede na lista de restrição") }, text)
            assertFalse(lines.any { it.startsWith("Concluído") }, text)
            assertTrue(lines.any { "HTTP 403" in it }, text)
        }

    @Test
    fun refusedAttachmentListingExitsZeroWithTheFixedWarningAndNoAttachmentLine() =
        runTest {
            val inner = FakeGuestCareGateway()
            val care =
                object : GuestCareGateway by inner {
                    override suspend fun attachmentCount(guestId: String): Int =
                        throw ApiError.Problem(403, null, ECHO, emptyList())
                }
            assertEquals(0, execute { context(care) })
            val text = lines.joinToString("\n")
            assertFalse("52998224725" in text, text)
            assertTrue(lines.none { it.startsWith("anexo de hóspede") }, text)
            val restricted = lines.indexOf("hóspede na lista de restrição: criado")
            val warning =
                lines.indexOf(
                    "aviso: o anexo do hóspede restrito não foi conferido (sem permissão ou listagem recusada).",
                )
            assertTrue(restricted >= 0 && warning > restricted, text)
            assertEquals(0, inner.attachCalls)
            assertEquals("Concluído em 1,0 s.", lines.last())
        }

    @Test
    fun secondRunPrintsOnlyKeptForTheCareLinesAndSendsNothingAgain() =
        runTest {
            val care = FakeGuestCareGateway()
            assertEquals(0, execute { context(care) })
            lines.clear()
            assertEquals(0, execute { context(care) })
            assertTrue("hóspede para anonimizar: já existia" in lines, lines.toString())
            assertTrue("hóspede na lista de restrição: já existia" in lines, lines.toString())
            assertTrue("anexo de hóspede: já existia" in lines, lines.toString())
            assertEquals(1, care.restrictCalls)
            assertEquals(1, care.attachCalls)
            assertEquals(GuestCareCatalog.build().restricted.cpf in care.guests, true)
        }
}
