package com.zeny.desktop.app.export

import com.zeny.desktop.design.export.FileExport
import com.zeny.desktop.design.pdf.FileDialogSaveChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import java.awt.EventQueue
import java.awt.Frame
import java.util.concurrent.Executor

/** O "Salvar como…" das exportações: o diálogo [title] na thread de UI e a escrita no pool de E/S. */
fun fileExport(
    window: Frame?,
    title: String,
): FileExport {
    @Suppress("InjectDispatcher") // a escrita vai para o pool de E/S, sem injeção nesta fábrica
    val io = Dispatchers.IO
    val awt = Executor { EventQueue.invokeLater(it) }.asCoroutineDispatcher()
    return FileExport(FileDialogSaveChooser(window, title), awt, io)
}
