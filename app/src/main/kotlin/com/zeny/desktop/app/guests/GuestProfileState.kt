package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.sdk.model.GuestResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private const val MANAGE = "guests.profiles.manage"

/** As abas do perfil, na ordem da tela. */
enum class GuestTab(
    val label: String,
) {
    DATA("Dados"),
    DOCUMENTS("Documentos"),
}

/**
 * O perfil de um hóspede aberto pelo id: carrega ao nascer, guarda a [version] com o `ETag`, e toda escrita a troca
 * ([replaceVersion]). Um perfil `MERGED` ou `ANONYMIZED` é só leitura, sem edição nem ações; o `MERGED` oferece abrir
 * o sobrevivente ([openMergedInto]). A edição ([startEdit]) só existe com `guests.profiles.manage` e o perfil `ACTIVE`;
 * o servidor continua decidindo. Depois de [close], nenhuma resposta muda o estado.
 */
@Suppress("TooManyFunctions") // carga, abas, edição e o sobrevivente do perfil unificado
class GuestProfileState(
    private val source: GuestSource,
    guestId: String,
    private val permissions: Set<String>,
    scope: CoroutineScope,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** A aba Documentos; o número revelado nela some ao trocar de aba, ao reler e ao fechar o perfil. */
    val documents = GuestDocumentsState(this, source, permissions, ownScope)

    /** O id do perfil mostrado; muda ao abrir o sobrevivente de um perfil unificado. */
    var guestId by mutableStateOf(guestId)
        private set

    var version by mutableStateOf<GuestVersion?>(null)
        private set

    var loading by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var tab by mutableStateOf(GuestTab.DATA)
        private set

    /** O aviso do último salvamento; some ao abrir a edição ou reler. */
    var notice by mutableStateOf<String?>(null)
        private set

    /** A edição aberta da aba Dados; nula fora dela. */
    var edit by mutableStateOf<GuestEditState?>(null)
        private set

    private var generation = 0
    private var closed = false

    private val status: GuestResponse.Status? get() = version?.guest?.status

    /**
     * Com `guests.profiles.manage`, o perfil `ACTIVE` e nenhuma escrita de documento em voo: ela sobe o `ETag`, e uma
     * edição aberta antes dela salvaria com o `If-Match` velho (inverso da trava documento→edição).
     */
    val canEdit: Boolean
        get() = MANAGE in permissions && status == GuestResponse.Status.ACTIVE && !documents.busy

    /**
     * Clicar fora ou o Esc só fecham o perfil sem edição aberta (ela se fecha pelo "Cancelar", nunca em silêncio) e sem
     * escrita de documento em curso (o resultado ficaria desconhecido).
     */
    val canDismiss: Boolean get() = edit == null && !documents.busy

    /** Por que o perfil é só leitura; nulo no perfil ativo. */
    val statusNotice: String?
        get() =
            when (status) {
                GuestResponse.Status.MERGED -> GuestText.MERGED
                GuestResponse.Status.ANONYMIZED -> GuestText.ANONYMIZED
                else -> null
            }

    /** O id do sobrevivente de um perfil `MERGED`; nulo nos demais. */
    val mergedInto: String?
        get() =
            version
                ?.guest
                ?.takeIf { it.status == GuestResponse.Status.MERGED }
                ?.let { (it.mergedInto as? Option.Some)?.value?.toString() }

    init {
        reload()
    }

    fun reload() {
        if (closed) return
        closeEdit()
        documents.hide()
        notice = null
        val mine = ++generation
        val id = guestId
        loading = true
        error = null
        ownScope.launch {
            try {
                val read = source.profile(id)
                if (mine == generation) version = read
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (mine == generation) error = (e as? ApiError ?: ApiError.Network(e)).userMessage
            } finally {
                if (mine == generation) loading = false
            }
        }
    }

    /** Toda escrita do perfil devolve a versão nova: ela passa a ser a guardada. */
    fun replaceVersion(v: GuestVersion) {
        if (!closed) version = v
    }

    fun selectTab(tab: GuestTab) {
        if (tab != this.tab) documents.hide()
        this.tab = tab
    }

    fun openMergedInto() {
        val survivor = mergedInto ?: return
        guestId = survivor
        version = null
        reload()
    }

    fun startEdit() {
        val current = version ?: return
        if (closed || !canEdit || edit != null) return
        notice = null
        edit =
            GuestEditState(
                source = source,
                current = current,
                permissions = permissions,
                scope = ownScope,
                onSaved = {
                    replaceVersion(it)
                    closeEdit()
                    notice = GuestText.SAVED
                },
                onReread = ::replaceVersion,
            )
    }

    fun cancelEdit() = closeEdit()

    fun close() {
        closed = true
        closeEdit()
        documents.close()
        jobs.cancel()
    }

    override fun toString(): String = "GuestProfileState(loading=$loading, editing=${edit != null})"

    private fun closeEdit() {
        edit?.close()
        edit = null
    }
}
