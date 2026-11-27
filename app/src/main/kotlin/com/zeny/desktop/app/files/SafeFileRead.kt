package com.zeny.desktop.app.files

import com.zeny.desktop.design.pdf.hasAllowedExtension
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/** Por que o arquivo escolhido foi recusado; quem chama escolhe o texto de pessoa. */
internal enum class Refusal { EXTENSION, UNREADABLE, TOO_LARGE, EMPTY }

/** O arquivo escolhido lido do disco, ou o porquê da recusa. Sem bytes no `toString`. */
internal sealed interface ChosenFile {
    class Read(
        val extension: String,
        val bytes: ByteArray,
    ) : ChosenFile {
        override fun toString(): String = "Read(${bytes.size} bytes)"
    }

    data class Refused(
        val reason: Refusal,
    ) : ChosenFile
}

/**
 * Confere e lê o arquivo escolhido (chame no despachante de E/S): a extensão entre as [extensions], só arquivo
 * regular (nem pasta, nem link, nem FIFO ou dispositivo), sem seguir link, e o tamanho pelo sistema de arquivos antes
 * de ler (até [maxBytes], nada vazio); a leitura tem o teto, caso o arquivo cresça no meio. A extensão vem minúscula.
 * O teto vai de 1 a `Int.MAX_VALUE - 1` (a leitura com teto pede um byte a mais num `ByteArray`).
 */
internal fun readSafely(
    path: Path,
    maxBytes: Long,
    extensions: Set<String>,
): ChosenFile {
    require(maxBytes in 1 until Int.MAX_VALUE) { "teto de leitura fora do intervalo" }
    val name = path.fileName?.toString().orEmpty()
    if (!hasAllowedExtension(name, extensions)) return ChosenFile.Refused(Refusal.EXTENSION)
    return try {
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        when {
            !attributes.isRegularFile -> ChosenFile.Refused(Refusal.UNREADABLE)
            attributes.size() > maxBytes -> ChosenFile.Refused(Refusal.TOO_LARGE)
            attributes.size() == 0L -> ChosenFile.Refused(Refusal.EMPTY)
            else -> readBounded(path, maxBytes, name.substringAfterLast('.').lowercase())
        }
    } catch (_: IOException) {
        ChosenFile.Refused(Refusal.UNREADABLE)
    } catch (_: SecurityException) {
        ChosenFile.Refused(Refusal.UNREADABLE)
    }
}

private fun readBounded(
    path: Path,
    maxBytes: Long,
    extension: String,
): ChosenFile {
    val bytes = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { it.readNBytes(maxBytes.toInt() + 1) }
    return when {
        bytes.size > maxBytes -> ChosenFile.Refused(Refusal.TOO_LARGE)
        bytes.isEmpty() -> ChosenFile.Refused(Refusal.EMPTY)
        else -> ChosenFile.Read(extension, bytes)
    }
}
