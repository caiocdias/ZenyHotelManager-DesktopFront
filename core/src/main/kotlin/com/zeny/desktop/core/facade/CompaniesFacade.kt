package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.sdk.client.GuestsApi
import com.zeny.desktop.sdk.model.CompanyRequest
import com.zeny.desktop.sdk.model.CompanyResponse
import com.zeny.desktop.sdk.model.GuestAddressDto
import de.quati.kotlin.util.Option
import kotlin.uuid.Uuid

private const val DEFAULT_PAGE_SIZE = 50

/** O contrato só aceita o filtro `name` com 2 a 200 caracteres. */
private const val MIN_NAME_LENGTH = 2
private const val MAX_NAME_LENGTH = 200

private val CNPJ_FORMAT = Regex("""^[0-9A-Z]{12}\d{2}$""")
private val CNPJ_PUNCTUATION = Regex("""[.\-/\s]""")
private const val MAX_CREDIT_LIMIT_SCALE = 2

/**
 * Os campos que a tela edita. Texto em branco vira `null` explícito no corpo; o `cnpj` vai sem pontuação e em
 * maiúsculas; o [creditLimit] (reais) é convertido para o decimal do contrato. É dado de contato: o `toString` não
 * mostra nada.
 */
data class CompanyEdit(
    val legalName: String,
    val tradeName: String?,
    val cnpj: String,
    val stateRegistration: String?,
    val municipalRegistration: String?,
    val email: String?,
    val billingEmail: String?,
    val phone: String?,
    val contactName: String?,
    val creditLimit: Money?,
) {
    override fun toString(): String = "CompanyEdit(***)"
}

/** A empresa com o `ETag` da resposta, que a edição devolve no `If-Match`. O `toString` não mostra a empresa. */
data class CompanyVersion(
    val company: CompanyResponse,
    val etag: String,
) {
    override fun toString(): String = "CompanyVersion(***)"
}

/**
 * A empresa como a tela a escolhe: o id e o nome (o fantasia ou, sem ele, a razão social). O CNPJ não é guardado.
 * [active] é a situação lida. O `toString` não mostra o nome (a razão social de um MEI é nome de pessoa).
 */
data class CompanyChoice(
    val id: String,
    val name: String,
    val active: Boolean = true,
) {
    override fun toString(): String = "CompanyChoice(id=$id, active=$active)"
}

