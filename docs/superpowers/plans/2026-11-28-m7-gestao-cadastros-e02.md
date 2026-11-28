# M7 E02 — Temporadas, planos e derivação — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o gerente cadastra, edita, desativa e reativa pelo app, na área "Gestão", seção "Tarifas", as temporadas e os planos tarifários, e define ou retira a derivação de um plano (percentual ou valor sobre um plano base), com `If-Match`, o `412` tratado e a aprovação de superior quando o servidor a pede.

**Architecture:** uma fachada nova no `core`, `RateRegistryFacade`, é a única porta para `/seasons`, `/rate-plans` (sem preços nem restrições, que são da E03), a derivação e a leitura das listas de políticas e pacotes que o plano escolhe. No `app`, a "Gestão" ganha a seção "Tarifas" com duas abas (Temporadas e Planos), sobre a base `RegistryListState`/`RegistryListScreen` da E01, que passa a receber a permissão de escrita em vez de fixar `rooms.registry.manage`. A derivação é uma ação da aba Planos, pelo `ApprovalCoordinator` do M1 (`APPROVAL_REQUIRED` abre o diálogo). A cotação (M3) não muda: o valor do plano derivado é calculado pelo servidor na leitura.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), Ktor (engine `Java`), SDK gerado (`sdk`), JUnit 5, Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E02 — Temporadas, planos e derivação" (cópia em `etapa.md` do workspace), com as "Restrições e invariantes" do roadmap; design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7; ADR 0008 (fronteira `core`/`sdk`), ADR 0013 (fonte única de permissões), ADR 0014 (campos com padrão sempre explícitos) e ADR 0016 (alteração reenvia o valor lido). Contrato: `api/openapi.yaml`, operações `listSeasons`/`createSeason`/`getSeason`/`updateSeason`/`deactivateSeason`/`reactivateSeason`, `listRatePlans`/`createRatePlan`/`getRatePlan`/`updateRatePlan`/`deactivateRatePlan`/`reactivateRatePlan`, `setRatePlanDerivation`/`removeRatePlanDerivation` e as listas `/cancellation-policies`, `/guarantee-policies` e `/packages`; schemas `SeasonRequest`/`SeasonResponse`, `RatePlanCreateRequest`/`RatePlanUpdateRequest`/`RatePlanResponse`, `RatePlanDerivationRequest`/`RatePlanDerivationDto`.

**Riscos:** autenticação ou autorização (a seção "Tarifas" por `rates.plans.read`, temporadas e derivação com `rates.prices.manage`, planos com `rates.plans.manage`, a derivação de plano publicado como ação sensível com aprovação, e a abertura da "Gestão" com `rates.prices.manage`); concorrência (duas edições do mesmo plano ou temporada e a derivação, todas com `If-Match`; duplo clique em "Criar", sem `Idempotency-Key` no contrato); cálculo de valor monetário (o valor e o percentual da derivação digitados em pt-BR viram o decimal do contrato, com sinal para desconto).

## Fatos do código, conferidos em 2026-11-28

