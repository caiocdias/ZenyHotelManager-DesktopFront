# M0 E06 — Sincronizar com o servidor em `db424c51c752` — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical, com critérios de aceite verificáveis por comando.

**Goal:** apontar o front para a `main` do servidor em `db424c51c7525c6542fd3daff1b63e26f93f4fdc`, com o SDK regenerado (426 operações), o catálogo de erros com os códigos novos, o webhook do terminal caracterizado fora do `core`, a leitura das pendências do fechamento aceitando o `refundRequests` obrigatório, o `tools/server-env/` refeito para o compose novo pelo ADR 0018 (item 1) e a regressão ao vivo verde contra o servidor novo, recriado do zero.

**Architecture:** o pin e o contrato mudam pelo mecanismo da E01 (`tools/server-pin.sh`), e o `sdk` é regenerado sem código à mão (ADR 0007). O catálogo de erros fica no `core/error`. O compose do servidor passou a ser o de produção (migração separada, três papéis de banco, `db` construído com pgBackRest, backup, métricas e alertas); o override do `zeny-front` sobe o mínimo que deixa a `api` com readiness `UP` sem editar o compose do servidor (ADR 0003 e ADR 0018, item 1), e o `gen-env.sh` continua autocontido (H4 do M0). A regressão ao vivo usa o `zeny-front` recriado em `db424c51c752`.

**Fora das tarefas (orquestrador, no fechamento):** regenerar `build/demo-package/` do checkout principal sobre o HEAD integrado; conferir `docs/pedidos-servidor.md` sem mudança de estado e o servidor igual (`status --porcelain` e `worktree list`); acrescentar a etapa à lista "Validações acumuladas no Windows" do README; mover a tag `inauguracao-2026-12-03` pela regra 9 (o pin `db424c51c752` é ancestral da tag do servidor, conferido em 2026-12-01).

**Tech Stack:** Kotlin, ogen, kotlinx.serialization, Ktor `MockEngine`, JUnit 5 (`kotlin.test`), bash (`tests/run.sh`), Docker Compose v2 (`tools/server-env/`).

**Spec:** seção "E06" de [`docs/roadmaps/roadmap-m0-sincronizacao.md`](../../roadmaps/roadmap-m0-sincronizacao.md), com o design [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../specs/2026-11-10-front-desktop-design.md) §5, §6.4 e §7.3, os ADRs [0002](../../adr/0002-servidor-fixado-e-contrato-copiado.md), [0003](../../adr/0003-ambiente-do-servidor-isolado.md), [0007](../../adr/0007-gerador-do-sdk.md), [0008](../../adr/0008-fronteira-core-sdk.md), [0016](../../adr/0016-alteracao-reenvia-o-valor-lido.md), [0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) e [0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md), e as regras 3, 5, 7 e 9 de [`docs/roadmaps/README.md`](../../roadmaps/README.md).

**Riscos:** dado pessoal ou segredo (os segredos novos do `gen-env.sh` — papel admin do banco, cifra do backup, chaves do espelho e do destino do backup — e os segredos do seed e das verificações ao vivo; a mensagem de `CARD_NUMBER_NOT_ACCEPTED` não pode ecoar o valor); migração ou escrita destrutiva de dados (o `down.sh -v` apaga os volumes e tem de atingir só o projeto `zeny-front`; o serviço `migrate` novo roda o Flyway); parsing de entrada externa não confiável (o SDK regenerado decodifica as respostas do servidor novo, com o `refundRequests` obrigatório e o subobjeto `card` opcional).

## Global Constraints

- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é **só leitura**: `git -C … rev-parse`, `show <commit>:<arquivo>`, `cat-file`, `archive`, `diff`. Nada de `worktree add`, `checkout`, `fetch` ou arquivo novo lá.
- `api/openapi.yaml` é cópia **byte a byte** do contrato no commit fixado, e `contract_sha256` confere com ela (`a72baa11927067bc76d8899e260c72878e72d842c750cb7c62840bf141a3aef7`). O pin é `db424c51c7525c6542fd3daff1b63e26f93f4fdc`, mesmo que a `main` do servidor ande (em 2026-12-01 ela está 20 commits à frente, em `64ed501fa714`). Os dois arquivos só mudam por `tools/server-pin.sh`.
- O `sdk` não é versionado e não tem código à mão, filtro nem `typeMapping`. Se o ogen não gerar ou não compilar alguma operação nova, pare e devolva `BLOCKED` (ADR 0007, critério 1).
- Sem funcionalidade nova: nenhuma tela, nenhuma fachada de cartão, devolução, token ou simulação do expurgo (M8), e o `refundRequests` não é mostrado (M8 E04). Nenhuma fachada do `core` chama `receivePixWebhook` nem `receiveTerminalWebhook`. O `zeny-front` não liga o `FAKE_PSP` nem o mock do provedor (M8 E01, ADR 0018 item 2). Não dispare o fechamento manual do dia.
- O ambiente do front usa sempre o projeto compose `zeny-front`, a imagem `zeny-hotel-manager:<commit curto>` (e, para o `db` construído, uma imagem com nome próprio do front, nunca `:dev`) e a porta 8088. Nunca o projeto `zeny`. `down` e `down -v` só atingem `zeny-front`. O compose do servidor não é editado nem copiado com edição: o que muda vai no override de `tools/server-env/`.
- `docker compose config` sem filtro imprime os segredos do `.env` real: nunca rode nem cole essa saída. Só `--services`, `--images`, `--profiles` e `--format json` filtrado por `python3 -I` em campos sem segredo.
- Segredos nunca entram no Git, em relatório, em log de teste nem na saída de comando: arquivos de segredo com modo 600, carregados num subshell (`set -a; . <arquivo>; set +a`), sem `echo` nem `env` que mostre valores, nem hash deles. Chamada direta à API com o admin: login pela stdin (`curl --data @-`), token numa variável do subshell e cabeçalho pela stdin (`curl -H @-`); só status HTTP e campos sem segredo vão ao relatório.
- Testes com commit do `testador` (algum commit `Soul: testador` em `git log -- <arquivo>`, por exemplo `SdkAttackTest`, `SdkPaymentsWebhookTest`, `ErrorCatalogNewContractCodesTest`, `tests/test_package_gate_etapa_ataque.sh`, `tests/test_gen_env_ataque.sh`): o desenvolvedor só pode trocar neles a **constante do contrato** que a troca do pin obriga (contagem de operações, conjunto de operações com `paymentsWebhookToken`, commit e hash do pin), sem mudar a semântica de asserção nenhuma, e lista cada arquivo e linha no relatório. Qualquer outra quebra nesses testes vai ao relatório sem conserto (`DONE_WITH_CONCERNS`); o orquestrador leva ao testador.
- Um Gradle por vez no notebook. Nunca `./gradlew --stop`. Se o build cair com "daemon disappeared", repita uma vez. Todo comando longo leva `timeout` (Gradle `timeout 1500`; `up.sh`/`down.sh` `timeout 1800`), e nada de laço de espera.
- Documentação em pt-BR; código e identificadores em inglês. Commits em pt-BR, no estilo do histórico, com o trailer `Soul:` da soul que commita.

## Review Focus

1. **`refundRequests` ausente numa resposta de servidor anterior:** a VPS da inauguração pode estar num servidor sem o campo. O front decodifica pelo SDK gerado, que exige o campo; a Task 1 registra o que acontece com uma resposta sem `refundRequests` (teste com resposta sem o campo: erro tratado como resultado de falha da tela, sem exceção solta) e o handoff leva a condição de produção (servidor da VPS em `db424c51c752` ou depois).
2. **Número de cartão ecoado na mensagem de erro:** `CARD_NUMBER_NOT_ACCEPTED` chega com o problema e o campo; a mensagem pt-BR não pode trazer o texto enviado nem o `detail` do servidor (Task 1, teste com um problema cujo `detail` carrega 16 dígitos).
3. **Segredo novo vazio ou impresso:** o compose novo exige segredos que antes não existiam; o `gen-env.sh` precisa gerar todos os que o subconjunto que sobe exige, sem imprimi-los, e o `.env` de um pin anterior (sem eles) tem de falhar com mensagem clara, não subir pela metade (Task 2, teste de `tests/`).
4. **`down -v` que alcança outro projeto ou volume:** o `zeny` do orquestrador do servidor pode estar no ar; os volumes novos (`db-socket`, `backup-target-*`, `prometheus-data`) só podem ser apagados no projeto `zeny-front` (Task 2, regressão de isolamento estendida).
5. **Serviço de operação que sobe sem querer:** um `COMPOSE_PROFILES` herdado do ambiente ou do `.env` liga o backup ou o destino simulado; o override e o `up.sh` fixam o conjunto de serviços (Task 2, teste sobre `docker compose config --services` com um `COMPOSE_PROFILES` estranho no ambiente).

