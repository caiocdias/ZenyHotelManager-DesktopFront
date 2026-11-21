package com.zeny.desktop.app.guests

import com.zeny.desktop.core.facade.GuestProfileEdit
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestResponse

/** A porta da área Hóspedes: a busca, o perfil com o `ETag` e a edição da aba Dados. Os testes usam um falso. */
interface GuestSource {
    /** Uma página da busca por nome a partir do [cursor] (nulo é a primeira). */
    suspend fun searchByName(
        name: String,
        cursor: String?,
    ): Page<GuestResponse>

    /** A busca por documento; o número vai só no corpo da requisição. */
    suspend fun searchByDocument(
        type: String,
        number: String,
        issuingCountry: String?,
    ): List<GuestResponse>

    suspend fun profile(id: String): GuestVersion

    /** Troca o perfil com o `ETag` de [current] no `If-Match`; devolve a versão nova. */
    suspend fun update(
        current: GuestVersion,
        edit: GuestProfileEdit,
    ): GuestVersion
}
