package com.zeny.desktop.app.checklists

import com.zeny.desktop.app.rooms.AuthorNames
import com.zeny.desktop.app.rooms.userNamesOf
import com.zeny.desktop.app.shell.SessionUser
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.facade.ExecutionStatus
import com.zeny.desktop.sdk.model.ChecklistExecutionSummaryResponse.Status
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

internal const val EXECUTIONS_READ = "checklists.executions.read"
internal const val EXECUTIONS_EXECUTE = "checklists.executions.execute"
internal const val TEMPLATES_READ = "checklists.templates.read"
internal const val USERS_READ = "iam.users.read"

/** A Governanta: lê, executa e escolhe o modelo, e lê os nomes dos usuários. */
internal val HOUSEKEEPER = setOf(EXECUTIONS_READ, EXECUTIONS_EXECUTE, TEMPLATES_READ, USERS_READ)

internal val ME = SessionUser(ME_ID, "Ana Souza")

/** A lista de execuções: os filtros, as linhas, "Carregar mais", "Atualizar", o erro e a "Nova execução". */
@OptIn(ExperimentalCoroutinesApi::class)
class ChecklistListStateTest {
    private val source = FakeChecklistsSource()

    private fun TestScope.list(
        permissions: Set<String> = HOUSEKEEPER,
        open: Boolean = true,
    ): ChecklistListState =
        ChecklistListState(source, backgroundScope, permissions, AuthorNames(source, permissions, ME)).also {
            if (open) it.open()
            runCurrent()
        }

    @Test
    fun filtersReadTheirStatus() =
        runTest {
            source.executions +=
                listOf(
                    execution(1, Status.PENDING, executor = null),
                    execution(2, Status.IN_PROGRESS),
                    execution(3, Status.COMPLETED),
                )
            val state = list()

            assertEquals(ExecutionStatus.PENDING, state.filter, "a lista abre nas pendentes")
            assertEquals(listOf(executionId(1)), state.lines.map { it.execution.id.toString() })

            state.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()
            assertEquals(listOf(executionId(2)), state.lines.map { it.execution.id.toString() })

            state.select(ExecutionStatus.COMPLETED)
            runCurrent()
            assertEquals(listOf(executionId(3)), state.lines.map { it.execution.id.toString() })

            assertEquals(
                listOf(ExecutionStatus.PENDING, ExecutionStatus.IN_PROGRESS, ExecutionStatus.COMPLETED),
                source.executionRequests.map { it.first.status },
            )
            assertTrue(source.executionRequests.all { it.first.businessDate == null && it.second == null })
            assertEquals(
                listOf("Pendentes", "Em andamento", "Concluídas"),
                ExecutionStatus.entries.map(ChecklistText::filter),
            )
        }

    /** A resposta de um filtro superado não substitui a do filtro escolhido depois. */
    @Test
    fun aStaleFilterAnswerIsDiscarded() =
        runTest {
            source.executions += listOf(execution(1, Status.PENDING, executor = null), execution(2))
            val state = list(open = false)
            source.nextExecutions = CompletableDeferred()
            val late = source.nextExecutions
            state.open()
            runCurrent()

            state.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()
            late?.complete(Unit)
            runCurrent()

            assertEquals(ExecutionStatus.IN_PROGRESS, state.filter)
            assertEquals(listOf(executionId(2)), state.lines.map { it.execution.id.toString() })
        }

    /** Trocar o filtro tira as linhas do anterior na hora: o "Assumir" e o "Abrir" delas não ficam à mão. */
    @Test
    fun changingTheFilterClearsTheShownLines() =
        runTest {
            source.executions += listOf(execution(1, Status.PENDING, executor = null), execution(2))
            val state = list()
            assertEquals(1, state.lines.size)
            source.nextExecutions = CompletableDeferred()
            val reading = source.nextExecutions

            state.select(ExecutionStatus.IN_PROGRESS)

            assertTrue(state.lines.isEmpty(), "as linhas do filtro anterior ficaram")
            assertFalse(state.empty, "o vazio apareceu antes da leitura")
            assertFalse(state.hasMore)
            reading?.complete(Unit)
            runCurrent()
            assertEquals(listOf(executionId(2)), state.lines.map { it.execution.id.toString() })
        }

    @Test
    fun pendingIncludesTheRoutinesTheUserCanAssume() =
        runTest {
            source.executions += execution(1, Status.PENDING, executor = null, candidates = listOf(ME_ID, OTHER_ID))

            val line = list().lines.single()
            assertEquals("Sem executor", line.executor)
            assertEquals("Pendente", line.situation)
            assertTrue(line.canAssume)
            assertFalse(line.canOpen, "a pendente não tem o que abrir")

            val reader = list(setOf(EXECUTIONS_READ)).lines.single()
            assertFalse(reader.canAssume, "assumir sem checklists.executions.execute")
        }

