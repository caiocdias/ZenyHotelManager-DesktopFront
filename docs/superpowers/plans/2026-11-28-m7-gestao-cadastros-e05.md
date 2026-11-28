# M7 E05 — Usuários, roles e sessões — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o administrador gerencia o acesso pelo app, na "Gestão": cria e edita usuários, atribui perfis de acesso (roles), redefine senha e PIN, desativa e reativa usuários e revoga as sessões deles; cria, edita, duplica, desativa e reativa perfis num editor de concessões com escopo e limites; e todo usuário vê e revoga as próprias sessões.

**Architecture:** uma fachada nova no `core`, `AccessFacade`, é a única porta para `/users`, `/roles`, `/permissions` e `/auth/sessions` (ADR 0008), com as escritas sensíveis pelo `approvableWithoutKey` (nenhuma tem `Idempotency-Key`; todas aceitam `X-Approval-Token`). No `app`, a "Gestão" ganha as seções "Perfis de acesso" e "Usuários", no padrão `*Source`/`*State`/`*Screen`/`*Text` e com o `SaveFailure.kt` da E06/E01; a casca ganha "Minhas sessões" ao lado de "Sair". O front não decide nenhuma regra de delegação: oferece para concessão nova só as permissões efetivas da sessão (ADR 0013) e mostra a recusa do servidor.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), Ktor (engine `Java`), SDK gerado (`sdk`), JUnit 5, Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E05 — Usuários, roles e sessões" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7; ADR 0008 (fronteira `core`/`sdk`), ADR 0013 (fonte única de permissões por sessão), ADR 0014 (campos com padrão sempre explícitos), ADR 0015 (tarefas de governança sem a camareira no desktop) e ADR 0016 (alteração reenvia o valor lido). Contrato: `api/openapi.yaml`, operações `listUsers`/`createUser`/`getUser`/`updateUser`/`deactivateUser`/`reactivateUser`/`resetUserPassword`/`resetUserPin`/`setUserRoles`/`listUserSessions`/`revokeUserSession`, `listRoles`/`createRole`/`getRole`/`updateRole`/`duplicateRole`/`deactivateRole`/`reactivateRole`, `listPermissions`, `listMySessions`/`revokeMySession`; schemas `CreateUserRequest`, `UpdateUserRequest`, `UserResponse`, `UserRoleResponse`, `ResetPasswordRequest`, `ResetPinRequest`, `SetUserRolesRequest`, `SessionResponse`, `RoleRequest`, `RoleResponse`, `RoleGrantRequest`, `RoleGrantResponse`, `LimitRequest`, `LimitValueResponse`, `DuplicateRoleRequest`, `PermissionResponse`, `LimitDefinitionResponse`.

**Riscos:** autenticação ou autorização (o editor de concessões, a atribuição de perfis, a revogação de sessões, a redefinição de senha e PIN, e as seções da "Gestão" por permissão); dado pessoal ou segredo (senha provisória e PIN digitados, que não podem ir a log, preferências nem campo pré-preenchido).

## Fatos do código, conferidos em 2026-11-28

