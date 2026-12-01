package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.BusinessDay
import com.zeny.desktop.core.facade.EndOfDayPending
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.facade.ExportFile
import com.zeny.desktop.core.facade.ExportFormat
import com.zeny.desktop.core.facade.PendingCashierShift
import com.zeny.desktop.core.facade.PendingFnrhSubmission
import com.zeny.desktop.core.facade.PendingFolio
import com.zeny.desktop.core.facade.PendingReceipt
import com.zeny.desktop.core.facade.PendingRefund
import com.zeny.desktop.core.facade.RunIssue
import com.zeny.desktop.core.facade.RunStep
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.realtime.RealtimeEvent
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal const val PENDING_READ = "reporting.pending.read"
internal const val RUNS_READ = "endofday.runs.read"
internal const val FOLIOS_READ = "billing.folios.read"
internal const val RESERVATIONS_READ = "reservations.reservations.read"
internal const val CASHIER_OPERATE = "billing.cashier.operate"

/** O Gerente: as duas leituras do fechamento, as contas, as reservas e o caixa. */
internal val MANAGER = setOf(PENDING_READ, RUNS_READ, FOLIOS_READ, RESERVATIONS_READ, CASHIER_OPERATE)

internal const val ME_ID = "0190f000-0000-7000-8000-0000000000a1"
internal const val OTHER_OPERATOR = "0190f000-0000-7000-8000-0000000000a2"
internal const val FOLIO_ID = "0190f000-0000-7000-8000-0000000000b1"
internal const val RESERVATION_ID = "0190f000-0000-7000-8000-0000000000c1"
internal const val FOLIO_NUMBER = "F-SIGILO-0042"
internal const val RESERVATION_CODE = "R-SIGILO-0099"
internal const val RUN_ID = "0190f000-0000-7000-8000-0000000000f1"
internal const val RUN_OLD = "0190f000-0000-7000-8000-0000000000f2"
internal const val RUN_NEW = "0190f000-0000-7000-8000-0000000000f3"
internal const val EOD_TOPIC = "end-of-day"

internal val SAO_PAULO: ZoneId = ZoneId.of("America/Sao_Paulo")

internal fun day(n: Int): BusinessDate = BusinessDate(LocalDate.of(2026, 11, n))

internal fun folio(
    balance: String = "320.50",
    number: String = FOLIO_NUMBER,
    code: String = RESERVATION_CODE,
) = PendingFolio(FOLIO_ID, number, RESERVATION_ID, code, day(27), Money(BigDecimal(balance)))

internal fun cashierShift(operator: String = ME_ID) =
    PendingCashierShift(
        "0190f000-0000-7000-8000-0000000000d1",
        "T-7",
        "Recepção principal",
        day(26),
        Instant.parse("2026-11-26T10:15:00Z"),
        operator,
    )

internal fun fnrh(
    code: String? = RESERVATION_CODE,
    operation: String = "CHECK_IN",
    status: String = "FAILED",
    lastFailure: String? = "UNAVAILABLE",
) = PendingFnrhSubmission(
    RESERVATION_ID,
    code,
    operation,
    status,
    3,
    lastFailure,
    Instant.parse("2026-11-27T08:00:00Z"),
)

internal fun pix(
    amount: String = "150.00",
    method: String = "PIX",
) = PendingReceipt(
    "0190f000-0000-7000-8000-0000000000e1",
    FOLIO_ID,
    FOLIO_NUMBER,
    Money(BigDecimal(amount)),
    method,
    Instant.parse("2026-11-27T12:30:00Z"),
)

internal fun refund(
    amount: String = "40.00",
    method: String = "PIX",
) = PendingRefund(
    "0190f000-0000-7000-8000-0000000000f1",
    FOLIO_ID,
    FOLIO_NUMBER,
    Money(BigDecimal(amount)),
    method,
    Instant.parse("2026-11-27T13:45:00Z"),
)

internal fun pendingOf(
    folios: List<PendingFolio> = listOf(folio()),
    shifts: List<PendingCashierShift> = listOf(cashierShift()),
    fnrh: List<PendingFnrhSubmission> = listOf(fnrh()),
    receipts: List<PendingReceipt> = listOf(pix()),
    refunds: List<PendingRefund> = emptyList(),
) = EndOfDayPending(folios, shifts, fnrh, receipts, refunds)

