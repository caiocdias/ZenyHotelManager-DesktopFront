# M7 E10 — FNRH e trilha de auditoria — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` com TDD; os passos ficam com ele.

**Goal:** o administrador consulta a trilha de auditoria com filtros e cuida da FNRH pelo app: fila de envio com reenvio e encerramento, status da integração, configuração com a credencial só como "configurada", limpeza da credencial, CPF solicitante por usuário e domínios oficiais.

**Architecture:** duas fachadas novas no `core` (a única porta para o `sdk`): `AuditFacade` (`GET /api/v1/audit-entries`) e `FnrhFacade` (as operações da tag `FNRH`, usando o `FNRHApi` que o `ZenyCore` já tem). No `app`, duas seções novas da "Gestão": "Auditoria" e "FNRH" (abas "Fila de envio", "Configuração", "Solicitantes" e "Domínios"), seguindo os padrões dos cadastros da E01 a E07 (`RegistryVersion`, `SaveFailure`, `FieldInput`, `ExtensibleEnumLabels`, `CursorPager`). Nada muda no `sdk`, no `design` nem no `demo-seed`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (pin `c942a356df5f`), Ktor `MockEngine` nos testes do `core`, testes de estado e de UI Compose no `app`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E10 — FNRH e trilha de auditoria", e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §6.2 e §7. O workspace traz a seção da etapa em `etapa.md`. Referência do servidor (só leitura): notas do brain `ZenyHotelManager - Módulo fnrh` e `ZenyHotelManager - Auditoria` em `/mnt/c/Users/Caio/SecondBrain/20 Knowledge/`.

**Riscos:** dado pessoal ou segredo (senha do Serpro, CPF solicitante padrão e por usuário, valores mascarados da trilha); concorrência (`PUT /fnrh/settings` e `clear-credentials` com `If-Match` e `412`); parsing de entrada externa não confiável (o `before`/`after` livre da trilha, um objeto JSON de forma arbitrária).

> Não entram em `Riscos:` (ruling do orquestrador): autorização. O front não implementa regra de acesso; mostra as seções pelas permissões efetivas e trata o `403` do servidor. Nenhuma fatia é crítica.

## Revisão de arquitetura

Dispensada. Conferido: a etapa não cria nem contraria ADR (aplica os ADRs 0013, 0014 e 0016 como os cadastros anteriores), não quebra contrato público (só consome operações do pin), não faz migração, não muda fronteira de módulo (as duas fachadas ficam no `core`, as telas no `app`) e não traz peça nova de runtime (o WireMock da FNRH segue fora, pela ruling da rodada 2 do M0). A lacuna do contrato no CPF padrão (abaixo) é tratada no front e vira pedido `PF-11` ao servidor, sem mudar contrato.

## Global Constraints

- Nada de JSON ou `code` cru na tela; enum desconhecido do servidor aparece como "Outro (VALOR)" (`ExtensibleEnumLabels`), sem quebrar.
- `ETag` e `If-Match` em `PUT /fnrh/settings` e `POST /fnrh/settings/clear-credentials`; `412` tratado com o formulário relido e o aviso "A configuração mudou; relida".
- Permissões efetivas, com o servidor decidindo; o front trata o `403`. Chaves: `audit.read`, `fnrh.settings.manage` (configuração, limpeza, solicitantes e `refresh` dos domínios), `fnrh.domains.read`, `fnrh.submissions.read` (fila e status) e `fnrh.submissions.manage` (`retry` e `dismiss`).
- Segredos: a senha do Serpro e os CPFs digitados vão só no corpo da requisição; nunca em log, preferências nem campo pré-preenchido; o campo é esvaziado depois de gravar, na falha e na aprovação cancelada. A senha gravada aparece como "configurada" (`passwordSet`), o CPF lido como "configurado (final NN)", com os 2 dígitos que o servidor manda.
- **CPF padrão (lacuna do contrato, `PF-11`):** no pin, o `PUT /fnrh/settings` sem `defaultRequesterCpf` apaga o CPF padrão (`FnrhSettings.update` grava o que chega), e o `GET` só o devolve mascarado. Por isso, com um CPF padrão lido, gravar exige digitá-lo de novo ou marcar "Remover o CPF padrão"; a tela recusa no campo, sem rede, e nunca reenvia o mascarado.
- ADR 0016: no `PUT`, todo campo que a tela não edita vai com o valor lido (ambiente, usuário e `enabled`); a senha ausente mantém a atual (o contrato diz "Ausente: mantém a atual"), e a senha em branco não é enviada.
- ADR 0014: `enabled` e `environment` vão sempre explícitos.
- Cadastros são desativados, não apagados (o CPF solicitante por usuário se desativa).
- Ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- O servidor é só leitura; o commit fixado não muda.
- UI em pt-BR, código e identificadores em inglês.
- Verificação da tarefa, por módulo tocado: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, e no `app` também `:app:detektMain :app:detektTest` (o `:app:detekt` não faz a análise com tipos). Todo comando com `timeout` (Gradle: `timeout 1800`); nenhum laço de espera.

