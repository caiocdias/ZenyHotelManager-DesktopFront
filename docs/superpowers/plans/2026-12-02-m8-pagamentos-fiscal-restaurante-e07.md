# M8 E07 — Simulação do expurgo dos dados sensíveis — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** quem tem `guests.purge.simulate` abre, na "Gestão", a seção da simulação do expurgo dos dados sensíveis da FNRH e vê o modo do job, o prazo, o teto da FNRH, o instante de corte e as seis contagens, cada uma com rótulo e explicação em pt-BR; a tela só lê e avisa que a consulta fica na trilha de auditoria.

**Architecture:** o `core` ganha a fachada `GuestPurgeFacade` (`GET /api/v1/guests/sensitive-data-purge/simulation`, operação `simulateGuestSensitiveDataPurge` do `GuestsApi`), exposta como `ZenyCore.guestPurge`, com um tipo de domínio próprio. O `app` ganha a porta `PurgeSimulationSource` na `ServerConnection` e a seção "Expurgo de dados sensíveis" na `ManagementArea`, no molde da seção "Auditoria" (porta pedida só com a permissão). A área "Gestão" passa a aparecer também para quem só tem `guests.purge.simulate`. Uma verificação ao vivo no `demo-seed` prova a leitura pelo Gerente semeado, a recusa para a Recepcionista e a entrada na trilha. Fronteira pelo ADR 0008.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml`, kotlin.test com `MockEngine` no `core`, testes de estado e de UI do Compose em `app/src/test/kotlin/com/zeny/desktop/app/management/`, `Live*Check` opt-in no `demo-seed`.

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E07 — Simulação do expurgo dos dados sensíveis" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2, o ADR [0008](../../adr/0008-fronteira-core-sdk.md) e o schema `SensitiveDataPurgeSimulationResponse` de `api/openapi.yaml` (linha ~32738; descrição da operação na linha ~6841).

**Riscos:** autenticação ou autorização (a área "Gestão" e a seção nova dependem de `guests.purge.simulate` nas permissões efetivas; o conjunto de permissões da área muda, e quem não tem a permissão precisa ver o menu exatamente como antes; o servidor decide, e `403` vira mensagem em pt-BR).

## Global Constraints

- **Fronteira** (ADR 0008): o `app` (inclusive `app/src/test`) não usa `io.ktor.client` nem `RawSdkAccess`; o que é novo de rede entra no `core`.
- **Só leitura:** a tela não tem ação de escrita nem de mudar o modo (configuração do host do servidor). Cada leitura grava uma entrada na trilha: a seção lê uma vez ao abrir e de novo só pelo botão "Simular de novo"; nenhuma releitura automática ou periódica.
- **Regras do design §6.2:** nada de JSON ou `code` cru na tela; `configuredMode` é enum extensível: valor desconhecido aparece como "Outro (VALOR)" e não derruba a seção; erros pelo `ErrorCatalog` (`403` → texto do catálogo; falha de rede ou `5xx` → mensagem com "Tentar de novo").
- **Hotel em produção:** sem `guests.purge.simulate`, a lista de áreas e as seções da "Gestão" ficam iguais às de antes (os papéis da VPS criados antes do servidor novo não têm a permissão). A porta da seção nem é pedida sem a permissão.
- **Textos (pt-BR, exatos):**
  - seção: `Expurgo de dados sensíveis`; título do quadro: `Simulação do expurgo dos dados sensíveis da FNRH`;
  - aviso fixo: `Esta consulta só conta: nenhum dado é apagado. Cada simulação fica registrada na trilha de auditoria.`; nota: `Ligar ou mudar o modo é configuração do servidor.`;
  - modo (`Modo do job`): `OFF` → `Desligado — o job não roda`; `SIMULATE` → `Simulação — o job só conta, sem apagar`; `PURGE` → `Expurgo — o job apaga os dados vencidos`; outro → `Outro (VALOR)`;
  - `Prazo`: `<retentionDays> dias depois do último check-out ou da gravação do dado`; `Teto da FNRH`: `<fnrhHoldCapDays> dias a mais para uma submissão da FNRH com falha`; `Instante de corte`: `asOf` no fuso do hotel, `dd/MM/yyyy HH:mm` (sem fuso conhecido, o do sistema);
  - contagens (rótulo — explicação): `notDue` `No prazo` — `Titulares ainda dentro do prazo.`; `wouldPurge` `A expurgar` — `Titulares cujos dados sensíveis seriam apagados agora (inclui os que passaram do teto).`; `wouldPurgePastCap` `A expurgar depois do teto` — `Incluídos em "A expurgar": a FNRH ainda está pendente, mas o teto passou.`; `heldInHouse` `Retidos por estadia` — `Prazo vencido, mas com estadia em curso.`; `heldFnrhBlocking` `Retidos pela FNRH pendente` — `Submissão da FNRH pendente; não há teto.`; `heldFnrhCapped` `Retidos pela FNRH com falha` — `Submissão da FNRH com falha; retidos até o teto.`;
  - botão: `Simular de novo`; trilha: a ação `guests.sensitive-data-purge.simulate` ganha o rótulo `Simulação do expurgo de dados sensíveis` na "Auditoria".
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (no máximo 20 min por comando); nenhum laço de espera sem teto.
- A verificação de cada fatia é a verificação rápida do `CLAUDE.md` e inclui `:<módulo>:detektMain :<módulo>:detektTest` (o `detekt` simples não as roda).
- Docs e textos de UI em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul: desenvolvedor` no mesmo parágrafo do `Co-Authored-By`.
- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura.

