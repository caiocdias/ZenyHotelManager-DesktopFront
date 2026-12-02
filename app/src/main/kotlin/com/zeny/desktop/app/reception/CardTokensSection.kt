package com.zeny.desktop.app.reception

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.CardTokenStatuses
import com.zeny.desktop.core.facade.ReservationCardToken
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.types.ExtensibleEnumLabels
import com.zeny.desktop.design.feedback.errorMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val MASK = "••••"
private const val MONTH_WIDTH = 2
private const val DATE_LENGTH = 10

/**
 * Um cartão de garantia da reserva, já em texto. Nunca tem o token do provedor; o titular só vem no `ACTIVE`. O
 * titular é dado pessoal: fora do `toString`.
 */
data class CardTokenLine(
    val id: String,
    val brand: String,
    val last4: String,
    val expiry: String,
    val status: String,
    val statusLabel: String,
    val purge: String?,
    val holder: String?,
) {
    val active: Boolean get() = status == CardTokenStatuses.ACTIVE

    /** "•••• 4242". */
    val masked: String get() = "$MASK $last4"

    override fun toString(): String = "CardTokenLine(id=$id, brand=$brand, status=$status)"
}

internal object CardTokenText {
    private val statuses =
        ExtensibleEnumLabels(
            mapOf(
                CardTokenStatuses.ACTIVE to "Ativo",
                CardTokenStatuses.REMOVED to "Removido",
                CardTokenStatuses.PURGED to "Expurgado",
            ),
        )

    fun line(
        token: ReservationCardToken,
        zone: ZoneId?,
    ): CardTokenLine =
        CardTokenLine(
            id = token.id,
            brand = token.brand,
            last4 = token.last4,
            expiry = "${token.expiryMonth.toString().padStart(MONTH_WIDTH, '0')}/${token.expiryYear}",
            status = token.status,
            statusLabel = statuses.label(token.status),
            purge = token.purgeAfter?.let { "Expurgo em ${purgeDate(it, zone)}" },
            holder = token.holderName?.takeIf { token.status == CardTokenStatuses.ACTIVE && it.isNotBlank() },
        )

    fun confirmation(line: CardTokenLine): String =
        "Remover o cartão ${line.masked} desta reserva? O token é apagado na hora e não pode ser recuperado."

    private fun purgeDate(
        iso: String,
        zone: ZoneId?,
    ): String = ReceptionText.instant(iso, zone)?.substringBefore(' ') ?: ReceptionText.date(iso.take(DATE_LENGTH))
}

/**
 * A remoção de um token ativo, depois da confirmação. Uma `Idempotency-Key` por intenção: a mesma enquanto o
 * resultado é desconhecido (rede), outra depois de uma resposta definitiva (que encerra esta remoção). [onSettled]
 * recebe a falha definitiva, ou nulo no sucesso; o dono relê a lista em ambos os casos.
 */
class CardTokenRemoval(
    private val source: ReceptionSource,
    private val scope: CoroutineScope,
    private val reservationId: String,
    val token: CardTokenLine,
    private val onSettled: (CardTokenRemoval, ApiError?) -> Unit,
) {
    var busy by mutableStateOf(false)
        private set

    /** Falha de resultado desconhecido: o diálogo fica aberto com "Tentar de novo" e a mesma chave. */
    var error by mutableStateOf<ApiError?>(null)
        private set

    private val intent = Intent()
    private var job: Job? = null

    fun confirm() {
        if (busy) return
        busy = true
        error = null
        job =
            scope.launch {
                try {
                    source.removeCardToken(reservationId, token.id, intent)
                    currentCoroutineContext().ensureActive()
                    onSettled(this@CardTokenRemoval, null)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    fail(e as? ApiError ?: ApiError.Network(e))
                } finally {
                    busy = false
                }
            }
    }

    fun cancel() {
        job?.cancel()
        busy = false
    }

    private fun fail(failure: ApiError) {
        if (classifyWriteFailure(failure) == WriteFailure.UNKNOWN) error = failure else onSettled(this, failure)
    }
}

/** A seção "Garantia com cartão": um bloco por cartão; o "Remover" só no ativo e só com [canRemove]. */
@Composable
internal fun CardTokensSection(
    view: ReservationDetailView,
    failure: ApiError?,
    canRemove: Boolean,
    onRemove: (CardTokenLine) -> Unit,
    onRetry: () -> Unit,
) {
    if (view.cardTokens.isEmpty() && view.cardTokensError == null && failure == null) return
    Column(Modifier.testTag("card-tokens"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Garantia com cartão",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 8.dp),
        )
        failure?.let {
            Text(
                errorMessage(it),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("card-token-failure"),
            )
        }
        val error = view.cardTokensError
        if (error != null) {
            Text(errorMessage(error), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = onRetry) { Text("Tentar de novo") }
        }
        view.cardTokens.forEach { CardTokenRow(it, canRemove, onRemove) }
    }
}

@Composable
private fun CardTokenRow(
    line: CardTokenLine,
    canRemove: Boolean,
    onRemove: (CardTokenLine) -> Unit,
) {
    Row(
        Modifier.testTag("card-token-${line.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text("${line.brand} ${line.masked} · ${line.expiry} · ${line.statusLabel}")
            line.purge?.let { Text(it) }
            line.holder?.let { Text(it) }
        }
        if (canRemove && line.active) {
            OutlinedButton(
                onClick = { onRemove(line) },
                modifier = Modifier.testTag("card-token-remove-${line.id}"),
            ) { Text("Remover") }
        }
    }
}

/** O diálogo de confirmação da remoção; cancelar não chama a porta. */
@Composable
internal fun CardTokenRemovalDialog(
    removal: CardTokenRemoval,
    onCancel: () -> Unit,
) {
    val error = removal.error
    AlertDialog(
        onDismissRequest = {},
        modifier = Modifier.testTag("card-token-dialog"),
        title = { Text("Remover cartão") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(CardTokenText.confirmation(removal.token))
                error?.let {
                    Text(
                        errorMessage(it),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("card-token-dialog-error"),
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !removal.busy,
                    modifier = Modifier.testTag("card-token-cancel"),
                ) { Text("Cancelar") }
                Button(
                    onClick = removal::confirm,
                    enabled = !removal.busy,
                    modifier = Modifier.testTag("card-token-confirm"),
                ) { Text(if (error != null) "Tentar de novo" else "Confirmar remoção") }
            }
        },
    )
}
