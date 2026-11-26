package com.zeny.desktop.seed.data

import java.io.ByteArrayInputStream
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class GuestCareCatalogTest {
    private val spec = GuestCareCatalog.build()
    private val guests = listOf(spec.toAnonymize, spec.restricted)

    @Test
    fun cpfsAreFictitiousAndDistinctFromTheOtherCatalogs() {
        val data = DemoCatalog.build(LocalDate.of(2026, 11, 12))
        val others = data.guests.map { it.cpf } + data.duplicatePair.survivor.cpf
        assertTrue(guests.all { FictitiousDocuments.isValidCpf(it.cpf) })
        assertEquals(2, guests.map { it.cpf }.toSet().size)
        assertTrue(guests.none { it.cpf in others })
    }

    @Test
    fun namesAreMarkedAsFictitious() {
        assertTrue(guests.all { it.fullName.startsWith("Hóspede Fictício") })
    }

    @Test
    fun reasonAndPurposeAreTheFixedOnes() {
        assertEquals("guests.id-document-photo", spec.attachmentPurpose)
        assertEquals("Motivo fictício da demonstração: pendência em estadia anterior.", spec.restrictionReason)
    }

    @Test
    fun generatedPngDecodesAndIsSmall() {
        val bytes = GuestCareCatalog.idDocumentPng()
        assertTrue(bytes.size < 100 * 1024, "${bytes.size} bytes")
        assertNotNull(ImageIO.read(ByteArrayInputStream(bytes)))
    }
}
