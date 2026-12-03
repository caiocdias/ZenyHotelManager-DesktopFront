# M8 E13 — Acerto da caução antes do check-out — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; não há passo a passo nem código aqui, só o contrato.

**Goal:** quando alguma conta da reserva tem caução por cartão integrada `PENDING`/`AUTHORIZED` ou pedido de recebimento Pix `RECORDED`, o assistente de check-out passa antes pelo acerto da caução (`POST /reservations/{id}/deposit-settlement`): mostra por conta as capturas, as liberações, as devoluções sugeridas e o que resta, com a situação ao vivo; no TEF, captura e libera no terminal da estação; cada sugestão abre o "Devolver pelo provedor" (E04). Depois de tudo confirmado, o check-out segue como hoje, com o mesmo late. Sem caução integrada nem Pix integrado, o check-out não muda.

**Architecture:** o `core` ganha o acerto no `CheckOutFacade` (`settleDeposit`), com a resposta e o `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` tipados, e o `LATE_CHECK_OUT_ALREADY_POSTED` (`postedFee`) tipado no acerto e no check-out. O `app` ganha, em `reception/`, um *state holder* do passo de acerto (`DepositSettlementState`) que o `CheckOutState` cria quando a conferência detecta o que acertar, e uma seção de tela no `CheckOutDialog`. As portas vêm do `FolioWiring` que o assistente já recebe (`cardAuthorizations`, `receipts`, `refunds`, `tef`, `approveProviderRefund`); a operação TEF reaproveita a `TefSaleFlow` e os *state holders* da E11, e a devolução reaproveita o `ProviderRefundState` da E04.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do contrato (`sdk`), JUnit 5, WireMock do `zeny-front` (provedor falso, E01/E09), simulador TEF (E03/E11).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E13 — Acerto da caução antes do check-out" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0014, 0016, 0017, 0018 e 0019 (itens 1 e 2); contrato `api/openapi.yaml` do pin `28e69a9fb17e` (`POST /api/v1/reservations/{id}/deposit-settlement`, `POST /api/v1/reservations/{id}/check-out`; schemas `DepositSettlementRequest`, `DepositSettlementResponse`, `DepositSettlementFolioResponse`, `DepositSettlementCaptureResponse`, `DepositSettlementReleaseResponse`, `DepositSettlementRefundSuggestionResponse`).

**Riscos:** cálculo de valor monetário (o late enviado no acerto e no check-out, o `postedFee`, o valor de cada devolução sugerida e o `remaining`); concorrência (dois operadores acertando a mesma reserva; releitura de 5 s com o diálogo fechando; repetição com resultado desconhecido; o acerto e o check-out encadeados); dado pessoal ou segredo (NSU, bandeira, 4 últimos e o motivo da devolução; ADR 0017).

## Global Constraints

