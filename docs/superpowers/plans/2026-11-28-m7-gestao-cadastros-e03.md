# M7 E03 — Preços, restrições e políticas — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o gerente cadastra, edita, desativa e reativa pelo app, na "Gestão → Tarifas", as políticas de cancelamento e de garantia, vê a grade de preços de um plano por mês e tipo de UH em BRL, grava e retira preços em massa (com a aprovação de superior quando o servidor a pede) e vê e grava as restrições em massa.

**Architecture:** duas fachadas novas no `core`, `RateCatalogFacade` (políticas) e `RatePricingFacade` (preços e restrições), únicas portas para essas operações do `sdk` (ADR 0008), no padrão da `RateRegistryFacade` da E02. No `app`, a seção "Tarifas" (`RatesSection.kt`) ganha as abas "Cancelamento" e "Garantia" sobre a base `RegistryListState`/`RegistryListScreen`, e as abas "Preços" e "Restrições", com uma grade de leitura por mês e tipo de UH e um diálogo de edição em massa que compartilha o modelo de seleção (tipos de UH × período ou temporada × dias da semana). As gravações de preço passam pelo `ApprovalCoordinator` do M1. A cotação (M3) não muda: o preço vem do servidor.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), Ktor (engine `Java`), SDK gerado (`sdk`), JUnit 5, Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E03 — Preços, restrições, pacotes e políticas" (cópia em `etapa.md` do workspace), com as "Restrições e invariantes" do roadmap; design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7; ADR 0008, 0013, 0014 e 0016. Contrato: `api/openapi.yaml`, operações de `/api/v1/cancellation-policies`, `/api/v1/guarantee-policies` (`GET`/`POST`/`PUT`, `deactivate`/`reactivate`), `listRatePlanPrices`, `updateRatePlanPrices`, `removeRatePlanPrices`, `listRatePlanRestrictions`, `updateRatePlanRestrictions`; schemas `CancellationPolicyRequest`/`Response`, `GuaranteePolicyRequest`/`Response`, `RatePriceUpdateRequest`, `PriceValuesRequest`, `ChildPriceRequest`, `RatePriceRemovalRequest`, `RatePricesResponse`, `DailyRatePriceResponse`, `UnpricedByDerivationResponse`, `RatePriceChangeResponse`, `RestrictionUpdateRequest`, `RestrictionValuesDto`, `RestrictionsResponse`, `RestrictionDayResponse`, `RestrictionChangeResponse`.

**Riscos:** autenticação ou autorização (abas por `rates.plans.read`; políticas com `rates.plans.manage`; preços com `rates.prices.manage` e a alteração de tarifa publicada como ação sensível com aprovação; restrições com `rates.restrictions.manage`, que passa a abrir a "Gestão"); cálculo de valor monetário (preços, multa em valor e percentuais digitados em pt-BR viram o decimal do contrato, de 0,00 a 1.000.000,00); migração ou escrita destrutiva de dados (gravar e retirar preços e restrições em massa; regravar uma data troca todas as faixas de criança dela; `clear` de restrição); concorrência (`If-Match` nas políticas; duplo envio nas operações em massa, que não têm `Idempotency-Key` nem `ETag`).

## Fatos do código, conferidos em 2026-11-28

