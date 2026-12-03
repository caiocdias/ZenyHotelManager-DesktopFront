package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.account.AccessText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PurgeSimulation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

/** A simulação já em texto de pessoa: o que o quadro mostra, sem nome de campo nem JSON. */
data class PurgeView(
    val mode: String,
    val retention: String,
    val cap: String,
    val cutoff: String,
    val counts: List<PurgeCount>,
)

/**
 * A seção "Expurgo de dados sensíveis": lê a simulação uma vez ao abrir e de novo só em [simulate] ("Simular de
 * novo"), que não faz nada enquanto uma leitura está em curso (cada leitura grava uma entrada na trilha). Um `4xx` não
 * oferece "Tentar de novo" (e limpa o quadro anterior), salvo 408 e 429; falha de rede ou `5xx` sim ([retryable]).
 */
class PurgeSimulationState(
    private val source: PurgeSimulationSource,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var zone: ZoneId? = null
    private var closed = false

    var view by mutableStateOf<PurgeView?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var retryable by mutableStateOf(false)
        private set

    init {
        simulate()
    }

    /** Lê a simulação; ignorada enquanto outra leitura está em curso. */
    fun simulate() {
        if (closed || loading) return
        loading = true
        error = null
        ownScope.launch { read() }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "PurgeSimulationState(loading=$loading)"

    private suspend fun read() {
        try {
            val simulation = source.simulation()
            val at = zone ?: readZone()
            currentCoroutineContext().ensureActive()
            view = viewOf(simulation, at)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            val failure = e.asApiError()
            error = failure.userMessage
            val status = statusOf(failure)
            val permanent = status != null && status in CLIENT_ERRORS && status !in TRANSIENT_CLIENT_ERRORS
            retryable = !permanent
            if (permanent) view = null
        } finally {
            loading = false
        }
    }

    /** O fuso do hotel, lido uma vez com sucesso; sem ele, o do computador. */
    private suspend fun readZone(): ZoneId =
        readOr(null) { source.hotelZone() }?.also { zone = it } ?: ZoneId.systemDefault()
}

private val CLIENT_ERRORS = 400..499

/** Os `4xx` que passam sozinhos: tempo esgotado (408) e excesso de pedidos (429). */
private val TRANSIENT_CLIENT_ERRORS = setOf(408, 429)

/** O status HTTP da falha, quando ela veio de uma resposta do servidor (com ou sem corpo de problema). */
private fun statusOf(failure: ApiError): Int? =
    when (failure) {
        is ApiError.Problem -> failure.status
        is ApiError.Unexpected -> failure.status
        else -> null
    }

private fun viewOf(
    s: PurgeSimulation,
    at: ZoneId,
) = PurgeView(
    mode = PurgeSimulationText.mode(s.configuredMode),
    retention = PurgeSimulationText.retention(s.retentionDays),
    cap = PurgeSimulationText.cap(s.fnrhHoldCapDays),
    cutoff = AccessText.dateTime(s.asOf, at),
    counts =
        listOf(
            PurgeCount("notDue", "No prazo", "Titulares ainda dentro do prazo.", s.notDue),
            PurgeCount(
                "wouldPurge",
                "A expurgar",
                "Titulares cujos dados sensíveis seriam apagados agora (inclui os que passaram do teto).",
                s.wouldPurge,
            ),
            PurgeCount(
                "wouldPurgePastCap",
                "A expurgar depois do teto",
                "Incluídos em \"A expurgar\": a FNRH ainda está pendente, mas o teto passou.",
                s.wouldPurgePastCap,
            ),
            PurgeCount("heldInHouse", "Retidos por estadia", "Prazo vencido, mas com estadia em curso.", s.heldInHouse),
            PurgeCount(
                "heldFnrhBlocking",
                "Retidos pela FNRH pendente",
                "Submissão da FNRH pendente; não há teto.",
                s.heldFnrhBlocking,
            ),
            PurgeCount(
                "heldFnrhCapped",
                "Retidos pela FNRH com falha",
                "Submissão da FNRH com falha; retidos até o teto.",
                s.heldFnrhCapped,
            ),
        ),
)