- Nada de JSON, id ou `code` cru na tela; `mode` e `action` desconhecidos (enum extensível) não derrubam o assistente: a linha diz "Confira na seção Cauções integradas da conta." e não bloqueia "Concluir" (o servidor decide).
- Uma `Idempotency-Key` por intenção (o `FolioWrite`): a repetição depois de erro de rede ou resultado desconhecido reaproveita a chave e o late guardado; resposta definitiva (inclusive `DEPOSIT_SETTLEMENT_IN_PROGRESS` e `LATE_CHECK_OUT_ALREADY_POSTED`) faz a próxima tentativa nascer com chave nova.
- O front não calcula saldo, devido, captura, liberação, sugestão nem `remaining`: mostra os do servidor.
- **Quando acertar (ADR 0019, item 2):** só se, na conferência do assistente, alguma conta da reserva tem caução integrada com `status` `PENDING` ou `AUTHORIZED` (`CardAuthorizationSource.page`, todas as páginas) ou pedido de recebimento com `method` `PIX` e `status` `RECORDED` (`ReceiptRequestSource.page` com `ReceiptRequestStatus.RECORDED`, todas as páginas). Sem `cardAuthorizations` e sem `receipts` no `FolioWiring`, nenhuma dessas leituras é feita e o assistente é o de hoje.
- **Sem o que acertar, o check-out é o de hoje:** as escritas e a ordem delas (`lateCheckOutQuote`, `checkOut`, os recebimentos do devido) são exatamente as de hoje, e o diálogo tem os mesmos nós; as únicas chamadas novas são as duas leituras de detecção por conta acima (ruling: detectar exige ler; ver "Revisão de arquitetura").
- **Late:** o late do acerto é o `lateFee()` do assistente quando a intenção do acerto nasce; desde o envio do acerto, a caixa do late trava com esse valor (como o `heldFee` de hoje) até o assistente fechar, e o check-out envia exatamente esse valor. `LATE_CHECK_OUT_ALREADY_POSTED` com `postedFee` mostra "A saída tardia já foi lançada: <valor>." e oferece "Repetir com <valor>", que envia esse valor (com `postedFee` zero, envia sem late) numa intenção nova, no acerto e no check-out.
- Cartão (ADR 0017): NSU, autorização, bandeira, 4 últimos, terminal e o motivo da devolução não vão para log, preferências nem `toString` (nem dos tipos novos do `core` nem dos *state holders*). Nenhum campo de texto novo além do valor e do motivo do diálogo da E04, que já existem.
- Releitura (H6): a cada 5 s, só com o assistente aberto e algum item do acerto pendente, uma leitura por vez; resposta que chega depois de fechar é descartada.
- Recusas pelo texto do catálogo: `CASHIER_SHIFT_REQUIRED` (com o atalho "Abrir turno" quando há `openShift`), `EARLY_LATE_NOT_OFFERED` (desliga a caixa do late e relê), `EARLY_LATE_FEE_CHANGED` e `RESERVATION_CHANGED` (relêem a cotação e o assistente), `RESERVATION_TRANSITION_NOT_ALLOWED` e `RESERVATION_NOT_FOUND` (fecham o assistente e relêem o painel, como hoje).
- Aviso antes do acerto, fixo: "O acerto lança as diárias da noite da chegada e o late check-out marcado. Eles ficam lançados mesmo que o hóspede desista da saída."
- As features falam com o servidor só pelo `core` (ADR 0008); o terminal TEF é a porta do `app` (ADR 0017, `TefDesk`). O provedor falso e o simulador TEF nunca vão ao pacote de produção (ADR 0018).
- UI em pt-BR, código em inglês. Nenhuma dependência nova. Comandos com `timeout` explícito; nenhum laço de espera; nunca `./gradlew --stop`.

## Review Focus

1. **Rede cai no envio do acerto** e o operador repete: mesma `Idempotency-Key`, mesmo late; e o check-out depois do acerto leva o mesmo late, mesmo que o operador tente mexer na caixa. Teste na Task 2.
2. **Assistente fechado com a captura Smart POS pendente e reaberto:** a conferência detecta de novo, o acerto devolve `DEPOSIT_SETTLEMENT_IN_PROGRESS` e o assistente mostra "aguardando" com os pedidos; nenhuma captura nova é pedida pelo front. Teste na Task 2.
3. **`postedFee` zero** (late estornado depois do acerto): "Repetir" vai sem late (sem corpo), nunca com `0.00`. Teste na Task 1 (corpo) e na Task 2 (estado).
4. **Pix acima do consumo com a sugestão ignorada:** o operador conclui sem devolver; o check-out recebe `FOLIO_BALANCE_NOT_ZERO` credor e mostra "Conta credora", como hoje, sem "Receber". Teste na Task 3.
5. **Captura TEF sem TEF na estação:** a linha diz que a captura é feita no terminal TEF de uma estação configurada, "Concluir" fica bloqueado com esse motivo, e nada é chamado no terminal. Teste na Task 3.

---

### Task 1: o acerto no `core` e na porta do check-out

**Objetivo:** o `core` faz o acerto da caução e tipa a resposta, o "aguardando" e o late já lançado; o check-out também tipa o late já lançado; a porta `CheckOutSource` e o `ServerConnection` expõem o acerto.

