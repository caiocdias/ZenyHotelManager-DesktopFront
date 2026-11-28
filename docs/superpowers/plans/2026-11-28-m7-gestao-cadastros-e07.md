# M7 E07 — Financeiro: caixas, códigos, pacotes e roteamento — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** o gerente cadastra pelo app pontos de caixa, códigos de lançamento e pacotes, e cria na conta da reserva a regra de roteamento que manda as diárias para a conta da empresa pagadora; cada cadastro pode ser desativado e reativado.

**Architecture:** três fachadas no `core` (a única porta para o `sdk`): `FinanceRegistryFacade` (caixas e códigos), os pacotes na `RateCatalogFacade` existente e `FolioRoutingFacade` (regras e a abertura da conta da empresa). No `app`, a seção nova "Financeiro" da "Gestão" (abas "Caixas" e "Códigos"), a aba "Pacotes" na seção "Tarifas" com a escolha de pacotes no formulário do plano, e o diálogo "Roteamento" no painel da conta (M4). As telas seguem os padrões já usados nos cadastros da E01 a E05 (`RegistryListState`, `RegistryVersion`, `SaveFailure`, `FieldInput`).

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E07 — Financeiro: caixas, códigos e roteamento" (com o resíduo de pacotes da E03, que o "Recorte de inauguração" põe nesta etapa) e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. O workspace traz a seção da etapa em `etapa.md`.

**Riscos:** concorrência (os três `PUT` com `If-Match` e `412`; a regra de roteamento e a conta nova com `Idempotency-Key` por intenção, sem duplicar no duplo clique ou na repetição depois de resultado desconhecido).

> Não entram em `Riscos:` (ruling do orquestrador): o valor monetário do pacote e o percentual da taxa de serviço são digitados e convertidos pelos parsers já existentes (`MoneyInput` do `design`, o percentual de `CancellationPoliciesState`/`HotelTaxState`); nenhum valor é calculado no front. A autorização é do servidor; o front só mostra o que as permissões efetivas leem e escrevem.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0013, 0014 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (as três fachadas ficam no `core`, as telas no `app`, nada no `sdk`, no `design` ou no `demo-seed`) e não traz peça nova de runtime. O roteamento no painel da conta, e não na "Gestão", segue o contrato: a regra liga duas contas (`sourceFolioId`, `targetFolioId`), não é um cadastro do hotel.

## Global Constraints

