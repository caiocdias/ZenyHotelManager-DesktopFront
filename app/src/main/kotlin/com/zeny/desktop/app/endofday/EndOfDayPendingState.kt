package com.zeny.desktop.app.endofday

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.EndOfDayPending
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.design.export.ExportSaveResult
import com.zeny.desktop.design.export.FileExport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val FOLIOS_READ = "billing.folios.read"
private const val RESERVATIONS_READ = "reservations.reservations.read"
private const val CASHIER_OPERATE = "billing.cashier.operate"

/** Uma conta com saldo: "Abrir conta" com `billing.folios.read`, "Ver reserva" com a leitura das reservas. */
data class PendingFolioLine(
    val folioId: String,
    val reservationId: String,
    val text: String,
    val canOpenFolio: Boolean,
    val canOpenReservation: Boolean,
) {
    override fun toString(): String = "PendingFolioLine(folioId=$folioId)"
}

/** Um turno aberto: "Ir para o caixa" só no turno do próprio usuário e com `billing.cashier.operate`. */
data class PendingShiftLine(
    val shiftId: String,
    val text: String,
    val canGoToCashier: Boolean,
) {
    override fun toString(): String = "PendingShiftLine(shiftId=$shiftId)"
}

/** Um envio à FNRH: "Ver reserva" com a leitura das reservas e só se a reserva ainda existe. */
data class PendingFnrhLine(
    val reservationId: String,
    val text: String,
    val canOpenReservation: Boolean,
) {
    override fun toString(): String = "PendingFnrhLine(reservationId=$reservationId)"
}

/** Um Pix a alocar: "Abrir conta" com `billing.folios.read`. */
data class PendingPixLine(
    val folioId: String,
    val text: String,
    val canOpenFolio: Boolean,
) {
    override fun toString(): String = "PendingPixLine(folioId=$folioId)"
}

/** Uma devolução pelo provedor a alocar: "Abrir conta" com `billing.folios.read`. */
data class PendingRefundLine(
    val folioId: String,
    val text: String,
    val canOpenFolio: Boolean,
) {
    override fun toString(): String = "PendingRefundLine(folioId=$folioId)"
}

/** As listas como a aba as mostra, cada uma na ordem do servidor; [refunds] vazia não ganha seção. */
data class EndOfDayPendingView(
    val folios: List<PendingFolioLine>,
    val shifts: List<PendingShiftLine>,
    val fnrh: List<PendingFnrhLine>,
    val pix: List<PendingPixLine>,
    val refunds: List<PendingRefundLine> = emptyList(),
)

/**
 * A aba "Pendências" do fechamento: as contas com saldo, os turnos de caixa abertos, os envios à FNRH pendentes, os
 * Pix a alocar e as devoluções a alocar, numa leitura só, ao nascer e em [refresh] ("Atualizar" e "Tentar de novo");
 * a resposta de uma leitura superada é descartada. Os instantes vão no fuso do hotel, lido uma vez com sucesso (sem
 * ele, "—"). Cada ligação segue a permissão dela nas [permissions] da casca; "Ir para o caixa" só no turno cujo
 * operador é o [user] da casca, porque o app só tem a tela do turno do próprio usuário. Com o [export], "Salvar CSV"
 * e "Salvar XLSX" ([save]) pedem a exportação, abrem o "Salvar como…" e avisam onde o arquivo ficou; sem ele, a aba
 * não exporta. [close] cancela o que voa.
 */
