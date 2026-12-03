# M8 E13 — Acerto da caução antes do check-out — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; não há passo a passo nem código aqui, só o contrato.

**Goal:** quando alguma conta da reserva tem caução por cartão integrada `PENDING`/`AUTHORIZED` ou pedido de recebimento Pix `RECORDED`, o assistente de check-out passa antes pelo acerto da caução (`POST /reservations/{id}/deposit-settlement`): mostra por conta as capturas, as liberações, as devoluções sugeridas e o que resta, com a situação ao vivo; no TEF, captura e libera no terminal da estação; cada sugestão abre o "Devolver pelo provedor" (E04). Depois de tudo confirmado, o check-out segue como hoje, com o mesmo late. Sem caução integrada nem Pix integrado, o check-out não muda.

**Architecture:** o `core` ganha o acerto no `CheckOutFacade` (`settleDeposit`), com a resposta e o `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` tipados, e o `LATE_CHECK_OUT_ALREADY_POSTED` (`postedFee`) tipado no acerto e no check-out. O `app` ganha, em `reception/`, um *state holder* do passo de acerto (`DepositSettlementState`) que o `CheckOutState` cria quando a conferência detecta o que acertar, e uma seção de tela no `CheckOutDialog`. As portas vêm do `FolioWiring` que o assistente já recebe (`cardAuthorizations`, `receipts`, `refunds`, `tef`, `approveProviderRefund`); a operação TEF reaproveita a `TefSaleFlow` e os *state holders* da E11, e a devolução reaproveita o `ProviderRefundState` da E04.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do contrato (`sdk`), JUnit 5, WireMock do `zeny-front` (provedor falso, E01/E09), simulador TEF (E03/E11).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E13 — Acerto da caução antes do check-out" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0014, 0016, 0017, 0018 e 0019 (itens 1 e 2); contrato `api/openapi.yaml` do pin `28e69a9fb17e` (`POST /api/v1/reservations/{id}/deposit-settlement`, `POST /api/v1/reservations/{id}/check-out`; schemas `DepositSettlementRequest`, `DepositSettlementResponse`, `DepositSettlementFolioResponse`, `DepositSettlementCaptureResponse`, `DepositSettlementReleaseResponse`, `DepositSettlementRefundSuggestionResponse`).

**Riscos:** cálculo de valor monetário (o late enviado no acerto e no check-out, o `postedFee`, o valor de cada devolução sugerida e o `remaining`); concorrência (dois operadores acertando a mesma reserva; releitura de 5 s com o diálogo fechando; repetição com resultado desconhecido; o acerto e o check-out encadeados); dado pessoal ou segredo (NSU, bandeira, 4 últimos e o motivo da devolução; ADR 0017).

## Global Constraints

