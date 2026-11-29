package com.zeny.desktop.app.management

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ChecklistTemplateInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ChecklistTemplateSummaryResponse
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineScope
import kotlin.uuid.Uuid

private const val FIELD_NAME = "name"
private const val FIELD_DRAFT = "draft"
private const val BAD_REQUEST = 400
private val SECTION_ITEM_PATH = Regex("""^sections\[(\d+)](?:\.items\[(\d+)])?""")

/** Uma linha da lista de modelos: o resumo do servidor, ou o modelo inteiro quando veio da leitura ou da escrita. */
data class ChecklistTemplateRow(
    val id: String,
    val name: String,
    val contextValue: String,
    val active: Boolean,
    val publishedVersion: Int?,
    val hasUnpublishedChanges: Boolean,
    val full: ChecklistTemplateResponse? = null,
)

private fun rowOf(summary: ChecklistTemplateSummaryResponse) =
    ChecklistTemplateRow(
        summary.id.toString(),
        summary.name,
        summary.context.value,
        summary.active,
        (summary.publishedVersion as? Option.Some)?.value,
        summary.hasUnpublishedChanges,
    )

private fun rowOf(full: ChecklistTemplateResponse) =
    ChecklistTemplateRow(
        full.id.toString(),
        full.name,
        full.context.value,
        full.active,
        (full.publishedVersion as? Option.Some)?.value,
        full.hasUnpublishedChanges,
        full,
    )

private fun RegistryVersion<ChecklistTemplateResponse>.asRow() = RegistryVersion(rowOf(value), etag)

/**
 * A aba "Modelos" da seção "Checklists": a lista em ordem de nome (ativos e inativos) com o contexto, a versão
 * publicada e o aviso "alterações não publicadas"; criar (nome, contexto e rascunho) e alterar o rascunho (nome, seções
 * e itens, pelo [draft]); desativar e reativar. O contexto só se escolhe na criação (depois é só leitura). A
 * aplicabilidade, as condições e as ações lidas voltam inteiras no `PUT` e a tela só as mostra, com nomes quando o
 * usuário lê os cadastros de apoio. Modelo inativo, ou sem `checklists.templates.manage`, abre só para leitura. O `412`
 * oferece "Recarregar"; o `400` do conteúdo mostra a seção e o item do `errors[]`, em pt-BR.
 */