- `RateRegistryFacade` (`core/.../facade/RateRegistryFacade.kt`, 268 linhas) já lê as listas `cancellationPolicies()`, `guaranteePolicies()` e `packages()` e tem `RegistryVersion<T>`, `versionOf`, `readAll` (página de 200), `uuidOf` e `known`. `RateRegistrySource` (`app/.../management/RateRegistrySource.kt`) é a porta do `app`, ligada em `app/.../session/ServerConnection.kt`; já tem `@Suppress("TooManyFunctions")`. Por isso as operações novas vão em fachadas e portas novas, não nestas.
- Base de cadastro: `RegistryListState<R, I>` (`managePermission`, `items`, `showInactive`, `formOpen`, `staleOffered`, `fieldErrors`, `refreshChoices`, `edit`, `save`, `askToggle`/`confirmToggle`, ganchos `onAdopted`/`onFormClosed`) e `RegistryListScreen`; `SeasonsState.kt` (120 linhas) e `SeasonsScreen.kt` (45) são o modelo de um cadastro simples.
- `RatePlansState` lê as quatro listas de escolha (tipos de UH, políticas de cancelamento e garantia, pacotes) uma vez, ao entrar em "Tarifas" (estado içado na E02).
- Aprovação: `executor.approvableWithoutKey { … it.approvalToken … it.headers }` (`core/.../facade/Approval.kt`, usado em `OutOfOrderFacade`); no `app`, `ApprovalCoordinator.run(action)` via `LocalApprovalCoordinatorOrNull`, como em `RatesSection.kt`.
- Permissões do contrato: listar e ler políticas, preços e restrições, `rates.plans.read`; criar, alterar, desativar e reativar política, `rates.plans.manage`, com `If-Match` no `PUT` (ausente 428, diferente 412); `bulk-update` e `bulk-remove` de preços, `rates.prices.manage`, e alterar ou retirar **tarifa publicada** é ação sensível (`rates.prices.override`, `403 APPROVAL_REQUIRED`, repetir com `X-Approval-Token`); `restrictions/bulk-update`, `rates.restrictions.manage`, sem aprovação. Nenhuma dessas operações tem `Idempotency-Key`; as em massa não têm `ETag`.
- `CancellationPolicyRequest`: `name` (até 80), `deadlineHours` (0 a 8760), `penaltyType` (`PERCENT_OF_STAY` com `penaltyPercent`, `NIGHTS` com `penaltyNights` de 0 a 365, `FIXED_AMOUNT` com `penaltyAmount`), "só o valor do tipo". Na resposta, `penaltyType` é enum fechado. `GuaranteePolicyRequest`: `name` (até 80), `type` (`NONE`, `CARD`, `DEPOSIT`; `DEPOSIT` com `depositPercent` e `dueDaysBefore` de 0 a 365); na resposta, `type` é enum extensível. Percentual: padrão `^-?\d{1,3}(\.\d{1,4})?$`. Nome repetido: `409 CANCELLATION_POLICY_NAME_ALREADY_IN_USE` / `GUARANTEE_POLICY_NAME_ALREADY_IN_USE`; desativar usada por plano ativo: `422 *_IN_USE`.
- Preços: `RatePriceUpdateRequest` = `roomTypeIds` (1 a 50, do plano), `from`+`to` **ou** `seasonId`, `weekdays` (vazio = todos), `prices` (`PriceValuesRequest`: `oneAdult` obrigatório, `twoAdults`, `extraAdult`, `children` com `minAge`/`maxAge`/`amount` por faixa atual; 0,00 a 1.000.000,00). "Regravar uma data troca todas as faixas de criança dela." `RatePriceRemovalRequest` = mesma seleção, sem valores. Leitura `GET …/prices?from&to&roomTypeId` (até 366 dias): `derived`, `items` (`DailyRatePriceResponse` por tipo e data com preço, com `unpricedByDerivation` e `obsoleteChildren`). Resposta das gravações: `RatePriceChangeResponse` (`created`, `changed`, `removed`, `matchedDates`, `derivedRatePlanIds`).
- Restrições: `RestrictionUpdateRequest` = `roomTypeIds` (vazio = geral do plano), período ou temporada, `weekdays`, `set` (`RestrictionValuesDto`: `closed`, `closedToArrival`, `closedToDeparture`, `minStay`/`maxStay` de 1 a 365, `minAdvanceDays`/`maxAdvanceDays` de 0 a 730; nulo = não informado) e `clear` (lista dos campos `CLOSED`, …, `MAX_ADVANCE_DAYS`). Leitura: por data com restrição, `general` e, por tipo, a do tipo e a efetiva (`fromRoomType`).
- Faixas de criança atuais do hotel: `PolicySettingsDto.childAgeBands` em `GET /api/v1/hotel/policies` (`hotel.settings.read`), lido por `HotelSettingsFacade.policies()`; faixas de 0 a `childMaxAge`, vazia se o hotel não diferencia (então vale a faixa única de 0 à idade limite).
- Todos os `code` de erro das operações desta etapa já estão no `ErrorCatalog` do `core` em pt-BR (conferido).
- `MoneyInput.parse` (`design/.../input/MoneyInput.kt`) aceita negativo; a grade recusa o negativo localmente. `DerivationNumbers` (`RatePlanDerivationState.kt`) é o parser pt-BR de decimal com sinal da E02, reaproveitável para o percentual.
- `Area.MANAGEMENT` (`app/.../shell/Areas.kt`) abre com `iam.users.manage`, `iam.roles.manage`, `hotel.settings.manage`, `rates.plans.manage`, `rooms.registry.manage`, `rates.prices.manage`.
- `docs/demo/roteiro-inauguracao.md` aponta temporadas e planos para "Gestão → Tarifas"; `tests/test_roteiro_inauguracao.sh` confere as linhas das etapas do recorte.
- O `zeny-front` está de pé só na rede do Docker (sem a 8088 publicada; `curl 127.0.0.1:8088` deu `000`), como na E02: sem inspeção ao vivo nesta etapa.

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru (tipo de multa, tipo de garantia, dias da semana e campos de restrição por rótulo pt-BR; tipo de garantia desconhecido como "Outro (<valor>)"); `ETag`/`If-Match` com `412` tratado nas políticas; permissões efetivas da sessão (ADR 0013), com o servidor decidindo e o `403` tratado.
- Valor desconhecido: política de garantia lida com `type` fora do contrato não é regravada; a edição mostra o valor e recusa salvar com "Esta política tem um valor que esta versão do app não conhece; atualize o app para editá-la.", sem ir à rede.
- Permissões: abas "Cancelamento", "Garantia", "Preços" e "Restrições" aparecem com `rates.plans.read`. Escrita: políticas com `rates.plans.manage`; preços com `rates.prices.manage`; restrições com `rates.restrictions.manage`. Sem a permissão, a aba fica só leitura, sem botões de escrita. `Area.MANAGEMENT` ganha `rates.restrictions.manage`. O front não decide o que é "tarifa publicada": quem pede aprovação é o servidor.
- Campos com padrão e alteração por substituição (ADR 0014 e 0016): todo campo do DTO vai explícito. Na política de cancelamento, só o campo do tipo escolhido leva valor, os outros dois vão `null` explícito. Na de garantia, `depositPercent` e `dueDaysBefore` vão `null` fora de `DEPOSIT`. Nas gravações em massa, `weekdays`, `roomTypeIds`, `children` e `clear` vão sempre como lista explícita; "vazio = todos" (dias da semana) e "vazio = geral do plano" (tipos, nas restrições) só saem de uma escolha explícita da tela ("Todos os dias", "Geral do plano"), nunca de uma seleção esvaziada; `from`/`to` e `seasonId` vão um com valor e o outro `null`.
- Preços e faixas de criança: o diálogo de gravação mostra um campo por faixa atual do hotel e avisa, antes de enviar, que as datas selecionadas passam a ter só as faixas preenchidas. Sem conseguir ler as faixas (`403` ou erro), a gravação é recusada localmente com "Para gravar preços, é preciso ler as faixas de criança do hotel; peça a permissão de leitura dos dados do hotel." e nada vai à rede (gravar sem elas apagaria os preços de criança).
- Dinheiro em `BigDecimal`/`Money`, nunca `Double`. Entrada em pt-BR (vírgula decimal, milhar com ponto) vira decimal com ponto e 2 casas; percentual até 4 casas. Recusa local, no campo, sem o valor digitado na mensagem: preço negativo, acima de 1.000.000,00 ou com 3 casas; `oneAdult` vazio; percentual fora de 0 a 100 na multa e no depósito; horas fora de 0 a 8760; diárias e dias fora de 0 a 365; estadia fora de 1 a 365; antecedência fora de 0 a 730; mínimo maior que o máximo no mesmo pedido; período com fim antes do início ou mais de 366 dias; nenhum tipo de UH nos preços; nenhum dia da semana sem "Todos os dias"; restrição sem nada a mudar; o mesmo campo em "definir" e "retirar".
- A grade exibe os valores em BRL (`R$ 1.234,56`, pelo formatador do `design`), pagina por mês e tipo de UH (uma leitura `GET` do mês do tipo escolhido) e marca: data sem preço, "sem preço pela derivação" (`unpricedByDerivation`) e faixas obsoletas (`obsoleteChildren`, "não valem"). Num plano derivado (`derived` ou com derivação), a grade é só leitura, com o aviso "Plano derivado: os preços vêm do plano base." e sem ações de gravação.
- Aprovação: gravar e retirar preços passam pelo `ApprovalCoordinator`; `APPROVAL_REQUIRED` abre o diálogo do M1 e a repetição leva o mesmo corpo; cancelar o diálogo não envia nada e mantém o formulário.
- Um envio por vez: um clique, uma requisição; botões desligados em voo; a retirada em massa pede confirmação. Depois do sucesso, a mensagem em pt-BR resume o resultado (criados, alterados, retirados; "N planos derivados mudaram junto" quando `derivedRatePlanIds` não é vazio) e a grade do mês é relida.
- Recusa do servidor (`400` com `errors[]`, `409`, `422`): a mensagem do catálogo do `core`; `errors[]` e os `409` de nome marcam o campo; o formulário mantém o que foi digitado. `412` nas políticas: mensagem de `ApiError.PreconditionFailed` e "Recarregar", sem regravação automática.
- Exclusão: nada é apagado; políticas só desativam e reativam (com confirmação). Política inativa não é oferecida para escolha nova no plano; a já atribuída aparece marcada e é reenviada (como na E02).
- Segredos: nenhum nesta etapa; nada de corpo de requisição em log.
- Fora de escopo: distribuição para OTAs; **pacotes** (cadastro e a escolha no plano) ficam como resíduo desta etapa (ver "Resíduo"); o preço congelado das reservas é do servidor.
- Nenhuma dependência nova. Verificação rápida: `timeout 1200 ./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`; `:demo-seed:compileKotlin :demo-seed:ktlintCheck :demo-seed:detekt` se um tipo público do `core` que o seed usa mudar); doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- UI e docs em pt-BR; código e identificadores em inglês. O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.

