package com.zeny.desktop.app.housekeeping

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.core.http.CursorPager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val REPORT = "housekeeping.occurrences.report"
private const val MANAGE = "housekeeping.damages.manage"
private const val RESERVATIONS_READ = "reservations.read"
private const val REGISTRY_READ = "rooms.registry.read"
private const val STATUS_READ = "rooms.status.read"
private const val PRECONDITION_REQUIRED = 428
private const val PAGE_LIMIT = 50

/** Os `409` que mostram a mensagem do catálogo e relêem o dano: a situação lida não vale mais. */
private val REREAD_CONFLICTS =
    setOf(
        "HOUSEKEEPING_DAMAGE_TRANSITION_NOT_ALLOWED",
        "HOUSEKEEPING_DAMAGE_NOT_REVIEWED",
        "HOUSEKEEPING_DAMAGE_NO_RESERVATION",
    )

/**
 * A aba "Danos" da Governança (com `housekeeping.occurrences.report` ou `housekeeping.damages.manage` nas
 * [permissions]): os danos na ordem do servidor, "Carregar mais" pelo cursor e "Atualizar" (o contrato não publica as
 * ocorrências no tempo real). Cada recarga é uma geração: a resposta de uma superada é descartada. Os textos livres só
 * aparecem no detalhe.
 *
 * [open] mostra o dano da lista e o relê por id: a versão do `ETag` liga as [actions] (só com
 * `housekeeping.damages.manage`): "Revisar" e "Dispensar" em `REPORTED`/`REVIEWED` e "Cobrar" só revisado e com
 * reserva vinculada (sem ela, o detalhe diz que o dano só pode ser dispensado). Quem gere vê a reserva vinculada
 * ("Reserva <código>" com `reservations.read`; sem ela, "Reserva vinculada"), e os códigos de lançamento são lidos uma
 * vez. [confirm] manda uma escrita por clique (desligada em voo), recusada no campo antes da rede, com o `If-Match` da
 * versão da leitura ou da última resposta; o dano da resposta substitui a linha. A revisão leva o `reservationId` do
 * dano lido, salvo "Retirar o vínculo"; a cobrança, a conta escolhida entre as abertas da reserva, com a confirmação.
 *
 * Toda releitura apaga a versão conhecida antes de pedir a nova (as ações ficam desligadas até ela chegar), e a escrita
 * bem-sucedida supera a releitura em voo. `412` e `428` relêem e avisam; os `409` da situação mostram a mensagem do
 * catálogo e relêem; o resultado desconhecido (rede, resposta ilegível, `5xx`) fecha a ação, relê a lista e o dano e
 * avisa, sem reenviar; outra recusa mostra a mensagem do catálogo, sem repetir. O [register] (só com
 * `housekeeping.occurrences.report`) põe o dano criado no topo; o resultado desconhecido dele avisa aqui. As mutações
 * correm no escopo da UI; [close] cancela o que voa.
 */
