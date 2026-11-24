package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyChoice
import com.zeny.desktop.core.http.CursorPager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val PAGE_SIZE = 50
private const val MIN_NAME = 2
private const val MAX_NAME = 200

/**
 * As empresas ativas para escolher a do hóspede, uma página por vez pelo `CursorPager`, na ordem do servidor. [search]
 * relê da primeira página com o [query] (cortado em 200 caracteres; com menos de 2, sem filtro, como o contrato exige)
 * e descarta a leitura em voo; [loadMore] lê a seguinte (ou a mesma de novo, depois de uma falha).
 */
class GuestCompanyPicker internal constructor(
    private val source: GuestSource,
    private val scope: CoroutineScope,
) {
    private var pager: CursorPager<CompanyChoice>? = null
    private var generation = 0
    private var loadJob: Job? = null
    private var replacePending = false

    var query by mutableStateOf("")

    var rows by mutableStateOf<List<CompanyChoice>>(emptyList())
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var hasMore by mutableStateOf(false)
        private set

    /** Uma leitura terminou com êxito desde a última busca: só então "nenhuma empresa" é verdade. */
    var loaded by mutableStateOf(false)
        private set

    fun search() {
        val name = query.trim().take(MAX_NAME).takeIf { it.length >= MIN_NAME }
        loadJob?.cancel()
        pager = CursorPager(PAGE_SIZE) { cursor, _ -> source.activeCompanies(name, cursor) }
        replacePending = true
        loaded = false
        load()
    }

    fun loadMore() {
        if (loading) return
        load()
    }

    private fun load() {
        val current = pager ?: return
        val mine = ++generation
        loading = true
        error = null
        loadJob =
            scope.launch {
                try {
                    val page = current.next()
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    rows = if (replacePending) page else rows + page
                    replacePending = false
                    loaded = true
                    hasMore = current.hasMore
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) {
                        error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                        hasMore = current.hasMore
                    }
                } finally {
                    if (mine == generation) loading = false
                }
            }
    }

    override fun toString(): String = "GuestCompanyPicker(rows=${rows.size}, loading=$loading)"
}