@Suppress("TooManyFunctions") // a base pede uma função por papel; o resto é o formulário
class ChecklistTemplatesState(
    private val source: ChecklistConfigSource,
    private val scope: CoroutineScope,
    private val permissions: Set<String>,
) : RegistryListState<ChecklistTemplateRow, ChecklistTemplateInput>(
        scope,
        permissions,
        CHECKLIST_TEMPLATES_MANAGE,
        setOf(FIELD_NAME, FIELD_DRAFT),
        emptyMap(),
    ) {
    /** O rascunho do formulário aberto; o editor chama as operações dele. */
    var draft by mutableStateOf(ChecklistDraft.empty())
        private set

    /** Os contextos que o contrato aceita, para escolher na criação. */
    val offeredContexts: List<ChecklistTemplateResponse.Context> = ChecklistTemplateResponse.Context.entries

    /** O contexto escolhido na criação. */
    var contextChoice by mutableStateOf(offeredContexts.first())
        private set

    /** O modelo lido no formulário de edição; `null` na criação. */
    var readTemplate by mutableStateOf<ChecklistTemplateResponse?>(null)
        private set

    /** O que impede salvar o rascunho, com o local de cada item. */
    var problems by mutableStateOf<List<DraftProblem>>(emptyList())
        private set

    /** A recusa da última operação local do editor (tirar ou mudar o tipo de um item citado). */
    var editorMessage by mutableStateOf<String?>(null)
        private set

    /** As versões publicadas do modelo aberto, quando a pessoa as abriu; `null` fechadas. */
    var versions by mutableStateOf<ChecklistVersionsState?>(null)
        private set

    private var roomTypeNames by mutableStateOf<Map<String, String>?>(null)
    private var areaNames by mutableStateOf<Map<String, String>?>(null)
    private var cleaningTypeNames by mutableStateOf<Map<String, String>?>(null)

    override val canOpen: Boolean get() = canManage || CHECKLIST_TEMPLATES_READ in permissions

    /** O formulário aberto não se altera: sem `checklists.templates.manage` ou com o modelo inativo. */
    val formReadOnly: Boolean get() = !canManage || readTemplate?.active == false

    /** O contexto do modelo aberto, em pt-BR (só leitura). */
    val readContextLabel: String get() = ChecklistConfigText.context(readTemplate?.context?.value)

    /** Pode publicar: o formulário de um modelo ativo lido, fora de leitura, envio e `412`, com a permissão. */
    val canPublish: Boolean get() = canSave && readTemplate?.active == true

    override val createdText = ChecklistConfigText.TEMPLATE_CREATED
    override val savedText = ChecklistConfigText.TEMPLATE_SAVED
    override val deactivatedText = ChecklistConfigText.TEMPLATE_DEACTIVATED
    override val reactivatedText = ChecklistConfigText.TEMPLATE_REACTIVATED

    init {
        reload()
    }

    fun chooseContext(context: ChecklistTemplateResponse.Context) {
        if (readTemplate == null) contextChoice = context
    }

    /**
     * Publica o rascunho que se viu. Com alterações não salvas no formulário, não vai à rede: pede para salvar antes.
     * Publica com o `ETag` do rascunho lido e relê o modelo (a resposta é a versão, não o modelo), que traz o `ETag`
     * novo, a versão publicada e o fim de "alterações não publicadas".
     */
    fun publish() {
        val read = readTemplate
        if (read == null || !canPublish) return
        if (draft.differsFrom(read)) {
            message = ChecklistConfigText.PUBLISH_FIRST_SAVE
            return
        }
        writeOpen { id, etag ->
            val published = ChecklistConfigText.published(source.publishTemplate(id, etag).number)
            val reread = readOr<RegistryVersion<ChecklistTemplateRow>?>(null) { source.template(id).asRow() }
            WriteResult(reread, if (reread == null) "$published ${ChecklistConfigText.NOT_REREAD}" else published)
        }
    }

    /** Abre as versões publicadas do modelo aberto, só para leitura (precisa de `checklists.templates.read`). */
    fun openVersions() {
        val read = readTemplate ?: return
        if (CHECKLIST_TEMPLATES_READ !in permissions && !canManage) return
        versions?.close()
        versions = ChecklistVersionsState(source, scope, read.id.toString())
    }

    fun closeVersions() {
        versions?.close()
        versions = null
    }

    override fun close() {
        closeVersions()
        super.close()
    }

    /** O resultado de uma operação do editor: a recusa local vira [editorMessage]; a que deu certo a apaga. */
    fun edited(refusal: DraftProblem?) {
        editorMessage = refusal?.message
    }

    /** A linha da lista: "Governança · versão publicada 2 · alterações não publicadas". */
    fun detailOf(row: ChecklistTemplateRow): String =
        listOfNotNull(
            ChecklistConfigText.context(row.contextValue),
            row.publishedVersion?.let { "${ChecklistConfigText.PUBLISHED} $it" } ?: ChecklistConfigText.NOT_PUBLISHED,
            ChecklistConfigText.UNPUBLISHED_CHANGES.takeIf { row.hasUnpublishedChanges },
        ).joinToString(" · ")

    /** A aplicabilidade lida, uma linha por regra, só com nomes (ou contagens quando o cadastro não foi lido). */
    fun applicabilitySummary(): List<String> =
        readTemplate
            ?.applicability
            .orEmpty()
            .map { rule ->
                listOfNotNull(
                    named("Tipos de UH", rule.roomTypeIds, roomTypeNames, "tipo de UH", "tipos de UH"),
                    named("Áreas", rule.areaIds, areaNames, "área", "áreas"),
                    named(
                        "Tipos de limpeza",
                        rule.cleaningTypeIds,
                        cleaningTypeNames,
                        "tipo de limpeza",
                        "tipos de limpeza",
                    ),
                    rule.assetIds
                        .takeIf {
                            it.isNotEmpty()
                        }?.let { "${it.size} ${if (it.size == 1) "ativo" else "ativos"}" },
                ).joinToString(" · ").ifEmpty { ChecklistConfigText.APPLICABILITY_GENERAL }
            }

    /** A condição lida do item, com o rótulo do item citado e a resposta (nunca a `key` nem o `value`); ou `null`. */
    fun conditionText(item: DraftItem): String? {
        val condition = item.visibleWhen ?: return null
        val cited = draft.sections.flatMap { it.items }.firstOrNull { it.key == condition.itemKey }
        val label = cited?.label?.takeIf { it.isNotBlank() } ?: "outro item"
        val answer =
            when {
                cited?.type == ChecklistItemDto.Type.CHECK -> CHECK_ANSWERS[condition.answer] ?: "outra resposta"
                else -> cited?.options?.firstOrNull { it.value == condition.answer }?.label ?: "outra resposta"
            }
        return "${ChecklistConfigText.CONDITION}: $label = $answer"
    }

    /** As ações lidas do item em pt-BR, ou `null` quando não há. */
    fun actionsText(item: DraftItem): String? =
        item.actions
            .takeIf { it.isNotEmpty() }
            ?.joinToString(
                ", ",
                prefix = "${ChecklistConfigText.ACTIONS}: ",
            ) { ChecklistConfigText.actionType(it.type.value) }

    override suspend fun loadChoices() {
        roomTypeNames = readNames(ROOMS_REGISTRY_READ) { source.roomTypes().associate { it.id.toString() to it.name } }
        areaNames = readNames(ROOMS_REGISTRY_READ) { source.areas().associate { it.id.toString() to it.name } }
        cleaningTypeNames =
            readNames(HOUSEKEEPING_CONFIG_READ) { source.cleaningTypes().associate { it.id.toString() to it.name } }
    }

    override suspend fun fetchAll(): List<ChecklistTemplateRow> =
        source.templates().map(::rowOf).sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    override suspend fun fetchOne(id: String): RegistryVersion<ChecklistTemplateRow> = source.template(id).asRow()

    override suspend fun create(input: ChecklistTemplateInput): RegistryVersion<ChecklistTemplateRow> =
        source.createTemplate(input).asRow()

    override suspend fun update(
        id: String,
        input: ChecklistTemplateInput,
        etag: String,
    ): RegistryVersion<ChecklistTemplateRow> = source.updateTemplate(id, etag, input).asRow()

    override suspend fun setActive(
        item: ChecklistTemplateRow,
        active: Boolean,
    ): ChecklistTemplateRow =
        rowOf(if (active) source.reactivateTemplate(item.id) else source.deactivateTemplate(item.id))

    override fun idOf(item: ChecklistTemplateRow): String = item.id

    override fun isActive(item: ChecklistTemplateRow): Boolean = item.active

    override fun nameOf(item: ChecklistTemplateRow): String = item.name

    override fun fill(item: ChecklistTemplateRow?) {
        val full = item?.full
        readTemplate = full
        draft = full?.let(ChecklistDraft::from) ?: ChecklistDraft.empty()
        contextChoice = full?.context ?: offeredContexts.first()
        problems = emptyList()
        editorMessage = null
    }

    override fun onFormClosed() {
        closeVersions()
        readTemplate = null
        problems = emptyList()
        editorMessage = null
    }

    override fun checked(errors: MutableMap<String, String>): ChecklistTemplateInput? {
        val found = draft.validate()
        problems = found
        val read = readTemplate
        val refusal =
            when {
                found.isNotEmpty() -> ChecklistConfigText.DRAFT_HAS_PROBLEMS
                formReadOnly && read != null -> ChecklistConfigText.TEMPLATE_INACTIVE_READ_ONLY
                else -> null
            }
        if (refusal != null) {
            errors[FIELD_DRAFT] = refusal
            found
                .firstOrNull {
                    it.sectionIndex == null && it.itemIndex == null
                }?.let { errors[FIELD_NAME] = it.message }
        }
        return ChecklistTemplateInput(
            draft.name.trim(),
            read?.context ?: contextChoice,
            draft.toSections(),
            read?.applicability.orEmpty(),
        ).takeIf { refusal == null }
    }

    /** O `400` do conteúdo: cada erro com a seção e o item (de 1) do `errors[]`, com o texto pt-BR do servidor. */
    override fun refusalMessage(error: ApiError): String? {
        val problem = error as? ApiError.Problem
        val located = problem?.fieldErrors.orEmpty().filter { SECTION_ITEM_PATH.containsMatchIn(it.field) }
        if (problem == null || problem.status != BAD_REQUEST || located.isEmpty()) return null
        return located.joinToString("\n") { fieldError ->
            val text =
                fieldError.message.takeIf { it.isNotBlank() } ?: ChecklistConfigText.refusal(fieldError.code)
                    ?: ApiError.Problem(BAD_REQUEST, fieldError.code, null, emptyList()).userMessage
            val match = checkNotNull(SECTION_ITEM_PATH.find(fieldError.field))
            val section = match.groupValues[1].toInt() + 1
            val item = match.groupValues[2].takeIf { it.isNotEmpty() }?.let { it.toInt() + 1 }
            val place = if (item == null) "Seção $section" else "Seção $section, item $item"
            "$place: $text"
        }
    }

    private suspend fun readNames(
        permission: String,
        read: suspend () -> Map<String, String>,
    ): Map<String, String>? = if (permission in permissions) readOr<Map<String, String>?>(null) { read() } else null

    private fun named(
        title: String,
        ids: List<Uuid>,
        names: Map<String, String>?,
        singular: String,
        plural: String,
    ): String? {
        val known = ids.mapNotNull { names?.get(it.toString()) }
        val unknown = ids.size - known.size
        val parts = known + listOfNotNull("$unknown fora da lista".takeIf { unknown > 0 })
        return when {
            ids.isEmpty() -> null
            names == null -> "${ids.size} ${if (ids.size == 1) singular else plural}"
            else -> "$title: ${parts.joinToString(", ")}"
        }
    }

    private companion object {
        val CHECK_ANSWERS = mapOf("OK" to "OK", "NOT_OK" to "Não OK", "NOT_APPLICABLE" to "Não se aplica")
    }
}
