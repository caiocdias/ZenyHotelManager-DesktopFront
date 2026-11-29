package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.RegistryVersion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * A base das abas dos cadastros da "Gestão" (UHs e tarifas): uma lista com ativos e inativos (o filtro "Mostrar
 * inativos" começa desligado), um formulário de criar e editar e a confirmação de desativar e reativar. A edição por
 * substituição lê o item (`GET`) para ter o `ETag`, manda o `If-Match` e adota a resposta como a nova versão. Criar
 * tem um envio por vez (o contrato não tem `Idempotency-Key`) e, depois do sucesso, a lista é relida. A recusa do
 * servidor marca o campo (as recusas de duplicidade, em geral `409`, em [duplicateFields]); o `412` mostra a mensagem e
 * oferece "Recarregar", que relê e descarta a edição, sem regravar sozinho. Sem a permissão de escrita da aba
 * ([managePermission]), nada de escrita acontece. Quem herda chama [reload] ao fim da própria construção e [close]
 * cancela o que voa.
 */
@Suppress("TooManyFunctions") // ler, abrir o formulário, salvar e confirmar desativar e reativar
abstract class RegistryListState<R : Any, I : Any>(
    scope: CoroutineScope,
    permissions: Set<String>,
    managePermission: String,
    private val formFields: Set<String>,
    private val duplicateFields: Map<String, String>,
) {
    private val jobs = SupervisorJob(scope.coroutineContext[Job])
    private val ownScope = CoroutineScope(scope.coroutineContext + jobs)
    private var job: Job? = null
    private var etag: String? = null
    private var editingId: String? = null
    private var openToken = 0
    private var closed = false

    /** Pode escrever: tem a permissão de escrita da aba ([managePermission]). */
    val canManage = managePermission in permissions

    var items by mutableStateOf<List<R>>(emptyList())
        private set
    var showInactive by mutableStateOf(false)
    var loading by mutableStateOf(true)
        private set

    /** A leitura da lista falhou: "Tentar de novo". */
    var error by mutableStateOf<ApiError?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    /** O formulário de criar ou editar está aberto. */
    var formOpen by mutableStateOf(false)
        private set

    /** Está lendo o item para a edição. */
    var opening by mutableStateOf(false)
        private set

    /** O resultado da última ação, já em pt-BR. */
    var message by mutableStateOf<String?>(null)
        protected set

    /** `412`: a aba oferece "Recarregar" e não regrava. */
    var staleOffered by mutableStateOf(false)
        private set
    var fieldErrors by mutableStateOf<Map<String, String>>(emptyMap())
        protected set

    /** O item que espera a confirmação de desativar ou reativar. */
    var pendingToggle by mutableStateOf<R?>(null)
        private set

    /** Os itens que a lista mostra: só os ativos, ou todos com [showInactive]. */
    open val visible: List<R>
        get() = if (showInactive) items else items.filter(::isActive)

    /** O cadastro tem desativar e reativar; sem isso (setor, turno), a lista não mostra o filtro nem o botão. */
    open val supportsDeactivation: Boolean get() = true

    /** O item tem o botão de desativar ou reativar; o padrão de escala só desativa (sem reativar no contrato). */
    open fun canToggle(item: R): Boolean = supportsDeactivation

    /** Pode abrir um item (ler a versão); por padrão, quem escreve. Quem herda amplia para quem só age sobre o item. */
    open val canOpen: Boolean
        get() = canManage

    /** Aberto, fora de leitura, envio e `412`, e com permissão. */
    val canSave: Boolean
        get() = canManage && formOpen && !opening && !saving && !staleOffered

    protected abstract suspend fun fetchAll(): List<R>

    protected abstract suspend fun fetchOne(id: String): RegistryVersion<R>

    protected abstract suspend fun create(input: I): RegistryVersion<R>

    protected abstract suspend fun update(
        id: String,
        input: I,
        etag: String,
    ): RegistryVersion<R>

    protected abstract suspend fun setActive(
        item: R,
        active: Boolean,
    ): R

    abstract fun idOf(item: R): String

    abstract fun isActive(item: R): Boolean

    abstract fun nameOf(item: R): String

    /** Passa o item ao formulário; `null` o esvazia. */
    protected abstract fun fill(item: R?)

    /** O que a tela mandaria, ou `null` com a recusa de cada campo em [errors], sem ir à rede. */
    protected abstract fun checked(errors: MutableMap<String, String>): I?

    /** A versão (valor e `ETag`) que o formulário de edição adotou; quem herda a guarda se precisar dela. */
    protected open fun onAdopted(read: RegistryVersion<R>) = Unit

    /**
     * A mensagem de uma recusa do servidor que a aba sabe escrever melhor que o catálogo (por exemplo, com o local do
     * erro); `null` deixa a mensagem padrão.
     */
    protected open fun refusalMessage(error: ApiError): String? = null

    /** O formulário fechou (ou a lista foi relida): a versão adotada não vale mais. */
    protected open fun onFormClosed() = Unit

    protected abstract val createdText: String
    protected abstract val savedText: String
    protected abstract val deactivatedText: String
    protected abstract val reactivatedText: String

    /** Lê o que o formulário e o filtro oferecem de outros cadastros (tipos, características); a base não lê nada. */
    protected open suspend fun loadChoices() = Unit

    /**
     * Relê as escolhas vindas de outros cadastros, sem tocar na lista nem no formulário aberto. A falha mantém o que
     * já se sabia: ela não esconde a lista da aba.
     */
    fun refreshChoices() {
        if (closed) return
        ownScope.launch {
            try {
                loadChoices()
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
            }
        }
    }

    /** Relê a lista; a edição, a recusa e o `412` somem. A leitura anterior em voo é cancelada. */
    fun reload() {
        if (closed) return
        job?.cancel()
        closeForm()
        loading = true
        error = null
        refreshChoices()
        job =
            ownScope.launch {
                try {
                    items = fetchAll()
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    currentCoroutineContext().ensureActive()
                    error = e.asApiError()
                }
                loading = false
            }
    }

    /** Abre o formulário vazio para criar. */
    open fun startCreate() {
        if (closed || !canManage || saving) return
        closeForm()
        fill(null)
        formOpen = true
    }

    /** Abre a edição de [item]: lê o item para ter a versão (`ETag`) e preenche o formulário. */
    open fun edit(item: R) {
        if (closed || !canOpen || saving) return
        closeForm()
        formOpen = true
        opening = true
        val id = idOf(item)
        val token = openToken
        ownScope.launch {
            try {
                val read = fetchOne(id)
                currentCoroutineContext().ensureActive()
                if (token != openToken) return@launch
                editingId = id
                adopt(read)
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                if (token != openToken) return@launch
                formOpen = false
                message = e.asApiError().userMessage
            } finally {
                if (token == openToken) opening = false
            }
        }
    }

    /** Fecha o formulário sem enviar nada. */
    fun cancelForm() {
        if (!saving) closeForm()
    }

    fun save() {
        if (closed || !canSave) return
        val errors = mutableMapOf<String, String>()
        val input = checked(errors)
        fieldErrors = errors
        if (input == null) return
        message = null
        saving = true
        val id = editingId
        val read = etag
        ownScope.launch {
            try {
                if (id == null) {
                    create(input)
                    currentCoroutineContext().ensureActive()
                    closeForm()
                    message = createdText
                    refresh()
                } else {
                    val saved = update(id, input, checkNotNull(read))
                    currentCoroutineContext().ensureActive()
                    adopt(saved)
                    message = savedText
                    refresh()
                }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                saving = false
            }
        }
    }

    /**
     * Uma escrita do item aberto que não é o "Salvar" (publicar): um envio por vez, com o `ETag` lido. [block] faz a
     * escrita e devolve o [WriteResult]: o item relido (valor e `ETag` novos), que o formulário adota, e o texto do
     * resultado. Se a escrita deu certo mas a releitura falhou, o item vem `null`: a lista é relida, o texto sai com o
     * aviso e o formulário oferece "Recarregar" (o `ETag` lido não vale mais). A falha da escrita (o `412` inclusive)
     * segue o caminho do "Salvar".
     */
    protected fun writeOpen(block: suspend (id: String, etag: String) -> WriteResult<R>) {
        val target = editingId?.let { id -> etag?.let { id to it } }
        if (closed || !canSave || target == null) return
        message = null
        saving = true
        ownScope.launch {
            try {
                val written = block(target.first, target.second)
                currentCoroutineContext().ensureActive()
                written.reread?.let(::adopt)
                if (written.reread == null) staleOffered = true
                message = written.text
                refresh()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                fail(e.asApiError())
            } finally {
                saving = false
            }
        }
    }

    /** Pede a confirmação de desativar (item ativo) ou reativar (item inativo). */
    fun askToggle(item: R) {
        if (!supportsDeactivation || !canToggle(item)) return
        if (closed || !canManage || saving) return
        pendingToggle = item
    }

    fun cancelToggle() {
        pendingToggle = null
    }

    /** Desativa ou reativa o item confirmado e relê a lista. */
    fun confirmToggle() {
        val item = pendingToggle ?: return
        pendingToggle = null
        if (closed || !canManage || saving) return
        val activate = !isActive(item)
        message = null
        saving = true
        ownScope.launch {
            try {
                setActive(item, activate)
                currentCoroutineContext().ensureActive()
                message = if (activate) reactivatedText else deactivatedText
                refresh()
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                currentCoroutineContext().ensureActive()
                message = e.asApiError().userMessage
            } finally {
                saving = false
            }
        }
    }

    open fun close() {
        closed = true
        jobs.cancel()
    }

    override fun toString(): String = "${this::class.simpleName}(loading=$loading, saving=$saving)"

    /** Relê a lista depois de uma escrita que deu certo; se falhar, a lista anterior fica e a mensagem traz o erro. */
    private suspend fun refresh() {
        try {
            items = fetchAll()
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            currentCoroutineContext().ensureActive()
            message = listOfNotNull(message, e.asApiError().userMessage).joinToString(" ")
        }
    }

    private fun adopt(read: RegistryVersion<R>) {
        etag = read.etag
        fill(read.value)
        onAdopted(read)
        fieldErrors = emptyMap()
        staleOffered = false
    }

    /**
     * Adota uma versão nova do item aberto que veio de fora do formulário (a derivação): guarda o `ETag`, troca o item
     * da lista e avisa [onAdopted], sem refazer o formulário nem descartar o que foi digitado.
     */
    protected fun adoptExternal(read: RegistryVersion<R>) {
        val id = idOf(read.value)
        if (editingId != id) return
        etag = read.etag
        staleOffered = false
        items = items.map { if (idOf(it) == id) read.value else it }
        onAdopted(read)
    }

    /**
     * Uma releitura de fora do formulário (a derivação) trouxe uma versão que o formulário não adotou: troca o item da
     * lista e oferece "Recarregar", sem avançar o `ETag` nem regravar com campos da versão antiga.
     */
    protected fun offerReloadFor(read: RegistryVersion<R>) {
        val id = idOf(read.value)
        if (editingId != id) return
        items = items.map { if (idOf(it) == id) read.value else it }
        staleOffered = true
        message = ApiError.PreconditionFailed(null).userMessage
    }

    private fun closeForm() {
        openToken++
        formOpen = false
        opening = false
        editingId = null
        etag = null
        fieldErrors = emptyMap()
        staleOffered = false
        message = null
        pendingToggle = null
        onFormClosed()
    }

    private fun fail(failure: ApiError) {
        val duplicate =
            (failure as? ApiError.Problem)?.takeIf { problem ->
                problem.code?.let { it in duplicateFields } ==
                    true
            }
        val field = duplicate?.code?.let(duplicateFields::get)
        if (duplicate != null && field != null) {
            fieldErrors = mapOf(field to (refusalMessage(failure) ?: duplicate.userMessage))
            return
        }
        when (val outcome = saveFailureOf(failure, formFields)) {
            is SaveFailure.Stale -> {
                staleOffered = true
                message = outcome.message
            }

            is SaveFailure.Refused -> {
                fieldErrors = outcome.fieldErrors
                message = refusalMessage(failure) ?: outcome.message
            }
        }
    }
}

/** O resultado de uma escrita do item aberto: o item relido (`null` se a releitura falhou) e o texto para a pessoa. */
class WriteResult<R : Any>(
    val reread: RegistryVersion<R>?,
    val text: String,
)