- Nada de JSON ou `code` cru na tela; enum desconhecido do servidor é tolerado (rótulo genérico, sem quebrar).
- Uma `Idempotency-Key` por intenção (criar a regra e abrir a conta); a repetição da mesma intenção reusa a chave.
- `ETag` e `If-Match` em toda alteração; `412` tratado com "O cadastro mudou; relido" e o formulário relido.
- Permissões efetivas, com o servidor decidindo; o front nunca decide delegação nem escopo e trata o `403`.
- ADR 0014: `CashPointRequest.blindClose`, `TransactionCodeCreateRequest.serviceChargeApplies` e `PackageRequest.includedInRate` vão sempre explícitos; o `blindClose` nasce `true` (o padrão do servidor) na criação.
- ADR 0016: no `PUT`, todo campo que a tela não edita vai com o valor lido (`fiscalClassification` do código, se a tela não a editar; `packageIds` do plano lido quando a aba não os toca).
- Cadastros são desativados, não apagados.
- Ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- O servidor é só leitura; o commit fixado não muda.
- UI em pt-BR, código e identificadores em inglês.
- Recorte de inauguração: priorize o fluxo do cadastro inicial; relatório, histórico e exportação ficam fora.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest` (o `:app:detekt` não faz a análise com tipos; o gate já caiu nisso na E03 e na E05). Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera.

## Review Focus

1. Código de taxa de serviço: `serviceChargeApplies` só em `CHARGE`; com a taxa própria vazia, `serviceChargeRate` vai `null` (vale a do hotel); taxa fora de 0 a 100 ou com mais de 4 casas é recusada no campo, sem rede. Tipo e grupo de receita não aparecem editáveis na alteração.
2. Pacote: só códigos `CHARGE` ativos são oferecidos; `PER_STAY` só com `ON_ARRIVAL` (a tela força ou recusa antes de enviar); sem `billing.codes.read`, a aba diz por que não lista os códigos em vez de quebrar.
3. Regra de roteamento: "por grupo" e "por códigos" são exclusivos (a tela nunca manda os dois nem nenhum); `endsOn` antes de `startsOn` recusado no campo; `409 ROUTING_RULE_OVERLAP`, `422 ROUTING_RULE_CYCLE`, `409 FOLIO_CLOSED` e `409 ROUTING_TARGET_CLOSED` aparecem em pt-BR e o formulário fica.
4. Duplo clique em "Criar regra" e em "Abrir conta da empresa" manda uma requisição só; o resultado desconhecido repetido reusa a `Idempotency-Key`.
5. O `PUT` do ponto de caixa sem tocar no fechamento cego manda o `blindClose` lido (o omitido voltaria ao cego); o do código manda o `serviceChargeApplies` lido.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: Gestão → Financeiro (pontos de caixa e códigos de lançamento)

**Objetivo:** a seção "Financeiro" da "Gestão", com as abas "Caixas" e "Códigos": lista (ativos e inativos), criar, alterar, desativar e reativar; o código criado aparece no "Lançar" da conta (M4).

**Critérios de aceite:**
- Caixas: criar com nome e fechamento cego (padrão marcado), alterar com `If-Match`, `409 CASH_POINT_NAME_ALREADY_IN_USE` no campo nome, desativar e reativar. Teste: `FinanceRegistryFacadeTest` (`createCashPointSendsBlindCloseExplicitly`, `updateCashPointResendsReadBlindClose`, `updateSendsIfMatch`) e `CashPointsStateTest` (`duplicateNameMarksTheNameField`, `deactivateAndReactivateRefreshTheRow`, `preconditionFailedRereadsTheForm`).
- Códigos: criar com código (até 20, letras, dígitos, `_`, `-`; mostrado em maiúsculas), nome, tipo, grupo de receita, taxa de serviço (só `CHARGE`) e classificação fiscal; alterar só código, nome, taxa e classificação. Teste: `FinanceRegistryFacadeTest` (`createTransactionCodeSendsServiceChargeAppliesExplicitly`, `emptyOwnRateGoesNull`, `updateTransactionCodeSendsOnlyEditableFields`) e `TransactionCodesStateTest` (`serviceChargeOnlyForCharge`, `rateOutsideZeroToHundredOrFiveDecimalsIsRefusedWithoutNetwork`, `kindAndRevenueGroupAreReadOnlyWhenEditing`).
- O código criado aparece como opção ao lançar (critério 1 da etapa): `PostingFormStateTest.codeCreatedInManagementIsOfferedWhenPosting` (o `PostingFormState` relê os códigos ativos a cada abertura; o teste cria o código pela porta do Financeiro numa fonte falsa compartilhada e confere a opção).
- Visibilidade: a seção aparece com `billing.codes.read` ou `billing.cashpoints.manage` (a lista de caixas também aceita `billing.shifts.read`); sem a permissão de escrita da aba, só leitura; `billing.cashpoints.manage` e `billing.codes.manage` abrem a área "Gestão". Teste: `ManagementAreaTest` (seção oferecida por permissão) e `AreasTest`.
- O `roteiro-inauguracao.md`, na linha da E07 em "Cadastros iniciais", aponta "Gestão → Financeiro (Caixas e Códigos)"; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde.
- Verificação da tarefa: trios do `core` (`--tests '*FinanceRegistry*'`) e do `app` (`--tests '*CashPoints*' --tests '*TransactionCodes*' --tests '*ManagementArea*' --tests '*Areas*' --tests '*PostingFormState*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/FinanceRegistryFacade.kt` (novo), `core/.../ZenyCore.kt`; `app/.../management/` (novos: `FinanceSection.kt`, `FinanceRegistrySource.kt`, `CashPointsState.kt`, `CashPointsScreen.kt`, `TransactionCodesState.kt`, `TransactionCodesScreen.kt`, `FinanceText.kt`), `ManagementArea.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; `docs/demo/roteiro-inauguracao.md`; testes correspondentes.

**Tamanho:** ~55 min; 11 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `class FinanceRegistryFacade` (em `ZenyCore.financeRegistry`):
  - `suspend fun cashPoints(): List<CashPointResponse>` (todas as páginas, ativos e inativos, `active = null`);
  - `suspend fun cashPoint(id: String): RegistryVersion<CashPointResponse>`;
  - `suspend fun createCashPoint(input: CashPointInput): RegistryVersion<CashPointResponse>`;
  - `suspend fun updateCashPoint(id: String, etag: String, input: CashPointInput): RegistryVersion<CashPointResponse>`;
  - `suspend fun deactivateCashPoint(id: String): CashPointResponse` e `reactivateCashPoint`;
  - `suspend fun transactionCodes(activeOnly: Boolean = false): List<TransactionCodeResponse>`;
  - `suspend fun transactionCode(id: String)`, `createTransactionCode(input: TransactionCodeCreateInput)`, `updateTransactionCode(id, etag, input: TransactionCodeUpdateInput)`, `deactivateTransactionCode(id)`, `reactivateTransactionCode(id)`, com os mesmos tipos de retorno.
