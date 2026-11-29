package com.zeny.desktop.app.management

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.FnrhSubmissionStatus
import com.zeny.desktop.core.session.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LIVE_LOAD_MILLIS = 30_000L
private const val LIVE_POLL_MILLIS = 50L
private const val LIVE_TAG = "LiveFnrhCheck"

/**
 * Verificação ao vivo da fila de envio da FNRH (M7 E10, critério 4), só de leitura: com o `FnrhQueueState` real sobre
 * o `CoreConnection`, a fila do `zeny-front` semeado traz submissões `PENDING` de check-in, com a operação e a situação
 * em pt-BR (nunca o código do servidor), e o status da integração em pt-BR.
 *
 * Pulada sem o opt-in `ZENY_LIVE_FNRH=1`; com ele, a falta de credencial **falha**. A conta vem de
 * `ZENY_LIVE_FNRH_LOGIN` e `ZENY_LIVE_FNRH_PASSWORD`, se definidas, ou de `ZENY_LIVE_VIEWER_LOGIN` e
 * `ZENY_LIVE_VIEWER_PASSWORD`; ela precisa de `fnrh.submissions.read`. Credenciais só do ambiente, nunca impressas; na
 * saída, só contagens. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_FNRH=1 ./gradlew
 * :app:test --tests '*LiveFnrhCheck*' --rerun --max-workers=2)`
 */
class LiveFnrhCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_FNRH") == "1", "sem ZENY_LIVE_FNRH=1: verificação pulada")
    }

    @Test
    fun seededQueueShowsPendingCheckInsInPortuguese() {
        val prefix = if (System.getenv("ZENY_LIVE_FNRH_LOGIN").isNullOrEmpty()) "ZENY_LIVE_VIEWER" else "ZENY_LIVE_FNRH"
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        runBlocking { connection.login(env("${prefix}_LOGIN"), env("${prefix}_PASSWORD")) }
        try {
            assertIs<SessionState.Active>(connection.state.value, "o login foi recusado")
            val source = assertNotNull(connection.fnrhSource(), "a conexão não tem a FNRH")
            val permissions = runBlocking { connection.me().permissions }
            assertTrue(FNRH_SUBMISSIONS_READ in permissions, "a conta não tem $FNRH_SUBMISSIONS_READ")
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
                val scope = CoroutineScope(SupervisorJob() + ui)
                try {
                    val state = runBlocking(ui) { FnrhQueueState(source, scope, permissions) }
                    runBlocking(ui) { state.chooseFilter(FnrhSubmissionStatus.PENDING) }
                    runBlocking {
                        withTimeout(LIVE_LOAD_MILLIS) {
                            while (withContext(ui) { state.loading }) delay(LIVE_POLL_MILLIS)
                        }
                    }
                    val (rows, status, error) = runBlocking(ui) { Triple(state.rows, state.status, state.error) }
                    assertEquals(null, error, "a fila falhou")
                    println("$LIVE_TAG: ${rows.size} submissão(ões) PENDING na primeira página")
                    assertTrue(rows.isNotEmpty(), "a fila do seed não traz submissões PENDING")
                    rows.forEach {
                        assertTrue(
                            it.summary.contains("Operação: ") && it.summary.contains("Situação: Não enviada"),
                            it.id,
                        )
                        assertTrue(
                            !it.summary.contains("PENDING") && !it.summary.contains("CHECK_IN"),
                            "código cru na linha",
                        )
                    }
                    assertTrue(rows.any { it.summary.contains("Operação: Check-in") }, "nenhuma PENDING de check-in")
                    val shown = assertNotNull(status, "o status não foi lido")
                    assertTrue(!shown.environment.contains("HOMOLOGATION") && !shown.environment.contains("PRODUCTION"))
                    println("$LIVE_TAG: integração: ${shown.integration}; ambiente: ${shown.environment}")
                } finally {
                    scope.cancel()
                }
            }
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
