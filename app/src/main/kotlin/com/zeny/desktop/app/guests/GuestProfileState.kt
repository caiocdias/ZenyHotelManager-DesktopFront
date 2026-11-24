package com.zeny.desktop.app.guests

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.CompanyChoice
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
private const val ATTACHMENTS_READ = "guests.attachments.read"
private const val COMPANIES_READ = "guests.companies.read"

/** As abas do perfil, na ordem da tela. */
enum class GuestTab(
    val label: String,
) {
    DATA("Dados"),
    DOCUMENTS("Documentos"),
    SENSITIVE("Dados FNRH"),
    CONSENTS("Consentimentos"),
    ATTACHMENTS("Anexos"),
    RIGHTS("Direitos do titular"),
}

/**
 * O perfil de um hóspede aberto pelo id: carrega ao nascer, com os consentimentos, guarda a [version] com o `ETag`, e
 * toda escrita a troca ([replaceVersion], ou [rereadVersion] depois de uma escrita sem `ETag`). Um perfil `MERGED` ou
 * `ANONYMIZED` é só leitura, sem edição nem ações (menos revogar consentimento); o `MERGED` oferece abrir o
 * sobrevivente ([openMergedInto]). A edição ([startEdit]) só existe com `guests.profiles.manage` e o perfil `ACTIVE`;
 * o servidor continua decidindo. Depois de [close], nenhuma resposta muda o estado.
 *
 * A trava única de escrita ([writeBusy]): uma escrita de aba por vez (documento, dados sensíveis ou consentimento),
 * nenhuma com a edição dos Dados aberta, e nenhuma edição, releitura ([reload]) nem sobrevivente aberto com escrita em
 * voo, porque toda escrita sobe o `ETag`. Trocar e reler a versão compartilham a geração: a leitura mais velha é
 * descartada. O envio e a retirada de anexo também passam pela trava, mas não mudam a versão.
 *
 * A lista de restrição ([restriction]) fica no corpo do perfil, acima das abas.
 *
 * A aba Anexos só existe com `guests.attachments.read` ([tabs]); as peças de arquivo ([files]) vêm do `AppRoot`, e
 * sem elas a aba não envia.
 */
