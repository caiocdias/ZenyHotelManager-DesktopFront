package com.zeny.desktop.seed.sdk

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.facade.PaymentEnvironment
import com.zeny.desktop.core.facade.PaymentProviderUpdate
import com.zeny.desktop.seed.payments.PaymentProviderGateway
import com.zeny.desktop.seed.payments.ProviderSeedResult

/**
 * O provedor de pagamento sobre `core.paymentProviders`: lê a configuração (o `ETag`) e grava com `If-Match`, em
 * homologação e ligado. Não captura erro: o seeder decide o que o `404` significa.
 */
class SdkPaymentProviderGateway(
    private val core: ZenyCore,
) : PaymentProviderGateway {
    override suspend fun configure(
        code: String,
        clientId: String,
        clientSecret: String,
    ): ProviderSeedResult {
        val current = core.paymentProviders.settings(code)
        val update = PaymentProviderUpdate(true, PaymentEnvironment.HOMOLOGATION, clientId, clientSecret)
        core.paymentProviders.updateSettings(code, update, current.etag)
        return ProviderSeedResult.ENABLED
    }
}
