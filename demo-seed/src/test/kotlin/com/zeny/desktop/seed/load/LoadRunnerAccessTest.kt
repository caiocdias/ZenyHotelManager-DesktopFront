package com.zeny.desktop.seed.load

import com.zeny.desktop.core.config.ServerUrl
import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.load.LoadRunnerFixtures.TEST_PASSWORD
import com.zeny.desktop.seed.load.LoadRunnerFixtures.TEST_PIN
import com.zeny.desktop.seed.load.LoadRunnerFixtures.access
import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.secrets
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** As seções de acesso e pessoal: roles com concessões e limites, usuários com segredos, colaboradores vinculados. */
class LoadRunnerAccessTest {
    /** O servidor com a role "Recepção", que o usuário do [access] cita com outras maiúsculas. */
    private fun gateway() =
        FakeLoadGateway().apply {
            roles += RoleFound("role-rec", "Recepção", listOf(GrantFound("frontdesk.read", "ALL", emptyList())), true)
        }

    private suspend fun load(
        gateway: FakeLoadGateway,
        json: String = access,
    ): LoadOutcome {
        val file = file(json)
        return LoadRunner(gateway, LoadReport()).run(file, secrets(file), checkOnly = false)
    }

    private fun statuses(outcome: LoadOutcome) =
        assertIs<LoadOutcome.Done>(outcome).report.entries().associate { it.path to it.status }

    @Test
    fun newRoleIsCreatedWithExactlyTheGrantsAndLimitsOfTheFile() =
        runTest {
            val gateway = gateway()
            assertEquals("criado", statuses(load(gateway))["$.roles[0]"])
            val role = gateway.createdRoles.single()
            assertEquals("Governança", role.name)
            assertEquals("Equipe de governança", role.description)
            assertEquals(
                listOf(
                    GrantLoad("housekeeping.tasks.read", "ALL", emptyList()),
                    GrantLoad(
                        "folio.discount",
                        "OWN",
                        listOf(LimitLoad("maxPercent", BigDecimal("10.5"), false), LimitLoad("maxAmount", null, true)),
                    ),
                ),
                role.grants,
            )
        }

    @Test
    fun existingRoleByNameActiveOrNotIsNotTouched() =
        runTest {
            val same =
                listOf(
                    GrantFound("folio.discount", "OWN", listOf(LimitFound("maxAmount", null, true), maxPercent())),
                    GrantFound("housekeeping.tasks.read", "ALL", emptyList()),
                )
            for ((active, grants, expected) in listOf(
                Triple(true, same, "já existia"),
                Triple(false, same, "já existia (inativo)"),
                Triple(true, same.take(1), "já existia (diferente do arquivo, não alterado)"),
            )) {
                val gateway = gateway().apply { roles += RoleFound("role-gov", "GOVERNANÇA", grants, active) }
                // a role desativada não vai ao usuário novo (a fase 2 a recusa): o arquivo fica só com a role
                val json = if (active) access else access.substringBefore(",\n  \"users\"") + "\n}"
                assertEquals(expected, statuses(load(gateway, json))["$.roles[0]"], "ativa=$active")
                assertTrue(gateway.createdRoles.isEmpty())
                if (active) assertEquals(listOf("role-gov", "role-rec"), gateway.createdUsers.single().roleIds)
            }
        }

    @Test
    fun grantRefusedByTheServerBecomesOnePortugueseLineWithThePath() =
        runTest {
            for ((status, code) in listOf(403 to "GRANT_EXCEEDS_OWN_PERMISSIONS", 422 to "INVALID_GRANT")) {
                val gateway =
                    gateway().apply {
                        failOnCreate = 2 // a 1a criação é o setor; a 2a, a role
                        failure = ApiError.Problem(status, code, "detalhe do servidor", emptyList())
                    }
                val output = mutableListOf<String>()
                val file = file(access)
                val exit =
                    LoadProgram.run(
                        config(),
                        file,
                        secrets(file),
                        { LoadAdmin(gateway) {} },
                        output::add,
                        output::add,
                    )
                assertEquals(1, exit)
                val last = output.last()
                assertTrue(last.startsWith("Falha em $.roles[0]: "), last)
                assertTrue(last.contains("(HTTP $status)"), last)
                assertFalse(last.contains("detalhe do servidor"), last)
                assertTrue(gateway.createdUsers.isEmpty(), "o usuário não é criado depois da recusa")
            }
        }

    @Test
    fun newUserIsCreatedWithTheSecretsOfTheVariablesAndTheRolesOfTheFile() =
        runTest {
            val gateway = gateway()
            assertEquals("criado", statuses(load(gateway))["$.users[0]"])
            val user = gateway.createdUsers.single()
            assertEquals("camareira.exemplo", user.login)
            assertEquals("Pessoa Exemplo Um", user.name)
            assertEquals(Secret(TEST_PASSWORD), user.password)
            assertEquals(Secret(TEST_PIN), user.pin)
            val created = gateway.roles.single { it.name == "Governança" }.id
            assertEquals(listOf(created, "role-rec"), user.roleIds)
        }

