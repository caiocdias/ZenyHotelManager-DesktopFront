# M8 E04 — Devolução Pix pelo provedor — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** num pagamento Pix que entrou pelo provedor, a recepção pede a devolução de parte ou de todo o valor, com motivo, passando pela aprovação de superior quando o servidor pede; a conta acompanha a situação até o provedor confirmar (o servidor registra o reembolso) ou recusar, quem tem turno aberto aloca um pedido "a alocar", e as devoluções "a alocar" aparecem nas pendências do fechamento.

**Architecture:** o `core` ganha o `RefundRequestsFacade` (`GET`/`POST /folios/{id}/refund-requests`, `GET …/{refundRequestId}`, `POST …/{refundRequestId}/allocate`), com o pedido como `ApprovableAction` pelo ajudante `approvable` que já renova a `Idempotency-Key` e anexa o `X-Approval-Token` na repetição aprovada (decisão D2 do M1), e o `EndOfDayFacade.pending()` passa a entregar `refundRequests`, que hoje lê e descarta. O `app` ganha a porta `RefundRequestSource`, a seção "Pedidos de devolução" da conta (lista, situação e "Alocar"), a linha nova nas pendências do fechamento e o diálogo "Devolver pelo provedor", no molde do `RefundState` (aprovação, `FolioWrite`) e do `PixRequestState` (releitura a cada 5 s com o diálogo aberto). Fronteira pelo ADR 0008: o `app` só fala pelo `core`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (`BillingApi`, `ReportsApi`), kotlin.test com `MockEngine` no `core` e testes de estado e de UI do Compose em `app/src/test/kotlin/com/zeny/desktop/app/folio/` e `…/endofday/`.

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E04 — Devolução Pix pelo provedor" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2, o [ADR 0008](../../adr/0008-fronteira-core-sdk.md) e os schemas `RequestRefundRequest`, `RefundRequestResponse`, `RefundRequestProviderResponse`, `CursorPageRefundRequestResponse`, `PendingRefundRequestResponse` e `PaymentResponse` de `api/openapi.yaml` (operações `listRefundRequests`, `requestRefund`, `getRefundRequest`, `allocateRefundRequest`).

**Riscos:** autenticação ou autorização (ação sensível com `APPROVAL_REQUIRED`: a repetição aprovada leva o `X-Approval-Token` e **outra** `Idempotency-Key`; a repetição depois de erro de rede, sem aprovação, reaproveita a mesma; o token nunca vai a log nem a `toString`); dado pessoal ou segredo (o motivo da devolução e o token de aprovação fora de log, `toString` e disco); concorrência (releitura de 5 s × fechar e pedido novo; repetição com a mesma chave; duplo clique em "Alocar"; acrescentado depois da revisão final, I1, e levado ao testador de etapa).

**Decisão da H3 (conferida no servidor fixado, só leitura):** a H3 cai. `PaymentService.receive` cria uma intenção `MANUAL` para todo recebimento manual, então `paymentIntentId` vem preenchido em todos os pagamentos (`db424c51c752`, `PaymentService.kt:175-186`; `RefundRequestService.requireIntegrated` recusa só pela intenção `MANUAL`). Opção adotada (ruling do orquestrador): a ação "Devolver pelo provedor" aparece só no pagamento cujo id é o `paymentId` de um pedido de recebimento **Pix** `RECORDED` da mesma conta (a lista de pedidos de recebimento que a conta já lê desde a M7 E15). Pagamento manual nunca a ganha, nem na VPS. A recusa `REFUND_REQUEST_NOT_INTEGRATED` continua tratada (texto do catálogo com o caminho do "Reembolsar"). O orquestrador abre o `PF-14` (o `PaymentResponse` dizer o provedor do recebimento) no fechamento.

## Global Constraints