## Review Focus

1. Trilha com `before`/`after` arbitrário: objeto aninhado, lista, `null`, número, texto longo e `"***"` aparecem como linhas "campo: valor" (caminho com ponto, `[i]` nas listas), nunca como JSON cru; o `"***"` aparece como "•••" mascarado e nunca é tratado como valor; profundidade acima de 8 ou mais de 200 linhas por lado param com "… (mais campos)", sem travar.
2. Gravar a configuração com CPF padrão lido sem redigitar nem marcar "Remover" é recusado no campo, sem rede; o corpo nunca leva o CPF mascarado.
3. Ligar a integração (de desligada para ligada) pede confirmação com o aviso de que todo o acumulado da fila será enviado; cancelar não envia nada.
4. Na fila, `retry`/`dismiss` com `409 FNRH_SUBMISSION_NOT_RETRYABLE`/`NOT_DISMISSABLE` mostram a mensagem pt-BR e relêem a linha; o duplo clique manda uma requisição só.
5. Período da trilha com fim antes do início é recusado no campo; o dia final entra inteiro (o `to` exclusivo é o início do dia seguinte, no fuso do hotel).

Cada linha tem o teste na fatia dona (Critérios de aceite abaixo).

---

### Task 1: Gestão → Auditoria

**Objetivo:** a seção "Auditoria" da "Gestão", com `audit.read`: filtros por período, ator e recurso, a lista das entradas (mais recentes primeiro, "Carregar mais" pelo cursor) e o detalhe de cada uma com os valores antes e depois, mascarados como o servidor manda.

