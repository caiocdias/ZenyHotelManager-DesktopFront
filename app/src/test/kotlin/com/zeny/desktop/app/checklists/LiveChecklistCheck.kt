package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.session.CoreConnection
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.ZenyCore
import com.zeny.desktop.core.config.LocalSettings
import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.facade.AttachmentIntent
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.ChecklistCompletion
import com.zeny.desktop.core.facade.ChecklistExecutionFilter
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.core.facade.Me
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.core.session.SessionState
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import de.quati.kotlin.util.Option
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

private const val TIMEOUT_MILLIS = 30_000L
private const val POLL_MILLIS = 50L
private const val TEMPLATE_NAME = "Vistoria da UH"
private const val BED = "bed"
private const val MINIBAR = "minibar"
private const val DAMAGE = "damage_note"
private const val PHOTO = "photo"
private const val PHOTO_SIDE = 16
private const val MAX_LIST_PAGES = 20
private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

/**
 * Verificação ao vivo da execução de checklists (E03), com a sessão real da Governanta (`ZENY_LIVE_HOUSEKEEPER_*`)
 * sobre o `CoreConnection` e os state holders reais da área (`ChecklistExecutionState`, `ChecklistListState`), numa
 * thread só, como na UI. A foto é um PNG gerado em memória, gravado num arquivo temporário do teste para o seletor
 * falso: a escolha passa pela `photoPortOf` real (leitura segura e assinatura), o envio e o download pelo servidor.
 *
 * 1. a avulsa do modelo "Vistoria da UH" (do seed), com todos os itens visíveis respondidos e a foto, conclui: a
 *    execução relida está `COMPLETED`, a foto é baixável e a concluída mostra a foto;
 * 2. a segunda conclusão pela fachada recebe `AlreadyCompleted`, e a lista "Concluídas" traz a execução uma vez;
 * 3. sem a foto obrigatória, "Concluir" marca o item localmente e não sai; a conclusão forçada pela fachada devolve
 *    `ItemsMissing` com `photo`; no fim, a execução é concluída com a foto (para não acumular `IN_PROGRESS`).
 *
 * Pulada sem o opt-in `ZENY_LIVE_HOUSEKEEPING=1`; com ele, a falta de credencial ou do modelo publicado **falha**
 * ("rode o seed"). Credenciais só do ambiente, nunca impressas; na saída, só ids e contagens. Comando, só num
 * subshell: `(set -a; . <arquivo>; set +a; ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests
 * '*LiveChecklistCheck' --rerun)`
 */
class LiveChecklistCheck {
    private class MemorySettings : LocalSettings {
        override var serverUrl: String? = null
        override var lastLogin: String? = null
        override val deviceId: String = UUID.randomUUID().toString()
    }

    /** A sessão da Governanta e os estados da área sobre ela, numa thread só. */
    private class Area(
        val source: ChecklistsSource,
        val ui: CoroutineDispatcher,
        val list: ChecklistListState,
        val execution: ChecklistExecutionState,
    )

    private val url: ServerUrl by lazy { ServerUrl.parse(env("ZENY_LIVE_URL")) ?: fail("ZENY_LIVE_URL inválida") }

    @BeforeTest
    fun requireOptIn() {
        assumeTrue(
            System.getenv("ZENY_LIVE_HOUSEKEEPING") == "1",
            "sem ZENY_LIVE_HOUSEKEEPING=1: verificação real pulada",
        )
    }

    @Test
    fun adHocExecutionIsAnsweredWithThePhotoAndCompleted() =
        withArea { area ->
            val id = startFromTheSeedTemplate(area)
            completingAtTheEnd(area, id) {
                val photo = completeWithThePhoto(area, id)
                println("LiveChecklistCheck: execução $id concluída com a foto ($photo)")
            }
        }