- Nenhuma fachada do `core` cobre a administração de acesso. `AccountFacade` (`core/.../facade/Facades.kt`) só tem `me()` (códigos das permissões efetivas) e `userNames()` (lê `listUsers` página a página, para nomes). `ApprovalFacade` e os ajudantes `approvable`/`approvableWithoutKey` estão em `core/.../facade/Approval.kt`; `RateRegistryFacade.setDerivation` é o exemplo de escrita sem chave que devolve `ApprovableAction<T>`, e `RatePlanDerivationState`/`RatePlanDerivationDialog` (`app/.../management/`) são o exemplo de state que passa pelo `ApprovalCoordinator` (`app/.../approval/`). `RegistryVersion<T>(value, etag)` e o `versionOf` (sem `ETag` → `ApiError.IncompatibleResponse`) existem nas fachadas de cadastro (`RateRegistryFacade`, `RoomRegistryFacade`).
- O `ErrorCatalog` (`core/.../error/ErrorCatalog.kt:368-378`) já tem em pt-BR `LOGIN_ALREADY_IN_USE`, `ADMINISTRATOR_REQUIRED`, `LAST_ADMINISTRATOR`, `GRANT_EXCEEDS_OWN_PERMISSIONS`, `INVALID_GRANT`, `UNKNOWN_PERMISSION`, `UNKNOWN_ROLE`, `ROLE_NAME_ALREADY_IN_USE`, `SYSTEM_ROLE_IMMUTABLE`, `SESSION_NOT_FOUND`, e `REFRESH_TOKEN_INVALID`/`REFRESH_TOKEN_REUSED` (linhas 42-43). `USER_NOT_FOUND` e `ROLE_NOT_FOUND` precisam ser conferidos e, se faltarem, entram.
- Sessão encerrada: o `Authenticator` (`core/.../session/Authenticator.kt`) trata o `401` do refresh limpando o `TokenStore` e chamando `onSessionEnded`, e o `SessionManager` passa a `SessionState.Ended`, que a casca leva ao login. A revogação pelo servidor (o refresh token deixa de valer; o access vence em até 15 min) cai nesse caminho.
- Servidor (só leitura, `iam/application/Authentication.kt`): a sessão é única por (usuário, dispositivo); um novo login do mesmo usuário no mesmo `deviceId` revoga a sessão anterior (`REPLACED_BY_LOGIN`). O `deviceId` vem de `LocalSettings`. Na inspeção com duas janelas, cada janela entra com um usuário diferente.
- H1 confirmada: `PermissionResponse.description` vem do servidor em pt-BR (ex.: "Consultar a configuração da governança: tipos de limpeza e créditos"); o `module` vem como código (`iam`, `housekeeping`, …) e precisa de rótulo no front.
- `MeResponse.permissions` traz `code`, `scope` e `limits`, mas o `Me` do `core` guarda só os códigos (ADR 0013); a sessão do app conhece só os códigos efetivos.
- `Area.MANAGEMENT` (`app/.../shell/Areas.kt`) já abre com `iam.users.manage` e `iam.roles.manage`. `ManagementArea.kt` monta as seções ("Hotel", "UHs", "Tarifas") por permissão de leitura.
- `ShellScreen.kt:107` tem o botão "Sair"; a troca de senha do primeiro login está em `app/.../login/LoginScreens.kt` (campos mascarados).
- `docs/demo/roteiro-inauguracao.md:60`: a linha "Usuários e roles" diz "tela da etapa E05 do recorte (quando concluída) ou carga inicial (E17)".
- O `demo-seed` cria usuários e roles pelos próprios gateways do SDK (`demo-seed/.../people/`, `.../load/`), sem usar fachada do `core` para isso.

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru na tela (módulo, modelo de role, escopo e unidade de limite por rótulo em pt-BR; valor desconhecido mostrado como "Outro (<valor>)" e preservado no reenvio); `ETag` e `If-Match` com `412` tratado; permissões efetivas da sessão (ADR 0013), com o servidor decidindo e o `403` tratado.
- Autorização: o front nunca decide regra de delegação nem de escopo. Concessão nova só pode ser marcada para uma permissão que está nas permissões efetivas da sessão; as outras aparecem desabilitadas com "Você não tem esta permissão". Escopo e limite acima dos próprios: o servidor recusa (`403 GRANT_EXCEEDS_OWN_PERMISSIONS`) e a tela mostra a mensagem do catálogo, mantendo o formulário.
- Permissões das seções: "Perfis de acesso" aparece com `iam.roles.read`; criar, editar, duplicar, desativar e reativar exigem `iam.roles.manage`; o editor de concessões precisa de `iam.permissions.read` (sem ela, o perfil abre só leitura, com o aviso "Sem acesso ao catálogo de permissões"). "Usuários" aparece com `iam.users.read`; escritas exigem `iam.users.manage`; as sessões de um usuário exigem `iam.sessions.manage`; a escolha de perfis precisa de `iam.roles.read` (sem ela, os perfis do usuário aparecem só leitura). Sem a permissão, nenhum botão de escrita. "Minhas sessões" vale para todo usuário logado. `Area.MANAGEMENT` não muda.
- Alteração por substituição (ADR 0016): `updateRole` manda nome, descrição e o conjunto inteiro de concessões; toda concessão que a tela não mudou vai com permissão, escopo e limites exatamente como lidos, inclusive as de permissões que a sessão não tem (que aparecem só leitura e não podem ser desmarcadas por quem não as tem). `setUserRoles` manda o conjunto inteiro, com os perfis lidos, inclusive os inativos ainda atribuídos. `updateUser` manda só `name` (o login não muda).
- Limites (ADR 0014): toda concessão vai com uma entrada para cada chave que a permissão declara no catálogo (`LimitDefinitionResponse.key`), com exatamente um de `max` ou `unlimited: true`; nunca chave omitida. Concessão nova nasce com `max = "0"` em cada chave (o que o servidor faria com a omitida), mostrado como "Teto 0". Validação local antes da rede: `max` casa `\d{1,14}(\.\d{1,4})?`; `MONEY` até 2 casas (rótulo "R$"); `PERCENT` de 0 a 100, até 4 casas (rótulo "%"); `QUANTITY` inteiro (rótulo "quantidade"); a mensagem não repete o valor digitado.
- Escopo: o seletor oferece só os `scopes` da permissão no catálogo ("Só os próprios registros" para `OWN`, "Todos" para `ALL`); concessão nova nasce em `ALL` se suportado, senão no primeiro. Para `housekeeping.tasks.execute` em `OWN`, o editor mostra "No escopo 'Só os próprios registros', vale no app da camareira: no desktop, as tarefas não aparecem." (ADR 0015). Ao marcar `housekeeping.damages.manage`, o editor avisa "Esta permissão lança danos na conta do hóspede sem precisar de billing.postings.create." com o rótulo da permissão no lugar do código, se houver.
- Edição: abrir a edição lê `GET /{id}` para ter o `ETag`; salvar manda `If-Match` e a resposta (com o novo `ETag`) vira a versão atual, também entre `updateUser` e `setUserRoles` do mesmo usuário. `412`: a mensagem de `ApiError.PreconditionFailed` e "Recarregar", que relê e descarta a edição; nenhuma regravação automática.
- Aprovação: escrita recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1 (`ApprovalCoordinator`) e repete uma vez com o token; o PIN do aprovador segue as regras do M1.
- Segredos: senha provisória e PIN (do usuário e do aprovador) vão só no corpo da requisição. Nunca em log, `LocalSettings`/preferências, `toString` (os inputs do `core` e os states mascaram como o `ApprovalInput`), nem em campo pré-preenchido: os campos são mascarados, têm confirmação, e são esvaziados no sucesso, ao fechar o diálogo, na troca de sessão e na recusa do servidor (o resto do formulário fica). A mensagem de validação não repete o valor.
- Validação local, sem o valor na mensagem: login 3 a 100 caracteres em `[A-Za-z0-9._@+-]`; nome do usuário 1 a 200; senha 12 a 128 com confirmação igual; PIN `\d{4,8}` com confirmação igual (opcional na criação); nome do perfil 1 a 100; descrição do perfil até 500 (vazia vale, vai `""`); até 500 concessões e até 50 perfis por usuário.
- Criar e duplicar: botão desabilitado enquanto o envio está em voo (um clique, uma requisição; o contrato não tem `Idempotency-Key`); depois do sucesso, a lista é relida.
- Exclusão: nada é apagado; usuários e perfis só são desativados e reativados, com confirmação. A role de sistema Administrador (`systemRole`) aparece marcada "do sistema", sem editar nem desativar (o servidor também recusa com `422 SYSTEM_ROLE_IMMUTABLE`).
- Sessões: listas com dispositivo, criação, último uso e validade em data e hora do hotel; a sessão corrente (`current`) aparece como "Esta sessão" e não tem "Revogar" (para encerrá-la, "Sair"); revogar pede confirmação e relê a lista.
- Fora de escopo: qualquer regra de delegação no cliente; histórico e auditoria de acesso (E10); exportação.
- Nenhuma dependência nova. Verificação rápida: `timeout 1200 ./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`; e `:demo-seed:compileKotlin :demo-seed:ktlintCheck :demo-seed:detektMain :demo-seed:detektTest` se um tipo público do `core` que o seed usa mudar); doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- UI e docs em pt-BR; código e identificadores em inglês. O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.
- Arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `tests/*_ataque.sh`) só o testador altera; o desenvolvedor para com DONE_WITH_CONCERNS se precisar mexer num deles.

