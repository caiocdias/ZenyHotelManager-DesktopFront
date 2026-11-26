package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.app.approval.ApprovalPendingException
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.GuestDataExport
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.http.ApiResponse
import com.zeny.desktop.sdk.model.GuestResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path

private const val SUGGESTED_NAME = "dados-do-titular.json"
private const val CONFLICT = 409
private const val SERVER_ERROR = 500
private const val ACTIVE_STAY_CODE = "GUEST_HAS_ACTIVE_STAY"
private val EXPORTABLE = setOf(GuestResponse.Status.ACTIVE, GuestResponse.Status.ANONYMIZED)

/**
 * A aprovação de superior das ações do titular, uma função por tipo de resultado (como o `FolioWiring`): recebe a
 * ação, roda-a pelo coordenador da casca e devolve a resposta, ou `null` se o usuário cancelou.
 */
class GuestApprovals(
    val export: suspend (ApprovableAction<GuestDataExport>) -> ApiResponse<GuestDataExport>?,
    val anonymize: suspend (ApprovableAction<GuestVersion>) -> ApiResponse<GuestVersion>?,
)

/** Os dois passos da confirmação de "Anonimizar o perfil". */
enum class AnonymizeStep { NONE, FIRST, SECOND }

/**
 * A aba "Direitos do titular" do [profile]. A exportação mostra primeiro o aviso de dado pessoal ([requestExport],
 * depois [confirmWarning]), pede o destino ao seletor das [files] e só então chama o servidor (cancelar o aviso ou o
 * destino não gera acesso na trilha nem reserva a trava). A chamada, a aprovação de superior e a gravação passam pela
 * trava única de escrita do perfil. O pacote existe só em memória, entre a resposta e a gravação direta no destino
 * (sem arquivo temporário, ADR 0009); com falha na gravação depois de o destino ter sido aberto, o arquivo parcial é
 * apagado. Nem o conteúdo nem o caminho aparecem em texto algum.
 *
 * A anonimização (só em perfil `ACTIVE`) pede dois passos: o texto do que sai e do que fica ([requestAnonymize],
 * [continueAnonymize]) e a palavra [GuestText.ANONYMIZE_WORD] exata ([confirmationWord], [confirmAnonymize]). Fechar ou
 * cancelar em qualquer passo não chama o servidor. A chamada e a aprovação de superior passam pela trava única do
 * perfil, que troca a versão ([GuestProfileState.applyAnonymized]); sem `Idempotency-Key`, o resultado desconhecido
 * não é repetido: o perfil é relido antes de soltar a trava.
 *
 * Nasce com o [GuestProfileState], que o fecha. Sem [approvals] (fora da casca), a ação segue sem aprovação.
 */