/** As empresas (`guests.companies.read` e `guests.companies.manage`): leitura, cadastro, edição e situação. */
@Suppress("TooManyFunctions") // uma função por operação de empresa, mais os auxiliares de conversão
class CompaniesFacade internal constructor(
    private val guests: GuestsApi,
    private val executor: ApiExecutor,
) {
    /** Uma página das empresas ativas; `name` com menos de 2 caracteres não vai (lista sem filtro). */
    suspend fun activeCompanyPage(
        name: String?,
        cursor: String?,
        limit: Int = DEFAULT_PAGE_SIZE,
    ): Page<CompanyChoice> {
        val filter = nameFilter(name)
        val page =
            executor
                .execute {
                    guests.listCompanies(
                        name = filter,
                        active = true,
                        cursor = cursor,
                        limit = limit,
                        block = it.headers,
                    )
                }.value
        return Page(page.items.map { it.toChoice() }, nextOf(page.nextCursor))
    }

    /** A empresa pelo id (`getCompany`), ativa ou não; um id que não é UUID lança [LocalValidationException]. */
    suspend fun company(companyId: String): CompanyChoice =
        executor.execute { guests.getCompany(companyUuid(companyId), it.headers) }.value.toChoice()

    /**
     * Uma página da busca: `name` só com 2 caracteres ou mais (aparado, até 200), `cnpj` sem pontuação e em
     * maiúsculas, `active` `true`, `false` ou ausente (todas).
     */
    suspend fun search(
        name: String?,
        cnpj: String?,
        active: Boolean?,
        cursor: String?,
    ): Page<CompanyResponse> {
        val nameFilter = nameFilter(name)
        val cnpjFilter = cnpj?.let(::normalizeCnpj)?.takeIf { it.isNotEmpty() }
        val page =
            executor
                .execute {
                    guests.listCompanies(
                        name = nameFilter,
                        cnpj = cnpjFilter,
                        active = active,
                        cursor = cursor,
                        limit = DEFAULT_PAGE_SIZE,
                        block = it.headers,
                    )
                }.value
        return Page(page.items, nextOf(page.nextCursor))
    }

    /** A empresa com o `ETag` da resposta; sem `ETag`, `IncompatibleResponse`. */
    suspend fun profile(companyId: String): CompanyVersion {
        val id = companyUuid(companyId)
        return executor.execute { guests.getCompany(id, it.headers) }.toVersion()
    }

    /** Cadastra a empresa (sem `Idempotency-Key`, o contrato não a declara); o endereço vai `null`. */
    suspend fun create(edit: CompanyEdit): CompanyVersion {
        val request = edit.toRequest(Option.Some(null))
        return executor.execute { guests.createCompany(request, it.headers) }.toVersion()
    }

    /** Troca os dados com o `ETag` de [current] no `If-Match`; o endereço lido é reenviado sem mudança. */
    suspend fun update(
        current: CompanyVersion,
        edit: CompanyEdit,
    ): CompanyVersion {
        refuseUnless(current.etag.isNotBlank(), "versão da empresa sem ETag")
        val read = current.company
        val request = edit.toRequest(Option.Some((read.address as? Option.Some)?.value))
        return executor.execute { guests.updateCompany(read.id, current.etag, request, it.headers) }.toVersion()
    }

    /** Desativa a empresa (sem corpo, sem `If-Match` nem `Idempotency-Key`); devolve a versão nova. */
    suspend fun deactivate(companyId: String): CompanyVersion {
        val id = companyUuid(companyId)
        return executor.execute { guests.deactivateCompany(id, it.headers) }.toVersion()
    }

    /** Reativa a empresa (sem corpo, sem `If-Match` nem `Idempotency-Key`); devolve a versão nova. */
    suspend fun reactivate(companyId: String): CompanyVersion {
        val id = companyUuid(companyId)
        return executor.execute { guests.reactivateCompany(id, it.headers) }.toVersion()
    }

    private fun nameFilter(name: String?): String? =
        name?.trim()?.take(MAX_NAME_LENGTH)?.takeIf { it.length >= MIN_NAME_LENGTH }

    private fun nextOf(cursor: Option<String?>): String? = (cursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }

    private fun companyUuid(id: String): Uuid =
        Uuid.parseOrNull(id) ?: throw LocalValidationException("id de empresa inválido")

    private fun normalizeCnpj(text: String): String = text.replace(CNPJ_PUNCTUATION, "").uppercase()

    private fun refuseUnless(
        valid: Boolean,
        message: String,
    ) {
        if (!valid) throw LocalValidationException(message)
    }

    private fun Money.isValidLimit(): Boolean =
        amount.signum() >= 0 && amount.stripTrailingZeros().scale() <= MAX_CREDIT_LIMIT_SCALE

    /** Sem zeros à direita e sem notação científica (`1500.500` vai como `1500.5`, `1E+3` como `1000`). */
    private fun Money.toContractDecimal(): String {
        val plain = amount.stripTrailingZeros()
        return plain.setScale(maxOf(plain.scale(), 0)).toPlainString()
    }

    private fun String?.blankToNull(): String? = this?.takeIf { it.isNotBlank() }

    private fun CompanyEdit.toRequest(address: Option<GuestAddressDto?>): CompanyRequest {
        refuseUnless(legalName.isNotBlank(), "razão social em branco")
        val digits = normalizeCnpj(cnpj)
        refuseUnless(CNPJ_FORMAT.matches(digits), "CNPJ fora do formato")
        val limit = creditLimit
        refuseUnless(limit == null || limit.isValidLimit(), "limite de crédito fora das regras")
        return CompanyRequest(
            address = address,
            billingEmail = Option.Some(billingEmail.blankToNull()),
            cnpj = digits,
            contactName = Option.Some(contactName.blankToNull()),
            creditLimit = Option.Some(limit?.toContractDecimal()),
            email = Option.Some(email.blankToNull()),
            legalName = legalName.trim(),
            municipalRegistration = Option.Some(municipalRegistration.blankToNull()),
            phone = Option.Some(phone.blankToNull()),
            stateRegistration = Option.Some(stateRegistration.blankToNull()),
            tradeName = Option.Some(tradeName.blankToNull()),
        )
    }

    private fun ApiResponse<CompanyResponse>.toVersion(): CompanyVersion {
        val etag =
            etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return CompanyVersion(value, etag)
    }

    private fun CompanyResponse.toChoice(): CompanyChoice {
        val trade = (tradeName as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return CompanyChoice(id.toString(), trade ?: legalName, active)
    }
}
