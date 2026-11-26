package com.zeny.desktop.app.guests

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyEdit
import com.zeny.desktop.core.facade.CompanyVersion
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.CompanyResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlin.uuid.Uuid

internal const val VALID_CNPJ = "11222333000181"
internal const val OTHER_CNPJ = "11444777000161"

/** Uma empresa para os testes. */
@Suppress("LongParameterList") // um parâmetro por campo que os testes variam
internal fun company(
    id: Uuid = Uuid.random(),
    legalName: String = "Hotelaria Mar Azul Ltda",
    tradeName: String? = null,
    cnpj: String = VALID_CNPJ,
    active: Boolean = true,
    email: String? = null,
    creditLimit: String? = null,
) = CompanyResponse(
    active = active,
    cnpj = cnpj,
    createdAt = "2026-11-01T10:00:00Z",
    creditLimit = Option.Some(creditLimit),
    email = Option.Some(email),
    id = id,
    legalName = legalName,
    tradeName = Option.Some(tradeName),
    updatedAt = "2026-11-01T10:00:00Z",
)

internal data class SearchCall(
    val name: String?,
    val cnpj: String?,
    val active: Boolean?,
    val cursor: String?,
)

/** A porta de empresas para os testes: guarda as chamadas e devolve o que o teste pôs. */
internal class FakeCompanySource : CompanySource {
    val searchCalls = mutableListOf<SearchCall>()
    val pages = mutableMapOf<String?, Page<CompanyResponse>>()
    val versions = mutableMapOf<String, CompanyVersion>()
    val profileCalls = mutableListOf<String>()
    val created = mutableListOf<CompanyEdit>()
    val updated = mutableListOf<Pair<CompanyVersion, CompanyEdit>>()
    val deactivateCalls = mutableListOf<String>()
    val reactivateCalls = mutableListOf<String>()

    var searchFailure: ApiError? = null
    var searchGate: CompletableDeferred<Unit>? = null
    var createFailure: ApiError? = null
    var updateFailures = ArrayDeque<ApiError>()
    var updateGate: CompletableDeferred<Unit>? = null
    var profileFailure: ApiError? = null
    var lifecycleFailure: ApiError? = null
    var etagCounter = 1

    /** Quando posto, a busca lista as empresas criadas e não as de [pages]. */
    var listCreated = false
    val live = mutableListOf<CompanyResponse>()

    override suspend fun search(
        name: String?,
        cnpj: String?,
        active: Boolean?,
        cursor: String?,
    ): Page<CompanyResponse> {
        searchCalls += SearchCall(name, cnpj, active, cursor)
        searchGate?.await()
        searchFailure?.let { throw it }
        if (listCreated) return Page(live.filter { active == null || it.active == active }, null)
        return pages[cursor] ?: Page(emptyList(), null)
    }

    override suspend fun profile(id: String): CompanyVersion {
        profileCalls += id
        profileFailure?.let { throw it }
        return versions.getValue(id)
    }

    override suspend fun create(edit: CompanyEdit): CompanyVersion {
        created += edit
        createFailure?.let { throw it }
        val made =
            company(
                legalName = edit.legalName,
                tradeName = edit.tradeName,
                cnpj = edit.cnpj,
                email = edit.email,
            )
        live += made
        return CompanyVersion(made, "\"${++etagCounter}\"").also { versions[made.id.toString()] = it }
    }

    override suspend fun update(
        current: CompanyVersion,
        edit: CompanyEdit,
    ): CompanyVersion {
        updated += current to edit
        updateGate?.await()
        updateFailures.removeFirstOrNull()?.let { throw it }
        val next = current.company.copy(legalName = edit.legalName)
        return CompanyVersion(next, "\"${++etagCounter}\"").also { versions[next.id.toString()] = it }
    }

    override suspend fun deactivate(id: String): CompanyVersion {
        deactivateCalls += id
        return lifecycle(id, false)
    }

    override suspend fun reactivate(id: String): CompanyVersion {
        reactivateCalls += id
        return lifecycle(id, true)
    }

    private fun lifecycle(
        id: String,
        active: Boolean,
    ): CompanyVersion {
        lifecycleFailure?.let { throw it }
        val next = versions.getValue(id).company.copy(active = active)
        return CompanyVersion(next, "\"${++etagCounter}\"").also { versions[id] = it }
    }
}
