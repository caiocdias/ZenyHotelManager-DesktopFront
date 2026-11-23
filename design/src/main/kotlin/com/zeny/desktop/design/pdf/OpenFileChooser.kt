package com.zeny.desktop.design.pdf

import java.awt.FileDialog
import java.awt.Frame
import java.io.FilenameFilter
import java.nio.file.Path

/** Escolhe um arquivo para abrir entre as [extensions] (minúsculas, sem ponto). `null` é cancelado. Roda na EDT. */
fun interface OpenFileChooser {
    fun choose(extensions: Set<String>): Path?
}

/**
 * Diálogo "Abrir" nativo (`FileDialog` em modo `LOAD`). O filtro vai pelo `FilenameFilter` e também pelo nome
 * pré-preenchido (`*.jpg;*.jpeg;*.png`), porque o Windows ignora o `FilenameFilter`; quem chama confere a extensão
 * do arquivo escolhido de novo.
 */
class FileDialogOpenChooser(
    private val parent: Frame?,
    val title: String,
) : OpenFileChooser {
    override fun choose(extensions: Set<String>): Path? {
        val pattern = openDialogPattern(extensions)
        val dialog = FileDialog(parent, title, FileDialog.LOAD)
        dialog.filenameFilter = FilenameFilter { _, name -> hasAllowedExtension(name, extensions) }
        dialog.file = pattern
        dialog.isVisible = true
        val result = openDialogResult(dialog.directory, dialog.file, pattern)
        dialog.dispose()
        return result
    }
}

/** O nome pré-preenchido que filtra no Windows: `*.jpg;*.jpeg;*.png`. */
fun openDialogPattern(extensions: Set<String>): String = extensions.joinToString(";") { "*.$it" }

/**
 * Mapeia o resultado do `FileDialog` como o [saveDialogResult]; o [pattern] pré-preenchido devolvido sem escolha
 * também é `null`.
 */
fun openDialogResult(
    directory: String?,
    file: String?,
    pattern: String,
): Path? = if (file == pattern) null else saveDialogResult(directory, file)

/** Verdadeiro se [fileName] tem nome e uma das [extensions], sem diferenciar maiúsculas. */
fun hasAllowedExtension(
    fileName: String,
    extensions: Set<String>,
): Boolean {
    val base = fileName.substringBeforeLast('.', "")
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return base.isNotEmpty() && extension in extensions
}