## Revisão de arquitetura

- **Veredito:** dispensada. Conferido: a etapa usa uma operação que já existe no pin (`db424c51c752`) pelo `core` (ADR 0008), no molde das fachadas e seções existentes; não cria nem contraria ADR ou ARCHITECTURE; não quebra contrato público (só acrescenta uma fachada ao `core`, uma porta com implementação padrão `null` à `ServerConnection` e uma seção à "Gestão"); sem migração, sem fronteira nova de módulo e sem peça nova de runtime. A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

## Review Focus

1. Usuário com só `guests.purge.simulate` (nenhuma outra permissão da "Gestão"): a área aparece e a única seção oferecida é a do expurgo; usuário sem ela: áreas e seções iguais às de antes. Teste na Task 2.
2. `configuredMode` desconhecido (`"ARCHIVE"`) ou contagens zeradas: a seção mostra "Outro (ARCHIVE)" e os zeros, sem cair. Teste na Task 1 (core preserva o valor) e na Task 2 (tela).
3. Leitura com `403` (permissão retirada depois do login) ou falha de rede: mensagem do catálogo, sem JSON, com "Tentar de novo" na falha de rede; a sessão e as outras seções seguem. Teste na Task 2.
4. Cliques repetidos em "Simular de novo" enquanto uma leitura está em curso: no máximo uma requisição por vez (botão desabilitado durante a leitura), para não multiplicar entradas na trilha. Teste na Task 2.
5. Corpo com campo a mais ou `asOf` com fração de segundo e deslocamento (`2026-12-02T10:15:30.123456-03:00`): o `core` lê sem falhar e a tela formata no fuso do hotel. Teste na Task 1 e na Task 2.

---

### Task 1: A simulação no `core` e a verificação ao vivo

**Objetivo:** o `core` lê a simulação do expurgo num tipo de domínio próprio; uma verificação ao vivo prova, contra o `zeny-front`, que o Gerente semeado lê a simulação, que a Recepcionista é recusada com `403` e que a consulta aparece na trilha de auditoria.

