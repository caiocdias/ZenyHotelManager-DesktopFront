# M6 E05 — Notificações — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o topo do app ganha um sino com o contador de não lidas, atualizado em tempo real pelo tópico pessoal `notifications`; o sino abre o painel com a lista, o detalhe, "marcar como lida" e "marcar todas como lidas", e dá acesso às preferências do usuário.

**Architecture:** uma `NotificationsFacade` nova no `core` faz as leituras e escritas das notificações e das preferências. No `app`, um `NotificationsState` da sessão (nasce no `AppRoot` com a chave da porta e do `sessionId`, fecha ao sair) assina o tópico `notifications` pelo `core.realtime`, relê o contador a cada mensagem e a cada `ready`/`reset`, e carrega o painel sob demanda; o `ShellScreen` ganha um parâmetro com padrão para desenhar o sino no topo. As preferências ficam num diálogo próprio (`NotificationPreferencesState`). Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`NotificationsApi`), `RealtimeClient` do `core`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E05 — Notificações" (com H2); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008 e 0013. Contrato: `api/openapi.yaml` (`listNotifications`, `countUnreadNotifications`, `getNotification`, `readNotification`, `readAllNotifications`, `getNotificationPreferences`, `updateNotificationPreferences`). Base: o tempo real do M1 (`RealtimeClient`, o `RoomMapState` como molde de assinatura) e a casca do M4 (indicador de turno no topo).

**Riscos:** dado pessoal ou segredo (o título e o corpo da notificação podem citar número de UH, código de reserva ou de OS; nunca vão a log nem a `toString`); concorrência (o contador que muda pelo tempo real enquanto o painel está aberto; "marcar todas" com notificação nova chegando; a sessão que troca com a assinatura viva); autenticação ou autorização (o tópico é pessoal e as operações exigem só autenticação; o painel mostra só as do usuário logado — quem decide é o servidor).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

> **Correção (2026-11-27, depois do testador de etapa):** a afirmação abaixo de que o servidor não tem aviso de diferença de caixa estava errada — ela olhou só o `NotificationTypes.kt` do módulo `notifications`. O servidor tem `billing.cashier-shift-difference` (`billing/Cashier.kt:107`, enviado em `CashierService.kt:413` a quem tem `billing.shifts.review`). O critério 1 foi provado pelo caminho original do roadmap (a Recepcionista fecha um turno com diferença; o contador do administrador sobe), com a `LiveNotificationsCheck` exigindo também `ZENY_LIVE_CASHIER=1`.

- `GET /api/v1/notifications` (`unread`, cursor): da mais nova para a mais antiga; `NotificationResponse`: `id`, `type` (texto `<módulo>.<nome>`, **não** enum no contrato), `title`, `body` (texto pronto, em pt-BR, gerado pelo servidor), `createdAt`, `readAt` (anulável), `version`. Só autenticação.
- `GET …/unread-count` → `{count}`; `GET …/{id}` (com `ETag`; de outro usuário ou inexistente: `404 NOTIFICATION_NOT_FOUND`); `POST …/{id}/read` (idempotente; devolve a notificação); `POST …/read-all` → `{read}` (quantas foram marcadas agora).
- `GET /api/v1/notification-preferences`: **todos os tipos do catálogo**, em ordem de tipo, com `type`, `description` (pt-BR), `inApp`, `push`, `mandatory`; sem preferência gravada, painel e push ligados. `PUT` define os tipos enviados (os outros ficam) e devolve todos: `400 UNKNOWN_NOTIFICATION_TYPE`, `400 NOTIFICATION_PREFERENCE_INVALID` (tipo repetido, push sem painel), `422 NOTIFICATION_TYPE_MANDATORY` (painel desligado num tipo obrigatório). Os quatro códigos já estão no catálogo.
- Tipos do servidor fixado (`NotificationTypes.kt`): `notifications.task-assigned` ("Tarefa atribuída a você"), `.room-released` ("UH liberada"), `.inspection-rejected`, `.urgent-work-order`, `.low-stock`, `.integration-failure` (obrigatório), `.end-of-day-pending` (obrigatório). **Não há tipo de diferença de caixa**: a H2, na forma do roteiro ("fechar um turno com diferença"), é negativa; a `room-released` sai quando uma operação de governança leva a UH de não pronta a pronta (`RoomReleaseNotices.kt` — tarefa concluída, inspeção aprovada, inspeção voluntária `POST /api/v1/room-inspections`) e vai a quem tem `housekeeping.tasks.read` (Recepção, Governanta e Gerente), menos quem a causou.
- Tempo real: o tópico `notifications` é pessoal e não exige permissão (`NotificationsRealtime.kt`); a mensagem é `notifications.notification` com o `id` e a `version` da notificação. O `core.realtime.subscribe(topics)` devolve `RealtimeEvent` (`Ready`, `Reset`, `Message`), como o `RoomMapState` usa.
- `app`: o `ShellScreen(state, onLogout, areaContent)` desenha o topo pelo `TopBar(state, onLogout)`; o `AppRoot` chama `ShellScreen(state, onLogout = …) { area, permissions -> … }`; o indicador de turno do M4 é o molde de algo da sessão no topo.