## Resíduo

- **Pacotes** (`/api/v1/packages` e a edição de `packageIds` no plano): ficam fora deste plano. O pacote exige um código de lançamento de consumo (`transactionCodeId`, `CHARGE`, ativo), cujo cadastro é da E07 (pendente no recorte), e o plano funciona sem pacote (o `mealPlan` cobre o regime). O plano continua reenviando o `packageIds` lido (ADR 0016). Vai ao handoff como resíduo e a "Decisões para o usuário".

## Review Focus

1. Gravar preços com faixas de criança: as faixas atuais vão todas no `children` (vazias = sem preço, avisado), e sem leitura das faixas nada é enviado (teste na Task 2).
2. Preço com vírgula, milhar, negativo, `1.000.000,01` e 3 casas: decimal enviado exato ou recusa local no campo (teste na Task 2).
3. "Todos os dias" × nenhum dia marcado, e "Geral do plano" × nenhum tipo marcado: o primeiro manda lista vazia por escolha, o segundo é recusado (testes nas Tasks 2 e 3).
4. Repetição aprovada da gravação de preço leva o mesmo corpo, cancelar não envia, e duplo clique manda uma requisição (teste na Task 2).
5. Política de cancelamento ao trocar o tipo de multa: só o campo do tipo vai com valor, os outros `null` explícitos (teste na Task 1).

