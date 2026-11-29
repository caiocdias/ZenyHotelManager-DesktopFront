package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.core.facade.RegistryVersion
import com.zeny.desktop.sdk.model.RoomBlockResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class RoomBlockFormStateTest {
    private val operational = LocalDate.of(2026, 12, 1)
    private val plans = listOf(ratePlanResponse(BLOCK_PLAN, roomTypeIds = listOf(TYPE_1)))

    private fun TestScope.form(
        source: FakeGroupsSource,
        editing: RegistryVersion<RoomBlockResponse>? = null,
        saved: MutableList<RoomBlockResponse> = mutableListOf(),
    ) = RoomBlockFormState(source, backgroundScope, plans, source.types, operational, editing) { saved += it }

    private fun RoomBlockFormState.fillValid() {
        name = "Casamento Silva"
        chooseGuest(BLOCK_GUEST, "Ana")
        choosePlan(BLOCK_PLAN)
        cutoffText = "20/12/2026"
        lines.first().apply {
            typeId = TYPE_1
            fromText = "10/12/2026"
            toText = "12/12/2026"
            quantityText = "5"
            rateText = "250,00"
        }
    }

    @Test
    fun holderIsGuestOrCompanyNeverBoth() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            form.chooseCompany(BLOCK_COMPANY, "Acme")
            assertNull(form.holderGuestId)
            assertEquals(BLOCK_COMPANY, form.holderCompanyId)
            form.chooseGuest(BLOCK_GUEST, "Ana")
            assertNull(form.holderCompanyId)
            form.chooseCompany(BLOCK_COMPANY, "Acme")
            form.submit()
            runCurrent()
            val sent = source.created.single().first
            assertNull(sent.holderGuestId)
            assertEquals(BLOCK_COMPANY, sent.holderCompanyId)
        }

    @Test
    fun withoutHolderIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            form.clearHolder()
            form.submit()
            runCurrent()
            assertEquals(GroupsText.HOLDER_REQUIRED, form.errors["holder"])
            assertTrue(source.created.isEmpty())
        }

    @Test
    fun onlyRoomTypesOfThePlanAreOffered() =
        runTest {
            val form = form(FakeGroupsSource())
            form.choosePlan(BLOCK_PLAN)
            assertEquals(listOf(TYPE_1), form.offeredTypes.map { it.id.toString() })
            form.lines.first().typeId = TYPE_1
            form.choosePlan("")
            assertTrue(form.offeredTypes.isEmpty())
        }

    @Test
    fun quantityOutsideOneToFiftyIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            listOf("0", "51", "x", "", "-1", "1,5").forEach { typed ->
                form.lines.first().quantityText = typed
                form.submit()
                runCurrent()
                assertEquals(GroupsText.QUANTITY_INVALID, form.errors["line.0.quantity"], typed)
            }
            assertTrue(source.created.isEmpty())
            listOf("1", "50").forEach { typed ->
                form.lines.first().quantityText = typed
                form.submit()
                runCurrent()
                assertNull(form.errors["line.0.quantity"], typed)
            }
        }

    @Test
    fun invalidRateIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            listOf("", "abc", "1,234", "-5,00").forEach { typed ->
                form.lines.first().rateText = typed
                form.submit()
                runCurrent()
                assertEquals(GroupsText.RATE_INVALID, form.errors["line.0.rate"], typed)
            }
            assertTrue(source.created.isEmpty())
        }

    @Test
    fun endBeforeStartIsRefusedWithoutNetwork() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            form.lines.first().toText = "09/12/2026"
            form.submit()
            runCurrent()
            assertEquals(GroupsText.PERIOD_ORDER, form.errors["line.0.to"])
            assertTrue(source.created.isEmpty())
        }

    @Test
    fun missingFieldsAreRefusedWithoutNetwork() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.submit()
            runCurrent()
            assertEquals(
                setOf("name", "holder", "ratePlanId", "cutoffDate", "line.0.roomTypeId", "line.0.from", "line.0.to"),
                form.errors.keys - setOf("line.0.quantity", "line.0.rate"),
            )
            form.removeLine(0)
            form.submit()
            runCurrent()
            assertEquals(GroupsText.LINES_REQUIRED, form.errors["lines"])
            assertTrue(source.created.isEmpty())
        }

    @Test
    fun createSendsEveryFieldAndReportsTheBlock() =
        runTest {
            val source = FakeGroupsSource()
            val saved = mutableListOf<RoomBlockResponse>()
            val form = form(source, saved = saved)
            form.fillValid()
            form.submit()
            runCurrent()
            val sent = source.created.single().first
            assertEquals("Casamento Silva", sent.name)
            assertEquals(BLOCK_GUEST, sent.holderGuestId)
            assertEquals(BLOCK_PLAN, sent.ratePlanId)
            assertEquals(LocalDate.of(2026, 12, 20), sent.cutoffDate)
            val line = sent.allocations.single()
            assertEquals(
                listOf(TYPE_1, LocalDate.of(2026, 12, 10), LocalDate.of(2026, 12, 12), 5, BigDecimal("250.00")),
                listOf(line.roomTypeId, line.from, line.to, line.quantity, line.rate),
            )
            assertEquals(1, saved.size)
            assertEquals(saved.single(), form.done)
        }

    @Test
    fun doubleClickCreatesOnce() =
        runTest {
            val source = FakeGroupsSource().apply { gate = CompletableDeferred() }
            val form = form(source)
            form.fillValid()
            form.submit()
            form.submit()
            runCurrent()
            assertEquals(1, source.created.size)
            assertTrue(form.busy)
            source.gate?.complete(Unit)
            runCurrent()
            assertFalse(form.busy)
            form.submit()
            runCurrent()
            assertEquals(1, source.created.size)
        }

    @Test
    fun unknownResultRetryReusesTheKey() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = ApiError.Network(java.io.IOException("caiu"))
            form.submit()
            runCurrent()
            assertNull(form.done)
            assertEquals(GroupsText.UNCONFIRMED, form.notice)
            form.submit()
            runCurrent()
            assertEquals(2, source.created.size)
            assertEquals(source.created[0].second, source.created[1].second)
            assertNotNull(form.done)
        }

    @Test
    fun inputsAreLockedAfterAnUnknownResultAndTheRetryKeepsTheKey() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = ApiError.Network(java.io.IOException("caiu"))
            form.submit()
            runCurrent()
            assertTrue(form.unconfirmed)
            assertFalse(form.editable)
            form.lines.first().quantityText = "6"
            form.name = "Outro"
            form.addLine()
            form.chooseCompany(BLOCK_COMPANY, "Acme")
            assertEquals(1, form.lines.size)
            assertEquals("5", form.lines.first().quantityText)
            assertEquals(BLOCK_GUEST, form.holderGuestId)
            form.submit()
            runCurrent()
            assertEquals(source.created[0].second, source.created[1].second)
            assertEquals(source.created[0].first, source.created[1].first)
            assertFalse(form.unconfirmed)
        }

    @Test
    fun storedServerFailureLeavesOnlyClose() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = ApiError.Problem(500, "INTERNAL_ERROR", null, emptyList())
            form.submit()
            runCurrent()
            assertTrue(form.closeOnly)
            form.submit()
            runCurrent()
            assertEquals(1, source.created.size)
            assertNull(form.done)
        }

    @Test
    fun definitiveRefusalUnlocksTheInputs() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = ApiError.Network(java.io.IOException("caiu"))
            form.submit()
            runCurrent()
            source.failWith = ApiError.Problem(409, "ROOM_TYPE_UNAVAILABLE", null, emptyList())
            form.submit()
            runCurrent()
            assertTrue(form.editable)
            form.lines.first().quantityText = "6"
            assertEquals("6", form.lines.first().quantityText)
        }

    @Test
    fun definitiveRefusalStartsANewIntentionOnTheNextTry() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            source.failWith = ApiError.Problem(409, "ROOM_TYPE_UNAVAILABLE", null, emptyList())
            form.submit()
            runCurrent()
            form.submit()
            runCurrent()
            assertNotEquals(source.created[0].second, source.created[1].second)
        }

    @Test
    fun createdBlockRereadsTheListAndTheInventory() =
        runTest {
            val source =
                FakeGroupsSource().apply {
                    plans = this@RoomBlockFormStateTest.plans
                    days = listOf(inventoryDay("2026-12-10"), inventoryDay("2026-12-11"), inventoryDay("2026-12-12"))
                }
            val inventory =
                InventoryState(source, backgroundScope, setOf(RESERVATIONS_AVAILABILITY_READ)) { operational }
            runCurrent()
            inventory.chooseRoomType(TYPE_1)
            inventory.fromText = "10/12/2026"
            inventory.toText = "12/12/2026"
            inventory.search()
            runCurrent()
            assertEquals(listOf(0, 0, 0), inventory.rows.map { it.blocked })
            val blocks =
                RoomBlocksState(
                    source,
                    backgroundScope,
                    setOf(RESERVATIONS_BLOCKS_READ, RESERVATIONS_BLOCKS_MANAGE),
                    initialFilter = BlockFilter.ALL,
                ) { inventory.reload() }
            runCurrent()
            blocks.startCreate()
            runCurrent()
            val form = checkNotNull(blocks.form)
            form.fillValid()
            form.submit()
            runCurrent()
            assertEquals(BLOCK_2, blocks.rows.first().id)
            assertEquals(listOf(5, 5, 5), inventory.rows.map { it.blocked })
            assertNull(blocks.form)
        }

    @Test
    fun editSendsOnlyNightsFromTheOperationalDateWithReadValues() =
        runTest {
            val past = allocationResponse("2026-11-30", pickedUp = 1)
            val nights =
                listOf(
                    "2026-12-01",
                    "2026-12-02",
                    "2026-12-03",
                ).map { allocationResponse(it, quantity = 4, rate = "199.90") }
            val other = allocationResponse("2026-12-02", typeId = TYPE_2, quantity = 2, rate = "300.00")
            val block = roomBlockResponse(allocations = listOf(past) + nights + other)
            val source = FakeGroupsSource().apply { blocks = listOf(block) }
            val form = form(source, RegistryVersion(block, "\"1\""))
            assertEquals(2, form.lines.size)
            form.name = "Novo nome"
            form.submit()
            runCurrent()
            val (id, input, etag) = source.changed.single()
            assertEquals(BLOCK_1, id)
            assertEquals("\"1\"", etag)
            assertEquals("Novo nome", input.name)
            assertEquals(LocalDate.of(2026, 12, 20), input.cutoffDate)
            assertEquals(
                listOf(
                    listOf(TYPE_1, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 3), 4, BigDecimal("199.90")),
                    listOf(TYPE_2, LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 2), 2, BigDecimal("300.00")),
                ),
                input.allocations.map { listOf(it.roomTypeId, it.from, it.to, it.quantity, it.rate) },
            )
        }

    @Test
    fun preconditionFailedRereadsTheForm() =
        runTest {
            val old = roomBlockResponse(allocations = listOf(allocationResponse("2026-12-02")))
            val source = FakeGroupsSource().apply { blocks = listOf(old.copy(name = "Do servidor", version = 2)) }
            val form = form(source, RegistryVersion(old, "\"1\""))
            form.name = "Minha edição"
            source.failWith = ApiError.PreconditionFailed(null)
            form.submit()
            runCurrent()
            assertEquals("Do servidor", form.name)
            assertEquals(GroupsText.STALE, form.notice)
            assertNull(form.done)
            form.submit()
            runCurrent()
            assertEquals("\"2\"", source.changed.last().third)
        }

    @Test
    fun belowPickUpAndReleasedShowInPortuguese() =
        runTest {
            val block = roomBlockResponse(allocations = listOf(allocationResponse("2026-12-02")))
            val source = FakeGroupsSource().apply { blocks = listOf(block) }
            val form = form(source, RegistryVersion(block, "\"1\""))
            listOf(422 to "ROOM_BLOCK_BELOW_PICK_UP", 409 to "ROOM_BLOCK_RELEASED").forEach { (status, code) ->
                source.failWith = ApiError.Problem(status, code, null, emptyList())
                form.submit()
                runCurrent()
                assertEquals(ApiError.Problem(status, code, null, emptyList()).userMessage, form.notice)
                assertFalse(form.notice.orEmpty().contains(code))
                assertNull(form.done)
            }
        }

    @Test
    fun serverRefusalsKeepTheFormOpen() =
        runTest {
            listOf(
                409 to "ROOM_TYPE_UNAVAILABLE",
                422 to "ROOM_BLOCK_CUTOFF_IN_PAST",
                422 to "ROOM_BLOCK_PERIOD_IN_PAST",
                422 to "INVENTORY_DATE_OUT_OF_HORIZON",
                422 to "RATE_PLAN_INACTIVE",
                422 to "COMPANY_INACTIVE",
                422 to "GUEST_ANONYMIZED",
            ).forEach { (status, code) ->
                val source = FakeGroupsSource()
                val form = form(source)
                form.fillValid()
                source.failWith = ApiError.Problem(status, code, null, emptyList())
                form.submit()
                runCurrent()
                assertEquals(ApiError.Problem(status, code, null, emptyList()).userMessage, form.notice, code)
                assertNull(form.done, code)
                assertFalse(form.busy, code)
            }
        }

    @Test
    fun roomTypeNotInPlanShowsInTheTypeField() =
        runTest {
            val source = FakeGroupsSource()
            val form = form(source)
            form.fillValid()
            val field = FieldError("allocations[0].roomTypeId", "ROOM_TYPE_NOT_IN_PLAN", "x")
            source.failWith = ApiError.Problem(422, "ROOM_TYPE_NOT_IN_PLAN", null, listOf(field))
            form.submit()
            runCurrent()
            assertEquals(
                ApiError.Problem(422, "ROOM_TYPE_NOT_IN_PLAN", null, emptyList()).userMessage,
                form.errors["line.0.roomTypeId"],
            )
            assertNull(form.done)
        }
}
