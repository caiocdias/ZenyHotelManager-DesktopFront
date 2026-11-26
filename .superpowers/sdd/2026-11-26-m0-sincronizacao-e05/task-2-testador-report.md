# Task 2 (M0 E05): adaptação dos testes do testador ao ADR 0016

Mudou (só testes):
- BookingsFacadeAtaqueTest.kt: changeInput() passa `expectedArrivalTime = null`.
- SyncE04AttackTest.kt: change() passa `expectedArrivalTime = "14:00:00"`; o teste de alteração com listas vazias ganhou a asserção de que o corpo traz `expectedArrivalTime` = "14:00:00". Nenhuma asserção afrouxada; nenhum corpo JSON inteiro era comparado.

Comando: `timeout 1500 ./gradlew :core:test :core:ktlintCheck :core:detekt :app:compileTestKotlin`
Saída: BUILD SUCCESSFUL in 26s (24 actionable tasks: 6 executed, 18 up-to-date); :app:compileTestKotlin ok.
Testes de :core: 1520 executados, 0 falhas.
