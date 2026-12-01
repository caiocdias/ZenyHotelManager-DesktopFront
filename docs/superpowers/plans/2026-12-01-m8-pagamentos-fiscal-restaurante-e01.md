# M8 E01 — Provedor falso de pagamentos no `zeny-front` — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** no `zeny-front`, o servidor fixado (`db424c51c752`) usa o `FAKE_PSP` para o Pix, a devolução e o cartão Smart POS contra um mock HTTP do protocolo dele, com o TEF habilitado; o seed liga o provedor pela API; o operador da demonstração aprova ou recusa cobrança, devolução e order por um comando documentado; nada disso vai ao pacote de produção.

**Architecture:** o mock é um serviço WireMock (imagem fixada por digest) que entra só pelo `tools/server-env/compose.override.yaml` do projeto `zeny-front`, com stubs montados de `tools/server-env/fake-psp/`. A `api` do `zeny-front` recebe por ambiente a trava `allow-fake-provider`, o `FAKE_PSP` como provedor Pix e de cartão, a URL de homologação do mock, o TEF ligado e os terminais Smart POS por `SPRING_APPLICATION_JSON` (H2). As ações do operador são um script `tools/server-env/fake-psp.sh` que fala com a API de administração do WireMock em `127.0.0.1`. O `demo-seed` liga o provedor pela API, como o Administrador, pelo `core` (ADR 0008).

**Tech Stack:** Docker Compose (override do compose do servidor), WireMock 3 (stubs JSON e response templating), Bash (`tools/`, `tests/`), Kotlin (`demo-seed`, `core`, verificações ao vivo do `app`).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E01 — Provedor falso de pagamentos no `zeny-front`" (cópia em `etapa.md` do workspace), com o [ADR 0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md) (item 2), o [ADR 0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), o [ADR 0003](../../adr/0003-ambiente-do-servidor-isolado.md) e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2.

**Riscos:** dado pessoal ou segredo (a credencial fictícia do provedor: o `clientSecret` gerado pelo seed não pode ir a log, relatório, arquivo versionado nem ao pacote; o mock recebe o `Authorization: Bearer` com `clientId:clientSecret`).

## Global Constraints

- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura: protocolo e configuração lidos por `git -C /home/caio/repos/ZenyHotelManager show db424c51c752:CAMINHO`, sem checkout nem arquivo novo lá. O compose do servidor não se edita (ADR 0003): tudo vai no override do front.
- **Provedor falso** (ADR 0018): só no projeto `zeny-front`. O pacote de produção (`tools/prod-package/`) não leva o mock, a configuração do `FAKE_PSP` nem o TEF habilitado.
- **Cartão** (ADR 0017): nenhum campo de número de cartão ou CVV, nem em demonstração. NSU, autorização, titular e token não vão para log.
- O `zeny-front` não toca em outro projeto compose (`zeny` do servidor), e nenhuma porta é publicada fora de `127.0.0.1`.
- Os stubs seguem o protocolo do pin: `PUT`/`GET /cob/{txid}`, `PUT`/`GET /pix/{e2eid}/devolucao/{id}`, `POST /v1/orders`, `GET /v1/orders/{id}` e `GET /v1/orders` (com query), corpos e estados de `FakePspWire.kt` e `FakePspTerminalWire.kt` (`src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake/` no pin) e `FakePspTestServer.kt` (`src/test/kotlin/com/zeny/hotel/payments/`).
- WireMock sem extensão própria (H1): stubs, response templating e a API de administração `/__admin` do próprio WireMock.
- As features falam com o servidor só pelo `core` (ADR 0008); o `demo-seed` também.
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout`; nenhum laço de espera sem teto.
- Versões só em `gradle/libs.versions.toml`; lockfiles regravados no mesmo commit que muda catálogo ou plugin.
- Docs e mensagens em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul:`.
- Nenhuma tela do app muda nesta etapa.

## Review Focus

