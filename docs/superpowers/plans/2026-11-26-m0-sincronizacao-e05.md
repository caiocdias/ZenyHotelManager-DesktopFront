# M0 E05 — Sincronizar com o servidor em `c942a356df5f` — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** apontar o front para a `main` do servidor em `c942a356df5f959e064589cef79e3c8e3cdb0f50`, com o SDK regenerado (415 operações, inclusive as respostas em CSV e XLSX e o esquema `paymentsWebhookToken`), o catálogo de erros com os códigos novos, a alteração de reserva reenviando a hora prevista lida (ADR 0016), a auditoria dos outros `PUT` do `core` e a regressão ao vivo verde contra o servidor novo, recriado do zero.

**Architecture:** o pin e a cópia do contrato mudam pelo mecanismo da E01 (`tools/server-pin.sh`), e o `sdk` é regenerado pelo plugin do ogen sem código à mão (ADR 0007). Como o ogen gera os campos opcionais novos com o padrão `= Option.Undefined`, o SDK novo compila sem tocar nas fachadas, e a alteração de reserva passaria a apagar a hora prevista sem aviso; por isso o ADR 0016 é uma fatia própria, no `core` (`BookingsFacade`) e no state holder do `app` que guarda a leitura que abriu a edição. O catálogo de erros fica no `core/error`. A regressão ao vivo usa o ambiente `zeny-front` (ADR 0003) recriado em `c942a356df5f`.

**Fora das tarefas (orquestrador, no fechamento):** regenerar o pacote `build/demo-package/` do checkout principal sobre o HEAD final (`./gradlew :app:desktopJar :demo-seed:seedJar`, `tools/server-env/package.sh`, `tools/server-env/save-images.sh`), conferir `docs/pedidos-servidor.md` sem mudança de estado e o servidor igual (`status --porcelain` e `worktree list`), e acrescentar a etapa à lista "Validações acumuladas no Windows" do README como item 8.

**Tech Stack:** Kotlin, ogen 0.16.1, kotlinx.serialization, Ktor `MockEngine`, JUnit 5 (`kotlin.test`), Compose (state holders do `app`), bash (`tests/run.sh`), Docker Compose (`tools/server-env/`).

**Spec:** seção "E05" de [`docs/roadmaps/roadmap-m0-sincronizacao.md`](../../roadmaps/roadmap-m0-sincronizacao.md), com o design [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../specs/2026-11-10-front-desktop-design.md) §5, §6.4 e §7.3, os ADRs [0002](../../adr/0002-servidor-fixado-e-contrato-copiado.md), [0003](../../adr/0003-ambiente-do-servidor-isolado.md), [0007](../../adr/0007-gerador-do-sdk.md), [0008](../../adr/0008-fronteira-core-sdk.md), [0014](../../adr/0014-campos-com-padrao-sempre-explicitos.md) e [0016](../../adr/0016-alteracao-reenvia-o-valor-lido.md), e as regras 3, 5 e 7 de [`docs/roadmaps/README.md`](../../roadmaps/README.md).

**Riscos:** parsing de entrada externa não confiável (o SDK regenerado decodifica as respostas do servidor novo, inclusive `text/csv` e XLSX, e o catálogo traduz códigos de erro); migração ou escrita destrutiva de dados (o `down -v` da Task 3 apaga os volumes e tem de atingir só o projeto `zeny-front`; a Task 2 existe para que nenhum `PUT` apague por omissão a hora prevista ou outro anulável, ADR 0016); concorrência (o valor reenviado tem de ser o da leitura cujo `ETag` vai no `If-Match`); autenticação ou autorização (o webhook Pix usa o esquema `paymentsWebhookToken`, e o `AuthPlugin` não pode mandar o `Bearer` do usuário a ele pelo `core`); dado pessoal ou segredo (`updateGuest`, `recordGuestSensitiveData` e `updateCompany` na auditoria da Task 2, e os segredos do seed e das verificações ao vivo na Task 3).

