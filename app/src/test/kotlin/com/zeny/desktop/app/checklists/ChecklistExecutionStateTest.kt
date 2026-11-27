package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.guests.samplePng
import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.userNamesOf
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.ErrorCatalog
import com.zeny.desktop.core.facade.ChecklistAnswer
import com.zeny.desktop.core.facade.ChecklistCheck
import com.zeny.desktop.core.facade.ChecklistCompletion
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
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.Check as AnswerCheck
import com.zeny.desktop.sdk.model.ChecklistAnswerResponse.ItemType as AnswerType

/** O modelo dos testes: a marcação obrigatória, a foto obrigatória e um texto livre. */
private val INSPECTION =
    versionOf(
        item("ok", Type.CHECK, required = true),
        item("photo", Type.PHOTO, required = true),
        item("note", Type.TEXT),
    )

/** A execução aberta: iniciar, assumir, responder, salvar com `If-Match`, concluir uma vez e consultar. */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LargeClass") // um teste por critério da execução
class ChecklistExecutionStateTest {
    private val source = FakeChecklistsSource()
    private val photos = FakePhotoPort()
    private var listChanges = 0

    private fun TestScope.state(
        permissions: Set<String> = HOUSEKEEPER,
        user: SessionUser? = ME,
    ): ChecklistExecutionState =
        ChecklistExecutionState(
            source,
            backgroundScope,
            permissions,
            user,
            AuthorNames(source, permissions, user),
            photos,
            { listChanges++ },
            StandardTestDispatcher(testScheduler),
        )

    /** A execução em andamento do usuário, na lista e na leitura. */
    private fun inProgress(
        n: Int = 1,
        executor: String? = ME_ID,
        status: Status = Status.IN_PROGRESS,
        answers: List<com.zeny.desktop.sdk.model.ChecklistAnswerResponse> = emptyList(),
        etag: String = "\"1\"",
    ): ChecklistExecutionVersion =
        detail(execution(n, status, executor = executor), INSPECTION, answers, etag).also(source::put)

    private fun TestScope.opened(
        version: ChecklistExecutionVersion = inProgress(),
        state: ChecklistExecutionState = state(),
    ): ChecklistExecutionState {
        state.open(
            version.detail.execution.id
                .toString(),
        )
        runCurrent()
        return state
    }

    private fun ChecklistExecutionState.item(key: String) = checkNotNull(form).item(key)

    /** Responde a marcação e a foto (enviada pela porta), deixando a execução pronta para concluir. */
    private fun TestScope.answerAll(state: ChecklistExecutionState) {
        val form = checkNotNull(state.form)
        photos.stored[PHOTO_ID] = samplePng()
        photos.picks += PhotoPick.Picked(PhotoUpload(samplePng(), "png"))
        form.setCheck("ok", ChecklistCheck.OK)
        form.choosePhoto("photo")
        runCurrent()
    }

    @Test
    fun startAvulsoFromAPublishedTemplate() =
        runTest {
            source.templates += listOf(template(1, "Vistoria da UH"), template(2, "Rascunho", published = null))
            val started = detail(execution(1), INSPECTION)
            source.started = started
            val state = state()

            state.newExecution()
            runCurrent()

            assertTrue(state.choosing)
            assertEquals(listOf("Vistoria da UH"), state.templates.map { it.name }, "só os modelos publicados")
            state.selectTemplate(0)
            state.start()
            runCurrent()

            assertFalse(state.choosing)
            assertEquals(listOf(templateId(1)), source.starts)
            assertNotNull(state.form, "o início não abriu a execução")
            assertTrue(state.editable)
            assertEquals("Executor: Ana Souza", state.executor)
            assertEquals(1, listChanges)

            answerAll(state)
            assertTrue(state.canSave)
            state.complete()
            runCurrent()

            assertEquals(1, source.replaces.size, "as respostas não foram gravadas antes de concluir")
            assertEquals(
                listOf(
                    ChecklistAnswer("ok", check = ChecklistCheck.OK),
                    ChecklistAnswer("photo", photoFileId = PHOTO_ID),
                ),
                source.replaces.single().second,
            )
            assertEquals(listOf(executionId(1)), source.completes)
            assertTrue(state.completed)
            assertFalse(state.editable, "a concluída continua editável")
            assertEquals("Concluída", state.situation)
            assertEquals(ChecklistText.COMPLETED, state.message)
            assertNotNull(state.item("photo").image, "a concluída não mostra a foto")
            assertEquals(2, listChanges)
        }

