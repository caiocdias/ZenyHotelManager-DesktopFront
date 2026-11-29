# M7 E08 — Modelos e rotinas de checklist — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** a governanta cria e edita pelo app o rascunho de um modelo de checklist (seções, itens, tipo de resposta, obrigatoriedade, unidade e opções, inclusive o item de foto exigida), publica o rascunho como versão nova, consulta as versões publicadas e cria as rotinas que geram execuções; modelos e rotinas são desativados e reativados sem apagar nada.

**Architecture:** uma fachada nova no `core` (a única porta para o `sdk`), `ChecklistConfigFacade` em `ZenyCore.checklistConfig`, com os modelos (Task 1), a publicação e as versões (Task 2) e as rotinas (Task 3). No `app`, a seção nova "Checklists" da "Gestão", com as abas "Modelos" (Tasks 1 e 2) e "Rotinas" (Task 3), nos padrões dos cadastros da E01 a E13 (`RegistryListState`, `RegistryVersion`, `SaveFailure`, `FieldInput`, `strictInt`, como em `HousekeepingConfigSection`/`CleaningTypesState`). O editor do rascunho é um modelo puro (`ChecklistDraft`), testável sem Compose. As fachadas existentes `ChecklistsFacade` (execução do M6) e `HousekeepingConfigFacade.housekeepingTemplates()` (E13) não mudam.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E08 — Modelos e rotinas de checklist", e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. O workspace traz a seção da etapa em `etapa.md`. Contrato: `api/openapi.yaml`, `/api/v1/checklist-templates*` (linhas ~2366–2700), `/api/v1/checklist-routines*` (~2170–2365) e os esquemas `CreateChecklistTemplateRequest`, `UpdateChecklistTemplateRequest`, `ChecklistTemplateResponse`, `ChecklistTemplateSummaryResponse`, `ChecklistSectionDto`, `ChecklistItemDto`, `ChoiceOptionDto`, `ItemActionDto`, `ItemConditionDto`, `ApplicabilityRuleDto`, `ChecklistVersionResponse`, `ChecklistVersionSummaryResponse`, `ChecklistRoutineRequest`, `ChecklistRoutineResponse`, `ChecklistSubjectDto`.

**Riscos:** concorrência (os `PUT` do modelo e da rotina e o `publish` com `If-Match` e o `412` tratado com recarga; publica-se o rascunho que se viu; duplo clique em salvar, publicar, desativar e reativar não manda duas requisições).

> Não entram em `Riscos:` (ruling do orquestrador): nenhum valor monetário, nenhuma regra de autorização implementada (o servidor decide; o front só mostra o que as permissões efetivas leem e escrevem), nenhum dado pessoal; os textos digitados vão ao servidor como JSON tipado, sem parsing de entrada externa.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0013, 0014, 0015 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (a fachada fica no `core`, as telas no `app`; nada no `sdk`, no `design` ou no `demo-seed`) e não traz peça nova de runtime.

## Global Constraints

