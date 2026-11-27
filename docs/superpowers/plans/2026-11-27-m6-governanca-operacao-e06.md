# M6 E06 — Escala do dia — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** uma área nova, "Escala", mostra quem trabalha no dia (por padrão a data operacional, ou outra escolhida), por setor e turno, e quem está de folga, falta ou férias, só para consulta. O seed passa a criar turnos, colaboradores e a escala dos próximos dias, para a tela ter o que mostrar.

**Architecture:** uma `StaffFacade` nova no `core` lê a escala de uma data (`listScheduleEntries`, página a página), os setores e os turnos. A área "Escala" aparece com `staff.schedule.read`, com um estado (`ScheduleState`) que lê a data operacional, a escala da data e os setores, e agrupa por setor e turno; o ciclo de vida é o das áreas (ADR 0013). O `demo-seed` ganha um `StaffSeeder` (porta, adaptador em `seed/sdk/`, ligado no corpo do `AdminContext`, sessão do administrador), idempotente, que cria turnos nos setores pré-carregados, colaboradores ligados aos usuários semeados e as entradas da escala dos próximos 14 dias, com uma linha própria no `SeedReport`. Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`StaffApi`), `DateField` do `design`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E06 — Escala do dia" (e H4); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7.2; ADRs 0008 e 0013. Contrato: `api/openapi.yaml` (`listScheduleEntries`, `listShifts`, `listDepartments`, `createShift`, `createEmployee`, `listEmployees`, `recordScheduleEntries`). Base: os planos e handoffs da E03 e da E04 (área nova, seed com o administrador, linha própria no relatório do seed, regra C-M6 nos ataques de áreas).

