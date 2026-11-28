package com.zeny.desktop.app.endofday

import com.zeny.desktop.app.approval.ApprovalCoordinator
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ApprovableAction
import com.zeny.desktop.core.facade.EndOfDayRun
import com.zeny.desktop.core.http.Page
import com.zeny.desktop.core.types.BusinessDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val UNCONFIRMED_TEXT =
    "Não foi possível confirmar o resultado do fechamento. Confira a lista abaixo antes de tentar de novo."
private const val MANAGER_TOKEN = "tok-gerente"

/**
 * Ataques do testador de etapa à aba "Execuções" (M6 E08): a repetição aprovada com resultado desconhecido, a data
 * relida fora de ordem no "Fechar o dia", o detalhe da execução que deixou de ser a aberta, a versão do tópico que
 * chega antes da resposta do disparo e a aprovação pendente em outra tela.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EndOfDayRunsAtaqueTest {
    private val source = FakeEndOfDaySource()

    private fun TestScope.runsState(approval: ApprovalCoordinator? = null): EndOfDayRunsState =
        EndOfDayRunsState(source, backgroundScope, MANAGER, approval).also { runCurrent() }

    private fun TestScope.coordinator() =
        ApprovalCoordinator(
            grant = { _, _ -> MANAGER_TOKEN },
            sessionEnded = MutableSharedFlow(),
            scope = backgroundScope,
        )

    private fun approvalRequired(action: String) =
        ApiError.ApprovalRequired(action, "endofday.runs.execute", "endofday.business-date:2026-11-27", null, null)

    private fun TestScope.approve(coordinator: ApprovalCoordinator) {
        assertNotNull(coordinator.pending, "o APPROVAL_REQUIRED não abriu o diálogo")
        coordinator.login = "joana.gerente"
        coordinator.pin = "1234"
        coordinator.reason = "Fechamento manual"
        coordinator.confirm()
        runCurrent()
    }

    private fun TestScope.startClosing(state: EndOfDayRunsState) {
        state.askStart()
        runCurrent()
        state.confirmStart()
        runCurrent()
    }

    /**
     * Lacuna (a), Risco "escrita destrutiva" e critério 4: a repetição aprovada (com o token) cujo resultado não se
     * confirma (rede, sessão encerrada, resposta ilegível) avisa, relê e abre a execução da data, sem outro `POST`.
     */
    @Test
    fun approvedStartWithUnknownOutcomeNeverPostsAgain() =
        runTest {
            val failures =
                listOf(
                    ApiError.Network(IOException("sem resposta em 60 s")),
                    ApiError.SessionEnded(null),
                    ApiError.IncompatibleResponse(IllegalStateException("corpo ilegível")),
                )
            failures.forEach { failure ->
                source.starts.clear()
                source.runPages[null] = Page(listOf(eodRun()), null)
                source.startResult = { _, token ->
                    if (token == null) throw approvalRequired("endofday.run.start")
                    throw failure
                }
                val coordinator = coordinator()
                val state = runsState(coordinator)
                source.runPages[null] =
                    Page(listOf(eodRun(RUN_NEW, day(27), status = "RUNNING", trigger = "MANUAL"), eodRun()), null)

                startClosing(state)
                approve(coordinator)

                val label = failure::class.simpleName
                assertEquals(listOf(null, MANAGER_TOKEN), source.starts.map { it.token }, "$label: POSTs")
                assertEquals(source.starts[0].intent, source.starts[1].intent, "$label: outra Intent na repetição")
                assertNull(coordinator.pending, "$label: o diálogo de aprovação ficou aberto")
                assertEquals(UNCONFIRMED_TEXT, state.writeMessage, label)
                assertEquals(RUN_NEW, state.openId, "$label: não abriu a execução da data")
                assertFalse(state.writing, label)

                source.runsById[RUN_NEW] =
                    eodRun(RUN_NEW, day(27), status = "COMPLETED", trigger = "MANUAL", version = 4)
                source.emit(runEvent(RUN_NEW, 4))
                runCurrent()
                assertEquals(2, source.starts.size, "$label: o tópico depois do resultado desconhecido disparou")
                state.close()
                coordinator.close()
            }
        }

    /** Lacuna (a) na retomada: a repetição aprovada sem resultado confirmado relê a execução, sem outro `POST`. */
    @Test
    fun approvedResumeWithUnknownOutcomeRereadsWithoutPostingAgain() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(RUN_OLD, day(26), status = "FAILED")), null)
            source.resumeResult = { _, token ->
                if (token == null) throw approvalRequired("endofday.run.resume")
                throw ApiError.Network(IOException("sem resposta em 60 s"))
            }
            val coordinator = coordinator()
            val state = runsState(coordinator)
            state.open(RUN_OLD)
            runCurrent()
            assertTrue(state.canResume)
            val reads = source.runRequests.size

            state.resume()
            runCurrent()
            approve(coordinator)

            assertEquals(listOf(null, MANAGER_TOKEN), source.resumes.map { it.token })
            assertEquals(UNCONFIRMED_TEXT, state.writeMessage)
            assertTrue(source.runRequests.size > reads, "não releu a execução depois do resultado desconhecido")
            assertFalse(state.writing)
            assertTrue(source.starts.isEmpty())
        }

    /** Leva a execução aberta [RUN_OLD] de volta a `FAILED` na [version], pelo tópico, para "Retomar" de novo. */
    private fun TestScope.failAgain(
        state: EndOfDayRunsState,
        version: Long,
    ) {
        source.runsById[RUN_OLD] = eodRun(RUN_OLD, day(26), status = "FAILED", version = version)
        source.emit(runEvent(RUN_OLD, version))
        runCurrent()
        assertTrue(state.canResume, "a execução não voltou a FAILED na versão $version")
    }

    /**
     * Revisão final F3, critério 4 pela D2 na retomada: o `APPROVAL_REQUIRED` em "Retomar" abre o coordenador; o PIN
     * recusado não repete; aprovado, sai uma repetição só, com o token e a mesma `Intent` (a chave gira no `core`, em
     * `EndOfDayFacadeAtaqueTest.resumeRotatesTheKeyOnceWithTheToken`); cancelar não repete; o resultado desconhecido
     * na repetição aprovada relê a execução sem terceiro `POST`.
     */
    @Test
    @Suppress("LongMethod") // um teste por fluxo do critério: PIN recusado, aprovado, cancelado e desconhecido
    fun resumeGoesThroughApprovalOnce() =
        runTest {
            var grantFailure: ApiError? = null
            val coordinator =
                ApprovalCoordinator(
                    grant = { _, _ ->
                        grantFailure?.let { throw it }
                        MANAGER_TOKEN
                    },
                    sessionEnded = MutableSharedFlow(),
                    scope = backgroundScope,
                )
            var approvedFailure: ApiError? = null
            source.resumeResult = { id, token ->
                if (token == null) throw approvalRequired("endofday.run.resume")
                approvedFailure?.let { throw it }
                eodRun(id, day(26), status = "RUNNING", version = 2)
            }
            source.runPages[null] = Page(listOf(eodRun(RUN_OLD, day(26), status = "FAILED")), null)
            val state = runsState(coordinator)
            state.open(RUN_OLD)
            runCurrent()
            assertTrue(state.canResume)

            state.resume()
            runCurrent()
            assertEquals("endofday.run.resume", assertNotNull(coordinator.pending).action)
            assertTrue(state.writing)
            grantFailure = ApiError.Problem(401, "APPROVAL_CREDENTIALS_INVALID", null, emptyList())
            approve(coordinator)
            assertEquals("Login ou senha do aprovador incorretos.", coordinator.dialog?.message)
            assertEquals(1, source.resumes.size, "o PIN recusado retomou de novo")

            grantFailure = null
            coordinator.pin = "1234"
            coordinator.confirm()
            runCurrent()
            assertNull(coordinator.pending)
            assertEquals(listOf(null, MANAGER_TOKEN), source.resumes.map { it.token })
            assertSame(source.resumes[0].intent, source.resumes[1].intent, "a repetição aprovada levou outra Intent")
            assertEquals(listOf(RUN_OLD, RUN_OLD), source.resumes.map { it.target })
            assertFalse(state.writing)
            assertNull(state.writeMessage)
            assertTrue(assertNotNull(state.detail).title.contains("Em andamento"), state.detail?.title)

            failAgain(state, version = 3)
            state.resume()
            runCurrent()
            assertNotNull(coordinator.pending)
            coordinator.cancel()
            runCurrent()
            assertEquals(3, source.resumes.size, "cancelar a aprovação retomou de novo")
            assertFalse(state.writing)

            failAgain(state, version = 4)
            approvedFailure = ApiError.Network(IOException("sem resposta em 60 s"))
            val reads = source.runRequests.size
            state.resume()
            runCurrent()
            approve(coordinator)
            assertEquals(listOf(null, MANAGER_TOKEN), source.resumes.drop(3).map { it.token })
            assertSame(source.resumes[3].intent, source.resumes[4].intent)
            assertNotSame(source.resumes[1].intent, source.resumes[3].intent, "outro clique reaproveitou a Intent")
            assertEquals(UNCONFIRMED_TEXT, state.writeMessage)
            assertTrue(source.runRequests.size > reads, "o resultado desconhecido não releu a execução")
            assertFalse(state.writing)
            source.emit(runEvent(RUN_OLD, 5))
            runCurrent()
            assertEquals(5, source.resumes.size, "saiu um terceiro POST depois do resultado desconhecido")
            assertTrue(source.starts.isEmpty())
        }

    /**
     * Lacuna (b), Review Focus 2: a leitura da data do "Fechar o dia" pedida antes da do tópico volta depois dela, com
     * a data velha; a data velha nunca vai ao servidor.
     */
    @Test
    fun staleAskStartReadNeverSendsTheOldDate() =
        runTest {
            val state = runsState()
            val askRead = CompletableDeferred<BusinessDate>()
            source.heldBusinessDates += askRead
            state.askStart()
            runCurrent()

            source.businessDate = day(28)
            source.emit(runEvent(version = 2))
            runCurrent()
            askRead.complete(day(27))
            runCurrent()

            state.confirmStart()
            runCurrent()

            assertTrue(
                source.starts.all { it.target == "2026-11-28" },
                "enviou a data velha: ${source.starts.map { it.target }}",
            )
            assertNull(state.confirmation)
        }

    /**
     * Lacuna (c), Review Focus 3: a releitura pelo tópico da execução que estava aberta volta depois de o usuário abrir
     * outra; ela não entra no detalhe nem habilita "Retomar" na que está aberta.
     */
    @Test
    fun topicRereadOfThePreviousRunDoesNotReplaceTheOpenedOne() =
        runTest {
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27), status = "COMPLETED"), eodRun(RUN_OLD, day(26))), null)
            val state = runsState()
            state.open(RUN_OLD)
            runCurrent()

            val late = CompletableDeferred<EndOfDayRun>()
            source.heldRuns += late
            source.emit(runEvent(RUN_OLD, 5))
            runCurrent()
            state.open(RUN_NEW)
            runCurrent()
            late.complete(eodRun(RUN_OLD, day(26), status = "FAILED", version = 5))
            runCurrent()

            assertEquals(RUN_NEW, state.openId)
            val shown = assertNotNull(state.detail)
            assertEquals(RUN_NEW, shown.id)
            assertTrue(shown.title.contains("Concluída"), shown.title)
            assertFalse(state.canResume, "\"Retomar\" apareceu pela execução que não está aberta")
            state.resume()
            runCurrent()
            assertTrue(source.resumes.isEmpty(), "retomou a execução que não está aberta")
        }

    /** Lacuna (c): com outra execução carregando no detalhe, "Retomar" não retoma a `FAILED` que estava aberta. */
    @Test
    fun resumeWhileTheNextRunLoadsDoesNotResumeThePrevious() =
        runTest {
            source.runPages[null] =
                Page(listOf(eodRun(RUN_NEW, day(27), status = "COMPLETED"), eodRun(RUN_OLD, day(26), "FAILED")), null)
            val state = runsState()
            state.open(RUN_OLD)
            runCurrent()
            assertTrue(state.canResume)

            source.heldRuns += CompletableDeferred()
            state.open(RUN_NEW)
            runCurrent()

            assertFalse(state.canResume, "\"Retomar\" seguiu habilitado com outra execução abrindo")
            state.resume()
            runCurrent()
            assertTrue(source.resumes.isEmpty(), "retomou a execução anterior: ${source.resumes.map { it.target }}")
        }

    /**
     * Critério 5 e Review Focus 3: o `endofday.run` de versão maior chega com o `POST` ainda em voo (a resposta
     * `RUNNING` sai no limite da espera e o evento final vem logo antes dela); o detalhe aberto pela resposta não
     * fica na versão mais velha, porque nenhum evento virá depois.
     */
    @Test
    fun newerTopicVersionBeforeTheStartResponseIsNotLost() =
        runTest {
            val hold = CompletableDeferred<Unit>()
            source.heldWrites += hold
            source.startResult = { date, _ ->
                eodRun(RUN_NEW, date, status = "RUNNING", trigger = "MANUAL", version = 3)
            }
            val state = runsState()

            startClosing(state)
            val completed = eodRun(RUN_NEW, day(27), status = "COMPLETED", trigger = "MANUAL", version = 4)
            source.runPages[null] = Page(listOf(completed, eodRun()), null)
            source.runsById[RUN_NEW] = completed
            source.emit(runEvent(RUN_NEW, 4))
            runCurrent()
            hold.complete(Unit)
            runCurrent()

            assertEquals(1, source.starts.size)
            assertEquals(RUN_NEW, state.openId)
            val line = state.runs.orEmpty().first { it.id == RUN_NEW }
            assertTrue(line.text.contains("Concluída"), line.text)
            val shown = assertNotNull(state.detail)
            assertTrue(
                shown.version >= 4 && shown.title.contains("Concluída"),
                "o detalhe ficou na versão ${shown.version} (${shown.title}) com a lista já em 4 (Concluída)",
            )
        }

    /** Risco "parsing": o `trigger` desconhecido aparece como "Outro (VALOR)" na linha e no detalhe. */
    @Test
    fun unknownTriggerShowsOther() =
        runTest {
            source.runPages[null] = Page(listOf(eodRun(status = "PAUSED", trigger = "SCHEDULED")), null)
            val state = runsState()
            state.open(RUN_ID)
            runCurrent()

            val line = assertNotNull(state.runs?.singleOrNull()).text
            assertTrue(line.contains("Disparo: Outro (SCHEDULED)"), line)
            assertTrue(line.contains("Outro (PAUSED)"), line)
            val title = assertNotNull(state.detail).title
            assertTrue(title.contains("Disparo: Outro (SCHEDULED)"), title)
        }

    /**
     * Risco "autorização e aprovação": com uma aprovação pendente em outra tela da sessão, "Fechar o dia" não envia
     * nada e avisa; a escrita não fica presa.
     */
    @Test
    fun approvalPendingElsewhereSendsNothing() =
        runTest {
            val coordinator = coordinator()
            backgroundScope.launch {
                coordinator.run(ApprovableAction<Unit> { throw approvalRequired("folio.charge.void") })
            }
            runCurrent()
            assertNotNull(coordinator.pending)
            val state = runsState(coordinator)

            startClosing(state)

            assertTrue(source.starts.isEmpty(), "disparou com outra aprovação pendente")
            assertEquals("Já há uma aprovação pendente.", state.writeMessage)
            assertFalse(state.writing)
        }
}