- Nada de JSON, `code`, `key` de item, `value` de opção nem UUID cru na tela; enum desconhecido do servidor é tolerado: mostra "Outro (VALOR)" sem quebrar.
- O editor mostra os contextos e os tipos de item que o contrato aceita (as `entries` dos enums gerados no SDK), sem lista fixa no app; o app só mantém o rótulo pt-BR de cada valor.
- `ETag` e `If-Match` em toda alteração e no `publish`; `412` tratado com "O cadastro mudou; relido" e o formulário relido.
- Permissões efetivas, com o servidor decidindo: modelos com `checklists.templates.read`/`checklists.templates.manage`, rotinas com `checklists.routines.read`/`checklists.routines.manage`; o `403` é tratado.
- ADR 0014: no `CreateChecklistTemplateRequest`, `applicability` vai sempre explícito (lista vazia na criação); no `ChecklistRoutineRequest`, `weekdays` vai sempre explícito (lista vazia na diária) e `location` vai explícito, `null` quando não há local. Em cada item, `actions`, `options` e `required` vão sempre explícitos (listas vazias quando não há); `unit` e `visibleWhen` explícitos, `null` quando vazios — nunca `""`.
- ADR 0016: no `PUT` do modelo, todo campo que a tela não edita vai com o valor lido: a `applicability` inteira, e em cada item que já existia (mesma `key`) as `actions` e o `visibleWhen` lidos. No `PUT` da rotina, o `location` lido volta quando o usuário não mexe nele, mesmo que o local não esteja na lista.
- Fora do editor nesta etapa (ruling do orquestrador; a tela mostra só para leitura): a aplicabilidade, as condições (`visibleWhen`) e as ações dos itens. As ações de estoque e enxoval são do servidor M9 (fora de escopo da etapa); as outras duas ficam como nota para a próxima etapa.
- A `key` do item e o `value` da opção são gerados pelo app a partir do rótulo (minúsculas sem acento, dígitos, `_` e `-`, até 40, únicos no modelo e no item, com sufixo `_2`, `_3`… na colisão) e nunca mudam depois de criados, nem quando o rótulo muda.
- Limites do contrato recusados no campo, sem rede: nome e título da seção até 120, rótulo do item até 200, rótulo da opção até 120, unidade até 20 (só em `QUANTITY` e `NUMBER`), até 30 seções, até 100 itens por seção, de 2 a 50 opções nos itens de escolha (`SINGLE_CHOICE`, `MULTI_CHOICE`); nome da rotina até 120; horário `HH:mm` de 00:00 a 23:59, sem segundos.
- Cadastros são desativados, não apagados.
- Ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- O servidor é só leitura; o commit fixado não muda.
- UI em pt-BR, código e identificadores em inglês.
- O `docs/demo/roteiro-inauguracao.md` descreve a build da tag `inauguracao-2026-12-03` e não muda nesta etapa.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest` (o `:app:detekt` não faz a análise com tipos). Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera.

## Review Focus

1. Edição de modelo existente: uma `key` de item, um `value` de opção, as ações, a condição e a aplicabilidade lidas voltam idênticas no `PUT`, mesmo depois de mudar rótulos e reordenar; item novo ganha `key` única que não colide com as lidas.
2. Remover ou mudar o tipo de um item que uma condição de outro item cita, ou que tem ação lida, é recusado no editor com a mensagem pt-BR (sem rede); se chegar ao servidor, `CHECKLIST_CONDITION_UNKNOWN_ITEM`, `CHECKLIST_CONDITION_FORWARD_REFERENCE`, `CHECKLIST_CONDITION_INCOMPATIBLE` e `CHECKLIST_ACTION_ITEM_TYPE_MISMATCH` aparecem em pt-BR com a seção e o item do `errors[]` ("Seção 2, item 3").
3. Publicar com alterações não salvas no formulário não publica: o botão pede salvar antes; publicar usa o `ETag` do rascunho lido, e `412` relê.
4. Rascunho igual à última versão: `422 CHECKLIST_NOTHING_TO_PUBLISH` em pt-BR; modelo desativado não é editado nem publicado (botões desligados e `422 CHECKLIST_TEMPLATE_INACTIVE` em pt-BR).
5. Rotina semanal sem dia é recusada no campo; ao trocar para diária, `weekdays` vai `[]`; horário `6:00`, `06:00:00` ou `24:00` é recusado no campo; só modelos ativos com versão publicada são oferecidos, mas o modelo lido continua visível na edição mesmo inativo.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: Gestão → Checklists → Modelos (rascunho)

**Objetivo:** a fachada `ChecklistConfigFacade` (parte dos modelos) e a seção "Checklists" da "Gestão" com a aba "Modelos": lista em ordem de nome (ativos e inativos), com contexto, versão publicada e o aviso "alterações não publicadas"; criar (nome, contexto e rascunho) e alterar o rascunho (nome, seções e itens), desativar e reativar.

**Critérios de aceite:**
- Criar um modelo com uma seção e itens de tipos diferentes, inclusive um `PHOTO` obrigatório, o mostra na lista em ordem de nome, sem versão publicada. Teste: `ChecklistConfigFacadeTest.createTemplateSendsAllFieldsExplicitly` (corpo exato com `context`, `name`, `applicability: []`, e cada item com `key`, `label`, `type`, `required`, `options`, `actions: []`, `unit: null`, `visibleWhen: null`) e `ChecklistTemplatesStateTest.createdTemplateAppearsInNameOrderUnpublished`.
- Editor puro: `ChecklistDraftTest.keyIsGeneratedFromLabelAndStaysWhenLabelChanges`, `keyCollisionGetsSuffix` (inclusive contra as `key` lidas), `optionValueIsGeneratedAndUniqueInTheItem`, `moveUpAndDownReorderSectionsAndItems`, `unitOnlyForQuantityAndNumber` (trocar para outro tipo zera a unidade), `choiceNeedsTwoToFiftyOptions`, `limitsAreRefusedWithoutNetwork` (nome/título > 120, rótulo > 200, opção > 120, unidade > 20, 31 seções, 101 itens).
- Review Focus 1 e ADR 0016: `ChecklistConfigFacadeTest.updateResendsReadApplicabilityActionsAndConditions` e `updateSendsIfMatch`; `ChecklistDraftTest.editingKeepsReadKeysOptionValuesActionsAndConditions` (depois de mudar rótulos e reordenar).
- Review Focus 2: `ChecklistDraftTest.removingOrRetypingAnItemCitedByAConditionIsRefused` e `retypingAnItemWithReadActionsIsRefused`; `ChecklistTemplatesStateTest.serverContentRefusalsShowInPortugueseWithSectionAndItem` (o `400` com `errors[]` de campo `sections[1].items[2].…` vira "Seção 2, item 3: <mensagem pt-BR>", para cada código de recusa do conteúdo do contrato).
- Contexto: na criação, os contextos oferecidos são as `entries` do enum do SDK, com rótulo pt-BR; na alteração, o contexto aparece só para leitura (fixo depois de criado). Teste: `ChecklistConfigTextTest.everyContractContextAndItemTypeHasAPortugueseLabel` (percorre as `entries`) e `unknownValueShowsOther`; `ChecklistTemplatesStateTest.contextIsReadOnlyWhenEditing`.
- A aplicabilidade, as condições e as ações lidas aparecem só para leitura, com nomes e não UUID (tipos de UH, áreas e tipos de limpeza pelas leituras de apoio quando o usuário as tem; senão "N tipos de UH"); sem `checklists.templates.manage`, a aba é só leitura. Teste: `ChecklistTemplatesStateTest.readOnlyWithoutManage` e `applicabilityIsSummarizedWithoutRawIds`.
- Desativar e reativar atualizam a linha; modelo inativo abre só para leitura (Review Focus 4, parte do rascunho). Teste: `ChecklistTemplatesStateTest.deactivateAndReactivateRefreshTheRow` e `inactiveTemplateOpensReadOnly`; `422 CHECKLIST_TEMPLATE_INACTIVE` em pt-BR.
- Concorrência (`Riscos:`): `ChecklistTemplatesStateTest.preconditionFailedRereadsTheForm` e `doubleClickSavesOnce`.
- Visibilidade: a seção "Checklists" aparece com `checklists.templates.read` ou `checklists.routines.read` (a aba "Modelos" com o primeiro); `checklists.templates.manage` e `checklists.routines.manage` abrem a área "Gestão". Teste: `ManagementAreaChecklistConfigTest` e `AreasTest`.
- Verificação da tarefa: trios do `core` (`--tests '*ChecklistConfig*'`) e do `app` (`--tests '*ChecklistTemplates*' --tests '*ChecklistDraft*' --tests '*ChecklistConfig*' --tests '*ManagementArea*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/ChecklistConfigFacade.kt` (novo), `core/.../ZenyCore.kt`; `app/.../management/` (novos: `ChecklistConfigSection.kt`, `ChecklistConfigSource.kt`, `ChecklistConfigText.kt`, `ChecklistDraft.kt`, `ChecklistTemplatesState.kt`, `ChecklistTemplatesScreen.kt`, `ChecklistDraftEditor.kt`), `ManagementArea.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; testes correspondentes.

