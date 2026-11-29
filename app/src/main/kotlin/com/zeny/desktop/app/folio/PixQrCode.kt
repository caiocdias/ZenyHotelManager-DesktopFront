package com.zeny.desktop.app.folio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.nayuki.qrcodegen.QrCode

private const val QUIET_ZONE_MODULES = 4
private val QR_SIDE: Dp = 220.dp

/** Os módulos do QR Code: `size` por `size`, `true` é escuro. Só em memória; sem `toString` com o texto. */
class PixQrMatrix(
    val size: Int,
    private val dark: BooleanArray,
) {
    operator fun get(
        x: Int,
        y: Int,
    ): Boolean = dark[y * size + x]

    override fun toString(): String = "PixQrMatrix(size=$size)"
}

/** A matriz do QR do copia e cola; `null` sem copia e cola (não veio ou o pagamento está em conferência). */
fun pixQrMatrix(copyAndPaste: String?): PixQrMatrix? {
    if (copyAndPaste.isNullOrEmpty()) return null
    val code = QrCode.encodeText(copyAndPaste, QrCode.Ecc.MEDIUM)
    val dark = BooleanArray(code.size * code.size) { code.getModule(it % code.size, it / code.size) }
    return PixQrMatrix(code.size, dark)
}

/** O QR desenhado no `Canvas` a partir do texto, só em memória, com a zona branca de silêncio ao redor. */
@Composable
fun PixQrCode(
    copyAndPaste: String,
    modifier: Modifier = Modifier,
) {
    val matrix = remember(copyAndPaste) { pixQrMatrix(copyAndPaste) } ?: return
    Canvas(modifier.testTag("pix-qr").size(QR_SIDE).background(Color.White)) {
        val module = size.width / (matrix.size + 2 * QUIET_ZONE_MODULES)
        for (y in 0 until matrix.size) {
            for (x in 0 until matrix.size) {
                if (!matrix[x, y]) continue
                drawRect(
                    Color.Black,
                    Offset((x + QUIET_ZONE_MODULES) * module, (y + QUIET_ZONE_MODULES) * module),
                    Size(module, module),
                )
            }
        }
    }
}
