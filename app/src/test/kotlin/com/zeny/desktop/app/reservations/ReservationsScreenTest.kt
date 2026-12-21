package com.zeny.desktop.app.reservations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.zeny.desktop.app.reception.FakeReceptionSource
import com.zeny.desktop.app.reception.HolderSummary
import com.zeny.desktop.app.reception.ReservationDetailState
import com.zeny.desktop.app.rooms.typeId
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.design.theme.ZenyColors
import com.zeny.desktop.design.theme.ZenyTheme
import com.zeny.desktop.sdk.model.CancellationTermsResponse
import com.zeny.desktop.sdk.model.GuaranteeTermsResponse
import com.zeny.desktop.sdk.model.ReservationDetailResponse
import com.zeny.desktop.sdk.model.ReservationListItemResponse
import com.zeny.desktop.sdk.model.ReservationResponse
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

private const val FULL_DOCUMENT = "52998224725"

private fun detailFor(item: ReservationListItemResponse) =
    ReservationDetailResponse(
        bookingCode = item.bookingCode,
        holderGuestId = item.holderGuestId,
        reservation =
            ReservationResponse(
                additionalPackagesTotal = "0.00",
                adults = 2,
                arrival = item.arrival,
                bookingId = item.bookingId,
                cancellationTerms =
                    CancellationTermsResponse(
                        24,
                        "Flexível",
                        penaltyType = CancellationTermsResponse.PenaltyType.NIGHTS,
                        policyId = Uuid.random(),
                        version = 1,
                    ),
                childAges = emptyList(),
                code = item.code,
                createdAt = "2026-11-10T12:00:00Z",
                dayUse = false,
                departure = item.departure,
                folioId = item.folioId,
                guaranteeTerms =
                    GuaranteeTermsResponse(
                        name = "Sem garantia",
                        policyId = Uuid.random(),
                        type = "NONE",
                        version = 1,
                    ),
                guests = emptyList(),
                id = item.id,
                nightlyRates = emptyList(),
                penaltiesCharged = "0.00",
                ratePlanCategory = ReservationResponse.RatePlanCategory.NORMAL,
                ratePlanId = item.ratePlanId,
                roomTotal = "300.00",
                roomTypeId = Uuid.parse(typeId(1)),
                segment = "LEISURE",
                status = item.status,
                total = "300.00",
                version = 1,
            ),
        restrictionAlerts = emptyList(),
    )

@OptIn(ExperimentalTestApi::class)
class ReservationsScreenTest {
    private class Rig(
        val source: FakeReservationSearchSource,
        val search: ReservationSearchState,
        val reception: FakeReceptionSource,
    )

    private fun fakeSource(count: Int = 2) =
        FakeReservationSearchSource().apply {
            repeat(count) { n ->
                val guest = Uuid.random().toString()
                val item = searchItemOf(code = "R-${n + 1}", holderGuestId = guest)
                reservations += item
                holders[guest] = HolderSummary("Hóspede ${n + 1}", null)
            }
        }

    private fun ComposeUiTest.screen(
        source: FakeReservationSearchSource,
        withDetail: Boolean = true,
        start: Boolean = true,
    ): Rig {
        val reception = FakeReceptionSource()
        source.reservations.forEach { item ->
            reception.reservations[item.id.toString()] = detailFor(item)
            reception.holders[item.holderGuestId.toString()] = HolderSummary("Hóspede", null)
            reception.histories[item.id.toString()] = emptyList()
            reception.ratePlans[item.ratePlanId.toString()] = "Tarifa Balcão"
        }
        lateinit var search: ReservationSearchState
        setContent {
            val scope = rememberCoroutineScope()
            search = remember { ReservationSearchState(source, scope, pageSize = 2) }
            val detail = remember { if (withDetail) ReservationDetailState(reception, scope) else null }
            ZenyTheme {
                Box(Modifier.fillMaxSize().background(ZenyColors.Background)) {
                    ReservationsScreen(search, detail)
                }
            }
        }
        if (start) search.start()
        waitForIdle()
        return Rig(source, search, reception)
    }

    private fun ComposeUiTest.texts(): List<String> = collectTexts(onRoot(useUnmergedTree = true).fetchSemanticsNode())