**Tamanho:** ~60 min; 12 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `class ChecklistConfigFacade` (em `ZenyCore.checklistConfig`):
  - `suspend fun templates(): List<ChecklistTemplateSummaryResponse>` (todas as páginas, ativos e inativos: `context = null`, `active = null`);
  - `suspend fun template(id: String): RegistryVersion<ChecklistTemplateResponse>`;
  - `suspend fun createTemplate(input: ChecklistTemplateInput): RegistryVersion<ChecklistTemplateResponse>`;
  - `suspend fun updateTemplate(id: String, etag: String, input: ChecklistTemplateInput): RegistryVersion<ChecklistTemplateResponse>` (o `context` do input é ignorado no `PUT`);
  - `suspend fun deactivateTemplate(id: String): ChecklistTemplateResponse` e `reactivateTemplate`.
- `data class ChecklistTemplateInput(val name: String, val context: ChecklistTemplateResponse.Context, val sections: List<ChecklistSectionDto>, val applicability: List<ApplicabilityRuleDto>)` (os DTOs do SDK; a fachada só os embrulha no request certo).
- `class ChecklistDraft` (puro, no `app`): `fun from(response: ChecklistTemplateResponse): ChecklistDraft`, `fun empty(): ChecklistDraft`, operações de seção/item/opção (adicionar, remover, mover, mudar rótulo, tipo, obrigatório, unidade), `fun validate(): List<DraftProblem>` e `fun toSections(): List<ChecklistSectionDto>`; `DraftProblem(sectionIndex: Int?, itemIndex: Int?, message: String)`.
- `interface ChecklistConfigSource` no `app` (as operações acima, mais `roomTypes()`, `areas()` e `cleaningTypes()` pelas portas já usadas na E01 e na E13, cada uma `null`-tolerante pela permissão), `ServerConnection.checklistConfigSource(): ChecklistConfigSource?`.
- `ChecklistConfigText.context(value: String?)`, `ChecklistConfigText.itemType(value: String?)` (rótulos pt-BR, "Outro (VALOR)" para desconhecido) e `ChecklistConfigText.refusal(code: String): String?` (as recusas das duas abas), reaproveitados nas Tasks 2 e 3.
- `ChecklistConfigSection(source, sessionId, permissions)` com as abas; a Task 3 acrescenta a aba "Rotinas".

