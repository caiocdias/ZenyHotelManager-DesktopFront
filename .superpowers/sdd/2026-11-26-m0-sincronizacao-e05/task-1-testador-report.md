# Testador: adaptação do SdkAttackTest (M0 E05, Task 1)

Mudou só `sdk/src/test/kotlin/com/zeny/desktop/sdk/SdkAttackTest.kt`, em `everyOperationInTheContractHasAGeneratedMethod`: contagem 376 -> 415 e lista de classes com `Maintenance`, `Payments` e `Reporting`. As asserções (contrato == métodos == prepares) ficaram intactas. `SdkPatchOperationAttackTest` não foi tocado.

Comando: `timeout 1500 ./gradlew :sdk:test :sdk:ktlintCheck :sdk:detekt`
Saída: `BUILD SUCCESSFUL in 17s` (11 actionable tasks: 6 executed, 5 up-to-date).
