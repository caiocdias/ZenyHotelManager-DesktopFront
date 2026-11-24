package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.reception.ReceptionText
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.WriteFailure
import com.zeny.desktop.core.error.classifyWriteFailure
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.GuestWriteResult
import com.zeny.desktop.core.facade.LocalValidationException
import com.zeny.desktop.sdk.model.GuestResponse
import com.zeny.desktop.sdk.model.GuestRestrictionResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.ZoneId

private const val MANAGE = "guests.restrictions.manage"
private const val MAX_REASON = 500

/**
 * A lista de restrição do [profile]: o aviso (motivo e desde quando, no fuso do hotel) vem do perfil e aparece em
 * qualquer situação dele. Com `guests.restrictions.manage` e o perfil `ACTIVE`, inclui na lista com o motivo
 * ([openRestrict], [confirmRestrict]), troca o motivo (o campo começa vazio) e retira ([requestLift], depois
 * [confirmLift]). Cada escrita passa pela trava única do perfil: nenhuma com a edição dos Dados aberta ou com outra
 * escrita em voo. O motivo em branco ou com mais de 500 caracteres depois de aparado não vai à porta.
 *
 * A resposta é o perfil inteiro, que passa a ser a versão guardada, ou o resumo do ADR 0010: o `restricted` dele
 * decide o aviso (sem motivo) e só o `ETag` é guardado, sem reler campos do perfil. Sem `Idempotency-Key`, um
 * resultado desconhecido (rede) não é repetido: o perfil é relido, e a trava só se solta com a releitura. O `409`
 * (perfil mesclado ou anonimizado por outro usuário) também relê, e as ações somem. O motivo nunca vai ao `toString`.
 *
 * Nasce com o [GuestProfileState], que o fecha.
 */
