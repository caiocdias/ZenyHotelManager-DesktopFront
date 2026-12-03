# M8 E12 — Caução integrada por cartão no check-in e no walk-in — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; não há passo a passo nem código aqui, só o contrato.

**Goal:** no check-in de uma reserva e no walk-in, a recepção escolhe a caução por cartão no terminal (Smart POS ou TEF da estação), pedida na mesma transação pelo campo `deposit`; depois do check-in, o diálogo acompanha a caução (Smart POS, pela releitura) ou passa a pré-autorização no terminal TEF e a reporta (E11). Sem terminal, sem TEF ou sem `billing.payments.receive`, os dois diálogos ficam como hoje.

**Architecture:** o `core` ganha `StayDepositInput`, opcional em `CheckInInput` e `WalkInInput`, mapeado para `StayDepositRequest` (`method` `CARD`, `card.mode` e, só no Smart POS, `card.terminal`), sem `preAuthorization` nem `expiresInMinutes`. O `app` ganha, em `reception/`, um *state holder* da opção (`StayDepositOptionState`) e um do acompanhamento depois do check-in (`StayDepositFollowUpState`), que reaproveitam da conta (E10 e E11) a lista de terminais (`ReceiptRequestSource.cardTerminals`), a leitura da caução (`CardAuthorizationSource.get`), os textos (`CardAuthorizationText`) e a operação TEF (`TefCautionRun` e `TefSaleFlow.runPreAuthorization`). As portas chegam pelo `FolioWiring` que o `AppRoot` já monta para a recepção.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do contrato (`sdk`), JUnit 5, WireMock do `zeny-front` (provedor falso, E01/E09), simulador TEF (E03/E11).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E12 — Caução integrada por cartão no check-in e no walk-in" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0014, 0017, 0018 e 0019 (item 3); contrato `api/openapi.yaml` (`POST /api/v1/reservations/{id}/check-in`, `POST /api/v1/walk-ins`; schemas `CheckInRequest`, `WalkInRequest`, `StayDepositRequest`, `StayDepositCardRequest`, `StayDepositResponse`).

**Riscos:** dado pessoal ou segredo (terminal, NSU da pré-autorização, bandeira e 4 últimos lidos depois do check-in; ADR 0017); cálculo de valor monetário (o valor da caução digitado vira o `amount` enviado); concorrência (releitura de 5 s e operação TEF correndo depois do check-in, com o diálogo fechando; repetição do check-in com resultado desconhecido).

## Global Constraints

- Nada de JSON ou `code` cru na tela; `StayDepositResponse.method` desconhecido não derruba o diálogo (o check-in está feito; o diálogo diz "Caução pedida; confira na conta.").
- Uma `Idempotency-Key` por intenção: a caução (modo, terminal, valor) faz parte da intenção do check-in e do walk-in; mudar qualquer um deles gera outra `Intent`; a repetição depois de resultado desconhecido reaproveita a mesma.
- As features falam com o servidor só pelo `core` (ADR 0008). O terminal TEF é a porta do `app` (ADR 0017), pela `TefDesk` da sessão.
- Cartão (ADR 0017): a opção só acrescenta o campo de valor (modo e terminal são escolhas, não texto); nenhum campo de número de cartão ou CVV. Terminal, NSU, autorização, bandeira e 4 últimos não vão para log, preferências nem `toString` (nem de `StayDepositInput`, `CheckInInput`, `WalkInInput` ou dos *state holders*).
- Hotel em produção: sem `billing.payments.receive`, ou sem terminal Smart POS na lista do servidor e sem TEF na estação (`TefStation.available`), ou sem as portas no `FolioWiring`, o diálogo de check-in e o de walk-in são os de hoje (mesmos nós de tela, mesmo corpo enviado, sem `deposit`).
- Corpo (ADR 0014, item 2): sem a opção, `deposit` fica `Option.Undefined` (o campo é anulável e sem padrão); com a opção, nunca vai `preAuthorization`. `expiresInMinutes` não é enviado (a janela é a do modo no servidor), como nos pedidos das E02, E03, E10 e E11.
- Valor: mesma regra do `MoneyInput` da E10 (texto decimal pt-BR, até 2 casas, de 0,01 a 1.000.000,00), validada antes de enviar; inválido desabilita o "Confirmar" com o erro no campo.
- A caução Pix no check-in fica fora (espera o `PF-12`); nenhum controle de Pix aparece.
- UI em pt-BR, código em inglês. Nenhuma dependência nova.
- Comandos com `timeout` explícito; nenhum laço de espera; nunca `./gradlew --stop`.

## Review Focus

