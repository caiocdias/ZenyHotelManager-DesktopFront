package com.zeny.desktop.seed.checklist

import com.zeny.desktop.seed.data.SeedReport

/**
 * Semeia o modelo "Vistoria da UH" ([seed], para a demo iniciar uma execução avulsa) e os modelos de limpeza e de
 * inspeção da tarefa ([seedTaskTemplates]), e os deixa publicados. Sem o modelo ativo, cria e publica (o
 * `If-Match` é o `ETag` da criação); ativo sem versão publicada, publica com o `ETag` lido do modelo; já publicado,
 * nada muda.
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

    /**
     * Os modelos de limpeza e de inspeção da demo, restritos ao tipo de limpeza de saída ([checkoutTypeId], o das
     * avulsas): sem ele (nenhum tipo ativo), pula os dois com um aviso. Mesma regra de [seed], uma linha por modelo.
     */
    suspend fun seedTaskTemplates(checkoutTypeId: String?) {
        if (checkoutTypeId == null) {
            report.warn(NO_CHECKOUT_TYPE)
            return
        }
        for (spec in TASK_TEMPLATES) {
            val existing = gateway.activeTemplate(spec.name, spec.context)
            when {
                existing == null -> {
                    val types = if (spec.restrictToCheckoutType) listOf(checkoutTypeId) else emptyList()
                    val created = gateway.createTemplate(spec, types)
                    gateway.publish(created.id, created.etag)
                    report.checklistTemplateNamed(spec.name, created = true, published = true)
                }

                !existing.published -> {
                    gateway.publish(existing.id, gateway.templateEtag(existing.id))
                    report.checklistTemplateNamed(spec.name, created = false, published = true)
                }

                else -> {
                    report.checklistTemplateNamed(spec.name, created = false, published = false)
                }
            }
        }
    }

    companion object {
        const val NO_CHECKOUT_TYPE =
            "nenhum tipo de limpeza ativo; os modelos de checklist de limpeza e de inspeção não foram criados."

        /** O checklist da limpeza de saída: nenhum item de foto obrigatório (a demo não depende de arquivo). */
        val HOUSEKEEPING_TEMPLATE =
            ChecklistTemplateSpec(
                name = "Limpeza da UH (demo)",
                sections =
                    listOf(
                        ChecklistSectionSpec(
                            title = "Quarto",
                            items =
                                listOf(
                                    ChecklistItemSpec("bed", "Cama arrumada", ChecklistItemKind.CHECK, required = true),
                                    ChecklistItemSpec(
                                        "bathroom",
                                        "Banheiro limpo",
                                        ChecklistItemKind.CHECK,
                                        required = true,
                                    ),
                                    ChecklistItemSpec(
                                        "towels",
                                        "Toalhas repostas",
                                        ChecklistItemKind.QUANTITY,
                                        required = false,
                                        unit = "un",
                                    ),
                                    ChecklistItemSpec(
                                        "bathroom_photo",
                                        "Foto do banheiro",
                                        ChecklistItemKind.PHOTO,
                                        required = false,
                                    ),
                                ),
                        ),
                    ),
                context = ChecklistTemplateContext.HOUSEKEEPING,
                restrictToCheckoutType = true,
            )

        /** O checklist da inspeção da limpeza de saída. */
        val INSPECTION_TEMPLATE =
            ChecklistTemplateSpec(
                name = "Inspeção da UH (demo)",
                sections =
                    listOf(
                        ChecklistSectionSpec(
                            title = "Quarto",
                            items =
                                listOf(
                                    ChecklistItemSpec("bed", "Cama arrumada", ChecklistItemKind.CHECK, required = true),
                                    ChecklistItemSpec(
                                        "bathroom",
                                        "Banheiro limpo",
                                        ChecklistItemKind.CHECK,
                                        required = true,
                                    ),
                                    ChecklistItemSpec(
                                        "minibar",
                                        "Frigobar conferido",
                                        ChecklistItemKind.CHECK,
                                        required = false,
                                    ),
                                ),
                        ),
                    ),
                context = ChecklistTemplateContext.INSPECTION,
                restrictToCheckoutType = true,
            )

        val TASK_TEMPLATES = listOf(HOUSEKEEPING_TEMPLATE, INSPECTION_TEMPLATE)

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
