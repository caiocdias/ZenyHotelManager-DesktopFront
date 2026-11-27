package com.zeny.desktop.app.endofday

import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A aba "Pendências" do fechamento: as quatro listas em pt-BR, os vazios, as ligações, a falha e o `toString`. */
@OptIn(ExperimentalCoroutinesApi::class)
class EndOfDayPendingStateTest {
    private val source = FakeEndOfDaySource()
    private val me = SessionUser(ME_ID, "Ana Souza")

    private fun TestScope.pending(
        permissions: Set<String> = MANAGER,
        user: SessionUser? = me,
    ): EndOfDayPendingState = EndOfDayPendingState(source, backgroundScope, permissions, user).also { runCurrent() }

    private fun EndOfDayPendingState.lists() = assertNotNull(view, "as pendências não chegaram")

    @Test
    fun showsTheFourListsInPortuguese() =
        runTest {
            val lists = pending().lists()

            assertEquals(1, source.pendingRequests)
            assertEquals(
                "Conta $FOLIO_NUMBER · Reserva $RESERVATION_CODE · Saída: 27/11/2026 · Saldo: R$ 320,50",
                lists.folios.single().text,
            )
            assertEquals(
                "Turno T-7 · Ponto de caixa: Recepção principal · Data de abertura: 26/11/2026 · " +
                    "Aberto em: 26/11/2026 07:15",
                lists.shifts.single().text,
            )
            assertEquals(
                "Reserva $RESERVATION_CODE · Operação: Check-in · Situação: Com falha · Tentativas: 3 · " +
                    "Última falha: Serviço indisponível",
                lists.fnrh.single().text,
            )
            assertEquals(
                "Conta $FOLIO_NUMBER · R$ 150,00 · Forma: Pix · Confirmado em: 27/11/2026 09:30",
                lists.pix.single().text,
            )
            assertEquals(
                listOf("Contas com saldo", "Turnos de caixa abertos", "Envios à FNRH pendentes", "Pix a alocar"),
                listOf(
                    EndOfDayText.FOLIOS,
                    EndOfDayText.SHIFTS,
                    EndOfDayText.FNRH,
                    EndOfDayText.PIX,
                ),
            )
        }

    @Test
    fun fnrhLabelsEveryOperationStatusAndFailure() =
        runTest {
            source.pending =
                pendingOf(
                    fnrh =
                        listOf(
                            fnrh(operation = "NO_SHOW", status = "PENDING", lastFailure = null),
                            fnrh(operation = "UNDO_CHECK_IN", status = "INVALID", lastFailure = "VALIDATION"),
                            fnrh(operation = "MERGE", status = "LOST", lastFailure = "TIMEOUT"),
                            fnrh(code = null),
                        ),
                )

            val texts = pending().lists().fnrh.map { it.text }

            assertEquals(
                "Reserva $RESERVATION_CODE · Operação: Não comparecimento · Situação: Não enviada · Tentativas: 3",
                texts[0],
            )
            assertTrue("Operação: Check-in desfeito · Situação: Inválida" in texts[1], texts[1])
            assertTrue("Última falha: Dados recusados" in texts[1], texts[1])
            assertTrue("Operação: Outro (MERGE) · Situação: Outro (LOST)" in texts[2], texts[2])
            assertTrue("Última falha: Outro (TIMEOUT)" in texts[2], texts[2])
            assertTrue(texts[3].startsWith("Reserva removida · "), texts[3])
        }

    @Test
    fun emptyListsShowTheirEmptyState() =
        runTest {
            source.pending = NOTHING_PENDING

            val lists = pending().lists()

            assertTrue(lists.folios.isEmpty() && lists.shifts.isEmpty() && lists.fnrh.isEmpty() && lists.pix.isEmpty())
            assertEquals("Nenhuma conta com saldo.", EndOfDayText.NO_FOLIOS)
            assertEquals("Nenhum turno de caixa aberto.", EndOfDayText.NO_SHIFTS)
            assertEquals("Nenhum envio à FNRH pendente.", EndOfDayText.NO_FNRH)
            assertEquals("Nenhum Pix a alocar.", EndOfDayText.NO_PIX)
        }

    @Test
    fun pixToAllocateShowsFolioAmountAndConfirmation() =
        runTest {
            source.pending = pendingOf(folios = emptyList(), shifts = emptyList(), fnrh = emptyList())

            val line = pending().lists().pix.single()

            assertTrue("Conta $FOLIO_NUMBER" in line.text, line.text)
            assertTrue("R$ 150,00" in line.text, line.text)
            assertTrue("Confirmado em: 27/11/2026 09:30" in line.text, line.text)
            assertEquals(FOLIO_ID, line.folioId)
        }