**Áreas tocadas:** `core` (novo `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestPurgeFacade.kt`; `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`), testes em `core/src/test/kotlin/com/zeny/desktop/core/facade/`; `demo-seed` (`demo-seed/src/test/kotlin/com/zeny/desktop/seed/sdk/LivePurgeSimulationCheck.kt`, `demo-seed/build.gradle.kts` com `inputs.property` de `ZENY_LIVE_PURGE_SIMULATION` como o `ZENY_LIVE_CARD_TOKEN`); a linha da verificação em `tools/server-env/LEIA-ME.md` §6, ao lado das outras `Live*Check`.

**Tamanho:** ~35 min; ~3 arquivos de produção (mais o teste ao vivo).

**Depende de:** nenhuma.

**Interfaces (produz, para a Task 2):** pacote `com.zeny.desktop.core.facade`:
- `data class PurgeSimulation(val asOf: String, val configuredMode: String, val retentionDays: Long, val fnrhHoldCapDays: Long, val notDue: Int, val wouldPurge: Int, val wouldPurgePastCap: Int, val heldInHouse: Int, val heldFnrhBlocking: Int, val heldFnrhCapped: Int)` — `asOf` como o texto ISO-8601 que o servidor mandou; `configuredMode` com o valor cru, inclusive desconhecido.
- `object PurgeModes { const val OFF = "OFF"; const val SIMULATE = "SIMULATE"; const val PURGE = "PURGE" }`.
- `class GuestPurgeFacade` com `suspend fun simulation(): PurgeSimulation`; `ZenyCore.guestPurge: GuestPurgeFacade`. Erros sobem como `ApiError` (`403` com o `code` do servidor).

**Critérios de aceite:**
- Teste do `core` com `MockEngine`: `GET /api/v1/guests/sensitive-data-purge/simulation` com o corpo do contrato gera o `PurgeSimulation` com os dez campos; `configuredMode` `"ARCHIVE"` e um campo a mais no corpo são lidos sem falhar; `asOf` com fração e deslocamento é preservado — `./gradlew :core:test --tests '*GuestPurge*'`.
- `403` (`code` `FORBIDDEN` ou o do servidor) sobe como `ApiError` com o `code`; `5xx` sobe como o erro de servidor do `core` — mesmo comando.
- Ao vivo (`LivePurgeSimulationCheck`, opt-in `ZENY_LIVE_PURGE_SIMULATION=1`, pulada sem ele): como o Gerente semeado (login `gerente` do `DemoCatalog`, senha `ZENY_SEED_MANAGER_PASSWORD`; siga o molde de login das outras `Live*Check`, inclusive troca de senha no primeiro acesso, se houver), `core.guestPurge.simulation()` responde com `configuredMode` `SIMULATE` (o `zeny-front` sobe o expurgo em `SIMULATE`, M0 E06), `retentionDays > 0` e `wouldPurge >= wouldPurgePastCap >= 0`; como a Recepcionista (`ZENY_LIVE_RECEPTIONIST_LOGIN`/`_PASSWORD`), a mesma leitura dá `ApiError` `403`; a trilha (`core.audit.entries`, filtrando pela ação se o `AuditFilter` permitir, senão procurando nas primeiras páginas, como Gerente ou, se ele não tiver `audit.read`, como o administrador de `ZENY_LIVE_ADMIN_*`) tem uma entrada `guests.sensitive-data-purge.simulate` do Gerente posterior ao instante anterior à chamada — `(set -a; . /home/caio/repos/ZenyHotelManager-DesktopFront/.server/seed-secrets.env; . /home/caio/repos/ZenyHotelManager-DesktopFront/.server/live-secrets.env; set +a; ZENY_LIVE_PURGE_SIMULATION=1 timeout 900 ./gradlew :demo-seed:test --tests '*LivePurgeSimulationCheck*' --rerun)` com 1 teste ou mais, 0 pulados, 0 falhas. Nenhum segredo nem a resposta inteira no log do teste.
- Verificação rápida: `timeout 1200 ./gradlew :core:test --tests '*GuestPurge*' --tests '*ZenyCore*' :core:ktlintCheck :core:detektMain :core:detektTest :demo-seed:ktlintCheck :demo-seed:detektMain :demo-seed:detektTest` verde.

