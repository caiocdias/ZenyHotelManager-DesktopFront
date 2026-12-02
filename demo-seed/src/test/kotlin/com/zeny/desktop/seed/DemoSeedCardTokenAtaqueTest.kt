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
import com.zeny.desktop.seed.payments.CardTokenGateway
import com.zeny.desktop.seed.payments.CardTokenInput
import com.zeny.desktop.seed.payments.CardTokenReservation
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

/** Ataque: nem o token fictício nem o titular saem na saída inteira do `DemoSeed.run`, nem no `stdout` e `stderr`. */
class DemoSeedCardTokenAtaqueTest {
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

    private class Provider(
        private val result: ProviderSeedResult,
    ) : PaymentProviderGateway {
        override suspend fun configure(
            code: String,
            clientId: String,
            clientSecret: String,
        ): ProviderSeedResult = result
    }

    private class Capturing(
        private val behavior: (CardTokenInput) -> Unit = {},
    ) : CardTokenGateway {
        var card: CardTokenInput? = null

        override suspend fun findReservation(externalId: String) = CardTokenReservation("res-1", "CONFIRMED")

        override suspend fun hasActiveToken(reservationId: String) = false

        override suspend fun register(
            reservationId: String,
            card: CardTokenInput,
        ) {
            this.card = card
            behavior(card)
        }
    }

    private fun context(
        provider: PaymentProviderGateway,
        tokens: CardTokenGateway,
    ): AdminContext {
        val s = iam.open()
        kotlinx.coroutines.runBlocking { s.signIn("admin", Secret("Nova-Admin-12345")) }
        val seeded =
            kotlinx.coroutines.runBlocking { ConfigSeeder(FakeConfigGateway(), SeedReport()).seed(data, date) }
        val bookings = FakeBookingGateway(seeded, date)
        return AdminContext(s, { date }, FakeConfigGateway(), iam, bookings, FakeTraces(), iam).also {
            it.duplicates = bookings
            it.paymentProvider = provider
            it.cardTokens = tokens
        }
    }

    private suspend fun execute(
        provider: PaymentProviderGateway,
        tokens: CardTokenGateway,
    ): Pair<Int, Pair<String, String>> {
        val oldOut = System.out
        val oldErr = System.err
        val buffer = ByteArrayOutputStream()
        val stream = PrintStream(buffer, true, "UTF-8")
        System.setOut(stream)
        System.setErr(stream)
        val code =
            try {
                val ticks = mutableListOf(0L, 1_000_000_000L)
                DemoSeed.run(config, { context(provider, tokens) }, { ticks.removeFirst() }, { lines += it })
            } finally {
                System.setOut(oldOut)
                System.setErr(oldErr)
            }
        return code to (lines.joinToString("\n") to buffer.toString("UTF-8"))
    }

    private fun assertNoCard(
        tokens: Capturing,
        vararg texts: String,
    ) {
        val card = checkNotNull(tokens.card) { "o token foi registrado" }
        texts.forEach {
            assertFalse(card.token in it, "token na saída: $it")
            assertFalse(card.holderName in it, "titular na saída: $it")
        }
    }

    @Test
    fun successfulRunPrintsNeitherTheTokenNorTheHolder() =
        runTest {
            val tokens = Capturing()
            val (code, texts) = execute(Provider(ProviderSeedResult.ENABLED), tokens)
            assertEquals(0, code, texts.first)
            assertTrue("token de cartão de garantia: criado" in texts.first, texts.first)
            assertNoCard(tokens, texts.first, texts.second)
        }

    @Test
    fun serverRefusalEchoingTheTokenPrintsOnlyTheStatus() =
        runTest {
            val tokens =
                Capturing {
                    throw ApiError.Problem(422, null, "inválido ${it.token} de ${it.holderName}", emptyList())
                }
            val (code, texts) = execute(Provider(ProviderSeedResult.ENABLED), tokens)
            assertEquals(1, code, texts.first)
            assertTrue("HTTP 422" in texts.first, texts.first)
            assertNoCard(tokens, texts.first, texts.second)
        }

    @Test
    fun unexpectedFailureWhoseMessageHasTheTokenPrintsOnlyTheClassName() =
        runTest {
            val tokens = Capturing { error("falhou com ${it.token} e ${it.holderName}") }
            val (code, texts) = execute(Provider(ProviderSeedResult.ENABLED), tokens)
            assertEquals(1, code, texts.first)
            assertTrue("Falha inesperada" in texts.first, texts.first)
            assertNoCard(tokens, texts.first, texts.second)
        }

    @Test
    fun skippedProviderRegistersNothingAndTheSeedSucceeds() =
        runTest {
            val tokens = Capturing()
            val (code, texts) = execute(Provider(ProviderSeedResult.SKIPPED), tokens)
            assertEquals(0, code, texts.first)
            assertEquals(null, tokens.card)
            assertTrue("token de cartão de garantia: pulado" in texts.first, texts.first)
        }
}