    private fun collectTexts(node: SemanticsNode): List<String> =
        node.config
            .getOrNull(SemanticsProperties.Text)
            .orEmpty()
            .map { it.text } +
            node.config
                .getOrNull(SemanticsProperties.EditableText)
                ?.text
                ?.let { listOf(it) }
                .orEmpty() +
            node.children.flatMap { collectTexts(it) }

    @Test
    fun showsRowsWithHolderAndStatus() =
        runComposeUiTest {
            screen(fakeSource())
            onNodeWithText("Reservas").assertExists()
            onNodeWithText("Data operacional: 13/11/2026").assertExists()
            onNode(hasText("R-1") and hasText("Hóspede 1") and hasText("Confirmada")).assertExists()
            onNode(hasText("R-2") and hasText("Hóspede 2") and hasText("Confirmada")).assertExists()
        }

    @Test
    fun statusChipFiltersOnSubmit() =
        runComposeUiTest {
            val source = screen(fakeSource()).source
            val initialCalls = source.searchCalls.size
            val inHouse = onNodeWithTag("status-IN_HOUSE")
            val confirmed = onNodeWithTag("status-CONFIRMED")
            val marks = onAllNodesWithTag("status-selection-mark", useUnmergedTree = true)
            val submit = onNodeWithTag("search-submit")

            inHouse.assertIsNotSelected()
            confirmed.assertIsNotSelected()
            marks.assertCountEquals(0)

            inHouse.performMouseInput { click() }
            onNodeWithTag("search-number").performMouseInput { click() }
            waitForIdle()
            inHouse.assertIsSelected().assertIsNotFocused()
            confirmed.assertIsNotSelected()
            val mark =
                onNode(
                    hasTestTag("status-selection-mark") and hasAnyAncestor(hasTestTag("status-IN_HOUSE")),
                    useUnmergedTree = true,
                )
            mark.assertExists()
            marks.assertCountEquals(1)
            assertStatusMarkContrast(mark.captureToImage().toPixelMap())
            assertEquals(initialCalls, source.searchCalls.size)

            submit.performClick()
            waitForIdle()
            assertEquals(initialCalls + 1, source.searchCalls.size)
            val selectedFilter = source.searchCalls.last().filter
            assertEquals(setOf("IN_HOUSE"), selectedFilter.statuses)

            inHouse.performClick()
            inHouse.assertIsNotSelected()
            confirmed.assertIsNotSelected()
            marks.assertCountEquals(0)
            assertEquals(initialCalls + 1, source.searchCalls.size)

            submit.performClick()
            waitForIdle()
            assertEquals(initialCalls + 2, source.searchCalls.size)
            val clearedFilter = source.searchCalls.last().filter
            assertEquals(emptySet<String>(), clearedFilter.statuses)
        }

    private fun assertStatusMarkContrast(pixels: PixelMap) {
        val colors =
            buildSet {
                for (y in 0 until pixels.height) {
                    for (x in 0 until pixels.width) {
                        add(pixels[x, y])
                    }
                }
            }
        val stroke = Color(0xFF35201B)
        val fill = Color(0xFFF0E1DA)
        assertTrue(stroke in colors, "A captura deve conter pixels do traço do visto")
        assertTrue(fill in colors, "A captura deve conter pixels do preenchimento do chip")
        val contrast = (fill.luminance() + 0.05f) / (stroke.luminance() + 0.05f)
        assertTrue(contrast >= 3f, "Contraste do visto sobre o preenchimento: $contrast")
    }

    @Test
    fun loadMoreAppendsNextPage() =
        runComposeUiTest {
            val source = fakeSource(count = 3)
            screen(source)
            waitForIdle()
            assertEquals(listOf(null, "2"), source.searchCalls.map { it.cursor })
            onNodeWithText("R-1").assertExists()
            onNodeWithText("R-3").assertExists()
        }

    @Test
    fun documentAppearsMasked() =
        runComposeUiTest {
            val source = fakeSource()
            screen(source)
            onNodeWithTag("document-number").performTextInput(FULL_DOCUMENT)
            onNodeWithTag("document-submit").performClick()
            waitForIdle()
            assertEquals(
                FULL_DOCUMENT,
                source.documentCalls
                    .single()
                    .query.number,
            )
            onNodeWithTag("document-number").assertTextEquals("Número do documento", "")
            onNodeWithTag("searched-document").assertTextEquals("Reservas do documento CPF ***4725")
            assertTrue(texts().none { it.contains(FULL_DOCUMENT) })
        }