**Riscos:** autenticação ou autorização (`staff.schedule.read` com escopo `OWN` ou `ALL` decide a área; com `OWN`, o servidor devolve só as do colaborador vinculado; os nomes dos setores exigem `staff.employees.read`); dado pessoal ou segredo (nomes dos colaboradores; e-mail e telefone que o seed não cria e a tela não mostra); parsing de entrada externa não confiável (a data digitada; as horas `time-local` vindas do servidor); migração ou escrita destrutiva de dados (o seed regrava como `MANUAL` os 14 dias dos colaboradores do roster, substituindo lançamentos manuais nesse período; acrescentado depois da revisão final); concorrência (respostas fora de ordem no `ScheduleState`; seeds simultâneos podem duplicar os fictícios; acrescentado depois da revisão final).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/schedule` (`from` — sem ele, a data operacional —, `to` — sem ele, o próprio `from` —, até 92 dias; `departmentId`, `employeeId`, cursor): em ordem de data; `ScheduleEntryResponse`: `id`, `date`, `employeeId`, `employeeName`, `departmentId` (o do turno, ou o do colaborador nas ausências), `kind` (`SHIFT | SWAP | DAY_OFF | ABSENCE | VACATION`), `source` (`PATTERN | MANUAL`), `shift` (anulável: `id`, `name`, `start`, `end` em `time-local`, `crossesMidnight`), `note`. Exige `staff.schedule.read`; com `OWN`, só as do colaborador vinculado ao usuário. `400 SCHEDULE_PERIOD_INVALID`.
- `GET /api/v1/departments` (em ordem de criação, os seis pré-carregados primeiro: `key` `RECEPTION`, `HOUSEKEEPING`, `MAINTENANCE`, `FOOD_AND_BEVERAGE`, `EVENTS`, `ADMINISTRATION`) e `GET /api/v1/shifts` exigem `staff.employees.read`.
- Escrita (só o seed): `POST /api/v1/shifts` (`departmentId`, `name` até 60, `start`, `end` em hora e minuto, no fuso do hotel; fim antes do início atravessa a meia-noite; `409 SHIFT_NAME_ALREADY_IN_USE` no mesmo setor), `POST /api/v1/employees` (`departmentId`, `name`, `position`, `userId` opcional — no máximo um colaborador por usuário, `409 USER_ALREADY_LINKED` —, `email`/`phone` anuláveis), `POST /api/v1/schedule/entries` (`employeeId`, `from`, `to`, `kind`, `shiftId` obrigatório em `SHIFT`/`SWAP` e proibido nos outros; a entrada de cada data passa a ser esta — repetir é idempotente).
- Modelos (`StaffPermissions` do servidor): `staff.employees.read` e `staff.schedule.read` — Gerente e Governanta (`ALL`); `staff.schedule.read` `OWN` — Camareira, Manutenção e Garçom; a Recepção não tem nenhuma das duas.
- Catálogo: os códigos de `staff` citados já têm mensagem.
- `app`: a área "Checklists" (E03) é o molde de área nova (`Areas.kt`, `IMPLEMENTED_AREAS`, `AreaContent`, porta opcional no `ServerConnection`); `AreasAtaqueTest` e `LiveServerAtaqueCheck` são do testador e enumeram as áreas. `demo-seed`: `ChecklistSeeder` (E03) é o molde do seeder com a sessão do administrador, a porta no corpo do `AdminContext` e a linha própria no `SeedReport` (nunca `SeedItem`, por causa da seção 5.8 de `tests/test_roteiro_m1_ataque.sh`).

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2).
- Enums do contrato fechados (`kind`, `source`, `key`): valor fora vira `IncompatibleResponse` e cai no erro com "Tentar de novo"; `when` exaustivos.
- Agrupamento: por setor (na ordem do servidor; nome pelo `listDepartments`; sem `staff.employees.read` ou com a leitura falhando, "Setor"), e dentro do setor por turno (ordenado pela hora de início; título "<nome> · <início>–<fim>", com "(até o dia seguinte)" quando `crossesMidnight`), com os colaboradores em ordem de nome; `SWAP` aparece no turno com a marca "Troca"; folgas, faltas e férias numa seção "Ausências" do setor, com o rótulo do tipo. Horas `HH:mm`.
- Data: padrão a data operacional (`businessDay()`); "Dia anterior", "Próximo dia" e o campo de data (`DateInput`, dd/mm/aaaa; ilegível recusado no campo, sem rede); trocar a data recarrega; resposta de data antiga é descartada.
- Permissões efetivas pelo construtor (ADR 0013): a área aparece com `staff.schedule.read`; os nomes dos setores só com `staff.employees.read`; com escopo `OWN`, o servidor decide o que volta (a tela não filtra). O `403` mostra a mensagem do catálogo. Nenhuma tela lê o `me`.
- Seed: idempotente; turnos por nome e setor; colaboradores pelo `userId` (os ligados aos usuários semeados) ou pelo nome (os fictícios); as entradas da escala de hoje a hoje+13 gravadas de novo a cada execução (o servidor substitui); sessão do administrador; linha própria no `SeedReport` (nunca `SeedItem`); nomes fictícios, sem e-mail nem telefone.
- LGPD: nomes de colaboradores nunca vão a log nem a `toString`.
- Features não chamam o `sdk` (ADR 0008).
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: área "Escala"; "Dia anterior", "Próximo dia", "Data", "Hoje"; seção "Ausências"; tipos "Folga", "Falta", "Férias", marca "Troca"; vazio "Ninguém escalado nesta data."; "Tentar de novo".
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Script que lê `Areas.kt` ou o `SeedReport.kt` por texto: `bash tests/run.sh tests/test_roteiro_m1_ataque.sh tests/test_roteiro_m2_ataque.sh tests/test_roteiro_m3_ataque.sh tests/test_roteiro_m4_ataque.sh tests/test_roteiro_m5_ataque.sh tests/test_gate_m1_ataque.sh` continua verde. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` só o testador altera (inclusive `AreasAtaqueTest.kt` e `LiveServerAtaqueCheck.kt`, que enumeram as áreas, e o teste que trava o construtor do `AdminContext`); o orquestrador despacha o testador logo depois do desenvolvedor da Task 2 para adaptá-los; parâmetros novos entram no fim, com padrão.

## Review Focus

