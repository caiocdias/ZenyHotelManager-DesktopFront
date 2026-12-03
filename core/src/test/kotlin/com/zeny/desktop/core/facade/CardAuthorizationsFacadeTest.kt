package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f01"
private const val AUTHORIZATION = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f02"
private const val USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f03"
private const val CAPTURE_REQUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f04"
private const val NSU = "NSU998877"
private const val AUTH_CODE = "AUT4455"
private const val BRAND = "VISA"
private const val LAST4 = "4242"
private const val TERMINAL = "RECEPCAO_01"

/** A fachada das cauções integradas contra o `MockEngine`. */
class CardAuthorizationsFacadeTest {
    private val requests = CopyOnWriteArrayList<HttpRequestData>()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine { request ->
                requests += request
                handler(request)
            },
        )

    private fun full(): String =
        """{"acquirer":"ADQ","amount":"500.00","authorizationCode":"$AUTH_CODE","brand":"$BRAND",""" +
            """"captureReceiptRequestId":"$CAPTURE_REQUEST","capturedAmount":"300.00","folioId":"$FOLIO",""" +
            """"held":true,"id":"$AUTHORIZATION","last4":"$LAST4","mode":"SMART_POS","nsu":"$NSU",""" +
            """"releaseStatus":"SENT","releasedAmount":"200.00","reportExpiresAt":"2026-12-03T16:00:00Z",""" +
            """"requestStatus":"SENT","requestedAt":"2026-12-03T15:00:00Z","requestedBy":"$USER",""" +
            """"status":"CAPTURED","terminal":"$TERMINAL","validUntil":"2026-12-10T15:00:00Z"}"""

    private fun minimal(): String =
        """{"amount":"500.00","capturedAmount":"0.00","folioId":"$FOLIO","id":"$AUTHORIZATION","mode":"TEF",""" +
            """"releasedAmount":"0.00","reportExpiresAt":"2026-12-03T16:00:00Z",""" +
            """"requestedAt":"2026-12-03T15:00:00Z","requestedBy":"$USER","status":"PENDING"}"""

    @Test
    fun pageMapsEveryFieldAndExposesTheCursor() =
        runTest {
            core { json("""{"items":[${full()}],"nextCursor":"prox"}""", HttpStatusCode.OK) }.use { core ->
                val page = core.cardAuthorizations.page(FOLIO)
                assertEquals("prox", page.nextCursor)
                val item = page.items.single()
                assertEquals(AUTHORIZATION, item.id)
                assertEquals(FOLIO, item.folioId)
                assertEquals("SMART_POS", item.mode)
                assertEquals("CAPTURED", item.status)
                assertEquals(Money.parse("500.00"), item.amount)
                assertEquals(Money.parse("300.00"), item.capturedAmount)
                assertEquals(Money.parse("200.00"), item.releasedAmount)
                assertEquals("2026-12-10T15:00:00Z", item.validUntil)
                assertEquals("2026-12-03T16:00:00Z", item.reportExpiresAt)
                assertEquals(BRAND, item.brand)
                assertEquals(LAST4, item.last4)
                assertEquals(TERMINAL, item.terminal)
                assertEquals("SENT", item.requestStatus)
                assertEquals(true, item.held)
                assertEquals("SENT", item.releaseStatus)
                assertEquals(CAPTURE_REQUEST, item.captureReceiptRequestId)
                assertEquals("2026-12-03T15:00:00Z", item.requestedAt)
            }
            val sent = requests.single()
            assertEquals(HttpMethod.Get, sent.method)
            assertEquals("/api/v1/folios/$FOLIO/card-authorization-requests", sent.url.encodedPath)
            assertEquals("200", sent.url.parameters["limit"])
            assertNull(sent.url.parameters["cursor"])
        }

    @Test
    fun pageSendsTheCursorAndTheLastPageHasNone() =
        runTest {
            core { json("""{"items":[${minimal()}],"nextCursor":null}""", HttpStatusCode.OK) }.use { core ->
                val page = core.cardAuthorizations.page(FOLIO, "abc")
                assertNull(page.nextCursor)
                val item = page.items.single()
                assertNull(item.validUntil)
                assertNull(item.brand)
                assertNull(item.last4)
                assertNull(item.terminal)
                assertNull(item.requestStatus)
                assertNull(item.held)
                assertNull(item.releaseStatus)
                assertNull(item.captureReceiptRequestId)
            }
            assertEquals("abc", requests.single().url.parameters["cursor"])
        }

    @Test
    fun blankCursorIsNoCursor() =
        runTest {
            core { json("""{"items":[],"nextCursor":" "}""", HttpStatusCode.OK) }.use { core ->
                assertNull(core.cardAuthorizations.page(FOLIO).nextCursor)
            }
        }

    @Test
    fun getReadsOneAuthorizationByPath() =
        runTest {
            core { json(full(), HttpStatusCode.OK) }.use { core ->
                assertEquals("CAPTURED", core.cardAuthorizations.get(FOLIO, AUTHORIZATION).status)
            }
            assertEquals(
                "/api/v1/folios/$FOLIO/card-authorization-requests/$AUTHORIZATION",
                requests.single().url.encodedPath,
            )
        }

    @Test
    fun invalidIdsFailBeforeTheNetwork() =
        runTest {
            core { json(full(), HttpStatusCode.OK) }.use { core ->
                assertFailsWith<LocalValidationException> { core.cardAuthorizations.page("x") }
                assertFailsWith<LocalValidationException> { core.cardAuthorizations.get(FOLIO, "x") }
            }
            assertTrue(requests.isEmpty())
        }

    @Test
    fun toStringHidesCardAndTerminalAndNsuIsNotMapped() =
        runTest {
            core {
                json(
                    if (it.url.encodedPath.endsWith(AUTHORIZATION)) full() else """{"items":[${full()}]}""",
                    HttpStatusCode.OK,
                )
            }.use { core ->
                val text = core.cardAuthorizations.get(FOLIO, AUTHORIZATION).toString()
                listOf(BRAND, LAST4, TERMINAL, NSU, AUTH_CODE).forEach { assertFalse(text.contains(it), it) }
                val page = core.cardAuthorizations.page(FOLIO).toString()
                listOf(BRAND, LAST4, TERMINAL, NSU, AUTH_CODE).forEach { assertFalse(page.contains(it), it) }
            }
        }
}
