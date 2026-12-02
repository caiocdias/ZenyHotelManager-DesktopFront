package com.zeny.desktop.seed.payments

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private class FakeCardTokenGateway : CardTokenGateway {
    var reservation: CardTokenReservation? = CardTokenReservation("res-1", "CONFIRMED")
    var active = false
    var failure: ApiError? = null
    val asked = mutableListOf<String>()
    val registered = mutableListOf<Pair<String, CardTokenInput>>()

    override suspend fun findReservation(externalId: String): CardTokenReservation? {
        asked += externalId
        return reservation
    }

    override suspend fun hasActiveToken(reservationId: String): Boolean = active

    override suspend fun register(
        reservationId: String,
        card: CardTokenInput,
    ) {
        registered += reservationId to card
        failure?.let { throw it }
    }
}

class CardTokenSeederTest {
    private val gateway = FakeCardTokenGateway()
    private val report = SeedReport()

    private suspend fun seed(result: ProviderSeedResult = ProviderSeedResult.ENABLED) =
        CardTokenSeeder(gateway, report).seed(result)

    @Test
    fun registersOneFictitiousVisaOnTheDemoReservation() =
        runTest {
            seed()
            assertEquals(listOf(CardTokenSeeder.RESERVATION_EXTERNAL_ID), gateway.asked)
            val (reservation, card) = gateway.registered.single()
            assertEquals("res-1", reservation)
            assertEquals("VISA", card.brand)
            assertEquals("4242", card.last4)
            assertEquals(12, card.expiryMonth)
            assertEquals(2030, card.expiryYear)
            assertTrue(Regex("[A-Za-z ]+").matches(card.holderName), card.holderName)
            assertTrue(Regex("[A-Za-z0-9_.:-]{8,255}").matches(card.token))
            assertFalse(Regex("[0-9]{13,}").containsMatchIn(card.token))
            assertEquals(listOf("token de cartão de garantia: criado"), report.lines())
        }

    @Test
    fun eachRunGeneratesAnotherToken() =
        runTest {
            seed()
            seed()
            assertNotEquals(gateway.registered[0].second.token, gateway.registered[1].second.token)
        }

    @Test
    fun skippedProviderSkipsWithoutTouchingTheServer() =
        runTest {
            seed(ProviderSeedResult.SKIPPED)
            assertTrue(gateway.registered.isEmpty())
            assertEquals(listOf("token de cartão de garantia: pulado"), report.lines())
        }

    @Test
    fun providerNotConfiguredRefusalIsSkipped() =
        runTest {
            gateway.failure = ApiError.Problem(422, "PAYMENT_CARD_PROVIDER_NOT_CONFIGURED", null, emptyList())
            seed()
            assertEquals(listOf("token de cartão de garantia: pulado"), report.lines())
        }

    @Test
    fun otherErrorsFailTheSeed() =
        runTest {
            gateway.failure = ApiError.Problem(500, "ERRO", null, emptyList())
            assertFailsWith<ApiError.Problem> { seed() }
            gateway.failure = ApiError.Problem(422, "OUTRO_CODIGO", null, emptyList())
            assertFailsWith<ApiError.Problem> { seed() }
        }

    @Test
    fun existingActiveTokenIsKept() =
        runTest {
            gateway.active = true
            seed()
            assertTrue(gateway.registered.isEmpty())
            assertEquals(listOf("token de cartão de garantia: já existia"), report.lines())
        }

    @Test
    fun missingOrNotConfirmedReservationIsSkipped() =
        runTest {
            gateway.reservation = null
            seed()
            gateway.reservation = CardTokenReservation("res-1", "CANCELLED")
            seed()
            assertTrue(gateway.registered.isEmpty())
            assertEquals(listOf("token de cartão de garantia: pulado"), report.lines())
        }

    @Test
    fun inputToStringHidesHolderAndToken() {
        val card = CardTokenInput("VISA", "4242", 12, 2030, "Titular Demo", "tok_segredo_1234")
        assertFalse("Titular Demo" in card.toString())
        assertFalse("tok_segredo_1234" in card.toString())
    }
}
