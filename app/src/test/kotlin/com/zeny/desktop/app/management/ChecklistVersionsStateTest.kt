package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistVersionsStateTest {
    private val manage = setOf(CHECKLIST_TEMPLATES_READ, CHECKLIST_TEMPLATES_MANAGE)
    private val utc = ZoneId.of("UTC")

    private fun TestScope.templates(source: FakeChecklistConfigSource) =
        ChecklistTemplatesState(source, backgroundScope, manage).also { runCurrent() }

    private fun TestScope.versions(source: FakeChecklistConfigSource) =
        ChecklistVersionsState(source, backgroundScope, TEMPLATE_B, utc).also { runCurrent() }

    private fun TestScope.publishOnce(source: FakeChecklistConfigSource): ChecklistTemplatesState {
        val state = templates(source)
        state.showInactive = true
        state.edit(state.items.first { it.id == TEMPLATE_B })
        runCurrent()
        state.publish()
        runCurrent()
        return state
    }

    @Test
    fun noPublishedVersionSaysSo() =
        runTest {
            val state = versions(FakeChecklistConfigSource())
            assertTrue(state.none)
            assertEquals("Nenhuma versão publicada", ChecklistConfigText.VERSIONS_NONE)
        }

    @Test
    fun listsNewestFirstAndOpensTheContent() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = templates(source)
            state.showInactive = true
            state.edit(state.items.first { it.id == TEMPLATE_B })
            runCurrent()
            state.draft.setItemLabel(0, 0, "Segunda")
            state.save()
            runCurrent()
            state.publish()
            runCurrent()
            state.draft.setItemType(0, 0, Type.QUANTITY)
            state.draft.setUnit(0, 0, "un")
            state.draft.setRequired(0, 0, true)
            state.draft.addItem(0)
            state.draft.setItemType(0, 1, Type.SINGLE_CHOICE)
            state.draft.setItemLabel(0, 1, "Cor")
            state.draft.addOption(0, 1)
            state.draft.setOptionLabel(0, 1, 0, "Azul")
            state.draft.addOption(0, 1)
            state.draft.setOptionLabel(0, 1, 1, "Verde")
            state.save()
            runCurrent()
            state.publish()
            runCurrent()
            val versions = versions(source)
            assertEquals(listOf(4, 3), versions.rows.map { it.number })
            assertEquals("Versão 4 · Vistoria · 12/11/2026 10:00", versions.rows.first().text)
            assertFalse(
                versions.rows
                    .first()
                    .text
                    .contains(Regex("[0-9a-f]{8}-")),
                "sem UUID na tela",
            )
            versions.open(4)
            runCurrent()
            val section = assertNotNull(versions.content).sections.single()
            assertEquals("Quarto", section.title)
            val items = section.items
            assertEquals("Segunda — Quantidade · obrigatório · unidade: un", items[0].text)
            assertEquals("Cor — Escolha única · opções: Azul, Verde", items[1].text)
            versions.closeContent()
            assertNull(versions.content)
        }

    @Test
    fun versionContentStaysAfterDraftEdit() =
        runTest {
            val source = FakeChecklistConfigSource()
            val state = publishOnce(source)
            state.draft.setItemLabel(0, 0, "Rótulo novo")
            state.save()
            runCurrent()
            val row = state.items.first { it.id == TEMPLATE_B }
            assertTrue(state.detailOf(row).contains(ChecklistConfigText.UNPUBLISHED_CHANGES))
            assertEquals(3, row.publishedVersion)
            val versions = versions(source)
            versions.open(3)
            runCurrent()
            val item =
                assertNotNull(versions.content)
                    .sections
                    .single()
                    .items
                    .single()
            assertTrue(item.text.startsWith("Rótulo limpo"), item.text)
        }

    @Test
    fun readFailureShowsPortugueseAndRetries() =
        runTest {
            val source = FakeChecklistConfigSource().apply { failWith = ApiError.Network(IllegalStateException("x")) }
            val state = versions(source)
            assertNotNull(state.error)
            source.failWith = null
            state.reload()
            runCurrent()
            assertNull(state.error)
            assertTrue(state.none)
        }
}
