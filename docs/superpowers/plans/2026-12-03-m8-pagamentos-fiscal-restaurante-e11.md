# M8 E11 — Caução integrada no TEF, na conta — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** na conta da hospedagem, a recepção pede a caução por cartão no terminal TEF da estação, e o desktop passa a pré-autorização, a captura e a liberação pela porta TEF estendida (ADR 0019, item 1), reportando cada uma no endpoint dela e confirmando ou desfazendo no terminal pela tabela de decisão desse endpoint.

**Architecture:** o `core` ganha, no `CardAuthorizationsFacade`, o pedido TEF (`card: {mode: TEF}`, sem `terminal`), o reporte da pré-autorização (`…/{id}/card-result`), o reporte da liberação (`…/{id}/release-result`) e uma leitura dedicada do `nsu` da pré-autorização, que a página e a leitura comum nunca mapeiam (ADR 0008 e ADR 0017). A captura TEF reaproveita o `ReceiptRequestsFacade.reportCardResult` da E03. No `app`, a porta `TefTerminal` ganha pré-autorizar, capturar e liberar (pelo NSU da pré-autorização), o `TefSimulator` implementa as três, o `TefDecision.kt` passa a ter uma tabela por endpoint (a da venda e da captura, a da pré-autorização e a da liberação) e o `TefSaleFlow` executa as três operações com o mesmo `Mutex`, o mesmo diário (agora com o tipo da operação) e a mesma recuperação na abertura. A tela estende a seção "Cauções integradas" da E10 com a ação "Caução TEF" e os botões Capturar e Liberar nas linhas TEF.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (`BillingApi`, `RequestCardAuthorizationRequest`, `CardResultRequest`, `CardResultResponse`, `CardAuthorizationRequestResponse`), `java.util.prefs.Preferences`, JUnit/kotlin.test, testes de UI do Compose e `kotlinx-coroutines-test` já usados em `app/src/test/kotlin/com/zeny/desktop/app/{folio,tef}/`.

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E11 — Caução integrada no TEF, na conta" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs [0008](../../adr/0008-fronteira-core-sdk.md), [0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), [0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md) e [0019](../../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md); em `api/openapi.yaml`, as descrições de `requestCardAuthorization`, `captureCardAuthorization`, `reportCardAuthorizationResult` (tabela da pré-autorização), `reportCardAuthorizationRelease` (tabela da liberação), `reportCardResult` (tabela da venda, que vale para a captura) e os schemas `CardResultRequest` e `CardAuthorizationRequestResponse`. Handoffs da E03 (porta TEF) e da E10 (seção da conta) no roadmap.

**Riscos:** cálculo de valor monetário (confirmar ou desfazer no cartão do hóspede a pré-autorização, a captura e a liberação: confirmar sem `RECORDED` segura ou cobra sem registro; desfazer o que o servidor gravou deixa a conta sem a cobrança ou a caução sem o bloqueio; a captura parcial digitada); concorrência (uma operação por vez no terminal da estação, duplo clique, repetição com a chave certa, resposta depois de fechar o diálogo, releitura de 5 s da seção); dado pessoal ou segredo (o NSU da pré-autorização lido do servidor, NSU, autorização, bandeira e 4 últimos das operações: nunca em log, `toString`, preferências nem diário); autorização (as ações dependem de `billing.payments.receive`; o `403` num reporte deixa a operação para conferência); migração de dados (o diário `TefJournal` gravado em `Preferences`, do qual a recuperação depende, ganha o campo `kind`: entrada antiga sem ele é lida como `SALE`).

## Global Constraints

