package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.sdk.client.ReportingApi
import com.zeny.desktop.sdk.model.PendingCashierShiftResponse
import com.zeny.desktop.sdk.model.PendingFnrhSubmissionResponse
import com.zeny.desktop.sdk.model.PendingFolioResponse
import com.zeny.desktop.sdk.model.PendingReceiptRequestResponse
import de.quati.kotlin.util.Option
import java.time.Instant

/** Uma conta com saldo (positivo: o hóspede deve). O número da conta e o código da reserva ficam fora do `toString`. */
data class PendingFolio(
    val folioId: String,
    val folioNumber: String,
    val reservationId: String,
    val reservationCode: String,
    val departure: BusinessDate,
    val balance: Money,
) {
    override fun toString(): String = "PendingFolio(folioId=$folioId, departure=${departure.toApi()})"
}

/** Um turno de caixa aberto, de qualquer data e de qualquer operador. O [operatorId] fica fora do `toString`. */
data class PendingCashierShift(
    val shiftId: String,
    val shiftNumber: String,
    val cashPointName: String,
    val openedOn: BusinessDate,
    val openedAt: Instant,
    val operatorId: String,
) {
    override fun toString(): String = "PendingCashierShift(shiftId=$shiftId, openedOn=${openedOn.toApi()})"
}

/**
 * Um envio à FNRH pendente; [reservationCode] é nulo quando a reserva não existe mais. [operation], [status] e
 * [lastFailure] são enums extensíveis do contrato, como o servidor os manda. O código da reserva fica fora do
 * `toString`.
 */
data class PendingFnrhSubmission(
    val reservationId: String,
    val reservationCode: String?,
    val operation: String,
    val status: String,
    val attempts: Int,
    val lastFailure: String?,
    val createdAt: Instant,
) {
    override fun toString(): String =
        "PendingFnrhSubmission(reservationId=$reservationId, operation=$operation, status=$status)"
}

/** Um recebimento confirmado ainda não alocado na conta (o Pix a alocar). O número da conta fica fora do `toString`. */
data class PendingReceipt(
    val receiptRequestId: String,
    val folioId: String,
    val folioNumber: String,
    val amount: Money,
    val method: String,
    val confirmedAt: Instant,
) {
    override fun toString(): String = "PendingReceipt(receiptRequestId=$receiptRequestId, method=$method)"
}

/** As quatro listas do que impede, ou merece atenção antes de, fechar o dia; qualquer uma pode vir vazia. */
data class EndOfDayPending(
    val folios: List<PendingFolio>,
    val cashierShifts: List<PendingCashierShift>,
    val fnrhSubmissions: List<PendingFnrhSubmission>,
    val receipts: List<PendingReceipt>,
)

/**
 * O fechamento do dia: as pendências antes de fechar (`reporting.pending.read`; o servidor decide). Valores, datas e
 * instantes fora do contrato são `IncompatibleResponse`, sem o valor na mensagem; o valor é lido sem arredondar.
 */
class EndOfDayFacade internal constructor(
    private val reporting: ReportingApi,
    private val executor: ApiExecutor,
) {
    /** As contas com saldo, os turnos abertos, os envios à FNRH pendentes e os Pix a alocar, numa leitura só. */
    suspend fun pending(): EndOfDayPending {
        val response = executor.execute { reporting.getEndOfDayPending(it.headers) }.value
        return EndOfDayPending(
            folios = response.folios.map(::folioOf),
            cashierShifts = response.cashierShifts.map(::shiftOf),
            fnrhSubmissions = response.fnrhSubmissions.map(::fnrhOf),
            receipts = response.receiptRequests.map(::receiptOf),
        )
    }

    private fun folioOf(it: PendingFolioResponse) =
        PendingFolio(
            folioId = it.folioId.toString(),
            folioNumber = it.folioNumber,
            reservationId = it.reservationId.toString(),
            reservationCode = it.reservationCode,
            departure = dateOf(it.departure),
            balance = moneyOf(it.balance),
        )

    private fun shiftOf(it: PendingCashierShiftResponse) =
        PendingCashierShift(
            shiftId = it.shiftId.toString(),
            shiftNumber = it.shiftNumber,
            cashPointName = it.cashPointName,
            openedOn = dateOf(it.openedOn),
            openedAt = instantOf(it.openedAt),
            operatorId = it.operatorId.toString(),
        )

    private fun fnrhOf(it: PendingFnrhSubmissionResponse) =
        PendingFnrhSubmission(
            reservationId = it.reservationId.toString(),
            reservationCode = it.reservationCode.orNull(),
            operation = it.operation,
            status = it.status,
            attempts = it.attempts,
            lastFailure = it.lastFailure.orNull(),
            createdAt = instantOf(it.createdAt),
        )

    private fun receiptOf(it: PendingReceiptRequestResponse) =
        PendingReceipt(
            receiptRequestId = it.receiptRequestId.toString(),
            folioId = it.folioId.toString(),
            folioNumber = it.folioNumber,
            amount = moneyOf(it.amount),
            method = it.method,
            confirmedAt = instantOf(it.confirmedAt),
        )
}

private fun moneyOf(text: String): Money =
    try {
        Money.parse(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("valor ilegível")
    }

private fun dateOf(text: String): BusinessDate =
    try {
        BusinessDate.parse(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("data ilegível")
    }

private fun instantOf(text: String): Instant =
    try {
        parseApiInstant(text)
    } catch (_: IllegalArgumentException) {
        throw unreadable("instante ilegível")
    }

/** Fora do contrato, sem o valor na mensagem. */
private fun unreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))

private fun Option<String?>.orNull(): String? = (this as? Option.Some)?.value
