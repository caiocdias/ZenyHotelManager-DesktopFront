package com.zeny.desktop.seed.payments

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.CardTokenResult
import com.zeny.desktop.seed.data.SeedReport
import java.security.SecureRandom

private const val UNPROCESSABLE = 422
private const val NOT_CONFIGURED_CODE = "PAYMENT_CARD_PROVIDER_NOT_CONFIGURED"
private const val CONFIRMED = "CONFIRMED"
private const val TOKEN_LENGTH = 32
private const val LETTER_EVERY = 4
private const val LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
private const val DIGITS = "0123456789"

/**
 * Registra um token de cartão fictício na reserva futura confirmada de demonstração, depois de ligar o `FAKE_PSP`.
 * O token muda a cada execução e vive só em memória; nem ele nem o titular saem no relatório. Provedor pulado, a
 * recusa `422 PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`, a reserva ausente ou não confirmada: pula e segue. Reserva que já
 * tem token ativo não ganha outro. Outro erro sobe.
 */
class CardTokenSeeder(
    private val gateway: CardTokenGateway,
    private val report: SeedReport,
    private val random: SecureRandom = SecureRandom(),
) {
    suspend fun seed(provider: ProviderSeedResult) {
        val reservation =
            if (provider == ProviderSeedResult.ENABLED) {
                gateway.findReservation(RESERVATION_EXTERNAL_ID)?.takeIf { it.status == CONFIRMED }
            } else {
                null
            }
        if (reservation == null) {
            report.cardToken(CardTokenResult.SKIPPED)
        } else if (gateway.hasActiveToken(reservation.id)) {
            report.cardToken(CardTokenResult.KEPT)
        } else {
            report.cardToken(register(reservation.id))
        }
    }

    private suspend fun register(reservationId: String): CardTokenResult =
        try {
            gateway.register(reservationId, DEMO_CARD.copy(token = newToken()))
            CardTokenResult.CREATED
        } catch (e: ApiError.Problem) {
            if (e.status == UNPROCESSABLE && e.code == NOT_CONFIGURED_CODE) CardTokenResult.SKIPPED else throw e
        }

    /** Letras e dígitos, com uma letra a cada 4 posições: nunca uma sequência de 13 ou mais dígitos. */
    private fun newToken(): String =
        "tok_" +
            String(
                CharArray(TOKEN_LENGTH) { i ->
                    val alphabet = if (i % LETTER_EVERY == LETTER_EVERY - 1) LETTERS else LETTERS + DIGITS
                    alphabet[random.nextInt(alphabet.length)]
                },
            )

    companion object {
        /** O `externalId` da reserva futura confirmada do token de demonstração (a primeira do `FutureSeeder`). */
        const val RESERVATION_EXTERNAL_ID = "DEMO-FUT-F1"

        /** Bandeira, 4 últimos e validade do cartão fictício; o titular só tem letras e espaços. */
        private val DEMO_CARD = CardTokenInput("VISA", "4242", 12, 2030, "Titular Demonstracao", "")
    }
}