- `RatesFacade` (`core/.../facade/RatesFacade.kt`) só tem `ratePlan(id)`, usada pela leitura das reservas. `RoomRegistryFacade` (E01) é o modelo: `RegistryVersion<T>` (valor com `ETag`), `readAll` com `CursorPager` (página de 200), `versionOf` (sem `ETag` → `ApiError.IncompatibleResponse`), `id` não UUID lança `IllegalArgumentException` antes da rede.
- Aprovação: `ApprovableAction<T>` e `ApiExecutor.approvableWithoutKey` em `core/.../facade/Approval.kt` (a derivação não tem `Idempotency-Key`; o token vai só no `X-Approval-Token`), usado como em `FoliosFacade.reopenFolio` e `GuestRightsFacade`. No `app`, `ApprovalCoordinator.run(action)` e `LocalApprovalCoordinator` (`app/.../approval/`), como em `ReservationReactivateDialog.kt`.
- Permissões do contrato: listar e ler temporadas, planos, políticas e pacotes exigem `rates.plans.read`; criar, alterar, desativar e reativar temporada, `rates.prices.manage`; os mesmos do plano, `rates.plans.manage`; definir e retirar a derivação, `rates.prices.manage`, e num plano publicado (ativo ou base de um ativo) é ação sensível (`rates.prices.override`, `403 APPROVAL_REQUIRED`). Os `PUT` e a derivação pedem `If-Match` (ausente: 428; diferente: 412). Nenhum `POST` de cadastro tem `Idempotency-Key`. `updateRatePlan` não tem aprovação no contrato.
- `RatePlanCreateRequest` exige `code` (até 20, letras, dígitos, `_`, `-`), `name` (até 80), `category` (`NORMAL`, `COURTESY`, `HOUSE_USE`, fixa depois da criação), `channels` (ao menos um), `mealPlan`, `roomTypeIds` (ao menos um, até 50), `cancellationPolicyId` e `guaranteePolicyId`; `description` (até 1000) e `packageIds` (até 20) opcionais. `RatePlanUpdateRequest` troca tudo menos a categoria e exige `packageIds`. Na resposta, `channels` e `mealPlan` são enums extensíveis; no request são fechados.
- `SeasonRequest`: `name` (até 80), `startsOn`, `endsOn` (até 366 dias; fim antes do início ou mais de 366: `400 SEASON_INVALID`, campo `endsOn`). Nome repetido sem diferenciar maiúsculas, inclusive de desativada: `409 SEASON_NAME_ALREADY_IN_USE`.
- `RatePlanDerivationRequest`: `basePlanId`, `type` (`PERCENT` com `percent`, acima de -100, até 4 casas, padrão `^-?\d{1,3}(\.\d{1,4})?$`; ou `AMOUNT` com `amount`, de -1.000.000,00 a 1.000.000,00, até 2 casas, padrão `^-?\d+(\.\d{1,2})?$`, e `perPerson`). Recusas: `UNKNOWN_RATE_PLAN`, `RATE_PLAN_DERIVATION_CYCLE`, `RATE_PLAN_DERIVATION_TOO_DEEP`, `RATE_PLAN_HAS_PRICES`, `RATE_PLAN_DERIVATION_INVALID`.
- Todas as recusas de temporada, plano e derivação, inclusive as de política e pacote (`UNKNOWN_*`, `*_INACTIVE`), já estão no `ErrorCatalog` do `core` em pt-BR.
- Cadastro de políticas e pacotes é da E03. Na E02 o plano só os escolhe por leitura; num hotel sem política, o plano não pode ser criado (o formulário diz por quê).
- `Area.MANAGEMENT` (`app/.../shell/Areas.kt`) abre com `iam.users.manage`, `iam.roles.manage`, `hotel.settings.manage`, `rates.plans.manage`, `rooms.registry.manage`; `AreasAtaqueTest.readPermissionsNeverOpenManagement` fixa que leitura não abre a "Gestão". `ManagementArea.kt` tem `ManagementSection` (HOTEL, ROOMS); `RegistryListState` fixa `canManage = ROOMS_REGISTRY_MANAGE in permissions`.
- Valor monetário: `design/.../input/MoneyInput.kt` (`MoneyInput.parse`, `format`) existe; o desenvolvedor confere se aceita sinal negativo antes de reaproveitá-lo para a derivação.
- A cotação (M3, `QuoteState`, `QuotePanelTest`) mostra os planos que `quoteStay` devolve, sem lista local de planos.
- `docs/demo/roteiro-inauguracao.md` linha 57: "| Temporadas e planos | tela da etapa E02 do recorte (quando concluída) ou carga inicial (E17) |", e `tests/test_roteiro_inauguracao.sh:60` percorre `E02 E03 E05 E07` com o texto antigo.
- O `zeny-front` está de pé só na rede do Docker (8080/tcp, sem a 8088 publicada, como na E01 e na E06): a inspeção ao vivo não é possível sem recriar o ambiente de outra sessão.

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru na tela (categoria, canal e regime por rótulo em pt-BR; valor desconhecido de canal ou regime na leitura mostrado como "Outro (<valor>)"); `ETag` e `If-Match` com `412` tratado; permissões efetivas da sessão (ADR 0013), com o servidor decidindo e o `403` tratado.
- Valor desconhecido: como o request fecha `channels` e `mealPlan`, um plano lido com canal ou regime fora do contrato não é regravado: o formulário de edição mostra o valor e recusa salvar com a mensagem em pt-BR "Este plano tem um valor que esta versão do app não conhece; atualize o app para editá-lo.", sem ir à rede. Nada é descartado em silêncio.
- Permissões: `Area.MANAGEMENT` ganha `rates.prices.manage` (continua só com permissões de gestão). A seção "Tarifas" aparece com `rates.plans.read`. Aba Temporadas: escrita com `rates.prices.manage`. Aba Planos: escrita com `rates.plans.manage`; a ação "Derivação" com `rates.prices.manage`. Sem a permissão, a aba fica só leitura, sem botões de escrita. O front não decide o que é "plano publicado": quem decide a aprovação é o servidor.
- Alteração por substituição (ADR 0016 e ADR 0014): o `PUT` manda todo campo do DTO, com o valor lido da mesma versão para o que a tela não edita (`packageIds`, enquanto pacotes são da E03); `description` apagada vai `null` explícito, nunca `""`; listas sempre explícitas.
- Edição: abrir a edição lê `GET /{id}` para ter o `ETag`; salvar manda `If-Match` com ele e a resposta vira a nova versão. A derivação usa o `ETag` da mesma leitura do plano e devolve o plano novo. `412`: a mensagem de `ApiError.PreconditionFailed` e "Recarregar", que relê e descarta a edição; nenhuma regravação automática.
- Aprovação: a derivação (definir e retirar) passa pelo `ApprovalCoordinator`; `APPROVAL_REQUIRED` abre o diálogo do M1, e a repetição aprovada leva o mesmo `If-Match`. Cancelar o diálogo não muda nada e mantém o formulário.
- Criar: um envio por vez (um clique, uma requisição); depois do sucesso, a lista é relida.
- Recusa do servidor (`400` com `errors[]`, `409`, `422`): a mensagem do catálogo de erros do `core`; `409 SEASON_NAME_ALREADY_IN_USE` marca `name`, `409 RATE_PLAN_CODE_ALREADY_IN_USE` marca `code`, e `errors[]` marca o campo citado; o formulário mantém o que foi digitado.
- Validação local antes da rede, sem o valor digitado na mensagem: código do plano `[A-Za-z0-9_-]{1,20}`; nome até 80; descrição até 1000; ao menos um canal e um tipo de UH; política de cancelamento e de garantia escolhidas; temporada com início e fim, fim não antes do início e período de até 366 dias; percentual maior que -100 com até 4 casas; valor entre -1.000.000,00 e 1.000.000,00 com até 2 casas. Datas e valores digitados em pt-BR (`dd/mm/aaaa`, vírgula decimal) viram ISO e decimal com ponto.
- Listas: ativos e inativos, com o estado visível e o filtro "Mostrar inativos" desligado por padrão; desativar e reativar pedem confirmação e releem a lista; tipo de UH, política e pacote inativos não são oferecidos para escolha nova, mas os já atribuídos aparecem marcados como inativos e são reenviados. O plano base da derivação não pode ser o próprio plano (o resto, ciclo e profundidade, é do servidor).
- Exclusão: nada é apagado; só desativar e reativar.
- Segredos: nenhum nesta etapa; nada de corpo de requisição em log.
- Fora de escopo: grade de preços, restrições, pacotes e políticas (E03); o preço congelado das reservas é do servidor.
- Nenhuma dependência nova. Verificação rápida: `timeout 1200 ./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`, e `:demo-seed:compileKotlin :demo-seed:ktlintCheck :demo-seed:detekt` se um tipo público do `core` que o seed usa mudar); doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- UI e docs em pt-BR; código e identificadores em inglês. O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.