1. **Turno que atravessa a meia-noite e troca** (22:00–06:00; um `SWAP`): aparecem no turno certo, com "(até o dia seguinte)" e a marca "Troca". Teste na Task 2 (`overnightShiftAndSwapAreGroupedRight`).
2. **Data digitada fora do formato ou trocada rápido** ("31/02", texto; dois cliques em "Próximo dia"): recusa no campo sem rede; a resposta da data antiga é descartada. Teste na Task 2 (`dateIsParsedAndStaleResponsesDiscarded`).
3. **Sem `staff.employees.read`** (um papel só com `staff.schedule.read` `OWN`): os setores aparecem como "Setor" e a tela não quebra. Teste na Task 2 (`withoutEmployeesReadDepartmentsAreGeneric`).
4. **Seed executado duas vezes** (ou depois de um colaborador já existir com o usuário): nada duplicado, nenhum `409` derruba o seed. Teste na Task 1 (`staffSeedIsIdempotent`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-27).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008 e o 0013; não há `ARCHITECTURE.md`); não muda contrato público nem formato persistido (só consome operações do contrato fixado; o seed escreve pela API, como os outros); não toca persistência local; não muda fronteira de módulo (fachada nova no `core` e área nova no `app`, nos moldes da E03, já revisados; seeder no padrão revisado da E03); não traz peça nova de runtime.

---

### Task 1: A escala no `core` e o pessoal do seed

**Objetivo:** o `core` lê a escala de uma data, os setores e os turnos; o `demo-seed` cria turnos, colaboradores e a escala dos próximos 14 dias.

**Critérios de aceite:**
- `StaffFacadeTest.scheduleOfReadsEveryPage` (`from = to = a data`; todas as páginas; `List<ScheduleEntry>` do `core`, com `kind`, `employeeName`, `departmentId`, o turno com `start`/`end` em `LocalTime` e `crossesMidnight`; `400 SCHEDULE_PERIOD_INVALID` e `403` tipados), `departmentsReadEveryPage` (id e nome) e `shiftsReadEveryPage`.
- `timesAreParsedFromTheContract` (`"07:00:00"` e `"07:00"` → `LocalTime`; ilegível → `IncompatibleResponse`, sem o valor na mensagem).
- `toString` de `ScheduleEntry` sem o nome do colaborador.
- A fachada entra no `ZenyCore` como `core.staff`.
- `demo-seed`: `StaffGateway` (porta, em `seed/staff/`), `SdkStaffGateway` (em `seed/sdk/`) e `StaffSeeder`, ligados no corpo do `AdminContext` (sem mudar o construtor), com a sessão do administrador. Cria nos setores pré-carregados: Recepção "Manhã" 07:00–15:00 e "Noite" 23:00–07:00; Governança "Manhã" 07:00–15:00 e "Tarde" 13:00–21:00; Manutenção "Comercial" 08:00–17:00. Colaboradores: um por usuário semeado do modelo correspondente (Recepcionista na Recepção, Governanta na Governança, Gerente na Administração), ligados pelo `userId`, mais duas camareiras fictícias sem usuário ("Camareira Ana Demo", "Camareira Bia Demo") e um técnico fictício ("Técnico Caio Demo"). Escala de hoje (data operacional) a hoje+13: cada um no seu turno, com uma folga para a segunda camareira em hoje+1 e a Recepção "Noite" para um colaborador fictício da Recepção ("Recepcionista Noite Demo"). `staffSeedIsIdempotent` (Review Focus 4: a segunda execução não cria nada; `409` de nome de turno ou `USER_ALREADY_LINKED` tratados como "já existe" pela leitura). Linha própria no `SeedReport` ("Escala: N turnos, M colaboradores, K entradas"), nunca `SeedItem`.
- Verificação: grupo do `core` (`--tests '*Staff*'`), do `app` (`--tests '*Shell*'`) e do `demo-seed` (`--tests '*Staff*' --tests '*Seed*'`), verdes; os seis scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/StaffFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; `demo-seed/src/main/kotlin/com/zeny/desktop/seed/` (`staff/StaffGateway.kt`, `staff/StaffSeeder.kt`, `sdk/SdkStaffGateway.kt`, novos; `DemoSeed.kt`; `data/SeedReport.kt`); testes em `core/src/test/...` e `demo-seed/src/test/...`.

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: A área "Escala"

**Objetivo:** a área nova mostra a escala de uma data por setor e turno, com as ausências, e troca de data.