1. Credencial fictícia: o `clientSecret` gerado não aparece no stdout/stderr do seed, no `SeedReport`, nos logs do mock montados em volume, nem em arquivo do repositório ou do pacote. Teste do seed com captura da saída; teste de `tests/` que procura o segredo no pacote gerado.
2. Ação do operador sobre um id inexistente, já aprovado ou de outro tipo: o `fake-psp.sh` sai com código ≠ 0 e mensagem pt-BR, sem registrar stub. Teste em `tests/test_fake_psp.sh` com a API de administração simulada.
3. O `zeny-front` subindo sem o mock no ar (imagem ausente no Windows): o `up.sh` falha com a mensagem de imagem ausente, como para as outras imagens (o `save-images.sh` passa a levar a imagem do mock). Teste em `tests/test_save_images_pin.sh` ou novo.
4. Porta da API de administração do mock: publicada só em `127.0.0.1` (o endereço `ZENY_HTTP_ADDRESS` da LAN do Windows não vale para ela). Teste estático do override.
5. O pacote de produção não pode ganhar nada do mock por arrasto (glob de `tools/server-env/`, override copiado): teste de `tests/` sobre a árvore gerada por `tools/prod-package/package.sh`.

---

### Task 1: Mock do `FAKE_PSP` no `zeny-front`, ações do operador e pacote

**Objetivo:** o `zeny-front` sobe com um serviço WireMock (`fake-psp`) que reproduz o protocolo do `FAKE_PSP` do pin, e a `api` aponta para ele com o provedor falso ligado, o TEF habilitado e os terminais Smart POS de demonstração. Um script documentado aprova ou recusa cobrança, devolução e order. O pacote de demonstração e as imagens salvas levam o mock; o de produção não.

**Áreas tocadas:** `tools/server-env/` (`compose.override.yaml`, `lib.sh`, `save-images.sh`, `package.sh`, `LEIA-ME.md`, novo `fake-psp.sh`, nova pasta `fake-psp/` com os stubs), `tests/` (novos `test_fake_psp.sh` e `test_prod_package_fake_psp.sh`; ajustes nos testes existentes de `tools/server-env/` que fixam a lista de serviços ou de imagens).

**Tamanho:** ~55 min; ~7 arquivos de produção (override, `lib.sh`, `save-images.sh`, `package.sh`, `LEIA-ME.md`, `fake-psp.sh`, a pasta de stubs contada como uma área de dados).

**Depende de:** nenhuma.

