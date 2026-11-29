# M7 E14 — Provedores de pagamento — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** o gerente configura um provedor de pagamento integrado pelo app (liga e desliga, ambiente, identificador e segredo do cliente, limpeza da credencial, segredo do webhook exibido uma vez), vê o status dele e acompanha os pedidos ao provedor, com `retry` e `dismiss` dos que falharam.

**Architecture:** uma fachada nova no `core` (a única porta para o `sdk`, ADR 0008): `PaymentProvidersFacade`, sobre a API gerada da tag `payments` do contrato, com as operações de configuração, status e pedidos ao provedor. No `app`, a seção "Pagamentos" da "Gestão" (abas "Configuração", "Status" e "Pedidos ao provedor"), nos padrões das seções "FNRH" (E10, credencial cifrada com `clear-credentials`) e "Impressão" (E12, segredo exibido uma vez): `RegistryVersion`, `SaveFailure`, `FieldInput`, `ExtensibleEnumLabels`, `CursorPager`, `classifyWriteFailure`. Nada muda no `sdk`, no `design` nem no `demo-seed`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E14 — Provedores de pagamento" (no workspace, `etapa.md`), e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. Contrato: `api/openapi.yaml`, tag `payments` (linhas ~8708–9000: `listPaymentProviderRequests`, `retryPaymentProviderRequest`, `dismissPaymentProviderRequest`, `getPaymentProviderSettings`, `updatePaymentProviderSettings`, `clearPaymentProviderCredentials`, `generatePaymentProviderWebhookSecret`, `getPaymentProviderStatus`) e os esquemas `PaymentProviderSettingsRequest`/`Response`, `PaymentWebhookSecretResponse`, `PaymentProviderStatusResponse`, `PaymentProviderRequestCountsResponse`, `PaymentProviderRequestResponse` e `CursorPagePaymentProviderRequestResponse`.

**Riscos:** dado pessoal ou segredo (o segredo do cliente, digitado e enviado no `PUT`; o segredo do webhook `zpw_…`, que vem só na resposta que o gera); concorrência (`PUT`, `clear-credentials` e `webhook-secret` com `If-Match` e `412`; o segredo do webhook sem `Idempotency-Key`, em que repetir gera outro).

> Não entram em `Riscos:` (ruling do orquestrador): autorização. O front não implementa regra de acesso; mostra seção, abas e ações pelas permissões efetivas (ADR 0013) e trata o `403`. Nenhuma fatia é crítica.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0008, 0013, 0014 e 0016 como as seções FNRH e Impressão), não quebra contrato público (só consome operações do pin `c942a356df5f`), não faz migração, não muda fronteira de módulo (fachada no `core`, telas no `app`) e não traz peça nova de runtime (o `FAKE_PSP` e o mock do provedor seguem desligados no `zeny-front`, H4; o webhook Pix fica fora do desktop).

## Global Constraints

