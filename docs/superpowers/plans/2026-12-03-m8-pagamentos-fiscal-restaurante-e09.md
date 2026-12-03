# M8 E09 — Provedor falso: pré-autorização, captura, liberação e estorno no Smart POS — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** o mock do provedor falso do `zeny-front` (M8 E01) atende as rotas novas que o servidor fixado (`28e69a9fb17e`) chama no Smart POS: a order de pré-autorização (captura manual), a captura total ou parcial, o cancelamento (liberação e order vencida) e o estorno da venda. O operador da demonstração aprova ou recusa cada operação que o servidor confirma pela consulta, pelo mesmo comando da E01. Verificações ao vivo novas provam cada operação pelo servidor, com aprovação e com recusa.

**Architecture:** nada de peça nova. O serviço WireMock `fake-psp` e a ação `fake-psp-acao` (Python stdlib, `docker compose run`) da E01 ganham stubs e tipos novos: os stubs fixos e os registros dinâmicos (`serveEventListeners` `webhook` para `/__admin/mappings`) vivem em `tools/server-env/fake-psp/mappings.json`, e a ação (`tools/server-env/fake-psp/fake-psp.py`) lê o diário do WireMock, lista o pendente e registra a resposta decidida, com os valores calculados por ela (capturado, liberado, reembolsado). As verificações ao vivo ficam no `demo-seed` (`SeedCore`, `RawSdkAccess`), como a `LiveFakePspCardCheck` da E01, porque o `core` ainda não tem as fachadas das cauções integradas (E10) e o `app` não tem cliente HTTP (ADR 0008).

**Tech Stack:** WireMock 3 (stubs JSON, response templating, `/__admin`), Python 3 stdlib, Bash (`tests/`), Kotlin (`demo-seed`, testes ao vivo).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E09 — Provedor falso: pré-autorização, captura, liberação e estorno no Smart POS" (cópia em `etapa.md` do workspace), com o [ADR 0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md) (item 2), o [ADR 0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), o [ADR 0019](../../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), o [ADR 0003](../../adr/0003-ambiente-do-servidor-isolado.md) e o [ADR 0008](../../adr/0008-fronteira-core-sdk.md). Fonte do protocolo, no pin do servidor (só leitura): `src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake/FakePspTerminalWire.kt` e `FakePspPaymentProvider.kt`, e os testes `src/test/kotlin/com/zeny/hotel/payments/infrastructure/FakePspTerminal*WireTest.kt` e `FakePspTestServer.kt`.

**Riscos:** dado pessoal ou segredo (a ação lê o diário do WireMock, onde está o `Authorization: Bearer` com a credencial fictícia do seed, que não pode ir à saída; os stubs não podem trazer dado de cartão real: só bandeira e 4 últimos fictícios, sem número de cartão, NSU real ou titular); parsing de entrada externa não confiável (a ação lê os corpos que o servidor mandou ao mock pelo diário do WireMock e os copia para stubs e templates); cálculo de valor monetário (a ação calcula o liberado, pré-autorizado menos capturado, e recusa captura acima do pré-autorizado; só na demonstração, nunca em produção). Os dois últimos itens entraram depois da revisão final (achado I-4); o testador de etapa os cobre na rodada de correção.

## Global Constraints

- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Leia o pin com `git --git-dir=/home/caio/repos/ZenyHotelManager/.git show 28e69a9fb17e:CAMINHO` (a sessão roda num worktree e recusa `git -C` fora dele), sem checkout nem arquivo novo lá.
- **Provedor falso** (ADR 0018): só no projeto `zeny-front`. O pacote de produção continua sem o mock e sem a ação (`tests/test_prod_package_fake_psp.sh` verde).
- **H5:** WireMock sem extensão própria nem mock próprio. Se uma operação não couber em stubs, registros dinâmicos e na ação, pare com BLOCKED e o motivo (o ADR 0018 só admite o mínimo; o `PF-13` pede o mock do servidor).
- **Cartão** (ADR 0017): nenhum dado de cartão real nos stubs nem na saída da ação; NSU, autorização, titular e token não vão para log.
- **Windows** (ADR 0003): toda ação documentada roda por `docker compose run --rm fake-psp-acao …`, em PowerShell, sem bash; o atalho `tools/server-env/fake-psp.sh` é só do notebook.
- Nenhuma porta nova publicada; o `/__admin` continua só na rede do compose. O compose do servidor não se edita.
- As ações e os tipos novos seguem o estilo da E01: `listar` mostra o pendente de todos os tipos; `aprovar`/`recusar` com id inexistente, já decidido ou de outro tipo sai com código ≠ 0 e mensagem pt-BR, sem registrar stub e sem Traceback nem eco de valor.
- As rotas da E01 e da M0 E07 continuam como estão para o pedido comum: o recebimento Smart POS (E02), o Pix (E01, E04) e o cancelamento da intenção vencida (`tests/test_fake_psp_cancel.sh`) não regridem.
- Verificações ao vivo: só rodam com o opt-in no ambiente (como `ZENY_LIVE_PAYMENTS=1` da E01) e as senhas `ZENY_SEED_*`; sem ele, pulam. Credenciais nunca impressas. Toda espera tem teto e falha com a última situação lida. A senha do administrador sai de `ZENY_ADMIN_PASSWORD` em `.server/zeny-front.env` do checkout principal, exportada num subshell (o `.server/seed-secrets.env` está desalinhado; nota da E08).
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (build e testes até 30 min; recriação do ambiente até 10 min); nenhum laço de espera sem teto. Nenhum `curl --verbose`.
- Docs e mensagens em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul:`.
- Nenhuma tela do app muda nesta etapa.

## Review Focus

1. Fidelidade ao fio do pin: cada resposta do mock produz, no servidor, a situação esperada (`AUTHORIZED`, `DECLINED`, `CAPTURED` com capturado + liberado = pré-autorizado, `RELEASED`, reembolso `RECORDED` ou `FAILED`), sem cair em "ambíguo" (`capture_mode` ecoado, um pagamento `action_required`/`waiting_capture` na pré-autorização). A prova é a verificação ao vivo, não só o teste estático.
2. A ação não imprime o `Authorization` nem corpo bruto do diário; id hostil (`/`, `..`, aspas, regex) não vira caminho nem padrão de stub.
3. Nenhuma regressão nas nove verificações ao vivo da leva da rodada 6 nem no `smokeTest`.
4. Nada do mock no pacote de produção.

## Revisão de arquitetura

- **Veredito:** dispensada.
- **O que conferi:** a etapa estende o mock que já é peça de runtime do `zeny-front` (ADR 0018, item 2; criado na E01), sem imagem, serviço, banco ou framework novo; não cria nem contraria ADR (o ADR 0019 trata das telas e da porta TEF, fora desta etapa); não toca contrato público, formato persistido nem fronteira de módulo (a verificação ao vivo segue o padrão `SeedCore` da E01); não há migração. Se a H5 cair (extensão ou mock próprio), a etapa para e a revisão passa a ser obrigatória.
- **Notas:** a `revisor-seguranca` confere esta dispensa contra o diff na revisão final.

---

### Task 1: Pré-autorização, captura e liberação no mock

**Objetivo:** uma caução Smart POS pedida pela API (`POST /api/v1/folios/{folioId}/card-authorization-requests` com `SMART_POS`) gera no mock uma order de captura manual pendente; o operador a aprova (`AUTHORIZED`) ou recusa (`DECLINED`). Sobre a aprovada, a captura total ou parcial (`POST /v1/orders/{id}/capture`, com `X-Idempotency-Key`) leva a caução a `CAPTURED`, com o capturado e o liberado somando o pré-autorizado, e o pagamento do capturado é registrado na conta; a liberação (`POST /v1/orders/{id}/cancel`) leva outra caução a `RELEASED`. A intenção de recebimento Smart POS vencida continua cancelada sem pedido `FAILED` por rota ausente.

**Critérios de aceite:**
- Ao vivo, contra o `zeny-front` recriado e semeado: uma pré-autorização aprovada pela ação fica `AUTHORIZED` e outra recusada fica `DECLINED` (verificação ao vivo nova no `demo-seed`, por exemplo `LiveFakePspPreAuthorizationCheck`).
- Ao vivo: a captura parcial de uma pré-autorização aprovada fica `CAPTURED`, com capturado + liberado = pré-autorizado e o pagamento do capturado `RECORDED` na conta; a liberação de outra fica `RELEASED` (mesma verificação).
- Ao vivo ou pela leitura da fila `GET /api/v1/card-authorization-provider-requests` (como o Administrador): nenhum pedido `FAILED` por rota ausente depois das operações acima (mesma verificação).
- A ação lista as pré-autorizações e as capturas pendentes e aprova ou recusa cada uma pelo id; id inexistente, já decidido ou de outro tipo sai ≠ 0 sem registrar stub (teste de `tests/` com a API de administração simulada, no estilo de `tests/test_fake_psp.sh`).
- Os stubs novos seguem o fio do pin e não trazem dado de cartão real (teste estático de `tests/` sobre o `mappings.json`).
- `tools/server-env/LEIA-ME.md` §6 descreve os tipos e as ações novas, com o comando PowerShell.
- Verificação da tarefa verde: `bash tests/run.sh tests/test_fake_psp.sh tests/test_fake_psp_ataque.sh tests/test_fake_psp_cancel.sh tests/test_fake_psp_cancel_ataque.sh tests/test_fake_psp_inesperado.sh` mais os testes novos de `tests/`; `./gradlew :demo-seed:ktlintCheck :demo-seed:detektMain :demo-seed:detektTest`; e a verificação ao vivo nova verde contra o `zeny-front` recriado (`tools/server-env/down.sh -v`, `up.sh`, seed) com o mock novo carregado.

**Áreas tocadas:** `tools/server-env/fake-psp/` (`mappings.json`, `fake-psp.py`), `tools/server-env/LEIA-ME.md`, `tools/server-env/compose.override.yaml` só se o servidor exigir configuração nova para a pré-autorização no `zeny-front` (registrar no relatório), `tests/` (testes novos do mock e da ação), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/sdk/` (verificação ao vivo nova).

