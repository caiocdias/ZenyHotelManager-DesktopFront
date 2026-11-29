package com.zeny.desktop.app.management

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.PaymentRequestStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val MANAGER_ONLY = setOf(PAYMENTS_SETTINGS_MANAGE)
private const val TYPED_SECRET = "Marcador#Ataque-5531"

/** Ataques do testador à seção Pagamentos: segredos que sobram, resultado incerto, leitura e escrita superadas. */
@OptIn(ExperimentalCoroutinesApi::class)
class PaymentProvidersAtaqueTest {
    private fun TestScope.settingsState(source: FakePaymentProvidersSource) =
        PaymentProviderSettingsState(source, backgroundScope, MANAGER_ONLY).also { runCurrent() }

    @Test
    fun closingWhileTheWebhookSecretIsInFlightNeverShowsIt() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.webhookGate = CompletableDeferred()
            val state = settingsState(source)
            state.requestWebhookSecret()
            runCurrent()
            state.close()
            source.webhookGate?.complete(Unit)
            runCurrent()
            assertNull(state.webhookSecret, "o segredo que chega depois de fechar não pode ficar no estado")
        }

    @Test
    fun webhookSecretOfASupersededCodeDoesNotChangeTheNewCodesETag() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.webhookGate = CompletableDeferred()
            val state = settingsState(source)
            state.requestWebhookSecret()
            runCurrent()
            state.otherCode = "OUTRO"
            state.openOther()
            runCurrent()
            val readEtag = source.etag
            source.webhookGate?.complete(Unit)
            runCurrent()
            assertEquals("OUTRO", state.code)
            state.save()
            runCurrent()
            assertEquals("OUTRO", source.updates.single().first)
            assertEquals(readEtag, source.updates.single().third, "a versão do outro código não vale para este")
        }

    @Test
    fun supersededWriteResponseDoesNotOverwriteTheNewCode() =
        runTest {
            val source = FakePaymentProvidersSource(settings = paymentSettings(clientId = "do-psp"))
            source.writeGate = CompletableDeferred()
            val state = settingsState(source)
            state.clientSecret = TYPED_SECRET
            state.save()
            runCurrent()
            source.settings = paymentSettings(clientId = "do-outro")
            state.otherCode = "OUTRO"
            state.openOther()
            runCurrent()
            val readEtag = source.etag
            source.writeGate?.complete(Unit)
            runCurrent()
            assertEquals("OUTRO", state.code)
            assertEquals("do-outro", state.clientId)
            assertNull(state.message, "o aviso de gravado é do código anterior")
            assertEquals("", state.clientSecret)
            state.save()
            runCurrent()
            assertEquals(readEtag, source.updates.last().third)
        }

    @Test
    fun uncertainPutAndClearAreNotRepeatedByThemselves() =
        runTest {
            val source = FakePaymentProvidersSource()
            source.writeFailure = ApiError.Network(IOException("caiu"))
            val state = settingsState(source)
            state.clientSecret = TYPED_SECRET
            state.save()
            runCurrent()
            state.requestClear()
            state.confirm()
            runCurrent()
            assertEquals(1, source.updates.size)
            assertEquals(1, source.clears.size)
            assertEquals("", state.clientSecret)
        }

    @Test
    fun failedFilterReadThenLoadMoreDoesNotUseTheOldFiltersCursor() =
        runTest {
            val source =
                FakePaymentProvidersSource().apply {
                    requestItems = (1..3).map { paymentRequest(it) }
                    requestPageSize = 2
                }
            val state = PaymentProviderRequestsState(source, backgroundScope, setOf(PAYMENTS_INTEGRATION_MANAGE))
            runCurrent()
            source.requestsFailure = ApiError.Network(IOException("caiu"))
            state.chooseFilter(PaymentRequestStatus.SENT)
            runCurrent()
            source.requestsFailure = null
            state.loadMore()
            runCurrent()
            assertTrue(
                source.requestReads.none { it.first == PaymentRequestStatus.SENT && it.second != null },
                "o cursor de um filtro não vale para outro: ${source.requestReads}",
            )
        }

    @Test
    fun unknownRequestStatusOffersNoAction() =
        runTest {
            val source =
                FakePaymentProvidersSource().apply {
                    requestItems = listOf(paymentRequest(1, status = "FUTURE_STATUS"))
                }
            val state = PaymentProviderRequestsState(source, backgroundScope, setOf(PAYMENTS_INTEGRATION_MANAGE))
            runCurrent()
            state.retry(paymentRequestId(1))
            state.requestDismiss(paymentRequestId(1))
            state.dismiss(paymentRequestId(1))
            runCurrent()
            assertTrue(source.retries.isEmpty() && source.dismissals.isEmpty())
            assertNull(state.pendingDismissal)
        }
}