### Task 2: A seção "Expurgo de dados sensíveis" na "Gestão"

**Objetivo:** quem tem `guests.purge.simulate` vê a área "Gestão" e nela a seção "Expurgo de dados sensíveis", que lê a simulação ao abrir e mostra modo, prazo, teto, instante de corte e as seis contagens com rótulo e explicação; sem a permissão, nada muda no menu; a trilha mostra a consulta com rótulo pt-BR.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (novos `PurgeSimulationSource.kt` com a porta e a constante `GUESTS_PURGE_SIMULATE = "guests.purge.simulate"`, `PurgeSimulationState.kt`, `PurgeSimulationScreen.kt`, `PurgeSimulationText.kt`; `ManagementArea.kt` com `ManagementSection.PURGE_SIMULATION` depois de `AUDIT`, a porta em `Sources` e no `none`, e o KDoc; `AuditText.kt` com o rótulo da ação); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt` (`fun purgeSimulationSource(): PurgeSimulationSource? = null` na base e a implementação sobre `core.guestPurge` e o fuso de `core.hotel.businessDay().zone`, como a `auditSource`); `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt` (`"guests.purge.simulate"` no conjunto da `MANAGEMENT` e o KDoc de `IMPLEMENTED_AREAS`); testes em `app/src/test/kotlin/com/zeny/desktop/app/management/` e `app/src/test/kotlin/com/zeny/desktop/app/shell/`.

**Tamanho:** ~50 min; ~8 arquivos de produção.

**Depende de:** Task 1 (`PurgeSimulation`, `PurgeModes`, `ZenyCore.guestPurge`).

**Interfaces (consome):** as da Task 1. Produz `interface PurgeSimulationSource { suspend fun simulation(): PurgeSimulation; suspend fun hotelZone(): ZoneId? }`.

**Critérios de aceite:**
- Com a porta falsa devolvendo uma simulação, a seção mostra o título, o aviso e a nota fixos, o modo, o prazo, o teto, o instante de corte formatado no fuso do hotel e as seis contagens, cada uma com o rótulo e a explicação exatos das Global Constraints; nenhum texto da tela contém `{`, `"configuredMode"` nem nome de campo — teste de UI do Compose — `./gradlew :app:test --tests '*PurgeSimulation*'`.
- `configuredMode` `"ARCHIVE"` aparece como "Outro (ARCHIVE)"; `OFF`, `SIMULATE` e `PURGE` com os textos exatos; contagens zeradas aparecem como `0` — mesmo comando.
- Abrir a seção chama a porta uma vez; "Simular de novo" chama de novo, e fica desabilitado enquanto uma leitura está em curso (dois cliques seguidos = uma chamada a mais) — teste de estado — mesmo comando.
- `403` mostra o texto do catálogo, sem "Tentar de novo"; falha de rede mostra a mensagem com "Tentar de novo", que relê — mesmo comando.
- `visibleAreas` com só `guests.purge.simulate` inclui `MANAGEMENT`; a `ManagementArea` com só essa permissão oferece só a seção nova; com o conjunto de permissões de um papel sem ela (por exemplo, o da Recepcionista e o de um Gerente antigo com `audit.read`), as áreas e as seções oferecidas são as mesmas de antes e `purgeSimulationSource()` não é chamada — `./gradlew :app:test --tests '*PurgeSimulation*' --tests '*Areas*' --tests '*ManagementArea*'`.
- `AuditText.action("guests.sensitive-data-purge.simulate")` devolve `Simulação do expurgo de dados sensíveis` — `./gradlew :app:test --tests '*Audit*'`.
- Verificação rápida: `timeout 1200 ./gradlew :app:test --tests '*PurgeSimulation*' --tests '*Areas*' --tests '*ManagementArea*' --tests '*Audit*' --tests '*Shell*' :app:ktlintCheck :app:detektMain :app:detektTest` verde.