**Tamanho:** ~55 min; 3 arquivos de produção (`mappings.json`, `fake-psp.py`, `LEIA-ME.md`; mais o override, se necessário).

**Depende de:** nenhuma.

**Decisões fixadas pelo plano:**
- **H5 primeiro:** antes dos stubs, leia no pin como o servidor pede e confirma cada operação (corpo da order manual, captura, cancelamento; resposta síncrona ou consulta `GET /v1/orders/{id}`; o que torna a resposta "ambígua"). Registre a conclusão no relatório. Operação confirmada só pela consulta tem estado pendente e ação do operador; operação que o servidor dá por confirmada na resposta síncrona é respondida pelo mock na hora, e o relatório diz qual é qual.
- O valor capturado vem do corpo da captura; a ação calcula a order final (capturado, sobra liberada) e registra a resposta da consulta. O mock não arredonda nem inventa valor.

### Task 2: Estorno da venda Smart POS no mock e a regressão da leva

**Objetivo:** o estorno de uma venda Smart POS aprovada (fluxo da E02) pedido pela API (`POST /api/v1/folios/{folioId}/refund-requests` com o recebimento Smart POS) chega ao mock como `POST /v1/orders/{id}/refund`; o operador o aprova (reembolso `RECORDED`) ou recusa (`FAILED`). As nove verificações ao vivo da leva da rodada 6 e o `smokeTest` continuam verdes com o mock novo.

**Critérios de aceite:**
- Ao vivo, contra o `zeny-front` recriado e semeado: o estorno de uma venda Smart POS aprovada fica com o reembolso `RECORDED` depois da ação de aprovar, e outro fica `FAILED` depois da ação de recusar (verificação ao vivo nova no `demo-seed`, por exemplo `LiveFakePspCardRefundCheck`).
- A ação lista os estornos pendentes e aprova ou recusa cada um pelo id, com as mesmas recusas de id da Task 1 (teste de `tests/`).
- Os stubs do estorno seguem o fio do pin e não trazem dado de cartão real (teste estático de `tests/`).
- `tools/server-env/LEIA-ME.md` §6 descreve o estorno e a ação nova.
- Regressão ao vivo, na mesma recriação: `LivePaymentProvidersCheck`, `LiveFakePspCheck`, `LiveReceiptRequestsCheck`, `LiveFakePspCardCheck`, `LiveSmartPosCheck`, `LiveTefCheck`, `LiveProviderRefundCheck`, `LiveCardTokenCheck`, `LivePurgeSimulationCheck` e as verificações novas das Tasks 1 e 2 verdes, 0 pulados; `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` verde. Os comandos e os opt-ins de cada uma estão no KDoc de cada classe e no handoff da E08 no roadmap.
- `bash tests/run.sh tests/test_prod_package_fake_psp.sh` verde.
- Verificação da tarefa verde: os testes de `tests/` do mock (os da Task 1 e os novos), `./gradlew :demo-seed:ktlintCheck :demo-seed:detektMain :demo-seed:detektTest` e a regressão ao vivo acima.

**Áreas tocadas:** `tools/server-env/fake-psp/` (`mappings.json`, `fake-psp.py`), `tools/server-env/LEIA-ME.md`, `tests/`, `demo-seed/src/test/kotlin/com/zeny/desktop/seed/sdk/`.

**Tamanho:** ~50 min; 3 arquivos de produção (`mappings.json`, `fake-psp.py`, `LEIA-ME.md`).

**Depende de:** nenhuma (mesmos arquivos da Task 1; executa depois dela, em série).

**Decisões fixadas pelo plano:**
- Leia no pin o fio do estorno (`FakePspTerminalRefundWireTest`, `terminalRefundOf`): como o reembolso pendente, aprovado e recusado aparece na order, e onde o `nsu` do estorno entra.
- A verificação do estorno pode reaproveitar o pedido de recebimento Smart POS da `LiveFakePspCardCheck` (criar a venda e aprová-la pela ação) dentro da própria classe nova; não altere as verificações da leva da rodada 6.