    @Test
    fun newExecutionNeedsTheTemplatesRead() =
        runTest {
            val state = state(HOUSEKEEPER - TEMPLATES_READ)

            state.newExecution()
            runCurrent()

            assertFalse(state.choosing)
            assertEquals(0, source.templateCalls)
        }

    @Test
    fun unknownStartResultWarnsAndRefreshes() =
        runTest {
            source.templates += template(1, "Vistoria da UH")
            source.startError = ApiError.Network(IOException("caiu"))
            val state = state()
            state.newExecution()
            runCurrent()
            state.selectTemplate(0)

            state.start()
            runCurrent()

            assertEquals(ChecklistText.START_UNCONFIRMED, state.message)
            assertEquals(1, source.starts.size, "o início sem chave foi repetido")
            assertNull(state.form)
            assertEquals(1, listChanges, "a lista não foi refeita")

            source.startError = ApiError.Problem(422, "CHECKLIST_TEMPLATE_NOT_PUBLISHED", null, emptyList())
            state.newExecution()
            runCurrent()
            state.selectTemplate(0)
            state.start()
            runCurrent()
            assertEquals("O modelo de checklist ainda não foi publicado.", state.message)
            assertEquals(1, listChanges, "a recusa definitiva refez a lista")
        }

    @Test
    fun routineTakenByAnotherShowsTheMessage() =
        runTest {
            val pending = detail(execution(1, Status.PENDING, executor = null), null).also(source::put)
            source.assumeError = ApiError.Problem(409, "CHECKLIST_EXECUTION_ALREADY_STARTED", null, emptyList())
            val state = state()

            state.assume(
                pending.detail.execution.id
                    .toString(),
            )
            runCurrent()

            assertEquals(ChecklistText.TAKEN, state.message)
            assertNull(state.form)
            assertEquals(1, listChanges, "a lista não foi refeita")

            source.assumeError = null
            source.details[executionId(1)] = detail(execution(1, Status.PENDING, executor = null), INSPECTION)
            state.assume(executionId(1))
            runCurrent()

            assertNull(state.message)
            assertTrue(state.editable, "a rotina assumida não abriu para responder")
            assertEquals(2, listChanges)

            val reader = state(setOf(EXECUTIONS_READ))
            reader.assume(executionId(1))
            runCurrent()
            assertEquals(2, source.assumes.size, "assumiu sem checklists.executions.execute")
        }

    @Test
    fun onlyTheExecutorAnswersAndCompletes() =
        runTest {
            source.names = userNamesOf(OTHER_ID to "Bruno Lima")
            val cases =
                listOf(
                    opened(inProgress(1, executor = OTHER_ID)) to "outro executor",
                    opened(inProgress(2), state(HOUSEKEEPER - EXECUTIONS_EXECUTE)) to "sem execute",
                    opened(inProgress(3), state(user = null)) to "sem usuário da casca",
                    opened(inProgress(4, status = Status.COMPLETED)) to "concluída",
                )
            for ((state, case) in cases) {
                assertNotNull(state.form, case)
                assertFalse(state.editable, case)
                assertFalse(state.canSave, case)
                state.form?.setCheck("ok", ChecklistCheck.OK)
                state.save()
                state.complete()
                runCurrent()
            }

            assertTrue(source.replaces.isEmpty(), "respondeu sem ser o executor")
            assertTrue(source.completes.isEmpty(), "concluiu sem ser o executor")
            assertEquals("Executor: Bruno Lima", cases[0].first.executor)
            assertTrue(opened(inProgress(5)).editable)
        }