## Review Focus

1. Plano lido com canal ou regime fora do contrato: a edição recusa salvar com a mensagem, sem descartar o valor (teste na Task 2).
2. Percentual e valor da derivação com vírgula, sinal negativo e limite (`-100`, `-1.000.000,00`, `1.000.000,01`, três casas no valor): o decimal enviado é exato ou a recusa é local (teste na Task 3).
3. Temporada com período de 366 e 367 dias, e com fim igual ao início (teste na Task 1).
4. Repetição aprovada da derivação leva o mesmo `If-Match` da leitura, e cancelar o diálogo não envia nada (teste na Task 3).
5. Hotel sem política de cancelamento ou de garantia ativa: o formulário do plano diz o que falta e não envia (teste na Task 2).

## Revisão de arquitetura

**Dispensada** pelo critério do orquestrador (passo 2). Conferido: a etapa não cria nem contraria ADR ou decisão do design (a fachada nova segue o ADR 0008 e o padrão da `RoomRegistryFacade` da E01; ADR 0013, 0014 e 0016 aplicados como estão); não quebra contrato público (o front só consome o contrato fixado, sem formato persistido próprio); não tem migração; não muda fronteira de módulo (`core` continua a única porta do `sdk`, a feature fica em `app/.../management/`); não traz peça nova de runtime nem dependência. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