@Suppress("TooManyFunctions") // a exportação e a anonimização, cada uma com seus passos, sob a mesma trava
class GuestRightsState(
    private val profile: GuestProfileState,
    private val source: GuestSource,
    private val files: GuestFileTools?,
    approvals: GuestApprovals?,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private val approveExport: suspend (ApprovableAction<GuestDataExport>) -> ApiResponse<GuestDataExport>? =
        approvals?.export ?: { it.run(null) }
    private val approveAnonymize: suspend (ApprovableAction<GuestVersion>) -> ApiResponse<GuestVersion>? =
        approvals?.anonymize ?: { it.run(null) }

    /** O aviso de dado pessoal está aberto, à espera de "Continuar" ou "Cancelar". */
    var warningOpen by mutableStateOf(false)
        private set

    /** A exportação em voo é deste estado (da chamada à gravação). */
    var busy by mutableStateOf(false)
        private set

    /** O resultado da última exportação; nulo antes dela. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** O que deu errado, em texto de pessoa, sem caminho nem conteúdo. */
    var error by mutableStateOf<String?>(null)
        private set

    /** A anonimização em voo é deste estado (da chamada à versão nova). */
    var anonymizing by mutableStateOf(false)
        private set

    /** O passo da confirmação, que fecha sozinho quando o perfil relido deixa de ser `ACTIVE`. */
    var anonymizeStep: AnonymizeStep
        get() = if (status == GuestResponse.Status.ACTIVE) step else AnonymizeStep.NONE
        private set(value) {
            step = value
        }

    private var step by mutableStateOf(AnonymizeStep.NONE)

    /** A palavra digitada no segundo passo; some ao cancelar, fechar ou concluir. */
    var confirmationWord by mutableStateOf("")

    private var closed = false

    private val status: GuestResponse.Status? get() = profile.version?.guest?.status

    /** O texto fixo do aviso, mostrado antes de escolher o destino. */
    val warning: String get() = GuestText.EXPORT_WARNING

    /** O texto fixo do primeiro passo da anonimização: o que sai e o que fica. */
    val anonymizeWarning: String get() = GuestText.ANONYMIZE_WARNING

    /** "Anonimizar o perfil" só existe no perfil `ACTIVE` (o `ANONYMIZED` já está, e o `MERGED` não oferece ação). */
    val showAnonymize: Boolean get() = status == GuestResponse.Status.ACTIVE

    /** A anonimização só se habilita com o perfil livre: sem edição aberta e sem escrita em voo. */
    val anonymizeEnabled: Boolean get() = !closed && !busy && !anonymizing && busyReason() == null

    /** "Anonimizar definitivamente" só habilita no segundo passo, com a palavra exata. */
    val canConfirmAnonymize: Boolean
        get() =
            anonymizeStep == AnonymizeStep.SECOND && confirmationWord == GuestText.ANONYMIZE_WORD && !closed &&
                !anonymizing

    /** Perfil `ACTIVE` ou `ANONYMIZED`, e as peças de arquivo da casca: sem elas não há onde gravar. */
    val showExport: Boolean
        get() = files != null && status in EXPORTABLE

    /** Num perfil `MERGED` nenhuma ação é oferecida: o pedido vai ao perfil atual. */
    val mergedHint: String? get() = GuestText.RIGHTS_MERGED.takeIf { status == GuestResponse.Status.MERGED }

    /** A exportação só se habilita com o perfil livre: sem edição aberta e sem escrita em voo. */
    val exportEnabled: Boolean get() = exportEnabledIgnoringProfile && busyReason() == null

    private val exportEnabledIgnoringProfile: Boolean get() = !closed && !busy && !anonymizing

    /** "Exportar os dados": abre o aviso; nada vai ao seletor nem ao servidor antes do "Continuar". */
    fun requestExport() {
        if (!showExport || warningOpen || !exportEnabledIgnoringProfile) return
        notice = null
        error = busyReason()
        if (error == null) warningOpen = true
    }

    fun cancelWarning() {
        warningOpen = false
    }

    /** "Continuar": pede o destino (despachante de UI) e, escolhido, exporta. */
    fun confirmWarning() {
        val tools = files
        if (!warningOpen || tools == null || closed) return
        warningOpen = false
        ownScope.launch { chooseAndExport(tools) }
    }

    /** "Anonimizar o perfil": abre o primeiro passo; nada vai ao servidor antes do segundo. */
    fun requestAnonymize() {
        if (!showAnonymize || anonymizeStep != AnonymizeStep.NONE || closed) return
        notice = null
        error = busyReason()
        if (error == null) anonymizeStep = AnonymizeStep.FIRST
    }

    /** "Continuar" do primeiro passo. */
    fun continueAnonymize() {
        if (anonymizeStep == AnonymizeStep.FIRST) anonymizeStep = AnonymizeStep.SECOND
    }

    fun cancelAnonymize() {
        anonymizeStep = AnonymizeStep.NONE
        confirmationWord = ""
    }

    /** "Anonimizar definitivamente": reserva a trava e chama o servidor, com a aprovação de superior se pedida. */
    fun confirmAnonymize() {
        if (!canConfirmAnonymize) return
        cancelAnonymize()
        if (profile.tryBeginWrite()) {
            ownScope.launch { anonymize() }
        } else {
            error = busyReason() ?: GuestText.WAIT_OTHER_WRITE
        }
    }

    fun close() {
        closed = true
        warningOpen = false
        cancelAnonymize()
        jobs.cancel()
    }

    override fun toString(): String = "GuestRightsState(busy=$busy, warningOpen=$warningOpen)"

    private fun busyReason(): String? =
        when {
            profile.edit != null -> GuestText.FINISH_EDIT_FIRST
            profile.writeBusy -> GuestText.WAIT_OTHER_WRITE
            else -> null
        }

    private suspend fun chooseAndExport(tools: GuestFileTools) {
        val target = chooseTarget(tools)
        if (target == null || closed) return
        if (profile.tryBeginWrite()) {
            export(tools, target)
        } else {
            error = busyReason() ?: GuestText.WAIT_OTHER_WRITE
        }
    }

    /** O destino escolhido, no despachante de UI; nulo se o usuário cancelou ou o seletor falhou (com o erro). */
    private suspend fun chooseTarget(tools: GuestFileTools): Path? =
        try {
            withContext(tools.ui) { tools.saveExport.choose(SUGGESTED_NAME) }
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            error = GuestText.SAVE_ERROR
            null
        }

    /**
     * Com a trava reservada: chama o servidor (com a aprovação, se pedida) e grava no [target]. O `409` (perfil
     * unificado ou anonimizado por outro usuário) relê o perfil antes de soltar a trava; as demais falhas soltam na
     * hora, e o botão repete.
     */
    private suspend fun export(
        tools: GuestFileTools,
        target: Path,
    ) {
        val guestId = profile.guestId
        error = null
        notice = null
        busy = true
        var reread = false
        try {
            val response = approveExport(source.exportGuestData(guestId))
            if (response != null && !closed) write(tools, target, response.value)
        } catch (
            @Suppress("SwallowedException") e: ApprovalPendingException,
        ) {
            if (!closed) error = GuestText.APPROVAL_PENDING
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            val failure = e as? ApiError ?: ApiError.Network(e)
            if (!closed) error = failure.userMessage
            reread = failure is ApiError.Problem && failure.status == CONFLICT
        } finally {
            busy = false
            if (reread) profile.rereadVersion(guestId) else profile.endWrite()
        }
    }

    /**
     * Com a trava reservada: anonimiza (com a aprovação, se pedida) e deixa o perfil como numa releitura. O resultado
     * desconhecido (rede) e o `409` (perfil já anonimizado ou unificado por outro usuário) releem o perfil antes de
     * soltar a trava; a estadia ativa e as demais recusas soltam na hora, e a versão guardada fica.
     */
    private suspend fun anonymize() {
        val guestId = profile.guestId
        error = null
        notice = null
        anonymizing = true
        var reread = false
        var settled = false
        try {
            val response = approveAnonymize(source.anonymizeGuest(guestId))
            if (response != null && !closed) {
                profile.applyAnonymized(response.value)
                notice = GuestText.ANONYMIZED_OK
                reread = response.value.etag.isEmpty()
                settled = true
            }
        } catch (
            @Suppress("SwallowedException") e: ApprovalPendingException,
        ) {
            if (!closed) error = GuestText.APPROVAL_PENDING
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            val failure = e as? ApiError ?: ApiError.Network(e)
            val unknown = outcomeUnknown(failure)
            if (!closed) error = if (unknown) GuestText.ANONYMIZE_UNKNOWN else failure.userMessage
            reread = unknown || isConflictToReread(failure)
        } finally {
            anonymizing = false
            when {
                reread && !settled -> profile.rereadVersion(guestId, ::settleAfterReread)
                reread -> profile.rereadVersion(guestId)
                else -> profile.endWrite()
            }
        }
    }

    /** A releitura trouxe o perfil anonimizado: o erro de "não confirmado" dá lugar ao aviso do sucesso. */
    private fun settleAfterReread() {
        if (!closed && profile.settleIfRereadAnonymized()) {
            error = null
            notice = GuestText.ANONYMIZED_OK
        }
    }

    /** Rede, resposta ilegível ou erro do servidor: a anonimização pode ter acontecido. */
    private fun outcomeUnknown(failure: ApiError): Boolean =
        failure is ApiError.Network || failure is ApiError.IncompatibleResponse || failure is ApiError.Unexpected ||
            (failure is ApiError.Problem && failure.status >= SERVER_ERROR)

    /** O `409` (menos a estadia ativa, que não muda o perfil) diz que o perfil mudou por fora. */
    private fun isConflictToReread(failure: ApiError): Boolean =
        failure is ApiError.Problem && failure.status == CONFLICT && failure.code != ACTIVE_STAY_CODE

    /** Grava direto no destino, no despachante de E/S; o pacote só vive nesta chamada. */
    private suspend fun write(
        tools: GuestFileTools,
        target: Path,
        export: GuestDataExport,
    ) {
        try {
            withContext(tools.io) { writePackage(target, export.json) }
            notice = GuestText.exported(export.hasAttachments)
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            error = GuestText.SAVE_ERROR
        }
    }
}

/**
 * Grava [bytes] direto em [target] (ADR 0009: sem arquivo temporário nem vizinho). Se abrir o destino falha, nada foi
 * criado nem tocado, e um arquivo existente fica como estava; se a gravação falha depois de aberto, o destino (criado
 * ou truncado por ela) é apagado, para não deixar um pacote pela metade.
 */
internal fun writePackage(
    target: Path,
    bytes: ByteArray,
    open: (Path) -> OutputStream = { Files.newOutputStream(it) },
) {
    val out = open(target)
    try {
        out.use { it.write(bytes) }
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        try {
            Files.deleteIfExists(target)
        } catch (
            @Suppress("TooGenericExceptionCaught") cleanup: Exception,
        ) {
            e.addSuppressed(cleanup)
        }
        throw e
    }
}
