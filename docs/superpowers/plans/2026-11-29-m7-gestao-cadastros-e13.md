# M7 E13 — Tipos de limpeza e faxinas programadas — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** a governanta e o gerente configuram pelo app os tipos de limpeza (com créditos por tipo de UH e o modelo de checklist vinculado) e as faxinas programadas de cada UH ou área, com a próxima data calculada pelo servidor; os dois são desativados e reativados sem apagar nada.

**Architecture:** uma fachada nova no `core` (a única porta para o `sdk`), `HousekeepingConfigFacade` em `ZenyCore.housekeepingConfig`, com os tipos (Task 1) e as faxinas (Task 2). No `app`, a seção nova "Governança" da "Gestão", com as abas "Tipos de limpeza" (Task 1) e "Faxinas programadas" (Task 2), nos padrões dos cadastros da E01 a E07 (`RegistryListState`, `RegistryVersion`, `SaveFailure`, `FieldInput`, como em `FinanceSection`/`CashPointsState`). A `HousekeepingTasksFacade.cleaningTypes()` existente (M6) não muda.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E13 — Tipos de limpeza e faxinas programadas", e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. O workspace traz a seção da etapa em `etapa.md`. Contrato: `api/openapi.yaml`, `/api/v1/cleaning-types*` (linhas ~2701–2900), `/api/v1/scheduled-cleanings*` (~14806–15010) e os esquemas `CleaningTypeRequest`/`CleaningTypeResponse`/`CleaningCreditRequest`, `ScheduledCleaningRequest`/`ScheduledCleaningResponse`/`ScheduledCleaningUpdateRequest`.

**Riscos:** concorrência (os dois `PUT` com `If-Match` e o `412` tratado com recarga; duplo clique em salvar, desativar e reativar não manda duas requisições).

> Não entram em `Riscos:` (ruling do orquestrador): os créditos e a frequência são inteiros digitados, validados no campo e decididos pelo servidor; nenhum valor monetário. A autorização é do servidor; o front só mostra o que as permissões efetivas leem e escrevem.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0013, 0014, 0015 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (a fachada fica no `core`, as telas no `app`; nada no `sdk`, no `design` ou no `demo-seed`) e não traz peça nova de runtime.

## Global Constraints

