package com.zeny.desktop.seed.payments

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.data.SeedReport
import java.security.SecureRandom
import java.util.Base64

private const val FAKE_PSP = "FAKE_PSP"
private const val NOT_FOUND = 404
private const val NOT_FOUND_CODE = "PAYMENT_PROVIDER_NOT_FOUND"
private const val SECRET_BYTES = 32
private const val ID_BYTES = 4

/**
 * Liga o `FAKE_PSP` como o Administrador semeado, com uma credencial fictícia nova a cada execução, só em memória.
 * Servidor sem o provedor (`404 PAYMENT_PROVIDER_NOT_FOUND`): pula e segue. Outro erro sobe.
 */
class PaymentProviderSeeder(
    private val gateway: PaymentProviderGateway,
    private val report: SeedReport,
    private val random: SecureRandom = SecureRandom(),
) {
    suspend fun seed(): ProviderSeedResult {
        val clientId = "zeny-demo-" + randomBytes(ID_BYTES).toHexString()
        val clientSecret = Secret(Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(SECRET_BYTES)))
        val result =
            try {
                gateway.configure(FAKE_PSP, clientId, clientSecret.value)
            } catch (e: ApiError.Problem) {
                if (e.status == NOT_FOUND && e.code == NOT_FOUND_CODE) ProviderSeedResult.SKIPPED else throw e
            }
        report.paymentProvider(enabled = result == ProviderSeedResult.ENABLED)
        return result
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)
}
