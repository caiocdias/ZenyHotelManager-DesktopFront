package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistAnswersRejected
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.PhotoUpload
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse
import com.zeny.desktop.sdk.model.ChecklistItemDto.Type
import com.zeny.desktop.sdk.model.ChecklistVersionResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.Check as AnswerCheck
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.ItemType as AnswerType

/** O formulário de respostas: os tipos de item, as condições, a validação local, os erros do servidor e a foto. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por critério do formulário
class ChecklistAnswersStateTest {
    private val photos = FakePhotoPort()

    private fun TestScope.state(
        version: ChecklistVersionResponse,
        answers: List<ChecklistAnswerResponse> = emptyList(),
    ): ChecklistAnswersState =
        ChecklistAnswersState(version, answers, photos, backgroundScope, StandardTestDispatcher(testScheduler)).also {
            runCurrent()
        }

    private fun ChecklistAnswersState.visibleKeys(): List<String> = items.filter { it.visible }.map { it.key }

    private fun ChecklistAnswersState.answerOf(key: String): ChecklistAnswer? =
        answers().firstOrNull { it.itemKey == key }

    @Test
    fun everyItemTypeIsEditable() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("check", Type.CHECK),
                        item("qty", Type.QUANTITY, unit = "un"),
                        item("num", Type.NUMBER),
                        item("txt", Type.TEXT),
                        item("one", Type.SINGLE_CHOICE, options = listOf("a", "b")),
                        item("many", Type.MULTI_CHOICE, options = listOf("x", "y", "z")),
                    ),
                )

            state.setCheck("check", ChecklistCheck.NOT_APPLICABLE)
            state.setInput("qty", "2,5")
            state.setInput("num", "-1.25")
            state.setInput("txt", "  Cortina rasgada  ")
            state.setChoice("one", "b")
            state.setChoice("one", "fora")
            state.toggleChoice("many", "z")
            state.toggleChoice("many", "x")
            state.toggleChoice("many", "fora")

            assertEquals(
                listOf(
                    ChecklistAnswer("check", check = ChecklistCheck.NOT_APPLICABLE),
                    ChecklistAnswer("qty", quantity = BigDecimal("2.5")),
                    ChecklistAnswer("num", number = BigDecimal("-1.25")),
                    ChecklistAnswer("txt", text = "Cortina rasgada"),
                    ChecklistAnswer("one", choice = "b"),
                    ChecklistAnswer("many", choices = listOf("x", "z")),
                ),
                state.answers(),
            )
            state.toggleChoice("many", "z")
            state.setChoice("one", null)
            assertEquals(listOf("x"), state.answerOf("many")?.choices)
            assertNull(state.answerOf("one"))
        }

    @Test
    fun answersFromTheServerAreShown() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("check", Type.CHECK),
                        item("qty", Type.QUANTITY),
                        item("num", Type.NUMBER),
                        item("txt", Type.TEXT),
                        item("one", Type.SINGLE_CHOICE, options = listOf("a", "b")),
                        item("many", Type.MULTI_CHOICE, options = listOf("x", "y")),
                    ),
                    listOf(
                        answer(
                            "check",
                            AnswerType.CHECK,
                            check = AnswerCheck.OK,
                        ),
                        answer("qty", AnswerType.QUANTITY, quantity = 3.0, note = "Ver"),
                        answer("num", AnswerType.NUMBER, number = 4.5),
                        answer("txt", AnswerType.TEXT, text = "Ok"),
                        answer("one", AnswerType.SINGLE_CHOICE, choice = "a"),
                        answer("many", AnswerType.MULTI_CHOICE, choices = listOf("y")),
                    ),
                )

            assertEquals(ChecklistCheck.OK, state.item("check").check)
            assertEquals("3", state.item("qty").input)
            assertEquals("Ver", state.item("qty").note)
            assertEquals("4,5", state.item("num").input)
            assertEquals("Ok", state.item("txt").input)
            assertEquals("a", state.item("one").choice)
            assertEquals(listOf("y"), state.item("many").choices)
            assertEquals(emptySet(), state.changedKeys())
            assertEquals(6, state.answers().size)
        }

    @Test
    fun hiddenItemAnswersAreDroppedTransitively() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("a", Type.CHECK, required = true),
                        item(
                            "b",
                            Type.SINGLE_CHOICE,
                            required = true,
                            options = listOf("x", "y"),
                            visibleWhen =
                                "a" to "NOT_OK",
                        ),
                        item("c", Type.TEXT, required = true, visibleWhen = "b" to "x"),
                    ),
                )
            assertEquals(listOf("a"), state.visibleKeys())

            state.setCheck("a", ChecklistCheck.NOT_OK)
            state.setChoice("b", "x")
            state.setInput("c", "Mancha no carpete")
            state.setNote("b", "Observação de b")
            assertEquals(listOf("a", "b", "c"), state.visibleKeys())
            assertEquals(listOf("a", "b", "c"), state.answers().map { it.itemKey })

            state.setCheck("a", ChecklistCheck.OK)

            assertEquals(listOf("a"), state.visibleKeys())
            assertEquals(listOf(ChecklistAnswer("a", check = ChecklistCheck.OK)), state.answers())
            assertTrue(state.validate(), "item oculto foi exigido")
            assertNull(state.item("b").error)

            state.setCheck("a", ChecklistCheck.NOT_OK)

            assertEquals(listOf("a", "b"), state.visibleKeys())
            assertNull(state.item("b").choice, "a resposta de b voltou")
            assertEquals("", state.item("b").note, "a observação de b voltou")
            assertEquals("", state.item("c").input, "a resposta de c voltou")
            assertFalse(state.validate())
            assertEquals(ChecklistText.REQUIRED, state.item("b").error)
            assertNull(state.item("c").error, "item oculto marcado")
        }

    @Test
    fun aMultiChoiceConditionShowsTheItem() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("m", Type.MULTI_CHOICE, options = listOf("x", "y")),
                        item("d", Type.CHECK, visibleWhen = "m" to "y"),
                    ),
                )
            state.toggleChoice("m", "x")
            assertEquals(listOf("m"), state.visibleKeys())
            state.toggleChoice("m", "y")
            assertEquals(listOf("m", "d"), state.visibleKeys())
        }

    @Test
    fun numbersAreParsedOrRefusedInTheItem() =
        runTest {
            val state = state(versionOf(item("q", Type.QUANTITY), item("n", Type.NUMBER)))

            fun accepted(
                key: String,
                typed: String,
                expected: String,
            ) {
                state.setInput(key, typed)
                assertNull(state.item(key).error, "\"$typed\" recusado em $key")
                val answer = assertNotNull(state.answerOf(key), "\"$typed\" sem resposta em $key")
                assertEquals(BigDecimal(expected), answer.quantity ?: answer.number)
            }

            fun refused(
                key: String,
                typed: String,
            ) {
                state.setInput(key, typed)
                val message = if (key == "q") ChecklistText.QUANTITY_INVALID else ChecklistText.NUMBER_INVALID
                assertEquals(message, state.item(key).error, "\"$typed\" aceito em $key")
                assertNull(state.answerOf(key), "\"$typed\" foi às respostas")
            }

            for (key in listOf("q", "n")) {
                accepted(key, "4,5", "4.5")
                accepted(key, "4.5", "4.5")
                accepted(key, " 3 ", "3")
                refused(key, "1e3")
                refused(key, "1,23456")
                refused(key, "quatro")
                refused(key, "1.000,5")
            }
            accepted("n", "-2", "-2")
            refused("q", "-2")
            accepted("n", "1,2345", "1.2345")
            refused("q", "1,2345")
            accepted("q", "1,2340", "1.234")
            accepted("q", "999999", "999999")
            refused("q", "1000000")
            accepted("n", "-9999999999", "-9999999999")
            refused("n", "10000000000")

            state.setInput("q", "1e3")
            state.setInput("n", "")
            assertFalse(state.validate(), "número inválido passou na validação")
            assertEquals(ChecklistText.QUANTITY_INVALID, state.item("q").error)
            assertNull(state.item("n").error, "vazio e opcional foi marcado")
        }

    @Test
    fun requiredVisibleItemsAreCheckedBeforeCompleting() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("check", Type.CHECK, required = true),
                        item("txt", Type.TEXT, required = true),
                        item("many", Type.MULTI_CHOICE, required = true, options = listOf("x")),
                        item("photo", Type.PHOTO, required = true),
                        item("free", Type.NUMBER),
                    ),
                )
            state.setInput("txt", "   ")

            assertFalse(state.validate())

            for (key in listOf("check", "txt", "many", "photo")) {
                assertEquals(ChecklistText.REQUIRED, state.item(key).error, key)
            }
            assertNull(state.item("free").error)
            assertEquals(0, photos.pickCount + photos.uploads.size + photos.downloads.size, "validação foi à rede")

            state.setCheck("check", ChecklistCheck.OK)
            assertNull(state.item("check").error, "a marcação não limpou o erro")
        }

    @Test
    fun serverErrorsGoToTheirItems() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("a", Type.CHECK, required = true),
                        item("b", Type.QUANTITY),
                        item("hidden", Type.TEXT, visibleWhen = "a" to "NOT_OK"),
                    ),
                )

            state.showMissing(listOf("a", "desconhecido"))

            assertEquals(ChecklistText.REQUIRED, state.item("a").error)
            assertEquals(ChecklistText.MISSING_ELSEWHERE, state.message)

            state.showRejected(
                ChecklistAnswersRejected(
                    byItemKey = mapOf("b" to "Quantidade inválida.", "fantasma" to "Item não existe."),
                    general = listOf("Recusado."),
                ),
            )

            assertEquals("Quantidade inválida.", state.item("b").error)
            assertEquals("Recusado. Item não existe.", state.message)

            state.showMissing(listOf("hidden"))
            assertNull(state.item("hidden").error, "item oculto marcado")
            assertEquals(ChecklistText.MISSING_ELSEWHERE, state.message)

            assertTrue(state.validate().not())
            assertNull(state.message, "a validação local não limpou o aviso")
        }

    @Test
    fun photoIsCheckedSentOnceAndBlocksSaving() =
        runTest {
            val png = samplePng()
            photos.stored[PHOTO_ID] = png
            val state = state(versionOf(item("photo", Type.PHOTO, required = true)))

            photos.picks += PhotoPick.Refused(ChecklistText.PHOTO_NOT_IMAGE)
            state.choosePhoto("photo")
            runCurrent()
            assertEquals(ChecklistText.PHOTO_NOT_IMAGE, state.item("photo").error)
            assertTrue(photos.uploads.isEmpty(), "foto recusada foi à rede")
            assertFalse(state.uploading)

            val failing = CompletableDeferred<String>()
            photos.nextUpload = failing
            photos.picks += PhotoPick.Picked(PhotoUpload(png, "png"))
            state.choosePhoto("photo")
            runCurrent()

            assertTrue(state.uploading, "envio em voo sem uploading")
            assertTrue(state.item("photo").sending)
            assertFalse(state.validate(), "salvar com foto subindo")
            state.choosePhoto("photo")
            state.retryPhoto("photo")
            runCurrent()
            assertEquals(1, photos.uploads.size, "a foto subiu duas vezes")
            assertEquals(2, photos.pickCount, "abriu o seletor durante o envio")

            failing.completeExceptionally(ApiError.Network(IOException("rede caiu")))
            runCurrent()

            assertFalse(state.uploading)
            assertNotNull(state.item("photo").error)
            assertTrue(state.item("photo").canRetryPhoto)
            assertNull(state.answerOf("photo"))

            photos.nextUpload = CompletableDeferred(PHOTO_ID)
            state.retryPhoto("photo")
            runCurrent()

            assertEquals(2, photos.uploads.size)
            assertEquals(photos.uploads[0], photos.uploads[1], "a nova tentativa trocou a clientFileId")
            assertEquals(ChecklistAnswer("photo", photoFileId = PHOTO_ID), state.answerOf("photo"))
            assertFalse(state.item("photo").canRetryPhoto)
            assertNull(state.item("photo").error)
            assertEquals(listOf(PHOTO_ID), photos.downloads, "a foto mostrada não veio do download")
            assertNotNull(state.item("photo").image)
            assertTrue(state.validate())

            photos.nextUpload = CompletableDeferred(OTHER_PHOTO_ID)
            photos.stored[OTHER_PHOTO_ID] = png
            photos.picks += PhotoPick.Picked(PhotoUpload(png, "png"))
            state.choosePhoto("photo")
            runCurrent()
            assertEquals(3, photos.uploads.size)
            assertTrue(photos.uploads[2] != photos.uploads[0], "outra escolha reusou a clientFileId")
            assertEquals(OTHER_PHOTO_ID, state.answerOf("photo")?.photoFileId)

            state.removePhoto("photo")

            assertNull(state.answerOf("photo"))
            assertNull(state.item("photo").image)
            assertFalse(state.validate())
        }

    @Test
    fun aPhotoThatDoesNotDecodeShowsTheMessage() =
        runTest {
            photos.stored[PHOTO_ID] = byteArrayOf(1, 2, 3)
            val state =
                state(
                    versionOf(item("photo", Type.PHOTO)),
                    listOf(answer("photo", AnswerType.PHOTO, photoFileId = PHOTO_ID)),
                )
            runCurrent()

            assertNull(state.item("photo").image)
            assertEquals(ChecklistText.PHOTO_NOT_OPENED, state.item("photo").photoMessage)
            assertEquals(PHOTO_ID, state.answerOf("photo")?.photoFileId)
        }

    @Test
    fun photoMissingFromTheDeviceIsShownAndWarned() =
        runTest {
            val state =
                state(
                    versionOf(item("photo", Type.PHOTO, required = true), item("ok", Type.CHECK)),
                    listOf(answer("photo", AnswerType.PHOTO, photoMissing = true)),
                )

            val photo = state.item("photo")
            assertTrue(photo.photoMissing)
            assertEquals(ChecklistText.PHOTO_MISSING, photo.photoMessage)
            assertEquals(ChecklistText.PHOTO_MISSING_LOST_ON_SAVE, photo.warning)
            assertTrue(state.validate(), "a foto do aparelho não contou como respondida")
            assertNull(state.answerOf("photo"), "a resposta sem foto foi às respostas")
            assertEquals(emptySet(), state.changedKeys())
            assertTrue(photos.downloads.isEmpty())

            photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
            photos.stored[PHOTO_ID] = samplePng()
            state.choosePhoto("photo")
            runCurrent()

            assertFalse(photo.photoMissing)
            assertNull(photo.warning)
            assertEquals(setOf("photo"), state.changedKeys())
        }

    @Test
    fun noteShowsTheGuestDataWarningAndLimit() =
        runTest {
            val state = state(versionOf(item("a", Type.CHECK)))
            assertEquals(
                "Não escreva dado de hóspede (nome, documento, contato): a manutenção vê a ordem.",
                ChecklistText.NOTE_WARNING,
            )

            state.setNote("a", "x".repeat(600))
            assertEquals(500, state.item("a").note.length)

            state.setNote("a", "  Lâmpada queimada  ")
            assertNull(state.answerOf("a"), "observação sem resposta foi às respostas")
            state.setCheck("a", ChecklistCheck.NOT_OK)
            assertEquals("Lâmpada queimada", state.answerOf("a")?.note)
            state.setNote("a", "   ")
            assertNull(state.answerOf("a")?.note)
        }

    @Test
    fun answersReturnsOnlyVisibleAnsweredItems() =
        runTest {
            val state =
                state(
                    versionOf(
                        item("a", Type.CHECK),
                        item("b", Type.TEXT),
                        item("c", Type.QUANTITY),
                        item("d", Type.NUMBER, visibleWhen = "a" to "NOT_OK"),
                    ),
                    listOf(
                        answer("a", AnswerType.CHECK, check = AnswerCheck.OK),
                        answer("b", AnswerType.TEXT, text = "Antes"),
                        answer("d", AnswerType.NUMBER, number = 7.0),
                        answer(
                            "fora",
                            AnswerType.CHECK,
                            check = AnswerCheck.OK,
                        ),
                    ),
                )

            assertEquals(listOf("a", "b"), state.answers().map { it.itemKey })
            assertEquals(emptySet(), state.changedKeys())

            state.setInput("b", "Antes ")
            assertEquals(emptySet(), state.changedKeys(), "espaço nas pontas contou como mudança")
            state.setInput("b", "Depois")
            state.setInput("c", "1")
            state.setNote("a", "Nota")

            assertEquals(setOf("a", "b", "c"), state.changedKeys())
            state.setInput("c", "")
            state.setNote("a", "")
            assertEquals(setOf("b"), state.changedKeys())
        }

    @Test
    fun reloadKeepsTheChangedItems() =
        runTest {
            val version = versionOf(item("a", Type.CHECK), item("b", Type.TEXT))
            val state = state(version)
            state.setCheck("a", ChecklistCheck.NOT_OK)
            state.setInput("b", "Minha resposta")

            state.reload(
                version,
                listOf(
                    answer("a", AnswerType.CHECK, check = AnswerCheck.OK),
                    answer("b", AnswerType.TEXT, text = "Da outra sessão"),
                ),
                keep = setOf("b"),
            )

            assertEquals(ChecklistCheck.OK, state.item("a").check)
            assertEquals("Minha resposta", state.item("b").input)
            assertEquals(setOf("b"), state.changedKeys())
        }

    @Test
    fun toStringHasNoContent() =
        runTest {
            photos.stored[PHOTO_ID] = samplePng()
            val state =
                state(
                    versionOf(item("txt", Type.TEXT), item("photo", Type.PHOTO)),
                    listOf(
                        answer(
                            "txt",
                            AnswerType.TEXT,
                            text = "Maria Sentinela",
                            note = "Doc 123",
                        ),
                        answer("photo", AnswerType.PHOTO, photoFileId = PHOTO_ID),
                    ),
                )
            state.setNote("photo", "Nota secreta")

            for (text in listOf(state.toString()) + state.items.map { it.toString() }) {
                for (secret in listOf("Maria", "Doc 123", "Nota secreta", PHOTO_ID, "Rótulo")) {
                    assertFalse(secret in text, "\"$secret\" no toString: $text")
                }
            }
        }

    /** Fechar solta as imagens baixadas e as fotos à espera de "Tentar de novo". */
    @Test
    fun closeReleasesTheImagesAndThePendingPhotos() =
        runTest {
            val png = samplePng()
            photos.stored[PHOTO_ID] = png
            val state =
                state(
                    versionOf(item("shown", Type.PHOTO), item("failed", Type.PHOTO)),
                    listOf(answer("shown", AnswerType.PHOTO, photoFileId = PHOTO_ID)),
                )
            runCurrent()
            val failing = CompletableDeferred<String>()
            photos.nextUpload = failing
            photos.picks += PhotoPick.Picked(PhotoUpload(png, "png"))
            state.choosePhoto("failed")
            runCurrent()
            failing.completeExceptionally(ApiError.Network(IOException("rede caiu")))
            runCurrent()
            assertNotNull(state.item("shown").image)
            assertTrue(state.item("failed").canRetryPhoto)

            state.close()

            assertNull(state.item("shown").image, "a imagem ficou em memória")
            assertFalse(state.item("failed").canRetryPhoto, "a foto à espera ficou em memória")
        }

    /** "Salvar" confere só o formato: o obrigatório sem resposta não impede, o número inválido sim. */
    @Test
    fun savingChecksOnlyTheTypedValues() =
        runTest {
            val state = state(versionOf(item("check", Type.CHECK, required = true), item("qty", Type.QUANTITY)))

            assertTrue(state.validate(requireAnswers = false))
            assertNull(state.item("check").error)

            state.setInput("qty", "1e3")

            assertFalse(state.validate(requireAnswers = false))
            assertEquals(ChecklistText.QUANTITY_INVALID, state.item("qty").error)
            assertNull(state.item("check").error)
        }

    /** Reler com a mesma foto (depois de salvar) não a baixa de novo: a imagem mostrada continua. */
    @Test
    fun reloadKeepsTheShownPhotoWithoutDownloadingAgain() =
        runTest {
            photos.stored[PHOTO_ID] = samplePng()
            val version = versionOf(item("photo", Type.PHOTO), item("ok", Type.CHECK))
            val read = listOf(answer("photo", AnswerType.PHOTO, photoFileId = PHOTO_ID))
            val state = state(version, read)
            runCurrent()
            val image = state.item("photo").image
            assertNotNull(image)

            state.reload(version, read + answer("ok", AnswerType.CHECK, check = AnswerCheck.OK))
            runCurrent()

            assertEquals(listOf(PHOTO_ID), photos.downloads, "a mesma foto foi baixada de novo")
            assertTrue(image === state.item("photo").image, "a imagem mostrada se perdeu")

            photos.stored[OTHER_PHOTO_ID] = samplePng()
            state.reload(version, listOf(answer("photo", AnswerType.PHOTO, photoFileId = OTHER_PHOTO_ID)))
            runCurrent()
            assertEquals(listOf(PHOTO_ID, OTHER_PHOTO_ID), photos.downloads, "a foto nova não foi baixada")
        }

    /** A observação de um item sem resposta não teria como ir ao servidor: o item pede a resposta, sem ir à rede. */
    @Test
    fun aNoteWithoutAnAnswerIsMarkedInTheItem() =
        runTest {
            val state = state(versionOf(item("ok", Type.CHECK), item("free", Type.TEXT)))
            state.setNote("ok", "Lâmpada queimada")

            assertFalse(state.validate(), "a observação sem resposta passou")
            assertEquals("Responda o item para guardar a observação.", state.item("ok").error)
            assertFalse(state.validate(requireAnswers = false), "o Salvar perderia a observação")
            assertNull(state.item("free").error)
            assertEquals(0, photos.pickCount + photos.uploads.size + photos.downloads.size, "a validação foi à rede")

            state.setCheck("ok", ChecklistCheck.NOT_OK)

            assertTrue(state.validate())
            assertEquals(
                ChecklistAnswer("ok", check = ChecklistCheck.NOT_OK, note = "Lâmpada queimada"),
                state.answerOf("ok"),
            )
        }
}