## Global Constraints

- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é **só leitura**: `git -C … rev-parse`, `show <commit>:<arquivo>`, `cat-file`, `archive`, `diff`. Nada de `worktree add`, `checkout`, `fetch` ou arquivo novo lá.
- `api/openapi.yaml` é cópia **byte a byte** do contrato no commit fixado, e `contract_sha256` em `api/server-pin.properties` confere com ela. O pin é `c942a356df5f959e064589cef79e3c8e3cdb0f50`, mesmo que a `main` do servidor ande durante a etapa. Nunca edite os dois arquivos à mão: só por `tools/server-pin.sh`.
- O `sdk` não é versionado e não tem código à mão, filtro nem `typeMapping`. Se o ogen não gerar ou não compilar as respostas `text/csv` ou XLSX, o esquema `paymentsWebhookToken` ou qualquer operação nova, pare e devolva `BLOCKED`: trocar de gerador, excluir operação ou escrever código no `sdk` é decisão de arquitetura (ADR 0007, critério 1).
- ADR 0016: numa alteração por substituição (`PUT` de recurso lido), todo campo da requisição vai explícito — o valor editado, ou o **valor lido** (inclusive `null`) para o que a tela não edita. `Option.Undefined` numa alteração só para o campo cujo "ausente" o contrato descreve como "mantém o atual". Nunca `""` para apagar. Na criação vale o ADR 0014 (`Option.Undefined` é "sem valor"). Os `PUT` do `demo-seed` (`updateHotel`, `updateHotelTaxSettings`) ficam fora.
- Sem funcionalidade nova: nenhuma tela, campo visível ou edição da hora prevista (M6 E14), nenhuma fachada de OS, relatórios, arquivo, pendências, Pix ou provedores (M6 E08, E12, E13; M7 E14, E15), nenhum rótulo de tipo de notificação novo (M6 E05). Nenhuma fachada do `core` chama `receivePixWebhook`.
- O ambiente do front usa sempre o projeto compose `zeny-front`, a imagem `zeny-hotel-manager:<commit curto>` e a porta 8088. Nunca o projeto `zeny` nem a imagem `:dev`. `down` e `down -v` só atingem `zeny-front`. O override não liga o `FAKE_PSP` nem aponta a FNRH para mock (ruling da análise). Não dispare o fechamento manual do dia.
- `docker compose config` sem filtro imprime as chaves e senhas do `.env` real: nunca rode nem cole essa saída. Só `--services`, `--images` e `--format json` filtrado por `python3 -I` nos campos `name` e `services.proxy.ports`.
- Segredos nunca entram no Git, em relatório, em log de teste nem na saída de comando: arquivos de segredo com modo 600, carregados num subshell (`set -a; . <arquivo>; set +a`), sem `echo` nem `env` que mostre valores, nem hash deles.
- Testes em que o `testador` já commitou (algum commit com o trailer `Soul: testador` em `git log -- <arquivo>`) são adaptados pelo testador, não pelo desenvolvedor (regra do `C-M6`). Entre eles: `SdkAttackTest`, `SdkCriteriaTest`, `SdkPatchOperationAttackTest`, `ErrorCatalogContentTest`, `ErrorCatalogNewContractCodesTest`, `BookingsFacadeAtaqueTest`, `SyncE04AttackTest` e `tests/test_package_gate_etapa_ataque.sh`. O desenvolvedor lista no relatório o que quebra neles; o orquestrador leva ao testador antes da revisão da fatia.
- Um Gradle por vez no notebook, salvo memória livre folgada (decisão 4 do handoff da E04; o orquestrador do servidor está ativo). Nunca `./gradlew --stop`. Se o build cair com "daemon disappeared", repita uma vez. Todo comando longo leva `timeout` (Gradle: `timeout 1500`), e nada de laço de espera.
- Documentação em pt-BR; código e identificadores em inglês. Commits em pt-BR, no estilo do histórico, com o trailer `Soul:` da soul que commita.

