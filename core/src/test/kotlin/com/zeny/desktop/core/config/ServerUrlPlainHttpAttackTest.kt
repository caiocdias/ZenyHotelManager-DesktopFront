package com.zeny.desktop.core.config

import io.ktor.http.Url
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataque da M7 E18: nenhum `http://` fora da rede local passa no [ServerUrl.check] nem no [ServerUrlResolver]. */
class ServerUrlPlainHttpAttackTest {
    private class FakeSettings(
        override var serverUrl: String? = null,
    ) : LocalSettings {
        override var lastLogin: String? = null
        override val deviceId: String = "00000000-0000-0000-0000-000000000000"
    }

    private val dir: Path = Files.createTempDirectory("zeny-e18-atk")

    private fun resolve(
        saved: String? = null,
        env: String? = null,
        dotEnv: String? = null,
    ): String {
        if (dotEnv != null) Files.write(dir.resolve(".env"), "ZENY_SERVER_URL=$dotEnv\n".toByteArray())
        return ServerUrlResolver(FakeSettings(saved), { if (it == "ZENY_SERVER_URL") env else null }, dir)
            .resolve()
            .value
    }

    private fun assertRefused(raw: String) = assertNotNull(ServerUrl.check(raw), "deveria recusar: <$raw>")

    private fun assertAccepted(raw: String) = assertNull(ServerUrl.check(raw), "deveria aceitar: <$raw>")

    @Test
    fun numericAlternativeIpv4FormsAreRefused() {
        listOf(
            "http://3232235530",
            "http://2130706433:8088",
            "http://0x7f.1",
            "http://0x7f000001",
            "http://0x7F.0x0.0x0.0x1",
            "http://127.1",
            "http://10.1",
            "http://192.168.1",
            "http://0177.0.0.1",
            "http://127.000.000.001",
            "http://192.168.00.1",
            "http://10.0.0.01",
            "http://0010.0.0.1",
            "http://1234.0.0.1",
            "http://10.0.0.1.",
            "http://-10.0.0.1",
            "http://+10.0.0.1",
        ).forEach(::assertRefused)
    }

    @Test
    fun ipv6OtherThanCompactLoopbackIsRefused() {
        listOf(
            "http://[::]",
            "http://[0:0:0:0:0:0:0:1]",
            "http://[::ffff:127.0.0.1]",
            "http://[::ffff:192.168.0.1]",
            "http://[::ffff:7f00:1]",
            "http://[fe80::1]",
            "http://[fd00::1]:8088",
            "http://[::1%25eth0]",
            "http://[2001:db8::1]",
        ).forEach(::assertRefused)
        assertAccepted("http://[::1]")
    }

    @Test
    fun lookalikeNamesCaseAndTrailingDotAreRefused() {
        listOf(
            "http://exemplo.com.",
            "http://localhost.",
            "http://localhost.localdomain",
            "http://localhost.exemplo.com.",
            "http://LOCALHOST.EXEMPLO.COM",
            "HTTP://hotel.exemplo.com",
            "Http://Hotel.Exemplo.Com:80",
            "http://local",
            "http://xlocal",
            "http://evil-local",
            "http://recepcao.localhost",
            "http://recepcao.local.",
            "http://a.local.evil.com",
            "http://10.0.0.1.local.evil.com",
            "http://127.0.0.1.exemplo.com",
            "http://192.168.0.10.exemplo.com.",
            "http://172.16.0.1.nip.io",
            "http://0.0.0.0",
            "http://255.255.255.255",
        ).forEach(::assertRefused)
    }

    @Test
    fun surroundingWhitespaceDoesNotHideAPublicHost() {
        listOf(" http://hotel.exemplo.com ", "\thttp://8.8.8.8\n", "\r\nhttp://exemplo.com.\r\n").forEach {
            assertEquals(ServerUrlProblem.PLAIN_HTTP_OUTSIDE_LAN, ServerUrl.check(it), "<$it>")
        }
        listOf("http://192.168.0.1 .exemplo.com", "http:// 192.168.0.1", "http://192.168.0.1\u0000.exemplo.com")
            .forEach { assertEquals(ServerUrlProblem.MALFORMED, ServerUrl.check(it), "<$it>") }
    }

    @Test
    fun privateRangeEdgesAreExact() {
        listOf(
            "http://10.0.0.0",
            "http://10.255.255.255",
            "http://127.0.0.0",
            "http://127.255.255.255",
            "http://172.16.0.0",
            "http://172.31.255.255:65535",
            "http://192.168.0.0",
            "http://192.168.255.255",
        ).forEach(::assertAccepted)
        listOf(
            "http://9.255.255.255",
            "http://11.0.0.0",
            "http://126.255.255.255",
            "http://128.0.0.0",
            "http://172.15.255.255",
            "http://172.32.0.0",
            "http://192.167.255.255",
            "http://192.169.0.0",
            "http://169.254.1.1",
            "http://100.64.0.1",
            "http://168.192.0.1",
        ).forEach(::assertRefused)
    }

    @Test
    fun acceptedHostIsTheHostTheHttpClientConnectsTo() {
        val accepted =
            listOf(
                "http://192.168.0.10:8088",
                "http://10.0.0.1/",
                "http://192.168.0.1/@exemplo.com",
                "http://recepcao.local:8088/x",
                "http://LOCALHOST:8088",
                "http://[::1]:8088",
            )
        accepted.forEach { raw ->
            assertAccepted(raw)
            val url = assertNotNull(ServerUrl.parse(raw))
            val ktorHost = Url(url.value).host.lowercase()
            val local =
                ktorHost == "localhost" || ktorHost == "::1" || ktorHost == "[::1]" ||
                    ktorHost.endsWith(".local") || Regex("""(10|127|192\.168)\.\d+\.\d+(\.\d+)?""").matches(ktorHost)
            assertTrue(local, "o cliente HTTP iria a <$ktorHost> para <$raw>")
        }
    }

    @Test
    fun resolverSkipsEveryPlainHttpPublicCandidate() {
        assertEquals("http://10.0.0.2:1", resolve(saved = "http://3232235530", env = "http://10.0.0.2:1"))
        assertEquals("http://10.0.0.3:1", resolve(env = " HTTP://Hotel.Exemplo.com ", dotEnv = "http://10.0.0.3:1"))
        assertEquals(
            "http://localhost:8088",
            resolve(saved = "http://192.168.0.10.exemplo.com", env = "http://127.1", dotEnv = "http://exemplo.com."),
        )
        assertEquals("https://hotel.exemplo.com", resolve(saved = "https://hotel.exemplo.com", env = "http://10.0.0.1"))
    }

    @Test
    fun resolverKeepsPrecedenceAmongPrivateCandidates() {
        assertEquals(
            "http://192.168.0.5:8088",
            resolve(saved = "http://192.168.0.5:8088/", env = "http://10.0.0.1", dotEnv = "http://10.0.0.2"),
        )
        assertEquals("http://recepcao.local", resolve(saved = "ftp://x", env = "  http://recepcao.local  "))
    }
}
