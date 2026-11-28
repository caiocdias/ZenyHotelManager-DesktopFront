package com.zeny.desktop.core.http

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** Os certificados de teste, gerados uma vez por JVM com o `keytool` do JDK; nada disso é versionado. */
internal object TestPki {
    private const val PASSWORD = "changeit"
    private const val KEYTOOL_TIMEOUT_SECONDS = 60L
    private const val LOCAL_NAMES = "dns:localhost,ip:127.0.0.1"

    private val dir: Path =
        Files.createTempDirectory("zeny-test-pki").also { created ->
            Runtime.getRuntime().addShutdownHook(Thread { created.toFile().deleteRecursively() })
        }

    /** Chaves e certificados da CA de teste. */
    private val ca: Path by lazy {
        val store = dir.resolve("ca.p12")
        keytool(
            "-genkeypair",
            "-alias",
            "ca",
            "-dname",
            "CN=Zeny Test CA",
            "-keyalg",
            "RSA",
            "-keysize",
            "2048",
            "-validity",
            "30",
            "-ext",
            "bc:c",
            "-keystore",
            store.toString(),
            "-storetype",
            "PKCS12",
        )
        store
    }

    /** O certificado da CA de teste, em PEM. */
    private val caPem: Path by lazy {
        val pem = dir.resolve("ca.pem")
        keytool("-exportcert", "-alias", "ca", "-rfc", "-file", pem.toString(), "-keystore", ca.toString())
        pem
    }

    /** Servidor válido para `localhost` e `127.0.0.1`, assinado pela CA de teste. */
    val valid: Path by lazy { signedByCa("valid", LOCAL_NAMES) }

    /** Assinado pela CA de teste, mas só para `outro.exemplo`. */
    val otherHost: Path by lazy { signedByCa("outro", "dns:outro.exemplo") }

    /** Assinado pela CA de teste e já vencido (válido de 2020-01-01 por 30 dias). */
    val expired: Path by lazy { signedByCa("vencido", LOCAL_NAMES, startDate = "2020/01/01 00:00:00") }

    /** Autoassinado, para `localhost` e `127.0.0.1`. */
    val selfSigned: Path by lazy {
        val store = dir.resolve("autoassinado.p12")
        keytool(
            "-genkeypair",
            "-alias",
            "server",
            "-dname",
            "CN=localhost",
            "-keyalg",
            "RSA",
            "-keysize",
            "2048",
            "-validity",
            "30",
            "-ext",
            "san=$LOCAL_NAMES",
            "-keystore",
            store.toString(),
            "-storetype",
            "PKCS12",
        )
        store
    }

    /** Um `SSLContext` que confia só na CA de teste (o teste "confia"; a produção usa a cadeia padrão do JDK). */
    fun contextTrustingOnlyTheTestCa(): SSLContext {
        val certificate =
            Files.newInputStream(caPem).use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        val trust = KeyStore.getInstance("PKCS12").apply { load(null, null) }
        trust.setCertificateEntry("ca", certificate)
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }
        return SSLContext.getInstance("TLS").apply { init(null, factory.trustManagers, SecureRandom()) }
    }

    fun serverContext(keystore: Path): SSLContext {
        val store = KeyStore.getInstance("PKCS12")
        Files.newInputStream(keystore).use { store.load(it, PASSWORD.toCharArray()) }
        val factory =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(store, PASSWORD.toCharArray())
            }
        return SSLContext.getInstance("TLS").apply { init(factory.keyManagers, null, SecureRandom()) }
    }

    private fun signedByCa(
        name: String,
        names: String,
        startDate: String? = null,
    ): Path {
        val store = dir.resolve("$name.p12")
        val request = dir.resolve("$name.csr")
        val signed = dir.resolve("$name.pem")
        keytool(
            "-genkeypair",
            "-alias",
            "server",
            "-dname",
            "CN=$name",
            "-keyalg",
            "RSA",
            "-keysize",
            "2048",
            "-validity",
            "30",
            "-keystore",
            store.toString(),
            "-storetype",
            "PKCS12",
        )
        keytool("-certreq", "-alias", "server", "-file", request.toString(), "-keystore", store.toString())
        val issue =
            mutableListOf(
                "-gencert",
                "-alias",
                "ca",
                "-infile",
                request.toString(),
                "-outfile",
                signed.toString(),
                "-rfc",
                "-validity",
                "30",
                "-ext",
                "san=$names",
                "-keystore",
                ca.toString(),
            )
        if (startDate != null) issue += listOf("-startdate", startDate)
        keytool(*issue.toTypedArray())
        keytool("-importcert", "-noprompt", "-alias", "ca", "-file", caPem.toString(), "-keystore", store.toString())
        keytool(
            "-importcert",
            "-noprompt",
            "-alias",
            "server",
            "-file",
            signed.toString(),
            "-keystore",
            store.toString(),
        )
        return store
    }

    private fun keytool(vararg args: String) {
        val executable = File(System.getProperty("java.home"), "bin/keytool").path
        val process =
            ProcessBuilder(listOf(executable) + args + listOf("-storepass", PASSWORD, "-keypass", PASSWORD))
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor(KEYTOOL_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "keytool não terminou" }
        check(process.exitValue() == 0) { "keytool ${args.first()} falhou: $output" }
    }
}

/** Servidor HTTPS de teste em `127.0.0.1`, porta efêmera, com o certificado do [keystore]. */
internal class TestTlsServer(
    keystore: Path,
    handler: (HttpExchange, String) -> Unit,
) : AutoCloseable {
    private val server =
        HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            httpsConfigurator = HttpsConfigurator(TestPki.serverContext(keystore))
            createContext("/") { exchange -> exchange.use { handler(it, baseUrl) } }
            start()
        }

    val baseUrl: String get() = "https://127.0.0.1:${server.address.port}"

    override fun close() = server.stop(0)
}

internal fun HttpExchange.reply(
    status: Int,
    contentType: String,
    body: ByteArray,
) {
    responseHeaders.add("Content-Type", contentType)
    sendResponseHeaders(status, body.size.toLong())
    responseBody.use { it.write(body) }
}

/** O servidor que responde o que os testes de HTTPS pedem: versão, stream SSE, URL de download e PDF. */
internal fun zenyTlsServer(keystore: Path): TestTlsServer =
    TestTlsServer(keystore) { exchange, baseUrl ->
        val path = exchange.requestURI.path
        when {
            path == "/api/v1/meta/version" -> {
                exchange.reply(
                    200,
                    "application/json",
                    """{"apiVersion":"v1","application":"zeny-hotel-manager","version":"1.4.2"}""".toByteArray(),
                )
            }

            path == "/api/v1/stream" -> {
                exchange.reply(
                    200,
                    "text/event-stream",
                    (
                        "event: ready\nid: e-1\ndata: {}\n\n" +
                            "event: rooms\nid: e-2\n" +
                            "data: {\"type\":\"rooms.room-status\",\"id\":\"r-1\",\"version\":3}\n\n"
                    ).toByteArray(),
                )
            }

            path.endsWith("/download-url") -> {
                val url = "$baseUrl${path.removeSuffix("/download-url")}/content?token=abc"
                val body = """{"expiresAt":"2026-11-27T10:05:00Z","url":"$url"}"""
                exchange.reply(200, "application/json", body.toByteArray())
            }

            path.endsWith("/content") -> {
                exchange.reply(200, "application/pdf", PDF_BYTES)
            }

            else -> {
                exchange.reply(404, "text/plain", ByteArray(0))
            }
        }
    }

internal val PDF_BYTES: ByteArray = "%PDF-1.4\n%teste\n".toByteArray()
