package com.zeny.desktop.seed.checklist

import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChecklistSeederTest {
    private val fake = FakeChecklistGateway()
    private val spec = ChecklistSeeder.ROOM_INSPECTION

    @Test
    fun roomInspectionTemplateHasTheFourItems() {
        assertEquals("Vistoria da UH", spec.name)
        val section = spec.sections.single()
        assertEquals("Quarto", section.title)
        assertEquals(
            listOf(
                ChecklistItemSpec("bed", "Cama arrumada", ChecklistItemKind.CHECK, required = true),
                ChecklistItemSpec("minibar", "Itens do frigobar", ChecklistItemKind.QUANTITY, false, unit = "un"),
                ChecklistItemSpec(
                    "damage_note",
                    "Descreva o dano",
                    ChecklistItemKind.TEXT,
                    required = false,
                    visibleWhen = ItemCondition("bed", "NOT_OK"),
                ),
                ChecklistItemSpec("photo", "Foto do quarto", ChecklistItemKind.PHOTO, required = true),
            ),
            section.items,
        )
    }

    @Test
    fun missingTemplateIsCreatedAndPublished() =
        runTest {
            val report = SeedReport()
            ChecklistSeeder(fake, report).seed()
            assertEquals(listOf(spec), fake.created)
            assertEquals(listOf("template-1" to "\"0\""), fake.published, "o If-Match é o ETag da criação")
            assertEquals(0, fake.etagReads)
            assertTrue("Modelo de checklist: criado e publicado" in report.lines(), report.lines().toString())
        }

    @Test
    fun activeUnpublishedTemplateIsPublishedWithTheReadEtag() =
        runTest {
            fake.templates[spec.name] = TemplateFound("existente", published = false)
            fake.etags["existente"] = "\"7\""
            val report = SeedReport()
            ChecklistSeeder(fake, report).seed()
            assertTrue(fake.created.isEmpty())
            assertEquals(1, fake.etagReads, "o ETag vem da leitura do modelo")
            assertEquals(listOf("existente" to "\"7\""), fake.published)
            assertTrue("Modelo de checklist: publicado" in report.lines(), report.lines().toString())
        }

    @Test
    fun publishedTemplateIsKept() =
        runTest {
            ChecklistSeeder(fake, SeedReport()).seed()
            val report = SeedReport()
            ChecklistSeeder(fake, report).seed()
            assertEquals(1, fake.created.size)
            assertEquals(1, fake.published.size)
            assertEquals(0, fake.etagReads)
            assertTrue("Modelo de checklist: já existia" in report.lines(), report.lines().toString())
        }
}
