package com.zeny.desktop.seed.payments

/** O que o seed fez com o provedor de pagamento. */
enum class ProviderSeedResult { ENABLED, SKIPPED }

/** Porta do provedor de pagamento do seed; a recusa do servidor sobe como `ApiError`. */
interface PaymentProviderGateway {
    /** Grava a credencial, o ambiente de homologação e liga o provedor `code`. */
    suspend fun configure(
        code: String,
        clientId: String,
        clientSecret: String,
    ): ProviderSeedResult
}