- **Fronteira** (ADR 0008): o `app` (inclusive `app/src/test`) não usa `io.ktor.client` nem `RawSdkAccess`; o que é novo de rede entra no `core`.
- **Regras do design §6.2:** nada de JSON ou `code` cru na tela; enum extensível tolerado (`status`, `provider.refundStatus`, `provider.sending`, `method` e `failureCode` desconhecidos viram "Outro (VALOR)" pelo `ExtensibleEnumLabels` ou o texto genérico do catálogo e não derrubam a tela); uma `Idempotency-Key` por intenção (a mesma enquanto o resultado é desconhecido; resposta definitiva gera outra), com a exceção do contrato: a repetição aprovada usa chave nova.
- **Nenhum reembolso nasce no pedido:** o front nunca muda o saldo por conta própria; só o pedido que chega `RECORDED` (pelo pedido, pela releitura ou pela alocação) relê a conta.
- **Motivo:** obrigatório, de 1 a 200 caracteres sem os espaços das pontas (a edição que passaria disso é recusada, como no `RefundState`); nunca vai a log, `toString` de entrada, estado ou linha, nem a preferências. A resposta do pedido não traz motivo, e a tela não o mostra depois de enviado.
- **Hotel em produção:** sem pedido de recebimento Pix `RECORDED` na conta (a VPS sem provedor), nenhum pagamento ganha ação nova; sem pedido de devolução, a seção "Pedidos de devolução" não aparece; com `refundRequests` vazia, a aba "Pendências" do fechamento fica igual à de antes.
- **Aprovação:** `APPROVAL_REQUIRED` passa pelo diálogo do M1 (`ApprovalCoordinator`, injetado como o `approve` do `RefundState`); cancelar a aprovação deixa "Aprovação cancelada. A devolução não foi pedida." e destrava com a mesma intenção.
- Recusas em pt-BR pelo `ErrorCatalog` (já tem os códigos): `REFUND_REQUEST_NOT_INTEGRATED`, `PAYMENT_NOT_REFUNDABLE`, `REFUND_EXCEEDS_REFUNDABLE`, `FOLIO_CLOSED`, `PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED`, `CASHIER_SHIFT_REQUIRED` (com o atalho de abrir turno, como no `RefundState`), `UNKNOWN_PAYMENT`, `REFUND_REQUEST_NOT_UNALLOCATED`, `REFUND_REQUEST_NOT_FOUND`. Conferir que `REFUND_REQUEST_NOT_INTEGRATED` diz para usar o "Reembolsar" (o reembolso manual da conta); se o texto não diz, ajustar no catálogo.
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (no máximo 20 min por comando); nenhum laço de espera sem teto.
- A verificação de cada fatia inclui `:<módulo>:detektMain :<módulo>:detektTest` (o `detekt` simples não as roda; lição da E01).
- Docs e textos de UI em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul: desenvolvedor`.
- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura.

## Revisão de arquitetura

- **Veredito:** dispensada. Conferido: a etapa usa operações que já existem no pin (`db424c51c752`) pelo `core` (ADR 0008), com o ajudante de aprovação que já existe (D2 do M1); não cria nem contraria ADR ou ARCHITECTURE; não quebra contrato público (só acrescenta o `RefundRequestsFacade` e um campo com padrão em `EndOfDayPending`); sem migração, sem fronteira nova de módulo e sem peça nova de runtime (o provedor falso e a ação do mock já entraram na E01). A troca da H3 (a ação ligada ao pedido de recebimento Pix `RECORDED`, e não ao `paymentIntentId`) é regra de tela, não de arquitetura. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

## Review Focus

1. Releitura de 5 s que chega depois de "Fechar" ou de um pedido novo: é descartada e não sobrescreve a situação do pedido atual. Teste na Task 3.
2. Aprovação concedida e a repetição aprovada falha por rede: o estado não reenvia sozinho com a chave da primeira tentativa nem sem o token; o resultado fica desconhecido com "Conferir os pedidos de devolução" e a mesma intenção travada. Teste na Task 3.
3. `REFUND_EXCEEDS_REFUNDABLE` porque outro pedido em andamento já reservou o valor: a mensagem do catálogo aparece, o valor digitado fica e nada é reenviado. Teste na Task 3.
4. Pedido `FAILED` com `failureCode` desconhecido do catálogo: a linha mostra "Recusada pelo provedor" e o texto genérico, sem o código cru. Teste na Task 2.
5. "Alocar" com a conta encerrada (`409 FOLIO_CLOSED`) ou sem turno (`422 CASHIER_SHIFT_REQUIRED`): mensagem em pt-BR, a lista é relida e o botão continua só nos `UNALLOCATED`. Teste na Task 2.

---

### Task 1: Pedidos de devolução no `core` e nas pendências do fechamento

**Objetivo:** o `core` pede, lista, lê e aloca pedidos de devolução, com o pedido como ação aprovável, e o `EndOfDayFacade.pending()` entrega as devoluções "a alocar".

**Áreas tocadas:** `core` (novo `core/src/main/kotlin/com/zeny/desktop/core/facade/RefundRequestsFacade.kt`; `ZenyCore.kt` com a propriedade `refundRequests`; `EndOfDayFacade.kt`) e os testes em `core/src/test/kotlin/com/zeny/desktop/core/facade/` (novo `RefundRequestsFacadeTest.kt`; `EndOfDayFacadeTest.kt` e `EndOfDayRefundParsingAttackTest.kt`, cuja asserção "lista descartada" passa a "lista entregue").

**Tamanho:** ~40 min; ~3 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para as Tasks 2 e 3):** pacote `com.zeny.desktop.core.facade`:
- `data class ProviderRefundInput(val amount: Money, val reason: String)` com `toString()` = `"ProviderRefundInput(amount=$amount)"` (sem motivo); `enum class ProviderRefundProblem { AMOUNT, REASON }` e `fun ProviderRefundInput.problems(): Set<ProviderRefundProblem>` (valor positivo; motivo de 1 a 200 caracteres depois do `trim`).
- `data class RefundRequestProvider(val refundStatus: String, val sending: String)`.
- `data class RefundRequest(val id: String, val folioId: String, val paymentId: String, val amount: Money, val deposit: Boolean, val method: String, val status: String, val provider: RefundRequestProvider?, val failureCode: String?, val refundPaymentId: String?, val requestedAt: String, val requestedBy: String, val settledAt: String?, val approvedBy: String?)` — os enums como texto, como o `ReceiptRequest`.
- `object RefundRequestStatuses { const val AWAITING_REFUND; UNALLOCATED; RECORDED; FAILED }` (as constantes do contrato, para o `app` comparar sem texto solto).
- `class RefundRequestsFacade`:
  - `fun request(folioId: String, paymentId: String, input: ProviderRefundInput, intent: Intent): ApprovableAction<RefundRequest>` — ids conferidos como UUID e `problems()` vazio antes de montar (senão `LocalValidationException`, sem o valor nem o motivo na mensagem); corpo `RequestRefundRequest(amount, paymentId, reason.trim())`; pelo `executor.approvable(intent)`, que já usa a chave da `Intent` sem token e renova a chave com o token.
  - `suspend fun list(folioId: String): List<RefundRequest>` — todas as páginas (`CursorPager`, como `preAuthorizations`), na ordem do servidor.
  - `suspend fun get(folioId: String, refundRequestId: String): RefundRequest`.
  - `suspend fun allocate(folioId: String, refundRequestId: String, intent: Intent): RefundRequest`.
- `ZenyCore.refundRequests: RefundRequestsFacade` (e o mesmo acesso que o `ReceiptRequestsFacade` tem pela conexão do `app`, se houver um padrão de exposição).
- No `EndOfDayFacade`: `data class PendingRefund(val refundRequestId: String, val folioId: String, val folioNumber: String, val amount: Money, val method: String, val settledAt: Instant)` com `toString()` sem valor; `EndOfDayPending` ganha `val refunds: List<PendingRefund> = emptyList()` (com padrão, para não quebrar quem constrói o tipo). O tratamento de `refundRequests` ausente ou nulo segue o que o `EndOfDayRefundParsingAttackTest` já fixa.

**Critérios de aceite:**
- [ ] `RefundRequestsFacadeTest` (`MockEngine`): o pedido sem token manda `Idempotency-Key` da intenção e nenhum `X-Approval-Token`; a `ApprovableAction.run(token)` manda o token e uma chave **diferente** da primeira; duas execuções sem token da mesma `Intent` (repetição depois de erro de rede) mandam a mesma chave; o corpo tem `amount` com 2 casas, `paymentId` e o motivo sem os espaços das pontas.
- [ ] Teste: `403 APPROVAL_REQUIRED` sobe como `ApiError.ApprovalRequired`; `422 REFUND_EXCEEDS_REFUNDABLE` e `422 REFUND_REQUEST_NOT_INTEGRATED` sobem com o `code`.
- [ ] Teste: entrada inválida (valor zero, motivo vazio, motivo com 201 caracteres, id que não é UUID) lança antes da rede (nenhuma requisição no `MockEngine`) e a mensagem não contém o motivo.
- [ ] Teste: `list` segue o `nextCursor` até o fim; `provider` nulo, `status` e `refundStatus` desconhecidos e `failureCode` presente viram o domínio sem exceção; `allocate` manda `Idempotency-Key` e devolve o pedido `RECORDED`.
- [ ] Teste: `EndOfDayFacade.pending()` com um item em `refundRequests` entrega `refunds` com esse item, e as outras listas iguais; com a lista vazia, `refunds` vazia.
- [ ] Teste: `toString()` de `ProviderRefundInput` não contém o motivo.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :core:test --tests '*RefundRequest*' --tests '*EndOfDay*' :core:ktlintCheck :core:detekt :core:detektMain :core:detektTest` verde, e o trio do `app` (`:app:test --tests '*EndOfDay*' :app:ktlintCheck :app:detektMain`) verde, porque o `app` usa o `EndOfDayPending`.

