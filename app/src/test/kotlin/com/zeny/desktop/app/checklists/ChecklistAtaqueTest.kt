package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.ChecklistExecutionVersion
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val ROOM =
    versionOf(
        item("ok", Type.CHECK, required = true),
        item("photo", Type.PHOTO, required = true),
    )

/** A foto só aparece com a marcação "Não OK": ocultá-la durante o envio. */
private val CONDITIONAL_PHOTO =
    versionOf(
        item("ok", Type.CHECK, required = true),
        item("damage", Type.PHOTO, visibleWhen = "ok" to "NOT_OK"),
    )

private const val EXECUTOR_REQUIRED_TEXT = "Só quem executa o checklist pode responder e concluir."

/** Ataques do testador de etapa (E03) às lacunas anotadas: a foto subindo, o assumir desconhecido e o `403`. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistAtaqueTest {
    private val source = FakeChecklistsSource()
    private val photos = FakePhotoPort()
    private var listChanges = 0

    private fun TestScope.execution(
        permissions: Set<String> = HOUSEKEEPER,
        user: SessionUser? = ME,
    ) = ChecklistExecutionState(
        source,
        backgroundScope,
        permissions,
        user,
        AuthorNames(source, permissions, user),
        photos,
        { listChanges++ },
        StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.opened(): ChecklistExecutionState {
        val version: ChecklistExecutionVersion = detail(execution(1, Status.IN_PROGRESS, executor = ME_ID), ROOM)
        source.put(version)
        val state = execution()
        state.open(executionId(1))
        runCurrent()
        assertTrue(state.editable, "a execução do usuário não abriu para responder")
        return state
    }

    private fun TestScope.answers(version: com.zeny.desktop.sdk.model.ChecklistVersionResponse) =
        ChecklistAnswersState(version, emptyList(), photos, backgroundScope, StandardTestDispatcher(testScheduler))
            .also { runCurrent() }

    @Test
    fun saveAndCompleteAreBlockedInTheExecutionWhileAPhotoUploads() =
        runTest {
            val state = opened()
            val form = checkNotNull(state.form)
            val upload = CompletableDeferred<String>()
            photos.nextUpload = upload
            photos.stored[PHOTO_ID] = samplePng()
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            form.setCheck("ok", ChecklistCheck.OK)
            form.choosePhoto("photo")
            runCurrent()

            assertTrue(form.uploading, "a foto não está subindo")
            assertFalse(state.canSave, "\"Salvar\"/\"Concluir\" habilitados com a foto subindo")
            state.save()
            state.complete()
            runCurrent()
            assertTrue(source.replaces.isEmpty(), "gravou com a foto subindo")
            assertTrue(source.completes.isEmpty(), "concluiu com a foto subindo")

            upload.complete(PHOTO_ID)
            runCurrent()
            assertTrue(state.canSave, "a foto enviada não liberou \"Salvar\"")
            state.complete()
            runCurrent()
            assertEquals(1, source.completes.size)
            assertTrue(state.completed)
        }

    @Test
    fun assumeWithUnknownResultWarnsAndRefreshesTheList() =
        runTest {
            source.put(detail(execution(1, Status.PENDING, executor = null), ROOM))
            source.assumeError = ApiError.Network(IOException("caiu"))
            val state = execution()

            state.assume(executionId(1))
            runCurrent()

            assertEquals(ChecklistText.ASSUME_UNCONFIRMED, state.message)
            assertNull(state.form, "abriu uma execução sem saber se assumiu")
            assertEquals(1, listChanges, "a lista não foi refeita")
            assertFalse(state.busy)
        }

    @Test
    fun executorRequiredOnSaveShowsTheCatalogMessage() =
        runTest {
            val state = opened()
            source.replaceErrors += ApiError.Problem(403, "CHECKLIST_EXECUTOR_REQUIRED", null, emptyList())
            checkNotNull(state.form).setCheck("ok", ChecklistCheck.OK)

            state.save()
            runCurrent()

            assertEquals(EXECUTOR_REQUIRED_TEXT, ErrorCatalog.message("CHECKLIST_EXECUTOR_REQUIRED"))
            assertEquals(EXECUTOR_REQUIRED_TEXT, state.message)
            assertFalse(state.busy)
            assertTrue(source.completes.isEmpty())
        }

    @Test
    fun executorRequiredOnCompleteShowsTheCatalogMessageAndDoesNotFinish() =
        runTest {
            val state = opened()
            val form = checkNotNull(state.form)
            photos.stored[PHOTO_ID] = samplePng()
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            form.setCheck("ok", ChecklistCheck.OK)
            form.choosePhoto("photo")
            runCurrent()
            state.save()
            runCurrent()
            source.completeError = ApiError.Problem(403, "CHECKLIST_EXECUTOR_REQUIRED", null, emptyList())

            state.complete()
            runCurrent()

            assertEquals(EXECUTOR_REQUIRED_TEXT, state.message)
            assertFalse(state.completed, "o 403 terminou como concluída")
            assertEquals(1, source.completes.size, "a conclusão recusada foi repetida")
        }

    @Test
    fun reloadDuringAnUploadStopsItAndKeepsTheChoiceForRetryWithTheSameClientFileId() =
        runTest {
            val form = answers(ROOM)
            photos.nextUpload = CompletableDeferred()
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            form.choosePhoto("photo")
            runCurrent()
            assertTrue(form.uploading)
            val first = photos.uploads.single()

            form.reload(ROOM, emptyList(), keep = setOf("photo"))
            runCurrent()

            assertFalse(form.uploading, "o envio interrompido deixou \"uploading\" preso")
            val item = form.item("photo")
            assertFalse(item.sending)
            assertTrue(item.canRetryPhoto, "a escolha não ficou para \"Tentar de novo\"")
            assertNull(item.photoFileId)

            photos.nextUpload = null
            photos.stored[PHOTO_ID] = samplePng()
            form.retryPhoto("photo")
            runCurrent()
            assertEquals(listOf(first, first), photos.uploads, "o reenvio não usou a mesma clientFileId")
            assertEquals(PHOTO_ID, form.item("photo").photoFileId)
            assertFalse(form.uploading)
        }

    @Test
    fun reloadDuringAnUploadWithoutKeepDoesNotLeaveUploadingStuck() =
        runTest {
            val form = answers(ROOM)
            val upload = CompletableDeferred<String>()
            photos.nextUpload = upload
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            form.choosePhoto("photo")
            runCurrent()

            form.reload(ROOM, emptyList())
            runCurrent()
            upload.complete(PHOTO_ID)
            runCurrent()

            assertFalse(form.uploading)
            assertFalse(form.item("photo").sending)
            assertNull(form.item("photo").photoFileId, "o envio interrompido voltou como resposta depois da releitura")
            assertTrue(form.validate(requireAnswers = false))
        }

    @Test
    fun photoItemHiddenDuringTheUploadDoesNotGetTheAnswerBack() =
        runTest {
            val form = answers(CONDITIONAL_PHOTO)
            form.setCheck("ok", ChecklistCheck.NOT_OK)
            val upload = CompletableDeferred<String>()
            photos.nextUpload = upload
            photos.stored[PHOTO_ID] = samplePng()
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            form.choosePhoto("damage")
            runCurrent()
            assertTrue(form.uploading)

            form.setCheck("ok", ChecklistCheck.OK)
            assertFalse(form.item("damage").visible)
            form.setCheck("ok", ChecklistCheck.NOT_OK)
            assertTrue(form.item("damage").visible, "o item não voltou com a condição")
            upload.complete(PHOTO_ID)
            runCurrent()

            assertNull(form.item("damage").photoFileId, "a foto do item ocultado voltou como resposta")
            assertNull(form.answers().firstOrNull { it.itemKey == "damage" }, "a resposta do item ocultado foi enviada")
            assertFalse(form.uploading, "o envio do item ocultado deixou \"uploading\" preso")
            assertFalse(form.item("damage").canRetryPhoto, "o item que voltou vazio oferece reenviar a foto antiga")
        }

    @Test
    fun hiddenPhotoItemIsNotRequiredWhileItsUploadIsInFlight() =
        runTest {
            val form = answers(CONDITIONAL_PHOTO)
            form.setCheck("ok", ChecklistCheck.NOT_OK)
            val upload = CompletableDeferred<String>()
            photos.nextUpload = upload
            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            form.choosePhoto("damage")
            runCurrent()
            form.setCheck("ok", ChecklistCheck.OK)

            assertFalse(form.validate(), "concluir com uma foto ainda subindo foi aceito")
            upload.complete(PHOTO_ID)
            runCurrent()
            assertTrue(form.validate(), "o item oculto foi exigido depois do envio")
            assertEquals(listOf("ok"), form.answers().map { it.itemKey })
            assertNotNull(form.answers().single().check)
        }
}
