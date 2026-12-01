package com.zeny.desktop.core.facade

import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.http.Intent
import com.zeny.desktop.core.json
import com.zeny.desktop.core.types.Money
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.test.runTest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

private const val ATTACK_FOLIO = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f11"
private const val ATTACK_REQUEST = "0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9f12"

/** Ataques do testador à validação local do reporte: 13 dígitos misturados com letras e dígitos fora do ASCII. */
class ReceiptRequestsFacadeTefAttackTest {
    private val sent = AtomicInteger()

    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = "dispositivo-teste"
    }

    private fun core(): ZenyCore =
        ZenyCore(
            checkNotNull(ServerUrl.parse("http://servidor.teste")),
            MemorySettings(),
            MockEngine {
                sent.incrementAndGet()
                json("""{"outcome":"RECORDED"}""")
            },
        )

    private fun approved(
        nsu: String = "123456",
        authorizationCode: String = "AB12CD",
        last4: String = "4242",
    ) = CardResultInput("TEF_01", true, Money.parse("150.00"), nsu, authorizationCode, "VISA", last4, "SIMULADOR")

    @Test
    fun thirteenDigitsMixedWithLettersAreRefusedBeforeTheNetworkWithoutTheValueInTheMessage() =
        runTest {
            core().use { core ->
                listOf(
                    approved(nsu = "AB1234567890123"),
                    approved(nsu = "A123456B7890123"),
                    approved(authorizationCode = "Z1234567890123"),
                    approved(last4 = "４２４２"),
                    approved(nsu = "１２３４５６"),
                ).forEach { input ->
                    val failure =
                        assertFailsWith<LocalValidationException> {
                            core.receiptRequests.reportCardResult(ATTACK_FOLIO, ATTACK_REQUEST, input, Intent())
                        }
                    listOf(input.nsu, input.authorizationCode, input.last4).forEach { value ->
                        assertFalse(failure.message.orEmpty().contains(value.orEmpty()), "valor na mensagem")
                    }
                }
                assertEquals(0, sent.get())

                core.receiptRequests.reportCardResult(
                    ATTACK_FOLIO,
                    ATTACK_REQUEST,
                    approved(nsu = "ZZZZZZZZ123456789012"),
                    Intent(),
                )
            }
            assertEquals(1, sent.get(), "20 caracteres com 12 dígitos valem")
        }
}
