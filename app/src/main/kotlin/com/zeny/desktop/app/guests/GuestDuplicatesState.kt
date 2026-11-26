package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.sdk.model.DuplicateCandidateResponse
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val READ = "guests.profiles.read"
private const val MERGE = "guests.profiles.merge"
private const val ALREADY_MERGED = "GUEST_ALREADY_MERGED"

/** Um par da lista de duplicados: os nomes, os documentos só mascarados e os motivos pelos rótulos fixos. */
data class DuplicatePair(
    val firstId: String,
    val firstName: String,
    val firstDocuments: String,
    val secondId: String,
    val secondName: String,
    val secondDocuments: String,
    val reasons: String,
) {
    val key: String get() = "$firstId-$secondId"

    override fun toString(): String = "DuplicatePair(***)"
}

/** Uma linha da comparação: o rótulo e o valor de cada perfil do par, na ordem do par. */
data class ComparisonRow(
    val label: String,
    val first: String,
    val second: String,
) {
    override fun toString(): String = "ComparisonRow($label)"
}

/**
 * Os dois perfis lidos em "Comparar", com o `ETag` de cada um, na ordem do par; [survivorIsFirst] diz qual fica. A
 * mesclagem usa a versão do [survivor] (caminho e `If-Match`) e absorve o [absorbed].
 */
class GuestComparison(
    val first: GuestVersion,
    val second: GuestVersion,
    val survivorIsFirst: Boolean,
) {
    val survivor: GuestVersion get() = if (survivorIsFirst) first else second
    val absorbed: GuestVersion get() = if (survivorIsFirst) second else first

    /** Os campos lado a lado: os das caixas do `takeFromMerged`, os documentos mascarados e o VIP. */
    val rows: List<ComparisonRow> =
        comparisonLines(first.guest).zip(comparisonLines(second.guest)) { (label, one), (_, other) ->
            ComparisonRow(label, one, other)
        } + restrictionRow(first.guest, second.guest)

    /** A restrição só do absorvido passa ao perfil que fica na mesclagem (nota da E02): aviso fixo, só nesse caso. */
    val restrictionNote: String?
        get() =
            GuestText.RESTRICTION_PROPAGATES.takeIf {
                absorbed.guest.restriction.isSet && !survivor.guest.restriction.isSet
            }

    override fun toString(): String = "GuestComparison(survivorIsFirst=$survivorIsFirst)"
}

private fun comparisonLines(guest: GuestResponse): List<Pair<String, String>> =
    listOf(
        "Nome completo" to guest.fullName,
        "Nome social" to guest.socialName.text(),
        "Nascimento" to guest.birthDate.text()?.let(ReceptionText::date),
        "Nacionalidade" to guest.nationality.text(),
        "Gênero" to GuestText.genderWithDescription(guest),
        "E-mail" to guest.email.text(),
        "Telefone" to guest.phone.text(),
        "País de residência" to guest.residenceCountry.text(),
        "Endereço" to (guest.address as? Option.Some)?.value?.let(GuestText::address),
        "Preferências" to GuestText.preferences(guest),
        "Observações" to guest.notes.text(),
        "Documentos" to GuestText.documents(guest),
        "VIP" to if (guest.vip) "Sim" else "Não",
    ).map { (label, value) -> label to (value?.takeIf { it.isNotBlank() } ?: GuestText.NOT_FILLED) }

private val Option<GuestRestrictionResponse?>.isSet: Boolean get() = (this as? Option.Some)?.value != null

/** A linha da lista de restrição, só quando algum dos dois perfis está nela. */
private fun restrictionRow(
    first: GuestResponse,
    second: GuestResponse,
): List<ComparisonRow> =
    if (first.restriction.isSet || second.restriction.isSet) {
        listOf(
            ComparisonRow(GuestText.RESTRICTION_TITLE, GuestText.restrictionOf(first), GuestText.restrictionOf(second)),
        )
    } else {
        emptyList()
    }

private fun Option<String?>.text(): String? = (this as? Option.Some)?.value

private val GuestVersion.guestId: String get() = guest.id.toString()

private fun DuplicateCandidateResponse.toPair() =
    DuplicatePair(
        firstId = first.id.toString(),
        firstName = first.fullName,
        firstDocuments = GuestText.documents(first).ifEmpty { GuestText.NOT_FILLED },
        secondId = second.id.toString(),
        secondName = second.fullName,
        secondDocuments = GuestText.documents(second).ifEmpty { GuestText.NOT_FILLED },
        reasons = reasons.joinToString(" · ") { GuestText.reason(it) },
    )

