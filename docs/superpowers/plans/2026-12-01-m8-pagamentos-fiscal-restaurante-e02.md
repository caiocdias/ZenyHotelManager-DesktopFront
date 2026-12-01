# M8 E02 — Cartão no terminal Smart POS e o cartão nos pagamentos — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** na conta da hospedagem, a recepção pede um recebimento por cartão (crédito ou débito) num terminal Smart POS escolhido na lista do servidor e acompanha a situação até o pagamento ser registrado, ou vê a recusa, o vencimento e a retenção com o que fazer; os pagamentos e a captura da caução mostram os dados do cartão quando o servidor os manda.

**Architecture:** o `core` ganha, no `ReceiptRequestsFacade`, a lista de terminais (`GET /card-terminals`), o pedido de cartão (`POST /folios/{id}/receipt-requests` com `card: {mode: SMART_POS, terminal}`) e o `card` no domínio do pedido (ADR 0008: o `app` só fala pelo `core`). O `app` estende a porta `ReceiptRequestSource`, a seção de pedidos (que passa a listar Pix e cartão) e cria um diálogo "Cartão no terminal" no molde do "Pedir Pix" da M7 E15 (`PixRequestState`: `Intent` por intenção, releitura a cada 5 s, `CASHIER_SHIFT_REQUIRED`, `FOLIO_CLOSED`). Os textos do cartão vivem num `CardText` único, usado pelos pagamentos, pela captura e pelo diálogo.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (`BillingApi`), testes JUnit/kotlin.test e testes de UI do Compose já usados em `app/src/test/kotlin/com/zeny/desktop/app/folio/`.

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E02 — Cartão no terminal Smart POS e o cartão nos pagamentos" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2, o [ADR 0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), o [ADR 0008](../../adr/0008-fronteira-core-sdk.md) e os schemas `CardRequest`, `CardResponse`, `CardTerminalResponse`, `RequestReceiptRequest`, `ReceiptRequestResponse`, `PaymentResponse` e `PreAuthorizationCaptureResponse` de `api/openapi.yaml`.

**Riscos:** dado pessoal ou segredo (bandeira, 4 últimos, adquirente e terminal do cartão: nada disso vai a log, `toString` de estado ou preferências, ADR 0017); concorrência (duplo clique no pedido, repetição depois de erro de rede com a mesma `Idempotency-Key`, releitura a cada 5 s que chega depois de fechar ou de um pedido novo).

## Global Constraints

