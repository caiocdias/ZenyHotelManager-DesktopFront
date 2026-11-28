package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.noSecrets
import com.zeny.desktop.seed.load.LoadRunnerFixtures.only
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Ataques do testador à fase 3: mescla de créditos, `412` e chaves naturais sem diferenciar maiúsculas. */
class LoadRunnerAttackTest {
    private val gateway =
        FakeLoadGateway().apply {
            val checkout = type("CHECKOUT")
            checkout.type =
                checkout.type.copy(
                    credits = listOf(CreditFound("rt-std", 2), CreditFound("rt-lux", 4), CreditFound("rt-master", 5)),
                )
            checkout.version = 7
        }

    private fun checkout(credits: String) =
        only(
            """"cleaningTypes": [ { "code": "CHECKOUT", "name": "Limpeza de saída", "defaultPriority": 2,
               "requiresInspection": false, "credits": $credits } ]""",
        )

    private suspend fun load(json: String): LoadOutcome =
        LoadRunner(gateway, LoadReport()).run(file(json), noSecrets, false)

    private fun statuses(outcome: LoadOutcome) =
        assertIs<LoadOutcome.Done>(outcome).report.entries().associate { it.path to it.status }

    @Test
    fun roomTypeWrittenInLowercaseReplacesTheReadLineInsteadOfAddingASecondOne() =
        runTest {
            load(checkout("""[ { "roomType": "std", "credits": 9 } ]"""))
            assertEquals(
                listOf(CreditFound("rt-std", 9), CreditFound("rt-lux", 4), CreditFound("rt-master", 5)),
                gateway.updates
                    .single()
                    .third.credits,
            )
        }

    @Test
    fun preconditionFailedWhenTheConcurrentEditAlreadyHasTheFileValuesDoesNotPutAgain() =
        runTest {
            var concurrent = true
            gateway.beforeUpdate = { found ->
                if (concurrent) {
                    concurrent = false
                    found.type =
                        found.type.copy(
                            credits =
                                listOf(CreditFound("rt-std", 2), CreditFound("rt-lux", 6), CreditFound("rt-master", 5)),
                        )
                    found.version++
                }
            }
            load(checkout("""[ { "roomType": "LUX", "credits": 6 } ]"""))
            assertEquals(listOf("\"v7\""), gateway.updates.map { it.second })
        }

    @Test
    fun preconditionFailedNeverResendsTheOldBodyAndKeepsTheLineAddedConcurrently() =
        runTest {
            var concurrent = true
            gateway.beforeUpdate = { found ->
                if (concurrent) {
                    concurrent = false
                    found.type = found.type.copy(credits = listOf(CreditFound("rt-other", 1)))
                    found.version++
                }
            }
            load(checkout("""[ { "roomType": "LUX", "credits": 6 } ]"""))
            val retry = gateway.updates[1]
            assertEquals("\"v8\"", retry.second)
            assertEquals(listOf(CreditFound("rt-other", 1), CreditFound("rt-lux", 6)), retry.third.credits)
            val stored = gateway.type("CHECKOUT").type.credits
            assertEquals(listOf(CreditFound("rt-other", 1), CreditFound("rt-lux", 6)), stored)
        }

    @Test
    fun employeeExistingByDepartmentAndNameInOtherCaseIsNotCreatedAgain() =
        runTest {
            gateway.employees += EmployeeFound("emp-1", "dep-hk", "PESSOA EXEMPLO", null, true)
            val json =
                only(
                    """"employees": [
                       { "department": "GOVERNANÇA", "name": "pessoa exemplo", "position": "Camareira" } ]""",
                )
            val outcome = load(json)
            assertTrue(gateway.createdEmployees.isEmpty(), "${gateway.writes}")
            assertEquals("já existia", statuses(outcome)["$.employees[0]"])
        }

    @Test
    fun employeeLinkedToAnExistingUserWrittenInOtherCaseIsNotCreatedAgain() =
        runTest {
            gateway.users += UserFound("user-1", "Camareira.Exemplo", true)
            gateway.employees += EmployeeFound("emp-1", "dep-rec", "Outro nome", "user-1", true)
            val json =
                only(
                    """"employees": [ { "department": "HOUSEKEEPING", "name": "Pessoa Exemplo", "position": "Camareira",
                       "userLogin": "CAMAREIRA.EXEMPLO" } ]""",
                )
            load(json)
            assertTrue(gateway.createdEmployees.isEmpty(), "${gateway.writes}")
        }

    @Test
    fun roleWithTheSameGrantsInOtherOrderAndLimitScaleIsReportedAsExisting() =
        runTest {
            gateway.roles +=
                RoleFound(
                    "role-1",
                    "GOVERNANÇA",
                    listOf(
                        GrantFound(
                            "folio.discount",
                            "OWN",
                            listOf(LimitFound("maxPercent", BigDecimal("10.5000"), false)),
                        ),
                        GrantFound("housekeeping.tasks.read", "ALL", emptyList()),
                    ),
                    true,
                )
            val json =
                only(
                    """"roles": [ { "name": "Governança", "description": "",
                       "grants": [
                         { "permission": "housekeeping.tasks.read", "scope": "ALL", "limits": [] },
                         { "permission": "folio.discount", "scope": "OWN",
                           "limits": [ { "key": "maxPercent", "max": "10.5" } ] }
                       ] } ]""",
                )
            val outcome = load(json)
            assertTrue(gateway.createdRoles.isEmpty())
            assertEquals("já existia", statuses(outcome)["$.roles[0]"])
        }
}