/** 06:00Z é 03:00 em São Paulo. */
internal val STARTED: Instant = Instant.parse("2026-11-27T06:00:00Z")
internal val FINISHED: Instant = Instant.parse("2026-11-27T06:01:00Z")

internal fun runStep(
    name: String,
    position: Int,
    status: String = "COMPLETED",
    result: String? = "Feito",
    started: Boolean = true,
) = RunStep(name, position, status, 1, STARTED.takeIf { started }, FINISHED.takeIf { started }, result)

@Suppress("LongParameterList") // os campos da execução que os testes variam
internal fun eodRun(
    id: String = RUN_ID,
    date: BusinessDate = day(26),
    status: String = "COMPLETED",
    trigger: String = "AUTOMATIC",
    version: Long = 1,
    steps: List<RunStep> = listOf(runStep("Lançar diárias", 1)),
) = EndOfDayRun(id, date, status, trigger, STARTED, FINISHED.takeIf { status != "RUNNING" }, version, steps)

internal fun runIssue(
    id: String,
    kind: String = "CASHIER_SHIFT_OPEN",
    message: String = "Turno T-7 aberto",
    step: String? = "end-of-day-pending",
    resolved: Boolean = false,
) = RunIssue(id, kind, message, step, resolved, Instant.parse("2026-11-27T06:00:30Z"))

internal fun runEvent(
    id: String = RUN_ID,
    version: Long = 2,
) = RealtimeEvent.Message(EOD_TOPIC, "endofday.run", id, version)

/** Um `POST` do disparo (a data) ou da retomada (o id), com a [intent] e o token que ele levou. */
internal data class WriteCall(
    val target: String,
    val intent: Intent,
    val token: String?,
)

internal val NOTHING_PENDING = EndOfDayPending(emptyList(), emptyList(), emptyList(), emptyList())

/**
 * A porta do fechamento num teste: as pendências, o fuso, as execuções (por cursor), a execução por id, as pendências
 * da execução (por id e cursor), a data operacional, o stream, o disparo e a retomada e as leituras pedidas e as
 * canceladas.
 */
@Suppress("TooManyFunctions") // uma operação por leitura da porta, mais o stream
internal class FakeEndOfDaySource : EndOfDaySource {
    var pending: EndOfDayPending = pendingOf()
    var zone: ZoneId? = SAO_PAULO
    var pendingFailure: Exception? = null

    /** A próxima leitura das pendências espera até o teste liberar. */
    var hold: CompletableDeferred<Unit>? = null

    var pendingRequests = 0
    var cancelledReads = 0

    override suspend fun pending(): EndOfDayPending {
        pendingRequests++
        try {
            hold?.await()
        } catch (e: CancellationException) {
            cancelledReads++
            throw e
        }
        pendingFailure?.let { throw it }
        return pending
    }

    override suspend fun hotelZone(): ZoneId? = zone

    /** Cada pedido de exportação das pendências, na ordem; a falha, se houver, sobe no lugar dos bytes. */
    val exports = mutableListOf<ExportFormat>()
    var exportBytes: ByteArray = byteArrayOf(1, 2, 3)
    var exportFailure: Exception? = null

    override suspend fun exportPending(format: ExportFormat): ExportFile {
        exports += format
        exportFailure?.let { throw it }
        return ExportFile(exportBytes, format)
    }

    /** As páginas das execuções, pelo cursor pedido (nulo: a primeira). */
    val runPages = mutableMapOf<String?, Page<EndOfDayRun>>(null to Page(listOf(eodRun()), null))

    /** A execução por id; sem ela, a da primeira página com o mesmo id. */
    val runsById = mutableMapOf<String, EndOfDayRun>()

    /** As pendências da execução, pelo id e pelo cursor pedido. */
    val issuePages = mutableMapOf<Pair<String, String?>, Page<RunIssue>>()

    var runsFailure: Exception? = null
    var runFailure: Exception? = null

    /** Cada leitura da execução espera pelo próximo, quando há: o teste devolve as respostas na ordem que quiser. */
    val heldRuns = ArrayDeque<CompletableDeferred<EndOfDayRun>>()

    /** Cada leitura de uma página das execuções espera pelo próximo, quando há. */
    val heldRunPages = ArrayDeque<CompletableDeferred<Page<EndOfDayRun>>>()

