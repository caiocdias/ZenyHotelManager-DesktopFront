# M7 E15 — Pix na conta — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** na conta da hospedagem (M4), a recepção pede um recebimento por Pix (valor, sinal e validade) e mostra o copia e cola (e o QR) com a validade; a tela acompanha a situação pela leitura até o servidor registrar o pagamento; a conta lista os pedidos de recebimento, e quem tem turno aberto aloca um pedido "a alocar".

**Architecture:** uma fachada nova no `core` (a única porta para o `sdk`, ADR 0008): `ReceiptRequestsFacade`, sobre a `BillingApi` gerada (`requestReceipt`, `listReceiptRequests`, `getReceiptRequest`, `allocateReceiptRequest`). No `app`, uma porta `ReceiptRequestSource` no `FolioWiring` (campo novo, por último, com padrão `null`), um sub-estado da conta no molde do `PreAuthorizationsState` (seção própria no `FolioPanel` e diálogos em `OpenDialogs`), e as escritas pelo ajudante comum `FolioWrite` (uma `Idempotency-Key` por intenção, mantida enquanto o resultado é desconhecido; `FOLIO_CLOSED` e `CASHIER_SHIFT_REQUIRED` como no recebimento manual). O QR é gerado no app a partir do copia e cola, em memória, com a biblioteca `io.nayuki:qrcodegen` (ruling abaixo). Nada muda no `sdk`, no `design` nem no `demo-seed`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado (tempo virtual do `kotlinx-coroutines-test`) e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E15 — Pix na conta" (no workspace, `etapa.md`), e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. Contrato: `api/openapi.yaml`, `/api/v1/folios/{folioId}/receipt-requests` e filhos (linhas ~5090–5290) e os esquemas `RequestReceiptRequest`, `ReceiptRequestResponse`, `ReceiptRequestPixResponse` e `CursorPageReceiptRequestResponse` (linhas ~21081, ~28485–28580, ~28826).

**Riscos:** dado pessoal ou segredo (o copia e cola: o contrato o tira da trilha e do log, e a etapa exige que não vá para log, preferências nem disco e só seja copiado por ação explícita); concorrência (repetição do pedido e da alocação com a mesma `Idempotency-Key` depois de erro de rede; a releitura periódica com o diálogo aberto e a leitura superada ao fechar ou trocar de pedido).

> Não entram em `Riscos:` (ruling do orquestrador): cálculo de valor monetário — o front só envia o valor digitado (validado de 0,01 a 1.000.000,00) e mostra o saldo que o servidor devolve, sem calcular nada; autorização — o front mostra ações pelas permissões efetivas (ADR 0013) e trata o `403`. Nenhuma fatia é crítica.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0008, 0013, 0014 e 0016 como os pagamentos do M4; a nota da etapa dá ao planejador a escolha da biblioteca do QR, se pequena, só JVM e sem rede), não quebra contrato público (só consome operações do pin `c942a356df5f`), não faz migração, não muda fronteira de módulo (fachada no `core`, telas no `app`) e não traz peça nova de runtime (a biblioteca do QR é uma dependência de código sem serviço, banco nem framework; o `FAKE_PSP` e o mock do provedor seguem desligados no `zeny-front`, H4).

## Global Constraints