**Critérios de aceite:**
- Fachada: os filtros vão exatamente nos parâmetros (`userId`, `entityType`, `entityId` só com `entityType`, `from` e `to` em UTC), e a página traz o `nextCursor`. Teste: `AuditFacadeTest` (`filtersGoInTheQuery`, `entityIdWithoutTypeIsRefusedBeforeNetwork` com `LocalValidationException`, `nextCursorComesBack`).
- Período (Review Focus 5): datas locais `dd/MM/aaaa` convertidas pelo fuso do hotel (o mesmo `hotelZone()` de `ArchiveState`); o `to` é o início do dia seguinte ao fim; fim antes do início é recusado no campo, sem rede. Teste: `AuditStateTest` (`periodUsesTheHotelZoneAndIncludesTheLastDay`, `endBeforeStartIsRefusedWithoutNetwork`).
- Ator: escolha entre os usuários (`AccessFacade.users()`, E05) ou "Sistema"; a linha mostra o nome (por `UserNames`) e, sem nome, "Usuário removido". Recurso: o tipo da entidade numa lista com rótulo pt-BR dos tipos conhecidos e id opcional. Teste: `AuditStateTest.actorAndResourceFiltersReachTheSource`.
- Rótulos: ação (`<módulo>.<entidade>.<verbo>`) com rótulo pt-BR para as ações conhecidas (pelo menos `guests.documents.reveal` → "Revelação de documento" e as de `iam.*`, `fnrh.*` e `hotel.*` que o servidor grava) e, para a desconhecida, "<rótulo do módulo, de `RolesText`> · Outra ação (CÓDIGO)"; resultado `SUCCEEDED`/`REJECTED` → "Concluída"/"Recusada", com a mensagem pt-BR do `errorCode` pelo `ErrorCatalog`. Teste: `AuditTextTest` (`knownActionHasPortugueseLabel`, `unknownActionFallsBackWithModuleLabel`, `rejectedShowsTheCatalogMessage`).
- Valores antes e depois (Review Focus 1, `Riscos:` parsing): `AuditValues.flatten(json): List<AuditValueLine>`. Teste: `AuditValuesTest` (`nestedObjectsAndListsBecomeDottedPaths`, `maskedValueStaysMasked`, `nullAndNumbersAreShownAsText`, `deepOrHugeObjectsAreTruncated`).
- Critério 3 da etapa: a revelação de documento do M5 aparece com os valores mascarados como vieram. Teste: `AuditStateTest.documentRevealShowsMaskedValues` (entrada `guests.documents.reveal` com `after` contendo `"***"`); ao vivo, na inspeção do fechamento.
- Visibilidade: a seção aparece só com `audit.read`; `audit.read` passa a abrir a área "Gestão"; `403` mostra a mensagem pt-BR. Teste: `ManagementAreaTest` (seção por permissão) e `AreasTest`.
- Verificação da tarefa: trios do `core` (`--tests '*AuditFacade*'`) e do `app` (`--tests '*Audit*' --tests '*ManagementArea*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/AuditFacade.kt` (novo), `core/.../ZenyCore.kt` (`Apis.audit` com a `AuditApi` gerada e `ZenyCore.audit`); `app/.../management/` (novos: `AuditSource.kt`, `AuditState.kt`, `AuditScreen.kt`, `AuditText.kt`, `AuditValues.kt`), `ManagementArea.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; testes correspondentes.

**Tamanho:** ~45 min; 9 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `class AuditFacade` (em `ZenyCore.audit`): `suspend fun entries(filter: AuditFilter, cursor: String?, limit: Int = 50): AuditPage`.
- `data class AuditFilter(val userId: String?, val entityType: String?, val entityId: String?, val from: Instant?, val to: Instant?)`; `data class AuditPage(val items: List<AuditEntryResponse>, val nextCursor: String?)`.
- `interface AuditSource` no `app` (`entries`, `users`, `userNames`, `hotelZone`), `ServerConnection.auditSource(): AuditSource?`.

### Task 2: Gestão → FNRH: fila de envio e status

**Objetivo:** a seção "FNRH" da "Gestão" com a aba "Fila de envio": o status da integração no topo e as submissões por situação, com os erros por campo das `INVALID`, `retry` e `dismiss` nas `FAILED` e `INVALID`, e o código da reserva abrindo o detalhe dela (M2 E01) ao lado, como nas pendências do fechamento.

**Critérios de aceite:**
- Fachada: `status()`, `submissions(status, cursor, limit)`, `retry(id)` e `dismiss(id)`. Teste: `FnrhFacadeTest` (`submissionsFilterByStatus`, `retryAndDismissPostToTheSubmission`).
- Status (critério 1 da etapa, H2): "Não configurada" / "Configurada, desligada" / "Ligada", o ambiente em pt-BR ("Homologação", "Produção", "Outro (X)"), último sucesso e última falha com o resultado em pt-BR; "não configurada" aparece como estado esperado, sem erro. Teste: `FnrhQueueStateTest.notConfiguredStatusIsAnExpectedState`.
- Fila (critério 4 da etapa): filtro por situação (todas, `PENDING`, `SENT`, `FAILED`, `INVALID`, `CANCELLED`, `DISMISSED`), cursor com "Carregar mais"; operação, situação e falha em pt-BR com rótulos próprios para `NO_SHOW` e `REMOTE_NO_SHOW`; valor desconhecido "Outro (VALOR)". Reaproveitar os rótulos de `EndOfDayText` movendo-os para um `FnrhText` compartilhado (o fechamento passa a usá-lo), sem duplicar. Teste: `FnrhTextTest` (`operationsStatusesAndFailuresInPortuguese`, `unknownValueShowsOther`) e `FnrhQueueStateTest.filterByStatusReloadsFromTheFirstPage`.
- Erros das `INVALID`: cada erro mostra o campo e o motivo em pt-BR (rótulos para os campos e códigos do `FnrhLocalValidator` do servidor; desconhecido "Outro (X)"); o erro neutro `person.sensitiveData` mostra "Dados sensíveis do hóspede incompletos ou inválidos: abra o perfil do hóspede pela reserva", sem adivinhar o campo. Teste: `FnrhQueueStateTest.invalidErrorsShowFieldAndReason` e `sensitiveDataErrorPointsToTheGuestProfile`.
- `retry`/`dismiss` (critério 5 e Review Focus 4): só nas `FAILED` e `INVALID` e só com `fnrh.submissions.manage`; o sucesso troca a linha pela resposta; `409 FNRH_SUBMISSION_NOT_RETRYABLE`/`NOT_DISMISSABLE` mostram a mensagem pt-BR e relêem a página; o duplo clique manda uma requisição só. Teste: `FnrhQueueStateTest` (`retryFailedReturnsToPending`, `dismissInvalidBecomesDismissed`, `notRetryableRefusalShowsPortugueseAndReloads`, `doubleClickSendsOneRequest`) com repositório falso.
- Reserva: o código abre o `ReservationDetailPanel` ao lado, com `reservations.reservations.read`; sem ela, o código aparece sem clique. Teste: `FnrhQueueScreenTest.reservationCodeOpensTheDetailWithPermission`.
- Visibilidade: a seção "FNRH" aparece com `fnrh.submissions.read` ou `fnrh.settings.manage`; a aba "Fila de envio" só com `fnrh.submissions.read`; `fnrh.settings.manage`, `fnrh.submissions.read` e `fnrh.submissions.manage` abrem a área "Gestão". Teste: `ManagementAreaTest` e `AreasTest`.
- Ao vivo (critério 4 contra o seed): `LiveFnrhCheck`, no molde de `LiveEndOfDayCheck` (ligado por `ZENY_LIVE_FNRH=1`, pulado sem ele), confere que a fila do `zeny-front` traz submissões `PENDING` de check-in com os rótulos pt-BR.
- Verificação da tarefa: trios do `core` (`--tests '*FnrhFacade*'`) e do `app` (`--tests '*Fnrh*' --tests '*EndOfDay*' --tests '*ManagementArea*' --tests '*Areas*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/FnrhFacade.kt` (novo), `core/.../ZenyCore.kt`; `app/.../management/` (novos: `FnrhSection.kt`, `FnrhSource.kt`, `FnrhQueueState.kt`, `FnrhQueueScreen.kt`, `FnrhText.kt`), `ManagementArea.kt`, `app/.../endofday/EndOfDayText.kt`, `app/.../session/ServerConnection.kt`, `app/.../shell/Areas.kt`; testes correspondentes.

**Tamanho:** ~55 min; 10 arquivos de produção.

**Depende de:** Task 1 (as edições em `ManagementArea.kt`, `Areas.kt` e `ServerConnection.kt` vêm em série).

**Interfaces (produz):**
- `class FnrhFacade` (em `ZenyCore.fnrh`; o `Apis.fnrh` gerado continua como está): `suspend fun status(): FnrhStatusResponse`, `suspend fun submissions(status: FnrhSubmissionStatus?, cursor: String?, limit: Int = 50): FnrhSubmissionPage`, `suspend fun retry(id: String): FnrhSubmissionResponse`, `suspend fun dismiss(id: String): FnrhSubmissionResponse`.
- `data class FnrhSubmissionPage(val items: List<FnrhSubmissionResponse>, val nextCursor: String?)`.
- `interface FnrhSource` no `app` (as operações acima, crescendo na Task 3), `ServerConnection.fnrhSource(): FnrhSource?`.
- `FnrhSection(source, detail, sessionId, permissions)` com as abas; `FnrhText` com `environment`, `outcome`, `operation`, `status`, `failure`, `errorField`, `errorCode`.

### Task 3: Gestão → FNRH: configuração, limpeza, solicitantes e domínios

**Objetivo:** as abas "Configuração" (ambiente, usuário, senha, CPF padrão, liga e desliga, "Limpar credencial"), "Solicitantes" (CPF por usuário: definir, trocar e desativar) e "Domínios" (atualizar do Serpro com a contagem e ver os valores de cada domínio), todas com `fnrh.settings.manage`, salvo a leitura dos domínios (`fnrh.domains.read`).

**Critérios de aceite:**
- Fachada: `settings()` com `ETag`, `updateSettings(etag, input)` com `If-Match`, `clearCredentials(etag)` com `If-Match`, `requesters()`, `setRequester(userId, cpf)`, `deactivateRequester(userId)`, `domainValues(domain)` e `refreshDomains()`. Teste: `FnrhFacadeTest` (`updateSendsIfMatchAndExplicitEnabledAndEnvironment`, `absentPasswordIsOmitted`, `clearCredentialsSendsIfMatch`).
- Credencial nunca em claro (critério 2): a senha aparece como "configurada" e o campo nasce vazio; o CPF lido como "configurado (final NN)"; depois de gravar, na falha e na aprovação cancelada, senha e CPF digitados somem do estado. Teste: `FnrhSettingsStateTest` (`passwordIsNeverPrefilled`, `typedSecretsAreClearedAfterSaveFailureAndCancel`) e `FnrhSettingsStateTest.secretsNeverReachLogsOrPreferences`, no molde de `UsersStateTest.secretsNeverReachLogsOrPreferences` (conexão real contra servidor HTTP local e `PreferencesSettings` num nó temporário).
- CPF padrão (Review Focus 2, `PF-11`): com CPF lido, gravar sem redigitar nem marcar "Remover o CPF padrão" é recusado no campo, sem rede; com "Remover", vai `null`; o mascarado nunca vai no corpo. Teste: `FnrhSettingsStateTest` (`readCpfMustBeRetypedOrRemoved`, `maskedCpfIsNeverSent`).
- Ligar (Review Focus 3): de desligada para ligada pede confirmação "Ao ligar, todos os envios acumulados na fila serão enviados à FNRH"; cancelar não envia. `422 FNRH_SETTINGS_INCOMPLETE`, `422 FNRH_PASSWORD_REQUIRED_FOR_ENVIRONMENT_CHANGE` e `400` no campo (`defaultRequesterCpf`, `username`, `password`) aparecem em pt-BR no campo ou no formulário. Teste: `FnrhSettingsStateTest` (`enablingAsksConfirmationAboutTheBacklog`, `incompleteAndEnvironmentChangeRefusalsInPortuguese`, `fieldErrorsMarkTheField`).
- Critério 1: gravar sem credencial real (desligada) relê o status e mostra o que o servidor devolver, em pt-BR. Teste: `FnrhSettingsStateTest.saveRereadsTheStatus`.
- "Limpar credencial" (critério 6): confirmação explícita, `If-Match`; `412` relê a configuração e avisa; depois dela, o status relido mostra a integração desligada. Teste: `FnrhSettingsStateTest` (`clearAsksConfirmationAndSendsIfMatch`, `clearPreconditionFailedRereadsAndWarns`, `afterClearStatusShowsDisabled`).
- Solicitantes: a lista junta o CPF mascarado ao nome do usuário (`UserNames`; sem nome, "Usuário removido"); definir escolhe o usuário entre os de `AccessFacade.users()` e digita o CPF (11 dígitos ou com pontuação, recusado no campo sem rede; `400 INVALID_FORMAT` no campo); desativar pede confirmação ("apaga o CPF deste usuário"); `404 FNRH_REQUESTER_NOT_FOUND` em pt-BR e relê. Teste: `FnrhRequestersStateTest` (`setRequesterSendsDigitsAndClearsTheField`, `invalidCpfIsRefusedWithoutNetwork`, `deactivateAsksConfirmationAndRereads`).
- Domínios: os dez domínios com nome pt-BR ("Meios de transporte", "Motivos da viagem", …); a lista mostra o rótulo de cada valor; "Atualizar do Serpro" (só com `fnrh.settings.manage`) mostra a contagem por domínio, e `422 FNRH_NOT_CONFIGURED`, `422 FNRH_CREDENTIALS_REJECTED`, `503 FNRH_UNAVAILABLE` e `502 FNRH_REJECTED` aparecem em pt-BR, sem mudar a lista. Teste: `FnrhDomainsStateTest` (`refreshShowsCountsPerDomain`, `refreshRefusalKeepsTheValues`).
- A recusa `403` em qualquer aba mostra a mensagem pt-BR; `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- Verificação da tarefa: trios do `core` (`--tests '*FnrhFacade*'`) e do `app` (`--tests '*Fnrh*' --tests '*ManagementArea*'`), com `:app:detektMain :app:detektTest`.

**Áreas tocadas:** `core/.../facade/FnrhFacade.kt`; `app/.../management/` (novos: `FnrhSettingsState.kt`, `FnrhSettingsScreen.kt`, `FnrhRequestersState.kt`, `FnrhRequestersScreen.kt`, `FnrhDomainsState.kt`, `FnrhDomainsScreen.kt`), `FnrhSection.kt`, `FnrhSource.kt`, `FnrhText.kt`, `app/.../session/ServerConnection.kt`; testes correspondentes.

**Tamanho:** ~60 min; 11 arquivos de produção.

**Depende de:** Task 2 (`FnrhFacade`, `FnrhSource`, `FnrhSection` e `FnrhText`).

**Interfaces (produz):**
- Na `FnrhFacade`: `suspend fun settings(): RegistryVersion<FnrhSettingsResponse>`, `suspend fun updateSettings(etag: String, input: FnrhSettingsInput): RegistryVersion<FnrhSettingsResponse>`, `suspend fun clearCredentials(etag: String): RegistryVersion<FnrhSettingsResponse>`, `suspend fun requesters(): List<FnrhRequesterResponse>`, `suspend fun setRequester(userId: String, cpf: String): FnrhRequesterResponse`, `suspend fun deactivateRequester(userId: String)`, `suspend fun domainValues(domain: String): List<FnrhDomainValueResponse>`, `suspend fun refreshDomains(): FnrhDomainsRefreshResponse`.
- `data class FnrhSettingsInput(val environment: FnrhEnvironment, val username: String?, val password: String?, val defaultRequesterCpf: String?, val enabled: Boolean)` (`password` nula = omitida; `defaultRequesterCpf` nula = remover).