@Suppress("TooManyFunctions") // aviso, as três ações, a confirmação e a escrita sob a trava
class GuestRestrictionState(
    private val profile: GuestProfileState,
    private val source: GuestSource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val mayManage = MANAGE in permissions

    /** O campo "Motivo" está aberto (para incluir ou trocar o motivo). */
    var formOpen by mutableStateOf(false)
        private set

    /** O texto do campo "Motivo"; começa vazio e nunca é preenchido com o motivo gravado. */
    var reason by mutableStateOf("")

    /** O que deu errado, em texto de pessoa: o campo recusado ou a falha da última escrita. */
    var error by mutableStateOf<String?>(null)
        private set

    /** A pergunta da confirmação de "Retirar da lista"; nula sem confirmação em aberto. */
    var liftQuestion by mutableStateOf<String?>(null)
        private set

    /** A escrita em voo é deste estado (o POST ou a releitura que o segue). */
    var busy by mutableStateOf(false)
        private set

    private var zone by mutableStateOf<ZoneId?>(null)

    /** O resumo da última escrita (ADR 0010), válido enquanto a versão guardada for a que ele gerou. */
    private var summary by mutableStateOf<SummaryRestriction?>(null)
    private var closed = false

    private val restriction: GuestRestrictionResponse?
        get() = (profile.version?.guest?.restriction as? Option.Some)?.value

    private val currentSummary: SummaryRestriction?
        get() = summary?.takeIf { it.version === profile.version }

    /** "Hóspede na lista de restrição" com o motivo, quando é conhecido; nulo fora da lista. */
    val notice: String?
        get() {
            currentSummary?.let { return if (it.restricted) GuestText.restricted(null) else null }
            return restriction?.let { GuestText.restricted(it.reason) }
        }

    /** "Desde <data e hora no fuso do hotel>"; nulo sem restrição conhecida ou sem o fuso. */
    val since: String?
        get() {
            if (currentSummary != null) return null
            val at = restriction?.since ?: return null
            return ReceptionText.instant(at, zone)?.let { "Desde $it" }
        }

    private val offered: Boolean
        get() = mayManage && profile.version?.guest?.status == GuestResponse.Status.ACTIVE

    private val restricted: Boolean get() = notice != null

    val showRestrict: Boolean get() = offered && !restricted

    val showChange: Boolean get() = offered && restricted

    val showLift: Boolean get() = offered && restricted

    /** As ações só se habilitam com o perfil livre: sem edição aberta e sem escrita em voo. */
    val actionsEnabled: Boolean get() = !closed && profile.edit == null && !profile.writeBusy

    init {
        ownScope.launch { zone = hotelZone() }
    }

    /** Abre o campo "Motivo", vazio. */
    fun openRestrict() {
        if (!offered || busy) return
        error = null
        liftQuestion = null
        reason = ""
        formOpen = true
    }

    fun cancelRestrict() {
        if (busy) return
        formOpen = false
        reason = ""
        error = null
    }

    /** Envia o motivo aparado; em branco ou longo demais, só o erro no campo. */
    fun confirmRestrict() {
        if (!formOpen || !offered) return
        val trimmed = reason.trim()
        error =
            when {
                trimmed.isEmpty() -> GuestText.NEED_RESTRICTION_REASON
                trimmed.length > MAX_REASON -> GuestText.RESTRICTION_REASON_TOO_LONG
                else -> null
            }
        if (error != null) return
        write(closeForm = true) { source.restrictGuest(it, trimmed) }
    }

    /** Pede para retirar da lista: nada vai ao servidor antes de [confirmLift]. */
    fun requestLift() {
        if (!offered || !restricted || busy) return
        error = null
        formOpen = false
        liftQuestion = GuestText.LIFT_RESTRICTION_QUESTION
    }

    fun cancelLift() {
        liftQuestion = null
    }

    fun confirmLift() {
        if (liftQuestion == null || !offered) return
        liftQuestion = null
        write(closeForm = false) { source.liftGuestRestriction(it) }
    }

    /**
     * Uma versão lida do servidor chegou: se o perfil deixou de oferecer as ações (mesclado, anonimizado), a pergunta
     * de retirar e o campo "Motivo" fecham e o motivo digitado sai da memória.
     */
    internal fun onVersionRead() {
        if (offered) return
        liftQuestion = null
        formOpen = false
        reason = ""
    }

    fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "GuestRestrictionState(restricted=$restricted, busy=$busy)"

    /**
     * Uma escrita sob a trava única do perfil. Com êxito, a versão (ou o `ETag` do resumo) passa a ser a guardada antes
     * de soltar a trava. Um resultado desconhecido ou o `409` releem o perfil, e a trava só se solta com a releitura;
     * a recusa definitiva solta na hora e mantém o campo aberto.
     */
    private fun write(
        closeForm: Boolean,
        call: suspend (guestId: String) -> GuestWriteResult,
    ) {
        if (!profile.tryBeginWrite()) {
            error = GuestText.FINISH_EDIT_FIRST.takeIf { profile.edit != null }
            return
        }
        val guestId = profile.guestId
        error = null
        busy = true
        ownScope.launch {
            var reread = false
            try {
                val result = callPort(guestId, call)
                if (result != null && !closed) {
                    conclude(result)
                    if (closeForm) closeFormAndForget()
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (!closed) reread = failed(e as? ApiError ?: ApiError.Network(e), closeForm)
            } finally {
                busy = false
                if (reread) profile.rereadVersion(guestId) else profile.endWrite()
            }
        }
    }

    /** Só a chamada da porta tem a recusa local (antes da rede): nada foi enviado; devolve nulo nesse caso. */
    private suspend fun callPort(
        guestId: String,
        call: suspend (guestId: String) -> GuestWriteResult,
    ): GuestWriteResult? =
        try {
            call(guestId)
        } catch (
            @Suppress("SwallowedException") e: LocalValidationException,
        ) {
            if (!closed) error = GuestText.RESTRICTION_NOT_SENT
            null
        }

    private fun conclude(result: GuestWriteResult) {
        when (result) {
            is GuestWriteResult.Full -> {
                summary = null
                profile.replaceVersion(result.version)
            }

            is GuestWriteResult.Summary -> {
                profile.replaceEtag(result.etag)
                summary = SummaryRestriction(result.summary.restricted, profile.version)
            }
        }
        profile.markChanged()
    }

    /** Mostra a falha; verdadeiro quando o perfil deve ser relido antes de soltar a trava. */
    private fun failed(
        failure: ApiError,
        closeForm: Boolean,
    ): Boolean {
        if (classifyWriteFailure(failure) != WriteFailure.DEFINITIVE) {
            error = GuestText.RESTRICTION_NOT_CONFIRMED
            profile.markChanged()
            if (closeForm) closeFormAndForget()
            return true
        }
        error = failure.userMessage
        val conflict = failure is ApiError.Problem && failure.status == CONFLICT
        if (conflict && closeForm) closeFormAndForget()
        return conflict
    }

    private fun closeFormAndForget() {
        formOpen = false
        reason = ""
    }

    /** Sem o fuso, a linha "Desde" não aparece; o aviso não falha por isso. */
    private suspend fun hotelZone(): ZoneId? =
        try {
            source.businessDay().zone
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            null
        }

    private class SummaryRestriction(
        val restricted: Boolean,
        val version: GuestVersion?,
    )
}

private const val CONFLICT = 409