/**
 * O diálogo "Duplicados" da área Hóspedes. Nasce lendo a primeira página dos pares (só com `guests.profiles.read`) e
 * carrega mais pelo cursor ([loadMore]). "Comparar" ([compare]) lê os dois perfis pela porta, com o `ETag` de cada
 * um, e a mesclagem usa a versão do sobrevivente lida ali; trocar o sobrevivente ([swapSurvivor]) passa o caminho e o
 * `If-Match` ao outro perfil e limpa as escolhas do `takeFromMerged`, que eram do outro absorvido.
 *
 * "Mesclar" só existe com `guests.profiles.merge` ([mergeOffered]) e pede confirmação ([requestMerge], depois
 * [confirmMerge]); a confirmação diz o nome, a coluna e os documentos mascarados de cada um. No `412`, relê os dois
 * perfis e avisa, sem reenviar. A recusa local da fachada (`LocalValidationException`, antes da rede) é definitiva:
 * avisa que nada foi enviado e mantém a comparação. A falha que o `core` não classifica como definitiva
 * (`classifyWriteFailure`) ou o `409 GUEST_ALREADY_MERGED` deixam o resultado desconhecido: a lista é relida. No êxito
 * (perfil inteiro ou resumo), avisa "Perfis unificados." e relê a lista, sem ler campos do perfil; nos dois casos, os
 * pares antigos saem da tela até a lista nova chegar. Com a mesclagem em voo, nada fecha o diálogo nem dispara outra
 * escrita. Depois de uma mesclagem (ou de um resultado desconhecido), [searchIsStale] pede a busca da área refeita. O
 * `toString` não mostra dado do hóspede.
 */
