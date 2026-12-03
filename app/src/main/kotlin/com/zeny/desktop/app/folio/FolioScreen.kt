@file:Suppress("TooManyFunctions") // detekt: a lista, o painel e uma composição por seção da conta

package com.zeny.desktop.app.folio

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zeny.desktop.app.reception.RegistrationCardDialog
import com.zeny.desktop.core.facade.StatementAudience
import com.zeny.desktop.design.feedback.ErrorState
import com.zeny.desktop.design.feedback.LoadingState

private val LIST_WIDTH = 320.dp
private val CHARGE_INDENT = 24.dp
private const val DIALOG_FRACTION = 0.92f

/** As audiências do extrato na tela, na ordem dos chips: o interno (o padrão) primeiro. */
private val SCREEN_AUDIENCES = listOf(StatementAudience.INTERNAL, StatementAudience.GUEST)

/**
 * A aba "Contas": as contas abertas (número, dono, saldo e "Limite excedido"), com "Carregar mais", e, ao lado, a conta
 * escolhida. A lista é lida ao entrar na aba pela primeira vez.
 */
@Composable
fun FolioListScreen(accounts: FolioAccounts) {
    val list = accounts.list
    LaunchedEffect(list) { list.start() }
    Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier.width(LIST_WIDTH).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Contas abertas", style = MaterialTheme.typography.titleLarge)
            list.rows.forEach { row ->
                FolioRowItem(row, selected = accounts.open?.folioId == row.id) { accounts.select(row.id) }
            }
            if (!list.loading && list.error == null && list.rows.isEmpty()) Text(FolioText.NO_OPEN_FOLIOS)
            list.error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("folio-list-error"))
            }
            if (list.loading) Text("Carregando…")
            if (list.hasMore || list.error != null) {
                OutlinedButton(
                    onClick = list::loadMore,
                    enabled = !list.loading,
                    modifier = Modifier.testTag("folio-list-more"),
                ) { Text(if (list.error != null) "Tentar de novo" else "Carregar mais") }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            accounts.open?.let { FolioPanel(it) }
        }
    }
}

@Composable
private fun FolioRowItem(
    row: FolioRow,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, border, MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(8.dp)
            .testTag("folio-row-${row.id}"),
    ) {
        Text("${row.number} · ${row.owner} · ${row.balance}", style = MaterialTheme.typography.titleSmall)
        if (row.limitExceeded) Text(FolioText.LIMIT_EXCEEDED, color = MaterialTheme.colorScheme.error)
    }
}

/**
 * As contas da reserva num diálogo: nenhuma, "Esta reserva ainda não tem conta."; uma, o painel dela; mais de uma, um
 * seletor por número. Os estados nascem e fecham com o diálogo; quem o abre o tira da composição para fechá-lo.
 */
@Composable
fun ReservationFolioDialog(
    wiring: FolioWiring,
    reservationId: String,
    reservationCode: String,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val folios = remember(wiring.source, reservationId) { ReservationFoliosState(wiring.source, scope, reservationId) }
    DisposableEffect(folios) {
        folios.start()
        onDispose { folios.close() }
    }
    val chosen = folios.chosen
    val folio = remember(folios, chosen, wiring.permissions) { chosen?.let { FolioState(wiring, scope, it) } }
    DisposableEffect(folio) {
        folio?.start()
        onDispose { folio?.close() }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(DIALOG_FRACTION).testTag("folio-dialog"), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Conta da reserva $reservationCode", style = MaterialTheme.typography.titleLarge)
                    OutlinedButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("folio-dialog-close"),
                    ) { Text("Fechar") }
                }
                ReservationFolios(folios, folio)
            }
        }
    }
}

@Composable
private fun ReservationFolios(
    folios: ReservationFoliosState,
    folio: FolioState?,
) {
    val error = folios.error
    val empty = folios.empty
    when {
        error != null -> {
            ErrorState(error, onRetry = folios::start)
        }

        empty != null -> {
            Text(empty, modifier = Modifier.testTag("folio-none"))
        }

        folios.loading -> {
            LoadingState()
        }

        else -> {
            if (folios.folios.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    folios.folios.forEachIndexed { index, row ->
                        FilterChip(
                            selected = folios.chosen == row.id,
                            onClick = { folios.choose(row.id) },
                            label = { Text(row.number) },
                            modifier = Modifier.testTag("folio-choice-$index"),
                        )
                    }
                }
            }
            folio?.let { FolioPanel(it) }
        }
    }
}

