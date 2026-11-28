package com.zeny.desktop.core.facade

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.http.ApiExecutor
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.http.ResponseFormatException
import com.zeny.desktop.core.types.Money
import com.zeny.desktop.core.types.parseApiInstant
import com.zeny.desktop.sdk.client.HousekeepingApi
import com.zeny.desktop.sdk.model.DamageChargeRequest
import com.zeny.desktop.sdk.model.DamageReportRequest
import com.zeny.desktop.sdk.model.DamageReportResponse
import com.zeny.desktop.sdk.model.DamageReviewRequest
import com.zeny.desktop.sdk.model.DamageWaiverRequest
import de.quati.kotlin.util.Option
import java.math.BigDecimal
import java.time.Instant
import kotlin.uuid.Uuid

/** Os limites do contrato: textos de até 500 caracteres; dinheiro com até 2 casas e até 99999.99. */
private const val MAX_TEXT = 500
private const val MONEY_SCALE = 2
private val MAX_MONEY = BigDecimal("99999.99")

/** A versão no `ETag` forte do servidor: `"7"`. */
private val DAMAGE_VERSION_TAG = Regex("^\"(\\d{1,19})\"$")

/**
 * Um dano: numa UH ([roomId]) ou numa área comum ([areaId]), um dos dois. [status] e [source] são enums extensíveis do
 * contrato, como o servidor os manda. [reservationId], [folioId] e [postingId] só vêm para quem gere os danos.
 * [version] é a do `ETag`: nula nas linhas da lista, a do `ETag` na leitura por id, no registro e nas ações. Os textos
 * livres (descrição e motivo da dispensa) ficam fora do `toString`.
 */
data class DamageReport(
    val id: String,
    val roomId: String?,
    val areaId: String?,
    val description: String,
    val estimatedCost: Money?,
    val finalAmount: Money?,
    val transactionCodeId: String?,
    val reservationId: String?,
    val folioId: String?,
    val postingId: String?,
    val status: String,
    val source: String,
    val waiverReason: String?,
    val occurredAt: Instant,
    val version: Long?,
) {
    override fun toString(): String = "DamageReport(id=$id, status=$status, source=$source, version=$version)"
}

/** O registro de um dano: a UH ([roomId]) ou a área ([areaId]), exatamente um; a descrição fora do `toString`. */
data class DamageRequest(
    val roomId: String?,
    val areaId: String?,
    val description: String,
    val estimatedCost: Money?,
) {
    override fun toString(): String = "DamageRequest(roomId=$roomId, areaId=$areaId)"
}

/**
 * A revisão de um dano: o valor final, o código de lançamento e o vínculo. A revisão substitui o vínculo inteiro:
 * [reservationId] é o atual (o lido do dano) para mantê-lo, e nulo só para retirá-lo.
 */
data class DamageReview(
    val finalAmount: Money,
    val transactionCodeId: String,
    val reservationId: String?,
)

/**
 * Os danos: a lista e a leitura por id (`housekeeping.damages.manage`, ou `housekeeping.occurrences.report` com `OWN`,
 * só os próprios), o registro (`housekeeping.occurrences.report`) e as ações de quem gere (revisão, cobrança e
 * dispensa), com o `If-Match` da versão. Nenhuma escrita tem `Idempotency-Key` (o contrato não a declara). O dinheiro
 * vai como texto decimal com ponto; os textos vão aparados. O obrigatório vazio, o acima do limite, o valor fora da
 * faixa ou com mais de 2 casas, os dois locais ou nenhum e o id do pedido que não é UUID lançam
 * [LocalValidationException] antes da rede, sem o valor na mensagem. `412` sobe como `ApiError.PreconditionFailed`; o
 * `428`, como o `Problem`. Instantes ou valores fora do contrato, o `ETag` sem versão e o id do dano que não é UUID
 * (vem do servidor) são `IncompatibleResponse`.
 */
