# M8 E01 — Provedor falso de pagamentos no `zeny-front` — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** no `zeny-front`, o servidor fixado (`db424c51c752`) usa o `FAKE_PSP` para o Pix, a devolução e o cartão Smart POS contra um mock HTTP do protocolo dele, com o TEF habilitado; o seed liga o provedor pela API; o operador da demonstração aprova ou recusa cobrança, devolução e order por um comando documentado, que funciona no notebook e no Windows; nada disso vai ao pacote de produção.

**Architecture:** o mock é um serviço WireMock (imagem fixada por digest) que entra só pelo `tools/server-env/compose.override.yaml` do projeto `zeny-front`, com os stubs num arquivo montado de `tools/server-env/fake-psp/`. A `api` do `zeny-front` recebe por ambiente a trava `allow-fake-provider`, o `FAKE_PSP` como provedor Pix e de cartão, a URL de homologação do mock, o TEF ligado e os terminais Smart POS por `SPRING_APPLICATION_JSON` (H2). As ações do operador são um script Python só com a biblioteca padrão (`tools/server-env/fake-psp/fake-psp.py`), executado por um serviço de uso único do override (`fake-psp-acao`, imagem Python fixada por digest, na rede do compose): o mesmo comando `docker compose … run --rm fake-psp-acao …` serve ao notebook (pelo atalho `tools/server-env/fake-psp.sh`) e ao Windows (pelo `LEIA-ME`, em PowerShell, sem bash; ADR 0003). O mock não publica porta. O `demo-seed` liga o provedor pela API, como o Administrador, pelo `core` (ADR 0008).

**Tech Stack:** Docker Compose (override do compose do servidor), WireMock 3 (stubs JSON, response templating, API `/__admin`), Python 3 stdlib (a ação do operador), Bash (`tools/`, `tests/`), Kotlin (`demo-seed`, verificações ao vivo do `app` e do `demo-seed`).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E01 — Provedor falso de pagamentos no `zeny-front`" (cópia em `etapa.md` do workspace), com o [ADR 0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md) (item 2), o [ADR 0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), o [ADR 0003](../../adr/0003-ambiente-do-servidor-isolado.md), o [ADR 0008](../../adr/0008-fronteira-core-sdk.md) e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2.

**Riscos:** dado pessoal ou segredo (a credencial fictícia do provedor: o `clientSecret` gerado pelo seed não pode ir a log, relatório, arquivo versionado nem ao pacote; o mock recebe o `Authorization: Bearer` com `clientId:clientSecret`, e o diário dele não pode ser impresso com cabeçalhos).

## Global Constraints

- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura: protocolo e configuração lidos por `git -C /home/caio/repos/ZenyHotelManager show db424c51c752:CAMINHO`, sem checkout nem arquivo novo lá. O compose do servidor não se edita (ADR 0003): tudo vai no override do front.
- **Provedor falso** (ADR 0018): só no projeto `zeny-front`. O pacote de produção (`tools/prod-package/`) não leva o mock, a ação do operador, a configuração do `FAKE_PSP` nem o TEF habilitado.
- **Cartão** (ADR 0017): nenhum campo de número de cartão ou CVV, nem em demonstração. NSU, autorização, titular e token não vão para log.
- **Windows** (ADR 0003): o Windows usa só os comandos do `tools/server-env/LEIA-ME.md`, em PowerShell, sem bash. Toda ação documentada roda por `docker compose`.
- O `zeny-front` não toca em outro projeto compose (`zeny` do servidor), e nenhuma porta é publicada fora de `127.0.0.1` (o mock e a ação não publicam porta nenhuma).
- Os stubs seguem o protocolo do pin: `PUT`/`GET /cob/{txid}`, `PUT`/`GET /pix/{e2eid}/devolucao/{id}`, `POST /v1/orders`, `GET /v1/orders/{id}` e `GET /v1/orders` (com query), corpos e estados de `FakePspWire.kt` e `FakePspTerminalWire.kt` (`src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake/` no pin) e `FakePspTestServer.kt` (`src/test/kotlin/com/zeny/hotel/payments/`).
- WireMock sem extensão própria (H1): stubs, response templating e a API de administração `/__admin` do próprio WireMock.
- As features falam com o servidor só pelo `core` (ADR 0008): no `app` (inclusive `app/src/test`) não há `io.ktor.client` nem `RawSdkAccess` (`ForbiddenImport` do detekt e `tests/test_gradle_layout.sh`). Chamada à API sem tela no `core` vai pelo `demo-seed` (`SeedCore`).
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout`; nenhum laço de espera sem teto. Nenhum `curl --verbose` ou equivalente que grave o `Bearer` em log.
- Versões só em `gradle/libs.versions.toml`; lockfiles regravados no mesmo commit que muda catálogo ou plugin.
- Docs e mensagens em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul:`.
- Nenhuma tela do app muda nesta etapa.

