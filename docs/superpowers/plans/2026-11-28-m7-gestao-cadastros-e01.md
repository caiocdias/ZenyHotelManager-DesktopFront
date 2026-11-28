# M7 E01 — UHs, tipos, áreas e características — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o gerente cadastra, edita, desativa e reativa pelo app, na área "Gestão", as características, as áreas comuns, os tipos de UH e as UHs, com `If-Match` e o `412` tratado; a UH criada aparece no mapa e na disponibilidade, e a desativada sai do mapa.

**Architecture:** uma fachada nova no `core`, `RoomRegistryFacade`, é a única porta para `/rooms`, `/room-types`, `/areas` e `/room-features` (listar todas, ativas e inativas; ler uma com o `ETag`; criar; alterar com `If-Match`; desativar; reativar). No `app`, a área "Gestão" ganha a navegação por seção ("Hotel", da E06, e "UHs", nova), e a seção "UHs" tem quatro abas (UHs, Tipos, Áreas, Características), cada uma com um state holder no padrão `*Source`/`*State`/`*Screen`/`*Text` da E06 e o mesmo tratamento de `412`, recusa com campo e só leitura (`SaveFailure.kt`). O mapa e a disponibilidade não mudam: já releem do servidor, que só lista as UHs ativas em `/rooms/status`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), Ktor (engine `Java`), SDK gerado (`sdk`), JUnit 5, Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E01 — UHs, tipos, áreas e características" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7; ADR 0008 (fronteira `core`/`sdk`), ADR 0013 (fonte única de permissões), ADR 0014 (campos com padrão sempre explícitos) e ADR 0016 (alteração reenvia o valor lido). Contrato: `api/openapi.yaml`, operações `listRooms`/`createRoom`/`getRoom`/`updateRoom`/`deactivateRoom`/`reactivateRoom`, o mesmo conjunto para `RoomType`, `Area` e `RoomFeature`; schemas `RoomRequest`/`RoomResponse`, `RoomTypeRequest`/`RoomTypeResponse`, `AreaRequest`/`AreaResponse`, `RoomFeatureRequest`/`RoomFeatureResponse`.

**Riscos:** autenticação ou autorização (a seção "UHs" por `rooms.registry.read`, a edição só com `rooms.registry.manage`, e a abertura da "Gestão" com a nova permissão de gestão); concorrência (duas edições do mesmo cadastro, com o `412`, e o duplo clique em "Criar", que o contrato não protege com `Idempotency-Key`).

## Fatos do código, conferidos em 2026-11-28

