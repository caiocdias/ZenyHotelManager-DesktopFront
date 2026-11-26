package com.zeny.desktop.seed.guestcare

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.data.CareGuestSpec
import com.zeny.desktop.seed.data.GuestCareCatalog
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private val REFUSED = ApiError.Problem(403, "FORBIDDEN", null, emptyList())

/**
 * Ataque ao `GuestCareSeeder`: a recusa de cada escrita, uma por vez, e o que a rodada seguinte faz; a imagem
 * gerada; e o que o `catch (Throwable)` da geração engole.
 */
class GuestCareSeederAtaqueTest {
    private val spec = GuestCareCatalog.build()
    private val fake = FakeGuestCareGateway()
    private val bytes = byteArrayOf(1, 2, 3)

    private fun seeder(
        gateway: GuestCareGateway,
        report: SeedReport = SeedReport(),
    ) = GuestCareSeeder(gateway, report) { bytes }

    @Test
    fun createGuestRefusedOnTheFirstGuestStopsBeforeAnythingElse() =
        runTest {
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun createGuest(spec: CareGuestSpec): String = throw REFUSED
                }
            assertFailsWith<ApiError.Problem> { seeder(gateway).seed(spec) }
            assertEquals(0, fake.restrictCalls)
            assertEquals(0, fake.attachCalls)
        }

    @Test
    fun createGuestRefusedOnTheSecondGuestLeavesTheFirstAndTheNextRunCreatesTheRest() =
        runTest {
            var creations = 0
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun createGuest(spec: CareGuestSpec): String =
                        if (++creations == 2) throw REFUSED else fake.createGuest(spec)
                }
            assertFailsWith<ApiError.Problem> { seeder(gateway).seed(spec) }
            assertEquals(setOf(spec.toAnonymize.cpf), fake.guests.keys)
            assertEquals(0, fake.restrictCalls)

            val report = SeedReport()
            seeder(fake, report).seed(spec)
            assertEquals(2, fake.guests.size)
            assertEquals(1, fake.restrictCalls)
            assertTrue("hóspede para anonimizar: já existia" in report.lines(), report.lines().toString())
            assertTrue("hóspede na lista de restrição: criado" in report.lines(), report.lines().toString())
        }

    @Test
    fun restrictRefusedRightAfterCreatingLeavesTheGuestUnrestrictedAndTheNextRunDoesNotRestrictIt() =
        runTest {
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun restrict(
                        guestId: String,
                        reason: String,
                    ): Unit = throw REFUSED
                }
            assertFailsWith<ApiError.Problem> { seeder(gateway).seed(spec) }
            assertTrue(spec.restricted.cpf in fake.guests, "o hóspede foi criado antes da recusa")
            assertEquals(0, fake.attachCalls, "sem restrição, o anexo não é enviado na mesma rodada")

            // Caracterização do que o roteiro documenta ("Recomeçar do zero"): o hóspede achado não é restringido.
            val report = SeedReport()
            seeder(fake, report).seed(spec)
            assertEquals(0, fake.restrictCalls)
            assertTrue(fake.restricted.isEmpty())
            assertTrue("hóspede na lista de restrição: já existia" in report.lines(), report.lines().toString())
            assertEquals(1, fake.attachCalls, "a rodada seguinte já anexa ao hóspede sem restrição")
        }

    @Test
    fun anyApiErrorFromTheListingWarnsWithTheFixedTextNeverGeneratesTheImageAndKeepsTheRest() =
        runTest {
            val errors =
                listOf(
                    REFUSED,
                    ApiError.Problem(422, "VALIDATION_FAILED", "DETALHE-MARCADO CPF 52998224725", emptyList()),
                    ApiError.Problem(500, null, "DETALHE-MARCADO", emptyList()),
                    ApiError.PreconditionFailed("DETALHE-MARCADO"),
                    ApiError.Unexpected(502),
                )
            errors.forEach { error ->
                val inner = FakeGuestCareGateway()
                val gateway =
                    object : GuestCareGateway by inner {
                        override suspend fun attachmentCount(guestId: String): Int = throw error
                    }
                var generated = 0
                val report = SeedReport()
                GuestCareSeeder(gateway, report) { generated++.let { bytes } }.seed(spec)
                assertEquals(
                    listOf("o anexo do hóspede restrito não foi conferido (sem permissão ou listagem recusada)."),
                    report.warnings(),
                    error.toString(),
                )
                assertTrue(report.lines().none { "DETALHE" in it || "52998224725" in it }, report.lines().toString())
                assertEquals(2, inner.guests.size)
                assertEquals(1, inner.restrictCalls)
                assertEquals(0, inner.attachCalls, "sem conferir a listagem, nada é enviado")
                assertEquals(0, generated, "sem conferir a listagem, a imagem nem é gerada")
                assertTrue(report.lines().none { it.startsWith("anexo de hóspede") }, report.lines().toString())
            }
        }

    @Test
    fun nonApiErrorFromTheListingIsNotSwallowedAsARefusal() =
        runTest {
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun attachmentCount(guestId: String): Int = throw java.io.IOException("rede")
                }
            assertFailsWith<java.io.IOException> { seeder(gateway).seed(spec) }
        }

    @Test
    fun listingRefusedOnTheFirstRunIsConferredAndSentOnTheNextOne() =
        runTest {
            var refuse = true
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun attachmentCount(guestId: String): Int =
                        if (refuse) throw REFUSED else fake.attachmentCount(guestId)
                }
            seeder(gateway).seed(spec)
            assertEquals(0, fake.attachCalls)
            refuse = false
            val report = SeedReport()
            seeder(gateway, report).seed(spec)
            assertEquals(1, fake.attachCalls)
            assertTrue("anexo de hóspede: criado" in report.lines(), report.lines().toString())
            assertTrue(report.warnings().isEmpty(), report.warnings().toString())
        }

    @Test
    fun anyApiErrorFromTheUploadWarnsWithTheFixedTextAndNeverTheDetail() =
        runTest {
            val errors =
                listOf(
                    ApiError.Problem(422, "VALIDATION_FAILED", "DETALHE-MARCADO CPF 52998224725", emptyList()),
                    ApiError.Problem(500, null, "DETALHE-MARCADO", emptyList()),
                    ApiError.PreconditionFailed("DETALHE-MARCADO"),
                    ApiError.Unexpected(502),
                )
            errors.forEach { error ->
                val gateway = FakeGuestCareGateway().also { it.attachFailure = error }
                val report = SeedReport()
                seeder(gateway, report).seed(spec)
                assertEquals(
                    listOf("o anexo do hóspede restrito não foi enviado (sem permissão ou envio recusado)."),
                    report.warnings(),
                )
                assertTrue(report.lines().none { "DETALHE" in it }, report.lines().toString())
            }
        }

    @Test
    fun uploadRefusedOnTheFirstRunIsSentOnTheNextOne() =
        runTest {
            fake.attachFailure = REFUSED
            seeder(fake).seed(spec)
            fake.attachFailure = null
            val report = SeedReport()
            seeder(fake, report).seed(spec)
            assertEquals(1, fake.attachments.getValue(fake.guests.getValue(spec.restricted.cpf)).size)
            assertTrue("anexo de hóspede: criado" in report.lines(), report.lines().toString())
            assertEquals(1, fake.restrictCalls)
        }

    @Test
    fun nonApiErrorFromTheUploadIsNotSwallowedAsARefusal() =
        runTest {
            val gateway =
                object : GuestCareGateway by fake {
                    override suspend fun attach(
                        guestId: String,
                        purpose: String,
                        extension: String,
                        bytes: ByteArray,
                    ): Unit = throw java.io.IOException("disco")
                }
            assertFailsWith<java.io.IOException> { seeder(gateway).seed(spec) }
        }

    @Test
    fun theUploadReceivesExactlyTheGeneratedBytesWithThePurposeAndExtension() =
        runTest {
            seeder(fake).seed(spec)
            assertContentEquals(bytes, fake.attachments.getValue(fake.guests.getValue(spec.restricted.cpf)).single())
            assertEquals("guests.id-document-photo", fake.lastPurpose)
            assertEquals("png", fake.lastExtension)
        }

    @Test
    fun attachmentAlreadyThereIsNeverGeneratedNorSentAgain() =
        runTest {
            seeder(fake).seed(spec)
            var generated = 0
            GuestCareSeeder(fake, SeedReport()) { generated++.let { bytes } }.seed(spec)
            assertEquals(0, generated, "a imagem não é gerada se o anexo já existe")
            assertEquals(1, fake.attachCalls)
        }

    // --- A geração da imagem ---

    @Test
    fun outOfMemoryDuringImageGenerationIsNotTurnedIntoAWarning() =
        runTest {
            assertFailsWith<OutOfMemoryError>("um erro fatal da JVM não pode virar aviso e seguir") {
                GuestCareSeeder(fake, SeedReport()) { throw OutOfMemoryError("heap") }.seed(spec)
            }
        }

    @Test
    fun stackOverflowDuringImageGenerationIsNotTurnedIntoAWarning() =
        runTest {
            assertFailsWith<StackOverflowError>("um erro fatal da JVM não pode virar aviso e seguir") {
                GuestCareSeeder(fake, SeedReport()) { throw StackOverflowError() }.seed(spec)
            }
        }

    @Test
    fun interruptionDuringImageGenerationIsNotTurnedIntoAWarning() =
        runTest {
            val report = SeedReport()
            val outcome =
                runCatching {
                    GuestCareSeeder(fake, report) { throw InterruptedException("parar") }.seed(spec)
                }
            assertTrue(
                outcome.isFailure && outcome.exceptionOrNull() is InterruptedException,
                "a interrupção foi engolida: avisos=${report.warnings()}",
            )
        }

    @Test
    fun awtDependencyErrorsStillBecomeAWarning() =
        runTest {
            val failures =
                listOf<Throwable>(
                    java.awt.HeadlessException("sem tela"),
                    NoClassDefFoundError("sun/awt/X11FontManager"),
                    UnsatisfiedLinkError("libfontmanager.so"),
                    ExceptionInInitializerError("fontes"),
                )
            failures.forEach { failure ->
                val gateway = FakeGuestCareGateway()
                val report = SeedReport()
                GuestCareSeeder(gateway, report) { throw failure }.seed(spec)
                assertEquals(1, report.warnings().size, failure.toString())
                assertEquals(0, gateway.attachCalls)
            }
        }

    @Test
    fun awtErrorSubclassBecomesAWarning() =
        runTest {
            class FontAwtError : java.awt.AWTError("sem fontes")
            val report = SeedReport()
            GuestCareSeeder(fake, report) { throw FontAwtError() }.seed(spec)
            assertEquals(listOf("o anexo do hóspede restrito não foi gerado nesta máquina."), report.warnings())
            assertEquals(0, fake.attachCalls)
        }

    @Test
    fun otherFatalVirtualMachineErrorsAreNotTurnedIntoAWarning() =
        runTest {
            assertFailsWith<InternalError>("um erro interno da JVM não pode virar aviso e seguir") {
                GuestCareSeeder(fake, SeedReport()) { throw InternalError("jvm") }.seed(spec)
            }
        }

    @Test
    fun generatedPngIsAValidSmallImageWithTheFictitiousTextDrawnAndNoMetadataChunks() {
        val png = GuestCareCatalog.idDocumentPng()
        assertContentEquals(
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            png.copyOfRange(0, 8),
        )
        assertTrue(png.size < 20 * 1024, "${png.size} bytes: deveria ser bem pequeno")
        val chunks = pngChunks(png)
        assertEquals("IHDR", chunks.first())
        assertEquals("IEND", chunks.last())
        val forbidden = setOf("tEXt", "zTXt", "iTXt", "tIME", "eXIf", "iCCP", "pHYs", "gAMA", "cHRM")
        assertTrue(chunks.none { it in forbidden }, "metadado no PNG: $chunks")
        val image = assertNotNull(ImageIO.read(ByteArrayInputStream(png)))
        assertEquals(320, image.width)
        assertEquals(200, image.height)
        val background = image.getRGB(2, 2)
        val inked = (0 until image.width).any { x -> (80 until 120).any { y -> image.getRGB(x, y) != background } }
        assertTrue(inked, "a imagem é só o retângulo liso: o texto não foi desenhado")
    }

    @Test
    fun generatedPngIsTheSameOnEveryCall() {
        assertContentEquals(GuestCareCatalog.idDocumentPng(), GuestCareCatalog.idDocumentPng())
    }

    private fun pngChunks(png: ByteArray): List<String> {
        val chunks = mutableListOf<String>()
        var pos = 8
        while (pos + 8 <= png.size) {
            val length =
                ((png[pos].toInt() and 0xFF) shl 24) or ((png[pos + 1].toInt() and 0xFF) shl 16) or
                    ((png[pos + 2].toInt() and 0xFF) shl 8) or (png[pos + 3].toInt() and 0xFF)
            chunks += png.copyOfRange(pos + 4, pos + 8).decodeToString()
            pos += 12 + length
        }
        return chunks
    }
}