- Nada de JSON, id ou `code` cru na tela; `mode` e `action` desconhecidos (enum extensível) não derrubam o assistente: a linha mostra "Outro (`VALOR`)" (design §6.2) seguido de "Confira na seção Cauções integradas da conta." e não bloqueia "Concluir" (o servidor decide).
- Uma `Idempotency-Key` por intenção (o `FolioWrite`): a repetição depois de erro de rede ou resultado desconhecido reaproveita a chave e o late guardado; resposta definitiva (inclusive `DEPOSIT_SETTLEMENT_IN_PROGRESS` e `LATE_CHECK_OUT_ALREADY_POSTED`) faz a próxima tentativa nascer com chave nova.
- O front não calcula saldo, devido, captura, liberação, sugestão nem `remaining`: mostra os do servidor.
- **Quando acertar (ADR 0019, item 2):** só se, na conferência do assistente, alguma conta da reserva tem caução integrada com `status` `PENDING` ou `AUTHORIZED` (`CardAuthorizationSource.page`, todas as páginas) ou pedido de recebimento com `method` `PIX` e `status` `RECORDED` (`ReceiptRequestSource.page` com `ReceiptRequestStatus.RECORDED`, todas as páginas). Sem `cardAuthorizations` e sem `receipts` no `FolioWiring`, nenhuma dessas leituras é feita e o assistente é o de hoje.
- **Sem o que acertar, o check-out é o de hoje:** as escritas e a ordem delas (`checkOut`, os recebimentos do devido) e as leituras de hoje e a ordem delas (`reservationFolios`, `preAuthorizations`, a cotação) são exatamente as de hoje, e o diálogo tem os mesmos nós; as únicas chamadas novas são as leituras de detecção acima (todas as páginas, por conta) (ruling R3; ver "Revisão de arquitetura").
- **Falha da detecção** (qualquer exceção nas leituras de detecção) é falha da conferência: o mesmo `CheckOutText.CHECK_FAILED`, o mesmo "Tentar de novo" e "Concluir" bloqueado, como hoje.
- **Late:** o late do acerto é o `lateFee()` do assistente quando a intenção do acerto nasce. Enquanto o acerto está em voo ou com resultado desconhecido, a caixa trava pelo `FolioWrite` (como hoje). Depois de um `Settled`, o valor enviado fica num campo próprio (`settledFee`), que não é limpo por `responded()` nem por `refused()`, tem precedência em `lateFee()` sobre `charge` e `quote`, entra em `lateLocked` e vale até o assistente fechar; o check-out envia exatamente esse valor. Recusa definitiva do acerto (`EARLY_LATE_NOT_OFFERED`, `EARLY_LATE_FEE_CHANGED`, `IN_PROGRESS`, …) não trava a caixa (nada foi lançado).
- **Late já lançado:** `LATE_CHECK_OUT_ALREADY_POSTED` com `postedFee`, no acerto e no check-out, **com ou sem passo de acerto no assistente** (o assistente reaberto depois de um acerto só de cartão não detecta nada e recebe o `409` no check-out), mostra "A saída tardia já foi lançada: <valor>." e oferece "Repetir com <valor>", que envia esse valor numa intenção nova (com `postedFee` zero, sem late e sem corpo); depois de um `Settled` vindo do "Repetir", o `settledFee` passa a ser o `postedFee`. Se a repetição devolver `LATE_CHECK_OUT_ALREADY_POSTED` de novo, mostra o texto do catálogo e não oferece "Repetir" outra vez.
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

## Revisão de arquitetura

**Veredito: aprovado com notas** (`revisor-arquitetura`, opus, rodada 0, 2026-12-03; 0 Críticos, 7 Importantes, 4 Menores). Todos aplicados neste plano antes da execução:

- **I1 (ruling R3, registrada):** detectar exige ler. O `FolioResponse` não tem campo de caução integrada; detectar só depois da recusa do check-out contrariaria "o acerto é o primeiro passo" (mudaria o ADR 0019, decisão do usuário); um campo novo na reserva seria pedido ao servidor. Por isso o critério "mesmas chamadas" é lido como **mesmas escritas e mesmas leituras de hoje, na mesma ordem, só com as leituras de detecção a mais** (as duas listas exigem `billing.folios.read`, a mesma permissão da conferência de hoje: nenhuma recusa nova). Nota ao arquiteto no handoff: ajustar o texto do ADR 0019 (item 2 e Consequências) para isso.
- **I2:** falha da detecção = falha da conferência (Global Constraints). Consequência para produção: num servidor sem as rotas da rodada 7, as leituras falhariam e bloqueariam o check-out; a leva só vai ao hotel com o servidor da VPS em `28e69a9fb17e` ou depois (roadmap, "Produção"; a E16 escreve as condições).
- **I3:** a trava do late vive no `settledFee`, só depois de `Settled` (Global Constraints).
- **I4 e I5:** o `CheckOutResult.LateAlreadyPosted` é tratado no `CheckOutState` com ou sem acerto, já na Task 1, que passa a tocar o `CheckOutState.kt` (o `when` do `concluded` é exaustivo) e leva o `CheckOutUnchangedTest` (M4: alivia a Task 2).
- **I6:** o `DepositSettlementState` nasce uma vez por abertura do assistente; as releituras (`folioClosed`, `received`, recusas) não o recriam.
- **I7:** os critérios ao vivo têm comando, e o gate da etapa fica como verificação final.
- **M1:** a Task 3 consome `FolioWiring.payments`/`PaymentSource` para montar o `PaymentRow`; `paymentId` fora da lista avisa na linha e não abre o diálogo. **M2:** o "Repetir" não se repete em laço. **M3:** enum desconhecido mostra "Outro (`VALOR`)".