/**
 * O painel da conta: cabeçalho, "Lançar", lançamentos (a taxa de serviço recuada sob o item dela, cada um com o menu
 * dele), os pagamentos (com "Receber", quando há a porta deles), as cauções (com a mesma porta), o extrato da
 * audiência escolhida e os dois botões do extrato em PDF, independentes dela. Tudo como o servidor devolve. O PDF
 * aberto fecha quando o painel sai de cena (trocar de aba).
 */
@Composable
fun FolioPanel(
    state: FolioState,
    modifier: Modifier = Modifier,
) {
    val view = state.view
    val error = state.error
    DisposableEffect(state) { onDispose { state.closePdf() } }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("folio-panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            view == null && error != null -> {
                ErrorState(error, onRetry = state::reload)
            }

            view == null -> {
                LoadingState()
            }

            else -> {
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("folio-error"),
                    )
                }
                Header(view, state)
                Actions(state)
                Postings(state)
                Payments(state)
                state.preAuthorizations?.let { PreAuthorizationSection(it) }
                state.cardAuthorizations?.let {
                    CardAuthorizationSection(
                        it,
                        onRequest =
                            state::openCardAuthorizationRequest.takeIf {
                                state.canRequestCardAuthorization
                            },
                        onRequestTef =
                            state::startTefAuthorization.takeIf { state.canRequestTefAuthorization },
                        rowActions =
                            CardAuthorizationRowActions(
                                state::canCaptureCardAuthorization,
                                state::canReleaseCardAuthorization,
                                state::openCardAuthorizationCapture,
                                state::releaseCardAuthorization,
                                state::cardAuthorizationHint,
                            ),
                    )
                }
                state.receiptRequests?.let { ReceiptRequestSection(it) }
                state.refundRequests?.let { RefundRequestSection(it) }
                Statement(state)
            }
        }
    }
    OpenDialogs(state)
}

/** Os diálogos dos pedidos de recebimento: Pix, cartão no terminal e cartão TEF. */
@Composable
private fun ReceiptDialogs(state: FolioState) {
    state.pix?.let { PixDialog(it, onLeave = state::finishPix) }
    state.card?.let { CardDialog(it, onLeave = state::finishCard) }
    state.cardAuthorizationRequest?.let {
        CardAuthorizationDialog(it, onLeave = state::finishCardAuthorizationRequest)
    }
    state.cardAuthorizationCapture?.let {
        CardAuthorizationCaptureDialog(it, onLeave = state::finishCardAuthorizationCapture)
    }
    state.cardAuthorizationRelease?.let {
        CardAuthorizationReleaseDialog(it, onLeave = state::finishCardAuthorizationRelease)
    }
    state.tefAuthorizationRequest?.let {
        CardAuthorizationTefDialog(it, onLeave = state::finishTefAuthorizationRequest)
    }
    state.tefAuthorizationCapture?.let {
        CardAuthorizationTefCaptureDialog(it, onLeave = state::finishTefAuthorizationCapture)
    }
    state.tefAuthorizationRelease?.let {
        CardAuthorizationTefReleaseDialog(it, onLeave = state::finishTefAuthorizationRelease)
    }
    state.tef?.let { TefDialog(it, onLeave = state::finishTef) }
}

/** Os diálogos abertos do painel (um por vez) e o PDF aberto. */
@Composable
private fun OpenDialogs(state: FolioState) {
    state.pdf?.let { RegistrationCardDialog(it, onClose = state::closePdf) }
    state.posting?.let { PostingDialog(it, onLeave = state::dismissPosting) }
    state.payment?.let { PaymentDialog(it, onLeave = state::finishPayment) }
    state.refund?.let { RefundDialog(it, onLeave = state::finishRefund) }
    state.providerRefund?.let { ProviderRefundDialog(it, onLeave = state::finishProviderRefund) }
    ReceiptDialogs(state)
    state.preAuthorizations?.let { PreAuthorizationDialogs(it) }
    state.corrections?.let { CorrectionDialogs(it) }
    state.account?.let { FolioAccountDialog(it, onLeave = state::dismissAccount) }
    state.reopen?.let { ReopenDialog(it, onLeave = state::dismissReopen) }
    state.routing?.let { RoutingDialog(it, onLeave = state::dismissRouting) }
    val reversing = state.reversing
    state.reversal?.let { form -> reversing?.let { ReversalDialog(form, it, onLeave = state::dismissReversal) } }
}

@Composable
private fun Actions(state: FolioState) {
    if (state.canPost) {
        Button(onClick = state::startPosting, modifier = Modifier.testTag("folio-post")) { Text("Lançar") }
    }
    state.notice?.let { Text(it, modifier = Modifier.testTag("folio-notice")) }
}

