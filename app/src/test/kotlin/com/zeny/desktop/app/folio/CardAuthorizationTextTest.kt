package com.zeny.desktop.app.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val RELEASE_FAILED =
    "A liberação não foi enviada: o valor continua retido até o reenvio em Gestão › Pedidos ao provedor."

/** Os textos pt-BR das cauções integradas, valor por valor (a tabela do brief). */
class CardAuthorizationTextTest {
    private fun situation(status: String) = CardAuthorizationText.situation(cardAuthorizationOf(status = status))

    private fun guidance(
        status: String = "AUTHORIZED",
        requestStatus: String? = null,
        held: Boolean? = null,
        releaseStatus: String? = null,
    ) = CardAuthorizationText.guidance(
        cardAuthorizationOf(status = status, requestStatus = requestStatus, held = held, releaseStatus = releaseStatus),
    )

    @Test
    fun situationOfEachStatus() {
        assertEquals("Aguardando o terminal", situation("PENDING"))
        assertEquals("Autorizada", situation("AUTHORIZED"))
        assertEquals("Recusada", situation("DECLINED"))
        assertEquals("Vencida", situation("EXPIRED"))
        assertEquals("Capturada", situation("CAPTURED"))
        assertEquals("Liberada", situation("RELEASED"))
        assertEquals("Situação não reconhecida", situation("NOVA"))
    }

    @Test
    fun guidanceOfEachStatus() {
        assertEquals(emptyList(), guidance("PENDING"))
        assertEquals(listOf("Valor retido no cartão até a validade; capture ou libere."), guidance("AUTHORIZED"))
        assertEquals(listOf("O cartão recusou a caução; peça outra se quiser."), guidance("DECLINED"))
        assertEquals(listOf("A caução venceu sem captura."), guidance("EXPIRED"))
        assertEquals(listOf("O valor capturado entrou na conta; a sobra foi liberada."), guidance("CAPTURED"))
        assertEquals(listOf("Nada foi cobrado."), guidance("RELEASED"))
        assertEquals(listOf("Leia a conta de novo; se continuar, avise o suporte."), guidance("NOVA"))
    }

    @Test
    fun guidanceOfEachRequestStatusWhilePending() {
        assertEquals(
            listOf("Enviando ao terminal; o servidor repete o envio."),
            guidance("PENDING", requestStatus = "PENDING"),
        )
        assertEquals(listOf("Conclua no terminal."), guidance("PENDING", requestStatus = "SENT"))
        val failed = listOf("O envio ao terminal falhou; peça outra caução.")
        assertEquals(failed, guidance("PENDING", requestStatus = "FAILED"))
        assertEquals(failed, guidance("PENDING", requestStatus = "DISMISSED"))
        assertEquals(
            listOf("Envio ao terminal em situação não reconhecida."),
            guidance("PENDING", requestStatus = "NOVO"),
        )
        assertEquals(emptyList(), guidance("PENDING", requestStatus = null))
    }

    @Test
    fun requestStatusIsIgnoredOnceNotPending() {
        assertEquals(1, guidance("AUTHORIZED", requestStatus = "SENT").size)
    }

    @Test
    fun heldTrueAddsTheReconciliationNoticeAndFalseOrNullDoNot() {
        val notice = "Segura à espera da conciliação: não peça outra caução neste cartão."
        assertTrue(notice in guidance(held = true))
        assertEquals(1, guidance(held = false).size)
        assertEquals(1, guidance(held = null).size)
    }

    @Test
    fun guidanceOfEachReleaseStatusWhileAuthorized() {
        assertTrue("Liberação sendo enviada ao terminal." in guidance(releaseStatus = "PENDING"))
        assertTrue("Liberação enviada; aguardando a confirmação do provedor." in guidance(releaseStatus = "SENT"))
        assertTrue(RELEASE_FAILED in guidance(releaseStatus = "FAILED"))
        assertTrue(RELEASE_FAILED in guidance(releaseStatus = "DISMISSED"))
        assertTrue("Liberação em situação não reconhecida." in guidance(releaseStatus = "NOVA"))
        assertEquals(1, guidance(releaseStatus = null).size)
    }

    @Test
    fun releaseStatusIsIgnoredOnceNotAuthorized() {
        assertEquals(listOf("Nada foi cobrado."), guidance("RELEASED", releaseStatus = "SENT"))
    }

    @Test
    fun modeLabels() {
        assertEquals("Smart POS", CardAuthorizationText.mode("SMART_POS"))
        assertEquals("TEF", CardAuthorizationText.mode("TEF"))
        assertEquals("Outro terminal", CardAuthorizationText.mode("NOVO"))
    }

    @Test
    fun unknownValuesOfEveryEnumNeverThrow() {
        val item =
            cardAuthorizationOf(mode = "X", status = "Y", requestStatus = "Z", held = true, releaseStatus = "W")
        assertEquals("Situação não reconhecida", CardAuthorizationText.situation(item))
        assertTrue(CardAuthorizationText.guidance(item).isNotEmpty())
        assertEquals("Outro terminal", CardAuthorizationText.mode(item.mode))
    }

    @Test
    fun onlyPendingOrReleasingAuthorizationsKeepMoving() {
        assertTrue(CardAuthorizationText.isMoving(cardAuthorizationOf(status = "PENDING")))
        assertTrue(CardAuthorizationText.isMoving(cardAuthorizationOf(releaseStatus = "PENDING")))
        assertTrue(CardAuthorizationText.isMoving(cardAuthorizationOf(releaseStatus = "SENT")))
        listOf("FAILED", "DISMISSED", null).forEach {
            assertTrue(!CardAuthorizationText.isMoving(cardAuthorizationOf(releaseStatus = it)))
        }
        listOf("DECLINED", "EXPIRED", "CAPTURED", "RELEASED", "NOVA").forEach {
            assertTrue(!CardAuthorizationText.isMoving(cardAuthorizationOf(status = it, releaseStatus = "SENT")))
        }
    }

    @Test
    fun anAuthorizedRowWithACaptureInFlightStillMovesAndSaysSo() {
        val inFlight = cardAuthorizationOf(captureReceiptRequestId = CAPTURE_RECEIPT_ID)
        assertEquals(true, CardAuthorizationText.isMoving(inFlight))
        assertEquals(false, CardAuthorizationText.isMoving(cardAuthorizationOf()))
        assertEquals(
            listOf("Captura enviada; aguardando a confirmação do provedor."),
            CardAuthorizationText.guidance(inFlight),
        )
    }
}
