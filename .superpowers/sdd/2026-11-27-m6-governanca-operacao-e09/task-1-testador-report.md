# Task 1 (M6 E09) - relatório do testador

Status: testes verdes.

## Causa
Confirmada por `git diff 25ed700..HEAD -- app/.../AppRoot.kt`: `HousekeepingArea` agora faz `roomsSource = source?.takeIf { "rooms.status.read" in permissions }`; com `emptySet()` e sem `housekeeping.tasks.read` cai em `Unavailable("Mapa indisponível nesta conexão.")` e o mapa nem nasce. Isso é exatamente a regra do brief (abas do mapa só com `rooms.status.read`); o código de produção está de acordo com o brief. Foi só a premissa de permissões dos testes.

## O que mudou (só `app/src/test/.../rooms/RoomMapShellAtaqueTest.kt`, 4 linhas)
- `emptySet()` por `setOf(ROOMS)` (`ROOMS = "rooms.status.read"`, constante já existente) nos 3 testes vermelhos (linhas 314, 345 e o helper `ActiveSessionAreaContent`, linha 669, usado por `sessionWithoutActiveStateOpensNoMapAndEndingClosesIt`).
- Também na linha 395 (`activeSessionDifferentFromShellSessionLeavesBoardEmptyAndOpensNoSubscription`): estava verde, mas com `emptySet()` passaria por vacuidade (sem permissão o mapa nunca abre, qualquer que fosse a sessão). Com `setOf(ROOMS)` ele volta a atacar o que declara (sessão diferente da da casca não abre assinatura).
Nenhuma asserção alterada, nenhum teste pulado ou removido.

## Verificação
`timeout 1200 ./gradlew :app:test --tests '*RoomMap*' --tests '*Areas*' --tests '*Housekeeping*' :app:ktlintCheck :app:detekt :app:detektTest`
Saída: `BUILD SUCCESSFUL in 1m 59s` (29 actionable tasks: 7 executed, 22 up-to-date). Contagem somada dos XML de `app/build/test-results/test` (inclui resultados anteriores de outras classes eventualmente presentes): ver linha abaixo.
Contagem: 260 testes, 0 falhas, 0 erros, 4 skipped (os 4 são dos checks ao vivo LiveRoomMapCheck e LiveServerAtaqueCheck, que só rodam com servidor; preexistentes, não tocados).