**Áreas tocadas:** `core/.../facade/CheckOutFacade.kt` e testes; `app/.../reception/CheckOutSource.kt`; `app/.../session/ServerConnection.kt`; os falsos de `CheckOutSource` nos testes do `app`.

**Tamanho:** ~35 min; 3 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `core` (em `CheckOutFacade.kt`): `data class SettlementCapture(val cardAuthorizationRequestId: String, val receiptRequestId: String, val mode: String, val amount: Money)`; `data class SettlementRelease(val cardAuthorizationRequestId: String, val mode: String, val action: String)`; `data class RefundSuggestion(val paymentId: String, val amount: Money)`; `data class SettlementFolio(val folioId: String, val number: String, val balance: Money, val captures: List<SettlementCapture>, val releases: List<SettlementRelease>, val refundSuggestions: List<RefundSuggestion>, val remaining: Money)`; `sealed interface DepositSettlementResult` com `data class Settled(val folios: List<SettlementFolio>, val latePosted: Boolean)`, `data class InProgress(val cardAuthorizationRequestIds: List<String>, val receiptRequestIds: List<String>, val refundRequestIds: List<String>)` e `data class LateAlreadyPosted(val postedFee: Money)`; `CheckOutResult.LateAlreadyPosted(val postedFee: Money)`.
- `suspend fun CheckOutFacade.settleDeposit(reservationId: String, lateFee: Money?, intent: Intent): DepositSettlementResult` — sem `lateFee`, sem corpo (como o `checkOut`); `Idempotency-Key` pela `Intent`. `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` com as três listas legíveis (ausente = vazia; item não UUID = ilegível) vira `InProgress`; `409 LATE_CHECK_OUT_ALREADY_POSTED` com `postedFee` legível vira `LateAlreadyPosted` (no acerto e no `checkOut`); ilegíveis, a `ApiError.Problem` original sobe. Valor ilegível na resposta `200` é `ApiError.IncompatibleResponse`. `latePosted` = `latePostingId` presente.
- `CheckOutSource.settleDeposit(reservationId: String, lateFee: Money?, intent: Intent): DepositSettlementResult`, implementado no `ServerConnection` pela fachada.

**Critérios de aceite:**
- Teste da fachada (padrão dos testes do `CheckOutFacade` com o executor falso), `CheckOutFacadeSettlementTest`: sem late, a requisição vai sem corpo e sem `Content-Type`; com late `92.50`, o corpo é `{"lateCheckOutFee":"92.50"}`; a chave da `Intent` vai no cabeçalho; a resposta `200` com duas contas (uma com captura Smart POS e liberação `SERVER_RELEASE`, outra com sugestão e `remaining`) é mapeada campo a campo; `mode`/`action` desconhecidos passam como texto; `InProgress` com as três listas; `LateAlreadyPosted` no acerto e no check-out (`postedFee` `"0.00"` incluído); `postedFee` ausente ou ids ilegíveis fazem subir a `Problem`; `toString` dos tipos novos não mostra nada além de ids, modo, ação e valores: `timeout 900 ./gradlew :core:test --tests '*CheckOutFacade*' :core:ktlintCheck :core:detekt`.
- O `app` compila com a porta nova e os falsos atualizados: `timeout 900 ./gradlew :app:test --tests '*CheckOut*' :app:ktlintCheck :app:detekt`.

### Task 2: o passo do acerto no assistente de check-out (Smart POS e Pix)

**Fatia crítica: sim (cálculo de valor monetário: o late enviado no acerto e no check-out e o `postedFee`).**

**Objetivo:** o assistente detecta o que acertar, mostra o aviso e "Acertar a caução", envia o acerto com o late da intenção, mostra por conta as capturas e liberações com a situação ao vivo (Smart POS, pela releitura), as sugestões (só o texto nesta fatia), o que resta e o "aguardando" do `IN_PROGRESS`; libera "Concluir check-out" quando tudo está confirmado, com o mesmo late.

