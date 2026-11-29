# M7 E09 — Pessoal e montagem da escala — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** o gerente cadastra pelo app setores, turnos, colaboradores e padrões de escala, gera a escala de um período a partir dos padrões e lança entradas avulsas; a área "Escala" do M6 mostra o resultado, lido do servidor.

**Architecture:** uma fachada nova no `core` (a única porta para o `sdk`), `StaffConfigFacade` em `ZenyCore.staffConfig`, com setores e turnos (Task 1), colaboradores e padrões (Task 2) e a geração e o lançamento (Task 3). No `app`, a seção nova "Pessoal" da "Gestão", com as abas "Setores" e "Turnos" (Task 1), "Colaboradores" e "Padrões" (Task 2) e "Montar escala" (Task 3), nos padrões dos cadastros da E01 a E13 (`RegistryListState`, `RegistryVersion`, `SaveFailure`, `FieldInput`, `strictInt`, como em `HousekeepingConfigSection`/`CleaningTypesState`). A `StaffFacade` existente (leitura da escala do dia, M6 E06) e a área "Escala" não mudam.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E09 — Pessoal e montagem da escala", e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. O workspace traz a seção da etapa em `etapa.md`. Contrato: `api/openapi.yaml`, `/api/v1/departments*`, `/api/v1/shifts*`, `/api/v1/employees*`, `/api/v1/schedule-patterns*`, `/api/v1/schedule/generate`, `/api/v1/schedule/entries` e os esquemas `DepartmentRequest`/`DepartmentResponse`, `CreateShiftRequest`/`UpdateShiftRequest`/`ShiftResponse`, `EmployeeRequest`/`EmployeeResponse`, `CreateSchedulePatternRequest`/`SchedulePatternRequest`/`SchedulePatternResponse`, `GenerateScheduleRequest`/`GenerationResponse`, `RecordScheduleEntriesRequest`/`ScheduleEntriesResponse`. As descrições das operações trazem as permissões e os códigos de recusa: são a fonte dos textos pt-BR.

**Riscos:** concorrência (os `PUT` de setor, turno, colaborador e padrão com `If-Match` e o `412` tratado com recarga; duplo clique em salvar, desativar, reativar, gerar e lançar não manda duas requisições); dado pessoal (nome, e-mail e telefone do colaborador e a nota da entrada não vão para log nem `toString`, como já faz `Employee` na `StaffFacade`). Acrescentado depois da revisão final (Importante 3): escrita destrutiva de dados, feita pelo servidor — a geração retira as entradas geradas que nenhum padrão pede mais, e a desativação do colaborador retira as entradas de turno e troca a partir da data operacional, inclusive as manuais; o front confirma com o texto da consequência e manda só o escopo escolhido.

> Não entram em `Riscos:` (ruling do orquestrador): a autorização é do servidor; o front só mostra o que as permissões efetivas leem e escrevem e trata o `403`, sem implementar regra de escopo (o escopo `OWN` de `staff.schedule.read` é aplicado pelo servidor). Nenhum valor monetário.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0013, 0014 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (a fachada fica no `core`, as telas no `app`; nada no `sdk`, no `design` ou no `demo-seed`) e não traz peça nova de runtime.

## Global Constraints