## Review Focus

1. Credencial fictícia: o `clientSecret` gerado não aparece no stdout/stderr do seed, no `SeedReport`, na saída da ação do operador (que lê o diário do WireMock, onde está o `Authorization`), nem em arquivo do repositório ou do pacote. Testes na Task 2 (seed) e na Task 1 (ação).
2. Ação do operador sobre um id inexistente, já decidido ou de outro tipo: sai com código ≠ 0 e mensagem pt-BR, sem registrar stub. Teste da Task 1 com a API de administração simulada.
3. Windows sem internet: as imagens do mock e da ação entram no tar do `save-images.sh`, e depois de `docker save`, `docker rmi` e `docker load` o `zeny-front` sobe com `--pull never` (a referência `tag@sha256` pode perder o RepoDigest no `load`). Critério da Task 3.
4. Nenhuma porta do mock publicada: o diário e o `/__admin` só são alcançáveis na rede do compose. Teste estático da Task 1.
5. O pacote de produção não pode ganhar nada do mock por arrasto (glob de `tools/server-env/`, override copiado): teste de `tests/` sobre a árvore gerada por `tools/prod-package/package.sh`, na Task 3.

## Revisão de arquitetura

- **Veredito:** corrigido sem re-revisão (rodada 0 bloqueada com 2 Críticos, corrigidos no plano pela correção sugerida). Revisor: `revisor-arquitetura`, `opus`, agente `a65b4aef09ed563c2`.
- **C1 (corrigido):** os pedidos Smart POS e TEF ao vivo saíram do `app` (sem cliente HTTP lá, fronteira do ADR 0008) e foram para uma verificação ao vivo do `demo-seed` (`SeedCore`); (a) a (c) ficam no `app`.
- **C2 (corrigido):** a ação do operador deixou de ser um script bash: virou `fake-psp.py` (stdlib) executado pelo serviço de uso único `fake-psp-acao` do override, por `docker compose run`, o mesmo comando no notebook e no Windows (PowerShell). Sem porta publicada do mock. A imagem Python, fixada por digest, entra nas imagens salvas.
- **Importantes aplicados:** I1 (marcador `@FAKE_PSP_DIR@` no `render_override`, absoluto no notebook e relativo no pacote); I2 (antes dos stubs, ler no pin se o `503` da consulta pendente conta como tentativa ou falha; se esgota tentativas ou suja o status da M7 E14, a pendência é a resposta de estado pendente com os valores ecoados, e se nem isso fecha, BLOCKED); I3 (o critério da `LiveReceiptRequestsCheck` passa `ZENY_LIVE_PIX=1`); I4 (item 3 do Review Focus reescrito); I5 (critério `save`/`rmi`/`load`/`up --pull never`); I6 (stubs num único JSON; `save-images`, `package.sh`, `LEIA-ME` e o teste do pacote de produção movidos para a Task 3).
- **Menores aplicados:** `--max-request-journal-entries` no mock; `listar` por `/__admin/requests/find`; nenhum `--verbose`; conferir que o compose do pin não define `SPRING_APPLICATION_JSON` na `api`; atualizar `images/LEIA-ME.txt`.
- **Notas:** o revisor não leu o protocolo nem o compose do pin; os comportamentos do WireMock e do `docker save`/`load` vêm da documentação, sem execução. O `PaymentProvidersFacade.updateSettings` e o `PaymentEnvironment.HOMOLOGATION` já existem: o `core` não muda.

---

### Task 1: Mock do `FAKE_PSP` no `zeny-front` e a ação do operador

