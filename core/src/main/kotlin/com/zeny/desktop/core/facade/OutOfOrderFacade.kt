package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.BusinessDate
import com.zeny.desktop.sdk.client.RoomsApi
import com.zeny.desktop.sdk.model.ListOutOfOrderPeriodsParamKind
import com.zeny.desktop.sdk.model.OpenOutOfOrderRequest
import com.zeny.desktop.sdk.model.OutOfOrderRequestBody
import com.zeny.desktop.sdk.model.OutOfOrderResponse
import de.quati.kotlin.util.Option
import java.time.temporal.ChronoUnit
import kotlin.uuid.Uuid

private const val MAX_REASON_LENGTH = 500
private const val MAX_RESPONSIBLE_LENGTH = 120
private const val MAX_PERIOD_DAYS = 365L
private const val DEFAULT_LIMIT = 50

/** O tipo do bloqueio: fora de ordem (OOO) ou fora de serviço (OOS). */
enum class BlockKind { OUT_OF_ORDER, OUT_OF_SERVICE }

/** A situação de governança em que a UH volta quando o bloqueio é liberado. */
enum class ReturnHousekeeping { DIRTY, CLEAN, INSPECTED }

/** Os filtros da lista; nulo não é enviado. */
data class OutOfOrderFilter(
    val from: BusinessDate?,
    val to: BusinessDate?,
    val kind: BlockKind?,
)

/** A abertura de um bloqueio. Motivo e responsável (dado pessoal) ficam fora do `toString`. */
data class OutOfOrderInput(
    val kind: BlockKind,
    val startsOn: BusinessDate,
    val endsOn: BusinessDate,
    val reason: String,
    val responsible: String,
    val returnStatus: ReturnHousekeeping,
) {
    override fun toString(): String =
        "OutOfOrderInput(kind=$kind, startsOn=${startsOn.toApi()}, endsOn=${endsOn.toApi()}, returnStatus=$returnStatus)"
}

/** A edição de um bloqueio: o corpo inteiro, sem o tipo (que não muda). */
data class OutOfOrderEdit(
    val startsOn: BusinessDate,
    val endsOn: BusinessDate,
    val reason: String,
    val responsible: String,
    val returnStatus: ReturnHousekeeping,
) {
    override fun toString(): String =
        "OutOfOrderEdit(startsOn=${startsOn.toApi()}, endsOn=${endsOn.toApi()}, returnStatus=$returnStatus)"
}

/** O período com o `ETag` da leitura, que a edição devolve no `If-Match`. */
data class OutOfOrderVersion(
    val period: OutOfOrderResponse,
    val etag: String,
) {
    override fun toString(): String =
        "OutOfOrderVersion(periodId=${period.id}, roomId=${period.roomId}, version=${period.version}, etag=$etag)"
}

/**
 * Os bloqueios de UH (OOO e OOS). Nenhuma escrita leva `Idempotency-Key`; a repetição aprovada leva só o
 * `X-Approval-Token`. As recusas locais (id fora de UUID, motivo ou responsável fora das regras, datas incoerentes)
 * lançam ao montar a ação, antes da rede, sem o valor na mensagem.
 */