- Nada de JSON ou `code` cru na tela; enum desconhecido do servidor (a `key` do setor, o `kind` do padrão e da entrada) é tolerado: mostra "Outro (VALOR)" sem quebrar.
- `ETag` e `If-Match` em toda alteração; `412` tratado com "O cadastro mudou; relido" e o formulário relido.
- Permissões efetivas, com o servidor decidindo: setores, turnos e colaboradores leem com `staff.employees.read` e escrevem com `staff.employees.manage`; padrões e escala leem com `staff.schedule.read` e escrevem com `staff.schedule.manage`. Sem a permissão de escrita, a aba fica só leitura; o `403` é tratado em pt-BR.
- ADR 0014: no `CreateSchedulePatternRequest`, `weekdays` vai sempre explícito (lista vazia fora do padrão fixo). Campos opcionais anuláveis (`email`, `phone`, `userId`, `endsOn`, `to`, `note`, `shiftId`, `departmentId`/`employeeId` da geração) vão explícitos, `null` quando vazios — nunca `""`.
- ADR 0016: no `PUT`, todo campo que a tela não edita vai com o valor lido. No colaborador, o `userId` lido volta quando a tela não mexe no vínculo (inclusive sem `iam.users.read`, que impede listar usuários), e `null` no `PUT` desfaz o vínculo — só quando o usuário escolhe "Sem vínculo". No turno e no padrão, o setor e o colaborador não mudam (o contrato não os aceita no `PUT`).
- Entrada estrita (M6 E20 do servidor): horas no formato `HH:mm` (sem segundos), datas pelo `DateInput` do app; texto inválido é recusado no campo, sem rede.
- Cadastros são desativados, não apagados: colaborador desativa e reativa; padrão só desativa (o contrato não tem reativar); setor e turno não têm desativar.
- Ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- O servidor é só leitura; o commit fixado não muda.
- UI em pt-BR, código e identificadores em inglês.
- O `docs/demo/roteiro-inauguracao.md` descreve a build da tag `inauguracao-2026-12-03` e não muda nesta etapa (a E09 entra na `main` depois da tag).
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest` (o `:app:detekt` não faz a análise com tipos). Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera. Nunca `./gradlew --stop`.

## Review Focus

1. Turno: `start` igual a `end` ou com segundos é recusado no campo; fim antes do início é aceito e mostrado como "atravessa a meia-noite" pelo `crossesMidnight` da resposta, nunca calculado no front; `409 SHIFT_NAME_ALREADY_IN_USE` e `409 DEPARTMENT_NAME_ALREADY_IN_USE` marcam o campo nome em pt-BR.
2. Colaborador: o vínculo com usuário só oferece usuários ativos e, sem `iam.users.read`, mantém o vínculo lido e diz por quê; `USER_ALREADY_LINKED`, `USER_INACTIVE`, `UNKNOWN_USER` e `UNKNOWN_DEPARTMENT` em pt-BR; nome, e-mail e telefone fora de `toString` e de log.
3. Padrão: o fixo exige ao menos um dia da semana; 12x36 e 6x1 mandam `weekdays` vazio; fim antes do início é recusado no campo; `409 SCHEDULE_PATTERN_OVERLAP`, `400 SCHEDULE_PATTERN_INVALID`, `422 EMPLOYEE_INACTIVE` e `422 SCHEDULE_PATTERN_INACTIVE` em pt-BR; o `PUT` manda `weekdays` sempre.
4. Geração e lançamento: período de no máximo 92 dias e, na geração, começando na data operacional ou depois (`422 SCHEDULE_PERIOD_IN_PAST` em pt-BR); turno e troca exigem turno, folga, falta e férias não o mandam (`shiftId: null`); o resultado da geração mostra criadas, refeitas, retiradas e mantidas à mão, da resposta.
5. Duplo clique em salvar, desativar, reativar, gerar e lançar manda uma requisição só; `412` relê e mantém o aviso.

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: Gestão → Pessoal → Setores e Turnos

**Objetivo:** a fachada `StaffConfigFacade` (parte de setores e turnos) e a seção "Pessoal" da "Gestão", com as abas "Setores" (lista em ordem de criação, com a chave pré-carregada em pt-BR só para leitura; criar e renomear) e "Turnos" (lista por setor, com início, fim e "atravessa a meia-noite"; criar num setor e alterar nome e horários).

**Critérios de aceite:**
- Criar e renomear setor: `StaffConfigFacadeTest.createDepartmentSendsName` e `updateDepartmentSendsIfMatch`; `DepartmentsStateTest.createdDepartmentAppears`, `preloadedKeyShowsPortugueseLabelReadOnly`, `unknownKeyShowsOther` e `duplicateNameMarksTheNameField` (`409 DEPARTMENT_NAME_ALREADY_IN_USE`).
- Criar e alterar turno (Review Focus 1): `StaffConfigFacadeTest.createShiftSendsDepartmentAndTimes` (corpo exato, horas `HH:mm`) e `updateShiftSendsOnlyNameAndTimesWithIfMatch`; `ShiftsStateTest.equalStartAndEndIsRefusedWithoutNetwork`, `timeWithSecondsOrMalformedIsRefusedWithoutNetwork`, `crossesMidnightComesFromTheServer`, `departmentIsReadOnlyWhenEditing`, `duplicateNameMarksTheNameField` (`409 SHIFT_NAME_ALREADY_IN_USE`) e `serverRefusalsShowInPortuguese` (`SHIFT_TIMES_INVALID`, `UNKNOWN_DEPARTMENT`).
- Concorrência (Review Focus 5 e `Riscos:`): `DepartmentsStateTest.preconditionFailedRereadsTheForm`, `ShiftsStateTest.preconditionFailedRereadsTheForm` e `doubleClickSavesOnce` nas duas.
- Visibilidade: a área "Gestão" abre com `staff.employees.manage` ou `staff.schedule.manage`; a seção "Pessoal" aparece com `staff.employees.read` ou `staff.schedule.read`, e as abas desta fatia com `staff.employees.read`; sem `staff.employees.manage`, só leitura; o `403` aparece em pt-BR. Teste: `ManagementAreaTest` (seção oferecida por permissão), `AreasTest` e `StaffConfigSectionTest`.
- Verificação da tarefa: trios do `core` (`--tests '*StaffConfig*'`) e do `app` (`--tests '*Departments*' --tests '*Shifts*' --tests '*StaffConfig*' --tests '*ManagementArea*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/StaffConfigFacade.kt` (novo), `core/.../ZenyCore.kt`; `app/.../management/` (novos: `StaffConfigSection.kt`, `StaffConfigSource.kt`, `StaffConfigText.kt`, `DepartmentsState.kt`, `DepartmentsScreen.kt`, `ShiftsState.kt`, `ShiftsScreen.kt`), `ManagementArea.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; testes correspondentes.

