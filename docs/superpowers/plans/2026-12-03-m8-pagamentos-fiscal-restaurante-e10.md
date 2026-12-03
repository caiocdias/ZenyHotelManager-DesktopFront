# M8 E10 — Caução integrada no Smart POS, na conta — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; não há passo a passo nem código aqui, só o contrato.

**Goal:** na conta da hospedagem, a recepção pede uma caução por cartão no terminal Smart POS, acompanha a situação até `AUTHORIZED` ou a recusa, e captura (total ou parcial) ou libera a caução, numa seção "Cauções integradas" que só aparece quando há o que mostrar ou pedir.

**Architecture:** uma fachada nova no `core` (`CardAuthorizationsFacade`, ADR 0008) cobre as cinco operações Smart POS de `card-authorization-requests`; o `app` ganha uma porta (`CardAuthorizationSource`) no `FolioWiring`, um *state holder* da seção com a releitura de 5 s (H6) e os diálogos de pedido, captura e liberação, reaproveitando da E02 a lista de terminais, a `Intent` de idempotência, o padrão do `CardRequestState` e a situação de cartão (`CardText.situation`) do pedido de recebimento da captura.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do contrato (`sdk`), JUnit 5, WireMock do `zeny-front` (provedor falso, E01/E09).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E10 — Caução integrada no Smart POS, na conta" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0014, 0016, 0017, 0018 e 0019; contrato `api/openapi.yaml` (`/api/v1/folios/{folioId}/card-authorization-requests` e filhos; schemas `CardAuthorizationRequestResponse`, `RequestCardAuthorizationRequest`, `CaptureCardAuthorizationRequest`).

**Riscos:** dado pessoal ou segredo (bandeira, 4 últimos e terminal na resposta; ADR 0017); cálculo de valor monetário (valor da caução e da captura parcial digitados, até 2 casas, sobra mostrada); concorrência (releitura de 5 s concorrendo com pedido, captura e liberação; duplo clique; `409 CARD_CAPTURE_IN_PROGRESS`/`CARD_RELEASE_IN_PROGRESS`).

## Global Constraints

- Nada de JSON ou `code` cru na tela; enum extensível tolerado: valor desconhecido de `status`, `mode`, `requestStatus` ou `releaseStatus` não derruba a tela e tem texto pt-BR próprio (design §6.2).
- Uma `Idempotency-Key` por intenção (`Intent` do `core`): a repetição depois de erro de rede reaproveita a mesma chave; uma intenção nova (outro valor, outro terminal, outra caução) usa chave nova.
- As features falam com o servidor só pelo `core` (ADR 0008).
- Cartão (ADR 0017): nenhum campo de número de cartão ou CVV; o diálogo de pedido e o de captura só têm o campo de valor (o terminal é uma lista de escolha); NSU, código de autorização, bandeira, 4 últimos e terminal não vão para log, preferências nem `toString`. O `core` **não mapeia** `nsu` nem `authorizationCode` nesta etapa (a E11 decide o NSU do TEF).
- Hotel em produção: sem terminal na lista e sem caução integrada na conta, a conta faz a mesma tela de hoje (nem seção nem ação). A seção das cauções manuais (`PreAuthorizationSection`) não muda.
- O pedido e a liberação não exigem turno de caixa; a captura exige (os botões seguem a regra). A liberação vale com a conta encerrada; o pedido e a captura, não.
- Valor: texto decimal com até 2 casas, de 0,01 a 1.000.000,00, validado antes de enviar com a mesma regra do `Money` já usada no "Cartão no terminal" (E02). A captura parcial e a sobra são calculadas pelo servidor; a tela só mostra `capturedAmount` e `releasedAmount` como vieram.
- `expiresInMinutes` não é enviado no pedido Smart POS, como no `requestCard` da E02 (`ReceiptRequestsFacade`): a janela é a do modo no servidor.
- UI em pt-BR, código em inglês. Versões só no `gradle/libs.versions.toml` (nenhuma dependência nova nesta etapa).
- Comandos com `timeout` explícito; nenhum laço de espera; nunca `./gradlew --stop`.

## Review Focus

