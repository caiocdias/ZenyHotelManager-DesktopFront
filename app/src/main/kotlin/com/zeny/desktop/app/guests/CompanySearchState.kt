package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.design.input.InputResult
import com.zeny.desktop.sdk.model.CompanyResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val READ = "guests.companies.read"
private const val MIN_NAME_LETTERS = 2

/** A situação da busca; [active] é o filtro do contrato (`null` lista todas). */
enum class CompanyFilter(
    val label: String,
    val active: Boolean?,
) {
    ACTIVE(CompanyText.FILTER_ACTIVE, true),
    INACTIVE(CompanyText.FILTER_INACTIVE, false),
    ALL(CompanyText.FILTER_ALL, null),
}

/** Uma linha do resultado. O nome é dado de contato: o `toString` só mostra o id. */
data class CompanyRow(
    val id: String,
    val name: String,
    val cnpj: String,
    val active: Boolean,
) {
    override fun toString(): String = "CompanyRow(id=$id)"
}

private fun CompanyResponse.toRow() = CompanyRow(id.toString(), CompanyText.name(this), CompanyText.cnpj(cnpj), active)

/** O que a última busca enviou; sem `toString` de dados, porque leva o nome ou o CNPJ. */
private class Query(
    val name: String?,
    val cnpj: String?,
    val active: Boolean?,
)

/**
 * A busca da aba Empresas: por nome (a partir de 2 letras; menos que isso lista sem o filtro), por CNPJ e por situação
 * (começa em "Ativas"), em páginas pelo cursor. Sem `guests.companies.read`, nada vai ao servidor. O CNPJ inválido
 * fica em [cnpjError] e não vai à rede. A última busca vale: uma resposta antiga nunca troca a lista atual. [refresh]
 * refaz a última busca, como foi feita; [showCreated] busca a empresa recém-cadastrada pelo CNPJ. O `toString` não
 * mostra o que foi digitado.
 */
@Suppress("TooManyFunctions") // buscar, paginar, refazer, mostrar a recém-cadastrada, avisar e fechar
class CompanySearchState(
    private val source: CompanySource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    val canSearch: Boolean = READ in permissions

    var name by mutableStateOf("")
    var cnpj by mutableStateOf("")

    var filter by mutableStateOf(CompanyFilter.ACTIVE)
        private set
    var results by mutableStateOf<List<CompanyRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var searching by mutableStateOf(false)
        private set

    /** Uma busca terminou com êxito: só então "nenhuma empresa" é verdade. */
    var searched by mutableStateOf(false)
        private set
    var cnpjError by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Um aviso de fora da busca (a empresa que sumiu durante a edição), com o texto do catálogo. */
    var notice by mutableStateOf<String?>(null)
        private set

    private var last: Query? = null
    private var cursor: String? = null
    private var generation = 0
    private var searchJob: Job? = null
    private var closed = false

    private val idle: Boolean get() = canSearch && !closed && !searching

    /** A primeira busca da aba ("Ativas", sem filtro de nome); depois de uma busca feita, nada. */
    fun start() {
        if (last == null && !searched && !searching) search()
    }

    fun search() {
        if (!canSearch || closed) return
        reset()
        notice = null
        last = null
        val typedName = name.trim().takeIf { it.length >= MIN_NAME_LETTERS }
        val typedCnpj = cnpj.trim()
        if (typedCnpj.isEmpty()) {
            begin(Query(typedName, null, filter.active))
            return
        }
        when (val parsed = CompanyText.parseCnpj(typedCnpj)) {
            is InputResult.Valid -> begin(Query(typedName, parsed.value, filter.active))
            is InputResult.Invalid -> cnpjError = parsed.message
            InputResult.Empty -> begin(Query(typedName, null, filter.active))
        }
    }

    fun selectFilter(next: CompanyFilter) {
        filter = next
        search()
    }

    /** A próxima página da última busca; sem ela, ou com uma busca em curso, nada. */
    fun loadMore() {
        val query = last
        val next = cursor
        if (!idle || query == null || next == null) return
        run(append = true) { source.search(query.name, query.cnpj, query.active, next) }
    }

    /** Refaz a última busca; sem busca feita, a primeira. */
    fun refresh() {
        if (!canSearch || closed) return
        val query = last
        if (query == null) {
            search()
        } else {
            reset()
            begin(query)
        }
    }

    /**
     * Depois de um cadastro: a busca passa a ser pelo CNPJ da empresa nova, na situação "Todas", e os campos mostram
     * isso, para ela aparecer mesmo que o filtro anterior não a casasse.
     */
    fun showCreated(created: CompanyResponse) {
        if (!canSearch || closed) return
        name = ""
        cnpj = CompanyText.cnpj(created.cnpj)
        filter = CompanyFilter.ALL
        search()
    }

    /** Mostra [message] no quadro da busca, até a próxima busca. */
    fun showNotice(message: String) {
        notice = message
    }

    fun close() {
        closed = true
        jobs.cancel()
        last = null
    }

    override fun toString(): String = "CompanySearchState(results=${results.size}, searching=$searching)"

    private fun begin(query: Query) {
        last = query
        run(append = false) { source.search(query.name, query.cnpj, query.active, null) }
    }

    private fun reset() {
        searchJob?.cancel()
        generation++
        searching = false
        searched = false
        results = emptyList()
        hasMore = false
        cursor = null
        cnpjError = null
        error = null
    }

    private fun run(
        append: Boolean,
        call: suspend () -> Page<CompanyResponse>,
    ) {
        val mine = ++generation
        searching = true
        error = null
        searchJob =
            ownScope.launch {
                try {
                    val page = call()
                    if (mine != generation) return@launch
                    cursor = page.nextCursor
                    val known = if (append) results.map { it.id }.toSet() else emptySet()
                    val found = page.items.map { it.toRow() }.filter { it.id !in known }
                    results = (if (append) results else emptyList()) + found
                    hasMore = cursor != null
                    searched = true
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                } finally {
                    if (mine == generation) searching = false
                }
            }
    }

    companion object {
        /** A aba Empresas só existe com `guests.companies.read`. */
        fun offered(permissions: Set<String>): Boolean = READ in permissions
    }
}