### Task 2: Publicação e versões do modelo

**Objetivo:** na aba "Modelos", publicar o rascunho como versão nova e consultar as versões publicadas (lista da mais nova para a mais antiga e o conteúdo congelado de cada uma, só leitura).

**Critérios de aceite:**
- Publicar manda o `If-Match` do rascunho lido e mostra a versão nova; a linha passa a mostrar a versão e sem "alterações não publicadas" (critério 1 da etapa, parte do app). Teste: `ChecklistConfigFacadeTest.publishSendsIfMatchAndReturnsTheVersion` e `ChecklistTemplatesStateTest.publishShowsTheNewVersionAndRereadsTheTemplate`.
- Editar o rascunho depois de publicar não muda a versão publicada (critério 2): `ChecklistVersionsStateTest.versionContentStaysAfterDraftEdit` (a fonte falsa guarda as versões congeladas; depois do `PUT` do rascunho, a versão 1 aberta mostra o conteúdo antigo e a linha mostra "alterações não publicadas") e `ChecklistConfigFacadeTest.versionReadsTheFrozenContent` (`GET …/versions/{number}`).
- Review Focus 3: `ChecklistTemplatesStateTest.publishWithUnsavedChangesAsksToSaveFirst` (nenhuma requisição) e `publishPreconditionFailedRereads`.
- Review Focus 4: `ChecklistTemplatesStateTest.nothingToPublishShowsPortuguese` (`422 CHECKLIST_NOTHING_TO_PUBLISH`) e `inactiveTemplateCannotPublish`.
- Concorrência: `ChecklistTemplatesStateTest.doubleClickPublishesOnce`.
- Versões: lista com número, nome na publicação e data/hora local; o conteúdo da versão mostra seções e itens com o tipo em pt-BR, obrigatoriedade, unidade e opções pelos rótulos. Sem versão publicada, "Nenhuma versão publicada". Teste: `ChecklistVersionsStateTest.listsNewestFirstAndOpensTheContent` e `noPublishedVersionSaysSo`.
- Verificação da tarefa: trios do `core` (`--tests '*ChecklistConfig*'`) e do `app` (`--tests '*ChecklistTemplates*' --tests '*ChecklistVersions*' --tests '*ChecklistConfig*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/ChecklistConfigFacade.kt`; `app/.../management/` (novos: `ChecklistVersionsState.kt`, `ChecklistVersionsDialog.kt`), `ChecklistTemplatesState.kt`, `ChecklistTemplatesScreen.kt`, `ChecklistConfigSource.kt`, `ChecklistConfigText.kt`, `app/.../session/ServerConnection.kt`; testes correspondentes.

**Tamanho:** ~40 min; 7 arquivos de produção.

**Depende de:** Task 1 (`ChecklistConfigFacade`, `ChecklistConfigSource`, `ChecklistTemplatesState`, `ChecklistConfigText`).

**Interfaces (produz):**
- Na `ChecklistConfigFacade`:
  - `suspend fun publishTemplate(id: String, etag: String): ChecklistVersionResponse`;
  - `suspend fun versions(id: String): List<ChecklistVersionSummaryResponse>` (todas as páginas, da mais nova para a mais antiga);
  - `suspend fun version(id: String, number: Int): ChecklistVersionResponse`.

### Task 3: Gestão → Checklists → Rotinas

**Objetivo:** a aba "Rotinas" na seção "Checklists": lista em ordem de nome (ativas e inativas), com modelo, setor, frequência ("Diária" ou "Semanal: seg, qua, sex"), horário e local; criar e alterar (nome, modelo, setor, frequência, dias da semana, horário e local opcional, UH ou área), desativar e reativar.

**Critérios de aceite:**
- Criar uma rotina semanal com um modelo publicado a mostra na lista (critério 1 da etapa, parte da rotina). Teste: `ChecklistConfigFacadeTest.createRoutineSendsAllFieldsExplicitly` (corpo exato com `weekdays`, `location: null` sem local, `location: {type: "rooms.area", id}` com área, `dueAt: "06:00"`) e `ChecklistRoutinesStateTest.createdRoutineAppearsInNameOrder`.
- Review Focus 5: `ChecklistRoutinesStateTest.weeklyWithoutDayIsRefused`, `dailySendsEmptyWeekdays`, `dueAtMustBeHourAndMinute` (`6:00`, `06:00:00`, `24:00`, `12:60` recusados sem rede), `onlyActivePublishedTemplatesAreOffered` e `readTemplateStaysVisibleWhenInactive`.
- Alteração: `PUT` com `If-Match` e todos os campos; o local lido volta quando o usuário não mexe nele (ADR 0016). Teste: `ChecklistConfigFacadeTest.updateRoutineSendsIfMatch` e `ChecklistRoutinesStateTest.editKeepsTheReadLocation` (inclusive local de tipo desconhecido, mostrado como "Outro local").
- Recusas `CHECKLIST_ROUTINE_INVALID`, `UNKNOWN_CHECKLIST_TEMPLATE`, `UNKNOWN_DEPARTMENT` e `422 CHECKLIST_TEMPLATE_INACTIVE` em pt-BR: `ChecklistRoutinesStateTest.serverRefusalsShowInPortuguese`.
- Leituras de apoio: sem `staff.employees.read`, o setor lido aparece pelo identificador curto e o formulário diz por que não lista os setores; sem `rooms.registry.read`, idem para UH e área; sem `checklists.templates.read`, idem para os modelos. Teste: `ChecklistRoutinesStateTest.withoutSupportReadsSaysWhy`.
- Concorrência (`Riscos:`): `ChecklistRoutinesStateTest.preconditionFailedRereadsTheForm` e `doubleClickSavesOnce`; desativar e reativar atualizam a linha (`deactivateAndReactivateRefreshTheRow`).
- Visibilidade: a aba "Rotinas" aparece com `checklists.routines.read`; sem `checklists.routines.manage`, só leitura. Teste: `ManagementAreaChecklistConfigTest` (abas por permissão).
- Verificação da tarefa: trios do `core` (`--tests '*ChecklistConfig*'`) e do `app` (`--tests '*ChecklistRoutines*' --tests '*ChecklistConfig*' --tests '*ManagementArea*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/ChecklistConfigFacade.kt`; `app/.../management/` (novos: `ChecklistRoutinesState.kt`, `ChecklistRoutinesScreen.kt`), `ChecklistConfigSection.kt`, `ChecklistConfigSource.kt`, `ChecklistConfigText.kt`, `app/.../session/ServerConnection.kt`; testes correspondentes.

**Tamanho:** ~50 min; 7 arquivos de produção.

**Depende de:** Task 1 (`ChecklistConfigFacade`, `ChecklistConfigSource`, `ChecklistConfigSection`, `ChecklistConfigText`).

**Interfaces (produz):**
- Na `ChecklistConfigFacade`:
  - `suspend fun routines(): List<ChecklistRoutineResponse>` (todas as páginas, ativas e inativas);
  - `suspend fun routine(id: String): RegistryVersion<ChecklistRoutineResponse>`;
  - `suspend fun createRoutine(input: ChecklistRoutineInput): RegistryVersion<ChecklistRoutineResponse>`;
  - `suspend fun updateRoutine(id: String, etag: String, input: ChecklistRoutineInput): RegistryVersion<ChecklistRoutineResponse>`;
  - `suspend fun deactivateRoutine(id: String): ChecklistRoutineResponse` e `reactivateRoutine`.
- `data class ChecklistRoutineInput(val name: String, val templateId: String, val departmentId: String, val frequency: ChecklistRoutineResponse.Frequency, val weekdays: List<DayOfWeek>, val dueAt: String, val location: ChecklistSubjectDto?)` (`DayOfWeek` de `kotlinx.datetime`/`java.time`, o que o projeto já usa; `dueAt` já validado `HH:mm`).
- Os setores vêm de `StaffFacade.departments()` pela porta já usada na escala (M6 E06); as UHs e áreas, pelas portas da Task 1.
