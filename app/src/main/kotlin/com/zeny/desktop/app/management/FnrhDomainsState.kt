package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Um dos domínios oficiais: o nome na API e o nome pt-BR. */
data class FnrhDomainOption(
    val apiName: String,
    val label: String,
)

/**
 * A aba "Domínios": os dez domínios oficiais, os rótulos dos valores do escolhido (com `fnrh.domains.read`) e
 * "Atualizar do Serpro" (com `fnrh.settings.manage`), que mostra a contagem por domínio. A recusa do `refresh` aparece
 * em pt-BR e não muda a lista.
 */
class FnrhDomainsState(
    private val source: FnrhSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var closed = false

    val canRead = FNRH_DOMAINS_READ in permissions
    val canRefresh = FNRH_SETTINGS_MANAGE in permissions
    val domains = FnrhText.domainApiNames.map { FnrhDomainOption(it, FnrhText.domain(it)) }

    var selected by mutableStateOf<String?>(null)
        private set
    var values by mutableStateOf<List<String>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var counts by mutableStateOf<List<String>>(emptyList())
        private set

    /** Escolhe o domínio e lê os rótulos dos valores dele. */
    fun choose(apiName: String) {
        if (closed) return
        selected = apiName
        values = emptyList()
        read(apiName)
    }

    /** "Atualizar do Serpro": busca os domínios e mostra a contagem de cada um. */
    fun refresh() {
        if (!canRefresh || refreshing || closed) return
        refreshing = true
        message = null
        counts = emptyList()
        ownScope.launch {
            try {
                val result = source.refreshDomains()
                currentCoroutineContext().ensureActive()
                counts = result.domains.map { "${FnrhText.domain(it.domain)}: ${it.count}" }
                selected?.let(::read)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            } finally {
                refreshing = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "FnrhDomainsState(selected=$selected)"

    private fun read(apiName: String) {
        if (!canRead) return
        job?.cancel()
        loading = true
        error = null
        job =
            ownScope.launch {
                try {
                    val read = source.domainValues(apiName)
                    currentCoroutineContext().ensureActive()
                    values = read.map { it.label }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError().userMessage
                }
                loading = false
            }
    }
}
