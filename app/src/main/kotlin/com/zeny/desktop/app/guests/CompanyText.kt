package com.zeny.desktop.app.guests

import com.zeny.desktop.design.input.DocumentInput
import com.zeny.desktop.design.input.DocumentKind
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.CompanyResponse
import de.quati.kotlin.util.Option

private const val CNPJ_LENGTH = 14

/** Os textos da aba Empresas e a leitura do CNPJ digitado. */
internal object CompanyText {
    const val TAB_GUESTS = "Hóspedes"
    const val TAB_COMPANIES = "Empresas"
    const val NEW = "Nova empresa"
    const val EDIT = "Editar"
    const val DEACTIVATE = "Desativar"
    const val REACTIVATE = "Reativar"
    const val INACTIVE = "Desativada"
    const val FILTER_ACTIVE = "Ativas"
    const val FILTER_INACTIVE = "Desativadas"
    const val FILTER_ALL = "Todas"
    const val NO_RESULTS = "Nenhuma empresa encontrada."
    const val UNAVAILABLE = "Empresas indisponível nesta conexão."
    const val NEED_CNPJ = "Informe um CNPJ."
    const val BAD_CNPJ = "CNPJ inválido."
    const val NEED_LEGAL_NAME = "Informe a razão social."
    const val LIMIT_NEGATIVE = "O limite de crédito não pode ser negativo."
    const val DEACTIVATE_CONFIRM =
        "Desativar a empresa? Ela deixa de aparecer como pagadora e não pode ser vinculada a novos perfis."
    const val DEACTIVATED = "Empresa desativada."
    const val REACTIVATED = "Empresa reativada."
    const val STALE =
        "A empresa foi alterada por outra pessoa. Os dados foram recarregados; confira e salve de novo."
    const val STALE_NOT_RELOADED = "A empresa foi alterada por outra pessoa, e não foi possível recarregar os dados."
    const val CREATE_UNKNOWN = "Não foi possível confirmar o cadastro. Busque pelo CNPJ antes de cadastrar de novo."
    const val LIFECYCLE_UNKNOWN = "Não foi possível confirmar a alteração."

    fun tooLong(max: Int) = "Use até $max caracteres."

    /** O fantasia ou, sem ele, a razão social. */
    fun name(company: CompanyResponse): String =
        (company.tradeName as? Option.Some)?.value?.takeIf { it.isNotBlank() } ?: company.legalName

    /** O CNPJ com pontuação quando é numérico; o alfanumérico aparece como veio. */
    fun cnpj(raw: String): String =
        if (raw.length == CNPJ_LENGTH && raw.all { it in '0'..'9' }) DocumentInput.mask(raw) else raw

    /** Lê o CNPJ digitado: válido (sem pontuação, maiúsculo), vazio, ou o erro em texto de pessoa (um CPF não vale). */
    fun parseCnpj(text: String): InputResult<String> =
        when (val parsed = DocumentInput.parse(text)) {
            InputResult.Empty -> {
                InputResult.Empty
            }

            is InputResult.Invalid -> {
                InputResult.Invalid(BAD_CNPJ)
            }

            is InputResult.Valid -> {
                if (parsed.value.kind == DocumentKind.CNPJ) {
                    InputResult.Valid(parsed.value.value)
                } else {
                    InputResult.Invalid(NEED_CNPJ)
                }
            }
        }
}