**Objetivo:** o `zeny-front` sobe com um serviço WireMock (`fake-psp`) que reproduz o protocolo do `FAKE_PSP` do pin, e a `api` aponta para ele com o provedor falso ligado, o TEF habilitado e os terminais Smart POS de demonstração. Uma ação documentada, que roda por `docker compose run`, aprova ou recusa cobrança, devolução e order.

**Áreas tocadas:** `tools/server-env/` (`compose.override.yaml`, `lib.sh`, novo `fake-psp.sh` de atalho, nova pasta `fake-psp/` com `mappings.json` e `fake-psp.py`), `tests/` (novo `test_fake_psp.sh`; ajustes nos testes existentes de `tools/server-env/` que fixam a lista de serviços ou o `render_override`).

**Tamanho:** ~50 min; 5 arquivos de produção (`compose.override.yaml`, `lib.sh`, `fake-psp.sh`, `fake-psp/mappings.json`, `fake-psp/fake-psp.py`).

**Depende de:** nenhuma.

**Decisões fixadas pelo plano:**
- **Antes dos stubs (I2):** ler no pin como o servidor trata a consulta pendente e a falha dela (os campos `attempts`, `FAILED` e `lastFailureOutcome` do status, o job de cada tipo) e o que ele confere na resposta. Registrar a conclusão no relatório.
- Serviço `fake-psp` no override, imagem `wiremock/wiremock:<versão 3.x>@sha256:<digest>` (tag e digest no override, com um comentário que diz como conferir), `--global-response-templating`, `--max-request-journal-entries` limitado (ex.: 1000), stubs de um único arquivo `fake-psp/mappings.json` (`{"mappings":[…]}`) montado só leitura. O caminho do volume usa um marcador novo `@FAKE_PSP_DIR@` que o `render_override` do `lib.sh` troca por um caminho absoluto no notebook (o Compose resolve relativos a partir do primeiro `-f`, o `docker/` do servidor); no pacote, a Task 3 dá o caminho relativo. **Sem `ports:`**: na rede do compose a `api` e a ação o acessam por `http://fake-psp:8080`. `fake-psp` entra em `ZENY_FRONT_SERVICES` do `lib.sh`, e a `api` passa a depender dele.
- Ambiente da `api` no override: `ZENY_PAYMENTS_ALLOW_FAKE_PROVIDER=true`, `ZENY_PAYMENTS_PIX_PROVIDER=FAKE_PSP`, `ZENY_PAYMENTS_CARD_PROVIDER=FAKE_PSP`, `ZENY_PAYMENTS_TEF_ENABLED=true`, a URL de homologação do `FAKE_PSP` no mock (a chave exata vem de `zeny.payments.providers.<código>` no `application.yaml` do pin) e `SPRING_APPLICATION_JSON` com `zeny.payments.smart-pos.terminals` = `{"RECEPCAO_01": "demo-terminal-01", "RECEPCAO_02": "demo-terminal-02"}` (apelidos em maiúsculas, H2). Conferir antes que o compose do pin não define `SPRING_APPLICATION_JSON` na `api` (o override o sobrescreveria). Se a validação do servidor aceitar, os intervalos dos jobs `payments-pix-checks`, `payments-terminal-checks` e `payments-refund-checks` (e o `initial-delay`) vão a `PT10S`; se recusar, fica o padrão, e o relatório diz quanto esperar.
- Estado por id sem extensão (H1): os stubs padrão respondem à criação ecoando o pedido por templating e à consulta como **pendente** (`ATIVA`, `EM_PROCESSAMENTO`, order não final), com os valores que o servidor confere. Onde a consulta exige um valor que o stub sem estado não consegue ecoar, vale a conclusão do primeiro item: `503` só se ele não conta como tentativa esgotável nem suja o status da M7 E14; se nada fecha o protocolo, a fatia para com BLOCKED e a evidência (H1 errada). A ação acha o pedido por `POST /__admin/requests/find` (filtrado por método e caminho), lê id, valor e referência e registra por `POST /__admin/mappings` um stub de prioridade maior para aquele id com o estado final: Pix `CONCLUIDA` com um item em `pix` (`endToEndId` gerado, `horario` agora) ou `REMOVIDA_PELO_PSP`; devolução `DEVOLVIDO` ou `NAO_REALIZADO`; order com pagamento `processed` ou recusada (o estado que o `FakePspTerminalWire` lê como falha).
- `fake-psp/fake-psp.py` (Python 3, só stdlib, `urllib`, timeout em toda chamada; URL do `/__admin` pela variável `ZENY_FAKE_PSP_ADMIN`, padrão `http://fake-psp:8080`): `listar` (pendentes por tipo: id, valor, hora; nunca cabeçalhos), `aprovar <pix|devolucao|terminal> [id]` e `recusar <pix|devolucao|terminal> [id]`; sem id, o pendente mais recente do tipo. Id inexistente, já decidido ou de outro tipo: código 1, mensagem pt-BR, nenhum stub registrado.
- Serviço `fake-psp-acao` no override: imagem `python:3.x-slim@sha256:<digest>`, `profiles: [zeny-front-acoes]` (não sobe no `up`), `entrypoint` `python -I /acao/fake-psp.py`, a pasta `fake-psp/` montada só leitura em `/acao` (pelo mesmo `@FAKE_PSP_DIR@`), sem portas. Comando: `docker compose -p zeny-front … --profile zeny-front-acoes run --rm fake-psp-acao aprovar pix`. `tools/server-env/fake-psp.sh` é o atalho do notebook: repassa os argumentos a esse comando pelo `compose()` do `lib.sh`.