**Verificação final da etapa:** o gate do projeto (`./gradlew build` + `bash tests/run.sh`) e as verificações ao vivo, pelo orquestrador.

### Task 1: o acerto no `core` e na porta do check-out

**Objetivo:** o `core` faz o acerto da caução e tipa a resposta, o "aguardando" e o late já lançado; o check-out também tipa o late já lançado, e o assistente de hoje o trata ("Repetir com <valor>"); a porta `CheckOutSource` e o `ServerConnection` expõem o acerto; o `CheckOutUnchangedTest` trava o check-out de hoje antes da Task 2.

**Áreas tocadas:** `core/.../facade/CheckOutFacade.kt` e testes; `app/.../reception/CheckOutSource.kt`, `CheckOutState.kt`, `CheckOutDialog.kt`, `CheckOutText.kt`; `app/.../session/ServerConnection.kt`; os falsos de `CheckOutSource` nos testes do `app`.

**Tamanho:** ~45 min; 6 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `core` (em `CheckOutFacade.kt`): `data class SettlementCapture(val cardAuthorizationRequestId: String, val receiptRequestId: String, val mode: String, val amount: Money)`; `data class SettlementRelease(val cardAuthorizationRequestId: String, val mode: String, val action: String)`; `data class RefundSuggestion(val paymentId: String, val amount: Money)`; `data class SettlementFolio(val folioId: String, val number: String, val balance: Money, val captures: List<SettlementCapture>, val releases: List<SettlementRelease>, val refundSuggestions: List<RefundSuggestion>, val remaining: Money)`; `sealed interface DepositSettlementResult` com `data class Settled(val folios: List<SettlementFolio>, val latePosted: Boolean)`, `data class InProgress(val cardAuthorizationRequestIds: List<String>, val receiptRequestIds: List<String>, val refundRequestIds: List<String>)` e `data class LateAlreadyPosted(val postedFee: Money)`; `CheckOutResult.LateAlreadyPosted(val postedFee: Money)`.
- `suspend fun CheckOutFacade.settleDeposit(reservationId: String, lateFee: Money?, intent: Intent): DepositSettlementResult` — sem `lateFee`, sem corpo (como o `checkOut`); `Idempotency-Key` pela `Intent`. `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` com as três listas legíveis (ausente = vazia; item não UUID = ilegível) vira `InProgress`; `409 LATE_CHECK_OUT_ALREADY_POSTED` com `postedFee` legível vira `LateAlreadyPosted` (no acerto e no `checkOut`); ilegíveis, a `ApiError.Problem` original sobe. Valor ilegível na resposta `200` é `ApiError.IncompatibleResponse`. `latePosted` = `latePostingId` presente.
- `CheckOutSource.settleDeposit(reservationId: String, lateFee: Money?, intent: Intent): DepositSettlementResult`, implementado no `ServerConnection` pela fachada.
- `app`: no `CheckOutState`, `latePosted: String?` (o texto "A saída tardia já foi lançada: <valor>.") e `retryWithPostedFee()`, pela regra "Late já lançado" do Global Constraints; o campo `settledFee` (nulo nesta fatia) já entra em `lateFee()` e `lateLocked`, para a Task 2 só preenchê-lo.