- `RoomsFacade` (`core/.../facade/RoomsFacade.kt`) só lê o cadastro para o mapa e a governança: `roomTypes()` e `room(id)`; o padrão de versão é `versionOf` (sem `ETag` → `ApiError.IncompatibleResponse`) e a leitura por página é `readAll` com `CursorPager` (página de 200). `ZenyCore.rooms` é montado em `core/.../ZenyCore.kt:119`.
- Permissões do contrato: listar e ler exigem `rooms.registry.read`; criar, alterar, desativar e reativar, `rooms.registry.manage`. As listas (`listRooms`, `listRoomTypes`, `listAreas`, `listRoomFeatures`) aceitam `active` (omitido = todos) e `limit` até 200. Os `PUT` pedem `If-Match` (ausente: 428; diferente: 412). Nenhum `POST` de cadastro tem `Idempotency-Key`. `RoomResponse` e os outros não têm campo de versão: o `ETag` vem do `GET /{id}` e das respostas de escrita.
- Recusas do contrato, já no `ErrorCatalog` do `core` (pt-BR): `ROOM_NUMBER_ALREADY_IN_USE` (409, também contra UH desativada), `ROOM_TYPE_CODE_ALREADY_IN_USE`, `ROOM_FEATURE_CODE_ALREADY_IN_USE`, `AREA_NAME_ALREADY_IN_USE`, `UNKNOWN_ROOM_TYPE`, `ROOM_TYPE_INACTIVE`, `UNKNOWN_ROOM_FEATURE`, `ROOM_FEATURE_INACTIVE`, `ROOM_TYPE_HAS_ACTIVE_ROOMS` (422 ao desativar tipo com UH ativa) e os `*_NOT_FOUND`. `ROOM_TYPE_OCCUPANCY_INVALID` (400, máxima menor que a padrão) precisa ser conferido e, se faltar, entra no catálogo.
- `/rooms/status` (o mapa, `RoomMapState`) lista só as UHs ativas, e o mapa relê ao abrir, no `Ready`/`Reset` do tempo real e em toda mensagem que não é `ROOM_STATUS_CHANGED`. A disponibilidade (M3, `AvailabilityState`) vem do servidor por tipo.
- `Area.MANAGEMENT` (`app/.../shell/Areas.kt`) abre com `iam.users.manage`, `iam.roles.manage`, `hotel.settings.manage`, `rates.plans.manage`; `AreasAtaqueTest.readPermissionsNeverOpenManagement` fixa que leitura não abre a "Gestão". `ManagementArea.kt` hoje mostra direto a seção "Hotel" (abas Dados, Políticas, Parâmetros, Taxas) quando há `hotel.settings.read`, senão `EmptyState(NO_SECTION)`.
- Reaproveitáveis da E06 (`app/.../management/`): `SaveFailure.kt` (`saveFailureOf`, `asApiError`, o `412` com "Recarregar", recusa com campo e só leitura), `FieldInput.kt` (`typedWhole`, `wholeOrNull`).
- Campos com padrão no servidor (ADR 0014): `RoomRequest.featureIds`, `RoomTypeRequest.featureIds` e `RoomTypeRequest.displayOrder`; no `PUT` o omitido volta ao padrão e apaga o gravado.
- `docs/demo/roteiro-inauguracao.md`, seção "4. Cadastros iniciais", linha "UHs e tipos": "tela da etapa E01 do recorte (quando concluída) ou carga inicial (E17)".
- O `zeny-front` está de pé só na rede do Docker (8080/tcp, sem a 8088 publicada, como na E06): a inspeção ao vivo não é possível sem recriar o ambiente de outra sessão.

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru na tela (o `kind` da área e a `key` da característica por rótulo em pt-BR; valor desconhecido mostrado como "Outro (<valor>)" e preservado no reenvio); `ETag` e `If-Match` com `412` tratado; permissões efetivas da sessão (ADR 0013), com o servidor decidindo e o `403` tratado.
- Permissões: `Area.MANAGEMENT` ganha `rooms.registry.manage` (continua só com permissões de gestão; `rooms.registry.read` sozinha não abre a "Gestão"). Dentro dela, a seção "Hotel" aparece com `hotel.settings.read` (como hoje) e a seção "UHs" com `rooms.registry.read`; criar, editar, desativar e reativar exigem `rooms.registry.manage` (sem ela, as abas ficam só leitura, sem botões de escrita). Sem nenhuma das duas leituras, `EmptyState(NO_SECTION)`.
- Alteração por substituição (ADR 0016 e ADR 0014): o `PUT` manda todo campo do DTO, com o valor lido da mesma versão para o que a tela não edita; `featureIds` e `displayOrder` vão sempre explícitos (na criação, o que a tela tem: lista vazia e `0` por padrão); opcional apagado vai `null` explícito, nunca `""`.
- Edição: abrir a edição lê `GET /{id}` para ter o `ETag`; salvar manda `If-Match` com ele e a resposta vira a nova versão. `412`: a mensagem de `ApiError.PreconditionFailed` e "Recarregar", que relê e descarta a edição; nenhuma regravação automática.
- Criar: o botão fica desabilitado enquanto o envio está em voo (um clique, uma requisição); depois do sucesso, a lista é relida.
- Recusa do servidor (`400` com `errors[]`, `409 *_ALREADY_IN_USE`, `422`): a mensagem do catálogo de erros do `core`; os `409` de duplicidade marcam o campo que duplicou (`number` da UH, `code` do tipo e da característica, `name` da área), e `errors[]` marca o campo citado; o formulário mantém o que foi digitado.
- Validação local antes da rede, sem o valor digitado na mensagem: os padrões do contrato (número da UH `[0-9A-Za-z][0-9A-Za-z-]{0,9}`; código `[A-Za-z0-9][A-Za-z0-9_-]{0,19}`), os tamanhos máximos (nome 80; andar 40; observações e descrição do tipo 1000; descrição da área 500; camas 200) e as faixas de ocupação (adultos 1–20, crianças 0–20, ordem 0–9999). A regra "máxima não menor que a padrão" é do servidor.
- Listas: mostram ativos e inativos, com o estado visível e o filtro "Mostrar inativos" desligado por padrão; desativar e reativar pedem confirmação e releem a lista; o tipo e as características inativas não são oferecidos para escolha nova, mas os já atribuídos aparecem, marcados como inativos, e são reenviados.
- Exclusão: nada é apagado; só desativar e reativar.
- Fora de escopo: status, governança e OOO/OOS da UH (M6); limite de overbooking do tipo (E04).
- Nenhuma dependência nova. Verificação rápida: `timeout 1200 ./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`, e `:demo-seed:compileKotlin :demo-seed:ktlintCheck :demo-seed:detekt` se um tipo público do `core` que o seed usa mudar); doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- UI e docs em pt-BR; código e identificadores em inglês. O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.
- Arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `tests/*_ataque.sh`) só o testador altera; o desenvolvedor para com DONE_WITH_CONCERNS se precisar mexer num deles.

