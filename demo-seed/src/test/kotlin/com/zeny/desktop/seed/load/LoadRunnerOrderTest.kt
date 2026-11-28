package com.zeny.desktop.seed.load

import com.zeny.desktop.seed.load.LoadRunnerFixtures.file
import com.zeny.desktop.seed.load.LoadRunnerFixtures.secrets
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A ordem da fase 3, das dependências: governança primeiro, depois acesso, pessoal e caixa. */
class LoadRunnerOrderTest {
    @Test
    fun phaseThreeWritesInTheOrderOfTheDependencies() =
        runTest {
            val gateway = FakeLoadGateway()
            val file = file(LoadSamples.full)
            val env =
                mapOf("ZENY_LOAD_USER_GOV_PASSWORD" to "provisoria-de-teste-2", "ZENY_LOAD_USER_GOV_PIN" to "1234")
            assertIs<LoadOutcome.Done>(LoadRunner(gateway, LoadReport()).run(file, secrets(file, env), false))
            assertEquals(
                listOf(
                    "createDepartment",
                    "createShift",
                    "createChecklistTemplate",
                    "publishChecklistTemplate",
                    "updateCleaningType",
                    "createScheduledCleaning",
                    "createScheduledCleaning",
                    "createRole",
                    "createUser",
                    "createEmployee",
                    "createCashPoint",
                    "createTransactionCode",
                ),
                gateway.writes,
            )
        }
}