### Task 2: "Pedidos de devolução" na conta e as devoluções "a alocar" no fechamento

**Objetivo:** a conta mostra a seção "Pedidos de devolução" quando há pedidos (valor, forma, situação, recusa em pt-BR e "Alocar" nos `UNALLOCATED`), e a aba "Pendências" do fechamento lista as devoluções "a alocar" com o caminho para a conta, como já faz com os pedidos de recebimento "a alocar".

**Áreas tocadas:** `app` (`app/src/main/kotlin/com/zeny/desktop/app/folio/`: novos `RefundRequestSource.kt`, `RefundRequestsState.kt`, `RefundRequestSection.kt` e `RefundRequestText.kt`; `FolioScreen.kt` e `FolioWiring.kt` para montar a seção; `app/.../session/ServerConnection.kt` para implementar a porta; `app/.../endofday/EndOfDayPendingState.kt`, `EndOfDayScreen.kt` e `EndOfDayText.kt`) e os testes de `app/src/test/kotlin/com/zeny/desktop/app/folio/` (novo `FakeRefundRequestSource.kt`) e `…/endofday/`.

**Tamanho:** ~50 min; ~10 arquivos de produção.

**Depende de:** Task 1.

**Interfaces:**
- Consome da Task 1: `RefundRequestsFacade.list/get/allocate`, `RefundRequest`, `RefundRequestStatuses`, `PendingRefund`, `EndOfDayPending.refunds`.
- Produz, para a Task 3:
  - `interface RefundRequestSource` com `fun request(folioId: String, paymentId: String, input: ProviderRefundInput, intent: Intent): ApprovableAction<RefundRequest>`, `suspend fun list(folioId: String): List<RefundRequest>`, `suspend fun get(folioId: String, refundRequestId: String): RefundRequest` e `suspend fun allocate(folioId: String, refundRequestId: String, intent: Intent): RefundRequest`; o `FakeRefundRequestSource` dos testes implementa os quatro, com respostas programáveis, erros por chamada e as chaves e tokens recebidos.
  - `internal object RefundRequestText` com `fun status(value: String): String` (`AWAITING_REFUND` → "Aguardando o provedor", `UNALLOCATED` → "A alocar", `RECORDED` → "Devolvida", `FAILED` → "Recusada pelo provedor"; desconhecido "Outro (X)") e `fun failure(code: String?): String?` (o texto do `ErrorCatalog` quando o código existe, senão "O provedor recusou a devolução."; nunca o código cru).
  - `class RefundRequestsState` (a seção): `val rows: List<RefundRequestRow>`, `fun reload()`, `fun allocate(row: RefundRequestRow)`, `val message: String?`, e `fun onRecorded(listener: () -> Unit)` ou o equivalente para reler a conta quando um pedido vira `RECORDED`. `data class RefundRequestRow(val id: String, val paymentId: String, val amount: String, val method: String, val status: String, val failure: String?, val canAllocate: Boolean)` com `toString()` só com ids e status.
