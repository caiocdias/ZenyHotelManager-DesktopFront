package com.zeny.desktop.seed.checklist

/** O servidor em memória dos modelos: por nome, com o `ETag` de cada modelo e as chamadas feitas. */
class FakeChecklistGateway : ChecklistGateway {
    val templates = linkedMapOf<String, TemplateFound>()
    val etags = mutableMapOf<String, String>()
    val created = mutableListOf<ChecklistTemplateSpec>()
    val published = mutableListOf<Pair<String, String>>()
    var etagReads = 0

    override suspend fun activeTemplate(name: String): TemplateFound? = templates[name]

    override suspend fun createTemplate(spec: ChecklistTemplateSpec): TemplateVersion {
        created += spec
        val id = "template-${created.size}"
        templates[spec.name] = TemplateFound(id, published = false)
        etags[id] = "\"0\""
        return TemplateVersion(id, "\"0\"")
    }

    override suspend fun templateEtag(id: String): String {
        etagReads++
        return etags.getValue(id)
    }

    override suspend fun publish(
        id: String,
        etag: String,
    ) {
        published += id to etag
        val name = templates.entries.single { it.value.id == id }.key
        templates[name] = TemplateFound(id, published = true)
    }
}