## Review Focus

1. **Hora prevista apagada por omissão ou por string vazia:** a alteração de reserva que não mexe na hora tem de reenviar exatamente o valor lido (`"HH:mm:ss"`), e a leitura nula tem de sair `"expectedArrivalTime": null` explícito — não ausente, nem `""`. Testes de corpo na Task 2 para os três casos (valor, nulo, campo ausente na leitura por servidor antigo → `null`).
2. **Leitura velha reenviada:** se a tela relê a reserva (depois de um `412` ou de uma alteração aceita), o valor reenviado é o da leitura nova, a mesma cujo `ETag` vai no `If-Match`. Teste do state holder na Task 2 com duas leituras de horas diferentes.
3. **Outro `PUT` com anulável que vai `Option.Undefined`:** a auditoria da Task 2 lista campo por campo e corrige com teste; o critério é o JSON enviado, não o código-fonte.
4. **Webhook Pix chamado com o token do usuário:** o `401` dele viraria `SessionEnded`. A caracterização da Task 1 prova o esquema declarado e que nenhuma fachada do `core` referencia `receivePixWebhook`.
5. **Resposta CSV/XLSX decodificada como JSON:** registrar o tipo que o ogen gera (Task 1) para a M6 E08 e a E13; nenhum código do front consome essas operações nesta etapa.

---

### Task 1: Pin, contrato e SDK em `c942a356df5f`, catálogo de erros e webhook Pix caracterizado

**Objetivo:** fixar o servidor em `c942a356df5f`, regenerar o SDK com as 415 operações, caracterizar o webhook Pix fora do `core` e cobrir no catálogo de erros todos os códigos do contrato novo, com o gate da fatia verde.

**Critérios de aceite:**
- `api/server-pin.properties` tem `commit=c942a356df5f959e064589cef79e3c8e3cdb0f50`, e `sha256sum api/openapi.yaml`, `grep contract_sha256 api/server-pin.properties` e `git -C /home/caio/repos/ZenyHotelManager show c942a356df5f:api/openapi.yaml | sha256sum` dão `98e7f94dac48800af0ee3bc95868663e1a549efbd0bc587c46db1dcafc688094`; o `README.md` cita o commit novo (`bash tests/run.sh tests/test_docs_ataque.sh`).
- `tools/server-drift.sh` sai com `igual (código 0)` (ou, se a `main` do servidor andou, a saída vai ao relatório e o pin fica).
- `./gradlew :sdk:test` verde, com `SdkAttackTest.everyOperationInTheContractHasAGeneratedMethod` amarrando 415 `operationId` e as classes das tags `maintenance`, `payments` e `reporting` na lista (adaptação do testador, ver Global Constraints); o teste do `PATCH` único continua verde.
- Um teste novo do desenvolvedor, `SdkPaymentsWebhookTest` (em `sdk/src/test/kotlin/com/zeny/desktop/sdk/`), no molde de `SdkAttackTest.printAgentOperationsDeclarePrintAgentTokenScheme`, prova que `receivePixWebhook` é a única operação que declara `paymentsWebhookToken` e que ela não declara `bearerAuth`; e um teste do `core` (no `ZenyCoreAttackTest` se for do desenvolvedor, senão num arquivo novo) prova que nenhum fonte de `core/src/main` referencia `receivePixWebhook`.
- O teste do catálogo que lê os códigos do contrato (`ErrorCatalogTest`, via `ContractErrorCodes`) passa com o número novo, e nenhum código do contrato fica sem mensagem pt-BR. O relatório dá a contagem antiga (426), a nova e a lista dos códigos novos. Comando: `./gradlew :core:test --tests '*ErrorCatalog*'`.
- O relatório registra o tipo de retorno gerado para uma operação `…/csv` e uma `…/xlsx` (por exemplo, `getDayPanelCsv`), e se o ogen as gerou como corpo binário ou texto — nota para a M6 E08 e a E13.
- `git -C /home/caio/repos/ZenyHotelManager diff --stat 8c563cda0575 c942a356df5f -- gradlew gradlew.bat gradle/wrapper/` sai vazio, dito no relatório.
- Verificação rápida verde: `timeout 1500 ./gradlew :sdk:test :sdk:ktlintCheck :sdk:detekt :core:test :core:ktlintCheck :core:detekt :app:compileTestKotlin :demo-seed:compileTestKotlin`.