---

### Task 1: Fachada das tarifas, seção "Tarifas" e aba Temporadas

**Objetivo:** a fachada `RateRegistryFacade` no `core` cobre todo o escopo da etapa; a "Gestão" ganha a seção "Tarifas", e a aba Temporadas lista, cria, edita, desativa e reativa temporadas.

**Critérios de aceite:**
- A fachada lista temporadas e planos inteiros (ativos e inativos), lê com `ETag`, cria, altera com `If-Match`, desativa e reativa; define e retira a derivação como `ApprovableAction`; lista políticas de cancelamento, de garantia e pacotes. Conferido por `RateRegistryFacadeTest` (motor fake do Ktor, como o da `RoomRegistryFacade`), incluindo `If-Match` no `PUT` e na derivação, `null` explícito da descrição e `packageIds` sempre presente.
- `RegistryListState` recebe a permissão de escrita no construtor; as abas da E01 passam `rooms.registry.manage` e seguem verdes (`RoomRegistry*StateTest`, `RoomRegistryAtaqueTest`).
- `Area.MANAGEMENT` abre com `rates.prices.manage`; `rates.plans.read` sozinha não abre (`AreasTest`, `AreasAtaqueTest.readPermissionsNeverOpenManagement`).
- A seção "Tarifas" aparece com `rates.plans.read` e não aparece sem ela (`ManagementAreaTest`).
- Aba Temporadas: criar envia nome, início e fim em ISO e relê; `409 SEASON_NAME_ALREADY_IN_USE` marca o nome; `SEASON_INVALID` marca o fim; `412` com "Recarregar"; período de 366 dias passa, 367 é recusado localmente, fim igual ao início passa, fim antes do início é recusado localmente; sem `rates.prices.manage`, só leitura. Conferido por `SeasonsStateTest`.

**Áreas tocadas:** `core/.../facade/` (nova `RateRegistryFacade.kt`, montagem em `ZenyCore.kt`), `core/src/test/.../facade/`, `app/.../shell/Areas.kt`, `app/.../management/` (`RegistryListState.kt`, as abas da E01 que a constroem, `ManagementArea.kt`, novos `RatesSection.kt`, `RateRegistrySource.kt`, `SeasonsState.kt`, `SeasonsScreen.kt`, `RateRegistryText.kt`), montagem do source em `app/.../session/ServerConnection.kt`, testes em `app/src/test/.../management/` e `app/src/test/.../shell/`.