    /**
     * A concluída fica para consulta com a foto: o download pela fachada traz uma imagem e a tela mostra a foto. A
     * finalidade `checklists.photo` não é sensível (`ChecklistsFilePurposes.kt:30` do servidor), e o servidor emite a
     * URL direta ao armazenamento (`FilesController.downloadUrl`, `DownloadUrl.Direct`), não a `…/files/{id}/content`.
     */
    @Test
    fun completedExecutionPhotoDownloadsAndShows() =
        withArea { area ->
            val id = startFromTheSeedTemplate(area)
            completingAtTheEnd(area, id) {
                val photo = completeWithThePhoto(area, id)
                val bytes = runBlocking { area.source.downloadPhoto(photo) }
                assertTrue(bytes.startsWith(PNG_SIGNATURE) || bytes.startsWith(JPEG_SIGNATURE), "a foto não é imagem")
                awaitOn(area.ui) {
                    area.execution.form
                        ?.item(PHOTO)
                        ?.let { it.image != null || it.photoMessage != null } == true
                }
                assertNull(
                    runBlocking(area.ui) {
                        area.execution.form
                            ?.item(PHOTO)
                            ?.photoMessage
                    },
                    "a foto não abre",
                )
                println("LiveChecklistCheck: foto $photo da execução $id baixada (${bytes.size} bytes)")
            }
        }

    @Test
    fun secondCompletionIsAlreadyCompletedAndTheListShowsItOnce() =
        withArea { area ->
            val id = startFromTheSeedTemplate(area)
            completingAtTheEnd(area, id) {
                answerVisibleItems(area)
                choosePhoto(area)
                runBlocking(area.ui) { area.execution.complete() }
                awaitOn(area.ui) { !area.execution.busy }
                assertTrue(runBlocking(area.ui) { area.execution.completed }, "a primeira conclusão falhou")

                val again = runBlocking { area.source.complete(id) }
                assertEquals(ChecklistCompletion.AlreadyCompleted, again, "a segunda conclusão não foi recusada")

                runBlocking(area.ui) { area.list.select(ExecutionStatus.COMPLETED) }
                awaitOn(area.ui) { !area.list.loading }
                var pages = 1
                while (runBlocking(area.ui) { area.list.hasMore } && pages < MAX_LIST_PAGES) {
                    runBlocking(area.ui) { area.list.loadMore() }
                    awaitOn(area.ui) { !area.list.loading }
                    pages++
                }
                assertNull(runBlocking(area.ui) { area.list.error }, "a lista de concluídas falhou")
                val lines = runBlocking(area.ui) { area.list.lines }
                val mine = lines.count { it.execution.id.toString() == id }
                assertEquals(1, mine, "a lista de concluídas não traz a execução uma vez")
                println("LiveChecklistCheck: execução $id uma vez entre ${lines.size} concluídas ($pages páginas)")
            }
        }

    @Test
    fun missingPhotoIsMarkedLocallyAndRefusedByTheServer() =
        withArea { area ->
            val id = startFromTheSeedTemplate(area)
            completingAtTheEnd(area, id) {
                answerVisibleItems(area)
                runBlocking(area.ui) { area.execution.complete() }
                awaitOn(area.ui) { !area.execution.busy }
                assertEquals(
                    ChecklistText.REQUIRED,
                    runBlocking(area.ui) {
                        area.execution.form
                            ?.item(PHOTO)
                            ?.error
                    },
                    "o item da foto não foi marcado",
                )
                assertFalse(runBlocking(area.ui) { area.execution.completed }, "concluiu sem a foto obrigatória")

                runBlocking(area.ui) { area.execution.save() }
                awaitOn(area.ui) { !area.execution.busy }
                assertEquals(ChecklistText.SAVED, runBlocking(area.ui) { area.execution.message }, "não salvou")
                val forced = runBlocking { area.source.complete(id) }
                assertIs<ChecklistCompletion.ItemsMissing>(forced, "a conclusão forçada não foi recusada")
                assertEquals(listOf(PHOTO), forced.keys, "os obrigatórios do servidor não são só a foto")
                println("LiveChecklistCheck: execução $id sem foto recusada (${forced.keys.size} item)")

                choosePhoto(area)
                runBlocking(area.ui) { area.execution.complete() }
                awaitOn(area.ui) { !area.execution.busy }
                assertTrue(runBlocking(area.ui) { area.execution.completed }, "a conclusão com a foto falhou")
            }
        }