## Revisão de arquitetura

**Dispensada** pelo critério do orquestrador (passo 2). Conferido: a etapa não cria nem contraria ADR ou decisão do design (as fachadas novas seguem o ADR 0008 e o padrão da `RateRegistryFacade`; ADR 0013, 0014 e 0016 aplicados como estão); não quebra contrato público (o front só consome o contrato fixado, sem formato persistido próprio); não tem migração própria; não muda fronteira de módulo (`core` continua a única porta do `sdk`, a feature fica em `app/.../management/`); não traz peça nova de runtime nem dependência. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

---

### Task 1: Políticas de cancelamento e de garantia

**Objetivo:** abas "Cancelamento" e "Garantia" em "Gestão → Tarifas", com listar (ativos e inativos), criar, editar com `If-Match`, desativar e reativar; a política criada aparece como opção ao criar um plano.

**Critérios de aceite:**
- Uma política de cancelamento criada pelo app aparece como opção ao criar um plano → `RateCatalogStateTest.cancellationPolicyCreatedHereIsOfferedWhenCreatingAPlan` (o `RatePlansState` relê as listas de escolha ao abrir "Novo plano" e ao editar; o teste cria a política pelo `CancellationPoliciesState` sobre a mesma porta falsa e confere a opção no formulário do plano).
- Só o campo do tipo de multa vai com valor (os outros `null`) → `RateCatalogFacadeTest.cancellationRequestCarriesOnlyThePenaltyOfTheChosenType` (os três tipos) e `guaranteeRequestCarriesDepositFieldsOnlyForDeposit`.
- `412` oferece "Recarregar" sem regravar; `409` de nome marca `name`; garantia com `type` desconhecido não é regravada → `CancellationPoliciesStateTest` e `GuaranteePoliciesStateTest` (`preconditionFailedOffersReloadAndDoesNotRewrite`, `duplicateNameMarksTheNameField`, `unknownGuaranteeTypeRefusesToSaveWithoutNetwork`).
- Validação local (percentual 0 a 100 com até 4 casas, horas 0 a 8760, diárias e dias 0 a 365, valor 0,00 a 1.000.000,00) → `CancellationPoliciesStateTest.invalidNumbersAreRefusedInTheFieldWithoutNetwork`.
- Sem `rates.plans.manage`, as abas ficam só leitura → `ManagementAreaTest` (perfil só leitura).
- Verificação: `timeout 1200 ./gradlew :core:test --tests '*RateCatalogFacade*' :core:ktlintCheck :core:detekt :app:test --tests '*CancellationPolicies*' --tests '*GuaranteePolicies*' --tests '*RateCatalogState*' --tests '*RatePlans*' --tests '*ManagementArea*' :app:ktlintCheck :app:detekt`.