**Critérios de aceite:**
- Área: `Area.SCHEDULE("escala", "Escala", setOf("staff.schedule.read"))` em `Areas.kt`, logo depois de `CHECKLISTS` e antes de `MANAGEMENT`, e em `IMPLEMENTED_AREAS`; `AreaContent` chama `ScheduleArea(connection, sessionId, permissions)`; o desenvolvedor atualiza os testes dele que enumeram as áreas (`AreasTest`, `ShellStateTest`); os do testador ficam com o testador (Global Constraints).
- Porta: `ScheduleSource` (`ServerConnection.scheduleSource(): ScheduleSource? = null`; sem a porta, "Escala indisponível nesta conexão.") com `scheduleOf(date)`, `departments()` e `businessDay()`.
- `ScheduleStateTest`: `startsOnTheBusinessDate`; `groupsByDepartmentAndShift` (critério 1 da etapa: os colaboradores do turno em ordem de nome, os turnos pela hora de início, as ausências à parte); `overnightShiftAndSwapAreGroupedRight` (Review Focus 1); `dateIsParsedAndStaleResponsesDiscarded` (Review Focus 2); `changingTheDateReloads` (critério 2: "Dia anterior", "Próximo dia", "Hoje" e o campo); `withoutEmployeesReadDepartmentsAreGeneric` (Review Focus 3); vazio "Ninguém escalado nesta data."; erro com "Tentar de novo"; `toString` sem nomes.
- Telas (`ScheduleScreenTest`): `schedule-date`, `schedule-previous`, `schedule-next`, `schedule-today`, `error-date`, `schedule-department-<índice>`, `schedule-shift-<índice>-<índice>`, `schedule-person-<índice>-<índice>-<índice>`, `schedule-absences-<índice>`, `schedule-empty`, `schedule-retry`; teste de casca `ScheduleShellTest.scheduleAreaFollowsTheScheduleRead`.
- Ciclo de vida: o estado nasce no `ScheduleArea` com `remember(source, sessionId, permissions)` e fecha no `DisposableEffect`; o quadro fica vazio enquanto a sessão ativa não é a da casca.
- Verificação: grupo do `app` (`--tests '*Schedule*' --tests '*Shell*' --tests '*AppRoot*' --tests '*Areas*'`), verde (exceto os testes do testador que enumeram as áreas, que ele adapta em seguida); `bash tests/run.sh tests/test_roteiro_m1_ataque.sh`, verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/schedule/` (`ScheduleSource.kt`, `ScheduleState.kt`, `ScheduleScreen.kt`, `ScheduleText.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`; `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../schedule/` e a casca.

**Tamanho:** ~55 min; 7 arquivos de produção.

**Depende de:** Task 1 (`StaffFacade`, `ScheduleEntry`, `Department`).

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveScheduleCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, com `ZENY_LIVE_HOUSEKEEPER_*`; credenciais nunca impressas; com o opt-in, a escala vazia hoje falha com "rode o seed"): (1) pelo `ScheduleState` real da Governanta, a escala de hoje mostra os colaboradores do seed por setor e turno, iguais aos que a fachada lê da API (critério 1); (2) "Próximo dia" recarrega e mostra a folga da segunda camareira (critério 2). O orquestrador roda o seed antes e a verificação depois, guardando o XML.

## Interfaces

Produzidas pela Task 1:

```kotlin
// core.facade
enum class ScheduleKind { SHIFT, SWAP, DAY_OFF, ABSENCE, VACATION }
data class EntryShift(val id: String, val name: String, val start: LocalTime, val end: LocalTime, val crossesMidnight: Boolean)
data class ScheduleEntry(val id: String, val date: BusinessDate, val employeeId: String, val employeeName: String, val departmentId: String, val kind: ScheduleKind, val shift: EntryShift?, val note: String?)   // toString sem o nome
data class Department(val id: String, val name: String)   // o da E01 (TracesFacade) pode ser reaproveitado
class StaffFacade {
    suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry>
    suspend fun departments(): List<Department>
    suspend fun shifts(): List<ShiftResponse>
}
// ZenyCore: val staff: StaffFacade
// demo-seed: StaffGateway, SdkStaffGateway, StaffSeeder
```

Produzidas pela Task 2:

```kotlin
// app.schedule
interface ScheduleSource { suspend fun scheduleOf(date: BusinessDate): List<ScheduleEntry>; suspend fun departments(): List<Department>; suspend fun businessDay(): BusinessDay }
class ScheduleState(source: ScheduleSource, scope: CoroutineScope, permissions: Set<String>) { fun previous(); fun next(); fun today(); fun setDate(text: String); fun retry(); fun close() }
// app.shell: Area.SCHEDULE
```
