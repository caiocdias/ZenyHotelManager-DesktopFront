package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.FnrhSubmissionPage
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val MANAGE = setOf(FNRH_SUBMISSIONS_READ, FNRH_SUBMISSIONS_MANAGE)

@OptIn(ExperimentalCoroutinesApi::class)
class FnrhQueueStateTest {
    private fun TestScope.state(
        source: FakeFnrhSource,
        permissions: Set<String> = MANAGE,
    ) = FnrhQueueState(source, backgroundScope, permissions).also { runCurrent() }

    private fun conflict(code: String) = ApiError.Problem(409, code, null, emptyList())

    @Test
    fun notConfiguredStatusIsAnExpectedState() =
        runTest {
            val source =
                FakeFnrhSource(
                    status =
                        fnrhStatus(
                            configured = false,
                            enabled = false,
                            lastSuccessAt = null,
                            lastFailureAt = null,
                            lastFailureOutcome = null,
                        ),
                )
            val state = state(source)
            val status = assertNotNull(state.status)
            assertEquals("Não configurada", status.integration)
            assertEquals("Homologação", status.environment)
            assertEquals("Último sucesso: nenhum", status.lastSuccess)
            assertEquals("Última falha: nenhuma", status.lastFailure)
            assertEquals(null, state.statusError)
            assertEquals(null, state.error)
        }

    @Test
    fun statusShowsLastSuccessAndFailureInHotelTime() =
        runTest {
            val state = state(FakeFnrhSource(status = fnrhStatus(environment = "PRODUCTION")))
            val status = assertNotNull(state.status)
            assertEquals("Ligada", status.integration)
            assertEquals("Produção", status.environment)
            assertEquals("Último sucesso: 10/11/2026 09:00", status.lastSuccess)
            assertEquals("Última falha: 10/11/2026 10:00 · Serviço indisponível", status.lastFailure)
        }

    @Test
    fun filterByStatusReloadsFromTheFirstPage() =
        runTest {
            val source =
                FakeFnrhSource(
                    pages =
                        mapOf(
                            null to FnrhSubmissionPage(listOf(fnrhSubmission(1)), "c1"),
                            "c1" to FnrhSubmissionPage(listOf(fnrhSubmission(2)), null),
                        ),
                )
            val state = state(source)
            state.loadMore()
            runCurrent()
            assertEquals(2, state.rows.size)
            assertFalse(state.hasMore)

            state.chooseFilter(FnrhSubmissionStatus.INVALID)
            runCurrent()
            assertEquals(listOf(null, null, FnrhSubmissionStatus.INVALID), source.filters)
            assertEquals(listOf(null, "c1", null), source.cursors)
            assertEquals(1, state.rows.size)
            assertTrue(state.hasMore)
        }

    @Test
    fun invalidErrorsShowFieldAndReason() =
        runTest {
            val invalid =
                fnrhSubmission(
                    1,
                    status = "INVALID",
                    errors =
                        listOf(
                            "person.birthDate" to "REQUIRED",
                            "guest.travelReason" to "NOT_IN_DOMAIN",
                            "x.y" to "Z",
                        ),
                )
            val state = state(FakeFnrhSource(pages = mapOf(null to FnrhSubmissionPage(listOf(invalid), null))))
            assertEquals(
                listOf(
                    "Data de nascimento: obrigatório",
                    "Motivo da viagem: valor fora da lista oficial",
                    "Outro (x.y): Outro (Z)",
                ),
                state.rows.single().errors,
            )
            assertEquals(
                "Operação: Check-in · Situação: Inválida · Tentativas: 2 · Última falha: Serviço indisponível",
                state.rows.single().summary,
            )
        }

    @Test
    fun sensitiveDataErrorPointsToTheGuestProfile() =
        runTest {
            val invalid =
                fnrhSubmission(
                    1,
                    status = "INVALID",
                    errors =
                        listOf("person.sensitiveData" to "INVALID_VALUE"),
                )
            val state = state(FakeFnrhSource(pages = mapOf(null to FnrhSubmissionPage(listOf(invalid), null))))
            assertEquals(
                listOf("Dados sensíveis do hóspede incompletos ou inválidos: abra o perfil do hóspede pela reserva"),
                state.rows.single().errors,
            )
        }