    @Test
    fun pendingShowsUnknownMethodAndNegativeBalance() =
        runTest {
            source.pending =
                pendingOf(folios = listOf(folio(balance = "-12.50")), receipts = listOf(pix(method = "BOLETO")))

            val lists = pending().lists()

            assertTrue("Saldo: -R$ 12,50" in lists.folios.single().text, lists.folios.single().text)
            assertTrue("Forma: Outro (BOLETO)" in lists.pix.single().text, lists.pix.single().text)
        }

    @Test
    fun withoutTheZoneInstantsShowADash() =
        runTest {
            source.zone = null

            val lists = pending().lists()
            val shift = lists.shifts.single().text
            val pix = lists.pix.single().text

            assertTrue(shift.endsWith("Aberto em: —"), shift)
            assertTrue(pix.endsWith("Confirmado em: —"), pix)
        }

    @Test
    fun linksFollowTheirPermissions() =
        runTest {
            source.pending = pendingOf(fnrh = listOf(fnrh(), fnrh(code = null)))
            val all = pending().lists()
            assertTrue(all.folios.single().canOpenFolio)
            assertTrue(all.folios.single().canOpenReservation)
            assertTrue(all.pix.single().canOpenFolio)
            assertTrue(all.fnrh[0].canOpenReservation)
            assertFalse(all.fnrh[1].canOpenReservation, "a reserva que não existe mais não abre")
            assertTrue(all.shifts.single().canGoToCashier)

            val none = pending(setOf(PENDING_READ)).lists()
            assertFalse(none.folios.single().canOpenFolio)
            assertFalse(none.folios.single().canOpenReservation)
            assertFalse(none.pix.single().canOpenFolio)
            assertFalse(none.fnrh[0].canOpenReservation)
            assertFalse(none.shifts.single().canGoToCashier)
        }

    @Test
    fun goToCashierOnlyForTheOwnShift() =
        runTest {
            source.pending = pendingOf(shifts = listOf(cashierShift(ME_ID), cashierShift(OTHER_OPERATOR)))

            val shifts = pending().lists().shifts
            assertTrue(shifts[0].canGoToCashier)
            assertFalse(shifts[1].canGoToCashier, "o turno de outro operador não leva ao caixa")

            val withoutUser = pending(user = null).lists().shifts
            assertFalse(withoutUser.any { it.canGoToCashier }, "sem o usuário da casca, nenhum turno é dele")
            shifts.forEach { assertFalse(OTHER_OPERATOR in it.text || ME_ID in it.text, it.text) }
        }

    @Test
    fun failureShowsTheMessageAndRetryRereads() =
        runTest {
            source.pendingFailure = ApiError.Problem(403, "PERMISSION_DENIED", null, emptyList())
            val state = pending()

            assertIs<ApiError.Problem>(state.error)
            assertNull(state.view)
            assertFalse(state.loading)

            source.pendingFailure = null
            state.refresh()
            runCurrent()

            assertEquals(2, source.pendingRequests)
            assertNull(state.error)
            assertNotNull(state.view)
        }

    @Test
    fun unexpectedFailureBecomesNetworkError() =
        runTest {
            source.pendingFailure = IOException("caiu")

            assertIs<ApiError.Network>(pending().error)
        }

    @Test
    fun refreshRereadsAndShowsTheNewLists() =
        runTest {
            val state = pending()
            source.pending = NOTHING_PENDING

            state.refresh()
            assertTrue(state.loading)
            runCurrent()

            assertEquals(2, source.pendingRequests)
            assertFalse(state.loading)
            assertTrue(state.lists().folios.isEmpty())
        }

    @Test
    fun closeCancelsTheReadInFlight() =
        runTest {
            source.hold = CompletableDeferred()
            val state = pending()

            state.close()
            runCurrent()
            source.hold?.complete(Unit)
            runCurrent()

            assertEquals(1, source.cancelledReads)
            assertNull(state.view)
            state.refresh()
            runCurrent()
            assertEquals(1, source.pendingRequests, "releu depois de fechado")
        }

    @Test
    fun toStringHidesNumbersAndCodes() =
        runTest {
            val state = pending()
            val lists = state.lists()
            val texts =
                listOf(state.toString(), lists.toString()) +
                    (lists.folios + lists.shifts + lists.fnrh + lists.pix).map { it.toString() }

            texts.forEach { text ->
                assertFalse(FOLIO_NUMBER in text, text)
                assertFalse(RESERVATION_CODE in text, text)
                assertFalse(ME_ID in text, text)
            }
        }
}