@Suppress("TooManyFunctions") // lista, comparação, escolhas e mesclagem do mesmo diálogo
class GuestDuplicatesState(
    private val source: GuestSource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    private val canRead = READ in permissions

    /** "Mesclar" é oferecido: só com `guests.profiles.merge`. */
    val mergeOffered: Boolean = MERGE in permissions

    var pairs by mutableStateOf<List<DuplicatePair>>(emptyList())
        private set
    var hasMore by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set

    /** A lista já foi lida com êxito: só então "nenhum par" é verdade. */
    var loaded by mutableStateOf(false)
        private set

    /** A recusa da leitura da lista, com o texto do catálogo. */
    var error by mutableStateOf<String?>(null)
        private set

    var comparison by mutableStateOf<GuestComparison?>(null)
        private set
    var comparing by mutableStateOf(false)
        private set

    /** Os campos (valores seriais) que vêm do absorvido; vazio vai como `[]`. */
    var takeFromMerged by mutableStateOf<Set<String>>(emptySet())
        private set

    /** O texto da confirmação em aberto; nulo sem confirmação. */
    var confirmation by mutableStateOf<String?>(null)
        private set

    var merging by mutableStateOf(false)
        private set

    /** O aviso de sucesso ("Perfis unificados."). */
    var notice by mutableStateOf<String?>(null)
        private set

    /** O que deu errado na comparação ou na mesclagem, com o texto do catálogo. */
    var message by mutableStateOf<String?>(null)
        private set

    /** Uma mesclagem terminou (ou pode ter terminado): a busca da área está velha. */
    var searchIsStale by mutableStateOf(false)
        private set

    /** A leitura da lista de pares falhou e nada a refaz: "Tentar de novo" relê. */
    val canRetryList: Boolean get() = canRead && !closed && !loading && error != null

    val canMerge: Boolean get() = mergeOffered && comparison != null && !merging && !comparing

    /** A lista foi lida, está vazia e não há mais páginas: só então "nenhum par" é verdade. */
    val noPairs: Boolean get() = loaded && !loading && pairs.isEmpty() && !hasMore

    /** Com a mesclagem em voo, o resultado ficaria desconhecido: o diálogo não fecha. */
    val canDismiss: Boolean get() = !merging

    private val pairsByKey = mutableMapOf<String, DuplicatePair>()
    private var cursor: String? = null
    private var listGeneration = 0
    private var compareGeneration = 0
    private var closed = false

    init {
        reload()
    }

    /** Relê a lista do começo. */
    fun reload() {
        if (!canRead || closed) return
        cursor = null
        loadPage(append = false)
    }

    /** A próxima página pelo cursor; sem ela, ou com uma leitura em curso, nada. */
    fun loadMore() {
        val idle = canRead && !closed && !loading
        if (!idle || cursor == null) return
        loadPage(append = true)
    }

    /** Lê os dois perfis do [pair] da lista atual; o primeiro do par vem marcado como sobrevivente. */
    fun compare(pair: DuplicatePair) {
        val blocked = !canRead || closed || merging
        if (blocked || pair.key !in pairsByKey) return
        val mine = ++compareGeneration
        comparison = null
        takeFromMerged = emptySet()
        confirmation = null
        message = null
        notice = null
        comparing = true
        ownScope.launch {
            try {
                val first = source.profile(pair.firstId)
                val second = source.profile(pair.secondId)
                if (mine == compareGeneration) comparison = GuestComparison(first, second, survivorIsFirst = true)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == compareGeneration) message = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                if (mine == compareGeneration) comparing = false
            }
        }
    }

    /** Volta à lista, sem mesclar. */
    fun closeComparison() {
        if (merging) return
        compareGeneration++
        comparing = false
        comparison = null
        takeFromMerged = emptySet()
        confirmation = null
    }

    fun swapSurvivor() {
        val current = comparison ?: return
        if (merging) return
        comparison = GuestComparison(current.first, current.second, !current.survivorIsFirst)
        takeFromMerged = emptySet()
        confirmation = null
    }

    /** Marca ou desmarca um campo do `takeFromMerged`; só os das caixas oferecidas. */
    fun toggleTake(field: String) {
        if (comparison == null || merging || field !in TAKE_FIELDS) return
        takeFromMerged = if (field in takeFromMerged) takeFromMerged - field else takeFromMerged + field
    }

    /** Abre a confirmação que nomeia o perfil que fica e o absorvido; ainda não mescla. */
    fun requestMerge() {
        val current = comparison
        if (!canMerge || current == null) return
        confirmation =
            GuestText.mergeConfirmation(current.survivor.guest, current.survivorIsFirst, current.absorbed.guest)
    }

    fun cancelMerge() {
        if (!merging) confirmation = null
    }

    /** Mescla com a versão do sobrevivente lida em "Comparar"; só depois de [requestMerge]. */
    fun confirmMerge() {
        val current = comparison
        if (confirmation == null || !canMerge || current == null) return
        val fields = takeFromMerged
        confirmation = null
        message = null
        notice = null
        merging = true
        ownScope.launch {
            try {
                source.mergeGuests(current.survivor, current.absorbed.guestId, fields)
                // Perfil inteiro ou resumo: a tela conclui sem ler campos do perfil.
                merged(GuestText.MERGED_OK)
            } catch (
                // A recusa local da fachada (antes da rede) é definitiva: nada foi enviado, a comparação fica.
                @Suppress("SwallowedException") e: LocalValidationException,
            ) {
                message = GuestText.MERGE_NOT_SENT
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                failed(current, e as? ApiError ?: ApiError.Network(e))
            } finally {
                merging = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "GuestDuplicatesState(pairs=${pairs.size}, merging=$merging)"

    private fun merged(text: String) {
        notice = text
        rereadAfterMerge()
    }

    /** O par mesclado (ou talvez mesclado) sai da tela até a lista nova chegar: nada antigo fica clicável. */
    private fun rereadAfterMerge() {
        searchIsStale = true
        comparison = null
        takeFromMerged = emptySet()
        pairsByKey.clear()
        pairs = emptyList()
        hasMore = false
        loaded = false
        reload()
    }

    private suspend fun failed(
        current: GuestComparison,
        failure: ApiError,
    ) {
        when {
            failure is ApiError.PreconditionFailed -> {
                reread(current)
            }

            unknownOutcome(failure) -> {
                message = "${failure.userMessage} ${GuestText.DUPLICATES_REREAD}"
                rereadAfterMerge()
            }

            else -> {
                message = failure.userMessage
            }
        }
    }

    /** O `412`: relê os dois perfis, mantém o sobrevivente escolhido e avisa; nunca reenvia. */
    private suspend fun reread(current: GuestComparison) {
        val mine = ++compareGeneration
        try {
            val first =
                source.profile(current.first.guestId)
            val second =
                source.profile(current.second.guestId)
            if (mine != compareGeneration) return
            comparison = GuestComparison(first, second, current.survivorIsFirst)
            message = GuestText.MERGE_STALE
        } catch (
            // A falha da releitura vira o aviso fixo: a comparação velha some, para não mesclar com o ETag antigo.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            if (mine != compareGeneration) return
            comparison = null
            takeFromMerged = emptySet()
            message = GuestText.MERGE_STALE_NOT_RELOADED
        }
    }

    /**
     * O resultado é desconhecido quando o `core` não classifica a falha como definitiva (rede, resposta ilegível,
     * sessão encerrada, `5xx`): sem `Idempotency-Key`, a mesclagem pode ter acontecido. `GUEST_ALREADY_MERGED` também
     * relê.
     */
    private fun unknownOutcome(failure: ApiError): Boolean =
        classifyWriteFailure(failure) != WriteFailure.DEFINITIVE ||
            (failure as? ApiError.Problem)?.code == ALREADY_MERGED

    private fun loadPage(append: Boolean) {
        val mine = ++listGeneration
        val from = if (append) cursor else null
        loading = true
        error = null
        ownScope.launch {
            try {
                val page = source.duplicateCandidates(from)
                if (mine != listGeneration) return@launch
                if (!append) pairsByKey.clear()
                page.items.map { it.toPair() }.forEach { pairsByKey.putIfAbsent(it.key, it) }
                pairs = pairsByKey.values.toList()
                cursor = page.nextCursor
                hasMore = cursor != null
                loaded = true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == listGeneration) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                if (mine == listGeneration) loading = false
            }
        }
    }

    companion object {
        private val TAKE_FIELDS = GuestText.TAKE_FROM_MERGED.map { it.first }

        /** A entrada "Duplicados" só existe com `guests.profiles.read`. */
        fun offered(permissions: Set<String>): Boolean = READ in permissions
    }
}