- Nada de JSON ou `code` cru na tela. Enum extensível desconhecido (`environment`, `lastFailureOutcome`, `status`, `operation`, `lastFailure`) aparece como "Outro (VALOR)" (`ExtensibleEnumLabels`), sem quebrar. Rótulos: ambiente `HOMOLOGATION` → "Homologação", `PRODUCTION` → "Produção"; situação do pedido `PENDING` → "Pendente", `SENT` → "Enviado", `FAILED` → "Falhou", `DISMISSED` → "Encerrado"; operação `CREATE_PIX_CHARGE` → "Cobrança Pix", `REFUND` → "Devolução", `START_TERMINAL_OPERATION` → "Operação no terminal"; resultado da falha `NOT_CONFIGURED` → "Não configurado", `VALIDATION` → "Recusado pelo provedor (dados inválidos)", `UNAUTHORIZED` → "Credencial recusada", `FORBIDDEN` → "Acesso negado pelo provedor", `NOT_FOUND` → "Não encontrado no provedor", `SERVER_ERROR` → "Erro no provedor", `UNAVAILABLE` → "Provedor fora do ar", `UNKNOWN_OUTCOME` → "Resultado incerto", `INTERNAL_ERROR` → "Erro interno". O `lastFailure` do pedido usa os mesmos rótulos quando coincide com um deles; senão, "Outro (VALOR)".
- Permissões efetivas da casca (ADR 0013), com o servidor decidindo e o `403` tratado em pt-BR: `payments.settings.manage` (aba "Configuração": ler, gravar, limpar a credencial, gerar o segredo do webhook) e `payments.integration.manage` (abas "Status" e "Pedidos ao provedor", com `retry` e `dismiss`). A seção "Pagamentos" aparece com qualquer uma das duas, e as duas passam a abrir a área "Gestão" (`shell/Areas.kt`).
- **Código do provedor** (ruling do plano; nota da etapa): o contrato não lista provedores, e no pin o único adaptador integrado é o `FAKE_PSP` (`payments/infrastructure/fake/FakePspPaymentProvider.kt` do servidor); o `MANUAL` não tem adaptador e dá `404`. A seção mostra um seletor "Provedor" com os códigos conhecidos do front (`KNOWN_PAYMENT_PROVIDER_CODES = listOf("FAKE_PSP")`, num só lugar, `PaymentProvidersText.kt`) e um campo "Outro código", validado localmente pelo padrão `^[A-Z][A-Z0-9_]{0,29}$` antes da rede. O código escolhido não vai para preferências. `404 PAYMENT_PROVIDER_NOT_FOUND` é um estado esperado no `zeny-front` (H4): a aba mostra, sem tom de erro, "O provedor de pagamento não foi encontrado." e "Este servidor não tem integração com o provedor CÓDIGO.", sem formulário.
- **Segredo do cliente** (`clientSecret`): nunca vem do servidor (só `secretSet`, mostrado como "Segredo: configurado" ou "Segredo: não configurado"); o campo nunca vem pré-preenchido e é limpo depois de gravar (com sucesso ou falha) e ao cancelar. Campo vazio = "manter o segredo atual": o corpo do `PUT` **não tem a chave** `clientSecret` (nem `null`). Campo só com espaços é recusado no campo, sem rede ("Informe o segredo ou deixe o campo vazio para manter o atual"). Até 500 caracteres.
- **Segredo do webhook** (`zpw_…`): vem só no corpo do `201` de `generatePaymentProviderWebhookSecret`. Aparece uma única vez, num diálogo com o aviso "Guarde este segredo agora: ele não aparece de novo." e "Copiar" por ação explícita (com o aviso de que vai para a área de transferência), que só fecha por "Fechar" (modelo: o diálogo do token do agente, E12). Fechar apaga o segredo do estado. Nunca em log, `toString`, preferências, disco nem campo pré-preenchido; o tipo que o leva no `core` tem `toString` sem ele. Com `webhookSecretSet = true`, "Gerar segredo do webhook" pede confirmação com "O segredo atual deixa de valer na hora, e o provedor precisa receber o novo."
- Sem `Idempotency-Key` no `webhook-secret` (contrato): o botão manda uma requisição por intenção (duplo clique = uma requisição) e, no resultado incerto (`classifyWriteFailure`), não repete sozinho: relê a configuração e avisa "Não foi possível confirmar a geração do segredo. Se o provedor já usava um segredo, ele pode ter deixado de valer: gere um novo." quando o `ETag` relido difere do anterior, ou "Nenhum segredo novo foi gerado; tente de novo." quando não difere. O `ETag` novo da resposta `201` substitui o lido.
- `PUT`, `clear-credentials` e `webhook-secret` mandam o `ETag` lido no `If-Match`. `412` relê a configuração e avisa "A configuração do provedor mudou; relida." (o que foi digitado fica, salvo o segredo). ADR 0016: o `PUT` reenvia `clientId`, `enabled` e `environment` com o valor lido quando a tela não os muda, com a exceção do `clientSecret` (ausente mantém o atual). Ambiente lido desconhecido aparece "Outro (VALOR)" e obriga a escolher "Homologação" ou "Produção" para gravar.
- Recusas do `PUT` no campo, em pt-BR: `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE` no campo do segredo; `PAYMENT_PROVIDER_SETTINGS_INCOMPLETE` no "Ligado"; `PAYMENT_PROVIDER_ENVIRONMENT_NOT_ALLOWED` no ambiente; `400` com erro no campo `clientSecret`/`clientId` no campo. O texto de `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE` no `ErrorCatalog` passa a "Informe o segredo do cliente para trocar o ambiente." (a tela chama o campo de "Segredo do cliente").
- "Limpar credencial" pede confirmação ("Apaga o identificador e o segredo do cliente e o segredo do webhook, e desliga o provedor. O ambiente é mantido."); cancelar não envia nada; depois dela, a aba relê a configuração e o status mostra o provedor desligado.
- `retry` e `dismiss` só aparecem num pedido `FAILED`; `dismiss` pede confirmação ("O pedido não será mais enviado ao provedor."). `PAYMENT_REQUEST_INVALID_TRANSITION` nesta aba aparece como "Só um pedido que falhou pode ser reenviado ou encerrado." e relê a lista; `PAYMENT_REQUEST_NOT_FOUND` como "O pedido ao provedor não foi encontrado." e relê. Os textos do `ErrorCatalog` desses dois códigos falam de "cobrança" e não mudam (a E15 os usa); a aba os sobrepõe localmente.
- `APPROVAL_REQUIRED` passa pelo diálogo do M1, se vier (o módulo `payments` do servidor no pin não pede aprovação). **Nota da execução (M7 da revisão final):** o código mostra a mensagem do catálogo, como as seções FNRH e Impressão, porque o `saveFailureOf` não leva o código ao diálogo; fica como dívida no handoff, por ruling do orquestrador.
- Fora de escopo: o webhook Pix (`/api/v1/payments/webhooks/**`), adaptadores reais, ligar o `FAKE_PSP` ou um mock no `zeny-front` (H4) e os `receipt-requests` (E15).
- O servidor é só leitura; o commit fixado não muda. UI em pt-BR, código e identificadores em inglês.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest`. Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera. Nunca `./gradlew --stop`.

## Review Focus

1. O segredo do webhook não sobra: depois de "Fechar", o estado não o guarda; ele não aparece no `toString` do estado nem da resposta, nem em log ou preferências (teste com `java.util.prefs` real e captura do log, como `FnrhSettingsStateTest.secretsNeverReachLogsOrPreferences` e `PrintAgentsStateTest.tokenNeverReachesLogsOrPreferences`). O mesmo para o segredo do cliente digitado.
2. Falha de rede ao gerar o segredo do webhook não repete sozinha (repetir invalidaria o anterior): relê e avisa conforme o `ETag` mudou ou não.
3. Duplo clique em "Gravar", "Limpar credencial", "Gerar segredo do webhook", "Reenviar" e "Encerrar" manda uma requisição só.
4. Leitura superada: trocar de provedor (ou de "Outro código") com uma leitura em curso não preenche o formulário do novo código com os dados ou o `ETag` do anterior (lição do I2 da E12: o `ETag` é só a versão).
5. Edição que só muda o "Ligado" ou o `clientId` não manda `clientSecret`; trocar de ambiente sem o segredo mostra a recusa no campo do segredo, e o segredo digitado some depois da tentativa.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: `PaymentProvidersFacade` e Gestão → Pagamentos → Configuração

**Objetivo:** a fachada do `core` para todas as operações de provedor que a etapa usa, e a seção "Pagamentos" da "Gestão" com a aba "Configuração": escolha do provedor, leitura, edição (ligado, ambiente, identificador e segredo do cliente), gravação com `If-Match` e "Limpar credencial".

**Critérios de aceite:**
- Fachada `PaymentProvidersFacade` (`core/.../facade/PaymentProvidersFacade.kt`, exposta como `ZenyCore.paymentProviders`, com a API gerada da tag `payments` em `sdkApis`): `settings(code)` com o `ETag`, `updateSettings(code, update, ifMatch)`, `clearCredentials(code, ifMatch)`, `generateWebhookSecret(code, ifMatch)` (devolve o segredo e o `ETag` novo), `status(code)`, `requests(status?, cursor?)` com `nextCursor`, `retryRequest(id)` e `dismissRequest(id)`. Código fora do padrão `^[A-Z][A-Z0-9_]{0,29}$` e segredo só com espaços recusados com `LocalValidationException`, sem rede. Teste: `PaymentProvidersFacadeTest` (`settingsReturnsETagAndNeverASecret`, `updateWithoutSecretOmitsTheKey`, `updateWithSecretSendsIt`, `updateSendsIfMatch`, `clearAndWebhookSecretSendIfMatch`, `webhookSecretReturnsTheNewETag`, `requestsFilterAndCursorGoInTheQuery`, `invalidCodeIsRefusedBeforeNetwork`, `blankSecretIsRefusedBeforeNetwork`, `secretRequiredForEnvironmentChangeMapsToTheSecretField`). `updateWithoutSecretOmitsTheKey` confere no corpo JSON que a chave `clientSecret` não existe.
- Os tipos que levam segredo (o comando de edição com o `clientSecret` e o resultado do `webhook-secret`) têm `toString` sem ele. Teste: `PaymentProvidersFacadeTest.secretTypesToStringHideTheSecret`.
- Aba "Configuração" (`app/.../management/PaymentProviderSettingsState.kt` e `PaymentProviderSettingsScreen.kt`, porta `PaymentProvidersSource` em `PaymentProvidersSource.kt` ligada em `session/ServerConnection.kt`, rótulos em `PaymentProvidersText.kt`): gravar mostra a configuração e, com `payments.integration.manage`, o status que o servidor devolver, em pt-BR; `404 PAYMENT_PROVIDER_NOT_FOUND` aparece como estado esperado (Global Constraints). Teste: `PaymentProviderSettingsStateTest` (`saveShowsWhatTheServerReturned`, `notFoundIsAnExpectedState`, `unknownCodeIsRefusedInTheField`).
- Segredo do cliente (Review Focus 1 e 5): `secretIsNeverPrefilled`, `editWithoutSecretSendsNoSecret`, `environmentChangeWithoutSecretShowsRefusalInTheSecretField`, `typedSecretIsClearedAfterSaveSuccessFailureAndCancel`, `secretsNeverReachLogsOrPreferences` e `stateToStringHidesTheSecret`, em `PaymentProviderSettingsStateTest`.
- `If-Match` e `412`, ADR 0016 e ambiente desconhecido: `updateResendsReadValuesAndIfMatch`, `preconditionFailedRereadsAndWarns`, `unknownEnvironmentShowsOtherAndRequiresAChoice`.
- "Limpar credencial": `clearAsksConfirmationAndCancelSendsNothing`, `clearSendsIfMatch`, `clearPreconditionFailedRereadsAndWarns`, `afterClearStatusShowsDisabled`.
- Duplo clique e leitura superada (Review Focus 3 e 4): `doubleClickSavesOnce`, `doubleClickClearsOnce`, `staleReadOfPreviousCodeIsDiscarded`.
- Seção "Pagamentos" com `payments.settings.manage` ou `payments.integration.manage`; a aba "Configuração" só com `payments.settings.manage`; as duas chaves abrem a área "Gestão"; `403` em pt-BR. Teste: `ManagementAreaPaymentsTest` (classe própria, como `ManagementAreaPrintingTest`, por causa do detekt `LargeClass`) e `AreasTest`. O texto novo de `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE` passa nos testes do `ErrorCatalog`.
- Verificação da tarefa: trios do `core` (`--tests '*PaymentProvidersFacade*' --tests '*ErrorCatalog*'`) e do `app` (`--tests '*PaymentProviderSettings*' --tests '*ManagementAreaPayments*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/` (fachada nova), `core/.../ZenyCore.kt` e a montagem das APIs do `sdk`, `core/.../error/ErrorCatalog.kt`, `app/.../management/` (seção e aba novas, `ManagementArea.kt`), `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`.

