package com.zeny.desktop.seed.data

import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import javax.imageio.ImageIO

/** Um hóspede do cuidado com o cadastro: só dado fictício, achado pelo CPF. */
data class CareGuestSpec(
    val fullName: String,
    val cpf: String,
    val birthDate: LocalDate,
    val nationality: String,
)

/**
 * Os itens do cuidado com o cadastro (M5): o hóspede que a demo anonimiza e o da lista de restrição, com o motivo
 * da restrição e a finalidade do anexo do segundo.
 */
data class GuestCareSpec(
    val toAnonymize: CareGuestSpec,
    val restricted: CareGuestSpec,
    val restrictionReason: String,
    val attachmentPurpose: String,
)

/**
 * O catálogo do cuidado com o cadastro, fora do `DemoCatalog.kt` (os roteiros leem aquele arquivo por texto).
 * Nada aqui é dado real: nomes "Hóspede Fictício …", CPFs de [FictitiousDocuments] e uma imagem gerada em memória.
 */
@Suppress("MagicNumber") // catálogo é dado literal da demo: datas e medidas são o conteúdo
object GuestCareCatalog {
    const val ID_DOCUMENT_PURPOSE = "guests.id-document-photo"
    const val ATTACHMENT_EXTENSION = "png"

    fun build(): GuestCareSpec =
        GuestCareSpec(
            toAnonymize =
                CareGuestSpec(
                    fullName = "Hóspede Fictício Para Anonimizar",
                    cpf = FictitiousDocuments.cpf("202600301"),
                    birthDate = LocalDate.of(1988, 3, 21),
                    nationality = "BR",
                ),
            restricted =
                CareGuestSpec(
                    fullName = "Hóspede Fictício Restrito",
                    cpf = FictitiousDocuments.cpf("202600302"),
                    birthDate = LocalDate.of(1979, 9, 4),
                    nationality = "BR",
                ),
            restrictionReason = "Motivo fictício da demonstração: pendência em estadia anterior.",
            attachmentPurpose = ID_DOCUMENT_PURPOSE,
        )

    /** Um PNG pequeno: retângulo liso com o texto "DOCUMENTO FICTÍCIO"; sem foto nem documento real. */
    fun idDocumentPng(): ByteArray {
        val image = BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        try {
            graphics.color = Color(0xD9, 0xE2, 0xEC)
            graphics.fillRect(0, 0, image.width, image.height)
            graphics.color = Color(0x33, 0x44, 0x55)
            graphics.font = Font(Font.SANS_SERIF, Font.BOLD, 22)
            graphics.drawString("DOCUMENTO FICTÍCIO", 40, 105)
        } finally {
            graphics.dispose()
        }
        val out = ByteArrayOutputStream()
        check(ImageIO.write(image, "png", out)) { "sem escritor de PNG" }
        return out.toByteArray()
    }
}