1. **Check-in com resultado desconhecido e caução pedida** (rede cai depois do envio): a repetição leva a mesma chave e o mesmo `deposit`; nenhuma segunda caução nasce. Teste na Task 2 (o corpo e a `Intent` da repetição são iguais).
2. **Diálogo fechado durante o acompanhamento** (releitura Smart POS ou operação TEF em andamento): fechar para a releitura; a operação TEF segue a regra do `TefCautionRun` (antes da escolha, cancela no simulador; com o reporte em voo, termina), e nenhum check-in é repetido. Teste na Task 2.
3. **Recusa do `deposit` depois de o operador mudar a escolha** (por exemplo, `CARD_TERMINAL_UNKNOWN` com o terminal removido do servidor): a lista de terminais é relida e o terminal fica marcado; a reserva continua como estava (nenhum `onChanged`, `done` nulo). Teste na Task 2.
4. **Leitura da lista de terminais que falha** (403, 5xx, rede) ao abrir o diálogo: conta como lista vazia; com TEF na estação, a opção aparece só com o TEF; sem ele, o diálogo é o de hoje. Teste na Task 1.
5. **Resposta do check-in sem `deposit`** (nula, apesar do pedido) ou com `cardAuthorizationRequestId` nulo: o check-in aparece feito, sem acompanhamento, com "Caução pedida; confira na conta."; nenhuma exceção. Teste na Task 2.

---

## Revisão de arquitetura

**Dispensada** (orquestrador, 2026-12-03). Conferido: a etapa aplica o ADR 0019, item 3, sem mudá-lo, e não cria ADR; a omissão de `expiresInMinutes` segue o precedente já registrado nas "Decisões para o usuário" das E02, E03, E10 e E11, sem decisão nova; o contrato público não quebra (o front passa a enviar um campo opcional já existente no pin `28e69a9fb17e`, e o corpo sem a opção fica idêntico); não há migração; a fronteira de módulo não muda (os tipos novos ficam no `core`, que segue a única porta do `sdk`; a recepção reaproveita portas do `FolioWiring` dentro do `app`); nenhuma peça nova de runtime. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

**Divergência com a seção da etapa (ruling):** a seção fala da opção "ao lado da caução manual", mas o check-in e o walk-in do desktop não têm caução manual (o `core` não envia `preAuthorization`; a caução manual é feita na conta, `PreAuthorizationSection`). A opção entra sozinha, como um bloco "Caução no terminal" ligado por uma caixa de seleção; "uma ou outra, nunca as duas" fica garantido porque o corpo nunca leva `preAuthorization`. Acrescentar a caução manual ao check-in seria escopo novo.

### Task 1: `deposit` no `core` e a opção "Caução no terminal"

**Objetivo:** o `core` envia a caução integrada no check-in e no walk-in, e o `app` tem o *state holder* da opção, com a visibilidade, a escolha do modo e do terminal, o valor e o mapeamento das recusas de `deposit.…` para os campos, sem tela ainda.

**Áreas tocadas:** `core/.../facade/ReservationsFacade.kt` e testes; `app/.../reception/StayDepositOptionState.kt` (novo) e teste.

**Tamanho:** ~40 min; 2 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `core`: `enum class StayDepositMode { SMART_POS, TEF }`; `data class StayDepositInput(val amount: Money, val mode: StayDepositMode, val terminal: String?)` com `toString()` sem `terminal` nem `amount`; `CheckInInput.deposit: StayDepositInput? = null` e `WalkInInput.deposit: StayDepositInput? = null` (último parâmetro, com padrão, para não mudar os chamadores de hoje). `terminal` só no `SMART_POS` e obrigatório nele; o contrário lança `IllegalArgumentException` antes da rede.
- `app`: `class StayDepositOptionState(permissions: Set<String>, receipts: ReceiptRequestSource?, tefAvailable: Boolean, scope: CoroutineScope, onChanged: () -> Unit)` com `available: Boolean` (`billing.payments.receive` em `permissions` e (terminais não vazios ou `tefAvailable`)), `load()` (lê `receipts.cardTerminals()` uma vez, só com a permissão; falha = lista vazia), `terminals: List<String>`, `modes: List<StayDepositMode>` (Smart POS só com terminais; TEF só com `tefAvailable`), `enabled: Boolean` (a caixa "Caução no terminal"), `mode: StayDepositMode?` (com um modo só, já escolhido), `terminal: String?` (com um terminal só, já escolhido), `amount: String`, `amountError: String?`, `terminalError: String?`, `depositError: String?`, `input(): StayDepositInput?` (nulo com `enabled` falso; com `enabled` e entrada inválida, nulo e `valid` falso), `valid: Boolean` (verdadeiro com `enabled` falso), `applyRejection(problem: ApiError.Problem): Boolean` e `rereadTerminals()`.

