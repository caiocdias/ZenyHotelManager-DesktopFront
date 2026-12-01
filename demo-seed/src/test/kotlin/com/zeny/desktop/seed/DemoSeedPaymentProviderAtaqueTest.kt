package com.zeny.desktop.seed

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.booking.FakeBookingGateway
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.config.ConfigSeeder
import com.zeny.desktop.seed.config.FakeConfigGateway
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.SeedReport
import com.zeny.desktop.seed.frontdesk.FakeTraces
import com.zeny.desktop.seed.payments.PaymentProviderGateway
import com.zeny.desktop.seed.payments.ProviderSeedResult
import com.zeny.desktop.seed.people.FakeIam
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ataque ao segredo do `FAKE_PSP`: nada do `clientSecret` nem do `clientId` sai na saída inteira do `DemoSeed.run`. */
class DemoSeedPaymentProviderAtaqueTest {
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

    private class Capturing(
        private val behavior: (String, String) -> ProviderSeedResult,
    ) : PaymentProviderGateway {
        var secret = ""
        var clientId = ""

        override suspend fun configure(
            code: String,
            clientId: String,
            clientSecret: String,
        ): ProviderSeedResult {
            this.secret = clientSecret
            this.clientId = clientId
            return behavior(clientId, clientSecret)
        }
    }

    private fun context(provider: PaymentProviderGateway): AdminContext {
        val s = iam.open()
        kotlinx.coroutines.runBlocking { s.signIn("admin", Secret("Nova-Admin-12345")) }
        val seeded =
            kotlinx.coroutines.runBlocking { ConfigSeeder(FakeConfigGateway(), SeedReport()).seed(data, date) }
        val bookings = FakeBookingGateway(seeded, date)
        return AdminContext(s, { date }, FakeConfigGateway(), iam, bookings, FakeTraces(), iam).also {
            it.duplicates = bookings
            it.paymentProvider = provider
        }
    }

    /** Roda o seed e devolve (código, saída do `out`, stdout e stderr capturados juntos). */
    private suspend fun execute(provider: Capturing): Triple<Int, String, String> {
        val oldOut = System.out
        val oldErr = System.err
        val buffer = ByteArrayOutputStream()
        val stream = PrintStream(buffer, true, "UTF-8")
        System.setOut(stream)
        System.setErr(stream)
        val code =
            try {
                val ticks = mutableListOf(0L, 1_000_000_000L)
                DemoSeed.run(config, { context(provider) }, { ticks.removeFirst() }, { lines += it })
            } finally {
                System.setOut(oldOut)
                System.setErr(oldErr)
            }
        return Triple(code, lines.joinToString("\n"), buffer.toString("UTF-8"))
    }

    private fun assertNoCredential(
        provider: Capturing,
        vararg texts: String,
    ) {
        assertTrue(provider.secret.length >= 32, "o segredo foi gerado")
        texts.forEach {
            assertFalse(provider.secret in it, "segredo na saída: $it")
            assertFalse(provider.clientId in it, "clientId na saída: $it")
            assertFalse("Bearer" in it, it)
        }
    }

    @Test
    fun successfulRunPrintsNoCredentialToOutOrStdStreams() =
        runTest {
            val provider = Capturing { _, _ -> ProviderSeedResult.ENABLED }
            val (code, out, std) = execute(provider)
            assertEquals(0, code, out)
            assertTrue("FAKE_PSP ligado (homologação)" in out, out)
            assertNoCredential(provider, out, std)
        }

    @Test
    fun serverRefusalEchoingTheSecretInTheDetailPrintsOnlyTheStatus() =
        runTest {
            val provider =
                Capturing { id, secret ->
                    throw ApiError.Problem(422, null, "credencial $id:$secret inválida", emptyList())
                }
            val (code, out, std) = execute(provider)
            assertEquals(1, code, out)
            assertTrue("HTTP 422" in out, out)
            assertNoCredential(provider, out, std)
        }

    @Test
    fun unexpectedFailureWhoseMessageHasTheSecretPrintsOnlyTheClassName() =
        runTest {
            val provider = Capturing { id, secret -> error("falhou com $id e $secret") }
            val (code, out, std) = execute(provider)
            assertEquals(1, code, out)
            assertTrue("Falha inesperada" in out, out)
            assertNoCredential(provider, out, std)
        }
}