    @Test
    fun saveSendsTheReadEtag() =
        runTest {
            val state = opened(inProgress(etag = "\"7\""))

            state.form?.setInput("note", "Cortina manchada")
            state.save()
            runCurrent()

            assertEquals("\"7\"", source.replaces.single().first)
            assertEquals(listOf(ChecklistAnswer("note", text = "Cortina manchada")), source.replaces.single().second)
            assertEquals(ChecklistText.SAVED, state.message)
            assertEquals(emptySet(), state.form?.changedKeys(), "a resposta gravada continua como mudada")

            state.form?.setCheck("ok", ChecklistCheck.NOT_OK)
            state.save()
            runCurrent()
            assertEquals("\"8\"", source.replaces[1].first, "a segunda gravação não usou o ETag da primeira")
        }

    @Test
    fun saveChecksTheTypedValuesButNotTheRequired() =
        runTest {
            val version = versionOf(item("ok", Type.CHECK, required = true), item("qty", Type.QUANTITY))
            val state = opened(detail(execution(1), version).also(source::put))

            state.form?.setInput("qty", "1e3")
            state.save()
            runCurrent()
            assertTrue(source.replaces.isEmpty(), "gravou um número inválido")

            state.form?.setInput("qty", "2")
            state.save()
            runCurrent()
            assertEquals(1, source.replaces.size, "o obrigatório sem resposta impediu salvar")
            assertNull(state.item("ok").error)
        }

    @Test
    fun preconditionFailedRereadsAndKeepsTheChangedItems() =
        runTest {
            val state = opened(inProgress(etag = "\"3\""))
            source.details[executionId(1)] =
                detail(
                    execution(1),
                    INSPECTION,
                    listOf(answer("ok", AnswerType.CHECK, check = AnswerCheck.NOT_OK)),
                    "\"9\"",
                )
            source.replaceErrors += ApiError.PreconditionFailed(null)

            state.form?.setInput("note", "Cortina manchada")
            state.save()
            runCurrent()

            assertEquals(ChecklistText.CHANGED_ELSEWHERE, state.message)
            assertEquals("Cortina manchada", state.item("note").input, "a mudança do usuário se perdeu")
            assertEquals(ChecklistCheck.NOT_OK, state.item("ok").check, "a resposta da outra sessão não veio")

            state.save()
            runCurrent()
            assertEquals(listOf("\"3\"", "\"9\""), source.replaces.map { it.first })
            assertEquals(
                listOf(
                    ChecklistAnswer("ok", check = ChecklistCheck.NOT_OK),
                    ChecklistAnswer("note", text = "Cortina manchada"),
                ),
                source.replaces[1].second,
            )

            source.replaceErrors += ApiError.Problem(428, "PRECONDITION_REQUIRED", null, emptyList())
            state.form?.setInput("note", "Cortina trocada")
            state.save()
            runCurrent()
            assertEquals(ChecklistText.CHANGED_ELSEWHERE, state.message, "o 428 não releu")
        }

    @Test
    fun completingTwiceEndsInOneCompletion() =
        runTest {
            // Clique duplo: a segunda conclusão não sai enquanto a primeira voa, nem depois de concluída.
            val first = opened(inProgress(1))
            answerAll(first)
            source.nextComplete = CompletableDeferred()
            val gate = source.nextComplete
            first.complete()
            runCurrent()
            first.complete()
            runCurrent()
            assertFalse(first.canSave, "concluir de novo com a conclusão em voo")
            gate?.complete(Unit)
            runCurrent()
            first.complete()
            runCurrent()
            assertEquals(listOf(executionId(1)), source.completes)
            assertTrue(first.completed)

            // A rede cai depois de o servidor concluir: relê e termina na concluída, sem repetir.
            val lost = opened(inProgress(2))
            answerAll(lost)
            source.completeLostAfterCompleting = ApiError.Network(IOException("caiu"))
            lost.complete()
            runCurrent()
            assertTrue(lost.completed, "a tela não terminou na concluída")
            assertEquals(ChecklistText.COMPLETED, lost.message)
            assertEquals(listOf(executionId(1), executionId(2)), source.completes)

            // Já concluída antes (409): é sucesso.
            val again = opened(inProgress(3))
            answerAll(again)
            source.details[executionId(3)] = detail(execution(3, Status.COMPLETED), INSPECTION)
            source.completions += ChecklistCompletion.AlreadyCompleted
            again.complete()
            runCurrent()
            assertTrue(again.completed)
            assertEquals(ChecklistText.COMPLETED, again.message)

            // Desconhecido e a releitura não está concluída: avisa e segue aberta.
            val unknown = opened(inProgress(4))
            answerAll(unknown)
            source.completeError = ApiError.Network(IOException("caiu"))
            unknown.complete()
            runCurrent()
            assertFalse(unknown.completed)
            assertTrue(unknown.editable)
            assertEquals(ChecklistText.COMPLETION_UNCONFIRMED, unknown.message)
            assertEquals(4, source.completes.size, "concluiu mais de uma vez por execução")
        }