- **Pedido** (`POST …/receipt-requests`, `requestReceipt`): sempre `method = PIX`, `amount` (texto decimal com 2 casas, de 0,01 a 1.000.000,00, validado antes da rede pelas regras de `MoneyInput`/`Money` do M4), `deposit` (padrão desligado, rótulo "Depósito (sinal)") e `expiresInMinutes` (campo "Validade (minutos)", padrão 30, inteiro de 1 a 10080, validado antes da rede; ADR 0014: vai sempre explícito). Uma `Idempotency-Key` por intenção, mantida enquanto o resultado é desconhecido (o `FolioWrite`). Só com `billing.payments.receive`, a porta presente e a conta aberta (botão "Pedir Pix" na seção "Pagamentos" do painel da conta).
- **Recusas do pedido em pt-BR** (catálogo, sem `code` cru): `PAYMENT_PIX_NOT_CONFIGURED` → o texto do `ErrorCatalog` ("O Pix não está configurado para este hotel."), como estado esperado no `zeny-front` (H4), sem mudar nada na conta; `CASHIER_SHIFT_REQUIRED` com o atalho "Abrir turno" quando o `FolioWiring.openShift` existe; `FOLIO_CLOSED` com a mensagem e a releitura da conta (como o recebimento manual); `PAYMENT_INVALID` no campo do valor; `RECEIPT_REQUEST_METHOD_NOT_SUPPORTED` com o texto do catálogo.
- **Saldo:** o front nunca muda o saldo por conta própria. Depois do pedido, nada na conta muda; a conta só é relida quando a leitura do pedido mostrar `status = RECORDED` (ou depois de uma alocação com sucesso). Um pedido `UNALLOCATED` não entra no saldo: a tela mostra o saldo que o servidor devolve.
- **Copia e cola** (`pix.copyAndPaste`): aparece só quando vem (cobrança `PENDING`, não `held`), num campo só de leitura com "Copiar" — área de transferência só no clique, com o aviso "O copia e cola foi para a área de transferência." — e a validade (`expiresAt`, no fuso do hotel, `dd/MM/yyyy HH:mm`). Nunca em log, `toString` (do tipo do `core`, da resposta mapeada e do estado), preferências, disco nem campo editável. Fechar o diálogo o apaga do estado. Sem copia e cola com `requestStatus = PENDING`: "O provedor ainda não devolveu o copia e cola. A tela confere de novo em instantes." e a releitura continua. Com `held = true`: não mostra copia e cola nem QR e explica "O pagamento está em conferência: o valor já chegou e aguarda a conciliação." 
- **Releitura** (ruling: o pin não publica evento de tempo real do pedido nem da cobrança — os tópicos são `rooms`, `housekeeping`, `notifications` e `end-of-day`): com o diálogo do pedido aberto, a tela relê `GET …/{id}` a cada 5 s e para ao fechar, ao chegar a `RECORDED` ou `UNALLOCATED`, ou com a cobrança em `FAILED` ou `EXPIRED`. **Nota da execução (ruling da Task 1):** `SUCCEEDED` não para a releitura, porque o servidor registra o pedido no `PaymentSucceededListener`, pelo outbox, depois da cobrança; com `SUCCEEDED` e o pedido ainda aguardando, a tela mostra "Pagamento confirmado pelo provedor; registrando na conta…" e continua. Uma releitura com falha mostra o aviso e tenta no próximo intervalo; nunca duas leituras em voo; a resposta que chega depois de fechar (ou de outro pedido) é descartada.
- **Rótulos pt-BR** (enum extensível com "Outro (VALOR)" pelo `ExtensibleEnumLabels`): situação do pedido `AWAITING_PAYMENT` → "Aguardando pagamento", `UNALLOCATED` → "A alocar", `RECORDED` → "Registrado na conta"; cobrança `PENDING` → "Pendente", `SUCCEEDED` → "Paga", `FAILED` → "Recusada", `EXPIRED` → "Vencida"; envio `PENDING` → "Enviando ao provedor", `SENT` → "Enviado", `FAILED` → "Falhou", `DISMISSED` → "Encerrado"; forma `PIX` → "Pix" (outras formas com os rótulos de forma de pagamento do M4).
- **Alocação** (`POST …/{id}/allocate`, sem corpo): só num pedido `UNALLOCATED`, com `billing.payments.receive`; uma `Idempotency-Key` por intenção, a mesma no reenvio depois de erro de rede (o `FolioWrite`). Recusas em pt-BR: `CASHIER_SHIFT_REQUIRED` com o atalho "Abrir turno"; `FOLIO_CLOSED` → "A conta está encerrada. Reabra a conta (Reabrir conta) e aloque de novo." e, quando o estado da conta oferece "Reabrir conta" (M4 E13), o caminho fica visível; `RECEIPT_REQUEST_NOT_UNALLOCATED` e `RECEIPT_REQUEST_NOT_FOUND` com o texto do catálogo e a releitura da lista. Sucesso relê a lista e a conta.
- **Leitura da lista** (`GET …/receipt-requests`): com `billing.folios.read` e a porta presente, na seção "Pedidos Pix" do painel da conta, com filtro por situação (Todas, Aguardando pagamento, A alocar, Registrado na conta), cursor ("Carregar mais"; trocar de filtro limpa as linhas e o cursor) e as colunas valor, sinal, situação, cobrança, pedido em e confirmado em. O copia e cola não aparece na lista.
- **QR Code** (ruling do plano, nota da etapa): biblioteca `io.nayuki:qrcodegen` 1.8.0 (MIT, Java puro, sem dependências transitivas, sem rede), no catálogo `gradle/libs.versions.toml`, com os lockfiles regravados no mesmo commit (`./gradlew resolveAndLockAll --write-locks`). O QR é desenhado em memória a partir do copia e cola, só quando o copia e cola aparece; nunca vai para disco nem para arquivo temporário.
- `APPROVAL_REQUIRED` passa pelo diálogo do M1, se vier (o `requestReceipt` e o `allocate` do pin não pedem aprovação); se o ajudante não levar o código ao diálogo, fica como dívida no handoff, como na E14.
- Fora de escopo: devolução Pix e reembolso integrado, conciliação, o webhook Pix, ligar o `FAKE_PSP` ou um mock no `zeny-front` (H4), as pendências do fechamento (M6 E08; esta etapa só dá o caminho de alocar na conta).
- O servidor é só leitura; o commit fixado não muda. UI em pt-BR, código e identificadores em inglês.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest`. Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera. Nunca `./gradlew --stop`.

## Review Focus

1. O copia e cola não sobra: depois de "Fechar", o estado não o guarda; ele não aparece no `toString` do estado nem dos tipos do `core`, nem em log ou preferências (teste com `java.util.prefs` real e captura do log, como `PaymentProviderSettingsStateTest.secretsNeverReachLogsOrPreferences`), e o QR não escreve em disco.
2. Repetição depois de erro de rede reaproveita a mesma `Idempotency-Key`, no pedido e na alocação; resposta definitiva gera outra; duplo clique manda uma requisição só.
3. A releitura periódica para ao fechar e nos estados finais, nunca tem duas leituras em voo e descarta a resposta superada.
4. Nada muda o saldo por conta do front: o pedido não relê nem altera a conta; só `RECORDED` (ou a alocação) relê.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: `ReceiptRequestsFacade` e o diálogo "Pedir Pix"

**Objetivo:** a fachada do `core` para as quatro operações de pedido de recebimento, a porta no `app` e o diálogo "Pedir Pix" na conta: valor, sinal e validade; o copia e cola com "Copiar" e a validade; a situação acompanhada pela releitura até o registro.

**Critérios de aceite:**
- Fachada `ReceiptRequestsFacade` (`core/.../facade/ReceiptRequestsFacade.kt`, exposta no `ZenyCore` como as outras): `request(folioId, input, intent)` (sempre `PIX`, `expiresInMinutes` explícito), `page(folioId, status?, cursor?)` com `nextCursor`, `get(folioId, id)` e `allocate(folioId, id, intent)`. Valor fora de 0,01–1.000.000,00 e validade fora de 1–10080 recusados com `LocalValidationException`, sem rede. O tipo de domínio do pedido tem `toString` sem o copia e cola. Teste: `ReceiptRequestsFacadeTest` (`requestSendsPixAmountDepositAndExpiryWithIdempotencyKey`, `requestWithoutCopyAndPasteIsPending`, `heldHidesNothingButMarksHeld`, `pageFilterAndCursorGoInTheQuery`, `allocateSendsIdempotencyKeyAndNoBody`, `invalidAmountOrExpiryIsRefusedBeforeNetwork`, `toStringHidesCopyAndPaste`).
- Diálogo "Pedir Pix" (estado no `app/.../folio/`, por exemplo `PixRequestState.kt`, `PixDialogs.kt`, `PixText.kt`; porta `ReceiptRequestSource` ligada onde o `PaymentSource` é ligado, e campo `receipts` no `FolioWiring`): `PAYMENT_PIX_NOT_CONFIGURED` em pt-BR sem reler nem mudar a conta (`pixNotConfiguredShowsPortugueseAndLeavesTheFolio`); o pedido mostra o copia e cola e a validade (`requestShowsCopyAndPasteAndExpiry`); sem copia e cola com `PENDING`, avisa e relê depois (`pendingWithoutCopyAndPasteWarnsAndRereads`); com `held = true`, não mostra o copia e cola e explica (`heldHidesCopyAndPasteAndExplains`); `CASHIER_SHIFT_REQUIRED` e `FOLIO_CLOSED` como nas Global Constraints (`shiftRequiredOffersOpenShift`, `folioClosedRereadsTheFolio`). Teste: `PixRequestStateTest`.
- Releitura (Review Focus 3): `pollingStopsOnCloseAndOnFinalStates`, `pollingNeverOverlaps`, `staleReadAfterCloseIsDiscarded`, `pollingFailureWarnsAndKeepsTrying`.
- Saldo (Review Focus 4): `requestDoesNotRereadTheFolio`, `recordedRereadsTheFolio`, `unallocatedDoesNotRereadTheFolio`.
- Copia e cola (Review Focus 1): `copyOnlyOnExplicitClickWithNotice`, `closeClearsCopyAndPaste`, `copyAndPasteNeverReachesLogsOrPreferences`, `stateToStringHidesCopyAndPaste`.
- Idempotência (Review Focus 2): `networkFailureRetryReusesTheKey`, `definitiveAnswerRotatesTheKey`, `doubleClickRequestsOnce`.
- "Pedir Pix" só com `billing.payments.receive`, a porta e a conta aberta; teste de UI do painel (`FolioPixScreenTest`, classe própria se o detekt `LargeClass` pedir).
- Verificação da tarefa: trios do `core` (`--tests '*ReceiptRequestsFacade*' --tests '*ErrorCatalog*'`) e do `app` (`--tests '*PixRequest*' --tests '*FolioPix*' --tests '*FolioState*' --tests '*FolioWiring*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/` (fachada nova), `core/.../ZenyCore.kt` e a montagem das APIs do `sdk`, `core/.../error/ErrorCatalog.kt` (só se faltar texto), `app/.../folio/` (porta, estado, diálogo, textos, `FolioWiring.kt`, `FolioState.kt`, `FolioScreen.kt`), a ligação da porta no `app` (onde o `PaymentSource` é montado, `session/ServerConnection.kt` ou `AppRoot`).