**Áreas tocadas:** `core/.../facade/` (nova `RateCatalogFacade.kt`, ligação em `Facades.kt`), `app/.../management/` (nova porta `RateCatalogSource.kt`, `CancellationPolicies{State,Screen}.kt`, `GuaranteePolicies{State,Screen}.kt`, `RatesSection.kt`, `RateRegistryText.kt`, `RatePlansState.kt`), `app/.../session/ServerConnection.kt`; testes em `core/src/test/.../facade/` e `app/src/test/.../management/`.

**Tamanho:** ~50 min, 11 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces:**
- Produz, no `core`: `data class CancellationPolicyInput(val name: String, val deadlineHours: Int, val penaltyType: CancellationPenaltyType, val penaltyPercent: BigDecimal?, val penaltyNights: Int?, val penaltyAmount: BigDecimal?)`; `data class GuaranteePolicyInput(val name: String, val type: GuaranteeType, val depositPercent: BigDecimal?, val dueDaysBefore: Int?)` (os enums são os do `sdk` do request ou espelhos no `core`, à escolha do desenvolvedor, desde que o `app` não importe o `sdk` além do que já importa); `class RateCatalogFacade` com `cancellationPolicy(id): RegistryVersion<CancellationPolicyResponse>`, `createCancellationPolicy(input)`, `updateCancellationPolicy(id, etag, input)`, `deactivateCancellationPolicy(id)`, `reactivateCancellationPolicy(id)` e os mesmos cinco para `GuaranteePolicy`. As listas continuam na `RateRegistryFacade`.
- Produz, no `app`: `interface RateCatalogSource` com esses métodos e as listas `cancellationPolicies()`/`guaranteePolicies()`; `RatePlansState` relê as listas de escolha em `startCreate()` e em `edit()`.

