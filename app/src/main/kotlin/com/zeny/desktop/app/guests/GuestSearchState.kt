package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.COUNTRY_REQUIRED
import com.zeny.desktop.app.reception.COUNTRY_SHAPE
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MIN_NAME_LETTERS = 2
private const val READ = "guests.profiles.read"
private const val DOCUMENT_NUMBER_INVALID = "DOCUMENT_NUMBER_INVALID"
private const val DOCUMENT_COUNTRY_INVALID = "DOCUMENT_COUNTRY_INVALID"

/** Uma linha do resultado: o documento só com o número mascarado que o servidor manda. */
data class GuestRow(
    val id: String,
    val name: String,
    val documents: String,
    val status: GuestResponse.Status,
    val vip: Boolean,
) {
    override fun toString(): String = "GuestRow(id=$id)"
}

internal fun GuestResponse.toRow() = GuestRow(id.toString(), fullName, GuestText.documents(this), status, vip)

/**
 * A busca da área Hóspedes: por nome (paginada pelo cursor, a partir de 2 letras) ou por documento. Sem
 * `guests.profiles.read`, nada vai ao servidor. Os erros de entrada ficam no campo ([nameHint], [numberError],
 * [countryError]); a recusa sem campo, em [error], com o texto do catálogo. A última busca vale: uma resposta antiga
 * nunca troca a lista atual. [refresh] refaz a última busca feita, como foi feita (por nome ou por documento). O
 * `toString` não mostra o que foi digitado.
 */
@Suppress("TooManyFunctions") // busca por nome, próxima página, busca por documento e os passos de cada uma
class GuestSearchState(
    private val source: GuestSource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    val canSearch: Boolean = READ in permissions

    var name by mutableStateOf("")
    var documentType by mutableStateOf("CPF")
    var documentNumber by mutableStateOf("")
    var issuingCountry by mutableStateOf("")

    var results by mutableStateOf<List<GuestRow>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var searching by mutableStateOf(false)
        private set

    /** Uma busca terminou com êxito: só então "nenhum hóspede" é verdade. */
    var searched by mutableStateOf(false)
        private set
    var nameHint by mutableStateOf<String?>(null)
        private set
    var numberError by mutableStateOf<String?>(null)
        private set
    var countryError by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var lastName: String? = null

    /** A última busca feita, para o [refresh]; some com uma busca recusada antes do envio e ao fechar. */
    private var lastSearch: LastSearch? = null
    private var cursor: String? = null
    private var generation = 0
    private var searchJob: Job? = null
    private var closed = false

    fun searchByName() {
        if (!canSearch || closed) return
        val typed = name.trim()
        reset()
        lastSearch = null
        if (typed.length < MIN_NAME_LETTERS) {
            nameHint = GuestText.SHORT_NAME
            return
        }
        byName(typed)
    }

    /** A próxima página da última busca por nome; sem ela, ou com uma busca em curso, nada. */
    fun loadMore() {
        val typed = lastName
        val next = cursor
        val idle = canSearch && !closed && !searching
        if (!idle || typed == null || next == null) return
        run(append = true) { source.searchByName(typed, next) }
    }

    fun searchByDocument() {
        if (!canSearch || closed) return
        val number = documentNumber.trim()
        val country = issuingCountry.trim().uppercase().takeIf { it.isNotEmpty() }
        val type = documentType
        reset()
        lastSearch = null
        when {
            number.isEmpty() -> numberError = GuestText.NEED_NUMBER
            country == null && type in COUNTRY_REQUIRED -> countryError = GuestText.NEED_COUNTRY
            country != null && !COUNTRY_SHAPE.matches(country) -> countryError = GuestText.BAD_COUNTRY
            else -> byDocument(LastSearch.ByDocument(type, number, country))
        }
    }

    /**
     * Refaz a última busca feita, com o que foi enviado nela (não o que está nos campos agora): por exemplo, depois de
     * salvar um perfil, para a linha mostrar o nome e o VIP novos. Sem busca feita, nada.
     */
    fun refresh() {
        if (!canSearch || closed) return
        when (val last = lastSearch) {
            is LastSearch.ByName -> {
                reset()
                byName(last.name)
            }

            is LastSearch.ByDocument -> {
                reset()
                byDocument(last)
            }

            null -> {
                Unit
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
        documentNumber = ""
        lastSearch = null
    }

    override fun toString(): String = "GuestSearchState(results=${results.size}, searching=$searching)"

    private fun byName(typed: String) {
        lastSearch = LastSearch.ByName(typed)
        lastName = typed
        run(append = false) { source.searchByName(typed, null) }
    }

    private fun byDocument(search: LastSearch.ByDocument) {
        lastSearch = search
        run(append = false) { Page(source.searchByDocument(search.type, search.number, search.country), null) }
    }

    /** Limpa o resultado e os erros e descarta a busca em voo. */
    private fun reset() {
        searchJob?.cancel()
        generation++
        searching = false
        searched = false
        results = emptyList()
        hasMore = false
        lastName = null
        cursor = null
        nameHint = null
        numberError = null
        countryError = null
        error = null
    }

    private fun run(
        append: Boolean,
        call: suspend () -> Page<GuestResponse>,
    ) {
        val mine = ++generation
        searching = true
        error = null
        searchJob =
            ownScope.launch {
                try {
                    val page = call()
                    if (mine != generation) return@launch
                    val found = page.items.map { it.toRow() }
                    cursor = page.nextCursor
                    val known = if (append) results.map { it.id }.toSet() else emptySet()
                    results = (if (append) results else emptyList()) + found.filter { it.id !in known }
                    hasMore = cursor != null
                    searched = true
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) fail(e as? ApiError ?: ApiError.Network(e))
                } finally {
                    if (mine == generation) searching = false
                }
            }
    }

    private fun fail(failure: ApiError) {
        when ((failure as? ApiError.Problem)?.code) {
            DOCUMENT_NUMBER_INVALID -> numberError = failure.userMessage
            DOCUMENT_COUNTRY_INVALID -> countryError = failure.userMessage
            else -> error = failure.userMessage
        }
    }
}

/** O que a última busca enviou; sem `toString` de dados, porque leva o nome ou o número do documento. */
private sealed interface LastSearch {
    class ByName(
        val name: String,
    ) : LastSearch

    class ByDocument(
        val type: String,
        val number: String,
        val country: String?,
    ) : LastSearch
}