**Áreas tocadas:** `app/.../reception/CheckOutState.kt`, `CheckOutDialog.kt`, `CheckOutText.kt`; novos `app/.../reception/DepositSettlementState.kt`, `DepositSettlementText.kt` e `DepositSettlementSection.kt`; testes em `app/src/test/.../reception/`.

**Tamanho:** ~60 min; 6 arquivos de produção.

**Depende de:** Task 1.

**Interfaces:**
- Consome: `CheckOutSource.settleDeposit` e os tipos da Task 1; `FolioWiring.cardAuthorizations`, `.receipts`, `.permissions`, `.openShift`; `CardAuthorizationSource.page/get`, `ReceiptRequestSource.page/get`; os textos de situação da caução de `CardAuthorizationText` e a regra da captura "a caminho" pelo `card.chargeStatus` da E11 (`CardAuthorizationTefState.kt`), reaproveitados, não copiados.
- Produz: `CheckOutState.settlement: DepositSettlementState?` (não nulo só quando a conferência detecta o que acertar); `class DepositSettlementState` com `warning: String`, `canSettle: Boolean`, `settle()`, `retryWithPostedFee()`, `postedFee: String?` (o texto do late já lançado), `waiting: List<String>?` (uma linha por tipo de pedido citado no `IN_PROGRESS`, por exemplo "2 cauções no terminal aguardando"), `lines: List<SettlementLine>`, `blockedReason: String?` e `done: Boolean`; `data class SettlementLine(val folioId: String, val number: String, val items: List<SettlementItem>, val remaining: String?)`; `sealed interface SettlementItem { val text: String; val pending: Boolean }` com `Capture(cardAuthorizationRequestId, receiptRequestId, folioId, mode, amount: Money, …)`, `Release(cardAuthorizationRequestId, folioId, mode, action, …)` e `Suggestion(folioId, paymentId, amount: Money, …)`. A Task 3 acrescenta as ações TEF e a devolução sobre esses itens.
- Regras: sem `billing.payments.receive`, o passo aparece com "Peça a quem recebe pagamentos para acertar a caução." e "Concluir" bloqueado; `done` quando nenhuma captura nem liberação conhecida está pendente e nenhuma devolução pedida está `AWAITING_REFUND` (sugestão não pedida não segura); captura recusada ou vencida mostra "Acertar de novo" (intenção nova); "Concluir check-out" exige `done` além das regras de hoje.

**Critérios de aceite:**
- `CheckOutUnchangedTest`: sem caução integrada e sem Pix `RECORDED` (e, à parte, sem as portas no `FolioWiring`), a sequência de chamadas ao `CheckOutSource` e às escritas das portas é exatamente a de hoje (`lateCheckOutQuote`, `checkOut`, e o recebimento do devido quando há), as únicas leituras novas são as duas de detecção por conta, `settlement` é nulo e a árvore do diálogo é a de hoje.
- `DepositSettlementStateTest`: Smart POS `AUTHORIZED` → acerto com o late da caixa; `Settled` com captura e `SERVER_RELEASE` → itens pendentes relidos a cada 5 s (relógio virtual) até `RECORDED`/`RELEASED` → `done` → "Concluir" envia o check-out com o mesmo late; `InProgress` mostra o "aguardando" e não conclui, e a repetição usa chave nova; erro de rede no acerto → a repetição reaproveita a chave e o late (Review Focus 1); a caixa do late não muda depois do envio do acerto; `LateAlreadyPosted` (acerto e check-out) → "Repetir com <valor>" envia o `postedFee`, e com `postedFee` zero vai sem late (Review Focus 3); reabertura com a captura pendente → `IN_PROGRESS` e nenhuma escrita além do acerto (Review Focus 2); cada recusa do Global Constraints com o efeito dito; leitura que chega depois de fechar é descartada.
- `DepositSettlementLeakTest`: nenhum `toString`, log ou preferência gravada contém NSU, bandeira, 4 últimos ou terminal lidos nas releituras.
- `timeout 1200 ./gradlew :app:test --tests '*CheckOut*' --tests '*DepositSettlement*' :app:ktlintCheck :app:detekt` verde.