- Nada de JSON ou `code` cru na tela; enum desconhecido do servidor (a `key` do tipo é `x-extensible-enum`) é tolerado: mostra o valor sem quebrar.
- `ETag` e `If-Match` em toda alteração; `412` tratado com "O cadastro mudou; relido" e o formulário relido.
- Permissões efetivas, com o servidor decidindo: leitura `housekeeping.config.read`, escrita `housekeeping.config.manage` (ADR 0015: Gerente e Governanta); o `403` é tratado.
- ADR 0014: no `CleaningTypeRequest`, `requiresInspection`, `defaultPriority` e `credits` vão sempre explícitos (sem créditos, lista vazia); `linenChangeEveryNights` e `checklistTemplateId` vão explícitos, `null` quando vazios — nunca `""`.
- ADR 0016: no `PUT` do tipo, todo campo que a tela não edita vai com o valor lido (os créditos inteiros, inclusive de tipos de UH que a tela não lista por estarem inativos; o `checklistTemplateId` lido quando o usuário não mexe no vínculo, mesmo que o modelo tenha ficado inativo).
- Entrada estrita (M6 E20 do servidor): créditos, prioridade, troca de enxoval e frequência só aceitam inteiro; `1.5` ou `7,5` são recusados no campo, sem rede.
- Cadastros são desativados, não apagados.
- Ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- O servidor é só leitura; o commit fixado não muda.
- UI em pt-BR, código e identificadores em inglês.
- O `docs/demo/roteiro-inauguracao.md` descreve a build da tag `inauguracao-2026-12-03` e não muda nesta etapa (a E13 entra na `main` depois da tag).
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest` (o `:app:detekt` não faz a análise com tipos). Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera.

## Review Focus

1. Créditos: valor fora de 1 a 100, não inteiro ou mais de 200 linhas é recusado no campo sem rede; o mesmo tipo de UH duas vezes é recusado localmente e, se chegar ao servidor, `400 CLEANING_TYPE_CREDIT_DUPLICATED` aparece em pt-BR no campo dos créditos.
2. Chave de sistema (`CHECKOUT`, `STAYOVER`, `TOUCH_UP`, `DEEP_CLEAN`, `PRE_ARRIVAL`, `TURNDOWN`) aparece só para leitura, com rótulo pt-BR; uma chave desconhecida aparece como "Outro (VALOR)"; a `key` nunca vai no corpo.
3. Vínculo de modelo: só modelos ativos de contexto `HOUSEKEEPING` com versão publicada são oferecidos; sem `checklists.templates.read`, o campo diz por que não lista e mantém o vínculo lido; tirar o vínculo manda `null`.
4. Faxina: exatamente um local (UH ou área), nunca os dois nem nenhum; a alteração só oferece tipo e frequência (local e última faxina só leitura); `lastDoneOn` depois da data operacional mostra `422 SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE` em pt-BR.
5. Duplo clique em salvar, desativar e reativar manda uma requisição só; `412` relê e mantém o aviso.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: Gestão → Governança → Tipos de limpeza

**Objetivo:** a fachada `HousekeepingConfigFacade` (parte dos tipos) e a seção "Governança" da "Gestão" com a aba "Tipos de limpeza": lista em ordem de código (ativos e inativos), criar, alterar, desativar e reativar, com créditos por tipo de UH e o modelo de checklist vinculado.

**Critérios de aceite:**
- Criar um tipo com créditos para dois tipos de UH o mostra na lista em ordem de código (critério 1 da etapa). Teste: `HousekeepingConfigFacadeTest.createCleaningTypeSendsAllFieldsExplicitly` (corpo exato com `credits`, `requiresInspection`, `defaultPriority`, `linenChangeEveryNights: null`, `checklistTemplateId: null`) e `CleaningTypesStateTest.createdTypeAppearsInCodeOrder`.
- Tipo de UH repetido nos créditos (critério 1): `CleaningTypesStateTest.repeatedRoomTypeIsRefusedLocally` e `duplicatedCreditRefusalMarksTheCreditsField` (resposta `400 CLEANING_TYPE_CREDIT_DUPLICATED` em pt-BR no campo dos créditos); `CLEANING_TYPE_UNKNOWN_ROOM_TYPE` no mesmo campo; `409 CLEANING_TYPE_CODE_ALREADY_IN_USE` no campo código (`duplicateCodeMarksTheCodeField`).
- Créditos e inteiros (Review Focus 1): `CleaningTypesStateTest.creditOutsideOneToHundredOrDecimalIsRefusedWithoutNetwork`, `priorityOutsideOneToFiveIsRefused`, `linenChangeOutsideOneToSixtyIsRefusedAndEmptyGoesNull`, `moreThanTwoHundredCreditsIsRefused`.
- Desativar um tipo com faxina ativa mostra `422 CLEANING_TYPE_HAS_ACTIVE_SCHEDULES` em pt-BR e a linha fica ativa (critério 2, parte do tipo): `CleaningTypesStateTest.deactivateWithActiveSchedulesShowsThePortugueseRefusal` e `deactivateAndReactivateRefreshTheRow`.
- Tirar o vínculo do modelo manda `null`, nunca `""` (critério 4): `HousekeepingConfigFacadeTest.updateWithoutTemplateSendsJsonNull` (o corpo traz `"checklistTemplateId": null`, como `JsonNull`) e `updateSendsIfMatch`.
- ADR 0016: `HousekeepingConfigFacadeTest.updateResendsReadCreditsAndTemplate` (créditos lidos de um tipo de UH inativo e o vínculo lido voltam no `PUT`) e `CleaningTypesStateTest.editKeepsCreditsOfRoomTypesNotListed`.
- Chave e vínculo (Review Focus 2 e 3): `CleaningTypesStateTest.systemKeyIsReadOnlyWithPortugueseLabel`, `unknownKeyShowsOther`, `onlyActivePublishedHousekeepingTemplatesAreOffered`, `withoutTemplatesReadKeepsTheReadLinkAndSaysWhy`; o aviso dos tipos de UH sem crédito (`missingCreditRoomTypeIds`) aparece com os nomes dos tipos de UH.
- Concorrência (Review Focus 5 e `Riscos:`): `CleaningTypesStateTest.preconditionFailedRereadsTheForm` e `doubleClickSavesOnce`.
- Visibilidade: a seção "Governança" aparece com `housekeeping.config.read`; sem `housekeeping.config.manage`, só leitura; `housekeeping.config.manage` abre a área "Gestão". Teste: `ManagementAreaTest` (seção oferecida por permissão) e `AreasTest`.
- Verificação da tarefa: trios do `core` (`--tests '*HousekeepingConfig*'`) e do `app` (`--tests '*CleaningTypes*' --tests '*HousekeepingConfig*' --tests '*ManagementArea*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/HousekeepingConfigFacade.kt` (novo), `core/.../ZenyCore.kt`; `app/.../management/` (novos: `HousekeepingConfigSection.kt`, `HousekeepingConfigSource.kt`, `CleaningTypesState.kt`, `CleaningTypesScreen.kt`, `HousekeepingConfigText.kt`), `ManagementArea.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; testes correspondentes.