- **Cartão** (ADR 0017): nenhuma tela tem campo de número de cartão ou CVV, nem em demonstração. O diálogo "Cartão no terminal" não tem campo de texto além do valor. NSU, autorização, titular e token não vão para log nem para preferências; bandeira, 4 últimos, adquirente e terminal só aparecem na tela.
- **Fronteira** (ADR 0008): o `app` (inclusive `app/src/test`) não usa `io.ktor.client` nem `RawSdkAccess`; o que é novo de rede entra no `core`.
- **Regras do design §6.2:** nada de JSON ou `code` cru na tela; enum extensível tolerado (valor desconhecido de `chargeStatus`, `requestStatus`, `verification`, `mode` ou `status` vira "Outro (VALOR)" pelo `ExtensibleEnumLabels` e não derruba a tela); uma `Idempotency-Key` por intenção (a mesma enquanto o resultado é desconhecido; resposta definitiva gera outra).
- `card.terminal` é o apelido da lista (`[A-Z0-9_-]{1,32}`), nunca o id do adquirente.
- **Hotel em produção:** sem terminal na lista (a VPS sem fornecedor responde lista vazia), a conta não mostra "Cartão no terminal", e o recebimento manual e o "Pedir Pix" ficam iguais aos de antes. Pagamento sem `card` aparece como antes.
- Nenhum pagamento nasce no pedido: só o pedido `RECORDED` relê a conta; o front nunca muda o saldo por conta própria.
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (no máximo 20 min por comando); nenhum laço de espera sem teto.
- A verificação de cada fatia inclui `:<módulo>:detektMain :<módulo>:detektTest` (o `detekt` simples não as roda; lição da E01).
- Docs e textos de UI em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul: desenvolvedor`.
- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura.

## Review Focus

1. Releitura que chega depois de "Fechar" ou depois de "Pedir de novo" (pedido novo): é descartada e não sobrescreve a situação do pedido atual. Teste na Task 3.
2. `FAILED` ou `EXPIRED` com `held`: o diálogo nunca oferece "Pedir de novo" (o dinheiro pode ter saído). Teste na Task 3.
3. A lista de terminais muda entre abrir o diálogo e pedir (`400 CARD_TERMINAL_UNKNOWN`): a tela diz em pt-BR que o terminal não está mais disponível, relê a lista e não repete sozinha. Teste na Task 3.
4. A leitura da lista de terminais falha (rede, `403`): a conta abre normalmente, sem a ação de cartão e sem erro na tela da conta. Teste na Task 3.
5. Pagamento antigo sem `card` e pagamento com `card` de `mode` desconhecido: a linha não quebra e mostra o que houver. Teste na Task 1.

## Revisão de arquitetura

- **Veredito:** dispensada. Conferido: a etapa usa operações que já existem no pin (`db424c51c752`) pelo `core` (ADR 0008); segue o ADR 0017 (sem campo de cartão) sem criar nem contrariar ADR ou ARCHITECTURE; não quebra contrato público (só acrescenta campos de domínio no `core` e renomeia a seção da tela); sem migração, sem fronteira nova de módulo e sem peça nova de runtime (o provedor falso já entrou na E01). A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

---

### Task 1: O cartão nos pagamentos e na captura da caução

**Objetivo:** as linhas de pagamento da conta e o resultado da captura da caução mostram o subobjeto `card` do servidor: o modo ("Smart POS" ou "TEF"), bandeira e 4 últimos quando houver (como hoje), o terminal (`terminalId`) e a verificação ("confirmado pelo provedor" ou "não verificado").

**Áreas tocadas:** `app` (`app/src/main/kotlin/com/zeny/desktop/app/folio/`: novo `CardText.kt`; `FolioState.kt` em `paymentRowOf`/`PaymentRow`; `FolioScreen.kt` na linha do pagamento; `CaptureState.kt` e o diálogo que mostra o resultado da captura) e os testes de `app/src/test/kotlin/com/zeny/desktop/app/folio/`.

**Tamanho:** ~30 min; ~4 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces:**
- Produz `internal object CardText` em `app/.../folio/CardText.kt`, com `fun mode(value: String): String` (`SMART_POS` → "Smart POS", `TEF` → "TEF"), `fun verification(value: String): String` (`PROVIDER_CONFIRMED` → "confirmado pelo provedor", `UNVERIFIED` → "não verificado") e `fun sale(card: com.zeny.desktop.sdk.model.CardResponse?): String?` — a linha "Smart POS · RECEPCAO_01 · confirmado pelo provedor" (partes nulas omitidas, separadas por " · "), `null` sem `card`. Desconhecidos pelo `ExtensibleEnumLabels` ("Outro (VALOR)"). A Task 3 acrescenta a este objeto os textos do diálogo.
- `PaymentRow` ganha `val cardSale: String?` (o `CardText.sale` do pagamento); o `card` atual (bandeira e final) continua. O `toString()` de `PaymentRow`, se existir ou for criado, não leva bandeira, final, terminal nem adquirente.

**Critérios de aceite:**
- [ ] Teste do estado da conta com fonte falsa: pagamento com `card` `SMART_POS`, `terminalId` `RECEPCAO_01`, `verification` `PROVIDER_CONFIRMED` → `cardSale` = "Smart POS · RECEPCAO_01 · confirmado pelo provedor"; `TEF` sem terminal e `UNVERIFIED` → "TEF · não verificado"; sem `card` → `cardSale` nulo e a linha igual à de antes; `mode` e `verification` desconhecidos → "Outro (X)" sem exceção.
- [ ] Teste de UI: a linha do pagamento mostra o `cardSale`; a captura da caução com `payment.card` mostra a mesma linha no resultado.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests '*Folio*' --tests '*Capture*' --tests '*CardText*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde.

### Task 2: Pedidos de cartão no `core` e na lista de pedidos da conta

**Objetivo:** o `core` lê os terminais Smart POS, pede um recebimento por cartão num terminal e entrega o `card` de cada pedido; a seção de pedidos da conta passa a se chamar "Pedidos de recebimento" e lista Pix e cartão, com a forma e o terminal, e a alocação do "a alocar" vale para os de cartão.

**Áreas tocadas:** `core` (`core/src/main/kotlin/com/zeny/desktop/core/facade/ReceiptRequestsFacade.kt` e o teste dele), `app` (`ReceiptRequestSource.kt`, a implementação em `app/.../session/ServerConnection.kt`, `ReceiptRequestsState.kt`, `ReceiptRequestSection.kt`, `PixText.kt`; os falsos `FakeReceiptRequestSource.kt` e os testes da lista).

**Tamanho:** ~45 min; ~6 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para a Task 3):**
- No `core`, pacote `com.zeny.desktop.core.facade`:
  - `enum class CardMethod { CREDIT, DEBIT }` (para `CREDIT_CARD` e `DEBIT_CARD` no corpo).
  - `data class CardReceiptInput(val amount: Money, val method: CardMethod, val terminal: String, val deposit: Boolean = false)`; `enum class CardReceiptProblem { AMOUNT, TERMINAL }` e `fun CardReceiptInput.problems(): Set<CardReceiptProblem>` (valor de 0,01 a 1.000.000,00; terminal no padrão `^[A-Z0-9_-]{1,32}$`).
  - `data class ReceiptRequestCard(val mode: String, val chargeStatus: String, val held: Boolean?, val requestStatus: String?, val terminalId: String?, val acquirer: String?, val verification: String?)` com `toString()` que não mostra `terminalId` nem `acquirer`.
  - `ReceiptRequest` ganha `val card: ReceiptRequestCard? = null` (com padrão, para não quebrar quem constrói o tipo).
  - `ReceiptRequestsFacade.cardTerminals(): List<String>` (os apelidos, na ordem do servidor) e `ReceiptRequestsFacade.requestCard(folioId: String, input: CardReceiptInput, intent: Intent): ReceiptRequest` (corpo com `method` `CREDIT_CARD`/`DEBIT_CARD`, `card = CardRequest(mode = SMART_POS, terminal)`, `deposit` explícito e **sem** `expiresInMinutes`: vale o padrão do modo no servidor). Entrada inválida e `folioId` que não é UUID lançam `LocalValidationException` antes da rede, sem o valor na mensagem.
- No `app`: `ReceiptRequestSource` ganha `suspend fun cardTerminals(): List<String>` e `suspend fun requestCard(folioId: String, input: CardReceiptInput, intent: Intent): ReceiptRequest`; o `FakeReceiptRequestSource` dos testes ganha os dois, com terminais e respostas programáveis e a contagem de chamadas por `Idempotency-Key`.
- `ReceiptRequestRow` ganha `val method: String` (rótulo: "Pix", "Cartão de crédito", "Cartão de débito"; desconhecido "Outro (X)") e `val terminal: String?` (o `card.terminalId`); `charge` passa a vir de `pix.chargeStatus` ou de `card.chargeStatus`. O `toString()` da linha continua sem terminal.

**Critérios de aceite:**
- [ ] Teste do `ReceiptRequestsFacade` (padrão do `ReceiptRequestsFacadeTest`): `requestCard` manda `method` `CREDIT_CARD` e `DEBIT_CARD`, `card.mode` `SMART_POS`, o `terminal`, o `deposit`, sem `expiresInMinutes`, e o `Idempotency-Key` da `Intent`; terminal `pos 1` ou com 33 caracteres e valor 0,00 lançam antes da rede; `cardTerminals` devolve os apelidos e lista vazia; o `card` da resposta chega ao domínio com todos os campos, e um pedido Pix tem `card` nulo; o `toString()` do pedido não tem terminal nem adquirente.
- [ ] Teste da lista: a seção chama-se "Pedidos de recebimento"; uma linha de cartão mostra "Cartão de crédito", o terminal e a situação da cobrança do `card`; uma linha Pix fica igual à de antes; "Alocar" aparece num pedido de cartão `UNALLOCATED` e usa a mesma regra do Pix.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :core:test --tests '*ReceiptRequests*' :core:ktlintCheck :core:detekt :core:detektMain :core:detektTest :app:test --tests '*ReceiptRequest*' --tests '*Pix*' --tests '*FolioWiring*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest :demo-seed:compileTestKotlin` verde.