    /** Responde os itens visíveis, escolhe a foto e conclui pela tela; devolve o `fileId` da foto relida. */
    private fun completeWithThePhoto(
        area: Area,
        id: String,
    ): String {
        answerVisibleItems(area)
        choosePhoto(area)
        runBlocking(area.ui) { area.execution.complete() }
        awaitOn(area.ui) { !area.execution.busy }
        assertEquals(ChecklistText.COMPLETED, runBlocking(area.ui) { area.execution.message })
        assertTrue(runBlocking(area.ui) { area.execution.completed }, "a tela não terminou na concluída")
        assertFalse(runBlocking(area.ui) { area.execution.editable }, "a concluída seguiu editável")
        val reread = runBlocking { area.source.execution(id) }
        assertEquals(Status.COMPLETED, reread.detail.execution.status, "a execução relida não está concluída")
        assertFalse(reread.detail.answers.any { it.itemKey == DAMAGE }, "o item oculto foi respondido")
        val photo =
            reread.detail.answers
                .single { it.itemKey == PHOTO }
                .photoFileId
        return assertNotNull((photo as? Option.Some)?.value, "a resposta da foto não tem o arquivo").toString()
    }

    /** "Nova execução" → o modelo do seed → "Iniciar"; devolve o id da execução aberta, do usuário e editável. */
    private fun startFromTheSeedTemplate(area: Area): String {
        runBlocking(area.ui) { area.execution.newExecution() }
        awaitOn(area.ui) { !area.execution.templatesLoading }
        assertNull(runBlocking(area.ui) { area.execution.templatesError }, "a leitura dos modelos falhou")
        val index =
            runBlocking(area.ui) { area.execution.templates }.indexOfFirst { it.name == TEMPLATE_NAME }
        if (index < 0) fail("o modelo \"$TEMPLATE_NAME\" publicado não está no ambiente: rode o seed")
        runBlocking(area.ui) {
            area.execution.selectTemplate(index)
            area.execution.start()
        }
        awaitOn(area.ui) { !area.execution.busy }
        assertNull(runBlocking(area.ui) { area.execution.message }, "o início falhou: ${area.execution.message}")
        assertTrue(runBlocking(area.ui) { area.execution.editable }, "a avulsa iniciada não é editável")
        val form = checkNotNull(runBlocking(area.ui) { area.execution.form }) { "o início não abriu a execução" }
        val id =
            runBlocking { area.source.executions(filterInProgress(), null) }
                .items
                .firstOrNull()
                ?.id
                ?.toString() ?: fail("a execução iniciada não está em andamento")
        assertEquals(listOf(BED, MINIBAR, DAMAGE, PHOTO), runBlocking(area.ui) { form.items.map { it.key } })
        println("LiveChecklistCheck: avulsa $id iniciada do modelo do seed")
        return id
    }

    /** "Cama arrumada" OK (o "Descreva o dano" fica oculto) e "Itens do frigobar" 2. */
    private fun answerVisibleItems(area: Area) =
        runBlocking(area.ui) {
            val form = checkNotNull(area.execution.form)
            form.setCheck(BED, ChecklistCheck.OK)
            form.setInput(MINIBAR, "2")
            assertFalse(form.item(DAMAGE).visible, "o item condicional apareceu com a cama OK")
        }

    /** "Escolher foto" no item da foto; espera o envio terminar e a resposta ficar com o arquivo. */
    private fun choosePhoto(area: Area) {
        runBlocking(area.ui) { checkNotNull(area.execution.form).choosePhoto(PHOTO) }
        awaitOn(area.ui) { area.execution.form?.uploading == false }
        val item = runBlocking(area.ui) { checkNotNull(area.execution.form).item(PHOTO) }
        assertNull(runBlocking(area.ui) { item.error }, "a foto foi recusada: ${item.error}")
        assertNotNull(runBlocking(area.ui) { item.photoFileId }, "a foto não subiu")
    }

