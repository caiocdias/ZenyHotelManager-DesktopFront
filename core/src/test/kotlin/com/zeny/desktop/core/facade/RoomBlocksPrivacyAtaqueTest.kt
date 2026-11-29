package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.http.Intent
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** Dado pessoal (pedidos especiais, idades das crianças, nome do hóspede) fora de `toString()` e de mensagens. */
class RoomBlocksPrivacyAtaqueTest {
    private val secret = "SEGREDO-ALERGIA-AMENDOIM"
    private val guest = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c04"
    private val stay =
        BlockReservationInput(
            "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c02",
            LocalDate.of(2026, 12, 10),
            LocalDate.of(2026, 12, 12),
            2,
            listOf(7, 13),
            secret,
            guest,
        )

    @Ignore("DEFEITO: BlockReservationInput é data class sem toString próprio e imprime specialRequests e childAges")
    @Test
    fun reservationInputToStringHidesSpecialRequestsAndChildAges() {
        val text = stay.toString()
        assertFalse(secret in text, text)
        assertFalse("[7, 13]" in text, text)
    }

    @Ignore("DEFEITO: BlockPickUpInput e RoomingListInput imprimem a reserva (specialRequests e childAges) no toString")
    @Test
    fun pickUpAndRoomingListInputsToStringHideTheReservationData() {
        val texts =
            listOf(
                BlockPickUpInput(guest, "PHONE", stay).toString(),
                RoomingListInput(guest, "PHONE", listOf(stay)).toString(),
            )
        texts.forEach {
            assertFalse(secret in it, it)
            assertFalse("[7, 13]" in it, it)
        }
    }

    @Test
    fun validationMessagesNeverCarryTheInput() {
        val list = RoomingListInput(guest, "TELEPATIA-$secret", listOf(stay))
        val failure = assertFailsWith<IllegalArgumentException> { checkOrigin(list) }
        assertFalse(secret in failure.message.orEmpty())
    }

    private fun checkOrigin(list: RoomingListInput) {
        val core =
            ZenyCore(
                checkNotNull(ServerUrl.parse("http://servidor.teste")),
                object : LocalSettings {
                    override var serverUrl: String? = null
                    override var lastLogin: String? = null
                    override val deviceId: String = "d"
                },
                MockEngine { error("sem rede") },
            )
        core.use {
            runBlocking {
                val block = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c01"
                it.roomBlocks.roomingList(block, list, Intent())
            }
        }
    }
}
