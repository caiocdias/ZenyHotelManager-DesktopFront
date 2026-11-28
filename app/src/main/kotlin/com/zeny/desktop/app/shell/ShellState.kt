package com.zeny.desktop.app.shell

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.zeny.desktop.app.files.decodeImage
import com.zeny.desktop.app.session.ServerConnection
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.HotelInfo
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.design.input.DateInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import java.util.Set as JavaSet

private const val UNCONFIGURED_HOTEL = "Hotel ainda não configurado"
private const val UNKNOWN_HOTEL = "Hotel"
private const val CASHIER_OPERATE = "billing.cashier.operate"
private const val RUNS_READ = "endofday.runs.read"
private const val END_OF_DAY_TOPIC = "end-of-day"
private const val RUN_EVENT = "endofday.run"

/** O usuário do `me` desta sessão, para quem a casca entrega as áreas (o autor "o próprio usuário"). */
data class SessionUser(
    val id: String,
    val name: String,
) {
    override fun toString(): String = "SessionUser(id=$id)"
}

/** O indicador de turno do topo da casca. */
sealed interface ShiftIndicator {
    /** Sem `billing.cashier.operate` no conjunto, sem porta do caixa na conexão, ou antes da leitura. */
    data object Hidden : ShiftIndicator

    /** A leitura do turno corrente falhou: o topo não afirma nada. */
    data object Unknown : ShiftIndicator

    data object None : ShiftIndicator

    data class Open(
        val number: String,
        val cashPointName: String,
    ) : ShiftIndicator
}

/**
 * Estado da casca: usuário e áreas (`me`), data operacional e nome do hotel, lidos ao nascer e a cada `reload`.
 * Falha em `me` ou na data vira `error` (com "Tentar de novo"); o nome do hotel é independente: leitura negada
 * (o `403` da Governanta) ou falha dá só o nome genérico, sem impedir a data nem o menu. Quem cria chama
 * `close()` quando a casca sai de cena. [restoreArea] (a área aberta na casca da sessão anterior) só abre depois
 * que o `me` desta sessão a confirma no menu. O indicador de turno ([shift]) é lido depois do `me` e da data, num job
 * à parte como o nome do hotel, e só com `billing.cashier.operate` no conjunto: a falha dele não vira `error`.
 * Com `endofday.runs.read` no conjunto e a porta do fechamento na conexão, a casca assina o tópico `end-of-day` (a
 * assinatura nasce com o conjunto e termina no `reload` e no `close`) e, no primeiro `ready` da assinatura, a cada
 * `endofday.run` e a cada `reset`, relê só a data operacional do topo, em qualquer área ([refreshBusinessDate]). Com
 * qualquer conjunto, a data também é relida ao abrir uma área ([select]) e quando a área pede (a governança, ao ver
 * tarefa de data mais nova); só a releitura mais recente vale.
 */
