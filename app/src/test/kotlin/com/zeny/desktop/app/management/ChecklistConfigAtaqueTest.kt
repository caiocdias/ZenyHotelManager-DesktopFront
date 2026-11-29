package com.zeny.desktop.app.management

import com.zeny.desktop.core.facade.ChecklistTemplateInput
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.ApplicabilityRuleDto
import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistRoutineResponse.Frequency
import com.zeny.desktop.sdk.model.ChecklistSubjectDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import com.zeny.desktop.sdk.model.ItemActionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** Ataque da M7 E08: concorrência de salvar, publicar e trocar o estado; ADR 0016 sem as leituras de apoio. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistConfigAtaqueTest {
    private val manage =
        setOf(CHECKLIST_TEMPLATES_READ, CHECKLIST_TEMPLATES_MANAGE, ROOMS_REGISTRY_READ, HOUSEKEEPING_CONFIG_READ)
    private val routineManage = setOf(CHECKLIST_ROUTINES_READ, CHECKLIST_ROUTINES_MANAGE)

    private fun TestScope.templates(
        source: ChecklistConfigSource,
        permissions: Set<String> = manage,
    ) = ChecklistTemplatesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.routines(
        source: ChecklistConfigSource,
        permissions: Set<String> = routineManage,
    ) = ChecklistRoutinesState(source, backgroundScope, permissions).also { runCurrent() }

    private fun TestScope.openTemplate(
        state: ChecklistTemplatesState,
        id: String,
    ) {
        state.showInactive = true
        state.edit(state.items.first { it.id == id })
        runCurrent()
    }

    private fun TestScope.openRoutine(
        state: ChecklistRoutinesState,
        id: String,
    ) {
        state.showInactive = true
        state.edit(state.items.first { it.id.toString() == id })
        runCurrent()
    }

    /** A fonte com o `PUT` do modelo e a troca de estado do modelo e da rotina seguros por [hold]. */
    private fun gated(
        fake: FakeChecklistConfigSource,
        hold: CompletableDeferred<Unit>,
    ) = object : ChecklistConfigSource by fake {
        override suspend fun updateTemplate(
            id: String,
            etag: String,
            input: ChecklistTemplateInput,
        ) = fake.updateTemplate(id, etag, input).also { hold.await() }

        override suspend fun deactivateTemplate(id: String) = fake.deactivateTemplate(id).also { hold.await() }

        override suspend fun deactivateRoutine(id: String) = fake.deactivateRoutine(id).also { hold.await() }
    }

    @Test
    fun publishInFlightBlocksToggleAndSave() =
        runTest {
            val fake = FakeChecklistConfigSource()
            val state = templates(fake)
            openTemplate(state, TEMPLATE_B)
            fake.gate = CompletableDeferred()
            state.publish()
            runCurrent()
            state.askToggle(state.items.first { it.id == TEMPLATE_B })
            state.confirmToggle()
            state.save()
            runCurrent()
            assertTrue(fake.toggles.isEmpty(), "desativar com a publicação em voo não manda requisição")
            assertTrue(fake.updates.isEmpty(), "salvar com a publicação em voo não manda PUT")
            assertEquals(1, fake.publishes.size)
            fake.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, fake.publishes.size)
        }

    @Test
    fun toggleInFlightBlocksPublishAndSave() =
        runTest {
            val fake = FakeChecklistConfigSource()
            val hold = CompletableDeferred<Unit>()
            val state = templates(gated(fake, hold))
            openTemplate(state, TEMPLATE_B)
            state.askToggle(state.items.first { it.id == TEMPLATE_B })
            state.confirmToggle()
            runCurrent()
            state.publish()
            state.save()
            runCurrent()
            assertEquals(1, fake.toggles.size)
            assertTrue(fake.publishes.isEmpty(), "publicar com a troca em voo não manda requisição")
            assertTrue(fake.updates.isEmpty(), "salvar com a troca em voo não manda PUT")
            hold.complete(Unit)
            runCurrent()
        }

    @Test
    fun saveInFlightBlocksPublishToggleAndSecondSave() =
        runTest {
            val fake = FakeChecklistConfigSource()
            val hold = CompletableDeferred<Unit>()
            val state = templates(gated(fake, hold))
            openTemplate(state, TEMPLATE_B)
            state.draft.setItemLabel(0, 0, "Outro texto")
            state.save()
            state.save()
            runCurrent()
            state.publish()
            state.askToggle(state.items.first { it.id == TEMPLATE_B })
            state.confirmToggle()
            runCurrent()
            assertEquals(1, fake.updates.size, "duplo clique em salvar: um PUT")
            assertTrue(fake.publishes.isEmpty(), "publicar com o PUT em voo não publica")
            assertTrue(fake.toggles.isEmpty(), "desativar com o PUT em voo não manda requisição")
            hold.complete(Unit)
            runCurrent()
            assertEquals(1, fake.updates.size)
        }

    @Test
    fun saveAfterPublishSendsTheRereadEtagNotTheOpeningOne() =
        runTest {
            val fake = FakeChecklistConfigSource()
            val state = templates(fake)
            openTemplate(state, TEMPLATE_B)
            state.publish()
            runCurrent()
            state.draft.setItemLabel(0, 0, "Depois de publicar")
            state.save()
            runCurrent()
            assertEquals("\"t1\"", fake.publishes.single().second)
            assertEquals(
                "\"t2\"",
                fake.updates.single().second,
                "o PUT depois do publish usa o ETag relido, senão levaria 412",
            )
        }

    @Test
    fun publishedButRereadFailedStillRefreshesTheList() =
        runTest {
            val fake = FakeChecklistConfigSource()
            var reads = 0
            val source =
                object : ChecklistConfigSource by fake {
                    override suspend fun template(id: String): RegistryVersion<ChecklistTemplateResponse> {
                        if (++reads > 1) error("rede caiu")
                        return fake.template(id)
                    }
                }
            val state = templates(source)
            openTemplate(state, TEMPLATE_B)
            val before = fake.listReads
            state.publish()
            runCurrent()
            assertEquals(1, fake.publishes.size, "a versão foi publicada")
            val row = state.items.first { it.id == TEMPLATE_B }
            assertEquals(3, row.publishedVersion, "a lista mostra a versão que o servidor já publicou")
            assertTrue(fake.listReads > before)
        }

    @Test
    fun routineToggleAndSaveBlockEachOtherInFlight() =
        runTest {
            val fake = FakeChecklistConfigSource()
            val hold = CompletableDeferred<Unit>()
            val state = routines(gated(fake, hold))
            openRoutine(state, ROUTINE_A)
            state.askToggle(state.items.first())
            state.confirmToggle()
            runCurrent()
            state.save()
            state.askToggle(state.items.first())
            state.confirmToggle()
            runCurrent()
            assertEquals(1, fake.toggles.size, "um desativar em voo, um clique")
            assertTrue(fake.routineUpdates.isEmpty(), "salvar com a troca em voo não manda PUT")
            hold.complete(Unit)
            runCurrent()
            assertEquals(1, fake.toggles.size)
        }

    @Test
    fun weeklyRoutineSwitchedToDailySendsEmptyWeekdays() =
        runTest {
            val fake = FakeChecklistConfigSource()
            fake.routines[0] =
                checklistRoutineResponse(
                    frequency = Frequency.WEEKLY,
                    weekdays = listOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                )
            val state = routines(fake)
            openRoutine(state, ROUTINE_A)
            state.frequency = Frequency.DAILY
            state.save()
            runCurrent()
            val sent = fake.routineUpdates.single().third
            assertEquals(Frequency.DAILY, sent.frequency)
            assertEquals(emptyList(), sent.weekdays, "ADR 0014: a diária vai com weekdays vazio, sem os dias antigos")
        }

    @Test
    fun routineEditWithoutAnySupportReadKeepsTemplateDepartmentAndUnknownLocation() =
        runTest {
            val fake = FakeChecklistConfigSource()
            val place = ChecklistSubjectDto(Uuid.parse(AREA_1), "ASSET")
            fake.routines[0] =
                checklistRoutineResponse(
                    templateId = TEMPLATE_A,
                    departmentId = DEPARTMENT_2,
                    location = place,
                )
            val state = routines(fake)
            openRoutine(state, ROUTINE_A)
            state.name = "Renomeada"
            state.save()
            runCurrent()
            val sent = fake.routineUpdates.single().third
            assertEquals(TEMPLATE_A, sent.templateId, "o modelo inativo lido volta")
            assertEquals(DEPARTMENT_2, sent.departmentId)
            assertEquals(place, sent.location, "ADR 0016: o local lido, de tipo desconhecido, volta idêntico")
        }

    @Test
    fun templateEditResendsApplicabilityActionsAndConditionsEvenWhenSupportReadsFail() =
        runTest {
            val fake = FakeChecklistConfigSource()
            fake.roomTypesFail = true
            val rule =
                ApplicabilityRuleDto(
                    listOf(Uuid.parse(ROOM_TYPE_STANDARD)),
                    listOf(Uuid.parse(AREA_1)),
                    listOf(Uuid.parse(ROOM_TYPE_SUITE)),
                    listOf(Uuid.parse(TEMPLATE_NEW)),
                )
            val rules = listOf(rule, ApplicabilityRuleDto(emptyList(), emptyList(), emptyList(), emptyList()))
            val stock = Option.Some(Uuid.parse(TEMPLATE_NEW))
            val action = ItemActionDto(stockItemId = stock, type = ItemActionDto.Type.CONSUME_STOCK)
            val condition = ItemConditionDto("NOT_OK", "a")
            fake.templates[0] =
                checklistTemplateResponse(
                    TEMPLATE_B,
                    "Vistoria",
                    sections =
                        listOf(
                            sectionDto(
                                "S",
                                listOf(
                                    readItemDto("a", actions = listOf(action), required = true),
                                    readItemDto("b", ChecklistItemDto.Type.TEXT, visibleWhen = condition),
                                ),
                            ),
                        ),
                    applicability = rules,
                )
            val state = templates(fake)
            openTemplate(state, TEMPLATE_B)
            state.draft.name = "Vistoria 2"
            state.save()
            runCurrent()
            val sent = fake.updates.single().third
            assertEquals(rules, sent.applicability)
            val items = sent.sections.single().items
            assertEquals(listOf(action), items[0].actions)
            assertEquals(Option.Some(condition), items[1].visibleWhen)
            assertEquals(true, items[0].required)
        }

    @Test
    fun longLabelsGetDistinctKeysWithinTheContractLength() =
        runTest {
            val state = templates(FakeChecklistConfigSource())
            state.startCreate()
            state.draft.name = "Longo"
            state.draft.addSection()
            state.draft.setSectionTitle(0, "S")
            repeat(3) {
                state.draft.addItem(0)
                state.draft.setItemLabel(0, it, "a".repeat(60))
            }
            state.save()
            runCurrent()
            val sections = state.draft.toSections()
            val keys = sections.single().items.map { it.key }
            assertEquals(3, keys.toSet().size)
            assertTrue(keys.all { it.length <= 64 && Regex("[a-z0-9_-]+").matches(it) }, "keys: $keys")
            assertNotEquals(0, keys.size)
        }
}