**Tamanho:** ~55 min, ~11 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces:**
- Produces (`core`, pacote `com.zeny.desktop.core.facade`):
  - `data class SeasonInput(val name: String, val startsOn: LocalDate, val endsOn: LocalDate)` (`kotlinx.datetime.LocalDate`, ou o tipo de data que o SDK gerado usa).
  - `data class RatePlanInput(val code: String, val name: String, val description: String?, val category: String, val channels: List<String>, val mealPlan: String, val roomTypeIds: List<String>, val cancellationPolicyId: String, val guaranteePolicyId: String, val packageIds: List<String>)` — `category` é ignorada no `PUT`.
  - `sealed interface DerivationInput { val basePlanId: String; data class Percent(override val basePlanId: String, val percent: String) : DerivationInput; data class Amount(override val basePlanId: String, val amount: String, val perPerson: Boolean) : DerivationInput }` — `percent` e `amount` já no formato decimal do contrato.
  - `class RateRegistryFacade`: `seasons(): List<SeasonResponse>`, `season(id): RegistryVersion<SeasonResponse>`, `createSeason(SeasonInput): RegistryVersion<SeasonResponse>`, `updateSeason(id, etag, SeasonInput): RegistryVersion<SeasonResponse>`, `deactivateSeason(id): SeasonResponse`, `reactivateSeason(id): SeasonResponse`; o mesmo conjunto para `RatePlanResponse` (`ratePlans`, `ratePlan`, `createRatePlan`, `updateRatePlan`, `deactivateRatePlan`, `reactivateRatePlan`); `setDerivation(id: String, etag: String, input: DerivationInput): ApprovableAction<RatePlanResponse>`, `removeDerivation(id: String, etag: String): ApprovableAction<RatePlanResponse>`; `cancellationPolicies()`, `guaranteePolicies()`, `packages()` (listas inteiras). Exposta como `ZenyCore.rateRegistry`. `RatesFacade.ratePlan` continua como está.
- Produces (`app`): `interface RateRegistrySource` espelhando a fachada mais `roomTypes()` (da leitura do cadastro de UHs), com a implementação em `ServerConnection`; `RegistryListState(scope, permissions, managePermission: String, formFields, duplicateFields)`; `ManagementSection.RATES`; `RatesSection(source, sessionId, permissions)` com as abas `SEASONS` e `PLANS` (a Task 2 preenche PLANS); `RateRegistryText` com os textos em pt-BR.

### Task 2: Aba Planos

**Objetivo:** a aba Planos da seção "Tarifas" lista, cria, edita, desativa e reativa planos tarifários, escolhendo tipos de UH, canais, regime, categoria (só na criação) e as políticas.

**Critérios de aceite:**
- Criar envia todos os campos do `RatePlanCreateRequest` (descrição vazia como `null`, `packageIds` vazio) e relê; editar envia o `RatePlanUpdateRequest` com `If-Match`, o `packageIds` lido e a categoria mostrada só para leitura. Conferido por `RatePlansStateTest.createSendsEveryFieldAndReloads` e `updateResendsReadPackagesWithIfMatch`.
- `409 RATE_PLAN_CODE_ALREADY_IN_USE` marca o código; `errors[]` com `roomTypeIds` marca os tipos; `412` com "Recarregar" (`RatePlansStateTest`).
- Plano lido com canal ou regime fora do contrato: o formulário mostra "Outro (<valor>)" e recusa salvar com a mensagem das Global Constraints, sem chamada (`RatePlansStateTest.unknownChannelOrMealPlanBlocksSaveWithoutCalling`).
- Sem política de cancelamento ou de garantia ativa, o formulário diz qual falta e não envia (`RatePlansStateTest.noActivePolicyExplainsAndDoesNotSend`); tipo, política e pacote inativos já atribuídos aparecem marcados e são reenviados.
- Sem `rates.plans.manage`, a aba fica só leitura; desativar e reativar pedem confirmação e releem; `422 *_INACTIVE` na reativação mostra a mensagem do catálogo.

**Áreas tocadas:** `app/.../management/` (novos `RatePlansState.kt`, `RatePlansScreen.kt`; `RatesSection.kt`, `RateRegistryText.kt`), testes em `app/src/test/.../management/`.