    @Test
    fun existingUserIsNeverTouched() =
        runTest {
            for ((active, expected) in listOf(true to "já existia", false to "já existia (inativo)")) {
                val gateway = gateway().apply { users += UserFound("user-1", "CAMAREIRA.Exemplo", active) }
                val withoutEmployees = access.substringBefore(",\n  \"employees\"") + "\n}"
                val report = statuses(load(gateway, withoutEmployees))
                assertEquals(expected, report["$.users[0]"])
                assertTrue(gateway.createdUsers.isEmpty())
                assertFalse(gateway.writes.any { it.contains("User") }, "${gateway.writes}")
            }
        }

    @Test
    fun roleCitedByAUserThatIsNeitherInTheFileNorOnTheServerIsRefusedBeforeWriting() =
        runTest {
            val gateway = FakeLoadGateway()
            val outcome = load(gateway)
            val errors = assertIs<LoadOutcome.Refused>(outcome).errors
            assertEquals(listOf("$.users[0].roles[1]"), errors.map { it.path })
            assertEquals("A role não está no arquivo nem no servidor.", errors.single().message)
            assertTrue(gateway.writes.isEmpty(), "${gateway.writes}")
        }

    @Test
    fun newUserWithARoleInactiveOnTheServerIsRefusedBeforeWriting() =
        runTest {
            val gateway = gateway().apply { roles.replaceAll { it.copy(active = false) } }
            val errors = assertIs<LoadOutcome.Refused>(load(gateway)).errors
            assertEquals(listOf("$.users[0].roles[1]"), errors.map { it.path })
            assertEquals(
                "A role está desativada no servidor e não concede nada; reative-a no app ou tire-a do usuário novo.",
                errors.single().message,
            )
            assertTrue(gateway.writes.isEmpty(), "${gateway.writes}")
            val existing = gateway.apply { users += UserFound("user-1", "camareira.exemplo", true) }
            assertIs<LoadOutcome.Done>(load(existing), "o usuário existente não é alterado")
        }

    @Test
    fun missingSecretOfANewUserIsRefusedBeforeWritingAndOfAnExistingUserIsNotNeeded() =
        runTest {
            val file = file(access)
            val withoutPin = secrets(file, LoadRunnerFixtures.accessEnv - "ZENY_LOAD_USER_CAM_PIN")
            val gateway = gateway()
            val errors = assertIs<LoadOutcome.Refused>(LoadRunner(gateway, LoadReport()).run(file, withoutPin, false))
            assertEquals(
                listOf(LoadError("$.users[0].pinEnv", "A variável ZENY_LOAD_USER_CAM_PIN não está definida.")),
                errors.errors,
            )
            assertTrue(gateway.writes.isEmpty(), "${gateway.writes}")
            val existing = gateway.apply { users += UserFound("user-1", "camareira.exemplo", true) }
            val none = secrets(file, emptyMap())
            assertIs<LoadOutcome.Done>(LoadRunner(existing, LoadReport()).run(file, none, false))
        }

    @Test
    fun permissionOrLimitKeyOutsideTheCatalogIsRefusedWithThePathBeforeWriting() =
        runTest {
            val gateway =
                gateway().apply {
                    permissions.removeAll { it.code == "housekeeping.tasks.read" }
                    permissions.replaceAll {
                        if (it.code == "folio.discount") it.copy(limitKeys = listOf("maxPercent")) else it
                    }
                }
            val errors = assertIs<LoadOutcome.Refused>(load(gateway)).errors
            assertEquals(
                listOf("$.roles[0].grants[0].permission", "$.roles[0].grants[1].limits[1].key"),
                errors.map { it.path },
            )
            assertEquals(
                listOf(
                    "A permissão não está no catálogo do servidor (GET /permissions).",
                    "A chave de limite não é aceita por esta permissão no catálogo do servidor.",
                ),
                errors.map { it.message },
            )
            assertTrue(gateway.writes.isEmpty(), "${gateway.writes}")
        }

    @Test
    fun catalogIsReadOnlyWhenTheFileHasRoles() =
        runTest {
            val gateway = gateway()
            load(gateway, LoadRunnerFixtures.finance)
            assertEquals(0, gateway.permissionReads)
            load(gateway)
            assertEquals(1, gateway.permissionReads)
        }

