package com.zeny.desktop.app.management

import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.AuditFilter
import com.zeny.desktop.core.session.SessionState
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.util.UUID
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.fail

private const val LIVE_TAG = "LiveAuditCheck"
private const val DOCUMENT_ENTITY = "guests.guest-document"

/**
 * Verificação ao vivo da trilha (M7 E10, critério 3), só de leitura: pela `AuditFacade` real, conta as entradas do tipo
 * de documento do hóspede que são revelações e quantas delas trazem algum valor `"***"`. Imprime só contagens, nunca
 * valores; sem nenhuma entrada, imprime 0 e passa.
 *
 * Mesmo opt-in e mesmas credenciais da `LiveFnrhCheck` (`ZENY_LIVE_FNRH=1`); a conta precisa de `audit.read`.
 */
class LiveAuditCheck {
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
    fun documentRevealEntriesCarryMaskedValues() {
        val prefix = if (System.getenv("ZENY_LIVE_FNRH_LOGIN").isNullOrEmpty()) "ZENY_LIVE_VIEWER" else "ZENY_LIVE_FNRH"
        val connection = CoreConnection(ZenyCore(url, MemorySettings()))
        runBlocking { connection.login(env("${prefix}_LOGIN"), env("${prefix}_PASSWORD")) }
        try {
            assertIs<SessionState.Active>(connection.state.value, "o login foi recusado")
            val source = assertNotNull(connection.auditSource(), "a conexão não tem a auditoria")
            val page =
                runBlocking { source.entries(AuditFilter(null, DOCUMENT_ENTITY, null, null, null), null, 200) }
            val reveals = page.items.filter { it.action.endsWith(".reveal") }
            val masked = reveals.count { MASK in it.after.toString() || MASK in it.before.toString() }
            println("$LIVE_TAG: ${reveals.size} revelação(ões) de documento; $masked com valor mascarado")
        } finally {
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

private const val MASK = "\"***\""