---

### Task 1: Pin, contrato e SDK em `db424c51c752`, catálogo de erros, webhook do terminal e pendências do fechamento

**Objetivo:** fixar o servidor em `db424c51c752`, regenerar o SDK com as 426 operações, caracterizar o webhook do terminal fora do `core`, cobrir no catálogo todos os códigos do contrato novo, provar a leitura das pendências do fechamento com o `refundRequests` e rodar a auditoria dos `PUT` do ADR 0016, com a verificação da fatia verde.

**Critérios de aceite:**
- `api/server-pin.properties` tem `commit=db424c51c7525c6542fd3daff1b63e26f93f4fdc`, e `sha256sum api/openapi.yaml`, `grep contract_sha256 api/server-pin.properties` e `git -C /home/caio/repos/ZenyHotelManager show db424c51c752:api/openapi.yaml | sha256sum` dão `a72baa11927067bc76d8899e260c72878e72d842c750cb7c62840bf141a3aef7`; o `README.md` cita o commit novo (`bash tests/run.sh tests/test_docs_ataque.sh`).
- `tools/server-drift.sh`: a saída vai ao relatório (a `main` do servidor andou; o pin fica em `db424c51c752`).
- `./gradlew :sdk:test` verde, com `SdkAttackTest` amarrando os 426 `operationId` a métodos gerados.
- `SdkPaymentsWebhookTest` prova que `receivePixWebhook` e `receiveTerminalWebhook` declaram `paymentsWebhookToken` e não `bearerAuth` (requisição pelo `MockEngine`, como o molde existente faz com o Pix) e que são as **duas únicas** operações com esse esquema no contrato; `PaymentsWebhookBoundaryTest` prova que nenhum fonte de `core/src/main` referencia `receivePixWebhook` nem `receiveTerminalWebhook`. Comandos: `./gradlew :sdk:test --tests '*SdkPaymentsWebhookTest*'` e `./gradlew :core:test --tests '*PaymentsWebhookBoundaryTest*'`.
- O teste do catálogo que lê os códigos do contrato (`ContractErrorCodes`) passa, e nenhum código fica sem mensagem pt-BR; o relatório dá a contagem antiga, a nova e a lista dos novos. Um teste novo prova que a mensagem de `CARD_NUMBER_NOT_ACCEPTED` diz que o texto parece um número de cartão e que o sistema não aceita número de cartão, e que o texto exibido para um problema com esse código e `detail`/`errors[].message` contendo `4111111111111111` não contém nenhuma sequência de 13 ou mais dígitos. Comando: `./gradlew :core:test --tests '*ErrorCatalog*'`.
- Um teste da fachada do `core` que lê `GET /api/v1/reports/end-of-day-pending` (ache pelo `operationId` no contrato e por `grep` no `core`) decodifica, pelo `MockEngine`, uma resposta com `refundRequests: []` e outra com um item no formato do contrato, sem erro e com os demais campos lidos como antes; e um terceiro caso, resposta **sem** `refundRequests`, termina num resultado de falha tipado da fachada (o mesmo que ela usa para corpo inválido), sem exceção solta. O relatório diz qual foi.
- `PutBodyCompletenessTest` passa contra o contrato novo; o relatório diz se algum `PUT` usado pelo `core` ganhou campo (a análise não achou).
- `git -C /home/caio/repos/ZenyHotelManager diff --stat c942a356df5f db424c51c752 -- gradlew gradlew.bat gradle/wrapper/` sai vazio, dito no relatório.
- Verificação da tarefa verde: `timeout 1500 ./gradlew :sdk:test :sdk:ktlintCheck :sdk:detekt :core:test :core:ktlintCheck :core:detekt :app:compileTestKotlin :demo-seed:compileTestKotlin` e `bash tests/run.sh tests/test_docs_ataque.sh tests/test_server_pin.sh`.