### Task 3: O diálogo "Cartão no terminal" e a verificação ao vivo

**Objetivo:** a conta oferece "Cartão no terminal" quando o servidor lista algum terminal; o diálogo pede o recebimento por cartão e acompanha a situação com um texto pt-BR que diz o que fazer em cada combinação do contrato, oferecendo "Pedir de novo" só quando é seguro; uma verificação ao vivo prova o fluxo contra o `zeny-front` com o provedor falso da E01.

**Áreas tocadas:** `app` (`app/.../folio/`: novo `CardRequestState.kt`, novo `CardDialogs.kt`, `CardText.kt` da Task 1, `FolioState.kt` e `FolioScreen.kt` na ação e no diálogo; `app/build.gradle.kts` só para a propriedade de entrada da verificação ao vivo, no padrão das `ZENY_LIVE_*`) e os testes (`CardRequestStateTest`, teste de UI do diálogo, teste de vazamento, `LiveSmartPosCheck`).

**Tamanho:** ~60 min; ~5 arquivos de produção.

**Depende de:** Task 1 (`CardText`) e Task 2 (`ReceiptRequestSource.cardTerminals`/`requestCard`, `CardReceiptInput`, `ReceiptRequestCard`).

**Decisões fixadas pelo plano:**
- **Ação:** `FolioState.canRequestCard` = porta dos pedidos presente, `billing.payments.receive`, conta aberta e lista de terminais não vazia. A lista é lida uma vez ao abrir a conta (e relida no `CARD_TERMINAL_UNKNOWN`); falha da leitura = lista vazia, sem erro na conta. O botão fica ao lado de "Pedir Pix", com `testTag("request-card")`. Sem terminal, nada muda na tela.
- **Diálogo "Cartão no terminal":** valor (`MoneyInput`), "Crédito"/"Débito" (escolha, padrão "Crédito"), o terminal (escolha entre os apelidos; com um só, já escolhido) e "Depósito (sinal)" (padrão desligado). Nenhum outro campo de texto. Conferência local pelo `CardReceiptInput.problems()` antes da rede.
- **Intenção:** `CardRequestState` no molde do `PixRequestState` (mesma porta, `openShift`, `readZone`, `onRecorded`, `onFolioClosed`, `onListChanged`): uma `Intent` por intenção pelo `FolioWrite`; com o resultado desconhecido as entradas travam e "Pedir" reenvia a mesma chave; duplo clique manda uma requisição só. "Pedir de novo" fecha o pedido atual e abre uma intenção nova (chave nova) com as mesmas entradas, destravadas.
- **Releitura:** a cada `PIX_POLL_MILLIS` (5 s), uma por vez, até o pedido `RECORDED` ou `UNALLOCATED`, ou a cobrança `FAILED`/`EXPIRED`; para ao fechar e ao "Pedir de novo"; a que chega depois é descartada. Só `RECORDED` chama `onRecorded` (a conta é relida); `UNALLOCATED` chama `onListChanged`.
- **Erros do pedido:** `CASHIER_SHIFT_REQUIRED` oferece "Abrir turno"; `FOLIO_CLOSED` chama `onFolioClosed`; `CARD_TERMINAL_UNKNOWN` → "O terminal escolhido não está mais disponível. Escolha outro." e relê a lista; outros pelo catálogo de mensagens do `core`, sem `code` cru.
- **Tabela da situação** (em `CardText`, um texto por caso; "Pedir de novo" só onde está marcado ✓). Avaliada nesta ordem:

  | Caso | Texto | Pedir de novo |
  |---|---|---|
  | pedido `RECORDED` | "Pagamento registrado na conta." | — |
  | pedido `UNALLOCATED` | "O pagamento chegou e aguarda a alocação em \"Pedidos de recebimento\"." | — |
  | `SUCCEEDED` e `held` | "Venda aprovada. O pagamento vale; a conciliação confere depois o que o adquirente mostrou." | — |
  | `SUCCEEDED` | "Venda aprovada no terminal; registrando na conta…" | — |
  | `PENDING` e `held` | "A venda está em conferência. Não cobre de novo: espere a conciliação." | — |
  | `FAILED` ou `EXPIRED` com `held` | "O dinheiro pode ter saído do cartão. Confira com o adquirente antes de cobrar de novo." | — (nunca) |
  | `FAILED` | "A venda foi recusada no terminal. O saldo não mudou; peça de novo se o hóspede quiser." | ✓ |
  | `EXPIRED` | "O pedido venceu sem venda no terminal. O saldo não mudou; peça de novo se quiser." | ✓ |
  | `PENDING` e `requestStatus` `FAILED` | "O pedido não chegou ao terminal. O saldo não mudou; peça de novo." | ✓ |
  | `PENDING` e `requestStatus` `PENDING` | "Enviando o pedido ao terminal…" | — |
  | `PENDING` (enviado) | "Aguardando a venda no terminal TERMINAL. Passe o cartão no terminal." | — |
  | `chargeStatus` desconhecido | "Situação da venda desconhecida (VALOR). Não cobre de novo; confira a conta." | — |

  `requestStatus` `DISMISSED` ou desconhecido com `PENDING` cai no "Aguardando a venda". O diálogo também mostra o rótulo da verificação quando houver.