    var businessDate: BusinessDate = day(27)

    val runsRequests = mutableListOf<String?>()
    val runRequests = mutableListOf<String>()
    val issuesRequests = mutableListOf<Pair<String, String?>>()
    val limits = mutableSetOf<Int>()

    var subscriptions = 0
    var activeSubscriptions = 0
    val subscribedTopics = mutableListOf<Set<String>>()
    private val subscribers = mutableListOf<Channel<RealtimeEvent>>()

    /** Cada assinatura ativa (a da aba e a da casca) recebe o evento. */
    fun emit(event: RealtimeEvent) {
        subscribers.toList().forEach { it.trySend(event) }
    }

    override suspend fun runs(
        cursor: String?,
        limit: Int,
    ): Page<EndOfDayRun> {
        runsRequests += cursor
        limits += limit
        heldRunPages.removeFirstOrNull()?.let { return it.await() }
        runsFailure?.let { throw it }
        return runPages[cursor] ?: Page(emptyList(), null)
    }

    override suspend fun run(id: String): EndOfDayRun {
        runRequests += id
        heldRuns.removeFirstOrNull()?.let { return it.await() }
        runFailure?.let { throw it }
        return runsById[id]
            ?: runPages.values.flatMap { it.items }.firstOrNull { it.id == id }
            ?: error("execução fora do servidor de mentira")
    }

    override suspend fun issues(
        runId: String,
        cursor: String?,
        limit: Int,
    ): Page<RunIssue> {
        issuesRequests += runId to cursor
        limits += limit
        return issuePages[runId to cursor] ?: Page(emptyList(), null)
    }

    override suspend fun businessDay(): BusinessDay {
        businessDayRequests++
        heldBusinessDates.removeFirstOrNull()?.let { return BusinessDay(it.await(), zone) }
        businessDayFailure?.let { throw it }
        return BusinessDay(businessDate, zone)
    }

    /** Cada leitura da data operacional espera pelo próximo, quando há. */
    val heldBusinessDates = ArrayDeque<CompletableDeferred<BusinessDate>>()

    var businessDayRequests = 0
    var businessDayFailure: Exception? = null

    /** Cada `POST` do disparo e da retomada, na ordem. */
    val starts = mutableListOf<WriteCall>()
    val resumes = mutableListOf<WriteCall>()

    /** A resposta (ou a falha) do disparo, pela data e pelo token; por padrão, a execução nova `RUNNING`. */
    var startResult: (BusinessDate, String?) -> EndOfDayRun = { date, _ ->
        eodRun(RUN_NEW, date, status = "RUNNING", trigger = "MANUAL")
    }

    /** A resposta (ou a falha) da retomada, pelo id e pelo token. */
    var resumeResult: (String, String?) -> EndOfDayRun = { id, _ -> eodRun(id, status = "RUNNING", version = 2) }

    /** Cada escrita espera pelo próximo, quando há. */
    val heldWrites = ArrayDeque<CompletableDeferred<Unit>>()

    /** As escritas canceladas enquanto esperavam. */
    var cancelledWrites = 0

    private suspend fun awaitHeldWrite() {
        val hold = heldWrites.removeFirstOrNull() ?: return
        try {
            hold.await()
        } catch (e: CancellationException) {
            cancelledWrites++
            throw e
        }
    }

    override fun start(
        date: BusinessDate,
        intent: Intent,
    ): ApprovableAction<EndOfDayRun> =
        ApprovableAction { token ->
            starts += WriteCall(date.toApi(), intent, token)
            awaitHeldWrite()
            ApiResponse(startResult(date, token), null, 201)
        }

    override fun resume(
        id: String,
        intent: Intent,
    ): ApprovableAction<EndOfDayRun> =
        ApprovableAction { token ->
            resumes += WriteCall(id, intent, token)
            awaitHeldWrite()
            ApiResponse(resumeResult(id, token), null, 200)
        }

    override fun events(topics: Set<String>): Flow<RealtimeEvent> =
        flow {
            subscriptions++
            activeSubscriptions++
            subscribedTopics += topics
            val events = Channel<RealtimeEvent>(Channel.UNLIMITED)
            subscribers += events
            try {
                for (event in events) emit(event)
            } finally {
                subscribers -= events
                activeSubscriptions--
            }
        }
}