## Review Focus

1. **Número de UH duplicado**, inclusive com o de uma UH desativada e com caixa diferente (`101a` × `101A`): o `409 ROOM_NUMBER_ALREADY_IN_USE` marca o campo número com "Já existe uma UH com este número." e mantém o formulário. Teste na Task 3 (`duplicateNumberMarksTheNumberField`).
2. **Alterar uma UH ou um tipo sem mexer nas características**: o `PUT` reenvia o `featureIds` lido (e o `displayOrder` do tipo), nunca omitido, inclusive com uma característica já atribuída que hoje está inativa. Testes na Task 1 (`updateSendsEveryFieldWithTheReadValues`) e nas Tasks 2 e 3 (`editKeepsTheReadFeatures…`).
3. **Duas pessoas editando o mesmo cadastro**: o segundo `PUT` recebe `412`, a tela mostra a mensagem e "Recarregar", e a edição não é regravada sozinha. Teste em cada state de edição (`preconditionFailedOffersReload`).
4. **Desativar um tipo que ainda tem UH ativa**: o `422 ROOM_TYPE_HAS_ACTIVE_ROOMS` aparece em pt-BR, e o tipo continua ativo na lista. Teste na Task 2 (`deactivatingATypeWithActiveRoomsShowsTheRefusal`).
5. **Duplo clique em "Criar"**: uma única requisição sai (o contrato não tem `Idempotency-Key` aqui). Teste na Task 1 (`createIsSentOncePerClickWhileInFlight`, numa aba simples).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-28).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008 — a fachada nova fica no `core`, única porta para o `sdk` —, o 0013, o 0014 e o 0016; não há `ARCHITECTURE.md`); não quebra contrato público (só consome operações que já existem no contrato fixado; nada persistido no front muda); não toca migração; não muda fronteira de módulo (fachada no `core`, telas no `app`, na área "Gestão" que já existe; acrescentar `rooms.registry.manage` ao conjunto da área segue o padrão de permissão por área); não traz peça nova de runtime nem dependência.

---

### Task 1: Fachada do cadastro, seção "UHs" na Gestão, Características e Áreas

**Objetivo:** o `core` passa a ter a `RoomRegistryFacade` com as 24 operações dos quatro cadastros; a "Gestão" ganha a escolha de seção ("Hotel" e "UHs"), e a seção "UHs" tem as abas "Características" e "Áreas" completas (lista com inativos, criar, editar, desativar e reativar), com as abas "UHs" e "Tipos" em `EmptyState` até as Tasks 2 e 3.