**Tamanho:** ~60 min; ~10 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces produzidas:** `ReceiptRequestsFacade` com as assinaturas acima; o tipo de domínio do pedido (`id`, `folioId`, `amount: Money`, `deposit`, `method: String`, `status: String`, `requestedAt`, `requestedBy`, `confirmedAt`, `paymentId`, e o Pix: `txid`, `copyAndPaste: String?`, `expiresAt`, `chargeStatus: String`, `requestStatus: String`, `held`), com `toString` sem o copia e cola; a porta `ReceiptRequestSource` (pedido, página, leitura e alocação) e o campo `FolioWiring.receipts`; `PixText.kt` com os rótulos pt-BR das três situações; o lugar do QR no diálogo (Task 3) e o lugar da seção "Pedidos Pix" no `FolioPanel` (Task 2).

### Task 2: seção "Pedidos Pix" e a alocação do "a alocar"

**Objetivo:** a conta lista os pedidos de recebimento, com filtro por situação e cursor, e quem tem turno aberto aloca um pedido "a alocar".

**Critérios de aceite:**
- Lista (estado próprio no `app/.../folio/`, por exemplo `ReceiptRequestsState.kt`, e a seção no `FolioPanel`): filtro e cursor, trocar de filtro limpa as linhas e o cursor, situações desconhecidas como "Outro (VALOR)", sem copia e cola. Só com `billing.folios.read` e a porta. Teste: `ReceiptRequestsStateTest` (`listShowsRowsWithPortugueseLabels`, `filterChangeClearsRowsAndCursor`, `loadMoreUsesTheCursorOfTheCurrentFilter`, `unknownStatusShowsOther`, `listNeverShowsCopyAndPaste`).
- Alocação: "Alocar" só num `UNALLOCATED` e com `billing.payments.receive`; `CASHIER_SHIFT_REQUIRED` com "Abrir turno"; `FOLIO_CLOSED` com o caminho da reabertura (Global Constraints); `RECEIPT_REQUEST_NOT_UNALLOCATED` relê; sucesso relê a lista e a conta. Teste: `allocateOnlyOnUnallocated`, `allocateShiftRequiredOffersOpenShift`, `allocateFolioClosedShowsReopenPath`, `allocateNotUnallocatedRereads`, `allocateSuccessRereadsListAndFolio`.
- Idempotência (Review Focus 2): `allocateNetworkFailureRetryReusesTheKey`, `doubleClickAllocatesOnce`.
- Saldo (Review Focus 4): `unallocatedRowDoesNotChangeTheBalance` (o saldo mostrado é o do servidor; a lista não o altera).
- Teste de UI da seção (`FolioPixScreenTest` ou `ReceiptRequestsScreenTest`).
- Verificação da tarefa: trio do `app` (`--tests '*ReceiptRequests*' --tests '*FolioPix*' --tests '*FolioState*'`), com `:app:detektMain :app:detektTest`; trio do `core` só se ele mudar.

