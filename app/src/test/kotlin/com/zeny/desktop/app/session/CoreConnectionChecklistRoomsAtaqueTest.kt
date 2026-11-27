package com.zeny.desktop.app.session

import com.sun.net.httpserver.HttpServer
import com.zeny.desktop.app.checklists.RoomChoice
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import kotlinx.coroutines.test.runTest
import java.net.InetSocketAddress
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

private const val ROOM_TYPE = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9b01"

private fun roomUuid(n: Int) = "0199d6b8-1f2e-7a3b-8c4d-" + n.toString().padStart(12, '0')

/** As UHs do histórico por UH pelo `CoreConnection` real: só as ativas, em ordem natural do número. */
class CoreConnectionChecklistRoomsAtaqueTest {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    private fun status(
        n: Int,
        number: String,
        active: Boolean = true,
    ) = """{"active":$active,"changedAt":"2026-11-12T10:00:00Z","housekeepingStatus":"CLEAN",
        "inspectionPending":false,"number":"$number","occupancy":"VACANT","readyForCheckIn":true,
        "roomId":"${roomUuid(n)}","roomTypeId":"$ROOM_TYPE","serviceFlag":"NONE","version":3}"""

    @Test
    fun roomsAreTheActiveOnesInNaturalNumberOrder() {
        val items = listOf(status(1, "10"), status(2, "9"), status(3, "101"), status(4, "1", active = false))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/v1/rooms/status") { exchange ->
            val body = """{"items":[${items.joinToString(",")}]}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            runTest {
                val url = checkNotNull(ServerUrl.parse("http://127.0.0.1:${server.address.port}"))
                CoreConnection(ZenyCore(url, MemorySettings())).use { connection ->
                    assertEquals(
                        listOf(
                            RoomChoice(roomUuid(2), "9"),
                            RoomChoice(roomUuid(1), "10"),
                            RoomChoice(roomUuid(3), "101"),
                        ),
                        connection.checklistsSource().rooms(),
                        "a inativa entrou ou a ordem não é a natural",
                    )
                }
            }
        } finally {
            server.stop(0)
        }
    }
}