**Áreas tocadas:** `api/` (por script), `README.md`, `core/src/main/.../core/error/ErrorCatalog.kt`, testes novos em `sdk` e `core`, e os testes do desenvolvedor que quebrarem pela troca (contagens em testes do testador ficam com ele).

**Tamanho:** ~45 min de construção; 1 arquivo de produção (`ErrorCatalog.kt`), além do pin, do contrato e do `README.md`.

**Depende de:** nenhuma.

**Interfaces:**
- Produces: pin em `c942a356df5f`; SDK com 415 operações; `ReservationChangeRequest.expectedArrivalTime: Option<…?>` e `ReservationResponse.expectedArrivalTime` gerados (o relatório dá o tipo Kotlin exato de cada um, que a Task 2 consome); mensagens pt-BR para os códigos novos, no estilo das existentes (a redação das de manutenção, relatórios e pagamentos é revista nas etapas que as exibem). O relatório lista os arquivos de teste com commit do testador que não compilam ou falham na asserção depois da troca, com o erro; os critérios desta tarefa se conferem depois da adaptação.

**Notas:**
- Comece por `tools/server-pin.sh c942a356df5f959e064589cef79e3c8e3cdb0f50` e `./gradlew :sdk:compileKotlin`.
- Não toque em `BookingsFacade.changeRequestOf` aqui: ele compila (o campo novo tem padrão), e o comportamento é da Task 2.

### Task 2: A alteração reenvia o valor lido (ADR 0016) e auditoria dos `PUT` do `core`

**Objetivo:** a alteração de reserva reenvia o `expectedArrivalTime` da leitura que abriu a edição, inclusive o nulo, sem mudar os outros campos; e todo campo fora do `required` dos outros `PUT` do `core` vai explícito, com o valor editado ou o lido.

