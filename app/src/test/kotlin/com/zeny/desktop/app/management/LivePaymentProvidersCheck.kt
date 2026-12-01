package com.zeny.desktop.app.management

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.session.SessionState
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val LIVE_TAG = "LivePaymentProvidersCheck"
private const val NOT_FOUND_CODE = "PAYMENT_PROVIDER_NOT_FOUND"

/**
 * Verificação ao vivo dos provedores de pagamento (M7 E14, acertada ao provedor ligado na M8 E01): contra o
 * `zeny-front` semeado, o `FAKE_PSP` está configurado e ligado (configuração e status) e o `MANUAL`, que não tem
 * integração, dá `404 PAYMENT_PROVIDER_NOT_FOUND`; a lista de pedidos ao provedor devolve uma página (vazia é
 * aceitável). A recusa sem provedor ligado fica nos testes de unidade (`core` e `app`). As chamadas
 * dos provedores são só de leitura, mas o login **pode trocar a senha do administrador** (a inicial, se ainda
 * pendente, passa a `ZENY_LIVE_ADMIN_NEW_PASSWORD`).
 *
 * Pulada sem o opt-in `ZENY_LIVE_PAYMENTS=1`; com ele, a falta de credencial **falha**. Credenciais só do ambiente,
 * nunca impressas. Comando, só num subshell: `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_PAYMENTS=1 ./gradlew
 * :app:test --tests '*LivePaymentProvidersCheck*' --rerun --max-workers=2)`
 */
class LivePaymentProvidersCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(System.getenv("ZENY_LIVE_PAYMENTS") == "1", "sem ZENY_LIVE_PAYMENTS=1: verificação pulada")
    }

    @Test
    fun theFakeProviderIsConfiguredAndTheManualOneIsNotFound() {
        val connection = login()
        try {
            val permissions = runBlocking { connection.me().permissions }
            assertTrue(
                PAYMENTS_SETTINGS_MANAGE in permissions && PAYMENTS_INTEGRATION_MANAGE in permissions,
                "faltam permissões",
            )
            val payments = assertNotNull(connection.paymentProvidersSource(), "a conexão não tem os pagamentos")
            val settings = runBlocking { payments.settings("FAKE_PSP") }.value
            assertTrue(settings.enabled, "a configuração do FAKE_PSP devia estar ligada")
            assertTrue(settings.secretSet, "a configuração do FAKE_PSP devia ter o segredo definido")
            val status = runBlocking { payments.status("FAKE_PSP") }
            assertTrue(status.configured && status.enabled, "o status do FAKE_PSP devia ser configurado e ligado")
            println("$LIVE_TAG: FAKE_PSP configurado e ligado (ambiente ${settings.environment})")
            assertNotFound("MANUAL", "configuração") { payments.settings("MANUAL") }
            assertNotFound("MANUAL", "status") { payments.status("MANUAL") }
            val page = runBlocking { payments.requests(null, null) }
            println("$LIVE_TAG: ${page.items.size} pedido(s) na primeira página; há mais: ${page.nextCursor != null}")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun assertNotFound(
        code: String,
        what: String,
        call: suspend () -> Any,
    ) {
        val failure = runCatching { runBlocking { call() } }.exceptionOrNull()
        val problem = failure as? ApiError.Problem ?: fail("$what de $code devia dar 404, deu: ${failure?.javaClass}")
        assertEquals(404, problem.status, "$what de $code")
        assertEquals(NOT_FOUND_CODE, problem.code, "$what de $code")
        println("$LIVE_TAG: $what de $code deu 404 $NOT_FOUND_CODE")
    }

    /** Entra com a senha inicial (trocando-a se pendente) ou, se recusada (ambiente já usado), com a nova. */
    private fun login(): CoreConnection {
        val login = env("ZENY_LIVE_ADMIN_LOGIN")
        val initial = env("ZENY_LIVE_ADMIN_PASSWORD")
        val changed = env("ZENY_LIVE_ADMIN_NEW_PASSWORD")
        for (password in listOf(initial, changed)) {
            val candidate = CoreConnection(ZenyCore(url, MemorySettings()))
            runCatching { runBlocking { candidate.login(login, password) } }
            val session = candidate.state.value
            if (session is SessionState.Active && session.passwordChangeRequired) {
                runBlocking { candidate.changePassword(password, changed) }
            }
            if (candidate.state.value is SessionState.Active) return candidate
            candidate.close()
        }
        fail("o login do administrador foi recusado")
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}
