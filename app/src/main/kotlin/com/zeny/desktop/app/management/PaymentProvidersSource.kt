package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.IssuedWebhookSecret
import com.zeny.desktop.core.facade.PaymentProviderRequest
import com.zeny.desktop.core.facade.PaymentProviderRequestPage
import com.zeny.desktop.core.facade.PaymentProviderSettings
import com.zeny.desktop.core.facade.PaymentProviderStatus
import com.zeny.desktop.core.facade.PaymentProviderUpdate
import com.zeny.desktop.core.facade.PaymentRequestStatus
import com.zeny.desktop.core.facade.RegistryVersion
import java.time.ZoneId

/** A permissão de configurar o provedor (a aba "Configuração"). */
internal const val PAYMENTS_SETTINGS_MANAGE = "payments.settings.manage"

/** A permissão de ver o status do provedor e dos pedidos a ele, com `retry` e `dismiss`. */
internal const val PAYMENTS_INTEGRATION_MANAGE = "payments.integration.manage"

/**
 * O que a seção "Pagamentos" da "Gestão" usa do servidor: a configuração do provedor (com `ETag`), o status, os
 * pedidos ao provedor (os das intenções e, à parte, os das pré-autorizações) e o fuso do hotel. Os erros vêm como
 * `ApiError`. O segredo do webhook de [generateWebhookSecret] só existe na resposta: quem o recebe não o guarda além
 * do diálogo.
 */
@Suppress("TooManyFunctions") // uma função por operação que as abas da seção usam
interface PaymentProvidersSource {
    suspend fun settings(code: String): RegistryVersion<PaymentProviderSettings>

    suspend fun updateSettings(
        code: String,
        update: PaymentProviderUpdate,
        ifMatch: String,
    ): RegistryVersion<PaymentProviderSettings>

    suspend fun clearCredentials(
        code: String,
        ifMatch: String,
    ): RegistryVersion<PaymentProviderSettings>

    suspend fun generateWebhookSecret(
        code: String,
        ifMatch: String,
    ): IssuedWebhookSecret

    suspend fun status(code: String): PaymentProviderStatus

    suspend fun requests(
        status: PaymentRequestStatus?,
        cursor: String?,
    ): PaymentProviderRequestPage

    suspend fun retryRequest(id: String): PaymentProviderRequest

    suspend fun dismissRequest(id: String): PaymentProviderRequest

    suspend fun authorizationRequests(
        status: PaymentRequestStatus?,
        cursor: String?,
    ): PaymentProviderRequestPage

    suspend fun retryAuthorizationRequest(id: String): PaymentProviderRequest

    suspend fun dismissAuthorizationRequest(id: String): PaymentProviderRequest

    suspend fun hotelZone(): ZoneId?
}