**Tamanho:** ~55 min; 10 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `class HousekeepingConfigFacade` (em `ZenyCore.housekeepingConfig`):
  - `suspend fun cleaningTypes(activeOnly: Boolean = false): List<CleaningTypeResponse>` (todas as páginas; `activeOnly = false` manda `active = null`);
  - `suspend fun cleaningType(id: String): RegistryVersion<CleaningTypeResponse>`;
  - `suspend fun createCleaningType(input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse>`;
  - `suspend fun updateCleaningType(id: String, etag: String, input: CleaningTypeInput): RegistryVersion<CleaningTypeResponse>`;
  - `suspend fun deactivateCleaningType(id: String): CleaningTypeResponse` e `reactivateCleaningType`;
  - `suspend fun housekeepingTemplates(): List<ChecklistTemplateSummaryResponse>` (todas as páginas dos modelos ativos, filtrados no contexto `HOUSEKEEPING` com `publishedVersion` presente).
- `data class CleaningTypeInput(val code: String, val name: String, val defaultPriority: Int, val requiresInspection: Boolean, val linenChangeEveryNights: Int?, val checklistTemplateId: String?, val credits: List<CleaningCreditInput>)` e `data class CleaningCreditInput(val roomTypeId: String, val credits: Int)`.
- `interface HousekeepingConfigSource` no `app` (as operações acima, mais `roomTypes()` pela porta já usada nas UHs), `ServerConnection.housekeepingConfigSource(): HousekeepingConfigSource?`.
- `HousekeepingConfigText.cleaningKey(key: String?): String` (rótulos pt-BR das seis chaves, "Outro (VALOR)" para desconhecida) e `HousekeepingConfigText.refusal(code: String): String?` (mensagens pt-BR das recusas das duas abas), reaproveitados na Task 2.
- `HousekeepingConfigSection(source, sessionId, permissions)` com as abas; a Task 2 acrescenta a aba "Faxinas programadas".

### Task 2: Gestão → Governança → Faxinas programadas

**Objetivo:** a aba "Faxinas programadas" na seção "Governança": lista em ordem de próxima data (ativas e inativas), com local (UH pelo número ou área pelo nome), tipo, frequência, última faxina e próxima data do servidor; programar numa UH ou área, alterar tipo e frequência, desativar e reativar.