@Suppress("TooManyFunctions") // as leituras da casca: me, data, hotel (nome e logotipo), turno e o fechamento do dia
class ShellState(
    private val connection: ServerConnection,
    private val devMode: Boolean,
    private val scope: CoroutineScope,
    private var restoreArea: Area? = null,
    private val decoding: CoroutineContext = Dispatchers.Default,
) {
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<ApiError?>(null)
        private set
    var hotelName by mutableStateOf("")
        private set

    /**
     * O logotipo do hotel no topo; nulo sem `logoFileId`, sem a porta do logotipo, com a leitura negada ou falha, e
     * com bytes que não são uma imagem aceita (o topo mostra só o nome, sem erro).
     */
    var logo by mutableStateOf<ImageBitmap?>(null)
        private set

    /** `dd/MM/aaaa`, direto da data de negócio, sem fuso. */
    var businessDate by mutableStateOf("")
        private set
    var userName by mutableStateOf("")
        private set

    /** Áreas do menu, com `true` quando já têm tela (`visibleAreas`). */
    var areas by mutableStateOf<List<Pair<Area, Boolean>>>(emptyList())
        private set
    var selected by mutableStateOf<Area?>(null)
        private set

    /**
     * As permissões efetivas do `me` desta sessão, numa cópia imutável: a fonte única das áreas e do topo (ADR 0013).
     * Nulas do início de cada `reload` até o `me` e a data darem certo, e com `error`.
     */
    var permissions by mutableStateOf<Set<String>?>(null)
        private set

    /** O usuário do `me` que deu certo; nulo sempre que as [permissions] são. */
    var user by mutableStateOf<SessionUser?>(null)
        private set

    /** O turno do usuário no topo; [ShiftIndicator.Hidden] do início de cada `reload` até a leitura dele. */
    var shift by mutableStateOf<ShiftIndicator>(ShiftIndicator.Hidden)
        private set

    private var load: Job? = null
    private var hotelRead: Job? = null
    private var shiftRead: Job? = null
    private var endOfDayEvents: Job? = null
    private var dateRead: Job? = null
    private var closed = false

    init {
        reload()
    }

    /**
     * Relê tudo; leituras anteriores ainda em voo são canceladas e não sobrescrevem as novas. O nome do hotel
     * corre à parte: `loading` e `error` dependem só de `me` e da data.
     */
    fun reload() {
        if (closed) return
        load?.cancel()
        hotelRead?.cancel()
        shiftRead?.cancel()
        endOfDayEvents?.cancel()
        dateRead?.cancel()
        loading = true
        error = null
        permissions = null
        user = null
        shift = ShiftIndicator.Hidden
        readHotel()
        load =
            scope.launch {
                try {
                    val me = connection.me()
                    val date = connection.businessDate()
                    userName = me.name
                    areas = visibleAreas(me.permissions, IMPLEMENTED_AREAS, devMode)
                    val read = JavaSet.copyOf(me.permissions)
                    businessDate = DateInput.format(date)
                    restoreArea?.let { selected = it }
                    restoreArea = null
                    if (selected !in openableAreas()) selected = null
                    // Por último: nenhuma falha da carga deixa o conjunto ao lado do `error`.
                    permissions = read
                    user = SessionUser(me.userId, me.name)
                    readShift(read)
                    listenEndOfDay(read)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    // Cancelamento desta carga se propaga; um vindo da chamada (tempo esgotado) é falha comum.
                    currentCoroutineContext().ensureActive()
                    permissions = null
                    user = null
                    error = e as? ApiError ?: ApiError.Network(e)
                }
                loading = false
            }
    }

    /** Fim da casca (logout, sessão encerrada): cancela as leituras em voo e não aceita outro `reload`. */
    fun close() {
        closed = true
        load?.cancel()
        hotelRead?.cancel()
        shiftRead?.cancel()
        endOfDayEvents?.cancel()
        dateRead?.cancel()
    }

    /**
     * Relê o nome e o logotipo do topo (a aba "Dados" da Gestão chama depois de salvar); a leitura anterior em voo é
     * cancelada. Não faz nada depois do [close].
     */
    fun refreshHotel() {
        if (closed) return
        hotelRead?.cancel()
        readHotel()
    }

    /**
     * Relê o turno do topo (a área de caixa chama depois de abrir ou fechar um turno); a leitura anterior em voo é
     * cancelada. Não faz nada depois do [close], antes do conjunto ou sem `billing.cashier.operate` nele.
     */
    fun refreshShift() {
        if (closed) return
        readShift(permissions ?: return)
    }

    /**
     * Relê só a data operacional do topo, num job à parte: a leitura anterior em voo é cancelada, e a falha mantém a
     * data mostrada (não vira `error`). Não faz nada depois do [close] nem antes do conjunto.
     */
    internal fun refreshBusinessDate() {
        if (closed || permissions == null) return
        dateRead?.cancel()
        dateRead =
            scope.launch {
                val date =
                    try {
                        connection.businessDate()
                    } catch (
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        return@launch
                    }
                // A resposta de uma leitura cancelada (reload, close ou outra releitura) não sobrescreve a data.
                currentCoroutineContext().ensureActive()
                businessDate = DateInput.format(date)
            }
    }

    /**
     * Só áreas com tela podem ser abertas; as "(em breve)" ficam só no menu. Abrir uma área relê a data operacional do
     * topo ([refreshBusinessDate]), com qualquer conjunto: sem `endofday.runs.read`, é por aqui que a virada aparece.
     */
    fun select(area: Area) {
        if (area !in openableAreas()) return
        selected = area
        refreshBusinessDate()
    }

    private fun openableAreas() = areas.filter { (_, implemented) -> implemented }.map { it.first }

    private fun readShift(read: Set<String>) {
        val cashier = connection.cashierSource()
        if (CASHIER_OPERATE !in read || cashier == null) return
        shiftRead?.cancel()
        shiftRead =
            scope.launch {
                val value =
                    try {
                        cashier.currentShift()?.let { ShiftIndicator.Open(it.number, it.cashPointName) }
                            ?: ShiftIndicator.None
                    } catch (
                        @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                    ) {
                        currentCoroutineContext().ensureActive()
                        ShiftIndicator.Unknown
                    }
                // A resposta de uma leitura cancelada (reload, close ou outra releitura) não sobrescreve o valor.
                currentCoroutineContext().ensureActive()
                shift = value
            }
    }

    private fun listenEndOfDay(read: Set<String>) {
        val endOfDay = connection.endOfDaySource()
        if (RUNS_READ !in read || endOfDay == null) return
        endOfDayEvents =
            scope.launch {
                // O primeiro `ready` cobre a execução publicada entre a leitura da data e o stream ficar pronto.
                var readySeen = false
                try {
                    endOfDay.events(setOf(END_OF_DAY_TOPIC)).collect { event ->
                        val firstReady = event == RealtimeEvent.Ready && !readySeen
                        if (event == RealtimeEvent.Ready) readySeen = true
                        if (firstReady || event == RealtimeEvent.Reset || event.isRunChange()) refreshBusinessDate()
                    }
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
                ) {
                    // O fim da assinatura só tira a releitura automática da data; a casca segue.
                    currentCoroutineContext().ensureActive()
                }
            }
    }

    private fun RealtimeEvent.isRunChange() =
        this is RealtimeEvent.Message && topic == END_OF_DAY_TOPIC && type == RUN_EVENT

    private fun readHotel() {
        hotelRead =
            scope.launch {
                val info = readHotelInfo()
                // A resposta de uma leitura cancelada (reload, close ou outra releitura) não sobrescreve o topo.
                currentCoroutineContext().ensureActive()
                hotelName = info?.let(::nameOf) ?: UNKNOWN_HOTEL
                val read = info?.let { readLogo(it.logoFileId) }
                currentCoroutineContext().ensureActive()
                logo = read
            }
    }

    private fun nameOf(info: HotelInfo): String =
        info.tradeName ?: if (info.configured) UNKNOWN_HOTEL else UNCONFIGURED_HOTEL

    private suspend fun readHotelInfo(): HotelInfo? =
        try {
            connection.hotel()
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    /** O logotipo decodificado, ou `null` por qualquer razão de não haver um (nunca derruba a casca). */
    private suspend fun readLogo(fileId: String?): ImageBitmap? {
        val source = connection.hotelSettingsSource()
        if (fileId == null || source == null) return null
        return try {
            val bytes = source.downloadLogo(fileId)
            withContext(decoding) { decodeImage(bytes) }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
    }
}