## Review Focus

1. **Editar um perfil sem tocar numa concessão**: o `PUT` reenvia escopo e limites exatamente como lidos (com `unlimited: true` e com `max`), inclusive a concessão de uma permissão que a sessão não tem; nenhuma chave de limite some (chave omitida vira teto zero no servidor). Teste na Task 2 (`editKeepsUntouchedGrantsScopesAndLimits`).
2. **Concessão nova e valor de limite**: cada chave declarada vai explícita (`max = "0"` por padrão), e o valor segue a unidade (`MONEY` "10.555", `PERCENT` "100.5" e `QUANTITY` "1.5" são erro local, sem rede). Testes na Task 2 (`newGrantSendsEveryDeclaredLimitKey`, `limitValueFollowsTheUnit`).
3. **Gerente concedendo o que não tem**: a permissão fora das efetivas não é marcável; escopo ou limite acima dos próprios recebe `403 GRANT_EXCEEDS_OWN_PERMISSIONS` em pt-BR e o formulário fica. Testes na Task 2 (`permissionOutsideOwnIsNotGrantable`, `grantExceedingOwnShowsTheRefusal`) e na Task 3 (`roleExceedingOwnShowsTheRefusal`).
4. **Senha e PIN digitados vazando**: nem em `toString`, nem em `LocalSettings`, nem na saída de log, nem em campo pré-preenchido ao reabrir o diálogo, inclusive depois de uma recusa do servidor. Testes na Task 1 (`secretInputsAreMaskedInToString`) e na Task 3 (`secretsNeverReachLogsOrPreferences`, `secretFieldsAreClearedAfterRefusalAndClose`).
5. **Último administrador e ação sensível**: desativar o último administrador ativo mostra `409 LAST_ADMINISTRATOR` em pt-BR e o usuário continua ativo; uma escrita com `APPROVAL_REQUIRED` abre o diálogo do M1 e repete uma única vez com o token. Testes na Task 3 (`deactivatingTheLastAdministratorShowsTheRefusal`) e na Task 2 (`approvalRequiredRetriesOnceWithTheToken`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-28).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008 — a fachada nova fica no `core`, única porta para o `sdk` —, o 0013 — o front oferece só as permissões efetivas da sessão, sem guardar escopo nem limite próprio —, o 0014, o 0015 e o 0016; não há `ARCHITECTURE.md` no front); não quebra contrato público (só consome operações que já existem no contrato fixado; nada persistido no front muda); não toca migração; não muda fronteira de módulo (fachada no `core`, telas no `app`, seções novas na "Gestão" que já existe e uma ação nova na casca); não traz peça nova de runtime nem dependência. O mapa de rótulos dos módulos em pt-BR (H1) é texto de tela, no padrão dos `*Text.kt`.