**Critérios de aceite:**
- Teste da fachada (padrão dos testes de `ReservationsFacade` com o executor falso): sem `deposit`, o JSON enviado do check-in e do walk-in é idêntico ao de hoje (sem a chave `deposit`); com Smart POS, `deposit` = `{"amount":"150.00","method":"CARD","card":{"mode":"SMART_POS","terminal":"POS-1"}}` e sem `preAuthorization` nem `expiresInMinutes`; com TEF, `card` = `{"mode":"TEF"}` sem `terminal`; TEF com terminal ou Smart POS sem terminal lança antes da rede; `toString` de `StayDepositInput`, `CheckInInput` e `WalkInInput` não contém o terminal nem o valor: `timeout 900 ./gradlew :core:test --tests '*ReservationsFacade*' :core:ktlintCheck :core:detekt`.
- Teste do *state holder*: sem a permissão, `available` falso e `cardTerminals()` não é chamado; terminais vazios e sem TEF, `available` falso; leitura que falha (403, 5xx, rede; Review Focus 4) conta como vazia; com os dois, `modes` = `[SMART_POS, TEF]` e nenhum modo escolhido; valor `"0"`, `"-5"`, `"0,001"`, `"1000000,01"`, vazio dão `amountError` e `valid` falso; `"92,05"` vale.
- `applyRejection`: `VALIDATION_FAILED` com campo `deposit.amount` vai para `amountError`; `deposit.card.terminal` e `CARD_TERMINAL_UNKNOWN` vão para `terminalError`, e o `CARD_TERMINAL_UNKNOWN` relê a lista; `deposit`, `deposit.card`, `deposit.method`, outro `deposit.…` e as recusas do `billing` com campo `deposit.…` vão para `depositError`, com a mensagem do catálogo (nunca o `code` cru); problema sem campo `deposit…` devolve falso e não mexe nos erros. Um teste por campo.
- Verificação da fatia: `timeout 1200 ./gradlew :core:test --tests '*ReservationsFacade*' :core:ktlintCheck :core:detekt :app:test --tests '*StayDepositOption*' --tests '*CheckIn*' --tests '*WalkIn*' :app:ktlintCheck :app:detekt`.

### Task 2: a caução no diálogo de check-in e o acompanhamento depois dele

**Objetivo:** o diálogo de check-in mostra a opção quando `available`, envia `deposit` com o check-in e, feito o check-in, acompanha a caução: no Smart POS, relendo a caução a cada 5 s enquanto `PENDING`; no TEF, passando a pré-autorização no terminal da estação e reportando, como a "Caução TEF" da conta. O aviso de desfazer o check-in cita a caução integrada.

**Áreas tocadas:** `app/.../reception/CheckInState.kt`, `CheckInDialog.kt`, `StayDepositFollowUpState.kt` (novo), `StayDepositSection.kt` (novo, o bloco de tela da opção e do acompanhamento, usado também pela Task 3), `StayActionDialogs.kt` (aviso do desfazer), `AppRoot.kt` (fiação: `checkInFactory`, `undoCheckInFactory`) e testes.

**Tamanho:** ~60 min; 6 arquivos de produção.

**Depende de:** Task 1.

**Interfaces:**
- Consome: `StayDepositOptionState`, `StayDepositInput`, `CheckInInput.deposit` (Task 1); `CardAuthorizationSource.get`, `CardAuthorizationText.situation`/`guidance`, `TefCautionRun`, `TefSaleFlow.runPreAuthorization`, `TefDesk` (E10, E11).
- Produz: `class StayDepositFollowUpState(folioId: String, authorizationId: String, mode: StayDepositMode, authorizations: CardAuthorizationSource, desk: TefDesk?, scope: CoroutineScope, amount: Money)` com `situationText: String?`, `guidance: List<String>`, `tef: TefCautionRun?` (só no TEF), `start()` e `close()`; `@Composable fun StayDepositSection(option: StayDepositOptionState, locked: Boolean)` e `@Composable fun StayDepositFollowUp(state: StayDepositFollowUpState)`; `CheckInState` recebe `deposit: StayDepositOptionState?` e `followUps: ((StayDepositResponse, StayDepositInput) -> StayDepositFollowUpState?)?` (nulos = comportamento de hoje), expõe `followUp: StayDepositFollowUpState?` depois do check-in.