**Tamanho:** ~55 min; ~9 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces produzidas:** `ZenyCore.paymentProviders: PaymentProvidersFacade` com as assinaturas acima; tipos de domínio `PaymentProviderSettings` (`code`, `enabled`, `environment: String`, `clientId`, `secretSet`, `webhookSecretSet`) com o `ETag` ao lado (como `RegistryVersion`), `PaymentProviderStatus` (`configured`, `enabled`, `environment: String`, `lastSuccessAt`, `lastFailureAt`, `lastFailureOutcome: String?`, contagens por situação), `PaymentProviderRequest` (`id`, `provider`, `operation: String`, `status: String`, `attempts`, `inFlight`, `lastFailure`, `nextAttemptAt`, `sentAt`, `createdAt`, `updatedAt`) e o resultado do segredo do webhook; a porta `PaymentProvidersSource` no `app`, que as Tasks 2 e 3 usam; a seção "Pagamentos" em `ManagementArea.kt` (ou `PaymentsSection.kt`, como `PrintingSection.kt`), com o lugar das abas "Status" e "Pedidos ao provedor"; `PaymentProvidersText.kt` com `KNOWN_PAYMENT_PROVIDER_CODES` e os rótulos pt-BR de ambiente, situação, operação e resultado da falha.

### Task 2: segredo do webhook e aba "Status"

