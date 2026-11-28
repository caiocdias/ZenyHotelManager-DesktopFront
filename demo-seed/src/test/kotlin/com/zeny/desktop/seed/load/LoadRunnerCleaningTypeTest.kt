package com.zeny.desktop.seed.load

import com.zeny.desktop.core.error.ApiError
import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.noSecrets
import com.zeny.desktop.seed.load.LoadRunnerFixtures.only
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * O tipo de limpeza existente (inclusive de sistema): créditos mesclados sem remover linha lida, modelo vinculado só
 * quando o arquivo o define, os demais campos com o valor lido (ADR 0016) e o `412` relido e mesclado de novo.
 */
class LoadRunnerCleaningTypeTest {
    private val gateway =
        FakeLoadGateway().apply {
            val checkout = type("CHECKOUT")
            checkout.type =
                checkout.type.copy(
                    linenChangeEveryNights = 3,
                    checklistTemplateId = "tpl-old",
                    credits = listOf(CreditFound("rt-std", 2), CreditFound("rt-lux", 4), CreditFound("rt-master", 5)),
                )
            checkout.version = 7
        }

    private fun checkoutFile(
        name: String = "Limpeza de saída",
        priority: Int = 2,
        inspection: Boolean = false,
        credits: String = """[ { "roomType": "LUX", "credits": 6 } ]""",
    ) = only(
        """"cleaningTypes": [ { "code": "CHECKOUT", "name": "$name", "defaultPriority": $priority,
           "requiresInspection": $inspection, "credits": $credits } ]""",
    )

    private suspend fun load(json: String): LoadOutcome =
        LoadRunner(gateway, LoadReport()).run(file(json), noSecrets, false)

    private fun status(outcome: LoadOutcome) =
        assertIs<LoadOutcome.Done>(outcome)
            .report
            .entries()
            .single()
            .status

    @Test
    fun creditsAreMergedAndEveryOtherFieldGoesWithTheReadValue() =
        runTest {
            val outcome = load(checkoutFile())
            val (id, etag, body) = gateway.updates.single()
            assertEquals("ct-checkout", id)
            assertEquals("\"v7\"", etag)
            assertEquals(
                CleaningTypeWrite(
                    code = "CHECKOUT",
                    name = "Limpeza de saída",
                    defaultPriority = 2,
                    requiresInspection = false,
                    linenChangeEveryNights = 3,
                    checklistTemplateId = "tpl-old",
                    credits = listOf(CreditFound("rt-std", 2), CreditFound("rt-lux", 6), CreditFound("rt-master", 5)),
                ),
                body,
            )
            assertEquals("atualizado", status(outcome))
        }

    @Test
    fun absentTemplateResendsTheReadNullLink() =
        runTest {
            val checkout = gateway.type("CHECKOUT")
            checkout.type = checkout.type.copy(checklistTemplateId = null)
            load(checkoutFile())
            assertEquals(
                null,
                gateway.updates
                    .single()
                    .third.checklistTemplateId,
            )
        }

    @Test
    fun divergentFieldsGoWithTheReadValueAndTheReportNamesThem() =
        runTest {
            val outcome = load(checkoutFile(name = "Saída", priority = 4, inspection = true))
            val body = gateway.updates.single().third
            assertEquals(
                Triple("Limpeza de saída", 2, false),
                Triple(body.name, body.defaultPriority, body.requiresInspection),
            )
            assertEquals(
                "atualizado; campos do arquivo ignorados: name, defaultPriority, requiresInspection",
                status(outcome),
            )
        }

    @Test
    fun divergentFieldsWithoutAnythingToMergeAreReportedWithoutPut() =
        runTest {
            val outcome = load(checkoutFile(name = "Saída", credits = """[ { "roomType": "LUX", "credits": 4 } ]"""))
            assertEquals(emptyList(), gateway.updates)
            assertEquals("já existia (diferente do arquivo, não alterado)", status(outcome))
        }

    @Test
    fun secondRunWithoutDifferenceDoesNotPut() =
        runTest {
            load(checkoutFile())
            assertEquals("já existia", status(load(checkoutFile())))
            assertEquals(1, gateway.updates.size)
        }

    @Test
    fun preconditionFailedRereadsMergesAgainAndRetriesOnce() =
        runTest {
            var concurrent = true
            gateway.beforeUpdate = { found ->
                if (concurrent) {
                    concurrent = false
                    found.type = found.type.copy(credits = found.type.credits + CreditFound("rt-new", 1))
                    found.version++
                }
            }
            val outcome = load(checkoutFile())
            assertEquals(listOf("\"v7\"", "\"v8\""), gateway.updates.map { it.second })
            assertEquals(
                listOf(
                    CreditFound("rt-std", 2),
                    CreditFound("rt-lux", 6),
                    CreditFound("rt-master", 5),
                    CreditFound("rt-new", 1),
                ),
                gateway.updates[1].third.credits,
            )
            assertEquals("atualizado", status(outcome))
        }

    @Test
    fun preconditionFailedWhoseRereadAlreadyHasTheFileValuesIsReportedAsExisting() =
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
            val outcome = load(checkoutFile())
            assertEquals(1, gateway.updates.size, "sem o segundo PUT")
            assertEquals("já existia", status(outcome))
        }

    @Test
    fun secondPreconditionFailedGivesUp() =
        runTest {
            gateway.beforeUpdate = { it.version++ }
            val e = assertFailsWith<LoadWriteFailure> { load(checkoutFile()) }
            assertEquals("$.cleaningTypes[0]", e.path)
            assertIs<ApiError.PreconditionFailed>(e.error)
            assertEquals(2, gateway.updates.size)
        }

    @Test
    fun inactiveSystemTypeIsMergedWithoutReactivation() =
        runTest {
            val outcome =
                load(
                    only(
                        """"cleaningTypes": [ { "code": "TURNDOWN", "name": "Abertura de cama", "defaultPriority": 2,
                           "requiresInspection": false, "credits": [ { "roomType": "STD", "credits": 1 } ] } ]""",
                    ),
                )
            assertEquals(
                listOf(CreditFound("rt-std", 1)),
                gateway.updates
                    .single()
                    .third.credits,
            )
            assertEquals(false, gateway.type("TURNDOWN").type.active)
            assertEquals("atualizado (inativo)", status(outcome))
        }
}