**Critérios de aceite:**
- Teste da fachada (padrão dos testes do `CheckOutFacade` com o executor falso), `CheckOutFacadeSettlementTest`: sem late, a requisição vai sem corpo e sem `Content-Type`; com late `92.50`, o corpo é `{"lateCheckOutFee":"92.50"}`; a chave da `Intent` vai no cabeçalho; a resposta `200` com duas contas (uma com captura Smart POS e liberação `SERVER_RELEASE`, outra com sugestão e `remaining`) é mapeada campo a campo; `mode`/`action` desconhecidos passam como texto; `InProgress` com as três listas; `LateAlreadyPosted` no acerto e no check-out (`postedFee` `"0.00"` incluído); `postedFee` ausente ou ids ilegíveis fazem subir a `Problem`; `toString` dos tipos novos não mostra nada além de ids, modo, ação e valores: `timeout 900 ./gradlew :core:test --tests '*CheckOutFacade*' :core:ktlintCheck :core:detekt`.
- `CheckOutLatePostedTest`: sem acerto, o check-out que devolve `LateAlreadyPosted` mostra o texto e "Repetir com <valor>"; a repetição envia o `postedFee` numa intenção nova (com zero, sem late); a segunda `LateAlreadyPosted` não oferece "Repetir" de novo.
- `CheckOutUnchangedTest` (contra o código de hoje, verde antes e depois da Task 2): sem caução integrada e sem Pix `RECORDED`, a sequência de leituras de hoje e de escritas é exatamente a de hoje e na mesma ordem (`reservationFolios`, `preAuthorizations` por conta, `lateCheckOutQuote`, `checkOut`, e o recebimento do devido quando há); a árvore do diálogo é a de hoje. A Task 2 acrescenta a este teste as leituras de detecção.
- `timeout 1200 ./gradlew :app:test --tests '*CheckOut*' :app:ktlintCheck :app:detekt` verde.

### Task 2: o passo do acerto no assistente de check-out (Smart POS e Pix)

**Fatia crítica: sim (cálculo de valor monetário: o late enviado no acerto e no check-out e o `postedFee`).**

**Objetivo:** o assistente detecta o que acertar, mostra o aviso e "Acertar a caução", envia o acerto com o late da intenção, mostra por conta as capturas e liberações com a situação ao vivo (Smart POS, pela releitura), as sugestões (só o texto nesta fatia), o que resta e o "aguardando" do `IN_PROGRESS`; libera "Concluir check-out" quando tudo está confirmado, com o mesmo late.

**Áreas tocadas:** `app/.../reception/CheckOutState.kt`, `CheckOutDialog.kt`, `CheckOutText.kt`; novos `app/.../reception/DepositSettlementState.kt`, `DepositSettlementText.kt` e `DepositSettlementSection.kt`; testes em `app/src/test/.../reception/`.

**Tamanho:** ~55 min; 6 arquivos de produção (o tratamento do late já lançado e o `CheckOutUnchangedTest` foram para a Task 1).

**Depende de:** Task 1.

