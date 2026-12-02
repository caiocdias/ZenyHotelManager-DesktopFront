package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.facade.CardTokenStatuses
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.seed.cli.ParseResult
import com.zeny.desktop.seed.cli.SeedArgs
import com.zeny.desktop.seed.cli.SeedConfig
import com.zeny.desktop.seed.payments.CardTokenInput
import com.zeny.desktop.seed.payments.CardTokenSeeder
import com.zeny.desktop.seed.people.SignIn
import com.zeny.desktop.seed.people.shutDown
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val TAG = "LiveCardTokenCheck"
private const val RECEPTIONIST = "recepcao"
private const val TOKEN_LENGTH = 32
private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"

/**
 * Verificação ao vivo dos cartões de garantia da reserva (M8 E05) contra o `zeny-front` semeado com o seed novo, pela
 * Recepcionista: a reserva semeada (`DEMO-FUT-F1`) tem um token `ACTIVE` (`VISA`, `4242`, `12/2030`, com titular); um
 * token extra, registrado pela porta do seed, é removido pelo `core` e fica `REMOVED` sem titular, com o semeado
 * ainda `ACTIVE`. Nada do titular nem do token vai para a saída.
 *
 * Só roda com `ZENY_LIVE_CARD_TOKEN=1` e as variáveis `ZENY_SEED_*` no ambiente (sem o opt-in, pula). Comando, só num
 * subshell: `(set -a; . <.server/seed-secrets.env>; . <.server/live-secrets.env>; set +a; ZENY_LIVE_CARD_TOKEN=1
 * timeout 900 ./gradlew :demo-seed:test --tests '*LiveCardTokenCheck*' --rerun)`
 */
class LiveCardTokenCheck {
    private fun config(): SeedConfig {
        assumeTrue(System.getenv("ZENY_LIVE_CARD_TOKEN") == "1" && System.getenv("ZENY_SEED_SERVER") != null)
        val parsed = SeedArgs.parse(emptyList(), System.getenv())
        assertTrue(parsed is ParseResult.Ok, "variáveis ZENY_SEED_* incompletas")
        return parsed.config
    }

    private fun randomToken(): String = String(CharArray(TOKEN_LENGTH) { ALPHABET[Random.nextInt(ALPHABET.length)] })

    @Test
    fun theSeededCardIsActiveAndAnExtraOneIsRemovedWithoutTouchingIt() {
        val config = config()
        runBlocking {
            val session = SdkSessionFactory(config.server).open()
            try {
                assertEquals(SignIn.Active, session.signIn(RECEPTIONIST, config.receptionistPassword))
                val seed = session.seed
                val gateway = SdkCardTokenGateway(seed)
                val reservation =
                    assertNotNull(
                        gateway.findReservation(CardTokenSeeder.RESERVATION_EXTERNAL_ID),
                        "NEED_SEED: sem a reserva ${CardTokenSeeder.RESERVATION_EXTERNAL_ID}; rode o demo-seed",
                    )
                val reservations = seed.core.reservations

                val seeded = reservations.cardTokens(reservation.id).filter { it.status == CardTokenStatuses.ACTIVE }
                assertEquals(1, seeded.size, "NEED_SEED: esperava 1 token ativo semeado, achei ${seeded.size}")
                val demo = seeded.single()
                assertEquals("VISA", demo.brand)
                assertEquals("4242", demo.last4)
                assertEquals(12, demo.expiryMonth)
                assertEquals(2030, demo.expiryYear)
                assertNotNull(demo.holderName, "o token ativo devia trazer o titular")
                println("$TAG: token semeado ACTIVE ${demo.brand} ${demo.last4} ${demo.expiryMonth}/${demo.expiryYear}")

                val extraCard = CardTokenInput("MASTERCARD", "5100", 6, 2031, "Titular Extra", randomToken())
                gateway.register(reservation.id, extraCard)
                val extra =
                    reservations
                        .cardTokens(reservation.id)
                        .single { it.status == CardTokenStatuses.ACTIVE && it.last4 == "5100" }
                println("$TAG: token extra registrado ACTIVE ${extra.brand} ${extra.last4}")

                val removed = reservations.removeCardToken(reservation.id, extra.id, Intent())
                assertEquals(CardTokenStatuses.REMOVED, removed.status)
                assertNull(removed.holderName)

                val after = reservations.cardTokens(reservation.id)
                val extraAfter = after.single { it.id == extra.id }
                assertEquals(CardTokenStatuses.REMOVED, extraAfter.status)
                assertNull(extraAfter.holderName, "o titular some depois da remoção")
                assertEquals(CardTokenStatuses.ACTIVE, after.single { it.id == demo.id }.status)
                println("$TAG: token extra REMOVED sem titular; o semeado seguiu ACTIVE")
            } finally {
                session.shutDown()
            }
        }
    }
}