1. **Leitura da lista que falha** (servidor sem a rota, 403, 5xx, rede): a conta carrega igual; a seção fica oculta se a ação de pedir não está disponível, ou mostra "Não foi possível ler as cauções integradas." com "Tentar de novo" se está. Teste na Task 1.
2. **Releitura de 5 s concorrendo com uma escrita** (resposta velha da lista chegando depois da resposta da captura ou da liberação): a linha não volta à situação anterior; a releitura descarta resposta de geração antiga. Teste na Task 3.
3. **Valor digitado hostil** (`"1.000,50"`, `"0,001"`, `"-5"`, `"0"`, `"1000000,01"`, espaços, vazio): o botão fica desabilitado com o erro no campo e nenhuma chamada sai; `"92,05"` e `"92.05"` seguem a regra do `Money` da E02. Testes nas Tasks 2 e 3.
4. **Captura acima do pré-autorizado ou caução vencida entre a leitura e o clique** (`422 CARD_CAPTURE_EXCEEDS_AUTHORIZED`, `422 CARD_AUTHORIZATION_EXPIRED`, `409 CARD_AUTHORIZATION_NOT_ACTIVE`): mensagem do catálogo no diálogo, a seção é relida, nenhum pedido de recebimento é acompanhado. Teste na Task 3.
5. **Tela fechada com releitura ou diálogo em andamento**: fechar a conta (dispose do `FolioState`) para a releitura; nenhuma escrita é repetida sozinha. Teste na Task 1 (releitura) e na Task 2 (diálogo).

---

## Revisão de arquitetura

**Dispensada** (orquestrador, 2026-12-03). Conferido: a etapa não cria nem contraria ADR (a fachada nova fica no `core`, como manda o ADR 0008; o ADR 0019 trata do TEF, do acerto e do check-in, fora desta etapa); não quebra contrato público (só consome operações do pin `28e69a9fb17e`, sem mudar o que as telas existentes enviam); não faz migração; não muda fronteira de módulo (porta nova no `FolioWiring`, no padrão das portas da E02 e da E04); não traz peça nova de runtime (nenhuma dependência; o mock é o da E09). A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

**Escopo fora do plano (ruling):** o item "Encerramento da conta" da seção da etapa (`409 FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION` com `cardAuthorizationRequestIds`) não tem onde aparecer: o desktop não chama `POST /folios/{id}/close` (nenhuma tela encerra a conta; o encerramento vem com o check-out, cujo acerto da caução é da E13). Criar a ação de encerrar seria escopo novo. A E13 recebe a nota: o `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` com `cardAuthorizationRequestIds` aponta as linhas desta seção.

### Task 1: Cauções integradas — leitura no `core` e seção da conta

**Objetivo:** a conta lista as cauções integradas da folha numa seção "Cauções integradas", com o texto pt-BR de cada situação, relida a cada 5 s enquanto houver caução fora de estado final, e a seção só aparece quando a lista tem itens ou quando a ação de pedir está disponível.

**Critérios de aceite:**
- `CardAuthorizationsFacade.page` e `get` mapeiam `CardAuthorizationRequestResponse` para `CardAuthorization` (sem `nsu` nem `authorizationCode`), com `limit=200` e `nextCursor` exposto; o caminho e o `folioId` vão certos (teste com o executor falso do `core`, padrão de `ReceiptRequestsFacadeTest`): `./gradlew :core:test --tests '*CardAuthorizationsFacadeTest*' :core:ktlintCheck :core:detekt`.
- `CardAuthorizationText` dá, por linha, a situação e o "o que fazer" da tabela abaixo, um teste por valor de `status`, por valor de `requestStatus` (com `status` `PENDING`), por `held` `true`/`false`/nulo e por valor de `releaseStatus` (com `status` `AUTHORIZED`), mais um valor desconhecido de cada enum (incluindo `mode`) sem exceção: `./gradlew :app:test --tests '*CardAuthorizationTextTest*'`.
- Cada linha mostra modo, situação, valor, capturado, liberado, validade (`validUntil`, ou "—"), bandeira e 4 últimos (ou "—"), terminal e, no Smart POS, o texto de `requestStatus`, `held` e `releaseStatus` (teste de tela da seção).
- Visibilidade (teste do `FolioState` com as fontes falsas): sem porta `cardAuthorizations` no `FolioWiring`, nenhuma chamada nova e nada aparece; com porta, lista vazia e sem terminal → nem seção nem ação; lista vazia e com terminal e `billing.payments.receive` e conta aberta → seção com a ação (a ação em si é da Task 2: aqui, o predicado `canRequestCardAuthorization`, igual a `canRequestCard`); lista com itens e sem terminal → seção sem ação. A seção `PreAuthorizationSection` não muda (os testes existentes dela seguem verdes sem alteração).
- Falha da leitura da lista (Review Focus 1) não muda `FolioState.error` nem as outras seções: teste.
- Releitura: com alguma linha `PENDING`, ou `AUTHORIZED` com `releaseStatus` `PENDING`/`SENT`, a seção relê a cada 5 s (relógio de teste); com todas em estado final, para; `dispose` do `FolioState` para a releitura (Review Focus 5): teste.
- `toString` de `CardAuthorization` e do *state holder* não contém bandeira, 4 últimos nem terminal (teste no estilo de `CardRequestLeakTest`).
- Verificação da fatia: `./gradlew :core:test --tests '*CardAuthorization*' :core:ktlintCheck :core:detekt :app:test --tests '*CardAuthorization*' --tests '*FolioStateTest*' --tests '*PreAuthorizationSection*' :app:ktlintCheck :app:detekt`.

