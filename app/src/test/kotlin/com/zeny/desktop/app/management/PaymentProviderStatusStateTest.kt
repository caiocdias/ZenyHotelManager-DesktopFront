package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val VIEWER = setOf(PAYMENTS_INTEGRATION_MANAGE)

/** A aba "Status" dos pagamentos: o que o servidor sabe do provedor, em pt-BR, no fuso do hotel. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentProviderStatusStateTest {
    private fun TestScope.state(
        source: FakePaymentProvidersSource,
        permissions: Set<String> = VIEWER,
        onCode: (String) -> Unit = {},
    ) = PaymentProviderStatusState(source, backgroundScope, permissions, PSP, onCode).also { runCurrent() }

    @Test
    fun showsTheStatusInPortuguese() =
        runTest {
            val panel = checkNotNull(state(FakePaymentProvidersSource()).status)
            assertEquals("Ligado", panel.integration)
            assertEquals("Homologação", panel.environment)
            assertEquals(
                listOf("Último sucesso: 10/11/2026 09:00", "Última falha: 10/11/2026 10:00 · Provedor fora do ar"),
                panel.calls,
            )
            assertEquals(
                listOf("Pendente: 1", "Enviado: 2", "Falhou: 3", "Encerrado: 4", "Em envio: 0"),
                panel.counts,
            )
        }

    @Test
    fun unknownOutcomeAndEnvironmentShowOther() =
        runTest {
            val source =
                FakePaymentProvidersSource(
                    status = paymentStatus(environment = "SANDBOX", lastFailureOutcome = "TIMEOUT"),
                )
            val panel = checkNotNull(state(source).status)
            assertEquals("Outro (SANDBOX)", panel.environment)
            assertTrue(panel.calls.last().endsWith("Outro (TIMEOUT)"), panel.calls.last())
        }

    @Test
    fun noCallsYetSaysSo() =
        runTest {
            val source =
                FakePaymentProvidersSource(
                    status = paymentStatus(configured = false, lastSuccessAt = null, lastFailureAt = null),
                )
            val panel = checkNotNull(state(source).status)
            assertEquals("Não configurado", panel.integration)
            assertEquals(listOf("Nenhuma chamada registrada"), panel.calls)
        }

    @Test
    fun notFoundIsAnExpectedState() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.readFailure = ApiError.Problem(404, "PAYMENT_PROVIDER_NOT_FOUND", null, emptyList())
            val state = state(source)
            assertNull(state.error, "sem tom de erro")
            assertEquals("Este servidor não tem integração com o provedor FAKE_PSP.", state.notFound)
            assertNull(state.status)
        }

    @Test
    fun refreshRereads() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source)
            source.status = paymentStatus(enabled = false)
            state.refresh()
            runCurrent()
            assertEquals("Configurado, desligado", state.status?.integration)
            assertEquals(2, source.statusReads.size)
        }

    @Test
    fun withoutThePermissionNothingIsRead() =
        runTest {
            val source = FakePaymentProvidersSource()
            val state = state(source, setOf(PAYMENTS_SETTINGS_MANAGE))
            assertNull(state.status)
            assertTrue(source.statusReads.isEmpty())
        }

    @Test
    fun forbiddenShowsThePortugueseMessage() =
        runTest {
            val denied = ApiError.Problem(403, "ACCESS_DENIED", null, emptyList())
            val state = state(FakePaymentProvidersSource().also { it.readFailure = denied })
            assertEquals(denied.userMessage, state.error)
        }

    @Test
    fun otherCodeIsValidatedBeforeTheNetworkAndReported() =
        runTest {
            val source = FakePaymentProvidersSource()
            val opened = mutableListOf<String>()
            val state = state(source, onCode = { opened += it })
            state.otherCode = "minusculo"
            state.openOther()
            runCurrent()
            assertEquals(PaymentProvidersText.INVALID_CODE, state.codeError)
            assertEquals(1, source.statusReads.size)
            state.otherCode = "OUTRO"
            state.openOther()
            runCurrent()
            assertEquals(listOf("OUTRO"), opened)
            assertEquals(listOf(PSP, "OUTRO"), source.statusReads)
        }

    @Test
    fun staleReadOfPreviousCodeIsDiscarded() =
        runTest {
            val source = FakePaymentProvidersSource()
            val gate = CompletableDeferred<Unit>()
            source.statusGates[PSP] = gate
            val state = PaymentProviderStatusState(source, backgroundScope, VIEWER, PSP) {}
            runCurrent()
            source.status = paymentStatus(environment = "PRODUCTION")
            state.otherCode = "OUTRO"
            state.openOther()
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals("Produção", state.status?.environment)
            assertEquals("OUTRO", state.code)
        }
}