**Critérios de aceite:**
- `RoomRegistryFacadeTest` (`core/src/test/.../facade/`, com o `MockEngine` dos testes de fachada existentes):
  - `listsReadEveryPageWithActiveAndInactive`: as quatro listas leem todas as páginas, com `limit=200` e sem o filtro `active`;
  - `readOneCarriesTheEtag`: `room`, `roomType`, `area` e `feature` devolvem o valor e o `ETag`; resposta sem `ETag` → `ApiError.IncompatibleResponse`;
  - `updateSendsEveryFieldWithTheReadValues` (Review Focus 2): `updateRoom` e `updateRoomType` mandam `If-Match` e todos os campos, com `featureIds` e `displayOrder` explícitos e os opcionais vazios como `null` explícito; `412` → `ApiError.PreconditionFailed`;
  - `createSendsDefaultedFieldsExplicitly`: `createRoom` e `createRoomType` mandam `featureIds` (vazio = `[]`) e `displayOrder` explícitos;
  - `deactivateAndReactivateReturnTheNewState`: os oito `deactivate…`/`reactivate…` devolvem a resposta do servidor; `id` que não é UUID → `IllegalArgumentException` antes da rede.
- `RoomFeaturesStateTest` e `AreasStateTest` (`app/src/test/.../management/`), com um `RoomRegistrySource` falso:
  - `listShowsActiveByDefaultAndInactiveOnDemand`;
  - `createIsSentOncePerClickWhileInFlight` (Review Focus 5) e, depois do sucesso, a lista relida;
  - `editSendsTheReadEtagAndShowsTheNewVersion`;
  - `preconditionFailedOffersReload` (Review Focus 3);
  - `duplicateMarksTheField`: `409 ROOM_FEATURE_CODE_ALREADY_IN_USE` marca `code`; `409 AREA_NAME_ALREADY_IN_USE` marca `name`; o formulário fica;
  - `invalidCodeOrLengthIsALocalError`: código fora do padrão ou nome com 81 caracteres não vão à rede;
  - `areaKindIsShownByLabelAndUnknownIsPreserved`: os seis `kind` em pt-BR (Recepção/Lobby, Piscina, Cozinha, Salão, Corredor, Outra); valor desconhecido lido aparece como "Outro (<valor>)" e é reenviado igual (se o SDK não preserva o desconhecido, o relatório diz como o enum gerado se comporta e o teste fixa isso);
  - `deactivateAndReactivateAskConfirmationAndReload`;
  - `readOnlyWithoutManagePermission`: sem `rooms.registry.manage`, nenhum botão de escrita.