**Critérios de aceite:**
- `ReservationChangeInput` ganha `expectedArrivalTime: String?` (o texto como veio na leitura, `"HH:mm:ss"`, ou `null`), e `BookingsFacade.changeRequestOf` o manda como `Option.Some(valor)`, nunca `Option.Undefined`. Testes de corpo pelo `MockEngine` em `BookingsFacadeTest` (ou num arquivo novo do desenvolvedor): com `"14:30:00"` o JSON traz `"expectedArrivalTime":"14:30:00"`; com `null` traz `"expectedArrivalTime":null` explícito; e os outros campos (`adults`, `arrival`, `childAges`, `departure`, `nightlyRates`, `ratePlanId`, `roomTypeId`, `segment`, `specialRequests`) saem iguais aos de antes da mudança. Comando: `./gradlew :core:test --tests '*BookingsFacade*'`.
- O state holder da alteração (`ReservationChangeState.unchangedOf`) preenche `expectedArrivalTime` com o valor de `ReservationResponse.expectedArrivalTime` da leitura (ausente ou nulo → `null`), e toda alteração enviada leva o da leitura corrente. Testes em `ReservationChangeStateTest`: a alteração de datas sem mexer na hora reenvia a hora lida; depois de uma releitura com outra hora, o envio leva a nova. Comando: `./gradlew :app:test --tests '*ReservationChange*'`.
- O histórico da reserva (M3): o relatório diz se ele mostra os campos alterados pelo nome; se mostrar, `expectedArrivalTime` ganha o rótulo "Hora prevista de chegada", com teste, sem nome cru (`./gradlew :app:test --tests '*ReservationDetail*' --tests '*ReceptionText*'`).
- Uma verificação ao vivo nova (opt-in, no padrão das `Live*Check` do `app`, pulada sem a variável dela; por exemplo `LiveExpectedArrivalCheck` com `ZENY_LIVE_EXPECTED_ARRIVAL=1`) grava uma hora prevista pela API numa reserva da demo, altera a reserva pela fachada (`BookingsFacade.changeReservation`) sem tocar na hora, lê de volta e prova a hora igual. Ela roda na Task 3.
- Auditoria: o relatório traz uma tabela de cada `PUT` usado pelo `core` (`updateCompany`, `updateFolio`, `updateGuest`, `recordGuestSensitiveData`, `changeReservation`, `updateTrace`), com cada campo fora do `required` no pin novo e como ele vai (valor editado, valor lido ou `Option.Undefined` com o texto do contrato que o justifica). Todo campo que hoje vai `Option.Undefined` sem essa justificativa passa a ir explícito, com teste de corpo da fachada; `grep -n 'Option.Undefined' core/src/main/kotlin/com/zeny/desktop/core/facade/{BookingsFacade,CompaniesFacade,FoliosFacade,GuestsFacade,GuestPrivacyFacade,TracesFacade}.kt` só mostra criações ou campos justificados na tabela.
- Verificação rápida verde: `timeout 1500 ./gradlew :core:test :core:ktlintCheck :core:detekt :app:test :app:ktlintCheck :app:detekt :demo-seed:compileTestKotlin`.

**Áreas tocadas:** `core/src/main/.../core/facade/BookingsFacade.kt` e, só se a auditoria apontar, `CompaniesFacade`, `FoliosFacade`, `GuestsFacade`, `GuestPrivacyFacade`, `TracesFacade` (e o state holder do `app` que alimenta cada uma); `app/src/main/.../app/reservations/ReservationChangeState.kt`, o texto do histórico da reserva se for o caso (`app/.../reception/`); a verificação ao vivo nova em `app/src/test/`; testes do desenvolvedor no `core` e no `app`.

**Tamanho:** ~50 min de construção; 2 a 3 arquivos de produção sem achado na auditoria, até 10 com achados. Se a auditoria apontar mais de 4 fachadas a corrigir, pare e relate (`DONE_WITH_CONCERNS`) antes de seguir, para dividir a fatia.

**Depende de:** Task 1 (o SDK com `expectedArrivalTime`).

**Interfaces:**
- Consumes: `ReservationChangeRequest.expectedArrivalTime` e `ReservationResponse.expectedArrivalTime` do SDK (tipos dados no relatório da Task 1).
- Produces: `ReservationChangeInput(…, expectedArrivalTime: String?)` — novo parâmetro, sem valor padrão, para que nenhum chamador o esqueça; o `toString` não precisa listá-lo. As assinaturas públicas das outras fachadas não mudam, salvo o que a auditoria exigir (dito no relatório). O relatório lista os testes com commit do testador que quebram pelo parâmetro novo (por exemplo, `BookingsFacadeAtaqueTest`, `SyncE04AttackTest`, `FakeReservationChangeSource`), para o orquestrador levar ao testador.

**Notas:**
- Mande o valor como veio da leitura; o servidor aceita `HH:mm` e `HH:mm:ss`, e o histórico e a resposta trazem `"HH:mm:ss"`. Não converta nem valide o texto no front.
- Use as leituras que as telas já fazem (o `ETag` da mesma leitura vai no `If-Match`); não acrescente leitura nova antes do `PUT`.

### Task 3: Ambiente em `c942a356df5f`, regressão ao vivo e revisão de `tools/server-env/`