**Tamanho:** ~55 min; 12 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `class StaffConfigFacade` (em `ZenyCore.staffConfig`):
  - `suspend fun departments(): List<DepartmentResponse>` (todas as páginas);
  - `suspend fun department(id: String): RegistryVersion<DepartmentResponse>`, `createDepartment(name: String)`, `updateDepartment(id: String, etag: String, name: String)`, as duas devolvendo `RegistryVersion<DepartmentResponse>`;
  - `suspend fun shifts(departmentId: String? = null): List<ShiftResponse>` (todas as páginas);
  - `suspend fun shift(id: String): RegistryVersion<ShiftResponse>`, `createShift(input: ShiftInput)`, `updateShift(id: String, etag: String, input: ShiftUpdateInput)`.
- `data class ShiftInput(val departmentId: String, val name: String, val start: LocalTime, val end: LocalTime)` e `data class ShiftUpdateInput(val name: String, val start: LocalTime, val end: LocalTime)` (`LocalTime` = `java.time.LocalTime`, serializado `HH:mm`).
- `interface StaffConfigSource` no `app` (as operações acima), `ServerConnection.staffConfigSource(): StaffConfigSource?`.
- `StaffConfigText.departmentKey(key: String?): String` (rótulos pt-BR das seis chaves, "Outro (VALOR)" para desconhecida) e `StaffConfigText.refusal(code: String): String?` (mensagens pt-BR das recusas de todas as abas), reaproveitados nas Tasks 2 e 3.
- `StaffConfigSection(source, sessionId, permissions)` com as abas; as Tasks 2 e 3 acrescentam as delas.

### Task 2: Gestão → Pessoal → Colaboradores e Padrões

**Objetivo:** a aba "Colaboradores" (lista em ordem de nome, ativos e inativos, filtrável por setor; criar, alterar dados e vínculo com usuário, desativar e reativar) e a aba "Padrões" (padrões de um colaborador escolhido, com tipo, turno, período e dias da semana; criar, alterar e desativar).