**Decisões fixadas pelo plano:**
- Serviço `fake-psp` no override, imagem `wiremock/wiremock:<versão 3.x>@sha256:<digest>` (fixada por digest; tag e digest no override e num comentário que diz como conferir), `--global-response-templating`, stubs montados só leitura de `tools/server-env/fake-psp/mappings/`. Na rede do compose a `api` o acessa por `http://fake-psp:8080`. A API de administração é publicada só em `127.0.0.1:${ZENY_FAKE_PSP_PORT:-8089}` (nunca em `ZENY_HTTP_ADDRESS`). `fake-psp` entra em `ZENY_FRONT_SERVICES` do `lib.sh`, e a `api` passa a depender dele.
- Ambiente da `api` no override: `ZENY_PAYMENTS_ALLOW_FAKE_PROVIDER=true`, `ZENY_PAYMENTS_PIX_PROVIDER=FAKE_PSP`, `ZENY_PAYMENTS_CARD_PROVIDER=FAKE_PSP`, `ZENY_PAYMENTS_TEF_ENABLED=true`, a URL de homologação do `FAKE_PSP` no mock (a chave exata vem de `zeny.payments.providers.<código>` no `application.yaml` do pin) e `SPRING_APPLICATION_JSON` com `zeny.payments.smart-pos.terminals` = `{"RECEPCAO_01": "demo-terminal-01", "RECEPCAO_02": "demo-terminal-02"}` (apelidos em maiúsculas, H2). Se a cadência dos jobs `payments-pix-checks`, `payments-terminal-checks` e `payments-refund-checks` aceitar intervalos menores pela validação do servidor, o override usa `PT10S` para a demonstração responder em segundos; se a validação recusar, fica o padrão e o `LEIA-ME` diz quanto esperar.
- Estado por id sem extensão (H1): os stubs padrão respondem a criação ecoando o pedido por templating e a consulta como **pendente** (`ATIVA`, `EM_PROCESSAMENTO`, order não final), com os valores que o servidor confere. A ação do operador lê o diário de requisições do WireMock (`GET /__admin/requests`) para achar o pedido (id, valor, referência) e registra por `POST /__admin/mappings` um stub de prioridade maior para aquele id com o estado final: Pix `CONCLUIDA` com um item em `pix` (`endToEndId` gerado, `horario` agora) ou `REMOVIDA_PELO_PSP`; devolução `DEVOLVIDO` ou `NAO_REALIZADO`; order com pagamento `processed` ou recusada (o estado que o `FakePspTerminalWire` lê como falha). Se o protocolo exigir na consulta um valor que o stub padrão não consiga ecoar sem estado, a consulta padrão do id ainda não registrado responde `503` (falha transitória, o servidor repete) e o `LEIA-ME` diz isso. Se nem isso fecha o protocolo, a fatia para com BLOCKED e a evidência (H1 errada).
- `tools/server-env/fake-psp.sh`: `listar` (os pedidos pendentes por tipo, com id, valor e hora, sem cabeçalhos da requisição), `aprovar <pix|devolucao|terminal> [id]` e `recusar <pix|devolucao|terminal> [id]`; sem id, age sobre o pedido pendente mais recente do tipo. Id inexistente, já decidido ou de outro tipo: sai com código 1 e mensagem pt-BR, sem registrar stub. Usa `curl` com `--max-time`. Nunca imprime o `Authorization` do diário.
- `save-images.sh` passa a incluir as imagens do override que estão em `ZENY_FRONT_SERVICES` (o WireMock), e o `package.sh` da demonstração leva `fake-psp.sh` e `fake-psp/`.
- `LEIA-ME.md` (o do `tools/server-env/`, que vai no pacote): seção "Provedor falso de pagamentos" com o que ele é (só demonstração, ADR 0018), a porta local, os comandos do `fake-psp.sh` com exemplo de cada ação, o tempo de espera até a tela mudar e a frase de que ele nunca vai à produção.

**Critérios de aceite:**
- [ ] O override declara o `fake-psp` com imagem por digest (`@sha256:` de 64 hex), sem porta fora de `127.0.0.1`, e a `api` com as variáveis do provedor falso, do TEF e dos terminais: `bash tests/run.sh tests/test_fake_psp.sh`.
- [ ] `fake-psp.sh` contra uma API de administração simulada (servidor HTTP local do próprio teste, ou funções de `curl` substituídas): `listar` mostra os pendentes; `aprovar`/`recusar` de cada tipo registram o stub com o estado final do protocolo do pin; id inexistente, decidido ou de outro tipo sai com 1 sem registrar; a saída não contém `Authorization` nem `Bearer`: `bash tests/run.sh tests/test_fake_psp.sh`.
- [ ] Os caminhos dos stubs batem com os segmentos do `FakePspPaymentProvider.kt` do pin (`cob`, `pix/…/devolucao`, `v1/orders`), lidos por `git show` no teste: `bash tests/run.sh tests/test_fake_psp.sh`.
- [ ] `save-images.sh` inclui a imagem do mock e o pacote de demonstração leva `fake-psp.sh`, `fake-psp/` e o `LEIA-ME` com a seção nova: `bash tests/run.sh tests/test_save_images_pin.sh tests/test_package.sh` (ou os testes que já cobrem esses scripts, ajustados).
- [ ] O pacote de produção não leva o mock, `fake-psp.sh`, os stubs, `FAKE_PSP`, `allow-fake-provider`, `ZENY_PAYMENTS_TEF_ENABLED` nem `TEF_ENABLED=true`: `bash tests/run.sh tests/test_prod_package_fake_psp.sh` (gera o pacote num diretório temporário a partir de um JAR de teste, como os testes do `prod-package` que já existem).
- [ ] O `zeny-front` sobe do zero com o mock: `tools/server-env/down.sh` com `-v` do projeto, `up.sh` com `timeout`, readiness `UP`, `docker compose -p zeny-front ps` com `fake-psp` rodando, e `docker ps --format '{{.Ports}}'` sem `0.0.0.0` para o mock; nenhum contêiner de outro projeto mudou. Memória do mock por `docker stats --no-stream`, registrada no relatório.
- [ ] Verificação da tarefa: `bash tests/run.sh` verde.