    @Test
    fun missingRequiredShowsTheItemError() =
        runTest {
            val local = opened(inProgress(1))

            local.complete()
            runCurrent()

            assertEquals(ChecklistText.REQUIRED, local.item("ok").error)
            assertEquals(ChecklistText.REQUIRED, local.item("photo").error)
            assertTrue(source.replaces.isEmpty() && source.completes.isEmpty(), "a validação local foi à rede")

            val server = opened(inProgress(2))
            answerAll(server)
            source.completions += ChecklistCompletion.ItemsMissing(listOf("photo"))
            server.complete()
            runCurrent()

            assertEquals(ChecklistText.REQUIRED, server.item("photo").error, "o 422 não chegou ao item")
            assertFalse(server.completed)
            assertTrue(server.editable)
        }

    /** A resposta do aparelho sem foto conta como respondida, mas um `PUT` por outra mudança a apaga. */
    @Test
    fun photoMissingIsLostOnSaveAndTheItemComesBackMissing() =
        runTest {
            val state =
                opened(
                    inProgress(
                        answers =
                            listOf(
                                answer("ok", AnswerType.CHECK, check = AnswerCheck.OK),
                                answer("photo", AnswerType.PHOTO, photoMissing = true),
                            ),
                    ),
                )
            assertEquals(ChecklistText.PHOTO_MISSING_LOST_ON_SAVE, state.item("photo").warning, "sem o aviso")
            source.completions += ChecklistCompletion.ItemsMissing(listOf("photo"))

            state.form?.setCheck("ok", ChecklistCheck.NOT_OK)
            state.complete()
            runCurrent()

            assertEquals(listOf(ChecklistAnswer("ok", check = ChecklistCheck.NOT_OK)), source.replaces.single().second)
            assertEquals(1, source.completes.size)
            assertFalse(state.item("photo").photoMissing, "a resposta do aparelho continuou depois do PUT")
            assertEquals(ChecklistText.REQUIRED, state.item("photo").error)
        }

    @Test
    fun completedShowsAnswersAndPhoto() =
        runTest {
            photos.stored[PHOTO_ID] = samplePng()
            val completed =
                inProgress(
                    status = Status.COMPLETED,
                    answers =
                        listOf(
                            answer("ok", AnswerType.CHECK, check = AnswerCheck.NOT_OK),
                            answer("photo", AnswerType.PHOTO, photoFileId = PHOTO_ID),
                        ),
                )
            val state = opened(completed)
            runCurrent()

            assertTrue(state.completed)
            assertFalse(state.editable)
            assertEquals("Concluída", state.situation)
            assertEquals("Vistoria", state.title)
            assertEquals(ChecklistCheck.NOT_OK, state.item("ok").check)
            assertNotNull(state.item("photo").image)
            assertEquals(listOf(PHOTO_ID), photos.downloads)

            val form = checkNotNull(state.form)
            state.back()
            assertNull(state.form)
            assertNull(form.item("photo").image, "voltar à lista não soltou a foto")
            assertEquals(1, listChanges, "voltar à lista não a refez")
        }

    @Test
    fun anOpenFailureShowsTheMessage() =
        runTest {
            val state = state()

            state.open(executionId(9))
            runCurrent()

            assertNull(state.form)
            assertEquals("A execução do checklist não foi encontrada.", state.message)
        }