## Global Constraints

- Nada de JSON, `code` cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2).
- O tipo é texto livre no contrato: o rótulo do tipo vem da `description` das preferências (lidas uma vez por sessão, na primeira abertura do painel); tipo que não está nelas mostra "Aviso" e nunca quebra a tela (o roadmap: "um tipo desconhecido não quebra a tela"). Título e corpo aparecem como vêm do servidor.
- Contador: vem sempre do servidor (`unread-count`), nunca calculado no cliente; relido ao assinar (`ready`/`reset`), a cada `notifications.notification`, depois de "marcar como lida"/"marcar todas" e no "Tentar de novo"; mais de 99 mostra "99+"; zero esconde o número. Falha na leitura do contador mantém o último valor e não derruba a casca.
- Tempo real: uma assinatura por sessão; a sessão que termina (`Ended`) para a assinatura, e uma sessão nova nasce com estado novo (chave do `sessionId`); a assinatura caída sem erro deixa o sino com o último valor até a próxima sessão ou o "Tentar de novo" do painel.
- "Marcar como lida" é idempotente no servidor; "marcar todas" relê a lista e o contador depois (não zera no cliente às cegas). Falha de rede: "Não foi possível confirmar a leitura." e relê.
- Preferências: o diálogo lista todos os tipos com a `description`; "No painel" desabilitado (e ligado) nos obrigatórios; "Push" só com "No painel" ligado (desligar o painel desliga o push); "Salvar" manda só os tipos mudados; os erros do contrato mostram a mensagem do catálogo; resultado desconhecido relê e avisa "Não foi possível confirmar as preferências." O push é do mobile: o desktop só mostra e grava a preferência.
- Permissões: nenhuma — o sino aparece para todo usuário autenticado da casca; nenhuma tela lê o `me` (ADR 0013); o servidor decide o que é de cada um.
- LGPD: título e corpo nunca vão a log nem a `toString`.
- Features não chamam o `sdk` (ADR 0008).
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: sino com descrição "Notificações"; painel "Notificações", filtros "Todas" e "Não lidas", ações "Marcar como lida", "Marcar todas como lidas", "Preferências", "Carregar mais", "Tentar de novo", "Fechar"; vazio "Nenhuma notificação."; não lida marcada com "Nova"; diálogo "Preferências de notificação", colunas "Tipo", "No painel", "Push", observação "Obrigatório" nos obrigatórios, botões "Salvar" e "Cancelar".
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, os `Live*Check` do testador) só o testador altera; parâmetros novos de `ShellScreen`, `AppRoot` e composables entram no fim (ou antes do lambda final), com padrão; o desenvolvedor para (DONE_WITH_CONCERNS) se a compilação exigir mexer num arquivo do testador.

## Review Focus

1. **Rajada de notificações** (várias mensagens seguidas no tópico): no máximo uma leitura do contador em voo e uma pendente; o valor final é o do servidor. Teste na Task 2 (`burstOfMessagesReadsTheCountAtMostTwice`).
2. **"Marcar todas" com uma nova chegando** (a mensagem chega durante a chamada): o contador final vem da releitura, não do zero. Teste na Task 2 (`readAllRereadsInsteadOfZeroing`).
3. **Troca de sessão com a assinatura viva** (logout e login com outro usuário): nenhuma leitura da sessão velha altera o estado novo; a assinatura velha é cancelada. Teste na Task 2 (`newSessionStartsCleanAndCancelsTheOld`).
4. **Tipo desconhecido ou preferências que falham** (um tipo novo do servidor; a leitura das preferências dá erro): o rótulo vira "Aviso" e o painel continua. Teste na Task 2 (`unknownTypeOrFailedPreferencesShowTheGenericLabel`).
5. **Preferência inválida** (desligar o painel de um obrigatório forçado, push sem painel): recusado no diálogo antes da rede; o `422`/`400` do servidor mostra a mensagem do catálogo. Teste na Task 3 (`invalidPreferencesAreRefusedLocallyAndByTheServer`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-27).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008 e o 0013; não há `ARCHITECTURE.md`); não muda contrato público nem formato persistido (só consome as operações de notificações do contrato fixado); não toca persistência; não muda fronteira de módulo (fachada nova no `core`, no padrão das outras; porta no `app`; o tempo real usa o `core.realtime` que o M1 já entregou); não traz peça nova de runtime. A mudança no `ShellScreen` é um parâmetro com padrão, interno ao `app`.

