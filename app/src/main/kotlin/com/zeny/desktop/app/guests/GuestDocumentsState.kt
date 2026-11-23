package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.COUNTRY_REQUIRED
import com.zeny.desktop.app.reception.COUNTRY_SHAPE
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestDocumentInput
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.RevealedDocument
import com.zeny.desktop.sdk.model.GuestDocumentResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MANAGE = "guests.profiles.manage"
private const val REVEAL = "guests.documents.reveal"
private const val DOCUMENT_NUMBER_INVALID = "DOCUMENT_NUMBER_INVALID"
private const val DOCUMENT_COUNTRY_INVALID = "DOCUMENT_COUNTRY_INVALID"

/**
 * A aba Documentos do [profile]: a lista mascarada vem da versão do perfil; com `guests.profiles.manage`, acrescenta e
 * retira (com a edição dos Dados fechada, e retirar só depois de [confirmRemoval]), e cada escrita troca a versão do
 * perfil pela devolvida (com o `ETag` novo). Com `guests.documents.reveal`,
 * [reveal] mostra o número completo de um documento em [revealed], e o servidor registra o acesso. O número some ao
 * [hide], ao trocar de aba, ao fechar o perfil e no [close]: o estado deixa de guardá-lo, e uma revelação que chega
 * depois disso é descartada. Perfil fora de `ACTIVE` não oferece ação. O `toString` não mostra o número revelado nem o
 * digitado.
 *
 * Nasce com o [GuestProfileState], que o fecha.
 */
@Suppress("TooManyFunctions") // revelar, ocultar, acrescentar, retirar, fechar e as validações
class GuestDocumentsState(
    private val profile: GuestProfileState,
    private val source: GuestSource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val mayManage = MANAGE in permissions
    private val mayReveal = REVEAL in permissions

    /** O documento revelado agora, só na aba Documentos; nulo fora dela. */
    var revealed by mutableStateOf<RevealedDocument?>(null)
        private set

    /** Uma escrita (acrescentar ou retirar) em curso. */
    var busy by mutableStateOf(false)
        private set

    /** A recusa da última ação, já em texto de pessoa. */
    var error by mutableStateOf<String?>(null)
        private set

    var draftType by mutableStateOf("CPF")
    var draftNumber by mutableStateOf("")
    var draftCountry by mutableStateOf("")

    var numberError by mutableStateOf<String?>(null)
        private set

    var countryError by mutableStateOf<String?>(null)
        private set

    /** O documento que "Retirar" pediu para retirar, à espera da confirmação; nulo sem pedido. */
    var pendingRemoval by mutableStateOf<GuestDocumentResponse?>(null)
        private set

    private var revealGeneration = 0
    private var closed = false

    private val active: Boolean get() = !closed && profile.version?.guest?.status == GuestResponse.Status.ACTIVE

    /** Outra escrita do perfil (consentimento ou dados sensíveis) em voo; a do próprio documento não conta. */
    private val otherWrite: Boolean get() = profile.writeBusy && !busy

    /**
     * Acrescentar e retirar sobem o `ETag` do perfil: com a edição dos Dados aberta, ela salvaria sobre a versão velha
     * e provocaria o `412`, e com outra escrita em voo a trava única os recusaria. Por isso esperam ([manageHint]);
     * revelar não muda a versão.
     */
    val canManage: Boolean get() = mayManage && active && profile.edit == null && !otherWrite

    /** Por que acrescentar e retirar estão fora do ar: a edição dos Dados aberta ou outra escrita do perfil em voo. */
    val manageHint: String?
        get() =
            when {
                !mayManage || !active -> null
                profile.edit != null -> GuestText.FINISH_EDIT_FIRST
                otherWrite -> GuestText.WAIT_OTHER_WRITE
                else -> null
            }

    val canReveal: Boolean get() = mayReveal && active

    /** O aviso de que revelar fica na trilha de auditoria; só com a ação disponível. */
    val auditNotice: String? get() = GuestText.REVEAL_AUDITED.takeIf { canReveal }

    /** O país emissor só se pede para os tipos que o exigem. */
    val needsCountry: Boolean get() = draftType in COUNTRY_REQUIRED

    fun reveal(documentId: String) {
        if (!canReveal) return
        val guestId = profile.guestId
        val mine = ++revealGeneration
        revealed = null
        error = null
        ownScope.launch {
            try {
                val shown = source.revealDocument(guestId, documentId)
                if (mine == revealGeneration && !closed) revealed = shown
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == revealGeneration && !closed) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
            }
        }
    }

    /** Apaga o número revelado e descarta a revelação em curso. */
    fun hide() {
        revealGeneration++
        revealed = null
    }

    fun add() {
        if (!canManage || busy) return
        error = null
        val number = draftNumber.trim()
        val country = draftCountry.trim().uppercase()
        numberError = GuestText.NEED_NUMBER.takeIf { number.isEmpty() }
        countryError =
            when {
                !needsCountry -> null
                country.isEmpty() -> GuestText.NEED_COUNTRY
                !COUNTRY_SHAPE.matches(country) -> GuestText.BAD_COUNTRY
                else -> null
            }
        if (numberError != null || countryError != null) return
        val input = GuestDocumentInput(draftType, number, country.takeIf { needsCountry })
        write({ source.addDocument(it, input) }) {
            draftNumber = ""
            draftCountry = ""
        }
    }

    /** Pede para retirar o documento: nada vai ao servidor antes de [confirmRemoval]. */
    fun remove(documentId: String) {
        if (!canManage || busy) return
        pendingRemoval =
            profile.version
                ?.guest
                ?.documents
                ?.firstOrNull { it.id.toString() == documentId }
    }

    fun cancelRemoval() {
        pendingRemoval = null
    }

    /** Retira o documento pedido em [remove]; o número revelado dele some antes. */
    fun confirmRemoval() {
        val documentId = pendingRemoval?.id?.toString() ?: return
        pendingRemoval = null
        if (!canManage || busy) return
        error = null
        if (revealed?.documentId == documentId) hide()
        write({ source.removeDocument(it, documentId) })
    }

    fun close() {
        closed = true
        hide()
        pendingRemoval = null
        draftNumber = ""
        draftCountry = ""
        jobs.cancel()
    }

    override fun toString(): String = "GuestDocumentsState(busy=$busy, revealed=${revealed != null})"

    /**
     * Uma escrita de documento, sob a trava única do perfil (nenhuma outra escrita em voo): a versão devolvida passa a
     * ser a do perfil, e a lista mascarada vem dela.
     */
    private fun write(
        call: suspend (guestId: String) -> GuestVersion,
        onDone: () -> Unit = {},
    ) {
        if (!profile.tryBeginWrite()) return
        val guestId = profile.guestId
        busy = true
        ownScope.launch {
            try {
                val next = call(guestId)
                if (closed) return@launch
                profile.replaceVersion(next)
                onDone()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) fail(e as? ApiError ?: ApiError.Network(e))
            } finally {
                busy = false
                profile.endWrite()
            }
        }
    }

    private fun fail(failure: ApiError) {
        when ((failure as? ApiError.Problem)?.code) {
            DOCUMENT_NUMBER_INVALID -> numberError = failure.userMessage
            DOCUMENT_COUNTRY_INVALID -> countryError = failure.userMessage
            else -> error = failure.userMessage
        }
    }
}