**Textos (cópia fixa):**

| Campo | Valor | Situação / o que fazer |
|---|---|---|
| `status` | `PENDING` | "Aguardando o terminal" |
| | `AUTHORIZED` | "Autorizada" — "Valor retido no cartão até a validade; capture ou libere." |
| | `DECLINED` | "Recusada" — "O cartão recusou a caução; peça outra se quiser." |
| | `EXPIRED` | "Vencida" — "A caução venceu sem captura." |
| | `CAPTURED` | "Capturada" — "O valor capturado entrou na conta; a sobra foi liberada." |
| | `RELEASED` | "Liberada" — "Nada foi cobrado." |
| | outro | "Situação não reconhecida" — "Leia a conta de novo; se continuar, avise o suporte." |
| `requestStatus` | `PENDING` | "Enviando ao terminal; o servidor repete o envio." |
| | `SENT` | "Conclua no terminal." |
| | `FAILED`, `DISMISSED` | "O envio ao terminal falhou; peça outra caução." |
| | outro | "Envio ao terminal em situação não reconhecida." |
| `held` | `true` | "Segura à espera da conciliação: não peça outra caução neste cartão." |
| `releaseStatus` | `PENDING` | "Liberação sendo enviada ao terminal." |
| | `SENT` | "Liberação enviada; aguardando a confirmação do provedor." |
| | `FAILED`, `DISMISSED` | "A liberação não foi enviada: o valor continua retido até o reenvio em Gestão › Pedidos ao provedor." |
| | outro | "Liberação em situação não reconhecida." |
| `mode` | `SMART_POS` / `TEF` / outro | "Smart POS" / "TEF" / "Outro terminal" |

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`CardAuthorizationsFacade.kt` novo; registro em `Facades.kt`), `core/src/test/...` ; `app/src/main/kotlin/com/zeny/desktop/app/folio/` (`CardAuthorizationSource.kt`, `CardAuthorizationText.kt`, `CardAuthorizationsState.kt`, `CardAuthorizationSection.kt` novos; `FolioWiring.kt`, `FolioState.kt`, `FolioScreen.kt` e a montagem do `FolioWiring` no `app`), `app/src/test/.../folio/` (fonte falsa `FakeCardAuthorizationSource.kt` e testes).

**Tamanho:** ~50 min; ~10 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `core`: `data class CardAuthorization(val id: String, val folioId: String, val mode: String, val status: String, val amount: Money, val capturedAmount: Money, val releasedAmount: Money, val validUntil: String?, val reportExpiresAt: String, val brand: String?, val last4: String?, val terminal: String?, val requestStatus: String?, val held: Boolean?, val releaseStatus: String?, val captureReceiptRequestId: String?, val requestedAt: String)` com `toString` sem `brand`, `last4` e `terminal`; `data class CardAuthorizationPage(val items: List<CardAuthorization>, val nextCursor: String?)`; `class CardAuthorizationsFacade` com `suspend fun page(folioId: String, cursor: String? = null): CardAuthorizationPage` e `suspend fun get(folioId: String, id: String): CardAuthorization`.
- `app`: `interface CardAuthorizationSource` com `page` e `get` (mesmas assinaturas) e, para as Tasks 2 e 3, `requestSmartPos`, `capture` e `release` (abaixo); `FolioWiring.cardAuthorizations: CardAuthorizationSource? = null`; `FolioState.cardAuthorizations: CardAuthorizationsState?` e `FolioState.canRequestCardAuthorization: Boolean`; `CardAuthorizationsState.reread()` (releitura imediata, usada pelas Tasks 2 e 3) e `items: List<CardAuthorization>`; `object CardAuthorizationText` com `situation(item: CardAuthorization): String` e `guidance(item: CardAuthorization): List<String>`.

### Task 2: Pedido "Caução no terminal"

**Objetivo:** a ação "Caução no terminal" abre um diálogo com o valor e o terminal (lista de `GET /card-terminals`), pede a caução Smart POS sem turno de caixa e acompanha a situação a cada 5 s até a caução sair de `PENDING`, com as recusas em pt-BR.

