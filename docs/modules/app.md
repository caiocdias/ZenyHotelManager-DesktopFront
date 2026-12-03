# Módulo `app`

A janela do desktop: o login, a troca de senha, a casca com o menu das áreas e uma pasta por área em `app/src/main/kotlin/com/zeny/desktop/app/` (`reception`, `reservations`, `folio`, `cashier`, `guests`, `housekeeping`, `checklists`, `schedule`, `endofday`, `maintenance`, `reports`, `management`, `notifications`…).

## Estrutura

- **Entrada.** `Main.kt:30` → `AppController` (`AppController.kt:50`), que segue o estado da sessão (`Login`, `PasswordChange`, `Shell`) → `AppRoot.kt`, que desenha a tela.
- **Porta para o servidor.** `ServerConnection` (`session/ServerConnection.kt:333`) é tudo o que o `app` usa do servidor. `CoreConnection` (`:523`) só repassa às fachadas do `core`. Cada área declara a sua porta (`ReceptionSource`, `CheckOutSource`…), implementada a partir da conexão, e os testes usam conexões e portas falsas.
- **Casca** (`shell/`). O `ShellState` (`shell/ShellState.kt:68`) lê o `me`, a data operacional, o nome do hotel e o turno de caixa. `Area` (`shell/Areas.kt`) diz que permissões mostram cada área no menu. As áreas sem tela ("(em breve)") aparecem só na casca de desenvolvimento (`ZENY_DEV_SHELL=1` ou `-Dzeny.devShell=true`).
- **Estado e tela.** Cada tela tem um *state holder* (`*State.kt`) com a lógica, testado sem UI, e um `*Screen.kt` ou `*Dialog.kt` em Compose. Os textos pt-BR de rótulos e mensagens ficam em `*Text.kt`.
- **TEF** (`tef/`). É a porta local do terminal da estação, separada do `core` porque o terminal não é o servidor ([ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md)). `TefTerminal` (`tef/TefTerminal.kt:13`) define as operações. `TefSimulator` (`tef/TefSimulator.kt:94`) é a única implementação. As tabelas de decisão por `outcome` e `code`, uma por endpoint, ficam em `tef/TefDecision.kt`.

## Regras e porquês

- **Permissões só da casca** ([ADR 0013](../adr/0013-fonte-unica-de-permissoes-por-sessao.md)). A área recebe o conjunto por parâmetro e não lê o `me`. Sem uma leitura boa do `me` não há área desenhada, e o conjunto não sobrevive à troca de sessão. Os *state holders* são lembrados pela chave `(source, sessionId)`. Uma mudança de papel vale a partir do próximo login.
- **Nada do `sdk` cru.** Os modelos gerados podem ser usados; as operações e o cliente HTTP, não (detekt `ForbiddenImport` e opt-in `@RawSdkAccess`, [ADR 0008](../adr/0008-fronteira-core-sdk.md)).
- **Tela com cara de produto.** Nada de JSON cru, código em inglês, UUID ou `version` à vista. Um valor de enum desconhecido aparece como "Outro (VALOR)".
- **Dado pessoal e de cartão.** Nunca aparecem em log, `toString` ou disco. O desktop nunca tem campo de número de cartão nem de CVV, nem em demonstração. Bandeira, 4 últimos e NSU não vão a log. O diário do TEF (`tef/TefJournal.kt`), nas preferências da estação, guarda só ids, valor, terminal e fase, o suficiente para desfazer na abertura seguinte uma operação interrompida.
- **Simulador TEF.** Liga só com `-Dzeny.tef.simulator=true` (`tef/TefStation.kt:13`), nunca por variável de ambiente. O pacote de produção nunca o liga.
- **Escritas.** Use a `Intent` do `core`. Mantenha a mesma intenção enquanto a escrita estiver em `UNKNOWN`, porque a repetição leva a mesma chave. Diante de `UNKNOWN_STORED`, mande conferir antes de refazer. Num `PUT`, o *state holder* guarda a leitura que abriu a edição e a passa à fachada ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md)).
- **Acerto da caução no check-out** ([ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 2). A conferência do assistente (`reception/CheckOutState.kt:449`) lê, por conta, as cauções integradas e os pedidos de recebimento `RECORDED`; só com caução `PENDING`/`AUTHORIZED` ou Pix `RECORDED` nasce o passo do acerto (`reception/DepositSettlementState.kt:113`), uma vez por abertura. Sem eles, as escritas e as leituras de antes seguem iguais e na mesma ordem (`CheckOutUnchangedTest`; [ADR 0020](../adr/0020-deteccao-do-acerto-da-caucao-no-check-out.md)), e a falha dessas leituras é falha da conferência: num servidor sem as rotas da rodada 7 do M0 o check-out fica bloqueado, por isso a leva só vai ao hotel com o servidor atualizado antes. O late enviado no acerto é o mesmo do check-out (`settledFee`), e o `LATE_CHECK_OUT_ALREADY_POSTED` oferece "Repetir" uma vez com o valor lançado (zero vai sem late). "Concluir" espera as capturas, as liberações e as devoluções sugeridas pedidas que ainda aguardam o provedor; a sugestão não pedida não segura (o check-out credor é o de antes).
- **Camareira fora.** Quem só tem `OWN` nas tarefas de governança não vê a área de tarefas no desktop ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md)).
- **Diálogos nativos nos testes.** O `FileDialog` lança sem tela e trava o teste com tela. Os testes de casca trocam as peças de arquivo por seletores falsos (`AppRoot.kt:176`).

## Testes

- **Unitários e de UI** ficam em `app/src/test/`, com o `compose.uiTest`. É o módulo mais lento: cerca de 2,5 min só de testes. Na verificação rápida, filtre com `--tests`.
- **Verificações ao vivo** (`Live*Check`). Rodam contra o `zeny-front` e gravam nele. Cada uma é pulada sem o seu opt-in `ZENY_LIVE_<ÁREA>=1` e exige `ZENY_LIVE_URL` e as credenciais pelo ambiente. O cabeçalho de cada classe traz o comando exato. Os opt-ins são entradas da tarefa `test` (`app/build.gradle.kts`), então trocar um opt-in roda os testes de novo; um opt-in novo precisa entrar ali também.
