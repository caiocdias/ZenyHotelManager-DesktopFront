package com.zeny.desktop.app.guests

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.GuestVersion
import com.zeny.desktop.core.facade.GuestWriteResult
import kotlinx.coroutines.test.runTest
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ataque à fiação da porta de hóspedes sobre o `core`: os candidatos e a mesclagem chegam ao servidor como devem. */
class GuestCurationWiringAtaqueTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-ataque"
    }

    private class Seen(
        val method: String,
        val path: String,
        val query: String,
        val ifMatch: String?,
        val idempotencyKey: String?,
        val body: String,
    )

    private val seen = CopyOnWriteArrayList<Seen>()

    private fun withSource(block: suspend (GuestSource) -> Unit) =
        runTest {
            val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
            server.createContext("/") { exchange ->
                val body = exchange.requestBody.readBytes().decodeToString()
                val path = exchange.requestURI.rawPath
                seen +=
                    Seen(
                        exchange.requestMethod,
                        path,
                        exchange.requestURI.rawQuery.orEmpty(),
                        exchange.requestHeaders.getFirst("If-Match"),
                        exchange.requestHeaders.getFirst("Idempotency-Key"),
                        body,
                    )
                val bytes =
                    if (path.endsWith("/merge")) {
                        exchange.responseHeaders.add("ETag", "\"v2\"")
                        """{"id":"${SURVIVOR.id}","restricted":false}"""
                    } else {
                        """{"items":[],"nextCursor":"c-9"}"""
                    }.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            try {
                val url = "http://127.0.0.1:${server.address.port}"
                CoreConnection(ZenyCore(checkNotNull(ServerUrl.parse(url)), MemorySettings())).use { connection ->
                    block(assertNotNull(connection.guestSource()))
                }
            } finally {
                server.stop(0)
            }
        }

    @Test
    fun duplicateCandidatesGoToTheCandidatesEndpointWithTheCursorAndNoFilter() =
        withSource { source ->
            val first = source.duplicateCandidates(null)
            val next = source.duplicateCandidates("c-2")

            assertEquals("c-9", first.nextCursor)
            assertTrue(next.items.isEmpty())
            assertEquals(listOf("GET", "GET"), seen.map { it.method })
            assertTrue(seen.all { it.path == "/api/v1/guests/duplicate-candidates" }, seen.map { it.path }.toString())
            assertTrue("cursor" !in seen[0].query, seen[0].query)
            assertTrue("cursor=c-2" in seen[1].query.split("&"), seen[1].query)
            assertTrue(seen.none { "guestId" in it.query }, "a tela não filtra por hóspede")
        }

    @Test
    fun mergeGoesToTheSurvivorPathWithItsEtagAndAnExplicitEmptyTake() =
        withSource { source ->
            val result = source.mergeGuests(GuestVersion(SURVIVOR, "\"v1\""), ABSORBED.id.toString(), emptySet())

            assertIs<GuestWriteResult.Summary>(result)
            assertEquals("\"v2\"", result.etag)
            val merge = seen.single()
            assertEquals("POST", merge.method)
            assertEquals("/api/v1/guests/${SURVIVOR.id}/merge", merge.path)
            assertEquals("\"v1\"", merge.ifMatch)
            assertNull(merge.idempotencyKey)
            assertTrue("\"takeFromMerged\":[]" in merge.body.replace(" ", ""), merge.body)
            assertTrue(ABSORBED.id.toString() in merge.body, "o absorvido vai no corpo")
        }

    private companion object {
        val SURVIVOR = guest(fullName = "Sobrevivente Fictício")
        val ABSORBED = guest(fullName = "Absorvido Fictício")
    }
}