- A Task 3 usa a releitura da seção para mostrar o pedido novo; ela não muda a `RefundRequestSection`.

**Critérios de aceite:**
- [ ] Teste de estado (fonte falsa): pedidos `AWAITING_REFUND`, `UNALLOCATED`, `RECORDED` e `FAILED` com `failureCode` conhecido e desconhecido viram as linhas com os textos acima; `canAllocate` só no `UNALLOCATED`; lista vazia → a seção não aparece (teste de UI) e a conta fica igual à de antes.
- [ ] Teste: "Alocar" chama `allocate` com uma `Intent`; o duplo clique faz uma chamada só; sucesso relê a lista e a conta (o pedido agora `RECORDED`); `409 FOLIO_CLOSED`, `422 CASHIER_SHIFT_REQUIRED` e `409 REFUND_REQUEST_NOT_UNALLOCATED` mostram o texto do catálogo e relêem a lista; a falha de rede deixa a mesma `Intent` para a repetição.
- [ ] Teste: a leitura da lista falhando (rede, `403`) não derruba a conta; a seção mostra o aviso dela e a conta segue.
- [ ] Teste do fechamento: com `refunds` não vazia, a aba "Pendências" mostra cada devolução "a alocar" (conta, valor, forma, quando o provedor confirmou) com o caminho para abrir a conta (o mesmo das linhas de recebimento "a alocar"); com `refunds` vazia, a aba fica igual à de antes (as mesmas seções e contagens).
- [ ] Teste: o saldo da conta não muda por causa de um pedido `AWAITING_REFUND` ou `UNALLOCATED` (a conta só é relida pelo `RECORDED`, e o saldo vem do servidor).
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests '*RefundRequest*' --tests '*EndOfDay*' --tests '*Folio*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde.

