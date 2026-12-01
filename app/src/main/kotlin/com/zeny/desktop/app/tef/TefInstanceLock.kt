package com.zeny.desktop.app.tef

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * A trava exclusiva do TEF nesta estação (`<dir>/tef.lock`, com `dir` = `~/.zeny-desktop` em produção), mantida
 * enquanto o app vive: com outra instância do app aberta no mesmo usuário, esta fica sem TEF e sem recuperação.
 */
class TefInstanceLock private constructor(
    private val channel: FileChannel,
    private val lock: FileLock,
) : AutoCloseable {
    override fun close() {
        if (channel.isOpen) {
            lock.release()
            channel.close()
        }
    }

    companion object {
        /** A trava, ou `null` se outra instância a tem (ou se o arquivo não abre). */
        fun acquire(dir: Path): TefInstanceLock? {
            val channel = open(dir) ?: return null
            val lock = tryLock(channel)
            if (lock == null) channel.close()
            return lock?.let { TefInstanceLock(channel, it) }
        }

        private fun open(dir: Path): FileChannel? =
            try {
                Files.createDirectories(dir)
                FileChannel.open(dir.resolve("tef.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            } catch (
                @Suppress("SwallowedException") e: IOException,
            ) {
                null
            }

        // Outra instância em outro processo: `tryLock` devolve null; na mesma JVM, lança a sobreposição.
        private fun tryLock(channel: FileChannel): FileLock? =
            try {
                channel.tryLock()
            } catch (
                @Suppress("SwallowedException") e: OverlappingFileLockException,
            ) {
                null
            } catch (
                @Suppress("SwallowedException") e: IOException,
            ) {
                null
            }
    }
}
