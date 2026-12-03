package com.zeny.desktop.core.error

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Fecha a lacuna do `catalogSourceHasNoDuplicateKeys`: ele só vê entradas de uma linha (`"X" to "..."`). */
class ErrorCatalogMultilineKeysAtaqueTest {
    private val source =
        assertNotNull(
            listOf(
                "src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt",
                "core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt",
            ).map(::File).firstOrNull { it.isFile },
            "fonte do catálogo não encontrada",
        )

    @Test
    fun noKeyIsRepeatedEvenWhenTheEntryBreaksAcrossLines() {
        val entry = Regex("^\\s*\"([A-Z0-9_]+)\" to\\b", RegexOption.MULTILINE)
        val keys = entry.findAll(source.readText()).map { it.groupValues[1] }.toList()
        assertTrue(keys.size >= ContractErrorCodes.all().size, "leitura da fonte achou só ${keys.size} chaves")
        val duplicated =
            keys
                .groupingBy { it }
                .eachCount()
                .filterValues { it > 1 }
                .keys
        assertTrue(duplicated.isEmpty(), "chaves repetidas no mapa (a última vence em silêncio): $duplicated")
    }

    @Test
    fun everyContractCodeAppearsAsAKeyInTheSource() {
        val text = source.readText()
        val missing = ContractErrorCodes.all().filter { !Regex("\"$it\" to\\b").containsMatchIn(text) }
        assertTrue(missing.isEmpty(), "códigos sem entrada na fonte: $missing")
    }

    @Test
    fun noCatalogMessageCarriesAPlaceholderThatWouldEchoAServerValue() {
        val bad =
            ContractErrorCodes.all().filter { code ->
                ErrorCatalog.message(code)?.let { "$" in it || "{" in it } ==
                    true
            }
        assertTrue(bad.isEmpty(), "mensagem com marcador de interpolação: $bad")
    }
}