**Critérios de aceite:**
- Programar uma faxina numa UH mostra a próxima data calculada pelo servidor; editar a frequência a recalcula (critério 3): `HousekeepingConfigFacadeTest.createScheduledCleaningSendsExactlyOneLocation` (corpo com `roomId` e `areaId: null`, ou o inverso) e `ScheduledCleaningsStateTest.createdScheduleShowsServerNextDue` e `editFrequencyShowsTheRecalculatedNextDue` (a data mostrada é a da resposta, nunca calculada no front).
- Alteração: o `PUT` manda só `cleaningTypeId` e `frequencyDays`, com `If-Match`; local e última faxina aparecem só para leitura. Teste: `HousekeepingConfigFacadeTest.updateScheduledCleaningSendsOnlyTypeAndFrequency` e `ScheduledCleaningsStateTest.locationAndLastDoneAreReadOnlyWhenEditing`.
- Concorrência (critério 3 e `Riscos:`): `ScheduledCleaningsStateTest.preconditionFailedRereadsTheForm` e `doubleClickSavesOnce`.
- Desativar a faxina e então o tipo (critério 2, ponta a ponta na fonte falsa): `ScheduledCleaningsStateTest.afterDeactivatingTheScheduleTheTypeDeactivates` (a fonte falsa recusa o tipo com `CLEANING_TYPE_HAS_ACTIVE_SCHEDULES` enquanto houver faxina ativa dele); reativar mantém a próxima data antiga devolvida pelo servidor (`reactivateKeepsServerNextDue`).
- Validação local (Review Focus 4): `ScheduledCleaningsStateTest.exactlyOneLocationIsRequired`, `frequencyOutsideOneTo365OrDecimalIsRefusedWithoutNetwork`, `lastDoneAfterOperationalDateIsRefusedInTheField` (e a resposta `422 SCHEDULED_CLEANING_LAST_DONE_IN_FUTURE` em pt-BR); recusas `409 SCHEDULED_CLEANING_ALREADY_EXISTS`, `422 CLEANING_TYPE_INACTIVE`, `422 SCHEDULED_CLEANING_LOCATION_INACTIVE` em pt-BR (`serverRefusalsShowInPortuguese`).
- Só tipos de limpeza ativos são oferecidos ao programar; na alteração, o tipo lido continua visível mesmo inativo. Teste: `ScheduledCleaningsStateTest.onlyActiveTypesAreOffered`.
- Sem `rooms.registry.read`, a UH e a área aparecem pelo identificador curto, sem quebrar, e o formulário diz por que não lista os locais. Teste: `ScheduledCleaningsStateTest.withoutRoomsReadSaysWhyLocationsAreMissing`.
- Verificação da tarefa: trios do `core` (`--tests '*HousekeepingConfig*'`) e do `app` (`--tests '*ScheduledCleanings*' --tests '*CleaningTypes*' --tests '*HousekeepingConfig*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/HousekeepingConfigFacade.kt`; `app/.../management/` (novos: `ScheduledCleaningsState.kt`, `ScheduledCleaningsScreen.kt`), `HousekeepingConfigSection.kt`, `HousekeepingConfigSource.kt`, `HousekeepingConfigText.kt`, `app/.../session/ServerConnection.kt`; testes correspondentes.

**Tamanho:** ~45 min; 7 arquivos de produção.

**Depende de:** Task 1 (`HousekeepingConfigFacade`, `HousekeepingConfigSource`, `HousekeepingConfigSection`, `HousekeepingConfigText`).

**Interfaces (produz):**
- Na `HousekeepingConfigFacade`:
  - `suspend fun scheduledCleanings(): List<ScheduledCleaningResponse>` (todas as páginas, ativas e inativas);
  - `suspend fun scheduledCleaning(id: String): RegistryVersion<ScheduledCleaningResponse>`;
  - `suspend fun createScheduledCleaning(input: ScheduledCleaningInput): RegistryVersion<ScheduledCleaningResponse>`;
  - `suspend fun updateScheduledCleaning(id: String, etag: String, input: ScheduledCleaningUpdateInput): RegistryVersion<ScheduledCleaningResponse>`;
  - `suspend fun deactivateScheduledCleaning(id: String): ScheduledCleaningResponse` e `reactivateScheduledCleaning`.
- `data class ScheduledCleaningInput(val location: CleaningLocation, val cleaningTypeId: String, val frequencyDays: Int, val lastDoneOn: LocalDate?)` com `sealed interface CleaningLocation { data class Room(val roomId: String); data class Area(val areaId: String) }` (`LocalDate` = o tipo de data que o SDK gerado usa), e `data class ScheduledCleaningUpdateInput(val cleaningTypeId: String, val frequencyDays: Int)`.
- A data operacional para a validação de `lastDoneOn` vem da leitura que as telas da governança já usam; sem ela, a validação local cede ao servidor.