@Suppress("TooManyFunctions") // as ações da tela e um passo por regra das escritas
class DamageReportsState(
    private val source: OccurrencesSource,
    scope: CoroutineScope,
    permissions: Set<String>,
) {
    private val manages = MANAGE in permissions
    private val reads = manages || REPORT in permissions
    private val readsRooms = STATUS_READ in permissions
    private val readsAreas = REGISTRY_READ in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var generation = 0
    private var detailGeneration = 0
    private var listJob: Job? = null
    private var pager: CursorPager<DamageReport>? = null
    private var shown: List<DamageReport> = emptyList()
    private var opened by mutableStateOf<DamageReport?>(null)
    private val labels = DamageLabels(manages)
    private var zoneRead = false
    private var closed = false

    /** O formulário "Registrar dano"; nulo sem `housekeeping.occurrences.report`. */
    val register: DamageRegisterForm? =
        if (REPORT in permissions) {
            DamageRegisterForm(source, ownScope, readsRooms, readsAreas, ::add, ::registerUnconfirmed)
        } else {
            null
        }

    private val support =
        DamageSupport(source, ownScope, labels, RESERVATIONS_READ in permissions, { action == DamageAction.REVIEW }) {
            publish()
        }

    val review: DamageReviewForm get() = support.review
    val charge: DamageChargeForm get() = support.charge
    val waive = DamageWaiveForm()

    /** Os danos carregados; nula até a primeira página chegar. */
    var items by mutableStateOf<List<DamageLine>?>(null)
        private set

    var hasMore by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<ApiError?>(null)
        private set

    var openId by mutableStateOf<String?>(null)
        private set

    var detail by mutableStateOf<DamageDetailView?>(null)
        private set

    var detailError by mutableStateOf<ApiError?>(null)
        private set

    /** A ação escolhida, com o painel dela ([review], [charge] ou [waive]). */
    var action by mutableStateOf<DamageAction?>(null)
        private set

    var writing by mutableStateOf(false)
        private set

    /** A recusa ou o aviso da última escrita (também o do registro com resultado desconhecido). */
    var notice by mutableStateOf<String?>(null)
        private set

    /** A leitura chegou sem nenhum dano. */
    val empty: Boolean
        get() = items?.isEmpty() == true && !loading && error == null

    /** As ações do dano aberto: com a versão lida, para quem gere e fora de voo. */
    val actions: List<DamageAction>
        get() {
            val damage = opened
            return if (manages && !writing && damage?.version != null) actionsOf(damage) else emptyList()
        }

    val canConfirm: Boolean
        get() {
            val ready = !writing && opened?.version != null
            return ready &&
                when (action) {
                    null -> false
                    DamageAction.REVIEW -> review.codes.isNotEmpty()
                    DamageAction.CHARGE -> charge.folioId != null && charge.ready
                    DamageAction.WAIVE -> true
                }
        }

    init {
        if (reads) read(keep = false)
    }

    /** "Atualizar": relê a primeira página; a lista fica à vista até a nova chegar. */
    fun refresh() = read(keep = true)

    fun retry() = refresh()

    /** A próxima página; uma por vez. */
    fun loadMore() {
        val current = pager ?: return
        if (closed || loading || !current.hasMore) return
        val mine = generation
        loading = true
        ownScope.launch {
            try {
                val next = current.next()
                currentCoroutineContext().ensureActive()
                if (mine != generation) return@launch
                val known = shown.map { it.id }.toSet()
                shown = shown + next.filter { it.id !in known }
                hasMore = current.hasMore
                publish()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = apiErrorOf(e)
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** O dano que a sessão acabou de registrar entra no topo, se ainda não estiver lá. */
    fun add(damage: DamageReport) {
        if (closed || shown.any { it.id == damage.id }) return
        shown = listOf(damage) + shown
        publish()
    }

    /** Abre o dano [damageId] da lista e o relê por id; as ações esperam a versão. */
    fun open(damageId: String) {
        if (closed || writing) return
        val damage = shown.firstOrNull { it.id == damageId } ?: return
        openId = damageId
        opened = damage
        resetAction()
        notice = null
        if (manages) support.loadCodes()
        reread(damageId)
    }

    /** "Tentar de novo" da leitura do dano aberto. */
    fun retryDetail() {
        if (!writing) openId?.let(::reread)
    }

    fun closeDetail() {
        if (writing) return
        openId = null
        opened = null
        detail = null
        detailError = null
        notice = null
        resetAction()
    }

    fun startAction(next: DamageAction) {
        val damage = opened
        if (closed || damage == null || next !in actions) return
        resetAction()
        action = next
        when (next) {
            DamageAction.REVIEW -> support.startReview(damage)
            DamageAction.CHARGE -> support.startCharge(damage)
            DamageAction.WAIVE -> waive.reset()
        }
    }

    fun cancelAction() {
        if (!writing) resetAction()
    }

    /** Uma escrita por clique, já validada no campo; com a versão lida ou a da última resposta. */
    fun confirm() {
        val damage = opened?.takeIf { !closed && canConfirm } ?: return
        val version = damage.version ?: return
        val id = damage.id
        when (action) {
            DamageAction.REVIEW -> {
                review.validated(damage.reservationId)?.let { send(id) { source.review(id, version, it) } }
            }

            DamageAction.CHARGE -> {
                charge.folioId?.let { send(id) { source.charge(id, version, it) } }
            }

            DamageAction.WAIVE -> {
                waive.validated()?.let { send(id) { source.waive(id, version, it) } }
            }

            null -> {}
        }
    }

    fun close() {
        closed = true
        register?.close()
        jobs.cancel()
    }

    override fun toString(): String =
        "DamageReportsState(items=${items?.size}, loading=$loading, error=${error != null}, openId=$openId, " +
            "action=$action, writing=$writing)"

    private fun send(
        id: String,
        write: suspend () -> DamageReport,
    ) {
        writing = true
        notice = null
        ownScope.launch {
            try {
                val written = write()
                currentCoroutineContext().ensureActive()
                resetAction()
                detailGeneration++
                apply(written)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                refused(id, e)
            } finally {
                writing = false
            }
        }
    }

    private fun refused(
        id: String,
        e: Exception,
    ) {
        val api = e as? ApiError
        val code = (api as? ApiError.Problem)?.code
        when {
            e is LocalValidationException -> {
                invalid()
            }

            api == null || classifyWriteFailure(api) != WriteFailure.DEFINITIVE -> {
                notice = OccurrenceText.UNKNOWN_OUTCOME
                resetAction()
                refresh()
                reread(id)
            }

            api.isStale() -> {
                notice = OccurrenceText.STALE
                resetAction()
                reread(id)
            }

            code in REREAD_CONFLICTS -> {
                notice = api.userMessage
                resetAction()
                reread(id)
            }

            else -> {
                notice = api.userMessage
            }
        }
    }

    /** A recusa local que escapou da validação do campo: o painel aberto mostra o aviso genérico. */
    private fun invalid() {
        when (action) {
            DamageAction.REVIEW -> review.fieldError = OccurrenceText.INVALID
            DamageAction.CHARGE -> charge.error = OccurrenceText.INVALID
            DamageAction.WAIVE -> waive.fieldError = OccurrenceText.INVALID
            null -> notice = OccurrenceText.INVALID
        }
    }

    /** O resultado desconhecido do registro: o formulário já fechou; a aba avisa e relê a lista. */
    private fun registerUnconfirmed() {
        if (closed) return
        notice = OccurrenceText.UNKNOWN_OUTCOME
        refresh()
    }

    /**
     * Relê o dano [id] por id. A versão conhecida sai antes (as ações esperam a nova); a resposta vale se for a
     * releitura mais recente e nenhuma escrita a superou.
     */
    private fun reread(id: String) {
        val mine = ++detailGeneration
        detailError = null
        opened?.takeIf { it.id == id }?.let { opened = it.copy(version = null) }
        publish()
        ownScope.launch {
            try {
                val damage = source.damage(id)
                currentCoroutineContext().ensureActive()
                if (mine == detailGeneration) apply(damage)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == detailGeneration && openId == id) detailError = apiErrorOf(e)
            }
        }
    }

    /** O dano lido ou escrito, com a versão: substitui a linha e, se aberto, o detalhe. */
    private fun apply(damage: DamageReport) {
        if (closed) return
        shown = shown.map { if (it.id == damage.id) damage else it }
        if (openId == damage.id) {
            opened = damage
            if (manages) support.loadReservationCode(damage)
        }
        publish()
    }

    private fun resetAction() {
        support.cancelCharge()
        action = null
        review.fieldError = null
        waive.fieldError = null
    }

    /** Uma geração nova: a primeira página; sem [keep], a lista some na hora. */
    private fun read(keep: Boolean) {
        if (closed || !reads) return
        listJob?.cancel()
        val mine = ++generation
        pager = null
        hasMore = false
        loading = true
        error = null
        if (!keep) {
            shown = emptyList()
            items = null
        }
        listJob =
            ownScope.launch {
                try {
                    loadNames()
                    val next = CursorPager(PAGE_LIMIT) { cursor, limit -> source.damages(cursor, limit) }
                    val first = next.next()
                    currentCoroutineContext().ensureActive()
                    if (mine != generation) return@launch
                    pager = next
                    shown = first
                    hasMore = next.hasMore
                    publish()
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    if (mine == generation) error = apiErrorOf(e)
                } finally {
                    if (mine == generation) loading = false
                }
            }
    }

    /** Os nomes e o fuso que ainda faltam; a falha de um deixa o rótulo genérico até a próxima recarga. */
    private suspend fun loadNames() {
        if (!zoneRead) {
            optional { source.businessDay() }?.let {
                labels.zone = it.zone
                zoneRead = true
            }
        }
        if (readsRooms && labels.roomNumbers == null) labels.roomNumbers = optional { source.roomNumbers() }
        if (readsAreas && labels.areaNames == null) {
            labels.areaNames = optional { source.areas().associate { it.id to it.name } }
        }
    }

    private suspend fun <T> optional(read: suspend () -> T): T? =
        try {
            read()
        } catch (
            // Sem o nome (ou o fuso, ou o código da reserva), a tela mostra o rótulo genérico.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private fun publish() {
        items = shown.map(labels::lineOf)
        detail = opened?.let(labels::detailOf)
    }
}

/** O `412`, e o `428` com corpo (`Problem`) ou sem (`Unexpected`): a versão lida não serve, relê. */
private fun ApiError.isStale(): Boolean =
    this is ApiError.PreconditionFailed ||
        (this is ApiError.Problem && status == PRECONDITION_REQUIRED) ||
        (this is ApiError.Unexpected && status == PRECONDITION_REQUIRED)

private fun apiErrorOf(e: Exception): ApiError = e as? ApiError ?: ApiError.Network(e)