### Task 2: O `demo-seed` liga o `FAKE_PSP` pela API

**Objetivo:** o seed configura e liga o `FAKE_PSP` pela API, como o Administrador semeado, com uma credencial fictícia gerada na execução, ambiente `HOMOLOGATION` e `enabled: true`, sem nunca imprimir o segredo.

**Áreas tocadas:** `demo-seed` (um seeder novo em `demo-seed/src/main/kotlin/com/zeny/desktop/seed/payments/`, a porta e o adaptador pelo `core` no padrão dos `Sdk*Gateway` de `seed/sdk/`, a chamada em `DemoSeed.kt`, a linha no `SeedReport`), e `core` só se o `PaymentProvidersFacade` não expuser o que o seed precisa.

**Tamanho:** ~40 min; ~5 arquivos de produção.

**Depende de:** nenhuma (usa só a API do servidor; a prova ao vivo é da Task 3).

**Decisões fixadas pelo plano:**
- Porta `PaymentProviderGateway` no `demo-seed` com `fun configure(code: String, clientId: String, clientSecret: String): ProviderSeedResult`, implementada sobre o `PaymentProvidersFacade` do `core` (ler a configuração com o `ETag`, gravar com `If-Match`, `environment = HOMOLOGATION`, `enabled = true`). Se o `core` não tiver a gravação, ela entra no `PaymentProvidersFacade`, com teste no `core`.
- Credencial: `clientId = "zeny-demo-<8 hex>"`, `clientSecret` com 32 bytes aleatórios de `SecureRandom` em Base64 URL-safe, gerados a cada execução, mantidos só em memória (no tipo `Secret` de `seed/cli/Secret.kt`, se servir). O seed reexecutado gera outra credencial: o mock aceita qualquer `Bearer`.
- `404 PAYMENT_PROVIDER_NOT_FOUND` (servidor sem a trava): o seed registra no relatório "provedor falso indisponível no servidor: pulado" e segue, sem falhar; outro erro falha o seed como os demais seeders.
- O relatório diz só `FAKE_PSP ligado (homologação)` ou `pulado`; nunca `clientId`, segredo ou cabeçalho.

**Critérios de aceite:**
- [ ] Teste do seeder com gateway falso: liga o `FAKE_PSP` com `HOMOLOGATION` e `enabled = true`; `404 PAYMENT_PROVIDER_NOT_FOUND` vira "pulado" sem exceção; outro erro falha: `./gradlew :demo-seed:test --tests '*PaymentProvider*' :demo-seed:ktlintCheck :demo-seed:detekt`.
- [ ] O segredo gerado não aparece na saída capturada do seed (stdout e stderr) nem no texto do `SeedReport`, e duas execuções geram segredos diferentes: mesmo comando.
- [ ] Nenhum arquivo versionado contém a forma do segredo nem `clientSecret` com valor literal fora de teste: `bash tests/run.sh tests/test_seed_provider_secret.sh` (novo, com `git grep`).
- [ ] Se o `core` mudou: `./gradlew :core:test --tests '*PaymentProviders*' :core:ktlintCheck :core:detekt` verde.
- [ ] Verificação da tarefa: os trios acima verdes.

### Task 3: Verificações ao vivo com o provedor ligado

**Objetivo:** provar ao vivo, contra o `zeny-front` recriado e semeado, o provedor configurado, os terminais, o Pix aprovado pela ação do mock, a order Smart POS aprovada e a recusada e o TEF habilitado; acertar as verificações da M7 E14 e da E15 ao provedor ligado, mantendo a recusa sem provedor provada por teste.