class DamageReportsFacade internal constructor(
    private val housekeeping: HousekeepingApi,
    private val executor: ApiExecutor,
) {
    /** Uma página dos danos, do fato mais recente, na ordem do servidor; as linhas vêm com a versão nula. */
    suspend fun damages(
        cursor: String?,
        limit: Int,
    ): Page<DamageReport> {
        val page =
            executor
                .execute { housekeeping.listDamageReports(cursor = cursor, limit = limit, block = it.headers) }
                .value
        return Page(page.items.map { damageOf(it, null) }, page.nextCursor.orNull()?.takeIf { it.isNotBlank() })
    }

    /** O dano [id] com a versão do `ETag`; inexistente (ou de outro usuário com `OWN`): `404`. */
    suspend fun damage(id: String): DamageReport {
        val uuid = damageIdOf(id)
        return versioned(executor.execute { housekeeping.getDamageReport(uuid, it.headers) })
    }

    /** Registra o dano (`201`, `REPORTED`); numa UH ocupada, o servidor vincula a reserva hospedada nela. */
    suspend fun register(input: DamageRequest): DamageReport {
        if ((input.roomId == null) == (input.areaId == null)) {
            throw LocalValidationException("escolha a UH ou a área, só uma")
        }
        val body =
            DamageReportRequest(
                roomId = input.roomId?.let { Option.Some(requestIdOf(it, "UH")) } ?: Option.Undefined,
                areaId = input.areaId?.let { Option.Some(requestIdOf(it, "área")) } ?: Option.Undefined,
                description = required(input.description, "a descrição"),
                estimatedCost =
                    input.estimatedCost?.let { Option.Some(moneyOf(it, BigDecimal.ZERO, "o custo estimado")) }
                        ?: Option.Undefined,
            )
        return versioned(executor.execute { housekeeping.registerDamageReport(body, it.headers) })
    }

    /** Revisa o dano (`REVIEWED`) com o valor final, o código e o vínculo como dados (nulo retira). */
    suspend fun review(
        id: String,
        version: Long,
        input: DamageReview,
    ): DamageReport {
        val uuid = damageIdOf(id)
        val body =
            DamageReviewRequest(
                finalAmount = moneyOf(input.finalAmount, BigDecimal("0.01"), "o valor final"),
                transactionCodeId = requestIdOf(input.transactionCodeId, "código de lançamento"),
                reservationId = Option.Some(input.reservationId?.let { requestIdOf(it, "reserva") }),
            )
        return versioned(executor.execute { housekeeping.reviewDamageReport(uuid, tagOf(version), body, it.headers) })
    }

    /** Cobra o dano revisado na conta aberta [folioId] da reserva vinculada (`CHARGED`). */
    suspend fun charge(
        id: String,
        version: Long,
        folioId: String,
    ): DamageReport {
        val uuid = damageIdOf(id)
        val body = DamageChargeRequest(requestIdOf(folioId, "conta"))
        return versioned(executor.execute { housekeeping.chargeDamageReport(uuid, tagOf(version), body, it.headers) })
    }

    /** Dispensa o dano com o motivo (`WAIVED`), sem lançar. */
    suspend fun waive(
        id: String,
        version: Long,
        reason: String,
    ): DamageReport {
        val uuid = damageIdOf(id)
        val body = DamageWaiverRequest(required(reason, "o motivo"))
        return versioned(executor.execute { housekeeping.waiveDamageReport(uuid, tagOf(version), body, it.headers) })
    }

    private fun versioned(response: ApiResponse<DamageReportResponse>): DamageReport {
        val version =
            response.etag
                ?.let { DAMAGE_VERSION_TAG.matchEntire(it.trim()) }
                ?.groupValues
                ?.get(1)
                ?.toLongOrNull()
                ?: throw damageUnreadable("sem a versão no ETag")
        return damageOf(response.value, version)
    }
}

private fun damageOf(
    it: DamageReportResponse,
    version: Long?,
) = DamageReport(
    id = it.id.toString(),
    roomId = it.roomId.orNull()?.toString(),
    areaId = it.areaId.orNull()?.toString(),
    description = it.description,
    estimatedCost = it.estimatedCost.orNull()?.let(::responseMoneyOf),
    finalAmount = it.finalAmount.orNull()?.let(::responseMoneyOf),
    transactionCodeId = it.transactionCodeId.orNull()?.toString(),
    reservationId = it.reservationId.orNull()?.toString(),
    folioId = it.folioId.orNull()?.toString(),
    postingId = it.postingId.orNull()?.toString(),
    status = it.status,
    source = it.source,
    waiverReason = it.waiverReason.orNull(),
    occurredAt = damageInstantOf(it.occurredAt),
    version = version,
)

/** O texto obrigatório aparado: vazio ou acima do limite é recusa local, sem o valor na mensagem. */
private fun required(
    text: String,
    what: String,
): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) throw LocalValidationException("informe $what")
    if (trimmed.length > MAX_TEXT) throw LocalValidationException("$what passa de $MAX_TEXT caracteres")
    return trimmed
}

/** O dinheiro do pedido como texto decimal com ponto: de [min] a 99999.99, até 2 casas; fora, recusa sem o valor. */
private fun moneyOf(
    money: Money,
    min: BigDecimal,
    what: String,
): String {
    val amount = money.amount
    if (amount.scale() > MONEY_SCALE || amount < min || amount > MAX_MONEY) {
        throw LocalValidationException("$what está fora da faixa do contrato")
    }
    return money.toApi()
}

private fun responseMoneyOf(text: String): Money =
    try {
        Money.parse(text)
    } catch (_: IllegalArgumentException) {
        throw damageUnreadable("valor ilegível")
    }

private fun tagOf(version: Long): String = "\"$version\""

private fun damageInstantOf(text: String): Instant =
    try {
        parseApiInstant(text)
    } catch (_: IllegalArgumentException) {
        throw damageUnreadable("instante ilegível")
    }

/** O id do dano vem do servidor (a lista): fora de UUID, a resposta é incompatível. */
private fun damageIdOf(id: String): Uuid = Uuid.parseOrNull(id) ?: throw damageUnreadable("id de dano inválido")

/** Um id do pedido (vem da tela): fora de UUID é recusa local, sem o valor na mensagem. */
private fun requestIdOf(
    id: String,
    what: String,
): Uuid = Uuid.parseOrNull(id) ?: throw LocalValidationException("id de $what inválido")

/** Fora do contrato, sem o valor na mensagem. */
private fun damageUnreadable(what: String) =
    ApiError.IncompatibleResponse(ResponseFormatException(IllegalStateException(what)))

private fun <T> Option<T?>.orNull(): T? = (this as? Option.Some)?.value