class OutOfOrderFacade internal constructor(
    private val rooms: RoomsApi,
    private val executor: ApiExecutor,
) {
    /** Uma página dos períodos que bloqueiam algum dia do intervalo; `nextCursor` em branco é o fim. */
    suspend fun page(
        filter: OutOfOrderFilter,
        cursor: String?,
        limit: Int = DEFAULT_LIMIT,
    ): Page<OutOfOrderResponse> {
        val from = filter.from
        val to = filter.to
        if (from != null && to != null && to.value.isBefore(from.value)) {
            throw LocalValidationException("intervalo invertido")
        }
        val kind = filter.kind?.let { ListOutOfOrderPeriodsParamKind.valueOf(it.name) }
        val page =
            executor
                .execute {
                    rooms.listOutOfOrderPeriods(from?.toApi(), to?.toApi(), null, kind, cursor, limit, it.headers)
                }.value
        val next = (page.nextCursor as? Option.Some)?.value?.takeIf { it.isNotBlank() }
        return Page(page.items, next)
    }

    /** O período com o `ETag`; sem `ETag`, o servidor quebrou o contrato: `IncompatibleResponse`. */
    suspend fun period(
        roomId: String,
        periodId: String,
    ): OutOfOrderVersion {
        val room = uuidOf(roomId)
        val period = uuidOf(periodId)
        val response = executor.execute { rooms.getOutOfOrder(room, period, it.headers) }
        val etag =
            response.etag?.takeIf { it.isNotBlank() }
                ?: throw ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException("sem ETag")))
        return OutOfOrderVersion(response.value, etag)
    }

    /** Abre o bloqueio; `returnStatus` vai sempre explícito (o padrão do servidor é `DIRTY`). */
    fun open(
        roomId: String,
        input: OutOfOrderInput,
    ): ApprovableAction<OutOfOrderResponse> {
        val room = uuidOf(roomId)
        val reason = checkedText(input.reason, MAX_REASON_LENGTH, "motivo")
        val responsible = checkedText(input.responsible, MAX_RESPONSIBLE_LENGTH, "responsável")
        checkRange(input.startsOn, input.endsOn)
        val request =
            OpenOutOfOrderRequest(
                endsOn = input.endsOn.toApi(),
                kind = OpenOutOfOrderRequest.Kind.fromSerial(input.kind.name),
                reason = reason,
                responsible = responsible,
                returnStatus = Option.Some(OpenOutOfOrderRequest.ReturnStatus.fromSerial(input.returnStatus.name)),
                startsOn = input.startsOn.toApi(),
            )
        return executor.approvableWithoutKey { rooms.openOutOfOrder(room, it.approvalToken, request, it.headers) }
    }

    /** Troca o período inteiro (PUT), com o `ETag` de [current] no `If-Match`; `ETag` em branco lança antes da rede. */
    fun update(
        current: OutOfOrderVersion,
        edit: OutOfOrderEdit,
    ): ApprovableAction<OutOfOrderResponse> {
        if (current.etag.isBlank()) throw LocalValidationException("versão do bloqueio sem ETag")
        val reason = checkedText(edit.reason, MAX_REASON_LENGTH, "motivo")
        val responsible = checkedText(edit.responsible, MAX_RESPONSIBLE_LENGTH, "responsável")
        checkRange(edit.startsOn, edit.endsOn)
        val room = current.period.roomId
        val period = current.period.id
        val request =
            OutOfOrderRequestBody(
                endsOn = edit.endsOn.toApi(),
                reason = reason,
                responsible = responsible,
                returnStatus = OutOfOrderRequestBody.ReturnStatus.fromSerial(edit.returnStatus.name),
                startsOn = edit.startsOn.toApi(),
            )
        return executor.approvableWithoutKey {
            rooms.updateOutOfOrder(room, period, current.etag, it.approvalToken, request, it.headers)
        }
    }

    /** Libera o bloqueio na data operacional; sem corpo, sem `If-Match` (liberar de novo não muda nada). */
    fun release(
        roomId: String,
        periodId: String,
    ): ApprovableAction<OutOfOrderResponse> {
        val room = uuidOf(roomId)
        val period = uuidOf(periodId)
        return executor.approvableWithoutKey { rooms.releaseOutOfOrder(room, period, it.approvalToken, it.headers) }
    }

    private fun checkedText(
        value: String,
        max: Int,
        name: String,
    ): String {
        val text = value.trim()
        if (text.isEmpty() || text.length > max) throw LocalValidationException("$name fora das regras")
        return text
    }

    private fun checkRange(
        start: BusinessDate,
        end: BusinessDate,
    ) {
        if (end.value.isBefore(start.value)) throw LocalValidationException("fim antes do início")
        if (ChronoUnit.DAYS.between(start.value, end.value) + 1 > MAX_PERIOD_DAYS) {
            throw LocalValidationException("período acima de 365 dias")
        }
    }

    private fun uuidOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw IllegalArgumentException("id inválido")
}
