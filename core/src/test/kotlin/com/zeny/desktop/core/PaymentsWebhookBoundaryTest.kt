package com.zeny.desktop.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * O webhook Pix é do provedor (`paymentsWebhookToken`), não do usuário: nenhuma fachada do `core` o chama, porque o
 * `401` dele, com o token do usuário, viraria `SessionEnded`.
 */
class PaymentsWebhookBoundaryTest {
    private fun mainSources(): File {
        val candidates = listOf("src/main/kotlin", "core/src/main/kotlin")
        return assertNotNull(candidates.map(::File).firstOrNull { it.isDirectory }, "fontes do core não encontradas")
    }

    @Test
    fun noCoreMainSourceReferencesReceivePixWebhook() {
        val sources = mainSources().walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(sources.isNotEmpty(), "nenhum fonte lido em ${mainSources()}")

        val offenders = sources.filter { it.readText().contains("ReceivePixWebhook", ignoreCase = true) }
        assertTrue(offenders.isEmpty(), "referem receivePixWebhook: $offenders")
    }
}
