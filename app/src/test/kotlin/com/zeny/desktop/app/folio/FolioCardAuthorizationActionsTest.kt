package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.facade.CardAuthorizationPage
import com.zeny.desktop.sdk.model.FolioResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val READ = "billing.folios.read"
private const val RECEIVE = "billing.payments.receive"
private const val POLL = 5_000L

/** "Capturar" e "Liberar" no `FolioState`: quando valem, a releitura e a resposta velha da seção. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("TooManyFunctions") // um teste por regra do brief
class FolioCardAuthorizationActionsTest {
    private val folios = FakeFolioSource()
    private val receipts = FakeReceiptRequestSource()
    private val authorizations = FakeCardAuthorizationSource()

    private fun TestScope.started(
        permissions: Set<String> = setOf(READ, RECEIVE),
        shift: Boolean = false,
    ): FolioState {
        authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf()), null) }
        val wiring =
            FolioWiring(
                folios,
                permissions,
                { it.run(null) },
                null,
                null,
                receipts = receipts,
                cardAuthorizations = authorizations,
                openShift = if (shift) ({}) else null,
            )
        return FolioState(wiring, backgroundScope, FOLIO_ID.toString()).also {
            it.start()
            runCurrent()
        }
    }

    @Test
    fun captureAndReleaseAreOnlyForAuthorizedRowsWithReceivePermissionOnAnOpenFolio() =
        runTest {
            val state = started()
            val authorized = cardAuthorizationOf()
            assertTrue(state.canCaptureCardAuthorization(authorized))
            assertTrue(state.canReleaseCardAuthorization(authorized))
            listOf("PENDING", "DECLINED", "EXPIRED", "CAPTURED", "RELEASED", "ALIEN").forEach {
                assertFalse(state.canCaptureCardAuthorization(cardAuthorizationOf(status = it)), it)
                assertFalse(state.canReleaseCardAuthorization(cardAuthorizationOf(status = it)), it)
            }
            val readOnly = started(setOf(READ))
            assertFalse(readOnly.canCaptureCardAuthorization(authorized))
            assertFalse(readOnly.canReleaseCardAuthorization(authorized))
        }

    @Test
    fun aClosedFolioKeepsReleaseButNotCapture() =
        runTest {
            folios.folio = { folioOf(status = FolioResponse.Status.CLOSED) }
            val state = started()
            assertFalse(state.canCaptureCardAuthorization(cardAuthorizationOf()))
            assertTrue(state.canReleaseCardAuthorization(cardAuthorizationOf()))
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            assertNull(state.cardAuthorizationCapture)
            state.releaseCardAuthorization(AUTHORIZATION_ID)
            assertNotNull(state.cardAuthorizationRelease)
        }

    @Test
    fun captureOpensForTheRowAndRereadsTheFolioAndTheSectionOnClose() =
        runTest {
            val state = started()
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val form = assertNotNull(state.cardAuthorizationCapture)
            form.confirm()
            runCurrent()
            val pages = authorizations.pageCalls
            val reads = folios.folioCalls.size
            state.finishCardAuthorizationCapture()
            runCurrent()
            assertNull(state.cardAuthorizationCapture)
            assertTrue(authorizations.pageCalls > pages, "Fechar relê a seção")
            assertTrue(folios.folioCalls.size > reads, "Fechar relê a conta")
        }

    @Test
    fun doesNotOpenAnotherDialogOverAnOpenOne() =
        runTest {
            val state = started()
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            state.releaseCardAuthorization(AUTHORIZATION_ID)
            assertNull(state.cardAuthorizationRelease)
            state.openCardAuthorizationCapture("outra")
            assertEquals(AUTHORIZATION_ID, state.cardAuthorizationCapture?.authorizationId)
        }

    @Test
    fun releaseAsksForConfirmationAndTheResponseReplacesTheRow() =
        runTest {
            val state = started()
            state.releaseCardAuthorization(AUTHORIZATION_ID)
            assertEquals(0, authorizations.releaseCalls.size, "só pede confirmação")
            assertNotNull(state.cardAuthorizationRelease)
            authorizations.release = { id, _ -> cardAuthorizationOf(id = id, releaseStatus = "SENT") }
            authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf(releaseStatus = "SENT")), null) }
            state.cardAuthorizationRelease?.confirm()
            runCurrent()
            assertNull(state.cardAuthorizationRelease)
            assertEquals(
                "SENT",
                state.cardAuthorizations
                    ?.items
                    ?.single()
                    ?.releaseStatus,
            )
        }

    @Test
    fun cancellingTheReleaseConfirmationCallsNothing() =
        runTest {
            val state = started()
            state.releaseCardAuthorization(AUTHORIZATION_ID)
            state.finishCardAuthorizationRelease()
            assertNull(state.cardAuthorizationRelease)
            assertTrue(authorizations.releaseCalls.isEmpty())
        }

    @Test
    fun anOldSectionReadArrivingAfterTheReleaseResponseDoesNotBringTheRowBack() =
        runTest {
            val state = started()
            val old = LateAnswer<CardAuthorizationPage>()
            authorizations.page = { old.await() }
            state.cardAuthorizations?.reread()
            runCurrent()
            assertTrue(old.asked)
            authorizations.release = { id, _ -> cardAuthorizationOf(id = id, releaseStatus = "SENT") }
            authorizations.page = { CardAuthorizationPage(listOf(cardAuthorizationOf(releaseStatus = "SENT")), null) }
            state.releaseCardAuthorization(AUTHORIZATION_ID)
            state.cardAuthorizationRelease?.confirm()
            runCurrent()
            old.answer(CardAuthorizationPage(listOf(cardAuthorizationOf(releaseStatus = null)), null))
            runCurrent()
            advanceTimeBy(POLL / 2)
            assertEquals(
                "SENT",
                state.cardAuthorizations
                    ?.items
                    ?.single()
                    ?.releaseStatus,
            )
        }

    @Test
    fun anOldSectionReadArrivingAfterTheCaptureResponseDoesNotBringTheRowBack() =
        runTest {
            val state = started()
            val old = LateAnswer<CardAuthorizationPage>()
            authorizations.page = { old.await() }
            state.cardAuthorizations?.reread()
            runCurrent()
            authorizations.page = {
                CardAuthorizationPage(listOf(cardAuthorizationOf(status = "CAPTURED", capturedAmount = "500.00")), null)
            }
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            state.cardAuthorizationCapture?.confirm()
            runCurrent()
            old.answer(CardAuthorizationPage(listOf(cardAuthorizationOf()), null))
            runCurrent()
            assertEquals(
                "CAPTURED",
                state.cardAuthorizations
                    ?.items
                    ?.single()
                    ?.status,
            )
        }

    @Test
    fun closingTheFolioClosesTheDialogsAndRepeatsNoWrite() =
        runTest {
            val state = started()
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            val form = assertNotNull(state.cardAuthorizationCapture)
            form.confirm()
            runCurrent()
            state.close()
            val gets = receipts.getCalls.size
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(gets, receipts.getCalls.size)
            assertEquals(1, authorizations.captureCalls.size)
            assertFalse(form.requested)
        }

    @Test
    fun theCapturedPaymentRereadsTheFolioWhenRecorded() =
        runTest {
            receipts.get = { id -> cardRequestOf(id = id, status = "RECORDED") }
            val state = started()
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            state.cardAuthorizationCapture?.confirm()
            runCurrent()
            val reads = folios.folioCalls.size
            advanceTimeBy(POLL + 1)
            assertTrue(folios.folioCalls.size > reads, "o pagamento registrado relê a conta")
        }

    @Test
    fun buttonsHideWithAReleaseInProgressOrACaptureInFlightOrANonSmartPosMode() =
        runTest {
            val state = started()
            listOf("PENDING", "SENT", "FAILED", "DISMISSED").forEach {
                val row = cardAuthorizationOf(releaseStatus = it)
                assertFalse(state.canCaptureCardAuthorization(row), it)
                assertFalse(state.canReleaseCardAuthorization(row), it)
            }
            val capturing = cardAuthorizationOf(captureReceiptRequestId = CAPTURE_RECEIPT_ID)
            assertFalse(state.canCaptureCardAuthorization(capturing))
            assertFalse(state.canReleaseCardAuthorization(capturing))
            listOf("TEF", "NOVO").forEach {
                val row = cardAuthorizationOf(mode = it)
                assertFalse(state.canCaptureCardAuthorization(row), it)
                assertFalse(state.canReleaseCardAuthorization(row), it)
            }
        }

    @Test
    fun aCaptureLeftToTheProviderMakesTheSectionBecomeCapturedByItself() =
        runTest {
            val state = started()
            var reads = 0
            authorizations.page = {
                reads++
                val row =
                    when {
                        authorizations.captureCalls.isEmpty() -> cardAuthorizationOf()
                        reads < 4 -> cardAuthorizationOf(captureReceiptRequestId = CAPTURE_RECEIPT_ID)
                        else -> cardAuthorizationOf(status = "CAPTURED", capturedAmount = "500.00")
                    }
                CardAuthorizationPage(listOf(row), null)
            }
            state.openCardAuthorizationCapture(AUTHORIZATION_ID)
            state.cardAuthorizationCapture?.confirm()
            runCurrent()
            state.finishCardAuthorizationCapture()
            runCurrent()
            assertEquals(
                "AUTHORIZED",
                state.cardAuthorizations
                    ?.items
                    ?.single()
                    ?.status,
            )
            advanceTimeBy(POLL * 4)
            runCurrent()
            assertEquals(
                "CAPTURED",
                state.cardAuthorizations
                    ?.items
                    ?.single()
                    ?.status,
            )
        }
}
