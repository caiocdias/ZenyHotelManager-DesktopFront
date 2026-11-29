package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.sdk.model.ApplicabilityRuleDto
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ItemActionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistTemplatesStateTest {
    private val manage =
        setOf(CHECKLIST_TEMPLATES_READ, CHECKLIST_TEMPLATES_MANAGE, ROOMS_REGISTRY_READ, HOUSEKEEPING_CONFIG_READ)

    private fun TestScope.state(
        source: FakeChecklistConfigSource,
        permissions: Set<String> = manage,
    ) = ChecklistTemplatesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.open(
        state: ChecklistTemplatesState,
        id: String,
    ) {
        state.showInactive = true
        state.edit(state.items.first { it.id == id })
        runCurrent()
    }

    private fun ChecklistTemplatesState.fillNew() {
        startCreate()
        draft.name = "Vistoria final"
        draft.addSection()
        draft.setSectionTitle(0, "Quarto")
        draft.addItem(0)
        draft.setItemLabel(0, 0, "Quarto limpo")
        draft.addItem(0)
        draft.setItemType(0, 1, Type.PHOTO)
        draft.setItemLabel(0, 1, "Foto do banheiro")
        draft.setRequired(0, 1, true)
    }

    @Test
    fun createdTemplateAppearsInNameOrderUnpublished() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.showInactive = true
            assertEquals(listOf("limpeza de saída", "Vistoria"), state.visible.map { it.name })
            state.fillNew()
            state.chooseContext(ChecklistTemplateResponse.Context.MAINTENANCE)
            state.save()
            runCurrent()
            val sent = source.creates.single()
            assertEquals(ChecklistTemplateResponse.Context.MAINTENANCE, sent.context)
            assertEquals(emptyList(), sent.applicability)
            val items = sent.sections.single().items
            assertEquals(listOf("quarto_limpo", "foto_do_banheiro"), items.map { it.key })
            assertEquals(Type.PHOTO, items[1].type)
            assertTrue(items[1].required)
            assertFalse(state.formOpen)
            assertEquals(listOf("limpeza de saída", "Vistoria", "Vistoria final"), state.visible.map { it.name })
            val created = state.visible.first { it.id == TEMPLATE_NEW }
            assertEquals("Manutenção · sem versão publicada · alterações não publicadas", state.detailOf(created))
            assertEquals(ChecklistConfigText.TEMPLATE_CREATED, state.message)
            assertEquals(2, source.listReads, "relida depois de criar")
        }

    @Test
    fun invalidDraftIsRefusedLocallyWithoutNetwork() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.startCreate()
            state.save()
            runCurrent()
            assertTrue(source.creates.isEmpty())
            assertEquals(ChecklistConfigText.NAME_REQUIRED, state.fieldErrors["name"])
            assertEquals(ChecklistConfigText.DRAFT_HAS_PROBLEMS, state.fieldErrors["draft"])
            assertEquals(
                listOf(ChecklistConfigText.NAME_REQUIRED, ChecklistConfigText.SECTIONS_REQUIRED),
                state.problems.map { it.message },
            )
        }

    @Test
    fun editingResendsTheReadApplicabilityActionsAndConditions() =
        runTest {
            val source = FakeChecklistConfigSource()
            val rule =
                ApplicabilityRuleDto(emptyList(), emptyList(), emptyList(), listOf(Uuid.parse(ROOM_TYPE_STANDARD)))
            val action = ItemActionDto(type = ItemActionDto.Type.OPEN_OCCURRENCE)
            val condition = ItemConditionDto("NOT_OK", "a")
            source.templates[0] =
                checklistTemplateResponse(
                    TEMPLATE_B,
                    "Vistoria",
                    sections =
                        listOf(
                            sectionDto(
                                "S",
                                listOf(
                                    readItemDto("a", actions = listOf(action)),
                                    readItemDto("b", visibleWhen = condition),
                                ),
                            ),
                        ),
                    applicability = listOf(rule),
                    publishedVersion = 2,
                )
            val state = state(source)
            open(state, TEMPLATE_B)
            state.draft.setItemLabel(0, 0, "Novo rótulo")
            state.draft.name = " Vistoria 2 "
            state.save()
            runCurrent()
            val (id, etag, sent) = source.updates.single()
            assertEquals(TEMPLATE_B, id)
            assertEquals("\"t1\"", etag)
            assertEquals("Vistoria 2", sent.name)
            assertEquals(listOf(rule), sent.applicability)
            val items = sent.sections.single().items
            assertEquals(listOf("a", "b"), items.map { it.key })
            assertEquals(listOf(action), items[0].actions)
            assertEquals(Option.Some(condition), items[1].visibleWhen)
            assertEquals(ChecklistConfigText.TEMPLATE_SAVED, state.message)
            assertTrue(state.formOpen)
            assertEquals(
                "Novo rótulo",
                state.draft.sections[0]
                    .items[0]
                    .label,
            )
        }

    @Test
    fun contextIsReadOnlyWhenEditing() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            assertEquals(ChecklistTemplateResponse.Context.entries, state.offeredContexts)
            open(state, TEMPLATE_B)
            state.chooseContext(ChecklistTemplateResponse.Context.EVENT)
            assertEquals("Inspeção", state.readContextLabel)
            state.save()
            runCurrent()
            assertEquals(
                ChecklistTemplateResponse.Context.INSPECTION,
                source.updates
                    .single()
                    .third.context,
            )
        }

    @Test
    fun serverContentRefusalsShowInPortugueseWithSectionAndItem() =
        runTest {
            val codes =
                listOf(
                    "CHECKLIST_DATA_INVALID",
                    "CHECKLIST_ITEM_KEY_DUPLICATED",
                    "CHECKLIST_ITEM_OPTIONS_INVALID",
                    "CHECKLIST_CONDITION_UNKNOWN_ITEM",
                    "CHECKLIST_CONDITION_FORWARD_REFERENCE",
                    "CHECKLIST_CONDITION_INCOMPATIBLE",
                    "CHECKLIST_ACTION_INVALID",
                    "CHECKLIST_ACTION_ITEM_TYPE_MISMATCH",
                    "CHECKLIST_APPLICABILITY_INVALID",
                )
            codes.forEach { code ->
                val source = FakeChecklistConfigSource()
                val state = state(source)
                open(state, TEMPLATE_B)
                source.failWith =
                    ApiError.Problem(
                        400,
                        "VALIDATION_FAILED",
                        null,
                        listOf(FieldError("sections[1].items[2].visibleWhen.itemKey", code, "Texto do servidor")),
                    )
                state.save()
                runCurrent()
                val message = checkNotNull(state.message)
                assertEquals("Seção 2, item 3: Texto do servidor", message, code)
                assertFalse(message.contains("CHECKLIST_"), code)
                assertFalse(state.staleOffered)
            }
        }

    @Test
    fun refusalWithoutAParsablePathShowsTheMessageWithoutLocation() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            source.failWith =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(FieldError("sections[1]", "CHECKLIST_DATA_INVALID", " ")),
                )
            state.save()
            runCurrent()
            assertEquals("Seção 2: ${ChecklistConfigText.refusal("CHECKLIST_DATA_INVALID")}", state.message)
            source.failWith =
                ApiError.Problem(
                    400,
                    "VALIDATION_FAILED",
                    null,
                    listOf(FieldError("algo.estranho", "CHECKLIST_DATA_INVALID", "x")),
                )
            state.save()
            runCurrent()
            assertFalse(checkNotNull(state.message).startsWith("Seção"))
            assertTrue(checkNotNull(state.message).isNotEmpty())
        }

    @Test
    fun readOnlyWithoutManage() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source, setOf(CHECKLIST_TEMPLATES_READ))
            assertFalse(state.canManage)
            state.startCreate()
            assertFalse(state.formOpen)
            open(state, TEMPLATE_B)
            assertTrue(state.formOpen)
            assertTrue(state.formReadOnly)
            state.save()
            runCurrent()
            assertTrue(source.updates.isEmpty())
            state.askToggle(state.items.first())
            assertNull(state.pendingToggle)
        }

    @Test
    fun inactiveTemplateOpensReadOnly() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_A)
            assertTrue(state.formOpen)
            assertTrue(state.formReadOnly)
            state.save()
            runCurrent()
            assertTrue(source.updates.isEmpty())
            assertEquals(ChecklistConfigText.TEMPLATE_INACTIVE_READ_ONLY, state.fieldErrors["draft"])
        }

    @Test
    fun inactiveRefusalFromTheServerIsInPortuguese() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            source.failWith = ApiError.Problem(422, "CHECKLIST_TEMPLATE_INACTIVE", null, emptyList())
            state.save()
            runCurrent()
            assertEquals(ChecklistConfigText.refusal("CHECKLIST_TEMPLATE_INACTIVE"), state.message)
        }

    @Test
    fun deactivateAndReactivateRefreshTheRow() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.askToggle(state.visible.single())
            state.confirmToggle()
            runCurrent()
            assertEquals(listOf("deactivate:$TEMPLATE_B"), source.toggles)
            assertTrue(state.visible.isEmpty())
            state.showInactive = true
            assertFalse(state.visible.first { it.id == TEMPLATE_B }.active)
            state.askToggle(state.visible.first { it.id == TEMPLATE_A })
            state.confirmToggle()
            runCurrent()
            assertEquals("reactivate:$TEMPLATE_A", source.toggles.last())
            assertTrue(state.visible.first { it.id == TEMPLATE_A }.active)
            assertEquals(ChecklistConfigText.TEMPLATE_REACTIVATED, state.message)
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            source.failWith = ApiError.PreconditionFailed(null)
            state.draft.name = "Outro"
            state.save()
            runCurrent()
            assertTrue(state.staleOffered)
            state.save()
            runCurrent()
            assertEquals(1, source.updates.size, "nada é regravado sozinho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            open(state, TEMPLATE_B)
            assertEquals("Vistoria", state.draft.name, "o formulário relido volta ao que o servidor tem")
            assertEquals(2, source.oneReads.size)
        }

    @Test
    fun doubleClickSavesOnce() =
        runTest {
            val source = FakeChecklistConfigSource().apply { gate = CompletableDeferred() }
            val state = state(source)
            state.fillNew()
            state.save()
            state.save()
            runCurrent()
            assertEquals(1, source.creates.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.creates.size)
        }

    @Test
    fun applicabilityIsSummarizedWithoutRawIds() =
        runTest {
            val source = FakeChecklistConfigSource()
            val unknown = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8bffff"
            val rule =
                ApplicabilityRuleDto(
                    areaIds = listOf(Uuid.parse(AREA_1)),
                    assetIds = listOf(Uuid.parse(unknown)),
                    cleaningTypeIds = listOf(Uuid.parse(CLEANING_TYPE_CHECKOUT)),
                    roomTypeIds = listOf(Uuid.parse(ROOM_TYPE_STANDARD), Uuid.parse(ROOM_TYPE_SUITE)),
                )
            source.templates[0] =
                checklistTemplateResponse(
                    TEMPLATE_B,
                    "Vistoria",
                    applicability = listOf(rule, rule.copy(areaIds = emptyList())),
                )
            val named = state(source)
            open(named, TEMPLATE_B)
            assertEquals(
                "Tipos de UH: Standard, Suíte · Áreas: Piscina · Tipos de limpeza: Saída · 1 ativo",
                named.applicabilitySummary().first(),
            )
            val counted = state(source, setOf(CHECKLIST_TEMPLATES_READ))
            open(counted, TEMPLATE_B)
            assertEquals("2 tipos de UH · 1 área · 1 tipo de limpeza · 1 ativo", counted.applicabilitySummary().first())
            val failing =
                FakeChecklistConfigSource().apply {
                    roomTypesFail = true
                    templates[0] = source.templates[0]
                }
            val broken = state(failing)
            open(broken, TEMPLATE_B)
            assertTrue(broken.applicabilitySummary().first().startsWith("2 tipos de UH"))
            (named.applicabilitySummary() + counted.applicabilitySummary() + broken.applicabilitySummary()).forEach {
                assertFalse(it.contains(unknown) || it.contains(ROOM_TYPE_STANDARD) || it.contains(AREA_1), it)
            }
            assertEquals(
                emptyList(),
                state(FakeChecklistConfigSource()).also { open(it, TEMPLATE_A) }.applicabilitySummary(),
            )
        }

    @Test
    fun conditionAndActionsAreReadAsTextNotKeys() =
        runTest {
            val source = FakeChecklistConfigSource()
            source.templates[0] =
                checklistTemplateResponse(
                    TEMPLATE_B,
                    "Vistoria",
                    sections =
                        listOf(
                            sectionDto(
                                "S",
                                listOf(
                                    readItemDto(
                                        "cor",
                                        Type.SINGLE_CHOICE,
                                        "Cor",
                                        listOf(
                                            "Azul" to "blue",
                                            "Verde" to "green",
                                        ),
                                    ),
                                    readItemDto(
                                        "ok",
                                        label = "Limpo?",
                                        actions = listOf(ItemActionDto(type = ItemActionDto.Type.OPEN_OCCURRENCE)),
                                    ),
                                    readItemDto("x", visibleWhen = ItemConditionDto("blue", "cor")),
                                    readItemDto("y", visibleWhen = ItemConditionDto("NOT_OK", "ok")),
                                ),
                            ),
                        ),
                )
            val state = state(source)
            open(state, TEMPLATE_B)
            val items = state.draft.sections[0].items
            assertEquals("Aparece se: Cor = Azul", state.conditionText(items[2]))
            assertEquals("Aparece se: Limpo? = Não OK", state.conditionText(items[3]))
            assertNull(state.conditionText(items[0]))
            assertEquals("Ações ao concluir: Abrir ocorrência", state.actionsText(items[1]))
            assertNull(state.actionsText(items[0]))
        }

    @Test
    fun publishShowsTheNewVersionAndRereadsTheTemplate() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            state.publish()
            runCurrent()
            assertEquals(listOf(TEMPLATE_B to "\"t1\""), source.publishes)
            assertEquals(ChecklistConfigText.published(3), state.message)
            assertEquals(2, source.oneReads.size, "o modelo é relido depois de publicar")
            assertEquals(3, state.readTemplate?.publishedVersion?.let { (it as Option.Some).value })
            val row = state.items.first { it.id == TEMPLATE_B }
            assertEquals(3, row.publishedVersion)
            assertFalse(row.hasUnpublishedChanges)
            assertFalse(state.detailOf(row).contains(ChecklistConfigText.UNPUBLISHED_CHANGES))
            assertTrue(state.formOpen)
            state.publish()
            runCurrent()
            assertEquals("\"t2\"", source.publishes.last().second, "a segunda publicação usa o ETag relido")
        }

    @Test
    fun publishWithUnsavedChangesAsksToSaveFirst() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            state.draft.setItemLabel(0, 0, "Outro texto")
            state.publish()
            runCurrent()
            assertTrue(source.publishes.isEmpty(), "nenhuma requisição")
            assertEquals(ChecklistConfigText.PUBLISH_FIRST_SAVE, state.message)
            state.save()
            runCurrent()
            state.publish()
            runCurrent()
            assertEquals(1, source.publishes.size)
            assertEquals("\"u1\"", source.publishes.single().second)
        }

    @Test
    fun publishPreconditionFailedRereads() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            source.failWith = ApiError.PreconditionFailed(null)
            state.publish()
            runCurrent()
            assertTrue(state.staleOffered)
            assertEquals(ApiError.PreconditionFailed(null).userMessage, state.message)
            assertFalse(state.canPublish, "não republica com o ETag velho")
            source.failWith = null
            state.reload()
            runCurrent()
            assertFalse(state.staleOffered)
            assertEquals(1, source.publishes.size)
        }

    @Test
    fun nothingToPublishShowsPortuguese() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            source.failWith = ApiError.Problem(422, "CHECKLIST_NOTHING_TO_PUBLISH", null, emptyList())
            state.publish()
            runCurrent()
            val message = checkNotNull(state.message)
            assertEquals(ErrorCatalog.message("CHECKLIST_NOTHING_TO_PUBLISH"), message)
            assertFalse(message.contains("CHECKLIST_"))
            assertFalse(state.staleOffered)
        }

    @Test
    fun inactiveTemplateCannotPublish() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_A)
            assertFalse(state.canPublish)
            state.publish()
            runCurrent()
            assertTrue(source.publishes.isEmpty())
            val active = state(source)
            open(active, TEMPLATE_B)
            source.failWith = ApiError.Problem(422, "CHECKLIST_TEMPLATE_INACTIVE", null, emptyList())
            active.publish()
            runCurrent()
            assertEquals(1, source.publishes.size, "o servidor recusou o envio")
            assertEquals(ErrorCatalog.message("CHECKLIST_TEMPLATE_INACTIVE"), active.message)
        }

    @Test
    fun readersWithoutManageCannotPublish() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source, setOf(CHECKLIST_TEMPLATES_READ))
            open(state, TEMPLATE_B)
            assertFalse(state.canPublish)
            state.publish()
            runCurrent()
            assertTrue(source.publishes.isEmpty())
        }

    @Test
    fun doubleClickPublishesOnce() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            open(state, TEMPLATE_B)
            source.gate = CompletableDeferred()
            state.publish()
            state.publish()
            runCurrent()
            assertEquals(1, source.publishes.size, "um clique, uma requisição")
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.publishes.size)
        }

    @Test
    fun versionsOpenOnlyForTheOpenTemplateAndCloseWithTheForm() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = state(source)
            state.openVersions()
            assertNull(state.versions)
            open(state, TEMPLATE_B)
            state.openVersions()
            runCurrent()
            assertEquals(1, source.versionReads)
            state.cancelForm()
            assertNull(state.versions)
        }
}
