package com.zeny.desktop.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ServerUrlTest {
    @Test
    fun acceptsAndNormalizes() {
        assertEquals("http://192.168.0.20:8088", ServerUrl.parse("http://192.168.0.20:8088/")?.value)
        assertEquals("https://demo.local", ServerUrl.parse(" https://demo.local ")?.value)
    }

    @Test
    fun rejectsInvalidInput() {
        listOf(
            null,
            "",
            "   ",
            "192.168.0.20:8088",
            "ftp://x",
            "http://",
            "http://h:8088?x=1",
            "http://h:8088#frag",
            "http://u:p@h:8088",
        ).forEach { assertNull(ServerUrl.parse(it), "deveria recusar: $it") }
    }

    private fun assertAccepted(raw: String) {
        assertNotNull(ServerUrl.parse(raw), "deveria aceitar: $raw")
        assertNull(ServerUrl.check(raw), "não deveria apontar problema: $raw")
    }

    private fun assertPlainHttpRefused(raw: String) {
        assertNotNull(ServerUrl.parse(raw), "parse segue estrutural: $raw")
        assertEquals(ServerUrlProblem.PLAIN_HTTP_OUTSIDE_LAN, ServerUrl.check(raw), raw)
    }

    private fun assertMalformed(raw: String?) = assertEquals(ServerUrlProblem.MALFORMED, ServerUrl.check(raw), "$raw")

    @Test
    fun privateHttpIsAccepted() {
        listOf(
            "http://192.168.0.10:8088",
            "http://localhost:8088",
            "http://LOCALHOST",
            "http://10.1.2.3",
            "http://recepcao.local:8088",
            "http://[::1]:8088",
        ).forEach(::assertAccepted)
    }

    @Test
    fun publicHttpIsRefusedAsPlainHttp() {
        listOf("http://hotel.exemplo.com", "http://8.8.8.8:8088", "http://servidor", "http://[::2]:8088")
            .forEach(::assertPlainHttpRefused)
    }

    @Test
    fun httpsStaysAccepted() {
        listOf(
            "https://hotel.exemplo.com",
            "https://hotel.exemplo.com:8443",
            "https://8.8.8.8",
        ).forEach(::assertAccepted)
    }

    @Test
    fun privateRangeBoundaries() {
        listOf("http://172.16.0.1", "http://172.31.255.255", "http://127.8.9.10:8088").forEach(::assertAccepted)
        listOf(
            "http://172.15.0.1",
            "http://172.32.0.1",
            "http://192.169.0.1",
            "http://11.0.0.1",
            "http://010.0.0.1",
        ).forEach(::assertPlainHttpRefused)
        listOf("http://192.168.0.256", "http://10.0.0").forEach(::assertMalformed)
    }

    @Test
    fun lookalikeHostsAreRefused() {
        listOf(
            "http://localhost.exemplo.com",
            "http://192.168.0.10.exemplo.com",
            "http://exemplo.local.com.br",
            "http://10.0.0.1.nip.io",
        ).forEach(::assertPlainHttpRefused)
        assertMalformed("http://.local")
        assertAccepted("http://RECEPCAO.LOCAL:8088")
    }

    @Test
    fun malformedIsReportedAsMalformed() {
        listOf(null, "", "ftp://x", "http://u:p@h:8088", "http://h:99999").forEach(::assertMalformed)
    }
}