**Critérios de aceite:**
- `CardAuthorizationsFacade.requestSmartPos` envia `amount` e `card` `{mode: SMART_POS, terminal}`, sem `expiresInMinutes`, com a `Idempotency-Key` da `Intent` (teste do `core`).
- A ação aparece só com `canRequestCardAuthorization` (Task 1); não exige turno (teste com turno fechado).
- O diálogo só tem o campo de valor e a escolha do terminal (teste de tela: nenhum outro campo de texto); valores hostis da Review Focus 3 desabilitam o envio com erro no campo, sem chamada (teste).
- Duplo clique em "Pedir" faz uma chamada só; erro de rede mantém a mesma `Intent` na repetição; mudar valor ou terminal depois do erro gera `Intent` nova (teste no estilo de `CardRequestStateTest`).
- Recusas ligadas ao passo, com a mensagem do `ErrorCatalog`: `CARD_TERMINAL_UNKNOWN` relê os terminais e marca o campo do terminal; `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED` e `FOLIO_CLOSED` mostram a mensagem e mantêm o diálogo; `VALIDATION_FAILED` com campo vai ao campo (teste por código).
- Depois do `201`, o diálogo mostra a situação pela `CardAuthorizationText` e relê o pedido (`get`) a cada 5 s até `AUTHORIZED`, `DECLINED`, `EXPIRED` ou valor desconhecido; "Fechar" relê a seção (`CardAuthorizationsState.reread()`); com `DECLINED`, a ação de pedir continua disponível (teste).
- Fechar o diálogo ou a conta para a releitura do diálogo e nenhuma escrita é repetida (Review Focus 5): teste.
- `toString` do *state holder* do diálogo sem valor do terminal, bandeira nem 4 últimos (teste de vazamento).
- Verificação da fatia: `./gradlew :core:test --tests '*CardAuthorization*' :core:ktlintCheck :core:detekt :app:test --tests '*CardAuthorization*' --tests '*FolioStateTest*' :app:ktlintCheck :app:detekt`.

**Áreas tocadas:** `core/.../facade/CardAuthorizationsFacade.kt`; `app/.../folio/` (`CardAuthorizationRequestState.kt` e `CardAuthorizationDialogs.kt` novos; `CardAuthorizationSource.kt`, `FolioState.kt`, `FolioScreen.kt` ou `CardAuthorizationSection.kt` para o botão); testes em `core` e `app`.

**Tamanho:** ~45 min; ~5 arquivos de produção.

**Depende de:** Task 1 (`CardAuthorizationSource`, `CardAuthorizationsState.reread()`, `CardAuthorizationText`, `canRequestCardAuthorization`).

**Interfaces (produz):**
- `core`: `data class CardAuthorizationInput(val amount: Money, val terminal: String)` com `fun CardAuthorizationInput.problems(): Set<CardReceiptProblem>` (reusa `CardReceiptProblem.AMOUNT`/`TERMINAL` da E02); `suspend fun CardAuthorizationsFacade.requestSmartPos(folioId: String, input: CardAuthorizationInput, intent: Intent): CardAuthorization`.
- `app`: `CardAuthorizationSource.requestSmartPos` com a mesma assinatura; `FolioState.openCardAuthorizationRequest()` e `FolioState.cardAuthorizationRequest: CardAuthorizationRequestState?`.

### Task 3: Captura e liberação, e a verificação ao vivo

**Objetivo:** cada caução `AUTHORIZED` tem "Capturar" (total ou parcial, no turno aberto, acompanhando o pedido de recebimento da captura pela situação de cartão da E02 até o pagamento ser registrado) e "Liberar" (sem turno, também com a conta encerrada); a verificação ao vivo prova os três critérios ao vivo da etapa.

