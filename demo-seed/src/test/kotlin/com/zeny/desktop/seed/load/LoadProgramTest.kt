package com.zeny.desktop.seed.load

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.core.error.FieldError
import com.zeny.desktop.seed.SeedFailure
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.governance
import com.zeny.desktop.seed.load.LoadRunnerFixtures.noSecrets
import com.zeny.desktop.seed.load.LoadRunnerFixtures.only
import kotlinx.coroutines.test.runTest
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** O programa da carga: códigos de saída, falha no meio e retomada, e nenhuma senha na saída. */
class LoadProgramTest {
    private val output = mutableListOf<String>()
    private val errors = mutableListOf<String>()
    private var closed = 0

    private fun config(checkOnly: Boolean = false) =
        LoadConfig(
            server = ServerUrl.parse("http://localhost:8080")!!,
            adminLogin = "admin",
            adminPassword = Secret(MARKED),
            adminNewPassword = Secret(MARKED_NEW),
            file = Path.of("carga.json"),
            checkOnly = checkOnly,
        )

    private suspend fun run(
        gateway: LoadGateway,
        json: String = governance,
        checkOnly: Boolean = false,
    ): Int {
        output.clear()
        errors.clear()
        return LoadProgram.run(
            config(checkOnly),
            file(json),
            noSecrets,
            { LoadAdmin(gateway) { closed++ } },
            output::add,
            errors::add,
        )
    }

    private fun assertNoPassword() {
        val all = output.joinToString("\n")
        assertFalse(all.contains(MARKED) || all.contains(MARKED_NEW), "a saída cita a senha do administrador")
    }

    @Test
    fun doneReportsEachItemAndExitsZero() =
        runTest {
            assertEquals(0, run(FakeLoadGateway()))
            assertTrue(output.contains("$.departments[0]: criado"), "$output")
            assertEquals("Concluído.", output.last())
            assertEquals(1, closed)
            assertNoPassword()
        }

    @Test
    fun failureInTheMiddleExitsOneWithOnePortugueseLineAndTheRerunCompletes() =
        runTest {
            val gateway = FakeLoadGateway().apply { failOnCreate = 3 }
            assertEquals(1, run(gateway))
            assertEquals(listOf("$.departments[0]: criado", "$.shifts[0]: criado"), output.dropLast(1))
            assertTrue(output.last().startsWith("Falha em $.shifts[1]: "), output.last())
            assertTrue(output.last().endsWith("Rode de novo com o mesmo arquivo para completar."), output.last())
            assertEquals(1, closed)
            gateway.failOnCreate = null
            assertEquals(0, run(gateway))
            assertEquals(1, gateway.departments.count { it.name == "Lavanderia" })
            assertEquals(listOf("Manhã", "Tarde"), gateway.shifts.map { it.name })
            assertEquals(2, gateway.schedules.size)
            assertEquals(4, gateway.cleaningTypes.size)
        }

    @Test
    fun draftLeftBetweenCreateAndPublishIsPublishedWithTheReadEtagAndLinked() =
        runTest {
            val gateway = FakeLoadGateway().apply { failPublishOnce = true }
            assertEquals(1, run(gateway))
            val draft = gateway.templates.single()
            assertFalse(draft.published)
            draft.version = 5
            assertEquals(0, run(gateway))
            assertEquals(1, gateway.templates.size)
            assertTrue(draft.published)
            val resumed = gateway.writes.dropWhile { it != "checklistTemplateEtag" }
            assertEquals(listOf("checklistTemplateEtag", "publishChecklistTemplate"), resumed.take(2))
            assertTrue(output.contains("$.checklistTemplates[0]: publicado"), "$output")
            assertEquals(draft.id, gateway.type("CHECKOUT").type.checklistTemplateId)
        }

    @Test
    fun refusedFileListsEveryErrorAndExitsOne() =
        runTest {
            val json = only(""""shifts": [ { "department": "X", "name": "M", "start": "07:00", "end": "15:00" } ]""")
            assertEquals(1, run(FakeLoadGateway(), json))
            assertEquals(emptyList(), output, "a recusa vai ao err, como a da fase 1")
            assertEquals("Arquivo de carga recusado; nada foi gravado (1 erro):", errors.first())
            assertTrue(errors[1].startsWith("  $.shifts[0].department: "), errors[1])
        }

    @Test
    fun checkOnlyExitsZeroWithoutWriting() =
        runTest {
            val gateway = FakeLoadGateway()
            assertEquals(0, run(gateway, checkOnly = true))
            assertEquals(emptyList(), gateway.writes)
            assertEquals(
                listOf("Arquivo de carga válido; as referências conferem com o servidor. Nada foi gravado."),
                output,
            )
        }

    @Test
    fun serverEchoOfThePasswordNeverReachesTheOutput() =
        runTest {
            val gateway =
                FakeLoadGateway().apply {
                    failOnCreate = 1
                    failure =
                        ApiError.Problem(
                            UNPROCESSABLE,
                            "DEPARTMENT_INVALID",
                            "valor $MARKED recusado",
                            listOf(FieldError("name", "X", "o valor $MARKED não serve")),
                        )
                }
            assertEquals(1, run(gateway))
            assertNoPassword()
            assertTrue(output.last().startsWith("Falha em $.departments[0]: "), output.last())
        }

    @Test
    fun signInFailureIsOneLineWithoutThePassword() =
        runTest {
            output.clear()
            val code =
                LoadProgram.run(
                    config(),
                    file(governance),
                    noSecrets,
                    { throw SeedFailure("Login ou senha do administrador recusados.") },
                    output::add,
                    errors::add,
                )
            assertEquals(1, code)
            assertEquals(listOf("Login ou senha do administrador recusados."), output)
            assertNoPassword()
        }

    @Test
    fun unexpectedErrorShowsOnlyItsKind() =
        runTest {
            val gateway = FakeLoadGateway().apply { failOnCreate = 1 }
            gateway.failure = IllegalStateException("detalhe com $MARKED")
            assertEquals(1, run(gateway))
            assertEquals(
                "Falha inesperada (IllegalStateException). Rode de novo com o mesmo arquivo para completar.",
                output.last(),
            )
            assertNoPassword()
        }

    private companion object {
        const val MARKED = "Senha-Marcada-Admin-7319"
        const val MARKED_NEW = "Senha-Nova-Marcada-8642"
        const val UNPROCESSABLE = 422
    }
}