---

### Task 1: Notificações no `core`

**Objetivo:** o `core` lista as notificações em páginas, lê o contador, lê uma notificação, marca uma e todas como lidas, e lê e grava as preferências.

**Critérios de aceite:**
- `NotificationsFacadeTest.pageSendsTheFilter` (`unread = true` só quando pedido; `Page<NotificationResponse>`, cursor em branco como fim), `unreadCountReadsTheNumber`, `notificationReadsOneAndTypesTheNotFound` (o nome original falava em ETag, que a fachada não expõe) (`404 NOTIFICATION_NOT_FOUND` tipado), `readIsIdempotent` (devolve a notificação), `readAllReturnsHowMany`.
- `preferencesReadAll` (lista na ordem do servidor) e `updateSendsOnlyTheGivenTypes` (`type`, `inApp` e `push` sempre explícitos; lista vazia lança `LocalValidationException` antes da rede; tipo repetido ou push sem painel recusados antes da rede; os três erros do contrato tipados).
- `toString` dos tipos do `core` sem título nem corpo.
- A fachada entra no `ZenyCore` como `core.notifications`.
- Verificação: grupo do `core` (`--tests '*Notification*'`), do `app` (`--tests '*Shell*'`) e do `demo-seed`, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/NotificationsFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; testes em `core/src/test/.../facade/`.

**Tamanho:** ~35 min; 2 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: O sino, o contador ao vivo e o painel

**Objetivo:** o topo da casca mostra o sino com o contador do servidor, atualizado pelo tópico `notifications`; o sino abre o painel com a lista, o detalhe, "marcar como lida" e "marcar todas".

**Critérios de aceite:**
- Porta: `NotificationsSource` (`ServerConnection.notificationsSource(): NotificationsSource? = null`, no padrão das outras; sem a porta, o sino não aparece) com as leituras e escritas da Task 1, `events(topics)` e `preferences()`.
- `NotificationsStateTest`:
  - `subscribesOnceAndReadsTheCountOnReady` (o tópico `notifications`; o contador relido no `ready`, no `reset` e a cada `notifications.notification`); `burstOfMessagesReadsTheCountAtMostTwice` (Review Focus 1);
  - `badgeShowsTheServerCount` ("99+" acima de 99; zero esconde); `countFailureKeepsTheLastValue`;
  - `panelLoadsOnOpenAndPages` (lista da mais nova para a mais antiga; "Não lidas" com `unread = true`; "Carregar mais"; a nova mensagem com o painel aberto relê a primeira página);
  - `markOneAsRead` e `readAllRereadsInsteadOfZeroing` (Review Focus 2; critério 2 da etapa: depois de "marcar todas", o contador relido é zero);
  - `detailShowsTitleBodyAndTime` (hora no fuso do hotel, `businessDay()`; sem fuso, "—"); abrir o detalhe de uma não lida a marca como lida;
  - `unknownTypeOrFailedPreferencesShowTheGenericLabel` (Review Focus 4);
  - `newSessionStartsCleanAndCancelsTheOld` (Review Focus 3);
  - `unknownReadResultWarnsAndRereads`; `toString` sem título nem corpo.