    @Test
    fun employeeLinkedToTheUserIsCreatedAfterTheUser() =
        runTest {
            val gateway = gateway()
            val report = statuses(load(gateway))
            assertEquals("criado", report["$.employees[0]"])
            assertEquals("criado", report["$.employees[1]"])
            val writes = gateway.writes
            assertTrue(writes.indexOf("createUser") < writes.indexOf("createEmployee"), "$writes")
            val userId = gateway.users.single().id
            val laundry = gateway.departments.single { it.name == "Lavanderia" }.id
            assertEquals(
                listOf(
                    EmployeeWrite("dep-hk", "Pessoa Exemplo Um", "Camareira", "um@exemplo.invalid", null, userId),
                    EmployeeWrite(laundry, "Pessoa Exemplo Dois", "Lavadeira", null, null, null),
                ),
                gateway.createdEmployees,
            )
        }

    @Test
    fun existingEmployeeByTheLinkOrByDepartmentAndNameIsNotDuplicated() =
        runTest {
            val gateway = gateway()
            load(gateway)
            val created = gateway.writes.size
            val second = statuses(load(gateway))
            assertEquals(created, gateway.writes.size, "a 2a execução não escreve")
            assertEquals("já existia", second["$.employees[0]"])
            assertEquals("já existia", second["$.employees[1]"])
            assertEquals("já existia", second["$.users[0]"])
            assertEquals("já existia", second["$.roles[0]"])

            val byLink =
                gateway().apply {
                    users += UserFound("user-1", "camareira.exemplo", true)
                    employees += EmployeeFound("emp-1", "dep-rec", "Outro nome", "user-1", true)
                    employees += EmployeeFound("emp-2", "dep-hk", "PESSOA EXEMPLO UM", null, false)
                }
            val report = statuses(load(byLink))
            assertEquals("já existia", report["$.employees[0]"], "pelo vínculo, mesmo em outro setor")
            assertEquals(1, byLink.createdEmployees.size, "só o colaborador da Lavanderia é novo")
        }

    @Test
    fun employeeAmbiguousOrLinkedToAnInactiveUserIsRefusedBeforeWriting() =
        runTest {
            val gateway =
                gateway().apply {
                    users += UserFound("user-1", "camareira.exemplo", false)
                    employees += EmployeeFound("emp-1", "dep-rec", "Pessoa Exemplo Três", null, true)
                    employees += EmployeeFound("emp-2", "dep-rec", "pessoa exemplo três", null, false)
                }
            val json =
                access.replace(
                    "\"position\": \"Lavadeira\" }",
                    """
                    "position": "Lavadeira" },
                    { "department": "RECEPTION", "name": "Pessoa Exemplo Três", "position": "Recepcionista" },
                    {
                      "department": "Inexistente", "name": "Pessoa Exemplo Quatro", "position": "Auxiliar",
                      "userLogin": "ninguem.exemplo"
                    }
                    """.trimIndent(),
                )
            val errors = assertIs<LoadOutcome.Refused>(load(gateway, json)).errors
            assertEquals(
                listOf(
                    "$.employees[0].userLogin",
                    "$.employees[2].name",
                    "$.employees[3].department",
                    "$.employees[3].userLogin",
                ),
                errors.map { it.path },
            )
            assertTrue(gateway.writes.isEmpty(), "${gateway.writes}")
        }

    @Test
    fun reportMessagesAndToStringNeverCitePersonNamesNorLogins() =
        runTest {
            val gateway = gateway()
            val file = file(access)
            val outcome = LoadRunner(gateway, LoadReport()).run(file, secrets(file), checkOnly = false)
            val refused = LoadRunner(FakeLoadGateway(), LoadReport()).run(file, secrets(file), checkOnly = false)
            val all =
                listOf(
                    assertIs<LoadOutcome.Done>(outcome).report.lines().joinToString("\n"),
                    assertIs<LoadOutcome.Refused>(refused).errors.joinToString("\n"),
                    file.users.joinToString(),
                    file.employees.joinToString(),
                    gateway.users.joinToString(),
                    gateway.employees.joinToString(),
                    gateway.createdEmployees.joinToString(),
                    gateway.createdUsers.joinToString(),
                ).joinToString("\n")
            for (personal in listOf(
                "camareira.exemplo",
                "Pessoa Exemplo",
                "um@exemplo.invalid",
                TEST_PASSWORD,
                TEST_PIN,
            )) {
                assertFalse(all.contains(personal, ignoreCase = true), "cita dado pessoal ou segredo")
            }
        }

    private fun maxPercent() = LimitFound("maxPercent", BigDecimal("10.50"), false)

    private fun config() =
        LoadConfig(
            server = ServerUrl.parse("http://localhost:8080")!!,
            adminLogin = "admin",
            adminPassword = Secret("senha-do-admin-de-teste"),
            adminNewPassword = null,
            file = Path.of("carga.json"),
            checkOnly = false,
        )
}
