package com.zeny.desktop.app.management

import de.quati.kotlin.util.Option
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** As correções da revisão final da etapa: as escolhas da rotina são relidas ao abrir o formulário. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistReviewFixesTest {
    @Test
    fun templatePublishedAfterTheStateWasBuiltIsOfferedByStartCreate() =
        runTest {
            val source = FakeChecklistConfigSource()
            val permissions =
                setOf(CHECKLIST_ROUTINES_READ, CHECKLIST_ROUTINES_MANAGE, CHECKLIST_TEMPLATES_READ)
            val state = ChecklistRoutinesState(source, backgroundScope, permissions)
            runCurrent()
            val before = state.offeredTemplates.map { it.id.toString() }
            source.templates[1] = source.templates[1].copy(active = true, publishedVersion = Option.Some(1))
            state.startCreate()
            runCurrent()
            assertTrue(TEMPLATE_A !in before)
            assertTrue(TEMPLATE_A in state.offeredTemplates.map { it.id.toString() })
        }
}
