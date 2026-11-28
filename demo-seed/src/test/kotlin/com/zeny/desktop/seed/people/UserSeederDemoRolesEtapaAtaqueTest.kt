package com.zeny.desktop.seed.people

import com.zeny.desktop.seed.cli.Secret
import com.zeny.desktop.seed.data.DemoCatalog
import com.zeny.desktop.seed.data.DemoRole
import com.zeny.desktop.seed.data.SeedReport
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Testador de etapa (M6 E09): a segunda execução do seed não reescreve nenhuma das duas roles de demo da Recepção (a
 * de setores, PF-01, e a de tipos de limpeza, PF-07), e a Recepcionista não ganha role repetida nem perde as suas.
 */
class UserSeederDemoRolesEtapaAtaqueTest {
    private val specs = DemoCatalog.build(LocalDate.of(2026, 11, 12)).users
    private val passwords =
        mapOf(
            DemoRole.MANAGER to Secret("Senha-Gerente-1"),
            DemoRole.RECEPTIONIST to Secret("Senha-Recepcao-2"),
            DemoRole.HOUSEKEEPER to Secret("Senha-Governanta-3"),
        )
    private val iam = FakeIam()

    private suspend fun seed() = UserSeeder(iam, iam, SeedReport()).seed(specs, passwords, Secret("482913"))

    private fun role(name: String) = iam.customRoles.values.single { it.name == name }

    @Test
    fun secondRunKeepsBothDemoRolesAtVersionOne() =
        runTest {
            seed()
            seed()
            seed()

            val departments = role("Consulta de setores (demo)")
            val cleaningTypes = role("Consulta de tipos de limpeza (demo)")
            assertEquals(1, departments.version, "a role de setores foi reescrita")
            assertEquals(1, cleaningTypes.version, "a role de tipos de limpeza foi reescrita")
            assertEquals(mapOf("housekeeping.config.read" to "ALL"), cleaningTypes.grants, "a concessão mudou")
            assertEquals(true, cleaningTypes.active)
            assertEquals(6, iam.ensureRoleCalls, "uma garantia por role de demo por execução")
            assertEquals(
                setOf("role-r", departments.id, cleaningTypes.id),
                iam.users.getValue("recepcao").roleIds,
                "a Recepcionista perdeu ou ganhou roles",
            )
        }

    /** A role de tipos de limpeza com a concessão alargada à mão volta à leitura só (o `ensureRole` reescreve). */
    @Test
    fun widenedCleaningTypesRoleIsNarrowedBackToTheRead() =
        runTest {
            seed()
            val cleaningTypes = role("Consulta de tipos de limpeza (demo)")
            cleaningTypes.grants = cleaningTypes.grants + ("housekeeping.config.manage" to "ALL")
            seed()

            assertEquals(mapOf("housekeeping.config.read" to "ALL"), role("Consulta de tipos de limpeza (demo)").grants)
            assertEquals(1, iam.customRoles.values.count { it.name == "Consulta de tipos de limpeza (demo)" })
        }
}
