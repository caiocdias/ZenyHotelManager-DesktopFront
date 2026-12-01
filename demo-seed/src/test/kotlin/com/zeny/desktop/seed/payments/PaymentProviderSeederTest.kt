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

private class FakePaymentProviderGateway : PaymentProviderGateway {
    val calls = mutableListOf<Triple<String, String, String>>()
    var failure: ApiError? = null

    override suspend fun configure(
        code: String,
        clientId: String,
        clientSecret: String,
    ): ProviderSeedResult {
        calls += Triple(code, clientId, clientSecret)
        failure?.let { throw it }
        return ProviderSeedResult.ENABLED
    }
}

class PaymentProviderSeederTest {
    private val gateway = FakePaymentProviderGateway()

    @Test
    fun enablesFakePspWithGeneratedCredential() =
        runTest {
            val report = SeedReport()
            PaymentProviderSeeder(gateway, report).seed()
            val (code, clientId, secret) = gateway.calls.single()
            assertEquals("FAKE_PSP", code)
            assertTrue(Regex("zeny-demo-[0-9a-f]{8}").matches(clientId), clientId)
            assertEquals(43, secret.length) // 32 bytes em Base64 URL-safe, sem preenchimento
            assertEquals(listOf("FAKE_PSP ligado (homologação)"), report.lines())
        }

    @Test
    fun reportNeverShowsCredential() =
        runTest {
            val report = SeedReport()
            PaymentProviderSeeder(gateway, report).seed()
            val (_, clientId, secret) = gateway.calls.single()
            val text = report.lines().joinToString("\n") + report.toString()
            assertFalse(text.contains(secret))
            assertFalse(text.contains(clientId))
        }

    @Test
    fun eachRunGeneratesAnotherCredential() =
        runTest {
            PaymentProviderSeeder(gateway, SeedReport()).seed()
            PaymentProviderSeeder(gateway, SeedReport()).seed()
            assertNotEquals(gateway.calls[0].third, gateway.calls[1].third)
            assertNotEquals(gateway.calls[0].second, gateway.calls[1].second)
        }

    @Test
    fun providerNotFoundIsSkipped() =
        runTest {
            gateway.failure = ApiError.Problem(404, "PAYMENT_PROVIDER_NOT_FOUND", null, emptyList())
            val report = SeedReport()
            PaymentProviderSeeder(gateway, report).seed()
            assertEquals(listOf("provedor falso indisponível no servidor: pulado"), report.lines())
        }

    @Test
    fun otherErrorsFailTheSeed() =
        runTest {
            gateway.failure = ApiError.Problem(500, "ERRO", null, emptyList())
            assertFailsWith<ApiError.Problem> { PaymentProviderSeeder(gateway, SeedReport()).seed() }
            gateway.failure = ApiError.Problem(404, "OUTRO_CODIGO", null, emptyList())
            assertFailsWith<ApiError.Problem> { PaymentProviderSeeder(gateway, SeedReport()).seed() }
        }
}