    /**
     * Roda [block] e, também quando ele falha, conclui a execução [id] se ela seguiu em andamento (com a foto, pela
     * fachada), para não acumular `IN_PROGRESS`; a falha da limpeza vai para os `suppressed`.
     */
    private fun completingAtTheEnd(
        area: Area,
        id: String,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (
            @Suppress("TooGenericExceptionCaught") failure: Throwable,
        ) {
            runCatching { completeLeftover(area, id) }.exceptionOrNull()?.let(failure::addSuppressed)
            throw failure
        }
        completeLeftover(area, id)
    }

    private fun completeLeftover(
        area: Area,
        id: String,
    ) = runBlocking {
        val current = area.source.execution(id)
        if (current.detail.execution.status == Status.COMPLETED) return@runBlocking
        val fileId = area.source.uploadPhoto(PhotoUpload(png(), "png"), AttachmentIntent().clientFileId)
        val answers =
            listOf(
                ChecklistAnswer(BED, check = ChecklistCheck.OK),
                ChecklistAnswer(PHOTO, photoFileId = fileId),
            )
        area.source.replaceAnswers(current, answers)
        val outcome = area.source.complete(id)
        check(outcome is ChecklistCompletion.Completed) { "a limpeza não concluiu a execução $id" }
        println("LiveChecklistCheck: execução $id concluída na limpeza")
    }

    private fun filterInProgress() = ChecklistExecutionFilter(ExecutionStatus.IN_PROGRESS, null)

    /** A sessão real da Governanta, os estados da área e a foto pelo seletor falso; fecha tudo no fim. */
    @Suppress("InjectDispatcher") // a verificação ao vivo monta a porta da foto à mão, sem injeção
    private fun withArea(block: (Area) -> Unit) {
        val core = ZenyCore(url, MemorySettings())
        val connection = CoreConnection(core)
        val photoFile = Files.createTempFile("live-checklist", ".png")
        try {
            Files.write(photoFile, png())
            runBlocking {
                connection.login(env("ZENY_LIVE_HOUSEKEEPER_LOGIN"), env("ZENY_LIVE_HOUSEKEEPER_PASSWORD"))
            }
            val me: Me = runBlocking { connection.me() }
            val source = connection.checklistsSource()
            withUi { ui, scope ->
                val photos = photoPortOf(source, { photoFile }, ui, Dispatchers.IO)
                val area =
                    runBlocking(ui) {
                        val user = SessionUser(me.userId, me.name)
                        val authors = AuthorNames(source, me.permissions, user)
                        val list = ChecklistListState(source, scope, me.permissions, authors)
                        val execution =
                            ChecklistExecutionState(source, scope, me.permissions, user, authors, photos, list::refresh)
                        Area(source, ui, list, execution)
                    }
                try {
                    block(area)
                } finally {
                    runBlocking(ui) {
                        area.execution.close()
                        area.list.close()
                    }
                }
            }
            assertIs<SessionState.Active>(connection.state.value, "a sessão da Governanta caiu")
        } finally {
            Files.deleteIfExists(photoFile)
            runCatching { runBlocking { connection.logout() } }
            connection.close()
        }
    }

    private fun withUi(block: (CoroutineDispatcher, CoroutineScope) -> Unit) =
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
            val scope = CoroutineScope(SupervisorJob() + ui)
            try {
                block(ui, scope)
            } finally {
                scope.cancel()
            }
        }

    private fun awaitOn(
        ui: CoroutineDispatcher,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(TIMEOUT_MILLIS) { while (!withContext(ui) { condition() }) delay(POLL_MILLIS) }
    }

    private fun env(name: String): String =
        System.getenv(name)?.takeIf { it.isNotEmpty() } ?: fail("defina $name para a verificação real")
}

/** Um PNG pequeno, gerado em memória. */
private fun png(): ByteArray {
    val image = BufferedImage(PHOTO_SIDE, PHOTO_SIDE, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until PHOTO_SIDE) for (y in 0 until PHOTO_SIDE) image.setRGB(x, y, (x * 16) shl 16 or (y * 16))
    return ByteArrayOutputStream().use { out ->
        check(ImageIO.write(image, "png", out)) { "sem codificador PNG" }
        out.toByteArray()
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
