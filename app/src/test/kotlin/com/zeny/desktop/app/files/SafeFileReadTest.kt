package com.zeny.desktop.app.files

import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** A leitura segura compartilhada: o teto tem de caber num `ByteArray` com o byte a mais da leitura com teto. */
class SafeFileReadTest {
    @Test
    fun theLimitMustFitTheBoundedRead() {
        val path = Path.of("foto.png")
        for (limit in listOf(0L, -1L, Int.MAX_VALUE.toLong(), Long.MAX_VALUE)) {
            assertFailsWith<IllegalArgumentException>("teto $limit aceito") { readSafely(path, limit, setOf("png")) }
        }
    }
}