**Tamanho:** ~45 min, ~4 arquivos de produção.

**Depende de:** Task 1 (`RateRegistrySource`, `RatePlanInput`, `RegistryListState` com `managePermission`, `RatesSection`).

**Interfaces:**
- Consumes: Task 1.
- Produces: `RatePlansState` (sobre `RegistryListState<RatePlanResponse, RatePlanInput>`) com `selected: RegistryVersion<RatePlanResponse>?` acessível para a ação de derivação da Task 3, e a lista de planos ativos para a escolha do base.

### Task 3: Derivação do plano, cotação e roteiro

**Objetivo:** na aba Planos, o gerente define a derivação (percentual ou valor, por pessoa ou por UH, sobre um plano base) ou a retira, com `If-Match` e aprovação; a lista mostra a regra de cada plano derivado; o roteiro de inauguração aponta a tela.

**Critérios de aceite:**
- Definir envia `basePlanId`, `type` e `percent` ou `amount`/`perPerson` em decimal com ponto, com o `If-Match` da leitura, e adota o plano devolvido; retirar pede confirmação e envia `If-Match`. Conferido por `RatePlanDerivationStateTest`.
- Conversão pt-BR: `"12,5"` → `"12.5"`, `"-10"` → `"-10"`, `"-100"` recusado localmente, `"-99,9999"` aceito; valor `"-1.000.000,00"` → `"-1000000.00"` aceito, `"1.000.000,01"` e `"10,123"` recusados localmente; a mensagem não repete o digitado (`RatePlanDerivationStateTest`).
- `APPROVAL_REQUIRED` na derivação abre o diálogo pelo `ApprovalCoordinator`; a repetição aprovada leva o token e o mesmo `If-Match`; cancelar o diálogo não envia nada e mantém o formulário (`RatePlanDerivationStateTest.approvalRequiredRetriesWithTokenAndSameEtag`, `cancellingApprovalSendsNothing`).
- `412` com "Recarregar"; `RATE_PLAN_DERIVATION_CYCLE`, `RATE_PLAN_DERIVATION_TOO_DEEP` e `RATE_PLAN_HAS_PRICES` mostram a mensagem do catálogo; o próprio plano não é oferecido como base; sem `rates.prices.manage`, a ação não aparece.
- A lista mostra, para o plano derivado, a regra em pt-BR (por exemplo "Deriva de BAR: −10%" ou "Deriva de BAR: + R$ 20,00 por pessoa"), sem `code` cru de tipo.
- Cotação: um plano derivado devolvido por `quoteStay` aparece no painel com o valor do servidor, sem lista local de planos (`QuotePanelTest` ou `QuoteStateTest`, caso novo `derivedPlanFromServerIsShownWithServerTotal`).
- `docs/demo/roteiro-inauguracao.md` linha "Temporadas e planos" aponta "Gestão → Tarifas (temporadas e planos; a derivação na aba Planos)", e `tests/test_roteiro_inauguracao.sh` tira o E02 do laço do texto antigo e fixa a linha nova (`bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde).

**Áreas tocadas:** `app/.../management/` (novos `RatePlanDerivationState.kt`, `RatePlanDerivationDialog.kt`; `RatePlansScreen.kt`, `RateRegistryText.kt`), possivelmente `design/.../input/` só se o `MoneyInput` precisar aceitar sinal (com o trio do `design` e do `app`), `docs/demo/roteiro-inauguracao.md`, `tests/test_roteiro_inauguracao.sh`, testes em `app/src/test/.../management/` e `app/src/test/.../reservations/`.

**Tamanho:** ~45 min, ~5 arquivos de produção.

**Depende de:** Task 2 (`RatePlansState.selected`, lista de planos ativos) e Task 1 (`setDerivation`, `removeDerivation`, `DerivationInput`).

**Interfaces:**
- Consumes: Tasks 1 e 2; `ApprovalCoordinator.run(action)` / `LocalApprovalCoordinator`.
- Produces: nada consumido por outra fatia desta etapa.