**Critérios de aceite:**
- Sem a opção disponível (sem permissão, sem terminal e sem TEF, ou sem portas), o diálogo de check-in tem os mesmos nós de hoje (nenhum texto "Caução") e o `CheckInInput` enviado tem `deposit` nulo: teste de tela e do estado, com as fontes falsas.
- Com a opção e a caixa marcada, o diálogo só ganha um campo de texto (o valor; `hasSetTextAction` conta 1 a mais que hoje); "Confirmar" fica desabilitado com valor inválido, sem modo ou, no Smart POS, sem terminal; o `CheckInInput` leva o `StayDepositInput` do estado.
- A caução (modo, terminal, valor) entra nas `IntentInputs`: mudar qualquer um gera outra `Intent`; a repetição depois de erro de rede leva a mesma `Intent` e o mesmo `deposit` (Review Focus 1).
- Recusa com campo `deposit.…` (Review Focus 3): o erro aparece no campo pela `applyRejection` do estado da opção, `done` fica nulo, o `onChanged` não é chamado e a `Intent` é descartada (recusa definitiva). `403` sem `billing.payments.receive` aparece como erro geral do diálogo, com `done` nulo. Um teste por campo (`deposit.amount`, `deposit.card.terminal`/`CARD_TERMINAL_UNKNOWN`, `deposit`) e um para o `403`.
- Depois do check-in com `deposit.method` `CARD` e `cardAuthorizationRequestId`: no Smart POS, o acompanhamento lê `get(folioId, id)` e relê a cada 5 s (relógio de teste) enquanto `PENDING`, mostrando `CardAuthorizationText.situation` e o "o que fazer"; sai de `PENDING`, para. No TEF, o acompanhamento cria a operação de pré-autorização com o valor do `StayDepositInput` e chama `runPreAuthorization(source, folioId, id, op)`, com o *prompt* do simulador e o resultado do `TefCautionRun` no diálogo. Fechar o diálogo chama `close()` (Review Focus 2). Resposta sem `deposit` ou sem `cardAuthorizationRequestId` (Review Focus 5): "Caução pedida; confira na conta.", sem acompanhamento.
- Aviso do desfazer check-in: quando a opção estaria disponível na sessão (mesmo predicado de `available`), o diálogo acrescenta a linha "A caução no terminal não é liberada sozinha: libere pela seção \"Cauções integradas\" da conta."; sem ela, o diálogo é o de hoje (teste de tela dos dois casos).
- Nenhum dado do cartão em log, preferências ou `toString` (`CheckInState`, `CheckInDone`, `StayDepositFollowUpState`): teste no padrão de `CardAuthorizationLeakTest`.
- Verificação da fatia: `timeout 1500 ./gradlew :app:test --tests '*CheckIn*' --tests '*StayDeposit*' --tests '*UndoCheckIn*' --tests '*StayAction*' --tests '*AppRoot*' :app:ktlintCheck :app:detekt`.

### Task 3: a caução no walk-in e a verificação ao vivo

**Objetivo:** o walk-in ganha a mesma opção e o mesmo acompanhamento do check-in, e uma verificação ao vivo prova as duas no `zeny-front`.

**Áreas tocadas:** `app/.../reception/WalkInState.kt`, `WalkInDialog.kt`, `AppRoot.kt` (`walkInFactory`), `app/src/test/.../reception/LiveStayDepositCheck.kt` (novo) e testes.

**Tamanho:** ~50 min; 3 arquivos de produção.

**Depende de:** Task 2 (`StayDepositSection`, `StayDepositFollowUpState`).

**Interfaces:** consome `StayDepositOptionState`, `WalkInInput.deposit` (Task 1), `StayDepositSection`, `StayDepositFollowUp`, `StayDepositFollowUpState` (Task 2); `WalkInState` recebe `deposit` e `followUps` com o mesmo contrato do `CheckInState`.

**Critérios de aceite:**
- Os mesmos critérios de tela, corpo, `Intent`, recusas, acompanhamento e vazamento da Task 2, aplicados ao walk-in, com testes próprios (`WalkIn*Test`); sem a opção, o `WalkInInput` enviado tem `deposit` nulo e o diálogo tem os nós de hoje.
- Seed: confira se a Recepcionista do `demo-seed` tem `billing.payments.receive` e registre no relatório (risco da seção da etapa); a verificação ao vivo usa o usuário que a tiver.
- `LiveStayDepositCheck` (ligada só com `ZENY_LIVE_STAY_DEPOSIT=1`, no padrão de `LiveCardAuthorizationCheck` e `LiveCardAuthorizationTefCheck`): (a) check-in de uma chegada do seed com caução Smart POS deixa a reserva `IN_HOUSE` e a caução `PENDING` na conta; a ação do mock (seção 6 do `LEIA-ME` do `tools/server-env/`) a leva a `AUTHORIZED`; (b) walk-in com caução TEF, pelo simulador aprovando, deixa a caução `AUTHORIZED` depois do reporte `RECORDED`. Rode contra o `zeny-front` com os segredos de `.server/` do checkout principal, como nos handoffs da E10 e da E11, e anexe a saída ao relatório.
- Verificação da fatia: `timeout 1500 ./gradlew :app:test --tests '*WalkIn*' --tests '*StayDeposit*' --tests '*AppRoot*' :app:ktlintCheck :app:detekt` e a verificação ao vivo acima.