    @Test
    fun toStringHasNoContent() =
        runTest {
            source.names = userNamesOf(OTHER_ID to "Bruno Lima")
            val state =
                opened(
                    inProgress(executor = OTHER_ID, answers = listOf(answer("note", AnswerType.TEXT, text = "Maria"))),
                )

            val text = state.toString()
            for (secret in listOf("Bruno", "Maria", executionId(1))) {
                assertFalse(secret in text, "\"$secret\" no toString: $text")
            }
        }

    /**
     * Concluída por fora (no aparelho, ou pela tarefa): o `PUT` recebe `412` (ou `409`), e a releitura mostra a
     * concluída com as respostas do servidor, nunca as locais não gravadas. No "Concluir", termina na concluída.
     */
    @Test
    fun completedElsewhereRereadsWithoutTheLocalAnswers() =
        runTest {
            val alreadyCompleted = ErrorCatalog.message("CHECKLIST_EXECUTION_ALREADY_COMPLETED")
            for (conflict in listOf(
                ApiError.PreconditionFailed(null),
                ApiError.Problem(409, "CHECKLIST_EXECUTION_ALREADY_COMPLETED", null, emptyList()),
            )) {
                // "Salvar": a concluída em leitura, com o texto do catálogo, sem "salve de novo".
                val saving = opened(inProgress(1))
                completedElsewhere(1)
                source.replaceErrors += conflict
                saving.form?.setCheck("ok", ChecklistCheck.OK)
                saving.save()
                runCurrent()

                assertTrue(saving.completed, "$conflict")
                assertFalse(saving.editable)
                assertEquals(ChecklistCheck.NOT_OK, saving.item("ok").check, "a resposta local não gravada apareceu")
                assertEquals(emptySet(), saving.form?.changedKeys(), "a releitura manteve as mudanças locais")
                assertEquals(alreadyCompleted, saving.message)

                // "Concluir": segue o caminho de sucesso, sem outra conclusão.
                val completing = opened(inProgress(2))
                completedElsewhere(2)
                answerAll(completing)
                source.replaceErrors += conflict
                val changes = listChanges
                completing.complete()
                runCurrent()

                assertTrue(completing.completed, "$conflict")
                assertEquals(ChecklistCheck.NOT_OK, completing.item("ok").check)
                assertEquals(
                    "Checklist concluído em outra sessão; as respostas não gravadas aqui foram descartadas.",
                    completing.message,
                    "o aviso não diz que as edições locais foram descartadas",
                )
                assertEquals(changes + 1, listChanges, "a lista não foi refeita")
            }
            assertTrue(source.completes.isEmpty(), "concluiu a já concluída")
        }

    /** Só a falha de rede ou de E/S deixa o início desconhecido; um erro local mostra a mensagem genérica. */
    @Test
    fun onlyANetworkFailureLeavesTheStartUnknown() =
        runTest {
            source.templates += template(1, "Vistoria da UH")
            val state = state()
            for ((failure, expected) in listOf(
                IllegalArgumentException("id inválido") to ErrorCatalog.GENERIC_MESSAGE,
                IllegalStateException("estado") to ErrorCatalog.GENERIC_MESSAGE,
            )) {
                source.startError = failure
                state.newExecution()
                runCurrent()
                state.selectTemplate(0)
                state.start()
                runCurrent()
                assertEquals(expected, state.message, "$failure")
            }
            assertEquals(0, listChanges, "o erro local refez a lista como se o início pudesse ter saído")

            source.startError = IOException("conexão caiu")
            state.newExecution()
            runCurrent()
            state.selectTemplate(0)
            state.start()
            runCurrent()
            assertEquals(ChecklistText.START_UNCONFIRMED, state.message)
            assertEquals(1, listChanges)
        }

    /** A releitura da execução no servidor: concluída, com a marcação "Não OK" e um `ETag` novo. */
    private fun completedElsewhere(n: Int) {
        source.details[executionId(n)] =
            detail(
                execution(n, Status.COMPLETED),
                INSPECTION,
                listOf(answer("ok", AnswerType.CHECK, check = AnswerCheck.NOT_OK)),
                "\"9\"",
            )
    }
}