@Suppress("TooManyFunctions") // carga, abas, edição e o sobrevivente do perfil unificado
class GuestProfileState(
    private val source: GuestSource,
    guestId: String,
    private val permissions: Set<String>,
    scope: CoroutineScope,
    files: GuestFileTools? = null,
    approvals: GuestApprovals? = null,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)

    /** A aba Documentos; o número revelado nela some ao trocar de aba, ao reler e ao fechar o perfil. */
    val documents = GuestDocumentsState(this, source, permissions, ownScope)

    /** A aba Consentimentos; a lista é lida junto com o perfil. */
    val consents = GuestConsentsState(this, source, permissions, ownScope)

    /** A aba Dados FNRH; os valores escolhidos somem ao trocar de aba, ao reler e ao fechar o perfil. */
    val sensitive = GuestSensitiveState(this, source, permissions, ownScope)

    /** A aba Anexos; a lista é lida ao abrir a aba pela primeira vez e depois da releitura do perfil. */
    val attachments = GuestAttachmentsState(this, source, permissions, files, ownScope)

    /** A lista de restrição, acima das abas; o aviso vem do perfil, e as ações passam pela trava única de escrita. */
    val restriction = GuestRestrictionState(this, source, permissions, ownScope)

    /** A aba Direitos do titular; a exportação passa pela trava única de escrita e pela aprovação de superior. */
    val rights = GuestRightsState(this, source, files, approvals, ownScope)

    /** As abas que este usuário vê, na ordem da tela. */
    val tabs: List<GuestTab> = GuestTab.entries.filter { it != GuestTab.ATTACHMENTS || ATTACHMENTS_READ in permissions }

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

    /** A edição dos Dados ou a lista de restrição já mudou o perfil: a busca de quem abriu o perfil está velha. */
    var saved by mutableStateOf(false)
        private set

    /** A edição aberta da aba Dados; nula fora dela. */
    var edit by mutableStateOf<GuestEditState?>(null)
        private set

    /** A única escrita do perfil em voo (documento, dados sensíveis ou consentimento), até ter a versão nova. */
    var writeBusy by mutableStateOf(false)
        private set

    /** O nome da empresa vinculada, lido por id a cada versão lida ou trocada (só com `guests.companies.read`). */
    private var company by mutableStateOf<CompanyChoice?>(null)

    private var generation = 0
    private var companyGeneration = 0
    private var closed = false

    /**
     * A empresa para a visão de leitura: nulo sem empresa vinculada; o nome (com "(desativada)") quando lido; senão
     * "Empresa vinculada" (sem a permissão, com a leitura em voo ou falha).
     */
    val companyText: String?
        get() {
            val id = linkedCompanyId() ?: return null
            return company?.takeIf { it.id == id }?.let(GuestText::companyName) ?: GuestText.COMPANY_LINKED
        }

    private val status: GuestResponse.Status? get() = version?.guest?.status

    private val mayEdit: Boolean get() = MANAGE in permissions && status == GuestResponse.Status.ACTIVE

    /**
     * Com `guests.profiles.manage`, o perfil `ACTIVE` e nenhuma escrita em voo: ela sobe o `ETag`, e uma edição aberta
     * antes de o perfil ter a versão nova salvaria com o `If-Match` velho.
     */
    val canEdit: Boolean get() = mayEdit && !writeBusy

    /** No lugar do "Editar", por que ele não está: uma escrita em voo. */
    val editHint: String? get() = GuestText.WAIT_WRITE.takeIf { mayEdit && writeBusy && edit == null }

    /**
     * Clicar fora ou o Esc só fecham o perfil sem edição aberta (ela se fecha pelo "Cancelar", nunca em silêncio) e sem
     * escrita em curso (o resultado ficaria desconhecido).
     */
    val canDismiss: Boolean get() = edit == null && !writeBusy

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
        if (closed || writeBusy) return
        clearShown()
        val mine = ++generation
        val id = guestId
        loading = true
        error = null
        reloadLists(id)
        ownScope.launch {
            try {
                val read = source.profile(id)
                if (mine == generation) {
                    version = read
                    restriction.onVersionRead()
                    readCompany()
                    if (tab == GuestTab.SENSITIVE) sensitive.open()
                }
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

    private fun linkedCompanyId(): String? = (version?.guest?.companyId as? Option.Some)?.value?.toString()

    /** Lê o nome da empresa vinculada; a resposta de uma leitura mais velha, ou de outra versão, cai fora. */
    private fun readCompany() {
        val mine = ++companyGeneration
        company = null
        val id = linkedCompanyId()
        if (id == null || COMPANIES_READ !in permissions) return
        ownScope.launch {
            try {
                val read = source.company(id)
                if (!closed && mine == companyGeneration) company = read
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // O nome é só de leitura: sem ele a tela mostra "Empresa vinculada".
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /** O que o perfil mostra de uma leitura anterior sai: edição, documento revelado, escolhas sensíveis e aviso. */
    private fun clearShown() {
        closeEdit()
        documents.hide()
        sensitive.clear()
        notice = null
    }

    /** Os consentimentos e os anexos são lidos de novo, e o visualizador de anexo fecha. */
    private fun reloadLists(id: String) {
        consents.load(id)
        attachments.reset(id)
        if (tab == GuestTab.ATTACHMENTS) attachments.open()
    }

    /**
     * O servidor anonimizou o perfil com a trava reservada: tudo o que o perfil mostra fica como numa releitura
     * ([clearShown], as listas relidas, a seção de restrição atualizada), e a busca de quem o abriu fica velha. Com
     * `etag` vazio (o servidor não mandou), a versão não é trocada aqui: [rereadVersion] a lê antes de soltar a trava.
     */
    internal fun applyAnonymized(v: GuestVersion) {
        if (closed) return
        if (v.etag.isNotEmpty()) {
            replaceVersion(v)
            restriction.onVersionRead()
        }
        settleAnonymized()
    }

    /** O perfil está anonimizado: limpo como numa releitura, listas relidas e a busca de quem o abriu fica velha. */
    private fun settleAnonymized() {
        clearShown()
        reloadLists(guestId)
        saved = true
    }

    /**
     * Depois de uma releitura que seguiu um resultado desconhecido ou um conflito: se ela trouxe o perfil
     * `ANONYMIZED`, a tela fica como no sucesso. Com a releitura falha ([GuestText.REREAD_FAILED]) não muda nada.
     * Devolve se aplicou.
     */
    internal fun settleIfRereadAnonymized(): Boolean {
        if (closed || status != GuestResponse.Status.ANONYMIZED || notice == GuestText.REREAD_FAILED) return false
        settleAnonymized()
        return true
    }

    /**
     * Toda escrita do perfil devolve a versão nova: ela passa a ser a guardada, e uma leitura em curso, mais velha, é
     * descartada (sem deixar o `loading` preso).
     */
    fun replaceVersion(v: GuestVersion) {
        if (closed) return
        generation++
        loading = false
        version = v
        readCompany()
        clearRereadFailure()
    }

    /**
     * O resumo do ADR 0010 (sem `guests.profiles.read`) só traz o `ETag` novo: ele passa a ser o guardado, sem tocar
     * nos campos do perfil, e uma leitura em curso, mais velha, é descartada.
     */
    internal fun replaceEtag(etag: String) {
        val current = version
        if (closed || current == null) return
        generation++
        loading = false
        version = current.copy(etag = etag)
        clearRereadFailure()
    }

    /** Uma escrita de fora da edição (a lista de restrição) mudou o perfil: a busca de quem abriu está velha. */
    internal fun markChanged() {
        saved = true
    }

    /** O aviso de releitura falha some quando uma escrita seguinte troca a versão. */
    private fun clearRereadFailure() {
        if (notice == GuestText.REREAD_FAILED) notice = null
    }

    /**
     * Relê o perfil [guestId] depois de uma escrita sem `ETag` e só então termina a escrita em voo. Só vale com a trava
     * reservada por [tryBeginWrite]: sem ela, não faz nada. A releitura é descartada se uma troca de versão mais nova
     * chegar antes, ou se o perfil mostrado for outro; a falha avisa em [notice]. [onDone] roda quando a trava se
     * solta.
     */
    internal fun rereadVersion(
        guestId: String,
        onDone: () -> Unit = {},
    ) {
        if (!writeBusy) {
            onDone()
            return
        }
        if (closed) {
            writeBusy = false
            onDone()
            return
        }
        val mine = ++generation
        loading = false
        ownScope.launch {
            try {
                val read = source.profile(guestId)
                if (mine == generation && guestId == this@GuestProfileState.guestId) {
                    version = read
                    restriction.onVersionRead()
                    readCompany()
                    clearRereadFailure()
                }
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                // A versão guardada fica (uma edição aberta depois que dê 412 relê o perfil), e o aviso diz isso.
                currentCoroutineContext().ensureActive()
                if (mine == generation && guestId == this@GuestProfileState.guestId) notice = GuestText.REREAD_FAILED
            } finally {
                writeBusy = false
                onDone()
            }
        }
    }

    /** Reserva a trava para uma escrita de aba: falso com a edição aberta, outra escrita em voo ou o perfil fechado. */
    internal fun tryBeginWrite(): Boolean {
        if (closed || edit != null || writeBusy) return false
        writeBusy = true
        return true
    }

    /** Solta a trava de uma escrita que terminou com a versão nova já guardada, ou que falhou. */
    internal fun endWrite() {
        writeBusy = false
    }

    fun selectTab(tab: GuestTab) {
        if (tab !in tabs) return
        if (tab != this.tab) {
            documents.hide()
            sensitive.clearChoices()
            attachments.hideViewer()
        }
        this.tab = tab
        if (tab == GuestTab.SENSITIVE) sensitive.open()
        if (tab == GuestTab.ATTACHMENTS) attachments.open()
    }

    fun openMergedInto() {
        if (writeBusy) return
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
                    saved = true
                    notice = GuestText.SAVED
                },
                onReread = ::replaceVersion,
                dietaryAllowed = { consents.hasActiveDietaryConsent },
            )
    }

    fun cancelEdit() = closeEdit()

    fun close() {
        closed = true
        closeEdit()
        documents.close()
        sensitive.close()
        consents.close()
        restriction.close()
        attachments.close()
        rights.close()
        jobs.cancel()
    }

    override fun toString(): String = "GuestProfileState(loading=$loading, editing=${edit != null})"

    private fun closeEdit() {
        edit?.close()
        edit = null
    }
}