**Interfaces:**
- Consome: `CheckOutSource.settleDeposit` e os tipos da Task 1; `FolioWiring.cardAuthorizations`, `.receipts`, `.permissions`, `.openShift`; `CardAuthorizationSource.page/get`, `ReceiptRequestSource.page/get`; os textos de situação da caução de `CardAuthorizationText` e a regra da captura "a caminho" pelo `card.chargeStatus` da E11 (`CardAuthorizationTefState.kt`), reaproveitados, não copiados.
- Produz: `CheckOutState.settlement: DepositSettlementState?` (não nulo quando a conferência detecta o que acertar; criado uma vez por abertura do assistente e nunca substituído pelas releituras; I6); `class DepositSettlementState` com `warning: String`, `canSettle: Boolean`, `settle()`, `retryWithPostedFee()`, `postedFee: String?` (o texto do late já lançado), `waiting: List<String>?` (uma linha por tipo de pedido citado no `IN_PROGRESS`, por exemplo "2 cauções no terminal aguardando"), `lines: List<SettlementLine>`, `blockedReason: String?` e `done: Boolean`; `data class SettlementLine(val folioId: String, val number: String, val items: List<SettlementItem>, val remaining: String?)`; `sealed interface SettlementItem { val text: String; val pending: Boolean }` com `Capture(cardAuthorizationRequestId, receiptRequestId, folioId, mode, amount: Money, …)`, `Release(cardAuthorizationRequestId, folioId, mode, action, …)` e `Suggestion(folioId, paymentId, amount: Money, …)`. A Task 3 acrescenta as ações TEF e a devolução sobre esses itens.
- Regras: sem `billing.payments.receive`, o passo aparece com "Peça a quem recebe pagamentos para acertar a caução." e "Concluir" bloqueado; `done` quando nenhuma captura nem liberação conhecida está pendente e nenhuma devolução pedida está `AWAITING_REFUND` (sugestão não pedida não segura); captura recusada ou vencida mostra "Acertar de novo" (intenção nova); "Concluir check-out" exige `done` além das regras de hoje.

**Critérios de aceite:**
- `CheckOutUnchangedTest` (da Task 1, estendido): sem caução integrada e sem Pix `RECORDED`, as leituras e escritas de hoje seguem iguais e na mesma ordem, as únicas chamadas novas são as leituras de detecção (todas as páginas, por conta), `settlement` é nulo e a árvore do diálogo é a de hoje; sem as portas no `FolioWiring`, nem as leituras de detecção acontecem; a falha de uma leitura de detecção dá `CHECK_FAILED` e bloqueia "Concluir" (I2).
- `DepositSettlementStateTest`: Smart POS `AUTHORIZED` → acerto com o late da caixa; `Settled` com captura e `SERVER_RELEASE` → itens pendentes relidos a cada 5 s (relógio virtual) até `RECORDED`/`RELEASED` → `done` → "Concluir" envia o check-out com o mesmo late; `InProgress` mostra o "aguardando" e não conclui, e a repetição usa chave nova; `EARLY_LATE_FEE_CHANGED` no acerto não trava a caixa e a repetição leva o valor relido (I3); a releitura depois de `folioClosed`/`received` não recria o `settlement` nem perde as linhas (I6); erro de rede no acerto → a repetição reaproveita a chave e o late (Review Focus 1); a caixa do late não muda depois do envio do acerto; `LateAlreadyPosted` (acerto e check-out) → "Repetir com <valor>" envia o `postedFee`, e com `postedFee` zero vai sem late (Review Focus 3); reabertura com a captura pendente → `IN_PROGRESS` e nenhuma escrita além do acerto (Review Focus 2); cada recusa do Global Constraints com o efeito dito; leitura que chega depois de fechar é descartada.
- `DepositSettlementLeakTest`: nenhum `toString`, log ou preferência gravada contém NSU, bandeira, 4 últimos ou terminal lidos nas releituras.
- `timeout 1200 ./gradlew :app:test --tests '*CheckOut*' --tests '*DepositSettlement*' :app:ktlintCheck :app:detekt` verde.

### Task 3: TEF no acerto, devoluções sugeridas e a verificação ao vivo

**Objetivo:** no TEF, a captura e a liberação `TERMINAL_RELEASE` do acerto são feitas no terminal da estação e reportadas pelas tabelas da E11; cada sugestão abre o "Devolver pelo provedor" com o recebimento e o valor da sugestão, com a aprovação quando o servidor pede; a verificação ao vivo prova os três cenários dos critérios.

**Áreas tocadas:** `app/.../reception/DepositSettlementState.kt` e `DepositSettlementSection.kt`; `app/.../folio/ProviderRefundState.kt` (valor sugerido opcional); o mapeamento do recebimento para `PaymentRow` usado pelo `FolioState` (extraído para função interna se hoje é privado); novo `app/src/test/.../reception/LiveDepositSettlementCheck.kt` (`ZENY_LIVE_DEPOSIT_SETTLEMENT=1`) e testes.