**Objetivo:** "Gerar segredo do webhook" na aba "Configuração", com o segredo exibido uma vez, e a aba "Status": configurado, ligado, ambiente, último sucesso e última falha (com o resultado) e as contagens dos pedidos por situação.

**Critérios de aceite:**
- Segredo do webhook (Review Focus 1): o diálogo mostra o segredo uma vez, com "Copiar" (área de transferência só no clique, com o aviso) e o aviso de que não aparece de novo; só fecha por "Fechar", que o apaga do estado; o `ETag` novo da resposta passa a valer na próxima gravação. Teste: `PaymentProviderSettingsStateTest` (`webhookSecretShownOnceAndCloseClearsIt`, `webhookSecretNeverReachesLogsOrPreferences`, `stateToStringHidesTheWebhookSecret`, `nextSaveUsesTheETagFromTheWebhookResponse`).
- Gerar de novo com `webhookSecretSet = true` pede confirmação com o aviso de que o anterior deixa de valer; cancelar não envia nada; o primeiro segredo (sem segredo gravado) não pede. Teste: `regenerateWarnsThePreviousStopsWorking`, `firstGenerationNeedsNoConfirmation`.
- Resultado incerto (Review Focus 2): `networkFailureOnWebhookSecretDoesNotRetryAndRereads`, com os dois avisos (`ETag` mudou ou não); duplo clique gera uma vez (`doubleClickGeneratesOnce`); `412` relê e avisa.
- Aba "Status" (`PaymentProviderStatusState.kt` e `PaymentProviderStatusScreen.kt`, mesma escolha de provedor da seção): rótulos pt-BR e "Outro (VALOR)" para ambiente e resultado desconhecidos; instantes no fuso do hotel como nas outras telas; sem registro, "Nenhuma chamada registrada"; `404 PAYMENT_PROVIDER_NOT_FOUND` como estado esperado; "Atualizar" relê. Teste: `PaymentProviderStatusStateTest` (`showsTheStatusInPortuguese`, `unknownOutcomeAndEnvironmentShowOther`, `noCallsYetSaysSo`, `notFoundIsAnExpectedState`, `refreshRereads`) e `PaymentProvidersTextTest`.
- A aba "Status" aparece só com `payments.integration.manage`. Teste: `ManagementAreaPaymentsTest`.
- Verificação da tarefa: trio do `app` (`--tests '*PaymentProviderSettings*' --tests '*PaymentProviderStatus*' --tests '*PaymentProvidersText*' --tests '*ManagementAreaPayments*'`), com `:app:detektMain :app:detektTest`; trio do `core` só se a fachada mudar.