**Critérios de aceite:**
- Colaborador (Review Focus 2): `StaffConfigFacadeTest.createEmployeeSendsOptionalFieldsAsJsonNull` (corpo exato com `email`, `phone` e `userId` `null` quando vazios), `updateEmployeeResendsReadUserId` (ADR 0016) e `updateEmployeeWithNoLinkSendsJsonNull`; `EmployeesStateTest.createdEmployeeAppearsInNameOrder`, `onlyActiveUsersAreOfferedForTheLink`, `withoutUsersReadKeepsTheReadLinkAndSaysWhy`, `serverRefusalsShowInPortuguese` (`USER_ALREADY_LINKED`, `USER_INACTIVE`, `UNKNOWN_USER`, `UNKNOWN_DEPARTMENT`), `phoneOutsideThePatternIsRefusedWithoutNetwork`, `deactivateAndReactivateRefreshTheRow` e `personalDataStaysOutOfToString` (nome, e-mail e telefone fora do `toString` do estado, do formulário e do insumo).
- Padrão (Review Focus 3): `StaffConfigFacadeTest.createPatternSendsWeekdaysAlwaysExplicit` (lista vazia no 12x36 e no 6x1; os dias no fixo; `endsOn: null` sem fim) e `updatePatternSendsWeekdaysWithIfMatch`; `SchedulePatternsStateTest.fixedWithoutWeekdayIsRefusedWithoutNetwork`, `endBeforeStartIsRefusedWithoutNetwork`, `kindOtherThanFixedSendsNoWeekdays`, `employeeIsReadOnlyWhenEditing`, `onlyActiveEmployeesAndTheirDepartmentShiftsAreOffered`, `unknownKindShowsOther`, `deactivateRefreshesTheRow` e `serverRefusalsShowInPortuguese` (`SCHEDULE_PATTERN_OVERLAP`, `SCHEDULE_PATTERN_INVALID`, `EMPLOYEE_INACTIVE`, `SCHEDULE_PATTERN_INACTIVE`, `UNKNOWN_SHIFT`).
- O padrão diz que a escala só muda ao gerar (aviso fixo na aba, com o caminho para "Montar escala"). Teste: `SchedulePatternsStateTest.savedPatternRemindsToGenerate`.
- Concorrência (Review Focus 5 e `Riscos:`): `EmployeesStateTest.preconditionFailedRereadsTheForm` e `doubleClickSavesOnce`; o mesmo par em `SchedulePatternsStateTest`.
- As abas aparecem com `staff.employees.read` ("Colaboradores") e `staff.schedule.read` ("Padrões"); só leitura sem a permissão de escrita. Teste: `StaffConfigSectionTest`.
- Verificação da tarefa: trios do `core` (`--tests '*StaffConfig*'`) e do `app` (`--tests '*Employees*' --tests '*SchedulePatterns*' --tests '*StaffConfig*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/StaffConfigFacade.kt`; `app/.../management/` (novos: `EmployeesState.kt`, `EmployeesScreen.kt`, `SchedulePatternsState.kt`, `SchedulePatternsScreen.kt`), `StaffConfigSection.kt`, `StaffConfigSource.kt`, `StaffConfigText.kt`, `app/.../session/ServerConnection.kt`; testes correspondentes.

**Tamanho:** ~60 min; 9 arquivos de produção.

**Depende de:** Task 1 (`StaffConfigFacade`, `StaffConfigSource`, `StaffConfigSection`, `StaffConfigText`).

**Interfaces (produz):**
- Na `StaffConfigFacade`:
  - `suspend fun employees(departmentId: String? = null, active: Boolean? = null): List<EmployeeResponse>` (todas as páginas);
  - `suspend fun employee(id: String): RegistryVersion<EmployeeResponse>`, `createEmployee(input: EmployeeInput)`, `updateEmployee(id: String, etag: String, input: EmployeeInput)`;
  - `suspend fun deactivateEmployee(id: String): EmployeeResponse` e `reactivateEmployee`;
  - `suspend fun schedulePatterns(employeeId: String? = null): List<SchedulePatternResponse>` (todas as páginas);
  - `suspend fun schedulePattern(id: String): RegistryVersion<SchedulePatternResponse>`, `createSchedulePattern(input: SchedulePatternInput)`, `updateSchedulePattern(id: String, etag: String, input: SchedulePatternUpdateInput)`;
  - `suspend fun deactivateSchedulePattern(id: String): SchedulePatternResponse`.
- `data class EmployeeInput(val departmentId: String, val name: String, val position: String, val email: String?, val phone: String?, val userId: String?)` com `toString` sem nome, e-mail e telefone.
- `data class SchedulePatternInput(val employeeId: String, val kind: PatternKind, val shiftId: String, val startsOn: LocalDate, val endsOn: LocalDate?, val weekdays: Set<DayOfWeek>)` e `data class SchedulePatternUpdateInput(val kind: PatternKind, val shiftId: String, val startsOn: LocalDate, val endsOn: LocalDate?, val weekdays: Set<DayOfWeek>)`, com `enum class PatternKind { TWELVE_THIRTY_SIX, SIX_ON_ONE_OFF, FIXED }` (`LocalDate` e `DayOfWeek` de `java.time`, ou os tipos que o SDK gerado já usa).
- A lista de usuários do vínculo vem pela porta de acesso já usada em "Usuários" (`AccessSource.users()`), só com `iam.users.read`.

### Task 3: Gestão → Pessoal → Montar escala, e a verificação ao vivo

**Objetivo:** a aba "Montar escala": gerar a escala de um período (de/até, opcionalmente de um setor ou de um colaborador) a partir dos padrões, com o resultado da resposta em pt-BR; e lançar uma entrada avulsa (turno, troca, folga, falta ou férias) para um colaborador numa data ou num intervalo, com nota opcional. A área "Escala" do M6 mostra o resultado na data.

**Critérios de aceite:**
- Gerar (critério 1 da etapa e Review Focus 4): `StaffConfigFacadeTest.generateSendsPeriodAndOptionalFiltersAsJsonNull` e `generateReturnsTheServerCounts`; `ScheduleBuildStateTest.generationShowsServerCountsInPortuguese` (criadas, refeitas, retiradas, mantidas à mão), `periodOver92DaysIsRefusedWithoutNetwork`, `periodStartingBeforeTheBusinessDateIsRefusedInTheField` (e a resposta `422 SCHEDULE_PERIOD_IN_PAST` em pt-BR) e `doubleClickGeneratesOnce`.
- Lançar entrada avulsa (critério 2 da etapa): `StaffConfigFacadeTest.recordEntriesSendsShiftOnlyForShiftAndSwap` (`shiftId: null` em folga, falta e férias; `to` e `note` `null` quando vazios); `ScheduleBuildStateTest.shiftAndSwapRequireAShift`, `dayOffAbsenceAndVacationSendNoShift`, `serverRefusalsShowInPortuguese` (`SCHEDULE_ENTRY_INVALID`, `EMPLOYEE_INACTIVE`, `UNKNOWN_EMPLOYEE`, `UNKNOWN_SHIFT`), `doubleClickRecordsOnce` e `noteStaysOutOfToString`.
- Ponta a ponta na fonte falsa: com um padrão fixo criado pelo estado da aba "Padrões", gerar a semana e abrir a área "Escala" (`ScheduleState`, M6) numa data do padrão mostra o colaborador no turno; lançar uma folga numa data a mostra como ausência naquela data. Teste: `ScheduleBuildFlowTest.generatedWeekShowsInTheScheduleArea` e `recordedDayOffShowsOnTheChosenDate` (uma fonte falsa que implementa `StaffConfigSource` e a `ScheduleSource` do M6 sobre as mesmas entradas).
- Verificação ao vivo: `LiveStaffConfigCheck` (no `app`, padrão de `LiveScheduleCheck`), pulada sem o opt-in `ZENY_LIVE_STAFF=1` (checado antes de qualquer credencial), com uma sessão real que tenha `staff.employees.manage` e `staff.schedule.manage` (credenciais só do ambiente, `.server/live-secrets.env` do checkout principal, sem imprimir valores). Ela cria pela fachada um colaborador num setor e turno já existentes, um padrão fixo, gera a semana a partir da data operacional, lê pela `StaffFacade.scheduleOf` as datas do padrão com o colaborador no turno, lança uma folga numa data escolhida e a lê lá; no fim, desativa o padrão e o colaborador e gera de novo o período (o que a geração deixar fica registrado no relatório). Rodada uma vez contra o `zeny-front` (`http://127.0.0.1:8088`), com a saída no relatório.
- A aba aparece com `staff.schedule.read`; sem `staff.schedule.manage`, os botões não aparecem. Teste: `StaffConfigSectionTest`.
- Verificação da tarefa: trios do `core` (`--tests '*StaffConfig*'`) e do `app` (`--tests '*ScheduleBuild*' --tests '*StaffConfig*' --tests '*Schedule*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/StaffConfigFacade.kt`; `app/.../management/` (novos: `ScheduleBuildState.kt`, `ScheduleBuildScreen.kt`), `StaffConfigSection.kt`, `StaffConfigSource.kt`, `StaffConfigText.kt`, `app/.../session/ServerConnection.kt`; `app/src/test/.../management/LiveStaffConfigCheck.kt` (novo) e o registro do opt-in no `app/build.gradle.kts`, como os outros `ZENY_LIVE_*`; testes correspondentes.

**Tamanho:** ~50 min; 7 arquivos de produção.

**Depende de:** Task 2 (`StaffConfigFacade` com colaboradores e padrões, `SchedulePatternsState`).

**Interfaces (produz):**
- Na `StaffConfigFacade`:
  - `suspend fun generateSchedule(input: GenerateInput): GenerationResult`;
  - `suspend fun recordEntries(input: RecordEntriesInput): List<ScheduleEntry>` (o `ScheduleEntry` da `StaffFacade`, M6).
- `data class GenerateInput(val from: LocalDate, val to: LocalDate, val departmentId: String?, val employeeId: String?)` e `data class GenerationResult(val from: LocalDate, val to: LocalDate, val created: Int, val updated: Int, val removed: Int, val keptManual: Int)`.
- `data class RecordEntriesInput(val employeeId: String, val kind: ScheduleKind, val shiftId: String?, val from: LocalDate, val to: LocalDate?, val note: String?)` (`ScheduleKind` da `StaffFacade`), com `toString` sem a nota.
- A data operacional para a validação do início do período vem da leitura que a área "Escala" já usa (`ScheduleSource.businessDay()`); sem ela, a validação local cede ao servidor.
