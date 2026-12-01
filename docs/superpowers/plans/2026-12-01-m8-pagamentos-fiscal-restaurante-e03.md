# M8 E03 — Cartão no terminal TEF — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** na conta da hospedagem, a recepção recebe por cartão no terminal TEF da estação: o desktop cria a intenção no servidor, passa a venda pela porta local do terminal (hoje só o simulador), reporta o resultado em `card-result` e confirma ou desfaz a venda no terminal pela tabela de decisão do contrato, num lugar só.

**Architecture:** o `core` ganha, no `ReceiptRequestsFacade`, o pedido TEF (`card: {mode: TEF}`, sem `terminal`) e o reporte (`POST …/receipt-requests/{id}/card-result`), e nada mais (ADR 0008). A porta do terminal TEF (`TefTerminal`: passar a venda, confirmar, desfazer) é do `app` (ADR 0017, decisão 2), com uma implementação só, o `TefSimulator`, que existe apenas com configuração explícita da estação (`-Dzeny.tef.simulator=true`, no padrão do `zeny.devShell`). A tabela de decisão (`TefDecision`) é uma função pura; o `TefSaleFlow` a executa (reporte, repetições com a chave certa, confirmar ou desfazer) e mantém um diário local da venda em andamento (`TefJournal`, sem NSU, autorização nem 4 últimos) para a recuperação da venda interrompida na abertura seguinte do app. A tela segue o molde do "Cartão no terminal" da E02 (`CardRequestState`, `FolioWrite`).

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (`BillingApi`, `CardRequest`, `CardResultRequest`, `CardResultResponse`), `java.util.prefs.Preferences`, testes JUnit/kotlin.test, testes de UI do Compose e `kotlinx-coroutines-test` já usados em `app/src/test/kotlin/com/zeny/desktop/app/folio/`, scripts de `tests/`.

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E03 — Cartão no terminal TEF" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2, o [ADR 0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), o [ADR 0008](../../adr/0008-fronteira-core-sdk.md), o [ADR 0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md) e, em `api/openapi.yaml`, a descrição de `reportCardResult` (a tabela de decisão), `requestReceipt`, `CardRequest`, `CardResultRequest` e `CardResultResponse`.

**Riscos:** cálculo de valor monetário (confirmar ou desfazer uma venda no cartão do hóspede: confirmar sem `RECORDED` cobra sem pagamento na conta; desfazer depois de `RECORDED` deixa pagamento sem cobrança); concorrência (duplo clique no pedido e no reporte, repetição automática com a chave certa, resposta que chega depois de fechar o diálogo); dado pessoal ou segredo (NSU, código de autorização, bandeira e 4 últimos: nunca em log, `toString`, preferências nem no diário); autorização (a ação depende de `billing.payments.receive`, e o `403` no reporte deixa a venda para conferência).

## Global Constraints

