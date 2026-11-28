package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.CancellationPolicyInput
import com.zeny.desktop.core.facade.GuaranteePolicyInput
import com.zeny.desktop.core.facade.PackageInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.CancellationPolicyResponse
import com.zeny.desktop.sdk.model.GuaranteePolicyResponse
import com.zeny.desktop.sdk.model.PackageResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse

/**
 * O que as abas "Cancelamento", "Garantia" e "Pacotes" da seção "Tarifas" usam do servidor. As listas vêm inteiras
 * (ativos e inativos); cada leitura, criação e alteração traz o `ETag`, que a alteração devolve no `If-Match`;
 * desativar e reativar devolvem o novo estado. Os erros vêm como `ApiError`.
 */
@Suppress("TooManyFunctions") // seis operações por cadastro
interface RateCatalogSource {
    suspend fun cancellationPolicies(): List<CancellationPolicyResponse>

    suspend fun cancellationPolicy(id: String): RegistryVersion<CancellationPolicyResponse>

    suspend fun createCancellationPolicy(input: CancellationPolicyInput): RegistryVersion<CancellationPolicyResponse>

    suspend fun updateCancellationPolicy(
        id: String,
        etag: String,
        input: CancellationPolicyInput,
    ): RegistryVersion<CancellationPolicyResponse>

    suspend fun deactivateCancellationPolicy(id: String): CancellationPolicyResponse

    suspend fun reactivateCancellationPolicy(id: String): CancellationPolicyResponse

    suspend fun guaranteePolicies(): List<GuaranteePolicyResponse>

    suspend fun guaranteePolicy(id: String): RegistryVersion<GuaranteePolicyResponse>

    suspend fun createGuaranteePolicy(input: GuaranteePolicyInput): RegistryVersion<GuaranteePolicyResponse>

    suspend fun updateGuaranteePolicy(
        id: String,
        etag: String,
        input: GuaranteePolicyInput,
    ): RegistryVersion<GuaranteePolicyResponse>

    suspend fun deactivateGuaranteePolicy(id: String): GuaranteePolicyResponse

    suspend fun reactivateGuaranteePolicy(id: String): GuaranteePolicyResponse

    suspend fun packages(): List<PackageResponse>

    suspend fun packageVersion(id: String): RegistryVersion<PackageResponse>

    suspend fun createPackage(input: PackageInput): RegistryVersion<PackageResponse>

    suspend fun updatePackage(
        id: String,
        etag: String,
        input: PackageInput,
    ): RegistryVersion<PackageResponse>

    suspend fun deactivatePackage(id: String): PackageResponse

    suspend fun reactivatePackage(id: String): PackageResponse

    /** Os códigos de lançamento para o formulário do pacote (a tela só oferece os `CHARGE` ativos). */
    suspend fun transactionCodes(activeOnly: Boolean): List<TransactionCodeResponse>
}