**Objetivo:** subir o `zeny-front` do zero no pin novo, semear e provar contra ele que o `smokeTest`, todas as verificações ao vivo existentes e a nova da Task 2 passam; corrigir, com teste, a fachada que o servidor recusar; e revisar `tools/server-env/` arquivo por arquivo diante do `docker/gate/` novo.

**Critérios de aceite:**
- `tools/server-env/down.sh -v` e `tools/server-env/up.sh` sobem `zeny-front` com a imagem `zeny-hotel-manager:c942a356df5f` e `curl -fsS http://127.0.0.1:8088/actuator/health/readiness` responde `{"status":"UP"}`.
- O seed roda contra o ambiente novo, com o tempo medido no relatório, com os segredos de `/home/caio/repos/ZenyHotelManager-DesktopFront/.server/seed-secrets.env` carregados num subshell.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` verde (1 teste, 0 pulados).
- Cada verificação ao vivo roda contra o ambiente recriado e semeado e passa, sem ser pulada: as 29 `Live*Check` do `app` (`LiveAvailabilityCheck`, `LiveBookingFlowCheck`, `LiveCashierCheck`, `LiveCheckInCheck`, `LiveCheckOutCheck`, `LiveCompanyCheck`, `LiveExpiringPreAuthorizationCheck`, `LiveFolioAccountCheck`, `LiveFolioCheck`, `LiveFolioCorrectionCheck`, `LiveGuestAttachmentCheck`, `LiveGuestMergeCheck`, `LiveGuestPrivacyCheck`, `LiveGuestProfileCheck`, `LiveGuestRestrictionCheck`, `LiveGuestRightsCheck`, `LivePaymentCheck`, `LivePreAuthorizationCheck`, `LivePreReservationConfirmCheck`, `LiveReceptionCheck`, `LiveRegistrationCardCheck`, `LiveReservationLifecycleCheck`, `LiveReservationSearchCheck`, `LiveRoomMapCheck`, `LiveServerAtaqueCheck`, `LiveServerCheck`, `LiveStayActionsCheck`, `LiveTracesCheck`, `LiveWalkInCheck`), a nova da Task 2, a `LiveRealtimeCheck` do `core` e as 7 do `demo-seed` (`LiveAdminCheck`, `LiveAvailabilityBookingCheck`, `LiveBookingCheck`, `LiveCashierNotificationCheck`, `LiveConfigCheck`, `LiveSeedReservationsCheck`, `LiveUsersCheck`). O relatório traz uma tabela: verificação, opt-in usado, testes/pulados/falhas, recriação antes dela (sim/não) e o que foi corrigido. A queda do servidor (`ZENY_LIVE_OUTAGE`) fica registrada como não rodada, com o motivo, salvo se o handoff dela permitir rodar sem intervenção (o orquestrador a roda, como na E04).
- Cada escrita recusada pelo servidor é corrigida na fachada do `core` (ou no gateway do `demo-seed`), com um teste de unidade que fixa o formato enviado, e a verificação que falhou passa depois. Recusa vinda do payload montado pela própria verificação (código de teste) é do dono do teste: com commit do testador, liste no relatório. Mais de 4 arquivos de produção a corrigir: pare e relate (`DONE_WITH_CONCERNS`).
- O relatório registra o que o ambiente responde a `GET /api/v1/payment-providers/{code}/status` (com um `code` que o contrato documente) e a `POST /api/v1/folios/{folioId}/receipt-requests` numa conta da demo (esperado: `422 PAYMENT_PIX_NOT_CONFIGURED`), para a M7 E14 e a E15, sem segredos na saída.
- O relatório diz quais permissões novas (`maintenance.*`, `reporting.*`, `payments.settings.manage`, `payments.integration.manage`) os papéis semeados receberam e se o seed tem usuário com o modelo Manutenção (leitura dos papéis com o admin, sem segredos na saída) — nota para a M6 E12, a M6 E13 e a M7 E14.
- A tabela da revisão de `tools/server-env/` (`compose.override.yaml`, `up.sh`, `down.sh`, `package.sh`, `save-images.sh`, `gen-env.sh`, `lib.sh`, `.env.example`, `LEIA-ME.md`) está no relatório, com resultado e motivo, apoiada em `git -C /home/caio/repos/ZenyHotelManager diff --stat 8c563cda0575 c942a356df5f -- docker/ gradlew gradle/wrapper/` e na comparação das chaves de `tools/server-env/.env.example` com `git -C … show c942a356df5f:docker/.env.example` (só os nomes); confirma que o pacote e o `LEIA-ME` nunca rodam o gate do servidor.
- A regressão de `docker/gate/` (`tests/test_package_gate_etapa_ataque.sh`, do testador) cobre os arquivos novos do gate (`lib-roteiro.sh`, `lib-selftest.sh`, `m6-roteiro.sh`, `test/lib-edge-selftest.sh`, `test/run-gate-selftest.sh`) no servidor falso e na âncora do que o pacote pode referenciar. O desenvolvedor só lista o que falta; o orquestrador leva ao testador.
- O gate do projeto verde no HEAD da tarefa: `timeout 1800 ./gradlew build` e `timeout 1800 bash tests/run.sh`.
- Nenhum segredo aparece em commit, relatório ou saída colada; `git status --porcelain` limpo no fim.

**Áreas tocadas:** só leitura e execução em `tools/server-env/` e no ambiente; `.server/` do checkout principal (segredos, fora do Git); código só nas fachadas ou gateways que a regressão apontar, com os testes deles.

**Tamanho:** ~20 min de construção se nada for recusado (a execução das verificações ao vivo leva mais, e não conta); até 4 arquivos de produção se houver conserto.

**Depende de:** Task 1 (o pin e o SDK novos) e Task 2 (a verificação ao vivo da hora prevista).

**Interfaces:**
- Consumes: o pin e o SDK da Task 1; a verificação nova da Task 2; os comandos e variáveis de cada verificação ao vivo, registrados nos handoffs dos roadmaps do M1 ao M5 (`docs/roadmaps/roadmap-m*.md`, busque `ZENY_LIVE_`) e nos `build.gradle.kts`.
- Produces: `zeny-front` no ar em `c942a356df5f`, semeado; os segredos de `.server/seed-secrets.env` e `.server/live-secrets.env` do checkout principal reaproveitados (600, fora do Git). Se faltar algum, gere como na Task 3 da E04 (`openssl rand`, 20+ caracteres) e diga no relatório.

**Notas:**
- **Memória:** antes do `up.sh`, `free -g`; o build da imagem no Docker conta como o Gradle da vez. Todo comando leva `timeout` (`down.sh`/`up.sh` 1800, `smokeTest` e cada `Live*Check` 1500). Sem memória para o ambiente, pare e relate (`BLOCKED`), sem matar processos alheios.
- **Seed:** falha por senha (401 no login do admin) → pare e relate, sem repetir. Ao reaproveitar os segredos, confira sem imprimir que `ZENY_SEED_ADMIN_PASSWORD` é igual à `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env` (`[ "$a" = "$b" ] && echo igual || echo diferente`, num subshell).
- **Ordem (handoff da E04):** rode a `LiveReservationLifecycleCheck` antes da `LivePreReservationConfirmCheck`, ou recrie entre elas; registre uma caução ativa pela API antes da `LiveExpiringPreAuthorizationCheck`.
- **03:00:** se a rodada for cruzar as 03:00 (hora do hotel), recrie e semeie de novo antes de continuar, e registre.
- Falha de ambiente (dado do seed consumido, `NEED_SEED`) não é defeito: recrie e repita uma vez. Falha que persiste, ou recusa do servidor (`400`, `409`, `422`) numa escrita do front, é o que a etapa procura.
- Problema no servidor (comportamento contrário ao contrato): não contorne; pare e relate com a evidência, que vira pedido `PF-NN`.