**Áreas tocadas:** `app/.../folio/` (estado e seção novos, `FolioState.kt`, `FolioScreen.kt`, `PixText.kt`).

**Tamanho:** ~45 min; ~4 arquivos de produção.

**Depende de:** Task 1 (`ReceiptRequestSource`, o tipo de domínio, `PixText.kt`, `FolioWiring.receipts`).

**Interfaces produzidas:** nenhuma consumida por outra fatia.

### Task 3: QR Code do copia e cola e a verificação ao vivo

**Objetivo:** o diálogo "Pedir Pix" mostra o QR do copia e cola, gerado em memória; e uma verificação ao vivo contra o `zeny-front` prova a recusa `PAYMENT_PIX_NOT_CONFIGURED` sem mudar a conta.

**Critérios de aceite:**
- `io.nayuki:qrcodegen` 1.8.0 no catálogo, só no `app`, com os lockfiles regravados no mesmo commit. O QR (composable no `app/.../folio/`, por exemplo `PixQrCode.kt`) é desenhado a partir do copia e cola, só quando ele aparece (não com `held`, nem sem copia e cola), sem disco nem arquivo temporário. Teste: `PixQrCodeTest` (`matrixEncodesTheExactText`, `noQrWithoutCopyAndPaste`, `noQrWhenHeld`) e o teste de UI do diálogo com a tag do QR.
- `LiveReceiptRequestsCheck` (`app/src/test/.../folio/`, no molde do `LivePaymentProvidersCheck`, com o opt-in `ZENY_LIVE_PIX=1` e as variáveis do administrador do seed lidas de `<checkout principal>/.server/live-secrets.env` num subshell; fora do `check` sem o opt-in): numa conta aberta do seed, com turno aberto do usuário (abre um se preciso, ou registra que a recusa vem antes), `requestReceipt` dá `422 PAYMENT_PIX_NOT_CONFIGURED` e o saldo e os pagamentos da conta não mudam; a lista vem sem o pedido. Rodado uma vez contra o `zeny-front` com a saída no relatório; se o ambiente não estiver de pé, o relatório diz isso, e o orquestrador decide.
- Verificação da tarefa: trio do `app` (`--tests '*PixQrCode*' --tests '*PixRequest*' --tests '*FolioPix*'`), com `:app:detektMain :app:detektTest`, e `./gradlew :app:dependencies --configuration desktopRuntimeClasspath` mostrando a biblioteca sem transitivas.

**Áreas tocadas:** `gradle/libs.versions.toml`, `app/build.gradle.kts`, os `gradle.lockfile`, `app/.../folio/` (QR e o diálogo da Task 1), `app/src/test/.../folio/` (check ao vivo).

**Tamanho:** ~35 min; ~4 arquivos de produção (mais os lockfiles).

**Depende de:** Task 1 (o diálogo "Pedir Pix" e o lugar do QR).

**Interfaces produzidas:** nenhuma.
