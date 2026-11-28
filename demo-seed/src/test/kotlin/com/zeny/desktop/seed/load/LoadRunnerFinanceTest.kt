package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.finance
import com.zeny.desktop.seed.load.LoadRunnerFixtures.noSecrets
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** As seções de caixa: pontos de caixa por nome e códigos de lançamento por código, criados uma vez só. */
class LoadRunnerFinanceTest {
    private suspend fun load(gateway: FakeLoadGateway) =
        assertIs<LoadOutcome.Done>(LoadRunner(gateway, LoadReport()).run(file(finance), noSecrets, checkOnly = false))
            .report
            .entries()
            .associate { it.path to it.status }

    @Test
    fun eachIsCreatedOnceAndTheSecondRunCreatesNothing() =
        runTest {
            val gateway = FakeLoadGateway()
            assertEquals(
                mapOf(
                    "$.cashPoints[0]" to "criado",
                    "$.transactionCodes[0]" to "criado",
                    "$.transactionCodes[1]" to "criado",
                ),
                load(gateway),
            )
            assertEquals(listOf("createCashPoint", "createTransactionCode", "createTransactionCode"), gateway.writes)
            val writes = gateway.writes.size
            assertEquals(
                mapOf(
                    "$.cashPoints[0]" to "já existia",
                    "$.transactionCodes[0]" to "já existia",
                    "$.transactionCodes[1]" to "já existia",
                ),
                load(gateway),
            )
            assertEquals(writes, gateway.writes.size, "a 2a execução não cria nada")
        }

    @Test
    fun explicitFieldsAndTheRateAsBigDecimalGoToTheServer() =
        runTest {
            val gateway = FakeLoadGateway()
            load(gateway)
            assertEquals(false, gateway.createdCashPoints.single().blindClose)
            val (frigobar, multa) = gateway.createdTransactionCodes
            assertEquals(BigDecimal("12.5"), frigobar.serviceChargeRate)
            assertEquals(true, frigobar.serviceChargeApplies)
            assertEquals("Consumo", frigobar.fiscalClassification)
            assertEquals(false, multa.serviceChargeApplies)
            assertNull(multa.serviceChargeRate)
        }

    @Test
    fun existingByNameIgnoringCaseOrByCodeIncludingInactiveIsNotRecreated() =
        runTest {
            val gateway =
                FakeLoadGateway().apply {
                    cashPoints += CashPointFound("cp-1", "RECEPÇÃO", blindClose = false, active = false)
                    transactionCodes +=
                        TransactionCodeFound(
                            "tc-1",
                            "FRIGOBAR",
                            "Frigobar",
                            "CHARGE",
                            "FOOD_BEVERAGE",
                            true,
                            BigDecimal("12.50"),
                            "Consumo",
                            active = false,
                        )
                    transactionCodes +=
                        TransactionCodeFound(
                            "tc-2",
                            "MULTA",
                            "Multa antiga",
                            "PENALTY",
                            "FEES",
                            false,
                            null,
                            null,
                            true,
                        )
                }
            assertEquals(
                mapOf(
                    "$.cashPoints[0]" to "já existia (inativo)",
                    "$.transactionCodes[0]" to "já existia (inativo)",
                    "$.transactionCodes[1]" to "já existia (diferente do arquivo, não alterado)",
                ),
                load(gateway),
            )
            assertTrue(gateway.writes.isEmpty(), "${gateway.writes}")
        }

    @Test
    fun cashPointWithAnotherBlindCloseIsReportedAndNotChanged() =
        runTest {
            val gateway =
                FakeLoadGateway().apply { cashPoints += CashPointFound("cp-1", "Recepção", blindClose = true, true) }
            assertEquals("já existia (diferente do arquivo, não alterado)", load(gateway)["$.cashPoints[0]"])
            assertTrue(gateway.createdCashPoints.isEmpty())
        }
}