**Áreas tocadas:** `app/.../management/` (diálogo do segredo, aba "Status", seção "Pagamentos").

**Tamanho:** ~45 min; ~5 arquivos de produção.

**Depende de:** Task 1 (`PaymentProvidersSource`, `PaymentProviderSettingsState`, `PaymentProvidersText.kt`, a seção "Pagamentos").

**Interfaces produzidas:** a aba "Status" na seção; nenhuma outra fatia consome.

### Task 3: aba "Pedidos ao provedor" e verificação ao vivo

**Objetivo:** a aba "Pedidos ao provedor": lista do mais antigo ao mais novo, como o servidor devolve, com filtro por situação e "Carregar mais"; "Reenviar" e "Encerrar" nos que falharam; e a verificação ao vivo contra o `zeny-front`.

**Critérios de aceite:**
- Lista (`PaymentProviderRequestsState.kt` e `PaymentProviderRequestsScreen.kt`): operação, provedor, situação, tentativas, próxima tentativa, enviado em e última falha com rótulos pt-BR; `inFlight` com "Escrita em curso: o próximo envio consulta o provedor antes de repetir."; situação, operação ou falha desconhecidas como "Outro (VALOR)"; filtro chega à fachada; "Carregar mais" pelo cursor; "Atualizar" relê. Teste: `PaymentProviderRequestsStateTest` (`filterReachesTheSource`, `loadMoreUsesTheCursor`, `unknownStatusOperationAndFailureShowOther`, `inFlightIsExplained`).
- `retry` e `dismiss`: só num `FAILED`; `dismiss` pede confirmação e cancelar não envia; o sucesso relê a lista; `PAYMENT_REQUEST_INVALID_TRANSITION` e `PAYMENT_REQUEST_NOT_FOUND` com os textos locais (Global Constraints) e releitura; resultado incerto (`classifyWriteFailure`) avisa e relê, sem repetir sozinho; duplo clique manda uma requisição (Review Focus 3). Teste: `retryFailedReturnsToPending`, `dismissAsksConfirmationAndCancelSendsNothing`, `invalidTransitionShowsPortugueseAndRereads`, `notFoundShowsPortugueseAndRereads`, `networkFailureDoesNotRetryAndRereads`, `doubleClickRetriesOnce`, `doubleClickDismissesOnce`.
- A aba aparece só com `payments.integration.manage`. Teste: `ManagementAreaPaymentsTest`.
- Verificação ao vivo `LivePaymentProvidersCheck` (`app/src/test/...`, opt-in `ZENY_LIVE_PAYMENTS=1`, administrador do seed pelas variáveis lidas de `<checkout principal>/.server/live-secrets.env` num subshell, como `LivePrintingCheck`): contra o `zeny-front`, `settings("FAKE_PSP")` e `status("FAKE_PSP")` dão `PAYMENT_PROVIDER_NOT_FOUND` (H4), `settings("MANUAL")` também, e `requests()` devolve uma página (vazia é aceitável). Rodar uma vez e guardar o resultado JUnit no relatório; sem servidor de pé, dizer no relatório e não marcar como verde.
- Verificação da tarefa: trio do `app` (`--tests '*PaymentProviderRequests*' --tests '*ManagementAreaPayments*'`), com `:app:detektMain :app:detektTest`; trio do `core` só se a fachada mudar.

**Áreas tocadas:** `app/.../management/` (aba "Pedidos ao provedor", seção "Pagamentos"), `app/src/test/.../management/LivePaymentProvidersCheck.kt`.

**Tamanho:** ~45 min; ~3 arquivos de produção.

**Depende de:** Task 1 (`PaymentProvidersSource`, `PaymentProvidersText.kt`, a seção "Pagamentos").

**Interfaces produzidas:** nenhuma.
