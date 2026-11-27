package com.zeny.desktop.app.endofday

import com.zeny.desktop.core.facade.EndOfDayPending
import com.zeny.desktop.core.facade.PendingCashierShift
import com.zeny.desktop.core.facade.PendingFnrhSubmission
import com.zeny.desktop.core.facade.PendingFolio
import com.zeny.desktop.core.facade.PendingReceipt
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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

internal fun pendingOf(
    folios: List<PendingFolio> = listOf(folio()),
    shifts: List<PendingCashierShift> = listOf(cashierShift()),
    fnrh: List<PendingFnrhSubmission> = listOf(fnrh()),
    receipts: List<PendingReceipt> = listOf(pix()),
) = EndOfDayPending(folios, shifts, fnrh, receipts)

internal val NOTHING_PENDING = EndOfDayPending(emptyList(), emptyList(), emptyList(), emptyList())

/** A porta do fechamento num teste: as pendências, o fuso, as leituras pedidas e as canceladas. */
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
}
