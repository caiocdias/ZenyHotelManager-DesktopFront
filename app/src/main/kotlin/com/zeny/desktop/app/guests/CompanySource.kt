package com.zeny.desktop.app.guests

import com.zeny.desktop.core.facade.CompanyEdit
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.CompanyResponse

/**
 * A porta da aba Empresas: a busca, a leitura com o `ETag`, o cadastro, a edição e a situação. Espelha a
 * `CompaniesFacade` do `core`; os testes usam um falso.
 */
interface CompanySource {
    /** Uma página da busca; [name] com menos de 2 caracteres não vai ao servidor, [active] nulo lista todas. */
    suspend fun search(
        name: String?,
        cnpj: String?,
        active: Boolean?,
        cursor: String?,
    ): Page<CompanyResponse>

    suspend fun profile(id: String): CompanyVersion

    suspend fun create(edit: CompanyEdit): CompanyVersion

    /** Troca os dados com o `ETag` de [current] no `If-Match`; devolve a versão nova. */
    suspend fun update(
        current: CompanyVersion,
        edit: CompanyEdit,
    ): CompanyVersion

    suspend fun deactivate(id: String): CompanyVersion

    suspend fun reactivate(id: String): CompanyVersion
}