**Tamanho:** ~55 min; 4 arquivos de produção.

**Depende de:** Task 2.

**Interfaces:**
- Consome: `SettlementItem.Capture`/`Release`/`Suggestion` e `DepositSettlementState` da Task 2; `FolioWiring.payments` (`PaymentSource`) para ler os pagamentos da conta e montar o `PaymentRow` da sugestão (com o `paymentId` fora da lista, a linha diz "Recebimento não encontrado; confira a conta." e o diálogo não abre); `FolioWiring.tef` (`TefDesk`, `TefStation.available`), `TefSaleFlow.runCapture` (com o `receiptRequestId` da captura do acerto e o NSU de `CardAuthorizationSource.authorizationNsu`) e `runRelease`, pelos *state holders* da E11 (`TefCautionRun`; `CardAuthorizationTefReleaseState` se o construtor servir); `FolioWiring.refunds` e `.approveProviderRefund`; `ProviderRefundState`.
- Produz: `ProviderRefundState(..., suggested: Money? = null)` — com valor, ele é o sugerido no lugar de `payment.refundable` (sem valor, o diálogo da conta fica igual); no `DepositSettlementState`, `captureOnTerminal(item)`, `releaseOnTerminal(item)`, `refund(item): ProviderRefundState?` e o diálogo aberto `refundDialog`.
- Regras: ações TEF só com o TEF disponível na estação; sem ele, a linha diz "A captura (ou liberação) é feita no terminal TEF de uma estação configurada." e bloqueia "Concluir" (Review Focus 5); a operação TEF segue a tabela de cada endpoint da E11, sem tabela nova; a devolução `RECORDED` relê o acerto (o próximo acerto ou check-out usa chave nova).

**Critérios de aceite:**
- Ao vivo no `zeny-front` (servidor `28e69a9fb17e`), `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; export ZENY_LIVE_ADMIN_PASSWORD="$(grep ^ZENY_ADMIN_PASSWORD= <checkout principal>/.server/zeny-front.env | cut -d= -f2-)"; ZENY_LIVE_DEPOSIT_SETTLEMENT=1 timeout 1500 ./gradlew :app:test --tests '*LiveDepositSettlementCheck*' --rerun)`, três cenários: (a) hospedagem com caução Smart POS `AUTHORIZED` e consumo menor → acerto → `fake-psp.py aprovar captura` e `aprovar liberacao` (ou o que o mock exigir) → check-out conclui com saldo zero; (b) caução TEF (simulador) → captura e liberação no simulador pelo acerto → check-out conclui; (c) Pix pago acima do consumo → sugestão → devolução pedida com aprovação (`ZENY_LIVE_APPROVER_*`) e `aprovar devolucao` → check-out conclui. E a `LiveCheckOutCheck` do M4 continua verde: o mesmo preâmbulo com `ZENY_LIVE_CHECKOUT=1 timeout 1500 ./gradlew :app:test --tests '*LiveCheckOutCheck*' --rerun`. O caso `postedFee` zero no acerto fica só no teste com o falso (o contrato só diz "sem o campo, zero" no check-out).
- `DepositSettlementTefTest`: captura e liberação TEF chamam o terminal com o NSU lido e reportam no endpoint certo; sem TEF na estação, nada chama o terminal e "Concluir" fica bloqueado com o texto.
- `DepositSettlementRefundTest`: a sugestão abre o diálogo com o recebimento e o valor dela; a aprovação passa pelo `approveProviderRefund`; a sugestão ignorada → check-out credor como hoje (Review Focus 4); o motivo digitado não aparece em `toString`, log nem preferências.
- `timeout 1200 ./gradlew :app:test --tests '*DepositSettlement*' --tests '*ProviderRefund*' --tests '*CheckOut*' :app:ktlintCheck :app:detekt` verde.
