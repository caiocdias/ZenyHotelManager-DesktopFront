package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FnrhChoice
import com.zeny.desktop.core.facade.SensitiveDataInput
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.Locale

private const val MANAGE = "guests.profiles.manage"
private const val DOMAINS = "fnrh.domains.read"
private const val SENSITIVE_DATA_INVALID = "SENSITIVE_DATA_INVALID"
private const val DISABILITY = "disability"

/**
 * A aba Dados FNRH do [profile]: raça/cor e deficiência, só de escrita. Os valores gravados nunca voltam do servidor;
 * a aba diz só se há dados gravados ([recordedStatus]) e o formulário começa sempre vazio. Gravar envia os dois campos
 * (o vazio apaga o gravado) e, com os dois vazios e dados gravados, pede a confirmação de apagar ([confirmErase]).
 *
 * As escolhas de deficiência vêm dos domínios da FNRH ao abrir a aba pela primeira vez, só com `fnrh.domains.read`;
 * sem a permissão, ou com a leitura em falha ou vazia, a deficiência é um campo de texto com o código, que o servidor
 * valida (`SENSITIVE_DATA_INVALID` vai ao campo).
 *
 * LGPD: os valores escolhidos só existem aqui até a gravação dar certo, até sair da aba ([clearChoices]) ou até fechar
 * o perfil ([close]), e o `toString` não os mostra. A escrita passa pela trava única do perfil: nenhuma com a edição
 * dos Dados aberta ou com outra escrita em voo. Só com `guests.profiles.manage` e o perfil `ACTIVE`.
 *
 * Nasce com o [GuestProfileState], que o fecha.
 */
