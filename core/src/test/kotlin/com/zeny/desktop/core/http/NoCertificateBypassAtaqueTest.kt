package com.zeny.desktop.core.http

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Variantes de bypass que o `NoCertificateBypassTest` não procura, nas fontes, nos scripts de build e no atalho. */
class NoCertificateBypassAtaqueTest {
    private val forbidden =
        listOf(
            "X509",
            "trustStore",
            "setDefaultSSLSocketFactory",
            "setDefaultHostnameVerifier",
            "javax.net.ssl.",
            "jdk.internal.httpclient",
            "endpointIdentification",
            "SSLParameters",
            "https.protocols",
            "System.setProperty",
            "System.getProperties",
            "allowAll",
            "NoopHost",
            "AllowAll",
        )

    // ApiError.kt só classifica exceções de TLS (import de SSLHandshakeException/SSLPeerUnverifiedException).
    private val classifierFile = "core/src/main/kotlin/com/zeny/desktop/core/error/ApiError.kt"
    private val classifierTokens = setOf("X509", "javax.net.ssl.")

    private fun projectRoot(): File =
        generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").isFile }

    @Test
    fun noBypassVariantInProductionSources() {
        val root = projectRoot()
        val sourceExtensions = setOf("kt", "java", "kts")
        val hits =
            listOf("core", "app", "demo-seed")
                .flatMap { File(root, "$it/src/main").walkTopDown().toList() }
                .filter { it.isFile && it.extension in sourceExtensions }
                .flatMap { file ->
                    val rel = file.relativeTo(root).path
                    val text = file.readText()
                    forbidden
                        .filter { text.contains(it) }
                        .filterNot { rel == classifierFile && it in classifierTokens }
                        .map { "$rel: $it" }
                }
        assertEquals(emptyList(), hits)
    }

    private fun isBuildOrLauncher(file: File): Boolean =
        file.name.endsWith(".gradle.kts") || file.name == "Zeny.cmd" || file.extension == "properties"

    @Test
    fun buildScriptsAndLauncherDoNotSetTlsSystemProperties() {
        val root = projectRoot()
        val skip = setOf("build", ".gradle", ".git", ".claude", ".server")
        val files =
            root
                .walkTopDown()
                .onEnter { it.name !in skip }
                .filter { it.isFile && isBuildOrLauncher(it) }
                .toList()
        assertTrue(files.any { it.name == "Zeny.cmd" }, "Zeny.cmd não encontrado")
        val needles =
            listOf(
                "javax.net.ssl",
                "trustStore",
                "jdk.internal",
                "disableHostnameVerification",
                "https.protocols",
                "jdk.tls",
                "com.sun.net.ssl",
            )
        val hits =
            files.flatMap { f ->
                needles.filter { f.readText().contains(it) }.map { "${f.relativeTo(root)}: $it" }
            }
        assertEquals(emptyList(), hits)
    }
}