/** O cabeçalho da conta; "Pagador e limite" fica ao lado do limite quando o estado o oferece. */
@Composable
private fun Header(
    view: FolioView,
    state: FolioState,
) {
    Text("Conta ${view.number}", style = MaterialTheme.typography.titleLarge)
    Text("Dono: ${view.owner}")
    Text("Situação: ${view.status}", modifier = Modifier.testTag("folio-status"))
    Text("Saldo: ${view.balance}", modifier = Modifier.testTag("folio-balance"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Limite: ${view.creditLimit}", modifier = Modifier.testTag("folio-limit"))
        if (state.canEditAccount) {
            OutlinedButton(onClick = state::startAccount, modifier = Modifier.testTag("folio-account")) {
                Text("Pagador e limite")
            }
        }
    }
    if (state.canRoute) {
        OutlinedButton(onClick = state::startRouting, modifier = Modifier.testTag("folio-routing")) {
            Text(RoutingText.TITLE)
        }
    }
    if (state.canReopen) {
        OutlinedButton(onClick = state::startReopen, modifier = Modifier.testTag("folio-reopen")) {
            Text("Reabrir conta")
        }
    }
    if (view.limitExceeded) Text(FolioText.LIMIT_EXCEEDED, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun Postings(state: FolioState) {
    val rows = state.postings
    Text("Lançamentos", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    if (rows.isEmpty()) Text(FolioText.NO_POSTINGS)
    rows.forEachIndexed { index, row ->
        // A chave é o lançamento: o menu aberto segue a linha dele quando a tabela relida muda de ordem.
        key(row.id) { PostingLine(index, row, postingActions(state, row)) }
    }
}

/** O que o menu de uma linha oferece; cada ação nula fica fora do menu. */
private class PostingActions(
    val reverse: (() -> Unit)?,
    val adjust: (() -> Unit)?,
    val removeServiceCharge: (() -> Unit)?,
    val transfer: (() -> Unit)?,
    val split: (() -> Unit)?,
) {
    val any: Boolean
        get() = reverse != null || adjust != null || removeServiceCharge != null || transfer != null || split != null
}

private fun postingActions(
    state: FolioState,
    row: PostingRow,
): PostingActions {
    val corrections = state.corrections
    return PostingActions(
        reverse = if (state.canReverse(row)) ({ state.startReversal(row.id) }) else null,
        adjust = corrections?.takeIf { it.canAdjust(row) }?.let { { it.startAdjustment(row) } },
        removeServiceCharge =
            corrections?.takeIf { it.canRemoveServiceCharge(row) }?.let { { it.startRemoval(row) } },
        transfer = corrections?.takeIf { it.canTransfer(row) }?.let { { it.startTransfer(row) } },
        split = corrections?.takeIf { it.canTransfer(row) }?.let { { it.startSplit(row) } },
    )
}

/**
 * Uma linha da tabela; o ajuste ou o estorno mostra "Corrige: <descrição do original>". O menu dela oferece o que
 * [actions] traz: "Estornar", "Ajustar", "Remover a taxa", "Transferir" e "Dividir".
 */
@Composable
private fun PostingLine(
    index: Int,
    row: PostingRow,
    actions: PostingActions,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (row.serviceCharge) CHARGE_INDENT else 0.dp)
            .testTag("posting-$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(listOf(row.date, row.description, row.type).joinToString(" · "), Modifier.weight(1f))
        Text(row.quantity)
        Text(row.amount)
        if (row.reversed) Text(FolioText.REVERSED, color = MaterialTheme.colorScheme.secondary)
        if (actions.any) PostingMenu(index, actions)
    }
    row.corrects?.let {
        Text(
            FolioText.corrects(it),
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.padding(start = CHARGE_INDENT).testTag("posting-corrects-$index"),
        )
    }
}

/** O menu "Ações" da linha [index], com as ações de [actions]. */
@Composable
private fun PostingMenu(
    index: Int,
    actions: PostingActions,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("posting-actions-$index")) {
            Text("Ações")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                Triple("Estornar", "posting-reverse-$index", actions.reverse),
                Triple("Ajustar", "posting-adjust-$index", actions.adjust),
                Triple("Remover a taxa", "posting-remove-charge-$index", actions.removeServiceCharge),
                Triple("Transferir", "posting-transfer-$index", actions.transfer),
                Triple("Dividir", "posting-split-$index", actions.split),
            ).forEach { (label, tag, action) ->
                if (action != null) {
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            open = false
                            action()
                        },
                        modifier = Modifier.testTag(tag),
                    )
                }
            }
        }
    }
}

