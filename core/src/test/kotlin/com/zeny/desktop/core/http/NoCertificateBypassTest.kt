package com.zeny.desktop.core.http

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Em produção só vale a cadeia de confiança padrão do JDK: nenhum jeito de ignorar certificado ou host. */
class NoCertificateBypassTest {
    private val forbidden =
        listOf(
            "TrustManager",
            "HostnameVerifier",
            "disableHostnameVerification",
            "SSLContext",
            "trustAll",
            "insecure",
        )

    private val sourceExtensions = setOf("kt", "kts", "java")

    private fun projectRoot(): File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun noProductionSourceMentionsCertificateBypass() {
        val root = projectRoot()
        val sources = listOf("core", "app", "demo-seed").map { File(root, "$it/src/main") }
        sources.forEach { assertTrue(it.isDirectory, "fonte de produção não encontrada: $it") }
        val modules = listOf("core", "app", "demo-seed", "design", "sdk")
        val buildScripts =
            (listOf(root) + modules.map { File(root, it) })
                .map { File(it, "build.gradle.kts") }
                .filter { it.isFile }
        assertTrue(buildScripts.size > 1, "build.gradle.kts não encontrados")
        val kotlinSources =
            sources.flatMap { dir ->
                dir.walkTopDown().filter { it.isFile && it.extension in sourceExtensions }.toList()
            }
        val hits =
            (kotlinSources + buildScripts)
                .flatMap { file ->
                    val text = file.readText()
                    forbidden.filter { text.contains(it, ignoreCase = true) }.map { "${file.relativeTo(root)}: $it" }
                }
        assertEquals(emptyList(), hits)
    }
}
