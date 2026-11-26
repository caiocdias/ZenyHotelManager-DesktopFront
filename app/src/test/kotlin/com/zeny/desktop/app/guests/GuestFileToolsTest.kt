package com.zeny.desktop.app.guests

import com.zeny.desktop.app.guestFileTools
import com.zeny.desktop.design.pdf.FileDialogSaveChooser
import com.zeny.desktop.design.pdf.SaveLocationChooser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertSame

/** As peças de arquivo do perfil: o seletor da exportação tem título próprio e, sem outro, é o de salvar. */
@OptIn(ExperimentalCoroutinesApi::class)
class GuestFileToolsTest {
    @Test
    fun exportChooserHasItsOwnTitle() {
        val tools = guestFileTools(null)

        val export = assertIs<FileDialogSaveChooser>(tools.saveExport)
        assertEquals("Salvar os dados do titular", export.title)
        assertNotSame(tools.save, tools.saveExport)
        assertEquals("Salvar anexo", assertIs<FileDialogSaveChooser>(tools.save).title)
    }

    @Test
    fun exportChooserDefaultsToTheSaveChooser() {
        val save = SaveLocationChooser { null }
        val dispatcher = UnconfinedTestDispatcher()

        assertSame(save, GuestFileTools({ null }, save, dispatcher, dispatcher).saveExport)
    }
}