### Task 3: O diálogo "Devolver pelo provedor" e a verificação ao vivo

**Objetivo:** num pagamento Pix que entrou por um pedido de recebimento do provedor, o botão "Devolver pelo provedor" abre o diálogo (valor sugerido com o reembolsável, motivo), passa pela aprovação quando o servidor pede, mostra a situação relida a cada 5 s até `RECORDED` (a conta é relida), `UNALLOCATED` ou `FAILED` (o código em pt-BR e o valor volta ao reembolsável); a `LiveProviderRefundCheck` prova o caminho ao vivo no `zeny-front`.

**Áreas tocadas:** `app` (`app/src/main/kotlin/com/zeny/desktop/app/folio/`: novos `ProviderRefundState.kt` e `ProviderRefundDialogs.kt`; `FolioState.kt` para `canProviderRefund` e o diálogo aberto; `FolioScreen.kt` para o botão na linha do pagamento e o diálogo; `FolioText.kt` para os textos; `FolioWiring.kt` se a injeção da porta passar por ele), os testes de `app/src/test/kotlin/com/zeny/desktop/app/folio/` e o novo `app/src/test/kotlin/com/zeny/desktop/app/folio/LiveProviderRefundCheck.kt`; uma linha nas notas de verificação ao vivo do `tools/server-env/LEIA-ME.md` §6 ("devolver um Pix pelo provedor": aprovar ou recusar com `fake-psp-acao aprovar|recusar devolucao`).

**Tamanho:** ~55 min; ~6 arquivos de produção.

**Depende de:** Task 2.

**Interfaces:**
- Consome: `RefundRequestSource` e `RefundRequestText` (Task 2), `ProviderRefundInput` e `ProviderRefundProblem` (Task 1), o `approve` da sessão e o `FolioWrite` como o `RefundState` os usa, o `PixRequestState` como molde da releitura de 5 s.
- Produz:
  - `fun FolioState.canProviderRefund(row: PaymentRow): Boolean` — conta aberta, a mesma regra de visibilidade do `canRefund(row)` (sem exigir `billing.payments.refund`: sem ela, o servidor pede aprovação), `row.refundable` positivo, forma Pix e `row.id` entre os `paymentId` dos pedidos de recebimento **Pix** `RECORDED` da conta (todas as páginas da `ReceiptRequestSource.page(folioId, ReceiptRequestStatus.RECORDED, cursor)`; leitura falhando → nenhum pagamento ganha a ação).
  - `class ProviderRefundState(source: RefundRequestSource, scope: CoroutineScope, folioId: String, payment: PaymentRow, approve: suspend (ApprovableAction<RefundRequest>) -> ApiResponse<RefundRequest>?, openShift: (() -> Unit)?, onChanged: () -> Unit, onFolioClosed: () -> Unit)`, com o valor sugerido do reembolsável, o motivo, `send()`, `close()`, a situação (`RefundRequestText.status` mais o texto da recusa) e a releitura de 5 s só com o diálogo aberto e o pedido em `AWAITING_REFUND`. `toString()` sem motivo nem valor digitado.
  - Botão `testTag("provider-refund-$index")` com o texto "Devolver pelo provedor" na `PaymentLine`, ao lado do "Reembolsar".