- `ManagementAreaTest` (ou o teste existente da área): com só `rooms.registry.read` aparece só a seção "UHs"; com só `hotel.settings.read`, só "Hotel"; com as duas, a escolha das duas; sem nenhuma, `NO_SECTION`. `AreasTest`: `Area.MANAGEMENT` abre com `rooms.registry.manage` e continua fechada com só `rooms.registry.read`.
- Verificação da tarefa: os trios da verificação rápida para `core` (`*RoomRegistryFacade*`, `*RoomsFacade*`) e `app` (`*RoomFeatures*`, `*AreasState*`, `*ManagementArea*`, `*Areas*`, `*AppRoot*`).

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/RoomRegistryFacade.kt` (novo), `core/.../ZenyCore.kt` (expõe `roomRegistry`), `core/.../error/ErrorCatalog.kt` (códigos que faltarem); `app/src/main/kotlin/com/zeny/desktop/app/management/` (novo: `RoomRegistrySource.kt`, `RoomRegistryText.kt`, `RoomsSection.kt` com as abas, `RoomFeaturesState.kt`, `RoomFeaturesScreen.kt`, `AreasState.kt`, `AreasScreen.kt`; `ManagementArea.kt` com a escolha de seção), `app/.../session/ServerConnection.kt` (implementa a `RoomRegistrySource`), `app/.../shell/Areas.kt`; testes em `core/src/test/.../facade/` e `app/src/test/.../{management,shell}/`.

**Tamanho:** ~60 min; 12 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para as Tasks 2 e 3):**
- `core`: `data class RegistryVersion<T>(val value: T, val etag: String)`; em `RoomRegistryFacade`: `suspend fun rooms(): List<RoomResponse>`, `suspend fun room(id: String): RegistryVersion<RoomResponse>`, `suspend fun createRoom(input: RoomInput): RegistryVersion<RoomResponse>`, `suspend fun updateRoom(id: String, input: RoomInput, etag: String): RegistryVersion<RoomResponse>`, `suspend fun deactivateRoom(id: String): RoomResponse`, `suspend fun reactivateRoom(id: String): RoomResponse`, e o mesmo conjunto para `roomTypes()`/`roomType`/`createRoomType`/`updateRoomType`/`deactivateRoomType`/`reactivateRoomType` (`RoomTypeInput`, `RoomTypeResponse`), `areas()`/`area`/`createArea`/`updateArea`/`deactivateArea`/`reactivateArea` (`AreaInput`, `AreaResponse`) e `features()`/`feature`/`createFeature`/`updateFeature`/`deactivateFeature`/`reactivateFeature` (`RoomFeatureInput`, `RoomFeatureResponse`). `RoomInput(number: String, roomTypeId: String, featureIds: List<String>, floor: String?, notes: String?)`; `RoomTypeInput(code: String, name: String, description: String?, bedSetup: String?, displayOrder: Int, featureIds: List<String>, standardAdults: Int, standardChildren: Int, maxAdults: Int, maxChildren: Int)`; `AreaInput(name: String, kind: String, description: String?)`; `RoomFeatureInput(code: String, name: String)`. Se a criação não devolver `ETag`, `create…` devolve o valor sem versão (o relatório diz o que o servidor faz) e a Task 2/3 não depende do `ETag` da criação. `ZenyCore.roomRegistry: RoomRegistryFacade`.
- `app`: `interface RoomRegistrySource` com os mesmos métodos (implementada pela `ServerConnection`); `RoomsSection(source, sessionId, permissions)` com as abas "UHs", "Tipos", "Áreas" e "Características"; o rótulo das características (`featureLabel(feature: RoomFeatureResponse): String`, com o "(inativa)") reaproveitável pelas Tasks 2 e 3.

### Task 2: Tipos de UH

**Objetivo:** a aba "Tipos" lista os tipos na ordem de exibição (com inativos sob o filtro) e cria, edita, desativa e reativa tipos: código, nome, descrição, camas, ordem de exibição, ocupação padrão e máxima (adultos e crianças) e as características do tipo (escolha múltipla entre as ativas, mantendo as já atribuídas).

**Critérios de aceite:**
- `RoomTypesStateTest` (`app/src/test/.../management/`):
  - `createSendsEveryFieldAndReloads`: o tipo criado manda todos os campos, `displayOrder` e `featureIds` explícitos;
  - `editKeepsTheReadFeaturesAndDisplayOrder` (Review Focus 2): editar só o nome reenvia `featureIds`, `displayOrder`, `bedSetup` e `description` lidos, inclusive uma característica atribuída hoje inativa;
  - `inactiveFeaturesAreNotOfferedForNewChoice`;
  - `occupancyOutOfRangeIsALocalError`: adultos `0` ou `21`, crianças `-1`, ordem `10000` e texto não numérico não vão à rede;
  - `occupancyRefusalIsShown`: `400 ROOM_TYPE_OCCUPANCY_INVALID` mostra a mensagem em pt-BR e mantém o formulário;
  - `duplicateCodeMarksTheCodeField`;
  - `deactivatingATypeWithActiveRoomsShowsTheRefusal` (Review Focus 4);
  - `preconditionFailedOffersReload` (Review Focus 3);
  - `readOnlyWithoutManagePermission`.
- Verificação da tarefa: os trios para `core` (`*RoomRegistryFacade*`, `*ErrorCatalog*`) e `app` (`*RoomTypes*`, `*RoomsSection*`).

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (`RoomTypesState.kt`, `RoomTypesScreen.kt`, novos; `RoomsSection.kt` e `RoomRegistryText.kt`), `core/.../error/ErrorCatalog.kt` (`ROOM_TYPE_OCCUPANCY_INVALID`, se faltar); testes em `app/src/test/.../management/` e, se o catálogo mudar, `core/src/test/.../error/`.

**Tamanho:** ~45 min; 4 arquivos de produção.

**Depende de:** Task 1 (`RoomRegistryFacade`, `RoomRegistrySource`, `RoomsSection`, `featureLabel`).

### Task 3: UHs e o roteiro de inauguração

**Objetivo:** a aba "UHs" lista as UHs por número (com tipo e estado; inativos sob o filtro, e filtro por tipo) e cria, edita, desativa e reativa UHs: número, tipo (entre os ativos, mantendo o lido), características (entre as ativas, mantendo as atribuídas), andar ou ala e observações; o mapa reflete a criação e a desativação; o roteiro de inauguração aponta a tela real.

**Critérios de aceite:**
- `RoomRegistryRoomsStateTest` (`app/src/test/.../management/`; nome sem colidir com testes existentes do mapa):
  - `createSendsEveryFieldAndReloads`;
  - `duplicateNumberMarksTheNumberField` (Review Focus 1): `409 ROOM_NUMBER_ALREADY_IN_USE` marca `number` com "Já existe uma UH com este número.", em pt-BR, e mantém o formulário;
  - `invalidNumberIsALocalError`: `""`, `-101`, `101/1` e 11 caracteres não vão à rede;
  - `editKeepsTheReadFeaturesAndType` (Review Focus 2): editar só o andar reenvia `roomTypeId`, `featureIds` e `notes` lidos, mesmo com o tipo hoje inativo;
  - `inactiveTypesAreNotOfferedForNewRooms`;
  - `typeOrFeatureRefusalIsShown`: `422 ROOM_TYPE_INACTIVE` e `422 ROOM_FEATURE_INACTIVE` mostram a mensagem;
  - `preconditionFailedOffersReload` (Review Focus 3);
  - `deactivateAndReactivateAskConfirmationAndReload`;
  - `readOnlyWithoutManagePermission`.
- Mapa e disponibilidade (critérios 1 e 3 da etapa): um teste do `RoomMapState` (existente ou novo, `mapReReadsStatusesWhenOpened`) prova que o mapa relê `/rooms/status` a cada abertura e na mensagem do tempo real que não é `ROOM_STATUS_CHANGED`, e que a lista exibida é a que o servidor devolve (a UH desativada some porque o servidor só lista as ativas); um teste existente do `AvailabilityState`, citado no relatório, prova que a disponibilidade e os tipos vêm do servidor a cada consulta, sem cache no front (se não houver, um novo `availabilityIsReadFromTheServerOnEveryQuery`). O relatório diz se o servidor publica evento de tempo real na criação ou na desativação de UH (conferido no servidor só leitura).
- `docs/demo/roteiro-inauguracao.md`: a linha "UHs e tipos" de "4. Cadastros iniciais" passa a dizer "Gestão → UHs (características, áreas, tipos e UHs, nessa ordem)"; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde (se o teste fixa o texto antigo, o desenvolvedor para com DONE_WITH_CONCERNS para o testador ajustar).
- Verificação da tarefa: os trios para `app` (`*RoomRegistryRooms*`, `*RoomMap*`, `*Availability*`, `*RoomsSection*`) e `bash tests/run.sh tests/test_roteiro_inauguracao.sh`.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (`RoomRegistryRoomsState.kt`, `RoomRegistryRoomsScreen.kt`, novos; `RoomsSection.kt` e `RoomRegistryText.kt`), `docs/demo/roteiro-inauguracao.md`; testes em `app/src/test/.../management/` e `app/src/test/.../rooms/`.

**Tamanho:** ~50 min; 4 arquivos de produção.

**Depende de:** Task 1 (`RoomRegistryFacade`, `RoomRegistrySource`, `RoomsSection`, `featureLabel`); usa o tipo de UH da Task 2 só pela leitura do servidor, não por código.