**Áreas tocadas:** `api/` (por script), `README.md`, `core/src/main/.../core/error/` (catálogo), a fachada das pendências do fechamento só se o teste exigir, testes em `sdk` e `core`.

**Tamanho:** ~45 min de construção; 1 a 2 arquivos de produção, além do pin, do contrato e do `README.md`.

**Depende de:** nenhuma.

**Interfaces:**
- Produces: pin em `db424c51c752`; SDK com 426 operações; mensagens pt-BR para os códigos novos, no estilo das existentes. A redação das de cartão, devolução e token é revista nas etapas do M8 que as exibem; a de `CARD_NUMBER_NOT_ACCEPTED` é definitiva (aparece em telas existentes: recebimento manual, caução e observações).

**Notas:** comece por `tools/server-pin.sh db424c51c7525c6542fd3daff1b63e26f93f4fdc` e `./gradlew :sdk:compileKotlin`.

### Task 2: `tools/server-env/` para o compose novo (ADR 0018, item 1)

**Objetivo:** o `zeny-front` sobe do zero em `db424c51c752` com o mínimo de serviços que deixa a `api` com readiness `UP`, sem editar o compose do servidor, com os segredos novos gerados pelo `gen-env.sh`, as imagens certas salvas para o Windows e o `LEIA-ME` atualizado.

**Critérios de aceite:**
- Com `docker compose config` do commit fixado (pelo `git archive` que o `up.sh` já usa) e experimentos reais, o relatório traz a tabela serviço por serviço (`api`, `migrate`, `db`, `storage`, `storage-init`, `proxy`, `backup`, `storage-mirror`, `prometheus`, `alertmanager`, `backup-target-certs`, `backup-target`, `backup-target-init`): sobe ou fica fora, e por quê. Fica fora todo serviço de operação que o override consegue tirar sem editar o compose do servidor (por exemplo, `profiles:` num serviço pelo override, ou `depends_on: !reset`/`!override`); se o `db` não sobe sem a cadeia do backup, ela sobe com o destino simulado do profile `backup-target-local` e os padrões de desenvolvimento (regra do ADR 0018).
- `compose.override.yaml` deixa o modo do expurgo explícito (`ZENY_GUESTS_SENSITIVE_DATA_PURGE_MODE`, com o valor escolhido e o motivo no relatório) e dá nome de imagem do front ao `db` construído (nunca `zeny-postgres:dev`).
- `gen-env.sh` gera todos os segredos que o subconjunto que sobe exige (inclusive `ZENY_DB_ADMIN_PASSWORD` e os do backup, se a cadeia subir), continua autocontido (H4), e `tools/server-env/.env.example` segue o `docker/.env.example` do pin (mesmas chaves, na mesma ordem, segredos vazios). Um teste de `tests/` (estenda `tests/test_gen_env.sh`) prova: nenhuma chave do `.env.example` do pin falta no `.env` gerado; nenhum segredo gerado aparece na saída do `gen-env.sh` nem no Git; modo 600.
- `up.sh` com um `.env` de pin anterior (sem os segredos novos) sai com código diferente de 0 e mensagem que manda rodar o `gen-env.sh` de novo, sem subir contêiner (teste em `tests/`).
- O conjunto de serviços não muda com `COMPOSE_PROFILES=backup-target-local` (ou outro) exportado no ambiente de quem chama: teste em `tests/` sobre a lista de serviços que o `up.sh` pede (servidor falso de `docker`, como os testes existentes de `tests/` fazem).
- `down.sh -v` só atinge `zeny-front`: a regressão de isolamento (`tests/test_down_isolamento_ataque.sh` é do testador — liste o que falta; os testes do desenvolvedor em `tests/test_server_env_lib.sh` ou num arquivo novo cobrem os volumes novos).
- `save-images.sh` salva as imagens de todos os serviços que sobem (inclusive o `db` construído) e nenhuma dos que ficam fora; `package.sh` leva o que o `up.sh` precisa; o pacote e o `LEIA-ME` nunca rodam o `docker/gate/`, o `docker/prod/` nem os procedimentos de backup do servidor. As regressões de `tests/` que ancoram o que o pacote referencia passam a cobrir os arquivos novos do `docker/` do pin (`docker/prod/`, `docker/backup/`, `docker/alertmanager/`, `docker/prometheus/`, `docker/postgres/`): os do desenvolvedor ele estende; os do testador ele lista.
- `LEIA-ME.md` atualizado para o fluxo novo (primeiro uso, `gen-env.sh` com os segredos novos, `docker load`, `up`, readiness, `down -v` obrigatório ao trocar de pin), em pt-BR.
- `tools/server-env/down.sh -v` (no projeto antigo) e `tools/server-env/up.sh` sobem `zeny-front` com a imagem `zeny-hotel-manager:db424c51c752` e `curl -fsS http://127.0.0.1:8088/actuator/health/readiness` dá `{"status":"UP"}`; o relatório traz `docker compose -p zeny-front ps --format '{{.Service}} {{.State}}'`, `docker stats --no-stream` dos contêineres do projeto e `free -g` antes e depois.
- Verificação da tarefa verde: `bash tests/run.sh tests/test_gen_env.sh tests/test_server_env_lib.sh tests/test_package.sh` e os arquivos de `tests/` novos ou alterados.

