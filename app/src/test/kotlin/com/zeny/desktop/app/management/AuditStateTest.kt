package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.AuditPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AuditStateTest {
    private fun TestScope.state(source: FakeAuditSource) = AuditState(source, backgroundScope).also { runCurrent() }

    @Test
    fun firstPageLoadsNewestFirstWithNamesAndRemovedUsers() =
        runTest {
            val source =
                FakeAuditSource(
                    pages =
                        listOf(
                            AuditPage(
                                listOf(
                                    auditEntry(1),
                                    auditEntry(2, userId = AUDIT_USER_GONE),
                                    auditEntry(3, userId = null),
                                ),
                                null,
                            ),
                        ),
                )
            val state = state(source)
            assertEquals(3, state.rows.size)
            assertEquals("Bia", state.rows[0].actor)
            assertEquals("Usuário removido", state.rows[1].actor)
            assertEquals("Sistema", state.rows[2].actor)
            assertEquals("10/11/2026 09:00", state.rows[0].whenText)
            assertEquals("Usuário criado", state.rows[0].action)
            assertEquals("Usuário · e1", state.rows[0].resource)
        }

    @Test
    fun periodUsesTheHotelZoneAndIncludesTheLastDay() =
        runTest {
            val source = FakeAuditSource()
            val state = state(source)
            state.onFromText("01/11/2026")
            state.onToText("02/11/2026")
            state.search()
            runCurrent()
            val filter = source.filters.last()
            assertEquals(Instant.parse("2026-11-01T03:00:00Z"), filter.from)
            assertEquals(Instant.parse("2026-11-03T03:00:00Z"), filter.to)
        }

    @Test
    fun endBeforeStartIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeAuditSource()
            val state = state(source)
            val before = source.reads
            state.onFromText("05/11/2026")
            state.onToText("04/11/2026")
            state.search()
            runCurrent()
            assertEquals(before, source.reads)
            assertNotNull(state.toError)
            state.onToText("xx")
            state.search()
            runCurrent()
            assertNotNull(state.toError)
            assertEquals(before, source.reads)
        }

    @Test
    fun actorAndResourceFiltersReachTheSource() =
        runTest {
            val source = FakeAuditSource()
            val state = state(source)
            assertEquals(listOf("Bia"), state.actors.map { it.label })
            state.chooseActor(AuditActor.User(AUDIT_USER_BIA, "Bia"))
            state.chooseEntityType("iam.user")
            state.onEntityId(" 42 ")
            state.search()
            runCurrent()
            val filter = source.filters.last()
            assertEquals(AUDIT_USER_BIA, filter.userId)
            assertEquals("iam.user", filter.entityType)
            assertEquals("42", filter.entityId)

            state.chooseEntityType(null)
            state.search()
            runCurrent()
            assertNotNull(state.entityIdError)
            assertEquals(2, source.reads)
        }

    @Test
    fun systemActorKeepsOnlyEntriesWithoutUser() =
        runTest {
            val page = AuditPage(listOf(auditEntry(1), auditEntry(2, userId = null)), null)
            val source = FakeAuditSource(pages = listOf(page))
            val state = state(source)
            state.chooseActor(AuditActor.System)
            state.search()
            runCurrent()
            assertEquals(listOf("Sistema"), state.rows.map { it.actor })
            assertNull(source.filters.last().userId)
        }

    @Test
    fun loadMoreFollowsTheCursorAndAppends() =
        runTest {
            val source =
                FakeAuditSource(
                    pages = listOf(AuditPage(listOf(auditEntry(1)), "c1"), AuditPage(listOf(auditEntry(2)), null)),
                )
            val state = state(source)
            assertTrue(state.hasMore)
            state.loadMore()
            runCurrent()
            assertEquals(2, state.rows.size)
            assertEquals("c1", source.cursors.last())
            assertTrue(!state.hasMore)
        }

    @Test
    fun documentRevealShowsMaskedValues() =
        runTest {
            val entry =
                auditEntry(1, action = "guests.guest-document.reveal", after = """{"number":"***","type":"CPF"}""")
            val state = state(FakeAuditSource(pages = listOf(AuditPage(listOf(entry), null))))
            assertEquals("Revelação de documento", state.rows.single().action)
            state.select(state.rows.single())
            val detail = assertNotNull(state.detail)
            assertEquals(listOf("number: •••", "type: CPF"), detail.after.map { it.display })
            assertTrue(detail.after.first().masked)
            assertTrue(detail.before.isEmpty())
            state.closeDetail()
            assertNull(state.detail)
        }

    @Test
    fun failureShowsTheMessageAndRetryReloads() =
        runTest {
            val source = FakeAuditSource(failure = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList()))
            val state = state(source)
            assertNotNull(state.error)
            assertTrue(state.rows.isEmpty())
            val reads = source.reads
            source.failure = null
            state.search()
            runCurrent()
            assertNull(state.error)
            assertEquals(1, state.rows.size)
            assertEquals(reads + 1, source.reads)
        }
}
