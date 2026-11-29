package com.zeny.desktop.app.folio

import io.nayuki.qrcodegen.QrCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** O QR do copia e cola: a matriz vem do texto exato e só existe quando o copia e cola aparece. */
@OptIn(ExperimentalCoroutinesApi::class)
class PixQrCodeTest {
    private fun TestScope.requested(source: FakeReceiptRequestSource): PixRequestState =
        PixRequestState(
            source,
            backgroundScope,
            FOLIO_ID.toString(),
            null,
            { ZoneId.of("America/Sao_Paulo") },
            {},
            {},
        ).also {
            it.amount = "150,00"
            it.confirm()
            runCurrent()
        }

    private fun modules(matrix: PixQrMatrix) = List(matrix.size) { y -> List(matrix.size) { x -> matrix[x, y] } }

    @Test
    fun matrixEncodesTheExactText() {
        val matrix = assertNotNull(pixQrMatrix(PIX_COPY_AND_PASTE))
        val expected = QrCode.encodeText(PIX_COPY_AND_PASTE, QrCode.Ecc.MEDIUM)

        assertEquals(expected.size, matrix.size)
        val expectedModules = List(expected.size) { y -> List(expected.size) { x -> expected.getModule(x, y) } }
        assertEquals(expectedModules, modules(matrix))
        assertNotEquals(modules(matrix), modules(assertNotNull(pixQrMatrix("${PIX_COPY_AND_PASTE}0"))))
    }

    @Test
    fun noQrWithoutCopyAndPaste() {
        assertNull(pixQrMatrix(null))
        assertNull(pixQrMatrix(""))
    }

    @Test
    fun noQrWhenHeld() =
        runTest {
            val heldSource = FakeReceiptRequestSource().apply { request = { _, _ -> receiptRequestOf(held = true) } }
            val held = requested(heldSource)
            assertNull(pixQrMatrix(held.copyAndPaste))

            val shown = requested(FakeReceiptRequestSource())
            assertNotNull(pixQrMatrix(shown.copyAndPaste))
        }

    @Test
    fun matrixToStringHidesTheText() {
        assertFalse(assertNotNull(pixQrMatrix(PIX_COPY_AND_PASTE)).toString().contains(PIX_COPY_AND_PASTE))
    }

    @Test
    fun tooLongTextGivesNoQr() {
        assertNull(pixQrMatrix("0".repeat(8000)))
    }
}