**Critérios de aceite:**
- [ ] O override declara o `fake-psp` e o `fake-psp-acao` com imagens por digest (`@sha256:` de 64 hex), nenhum dos dois com `ports:`, o `--max-request-journal-entries`, e a `api` com as variáveis do provedor falso, do TEF e dos terminais; o `render_override` troca `@FAKE_PSP_DIR@`: `bash tests/run.sh tests/test_fake_psp.sh`.
- [ ] `fake-psp.py` contra uma API de administração simulada (servidor HTTP local do próprio teste, Python stdlib): `listar` mostra os pendentes; `aprovar`/`recusar` de cada tipo registram o stub com o estado final do protocolo do pin; id inexistente, decidido ou de outro tipo sai com 1 sem registrar; com um `Authorization: Bearer <segredo>` no diário simulado, a saída não contém o segredo, `Authorization` nem `Bearer`: `bash tests/run.sh tests/test_fake_psp.sh`.
- [ ] Os caminhos dos stubs batem com os segmentos do `FakePspPaymentProvider.kt` do pin (`cob`, `pix/…/devolucao`, `v1/orders`), lidos por `git show` no teste: `bash tests/run.sh tests/test_fake_psp.sh`.
- [ ] O `zeny-front` sobe do zero com o mock: `down.sh` com `-v` do projeto, `up.sh` com `timeout`, readiness `UP`, `docker compose -p zeny-front ps` com `fake-psp` rodando e sem porta publicada; `tools/server-env/fake-psp.sh listar` responde; nenhum contêiner de outro projeto mudou. Memória do mock por `docker stats --no-stream`, registrada no relatório.
- [ ] Verificação da tarefa: `bash tests/run.sh tests/test_fake_psp.sh` e os testes de `tools/server-env/` ajustados (`test_server_env_lib.sh`, `test_up_down.sh` e os ataques deles) verdes.

### Task 2: O `demo-seed` liga o `FAKE_PSP` pela API

**Objetivo:** o seed configura e liga o `FAKE_PSP` pela API, como o Administrador semeado, com uma credencial fictícia gerada na execução, ambiente `HOMOLOGATION` e `enabled: true`, sem nunca imprimir o segredo.

**Áreas tocadas:** `demo-seed` (um seeder novo em `demo-seed/src/main/kotlin/com/zeny/desktop/seed/payments/`, a porta e o adaptador pelo `core` no padrão dos `Sdk*Gateway` de `seed/sdk/`, a chamada em `DemoSeed.kt`, a linha no `SeedReport`), `tests/` (novo `test_seed_provider_secret.sh`).

**Tamanho:** ~40 min; ~5 arquivos de produção.

**Depende de:** nenhuma (usa só a API do servidor; a prova ao vivo é da Task 3).

