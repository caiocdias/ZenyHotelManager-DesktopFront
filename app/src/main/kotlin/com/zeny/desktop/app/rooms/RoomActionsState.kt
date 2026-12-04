package com.zeny.desktop.app.rooms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.FoundOccupancy
import com.zeny.desktop.core.facade.HousekeepingTransition
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_CLEAN
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_DIRTY
import com.zeny.desktop.core.facade.HousekeepingTransition.MARK_INSPECTED
import com.zeny.desktop.core.facade.HousekeepingTransition.REJECT_INSPECTION
import com.zeny.desktop.core.facade.RoomServiceFlag
import com.zeny.desktop.core.facade.RoomStatusVersion
import com.zeny.desktop.sdk.model.RoomStatusResponse
import com.zeny.desktop.sdk.model.RoomStatusResponse.HousekeepingStatus
import com.zeny.desktop.sdk.model.RoomStatusResponse.Occupancy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MANAGE = "rooms.status.manage"
private const val OBSERVE = "rooms.status.observe"
private const val FLAG = "rooms.status.flag"
private const val INSPECT = "housekeeping.inspections.perform"
private const val GUEST_COUNT_FIELD = "guestCount"
private const val PRECONDITION_REQUIRED = 428
private val GUEST_COUNT_RANGE = 1..40
private val DIGITS = Regex("\\d+")

internal const val STALE_ROOM =
    "A UH foi alterada por outra pessoa. A situação foi recarregada; confira e tente de novo."
internal const val UNCONFIRMED_CHANGE = "Não foi possível confirmar a alteração."
internal const val GUEST_COUNT_REFUSED = "Informe um número de 1 a 40."
internal const val OBSERVATION_RECORDED = "Ocupação registrada."
internal const val ROOM_INSPECTED = "Inspeção registrada."

/**
 * As ações do painel de uma UH: a mudança de governança, a ocupação encontrada e a sinalização, oferecidas conforme
 * as [permissions] da casca (ADR 0013) e a situação mostrada; quem decide é o servidor, e por isso a ação chamada
 * direto, sem a permissão, vai assim mesmo e mostra o `403`.
 *
 * Com alguma ação a oferecer, lê ao nascer o status com o `ETag` ([version], a versão guardada); a resposta das
 * escritas que devolvem o status passa a ser a guardada. [onStatus] recebe a versão do mapa: mais nova que a
 * guardada, as ações ficam desabilitadas e a UH é relida. O `412` e o `428` mostram [STALE_ROOM] e releem; o
 * resultado desconhecido mostra [UNCONFIRMED_CHANGE] e relê; nada se repete sozinho (nenhuma escrita tem
 * `Idempotency-Key`). Como o `RoomMapState`: as mutações correm no escopo da UI, e [close] cancela a leitura e a
 * escrita em voo.
 */
