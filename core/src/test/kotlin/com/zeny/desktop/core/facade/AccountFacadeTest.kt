package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

private const val USER_1 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e01"
private const val USER_2 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e02"
private const val USER_3 = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9e03"
private const val UNKNOWN_USER = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9eff"

/** Os nomes dos usuários que a fachada da conta lê para o autor, contra o `MockEngine`. */
class AccountFacadeTest {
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

    private fun user(
        id: String,
        login: String,
        name: String,
    ) = """{"active":true,"administrator":false,"createdAt":"2026-11-12T10:00:00Z","hasPin":false,"id":"$id",
        "login":"$login","name":"$name","passwordChangeRequired":false,"roles":[],"updatedAt":"2026-11-12T10:00:00Z"}"""

    @Test
    fun userNamesReadsEveryPage() =
        runTest {
            val firstUsers = listOf(user(USER_1, "ana", "Ana Souza"), user(USER_2, "bia", "Bia Lima"))
            val firstPage = """{"items":[${firstUsers.joinToString(",")}],"nextCursor":"p2"}"""
            core { request ->
                when (request.url.parameters["cursor"]) {
                    null -> json(firstPage)
                    "p2" -> json("""{"items":[${user(USER_3, "caio", "Caio Dias")}]}""")
                    else -> problem(HttpStatusCode.BadRequest, "INVALID_CURSOR")
                }
            }.use { core ->
                val names = core.account.userNames()
                assertEquals("Ana Souza", names.nameOf(USER_1))
                assertEquals("Bia Lima", names.nameOf(USER_2))
                assertEquals("Caio Dias", names.nameOf(USER_3))
                assertNull(names.nameOf(UNKNOWN_USER))
            }
            assertEquals(listOf(null, "p2"), requests.map { it.url.parameters["cursor"] })
            assertEquals("/api/v1/users", requests[0].url.encodedPath)
        }

    @Test
    fun userNamesToStringHidesNames() =
        runTest {
            core { json("""{"items":[${user(USER_1, "ana", "Ana Souza")}]}""") }.use { core ->
                val text = core.account.userNames().toString()
                assertEquals("UserNames(count=1)", text)
                assertFalse(text.contains("Ana") || text.contains(USER_1))
            }
        }

    @Test
    fun userNamesForbiddenIsTyped() =
        runTest {
            core { problem(HttpStatusCode.Forbidden, "PERMISSION_DENIED") }.use { core ->
                val error = assertFailsWith<ApiError.Problem> { core.account.userNames() }
                assertEquals(403, error.status)
            }
        }
}