---

### Task 1: Fachada de acesso e "Minhas sessões"

**Objetivo:** o `core` passa a ter a `AccessFacade` com as 21 operações de usuários, perfis, catálogo e sessões; a casca ganha "Minhas sessões" ao lado de "Sair", onde todo usuário vê as próprias sessões e revoga as outras; a sessão revogada por outra janela leva esta ao login no próximo refresh.

**Critérios de aceite:**
- `AccessFacadeTest` (`core/src/test/.../facade/`, com o `MockEngine` dos testes de fachada existentes):
  - `listsReadEveryPage`: `users()`, `roles()`, `permissions()`, `mySessions()` e `userSessions(id)` leem todas as páginas com `limit=200`;
  - `readOneCarriesTheEtag`: `user(id)` e `role(id)` devolvem valor e `ETag`; sem `ETag` → `ApiError.IncompatibleResponse`;
  - `updateRoleSendsTheWholeGrantSet`: `If-Match`, nome, descrição e cada concessão com permissão, escopo e limites (com `max` ou `unlimited: true`, nunca os dois) como no input; `412` → `ApiError.PreconditionFailed`;
  - `setRolesAndUpdateUserSendIfMatch`: os dois mandam `If-Match` e devolvem a nova versão;
  - `createUserSendsOptionalPinAsNullAndRoleIdsExplicitly`: `pin` ausente vai `null`, `roleIds` vazio vai `[]`;
  - `sensitiveWritesAreApprovable`: as 12 escritas de usuário e perfil devolvem `ApprovableAction`; `run(token)` manda `X-Approval-Token` e nenhuma manda `Idempotency-Key`;
  - `revokeSessionsReturnUnit`: `revokeMySession` e `revokeUserSession` aceitam o `204`; `id` que não é UUID → `IllegalArgumentException` antes da rede;
  - `secretInputsAreMaskedInToString` (Review Focus 4): `CreateUserInput`, `PasswordReset` e `PinReset` não mostram senha nem PIN no `toString`.