**Critérios de aceite:**
- `CardAuthorizationsFacade.capture` envia `{amount}` com a `Idempotency-Key` da `Intent` e devolve o `ReceiptRequest` do `core` (mesmo mapeamento do `ReceiptRequestsFacade`); `release` vai sem corpo, com `Idempotency-Key`, e devolve `CardAuthorization` (teste do `core`).
- "Capturar" aparece só em linha `AUTHORIZED`, com `billing.payments.receive` e a conta aberta; o diálogo só tem o campo de valor, preenchido com o valor da caução; sem turno aberto, a recusa `CASHIER_SHIFT_REQUIRED` oferece o mesmo atalho de abrir turno do "Cartão no terminal" (teste).
- Depois do `201` da captura, o diálogo acompanha o pedido de recebimento por `ReceiptRequestSource.get` a cada 5 s com `CardText.situation` até o pagamento ser registrado ou o pedido sair de `AWAITING_PAYMENT`; ao fechar, relê a conta e a seção (teste).
- "Liberar" aparece só em linha `AUTHORIZED` com `billing.payments.receive`, também com a conta encerrada, e pede confirmação sem campo de texto; a resposta atualiza a linha (teste).
- Recusas por código (teste por código): captura — `CARD_CAPTURE_EXCEEDS_AUTHORIZED` no campo do valor; `CARD_AUTHORIZATION_EXPIRED`, `CARD_AUTHORIZATION_NOT_ACTIVE`, `CARD_CAPTURE_IN_PROGRESS`, `CARD_RELEASE_IN_PROGRESS`, `FOLIO_CLOSED` e `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED` com a mensagem do catálogo e a releitura da seção, sem acompanhar pedido (Review Focus 4); liberação — `CARD_AUTHORIZATION_NOT_ACTIVE`, `CARD_CAPTURE_IN_PROGRESS` e `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`, idem.
- Duplo clique em "Capturar" ou "Liberar" faz uma chamada só; a repetição depois de erro de rede reaproveita a `Intent` (teste).
- Resposta velha da releitura da seção chegando depois da resposta da captura ou da liberação não volta a linha (Review Focus 2): teste com a fonte falsa controlando a ordem.
- Valores hostis da Review Focus 3 no diálogo de captura: sem chamada (teste).
- **Verificação ao vivo** `app/src/test/kotlin/com/zeny/desktop/app/folio/LiveCardAuthorizationCheck.kt`, pulada sem `ZENY_LIVE_CARD_AUTH=1` (padrão de `LiveSmartPosCheck`, com `FakePspAction`), contra o `zeny-front` semeado: (a) caução Smart POS aprovada pela ação `fake-psp-acao aprovar preautorizacao` aparece `AUTHORIZED` na leitura, com `validUntil`, `brand` e `last4`, e o saldo da conta antes e depois é igual; (b) a captura parcial dela, aprovada por `aprovar captura`, registra um pagamento do valor capturado na conta, e a caução fica `CAPTURED` com capturado + liberado = valor; a liberação de outra, aprovada por `aprovar liberacao`, a deixa `RELEASED` sem pagamento novo; (c) uma caução recusada por `recusar preautorizacao` fica `DECLINED`, `CardAuthorizationText.situation` dá "Recusada", e `canRequestCardAuthorization` continua verdadeiro. Comando: `(set -a; . /home/caio/repos/ZenyHotelManager-DesktopFront/.server/live-secrets.env; set +a; export ZENY_LIVE_ADMIN_PASSWORD="$(grep ^ZENY_ADMIN_PASSWORD= /home/caio/repos/ZenyHotelManager-DesktopFront/.server/zeny-front.env | cut -d= -f2-)"; ZENY_LIVE_CARD_AUTH=1 timeout 1200 ./gradlew :app:test --tests '*LiveCardAuthorizationCheck*' --rerun)` → tests/skipped/failures = N/0/0.
- Verificação da fatia: `./gradlew :core:test --tests '*CardAuthorization*' :core:ktlintCheck :core:detekt :app:test --tests '*CardAuthorization*' --tests '*FolioStateTest*' --tests '*CardRequest*' :app:ktlintCheck :app:detekt` e a verificação ao vivo acima.

**Áreas tocadas:** `core/.../facade/CardAuthorizationsFacade.kt`; `app/.../folio/` (`CardAuthorizationCaptureState.kt` novo; `CardAuthorizationDialogs.kt`, `CardAuthorizationSection.kt`, `CardAuthorizationsState.kt`, `CardAuthorizationSource.kt`, `FolioState.kt`); `app/src/test/.../folio/LiveCardAuthorizationCheck.kt` e testes.

**Tamanho:** ~55 min; ~6 arquivos de produção.

**Depende de:** Task 1 (seção, fonte, releitura) e Task 2 (pedido, usado pela verificação ao vivo).

**Interfaces (produz):**
- `core`: `suspend fun CardAuthorizationsFacade.capture(folioId: String, id: String, amount: Money, intent: Intent): ReceiptRequest`; `suspend fun CardAuthorizationsFacade.release(folioId: String, id: String, intent: Intent): CardAuthorization`.
- `app`: `CardAuthorizationSource.capture`/`release` com as mesmas assinaturas; `FolioState.openCardAuthorizationCapture(id: String)`, `FolioState.releaseCardAuthorization(id: String)` (com confirmação) e `FolioState.cardAuthorizationCapture: CardAuthorizationCaptureState?`.