    @Test
    fun retryFailedReturnsToPending() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            assertTrue(state.rows.single().canAct)
            state.retry(fnrhId(1))
            runCurrent()
            assertEquals(listOf(fnrhId(1)), source.retries)
            assertEquals("Operação: Check-in · Situação: Não enviada · Tentativas: 2", state.rows.single().summary)
            assertFalse(state.rows.single().canAct)
        }

    @Test
    fun dismissAsksConfirmationCancelNeverCallsAndConfirmCallsOnce() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            state.requestDismiss(fnrhId(1))
            assertEquals(fnrhId(1), state.pendingDismissal)
            assertTrue(source.dismissals.isEmpty())
            state.cancelDismissal()
            state.confirmDismissal()
            runCurrent()
            assertTrue(source.dismissals.isEmpty())
            state.requestDismiss(fnrhId(1))
            state.confirmDismissal()
            state.confirmDismissal()
            runCurrent()
            assertEquals(listOf(fnrhId(1)), source.dismissals)
            assertNull(state.pendingDismissal)
        }

    @Test
    fun dismissInvalidBecomesDismissed() =
        runTest {
            val source =
                FakeFnrhSource(
                    pages =
                        mapOf(null to FnrhSubmissionPage(listOf(fnrhSubmission(1, "INVALID")), null)),
                )
            source.actionResult = fnrhSubmission(1, status = "DISMISSED", lastFailure = null)
            val state = state(source)
            state.dismiss(fnrhId(1))
            runCurrent()
            assertEquals(listOf(fnrhId(1)), source.dismissals)
            assertTrue(
                state.rows
                    .single()
                    .summary
                    .contains("Situação: Descartada"),
            )
        }

    @Test
    fun notRetryableRefusalShowsPortugueseAndReloads() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source)
            source.actionFailure = conflict("FNRH_SUBMISSION_NOT_RETRYABLE")
            state.retry(fnrhId(1))
            runCurrent()
            assertEquals("Este envio à FNRH não pode ser reenviado no estado atual.", state.notice)
            assertEquals(2, source.reads)

            source.actionFailure = conflict("FNRH_SUBMISSION_NOT_DISMISSABLE")
            state.dismiss(fnrhId(1))
            runCurrent()
            assertEquals("Este envio à FNRH não pode ser descartado no estado atual.", state.notice)
            assertEquals(3, source.reads)
        }

    @Test
    fun doubleClickSendsOneRequest() =
        runTest {
            val source = FakeFnrhSource()
            source.gate = CompletableDeferred()
            val state = state(source)
            state.retry(fnrhId(1))
            state.retry(fnrhId(1))
            state.dismiss(fnrhId(1))
            runCurrent()
            source.gate?.complete(Unit)
            runCurrent()
            assertEquals(1, source.retries.size)
            assertEquals(0, source.dismissals.size)
        }

    @Test
    fun withoutManagePermissionRowsOfferNoAction() =
        runTest {
            val source = FakeFnrhSource()
            val state = state(source, setOf(FNRH_SUBMISSIONS_READ))
            assertFalse(state.rows.single().canAct)
            state.retry(fnrhId(1))
            runCurrent()
            assertTrue(source.retries.isEmpty())
        }

    @Test
    fun onlyFailedAndInvalidRowsOfferActions() =
        runTest {
            val items =
                listOf("PENDING", "SENT", "FAILED", "INVALID", "CANCELLED", "DISMISSED", "NEW").mapIndexed {
                    i,
                    s,
                    ->
                    fnrhSubmission(i, s)
                }
            val state = state(FakeFnrhSource(pages = mapOf(null to FnrhSubmissionPage(items, null))))
            assertEquals(listOf(false, false, true, true, false, false, false), state.rows.map { it.canAct })
            assertTrue(
                state.rows
                    .last()
                    .summary
                    .contains("Outro (NEW)"),
            )
        }

    @Test
    fun forbiddenListShowsThePortugueseMessage() =
        runTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val source = FakeFnrhSource()
            source.listFailure = denied
            val state = state(source)
            assertEquals(denied.userMessage, state.error)
        }
}
