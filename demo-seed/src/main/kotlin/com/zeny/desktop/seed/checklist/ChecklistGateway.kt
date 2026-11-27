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

/** Um modelo de checklist do seed: o nome e as seções. */
data class ChecklistTemplateSpec(
    val name: String,
    val sections: List<ChecklistSectionSpec>,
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
    /** O modelo ativo com este nome, ou `null`. */
    suspend fun activeTemplate(name: String): TemplateFound?

    /** Cria o rascunho do modelo, sem publicar. */
    suspend fun createTemplate(spec: ChecklistTemplateSpec): TemplateVersion

    /** O `ETag` atual do modelo, lido do próprio modelo. */
    suspend fun templateEtag(id: String): String

    /** Publica o rascunho como uma versão nova, com o `If-Match` [etag]. */
    suspend fun publish(
        id: String,
        etag: String,
    )
}