- `data class CashPointInput(val name: String, val blindClose: Boolean)`.
- `data class TransactionCodeCreateInput(val code: String, val name: String, val kind: TransactionCodeKind, val revenueGroup: RevenueGroup, val serviceChargeApplies: Boolean, val serviceChargeRate: BigDecimal?, val fiscalClassification: String?)` e `TransactionCodeUpdateInput(code, name, serviceChargeApplies, serviceChargeRate, fiscalClassification)`; `typealias TransactionCodeKind` e `RevenueGroup` para os enums do request de criação (o `RevenueGroup` também serve à Task 3).
- `interface FinanceRegistrySource` no `app` (as operações acima), `ServerConnection.financeRegistrySource(): FinanceRegistrySource?`.
- `FinanceText.revenueGroup(group): String` e `FinanceText.kind(kind): String` (rótulos pt-BR dos enums, com fallback para valor desconhecido), reaproveitados nas Tasks 2 e 3.

### Task 2: Tarifas → Pacotes e a escolha de pacotes no plano

**Objetivo:** a aba "Pacotes" na seção "Tarifas" (lista, criar, alterar, desativar, reativar) e a escolha dos pacotes no formulário do plano tarifário (o resíduo da E03).

**Critérios de aceite:**
- Pacote: código, nome, preço em BRL (`MoneyInput`), cobrança (`PER_NIGHT`, `PER_STAY`, `PER_PERSON_PER_NIGHT`), ritmo (`DAILY`, `ON_ARRIVAL`), incluso na diária (explícito) e código de lançamento. Teste: `RateCatalogFacadeTest` (`createPackageSendsIncludedInRateExplicitly`, `updatePackageSendsIfMatch`, `priceGoesWithTwoDecimals`) e `PackagesStateTest` (`onlyActiveChargeCodesAreOffered`, `perStayForcesOnArrival`, `invalidMoneyIsRefusedInTheFieldWithoutNetwork`, `packageInUseRefusalShowsInPortuguese` para `422 PACKAGE_IN_USE` na desativação, `withoutCodesReadShowsWhyCodesAreMissing`).
- Plano: o formulário mostra os pacotes ativos para marcar e manda `packageIds` com a escolha; na alteração, o que estava marcado vem marcado, e um pacote lido que ficou inativo continua na lista enquanto marcado (ADR 0016). Teste: `RatePlansStateTest` (`chosenPackagesGoInPackageIds`, `editKeepsReadPackages`).
- A linha "Preços e políticas" do `roteiro-inauguracao.md` passa a citar "Pacotes"; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde.
- Verificação da tarefa: trios do `core` (`--tests '*RateCatalogFacade*'`) e do `app` (`--tests '*Packages*' --tests '*RatePlans*' --tests '*RatesSection*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/RateCatalogFacade.kt`; `app/.../management/` (novos: `PackagesState.kt`, `PackagesScreen.kt`, `PackagesText.kt`), `RateCatalogSource.kt`, `RatesSection.kt`, `RatePlansState.kt`, `RatePlansScreen.kt`, `app/.../session/ServerConnection.kt`; `docs/demo/roteiro-inauguracao.md`; testes correspondentes.

**Tamanho:** ~50 min; 9 arquivos de produção.

**Depende de:** Task 1 (lista os códigos pela `FinanceRegistryFacade.transactionCodes(activeOnly = true)` e usa os rótulos de `FinanceText`).

**Interfaces (produz):**
- Na `RateCatalogFacade`: `package(id): RegistryVersion<PackageResponse>`, `createPackage(input: PackageInput)`, `updatePackage(id, etag, input)`, `deactivatePackage(id): PackageResponse`, `reactivatePackage(id)`; a lista continua em `RateRegistryFacade.packages()`.
- `data class PackageInput(val code: String, val name: String, val price: BigDecimal, val pricing: PackagePricing, val postingRhythm: PackagePostingRhythm, val includedInRate: Boolean, val transactionCodeId: String)`.

### Task 3: Roteamento na conta da reserva

**Objetivo:** no painel da conta de uma reserva (M4), o botão "Roteamento" abre o diálogo com as regras em que esta conta é a origem (destino pelo número da conta, critério, período e situação) e permite criar, alterar, desativar e reativar; o destino é outra conta aberta da mesma reserva ou uma conta nova aberta ali para a empresa pagadora.

**Critérios de aceite:**
- Criar a regra "Diárias → conta da empresa" numa reserva nova (critério 2 da etapa): grupo `ROOM`, início na data operacional, sem fim, destino a conta da empresa. Teste: `FolioRoutingFacadeTest.createRuleSendsSourceTargetGroupAndStartExactly` (o corpo exato e a `Idempotency-Key`) e `RoutingStateTest.dailyRatesToTheCompanyFolioCreatesTheRuleWithRoomGroup`.
- "Abrir conta da empresa": `POST /folios` com dono `RESERVATION` (o id da reserva da conta de origem) e `payerCompanyId` da empresa escolhida, com `Idempotency-Key`; a conta nova vira o destino. Teste: `FolioRoutingFacadeTest.openCompanyFolioSendsReservationOwnerAndPayer` e `RoutingStateTest.openedCompanyFolioBecomesTheTarget`.
- Critério exclusivo e período válido (Review Focus 3): `RoutingFormStateTest` (`groupAndCodesAreExclusive`, `noCriterionIsRefusedWithoutNetwork`, `endBeforeStartIsRefusedInTheField`, `moreThanFiftyCodesIsRefused`).
- Recusas do servidor em pt-BR e o formulário fica: `RoutingFormStateTest.overlapCycleAndClosedFoliosShowThePortugueseMessage` (`409 ROUTING_RULE_OVERLAP`, `422 ROUTING_RULE_CYCLE`, `409 FOLIO_CLOSED`, `409 ROUTING_TARGET_CLOSED`).
- Concorrência (Review Focus 4 e `Riscos:`): `RoutingFormStateTest.doubleClickSendsOneRequest`, `unknownResultRetryReusesTheIdempotencyKey`, `preconditionFailedRereadsTheRule`; a alteração manda `If-Match` e não muda a origem.
- Permissões: o botão aparece com `billing.folios.read` em conta de reserva; criar, alterar, desativar e reativar só com `billing.routing.manage`; "Abrir conta da empresa" só com `billing.folios.manage`; `403` tratado. Teste: `RoutingStateTest.readOnlyWithoutRoutingManage` e `FolioScreenTest` (o botão por permissão).
- O `roteiro-inauguracao.md` ganha o passo de criar a regra das diárias para a conta da empresa numa reserva nova e conferir, depois do fechamento do dia, a diária na conta da empresa (a inspeção ao vivo fica com o usuário); `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde.
- Verificação da tarefa: trios do `core` (`--tests '*FolioRouting*'`) e do `app` (`--tests '*Routing*' --tests '*FolioScreen*' --tests '*FolioState*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/FolioRoutingFacade.kt` (novo), `core/.../ZenyCore.kt`; `app/.../folio/` (novos: `RoutingSource.kt`, `RoutingState.kt`, `RoutingFormState.kt`, `RoutingDialog.kt`, `RoutingText.kt`), `FolioState.kt`, `FolioScreen.kt`, `FolioWiring.kt`, `app/.../session/ServerConnection.kt`; `docs/demo/roteiro-inauguracao.md`; testes correspondentes.

**Tamanho:** ~60 min; 11 arquivos de produção.

**Depende de:** Task 1 (`RevenueGroup`, `FinanceText.revenueGroup` e a lista de códigos ativos pela `FinanceRegistryFacade`).

**Interfaces (produz):**
- `class FolioRoutingFacade` (em `ZenyCore.folioRouting`):
  - `suspend fun rules(sourceFolioId: String): List<RoutingRuleResponse>` (todas as páginas, ativas e inativas);
  - `suspend fun rule(id: String): RegistryVersion<RoutingRuleResponse>`;
  - `suspend fun createRule(input: RoutingRuleInput, intent: Intent): RegistryVersion<RoutingRuleResponse>` (o `Intent` com a `Idempotency-Key`, como em `FoliosFacade.post`);
  - `suspend fun updateRule(id: String, etag: String, input: RoutingRuleInput): RegistryVersion<RoutingRuleResponse>` (sem a origem);
  - `suspend fun deactivateRule(id: String): RoutingRuleResponse` e `reactivateRule`;
  - `suspend fun openCompanyFolio(reservationId: String, payerCompanyId: String, intent: Intent): FolioResponse`.
- A escolha da empresa reaproveita a lista de empresas do diálogo de pagador da conta (`FolioAccountFormState`, M4 E12); a data operacional, a leitura que o painel da conta já usa.
- `data class RoutingRuleInput(val sourceFolioId: String, val targetFolioId: String, val criterion: RoutingCriterion, val startsOn: LocalDate, val endsOn: LocalDate?)` (`LocalDate` = o tipo de data que o SDK gerado usa) com `sealed interface RoutingCriterion { data class Group(val group: RevenueGroup); data class Codes(val ids: List<String>) }`; a fachada recusa `Codes` vazio ou com mais de 50 com `LocalValidationException`, antes da rede.
