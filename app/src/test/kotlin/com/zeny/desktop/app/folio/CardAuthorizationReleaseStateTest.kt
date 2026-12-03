package com.zeny.desktop.app.folio

import com.zeny.desktop.app.cashier.LateAnswer
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.CardAuthorization
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A confirmação "Liberar": sem campo, uma chamada, a chave por intenção e as recusas por código. */
@OptIn(ExperimentalCoroutinesApi::class)
class CardAuthorizationReleaseStateTest {
    private val released = mutableListOf<CardAuthorization>()
    private var refused = 0
    private val source = FakeCardAuthorizationSource()

    private fun TestScope.newState() =
        CardAuthorizationReleaseState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            cardAuthorizationOf(amount = "500.00"),
            { released += it },
            { refused++ },
        )

    @Test
    fun theConfirmationTextNamesTheAmountAndConfirmSendsNoBody() =
        runTest {
            val state = newState()
            assertEquals(
                "Liberar a caução de R$ 500,00? O valor deixa de ficar retido no cartão.",
                state.text,
            )
            state.confirm()
            runCurrent()
            assertEquals(AUTHORIZATION_ID, source.releaseCalls.single().id)
            assertEquals(listOf("PENDING"), released.map { it.releaseStatus })
        }

    @Test
    fun doubleClickReleasesOnce() =
        runTest {
            val late = LateAnswer<CardAuthorization>()
            source.release = { _, _ -> late.await() }
            val state = newState()
            state.confirm()
            state.confirm()
            runCurrent()
            late.answer(cardAuthorizationOf())
            runCurrent()
            assertEquals(1, source.releaseCalls.size)
        }

    @Test
    fun repetitionAfterNetworkErrorReusesTheKey() =
        runTest {
            var failures = 1
            source.release = { id, _ ->
                if (failures-- > 0) throw ApiError.Network(IOException("sem rede"))
                cardAuthorizationOf(id = id)
            }
            val state = newState()
            state.confirm()
            runCurrent()
            assertTrue(state.unconfirmed)
            state.confirm()
            runCurrent()
            assertEquals(2, source.releaseCalls.size)
            assertEquals(source.releaseCalls[0].intent.key, source.releaseCalls[1].intent.key)
            assertEquals(1, released.size)
        }

    @Test
    fun refusalsShowTheCatalogMessageAndRereadTheSection() =
        runTest {
            listOf(
                "CARD_AUTHORIZATION_NOT_ACTIVE" to 409,
                "CARD_CAPTURE_IN_PROGRESS" to 409,
                "PAYMENT_CARD_PROVIDER_NOT_CONFIGURED" to 422,
            ).forEach { (code, status) ->
                refused = 0
                source.release = { _, _ -> throw ApiError.Problem(status, code, null, emptyList()) }
                val state = newState()
                state.confirm()
                runCurrent()
                assertEquals(ErrorCatalog.userMessage(status, code, null), state.message, code)
                assertEquals(1, refused, code)
                assertTrue(released.isEmpty(), code)
            }
        }

    @Test
    fun closedStateSendsNothingAndToStringHidesTheCard() =
        runTest {
            val state = newState()
            state.close()
            state.confirm()
            runCurrent()
            assertTrue(source.releaseCalls.isEmpty())
            listOf("RECEPCAO_01", "VISA", "4242").forEach { assertFalse(state.toString().contains(it), it) }
        }
}