**Áreas tocadas:** `app/src/test/kotlin/com/zeny/desktop/app/` (`management/LivePaymentProvidersCheck.kt`, `folio/LiveReceiptRequestsCheck.kt` e uma nova `LiveFakePspCheck.kt`), `tests/` (o teste que lista as verificações ao vivo e seus opt-ins, se houver um que as enumere).

**Tamanho:** ~50 min; 0 arquivos de produção (só testes ao vivo), com o tempo da recriação e do seed.

**Depende de:** Task 1 (o `fake-psp.sh` e o mock no ar) e Task 2 (o provedor ligado pelo seed).

**Decisões fixadas pelo plano:**
- `LiveFakePspCheck`, com o opt-in `ZENY_LIVE_PAYMENTS=1` e as credenciais só do ambiente, como as outras: (a) `GET /payment-providers/FAKE_PSP/status` configurado e ligado; (b) `GET /card-terminals` lista `RECEPCAO_01` e `RECEPCAO_02`; (c) um Pix pedido pelo mesmo caminho do `core` que a tela "Pedir Pix" da M7 E15 usa (`ReceiptRequestsFacade`), aprovado por `tools/server-env/fake-psp.sh aprovar pix <id>` (chamado por `ProcessBuilder` com `timeout`), chega a `RECORDED` e o pagamento aparece na conta; (d) uma order Smart POS pedida pela API aprovada pela ação chega a `RECORDED`, e outra recusada fica com `card.chargeStatus` `FAILED`; (e) um pedido TEF cria a intenção sem `PAYMENT_TEF_NOT_ENABLED`. A espera pela situação final tem teto (o maior intervalo dos jobs mais 60 s) e falha com a última situação lida.
- Pedidos de cartão que o `core` ainda não expõe (Smart POS e TEF são telas da E02 e da E03) são feitos pela API direto no teste ao vivo, pelo cliente HTTP que os testes ao vivo já usam, sem mudar o `core`.
- `LivePaymentProvidersCheck` e `LiveReceiptRequestsCheck` passam a esperar o `FAKE_PSP` configurado e ligado (antes, `404 PAYMENT_PROVIDER_NOT_FOUND` e `422 PAYMENT_PIX_NOT_CONFIGURED`); o `MANUAL` continua `404`. A recusa sem provedor continua provada pelos testes de unidade do `core` e do `app` que já existem (citar quais no relatório; se algum caminho ficar sem teste, acrescentar).
- Ordem ao vivo: `down.sh` com `-v`, `up.sh`, o seed, o `smokeTest` e então as `Live*Check` de pagamentos (`LivePaymentProvidersCheck`, `LiveReceiptRequestsCheck`, `LiveFakePspCheck`, `LivePaymentCheck`, `LivePreAuthorizationCheck`) e as do `demo-seed`.

**Critérios de aceite:**
- [ ] `ZENY_LIVE_PAYMENTS=1 ./gradlew :app:test --tests '*LiveFakePspCheck*' --rerun --max-workers=2` (com as credenciais pelo ambiente, num subshell) verde contra o `zeny-front` recriado e semeado: (a) a (e) acima.
- [ ] O mesmo comando para `*LivePaymentProvidersCheck*` e `*LiveReceiptRequestsCheck*` verde com o provedor ligado.
- [ ] `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` verde contra o mesmo ambiente.
- [ ] Sem o opt-in, as três classes pulam: `./gradlew :app:test --tests '*LiveFakePspCheck*' --tests '*LivePaymentProvidersCheck*' --tests '*LiveReceiptRequestsCheck*' :app:ktlintCheck :app:detekt` verde.
- [ ] O `LEIA-ME` basta: o pacote de demonstração gerado num diretório limpo sobe e aprova um Pix seguindo só ele (registrado no relatório com os comandos).
- [ ] Verificação da tarefa: os comandos acima verdes, e o relatório lista as `Live*Check` rodadas com o resultado.