**Decisões fixadas pelo plano:**
- Porta `PaymentProviderGateway` no `demo-seed` com `fun configure(code: String, clientId: String, clientSecret: String): ProviderSeedResult`, implementada sobre o `PaymentProvidersFacade.updateSettings` do `core` (ler a configuração com o `ETag`, gravar com `If-Match`, `PaymentEnvironment.HOMOLOGATION`, `enabled = true`). O `core` não muda.
- Credencial: `clientId = "zeny-demo-<8 hex>"`, `clientSecret` com 32 bytes aleatórios de `SecureRandom` em Base64 URL-safe, gerados a cada execução, mantidos só em memória (no tipo `Secret` de `seed/cli/Secret.kt`, se servir). O seed reexecutado gera outra credencial: o mock aceita qualquer `Bearer`.
- `404 PAYMENT_PROVIDER_NOT_FOUND` (servidor sem a trava): o seed registra no relatório "provedor falso indisponível no servidor: pulado" e segue, sem falhar; outro erro falha o seed como os demais seeders.
- O relatório diz só `FAKE_PSP ligado (homologação)` ou `pulado`; nunca `clientId`, segredo ou cabeçalho.

**Critérios de aceite:**
- [ ] Teste do seeder com gateway falso: liga o `FAKE_PSP` com `HOMOLOGATION` e `enabled = true`; `404 PAYMENT_PROVIDER_NOT_FOUND` vira "pulado" sem exceção; outro erro falha: `./gradlew :demo-seed:test --tests '*PaymentProvider*' :demo-seed:ktlintCheck :demo-seed:detekt`.
- [ ] O segredo gerado não aparece na saída capturada do seed (stdout e stderr) nem no texto do `SeedReport`, e duas execuções geram segredos diferentes: mesmo comando.
- [ ] Nenhum arquivo versionado contém `clientSecret` com valor literal fora de teste: `bash tests/run.sh tests/test_seed_provider_secret.sh` (novo, com `git grep`).
- [ ] Verificação da tarefa: os dois comandos acima verdes.

### Task 3: Verificações ao vivo com o provedor ligado e o pacote de demonstração

**Objetivo:** provar ao vivo, contra o `zeny-front` recriado e semeado, o provedor configurado, os terminais, o Pix aprovado pela ação do mock, a order Smart POS aprovada e a recusada e o TEF habilitado; acertar as verificações da M7 E14 e da E15 ao provedor ligado, mantendo a recusa sem provedor provada por teste; levar o mock e a ação ao pacote de demonstração e às imagens salvas, com o `LEIA-ME`, e provar que o pacote de produção não os leva.

**Áreas tocadas:** `app/src/test/kotlin/com/zeny/desktop/app/` (`management/LivePaymentProvidersCheck.kt`, `folio/LiveReceiptRequestsCheck.kt`, nova `LiveFakePspCheck.kt`), `demo-seed/src/test/kotlin/…` (nova verificação ao vivo dos pedidos de cartão), `tools/server-env/` (`save-images.sh`, `package.sh`, `LEIA-ME.md`, e o `images/LEIA-ME.txt` que o `package.sh` gera), `tests/` (novo `test_prod_package_fake_psp.sh`; ajustes em `test_save_images_pin.sh` e `test_package.sh`).

**Tamanho:** ~60 min, com o tempo da recriação e do seed; 3 arquivos de produção (`save-images.sh`, `package.sh`, `LEIA-ME.md`).

**Depende de:** Task 1 (o mock, o `fake-psp-acao`, o `fake-psp.sh` e o `@FAKE_PSP_DIR@`) e Task 2 (o provedor ligado pelo seed).

