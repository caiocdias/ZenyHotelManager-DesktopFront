package com.zeny.desktop.seed.checklist

/** Os tipos de item que o modelo do seed usa. */
enum class ChecklistItemKind { CHECK, QUANTITY, TEXT, PHOTO }

/** A condição de um item: ele só aparece se o item [itemKey] (anterior) tiver a resposta [answer]. */
data class ItemCondition(
    val itemKey: String,
    val answer: String,
)

data class ChecklistItemSpec(
    val key: String,
    val label: String,
    val kind: ChecklistItemKind,
    val required: Boolean,
    val unit: String? = null,
    val visibleWhen: ItemCondition? = null,
)

data class ChecklistSectionSpec(
    val title: String,
    val items: List<ChecklistItemSpec>,
)

/** O contexto do modelo: `HOUSEKEEPING` é o checklist da limpeza da tarefa; `INSPECTION`, o da inspeção. */
enum class ChecklistTemplateContext { OTHER, HOUSEKEEPING, INSPECTION }

/**
 * Um modelo de checklist do seed: o nome, as seções, o contexto e se ele vale só para o tipo de limpeza de saída
 * ([restrictToCheckoutType]; sem isso, a aplicabilidade vai vazia, e o modelo seria o geral do contexto).
 */
data class ChecklistTemplateSpec(
    val name: String,
    val sections: List<ChecklistSectionSpec>,
    val context: ChecklistTemplateContext = ChecklistTemplateContext.OTHER,
    val restrictToCheckoutType: Boolean = false,
)

/** Um modelo já gravado: o id e se ele tem versão publicada. */
data class TemplateFound(
    val id: String,
    val published: Boolean,
)

/** O id de um modelo e o `ETag` da resposta que o trouxe. */
data class TemplateVersion(
    val id: String,
    val etag: String,
)

/** O que o seed dos modelos de checklist precisa do servidor. */
interface ChecklistGateway {
    /** O modelo ativo com este nome no [context], ou `null`. */
    suspend fun activeTemplate(
        name: String,
        context: ChecklistTemplateContext = ChecklistTemplateContext.OTHER,
    ): TemplateFound?

    /** Cria o rascunho do modelo, sem publicar; com [cleaningTypeIds], restrito a esses tipos de limpeza. */
    suspend fun createTemplate(
        spec: ChecklistTemplateSpec,
        cleaningTypeIds: List<String> = emptyList(),
    ): TemplateVersion

    /** O `ETag` atual do modelo, lido do próprio modelo. */
    suspend fun templateEtag(id: String): String

    /** Publica o rascunho como uma versão nova, com o `If-Match` [etag]. */
    suspend fun publish(
        id: String,
        etag: String,
    )
}