### Task 2: Grade de preços e gravação e retirada em massa

**Objetivo:** aba "Preços": escolher o plano, o tipo de UH e o mês e ver a grade das datas em BRL; gravar e retirar preços em massa por tipos de UH × período ou temporada × dias da semana, com aprovação quando o servidor pede.

**Critérios de aceite:**
- Atualizar em massa os preços de um período muda a cotação desse período → `RatePricingFacadeTest.bulkUpdateSendsTheSelectionAndValuesExactly` (corpo enviado: tipos, `from`/`to` com `seasonId` nulo ou o inverso, `weekdays`, `prices` com o decimal exato e as faixas) e `PriceGridStateTest.afterBulkUpdateTheMonthIsReadAgainFromTheServer`; a cotação já mostra o total que o servidor devolve (`QuoteStateTest`, sem mudança).
- A grade mostra os valores em BRL, e uma entrada inválida é recusada no campo → `PriceGridStateTest.gridShowsBrlValuesAndMarksUnpricedAndObsoleteBands` e `PriceBulkStateTest.invalidMoneyIsRefusedInTheFieldWithoutNetwork` (negativo, `1.000.000,01`, `12,345`, texto; `1.234,5` vira `1234.50`).
- Faixas de criança → `PriceBulkStateTest.everyCurrentChildBandIsSentAndEmptyBandsAreWarned`, `singleBandFromZeroToChildMaxAgeWhenHotelHasNoBands` e `withoutReadingChildBandsSavingIsRefusedLocally`.
- Dias da semana → `PriceBulkStateTest.allDaysChoiceSendsEmptyWeekdaysAndNoDayMarkedIsRefused`.
- Aprovação e envio único → `PriceBulkStateTest.approvalRequiredRetriesWithTheSameBody`, `cancellingApprovalSendsNothing`, `doubleClickSendsOneRequest`; retirada com confirmação → `bulkRemoveAsksConfirmationAndSendsTheSelection`.
- Plano derivado é só leitura → `PriceGridStateTest.derivedPlanShowsNoticeAndNoWriteActions`; sem `rates.prices.manage`, sem ações de gravação → `PriceGridStateTest.withoutPricesManageTheGridIsReadOnly`.
- Verificação: `timeout 1200 ./gradlew :core:test --tests '*RatePricingFacade*' :core:ktlintCheck :core:detekt :app:test --tests '*PriceGrid*' --tests '*PriceBulk*' --tests '*Quote*' --tests '*ManagementArea*' :app:ktlintCheck :app:detekt`.

**Áreas tocadas:** `core/.../facade/` (nova `RatePricingFacade.kt`, ligação), `app/.../management/` (nova porta `RatePricingSource.kt`, `PriceGrid{State,Screen}.kt`, `PriceBulk{State,Dialog}.kt`, `RateSelection.kt` com o modelo de seleção compartilhado, `RatesSection.kt`, `RateRegistryText.kt`), `app/.../session/ServerConnection.kt`; testes.