- `MySessionsStateTest` (`app/src/test/.../account/`), com um `MySessionsSource` falso:
  - `listsSessionsNewestFirstWithTheCurrentMarked`: a corrente como "Esta sessão", sem "Revogar";
  - `revokeAsksConfirmationAndReloads`;
  - `revokeOfAGoneSessionShowsTheMessage`: `404 SESSION_NOT_FOUND` em pt-BR e a lista relida;
  - `datesAreShownInTheHotelZone`.
- `ShellScreenTest` (ou o teste existente da casca): "Minhas sessões" aparece para qualquer sessão ativa, sem exigir permissão.
- Revogação (critério 4 da etapa): um teste do `core` (`AuthenticatorTest` existente citado no relatório, ou novo `revokedSessionEndsOnTheNextRefresh`) prova que o refresh recusado com `401 REFRESH_TOKEN_INVALID` leva a `SessionState.Ended` e limpa o `TokenStore`, e um teste do `app` (existente citado ou novo) prova que `Ended` mostra o login com a mensagem do catálogo.
- Verificação da tarefa: os trios da verificação rápida para `core` (`*AccessFacade*`, `*Authenticator*`, `*SessionManager*`, `*ErrorCatalog*`) e `app` (`*MySessions*`, `*Shell*`, `*AppRoot*`).

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/AccessFacade.kt` (novo), `core/.../ZenyCore.kt` (expõe `access`), `core/.../error/ErrorCatalog.kt` (códigos que faltarem); `app/src/main/kotlin/com/zeny/desktop/app/account/` (novo: `MySessionsSource.kt`, `MySessionsState.kt`, `MySessionsDialog.kt`, `AccessText.kt` com os rótulos comuns de sessão e data), `app/.../shell/ShellScreen.kt`, `app/.../AppRoot.kt` (abre o diálogo), `app/.../session/ServerConnection.kt` (implementa as `*Source` desta etapa); testes em `core/src/test/.../facade/`, `.../session/` e `app/src/test/.../{account,shell}/`.

**Tamanho:** ~55 min; 9 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para as Tasks 2 e 3):**
- `core`, em `AccessFacade` (`ZenyCore.access`):
  - leitura: `suspend fun permissions(): List<PermissionResponse>`, `suspend fun roles(): List<RoleResponse>`, `suspend fun role(id: String): RegistryVersion<RoleResponse>`, `suspend fun users(): List<UserResponse>`, `suspend fun user(id: String): RegistryVersion<UserResponse>`, `suspend fun userSessions(userId: String): List<SessionResponse>`, `suspend fun mySessions(): List<SessionResponse>`;
  - perfis: `fun createRole(input: RoleInput): ApprovableAction<RoleResponse>`, `fun updateRole(id: String, input: RoleInput, etag: String): ApprovableAction<RoleResponse>`, `fun duplicateRole(id: String, name: String, description: String?): ApprovableAction<RoleResponse>`, `fun deactivateRole(id: String): ApprovableAction<RoleResponse>`, `fun reactivateRole(id: String): ApprovableAction<RoleResponse>`;
  - usuários: `fun createUser(input: CreateUserInput): ApprovableAction<UserResponse>`, `fun updateUserName(id: String, name: String, etag: String): ApprovableAction<UserResponse>`, `fun setUserRoles(id: String, roleIds: List<String>, etag: String): ApprovableAction<UserResponse>`, `fun deactivateUser(id: String): ApprovableAction<UserResponse>`, `fun reactivateUser(id: String): ApprovableAction<UserResponse>`, `fun resetPassword(id: String, reset: PasswordReset): ApprovableAction<Unit>`, `fun resetPin(id: String, reset: PinReset): ApprovableAction<Unit>`;
  - sessões: `suspend fun revokeMySession(sessionId: String)`, `suspend fun revokeUserSession(userId: String, sessionId: String)`;
  - o `ETag` das respostas de escrita com `If-Match` sai pela `ApiResponse` da `ApprovableAction` (o state monta a `RegistryVersion` com o ajudante que a fachada expõe, `fun <T : Any> versionOf(response: ApiResponse<T>): RegistryVersion<T>`, ou equivalente que o relatório nomeia);
  - tipos: `RoleInput(name: String, description: String, grants: List<GrantInput>)`, `GrantInput(permission: String, scope: String, limits: List<LimitInput>)`, `LimitInput(key: String, max: String?, unlimited: Boolean)` (exatamente um dos dois; `init` recusa os dois ou nenhum), `CreateUserInput(login: String, name: String, password: String, pin: String?, roleIds: List<String>)`, `PasswordReset(newPassword: String)`, `PinReset(newPin: String)`; os três últimos com `toString` mascarado.
- `app`: `interface MySessionsSource { suspend fun mySessions(): List<SessionResponse>; suspend fun revokeMySession(sessionId: String) }`; `AccessText.kt` com `sessionDeviceLabel`, o formato de data e hora no fuso do hotel e "Esta sessão", reaproveitáveis pela Task 3.

### Task 2: Perfis de acesso e o editor de concessões

**Fatia crítica:** sim (autenticação ou autorização: o editor monta o conjunto de concessões que vale para todo o acesso do hotel).

**Objetivo:** a "Gestão" ganha a seção "Perfis de acesso": lista dos perfis (ativos e, sob o filtro, inativos; modelo de origem por rótulo; Administrador marcado "do sistema"), criar, editar, duplicar, desativar e reativar, num editor de concessões agrupado por módulo, com a descrição do catálogo, a marca "sensível", o escopo e os limites por chave e unidade.

**Critérios de aceite:**
- `RolesStateTest` e `RoleEditorStateTest` (`app/src/test/.../management/`), com um `AccessSource` falso:
  - `listShowsActiveByDefaultAndInactiveOnDemand`, com o modelo (`template`) por rótulo em pt-BR para os 12 valores e "Outro (<valor>)" para o desconhecido;
  - `systemRoleIsReadOnly`: o Administrador sem editar nem desativar;
  - `catalogIsGroupedByModuleWithLabels`: módulo por rótulo em pt-BR (mapa no `AccessText.kt` ou `RolesText.kt`), desconhecido como "Outro (<módulo>)", permissões na ordem do catálogo com a descrição dele e "sensível" quando `sensitive`;
  - `permissionOutsideOwnIsNotGrantable` (Review Focus 3): fora das efetivas da sessão, desabilitada com "Você não tem esta permissão";
  - `editKeepsUntouchedGrantsScopesAndLimits` (Review Focus 1): editar só o nome reenvia todas as concessões lidas, com escopo e limites iguais (`unlimited` e `max`), inclusive a de uma permissão fora das efetivas, que não pode ser desmarcada;
  - `newGrantSendsEveryDeclaredLimitKey` (Review Focus 2): marcar uma permissão com duas chaves manda as duas com `max = "0"`; o escopo nasce `ALL` se suportado, senão o primeiro;
  - `limitValueFollowsTheUnit` (Review Focus 2): `MONEY` "10.555", `PERCENT` "100.5", `QUANTITY` "1.5" e "abc" são erro local, sem rede, e a mensagem não repete o valor; "Sem teto" manda `unlimited: true` sem `max`;
  - `scopeOffersOnlyTheCatalogScopes` e `ownExecuteShowsTheAttendantNotice`; `damagesManageShowsTheWarning`;
  - `grantExceedingOwnShowsTheRefusal` (Review Focus 3, critério 2 da etapa): `403 GRANT_EXCEEDS_OWN_PERMISSIONS` mostra "Você não pode conceder permissões que não tem." e mantém o formulário;
  - `duplicateNameMarksTheField`: `409 ROLE_NAME_ALREADY_IN_USE` marca o nome;
  - `approvalRequiredRetriesOnceWithTheToken` (Review Focus 5);
  - `duplicateSendsNameAndOptionalDescription`: descrição vazia vai `null` (a do original);
  - `createIsSentOncePerClickWhileInFlight`;
  - `preconditionFailedOffersReload`;
  - `deactivateAndReactivateAskConfirmationAndReload`;
  - `withoutCatalogPermissionTheEditorIsReadOnly`: sem `iam.permissions.read`, aviso e sem salvar;
  - `readOnlyWithoutManagePermission`.
- `ManagementAreaTest` (existente): com `iam.roles.read` aparece "Perfis de acesso"; sem ela, não.
- Verificação da tarefa: os trios para `core` (`*AccessFacade*`) e `app` (`*Roles*`, `*RoleEditor*`, `*ManagementArea*`, `*Areas*`).

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (novos: `AccessSource.kt`, `RolesText.kt`, `RolesState.kt`, `RoleEditorState.kt`, `RolesScreen.kt`, `RoleEditorDialog.kt`; `ManagementArea.kt` com a seção), `app/.../session/ServerConnection.kt` (implementa a `AccessSource`); testes em `app/src/test/.../management/`.

**Tamanho:** ~60 min; 8 arquivos de produção.

**Depende de:** Task 1 (`AccessFacade`, `RoleInput`/`GrantInput`/`LimitInput`, `ApprovableAction`).

**Interfaces (produz, para a Task 3):** `interface AccessSource` com as leituras e escritas de perfis e usuários da `AccessFacade` (as de usuário entram na Task 3, na mesma interface); `fun roleLabel(name: String, active: Boolean): String` (em `RolesText.kt`), com "(inativo)" para o perfil inativo.

### Task 3: Usuários, senha, PIN e sessões do usuário

**Objetivo:** a "Gestão" ganha a seção "Usuários": lista por login (ativos e, sob o filtro, inativos; nome, perfis, "administrador", "PIN definido", "troca de senha pendente" e "bloqueado até"), criar (login, nome, senha provisória, PIN opcional e perfis), editar o nome, trocar os perfis, redefinir senha e PIN, desativar e reativar e ver e revogar as sessões do usuário; o roteiro de inauguração aponta a tela real.

**Critérios de aceite:**
- `UsersStateTest`, `UserFormStateTest` e `UserSessionsStateTest` (`app/src/test/.../management/`), com o `AccessSource` falso:
  - `listShowsActiveByDefaultAndInactiveOnDemand`, com os marcadores;
  - `createSendsEveryFieldAndReloads`: PIN vazio vai `null`, perfis só entre os ativos;
  - `invalidLoginPasswordOrPinIsALocalError`: login com 2 caracteres ou com espaço, senha com 11, confirmação diferente e PIN "12a4" não vão à rede, e a mensagem não repete o valor;
  - `duplicateLoginMarksTheField`: `409 LOGIN_ALREADY_IN_USE`;
  - `rolesKeepTheReadInactiveRoles`: trocar os perfis reenvia o inativo ainda atribuído; `setUserRoles` e `updateUserName` usam o `ETag` da última resposta;
  - `roleExceedingOwnShowsTheRefusal` (Review Focus 3): `403 GRANT_EXCEEDS_OWN_PERMISSIONS` e `403 ADMINISTRATOR_REQUIRED` em pt-BR;
  - `deactivatingTheLastAdministratorShowsTheRefusal` (Review Focus 5, critério 3 da etapa): `409 LAST_ADMINISTRATOR` mostra "Não é possível remover o último administrador." e o usuário continua ativo na lista;
  - `resetPasswordAndPinValidateAndConfirm`;
  - `secretsNeverReachLogsOrPreferences` (Review Focus 4, critério 5 da etapa): depois de criar e de redefinir senha e PIN com valores marcadores, nem a saída de log capturada do app e do `core` (o logger que o projeto usa, citado no relatório), nem as `LocalSettings` gravadas, nem o `toString` dos states contêm os valores;
  - `secretFieldsAreClearedAfterRefusalAndClose` (Review Focus 4): depois de uma recusa do servidor, de fechar e reabrir o diálogo e de trocar a sessão, os campos de senha e PIN estão vazios;
  - `userSessionsNeedSessionsManage`: sem `iam.sessions.manage`, sem a aba de sessões; com ela, lista e "Revogar" com confirmação; `403 ADMINISTRATOR_REQUIRED` em pt-BR;
  - `withoutRolesReadTheRolesAreReadOnly`;
  - `preconditionFailedOffersReload`; `approvalRequiredRetriesOnceWithTheToken`; `createIsSentOncePerClickWhileInFlight`;
  - `readOnlyWithoutManagePermission`.
- `ManagementAreaTest`: com `iam.users.read` aparece "Usuários".
- Critério 1 da etapa (perfil criado, atribuído e o menu): um teste do `app` (existente citado ou novo `menuFollowsTheSessionPermissions`) prova que o menu de um login novo vem das permissões efetivas do `me()` (ADR 0013); a prova ao vivo fica na inspeção manual.
- `docs/demo/roteiro-inauguracao.md`: a linha "Usuários e roles" de "4. Cadastros iniciais" passa a dizer "Gestão → Perfis de acesso e Gestão → Usuários (perfis primeiro)"; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde, se o teste existir (se ele fixa o texto antigo, o desenvolvedor para com DONE_WITH_CONCERNS).
- Verificação da tarefa: os trios para `app` (`*Users*`, `*UserForm*`, `*UserSessions*`, `*ManagementArea*`, `*Areas*`, `*Shell*`) e, se o `core` mudar, `core` (`*AccessFacade*`); `bash tests/run.sh tests/test_roteiro_inauguracao.sh`.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (novos: `UsersState.kt`, `UserFormState.kt`, `UserSessionsState.kt`, `UsersScreen.kt`, `UserDialogs.kt`; `AccessSource.kt`, `ManagementArea.kt`), `app/.../session/ServerConnection.kt`, `docs/demo/roteiro-inauguracao.md`; testes em `app/src/test/.../management/`.

**Tamanho:** ~60 min; 8 arquivos de produção.

**Depende de:** Task 1 (`AccessFacade`, `CreateUserInput`, `PasswordReset`, `PinReset`, `AccessText.kt`); Task 2 (`AccessSource`, `roleLabel`).