class EndOfDayPendingState(
    private val source: EndOfDaySource,
    scope: CoroutineScope,
    permissions: Set<String>,
    private val user: SessionUser?,
    private val export: FileExport? = null,
) {
    private val readsFolios = FOLIOS_READ in permissions
    private val readsReservations = RESERVATIONS_READ in permissions
    private val operatesCashier = CASHIER_OPERATE in permissions
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var zone: ZoneId? = null
    private var generation = 0
    private var closed = false
    private var shownBefore = false
    private var saveJob: Job? = null

    var view by mutableStateOf<EndOfDayPendingView?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<ApiError?>(null)
        private set

    /** A aba oferece "Salvar CSV" e "Salvar XLSX". */
    val canExport: Boolean get() = export != null

    /** Há uma exportação em curso (o pedido ao servidor ou o "Salvar como…"). */
    var saving by mutableStateOf(false)
        private set

    /** O "Arquivo salvo em …" do último salvamento, ou `null`. */
    var savedMessage by mutableStateOf<String?>(null)
        private set

    /** A falha da última exportação, em pt-BR, ou `null`. */
    var exportError by mutableStateOf<String?>(null)
        private set

    init {
        refresh()
    }

    /**
     * Pede as pendências no [format] e abre o "Salvar como…" com `pendencias-do-fechamento.<ext>`. Cancelar o diálogo
     * não grava nem avisa; a falha do pedido ou da escrita vira [exportError]. Com uma exportação em curso, nada faz.
     */
    fun save(format: ExportFormat) {
        val target = export
        if (closed || target == null || saving) return
        saving = true
        savedMessage = null
        exportError = null
        saveJob =
            ownScope.launch {
                try {
                    val file = source.exportPending(format)
                    when (
                        val result =
                            target.save(
                                file.bytes,
                                "${EndOfDayText.PENDING_FILE_NAME}.${format.extension}",
                            )
                    ) {
                        is ExportSaveResult.Saved -> savedMessage = result.message
                        is ExportSaveResult.Failed -> exportError = result.message
                        ExportSaveResult.Cancelled -> Unit
                    }
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    exportError = (e as? ApiError ?: ApiError.Network(e)).userMessage
                } finally {
                    saving = false
                }
            }
    }

    /**
     * A aba "Pendências" voltou à vista (de "Execuções", onde o dia pode ter fechado): relê as listas. Na primeira vez
     * não relê, porque o estado já leu ao nascer.
     */
    fun onShown() {
        if (shownBefore) refresh() else shownBefore = true
    }

    /** Relê as quatro listas; a lista à vista fica até a nova chegar. */
    fun refresh() {
        if (closed) return
        val mine = ++generation
        loading = true
        error = null
        ownScope.launch {
            try {
                val pending = source.pending()
                val shown = viewOf(pending, hotelZone())
                currentCoroutineContext().ensureActive()
                if (mine == generation) view = shown
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) {
                    view = null
                    error = e as? ApiError ?: ApiError.Network(e)
                }
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String =
        "EndOfDayPendingState(loaded=${view != null}, loading=$loading, error=${error != null})"

    /** O fuso do hotel, lido uma vez com sucesso; a falha deixa os instantes como "—" e tenta na próxima leitura. */
    private suspend fun hotelZone(): ZoneId? {
        zone?.let { return it }
        return try {
            source.hotelZone().also { zone = it }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }
    }

    private fun viewOf(
        pending: EndOfDayPending,
        zone: ZoneId?,
    ) = EndOfDayPendingView(
        folios =
            pending.folios.map {
                PendingFolioLine(
                    it.folioId,
                    it.reservationId,
                    EndOfDayText.folio(it.folioNumber, it.reservationCode, it.departure, it.balance),
                    canOpenFolio = readsFolios,
                    canOpenReservation = readsReservations,
                )
            },
        shifts =
            pending.cashierShifts.map {
                PendingShiftLine(
                    it.shiftId,
                    EndOfDayText.shift(it.shiftNumber, it.cashPointName, it.openedOn, it.openedAt, zone),
                    canGoToCashier = operatesCashier && user != null && it.operatorId == user.id,
                )
            },
        fnrh =
            pending.fnrhSubmissions.map {
                PendingFnrhLine(
                    it.reservationId,
                    EndOfDayText.fnrh(it.reservationCode, it.operation, it.status, it.attempts, it.lastFailure),
                    canOpenReservation = readsReservations && it.reservationCode != null,
                )
            },
        pix =
            pending.receipts.map {
                PendingPixLine(
                    it.folioId,
                    EndOfDayText.pix(it.folioNumber, it.amount, it.method, it.confirmedAt, zone),
                    canOpenFolio = readsFolios,
                )
            },
        refunds =
            pending.refunds.map {
                PendingRefundLine(
                    it.folioId,
                    EndOfDayText.refund(it.folioNumber, it.amount, it.method, it.settledAt, zone),
                    canOpenFolio = readsFolios,
                )
            },
    )
}