**Critérios de aceite:**
- [ ] Teste de estado: com `APPROVAL_REQUIRED` na primeira chamada, o `approve` (falso, que imita o coordenador: roda sem token, recebe `ApprovalRequired`, roda de novo com o token) é chamado, e a fonte falsa registra a segunda chamada com o token e uma `Idempotency-Key` diferente da primeira; a aprovação cancelada (`approve` devolve `null`) mostra "Aprovação cancelada. A devolução não foi pedida." e destrava.
- [ ] Teste: erro de rede sem aprovação → resultado desconhecido com as entradas travadas; "Tentar de novo" reenvia com a **mesma** `Idempotency-Key`; resposta definitiva (sucesso ou recusa) gera outra intenção no próximo pedido.
- [ ] Teste: `AWAITING_REFUND` não chama `onChanged` (o saldo não muda); a releitura que devolve `RECORDED` chama `onChanged` uma vez e para de reler; `UNALLOCATED` diz "Devolução confirmada, a alocar: alguém com turno aberto aloca em Pedidos de devolução." e não chama `onChanged`; `FAILED` mostra a recusa em pt-BR e chama `onChanged` (para reler o reembolsável), sem código cru.
- [ ] Teste: releitura que chega depois de `close()` ou de um pedido novo é descartada (Review Focus 1); a repetição aprovada que falha por rede fica desconhecida sem reenviar sozinha (Review Focus 2); `REFUND_EXCEEDS_REFUNDABLE` mantém o valor digitado (Review Focus 3).
- [ ] Teste: cada recusa da lista de "Global Constraints" mostra o texto do catálogo; `CASHIER_SHIFT_REQUIRED` oferece abrir turno; `FOLIO_CLOSED` chama `onFolioClosed`.
- [ ] Teste de UI: o botão aparece só no pagamento Pix ligado a um pedido de recebimento Pix `RECORDED`; pagamento Pix manual, pagamento em dinheiro e conta sem pedidos de recebimento ficam sem o botão (a VPS sem provedor fica igual); o diálogo tem só os campos valor e motivo.
- [ ] Teste de vazamento: com um `Logger` ou o molde do `PixRequestLeakTest`/`CardRequestLeakTest`, o motivo e o token de aprovação não aparecem em log, `toString` de estado, linha ou entrada, nem nas preferências.
- [ ] `LiveProviderRefundCheck` (opt-in `ZENY_LIVE_PROVIDER_REFUND=1`, pulada fora de `localhost`/`127.0.0.1`, no molde da `LiveSmartPosCheck` e do `FakePspAction`): como a Recepcionista, numa conta aberta de reserva, pede um Pix, aprova pela ação do mock, espera `RECORDED`; pede a devolução de parte do valor pelo `RefundRequestsFacade` (com o turno aberto, como a `LiveSmartPosCheck` prepara), confere `AWAITING_REFUND` e o saldo igual, aprova pela ação (`aprovar devolucao <id>`), espera `RECORDED` (teto de 120 s, consultas a cada 5 s) e confere o reembolso na conta e o saldo aumentado do valor devolvido; num segundo pedido, recusa pela ação, espera `FAILED`, confere o `failureCode` traduzido pelo `RefundRequestText.failure` sem código cru e o reembolsável de volta ao de antes do pedido. Se a Recepcionista não tem `billing.payments.refund` e o servidor pede aprovação, a verificação aprova com o Gerente das variáveis `ZENY_LIVE_*` já usadas pelas outras verificações, se existirem, ou registra no relatório que o pedido exigiu aprovação e usa o login que tem a permissão.
- [ ] Verificação da tarefa: `timeout 1200 ./gradlew :app:test --tests '*ProviderRefund*' --tests '*RefundRequest*' --tests '*Folio*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` verde; a `LiveProviderRefundCheck` rodada uma vez com o `zeny-front` no ar e semeado, pelo comando `(set -a; . /home/caio/repos/ZenyHotelManager-DesktopFront/.server/live-secrets.env; set +a; ZENY_LIVE_PROVIDER_REFUND=1 timeout 900 ./gradlew :app:test --tests '*LiveProviderRefundCheck*' --rerun)`, com a saída no relatório (se o ambiente não estiver no ar, dizer isso no relatório, sem subir nem recriar o ambiente).
