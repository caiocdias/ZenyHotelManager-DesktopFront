package com.zeny.desktop.core.session

import com.zeny.desktop.core.FakeZenyServer
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.PreferencesSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.json
import com.zeny.desktop.core.problem
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.prefs.Preferences
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private const val REFRESH = "/api/v1/auth/refresh"
private const val SESSIONS = "/api/v1/auth/sessions"
private const val OTHER_SESSION = "0199d6b8-2a2e-7a3b-8c4d-5e6f7a8b9e09"

/**
 * Ataque do testador à cadeia do critério 4 da M7 E05, de ponta a ponta no `ZenyCore` montado: a sessão revogada no
 * servidor (o refresh token deixa de valer) leva, na próxima requisição com o access vencido, ao refresh recusado com
 * `401 REFRESH_TOKEN_INVALID`, a `SessionState.Ended` e a nenhum token restante. Hoje a cadeia só é provada em elos.
 */
class RevokedSessionChainAtaqueTest {
    private val node: Preferences = Preferences.userRoot().node("zeny-test-${UUID.randomUUID()}")
    private val server = FakeZenyServer()
    private val revoked = AtomicBoolean(false)
    private val requests = mutableListOf<HttpRequestData>()

    private val engine =
        MockEngine { request ->
            requests += request
            val path = request.url.encodedPath
            when {
                path == REFRESH && revoked.get() -> {
                    problem(HttpStatusCode.Unauthorized, "REFRESH_TOKEN_INVALID")
                }

                else -> {
                    server.engine.config.requestHandlers
                        .single()
                        .invoke(this, request)
                }
            }
        }

    private val core =
        ZenyCore(checkNotNull(ServerUrl.parse("http://servidor.teste")), PreferencesSettings(node), engine)

    init {
        server.routes = { request ->
            val path = request.url.encodedPath
            when {
                path == SESSIONS -> {
                    json(
                        """{"items":[{"id":"${server.sessionId}","current":true,"deviceName":"Recepção 1",""" +
                            """"deviceId":"d1","createdAt":"2026-11-28T10:00:00Z",""" +
                            """"lastSeenAt":"2026-11-28T10:00:00Z",""" +
                            """"expiresAt":"2026-12-28T10:00:00Z"}]}""",
                    )
                }

                path.endsWith("/revoke") -> {
                    respond(ByteArray(0), HttpStatusCode.NoContent)
                }

                else -> {
                    respond("", HttpStatusCode.NotFound)
                }
            }
        }
    }

    @AfterTest
    fun tearDown() {
        core.close()
        node.removeNode()
        Preferences.userRoot().flush()
    }

    @Test
    fun revokedSessionEndsOnTheNextRefreshAndLeavesNoToken() =
        runTest(timeout = 5.seconds) {
            core.session.login("maria.silva", "senha-longa-123")
            assertIs<SessionState.Active>(core.session.state.value)

            // Noutra janela, o administrador revoga esta sessão; o access atual vence em seguida.
            revoked.set(true)
            server.expireAccess()
            requests.clear()

            assertFailsWith<ApiError.SessionEnded> { core.access.mySessions() }

            assertEquals(SessionState.Ended("Sua sessão foi encerrada. Entre novamente."), core.session.state.value)
            assertEquals(1, requests.count { it.url.encodedPath == REFRESH }, "o refresh recusado não se repete")

            requests.clear()
            runCatching { core.access.mySessions() }
            assertTrue(
                requests.none { it.headers[HttpHeaders.Authorization] != null },
                "depois do fim, ainda saiu um Bearer: ${requests.map { it.headers[HttpHeaders.Authorization] }}",
            )
        }

    @Test
    fun revokingAnotherOwnSessionKeepsThisOneActive() =
        runTest(timeout = 5.seconds) {
            core.session.login("maria.silva", "senha-longa-123")

            core.access.revokeMySession(OTHER_SESSION)

            assertIs<SessionState.Active>(core.session.state.value)
            assertEquals(
                server.sessionId,
                core.access
                    .mySessions()
                    .single()
                    .id
                    .toString(),
            )
        }
}