**Tamanho:** ~60 min, 11 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces:**
- Produz, no `core`: `data class RateSelectionInput(val roomTypeIds: List<String>, val period: RatePeriod, val weekdays: List<DayOfWeek>)` com `sealed interface RatePeriod { data class Dates(val from: LocalDate, val to: LocalDate); data class Season(val seasonId: String) }` (lista vazia de `weekdays` = todos, só por escolha da tela); `data class PriceValuesInput(val oneAdult: BigDecimal, val twoAdults: BigDecimal?, val extraAdult: BigDecimal?, val children: List<ChildPriceInput>)` e `data class ChildPriceInput(val minAge: Int, val maxAge: Int, val amount: BigDecimal?)`; `class RatePricingFacade` com `prices(ratePlanId, from, to, roomTypeId): RatePricesResponse`, `updatePrices(ratePlanId, selection, values): ApprovableAction<RatePriceChangeResponse>`, `removePrices(ratePlanId, selection): ApprovableAction<RatePriceChangeResponse>`.
- Produz, no `app`: `interface RatePricingSource` com esses métodos e `childAgeBands(): List<ChildAgeBand>` (de `HotelSettingsFacade.policies()`, faixa única de 0 a `childMaxAge` se vazia; lança `ApiError` se não ler); `RateSelectionState` (tipos de UH do plano, período ou temporada ativa, dias da semana com a opção "Todos os dias") reaproveitado pela Task 3.

### Task 3: Restrições em massa, abertura da Gestão e roteiro

**Objetivo:** aba "Restrições": ver por mês as restrições gravadas (geral do plano e, por tipo, a do tipo e a efetiva) e gravar em massa, campo a campo, com "manter", "definir" ou "retirar"; `rates.restrictions.manage` abre a "Gestão"; o roteiro de inauguração aponta as telas da E03.

**Critérios de aceite:**
- Gravação campo a campo → `RatePricingFacadeTest.restrictionUpdateSendsSetAndClearExplicitly` (`set` só com os campos "definir", `clear` com os "retirar", `roomTypeIds` vazio só com "Geral do plano") e `RestrictionBulkStateTest.generalChoiceSendsEmptyTypesAndNoTypeMarkedIsRefused`.
- Validação local → `RestrictionBulkStateTest.invalidValuesAreRefusedWithoutNetwork` (estadia 0 e 366, antecedência 731, mínimo maior que o máximo, nada a mudar, mesmo campo em definir e retirar).
- Leitura → `RestrictionGridStateTest.monthShowsGeneralTypeAndEffectiveWithInheritedFieldsMarked`.
- Permissão → `AreasTest.restrictionsManageOpensManagement`, `AreasAtaqueTest.readPermissionsNeverOpenManagement` continua verde e `RestrictionGridStateTest.withoutRestrictionsManageTheGridIsReadOnly`.
- Roteiro → `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde, com a linha de preços e políticas apontando "Gestão → Tarifas (Cancelamento, Garantia, Preços e Restrições)".
- Verificação: `timeout 1200 ./gradlew :core:test --tests '*RatePricingFacade*' :core:ktlintCheck :core:detekt :app:test --tests '*Restriction*' --tests '*Areas*' --tests '*ManagementArea*' :app:ktlintCheck :app:detekt` e `bash tests/run.sh tests/test_roteiro_inauguracao.sh`.

**Áreas tocadas:** `core/.../facade/RatePricingFacade.kt`, `app/.../management/` (`RestrictionGrid{State,Screen}.kt`, `RestrictionBulk{State,Dialog}.kt`, `RatePricingSource.kt`, `RatesSection.kt`, `RateRegistryText.kt`), `app/.../shell/Areas.kt`, `docs/demo/roteiro-inauguracao.md`, `tests/test_roteiro_inauguracao.sh`; testes.

**Tamanho:** ~50 min, 10 arquivos de produção.

**Depende de:** Task 2 (`RatePricingFacade`, `RatePricingSource`, `RateSelectionInput` e `RateSelectionState`).

**Interfaces:**
- Consome da Task 2: `RateSelectionInput`, `RatePeriod`, `RateSelectionState`, `RatePricingFacade`, `RatePricingSource`.
- Produz, no `core`: `data class RestrictionChangeInput(val set: RestrictionValues, val clear: Set<RestrictionField>)` (`RestrictionValues` com os 7 campos anuláveis; `RestrictionField` com os 7 valores do contrato); `RatePricingFacade.restrictions(ratePlanId, from, to, roomTypeId): RestrictionsResponse` e `updateRestrictions(ratePlanId, selection, change): RestrictionChangeResponse` (sem aprovação no contrato).
