package com.zeny.desktop.app.management

import com.zeny.desktop.sdk.model.ChecklistItemDto
import com.zeny.desktop.sdk.model.ChecklistTemplateResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ChecklistConfigTextTest {
    @Test
    fun everyContractContextAndItemTypeHasAPortugueseLabel() {
        ChecklistTemplateResponse.Context.entries.forEach {
            val label = ChecklistConfigText.context(it.value)
            assertFalse(label.startsWith("Outro"), "contexto sem rótulo: ${it.value}")
            assertFalse(label.contains(it.value), "o rótulo não pode ser o valor do contrato: ${it.value}")
        }
        ChecklistItemDto.Type.entries.forEach {
            val label = ChecklistConfigText.itemType(it.value)
            assertFalse(label.startsWith("Outro"), "tipo sem rótulo: ${it.value}")
            assertFalse(label.contains("_"), "o rótulo não pode ser o valor do contrato: ${it.value}")
        }
        assertEquals("Governança", ChecklistConfigText.context("HOUSEKEEPING"))
        assertEquals("Foto", ChecklistConfigText.itemType("PHOTO"))
    }

    @Test
    fun unknownValueShowsOther() {
        assertEquals("Outro (NOVO)", ChecklistConfigText.context("NOVO"))
        assertEquals("Outro (NOVO)", ChecklistConfigText.itemType("NOVO"))
        assertEquals("Outro", ChecklistConfigText.context(null))
    }

    @Test
    fun refusalsAreInPortugueseAndOthersAreNotClaimed() {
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
            "CHECKLIST_TEMPLATE_INACTIVE",
            "CHECKLIST_NOTHING_TO_PUBLISH",
        ).forEach {
            val message = assertNotNull(ChecklistConfigText.refusal(it), it)
            assertFalse(message.contains("CHECKLIST_"), it)
        }
        assertNull(ChecklistConfigText.refusal("TRANSACTION_CODE_ALREADY_IN_USE"))
    }
}