**Decisões fixadas pelo plano:**
- `LiveFakePspCheck` (`app`), com o opt-in `ZENY_LIVE_PAYMENTS=1` e as credenciais só do ambiente, como as outras, só pelo `core`: (a) `GET /payment-providers/FAKE_PSP/status` configurado e ligado; (b) `GET /card-terminals` lista `RECEPCAO_01` e `RECEPCAO_02` (pelo `core`, se ele já ler os terminais; senão este item vai para a verificação do `demo-seed`); (c) um Pix pedido pelo `ReceiptRequestsFacade` (o caminho da tela "Pedir Pix" da M7 E15), aprovado por `tools/server-env/fake-psp.sh aprovar pix <id>` (por `ProcessBuilder`, com `timeout`), chega a `RECORDED`, e o pagamento aparece na conta.
- Verificação ao vivo nova no `demo-seed/src/test` (C1), pelo `SeedCore.apis`, com o mesmo opt-in: (d) uma order Smart POS pedida pela API e aprovada pela ação chega a `RECORDED`, e outra, recusada, fica com `card.chargeStatus` `FAILED`; (e) um pedido TEF cria a intenção sem `PAYMENT_TEF_NOT_ENABLED`.
- Toda espera pela situação final tem teto (o maior intervalo dos jobs mais 60 s) e falha com a última situação lida.
- `LivePaymentProvidersCheck` e `LiveReceiptRequestsCheck` passam a esperar o `FAKE_PSP` configurado e ligado (antes, `404 PAYMENT_PROVIDER_NOT_FOUND` e `422 PAYMENT_PIX_NOT_CONFIGURED`); o `MANUAL` continua `404`. A recusa sem provedor continua provada pelos testes de unidade do `core` e do `app` que já existem (citar quais no relatório; se algum caminho ficar sem teste, acrescentar).
- Pacote: `save-images.sh` passa a incluir as imagens do override do `fake-psp` e do `fake-psp-acao`; o `package.sh` leva `fake-psp.sh` e `fake-psp/` (no laço de origem) e dá ao `@FAKE_PSP_DIR@` o caminho relativo do pacote; o `images/LEIA-ME.txt` cita as imagens novas. O `LEIA-ME.md` ganha a seção "Provedor falso de pagamentos": o que ele é (só demonstração, ADR 0018), o comando PowerShell de cada ação (`docker compose … --profile zeny-front-acoes run --rm fake-psp-acao listar|aprovar|recusar …`), quanto esperar até a tela mudar e que ele nunca vai à produção.
- Ordem ao vivo: `down.sh` com `-v`, `up.sh`, o seed, o `smokeTest` e então as `Live*Check` de pagamentos (`LivePaymentProvidersCheck`, `LiveReceiptRequestsCheck`, `LiveFakePspCheck`, a nova do `demo-seed`, `LivePaymentCheck`, `LivePreAuthorizationCheck`) e as do `demo-seed`.

**Critérios de aceite:**
- [ ] `ZENY_LIVE_PAYMENTS=1 ./gradlew :app:test --tests '*LiveFakePspCheck*' --rerun --max-workers=2` (credenciais pelo ambiente, num subshell) verde contra o `zeny-front` recriado e semeado: (a) a (c).
- [ ] O comando da verificação nova do `demo-seed` (`ZENY_LIVE_PAYMENTS=1 ./gradlew :demo-seed:test --tests '<classe>' --rerun`) verde: (d) e (e).
- [ ] `ZENY_LIVE_PAYMENTS=1 ZENY_LIVE_PIX=1 ./gradlew :app:test --tests '*LivePaymentProvidersCheck*' --tests '*LiveReceiptRequestsCheck*' --rerun --max-workers=2` verde com o provedor ligado, e o relatório mostra que as classes rodaram (não puladas).
- [ ] `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` verde contra o mesmo ambiente.
- [ ] Sem os opt-ins, as classes pulam: `./gradlew :app:test --tests '*LiveFakePspCheck*' --tests '*LivePaymentProvidersCheck*' --tests '*LiveReceiptRequestsCheck*' :app:ktlintCheck :app:detekt :demo-seed:ktlintCheck :demo-seed:detekt` verde.
- [ ] O pacote de produção não leva o mock, a ação, `fake-psp.sh`, os stubs, `FAKE_PSP`, `allow-fake-provider` nem o TEF habilitado: `bash tests/run.sh tests/test_prod_package_fake_psp.sh` (gera o pacote num diretório temporário a partir de um JAR de teste, como os testes do `prod-package` existentes).
- [ ] `save-images.sh` inclui as duas imagens novas e o pacote de demonstração leva `fake-psp.sh`, `fake-psp/` e o `LEIA-ME` com a seção nova: `bash tests/run.sh tests/test_save_images_pin.sh tests/test_package.sh`.
- [ ] Sem internet (I5): `docker save` das imagens do mock e da ação, `docker rmi` delas, `docker load` do tar e o `zeny-front` sobe com `--pull never` (comandos e saída no relatório).
- [ ] O `LEIA-ME` basta: o pacote de demonstração gerado num diretório limpo sobe e aprova um Pix seguindo só os comandos dele (no notebook, os mesmos comandos `docker compose`; registrado no relatório).
- [ ] Verificação da tarefa: os comandos acima verdes, e o relatório lista as `Live*Check` rodadas com o resultado.