    @Test
    fun switchingToBrazilianTypeDropsTheCountry() =
        runComposeUiTest {
            val source = fakeSource()
            screen(source)
            onNodeWithTag("doc-type-PASSPORT").performClick()
            onNodeWithTag("issuing-country").performTextInput("AR")
            onNodeWithTag("doc-type-CPF").performClick()
            onNodeWithTag("document-number").performTextInput(FULL_DOCUMENT)
            onNodeWithTag("document-submit").performClick()
            waitForIdle()
            assertEquals(
                null,
                source.documentCalls
                    .single()
                    .query.issuingCountry,
            )
        }

    @Test
    fun countryFieldOnlyForForeignTypes() =
        runComposeUiTest {
            screen(fakeSource())
            onNodeWithTag("issuing-country").assertDoesNotExist()
            onNodeWithTag("doc-type-PASSPORT").performClick()
            onNodeWithTag("issuing-country").assertExists()
            onNodeWithTag("doc-type-FOREIGN_ID").performClick()
            onNodeWithTag("issuing-country").assertExists()
            onNodeWithTag("doc-type-RG").performClick()
            onNodeWithTag("issuing-country").assertDoesNotExist()
        }

    @Test
    fun noSearchBeforeStart() =
        runComposeUiTest {
            val source = fakeSource()
            val gate = source.hold(FakeReservationSearchSource.Op.BUSINESS_DAY)
            screen(source)
            waitForIdle()
            assertTrue(source.searchCalls.isEmpty())
            assertTrue(source.documentCalls.isEmpty())
            onNodeWithText("Carregando…").assertExists()
            gate.complete(Unit)
            waitForIdle()
            assertEquals(1, source.searchCalls.size)
        }

    @Test
    fun rowClickOpensReadOnlyDetail() =
        runComposeUiTest {
            screen(fakeSource())
            onNodeWithText("R-1").performClick()
            waitForIdle()
            onNodeWithTag("reservation-detail").assertExists()
            onNodeWithTag("open-check-in").assertDoesNotExist()
            onNodeWithTag("open-room-move").assertDoesNotExist()
            onNodeWithTag("open-undo-check-in").assertDoesNotExist()
            onNodeWithTag("open-registration-card").assertDoesNotExist()
        }

    @Test
    fun rowClickWithoutDetailDoesNothing() =
        runComposeUiTest {
            screen(fakeSource(), withDetail = false)
            onNodeWithText("R-1").performClick()
            waitForIdle()
            onNodeWithTag("reservation-detail").assertDoesNotExist()
        }

    @Test
    fun fieldErrorShown() =
        runComposeUiTest {
            val source = fakeSource()
            screen(source)
            val before = source.searchCalls.size
            onNodeWithTag("search-name").performTextInput("A")
            onNodeWithTag("search-submit").performClick()
            waitForIdle()
            onNodeWithTag("field-error").assertExists()
            assertTrue(texts().any { it == ReservationSearchText.SHORT_NAME })
            assertEquals(before, source.searchCalls.size)
        }

    @Test
    fun enterInFilterFieldSearchesAndInDocumentFieldSearchesByDocument() =
        runComposeUiTest {
            val source = fakeSource()
            screen(source)
            val before = source.searchCalls.size
            onNodeWithTag("search-number").performTextInput("R-2")
            onNodeWithTag("search-number").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(before + 1, source.searchCalls.size)
            assertTrue(source.documentCalls.isEmpty())
            onNodeWithTag("document-number").performTextInput(FULL_DOCUMENT)
            onNodeWithTag("document-number").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(1, source.documentCalls.size)
        }

    @Test
    fun businessDayErrorOffersRetry() =
        runComposeUiTest {
            val source = fakeSource()
            source.failures[FakeReservationSearchSource.Op.BUSINESS_DAY] = ApiError.Network(IOException("sem rede"))
            screen(source)
            onNodeWithText("Tentar de novo").assertExists()
            assertTrue(source.searchCalls.isEmpty())
            source.failures.clear()
            onNodeWithText("Tentar de novo").performClick()
            waitForIdle()
            onNodeWithText("R-1").assertExists()
            assertFalse(source.searchCalls.isEmpty())
        }
}