    @Test
    fun eachLineShowsTemplateSituationExecutorAndDate() =
        runTest {
            source.names = userNamesOf(OTHER_ID to "Bruno Lima")
            source.templates += listOf(template(1, "Vistoria da UH"), template(2, "Abertura do bar"))
            source.executions +=
                listOf(
                    execution(1, template = 1, executor = ME_ID, businessDate = "2026-11-26"),
                    execution(2, template = 2, executor = OTHER_ID),
                    execution(3, template = 9, executor = OTHER_ID),
                )
            val state = list()
            state.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()

            val (mine, theirs, unknown) = state.lines
            assertEquals("Vistoria da UH", mine.template)
            assertEquals("Em andamento", mine.situation)
            assertEquals("Executor: Ana Souza", mine.executor)
            assertEquals("26/11/2026", mine.date)
            assertTrue(mine.canOpen)
            assertFalse(mine.canAssume)
            assertEquals("Abertura do bar", theirs.template)
            assertEquals("Executor: Bruno Lima", theirs.executor)
            assertEquals("27/11/2026 10:00", theirs.date, "a avulsa mostra a criação no fuso do hotel")
            assertEquals("Checklist", unknown.template, "modelo fora dos ativos")

            val calls = source.templateCalls
            val reader = list(setOf(EXECUTIONS_READ, EXECUTIONS_EXECUTE))
            reader.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()
            assertEquals(listOf("Checklist", "Checklist", "Checklist"), reader.lines.map { it.template })
            assertEquals("Executor: Outro usuário", reader.lines[1].executor, "sem iam.users.read")
            assertEquals(calls, source.templateCalls, "leu os modelos sem checklists.templates.read")

            source.templatesError = ApiError.Network(IOException("sem rede"))
            state.refresh()
            runCurrent()
            assertNull(state.error, "a falha dos modelos não derruba a lista")
            assertEquals("Checklist", state.lines.first().template)
            assertEquals("Concluída", ChecklistText.situation(Status.COMPLETED))
        }

    @Test
    fun templateNamesAreReadFromEveryPage() =
        runTest {
            source.templatesPageSize = 1
            source.templates += listOf(template(1, "Vistoria da UH"), template(2, "Abertura do bar"))
            source.executions += execution(1, template = 2)
            val state = list()
            state.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()

            assertEquals("Abertura do bar", state.lines.single().template)
        }

    @Test
    fun loadMoreAppendsWithoutRepeating() =
        runTest {
            source.pageSize = 2
            source.executions += (1..3).map { execution(it) }
            val state = list()
            state.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()

            assertEquals(2, state.lines.size)
            assertTrue(state.hasMore)

            state.loadMore()
            runCurrent()

            assertEquals((1..3).map(::executionId), state.lines.map { it.execution.id.toString() })
            assertFalse(state.hasMore)
            assertEquals(
                ExecutionStatus.IN_PROGRESS,
                source.executionRequests
                    .last()
                    .first.status,
            )
            assertEquals("2", source.executionRequests.last().second)
        }

    @Test
    fun readsWhenOpenedAndOnRefresh() =
        runTest {
            source.executions += execution(1, Status.PENDING, executor = null)
            val state = list(open = false)
            assertTrue(source.executionRequests.isEmpty(), "leu antes de a área abrir")

            state.open()
            runCurrent()
            assertEquals(1, source.executionRequests.size)

            source.executions += execution(2, Status.PENDING, executor = null)
            state.refresh()
            runCurrent()
            assertEquals(2, source.executionRequests.size)
            assertEquals(2, state.lines.size)
        }

    @Test
    fun anErrorOffersTryAgain() =
        runTest {
            source.executionsError = ApiError.Network(IOException("sem rede"))
            val state = list()

            assertNotNull(state.error)
            assertTrue(state.lines.isEmpty())
            assertFalse(state.empty)

            source.executionsError = null
            state.refresh()
            runCurrent()

            assertNull(state.error)
            assertTrue(state.empty, "sem execução, o aviso de vazio")
        }

    @Test
    fun newExecutionNeedsTemplatesRead() =
        runTest {
            assertTrue(list(HOUSEKEEPER).canStartNew)
            assertFalse(list(HOUSEKEEPER - TEMPLATES_READ).canStartNew, "sem checklists.templates.read")
            assertFalse(list(HOUSEKEEPER - EXECUTIONS_EXECUTE).canStartNew, "sem checklists.executions.execute")
        }

    @Test
    fun toStringHasNoNames() =
        runTest {
            source.names = userNamesOf(OTHER_ID to "Bruno Lima")
            source.executions += execution(1, Status.IN_PROGRESS, executor = OTHER_ID)
            val state = list()
            state.select(ExecutionStatus.IN_PROGRESS)
            runCurrent()

            for (text in listOf(state.toString(), state.lines.single().toString())) {
                assertFalse("Bruno" in text, "nome no toString: $text")
            }
        }
}