**Critérios de aceite:**
- [ ] `CardRequestStateTest` com a fonte falsa, um caso por linha da tabela, incluindo `PENDING` com e sem `held`, `EXPIRED` e `FAILED` com `held` (sem "Pedir de novo"), `SUCCEEDED` com `held`, `requestStatus` `PENDING` e `FAILED`, e valor desconhecido de `chargeStatus`, `requestStatus`, `verification` e `status`, sem exceção.
- [ ] Duplo clique em "Pedir" cria um pedido só; depois de erro de rede, a repetição reaproveita a mesma `Idempotency-Key`; "Pedir de novo" usa outra (teste).
- [ ] Releitura depois de "Fechar" e depois de "Pedir de novo" é descartada (teste, Review Focus 1); `CARD_TERMINAL_UNKNOWN` relê os terminais e não repete sozinho (Review Focus 3).
- [ ] Sem terminal na lista, ou com a leitura dos terminais falhando, a conta não tem `request-card`, e o recebimento manual e o "Pedir Pix" ficam iguais (teste de UI).
- [ ] O diálogo não tem campo de texto além do valor (teste de UI que conta os campos de texto); o `toString()` do `CardRequestState` e do pedido não leva terminal, bandeira, final nem adquirente, e nada é gravado em `LocalSettings`/preferências (teste no molde do `PixRequestLeakTest`).
- [ ] `LiveSmartPosCheck` (`app/src/test/.../folio/`, ligada por `ZENY_LIVE_SMARTPOS=1`, no molde da `LiveFakePspCheck`, só contra endereço local): como a Recepcionista, lê os terminais, pede um cartão de crédito no `RECEPCAO_01`, aprova pela ação do mock (a mesma que a `LiveFakePspCardCheck` do `demo-seed` usa) e espera `RECORDED` (teto de 120 s); o pagamento da conta tem `card.terminalId` `RECEPCAO_01` e `verification` `PROVIDER_CONFIRMED`, e `CardText.sale` dele diz "confirmado pelo provedor". Outro pedido, recusado pela ação, fica com `chargeStatus` `FAILED`, o texto da tabela é o da recusa com "Pedir de novo", e o saldo da conta não muda. Rodada contra o `zeny-front` que já está de pé (`docker ps`: `zeny-front-*`), semeando antes se faltar conta (`NEED_SEED`).
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests '*Card*' --tests '*Folio*' --tests '*Pix*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde, e `ZENY_LIVE_SMARTPOS=1` com as variáveis `ZENY_LIVE_*` da `LiveFakePspCheck`: `timeout 600 ./gradlew :app:test --tests '*LiveSmartPosCheck*'` verde (saída anexada ao relatório).
