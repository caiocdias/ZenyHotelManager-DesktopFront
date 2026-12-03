package com.zeny.desktop.app.folio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.facade.CardAuthorization
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

/**
 * A seção "Cauções integradas" da conta [folioId], criada pelo `FolioState` com `billing.folios.read` e a porta das
 * cauções. Lê a primeira página (até 200) e, enquanto houver caução que ainda muda sozinha
 * ([CardAuthorizationText.isMoving]), relê a cada [PIX_POLL_MILLIS]; com todas em estado final, para. [reread] é a
 * releitura imediata: a leitura anterior em voo e a espera pela próxima são descartadas, e a resposta de geração
 * antiga nunca chega à tela. A falha da leitura só deixa [error] (a conta e as outras seções seguem); a lista da
 * última leitura boa fica. [close] cancela tudo. [available] diz se a ação de pedir está disponível (decidida pelo
 * `FolioState`): ela e a lista com itens são o que mostra a seção.
 */
class CardAuthorizationsState(
    private val source: CardAuthorizationSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val readZone: suspend () -> ZoneId?,
    private val available: () -> Boolean,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var closed = false
    private var generation = 0
    private var reading: Job? = null
    private var zone: ZoneId? = null

    var items by mutableStateOf<List<CardAuthorization>>(emptyList())
        private set

    /** A primeira leitura terminou (bem ou mal). */
    var loaded by mutableStateOf(false)
        private set

    /** O texto de pessoa da falha da última leitura; some na próxima que der certo. */
    var error by mutableStateOf<String?>(null)
        private set

    /** A seção aparece: há caução, ou a ação de pedir está disponível. */
    val visible: Boolean get() = items.isNotEmpty() || available()

    /** Há uma releitura de 5 s em curso: alguma caução ainda muda sozinha. */
    val polling: Boolean get() = items.any(CardAuthorizationText::isMoving)

    /** Formata a data da validade no fuso do hotel (a UTC sem ele); nulo vira "—". */
    fun validUntil(item: CardAuthorization): String = item.validUntil?.let { FolioText.expiresAt(it, zone) } ?: DASH

    /** Relê já; a leitura em voo e a espera da seguinte são descartadas. */
    fun reread() {
        if (closed) return
        val mine = ++generation
        reading?.cancel()
        reading = ownScope.launch { readLoop(mine) }
    }

    /**
     * A resposta de uma escrita (a liberação) troca a linha e relê já: a leitura em voo de antes da escrita é
     * descartada (geração nova), então a linha não volta à situação anterior.
     */
    fun replace(item: CardAuthorization) {
        if (closed) return
        items = items.map { if (it.id == item.id) item else it }
        reread()
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    private suspend fun readLoop(mine: Int) {
        do {
            readOnce(mine)
            if (mine != generation || !polling) return
            delay(PIX_POLL_MILLIS)
        } while (mine == generation)
    }

    private suspend fun readOnce(mine: Int) {
        try {
            if (zone == null) zone = readZone()
            val page = source.page(folioId, null)
            currentCoroutineContext().ensureActive()
            if (mine != generation) return
            items = page.items
            error = null
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (mine == generation) error = CardAuthorizationText.READ_FAILED
        } finally {
            if (mine == generation) loaded = true
        }
    }

    override fun toString(): String = "CardAuthorizationsState(items=${items.size}, loaded=$loaded)"

    private companion object {
        const val DASH = "—"
    }
}