**Áreas tocadas:** `tools/server-env/` (`compose.override.yaml`, `up.sh`, `down.sh`, `gen-env.sh`, `lib.sh`, `.env.example`, `save-images.sh`, `package.sh`, `LEIA-ME.md`), `tests/` (testes do desenvolvedor), `.server/` do checkout principal (`/home/caio/repos/ZenyHotelManager-DesktopFront/.server/`, segredos fora do Git).

**Tamanho:** ~60 min de construção; até 9 arquivos de produção (os de `tools/server-env/`). Se o mínimo exigir mais que isso ou editar o compose do servidor, pare e relate (`DONE_WITH_CONCERNS`).

**Depende de:** Task 1 (o pin novo, que o `up.sh` lê).

**Interfaces:**
- Consumes: `api/server-pin.properties` em `db424c51c752`.
- Produces: `zeny-front` no ar em `db424c51c752`, sem seed; `.server/zeny-front.env` regenerado com os segredos novos (600). A senha do admin muda com o `gen-env.sh`: o relatório diz se `.server/seed-secrets.env` (`ZENY_SEED_ADMIN_PASSWORD`) foi alinhado à `ZENY_ADMIN_PASSWORD` nova, conferido sem imprimir (`[ "$a" = "$b" ] && echo igual || echo diferente`, num subshell).

**Notas:**
- **Memória:** `free -g` antes; a construção das imagens no Docker conta como o Gradle da vez. Sem memória, pare e relate (`BLOCKED`), sem matar processos alheios. O orquestrador do servidor pode estar com o projeto `zeny` no ar: não toque nele.
- Um volume criado por pin anterior não migra (o servidor manda recriar o banco): `down.sh -v` antes do `up.sh`.

### Task 3: Seed, `smokeTest`, regressão ao vivo e pacote no servidor novo

**Objetivo:** semear o `zeny-front` em `db424c51c752` e provar contra ele que o `smokeTest` e todas as verificações ao vivo existentes passam, corrigindo com teste a fachada ou o seed que o servidor recusar, e que o pacote do Windows sobe seguindo só o `LEIA-ME` num diretório limpo.

