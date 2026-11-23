package com.zeny.desktop.design.pdf

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** As partes puras do seletor de abrir: o resultado do diálogo, o filtro e o padrão para o Windows. */
class OpenFileChooserTest {
    private val photos = linkedSetOf("jpg", "jpeg", "png")
    private val photoPattern = "*.jpg;*.jpeg;*.png"

    @Test
    fun openDialogResultMapsLikeTheSaveDialog() {
        assertNull(openDialogResult(null, null, photoPattern))
        assertNull(openDialogResult("/tmp", null, photoPattern), "cancelado")
        assertNull(openDialogResult("/tmp", "", photoPattern))
        assertEquals(Path.of("/tmp", "foto.jpg"), openDialogResult("/tmp", "foto.jpg", photoPattern))
        assertEquals(Path.of("foto.jpg"), openDialogResult(null, "foto.jpg", photoPattern))
        assertNull(openDialogResult("/tmp", "a\u0000b.jpg", photoPattern), "caminho inválido")
    }

    @Test
    fun openDialogResultIgnoresTheUntouchedPattern() {
        assertNull(openDialogResult("/tmp", photoPattern, photoPattern), "o padrão pré-preenchido não é um arquivo")
    }

    @Test
    fun patternListsTheExtensionsForWindows() {
        assertEquals(photoPattern, openDialogPattern(photos))
        assertEquals("*.pdf", openDialogPattern(setOf("pdf")))
    }

    @Test
    fun extensionPredicateIgnoresCaseAndNeedsAName() {
        assertTrue(hasAllowedExtension("foto.jpg", photos))
        assertTrue(hasAllowedExtension("FOTO.JPEG", photos))
        assertTrue(hasAllowedExtension("scan.final.Png", photos))
        assertFalse(hasAllowedExtension("documento.pdf", photos))
        assertFalse(hasAllowedExtension("foto.jpg.exe", photos))
        assertFalse(hasAllowedExtension("jpg", photos), "sem ponto não há extensão")
        assertFalse(hasAllowedExtension(".png", photos), "só a extensão, sem nome")
        assertFalse(hasAllowedExtension("foto.", photos))
        assertTrue(hasAllowedExtension("contrato.PDF", setOf("pdf")))
    }

    @Test
    fun fileDialogOpenChooserKeepsTheTitle() {
        assertEquals("Enviar arquivo", FileDialogOpenChooser(null, "Enviar arquivo").title)
    }

    @Test
    fun saveChooserTitleDefaultsToTheRegistrationCard() {
        assertEquals("Salvar ficha de registro", FileDialogSaveChooser(null).title)
        assertEquals("Salvar anexo", FileDialogSaveChooser(null, "Salvar anexo").title)
    }
}
