package com.zeny.desktop.app.housekeeping

import com.zeny.desktop.app.folio.FolioText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.DamageReport
import com.zeny.desktop.sdk.model.FolioResponse
import com.zeny.desktop.sdk.model.TransactionCodeResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Os códigos de lançamento que cobram um dano. */
private val CHARGE_KINDS = setOf(TransactionCodeResponse.Kind.CHARGE, TransactionCodeResponse.Kind.PENALTY)

/**
 * As leituras de apoio de quem gere os danos, pela porta da M4: os códigos de lançamento (uma vez; a revisão oferece
 * só os ativos de tipo `CHARGE` ou `PENALTY`, e o detalhe e a confirmação da [charge] mostram o rótulo do código do
 * dano, mesmo quando os códigos chegam depois de abrir a cobrança), as contas abertas da reserva vinculada para a
 * [charge] (pelo número e pelo titular, como a M4) e o código da reserva (só com [readsReservations], uma vez por
 * reserva). Os rótulos vão aos [labels]; [onLabels] republica o detalhe, e [reviewing] diz se a [review] está aberta
 * para receber os códigos que chegam depois. Corre no [scope] da aba.
 */
internal class DamageSupport(
    private val source: OccurrencesSource,
    private val scope: CoroutineScope,
    private val labels: DamageLabels,
    private val readsReservations: Boolean,
    private val reviewing: () -> Boolean,
    private val onLabels: () -> Unit,
) {
    val review = DamageReviewForm()
    val charge = DamageChargeForm()
    private var offeredCodes: List<RequestOption>? = null
    private var codesJob: Job? = null
    private var foliosJob: Job? = null

    /** Abre a revisão do [damage] com os códigos já lidos, ou os lê. */
    fun startReview(damage: DamageReport) {
        review.reset(damage)
        val offered = offeredCodes
        if (offered != null) {
            review.offer(offered)
        } else {
            review.loading = true
            loadCodes()
        }
    }

    /** Abre a cobrança do [damage] (com reserva vinculada) e lê as contas abertas da reserva. */
    fun startCharge(damage: DamageReport) {
        val reservationId = damage.reservationId ?: return
        charge.reset(damage, labels.codeLabels::get)
        loadCodes()
        charge.codesLoading = codesJob?.isActive == true
        foliosJob?.cancel()
        foliosJob =
            scope.launch {
                try {
                    val open = source.openFolios(reservationId).filter { it.status == FolioResponse.Status.OPEN }
                    currentCoroutineContext().ensureActive()
                    open.forEach { labels.folioLabels[it.id.toString()] = folioLabelOf(it) }
                    charge.offer(open.map { RequestOption(it.id.toString(), folioLabelOf(it)) })
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    charge.loading = false
                    charge.error = (e as? ApiError ?: ApiError.Network(e)).userMessage
                }
            }
    }

    /** A cobrança fechou: a leitura das contas em voo não serve mais. */
    fun cancelCharge() {
        foliosJob?.cancel()
    }

    /** Os códigos de lançamento, uma vez; a falha fica no painel da revisão e a próxima abertura tenta de novo. */
    fun loadCodes() {
        if (offeredCodes != null || codesJob?.isActive == true) return
        codesJob =
            scope.launch {
                try {
                    val codes = source.transactionCodes()
                    currentCoroutineContext().ensureActive()
                    codes.forEach { labels.codeLabels[it.id.toString()] = FolioText.code(it.code, it.name) }
                    val offered =
                        codes
                            .filter { it.active && it.kind in CHARGE_KINDS }
                            .map { RequestOption(it.id.toString(), FolioText.code(it.code, it.name)) }
                    offeredCodes = offered
                    if (reviewing()) review.offer(offered)
                    charge.resolveCode(labels.codeLabels::get)
                    onLabels()
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    review.loading = false
                    review.codesError = (e as? ApiError ?: ApiError.Network(e)).userMessage
                } finally {
                    charge.codesLoading = false
                }
            }
    }

    /** O código da reserva vinculada ao [damage], uma vez por reserva; sem ele, o detalhe diz "Reserva vinculada". */
    fun loadReservationCode(damage: DamageReport) {
        val reservationId = damage.reservationId
        if (!readsReservations || reservationId == null || reservationId in labels.reservationCodes) return
        scope.launch {
            try {
                val code = source.reservationCode(reservationId)
                currentCoroutineContext().ensureActive()
                labels.reservationCodes[reservationId] = code
                onLabels()
            } catch (
                // Sem o código, o detalhe mostra "Reserva vinculada"; a próxima leitura do dano tenta de novo.
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
            }
        }
    }
}

/** A conta pelo rótulo da M4: o número e o titular, mais a empresa pagadora quando a conta é faturada a ela. */
private fun folioLabelOf(folio: FolioResponse): String =
    listOfNotNull(
        OccurrenceText.folio(folio.number),
        FolioText.owner(folio.owner.type),
        FolioText.PAYER_SET.takeIf { (folio.payerCompanyId as? Option.Some)?.value != null },
    ).joinToString(" · ")
