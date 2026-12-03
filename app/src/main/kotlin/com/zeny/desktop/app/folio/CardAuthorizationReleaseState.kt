package com.zeny.desktop.app.folio

import com.zeny.desktop.core.facade.CardAuthorization
import com.zeny.desktop.design.input.MoneyInput
import kotlinx.coroutines.CoroutineScope

/**
 * A confirmação "Liberar" da [authorization] da conta [folioId]: o texto com o valor e dois botões, sem campo. O envio
 * (sem corpo), a `Idempotency-Key` por intenção, a classificação da falha e o fechamento são do `FolioWrite`: o
 * sucesso vai a [onReleased] com a caução que o servidor devolveu; a recusa definitiva, depois do texto do catálogo, a
 * [onRefused] (a seção é relida). O `toString()` não leva terminal, bandeira nem final (ADR 0017).
 */
class CardAuthorizationReleaseState(
    private val source: CardAuthorizationSource,
    scope: CoroutineScope,
    private val folioId: String,
    private val authorization: CardAuthorization,
    private val onReleased: (CardAuthorization) -> Unit,
    private val onRefused: () -> Unit,
) : FolioWriteForm {
    private val write =
        FolioWrite(scope, CardText.UNCONFIRMED, CardText.SERVER_UNCONFIRMED, openShift = null) { onRefused() }

    /** O id da caução que o diálogo libera. */
    val authorizationId: String get() = authorization.id

    /** "Liberar a caução de R$ X? O valor deixa de ficar retido no cartão." */
    val text: String =
        "Liberar a caução de ${MoneyInput.format(authorization.amount)}? O valor deixa de ficar retido no cartão."

    override val busy: Boolean get() = write.busy

    override val unconfirmed: Boolean get() = write.unconfirmed

    override val closeOnly: Boolean get() = write.closeOnly

    override val message: String? get() = write.message

    override val canConfirm: Boolean get() = write.canSend

    override val closesOnEscape: Boolean get() = write.closesOnEscape

    override fun confirm() {
        write.send({ WriteOutcome.Done(source.release(folioId, authorization.id, it)) }) { onReleased(it) }
    }

    fun close() = write.close()

    override fun toString(): String = "CardAuthorizationReleaseState(busy=$busy, unconfirmed=$unconfirmed)"
}
