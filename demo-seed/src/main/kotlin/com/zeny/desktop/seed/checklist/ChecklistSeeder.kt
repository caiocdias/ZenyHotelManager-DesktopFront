package com.zeny.desktop.seed.checklist

import com.zeny.desktop.seed.data.SeedReport

/**
 * Semeia o modelo "Vistoria da UH" e o deixa publicado, para a demo iniciar uma execução avulsa. Sem o modelo ativo,
 * cria e publica (o `If-Match` é o `ETag` da criação); ativo sem versão publicada, publica com o `ETag` lido do
 * modelo; já publicado, nada muda.
 */
class ChecklistSeeder(
    private val gateway: ChecklistGateway,
    private val report: SeedReport,
) {
    suspend fun seed(spec: ChecklistTemplateSpec = ROOM_INSPECTION) {
        val existing = gateway.activeTemplate(spec.name)
        when {
            existing == null -> {
                val created = gateway.createTemplate(spec)
                gateway.publish(created.id, created.etag)
                report.checklistTemplate(created = true, published = true)
            }

            !existing.published -> {
                gateway.publish(existing.id, gateway.templateEtag(existing.id))
                report.checklistTemplate(created = false, published = true)
            }

            else -> {
                report.checklistTemplate(created = false, published = false)
            }
        }
    }

    companion object {
        /** O modelo da demo: a descrição do dano só aparece com a cama "Não OK". */
        val ROOM_INSPECTION =
            ChecklistTemplateSpec(
                name = "Vistoria da UH",
                sections =
                    listOf(
                        ChecklistSectionSpec(
                            title = "Quarto",
                            items =
                                listOf(
                                    ChecklistItemSpec("bed", "Cama arrumada", ChecklistItemKind.CHECK, required = true),
                                    ChecklistItemSpec(
                                        "minibar",
                                        "Itens do frigobar",
                                        ChecklistItemKind.QUANTITY,
                                        required = false,
                                        unit = "un",
                                    ),
                                    ChecklistItemSpec(
                                        "damage_note",
                                        "Descreva o dano",
                                        ChecklistItemKind.TEXT,
                                        required = false,
                                        visibleWhen = ItemCondition("bed", "NOT_OK"),
                                    ),
                                    ChecklistItemSpec(
                                        "photo",
                                        "Foto do quarto",
                                        ChecklistItemKind.PHOTO,
                                        required = true,
                                    ),
                                ),
                        ),
                    ),
            )
    }
}