- **Cartão** (ADR 0017): nenhuma tela tem campo de número de cartão ou CVV. Os diálogos TEF da caução só têm o campo do valor (pedido e captura) ou nenhum (liberação); o simulador decide por "Aprovar" e "Recusar". O NSU da pré-autorização (lido do servidor), o NSU, a autorização, a bandeira, os 4 últimos e o código de recusa das operações não vão para log, `toString`, preferências nem para o diário; o NSU da pré-autorização só vive em memória, entre a leitura e a chamada ao terminal, e nunca é mostrado.
- **Fronteira** (ADR 0008 e ADR 0017): o `app` (inclusive `app/src/test`) não usa `io.ktor.client` nem `RawSdkAccess`; a rede nova entra no `core`. A porta `TefTerminal` e o simulador vivem no `app`, nunca no `core`.
- **Uma porta, uma tabela por endpoint** (ADR 0019, item 1): as operações novas entram na mesma `TefTerminal`; as tabelas ficam juntas em `TefDecision.kt`, uma por endpoint, sem fundir a da liberação nem a da pré-autorização na da venda. `outcome` ou `code` desconhecido é sempre "não confirmar".
- **Simulador** (ADR 0017 e ADR 0018): só com `-Dzeny.tef.simulator=true`; sem isso não há `TefTerminal` e nenhuma ação TEF aparece. `tools/prod-package/` nunca liga o simulador (`tests/test_prod_package_tef.sh` continua verde).
- **Simulador gera dados coerentes com o contrato** (como na E03): `nsu` só dígitos, de 6 a 12; `authorizationCode` 6 letras maiúsculas e dígitos; `brand` `VISA`, `MASTERCARD` ou `ELO`; `last4` 4 dígitos; `acquirer` `SIMULADOR`; `declineCode` `05`. A captura e a liberação aceitam qualquer NSU de pré-autorização (o simulador não guarda NSU em disco) e devolvem um NSU próprio da operação.
- **Regras do design §6.2:** nada de JSON ou `code` cru; enum extensível tolerado; uma `Idempotency-Key` por intenção, com as exceções do contrato nos reportes (`5xx`/rede → chave nova; `CONCURRENT_UPDATE`/`IDEMPOTENCY_KEY_IN_USE` → mesma chave).
- **Hotel em produção:** sem o TEF disponível na estação (`TefStation.available` falso), a conta fica igual à da E10: nem "Caução TEF", nem botões nas linhas TEF, e a seção só aparece pelas regras da E10.
- Nenhum pagamento nem caução nasce no front: só um reporte `RECORDED` relê a seção e a conta; o front nunca muda o saldo por conta própria. A caução não muda o saldo e não exige turno; a captura exige turno (o servidor decide: `CASHIER_SHIFT_REQUIRED` com o atalho "Abrir turno" da E10); a liberação vale sem turno e com a conta encerrada.
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (no máximo 20 min por comando); nenhum laço de espera sem teto.
- A verificação de cada fatia inclui `:<módulo>:detektMain :<módulo>:detektTest` (o `detekt` simples não as roda).
- Docs e textos de UI em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul: desenvolvedor`.
- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura.

## Review Focus

1. A captura pedida no servidor (pedido de recebimento `AWAITING_PAYMENT`) e a captura no terminal recusada, vencida, cancelada ou desfeita: o `captureReceiptRequestId` nunca é limpo, e o contrato manda ler o `card.chargeStatus` do pedido (a recusa e o vencimento não mudam o `AWAITING_PAYMENT`). Com `FAILED` ou `EXPIRED`, a linha TEF volta a ter Capturar e Liberar; com `PENDING`, diz que a captura vence sozinha, sem botão que falharia com `CARD_CAPTURE_IN_PROGRESS`. Teste na Task 3.
2. A liberação com `DISCREPANCY` ou `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND`: o terminal nunca recebe `undo`, o diário fica `ESCALATED` e a recuperação não a desfaz. Teste na Task 2.
3. O app fechado entre a aprovação no simulador e o reporte de uma pré-autorização, de uma captura ou de uma liberação: na abertura seguinte, `SELLING`/`REPORTING` são desfeitas, `RECORDED` é confirmada, `ESCALATED` fica para conferência, e o aviso diz qual operação foi ("caução", "captura da caução", "liberação da caução"). Teste na Task 2.
4. A caução TEF cuja leitura dedicada vem sem `nsu`: Capturar e Liberar não acionam o terminal e dizem em pt-BR para conferir com o gerente. Teste na Task 3.
5. Uma venda TEF e uma caução TEF ao mesmo tempo na mesma estação (duas contas abertas): passam pelo terminal uma de cada vez (o `Mutex` do flow). Teste na Task 2.

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 0, `revisor-arquitetura`, opus, agente `a469dab820fa9e06f`). Revisão obrigatória: primeira etapa que estende a porta TEF pelo ADR 0019. Sem achado Crítico. As tabelas da pré-autorização e da liberação batem linha a linha com o contrato do pin; a captura pela tabela da venda é autorizada pelo próprio contrato; a recuperação por tipo segue o ADR 0019, item 1.
- **Importantes aplicados no plano:** I1 a captura TEF "a caminho" decidida pelo `card.chargeStatus` do pedido de recebimento (`FAILED`/`EXPIRED` devolvem os botões; `PENDING` dá o texto); I2 `retryReport` e `retryAuthorizationReport` conferem o tipo; I3 `TefRequestState.kt` e os testes do `prompt` nas Áreas da Task 2 (8 arquivos); I4 migração do diário em `Riscos:` (`kind` como último campo, registro antigo = `SALE`, teste); I5 teste caso a caso da tabela da captura; I6 o NSU só por uma leitura dedicada (`authorizationNsu`), nunca na `CardAuthorization` nem na página.
- **Menores aplicados:** M1 `RECORDED` com `approved = false` nas duas tabelas novas; M3 a loja do simulador não muda de formato (o tipo fica só no `prompt`); M4 `ServerConnection.kt` nas Áreas da Task 1.
- **Notas que ficam (handoff):** M2 as leituras de `DISCREPANCY`/`404` da liberação e de "refaça a liberação" vão às "Decisões para o usuário"; M5 o `expiresInMinutes` omitido no pedido TEF (como nas E02, E03 e E10) é exceção à letra do ADR 0014, registrada no handoff. Sem `ARCHITECTURE.md`, o julgamento foi contra os ADRs, o design, o contrato e o código. O revisor não conferiu a H7 (TEF ligado para a caução) nem rodou nada.

---

### Task 1: A caução TEF no `core`: pedido, reportes e o NSU da pré-autorização

**Objetivo:** o `core` pede a caução no terminal TEF (`card: {mode: TEF}`, sem `terminal`), reporta o resultado da pré-autorização em `…/{id}/card-result` e o da liberação em `…/{id}/release-result`, devolvendo o `outcome` como texto ou o `ApiError` intacto, e lê o `nsu` da pré-autorização só por uma leitura dedicada; a porta `CardAuthorizationSource` do `app`, a implementação dela e o falso de teste passam isso adiante.

**Áreas tocadas:** `core` (`core/src/main/kotlin/com/zeny/desktop/core/facade/CardAuthorizationsFacade.kt` e o teste dela), `app` (`app/.../folio/CardAuthorizationSource.kt`, a implementação da porta em `app/.../session/ServerConnection.kt`, o falso de teste da fonte em `app/src/test/.../folio/`).

**Tamanho:** ~35 min; ~3 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para as Tasks 2 e 3):**
- `CardAuthorizationsFacade.authorizationNsu(folioId: String, id: String): String?` — lê a caução (`GET …/{id}`) e devolve só o `nsu` (nulo quando o servidor não o traz). A `CardAuthorization`, o `page()` e o `get()` **não** ganham o NSU: ele não mora no estado da seção nem é relido a cada 5 s; só vive em memória entre esta leitura e a chamada ao terminal.
- `data class TefCardAuthorizationInput(val amount: Money)` e `fun TefCardAuthorizationInput.problems(): Set<CardReceiptProblem>` (só `AMOUNT`, pelas mesmas regras do `CardAuthorizationInput` da E10).
- `CardAuthorizationsFacade.requestTef(folioId: String, input: TefCardAuthorizationInput, intent: Intent): CardAuthorization` — `card.mode` `TEF`, **sem** `card.terminal` e sem `expiresInMinutes` (como o `requestSmartPos` e o `requestTef` da E03).
- `CardAuthorizationsFacade.reportAuthorizationResult(folioId: String, id: String, input: CardResultInput, intent: Intent): String` e `CardAuthorizationsFacade.reportReleaseResult(folioId: String, id: String, input: CardResultInput, intent: Intent): String` — o `outcome` como veio (desconhecido passa sem exceção); falha é o `ApiError` do `ApiExecutor`, sem reclassificar. Reaproveitam o `CardResultInput` da E03 e a validação local dele (`LocalValidationException` antes da rede).
- `CardAuthorizationSource` ganha `requestTef`, `authorizationNsu`, `reportAuthorizationResult` e `reportReleaseResult` com as mesmas assinaturas; a implementação e o falso de teste também (resposta programável — `outcome` ou `ApiError` — e registro das chamadas com corpo e `Intent`).

**Critérios de aceite:**
- [ ] Teste da fachada com o motor falso do `core` (molde do teste da E10): o pedido TEF manda `card.mode` `TEF`, o `amount` decimal de 2 casas e **nenhum** `card.terminal` nem `expiresInMinutes`, com a `Idempotency-Key` da `Intent`; cada reporte vai ao caminho certo (`…/card-result` e `…/release-result`) só com os campos não nulos de `CardResultInput`; `{"outcome":"RECORDED"}` → `"RECORDED"`, `{"outcome":"SOMETHING_NEW"}` → `"SOMETHING_NEW"`; `409 CARD_REPORT_CONFLICT`, `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND`, `409 CARD_AUTHORIZATION_REQUEST_NOT_TEF`, `422 PAYMENT_TEF_NOT_ENABLED` e `503` → `ApiError.Problem` com o `status` e o `code` do servidor.
- [ ] Teste: `authorizationNsu` com `"nsu":"123456"` na resposta dá `"123456"`, sem `nsu` dá `null`; `page()` e `get()` com `nsu` na resposta não o expõem (o `toString()` e os campos da `CardAuthorization` não contêm o NSU, a bandeira, os 4 últimos nem o terminal).
- [ ] Teste: um `CardResultInput` inválido (terminal com espaço, `nsu` de 13 dígitos) é recusado antes da rede nos dois reportes (nenhuma requisição sai).
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :core:test --tests '*CardAuthorization*' :core:ktlintCheck :core:detekt :core:detektMain :core:detektTest :app:test --tests '*CardAuthorization*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde.

### Task 2: A porta TEF estendida, o simulador, as tabelas por endpoint e a operação interrompida

**Fatia crítica:** sim (cálculo de valor monetário: a regra que confirma ou desfaz a pré-autorização, a captura e a liberação no cartão do hóspede; precedente da E03 Task 2).

**Objetivo:** a porta `TefTerminal` pré-autoriza, captura e libera pelo NSU da pré-autorização; o `TefSimulator` implementa as três; o `TefDecision.kt` tem a tabela da pré-autorização e a da liberação ao lado da tabela da venda (que vale para a captura); o `TefSaleFlow` executa cada operação com a chave certa em cada repetição, uma por vez no terminal, e a recuperação na abertura trata as quatro operações.

**Áreas tocadas:** `app` (`app/src/main/kotlin/com/zeny/desktop/app/tef/`: `TefTerminal.kt`, `TefSimulator.kt`, `TefDecision.kt`, `TefSaleFlow.kt`, `TefJournal.kt`, `TefDesk.kt`; a adaptação mínima de `app/.../folio/TefDialogs.kt` e `app/.../folio/TefRequestState.kt` ao novo `prompt` do simulador (e dos testes que o usam: `FolioTefCloseTest`, `TefRequestStateTest`, `TefOrphanSaleAttackTest`, `LiveTefCheck`, `TefFakes`); os testes em `app/src/test/kotlin/com/zeny/desktop/app/tef/`).

**Tamanho:** ~60 min; 8 arquivos de produção.

**Depende de:** Task 1 (`CardAuthorizationSource.reportAuthorizationResult` e `reportReleaseResult`).

**Interfaces (produz, para a Task 3):**
- `enum class TefOperationKind { SALE, PRE_AUTHORIZATION, CAPTURE, RELEASE }`.
- `data class TefOperation(val operationId: String, val kind: TefOperationKind, val amount: Money, val terminalId: String)`, `toString()` sem o terminal.
- `TefTerminal` ganha `suspend fun preAuthorize(op: TefOperation): TefSaleResult`, `suspend fun capture(op: TefOperation, authorizationNsu: String): TefSaleResult` e `suspend fun release(op: TefOperation, authorizationNsu: String): TefSaleResult`; `sell`, `confirm(saleId)` e `undo(saleId)` ficam (o id é o de qualquer operação). Mesma semântica de `TefSaleResult` da E03 (exceção = resultado incerto). Nenhum parâmetro ou resultado leva o NSU ao `toString()`.
- `TefSimulator.prompt` passa a ser `TefPrompt?`, com `data class TefPrompt(val operationId: String, val kind: TefOperationKind, val amount: Money)`; `choose`, `cancel()` e `cancel(operationId)` valem para as quatro operações. A loja do simulador (`TefSimulatorStore`) não muda de formato: o tipo só vive no `prompt`, em memória.
- Em `TefDecision.kt`, ao lado de `TefDecision` (venda e captura, que não muda de regra; os textos passam a nomear a operação: "venda" ou "captura da caução"), `object TefAuthorizationDecision` e `object TefReleaseDecision`, cada um com `fun of(outcome: String, approved: Boolean): TefDecisionResult` e `fun of(error: Throwable, approved: Boolean): TefDecisionResult`, e `fun tefDecisionFor(kind: TefOperationKind)` que escolhe a tabela. As tabelas, linha a linha do contrato do pin:

  **Pré-autorização** (`reportCardAuthorizationResult`):

  | Resposta | Ação | Escala |
  |---|---|---|
  | `200 RECORDED` | `CONFIRM` se `approved`; com `approved = false` (incoerente), `HOLD` | não; sim com `approved = false` |
  | `200 DISCREPANCY` | `UNDO` | sim |
  | `200 DECLINED` | `UNDO` se `approved` (incoerente), senão `HOLD` sem operação | sim se `approved`, senão não |
  | `outcome` desconhecido | `HOLD` | sim |
  | `422 CARD_AMOUNT_MISMATCH`, `400 VALIDATION_FAILED`, `400 CARD_NUMBER_NOT_ACCEPTED`, `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND` | `UNDO` | não |
  | `409 CARD_REPORT_CONFLICT` | `HOLD` (**não desfaz**) | sim |
  | `409 CONCURRENT_UPDATE`, `409 IDEMPOTENCY_KEY_IN_USE` | `RETRY_SAME_KEY` | não |
  | `5xx`, `Network`, timeout | `RETRY_NEW_KEY` | não |
  | `403` (inclusive `ApprovalRequired`) | `HOLD` | sim |
  | `409 CARD_AUTHORIZATION_REQUEST_NOT_TEF` | `HOLD` | sim |
  | validação local (`LocalValidationException`) | `UNDO` | não |
  | qualquer outro código ou erro (inclusive `404` com outro código ou sem código) | `HOLD` | sim |

  **Liberação** (`reportCardAuthorizationRelease`):

  | Resposta | Ação | Escala |
  |---|---|---|
  | `200 RECORDED` | `CONFIRM` se `approved`; com `approved = false` (incoerente), `HOLD` | não; sim com `approved = false` |
  | `200 DISCREPANCY` | `HOLD` (**nada a desfazer**, nunca `UNDO`) | sim |
  | `200 DECLINED` | `HOLD` | sim se `approved` (incoerente), senão não ("o terminal recusou liberar; a caução continua") |
  | `outcome` desconhecido | `HOLD` | sim |
  | `422 CARD_AMOUNT_MISMATCH`, `400 VALIDATION_FAILED`, `400 CARD_NUMBER_NOT_ACCEPTED` | `UNDO` (nada gravado: a liberação pendente é desfeita e o texto manda refazer a liberação) | não |
  | `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND` | `HOLD` (o terminal já liberou, **nada a desfazer**) | sim |
  | `409 CARD_REPORT_CONFLICT` | `HOLD` (**não desfaz**) | sim |
  | `409 CONCURRENT_UPDATE`, `409 IDEMPOTENCY_KEY_IN_USE` | `RETRY_SAME_KEY` | não |
  | `5xx`, `Network`, timeout | `RETRY_NEW_KEY` | não |
  | `403` (inclusive `ApprovalRequired`) | `HOLD` | sim |
  | `409 CARD_AUTHORIZATION_REQUEST_NOT_TEF` | `HOLD` | sim |
  | validação local | `UNDO` | não |
  | qualquer outro código ou erro | `HOLD` | sim |

  Com `approved = false`, nenhuma tabela desfaz (`UNDO` vira `HOLD` sem escala), como na E03. Os textos são pt-BR, sem `code` cru, e nomeiam a operação.
- `TefSaleFlow` ganha `suspend fun runPreAuthorization(source: CardAuthorizationSource, folioId: String, authorizationId: String, op: TefOperation): TefSaleOutcome`, `suspend fun runCapture(source: ReceiptRequestSource, folioId: String, receiptRequestId: String, op: TefOperation, authorizationNsu: String): TefSaleOutcome` e `suspend fun runRelease(source: CardAuthorizationSource, folioId: String, authorizationId: String, op: TefOperation, authorizationNsu: String): TefSaleOutcome`, com o mesmo ciclo do `run` da E03 (fases `SELLING` → `REPORTING` → `RECORDED` antes do `confirm` → apagada ou `ESCALATED`; repetições: mesma chave até 3 com 1 s, chave nova até 3 com 2 s; esgotadas, `HOLD` com escala), a tabela de `tefDecisionFor(op.kind)` e o mesmo `Mutex` da venda. O reporte manda `approved`, o `amount` da operação, o terminal e os dados do cartão que o terminal devolveu (o NSU é o da operação, não o da pré-autorização). `retryReport(source: ReceiptRequestSource, saleId)` continua só para venda e captura; `suspend fun retryAuthorizationReport(source: CardAuthorizationSource, operationId: String): TefSaleOutcome` serve só à pré-autorização e à liberação em `ESCALATED` nesta sessão. Os dois conferem o tipo guardado: tipo errado → `Held` "nada a repetir", sem chamada ao servidor (senão um `404` de `receipt-requests/{id da caução}` desfaria pela tabela da venda uma pré-autorização que pode estar gravada).
- `TefJournalEntry` ganha `val kind: TefOperationKind`, gravado como **último** campo do registro em `Preferences` (o leitor aceita o registro de 5 campos da E03 como `SALE` e o de 6 com o tipo; outro formato é descartado como hoje); o campo do id-alvo guarda o pedido de recebimento (venda, captura) ou a caução (pré-autorização, liberação). Nada de NSU no diário.
- `TefInterruptedSale` ganha `val kind: TefOperationKind`; `noticeText()` (em `TefDesk.kt`) diz a operação: "venda no cartão", "caução (pré-autorização)", "captura da caução" ou "liberação da caução", com o valor e o terminal, desfeita ou para conferência.
- `recover()` aplica às quatro operações a regra da E03: `SELLING`/`REPORTING` → `undo` e "desfeita"; `RECORDED` → `confirm`, nunca `undo`, sem aviso; `ESCALATED` → nada no terminal e "para conferência" até `acknowledge`.

**Decisões fixadas pelo plano:**
- **Captura pela tabela da venda** (ADR 0019, item 1, e o texto de `captureCardAuthorization`: "o contrato de duas fases e os `code` são os de lá").
- **`404` da pré-autorização:** só `CARD_AUTHORIZATION_REQUEST_NOT_FOUND` desfaz; outro `404` cai em "qualquer outro código" (não confirma, escala). Diferente da venda da E03, que desfaz em qualquer `404`, porque o texto deste endpoint cita o código.
- **Recusas de formato na liberação** ("nada foi gravado, refaça a liberação"): a liberação pendente é desfeita no terminal (a caução continua segura) e o texto manda liberar de novo; não há repetição automática.
- **`DISCREPANCY` e `404` com o código na liberação** deixam a liberação pendente no terminal, sem confirmar nem desfazer (leitura do contrato: "nada a desfazer, escale"). TEFs reais costumam desfazer sozinhos o que não foi confirmado: rever com o fornecedor (ADR 0017, "Consequências"). Vai às "Decisões para o usuário" do handoff, com a leitura de "refaça a liberação" acima.
- **Liberação interrompida sem resposta** (`SELLING`/`REPORTING`): desfeita na abertura seguinte, como a venda; se o servidor gravou `RELEASED` e a resposta se perdeu, o cartão segue bloqueado até a validade e a conciliação mostra a diferença. Vai às "Decisões para o usuário" do handoff, ao lado da decisão 1 da E03.

**Critérios de aceite:**
- [ ] `TefAuthorizationDecisionTest`, `TefReleaseDecisionTest` e `TefCaptureDecisionTest` (`tefDecisionFor(CAPTURE)`: a tabela da venda com os textos da captura; qualquer `404` desfaz, `RECEIPT_REQUEST_NOT_TEF` e `RECEIPT_REQUEST_NOT_CARD` escalam, `CARD_REPORT_CONFLICT` não desfaz): um caso por linha das tabelas (cada `outcome` e cada código do texto do contrato, `404` com o código e sem ele, `500` e `503` como `Problem`, `502` como `Unexpected`, `Network`), com a ação, a escala e a chave da repetição; `outcome` ou `code` desconhecido nunca confirma; com `approved = false` nenhum caso desfaz; `TefDecisionTest` da E03 continua verde.
- [ ] Teste: na liberação, `DISCREPANCY` e `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND` nunca chamam `undo` no terminal e deixam o diário `ESCALATED`; `409 CARD_REPORT_CONFLICT` nunca chama `undo` em nenhuma das três operações nem na venda.
- [ ] `TefSaleFlow` (fonte falsa, simulador com loja em memória, tempo virtual), para cada operação nova: `RECORDED` grava `RECORDED` antes do `confirm`, confirma e apaga o diário; `409 CONCURRENT_UPDATE` e depois `RECORDED` → dois reportes com a mesma `Idempotency-Key`; `503` e depois `RECORDED` → chaves diferentes; três erros de rede → `Held(canRetry = true)`, nada confirmado nem desfeito, diário `ESCALATED`, e `retryAuthorizationReport` (ou `retryReport`, na captura) usa outra chave; a captura e a liberação passam ao terminal o NSU da pré-autorização e reportam o NSU que o terminal devolveu; o reporte vai ao endpoint certo de cada tipo.
- [ ] Teste: `retryReport` com o id de uma pré-autorização ou liberação em `ESCALATED`, e `retryAuthorizationReport` com o id de uma venda ou captura, devolvem `Held` "nada a repetir" sem nenhuma chamada à fonte nem ao terminal.
- [ ] Teste: uma venda (`run`) e uma pré-autorização (`runPreAuthorization`) disparadas juntas no mesmo flow passam pelo terminal uma de cada vez.
- [ ] Teste da operação interrompida, para a pré-autorização, a captura e a liberação: aprovada, reporte nunca respondido, flow descartado; um flow novo sobre o mesmo diário e a mesma loja → `recover()` desfaz no simulador e devolve `TefInterruptedSale(kind, undone = true)`; `RECORDED` → `confirm`, nunca `undo`; `ESCALATED` → nada no terminal e `undone = false`. Uma entrada gravada pelo formato da E03 (5 campos, sem `kind`) é lida como `SALE` e recuperada como venda; uma venda pendente gravada pela loja do simulador da E03 continua lida.
- [ ] Teste de vazamento: depois de uma pré-autorização, uma captura e uma liberação aprovadas (com NSU da pré-autorização, NSU da operação, autorização, bandeira e final conhecidos), nenhum desses valores aparece nas preferências (`com/zeny/desktop/tef/**`), nos `toString()` de `TefOperation`, `TefPrompt`, `TefSaleResult`, `TefJournalEntry`, `TefSaleOutcome`, `TefInterruptedSale` nem nos logs capturados.
- [ ] Teste do simulador: duplo `choose(true)` numa pré-autorização cria uma operação só; os dados gerados nas três operações seguem as regras das Global Constraints.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests 'com.zeny.desktop.app.tef.*' --tests '*Tef*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` e `bash tests/run.sh tests/test_prod_package_tef.sh` verdes.

### Task 3: "Caução TEF", Capturar e Liberar nas linhas TEF, e a verificação ao vivo

**Objetivo:** com o TEF disponível na estação, a seção "Cauções integradas" oferece "Caução TEF" (pedido no servidor, pré-autorização no simulador, reporte) e, nas linhas TEF `AUTHORIZED`, Capturar (total ou parcial: captura no servidor, captura no terminal, reporte no pedido de recebimento) e Liberar (liberação no terminal, reporte em `release-result`); sem o TEF na estação, a conta fica igual à da E10; uma verificação ao vivo prova as três operações contra o `zeny-front`.

**Áreas tocadas:** `app` (`app/.../folio/`: novo `CardAuthorizationTefState.kt`, `CardAuthorizationDialogs.kt`, `CardAuthorizationSection.kt`, `CardAuthorizationText.kt`, `FolioState.kt`, `FolioWiring.kt` e, se preciso, `FolioScreen.kt`; `app/build.gradle.kts` só para a entrada `ZENY_LIVE_CARD_AUTH_TEF` da verificação ao vivo, no padrão das `ZENY_LIVE_*`), os testes (estado, UI, `LiveCardAuthorizationTefCheck`).

**Tamanho:** ~60 min; ~8 arquivos de produção.

**Depende de:** Task 1 (`requestTef`, `authorizationNsu`) e Task 2 (`TefOperation`, `TefSaleFlow.runPreAuthorization`, `runCapture`, `runRelease`, `retryAuthorizationReport`, `TefPrompt`).

**Decisões fixadas pelo plano:**
- **Ação separada "Caução TEF"** (`testTag` `request-card-authorization-tef`), ao lado da "Caução no terminal" da E10, como o "Cartão TEF" da E03 ao lado do "Cartão no terminal": aparece só com `TefStation.available`, `billing.payments.receive` e a conta aberta. A seção "Cauções integradas" passa a aparecer também quando essa ação está disponível.
- **Capturar e Liberar nas linhas TEF:** a regra `actionable` da E10 (`AUTHORIZED`, sem `releaseStatus`, sem captura a caminho) vale para `TEF` só com `TefStation.available`; sem o TEF na estação, a linha TEF não tem botões e diz que a captura e a liberação são feitas no terminal TEF de uma estação configurada. Capturar exige a conta aberta (o turno é do servidor); Liberar vale com a conta encerrada.
- **Captura TEF:** lê o NSU por `authorizationNsu(folioId, id)` → sem ele, não aciona nada e mostra "Não foi possível ler os dados da pré-autorização. Peça ao gerente que confira a caução."; pede a captura no servidor (`capture`, `Intent` reaproveitada depois de erro de rede, como na E10) → `runCapture` com o `receiptRequestId` devolvido e o valor digitado → relê a seção e a conta no fim, qualquer que seja o resultado.
- **Liberação TEF:** confirmação ("Liberar a caução de R$ X no terminal TEF?") → `authorizationNsu(folioId, id)` (mesma regra) → `runRelease` com o valor pré-autorizado → relê a seção.
- **Pedido TEF:** `requestTef` (`Intent` reaproveitada depois de erro de rede) → `runPreAuthorization` com o valor pedido → relê a seção. `PAYMENT_TEF_NOT_ENABLED` (e as outras recusas do pedido) mostram o texto do catálogo e o terminal **não** é acionado.
- **Resultado no diálogo:** o do `TefSaleOutcome`, como na E03 (`Recorded` → texto de sucesso da operação; `Declined`; `Undone`; `Held` com "Repetir o reporte" quando `canRetry`). Fechar o diálogo antes da escolha no simulador cancela a operação nele (nada reportado); fechar durante o reporte não o cancela, e um `RECORDED` tardio relê a seção.
- **Captura a caminho no TEF:** o `captureReceiptRequestId` é o da captura mais recente e nunca é limpo. Na linha TEF `AUTHORIZED` com ele, a seção lê o pedido de recebimento (`ReceiptRequestSource.get`, já existente) e decide pelo `card.chargeStatus` (o contrato: "a recusa e o vencimento não mudam o pedido (`AWAITING_PAYMENT`): lê-se aqui"): `FAILED` ou `EXPIRED` → a linha volta a ter Capturar e Liberar (a regra `actionable` não trata esse id como captura em andamento); `PENDING` → texto "Captura no terminal TEF sem confirmação. Se ela não for concluída, o pedido vence sozinho e a caução volta a aceitar captura ou liberação.", sem botões; valor desconhecido ou falha na leitura → sem botões. A regra das linhas Smart POS da E10 não muda.

**Critérios de aceite:**
- [ ] Teste do estado (fonte falsa, simulador em memória): pedido aprovado + `RECORDED` → seção relida e o simulador recebe `confirm`; `PAYMENT_TEF_NOT_ENABLED` no pedido → texto pt-BR e o simulador nunca recebe `preAuthorize`; duplo clique no pedido, na captura e na liberação → uma chamada só; captura: `get` → `capture` → `runCapture` com o NSU lido e o `receiptRequestId` da resposta, e `CASHIER_SHIFT_REQUIRED` na captura não aciona o terminal; caução sem `authorizationNsu` → Capturar e Liberar não acionam o terminal e mostram o texto; captura recusada no simulador depois do `capture` no servidor (pedido com `chargeStatus` `FAILED`) → a linha relida volta a ter Capturar e Liberar; captura cancelada (pedido `PENDING`) → o texto da captura sem confirmação, sem botões; `chargeStatus` desconhecido → sem botões.
- [ ] Teste de UI: sem simulador, ou com simulador e sem terminal na estação, a conta não tem `request-card-authorization-tef` nem botões nas linhas TEF, e a seção e a "Caução no terminal" ficam como na E10; com o TEF disponível, a ação aparece e as linhas TEF `AUTHORIZED` têm Capturar e Liberar. O diálogo do pedido e o da captura têm só o valor como campo de texto; o da liberação, nenhum.
- [ ] Teste: o NSU da pré-autorização (lido por `authorizationNsu`) não aparece em nenhum texto da tela, no `toString()` dos estados nem nos logs capturados.
- [ ] `LiveCardAuthorizationTefCheck` (opt-in `ZENY_LIVE_CARD_AUTH_TEF=1`, molde da `LiveTefCheck` e da `LiveCardAuthorizationCheck`), contra o `zeny-front` semeado, pelo `core` e o simulador sem tela: uma caução TEF aprovada no simulador → reporte `RECORDED`, a caução `AUTHORIZED` e o simulador recebe `confirm`; a captura parcial dela → pagamento do capturado registrado na conta e a caução `CAPTURED`; a liberação de outra → `RECORDED` e a caução `RELEASED`, sem pagamento. Não imprime NSU, autorização nem terminal. Se o servidor recusar a caução TEF com `PAYMENT_TEF_NOT_ENABLED` (H7), o desenvolvedor para e relata a chave que falta, sem mexer no ambiente. Comando: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; export ZENY_LIVE_ADMIN_PASSWORD="$(grep ^ZENY_ADMIN_PASSWORD= <checkout principal>/.server/zeny-front.env | cut -d= -f2-)"; ZENY_LIVE_CARD_AUTH_TEF=1 timeout 1200 ./gradlew :app:test --tests '*LiveCardAuthorizationTefCheck*' --rerun)`; o desenvolvedor roda se o `zeny-front` estiver de pé e relata, e o orquestrador roda antes do fechamento.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests '*Tef*' --tests '*Folio*' --tests '*CardAuthorization*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde (a verificação ao vivo pula sem o opt-in).