@Suppress("TooManyFunctions") // uma função por ação do painel, mais a leitura e o tratamento das falhas
class RoomActionsState(
    private val source: RoomsSource,
    scope: CoroutineScope,
    private val roomId: String,
    permissions: Set<String>,
) {
    val canManage = MANAGE in permissions
    val canObserve = OBSERVE in permissions
    val canFlag = FLAG in permissions

    /** "Inspecionar UH" (a inspeção voluntária) com `housekeeping.inspections.perform` e a conexão que a faz. */
    val canInspect = INSPECT in permissions && source.offersRoomInspection

    /** A última leitura ou resposta com `ETag`: a que a mudança de governança usa no `If-Match`. */
    var version by mutableStateOf<RoomStatusVersion?>(null)
        private set

    /** O texto do resultado da última ação (ou da falha da leitura), já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        private set
    var guestCountError by mutableStateOf<String?>(null)
        private set

    /** A opção "Deixar a inspeção pendente" de "Marcar limpa". */
    var requiresInspection by mutableStateOf(false)

    /** A ocupação encontrada; `null` até a escolha. Com "Vaga", o número some e o erro dele também. */
    var occupancy: FoundOccupancy?
        get() = occupancyChoice
        set(value) {
            occupancyChoice = value
            if (value == FoundOccupancy.VACANT) guestCountError = null
        }
    private var occupancyChoice by mutableStateOf<FoundOccupancy?>(null)

    /** O número de pessoas digitado; em branco é "não contou". */
    var guestCount by mutableStateOf("")

    private var mapStatus by mutableStateOf<RoomStatusResponse?>(null)
    private var reading by mutableStateOf(false)
    private var writing by mutableStateOf(false)
    private var readFailed by mutableStateOf(false)

    /** A [message] é a da falha de uma leitura: só ela sai quando uma leitura dá certo, nunca o aviso de escrita. */
    private var messageFromRead = false
    private var closed = false
    private val offersActions = canManage || canObserve || canFlag || canInspect

    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** A maior versão entre a do mapa e a guardada: a própria escrita chega antes do tempo real. */
    val status: RoomStatusResponse?
        get() {
            val stored = version?.status
            val shown = mapStatus
            return if (stored == null || (shown != null && shown.version > stored.version)) shown else stored
        }

    /** As transições da SPEC §8.4 para a situação mostrada; vazia sem `rooms.status.manage`. */
    val transitions: List<HousekeepingTransition>
        get() = status?.takeIf { canManage }?.let(::transitionsFor).orEmpty()

    /** A sinalização só numa UH ocupada e com `rooms.status.flag`. */
    val flags: List<RoomServiceFlag>
        get() = if (canFlag && status?.occupancy == Occupancy.OCCUPIED) RoomServiceFlag.entries else emptyList()

    /**
     * "Inspecionar UH" numa UH Limpa sem inspeção pendente (com pendência, a inspeção é pela tarefa). Registra a
     * inspeção no servidor; a transição manual "Inspecionada" só muda o status.
     */
    val inspectionOffered: Boolean
        get() {
            val shown = status
            return canInspect &&
                shown?.housekeepingStatus == HousekeepingStatus.CLEAN &&
                !shown.inspectionPending
        }

    /** Fora da leitura e da escrita, e com a versão guardada tão nova quanto a do mapa. */
    val enabled: Boolean
        get() {
            val stored = version ?: return false
            return !closed && !reading && !writing && stored.status.version >= (mapStatus?.version ?: 0)
        }

    /**
     * A leitura com `ETag` falhou e as ações dependem dela (nenhuma guardada, ou a guardada ficou atrás do mapa): a
     * seção mostra o "Tentar de novo".
     */
    val retryOffered: Boolean
        get() = readFailed && !reading && !closed && (version == null || behindTheMap())

    init {
        if (offersActions) read()
    }

    /** Relê a UH depois de a leitura falhar; sem leitura falha a refazer, não faz nada. */
    fun retry() {
        if (!retryOffered) return
        message = null
        read()
    }

    /**
     * A versão do mapa; mais nova que a guardada, relê antes de habilitar as ações. Sem versão guardada (a leitura
     * falhou), a mudança no mapa tenta a leitura de novo.
     */
    fun onStatus(status: RoomStatusResponse) {
        if (closed) return
        val known = mapStatus
        if (known == null || status.version > known.version) mapStatus = status
        // Sem ação a oferecer, o `ETag` não serve para nada: o painel só acompanha o mapa.
        if (!offersActions) return
        if (!reading && (version == null || behindTheMap())) read()
    }

    fun change(transition: HousekeepingTransition) {
        val current = version
        if (!enabled || current == null) return
        val inspection = requiresInspection
        write {
            version = source.changeHousekeeping(current, transition, inspection)
            requiresInspection = false
        }
    }

    fun setFlag(flag: RoomServiceFlag) {
        if (!enabled) return
        write { version = source.setServiceFlag(roomId, flag) }
    }

    /** A inspeção voluntária: a resposta não traz o status da UH, então relê a versão depois dela. */
    fun inspect() {
        if (!enabled || !inspectionOffered) return
        write {
            source.inspectRoom(roomId)
            showWriteMessage(ROOM_INSPECTED)
            read()
        }
    }

    /**
     * Registra a ocupação escolhida. O número em branco é "não contou" (`null`); só dígitos, de 1 a 40, vai como
     * número; o resto fica no campo, sem ir à rede. Com "Vaga", vai `null` qualquer que seja o texto.
     */
    fun record() {
        val found = occupancy
        if (!enabled || found == null) return
        val typed = guestCount.trim()
        val count = typed.takeIf { DIGITS.matches(it) }?.toIntOrNull()?.takeIf { it in GUEST_COUNT_RANGE }
        if (found == FoundOccupancy.OCCUPIED && typed.isNotEmpty() && count == null) {
            guestCountError = GUEST_COUNT_REFUSED
            return
        }
        guestCountError = null
        write {
            source.recordObservation(roomId, found, count.takeIf { found == FoundOccupancy.OCCUPIED })
            occupancy = null
            guestCount = ""
            showWriteMessage(OBSERVATION_RECORDED)
        }
    }

    /** O painel saiu de cena ou mudou de UH: cancela a leitura e a escrita em voo. */
    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "RoomActionsState(roomId=$roomId, writing=$writing)"

    /** A versão do mapa é mais nova que a guardada: o `ETag` guardado ficou velho. */
    private fun behindTheMap(): Boolean {
        val stored = version ?: return false
        return (mapStatus?.version ?: 0) > stored.status.version
    }

    /**
     * Lê o status com o `ETag`. A leitura que dá certo tira a mensagem da falha de uma leitura; o aviso de uma
     * escrita (o `412`, o resultado desconhecido, a observação registrada) fica, mesmo que ele tenha chegado enquanto
     * esta leitura voava ou que uma leitura anterior tenha falhado. Se o mapa avançou
     * enquanto ela voava, relê uma vez ([followUp]); se ainda ficar atrás, fica com a versão lida, e as ações seguem
     * desabilitadas até a próxima versão do mapa (o servidor que devolve versão atrás não faz o cliente reler sem
     * parar).
     */
    private fun read(followUp: Boolean = true) {
        reading = true
        readFailed = false
        ownScope.launch {
            var readOk = false
            try {
                val fresh = source.statusVersion(roomId)
                val stored = version
                if (stored == null || fresh.status.version >= stored.status.version) version = fresh
                if (messageFromRead) {
                    message = null
                    messageFromRead = false
                }
                readOk = true
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
                messageFromRead = true
                readFailed = true
            }
            reading = false
            if (readOk && followUp && behindTheMap()) read(followUp = false)
        }
    }

    private fun write(action: suspend () -> Unit) {
        writing = true
        showWriteMessage(null)
        ownScope.launch {
            try {
                action()
                if (behindTheMap()) read()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            }
            writing = false
        }
    }

    /** A mensagem de uma escrita (ou nenhuma, ao começar outra): a leitura que der certo depois não a apaga. */
    private fun showWriteMessage(text: String?) {
        message = text
        messageFromRead = false
    }

    private fun fail(failure: ApiError) {
        when {
            failure.isStale() -> {
                showWriteMessage(STALE_ROOM)
                read()
            }

            classifyWriteFailure(failure) != WriteFailure.DEFINITIVE -> {
                showWriteMessage(UNCONFIRMED_CHANGE)
                read()
            }

            else -> {
                val field = (failure as? ApiError.Problem)?.fieldErrors?.firstOrNull { it.field == GUEST_COUNT_FIELD }
                if (field != null) guestCountError = field.message else showWriteMessage(failure.userMessage)
            }
        }
    }
}

/** SPEC §8.4: Suja → Limpa; Limpa → Inspecionada ou Suja (com a reprovação se a inspeção está pendente). */
private fun transitionsFor(status: RoomStatusResponse): List<HousekeepingTransition> =
    when (status.housekeepingStatus) {
        HousekeepingStatus.DIRTY -> {
            listOf(MARK_CLEAN)
        }

        HousekeepingStatus.CLEAN -> {
            if (status.inspectionPending) {
                listOf(MARK_INSPECTED, REJECT_INSPECTION, MARK_DIRTY)
            } else {
                listOf(MARK_INSPECTED, MARK_DIRTY)
            }
        }

        HousekeepingStatus.INSPECTED -> {
            listOf(MARK_DIRTY)
        }
    }

/** O `412` e o `428` (com corpo, `Problem`; sem corpo, `Unexpected`): a versão guardada não serve, relê. */
private fun ApiError.isStale() =
    this is ApiError.PreconditionFailed ||
        (this is ApiError.Problem && status == PRECONDITION_REQUIRED) ||
        (this is ApiError.Unexpected && status == PRECONDITION_REQUIRED)

private fun Exception.asApiError(): ApiError = this as? ApiError ?: ApiError.Network(this)