/** A seção "Pagamentos", na ordem do servidor; só com a porta dos pagamentos. */
@Composable
private fun Payments(state: FolioState) {
    if (!state.hasPayments) return
    Text("Pagamentos", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    if (state.canReceive) {
        Button(onClick = state::startPayment, modifier = Modifier.testTag("receive-payment")) { Text("Receber") }
    }
    if (state.canRequestPix) {
        OutlinedButton(onClick = state::startPix, modifier = Modifier.testTag("request-pix")) { Text(PixText.TITLE) }
    }
    if (state.canRequestCard) {
        OutlinedButton(onClick = state::startCard, modifier = Modifier.testTag("request-card")) {
            Text(CardText.TITLE)
        }
    }
    if (state.canRequestTef) {
        OutlinedButton(onClick = state::startTef, modifier = Modifier.testTag("request-tef")) {
            Text(CardText.TEF_TITLE)
        }
    }
    state.paymentsError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("payments-error"))
    }
    if (state.paymentsLoaded && state.paymentsError == null && state.payments.isEmpty()) Text(FolioText.NO_PAYMENTS)
    state.payments.forEachIndexed { index, row ->
        // A chave é o pagamento: "Reembolsar" segue a linha dele quando a lista relida muda de ordem.
        key(row.id) {
            PaymentLine(
                index,
                row,
                onRefund = if (state.canRefund(row)) ({ state.startRefund(row) }) else null,
                onProviderRefund = if (state.canProviderRefund(row)) ({ state.startProviderRefund(row) }) else null,
            )
        }
    }
}

/** Uma linha dos pagamentos; com [onRefund], o botão "Reembolsar"; com [onProviderRefund], "Devolver pelo provedor". */
@Composable
private fun PaymentLine(
    index: Int,
    row: PaymentRow,
    onRefund: (() -> Unit)?,
    onProviderRefund: (() -> Unit)?,
) {
    Row(
        Modifier.fillMaxWidth().testTag("payment-$index"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            listOfNotNull(row.date, row.type, row.method, row.card, row.cardSale).joinToString(" · "),
            Modifier.weight(1f),
        )
        Text(row.amount)
        if (row.deposit) Text(FolioText.DEPOSIT, color = MaterialTheme.colorScheme.secondary)
        row.refunded?.let { Text("${FolioText.REFUNDED} $it", color = MaterialTheme.colorScheme.secondary) }
        if (onRefund != null) {
            TextButton(onClick = onRefund, modifier = Modifier.testTag("refund-$index")) { Text("Reembolsar") }
        }
        if (onProviderRefund != null) {
            TextButton(onClick = onProviderRefund, modifier = Modifier.testTag("provider-refund-$index")) {
                Text(RefundRequestText.BUTTON)
            }
        }
    }
}

@Composable
private fun Statement(state: FolioState) {
    Text("Extrato", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SCREEN_AUDIENCES.forEach { audience ->
            FilterChip(
                selected = state.audience == audience,
                onClick = { state.audience = audience },
                label = { Text(FolioText.audience(audience)) },
                modifier = Modifier.testTag("folio-audience-$audience"),
            )
        }
        Button(onClick = state::showStatement, modifier = Modifier.testTag("folio-statement-show")) {
            Text("Ver extrato")
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.canOpenGuestPdf) {
            OutlinedButton(
                onClick = { state.openPdf(StatementAudience.GUEST) },
                modifier = Modifier.testTag("folio-pdf-guest"),
            ) { Text("Extrato em PDF (hóspede)") }
        }
        if (state.canOpenInternalPdf) {
            OutlinedButton(
                onClick = { state.openPdf(StatementAudience.INTERNAL) },
                modifier = Modifier.testTag("folio-pdf-internal"),
            ) { Text("Extrato em PDF (interno)") }
        }
    }
    state.statementError?.let {
        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("folio-statement-error"))
    }
    if (state.statementLoading) Text("Buscando o extrato…")
    state.statement?.let { StatementBody(it) }
}

@Composable
private fun StatementBody(statement: StatementView) {
    Column(Modifier.testTag("folio-statement"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Extrato ${statement.audience.lowercase()}", style = MaterialTheme.typography.titleSmall)
        statement.days.forEach { day ->
            Text(day.date, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
            day.lines.forEach { line ->
                Text(listOf(line.date, line.description, line.kind, line.amount).joinToString(" · "))
                line.reason?.let { Text("Motivo: $it", Modifier.padding(start = CHARGE_INDENT)) }
            }
            Text("Débitos: ${day.charges} · Créditos: ${day.payments} · Saldo do dia: ${day.balanceAtEnd}")
        }
        Text("Total de débitos: ${statement.charges}")
        Text("Total de créditos: ${statement.payments}")
        Text("Saldo da conta: ${statement.balance}", style = MaterialTheme.typography.titleSmall)
    }
}