**Critérios de aceite:**
- O seed roda contra o ambiente novo, com o tempo medido, os segredos de `/home/caio/repos/ZenyHotelManager-DesktopFront/.server/seed-secrets.env` carregados num subshell. Se a guarda de PAN (`400 CARD_NUMBER_NOT_ACCEPTED`) recusar um texto do seed, o seed é corrigido com teste de unidade que fixa o texto novo.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` verde (testes > 0, 0 pulados).
- Cada verificação ao vivo existente (todas as classes `Live*Check` de `app`, `core` e `demo-seed`: `grep -rl 'class Live[A-Za-z]*Check' --include=*.kt`, 58 arquivos em 2026-12-01) roda contra o ambiente recriado e semeado e passa, sem ser pulada, inclusive a `LiveEndOfDayCheck` (pendências do fechamento com o `refundRequests`). Os opt-ins e a ordem estão nos handoffs dos roadmaps (`docs/roadmaps/roadmap-m*.md`, busque `ZENY_LIVE_`) e nos `build.gradle.kts`; as do `demo-seed` rodam logo depois do seed. O relatório traz uma tabela: verificação, opt-in, testes/pulados/falhas, recriação antes dela (sim/não) e o que foi corrigido. Verificação que exige intervenção humana ou o fechamento manual fica como não rodada, com o motivo do handoff dela.
- Cada escrita recusada pelo servidor é corrigida na fachada do `core` (ou no gateway do `demo-seed`), com teste de unidade que fixa o formato enviado, e a verificação que falhou passa depois. Recusa vinda do payload da própria verificação com commit do testador: liste no relatório. Mais de 4 arquivos de produção a corrigir: pare e relate (`DONE_WITH_CONCERNS`).
- O relatório diz se o papel Gerente semeado recebeu `guests.purge.simulate` (leitura dos papéis com o admin, sem segredos na saída) — nota para a M8 E07 — e o que `GET /api/v1/card-terminals` responde (esperado: lista vazia).
- Pacote: `./gradlew :app:desktopJar :demo-seed:seedJar`, `tools/server-env/package.sh` e `tools/server-env/save-images.sh` para um diretório temporário fora do Git; num diretório limpo, seguindo só os passos do `LEIA-ME.md` (com `docker load` das imagens salvas, no notebook, projeto `zeny-front`), o servidor sobe com readiness `UP`. Depois, o ambiente volta ao estado semeado da regressão ou é recriado e semeado de novo, dito no relatório.
- Gate do projeto verde no HEAD da tarefa: `timeout 1800 ./gradlew build` e `timeout 1800 bash tests/run.sh`.
- Nenhum segredo em commit, relatório ou saída colada; `git status --porcelain` limpo no fim.

**Áreas tocadas:** só as fachadas, gateways ou o seed que a regressão apontar, com os testes deles; execução em `tools/server-env/` e no ambiente; `.server/` do checkout principal (fora do Git).

**Tamanho:** ~30 min de construção se nada for recusado (a execução das verificações ao vivo leva mais e não conta); até 4 arquivos de produção se houver conserto.

**Depende de:** Task 1 (SDK e catálogo) e Task 2 (ambiente no ar e `LEIA-ME`).

**Interfaces:**
- Consumes: o ambiente da Task 2; os segredos de `.server/seed-secrets.env` e `.server/live-secrets.env` (600, fora do Git; se faltar algum, gere com `openssl rand`, 20+ caracteres, e diga no relatório).

**Notas:**
- **Ordem (handoffs da E04 e E05):** a `LiveReservationLifecycleCheck` antes da `LivePreReservationConfirmCheck`, ou recrie entre elas; registre uma caução ativa pela API antes da `LiveExpiringPreAuthorizationCheck`.
- **03:00:** se a rodada for cruzar as 03:00 (hora do hotel), recrie e semeie antes de continuar, e registre.
- Falha de ambiente (dado do seed consumido, `NEED_SEED`) não é defeito: recrie e repita uma vez. Falha que persiste, ou recusa do servidor (`400`, `409`, `422`) numa escrita do front, é o que a etapa procura.
- Problema no servidor (comportamento contrário ao contrato): não contorne; pare e relate com a evidência, que vira pedido `PF-NN`.
- Todo comando leva `timeout` (`smokeTest` e cada `Live*Check` 1500). Um Gradle por vez.