@Suppress("TooManyFunctions") // escolher, digitar, gravar, confirmar o apagamento, abrir, limpar e fechar
class GuestSensitiveState(
    private val profile: GuestProfileState,
    private val source: GuestSource,
    permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val mayManage = MANAGE in permissions
    private val mayReadDomains = DOMAINS in permissions

    /** A raça/cor escolhida (valor serial de [GuestText.RACE_COLORS]); vazia é "Em branco". */
    var raceColor by mutableStateOf("")
        private set

    /** O código de deficiência escolhido ou digitado; vazio é "Em branco". */
    var disability by mutableStateOf("")
        private set

    /** A leitura das escolhas de deficiência em curso. */
    var choicesLoading by mutableStateOf(false)
        private set

    /** Uma gravação em curso, até a resposta do servidor. */
    var busy by mutableStateOf(false)
        private set

    /** A recusa da última gravação, já em texto de pessoa. */
    var error by mutableStateOf<String?>(null)
        private set

    /** A recusa do código de deficiência pelo servidor. */
    var disabilityError by mutableStateOf<String?>(null)
        private set

    /** O aviso da última gravação. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** Gravar com os dois vazios e dados gravados espera a confirmação de apagar. */
    var confirmingErase by mutableStateOf(false)
        private set

    private var choices by mutableStateOf<List<FnrhChoice>>(emptyList())

    /** As escolhas já foram pedidas: antes disso, a lista vazia não quer dizer "sem a lista da FNRH". */
    private var requested by mutableStateOf(false)
    private var closed = false

    private val guest: GuestResponse? get() = profile.version?.guest

    /** Só com `guests.profiles.manage` e o perfil `ACTIVE`; sem isso, a aba não tem formulário. */
    val canRecord: Boolean get() = mayManage && !closed && guest?.status == GuestResponse.Status.ACTIVE

    /** Se há dados sensíveis gravados, sem nenhum valor; nulo sem o perfil. */
    val recordedStatus: String?
        get() =
            guest?.let { if (it.hasSensitiveData) GuestText.SENSITIVE_RECORDED else GuestText.NO_SENSITIVE_RECORDED }

    /** Sem a permissão, ou com a lista da FNRH em falha ou vazia: o código da deficiência em texto. */
    val disabilityAsText: Boolean get() = !mayReadDomains || (requested && !choicesLoading && choices.isEmpty())

    /** Sem `fnrh.domains.read`, ou com as escolhas já lidas (com ou sem sucesso). */
    private val choicesReady: Boolean get() = !mayReadDomains || (requested && !choicesLoading)

    /** As escolhas de deficiência, com "Em branco" na frente; vazia no campo de texto. */
    val disabilityOptions: List<FnrhChoice>
        get() = if (choices.isEmpty()) emptyList() else listOf(FnrhChoice("", GuestText.BLANK)) + choices

    private val otherWrite: Boolean get() = profile.writeBusy && !busy

    private val hasValue: Boolean get() = raceColor.isNotEmpty() || disability.isNotBlank()

    /** Com algo a gravar (ou dados gravados a apagar), sem escrita em voo e com as escolhas da FNRH já lidas. */
    val canSave: Boolean
        get() =
            canRecord && profile.edit == null && !profile.writeBusy && choicesReady &&
                (hasValue || guest?.hasSensitiveData == true)

    /** Por que gravar está fora do ar: a edição dos Dados aberta ou outra escrita do perfil em voo. */
    val hint: String?
        get() =
            when {
                !canRecord -> null
                profile.edit != null -> GuestText.FINISH_EDIT_FIRST
                otherWrite -> GuestText.WAIT_OTHER_WRITE
                else -> null
            }

    fun chooseRaceColor(value: String) {
        if (value in GuestText.RACE_COLORS) raceColor = value
    }

    /** Uma escolha da lista da FNRH (ou "Em branco"); com o campo de texto, nada. */
    fun chooseDisability(code: String) {
        if (code.isEmpty() || choices.any { it.code == code }) {
            disability = code
            disabilityError = null
        }
    }

    /** O código digitado; só no campo de texto. */
    fun typeDisability(text: String) {
        if (!disabilityAsText) return
        disability = text
        disabilityError = null
    }

    fun save() {
        if (!canSave) return
        val race = raceColor.takeIf { it.isNotEmpty() }
        val typed = disability.trim()
        // O código digitado vai em maiúsculas, como os da FNRH ("fisica" é FISICA).
        val code = (if (disabilityAsText) typed.uppercase(Locale.ROOT) else typed).takeIf { it.isNotEmpty() }
        if (race == null && code == null) {
            confirmingErase = true
            return
        }
        write(SensitiveDataInput(race, code))
    }

    /** Apaga os dois valores gravados, depois da confirmação pedida por [save]. */
    fun confirmErase() {
        if (!confirmingErase) return
        confirmingErase = false
        if (canSave && !hasValue) write(SensitiveDataInput(null, null))
    }

    fun cancelErase() {
        confirmingErase = false
    }

    /**
     * Com a aba aberta: na primeira vez com o formulário e `fnrh.domains.read`, lê as escolhas de deficiência. O perfil
     * chama de novo quando uma versão chega com a aba aberta (o sobrevivente de um perfil unificado, por exemplo).
     */
    internal fun open() {
        val wanted = canRecord && mayReadDomains
        if (requested || !wanted) return
        requested = true
        choicesLoading = true
        ownScope.launch {
            try {
                choices = source.disabilityChoices()
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // Sem a lista, a deficiência vira o campo de texto com o código.
                currentCoroutineContext().ensureActive()
                choices = emptyList()
            } finally {
                choicesLoading = false
            }
        }
    }

    /**
     * Ao sair da aba: os valores escolhidos somem. A recusa e o aviso da última gravação ficam, para quem volta à aba
     * saber se ela foi feita (ela pode terminar com o usuário em outra aba): a recusa do código passa do campo, que
     * some, para o [error].
     */
    internal fun clearChoices() {
        disabilityError?.let { error = it }
        raceColor = ""
        disability = ""
        disabilityError = null
        confirmingErase = false
    }

    /** Ao reler o perfil: os valores escolhidos, a recusa e o aviso somem. */
    internal fun clear() {
        clearChoices()
        error = null
        notice = null
    }

    internal fun close() {
        closed = true
        clear()
        jobs.cancel()
    }

    override fun toString(): String = "GuestSensitiveState(busy=$busy, choices=${choices.size})"

    /** A gravação, sob a trava única do perfil: a versão devolvida (com o `ETag` novo) passa a ser a do perfil. */
    private fun write(input: SensitiveDataInput) {
        if (!profile.tryBeginWrite()) return
        val guestId = profile.guestId
        busy = true
        error = null
        disabilityError = null
        notice = null
        ownScope.launch {
            try {
                val next = source.recordSensitiveData(guestId, input)
                if (closed) return@launch
                profile.replaceVersion(next)
                clear()
                notice = GuestText.SENSITIVE_SAVED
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
        val problem = failure as? ApiError.Problem
        val onField = problem?.fieldErrors?.firstOrNull { it.field == DISABILITY }
        when {
            problem?.code == SENSITIVE_DATA_INVALID -> disabilityError = failure.userMessage
            onField != null -> disabilityError = onField.message
            else -> error = failure.userMessage
        }
    }
}