- Casca: `ShellScreen` ganha o parâmetro `notifications: @Composable () -> Unit = {}` antes do `areaContent` (as chamadas existentes continuam compilando), desenhado no `TopBar`; o `AppRoot` cria o `NotificationsState` com `remember(source, sessionId)` e fecha no `DisposableEffect`. Teste de casca `NotificationsShellTest.bellShowsTheCountAndOpensThePanel`.
- Telas (`NotificationsScreenTest`): `notifications-bell`, `notifications-badge`, `notifications-panel`, `notifications-filter-<ALL|UNREAD>`, `notification-row-<índice>`, `notification-read-<índice>`, `notifications-read-all`, `notifications-more`, `notifications-empty`, `notifications-preferences`, `notification-detail`, `notifications-message`.
- Verificação: grupo do `app` (`--tests '*Notification*' --tests '*Shell*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/notifications/` (`NotificationsSource.kt`, `NotificationsState.kt`, `NotificationsPanel.kt`, `NotificationText.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/shell/ShellScreen.kt`; `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../notifications/` e a casca.

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** Task 1 (`NotificationsFacade`, `NotificationPreference`).

### Task 3: As preferências

**Objetivo:** o painel abre o diálogo de preferências, com todos os tipos, o painel e o push por tipo, as regras dos obrigatórios e a gravação.

**Critérios de aceite:**
- `NotificationPreferencesStateTest`: `listsEveryTypeWithItsDescription`; `mandatoryKeepsThePanelOn` ("No painel" ligado e desabilitado; "Obrigatório"); `pushNeedsThePanel` (desligar o painel desliga o push; push só com painel); `saveSendsOnlyTheChangedTypes`; `savedPreferencesComeBackOnReopen` (critério 3 da etapa: depois de salvar, reabrir o diálogo lê do servidor e mostra o gravado); `invalidPreferencesAreRefusedLocallyAndByTheServer` (Review Focus 5); `unknownSaveResultWarnsAndRereads`; `noDoubleSubmitWhileSaving`.
- Telas (`NotificationPreferencesScreenTest`): `notification-preferences-dialog`, `preference-row-<índice>`, `preference-in-app-<índice>`, `preference-push-<índice>`, `preference-mandatory-<índice>`, `preferences-save`, `preferences-cancel`, `preferences-message`.
- Verificação: grupo do `app` (`--tests '*Notification*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/notifications/` (`NotificationPreferencesState.kt`, `NotificationPreferencesDialog.kt`, novos; `NotificationsPanel.kt` para o botão; `NotificationsSource.kt` para a gravação); testes em `app/src/test/.../notifications/`.

**Tamanho:** ~40 min; 4 arquivos de produção.

**Depende de:** Task 1 (`updatePreferences`) e Task 2 (o painel e a porta).

### Verificação ao vivo (testador de etapa)

> **Correção:** o critério 1 foi provado pela diferença de caixa (`billing.cashier-shift-difference`), com o administrador observando e os opt-ins `ZENY_LIVE_HOUSEKEEPING=1` e `ZENY_LIVE_CASHIER=1`; o texto abaixo, pela `room-released`, ficou superado (ver a correção no topo de "Fatos").

O testador de etapa escreve a `LiveNotificationsCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, com `ZENY_LIVE_HOUSEKEEPER_*` e `ZENY_LIVE_VIEWER_*`; credenciais nunca impressas): (1) com o `NotificationsState` real da Recepcionista (VIEWER) aberto, a Governanta leva uma UH vaga de não pronta a pronta por uma operação de governança que avisa (a inspeção voluntária `POST /api/v1/room-inspections` aprovando uma UH limpa com inspeção pendente, por `curl`, como a `LiveRoomMapCheck` já faz para escritas fora do `app`; ou a que o testador achar no servidor), e o contador da Recepcionista sobe em até 2 s, sem recarregar (critério 1, pela `room-released`: o servidor não tem aviso de diferença de caixa, H2); (2) "marcar todas como lidas" zera o contador relido (critério 2); (3) as preferências gravadas reaparecem ao reabrir, e a verificação as devolve ao que eram (critério 3). Ela deixa a UH como encontrou quando possível. O orquestrador roda e guarda o XML.

## Interfaces

Existentes, consumidas:

```kotlin
// core
class RealtimeClient { fun subscribe(topics: Set<String>): Flow<RealtimeEvent> }   // core.realtime
sealed interface RealtimeEvent { object Ready; object Reset; data class Message(val type: String, val id: String, val version: Long) }
// app.shell
@Composable fun ShellScreen(state: ShellState, onLogout: () -> Unit, areaContent: @Composable (Area, Set<String>) -> Unit = …)
```

Produzidas pela Task 1:

```kotlin
// core.facade
data class NotificationPreference(val type: String, val description: String, val inApp: Boolean, val push: Boolean, val mandatory: Boolean)
data class PreferenceChange(val type: String, val inApp: Boolean, val push: Boolean)
data class AppNotification(val id: String, val type: String, val title: String, val body: String, val createdAt: String, val readAt: String?, val version: Long)   // toString sem título nem corpo (LGPD)
class NotificationsFacade {
    suspend fun page(unreadOnly: Boolean, cursor: String?, limit: Int = 30): Page<AppNotification>
    suspend fun unreadCount(): Int
    suspend fun notification(id: String): AppNotification
    suspend fun read(id: String): AppNotification
    suspend fun readAll(): Int
    suspend fun preferences(): List<NotificationPreference>
    suspend fun updatePreferences(changes: List<PreferenceChange>): List<NotificationPreference>
}
// ZenyCore: val notifications: NotificationsFacade
```

Produzidas pela Task 2:

```kotlin
// app.notifications
interface NotificationsSource { /* as operações da Task 1 */ fun events(topics: Set<String>): Flow<RealtimeEvent>; suspend fun businessDay(): BusinessDay }
class NotificationsState(source: NotificationsSource, scope: CoroutineScope) { val badge: String?; fun openPanel(); fun close() }
@Composable fun ShellScreen(state: ShellState, onLogout: () -> Unit, notifications: @Composable () -> Unit = {}, areaContent: …)
```

Produzidas pela Task 3:

```kotlin
// app.notifications
class NotificationPreferencesState(source: NotificationsSource, scope: CoroutineScope) { fun open(); fun save(); fun cancel(); fun close() }
```
