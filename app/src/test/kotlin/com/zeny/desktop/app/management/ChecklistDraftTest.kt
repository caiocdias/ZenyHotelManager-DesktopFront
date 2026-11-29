package com.zeny.desktop.app.management

import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import com.zeny.desktop.sdk.model.ItemActionDto
import com.zeny.desktop.sdk.model.ItemConditionDto
import de.quati.kotlin.util.Option
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChecklistDraftTest {
    private fun draftOf(vararg sections: List<ChecklistItemDto>): ChecklistDraft =
        ChecklistDraft.from(
            checklistTemplateResponse(
                sections = sections.mapIndexed { index, items -> sectionDto("Seção ${index + 1}", items) },
            ),
        )

    private fun ChecklistDraft.keys(): List<String?> = sections.flatMap { s -> s.items.map { it.key } }

    private fun ChecklistDraft.newItem(
        section: Int,
        label: String,
        type: Type = Type.CHECK,
    ): Int {
        addItem(section)
        val index = sections[section].items.lastIndex
        setItemType(section, index, type)
        setItemLabel(section, index, label)
        return index
    }

    @Test
    fun keyIsGeneratedFromLabelAndStaysWhenLabelChanges() {
        val draft = ChecklistDraft.empty()
        draft.addSection()
        draft.newItem(0, "Troca de Água Úmida!")
        assertEquals(
            "troca_de_agua_umida",
            draft
                .toSections()
                .single()
                .items
                .single()
                .key,
        )
        assertNull(draft.sections[0].items[0].key, "montar não fixa nada no rascunho")
        draft.setItemLabel(0, 0, "Toalhas")
        assertEquals(
            "toalhas",
            draft
                .toSections()
                .single()
                .items
                .single()
                .key,
            "ainda não aceito: acompanha o texto",
        )
    }

    @Test
    fun acceptedKeysAreImmutableAfterTheServerReturnsThem() {
        val sent = ChecklistDraft.empty()
        sent.addSection()
        sent.newItem(0, "Toalhas")
        val accepted = ChecklistDraft.from(checklistTemplateResponse(sections = sent.toSections()))
        accepted.setItemLabel(0, 0, "Outro texto")
        assertEquals(
            "toalhas",
            accepted
                .toSections()
                .single()
                .items
                .single()
                .key,
        )
    }

    @Test
    fun generatedIdentifiersStartWithALetterOrDigit() {
        val draft = ChecklistDraft.empty()
        draft.addSection()
        val item = draft.newItem(0, "-- Cor --", Type.SINGLE_CHOICE)
        draft.addOption(0, item)
        draft.setOptionLabel(0, item, 0, "_-Azul")
        val sent =
            draft
                .toSections()
                .single()
                .items
                .single()
        assertEquals("cor", sent.key)
        assertEquals("azul", sent.options.single().value)
        draft.setItemLabel(0, item, "---")
        assertEquals(
            "item",
            draft
                .toSections()
                .single()
                .items
                .single()
                .key,
        )
    }

    @Test
    fun modelNeedsASectionAndEachSectionNeedsAnItem() {
        val draft = ChecklistDraft.empty()
        draft.name = "M"
        assertEquals(listOf(ChecklistConfigText.SECTIONS_REQUIRED), draft.validate().map { it.message })
        draft.addSection()
        draft.setSectionTitle(0, "S")
        val problem = draft.validate().single()
        assertEquals(ChecklistConfigText.ITEMS_REQUIRED, problem.message)
        assertEquals(0, problem.sectionIndex)
        assertNull(problem.itemIndex)
    }

    @Test
    fun modelIsLimitedTo300Items() {
        val draft = ChecklistDraft.empty()
        draft.name = "M"
        repeat(4) {
            draft.addSection()
            draft.setSectionTitle(it, "S$it")
            repeat(75) { n -> draft.newItem(it, "Item $it-$n") }
        }
        assertEquals(emptyList(), draft.validate())
        draft.newItem(0, "Mais um")
        assertEquals(listOf(ChecklistConfigText.TOO_MANY_ITEMS_TOTAL), draft.validate().map { it.message })
    }

    @Test
    fun removingAnItemOrSectionWithReadActionsIsRefused() {
        val action = ItemActionDto(type = ItemActionDto.Type.OPEN_OCCURRENCE)
        val draft = draftOf(listOf(readItemDto("a", actions = listOf(action)), readItemDto("b")))
        assertEquals(ChecklistConfigText.REMOVE_WITH_ACTIONS, draft.removeItem(0, 0)?.message)
        assertEquals(ChecklistConfigText.REMOVE_WITH_ACTIONS, draft.removeSection(0)?.message)
        assertEquals(listOf("a", "b"), draft.sections[0].items.map { it.key })
        assertNull(draft.removeItem(0, 1))
    }

    @Test
    fun readKeyStaysWhenLabelChanges() {
        val draft = draftOf(listOf(readItemDto("toalhas")))
        draft.setItemLabel(0, 0, "Toalhas limpas")
        assertEquals(
            "toalhas",
            draft
                .toSections()
                .single()
                .items
                .single()
                .key,
        )
    }

    @Test
    fun keyCollisionGetsSuffix() {
        val draft = draftOf(listOf(readItemDto("toalhas")))
        draft.newItem(0, "Toalhas")
        draft.newItem(0, "Toalhas")
        draft.newItem(0, "TOALHAS")
        assertEquals(
            listOf("toalhas", "toalhas_2", "toalhas_3", "toalhas_4"),
            draft
                .toSections()
                .single()
                .items
                .map { it.key },
        )
    }

    @Test
    fun generatedKeyHasAtMost40CharsAndKeepsTheSuffix() {
        val draft = ChecklistDraft.empty()
        draft.addSection()
        val long = "a".repeat(60)
        draft.newItem(0, long)
        draft.newItem(0, long)
        val keys =
            draft
                .toSections()
                .single()
                .items
                .map { it.key }
        assertEquals("a".repeat(40), keys[0])
        assertEquals("a".repeat(38) + "_2", keys[1])
        assertTrue(keys.all { it.length <= 40 })
    }

    @Test
    fun optionValueIsGeneratedAndUniqueInTheItem() {
        val draft = ChecklistDraft.empty()
        draft.addSection()
        val item = draft.newItem(0, "Cor", Type.SINGLE_CHOICE)
        repeat(3) { draft.addOption(0, item) }
        draft.setOptionLabel(0, item, 0, "Azul claro")
        draft.setOptionLabel(0, item, 1, "Azul-claro")
        draft.setOptionLabel(0, item, 2, "Azul claro")
        val options =
            draft
                .toSections()
                .single()
                .items
                .single()
                .options
        assertEquals(listOf("azul_claro", "azul-claro", "azul_claro_2"), options.map { it.value })
        val accepted = ChecklistDraft.from(checklistTemplateResponse(sections = draft.toSections()))
        accepted.setOptionLabel(0, item, 0, "Vermelho")
        val kept =
            accepted
                .toSections()
                .single()
                .items
                .single()
                .options[0]
        assertEquals("azul_claro", kept.value)
        assertEquals("Vermelho", kept.label)
    }

    @Test
    fun moveUpAndDownReorderSectionsAndItems() {
        val draft = draftOf(listOf(readItemDto("a"), readItemDto("b"), readItemDto("c")), listOf(readItemDto("d")))
        draft.moveItem(0, 2, up = true)
        assertEquals(listOf("a", "c", "b"), draft.sections[0].items.map { it.key })
        draft.moveItem(0, 0, up = true)
        assertEquals(listOf("a", "c", "b"), draft.sections[0].items.map { it.key })
        draft.moveItem(0, 0, up = false)
        assertEquals(listOf("c", "a", "b"), draft.sections[0].items.map { it.key })
        draft.moveItem(0, 2, up = false)
        assertEquals(listOf("c", "a", "b"), draft.sections[0].items.map { it.key })
        draft.moveSection(1, up = true)
        assertEquals(listOf("Seção 2", "Seção 1"), draft.sections.map { it.title })
        draft.moveSection(1, up = false)
        assertEquals(listOf("Seção 2", "Seção 1"), draft.sections.map { it.title })
    }

    @Test
    fun unitOnlyForQuantityAndNumber() {
        val draft = ChecklistDraft.empty()
        draft.addSection()
        val item = draft.newItem(0, "Água", Type.QUANTITY)
        draft.setUnit(0, item, "L")
        assertEquals(
            "L",
            (
                draft
                    .toSections()
                    .single()
                    .items
                    .single()
                    .unit as Option.Some
            ).value,
        )
        draft.setItemType(0, item, Type.NUMBER)
        assertEquals("L", draft.sections[0].items[item].unit)
        draft.setItemType(0, item, Type.TEXT)
        assertEquals("", draft.sections[0].items[item].unit)
        draft.setUnit(0, item, "kg")
        assertEquals("", draft.sections[0].items[item].unit)
        assertNull(
            (
                draft
                    .toSections()
                    .single()
                    .items
                    .single()
                    .unit as Option.Some
            ).value,
        )
    }

    @Test
    fun choiceNeedsTwoToFiftyOptions() {
        val draft = ChecklistDraft.empty()
        draft.name = "Modelo"
        draft.addSection()
        draft.setSectionTitle(0, "S")
        val item = draft.newItem(0, "Cor", Type.MULTI_CHOICE)
        assertEquals(listOf(ChecklistConfigText.OPTIONS_COUNT), draft.validate().map { it.message })
        repeat(2) {
            draft.addOption(0, item)
            draft.setOptionLabel(0, item, it, "Op $it")
        }
        assertEquals(emptyList(), draft.validate())
        repeat(49) {
            draft.addOption(0, item)
            draft.setOptionLabel(0, item, it + 2, "Op ${it + 2}")
        }
        assertEquals(listOf(ChecklistConfigText.OPTIONS_COUNT), draft.validate().map { it.message })
        val problem = draft.validate().single()
        assertEquals(0, problem.sectionIndex)
        assertEquals(item, problem.itemIndex)
        draft.setItemType(0, item, Type.TEXT)
        assertEquals(emptyList(), draft.validate())
        assertEquals(emptyList(), draft.sections[0].items[item].options)
    }

    @Test
    fun limitsAreRefusedWithoutNetwork() {
        val draft = ChecklistDraft.empty()
        draft.name = "n".repeat(121)
        draft.addSection()
        draft.setSectionTitle(0, "t".repeat(121))
        val item = draft.newItem(0, "l".repeat(201), Type.QUANTITY)
        draft.setUnit(0, item, "u".repeat(21))
        val choice = draft.newItem(0, "Escolha", Type.SINGLE_CHOICE)
        repeat(2) { draft.addOption(0, choice) }
        draft.setOptionLabel(0, choice, 0, "o".repeat(121))
        draft.setOptionLabel(0, choice, 1, "ok")
        val messages = draft.validate().map { it.message }
        assertEquals(
            setOf(
                ChecklistConfigText.NAME_TOO_LONG,
                ChecklistConfigText.SECTION_TITLE_TOO_LONG,
                ChecklistConfigText.ITEM_LABEL_TOO_LONG,
                ChecklistConfigText.UNIT_TOO_LONG,
                ChecklistConfigText.OPTION_LABEL_TOO_LONG,
            ),
            messages.toSet(),
        )
        val blank = ChecklistDraft.empty()
        assertEquals(
            listOf(ChecklistConfigText.NAME_REQUIRED, ChecklistConfigText.SECTIONS_REQUIRED),
            blank.validate().map { it.message },
        )
    }

    @Test
    fun sectionAndItemCountsAreLimited() {
        val draft = ChecklistDraft.empty()
        draft.name = "M"
        repeat(31) {
            draft.addSection()
            draft.setSectionTitle(it, "S$it")
            draft.newItem(it, "Item $it")
        }
        assertEquals(listOf(ChecklistConfigText.TOO_MANY_SECTIONS), draft.validate().map { it.message })
        val items = ChecklistDraft.empty()
        items.name = "M"
        items.addSection()
        items.setSectionTitle(0, "S")
        repeat(101) { items.newItem(0, "Item $it") }
        val problem = items.validate().single()
        assertEquals(ChecklistConfigText.TOO_MANY_ITEMS, problem.message)
        assertEquals(0, problem.sectionIndex)
        assertNull(problem.itemIndex)
    }

    @Test
    fun editingKeepsReadKeysOptionValuesActionsAndConditions() {
        val action = ItemActionDto(type = ItemActionDto.Type.OPEN_OCCURRENCE, occurrenceKind = Option.Some(null))
        val condition = ItemConditionDto("NOT_OK", "limpo")
        val draft =
            draftOf(
                listOf(
                    readItemDto("limpo", actions = listOf(action)),
                    readItemDto(
                        "cor",
                        Type.SINGLE_CHOICE,
                        options = listOf("Azul" to "blue", "Verde" to "green"),
                        visibleWhen = condition,
                    ),
                ),
            )
        draft.setItemLabel(0, 0, "Quarto limpo")
        draft.setOptionLabel(0, 1, 0, "Azul-marinho")
        draft.setItemLabel(0, 1, "Cor da parede")
        draft.moveItem(0, 1, up = true)
        draft.moveItem(0, 0, up = false)
        val items = draft.toSections().single().items
        assertEquals(listOf("limpo", "cor"), items.map { it.key })
        assertEquals(listOf(action), items[0].actions)
        assertEquals(Option.Some(condition), items[1].visibleWhen)
        assertEquals(listOf("blue", "green"), items[1].options.map { it.value })
        assertEquals("Azul-marinho", items[1].options[0].label)
        assertEquals("Quarto limpo", items[0].label)
        assertEquals(Option.Some(null), items[0].visibleWhen)
    }

    @Test
    fun photoRequiredItemIsKept() {
        val draft = ChecklistDraft.empty()
        draft.addSection()
        val item = draft.newItem(0, "Foto do banheiro", Type.PHOTO)
        draft.setRequired(0, item, true)
        val sent =
            draft
                .toSections()
                .single()
                .items
                .single()
        assertEquals(Type.PHOTO, sent.type)
        assertTrue(sent.required)
        assertEquals(emptyList(), sent.options)
        assertEquals(emptyList(), sent.actions)
    }

    @Test
    fun removingOrRetypingAnItemCitedByAConditionIsRefused() {
        val draft =
            draftOf(
                listOf(readItemDto("a"), readItemDto("b", visibleWhen = ItemConditionDto("NOT_OK", "a"))),
                listOf(readItemDto("c")),
            )
        val removal = assertNotNull(draft.removeItem(0, 0))
        assertEquals(ChecklistConfigText.REMOVE_CITED, removal.message)
        assertEquals(0, removal.sectionIndex)
        assertEquals(0, removal.itemIndex)
        val retype = assertNotNull(draft.setItemType(0, 0, Type.TEXT))
        assertEquals(ChecklistConfigText.RETYPE_CITED, retype.message)
        assertEquals(Type.CHECK, draft.sections[0].items[0].type)
        assertEquals(listOf("a", "b"), draft.sections[0].items.map { it.key })
        assertNull(draft.removeItem(0, 1))
        assertNull(draft.removeItem(0, 0))
        assertNull(draft.removeSection(1))
    }

    @Test
    fun removingASectionWhoseItemIsCitedFromAnotherSectionIsRefused() {
        val draft =
            draftOf(listOf(readItemDto("a")), listOf(readItemDto("b", visibleWhen = ItemConditionDto("OK", "a"))))
        assertEquals(ChecklistConfigText.REMOVE_CITED, draft.removeSection(0)?.message)
        assertEquals(2, draft.sections.size)
        assertNull(draft.removeSection(1))
        assertNull(draft.removeSection(0))
    }

    @Test
    fun removingACitedOptionIsRefused() {
        val draft =
            draftOf(
                listOf(
                    readItemDto("cor", Type.SINGLE_CHOICE, options = listOf("Azul" to "blue", "Verde" to "green")),
                    readItemDto("x", visibleWhen = ItemConditionDto("blue", "cor")),
                ),
            )
        assertEquals(ChecklistConfigText.REMOVE_CITED_OPTION, draft.removeOption(0, 0, 0)?.message)
        assertNull(draft.removeOption(0, 0, 1))
        assertEquals(
            listOf("blue"),
            draft.sections[0]
                .items[0]
                .options
                .map { it.value },
        )
    }

    @Test
    fun retypingAnItemWithReadActionsIsRefused() {
        val action = ItemActionDto(type = ItemActionDto.Type.OPEN_OCCURRENCE)
        val draft = draftOf(listOf(readItemDto("a", actions = listOf(action))))
        val problem = assertNotNull(draft.setItemType(0, 0, Type.TEXT))
        assertEquals(ChecklistConfigText.RETYPE_WITH_ACTIONS, problem.message)
        assertEquals(Type.CHECK, draft.sections[0].items[0].type)
        assertNull(draft.setItemType(0, 0, Type.CHECK))
    }

    @Test
    fun movingAnItemBelowTheOneThatCitesItIsReportedAsForwardReference() {
        val draft = draftOf(listOf(readItemDto("a"), readItemDto("b", visibleWhen = ItemConditionDto("OK", "a"))))
        draft.name = "M"
        assertEquals(emptyList(), draft.validate())
        draft.moveItem(0, 1, up = true)
        val problem = draft.validate().single()
        assertEquals(ChecklistConfigText.CONDITION_FORWARD, problem.message)
        assertEquals(0, problem.sectionIndex)
        assertEquals(0, problem.itemIndex)
    }

    @Test
    fun readDraftWithoutChangesHasNoProblem() {
        val draft = draftOf(listOf(readItemDto("a"), readItemDto("b", Type.QUANTITY)))
        assertEquals(emptyList(), draft.validate())
    }
}