- **Cartão** (ADR 0017): nenhuma tela tem campo de número de cartão ou CVV, nem em demonstração. O diálogo TEF não tem campo de texto além do valor; o simulador decide por dois botões ("Aprovar" e "Recusar"). NSU, autorização, bandeira, 4 últimos e código de recusa não vão para log, `toString`, preferências nem para o diário `TefJournal`; bandeira e 4 últimos só aparecem na tela.
- **Fronteira** (ADR 0008 e ADR 0017): o `app` (inclusive `app/src/test`) não usa `io.ktor.client` nem `RawSdkAccess`; a rede nova entra no `core`. A porta `TefTerminal` e o simulador vivem no `app`, nunca no `core`.
- **Simulador** (ADR 0017 e ADR 0018): só existe com a propriedade de JVM `-Dzeny.tef.simulator=true` (nenhuma variável de ambiente: um `setx` de demonstração ligaria o simulador no pacote de produção). Sem isso, não há `TefTerminal`, e a ação TEF não aparece, com ou sem terminal configurado. `tools/prod-package/` nunca liga o simulador.
- **Regras do design §6.2:** nada de JSON ou `code` cru na tela; enum extensível tolerado (`outcome` desconhecido é "não confirmar"); uma `Idempotency-Key` por intenção, com as exceções do contrato para o reporte (tabela da Task 2).
- **Simulador gera dados coerentes com o contrato:** `nsu` só dígitos, de 6 a 12; `authorizationCode` de 6 letras maiúsculas e dígitos; `brand` entre `VISA`, `MASTERCARD` e `ELO`; `last4` 4 dígitos; `acquirer` `SIMULADOR`; `declineCode` `05` na recusa. Nunca 13 dígitos ou mais (a guarda de PAN do servidor recusaria).
- **Terminal da estação:** `[A-Za-z0-9_-]{1,32}`, guardado em maiúsculas (o servidor guarda assim).
- **Hotel em produção:** sem simulador ligado, a conta fica igual à de antes (o "Cartão no terminal" Smart POS da E02, o "Pedir Pix" e o recebimento manual não mudam).
- Nenhum pagamento nasce no front: só o reporte `RECORDED` relê a conta; o front nunca muda o saldo por conta própria.
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (no máximo 20 min por comando); nenhum laço de espera sem teto.
- A verificação de cada fatia inclui `:<módulo>:detektMain :<módulo>:detektTest` (o `detekt` simples não as roda).
- Docs e textos de UI em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul: desenvolvedor`.
- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura.

## Review Focus

1. O app fecha (ou cai) entre "Aprovar" no simulador e a resposta do reporte: na abertura seguinte, a venda é desfeita e a tela diz isso, com o valor e o terminal. Teste na Task 2 (recuperação) e na Task 3 (aviso).
2. A resposta `RECORDED` chega depois de o operador fechar o diálogo: a venda é confirmada assim mesmo (fechar não cancela o reporte em voo) e a conta é relida. Teste na Task 3.
3. Duplo clique em "Aprovar" no simulador ou em "Repetir o reporte": uma venda só no terminal e um reporte por vez. Teste na Task 2.
4. Erro de rede no reporte três vezes seguidas: a venda não é confirmada nem desfeita, fica "para conferência" com "Repetir o reporte" (chave nova), e a recuperação na abertura seguinte não a desfaz. Teste na Task 2.
5. Preferência de terminal com texto inválido (minúsculas, espaço, 33 caracteres) e simulador desligado com terminal configurado: o terminal é recusado ou guardado em maiúsculas, e a ação não aparece sem simulador. Teste na Task 2.

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 0, `revisor-arquitetura`, opus, agente `acdc0588ad956fcdc`). Revisão obrigatória: a etapa aplica o ADR 0017 e cria a porta `TefTerminal` no `app`. Sem achado Crítico. A tabela de decisão bate com o texto de `reportCardResult` linha a linha; `IDEMPOTENCY_KEY_IN_USE` → mesma chave e `DECLINED` com `approved` → `UNDO` são extensões aceitas.
- **Importantes aplicados no plano:** I1 fase `RECORDED` gravada antes do `confirm`, e a recuperação confirma, nunca desfaz; I2 validação local → `UNDO` sem escala (`of(error: Throwable, …)`); I3 o `ESCALATED` sai do diário no "Conferido"; I4 `TefInstanceLock` (instância única para o TEF) e `Mutex` no flow; I5 `recover()` sem fonte, flow no escopo da aplicação e a fonte por chamada; I6 `Cancelled`, `Failed`, exceções de `sell`/`confirm`/`undo` e o fechamento antes da escolha; I7 simulador só pela propriedade de JVM, com a divergência da letra da etapa registrada; I8 campos e ciclo de vida do disco listados, com a nota ao ADR 0017 nas "Decisões para o usuário"; I9 o comando ao vivo da `LiveTefCheck` e o risco de autorização no cabeçalho.
- **Menores aplicados:** `DECLINED` com `approved` escala; caso do `ApprovalRequired` no `403`; texto do `403` sem prometer repetição; `TefRecoveryNoticeTest` casa com `*Tef*`; `tests/test_docs.sh` na Task 2; o teste do pacote varre só os textos.
- **Notas que ficam:** sem `ARCHITECTURE.md`, o julgamento foi contra os ADRs, o design e o código; a alternativa de consultar o pedido no servidor antes de desfazer na recuperação vai às "Decisões para o usuário" do handoff.

---

### Task 1: O pedido TEF e o reporte do resultado no `core`

**Objetivo:** o `core` pede um recebimento por cartão no terminal TEF (`card: {mode: TEF}`, sem `terminal`) e reporta o resultado da venda em `card-result`, devolvendo o `outcome` como texto ou o `ApiError` com `status` e `code` intactos; a porta `ReceiptRequestSource` do `app` e a implementação em `ServerConnection` passam esses dois adiante.

**Áreas tocadas:** `core` (`core/src/main/kotlin/com/zeny/desktop/core/facade/ReceiptRequestsFacade.kt` e `ReceiptRequestsFacadeTest.kt`), `app` (`app/.../folio/ReceiptRequestSource.kt`, a implementação em `app/.../session/ServerConnection.kt`, o falso `app/src/test/.../folio/FakeReceiptRequestSource.kt`).

**Tamanho:** ~35 min; ~3 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para as Tasks 2 e 3):**
- `data class TefReceiptInput(val amount: Money, val method: CardMethod, val deposit: Boolean = false)` e `fun TefReceiptInput.problems(): Set<CardReceiptProblem>` (só `AMOUNT`, de 0,01 a 1.000.000,00).
- `data class CardResultInput(val terminalId: String, val approved: Boolean, val amount: Money, val nsu: String? = null, val authorizationCode: String? = null, val brand: String? = null, val last4: String? = null, val acquirer: String? = null, val declineCode: String? = null)`, com `toString()` só com `approved` e `amount` (nem terminal, nem NSU, autorização, bandeira, final, adquirente ou código de recusa).
- `ReceiptRequestsFacade.requestTef(folioId: String, input: TefReceiptInput, intent: Intent): ReceiptRequest` e `ReceiptRequestsFacade.reportCardResult(folioId: String, receiptRequestId: String, input: CardResultInput, intent: Intent): String` (o `outcome` do contrato, como veio; valor desconhecido passa sem exceção). As falhas são o `ApiError` do `ApiExecutor`, sem reclassificar.
- Validação local antes da rede (`LocalValidationException`, sem valor na mensagem), pelas regras de `CardResultRequest`: `terminalId` `[A-Za-z0-9_-]{1,32}`; `nsu` e `authorizationCode` até 20 letras e dígitos com no máximo 12 dígitos; `brand` só letras e espaços, até 20; `last4` exatamente 4 dígitos; `acquirer` `[A-Za-z0-9_]{1,30}`; `declineCode` até 6 letras e dígitos; `id`s UUID.
- `ReceiptRequestSource.requestTef(folioId, input, intent)` e `ReceiptRequestSource.reportCardResult(folioId, receiptRequestId, input, intent): String`, com as mesmas assinaturas; o `FakeReceiptRequestSource` ganha os dois com resposta programável (`outcome` ou `ApiError`) e registro das chamadas (corpo e `Intent`).

**Critérios de aceite:**
- [ ] Teste da fachada com o motor falso do `core` (molde do `ReceiptRequestsFacadeTest`): o pedido TEF manda `method` `CREDIT_CARD`/`DEBIT_CARD`, `card.mode` `TEF` e **nenhum** `card.terminal` nem `expiresInMinutes`; o reporte manda só os campos não nulos de `CardResultInput`, com `amount` decimal de 2 casas e a `Idempotency-Key` da `Intent`; `200 {"outcome":"RECORDED"}` → `"RECORDED"`; `{"outcome":"SOMETHING_NEW"}` → `"SOMETHING_NEW"`; `409 CARD_REPORT_CONFLICT`, `404`, `503` → `ApiError.Problem` com o `status` e o `code` do servidor.
- [ ] Teste: cada regra de validação local recusa antes da rede (nenhuma requisição sai), e um `nsu` de 13 dígitos é recusado.
- [ ] Teste: o `toString()` de `CardResultInput` não contém o terminal, o NSU, a autorização, a bandeira, o final nem o código de recusa.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :core:test --tests '*ReceiptRequestsFacade*' :core:ktlintCheck :core:detekt :core:detektMain :core:detektTest :app:test --tests '*ReceiptRequest*' --tests '*Card*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde.

### Task 2: A porta do terminal TEF, o simulador, a tabela de decisão e a venda interrompida

**Fatia crítica:** sim (cálculo de valor monetário: a regra que confirma ou desfaz a venda no cartão do hóspede).

**Objetivo:** o `app` tem a porta `TefTerminal` com o simulador, a configuração da estação, a tabela de decisão do `card-result` num lugar só e o fluxo que a executa com a chave certa em cada repetição; uma venda aprovada e não reportada com `RECORDED` é desfeita na abertura seguinte do app, e um teste de `tests/` prova que o pacote de produção não liga o simulador.

**Áreas tocadas:** `app` (novo pacote `app/src/main/kotlin/com/zeny/desktop/app/tef/`: `TefTerminal.kt`, `TefSimulator.kt`, `TefStation.kt`, `TefInstanceLock.kt`, `TefDecision.kt`, `TefSaleFlow.kt`, `TefJournal.kt`; os testes em `app/src/test/kotlin/com/zeny/desktop/app/tef/`), `tests/test_prod_package_tef.sh` (novo) e `tools/server-env/LEIA-ME.md` (uma linha: como abrir o app do pacote de demonstração com o simulador).

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** Task 1 (`CardResultInput`, `ReceiptRequestSource.reportCardResult`).

**Interfaces (produz, para a Task 3):**
- `interface TefTerminal { suspend fun sell(sale: TefSale): TefSaleResult; suspend fun confirm(saleId: String); suspend fun undo(saleId: String) }`, com `data class TefSale(val saleId: String, val amount: Money, val method: CardMethod, val terminalId: String)` e `sealed interface TefSaleResult { data class Approved(val nsu: String, val authorizationCode: String, val brand: String, val last4: String, val acquirer: String?) ; data class Declined(val declineCode: String?) ; data object Cancelled ; data class Failed(val reason: String) }` (os `toString()` não levam NSU, autorização, bandeira, final nem código de recusa). `Cancelled`: o operador desistiu antes da escolha (fechar o diálogo do simulador); `Failed`: o terminal não passou a venda. Nos dois, nada é reportado e a entrada sai do diário. Exceção em `sell` (resultado incerto): o fluxo tenta `undo` por melhor esforço e devolve `Held` com escala. Exceção em `confirm` ou `undo`: `Held` com escala, diário `ESCALATED`.
- `class TefSimulator(store: TefSimulatorStore, random: Random = Random.Default) : TefTerminal`: `sell` suspende até o operador escolher; expõe `val prompt: TefSale?` (estado do Compose: a venda à espera da escolha), `fun choose(approve: Boolean)` (a segunda escolha da mesma venda é ignorada) e `fun cancel()` (devolve `Cancelled` à venda em espera). Guarda as vendas aprovadas e ainda não confirmadas nem desfeitas em `TefSimulatorStore` (só `saleId`, valor e terminal); `confirm` e `undo` de venda desconhecida não lançam.
- `class TefStation(prefs: Preferences, prop: (String) -> String? = System::getProperty)`: `val simulatorEnabled: Boolean` (só a propriedade `zeny.tef.simulator` = `true`; nenhuma variável de ambiente); `var terminalId: String?` (valida `[A-Za-z0-9_-]{1,32}`, guarda em maiúsculas; inválido lança `IllegalArgumentException` sem gravar; `null` apaga); `val available: Boolean` = `simulatorEnabled && terminalId != null && lock != null`. Nó de preferências `com/zeny/desktop/tef`.
- `class TefInstanceLock` com `companion fun acquire(dir: Path): TefInstanceLock?`: trava exclusiva de arquivo (`FileChannel.tryLock` em `<dir>/tef.lock`, `dir` = `~/.zeny-desktop` em produção), mantida enquanto o app vive. Sem a trava (outra instância do app aberta no mesmo usuário), não há TEF nem `recover()` nesta instância.
- `enum class TefAction { CONFIRM, UNDO, HOLD, RETRY_SAME_KEY, RETRY_NEW_KEY }` e `data class TefDecisionResult(val action: TefAction, val escalate: Boolean, val text: String)`; `object TefDecision { fun of(outcome: String, approved: Boolean): TefDecisionResult; fun of(error: Throwable, approved: Boolean): TefDecisionResult }` (o `Throwable` cobre `ApiError` e `LocalValidationException`). A tabela, linha a linha do texto de `reportCardResult`:

  | Resposta | Ação | Escala |
  |---|---|---|
  | `200 RECORDED` | `CONFIRM` | não |
  | `200 DISCREPANCY` | `UNDO` | sim (conferir) |
  | `200 DECLINED` | `UNDO` se `approved` (resposta incoerente), senão `HOLD` sem venda (nada a confirmar) | sim se `approved`, senão não |
  | `outcome` desconhecido | `HOLD` | sim |
  | `422 CARD_AMOUNT_MISMATCH`, `400 VALIDATION_FAILED`, `400 PAYMENT_INTENT_INVALID`, `400 CARD_NUMBER_NOT_ACCEPTED`, `404` (qualquer código) | `UNDO` | não |
  | `409 CARD_REPORT_CONFLICT` | `HOLD` (**não desfaz**) | sim |
  | `409 CONCURRENT_UPDATE`, `409 IDEMPOTENCY_KEY_IN_USE` | `RETRY_SAME_KEY` | não |
  | `5xx` (`Problem` ou `Unexpected`), `Network`, timeout | `RETRY_NEW_KEY` | não |
  | `403` (qualquer código, inclusive `ApiError.ApprovalRequired`) | `HOLD` | sim ("Sem permissão para registrar a venda. Ela não foi confirmada nem desfeita: peça ao gerente que confira a conta.") |
  | `409 RECEIPT_REQUEST_NOT_CARD`, `409 RECEIPT_REQUEST_NOT_TEF` | `HOLD` | sim |
  | validação local (`LocalValidationException`: nada saiu para o servidor) | `UNDO` | não |
  | qualquer outro código ou erro (inclusive `SessionEnded`, `IncompatibleResponse`, `422 IDEMPOTENCY_KEY_REUSED`) | `HOLD` | sim |

  Com a venda recusada no terminal (`approved = false`), `UNDO` vira `HOLD` sem escala (não há venda a desfazer). Os textos são pt-BR, sem `code` cru.
- `class TefSaleFlow(terminal: TefTerminal, journal: TefJournal, scope: CoroutineScope)`, criado uma vez por abertura do app (escopo da aplicação, não da conexão) e só com a trava: `suspend fun run(source: ReceiptRequestSource, folioId: String, receiptRequestId: String, sale: TefSale): TefSaleOutcome` (a fonte é a da conexão atual) — um `Mutex` garante uma venda por vez no terminal; grava no diário a fase `SELLING`, passa a venda, grava `REPORTING` antes do primeiro reporte, reporta com uma `Intent` nova, executa a decisão (`RETRY_SAME_KEY` até 3 tentativas com 1 s entre elas, reusando a `Intent`; `RETRY_NEW_KEY` até 3 tentativas com 2 s, cada uma com `Intent` nova; esgotadas, vira `HOLD` com escala), grava a fase `RECORDED` **antes** de chamar `confirm`, confirma no terminal **só** com `CONFIRM`, desfaz só com `UNDO`, e grava a fase final (concluída apaga a entrada; `HOLD` com escala grava `ESCALATED`). `suspend fun retryReport(source: ReceiptRequestSource, saleId: String): TefSaleOutcome`: repete o mesmo reporte de uma venda em `ESCALATED` na mesma sessão, com `Intent` nova (o flow guarda em memória o `CardResultInput` dela, nunca no diário). `suspend fun recover(): List<TefInterruptedSale>` (sem fonte: só terminal e diário; roda na abertura, antes do login) — para cada entrada do diário: `SELLING` ou `REPORTING` → `undo`, entrada apagada e "desfeita"; `RECORDED` → `confirm`, nunca `undo`, entrada apagada e sem aviso; `ESCALATED` → nada no terminal e "para conferência", a entrada fica até `fun acknowledge(saleId: String)` (o "Conferido" do aviso) apagá-la; devolve a lista para a tela (`saleId`, valor e terminal, sem dados do cartão). O reporte em voo roda no `scope` do flow, não no da tela: fechar o diálogo não o cancela.
- `sealed interface TefSaleOutcome { data class Recorded(...) ; data class Undone(val text: String) ; data class Declined(val text: String) ; data class Held(val text: String, val canRetry: Boolean) }` e `data class TefInterruptedSale(val saleId: String, val amount: Money, val terminalId: String, val undone: Boolean)`.
- `interface TefJournal { fun put(entry: TefJournalEntry); fun remove(saleId: String); fun all(): List<TefJournalEntry> }`, com `data class TefJournalEntry(val saleId: String, val folioId: String, val receiptRequestId: String, val amount: Money, val terminalId: String, val phase: TefPhase)` e a implementação em `Preferences` (nó `com/zeny/desktop/tef/journal`); `TefSimulatorStore` no mesmo molde (nó `com/zeny/desktop/tef/simulator`, no máximo 50 vendas, as mais antigas saem). `TefPhase`: `SELLING`, `REPORTING`, `RECORDED`, `ESCALATED`. Os dois nós guardam só os campos listados aqui; é o que o disco ganha além do design §6.2 (endereço, último login, id do dispositivo e agora o terminal da estação), registrado nas "Decisões para o usuário" do handoff.

**Decisões fixadas pelo plano:**
- **Venda interrompida (ADR 0017, "Consequências"):** aprovada e sem `RECORDED` recebido → desfeita na abertura seguinte. Se o servidor gravou e a resposta se perdeu, a venda desfeita fica para a conciliação, como nos TEF de mercado; o diário não guarda o NSU (a regra de preferências da etapa), por isso a recuperação não pode repetir o reporte. Vai às "Decisões para o usuário" do handoff.
- **`HOLD` com escala não desfaz na recuperação:** `409 CARD_REPORT_CONFLICT` manda não desfazer, e os `403`, os `5xx` esgotados e o desconhecido podem ter gravado a venda. É uma exceção à frase do ADR 0017 ("desfaz a venda pendente"), registrada no handoff com a alternativa de, depois do login, a recuperação consultar o pedido no servidor antes de desfazer.
- **Simulador por propriedade de JVM, não por preferência:** diverge da letra da etapa ("o liga-desliga do simulador, nas preferências locais") para que nada na tela possa ligá-lo e o pacote de produção nunca o ligue (ADR 0017, decisão 2). Só o terminal da estação fica nas preferências. Registrado no handoff.

**Critérios de aceite:**
- [ ] `TefDecisionTest`: um caso por linha da tabela acima (cada código e cada `outcome` do texto de `reportCardResult`, `404` com e sem código, `500` e `503` como `Problem`, `502` como `Unexpected`, `Network`), com a ação, a escala e a chave usada na repetição; `outcome` desconhecido não confirma; com `approved = false` nenhum caso desfaz.
- [ ] `TefSaleFlowTest` (fonte falsa, simulador com loja em memória, tempo virtual): `RECORDED` grava a fase `RECORDED` antes do `confirm`, confirma e apaga o diário; `LocalValidationException` desfaz sem escala; `Cancelled` e `Failed` não reportam; exceção em `confirm` → `Held` com escala; duas vendas simultâneas no mesmo flow passam pelo terminal uma de cada vez; `DISCREPANCY` desfaz; `409 CONCURRENT_UPDATE` duas vezes e depois `RECORDED` → três reportes com a mesma `Idempotency-Key`; `503` e depois `RECORDED` → dois reportes com chaves diferentes; três erros de rede → `Held(canRetry = true)`, nada confirmado nem desfeito, diário `ESCALATED`, e `retryReport` usa outra chave; `409 CARD_REPORT_CONFLICT` nunca chama `undo`; o terminal nunca recebe `confirm` sem `RECORDED`.
- [ ] Teste da venda interrompida: venda aprovada, reporte nunca respondido, flow descartado; um `TefSaleFlow` novo sobre o mesmo diário e a mesma loja do simulador → `recover()` desfaz a venda no simulador e devolve `TefInterruptedSale(undone = true)` com o valor e o terminal; entrada `RECORDED` → `confirm` no simulador, nunca `undo`, sem aviso; entrada `ESCALATED` → nada no terminal e `undone = false`, e ela continua no diário até `acknowledge`.
- [ ] Teste da trava: com a trava tomada por outra `TefInstanceLock` no mesmo diretório, `acquire` devolve `null` e `TefStation.available` é falso.
- [ ] Teste do simulador: duplo `choose(true)` cria uma venda só; os dados gerados seguem as regras das Global Constraints em 1.000 vendas (nenhum `nsu` com 13 dígitos ou mais).
- [ ] Teste da estação: sem a propriedade (mesmo com `ZENY_TEF_SIMULATOR=1` no ambiente), `simulatorEnabled` é falso e `available` é falso mesmo com terminal; `caixa_01` grava `CAIXA_01`; `"CAIXA 01"`, `""` e 33 caracteres são recusados sem gravar.
- [ ] Teste de vazamento: depois de uma venda aprovada (com NSU, autorização, bandeira e final conhecidos), nenhum desses valores aparece nas preferências (nós `com/zeny/desktop/tef/**`), nos `toString()` de `TefSale`, `TefSaleResult`, `TefJournalEntry`, `TefSaleOutcome` e nos logs capturados.
- [ ] `tests/test_prod_package_tef.sh`: monta o pacote de produção (molde de `tests/test_prod_package_fake_psp.sh`, com o JAR falso) e falha se `Zeny.cmd`, o `LEIA-ME.md` ou qualquer arquivo de texto do pacote (não o JAR, que contém a string) contém `zeny.tef.simulator`; também falha se os arquivos de `tools/prod-package/` a contêm.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests 'com.zeny.desktop.app.tef.*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` e `bash tests/run.sh tests/test_prod_package_tef.sh` e `bash tests/run.sh tests/test_docs.sh` verdes.

### Task 3: A ação "Cartão TEF" na conta, o terminal da estação, o aviso da venda desfeita e a verificação ao vivo

**Objetivo:** com o simulador ligado e um terminal configurado na estação, a conta oferece "Cartão TEF"; o diálogo pede a intenção ao servidor, mostra o simulador ("Aprovar" ou "Recusar"), reporta pelo `TefSaleFlow` e diz em pt-BR o que aconteceu; o terminal da estação é configurado num diálogo que só existe com o simulador ligado; a abertura do app avisa a venda desfeita pela recuperação; uma verificação ao vivo prova o fluxo contra o `zeny-front`.

**Áreas tocadas:** `app` (`app/.../folio/`: novo `TefRequestState.kt`, novo `TefDialogs.kt`, `CardText.kt` com os textos TEF, `FolioState.kt`, `FolioScreen.kt`, `FolioWiring.kt`; `app/.../tef/TefStationDialog.kt`; `Main.kt`, `AppController.kt` e `AppRoot.kt` para tomar a trava, criar a estação, o simulador e o `TefSaleFlow` no escopo da aplicação (fora da conexão), rodar `recover()` uma vez na abertura e mostrar o aviso; `FolioWiring` recebe o flow e a fonte da conexão atual; `app/build.gradle.kts` só para a propriedade de entrada da verificação ao vivo, no padrão das `ZENY_LIVE_*`), os testes (`TefRequestStateTest`, teste de UI do diálogo e da conta, `TefRecoveryNoticeTest`, `LiveTefCheck`).

**Tamanho:** ~60 min; ~10 arquivos de produção.

**Depende de:** Task 1 (`requestTef`, `TefReceiptInput`) e Task 2 (`TefStation`, `TefSimulator`, `TefSaleFlow`, `TefSaleOutcome`, `TefInterruptedSale`).

**Decisões fixadas pelo plano:**
- A ação "Cartão TEF" (`testTag` `request-tef`) aparece só com `TefStation.available` e as mesmas condições do "Pedir Pix" (permissão e conta aberta); sem isso, a conta fica igual à de antes.
- O diálogo tem o valor, "Crédito"/"Débito" (padrão crédito) e "Depósito (sinal)" (padrão desligado), mais nada. O pedido usa o `FolioWrite` da E02 (`CASHIER_SHIFT_REQUIRED` com o atalho "Abrir turno", `FOLIO_CLOSED`, `PAYMENT_INVALID` ao lado do valor). `PAYMENT_TEF_NOT_ENABLED` mostra o texto do catálogo e o terminal **não** é acionado.
- Feito o pedido, o diálogo mostra o simulador ("Simulador do terminal TEF — R$ X", "Aprovar", "Recusar") e depois o resultado do `TefSaleOutcome`: `Recorded` → "Venda aprovada e registrada. Confirmada no terminal." e a conta é relida; `Declined` → "A venda foi recusada no terminal. O saldo não mudou."; `Undone` → o texto da decisão; `Held` → o texto da decisão e, com `canRetry`, "Repetir o reporte". Fechar o diálogo antes da escolha no simulador chama `TefSimulator.cancel()` (nada reportado; a intenção no servidor vence sozinha). Fechar o diálogo durante o reporte não o cancela: o resultado chega ao `TefSaleFlow`, e um `RECORDED` tardio relê a conta.
- O diálogo "Terminal TEF desta estação" (campo do identificador, "Salvar", "Remover") é aberto pelo menu da casca onde fica o sino de notificações (`AppRoot`) e só existe com `simulatorEnabled`.
- Na abertura, com `simulatorEnabled`, o app roda `TefSaleFlow.recover()` uma vez e, se a lista não vier vazia, mostra depois do login um aviso por venda: "Uma venda no cartão de R$ X no terminal Y ficou sem resposta do servidor e foi desfeita no terminal. Confira a conta antes de cobrar de novo." (desfeita) ou "Uma venda no cartão de R$ X no terminal Y ficou para conferência e não foi desfeita. Confira a conta com o gerente." (para conferência), este com o botão "Conferido" (`TefSaleFlow.acknowledge`).

**Critérios de aceite:**
- [ ] `TefRequestStateTest` (fonte falsa, simulador em memória): aprovado + `RECORDED` → relê a conta e confirma no terminal; recusado → `Declined` e o saldo não é relido como mudado; `PAYMENT_TEF_NOT_ENABLED` no pedido → texto pt-BR e o simulador nunca recebe `sell`; duplo clique no pedido → um pedido só; fechar com o reporte em voo e o `RECORDED` chegando depois → confirmado e a conta relida.
- [ ] Teste de UI: sem simulador, ou com simulador e sem terminal, a conta não tem `request-tef` e fica igual à de antes; com os dois, tem. O diálogo TEF tem só o valor como campo de texto.
- [ ] `TefRecoveryNoticeTest`: com uma venda interrompida no diário, a abertura mostra o aviso com o valor e o terminal; o "Conferido" de uma venda para conferência a tira do diário, e ela não volta na abertura seguinte.
- [ ] `LiveTefCheck` (opt-in `ZENY_LIVE_TEF=1`, molde da `LiveSmartPosCheck`), contra o `zeny-front` semeado, pelo `core` e o simulador sem tela: aprovado → `RECORDED`, e a conta tem o pagamento com `card.mode` `TEF` e `verification` `UNVERIFIED` ("não verificado"); recusado → `DECLINED`, e o saldo não muda; o mesmo reporte repetido (mesmo NSU e terminal, chave nova) → o mesmo `outcome`, e a conta tem um pagamento só dessa venda. A verificação não imprime NSU, autorização nem terminal. Comando ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_TEF=1 timeout 600 ./gradlew :app:test --tests '*LiveTefCheck*' --rerun)`, com o `zeny-front` semeado; o desenvolvedor roda se o ambiente estiver de pé e relata, e o orquestrador roda antes do fechamento.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests '*Tef*' --tests '*Folio*' --tests '*Card*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde (a `LiveTefCheck` pula sem o opt-in).