### Task 3: TEF no acerto, devoluções sugeridas e a verificação ao vivo

**Objetivo:** no TEF, a captura e a liberação `TERMINAL_RELEASE` do acerto são feitas no terminal da estação e reportadas pelas tabelas da E11; cada sugestão abre o "Devolver pelo provedor" com o recebimento e o valor da sugestão, com a aprovação quando o servidor pede; a verificação ao vivo prova os três cenários dos critérios.

**Áreas tocadas:** `app/.../reception/DepositSettlementState.kt` e `DepositSettlementSection.kt`; `app/.../folio/ProviderRefundState.kt` (valor sugerido opcional); o mapeamento do recebimento para `PaymentRow` usado pelo `FolioState` (extraído para função interna se hoje é privado); novo `app/src/test/.../reception/LiveDepositSettlementCheck.kt` (`ZENY_LIVE_DEPOSIT_SETTLEMENT=1`) e testes.

**Tamanho:** ~55 min; 4 arquivos de produção.

**Depende de:** Task 2.

**Interfaces:**
- Consome: `SettlementItem.Capture`/`Release`/`Suggestion` e `DepositSettlementState` da Task 2; `FolioWiring.tef` (`TefDesk`, `TefStation.available`), `TefSaleFlow.runCapture` (com o `receiptRequestId` da captura do acerto e o NSU de `CardAuthorizationSource.authorizationNsu`) e `runRelease`, pelos *state holders* da E11 (`TefCautionRun`; `CardAuthorizationTefReleaseState` se o construtor servir); `FolioWiring.refunds` e `.approveProviderRefund`; `ProviderRefundState`.
- Produz: `ProviderRefundState(..., suggested: Money? = null)` — com valor, ele é o sugerido no lugar de `payment.refundable` (sem valor, o diálogo da conta fica igual); no `DepositSettlementState`, `captureOnTerminal(item)`, `releaseOnTerminal(item)`, `refund(item): ProviderRefundState?` e o diálogo aberto `refundDialog`.
- Regras: ações TEF só com o TEF disponível na estação; sem ele, a linha diz "A captura (ou liberação) é feita no terminal TEF de uma estação configurada." e bloqueia "Concluir" (Review Focus 5); a operação TEF segue a tabela de cada endpoint da E11, sem tabela nova; a devolução `RECORDED` relê o acerto (o próximo acerto ou check-out usa chave nova).

**Critérios de aceite:**
- Ao vivo no `zeny-front` (servidor `28e69a9fb17e`), `LiveDepositSettlementCheck`, três cenários: (a) hospedagem com caução Smart POS `AUTHORIZED` e consumo menor → acerto → `fake-psp.py aprovar captura` e `aprovar liberacao` (ou o que o mock exigir) → check-out conclui com saldo zero; (b) caução TEF (simulador) → captura e liberação no simulador pelo acerto → check-out conclui; (c) Pix pago acima do consumo → sugestão → devolução pedida com aprovação (`ZENY_LIVE_APPROVER_*`) e `aprovar devolucao` → check-out conclui. E a `LiveCheckOutCheck` do M4 continua verde.
- `DepositSettlementTefTest`: captura e liberação TEF chamam o terminal com o NSU lido e reportam no endpoint certo; sem TEF na estação, nada chama o terminal e "Concluir" fica bloqueado com o texto.
- `DepositSettlementRefundTest`: a sugestão abre o diálogo com o recebimento e o valor dela; a aprovação passa pelo `approveProviderRefund`; a sugestão ignorada → check-out credor como hoje (Review Focus 4); o motivo digitado não aparece em `toString`, log nem preferências.
- `timeout 1200 ./gradlew :app:test --tests '*DepositSettlement*' --tests '*ProviderRefund*' --tests '*CheckOut*' :app:ktlintCheck :app:detekt` verde.
