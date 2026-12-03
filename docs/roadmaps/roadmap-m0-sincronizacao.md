# Roadmap — M0 Sincronização com o servidor

> Arquivo: `docs/roadmaps/roadmap-m0-sincronizacao.md` · branch de execução: `roadmap/m0-sincronizacao` · criado em 2026-11-10 · última revisão 2026-12-03

## Como usar

Inicie uma sessão limpa do Claude Code na raiz do repositório com `claude --agent orquestrador` e cole o "Prompt de execução". Ele executa as etapas pendentes deste marco na branch `roadmap/m0-sincronizacao`, cada uma planejada pelo plugin superpowers e executada pelas souls (subagentes do Second Brain), e para para revisão. No fim do lote, o orquestrador integra a branch na `main` com merge local e deixa pronto o `git push origin main`, que fica com você. Libere antes os comandos de build/teste do projeto nas permissões do Claude Code se quiser que o lote rode sem interrupções.

Este marco **se repete**:

- A rodada 1 (E01) cria o mecanismo.
- Cada rodada seguinte começa por uma sessão `claude --agent arquiteto` com `development-roadmap` em modo atualização. Ela faz a análise, isto é, lê o contrato novo, o oasdiff e as capturas do servidor que citam "atende PF-NN", e então:
  - acrescenta etapas aos marcos do front;
  - atualiza `docs/pedidos-servidor.md`;
  - acrescenta aqui a etapa mecânica `Enn — Sincronizar com o servidor em <commit>`.
- O orquestrador executa essa etapa (design §7.3).

## Objetivo

O front fica preso a um commit da `main` do servidor, com o contrato copiado e um pré-voo que mede a defasagem. Há também um ambiente isolado do servidor que sobe no notebook ou no Windows sem conflitar com o orquestrador do servidor. Depois de cada rodada, a build do front usa um servidor conhecido e reproduzível.

## Contexto confirmado

- Repositório do front: `/home/caio/repos/ZenyHotelManager-DesktopFront`, na branch `main` e sem commits em 2026-11-10. Só traz a documentação desta sessão.
- Servidor: `/home/caio/repos/ZenyHotelManager`, com `main` em `ca9f9e2f9808c74c98154f1e8e60381fecbf1b5d` em 2026-11-10. O orquestrador do servidor trabalha em `roadmap/m5-recepcao-fnrh`, em `.claude/worktrees/`. O contrato é `api/openapi.yaml` (OpenAPI 3.0.1, 303 operações).
- Compose do servidor (`docker/compose.yaml`):
  - `name: zeny`;
  - `image: zeny-hotel-manager:dev`, construída pelo `docker/Dockerfile`, que roda o Gradle dentro do Docker;
  - serviços `api`, `db` (`postgres:18`), `storage` e `storage-init` (`pgsty/minio:RELEASE.2026-08-04T00-00-00Z`) e `proxy` (Caddy);
  - porta `ZENY_HTTP_PORT` (padrão 80) em `ZENY_HTTP_ADDRESS` (padrão `127.0.0.1`);
  - variáveis obrigatórias em `docker/.env.example`;
  - readiness em `/actuator/health/readiness`.
- Script de breaking change do servidor: `.github/scripts/check-api-breaking.sh` (oasdiff por Docker), usado como referência.
- Máquinas:
  - **notebook Linux** (14 GB, pouca RAM livre): JDK 25, Docker 29, sem Node e sem Gradle global;
  - **Windows** (64 GB, Docker Desktop): o usuário vai instalar o JDK 25.
- Design: [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../superpowers/specs/2026-11-10-front-desktop-design.md), §5, §6.4 e §7.3; ADRs [0002](../adr/0002-servidor-fixado-e-contrato-copiado.md) e [0003](../adr/0003-ambiente-do-servidor-isolado.md).
- Conhecimento do projeto no Second Brain: o hub `ZenyHotelManager-DesktopFront`, depois do registro (pendência do usuário). Do servidor: as notas `ZenyHotelManager - Docker, observabilidade e CI` e `ZenyHotelManager - Ambiente, banco, chaves e build`.

## Escopo

**Incluído:**

- o arquivo do commit fixado;
- a cópia do contrato;
- o pré-voo de defasagem;
- os scripts do ambiente isolado do servidor (subir, derrubar, empacotar, salvar imagens);
- o `LEIA-ME` do Windows;
- o controle de pedidos ao servidor;
- `.gitignore` e README iniciais;
- as rodadas de sincronização futuras (uma etapa por rodada).

**Fora de escopo:**

- o projeto Gradle e o SDK (M1 E01), e qualquer código do app;
- a inclusão dos JARs do app e do `demo-seed` no pacote (M1 E07);
- qualquer escrita no repositório do servidor.

## Restrições e invariantes

- O repositório do servidor é **só leitura**: `git -C … rev-parse`, `git -C … show <commit>:<arquivo>`, `git -C … archive`. Nada de `worktree add`, `checkout`, `fetch` ou arquivo novo lá.
- `api/openapi.yaml` é cópia **byte a byte** do contrato no commit fixado, e `contract_sha256` em `api/server-pin.properties` confere com ela.
- O ambiente do front usa sempre o projeto compose `zeny-front`, a imagem `zeny-hotel-manager:<commit curto>` e a porta 8088 por padrão. Ele nunca usa o projeto `zeny` nem a imagem `:dev`. `down` e `down -v` só atingem `zeny-front`.
- Segredos (`.env` com chaves, senhas do admin) nunca entram no Git. Só versões `.env.example` com valores vazios ou de exemplo.
- Scripts em bash, sem dependência de Node. O que roda no Windows é só o `LEIA-ME` em PowerShell.
- Documentação em pt-BR.

## Hipóteses e decisões em aberto

| # | Hipótese ou decisão | Impacto se errada / sem decisão | Etapa afetada |
|---|---|---|---|
| H1 | O compose do servidor aceita um override de projeto, imagem, porta e endereço sem editar o arquivo original. Para tirar o `build:` no pacote, `!reset` do Compose v2.24+ | Seria preciso copiar e editar o compose dentro do pacote | E01 — **confirmada (2026-11-10)** para projeto, imagem, porta e endereço: `ports: !override` e `docker compose config` real contra o compose do commit fixado. O `build:` **fica** no override (D1 do plano da E01, confirmada pelo usuário em 2026-11-10), porque o ADR 0003 constrói a imagem no Windows; com a imagem carregada por `docker load`, o `up -d` não reconstrói |
| H2 | O `docker build` do servidor roda no Docker Desktop do Windows a partir do `git archive` | O pacote passaria a levar a imagem pronta (`docker save`), construída no notebook | E01 — **confirmada (2026-11-10)** pelo usuário: seguindo o fluxo 1 do `LEIA-ME` em `C:\Users\Caio\Desktop\demo-package`, `curl.exe -fsS http://localhost:8088/actuator/health/readiness` respondeu `{"status":"UP"}` |
| H3 | O oasdiff por Docker serve para o pré-voo, como no script do servidor | O pré-voo cairia para comparação por hash, sem classificar a mudança | E01 — **confirmada (2026-11-10)**: contra o servidor real, `igual (código 0)` na `main` e `aditivo (código 11)` a partir de `60080b7c5585`; o breaking (12) foi demonstrado no servidor falso, porque o servidor proíbe breaking em `/api/v1` |
| H4 | As chaves do `.env` podem ser geradas por script conforme o README do servidor | Geração manual documentada no `LEIA-ME` | E01 — **confirmada (2026-11-10)**: `tools/server-env/gen-env.sh`, autocontido; no Windows roda em `alpine:3.22@sha256:49340b34…` com `apk add bash openssl` (D3) |

## Definição global de pronto

- [x] `api/server-pin.properties` e `api/openapi.yaml` conferem com a `main` do servidor no commit escolhido.
- [x] `tools/server-drift.sh` distingue igual, aditivo e breaking, com códigos de saída documentados.
- [x] O ambiente `zeny-front` sobe com readiness `UP`, numa das máquinas, sem tocar no projeto `zeny`.
- [x] O pacote do Windows sobe o servidor seguindo só o `LEIA-ME`.
- [x] O README do front lista os comandos dos scripts.

## Protocolo de execução

Vale para toda execução deste roadmap. O planejamento e a execução de cada etapa são feitos pelo plugin superpowers; este protocolo diz como encadear as etapas e manter o roadmap em dia.

**Papéis**

| Papel | Soul | Usa |
|---|---|---|
| Orquestrador | `orquestrador` (a sessão principal, iniciada com `claude --agent orquestrador`) | este protocolo; atualiza tags e handoffs; roda a verificação mecânica dos testes |
| Planejador | `orquestrador` | `superpowers:writing-plans` |
| Implementador | `desenvolvedor`, subagente por tarefa; tarefas independentes em ondas paralelas | `superpowers:subagent-driven-development`, prompt implementer |
| Testador | `testador`, subagente nas tarefas `Risco: alto`, nas lacunas da revisão e uma vez por etapa | testes, sem tocar em código de produção |
| Revisor de plano | `revisor-arquitetura`, subagente novo por etapa, modelo mais capaz | revisão do plano antes da execução |
| Revisor de tarefa | `revisor-seguranca`, subagente novo por tarefa | revisão da `subagent-driven-development` |
| Revisor final | `revisor-seguranca`, subagente novo, modelo mais capaz | revisão final da `subagent-driven-development` |
| Captura no brain | `brain-escriba` | publica a captura de atualização em `00 Inbox/` |

Souls: este protocolo exige `orquestrador`, `desenvolvedor`, `testador`, `revisor-seguranca` e `revisor-arquitetura`. Não há fallback: se a sessão não roda como `orquestrador` ou alguma dessas souls não está instalada, pare e diga ao usuário para configurar a máquina (skill `configurar-maquina`) ou iniciar com `claude --agent orquestrador`. O caminho inline (`superpowers:executing-plans`) não vale aqui.

**Branch**

- Toda execução acontece no worktree/branch `roadmap/m0-sincronizacao`, criado ou retomado com `superpowers:using-git-worktrees`. Nunca execute na branch principal.
- Se a branch já existir com trabalho não integrado, continue nela. Se o lote anterior já foi integrado, crie a branch de novo a partir da `main` atualizada.
- Este roadmap é atualizado dentro da branch: tags e handoffs viajam com o código.

**Pré-voo do servidor**

Antes de escolher a etapa, se `tools/server-drift.sh` já existir, rode-o e registre o resultado no relatório do lote. Ele compara o commit fixado com a `main` do servidor, só lendo. Neste marco o resultado é informativo, porque é aqui que o commit fixado muda.

**Por etapa**

1. **Escolha:** a primeira etapa, na ordem do documento, marcada `#pendente` e com todas as dependências `#concluida`. Etapas `#bloqueada` e as que dependem delas ficam para trás.
2. **Conferência:** leia a seção da etapa, os handoffs das dependências e o código que eles citam. Se o código divergiu do que a etapa supõe, pare e relate.
3. **Início:** troque a tag para `#em-andamento` (índice e título).
4. **Plano:** use `superpowers:writing-plans`. A spec é a seção desta etapa mais o design citado em "Contexto confirmado"; as "Restrições e invariantes" entram como Global Constraints. Salve em `docs/superpowers/plans/AAAA-MM-DD-m0-sincronizacao-eNN.md`. Antes de executar, o plano passa pela revisão de arquitetura do `orquestrador` (`revisor-arquitetura`); as regras (rodadas, veredito, seção no plano) vivem só nele. A execução já está definida (abaixo): não pergunte ao usuário o método, apenas siga.
5. **Execução:** use `superpowers:subagent-driven-development` com esse plano, executado pelas souls conforme o ciclo por tarefa, a verificação mecânica dos testes e a revisão final da etapa definidos no `orquestrador` (as regras de encaixe vivem só nele). Não invoque `superpowers:finishing-a-development-branch` ao fim da etapa: ele roda uma vez, no fim do lote.
6. **Fechamento:** publique a captura de atualização do brain, se o bloco "Second Brain" se aplica. Marque `#concluida` (índice e título) só com a revisão final limpa e cada critério de aceite verificado com evidência. Diante de impedimento real, marque `#bloqueada` e preencha "Bloqueios" com causa, evidência, impacto e ação de desbloqueio. Preencha "Evidências e handoff". Rulings do ledger que mudam contrato, escopo, segurança, dados ou algo caro de desfazer vão para "Decisões para o usuário".

**Second Brain**

Vale se o `CLAUDE.md` tiver a seção "Conhecimento do projeto no Second Brain"; senão, ignore este bloco.

- O contexto da sessão precisa trazer a linha `BRAIN: carregado (ZenyHotelManager-DesktopFront)`, injetada pelo hook. Sem ela, pare e relate.
- Na conferência de cada etapa, leia as notas de tema do brain ligadas a ela e as capturas pendentes do projeto que tratem do assunto: são a referência técnica do projeto.
- No fechamento de cada etapa que mudou algo descrito no brain (inclusive o estado do roadmap), o orquestrador manda o `brain-escriba` publicar em `00 Inbox/` do vault a captura `ZenyHotelManager-DesktopFront - atualização m0-sincronizacao Eyy`, com o texto novo ou alterado de cada nota afetada e qual nota ele substitui ou complementa; o contrato de agente externo do vault fica com o `brain-escriba`. Nunca edite notas do brain nem registre referência técnica no `CLAUDE.md`.
- Pedido ao servidor (lacuna na API encontrada durante uma etapa): registre `PF-NN` em `docs/pedidos-servidor.md` e mande o `brain-escriba` publicar a captura `ZenyHotelManager - pedido do front PF-NN <título>` conforme o design §8.

**Paradas**

Qualquer outra necessidade de intervenção é decidida pelo orquestrador pela opção recomendada, depois de avaliar prós e contras, com a ruling registrada; só decisão de arquitetura ou system design espera o usuário (regras em "Decisões" do `orquestrador`). O lote para ao concluir uma etapa com **Revisão humana: sim**, diante de decisão de arquitetura sem a qual nada mais anda, nas paradas que ficam com o usuário (push, deploy, publicação, instalação na máquina, apagar trabalho fora da etapa, segredo exposto), quando não resta etapa elegível e ao atingir o limite de etapas do prompt. Etapa que fica `#bloqueada` não para o lote: o orquestrador segue para a próxima elegível que não depende dela.

**Fim do lote**

1. Use `superpowers:finishing-a-development-branch` com a integração já decidida: merge local na `main`, conforme o passo de fechamento do `orquestrador` (branch atualizada e com gate verde, `merge --no-ff`, repositório limpo e pronto para o próximo orquestrador). Push e deploy ficam com o usuário: o relatório termina com o comando `git push origin main` pronto.
2. Liste as "Decisões para o usuário" acumuladas, que já foram tomadas pela opção recomendada, com prós e contras, para revisão. As de arquitetura que esperam o usuário vão como entrevista: perguntas de múltipla escolha, cada uma com uma opção recomendada e justificada (no Claude Code, `AskUserQuestion` com a recomendada em primeiro lugar e o rótulo "(Recomendado)"). Registre as respostas no handoff das etapas e em "Hipóteses e decisões em aberto".

## Prompt de execução

```text
Execute o roadmap docs/roadmaps/roadmap-m0-sincronizacao.md deste repositório seguindo a seção "Protocolo de execução" dele, com o plugin superpowers.

Limite desta execução: no máximo 3 etapas concluídas.

1. Confira a pré-condição do protocolo: esta sessão roda como orquestrador e as souls desenvolvedor, testador, revisor-seguranca e revisor-arquitetura estão disponíveis; se não, pare e diga como resolver. Leia CLAUDE.md (e AGENTS.md, se existir), docs/roadmaps/README.md e, no roadmap, o cabeçalho inteiro, o protocolo e o índice. Se o CLAUDE.md exigir o Second Brain, confira a linha BRAIN: carregado no contexto e leia o hub. Rode git status e git branch -a.
2. Se alguma etapa estiver #em-andamento, retome-a a partir do ledger do superpowers e do handoff; não recomece tarefas já commitadas.
3. Crie ou retome o worktree/branch roadmap/m0-sincronizacao com superpowers:using-git-worktrees. Não trabalhe na branch principal.
4. Rode o pré-voo do servidor, se tools/server-drift.sh existir, e registre o resultado.
5. Repita, uma etapa por vez: escolha a próxima etapa elegível, marque #em-andamento, planeje com superpowers:writing-plans (spec = seção da etapa + design citado), execute com superpowers:subagent-driven-development, feche a etapa e preencha o handoff conforme o protocolo.
6. Pare nas paradas do protocolo ou ao atingir o limite.
7. No fim, rode superpowers:finishing-a-development-branch com merge local na main, conforme o fechamento do orquestrador: tudo commitado, pronto para git push origin main e o repositório pronto para o próximo orquestrador. Depois, liste as decisões tomadas e apresente como entrevista com opção recomendada só as de arquitetura que esperam por mim.

O repositório do servidor (/home/caio/repos/ZenyHotelManager) é só leitura: nunca escreva nele. Qualquer necessidade de intervenção: escolha a opção recomendada depois de uma avaliação crítica dos prós e contras e registre a ruling; intervenção humana só para decisão de arquitetura ou system design. Nunca faça push ou deploy. Não altere tags de etapas que não executou.

Ao parar, responda com: etapas concluídas e o resultado da revisão final de cada uma, a etapa atual e seu estado, o motivo da parada, as etapas #bloqueada com a ação de desbloqueio, o resultado do pré-voo, a branch e os commits do lote e o próximo passo sugerido.
```

## Índice de etapas

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E01 | Fixação do servidor e ambiente isolado (rodada 1) | #concluida | — | Commit fixado, contrato copiado, pré-voo, scripts do ambiente `zeny-front`, pacote e `LEIA-ME` do Windows, controle de pedidos |
| E02 | Sincronizar com o servidor em `57eb5fac5b8a` (rodada 2) | #concluida | E01 | Pin e contrato em `57eb5fac5b8a`, SDK com 335 operações, `tools/server-env/` revisto, `smokeTest` e roteiro do M1 verdes contra o servidor novo |
| E03 | Sincronizar com o servidor em `5e06f16d51ff` (rodada 3) | #concluida | E02 | Pin e contrato em `5e06f16d51ff`, `oneOf` das escritas de hóspede caracterizado no SDK, rótulos do no-show nas telas existentes, roteiros avisando do fechamento automático, `smokeTest` verde contra o servidor novo |
| E04 | Sincronizar com o servidor em `8c563cda0575` (rodada 4) | #em-andamento | E03 | Pin e contrato em `8c563cda0575`, SDK com 376 operações, campos com padrão enviados explícitos (ADR 0014), catálogo de erros com os códigos novos, `smokeTest` e verificações ao vivo verdes contra o servidor novo |
| E05 | Sincronizar com o servidor em `c942a356df5f` (rodada 5) | #em-andamento | E04 | Pin e contrato em `c942a356df5f`, SDK com 415 operações (CSV, XLSX e o webhook Pix caracterizado), alteração de reserva reenviando a hora prevista (ADR 0016), catálogo de erros com os códigos novos, `tools/server-env/` revisto diante de `docker/gate/`, `smokeTest` e verificações ao vivo verdes contra o servidor novo |
| E06 | Sincronizar com o servidor em `db424c51c752` (rodada 6) | #em-andamento | E05 | Pin e contrato em `db424c51c752`, SDK com 426 operações (o webhook do terminal caracterizado), catálogo de erros com os códigos novos, `tools/server-env/` refeito para o compose novo pelo ADR 0018, `smokeTest` e verificações ao vivo verdes contra o servidor novo |
| E07 | Sincronizar com o servidor em `28e69a9fb17e` (rodada 7) | #em-andamento | E06 | Pin e contrato em `28e69a9fb17e`, SDK com 438 operações (caução integrada, acerto da caução e estorno de cartão), catálogo de erros com os códigos novos, corpos do check-in e do walk-in iguais, `smokeTest` e verificações ao vivo verdes contra o servidor novo |

---

## E01 — Fixação do servidor e ambiente isolado (rodada 1) — #concluida

**Objetivo:** criar o mecanismo de fixação do servidor e o ambiente isolado em que todo gate do front roda. Ao fim, o servidor sobe como `zeny-front`, a partir do commit fixado, no notebook ou no Windows.

**Por que agora:** todo marco do front depende de um servidor conhecido. O SDK da M1 é gerado da cópia do contrato. O orquestrador do servidor está ativo e pode derrubar ou reconstruir o ambiente `zeny` a qualquer momento.

**Dependências:** nenhuma.

**Escopo:**

- **Commit fixado:** a `main` do servidor no momento da execução (`git -C /home/caio/repos/ZenyHotelManager rev-parse main`).
- **Contrato:** `api/server-pin.properties` (a criar), com `commit`, `contract_sha256` e `synced_at`, e `api/openapi.yaml` (a criar), copiado byte a byte do commit.
- **Pré-voo, `tools/server-drift.sh` (a criar), só leitura.** Compara o commit fixado com a `main` do servidor e roda o oasdiff entre os dois contratos. Saída legível e códigos de saída distintos para igual, aditivo e breaking. O caminho do servidor vem de `ZENY_SERVER_REPO`, com padrão `../ZenyHotelManager`.
- **Ambiente, `tools/server-env/` (a criar):**
  - **`up.sh`:** faz `git archive` do commit fixado para `.server/<commit>/`, constrói `zeny-hotel-manager:<commit curto>` e sobe `docker compose -p zeny-front` com `compose.override.yaml`, que define imagem, porta 8088 e `ZENY_HTTP_ADDRESS` configurável.
  - **`down.sh`:** derruba só o projeto `zeny-front` (com opção de apagar volumes).
  - **`package.sh`:** monta `build/demo-package/` com o `git archive`, o override sem `build`, `.env.example` e `LEIA-ME.md`. Deixa o lugar dos JARs, que a M1 E07 preenche.
  - **`save-images.sh`:** grava com `docker save` as quatro imagens do compose (`api`, `postgres:18`, o MinIO e a do proxy), para a demo sem internet.
  - **`.env.example`:** as variáveis do `docker/.env.example` do servidor, com `ZENY_HTTP_PORT=8088` e notas sobre `ZENY_HTTP_ADDRESS=0.0.0.0` e `ZENY_STORAGE_PUBLIC_ENDPOINT=http://<IP>:8088`.
- **`LEIA-ME.md` do pacote**, em PowerShell, com quatro fluxos:
  1. primeira vez (gerar o `.env`, `build`, `up -d`, readiness);
  2. atualizar (pacote novo, `build`, `up -d`);
  3. recriar a demo (`down -v`, `up -d` e, a partir da M1, o `demo-seed`);
  4. firewall (liberar a porta 8088).
- **Pedidos ao servidor:** `docs/pedidos-servidor.md` (a criar), com a tabela vazia `PF-NN | título | estado | captura | etapa do front | commit de entrega` e as regras do design §8.
- **Repositório:**
  - `.gitignore` (a criar), cobrindo `.server/`, `build/`, `.env` e artefatos do Gradle e da IDE;
  - `README.md` (a criar), com o que é o projeto, onde estão design, ADRs e roadmaps, e a tabela de comandos dos scripts.

**Fora de escopo:**

- projeto Gradle, SDK e app (M1);
- JARs no pacote (M1 E07);
- geração automática de chaves, se exigir ferramenta ausente (cai para instrução no `LEIA-ME`, ver H4);
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [x] O `sha256sum api/openapi.yaml` é igual a `contract_sha256` e igual ao hash de `git -C <servidor> show <commit>:api/openapi.yaml`.
- [x] `tools/server-drift.sh` sai com o código de "igual" logo após a fixação. Contra um commit anterior do servidor, passado por parâmetro ou variável, distingue aditivo de breaking.
- [x] `tools/server-env/up.sh` sobe o projeto `zeny-front`, e `curl -fsS http://localhost:8088/actuator/health/readiness` responde `UP`. Isso vale no notebook, se houver memória; senão, no Windows pelo `LEIA-ME`, com a evidência dada pelo usuário. *(No notebook, `MemAvailable` de 4,2 GiB, abaixo do limiar de 6 GiB do plano, impediu o build da api. Validado no Windows pelo `LEIA-ME`: o usuário devolveu `{"status":"UP"}` em 2026-11-10.)*
- [x] Com `zeny-front` no ar, `docker compose -p zeny ps` e as imagens `zeny-hotel-manager:dev` ficam como estavam antes, sem nada criado nem alterado no projeto `zeny`. *(Validado com `db`, `storage` e `storage-init` no ar, sem a api.)*
- [x] `tools/server-env/down.sh` remove só containers e volumes de `zeny-front`.
- [x] `git -C /home/caio/repos/ZenyHotelManager status --porcelain` e `git -C /home/caio/repos/ZenyHotelManager worktree list` ficam iguais antes e depois da etapa.
- [x] Nenhum segredo versionado: `git ls-files` não lista `.env` e o `.env.example` não tem chave real.
- [x] O `package.sh` gera `build/demo-package/` com `LEIA-ME.md`, e o usuário sobe o servidor no Windows seguindo só o `LEIA-ME`, conferido pelo usuário na parada da etapa. *(Conferido pelo usuário em 2026-11-10: `curl.exe -fsS http://localhost:8088/actuator/health/readiness` em `C:\Users\Caio\Desktop\demo-package` → `{"status":"UP"}`.)*

**Validação obrigatória:**

- `bash -n` em todos os scripts → sem erro de sintaxe. Use `shellcheck` se estiver instalado; não instale sem pedir.
- `tools/server-drift.sh` → código "igual".
- `tools/server-env/up.sh` e depois `curl -fsS http://localhost:8088/actuator/health/readiness` → `UP`. Se faltar memória no notebook, registrar e validar no Windows com o usuário, na parada da etapa.
- `git -C /home/caio/repos/ZenyHotelManager status --porcelain` → idêntico ao snapshot inicial.

**Revisão humana:** sim. É a primeira integração com o ambiente do servidor e com o Windows, e todo gate do front depende dela.

**Notas para o plano:**

- O compose do servidor tem `name: zeny` fixo: o `-p zeny-front` na linha de comando prevalece.
- O `docker/Dockerfile` roda o Gradle dentro do Docker, e no notebook isso disputa memória com o orquestrador do servidor (design §5). Prefira validar o build da imagem no Windows.
- As URLs assinadas de anexos usam `ZENY_STORAGE_PUBLIC_ENDPOINT`, que precisa ser o endereço que o app enxerga.
- O `README.md` do servidor descreve a geração das chaves (JWT e cifragem) e do administrador inicial: leia, sem copiar segredo.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Memória do notebook insuficiente para `up.sh`. Validar no Windows (H2).
- O override não conseguir remover o `build:` no pacote. Usar a cópia editada do compose dentro do pacote (H1).

**Evidências e handoff:**

- **Estado (2026-11-10):** `#concluida`. A implementação foi revisada e integrada à `main` no lote anterior. Na parada humana, o usuário seguiu o `LEIA-ME` no Windows e devolveu `{"status":"UP"}` (`curl.exe -fsS http://localhost:8088/actuator/health/readiness`, em `C:\Users\Caio\Desktop\demo-package`). O orquestrador seguinte conferiu antes de fechar: pré-voo `igual (código 0)` (pin `ca9f9e2f9808` igual à `main` do servidor), suíte com 16 arquivos, 0 falhas e 0 casos pulados, e o servidor sem mudança (`status --porcelain` e `worktree list` iguais antes e depois). H2 confirmada.
- **Ruling do fechamento:** a evidência colada foi aceita como conferência do usuário dos dois critérios pendentes e como confirmação da H2. É o comando do fluxo 1 do `LEIA-ME`, rodado no diretório do pacote e com o resultado que o critério exige. O usuário não disse com todas as letras que construiu a imagem no Windows nem que seguiu *só* o `LEIA-ME`. Custo se errado: a H2 seria reaberta como rodada nova desta etapa, que é barata.
- **Plano:** [`docs/superpowers/plans/2026-11-10-m0-sincronizacao-e01.md`](../superpowers/plans/2026-11-10-m0-sincronizacao-e01.md). Revisão de arquitetura: aprovado com notas em 2 rodadas (`revisor-arquitetura`, opus).
- **Commits:** `abe64cd..59c62d3` na branch `roadmap/m0-sincronizacao`, 8 tasks:
  - Task 1, base, `common.sh` e harness: `7aefaf4..e6d06af`;
  - Task 2, pin: `e6d06af..6aa34ef`;
  - Task 3, pré-voo: `6aa34ef..2d6775b`;
  - Task 4, `gen-env`: `1d1f6c8..4bae8a0`;
  - Task 5, lib e override: `3bf02bb..2d6775b`;
  - Task 6, up/down: `7dad5e1..d4aedca`;
  - Task 7, pacote: `4bae8a0..3ed1192`;
  - Task 8, README e pedidos: `d4aedca..c344bc0`;
  - onda final: `f640e90`, `59c62d3`.
- **Revisão final** (`revisor-seguranca`, opus): primeiro bloqueada pela falta de varredura da `alpine:3.22` e por três Importantes (primeiro uso no README, evidência real do `down.sh`, CVEs do oasdiff). Depois da onda única de correção, a re-revisão aprovou com ressalvas: "Ready to merge: Yes". Suíte: 16 arquivos, 0 falhas, 0 casos pulados. `check_test_integrity.py --base abe64cd`: sem apontamentos.
- **Critérios verificados:**
  - Pin: `ca9f9e2f9808c74c98154f1e8e60381fecbf1b5d`, sha256 `79362dac5589a0ed837027ff7afa49a32be5a25c6a546bc21e39dd8f446873a1`, que confere com a cópia e com o `git show` do servidor.
  - Pré-voo real: `igual (código 0)` contra a `main`; `aditivo (código 11)` com `--base e8b7303~1`. O breaking (12) foi demonstrado no servidor falso.
  - Isolamento: `db`, `storage` e `storage-init` de `zeny-front` ficaram healthy. Com eles no ar, o projeto `zeny` e as imagens `zeny-hotel-manager:dev 6e9ea80a5355`/`:latest 9dc240957611` ficaram inalterados. O `down.sh -v` real removeu só os 3 containers, os volumes `zeny-front_db-data` e `zeny-front_storage-data` e a rede `zeny-front_default`.
  - Servidor: `status --porcelain` igual ao snapshot inicial. O `worktree list` tem os mesmos caminhos e branches; o HEAD do worktree do orquestrador do servidor avançou por conta dele.
  - Segredos: `git ls-files` não lista nenhum `.env`; os seis segredos do `.env.example` estão vazios.
  - Pacote: `build/demo-package/` gerado no checkout principal, sem `.env`.
  - **Readiness e `LEIA-ME` no Windows:** `{"status":"UP"}`, evidência do usuário (2026-11-10).
- **Decisões para o usuário** (já tomadas pela opção recomendada; revisáveis):
  1. D1, desfecho da H1: o override **mantém** o `build:`, contra o texto "override sem `build`" deste roadmap. O ADR 0003 manda construir no Windows. Custo se errado: um `up -d` sem a imagem dispara o build, que leva minutos e precisa de internet. **Confirmada pelo usuário em entrevista (2026-11-10)**, e o ADR 0003 foi atualizado.
  2. D2: `ZENY_HTTP_ADDRESS` tem padrão `127.0.0.1` no notebook e `0.0.0.0` no pacote, pelo marcador do override; o `.env.example` deixa endereço e endpoint vazios. O ADR 0003 punha `0.0.0.0` no override para os dois. **Confirmada pelo usuário em entrevista (2026-11-10)**, e o ADR 0003 foi atualizado.
  3. D3, desfecho da H4: o `.env` é gerado no Windows com `docker run alpine:3.22@sha256:49340b34…`. A imagem tem 1 CVE Critical, no zlib (ALPINE-CVE-2026-4738, corrigida no zlib 1.4-r0), e foi aceita porque o container é efêmero e só roda `openssl` local. Rever quando houver Alpine com zlib 1.4.
  4. A imagem do oasdiff (`tufin/oasdiff:v1.33.0@sha256:6263a96d…`, a mesma do CI do servidor) tem 48 vulnerabilidades conhecidas (9 Critical), todas com correção. Foi aceita porque roda com `--network none`, specs só leitura e entrada confiável. Recomendação: atualizar junto com o servidor, ou divergir via `OASDIFF_IMAGE`.
  5. D5: o estado de máquina fica no checkout principal do front (`.server/<commit>/`, `.server/<commit>.override.yaml`, `.server/zeny-front.env`, `build/demo-package/`), autoignorado. **Nunca rode `git clean` no checkout principal**: o `.env` tem as chaves presas ao volume.
  6. O `down.sh` derruba sempre pelo nome do projeto, sem `-f` e sem `.env`. A readiness exige o `status` de topo `UP`.
  7. A imagem `alpine:3.22` foi baixada só para a varredura e removida em seguida.
- **Notas para a próxima etapa:**
  - Na parada, o usuário segue `build/demo-package/LEIA-ME.md` no Windows: Compose ≥ 2.24.4, gerar o `.env`, `build`, `up -d`, readiness com `curl.exe`. Isso fecha H2 e os dois critérios pendentes.
  - O pré-voo agora existe (`tools/server-drift.sh`): toda execução de roadmap do front começa por ele.
  - A M1 E07 preenche `app/` no pacote.
  - Os Menores adiados (ver o ledger da etapa, resumido na mensagem do lote) incluem:
    - zeros à esquerda em `ZENY_UP_TIMEOUT`;
    - ~~`.gitattributes` (`api/openapi.yaml -text`, `*.sh eol=lf`), recomendado antes de qualquer clone no Windows~~ — **resolvido em 2026-11-10** pelo plano [`2026-11-10-m0-gitattributes.md`](../superpowers/plans/2026-11-10-m0-gitattributes.md). As regras ficaram: `api/openapi.yaml -text`, `*.sh text eol=lf`, `api/server-pin.properties`, `tools/server-env/.env.example` e `tools/server-env/compose.override.yaml` com `text eol=lf`. Os testes são `tests/test_gitattributes.sh` e `tests/test_gitattributes_ataque.sh`. Ficou adiado para quando a suíte precisar rodar em Git Bash no Windows (M1): `.gitattributes` e `LEIA-ME.md` em LF, o assert de `.SH` sob `core.ignorecase` e o `test_docs.sh:37`. Na M1 E01, `gradlew text eol=lf` e `*.bat text eol=crlf` entram na lista;
    - pontos de progresso do `openssl` no stderr do `gen-env.sh`;
    - asserts em subshell nos testes.
  - As ondas paralelas não funcionam com a sessão do orquestrador isolada num worktree, porque os subagentes não escrevem em outros worktrees: as tasks rodaram em série no worktree da etapa.

---

## E02 — Sincronizar com o servidor em `57eb5fac5b8a` (rodada 2) — #concluida

**Objetivo:** o front passa a apontar para a `main` do servidor em `57eb5fac5b8a18df01ed4f30e099ab1cd8dcb27b`. O pin e a cópia do contrato são trocados, o SDK é regenerado com as 335 operações e o que quebrar é consertado. `tools/server-env/` é revisto diante das mudanças de `docker/` do servidor. Ao fim, o `smokeTest` e o roteiro do M1 passam contra o servidor novo, e o M2 pode começar.

**Por que agora:** a regra 3 de `docs/roadmaps/README.md` manda sincronizar antes do M2. A ficha de registro, que o M2 ganhou na análise desta rodada (M2 E07), só existe no servidor novo.

**Dependências:** E01.

**Contexto (análise de 2026-11-13, `claude --agent arquiteto`):**

- Pré-voo de 2026-11-13: aditivo (código 11), com o pin `ca9f9e2f9808` 271 commits atrás da `main`, sem breaking change em `/api/v1`.
- Contrato, comparado por script entre `git show <commit>:api/openapi.yaml` dos dois commits:
  - de 303 para 335 operações, nenhuma removida e nenhuma existente alterada;
  - 23 schemas novos, um esquema de segurança novo (`printAgentToken`) e 4 schemas alterados (`GuestProfileRequest`, `GuestResponse`, `MergeGuestRequest`, `OperationalSettingsDto`), só com `genderDescription` e descrições;
  - as 32 operações novas, por tag:
    - `end-of-day`: 5;
    - `FNRH`: 4;
    - `Printing`: 17, das quais 5 de `/print-agents/me/*`, com `printAgentToken`;
    - documentos em PDF e impressão: 6, nas tags `frontdesk`, `reservations` e `billing`.
- Onde cada coisa entrou: ficha → M2 E07; confirmação → M3 E03; extrato → M4 E02; `genderDescription` → M5 E01; fechamento do dia → M6 E08; fila da FNRH e limpeza da credencial → M7 E10; impressoras, agentes e fila de impressão → M7 E12. Decisões em [ADR 0009](../adr/0009-documentos-pdf-e-impressao.md).
- `docker/` do servidor entre os dois commits:
  - `compose.yaml`, `.env.example`, `Dockerfile`, `caddy/`, `postgres/`, `storage/` e `.dockerignore` estão **iguais**;
  - mudaram só `docker/gate/` (novo: o compose isolado do gate do servidor, projeto `zeny-gate`, imagem `zeny-hotel-manager:gate`, WireMock fazendo o papel da FNRH, `gate-env.sh`, `run-gate.sh` e o roteiro `m5-roteiro.sh`) e `docker/prometheus/alerts.yaml` (regras novas de fechamento e FNRH; o compose não sobe Prometheus).
- Pedidos ao servidor: nenhum `PF-NN` registrado e nenhuma captura "atende PF-NN" no brain.

**Escopo:**

- **Pin e contrato:** `api/server-pin.properties` e `api/openapi.yaml` em `57eb5fac5b8a`, pelo mecanismo da E01.
- **SDK:** regenerar e compilar o contrato inteiro (ADR 0007, item 1). O teste que amarra o total de operações passa a esperar 335.
- **Conserto:** o que quebrar em `core`, `app`, `demo-seed` e nos testes. Nada de funcionalidade nova: as telas das operações novas são dos marcos citados acima.
- **Revisão de `tools/server-env/`:**
  - confirmar que o override, `up.sh`, `package.sh`, `save-images.sh` e o `.env.example` do front continuam valendo com o compose e o `.env.example` do servidor iguais;
  - confirmar que `docker/gate/` vai no `git archive` sem efeito no projeto `zeny-front`, porque só é usado com `-f docker/gate/compose.gate.yaml`, e que o `save-images.sh` continua achando só as imagens do `docker/compose.yaml`;
  - registrar no `LEIA-ME` ou no README do front só o que mudar.
- **Ambiente e pacote:** subir `zeny-front` em `57eb5fac5b8a` e regenerar `build/demo-package/`.
- **Verificação:** `smokeTest` e o roteiro acumulado (`docs/demo/roteiro-m1.md`) contra o servidor novo.
- **Pedidos:** `docs/pedidos-servidor.md` sem mudança de estado (não há `PF-NN`).

**Fora de escopo:**

- telas para as operações novas (M2 a M7, conforme acima);
- adotar o WireMock da FNRH (`docker/gate/fnrh-mock`) no `zeny-front`. Ruling da análise: sem tela da FNRH antes da M7 E10, ele só acrescentaria uma imagem ao pacote. Sem credencial, as submissões ficam `PENDING` e não atrapalham o check-in. A M7 E10 reavalia;
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [x] `api/server-pin.properties` tem `commit=57eb5fac5b8a18df01ed4f30e099ab1cd8dcb27b`, e `sha256sum api/openapi.yaml` é igual a `contract_sha256` e ao hash de `git -C <servidor> show 57eb5fac5b8a:api/openapi.yaml`. *(Os três: `60b309db82622662e2a1196504fe48bac8dd742b1ed51f7bcde1e769535c2d08`.)*
- [x] `tools/server-drift.sh` sai com "igual" (código 0) logo após a troca, se a `main` do servidor ainda estiver em `57eb5fac5b8a`. Se ela tiver andado, a saída é registrada no handoff e o pin continua em `57eb5fac5b8a`. *(`igual (código 0)`, base e alvo `57eb5fac5b8a`.)*
- [x] O SDK compila as 335 operações, e o teste de cobertura do SDK amarra os 335 `operationId` a métodos gerados. *(`everyOperationInTheContractHasAGeneratedMethod`: 335 métodos e 335 `prepare*`, com `PrintingApi` e `EndOfDayApi`.)*
- [x] `./gradlew build` e `bash tests/run.sh` verdes, e `./gradlew ktlintCheck detekt` verde. *(Em `d9d1c02`: 2032 testes, 0 falhas, 19 pulados; 36 arquivos, 0 falhas; lint verde.)*
- [x] `zeny-front` sobe em `57eb5fac5b8a` (notebook ou Windows) com readiness `UP`, e o `smokeTest` passa contra ele. *(No notebook: `{"status":"UP"}` com `zeny-hotel-manager:57eb5fac5b8a`; `smokeTest` 1/1.)*
- [x] A revisão de `tools/server-env/` está registrada no handoff, arquivo por arquivo, com o que mudou ou "sem mudança" e o motivo.
- [x] O usuário executou o roteiro do M1 contra o servidor novo, no Windows, com o pacote regenerado, e aprovou na parada da etapa. *(Pela regra 7: aprovado pelo usuário em 2026-11-17 ("A demo que rodei no windows deu certo"), na execução única do `roteiro-m3.md` com o pacote mais recente (o de `a800b25`, entrada 4 da lista "Validações acumuladas no Windows"); o roteiro do M3 acumula o do M1.)*
- [x] O repositório do servidor fica igual antes e depois (`status --porcelain` e `worktree list`). *(`status --porcelain` vazio antes e depois; o `worktree list` mudou só por sessões do servidor, ver o handoff.)*

**Validação obrigatória:**

- `tools/server-drift.sh` → "igual" (ou o registro da defasagem nova).
- `./gradlew build` + `bash tests/run.sh` → verdes.
- `./gradlew smokeTest -PserverUrl=…` contra `zeny-front` em `57eb5fac5b8a` → verde.
- Roteiro do M1 executado pelo usuário.

**Revisão humana:** sim. Troca o servidor da build de demo a 4 dias de 17/11. O roteiro acumulado só o usuário executa.

**Notas para o plano:**

- O ogen (ADR 0007) ainda não viu duas coisas do contrato novo: respostas `application/pdf` (`type: string, format: binary`) e um segundo esquema de segurança (`printAgentToken`). Se a geração ou a compilação falhar por causa delas, pare e relate. Trocar de gerador, excluir operação ou escrever código à mão no `sdk` é decisão de arquitetura (ADR 0007, critério 1).
- As propriedades novas do servidor (`zeny.fnrh.submissions.*`, `zeny.endofday.*`, `zeny.printing.*`) têm padrão no `application.yaml` dele, e o `.env.example` não mudou. Se o `up.sh` reclamar de variável, confira no README do servidor em `57eb5fac5b8a` antes de mexer no `.env.example` do front.
- O job `end-of-day-trigger` roda a cada minuto. Sem etapas registradas (a M6 E11 do servidor está pendente), ele não fecha nada e a data operacional não avança. A recriação na manhã da demo (design §7.2) continua necessária.
- O job `fnrh-submissions-send` roda sem credencial e não gasta tentativa.
- A suíte do front com o servidor novo pede memória (M1). Não rode junto com o gate do servidor (design §5).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O SDK novo quebra a compilação do `core` por mudança nos tipos gerados de `GuestProfileRequest` ou `GuestResponse`, que ganharam um campo anulável. Ajustar os construtores no `core` e no `demo-seed`.
- A `main` do servidor anda de novo durante a etapa. O pin fica em `57eb5fac5b8a`, que foi o analisado, e a próxima rodada do M0 trata o resto.
- O build da imagem no Windows leva minutos e precisa de internet (ADR 0003). Fazer antes do roteiro.

**Evidências e handoff:**

- **Estado (2026-11-17):** `#concluida`. A validação no Windows foi aprovado pelo usuário em 2026-11-17 ("A demo que rodei no windows deu certo"), na execução única do `roteiro-m3.md` com o pacote mais recente (o de `a800b25`, entrada 4 da lista "Validações acumuladas no Windows"). Fechada pelo `claude --agent orquestrador` do lote que fechou o M3.
- **Estado anterior (2026-11-13):** `#em-andamento`, **aguardando o Windows**. A implementação foi revisada e integrada na `main`, a verificação da etapa foi feita no notebook e o pacote foi regenerado. Falta o usuário executar o `roteiro-m1.md` no Windows com o pacote novo e aprovar; com isso a etapa fecha `#concluida`. O usuário decidiu acumular essa validação até voltar a ter o Windows (regra 7 do [README](README.md); item 1 de "Validações acumuladas no Windows"). Por essa regra, a etapa conta como concluída para dependências, e o M2 pode começar. Não retomar esta etapa antes da aprovação do usuário.
- **Plano:** [`docs/superpowers/plans/2026-11-13-m0-sincronizacao-e02.md`](../superpowers/plans/2026-11-13-m0-sincronizacao-e02.md), 2 tasks. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueado na rodada 0 (4 Importantes: `Option` em `genderDescription`, `printAgentToken` × `AuthPlugin`/`ApiExecutor`, segredos no `compose config`, `smokeTest` sem caminho no fallback de memória) e aprovado com notas na rodada 1.
- **Commits** na branch `roadmap/m0-sincronizacao` (cada um com o trailer `Soul:`):
  - documentação: `29cc674` (análise da rodada 2 trazida do checkout principal), `4145959` (início), `3796ab9`, `494b9a9`, `45b7d79` (plano e revisão);
  - Task 1, pin, contrato e SDK: `45b7d79..5667625` (`f234b33` catálogo de erros, `3f69d0f` pin e SDK, `5667625` testes do testador);
  - Task 2, revisão de `tools/server-env/`: `5667625..7b8c99e`;
  - testador de etapa: `d9d1c02`; nota na M7 E12: `9bf0bb2`; este handoff.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, "Ready to merge: With fixes", 0 Críticos. Os dois Importantes eram de documentação e procedimento: registrar o R4 (abaixo e na M7 E12) e fazer o merge sem perder as mudanças não commitadas do checkout principal (R1). Sem onda de correção de código.
  - Scanner `osv-scanner 2.7.0 -r --no-ignore .`: 6 lockfiles (131 a 357 pacotes), "No issues found". Nenhuma dependência nova.
  - Verificação mecânica `check_test_integrity.py --base 83fd21f`: 2 `ASSERCAO_REMOVIDA` (`assertEquals(303, contract)` → 335 e `assertEquals(353, codes.size)` → 377), justificadas pela revisora: atualização de contagem pelo contrato novo, com teste mais específico ao lado.
  - Gate em `d9d1c02`: `./gradlew build` BUILD SUCCESSFUL (2032 testes, 0 falhas, 19 pulados, as verificações ao vivo); `bash tests/run.sh` 36 arquivos, 0 falhas; `ktlintCheck detekt` verde.
- **Critérios verificados:**
  - **Pin:** `commit=57eb5fac5b8a18df01ed4f30e099ab1cd8dcb27b`; sha256 `60b309db82622662e2a1196504fe48bac8dd742b1ed51f7bcde1e769535c2d08` na cópia, no pin e no `git show` do servidor; 335 `operationId`.
  - **Pré-voo:** antes da troca, aditivo (código 11), `ca9f9e2f9808` × `57eb5fac5b8a`; depois, `igual (código 0)`.
  - **SDK:** o ogen gerou o contrato inteiro sem erro e sem código à mão. Tags novas em `PrintingApi` e `EndOfDayApi`. Caracterização no `SdkAttackTest`: os PDFs (ficha, confirmação, extrato e `getPrintJobContent`) saem como `HttpResponseTyped<Any>` e os bytes vêm íntegros por `raw` (os 256 valores de byte e 70 KB); `genderDescription` é `Option<String?>` (`Some`, `Some(null)`, `Undefined`, nos dois sentidos, também pelo `demo-seed`); o `ogenAuthAttr` de `/print-agents/me/identity` é `printAgentToken`, e o de uma operação comum é `bearerAuth`.
  - **Conserto:** a compilação não quebrou. O que quebrou foram os testes do catálogo de erros do `core`: o contrato trouxe 24 códigos novos, e o `ErrorCatalog.kt` ganhou 24 mensagens pt-BR (R5).
  - **Ambiente no notebook:** `down.sh -v`, `up.sh` (build da imagem `zeny-hotel-manager:57eb5fac5b8a`, `cc6ee5ad27bd`), readiness `{"status":"UP"}`, `smokeTest -PserverUrl=http://127.0.0.1:8088` 1/1 (14,9 s), com os segredos de `.server/seed-secrets.env`.
  - **Pacote** (`build/demo-package/` do checkout principal, 90 MB mais `images/zeny-server-images.tar` de 427 MB): `VERSAO.txt` com `front_commit=9bf0bb2…`, `front_dirty=false`, `server_commit=57eb5fac5b8a…`, `zeny-desktop.jar` sha256 `803f4eb8…` e `demo-seed.jar` `7b9e668d…`; nenhum `.env`.
  - **Revisão de `tools/server-env/`** (Task 2). No servidor, entre `ca9f9e2f9808` e `57eb5fac5b8a`, só mudaram `docker/gate/` e `docker/prometheus/alerts.yaml`; o diff de `docker/compose.yaml`, `docker/.env.example` e `docker/Dockerfile` é vazio, e os dois `.env.example` têm as mesmas 21 chaves.

    | Arquivo | Resultado | Motivo |
    |---|---|---|
    | `compose.override.yaml` | sem mudança | só toca `api.image`, o endpoint público e `proxy.ports`; o compose do servidor não mudou; `compose config` dá projeto `zeny-front` e `127.0.0.1:8088->80` |
    | `up.sh` | sem mudança | sobe só `docker/compose.yaml`; `compose config --services` = api, db, proxy, storage, storage-init |
    | `down.sh` | sem mudança | mesmo projeto `zeny-front` |
    | `package.sh` | sem mudança | o `git archive` leva `docker/gate/` para `server/` (inerte, sem segredo); override e `LEIA-ME` não o citam (testes novos) |
    | `save-images.sh` | sem mudança | lê só `docker/compose.yaml`; `compose config --images` = caddy, minio, postgres e `zeny-hotel-manager:57eb5fac5b8a` (testes novos) |
    | `gen-env.sh` | sem mudança | as chaves do `.env.example` não mudaram |
    | `lib.sh` | sem mudança | `server_tag` resolve `57eb5fac5b8a`; `ensure_server_tree` extraiu a árvore nova e conferiu o sha256 |
    | `.env.example` | sem mudança | idêntico em chaves ao do servidor |
    | `LEIA-ME.md` | sem mudança | não cita o gate |

    Testes de regressão: dois casos em `tests/test_package.sh` e o arquivo `tests/test_package_gate_etapa_ataque.sh` (imagem repetida no gate, outros compose em `docker/`, caminho de erro, pacote sem `.env`), todos com teste de mutação.
  - **Servidor só leitura:** `status --porcelain` vazio antes e depois. O `worktree list` tem os mesmos caminhos e branches do início, mais `/tmp/claude-1000/-home-caio-repos-ZenyHotelManager/399fb2e7-…/scratchpad/old-89601c2` (de uma sessão aberta no repositório do servidor, com outro id) e o `roadmap/m6-operacao-fechamento` avançado de `29ff8d7` para `69588ca` pelo orquestrador do servidor. Nada foi criado por esta sessão.
  - **Pedidos:** `docs/pedidos-servidor.md` só ganhou a tabela da rodada 2 da análise; nenhum `PF-NN`.
  - **Pendente (usuário, Windows):** o roteiro do M1 com o pacote novo.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **R1, análise trazida do checkout principal:** a análise da rodada 2 (esta etapa, o ADR 0009, as etapas novas da M2 à M7, `pedidos-servidor.md` e o design) só existia sem commit no checkout principal. Ela foi copiada byte a byte para a branch (`29cc674`). No merge, as mesmas mudanças sem commit do checkout principal são conferidas contra esse commit antes de restauradas. Custo se errado: reverter `29cc674`.
  2. **R4, `printAgentToken` fora do `core` (segurança):** o `AuthPlugin` (`core/.../session/AuthPlugin.kt:34-37`) põe o `Bearer` do usuário em qualquer requisição com `ogenAuthAttr` não vazio, e o `ApiExecutor` (`core/.../http/ApiExecutor.kt:81-87`) transforma o `401` em `SessionEnded`. Nas 5 rotas `/print-agents/me/*`, isso encerraria a sessão do usuário. Hoje ninguém as chama (ADR 0009). O defeito ficou caracterizado por teste e registrado na M7 E12, sem mudança no `core`. Correção recomendada, quando for preciso: só tratar como sessão de usuário o requisito `bearerAuth`, falhando fechado. **Pendência do arquiteto:** a frase do ADR 0007 ("o `ogenAuthAttr` diz se a operação exige `bearerAuth`") deixou de valer para essas 5 operações.
  3. **R5, 24 mensagens de erro novas:** o catálogo de erros do `core` ganhou mensagens pt-BR para os códigos novos (fechamento do dia, envios à FNRH, impressão, ficha e confirmação), escritas pelo desenvolvedor a partir das descrições do contrato. A redação é revista nos marcos que exibem esses códigos.
  4. **R6, demo local recriada:** o `zeny-front` do notebook foi recriado com `down.sh -v` no servidor novo e semeado pelo `smokeTest`. A demo da E05 do M1 deixou de existir (as senhas continuam em `.server/seed-secrets.env`). A imagem `zeny-hotel-manager:ca9f9e2f9808` continua no Docker.
  5. **Pacote com `server/docker/gate/`:** inerte (o fluxo do `LEIA-ME` não o usa) e sem segredo; só aumenta o pacote. Excluí-lo do `git archive` é decisão do arquiteto.
- **Notas para a próxima etapa:**
  - **Na volta ao Windows:** o usuário segue o `roteiro-m1.md` do pacote mais recente (`build/demo-package/`) no Windows, do zero. Para não construir a imagem lá, use o `docker load` de `images/zeny-server-images.tar`, que traz a imagem do servidor fixado. A aprovação fecha esta etapa como `#concluida`.
  - **M2 E07 (ficha em PDF):** `ApiExecutor.run` chama `typed.body()` (`ApiExecutor.kt:54`). Com `HttpResponseTyped<Any>`, uma fachada de PDF que passe por ali provavelmente vira `IncompatibleResponse` (não testado no `core`). A fachada deve ler os bytes de `raw`, sem log e sem disco (design §6.2).
  - **M7 E12:** ver a nota do R4 na própria etapa.
  - **Menores estacionados:** a checagem de "português" e de "fechamento" no `ErrorCatalogNewContractCodesTest` é frouxa (a cobertura real é o `ErrorCatalogTest`); a redação de 3 mensagens ("agente de impressão", "trabalho de impressão", `PRINT_CONTENT_TOO_LARGE` sem dizer o que fazer); a ordem de `"EndOfDay"` na lista do `SdkAttackTest`; a asserção solta `"gate"` em `tests/test_package.sh` (a versão ancorada está no arquivo de ataque); a caracterização do `printAgentToken` cobre só `identity`, não as 5 rotas.
  - **Ambiente local:** `zeny-front` no ar em `57eb5fac5b8a`, semeado pelo `smokeTest`; `.server/57eb5fac5b8a…/` criado. As ondas paralelas não foram usadas (as 2 tasks eram dependentes).

---

## E03 — Sincronizar com o servidor em `5e06f16d51ff` (rodada 3) — #concluida

**Objetivo:** o front passa a apontar para a `main` do servidor em `5e06f16d51ff9913f0da09df8f62639996cd6c52`. O pin e a cópia do contrato são trocados e o SDK é regenerado. O tipo que o ogen gera para o primeiro `oneOf` do contrato fica caracterizado por teste. As telas existentes ganham os rótulos dos valores novos de enum, e os roteiros e o `LEIA-ME` passam a avisar que a data operacional avança sozinha. Ao fim, o `smokeTest` passa contra o servidor novo, e o M3 pode começar.

**Por que agora:** a regra 3 de `docs/roadmaps/README.md` manda sincronizar antes do M3. O servidor novo traz as etapas do fechamento do dia, que desbloqueiam a M6 E08, e os rótulos da FNRH na ficha da M2 E07.

**Dependências:** E02. Pela regra 7 do README, a E02, aguardando o Windows, conta como concluída.

**Contexto (análise de 2026-11-15, `claude --agent arquiteto`):**

- **Pré-voo de 2026-11-15:** aditivo (código 11). O pin `57eb5fac5b8a` está 131 commits atrás da `main` (`git rev-list --count`), e não há `ERR` em `/api/v1`. O oasdiff dá 3 `warning` `response-body-wrapped-in-one-of-original-preserved`, um em cada operação da linha seguinte.
- **Contrato**, pelo diff de `git show <commit>:api/openapi.yaml` entre os dois commits:
  - 335 operações nos dois. Nenhuma operação entrou ou saiu.
  - Um schema novo, `GuestWriteSummaryResponse` `{id, restricted}`.
  - A resposta `200` de `restrictGuest`, `liftGuestRestriction` e `mergeGuests` passou a ser `oneOf: [GuestResponse, GuestWriteSummaryResponse]`, sem discriminador. É o primeiro `oneOf` do contrato. A regra é do servidor (ARCHITECTURE §7 dele, M6 E17), e o tratamento no front está no [ADR 0010](../adr/0010-resposta-que-varia-com-a-permissao.md).
  - Valores novos de `x-extensible-enum`:
    - `ReservationHistoryResponse.kind`: `NO_SHOW`;
    - `RoomAssignmentResponse.releaseReason`: `RESERVATION_NO_SHOW`;
    - `FnrhSubmissionResponse.operation`: `NO_SHOW`;
    - `FnrhSubmissionResponse.lastFailure`: `REMOTE_NO_SHOW`.
  - Mudaram só descrições:
    - a ficha de registro mostra o rótulo do catálogo de domínios da FNRH no motivo da viagem e no meio de transporte (M6 E15 do servidor);
    - `GuestResponse.genderDescription`.
  - Nenhum código de erro novo apareceu no diff.
- **Servidor**, de `57eb5fac5b8a` a `5e06f16d51ff`:
  - entraram as M6 E11, E14, E15, E16 e E17 dele;
  - a E11 traz as 8 etapas do fechamento do dia: `no-show`, `pending-departures`, `room-charges`, `block-release`, `provisional-expiry`, `card-pre-authorizations` (`NOT_APPLICABLE`), `occupied-rooms-dirty` e `advance-business-date`;
  - a E18 dele (cursor, rollback, datas estritas) **não** está neste pin.
- **`docker/` do servidor:** `git diff 57eb5fac5b8a 5e06f16d51ff -- docker/` vazio. O `application.yaml` só ganhou `zeny.endofday.trigger.wait`, com padrão (`PT5S`). Não há variável de ambiente nova.
- **Fechamento automático:**
  - O `EndOfDayTriggerJob` roda a cada minuto.
  - Num banco novo, a data operacional é a de hoje, no fuso do hotel (`BusinessDay.start`).
  - O horário padrão do fechamento (`endOfDayTime`) é 03:00. Antes do meio-dia, o fechamento vence no dia seguinte (`EndOfDaySchedule.dueAt`). O gatilho só age até 24 h depois do vencimento.
  - Por isso, um ambiente que fica no ar até as 03:00 do dia seguinte ao da criação é fechado sozinho:
    - as chegadas confirmadas sem check-in viram `NO_SHOW`, com a multa da política;
    - as diárias são lançadas;
    - as saídas pendentes viram pendências;
    - a data avança.
  - A regra 5 do README foi revista nesta análise.
- **Pedidos ao servidor:** PF-01 e PF-02 continuam abertos. Nenhuma captura do brain e nenhum documento do servidor (`main` e branches de roadmap) cita "atende PF-NN".

**Escopo:**

- **Pin e contrato:** `api/server-pin.properties` e `api/openapi.yaml` em `5e06f16d51ff`, pelo mecanismo da E01.
- **SDK:** regenerar e compilar o contrato inteiro (ADR 0007, item 1). O teste de cobertura continua amarrando as 335 operações. Um teste de caracterização no `sdk` fixa o tipo gerado para a resposta de `restrictGuest`, `liftGuestRestriction` e `mergeGuests`. Ele prova que os dois ramos chegam íntegros pelo cliente gerado: um `GuestResponse` completo e um resumo `{id, restricted}`. O `core` não muda por causa do `oneOf`: a fachada é da M5 E02 (ADR 0010).
- **Rótulos nas telas existentes:** `NO_SHOW` no histórico da reserva e `RESERVATION_NO_SHOW` na alocação solta, no detalhe da reserva da M2 E01, com texto pt-BR próprio em vez de "Outro (VALOR)". Os dois valores da FNRH ficam para a tela dela (M7 E10).
- **Conserto:** o que quebrar em `core`, `app`, `demo-seed` e nos testes. Nada de funcionalidade nova.
- **Revisão de `tools/server-env/`:** confirmar, arquivo por arquivo, que o override, os scripts e o `.env.example` continuam valendo com `docker/` igual, e registrar o resultado no handoff.
- **Fechamento automático na demo:**
  - o fluxo 3 do `LEIA-ME` ("Parar e recriar a demo") e o início de `docs/demo/roteiro-m1.md` e `docs/demo/roteiro-m2.md` avisam que a recriação vale para o dia em que é feita e que o servidor fecha o dia sozinho às 03:00 do dia seguinte. Esse aviso segue a regra 5 revista;
  - no passo da ficha do `roteiro-m2.md`, o "(código FNRH)" passa a ser a exceção (código fora do catálogo), não o esperado.
- **Ambiente e pacote:** subir `zeny-front` em `5e06f16d51ff` do zero (`down.sh -v` antes) e regenerar `build/demo-package/`.
- **Verificação:** o `smokeTest` contra o servidor novo.
- **Pedidos:** `docs/pedidos-servidor.md` sem mudança de estado.

**Fora de escopo:**

- telas de restrição e mesclagem, com a fachada do `oneOf` (M5 E02, ADR 0010);
- a tela do fechamento do dia (M6 E08, desbloqueada por esta rodada);
- a fila de envio à FNRH e os rótulos dela (M7 E10);
- mudar o `endOfDayTime` no `demo-seed`. A análise manteve o padrão de 03:00 (ver a regra 5);
- disparar um fechamento manual (`POST /api/v1/end-of-day/runs`) no ambiente da etapa;
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [x] `api/server-pin.properties` tem `commit=5e06f16d51ff9913f0da09df8f62639996cd6c52`, e `sha256sum api/openapi.yaml` é igual a `contract_sha256` e ao hash de `git -C <servidor> show 5e06f16d51ff:api/openapi.yaml`. *(Os três: `6c0512fdd91e805b6a67664b6881080707eaea820b3425ae92884250daeebdc9`; `cmp` idênticos.)*
- [x] `tools/server-drift.sh` sai com "igual" (código 0) logo após a troca, se a `main` do servidor ainda estiver em `5e06f16d51ff`. Se ela tiver andado, a saída vai para o handoff e o pin fica em `5e06f16d51ff`. *(`igual (código 0)`, base e alvo `5e06f16d51ff`.)*
- [x] O SDK compila as 335 operações, e o teste de cobertura do SDK amarra os 335 `operationId` a métodos gerados. *(`SdkAttackTest.everyOperationInTheContractHasAGeneratedMethod`, 335.)*
- [x] Um teste do `sdk` caracteriza o tipo de resposta gerado para `restrictGuest`, `liftGuestRestriction` e `mergeGuests`, e os dois corpos (completo e resumo) passam pelo cliente gerado sem perda. O tipo encontrado fica registrado no handoff e no ADR 0010, se divergir de `JsonElement`. *(`HttpResponseTyped<JsonElement>`, como o ADR 0010 previa; o ADR não muda. `SdkOneOfTest` e `SdkOneOfAttackTest`.)*
- [x] No detalhe da reserva, `NO_SHOW` (histórico) e `RESERVATION_NO_SHOW` (alocação) têm rótulo pt-BR próprio, e um teste prova que nenhum dos dois cai em "Outro (…)". *("Não compareceu" nos dois; `ReservationDetailNoShowLabelTest`.)*
- [x] `./gradlew build` e `bash tests/run.sh` verdes, e `./gradlew ktlintCheck detekt` verde. *(Em `fdfbc89`: 3884 testes, 0 falhas, 34 pulados; 48 arquivos, 0 falhas; lint verde.)*
- [x] `zeny-front` sobe do zero em `5e06f16d51ff` (notebook ou Windows) com readiness `UP`, e o `smokeTest` passa contra ele. *(No notebook: `down.sh -v`, `up.sh`, `{"status":"UP"}` com `zeny-hotel-manager:5e06f16d51ff`; `smokeTest` 1/1.)*
- [x] O fluxo 3 do `LEIA-ME` e o início dos dois roteiros avisam do fechamento automático às 03:00, e o passo da ficha do `roteiro-m2.md` trata "(código FNRH)" como exceção. *(`tests/test_fechamento_automatico.sh` e o de ataque.)*
- [x] A revisão de `tools/server-env/` está no handoff, arquivo por arquivo, com o resultado e o motivo.
- [x] O usuário executou o `roteiro-m2.md` no Windows com o pacote regenerado e aprovou. Pela regra 7 do README, essa validação é acumulada para o gate do M3. *(aprovado pelo usuário em 2026-11-17 ("A demo que rodei no windows deu certo"), na execução única do `roteiro-m3.md` com o pacote mais recente (o de `a800b25`, entrada 4 da lista "Validações acumuladas no Windows"); o roteiro do M3 acumula o do M2.)*
- [x] O repositório do servidor fica igual antes e depois (`status --porcelain` e `worktree list`). *(`status --porcelain` vazio antes e depois; o `worktree list` mudou só pelo orquestrador do servidor, ver o handoff.)*

**Validação obrigatória:**

- `tools/server-drift.sh` → "igual" (ou o registro da defasagem nova).
- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=…` contra `zeny-front` em `5e06f16d51ff` → verde.
- Roteiro do M2 executado pelo usuário no Windows (acumulado, regra 7).

**Revisão humana:** sim. Troca o servidor da build de demo, e só o usuário executa o roteiro acumulado. Pela regra 7, a parada no Windows não segura o lote: a etapa fica "Aguardando o Windows" e entra na lista acumulada.

**Notas para o plano:**

- É a primeira vez que o ogen vê um `oneOf`. Segundo a ARCHITECTURE §7 do servidor, ele gera `JsonElement`, mas o front ainda não provou isso. Se a geração ou a compilação falhar por causa do `oneOf`, pare e relate: trocar de gerador, excluir operação ou escrever código à mão no `sdk` é decisão de arquitetura (ADR 0007, critério 1).
- Ninguém no `core` nem no `demo-seed` chama hoje as três operações. A troca do tipo de resposta não deve quebrar a compilação. Se quebrar, o conserto mínimo vale, e a fachada tipada fica com a M5 E02.
- O catálogo de erros do `core` não deve mudar, porque o diff não trouxe código novo. Se o teste que conta os códigos do contrato mudar, registre no handoff.
- **Recrie do zero.** O `zeny-front` do notebook está em `57eb5fac5b8a`, com dados de 2026-11-13. Reaproveitar os volumes deixaria a data operacional antiga: o gatilho não age depois da janela de 24 h e só avisa `END_OF_DAY_PENDING`. Por isso, `down.sh -v` antes do `up.sh`.
- Não dispare o fechamento manual nesta etapa. Ele avança a data e desalinha o seed do roteiro. Quem exercita o fechamento é a M6 E08.
- A redação dos rótulos novos segue a dos existentes em `ReceptionText` (por exemplo, a situação `NO_SHOW` já é "Não compareceu").
- Um Gradle por vez no notebook: o orquestrador do servidor está ativo (`roadmap/m5-recepcao-fnrh` e `roadmap/m6-operacao-fechamento`), e o gate dele já foi morto por falta de memória com o Gradle do front rodando junto.
- Na lista "Validações acumuladas no Windows" do README, esta etapa entra com a mesma execução do `roteiro-m2.md` das entradas 1 e 2, com o pacote desta etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O ogen gera para o `oneOf` algo diferente do `JsonElement` anunciado. O teste de caracterização registra o tipo real, e o ADR 0010 ajusta o passo 1 da decisão.
- A `main` do servidor anda de novo durante a etapa (a E18 dele está em curso). O pin fica em `5e06f16d51ff`, que foi o analisado, e a próxima rodada trata o resto.
- O ambiente da demo atravessa as 03:00 sem recriação, e o roteiro encontra no-shows e a data avançada. O aviso nos roteiros e no `LEIA-ME` cobre isso.

**Evidências e handoff:**

- **Estado (2026-11-17):** `#concluida`. A validação no Windows foi aprovado pelo usuário em 2026-11-17 ("A demo que rodei no windows deu certo"), na execução única do `roteiro-m3.md` com o pacote mais recente (o de `a800b25`, entrada 4 da lista "Validações acumuladas no Windows"). Fechada pelo `claude --agent orquestrador` do lote que fechou o M3.
- **Estado anterior (2026-11-16):** `#em-andamento`, **aguardando o Windows**. A implementação foi revisada e integrada na `main`, a verificação da etapa foi feita no notebook e o pacote foi regenerado. Falta só o usuário executar o `roteiro-m2.md` no Windows com o pacote novo e aprovar; pela regra 7 do [README](README.md), a etapa entrou na lista "Validações acumuladas no Windows" (item 3), conta como concluída para dependências, e o M3 pode começar. Não retomar esta etapa antes da aprovação do usuário.
- **Pré-voo (início do lote, 2026-11-15):** aditivo (código 11), pin `57eb5fac5b8a` × `main` `5e06f16d51ff`, 3 `warning` de `oneOf`, 0 `error`.
- **Plano:** [`docs/superpowers/plans/2026-11-15-m0-sincronizacao-e03.md`](../superpowers/plans/2026-11-15-m0-sincronizacao-e03.md), 3 tasks. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueado na rodada 0 (5 Importantes: o README do pin fora da Task 1, caminho para tipo diferente de `JsonElement`, segredos no `compose config`, memória e caminho de falha do ambiente, símbolo do teste de cobertura) e aprovado com notas na rodada 1.
- **Commits** na branch `roadmap/m0-sincronizacao` (cada um com o trailer `Soul:`):
  - documentação: `fa91d53` (início), `a1d8602`, `29089d6`, `4768396` (plano e revisão);
  - Task 1, pin, contrato e caracterização do `oneOf`: `4768396..f014c3b` (`f262c4e` desenvolvedor, `f014c3b` testador);
  - Task 2, rótulos do no-show: `f014c3b..268d36e`;
  - Task 3, aviso do fechamento automático: `268d36e..fd183fe`;
  - testador de etapa: `9a9077c`, `fdfbc89` (correção do `detektTest`); este handoff.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, "Ready to merge: sim" quanto ao código, 0 Críticos e 0 Importantes. Três Menores estacionados (abaixo). Sem onda de correção.
  - Scanner `osv-scanner 2.7.0 scan source -r --no-ignore .`: 6 lockfiles (131 a 361 pacotes), "No issues found". Nenhuma dependência, lockfile ou script de build mudou.
  - Verificação mecânica `check_test_integrity.py --base ebfd468`: "OK: nenhum apontamento" (também por task).
  - Gate em `fdfbc89`: `./gradlew build` BUILD SUCCESSFUL (3884 testes, 0 falhas, 34 pulados, as verificações ao vivo); `bash tests/run.sh` 48 arquivos, 0 falhas; `ktlintCheck detekt` verde. Um gate anterior, em `9a9077c`, caiu no `:app:detektTest` (`RedundantSuspendModifier` num teste do testador), corrigido em `fdfbc89`.
- **Critérios verificados:**
  - **Pin:** `commit=5e06f16d51ff9913f0da09df8f62639996cd6c52`; sha256 `6c0512fdd91e805b6a67664b6881080707eaea820b3425ae92884250daeebdc9` na cópia, no pin e no `git show` do servidor; `cmp` idênticos; 335 `operationId`; `README.md` cita o pin novo.
  - **Pré-voo depois da troca:** `igual (código 0)`.
  - **SDK e `oneOf`:** o ogen gerou e compilou o contrato inteiro sem código à mão. As três operações devolvem `HttpResponseTyped<JsonElement>` (`GuestsApi.kt` gerado), e o modelo `GuestWriteSummaryResponse(id: Uuid, restricted: Boolean)` existe. `SdkOneOfTest` (7) prova os dois ramos íntegros nas três operações, com a árvore JSON inteira, o `ETag` e a decodificação pelo serializer gerado; a declaração explícita do tipo não compila se ele mudar (provado). `SdkOneOfAttackTest` (12) cobre `If-Match`, método e caminho, `ETag` ausente, precisão e unicode, e corpos fora do contrato. O ADR 0010 não muda.
  - **Conserto:** nada quebrou em `core`, `app` ou `demo-seed`; o catálogo de erros continua com 377 códigos.
  - **Rótulos:** `ReceptionText` ganhou `NO_SHOW` → "Não compareceu" (histórico) e `RESERVATION_NO_SHOW` → "Não compareceu" (motivo de liberação), o mesmo texto da situação `NO_SHOW`. `ReservationDetailNoShowLabelTest` passa pelo estado do detalhe: "Não compareceu" no histórico, "Solta · Não compareceu" na alocação, nenhum "Outro (".
  - **Avisos:** o mesmo parágrafo no fluxo 3 do `LEIA-ME` (logo depois do `down -v`/`up -d`) e na seção 0 dos dois roteiros (antes da folha de senhas); o passo 13 do `roteiro-m2.md` trata "(código FNRH)" como exceção. Testes estáticos com mutação, unicidade, posição e chegada ao pacote.
  - **Ambiente no notebook:** `down.sh -v`, `up.sh` (build da imagem `zeny-hotel-manager:5e06f16d51ff`), readiness `{"status":"UP"}`, `smokeTest -PserverUrl=http://127.0.0.1:8088` 1/1, com os segredos de `.server/seed-secrets.env` (a senha do administrador conferida com a inicial do `.env` antes, sem imprimir valores).
  - **Pacote** (`build/demo-package/` do checkout principal, 503 MB com `images/zeny-server-images.tar`): `VERSAO.txt` com `front_commit=fdfbc89…`, `front_dirty=false`, `server_commit=5e06f16d51ff…`, `zeny-desktop.jar` sha256 `844cf108…` e `demo-seed.jar` `a8b4a512…`; nenhum `.env`; o aviso aparece uma vez no `LEIA-ME.md` e nos dois roteiros do pacote.
  - **Revisão de `tools/server-env/`.** No servidor, `git diff 57eb5fac5b8a 5e06f16d51ff -- docker/` é vazio; o `application.yaml` só ganhou `zeny.endofday.trigger.wait` (`PT5S`, com padrão); o wrapper do Gradle não mudou; os dois `.env.example` têm as mesmas 21 chaves. A configuração efetiva saiu só por `config --services`, `config --images` e `config --format json` filtrado em `name` e `services.proxy.ports`.

    | Arquivo | Resultado | Motivo |
    |---|---|---|
    | `compose.override.yaml` | sem mudança | o compose do servidor não mudou; `name` = `zeny-front`, `proxy` em `127.0.0.1:8088->80` |
    | `up.sh` | sem mudança | subiu do zero e construiu `zeny-hotel-manager:5e06f16d51ff`; serviços db, storage, storage-init, api, proxy |
    | `down.sh` | sem mudança | o `down -v` atingiu só o projeto `zeny-front` |
    | `package.sh` | sem mudança | gerou o pacote com o pin novo; o aviso chega ao `LEIA-ME` e aos roteiros do pacote (teste de ataque) |
    | `save-images.sh` | sem mudança | `config --images` = minio, caddy, `zeny-hotel-manager:5e06f16d51ff`, postgres; gravou o `.tar` |
    | `gen-env.sh` | sem mudança | as chaves do `.env.example` do servidor não mudaram |
    | `lib.sh` | sem mudança | `server_tag` resolve `5e06f16d51ff`; `ensure_server_tree` extraiu a árvore nova e conferiu o sha256 |
    | `.env.example` | sem mudança | as mesmas 21 chaves do servidor |
    | `LEIA-ME.md` | **mudou** | o aviso do fechamento automático no fluxo 3 (Task 3) |

  - **Servidor só leitura:** `status --porcelain` vazio antes e depois. O `worktree list` tem os mesmos caminhos e branches do início; só o `roadmap/m6-operacao-fechamento` avançou (`a295c85` → `ba79642`), pelo orquestrador do servidor. Nada foi criado por esta sessão.
  - **Pedidos:** `docs/pedidos-servidor.md` sem mudança; PF-01 e PF-02 continuam abertos.
  - **Pendente (usuário, Windows, regra 7):** o `roteiro-m2.md` com o pacote novo.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **R4, sem memória o M3 não começa:** se o notebook não tivesse memória para o ambiente, a E03 não contaria como concluída para o M3, porque a spec põe o `smokeTest` como condição para o M3 começar e a regra 7 só cobre o que o usuário executa no Windows. Não foi acionada (10,8 GiB livres, `smokeTest` verde). Custo se errado: o M3 esperaria memória livre no notebook.
  2. **R6, Menores estacionados:** os três Menores da revisão final ficaram sem correção (abaixo). Custo se errado: um teste de caracterização aceita qualquer exceção, e duas fixtures mudam juntas.
- **Notas para a próxima etapa:**
  - **M3 E01:** a base desta etapa ainda não foi validada no Windows (regra 7, item 3 da lista).
  - **M5 E02 (fachada do `oneOf`):** o `sdk` entrega corpo array, `null` ou primitivo sem erro, e a fachada precisa tratá-los como `IncompatibleResponse`; um completo que traga `restricted` decodifica também como resumo, então a escolha é pelo `fullName` (ADR 0010, passo 2), nunca pela ordem; o `ETag` pode faltar; o `JsonElement` do ramo completo traz dados pessoais e nunca vai a log (design §6.2). Ver `SdkOneOfAttackTest`.
  - **Menores estacionados:** `emptyBodyFailsToDecodeInsteadOfBecomingAnObject` (`SdkOneOfAttackTest`) só confere que houve falha, não o tipo; as fixtures de reserva estão copiadas em `ReservationDetailNoShowLabelTest` e `ReservationDetailNoShowAtaqueTest`; o `./gradlew ktlintCheck detekt` não roda o `detektTest`, que só o `build` pega (vale pedir `build` antes do commit nos briefs).
  - **Ambiente local:** `zeny-front` no ar em `5e06f16d51ff`, recriado em 2026-11-16 às 02:20 UTC e semeado pelo `smokeTest`. Pela regra 5, ele é fechado sozinho às 03:00 (hora do hotel) do dia seguinte; recrie antes de usá-lo num roteiro. `.server/5e06f16d51ff…/` criado; a imagem `zeny-hotel-manager:57eb5fac5b8a` continua no Docker. As ondas paralelas não foram usadas (R1: um Gradle por vez).

---

## E04 — Sincronizar com o servidor em `8c563cda0575` (rodada 4) — #em-andamento

**Objetivo:** o front passa a apontar para a `main` do servidor em `8c563cda0575dab697c89f2caba5a1dd9a12782e`. O pin e a cópia do contrato são trocados, e o SDK é regenerado com as 376 operações. O `core` e o `demo-seed` voltam a compilar enviando explícitos os campos que deixaram de ser obrigatórios ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). O catálogo de erros cobre os códigos novos. A regressão ao vivo prova que a entrada estrita do servidor novo aceita tudo o que o front já envia. Ao fim, o `smokeTest` e as verificações ao vivo passam contra o servidor novo, e o M5 pode começar.

**Por que agora:** a regra 3 de `docs/roadmaps/README.md` manda sincronizar antes do M5. Três coisas do servidor novo pesam no M5:
- a regra de `required` da M6 E20 dele, que muda os tipos do SDK que o perfil do hóspede (M5 E01) escreve;
- a entrada estrita, que vale para toda escrita;
- o gate do M5 (E05), que vai validar no Windows também o M4 (regra 7) e precisa rodar no servidor que o M6 e o M7 vão usar.

**Dependências:** E03.

**Contexto (análise de 2026-11-20, `claude --agent arquiteto`):**

- **Pré-voo:** aditivo (código 11) em 2026-11-19, registrado pelo terceiro lote do M4. O pin `5e06f16d51ff` está 174 commits atrás da `main` (`git rev-list --count`). A análise não rodou o pré-voo de novo. O diff estrutural abaixo confirma a classificação: nenhuma operação saiu, e nenhuma existente mudou.
- **Servidor**, de `5e06f16d51ff` a `8c563cda0575` (merges `46dabea` e `9dd7012` da M6 dele):
  - **Etapas transversais:**
    - **E18:** faixa do cursor, rollback em toda exceção, datas e instantes estritos no JSON e log dos jobs;
    - **E20:** entrada estrita no corpo, na query e no caminho, e `required` gerado do DTO;
    - **E21:** `409 CONCURRENT_UPDATE` e `lock_timeout` de 10 s.
  - **Governança** (módulo `housekeeping`):
    - **E01:** tipos de limpeza, créditos e faxinas programadas;
    - **E02:** geração das tarefas;
    - **E03:** distribuição sugerida e publicação;
    - **E04:** máquina de estados e ações online;
    - **E19:** comandos offline e conflito;
    - **E05:** inspeção e liberação da UH;
    - **E06:** achados e perdidos, e danos.
  - **Fora deste pin:** a E07, E08, E09, E13, E22 e E12 da M6 dele (ordens de serviço, OOO pela manutenção, relatórios, snapshot do fechamento, hora prevista de chegada e o gate dele). Algumas já têm captura na Inbox do brain, mas estão só na branch `roadmap/m6-operacao-fechamento` do servidor, à frente da `main`. Ficam para a próxima rodada.
- **Contrato**, pelo diff estrutural de `git show <commit>:api/openapi.yaml` entre os dois commits:
  - **Operações:** de 335 para 376. As 41 novas estão todas na tag nova `housekeeping`. Nenhuma saiu. Nenhuma existente mudou em parâmetros, corpo, respostas ou segurança, nem só na descrição.
  - **Primeiro `PATCH` do contrato:** `adjustAssignmentPlan`, `PATCH /api/v1/assignment-plans/{date}`.
  - **Schemas:** 40 novos e nenhum removido.
  - **`required`:** 26 schemas de requisição perderam 34 campos do `required`, e nenhum campo entrou. A regra é da M6 E20 do servidor: campo com valor padrão no DTO deixa de ser obrigatório. A lista e o tratamento estão no ADR 0014. Os que o front constrói hoje: `CheckInGuestRequest`, `CreateGuestRequest`, `GuestProfileRequest`, `PostingRequest`, `ReceivePaymentRequest`, `ReservationCancelRequest`, `ReservationDocumentSearchRequest`, `ReservationRequest` e `WalkInRequest`, no `core`; e `CreateGuestRequest`, `GuestProfileRequest`, `PostingRequest`, `RatePlanCreateRequest`, `RatePriceUpdateRequest`, `ReservationRequest`, `RoomRequest` e `RoomTypeRequest`, no `demo-seed`.
  - **Respostas que variam com a permissão:** nenhum `oneOf` novo (os 3 são os do ADR 0010) e nenhum discriminador.
  - **Enums:** valores novos só nos schemas novos (`x-extensible-enum` de 104 para 120 ocorrências, `enum` de 181 para 187). Nenhum enum existente mudou.
  - **Códigos de erro novos:**
    - `CONCURRENT_UPDATE`, nos comuns de `Problem.code`;
    - 48 da governança, nas descrições das operações novas (`ASSIGNMENT_*`, `CLEANING_TYPE_*`, `HOUSEKEEPING_*`, `SCHEDULED_CLEANING_*`).

    Nenhum saiu. A contagem é desta análise. Quem dá o número exato é o `ContractErrorCodes` do `core`.
  - **Esquemas de segurança:** iguais (`bearerAuth`, `printAgentToken`).
- **Comportamento novo, sem mudança no contrato** (avisos do servidor ao front nas capturas da E18, E20, E21, E04 e E06 dele e no fim do lote E20–E06):
  - **Formatos:**
    - `""` ou texto em branco em UUID, inteiro ou booleano dá `400 INVALID_FORMAT`;
    - número fracionário num inteiro dá `400`;
    - primitivo ausente ou `null` dá `REQUIRED`;
    - data e instante só valem como texto ISO, no corpo, na query e no caminho; fora do `StorableRange`, dão `400`;
    - `LocalTime` só vale como `HH:mm` ou `HH:mm:ss`.

    "Sem valor" é omitir o campo ou mandar `null`.
  - **`409 CONCURRENT_UPDATE`** (deadlock ou espera de trava acima de 10 s): o servidor desfaz a transação e libera a `Idempotency-Key`, então a operação pode ser repetida.
  - **Tarefas de governança geradas sozinhas:**
    - o check-out e a troca de UH geram a tarefa de saída;
    - a virada da data operacional (`BusinessDateAdvanced`, inclusive a do fechamento automático das 03:00) gera as tarefas do dia;
    - a conclusão e a inspeção mudam o status de governança da UH;
    - a UH que fica pronta gera o aviso `notifications.room-released` a quem tem `housekeeping.tasks.read`.
  - **Tempo real e avisos:** o SSE ganhou o tópico `housekeeping`, e os tipos de notificação `housekeeping.task-conflict` e `housekeeping.lost-found-expired` são novos.
  - **Carga inicial:** a migração cria os seis tipos de limpeza da SPEC (a abertura de cama desativada).
- **`docker/` do servidor:** `git diff 5e06f16d51ff 8c563cda0575 -- docker/` vazio. O `application.yaml` ganhou o `lock_timeout` da sessão do banco (`options`) e `zeny.housekeeping.*`, os dois com valor no próprio arquivo. Não há variável de ambiente nova.
- **Pedidos ao servidor:** de PF-01 a PF-06, todos continuam abertos.
  - Nenhuma captura do brain (Inbox, arquivo e notas) cita "atende PF-NN".
  - Nenhum commit do intervalo cita um `PF-NN`.
  - Nenhuma operação existente mudou, então nenhum pedido foi atendido sem citação.
- **Uso pelo front:**
  - **M5:** as operações de `guests`, `companies` e `files`, sem operação nova. Mudam a regra do `required` e a entrada estrita.
  - **M6:** 29 das 41 novas, nas etapas novas E09, E10 e E11 (tarefas, plano do dia, execução, inspeção, achados e danos), e o tópico `housekeeping`.
  - **M7:** as outras 12, na etapa nova E13 (tipos de limpeza e faxinas programadas).

  A Camareira não lê tarefas online, e o desktop não tem sync. As tarefas no desktop são da Governanta, do Gerente e da Recepção ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md)).

**Escopo:**

- **Pin e contrato:** `api/server-pin.properties` e `api/openapi.yaml` em `8c563cda0575`, pelo mecanismo da E01.
- **SDK:** regenerar e compilar o contrato inteiro (ADR 0007, item 1), com a classe nova da tag `housekeeping`. O teste de cobertura passa a amarrar as 376 operações.
- **Conserto pelo ADR 0014:** o `core` e o `demo-seed` voltam a compilar. Cada campo afetado vai em `Option.Some`, com o mesmo valor de hoje, e o JSON enviado pelas escritas existentes não muda. Fica fora: mudar o que a tela envia e acrescentar campo.
- **Catálogo de erros:**
  - mensagens pt-BR para os códigos novos;
  - para `CONCURRENT_UPDATE`, uma mensagem que diga que outra operação mexeu no mesmo registro ao mesmo tempo e que dá para tentar de novo.

  A classificação da regra única do resultado desconhecido (`classifyWriteFailure`, M4 E01) fica `DEFINITIVE` para esse código, porque o servidor confirma que nada foi feito. Não há repetição automática (ruling da análise).
- **Entrada estrita:** a regressão ao vivo (abaixo) é a prova. Se uma escrita do front for recusada pela regra nova, a fachada que manda o valor fora da regra é corrigida nesta etapa, com teste. Fica fora: funcionalidade nova.
- **Revisão de `tools/server-env/`:** confirmar, arquivo por arquivo, que o override, os scripts e o `.env.example` continuam valendo com `docker/` igual, e registrar o resultado no handoff.
- **Ambiente e pacote:** subir `zeny-front` em `8c563cda0575` do zero (`down.sh -v` antes) e regenerar `build/demo-package/`.
- **Verificação:**
  - o `smokeTest` contra o servidor novo;
  - todas as verificações ao vivo existentes (`Live*Check` do `app`, do M1 ao M4), contra o `zeny-front` recriado e semeado.
- **Pedidos:** `docs/pedidos-servidor.md` sem mudança de estado.

**Fora de escopo:**

- telas e fachadas da governança (M6 E09 a E11 e M7 E13) e o tópico `housekeeping` no cliente de tempo real (M6 E09);
- rótulos dos tipos de notificação novos (M6 E05);
- pedir ao servidor que separe os DTOs compartilhados entre criação e alteração; o ADR 0014 cobre o risco no front;
- disparar um fechamento manual no ambiente da etapa;
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [x] `api/server-pin.properties` tem `commit=8c563cda0575dab697c89f2caba5a1dd9a12782e`. O `sha256sum api/openapi.yaml` é igual ao `contract_sha256` e ao hash de `git -C <servidor> show 8c563cda0575:api/openapi.yaml`. A análise mediu `cb90e8633777cab189c061ddd9f799e9ffb08a5f10e77d4bc8a09617ab30e1a5`.
- [x] `tools/server-drift.sh` sai com "igual" (código 0) logo após a troca, se a `main` do servidor ainda estiver em `8c563cda0575`. Se ela tiver andado, a saída vai para o handoff, e o pin fica em `8c563cda0575`.
- [x] O SDK compila as 376 operações, inclusive o primeiro `PATCH`, e o teste de cobertura do SDK amarra os 376 `operationId` a métodos gerados.
- [x] Um teste das fachadas do `core` que constroem os schemas afetados (criar hóspede, check-in, walk-in, busca por documento, nova reserva, cancelamento, lançamento e pagamento) prova que o corpo enviado traz cada campo afetado, com o valor de antes da troca. Nenhum desses campos sai como `Option.Undefined` no `core` nem no `demo-seed`.
- [x] O teste do catálogo de erros cobre todos os códigos do contrato novo. `CONCURRENT_UPDATE` tem mensagem pt-BR, e um teste prova que `classifyWriteFailure` o trata como `DEFINITIVE`.
- [x] `./gradlew build` e `bash tests/run.sh` verdes, e `./gradlew ktlintCheck detekt` verde.
- [x] `zeny-front` sobe do zero em `8c563cda0575` (notebook ou Windows) com readiness `UP`, e o `smokeTest` passa contra ele.
- [x] Todas as verificações ao vivo existentes passam contra o `zeny-front` recriado e semeado. O handoff lista cada uma, com o resultado e o que foi corrigido, se algo foi.
- [x] A revisão de `tools/server-env/` está no handoff, arquivo por arquivo, com o resultado e o motivo.
- [ ] O usuário executou o roteiro acumulado no Windows com o pacote desta etapa, ou um mais recente, e aprovou. Pela regra 7 do README, essa validação fica para o gate do M5 (M5 E05), junto com a da M4 E05.
- [x] O repositório do servidor fica igual antes e depois (`status --porcelain` e `worktree list`).

**Validação obrigatória:**

- `tools/server-drift.sh` → "igual" (ou o registro da defasagem nova).
- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=…` contra `zeny-front` em `8c563cda0575` → verde.
- As verificações ao vivo `Live*Check` contra o mesmo ambiente → verdes.
- Roteiro acumulado executado pelo usuário no Windows (regra 7, no gate do M5).

**Revisão humana:** sim. A etapa troca o servidor da build de demo, e só o usuário executa o roteiro acumulado. Pela regra 7, a parada no Windows não segura o lote: a etapa fica "Aguardando o Windows" e entra na lista acumulada, para ser executada no gate do M5.

**Notas para o plano:**

- **Primeiro `PATCH`:** o ogen nunca gerou um `PATCH` deste contrato (`adjustAssignmentPlan`). Se a geração ou a compilação falhar por causa dele, ou de qualquer outra operação nova, pare e relate. Trocar de gerador, excluir operação ou escrever código à mão no `sdk` é decisão de arquitetura (ADR 0007, critério 1).
- **Teste de cobertura do SDK:** o `SdkAttackTest.everyOperationInTheContractHasAGeneratedMethod` lista as classes `<Tag>Api` à mão. A classe da tag `housekeeping` entra na lista, e o total passa a 376.
- **Onde a compilação quebra:** são os pontos listados em "Contexto", no `core` (`GuestsFacade`, `ReservationsFacade`, `BookingsFacade`, `FoliosFacade`, `PaymentsFacade`) e no `demo-seed` (`SdkBookingGateway`, `SdkConfigGateway`, `SdkPendingGateway`, `SdkFolioGateway`). Também quebram os testes que constroem esses schemas, como o `SdkOneOfTest`, que constrói `MergeGuestRequest` com `takeFromMerged`. Pela regra do `C-M6`, os testes endurecidos pelo testador são mexidos pelo testador.
- **Catálogo de erros:** o `ErrorCatalogTest` amarra hoje 377 códigos. O número novo sai do `ContractErrorCodes`, e uma mudança na contagem vai para o handoff, com a lista dos códigos novos. A redação das mensagens da governança é revista nas etapas que as exibem (M6 E09 a E11 e M7 E13).
- **`CONCURRENT_UPDATE` como `DEFINITIVE` (ruling da análise):** o servidor desfez a transação e liberou a chave. Uma nova tentativa do usuário é uma nova intenção, com chave nova, e o servidor a executa normalmente. Uma repetição automática no `core` esconderia até 10 s de espera a mais e mudaria a regra única do M4 E01, sem ganho para a tela.
- **Verificações ao vivo:** use os comandos e as variáveis registrados nos handoffs do M1 ao M4, com os segredos de `.server/seed-secrets.env` (handoff da M4 E05), sem imprimir valores. Recrie e semeie antes. Uma verificação que altera estado pode exigir uma nova recriação antes da seguinte: siga o que o handoff dela diz.
- **Recrie do zero.** O `zeny-front` do notebook está em `5e06f16d51ff`. Os volumes antigos não servem: a data operacional ficaria velha, e a imagem é outra. Por isso, `down.sh -v` antes do `up.sh`. Não dispare o fechamento manual. Ele avança a data e, desde este pin, gera também as tarefas de governança do dia.
- **Papéis do seed:** confira se o seed monta os papéis pelos modelos do servidor ou por lista própria de permissões. Pelos modelos, o Gerente e a Recepção passam a ter as permissões `housekeeping.*` (ver o ADR 0015), sem efeito nas telas atuais. Registre o que encontrar no handoff, para a M6 E09.
- **Um Gradle por vez no notebook:** o orquestrador do servidor está ativo (worktree `roadmap/m6-operacao-fechamento`).
- **Lista do README:** na lista "Validações acumuladas no Windows", esta etapa entra como item 6, com a mesma execução da entrada 5 (o `roteiro-m5.md`, no gate do M5).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O ogen não gera o `PATCH` ou um schema novo.** Pare e relate (nota acima). O pin não muda sem o SDK compilando.
- **Uma verificação ao vivo é recusada pela entrada estrita.** É o que a etapa procura. Corrija a fachada que manda o valor fora da regra, com teste, e registre no handoff.
- **A `main` do servidor anda de novo durante a etapa** (a M6 dele segue com a E22 e a E07). O pin fica em `8c563cda0575`, que foi o analisado, e a próxima rodada trata o resto.
- **O seed passa de 2 minutos no servidor novo**, por causa das tarefas geradas no check-out. Meça e registre. O limite é critério do gate do M5, não desta etapa.

**Evidências e handoff:**

- **Estado (2026-11-20, 15:30): `#em-andamento`, "Aguardando o Windows".** A construção, o testador de etapa e a revisão final estão limpos, e a etapa foi integrada na `main`. Pela regra 7 do README, a única pendência é o usuário executar o roteiro acumulado no Windows. Essa execução fica para o gate do M5 (M5 E05), junto com a da M4 E05, e é o item 6 da lista "Validações acumuladas no Windows". Para a escolha da próxima etapa e para a regra 1, esta etapa conta como concluída: **o M5 pode começar pela M5 E01.** A aprovação no Windows fecha a etapa `#concluida`. Uma reprovação a reabre com uma rodada de correção.
- **Retomadas:** o primeiro lote foi interrompido a pedido do usuário às 03:10, no meio da Task 3. O segundo lote retomou no mesmo worktree, pelo ledger, sem refazer as Tasks 1 e 2.
- **Pré-voo (início do lote):** aditivo (código 11), pin `5e06f16d51ff` × `main` `8c563cda0575`, com "Ambiente do servidor sem mudanças". Depois da troca do pin: `igual (código 0)`.
- **Pré-voo (retomada, 2026-11-20 13:23):** aditivo (código 11), pin `8c563cda0575` × `main` `6f8d3866036b`, com "Ambiente do servidor sem mudanças". A `main` do servidor andou durante a etapa. O pin fica em `8c563cda0575`, o commit analisado (risco previsto). A próxima rodada do M0 trata o resto.
- **Plano:** [`docs/superpowers/plans/2026-11-20-m0-sincronizacao-e04.md`](../superpowers/plans/2026-11-20-m0-sincronizacao-e04.md), com 3 fatias. A revisão de arquitetura (`revisor-arquitetura`, opus) bloqueou nas rodadas 0 e 1 e aprovou na rodada 2:
  - rodada 0: a alteração de reserva estava fora do ADR 0014, faltava a escrita destrutiva em `Riscos:`, e havia 6 Menores;
  - rodada 1: o catálogo ficava vermelho entre a Task 1 e a Task 2, e um hash de senha ia para a saída.
- **Commits** na branch `roadmap/m0-sincronizacao` (todos com o trailer `Soul:`):
  - documentação: `d9575be` (início), `9115c75` (plano), `12e6fe7` e `6d1ef04` (correções do plano), `55ba278` (aprovação);
  - **Task 1**, `55ba278..f9d2a84`: pin, contrato e SDK em `8c563cda0575`, e os campos do ADR 0014 em `Option.Some` (`4940c63`, desenvolvedor). O testador adaptou 6 testes de ataque dele (`f9d2a84`). Revisão de fatia (`revisor-seguranca`, opus): aprovada, 0 Críticos e 0 Importantes;
  - **Task 2**, `f9d2a84..733671e`: o catálogo de erros passou de 377 para 426 códigos (`CONCURRENT_UPDATE` e 48 da governança), e um teste prova `CONCURRENT_UPDATE` → `DEFINITIVE` (`733671e`, desenvolvedor). Revisão de fatia (`revisor-seguranca`, sonnet): aprovada, 0 Críticos e 0 Importantes;
  - handoff da interrupção: `488ce37`;
  - **Task 3**, `488ce37..29e5aa6`: ambiente, regressão ao vivo e revisão de `tools/server-env/`. Não houve conserto de produção. Três testes de `tests/` foram adaptados ao `Option.Some` da Task 1 e ao DNS lento do WSL: `19060b5` (desenvolvedor, um teste dele) e `29e5aa6` (testador, dois testes dele). Revisão de fatia (`revisor-seguranca`, sonnet): aprovada, 0 Críticos e 0 Importantes;
  - **testador de etapa:** `516a56e`, `3b61567` e `7218773` (só testes, detalhes abaixo);
  - **correção da revisão final:** `f9a2708` (desenvolvedor), com as três mensagens `*_LOCATION_INVALID` corrigidas;
  - fechamento: o commit deste handoff.
- **Já verificado nas fatias:**
  - pin `commit=8c563cda0575dab697c89f2caba5a1dd9a12782e`;
  - sha256 `cb90e8633777cab189c061ddd9f799e9ffb08a5f10e77d4bc8a09617ab30e1a5`, igual na cópia, no pin e no `git show` do servidor;
  - 376 `operationId`, com a classe nova `HousekeepingApi` e o `adjustAssignmentPlan` gerado, sem código à mão;
  - `ExplicitDefaultFieldsTest` (11 testes) e `SeedExplicitDefaultFieldsTest` (13 testes) verdes;
  - os 7 `*ErrorCatalog*` verdes depois da Task 2;
  - `gradlew`, `gradle/wrapper/` e `docker/` iguais entre os pins.
- **Verificação mecânica:** exit 1 em todas as fatias e na revisão final. A revisora julgou justificados os 4 `ASSERCAO_REMOVIDA` de `--base 7b3537b`:
  - a contagem 335 → 376 do `SdkAttackTest`, trocada pelo dono do arquivo;
  - a contagem 377 → 426 do `ErrorCatalogTest`;
  - dois `assert_contains` de `tests/` trocados pelo texto em `Option.Some`, com o mesmo valor exigido.
- **Ambiente e regressão ao vivo (Task 3, 2026-11-20 13:25–13:36):**
  - **Subida:** `down.sh -v` e `up.sh` subiram o `zeny-front` do zero com a imagem `zeny-hotel-manager:8c563cda0575`, readiness `{"status":"UP"}`.
  - **Seed:** "Concluído em 8,9 s" (22 s com o Gradle). Uma segunda recriação deu 8,7 s. Bem abaixo dos 2 minutos.
  - **Segredos:** reaproveitados de `.server/seed-secrets.env` e `.server/live-secrets.env` do checkout principal (600, fora do Git), conferidos sem imprimir valores.
  - **`smokeTest`:** 1 teste, 0 pulados, 0 falhas.
  - **Verificações ao vivo:** todas passaram, sem nenhuma pulada. São as 22 `Live*Check` do `app`, a `LiveRealtimeCheck` do `core` e as 7 do `demo-seed` (`LiveSeedReservationsCheck`, `LiveAdminCheck`, `LiveConfigCheck`, `LiveUsersCheck`, `LiveBookingCheck`, `LiveAvailabilityBookingCheck` e `LiveCashierNotificationCheck`). Nenhuma escrita do front foi recusada pela entrada estrita, e não houve conserto de produção.
  - **Dois `NEED_SEED` de ambiente:**
    - a `LiveReservationLifecycleCheck.pendingListsLoad` encontrou a `DEMO-PEND-P1` já confirmada pela `LivePreReservationConfirmCheck`. Depois de recriar e semear, passou (4/0/0);
    - a `LiveExpiringPreAuthorizationCheck` não achou caução ativa, porque nenhuma verificação nem o seed deixam uma. Uma caução de R$ 150,00 foi registrada pela API, como o "Para repetir" da M4 E10 manda, e então passou (1/0/0).
  - **A queda do servidor** (`LiveRoomMapCheck.recoversAfterApiRestart`, `ZENY_LIVE_OUTAGE=1`) foi rodada pelo orquestrador, com o `compose stop api`/`start api` ao ver `PRONTO`: 1/0/0. O `api` respondeu em 51,8 s, o `Live` voltou 13,7 s depois da escrita, e a comparação com `statuses()` bateu.
  - **Ordem entre as verificações** (nota para quem roda a lista): rode a `LiveReservationLifecycleCheck` antes da `LivePreReservationConfirmCheck`, ou recrie entre elas. Para a `LiveExpiringPreAuthorizationCheck`, registre antes uma caução ativa. O "Como fazer" da M4 E10 ainda diz que a `LivePreAuthorizationCheck` deixa uma caução, o que é falso.
  - **A demo do notebook ficou com as escritas das verificações** (turnos, caução, reservas de ensaio). Recrie no dia do roteiro (regra 5).
- **Revisão de `tools/server-env/` (Task 3):** nada mudou. `git diff --stat 5e06f16d51ff 8c563cda0575 -- docker/ gradlew gradle/wrapper/` no servidor sai vazio.

  | Arquivo | Resultado | Motivo |
  |---|---|---|
  | `compose.override.yaml` | sem mudança | O `docker/compose.yaml` do servidor é igual. `compose config --images` dá `zeny-hotel-manager:8c563cda0575`, e o projeto é `zeny-front` em `127.0.0.1:8088`. |
  | `up.sh` | sem mudança | Subiu do zero duas vezes (23 s e 28 s), com readiness `UP`. |
  | `down.sh` | sem mudança | Só `-p zeny-front`: o `down -v` removeu só os 4 volumes e a rede `zeny-front_*`. O testador passou a exigir o argv exato com ambiente hostil (`tests/test_down_isolamento_ataque.sh`). |
  | `package.sh` | sem mudança | Regenerou o pacote no fechamento. |
  | `save-images.sh` | sem mudança | Lê as `image:` do compose, que não mudou: as mesmas 4 de terceiros e `zeny-hotel-manager:8c563cda0575`. |
  | `gen-env.sh` | sem mudança | Os segredos do `.env.example` e os geradores do README do servidor não mudaram. |
  | `lib.sh` | sem mudança | A extração do commit fixado e a conferência do `contract_sha256` funcionaram. |
  | `.env.example` | sem mudança | As 21 chaves são iguais, e na mesma ordem, às de `docker/.env.example` em `8c563cda0575`. |
  | `LEIA-ME.md` | sem mudança | Os comandos, as variáveis do seed e a nota das 03:00 continuam valendo. |
- **Papéis do seed (nota para a M6 E09):** o seed monta os papéis pelos modelos do servidor (`SdkUserGateway.roleIdsByTemplate()`). A única lista própria é a role extra "Consulta de setores (demo)" da Recepção (PF-01). No ambiente semeado:
  - o `gerente` tem as 10 permissões `housekeeping.*` (`ALL`);
  - a `recepcao` tem 5: `damages.manage`, `lostfound.manage`, `occurrences.report`, `tasks.read` e `tasks.request`, sem `tasks.execute`, `inspections.perform` nem `assignments.manage`;
  - a `governanta` tem 9.

  As permissões novas chegam sem mudança no seed. A tela da governança tem de ler o conjunto da sessão (ADR 0013).
- **Testador de etapa** (`testador`, opus): verde, sem defeito de produção.
  - `516a56e`: `SdkPatchOperationAttackTest` amarra o `adjustAssignmentPlan` pelo nome, prova que ele é o único `PATCH` do contrato e o envia com `If-Match`. `SyncE04AttackTest` cobre a alteração de reserva (`childAges` e `nightlyRates` explícitos, sem `guests`), o documento do hóspede, `quantity` 1000 como `1000.0` e o `409 CONCURRENT_UPDATE`: uma requisição só, a mensagem do catálogo e `DEFINITIVE`, também com `Idempotency-Key`.
  - `3b61567`: no `tests/test_seed_jar_ataque.sh`, o caso "conexão sem resposta" não passa pelo DNS e tem limite de 15 s. Um mutante de 20 s reprova nele.
  - `7218773`: no `tests/test_down_isolamento_ataque.sh`, o `down.sh` tem de chamar exatamente `compose -p zeny-front down [-v]`, com ambiente hostil.
  - **Segredo:** uma varredura dos 13 valores de senha e PIN nas saídas das verificações ao vivo (1576 arquivos) não achou nenhum.
  - **Fora do ataque:**
    - uma guarda estática contra construtor futuro que omita um campo do ADR 0014 (sugestão para a M5 E01 e para a M7);
    - o número e o país do documento no `SeedExplicitDefaultFieldsTest`, que são fixos;
    - o texto renderizado nos PNGs de `app/build/live/`.
- **Gate do projeto:**
  - em `29e5aa6`: `./gradlew build` com BUILD SUCCESSFUL, e `tests/run.sh` com 72 arquivos e 0 falhas;
  - em `f9a2708`: BUILD SUCCESSFUL, e 73 arquivos com 0 falhas.

  O gate final, no HEAD integrado, está no relatório do lote.
- **Scanner:** `osv-scanner scan source -r --no-ignore .` leu os 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes) e deu "No issues found". O diff não muda dependência, catálogo, plugin nem lockfile.
- **Servidor só leitura:** `status --porcelain` vazio antes e depois, nos dois lotes. Do `worktree list`, só o `roadmap/m6-operacao-fechamento` mudou, pelo orquestrador do servidor (`bbdafcf` → `0a20877` → `a135887` → `aa1bd81`).
- **Revisão final** (`revisor-seguranca`, opus, `7b3537b..29e5aa6`): **aprovada com ressalvas**, 0 Críticos.
  - **I1:** as mensagens `HOUSEKEEPING_OCCURRENCE_LOCATION_INVALID`, `HOUSEKEEPING_TASK_LOCATION_INVALID` e `SCHEDULED_CLEANING_LOCATION_INVALID` invertiam a regra do contrato ("os dois juntos ou nenhum", quando o servidor exige exatamente um). Foram corrigidas em `f9a2708` para "Escolha a UH ou a área comum da …, só uma.", com teste.
  - **I2:** o merge leva junto `main..7b3537b`. Conferido: é um commit do arquiteto, só com 10 arquivos de `docs/`.
  - **Menores:** o desconto do DNS sem teto e o `adjustAssignmentPlan` amarrado só pela contagem foram fechados pelo testador; o handoff velho é este.
  - **Re-revisão escopada** (`29e5aa6..f9a2708`, opus): todos os achados resolvidos, sem quebra nova, e os testes do testador aprovados.
  - **Sugestões que ficaram:**
    - o `assertEquals` invertido em `SyncE04AttackTest:104`;
    - `quantity` 9999 (o teto) amarraria melhor a borda;
    - o `kill` do `coproc` em `tests/test_seed_jar_ataque.sh:219` pode deixar o `python3` vivo até ~70 s;
    - o teste do `PATCH` único fica vermelho no primeiro pin com outro `PATCH`, de propósito.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Branch criada de `7b3537b`** (a análise da rodada 4, que ainda não está na `main`), e não da `main`. A E04 e os ADRs 0014 e 0015 só existem nessa branch. O merge do lote leva a análise junto para a `main`.
  2. **Segredos novos para a demo do notebook.** O `.server/seed-secrets.env` citado na nota não existia, e a recriação do zero exige seed novo. As senhas da demo do notebook passam a ser as do arquivo 600.
  3. **Teste de tempo do JAR do seed com o DNS lento.** O resolvedor do WSL (`/etc/resolv.conf`: `nameserver 10.255.255.254`, `search Home 8.8.8.8`) levava 40 s para negar um `.invalid`, e até `github.com` levava 10 s. Por isso, o caso "host inexistente" de `tests/test_seed_jar_ataque.sh` passou a descontar a latência do resolvedor medida no mesmo run. O tempo do JAR passou a ser provado num caso novo, sem DNS. O `search Home 8.8.8.8` parece errado, e consertar o DNS da máquina fica com o usuário.
  4. **"Um Gradle por vez" relaxado neste lote.** A máquina tinha 39 GB de RAM (33 GB livres). O Gradle do front rodou em paralelo com o build do orquestrador do servidor, sem queda.
- **Notas para a próxima etapa:**
  - **Pacote do Windows:** foi regenerado em `build/demo-package/` no fechamento, sobre o HEAD da branch neste commit (`VERSAO.txt`: `server_commit=8c563cda0575…`), com as imagens salvas de novo. A etapa entrou na lista "Validações acumuladas no Windows" do README como item 6.
  - **M5 E01:** o perfil do hóspede escreve schemas do ADR 0014. Use `Option.Some` em todo campo com padrão e considere a guarda estática sugerida pelo testador.
  - **M6/M7:** a redação das outras 45 mensagens da governança continua para revisão nas etapas que as exibem. As três `*_LOCATION_INVALID` já estão certas.

---

## E05 — Sincronizar com o servidor em `c942a356df5f` (rodada 5) — #em-andamento

**Objetivo:** o front passa a apontar para a `main` do servidor em `c942a356df5f959e064589cef79e3c8e3cdb0f50`. O pin e a cópia do contrato são trocados, e o SDK é regenerado com as 415 operações, inclusive as primeiras respostas em CSV e XLSX e o esquema de segurança novo do webhook Pix. A alteração de reserva passa a reenviar a hora prevista de chegada lida, pelo [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md). O catálogo de erros cobre os códigos novos, e `tools/server-env/` é revisto diante do `docker/gate/` novo do servidor. Ao fim, o `smokeTest` e as verificações ao vivo passam contra o servidor novo, e o M6 pode começar.

**Por que agora:** a regra 3 de `docs/roadmaps/README.md` manda sincronizar antes do M6. Três coisas do servidor novo pesam no M6:
- o M6 do servidor está inteiro na `main`: ordens de serviço, relatórios operacionais, o arquivo do fechamento e as 11 etapas dele;
- a hora prevista de chegada, que a alteração de reserva já existente apagaria sem o ADR 0016;
- o gate do M6 (E07), que vai validar no Windows também o M5, o M4 e a M0 E04 (regra 7) e precisa rodar no servidor que o M7 vai usar.

**Dependências:** E04. A E04 está `#em-andamento`, "Aguardando o Windows", e conta como concluída pela regra 7 do README. É o mesmo arranjo da E03, que dependeu da E02 enquanto ela esperava o Windows (2026-11-15). Decisão desta análise: a E05 depende da E04, em vez de só tratá-la como concluída. Assim a cadeia das rodadas fica explícita, e a aprovação no Windows de uma não depende da outra. O handoff registra que a base ainda não foi validada no Windows.

**Contexto (análise de 2026-11-26, `claude --agent arquiteto`):**

- **Pré-voo:** aditivo (código 11) em 2026-11-26, com o Docker ligado, registrado pelo orquestrador no fim do M5. O pin `8c563cda0575` está 184 commits atrás da `main` (`git rev-list --count`). O script avisou que o ambiente do servidor mudou em `docker/gate/` e pediu "Revise tools/server-env/ na próxima rodada". Esta análise rodou o oasdiff de novo, com a mesma imagem do pré-voo e com a `--network none`: `breaking` não acha breaking change, e `changelog` lista 56 mudanças, 0 `error`, 0 `warning` e 56 `info`.
- **Servidor**, de `8c563cda0575` a `c942a356df5f` (merges `6f8d386` e `93b3124` da M6 dele; `2e610c7`, `a3640a5` e `c942a35` da M7 dele):
  - **M6 do servidor, agora inteiro na `main`, com o gate dele (E12) aprovado:**
    - **E22:** hora prevista de chegada na reserva;
    - **E07:** ordens de serviço corretivas, com o bloqueio da UH em OOO/OOS;
    - **E08:** OS aberta por checklist e o app offline da manutenção;
    - **E09:** relatórios operacionais e painel do dia, em JSON, CSV e XLSX;
    - **E23:** snapshot diário e arquivo do PDF do dia;
    - **E13:** as etapas do fechamento que gravam o snapshot e o arquivo, e a etapa das pendências.
  - **M7 do servidor (pagamentos e fiscal), em andamento:**
    - **E13:** métricas do fechamento no primeiro boot e ajustes dos roteiros do gate;
    - **E01:** porta de pagamentos e provedor falso (`FAKE_PSP`);
    - **E14:** envio de pedidos ao provedor;
    - **E02:** Pix no provedor (cobrança, confirmação, expiração e webhook);
    - **E15:** Pix na conta, o recebimento no turno.
  - **Fora deste pin:** a E16 da M7 dele (devolução Pix, em andamento na branch `roadmap/m7-pagamentos-fiscal`) e as etapas seguintes (cartão, caução integrada, conciliação, fiscal). Ficam para a próxima rodada.
- **Contrato**, pelo diff estrutural de `git show <commit>:api/openapi.yaml` entre os dois commits e pelo oasdiff:
  - **Operações:** de 376 para 415. Nenhuma saiu. Nenhuma existente mudou em parâmetros, corpo, respostas ou segurança. As 39 novas estão nas tags:
    - **`maintenance`** (nova, 13): `/api/v1/work-orders` (lista, abertura, leitura, `PUT`), `start`, `hold`, `resume`, `complete`, `cancel`, `notes`, `attachments` e `detach`, e `room-block`;
    - **`reporting`** (nova, 13): `/api/v1/reports/day-panel`, `/housekeeping`, `/maintenance` e `/end-of-day-pending`, cada um em JSON, `…/csv` e `…/xlsx`, e `/reports/archive`;
    - **`payments`** (nova, 9): `/api/v1/payment-providers/{code}/settings` (`GET`/`PUT`, `clear-credentials`, `webhook-secret`) e `/status`, `/api/v1/payment-provider-requests` (lista, `retry`, `dismiss`) e o webhook `POST /api/v1/payments/webhooks/{code}/pix`;
    - **`billing`** (4): `/api/v1/folios/{folioId}/receipt-requests` (lista, pedido, leitura e `allocate`).
  - **Desde `2e610c7e81e3`**, só o Pix da M7 dele: as 13 operações de `payments` e de `receipt-requests`, mais o campo obrigatório `receiptRequests` em `EndOfDayPendingResponse`. A operação `GET /reports/end-of-day-pending` é nova em relação ao pin, então esse `required` não quebra nada que o front já usa.
  - **Schemas:** de 439 para 482, com 43 novos e nenhum removido. Os existentes que mudaram:
    - `ReservationRequest`, `ReservationChangeRequest`, `ReservationResponse` e `ReservationStateResponse` ganharam `expectedArrivalTime` (opcional, anulável, `time-local`). Em `ReservationChangeRequest`, o contrato diz que "a alteração substitui: ausente ou nula apaga a hora" (ADR 0016);
    - `ChecklistAnswerDto`, `ChecklistAnswerResponse` e `HousekeepingChecklistAnswerRequest`: só a descrição de `note`, com o aviso de não escrever dado de hóspede, porque a manutenção vê a OS aberta pelo checklist.
  - **`required`:** nenhum campo entrou nem saiu de um schema existente.
  - **Segurança:** o esquema novo `paymentsWebhookToken` (Bearer opaco do realm `payments-webhook`), usado só pelo webhook Pix. `bearerAuth` e `printAgentToken` não mudaram.
  - **Tipos de conteúdo novos nas respostas:** `text/csv` (4 operações) e `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` (4). Erro sai sempre em `application/problem+json`.
  - **Formas:** nenhum `oneOf` novo (os 3 são os do ADR 0010), nenhum discriminador, e o único `PATCH` continua o `adjustAssignmentPlan`.
  - **Enums:** valores novos só nos schemas novos (`x-extensible-enum` de 144 ocorrências, eram 120; `enum` de 199, eram 187). Nenhum enum existente mudou.
  - **Códigos de erro novos:** cerca de 24, nas descrições das operações novas:
    - `WORK_ORDER_*` (10);
    - `PAYMENT_PIX_NOT_CONFIGURED`, `PAYMENT_PROVIDER_*` (4) e `PAYMENT_REQUEST_*` (2);
    - `RECEIPT_REQUEST_*` (3);
    - `REPORT_PERIOD_INVALID`, `FILE_ALREADY_ATTACHED`, `UNKNOWN_AREA` e `UNKNOWN_FILE`.

    Nenhum saiu. A contagem é desta análise. Quem dá o número exato é o `ContractErrorCodes` do `core`.
- **Comportamento novo, sem mudança no contrato** (capturas do brain `ZenyHotelManager - atualização m6-operacao-fechamento` E07, E08, E09, E13, E22 e E23 e `… m7-pagamentos-fiscal` E01, E02, E14 e E15):
  - **Fechamento do dia com 11 etapas.** Entram `daily-statistics` (800), `end-of-day-reports` (900, o PDF `DAY_REPORT` arquivado) e `end-of-day-pending` (950). A 950 grava uma pendência por item, com os tipos `FOLIO_OPEN_BALANCE`, `CASHIER_SHIFT_OPEN`, `FNRH_SUBMISSION_PENDING` e `RECEIPT_UNALLOCATED`, no formato `"<kind>: <detail>"` e sem dado pessoal. As pendências saem também para quem tem `endofday.runs.read`. Num ambiente sem a FNRH ligada, cada fechamento levanta uma pendência por submissão `PENDING` acumulada.
  - **Pix desligado no `zeny-front`.** O `application.yaml` traz `zeny.payments.allow-fake-provider: false` e `pix-provider: ""`. Sem provedor, o pedido de recebimento dá `422 PAYMENT_PIX_NOT_CONFIGURED`, e `receiptRequests` sai sempre vazia.
  - **OS com OOO:** o `X-Approval-Token` vale em `room-block` (OOO) e em `cancel` com bloqueio vigente. A OS urgente avisa quem tem `maintenance.workorders.manage` (`notifications.urgent-work-order`, pela captura da E07).
  - **Permissões novas:**
    - `maintenance.workorders.read`, `.request` e `.manage`;
    - `reporting.dashboard.read`, `.housekeeping.read`, `.maintenance.read`, `.pending.read` e `.archive.read`;
    - `payments.settings.manage` (configuração dos provedores) e `payments.integration.manage` (status e pedidos ao provedor).

    Há também o modelo de papel Manutenção.
  - **Hora prevista:** a resposta e o histórico trazem `"HH:mm:ss"`; a entrada aceita `HH:mm` ou `HH:mm:ss`, e outra forma dá `400 VALIDATION_FAILED`. O pick-up, a rooming list e o walk-in não levam a hora. A sugestão do plano de governança passou a considerar a hora prevista.
- **`docker/` do servidor:** `git diff --stat 8c563cda0575 c942a356df5f -- docker/ gradlew gradle/wrapper/` mostra só `docker/gate/`, com 12 arquivos:
  - `README.md`, `gate-env.sh` (`--check-dir` e a recusa de sobrescrever o `gate.env`) e `run-gate.sh` (trava do workdir e escolha do roteiro);
  - `lib-roteiro.sh`, `lib-selftest.sh` e `m6-roteiro.sh`, novos, e `m5-roteiro.sh`, reduzido;
  - `test/lib-edge-selftest.sh` e `test/run-gate-selftest.sh`, novos;
  - três mapeamentos do `fnrh-mock`, com o escape em JSON.

  O `docker/compose.yaml`, o `.env.example` e o `Dockerfile` não mudaram. O `application.yaml` ganhou `zeny.payments.*`, com os valores no próprio arquivo. Não há variável de ambiente obrigatória nova.
- **Pedidos ao servidor:** de PF-01 a PF-06, todos continuam abertos.
  - Nenhuma captura do brain (Inbox, arquivo e notas) cita "atende PF-NN".
  - Nenhum commit do intervalo cita um `PF-NN`, nem os documentos das branches `roadmap/m6-operacao-fechamento` e `roadmap/m7-pagamentos-fiscal`.
  - Nenhuma operação existente mudou, então nenhum pedido foi atendido sem citação.
- **Uso pelo front:**
  - **Telas existentes:** só a alteração de reserva (M3 E03) muda, pelo ADR 0016, nesta etapa.
  - **M6:**
    - a E08 ganha as pendências antes do fechamento (`/reports/end-of-day-pending`, com `receiptRequests`);
    - entram a E12 (as 13 operações de `maintenance`), a E13 (painel do dia, relatórios de governança e de manutenção e o arquivo do fechamento) e a E14 (a hora prevista nas telas).
  - **M7:** entram a E14 (provedores de pagamento, 8 operações de `payments`) e a E15 (Pix na conta, as 4 de `receipt-requests`).
  - **Fora do desktop:** o webhook Pix (`receivePixWebhook`), que o provedor chama, servidor a servidor.

**Escopo:**

- **Pin e contrato:** `api/server-pin.properties` e `api/openapi.yaml` em `c942a356df5f`, pelo mecanismo da E01.
- **SDK:** regenerar e compilar o contrato inteiro (ADR 0007, item 1), com as classes novas das tags `maintenance`, `payments` e `reporting`, as respostas `text/csv` e XLSX e o esquema `paymentsWebhookToken`. O teste de cobertura passa a amarrar as 415 operações.
- **Webhook fora do `core`:** caracterizar por teste que `receivePixWebhook` declara `paymentsWebhookToken`. Nenhuma fachada o chama (ADR 0008 e ruling R4 da E02).
- **ADR 0016 nas escritas existentes:**
  - a alteração de reserva reenvia o `expectedArrivalTime` lido, com o valor da leitura que abriu a edição, inclusive o nulo;
  - nos outros `PUT` que o `core` usa (`updateCompany`, `updateFolio`, `updateGuest`, `recordGuestSensitiveData` e `updateTrace`), conferir que todo campo fora do `required` vai explícito, com o valor editado ou o lido, e corrigir o que faltar, com teste.

  Fica fora: mostrar ou editar a hora prevista (M6 E14).
- **Catálogo de erros:** mensagens pt-BR para os códigos novos.
- **Revisão de `tools/server-env/` diante de `docker/gate/`:**
  - confirmar, arquivo por arquivo, que o override, os scripts, o `.env.example` e o `LEIA-ME` continuam valendo e que o pacote e o `LEIA-ME` nunca rodam o gate do servidor;
  - estender a regressão da E02 (`tests/test_package_gate_etapa_ataque.sh`) aos arquivos novos de `docker/gate/`;
  - registrar o resultado no handoff.
- **Ambiente e pacote:** subir `zeny-front` em `c942a356df5f` do zero (`down.sh -v` antes) e regenerar `build/demo-package/`, com as imagens.
- **Verificação:**
  - o `smokeTest` contra o servidor novo;
  - todas as verificações ao vivo existentes (`Live*Check` do `app`, do `core` e do `demo-seed`, do M1 ao M5), contra o `zeny-front` recriado e semeado.
- **Pedidos:** `docs/pedidos-servidor.md` sem mudança de estado.

**Fora de escopo:**

- as telas de OS, relatórios, arquivo e pendências do fechamento (M6 E08, E12 e E13) e as de Pix e provedores (M7 E14 e E15);
- mostrar ou editar a hora prevista (M6 E14);
- rótulos dos tipos de notificação novos (M6 E05);
- adotar um mock do provedor Pix ou o `fnrh-mock` no `zeny-front` (ruling abaixo);
- disparar um fechamento manual no ambiente da etapa;
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [ ] `api/server-pin.properties` tem `commit=c942a356df5f959e064589cef79e3c8e3cdb0f50`. O `sha256sum api/openapi.yaml` é igual ao `contract_sha256` e ao hash de `git -C <servidor> show c942a356df5f:api/openapi.yaml`. A análise mediu `98e7f94dac48800af0ee3bc95868663e1a549efbd0bc587c46db1dcafc688094`.
- [ ] `tools/server-drift.sh` sai com "igual" (código 0) logo após a troca, se a `main` do servidor ainda estiver em `c942a356df5f`. Se ela tiver andado, a saída vai para o handoff, e o pin fica em `c942a356df5f`.
- [ ] O SDK compila as 415 operações, inclusive as 8 de exportação em CSV e XLSX, sem código à mão. O teste de cobertura do SDK amarra os 415 `operationId` a métodos gerados.
- [ ] Um teste caracteriza `receivePixWebhook` com o esquema `paymentsWebhookToken`, e nenhuma fachada do `core` o chama.
- [ ] Um teste da fachada da alteração de reserva prova que o corpo traz `expectedArrivalTime` com o valor lido, `null` explícito quando a leitura é nula, e que os outros campos não mudam. Uma verificação ao vivo grava uma hora prevista pela API, altera a reserva pela fachada sem tocar na hora e lê a hora de volta, igual.
- [ ] O handoff lista cada `PUT` usado pelo `core` (`updateCompany`, `updateFolio`, `updateGuest`, `recordGuestSensitiveData`, `changeReservation` e `updateTrace`), com os campos fora do `required` e como cada um vai. Nenhum vai como `Option.Undefined` numa alteração, salvo o que o contrato descreve como "mantém o atual" (ADR 0016, item 3).
- [ ] O teste do catálogo de erros cobre todos os códigos do contrato novo, com mensagem pt-BR.
- [ ] `./gradlew build` e `bash tests/run.sh` verdes, e `./gradlew ktlintCheck detekt` verde.
- [ ] `zeny-front` sobe do zero em `c942a356df5f` (notebook ou Windows) com readiness `UP`, e o `smokeTest` passa contra ele.
- [ ] Todas as verificações ao vivo existentes passam contra o `zeny-front` recriado e semeado. O handoff lista cada uma, com o resultado e o que foi corrigido, se algo foi.
- [ ] A revisão de `tools/server-env/` está no handoff, arquivo por arquivo, com o resultado e o motivo. A regressão de `docker/gate/` cobre os arquivos novos do gate.
- [ ] O usuário executou o roteiro acumulado no Windows com o pacote desta etapa, ou um mais recente, e aprovou. Pela regra 7 do README, essa validação fica para o gate do M6 (M6 E07), junto com as da M5 E05, da M4 E05 e da M0 E04.
- [ ] O repositório do servidor fica igual antes e depois (`status --porcelain` e `worktree list`).

**Validação obrigatória:**

- `tools/server-drift.sh` → "igual" (ou o registro da defasagem nova).
- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=…` contra `zeny-front` em `c942a356df5f` → verde.
- As verificações ao vivo `Live*Check` contra o mesmo ambiente → verdes.
- Roteiro acumulado executado pelo usuário no Windows (regra 7, no gate do M6).

**Revisão humana:** sim. A etapa troca o servidor da build de demo, e só o usuário executa o roteiro acumulado. Pela regra 7, a parada no Windows não segura o lote: a etapa fica "Aguardando o Windows" e entra na lista acumulada, para ser executada no gate do M6.

**Notas para o plano:**

- **Respostas em CSV e XLSX e o esquema novo:** o ogen nunca gerou uma resposta `text/csv` nem XLSX deste contrato, nem um terceiro esquema de segurança. Se a geração ou a compilação falhar por causa deles, ou de qualquer outra operação nova, pare e relate. Trocar de gerador, excluir operação ou escrever código à mão no `sdk` é decisão de arquitetura (ADR 0007, critério 1). Registre no handoff o tipo que o ogen gera para essas respostas, para a M6 E08 e a E13.
- **Teste de cobertura do SDK:** o `SdkAttackTest.everyOperationInTheContractHasAGeneratedMethod` lista as classes `<Tag>Api` à mão. Entram as das tags `maintenance`, `payments` e `reporting`, e o total passa a 415. O teste do `PATCH` único continua verde, porque não há `PATCH` novo.
- **`paymentsWebhookToken`:** vale a ruling R4 da E02 (nota na M7 E12). O `AuthPlugin` põe o `Bearer` do usuário em toda requisição com `ogenAuthAttr` não vazio, e o `401` vira `SessionEnded`. Chamar o webhook pelo `core` mandaria o token do usuário a uma rota de serviço e encerraria a sessão. A caracterização segue o `SdkAttackTest.printAgentOperationsDeclarePrintAgentTokenScheme`.
- **Hora prevista (ADR 0016):**
  - a fachada está em `BookingsFacade.changeRequestOf`, e a tela de alteração já lê a reserva (`ReservationResponse` traz o campo);
  - mande o valor como veio (`"HH:mm:ss"`), que o servidor aceita;
  - confira se o histórico da reserva (M3) mostra os campos alterados pelo nome. Se mostrar, `expectedArrivalTime` ganha o rótulo "Hora prevista de chegada", sem nome cru.
- **Auditoria dos `PUT`:**
  - a lista e os campos fora do `required` estão no ADR 0016;
  - pelo ADR 0014, o `vip` do `GuestProfileRequest` já deveria ir explícito desde a M5 E01. Aqui, confira os anuláveis sem padrão de cada `PUT`, que o ADR 0014 não cobria;
  - os `PUT` do `demo-seed` (`updateHotel` e `updateHotelTaxSettings`) escrevem a configuração inicial e ficam fora da regra (ADR 0016);
  - pela regra do `C-M6`, os testes endurecidos pelo testador são mexidos pelo testador.
- **Catálogo de erros:** o `ErrorCatalogTest` amarra hoje 426 códigos. O número novo sai do `ContractErrorCodes`, e a mudança na contagem vai para o handoff, com a lista dos códigos novos. A redação das mensagens de manutenção, relatórios e pagamentos é revista nas etapas que as exibem (M6 E12 e E13, M7 E14 e E15).
- **Pix e FNRH no `zeny-front` (ruling da análise):** o override não liga o `FAKE_PSP` nem aponta a FNRH para um mock. É o mesmo critério da ruling da rodada 2 sobre o `fnrh-mock` (nota da M7 E10): nenhuma peça de runtime nova no ambiente do front sem necessidade de demo. O servidor ainda não tem um mock do provedor Pix no `docker/gate/`. A rodada do M0 antes do M7 reavalia (hipótese H4 do M7).
  - Registre no handoff o que o ambiente responde a `GET /api/v1/payment-providers/{code}/status` e a `POST /api/v1/folios/{folioId}/receipt-requests`, para a M7 E14 e a E15.
- **Verificações ao vivo:**
  - use os comandos e as variáveis dos handoffs do M1 ao M5, com os segredos de `.server/seed-secrets.env` e `.server/live-secrets.env`, sem imprimir valores;
  - recrie e semeie antes;
  - siga a ordem do handoff da E04: rode a `LiveReservationLifecycleCheck` antes da `LivePreReservationConfirmCheck`, e registre uma caução ativa antes da `LiveExpiringPreAuthorizationCheck`.
- **Recrie do zero.** O `zeny-front` do notebook está em `8c563cda0575`, e o servidor novo traz migrações novas (`maintenance`, `reporting`, `payments` e o pedido de recebimento do `billing`). Por isso, `down.sh -v` antes do `up.sh`. Não dispare o fechamento manual: ele avança a data e, desde este pin, grava o snapshot e o PDF do dia.
- **Papéis do seed:** confira as permissões novas nos papéis semeados (`maintenance.*`, `reporting.*`, `payments.settings.manage` e `payments.integration.manage`) e se o seed tem um usuário com o modelo Manutenção. Registre no handoff, para a M6 E12, a M6 E13 e a M7 E14.
- **Um Gradle por vez no notebook,** salvo se a memória livre permitir (decisão 4 do handoff da E04). O orquestrador do servidor está ativo (worktree `roadmap/m7-pagamentos-fiscal`).
- **Lista do README:** na lista "Validações acumuladas no Windows", esta etapa entra como item 8, com a mesma execução dos itens 5 a 7: o `roteiro-m6.md`, no gate do M6. O pacote dessa execução roda no servidor deste pin, então os itens 5 a 7 passam a ser validados em `c942a356df5f`, como aconteceu no gate do M3 com a M0 E02 e a M0 E03.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O ogen não gera as respostas em CSV ou XLSX, ou o esquema novo.** Pare e relate (nota acima). O pin não muda sem o SDK compilando.
- **Uma verificação ao vivo quebra no servidor novo.** É o que a etapa procura. Corrija a fachada, com teste, e registre no handoff.
- **A `main` do servidor anda de novo durante a etapa** (a M7 dele segue com a E16). O pin fica em `c942a356df5f`, que foi o analisado, e a próxima rodada trata o resto.
- **O seed passa de 2 minutos** por causa das migrações e das etapas novas. Meça e registre. O limite é critério do gate do M6, não desta etapa.

**Evidências e handoff:**

- **Estado (2026-11-26, 18:00): `#em-andamento`, "Aguardando o Windows".** A construção, o testador de etapa e a revisão final estão limpos, e a etapa foi integrada na `main`. Pela regra 7 do README, a única pendência é o usuário executar o roteiro acumulado no Windows, no gate do M6 (M6 E07), junto com as entradas 5 a 7; é o item 8 da lista "Validações acumuladas no Windows". Para a escolha da próxima etapa e para a regra 1, esta etapa conta como concluída: **o M6 pode começar.** A base (E04 e E05) ainda não foi validada no Windows. A aprovação lá fecha a etapa `#concluida`; uma reprovação a reabre com uma rodada de correção.
- **Pré-voo:** no início, aditivo (código 11), pin `8c563cda0575` × `main` `c942a356df5f`, com "Ambiente do servidor alterado" (os 12 arquivos de `docker/gate/`). Depois da troca e no fechamento (17:52): `igual (código 0)`; a `main` do servidor não andou.
- **Plano:** [`docs/superpowers/plans/2026-11-26-m0-sincronizacao-e05.md`](../superpowers/plans/2026-11-26-m0-sincronizacao-e05.md), com 3 fatias. A revisão de arquitetura (`revisor-arquitetura`, opus) bloqueou na rodada 0 e aprovou com notas na rodada 1:
  - rodada 0: a verificação ao vivo nova não tinha caminho pelas fachadas nem passava pelo state holder (I1), e a auditoria por `grep` não enxergava o campo omitido pelo padrão `= Option.Undefined` do ogen (I2), mais 9 Menores;
  - rodada 1: 4 Menores, aplicados no texto. A `LiveExpectedArrivalCheck` passou para a Task 3.
- **Commits** na branch `roadmap/m0-sincronizacao`, com `MERGE_BASE` `1310956`:
  - documentação: `ebf7d21` (início), `5c59c74` (plano), `a08b99a` (correção do plano), `a3caa29` (aprovação) e o commit deste handoff;
  - **Task 1**, `a3caa29..12ce9ec`: pin, contrato e SDK em `c942a356df5f` (`712a5c2`), catálogo de 426 para 450 códigos (`4b6507b`) e o webhook Pix caracterizado (`b8ded56`), pelo desenvolvedor. O testador adaptou o `SdkAttackTest` para 415 (`12ce9ec`). Revisão de fatia (`revisor-seguranca`, sonnet): aprovada, 0 Críticos e 0 Importantes;
  - **Task 2**, `12ce9ec..105526c`: a alteração reenvia a hora lida (`a329710`), o `PutBodyCompletenessTest` e o `assigneeUserId` explícito no `updateTrace` (`a4341ea`), e o rótulo do histórico (`0da8072`), pelo desenvolvedor. O testador adaptou dois testes dele (`105526c`). Revisão de fatia (`revisor-seguranca`, opus): aprovada, 0 Críticos e 0 Importantes;
  - **Task 3**, `105526c..6801481`: a `LiveExpectedArrivalCheck` (`5199ea2`), a área Hóspedes com tela no `LiveServerCheck` (`0c8b544`) e a janela da reserva de ensaio (`2781d5d`), pelo desenvolvedor, só em teste. O testador corrigiu o `LiveServerAtaqueCheck` e estendeu a regressão do `docker/gate/` (`6801481`). Revisão de fatia (`revisor-seguranca`, sonnet): aprovada, 0 Críticos e 0 Importantes;
  - **testador de etapa:** `eb5f589`, `69c6f80`, `71cd5eb`, `ae8652c` e `d83e533` (só testes, detalhes abaixo);
  - **correção da revisão final:** `ad7b65c` (testador, M2) e `e8e50e4` (orquestrador, I1).
- **Critérios verificados:**
  - **Pin e contrato:** `commit=c942a356df5f959e064589cef79e3c8e3cdb0f50`, e o sha256 `98e7f94dac48800af0ee3bc95868663e1a549efbd0bc587c46db1dcafc688094` é igual na cópia, no pin e no `git show` do servidor (`cmp` idêntico). O `README.md` cita o commit novo. `gradlew` e `gradle/wrapper/` iguais entre os pins.
  - **SDK:** 415 `operationId` amarrados a métodos gerados, com as classes novas `MaintenanceApi`, `PaymentsApi` e `ReportingApi`, sem código à mão. O `PATCH` único continua o `adjustAssignmentPlan`. **Tipos gerados (nota para a M6 E08 e a E13):** as 8 operações `…/csv` e `…/xlsx` retornam `HttpResponseTyped<Any>` (por exemplo, `ReportingApi.getDayPanelCsv` e `getDayPanelXlsx`), nem `String` nem binário, e a tela que as consumir vai precisar decidir como ler o corpo. `expectedArrivalTime` é `Option<String?>` em `ReservationChangeRequest` e em `ReservationResponse`.
  - **Webhook Pix:** o `SdkPaymentsWebhookTest` prova que `receivePixWebhook` declara só `paymentsWebhookToken` e que é a única operação do contrato com esse esquema, com piso no leitor (415 blocos, os 10 `security:`). O `PaymentsWebhookBoundaryTest` prova que nenhum fonte de `core/src/main` o referencia.
  - **ADR 0016:** `ReservationChangeInput` ganhou `expectedArrivalTime: String?`, sem padrão, e `BookingsFacade.changeRequestOf` manda `Option.Some(valor)`. Os testes de corpo provam o valor (`"14:30:00"`), o `null` explícito e os outros campos iguais aos de antes. O `ReservationChangeState` reenvia a hora da leitura corrente, inclusive depois de um `412` com releitura (o `ETag` e a hora vêm da mesma leitura). Ao vivo, a `LiveExpectedArrivalCheck` grava a hora, altera pelo state holder real só os pedidos especiais e lê a hora igual. Uma mutação que apaga a hora a fez reprovar ao vivo (`expected Some(14:30:00) but was Some(null)`), o que confirma que o servidor apaga a hora quando recebe `null`. O histórico mostra "hora prevista de chegada".
  - **Auditoria dos `PUT` do `core`** (`PutBodyCompletenessTest`: as chaves do JSON enviado, no topo e aninhadas, iguais às `properties` do schema no contrato; fica vermelho sozinho quando um pin futuro acrescentar campo). Nenhum campo destes schemas é "mantém o atual".

    | `PUT` | Campos fora do `required` | Como vão |
    |---|---|---|
    | `updateCompany` | `address` (e `address.complement`), `billingEmail`, `contactName`, `email`, `municipalRegistration`, `phone`, `stateRegistration`, `tradeName`, `creditLimit` | `address` o lido; os outros o editado, em branco → `null` explícito |
    | `updateFolio` | `creditLimit`, `payerCompanyId` | o editado, `null` explícito |
    | `updateGuest` | `address` (e `complement`), `birthDate`, `companyId`, `dietaryRestrictions`, `email`, `gender`, `genderDescription`, `nationality`, `notes`, `phone`, `residenceCountry`, `socialName`, `preferences` (`bed`, `floor`, `pillow`), `vip` | o editado, em branco → `null` explícito; `vip` e `preferences` sempre |
    | `recordGuestSensitiveData` | `disability`, `raceColor` | o editado; vazio → `null` explícito (a leitura nunca devolve esses dados) |
    | `changeReservation` | `expectedArrivalTime`, `specialRequests` | **corrigido:** a hora vai com o valor lido, inclusive `null` (antes `Option.Undefined`, que apagava a hora); os pedidos vão com o valor editado |
    | `updateTrace` | `assigneeUserId` | **corrigido:** o lido, inclusive `null` (antes o nulo ia omitido; pelo contrato, o efeito no servidor é o mesmo) |
    | `demo-seed`, fora da regra | `updateHotel` (`cadastur`, `logoFileId`, `municipalRegistration`, `address.complement`), `updateHotelTaxSettings` (`tourismFeePerPersonNight`), `iam.updateRole` (`grants[].limits[].max` e `unlimited`), `iam.setUserRoles` (nenhum) | configuração inicial de banco novo (ADR 0016, último parágrafo) |
  - **Catálogo de erros:** de 426 para 450 códigos, com 24 novos e mensagem pt-BR: `FILE_ALREADY_ATTACHED`, `PAYMENT_PIX_NOT_CONFIGURED`, `PAYMENT_PROVIDER_ENVIRONMENT_NOT_ALLOWED`, `PAYMENT_PROVIDER_NOT_FOUND`, `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE`, `PAYMENT_PROVIDER_SETTINGS_INCOMPLETE`, `PAYMENT_REQUEST_INVALID_TRANSITION`, `PAYMENT_REQUEST_NOT_FOUND`, `RECEIPT_REQUEST_METHOD_NOT_SUPPORTED`, `RECEIPT_REQUEST_NOT_FOUND`, `RECEIPT_REQUEST_NOT_UNALLOCATED`, `REPORT_PERIOD_INVALID`, `UNKNOWN_AREA`, `UNKNOWN_FILE` e os 10 `WORK_ORDER_*` (`ASSIGNEE_INACTIVE`, `ATTACHMENT_INVALID`, `ATTACHMENT_NOT_FOUND`, `LOCATION_INACTIVE`, `LOCATION_INVALID`, `LOCATION_LOCKED`, `NOT_FOUND`, `NOT_ROOM`, `ROOM_ALREADY_BLOCKED`, `TRANSITION_NOT_ALLOWED`).
  - **Ambiente:** `down.sh -v` removeu só o `zeny-front` (5 contêineres, 4 volumes e a rede `zeny-front_*`); os contêineres de outros projetos não foram tocados. `up.sh` subiu do zero em 184 s, com o build da imagem `zeny-hotel-manager:c942a356df5f`, e com readiness `{"status":"UP"}`. Houve uma segunda recriação, em 33 s. No `api` não há variável `PAYMENT`, `FNRH` nem `FAKE`.
  - **Seed:** "Concluído em 9,0 s" (e 9,5 s na segunda recriação), com os segredos de `.server/` reaproveitados (modo 600, conferidos sem imprimir).
  - **`smokeTest`:** 1 teste, 0 pulados, 0 falhas.
  - **Verificações ao vivo:** todas passaram, sem nenhuma pulada: as 29 `Live*Check` do `app`, a nova `LiveExpectedArrivalCheck`, a `LiveRealtimeCheck` do `core` e as 7 do `demo-seed`. A queda do servidor (`ZENY_LIVE_OUTAGE`) rodou sem intervenção e deu 1/0/0: o `api` respondeu em 20,0 s, e o `Live` voltou 14,0 s depois da escrita. Nenhuma escrita do front foi recusada, e não houve conserto de produção. Duas verificações estavam velhas desde a M5 E01 e foram corrigidas, porque esperavam a área Hóspedes "em breve": a `LiveServerCheck` (`0c8b544`) e a `LiveServerAtaqueCheck` (`6801481`).
  - **Ordem entre as verificações** (nota nova para quem roda a lista):
    - rode a `LiveRegistrationCardCheck` antes da `LiveCheckInCheck` ou depois da `LiveStayActionsCheck`. Logo depois da `LiveCheckInCheck`, ela pega uma hospedada cujo titular não está na estadia, e reprova;
    - rode as verificações do `demo-seed` logo depois do seed, ou depois de recriar. Depois da `LiveCheckOutCheck`, a `LiveBookingCheck` acha 6 hospedados em vez de 7;
    - valem também as notas da E04.
  - **Pix e provedores no `zeny-front`** (notas para a M7 E14 e a E15):
    - `GET /api/v1/payment-providers/{FAKE_PSP|MANUAL}/status` dá `404 PAYMENT_PROVIDER_NOT_FOUND`;
    - `POST /api/v1/folios/{folioId}/receipt-requests` dá `422 CASHIER_SHIFT_REQUIRED` sem turno aberto e `422 PAYMENT_PIX_NOT_CONFIGURED` com turno: o turno é conferido antes do provedor;
    - a lista de pedidos dá 200, com `items` vazia.
  - **Papéis semeados** (notas para a M6 E12, a M6 E13 e a M7 E14):
    - o Gerente tem `maintenance.workorders.*`, `payments.integration.manage` e os 5 `reporting.*.read`, sem `payments.settings.manage`, que só o Administrador tem;
    - a Recepcionista tem `maintenance.workorders.{read,request}`, `reporting.dashboard.read` e `reporting.pending.read`;
    - a Governanta tem `maintenance.workorders.{read,request}`, `reporting.dashboard.read` e `reporting.housekeeping.read`;
    - o papel do modelo Manutenção existe, criado pelo servidor, mas **o seed não tem usuário com ele**.
  - **Revisão de `tools/server-env/`:** `git diff --stat 8c563cda0575 c942a356df5f -- docker/ gradlew gradle/wrapper/` no servidor mostra só os 12 arquivos de `docker/gate/`. O `compose.yaml`, o `.env.example` e o `Dockerfile` não mudaram, e o `application.yaml` ganhou só `zeny.payments.*`, com os valores no próprio arquivo.

    | Arquivo | Resultado | Motivo |
    |---|---|---|
    | `compose.override.yaml` | sem mudança | O `compose.yaml` do servidor é igual. `config --images` dá `zeny-hotel-manager:c942a356df5f`, e o override fica no projeto `zeny-front`, em `127.0.0.1:8088`, sem `FAKE_PSP` nem `fnrh-mock`. |
    | `up.sh` | sem mudança | Subiu do zero duas vezes, com readiness `UP`. |
    | `down.sh` | sem mudança | Só `-p zeny-front`. |
    | `package.sh` | sem mudança | Copia a árvore para `server/`, o que inclui `docker/gate/`, mas nada fora de `server/` cita o gate. O pacote foi regenerado no fechamento. |
    | `save-images.sh` | sem mudança | Lê só as `image:` do `compose.yaml`, que não mudou. Nenhum arquivo novo de `docker/gate/` tem `image:`. |
    | `gen-env.sh` | sem mudança | Não há segredo novo. |
    | `lib.sh` | sem mudança | Extraiu o commit fixado e conferiu o `contract_sha256`. |
    | `.env.example` | sem mudança | As 21 chaves são iguais, e na mesma ordem, às de `docker/.env.example` em `c942a356df5f`. |
    | `LEIA-ME.md` | sem mudança | Os comandos, as variáveis do seed e a nota das 03:00 continuam valendo, e nada roda o gate. |

    **O pacote e o `LEIA-ME` nunca rodam o gate do servidor.** A regressão `tests/test_package_gate_etapa_ataque.sh` cobre agora os 7 arquivos novos ou mudados do gate: presença só em `server/docker/gate/` e na âncora, e a busca no `LEIA-ME`, com mutantes provados.
  - **Testador de etapa** (`testador`, opus): verde, sem defeito de produção.
    - `eb5f589`: o leitor do contrato do `PutBodyCompletenessTest` recusa `$ref` ou `allOf` com `properties` irmãs, em vez de ler de menos.
    - `69c6f80`: o leitor de `security:` do teste do webhook tem piso.
    - `71cd5eb`: a regressão do gate cobre os arquivos novos no pacote.
    - `ae8652c`: a `LiveExpectedArrivalCheck` percorre a janela em ordem, sem sorteio.
    - `d83e533`: `ReservationChangeArrivalTimeEtapaAtaqueTest`. A hospedada reenvia a hora lida. O `412` cuja releitura perdeu a hora reenvia `null` com o `ETag` novo. A hora lida não transforma o "Nada mudou." em envio.
    - Não atacado: a recriação do ambiente, que já tinha sido feita na Task 3.
  - **Gate do projeto:**
    - em `6801481`: `./gradlew build` com BUILD SUCCESSFUL, e `tests/run.sh` com 77 arquivos e 0 falhas;
    - em `e8e50e4`: o mesmo. O único arquivo com casos pulados é o `test_gen_env_ataque.sh` ("busybox ausente"), que já pulava antes.

    O gate no HEAD integrado está no relatório do lote.
  - **Scanner:** `osv-scanner scan source -r --no-ignore .` leu os 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes) e deu "No issues found". O diff não muda dependência, catálogo, plugin nem lockfile.
  - **Verificação mecânica** (`check_test_integrity.py --base 1310956`): exit 1. A revisão final julgou todos os itens justificados:
    - 3 `ASSERCAO_REMOVIDA`: a contagem 426 → 450 do `ErrorCatalogTest`, a contagem 376 → 415 do `SdkAttackTest` (trocada pelo dono, o testador) e o `assigneeUserId` ausente, invertido pelo ADR 0016 e trocado por duas asserções mais fortes;
    - 4 `SEM_SOUL` nos commits de documento do orquestrador (`ebf7d21`, `5c59c74`, `a08b99a` e `a3caa29`). A linha `Soul: orquestrador` está no corpo, mas uma linha em branco a separa do `Co-Authored-By`, e por isso o git não a lê como trailer.
  - **Servidor só leitura:** `status --porcelain` vazio antes e depois. Do `worktree list`, só o `roadmap/m7-pagamentos-fiscal` mudou (`7e5436e` → `02f4714`), pelo orquestrador do servidor.
- **Revisão final** (`revisor-seguranca`, opus, `1310956..6801481`): **aprovada com ressalvas**, 0 Críticos.
  - **I1:** dois relatórios do workspace do SDD (`task-1-testador-report.md` e `task-2-testador-report.md`) tinham entrado no branch por `add -f`. Saíram do Git em `e8e50e4`, sem segredo no conteúdo.
  - **Menores:** a citação errada de linha no ledger; e o `lateinit` no `finally` da `LiveExpectedArrivalCheck`, que escondia o erro original e foi corrigido em `ad7b65c`. As lacunas de teste das revisões de fatia foram fechadas pelo testador de etapa.
  - **Re-revisão escopada** (`6801481..e8e50e4`, opus): limpa. Todos os achados foram resolvidos, e os testes novos do testador mordem.
  - **Sugestões que ficaram:**
    - o `EXPECTED_OPERATIONS = 415` do `SdkPaymentsWebhookTest` repete o pin do `SdkAttackTest`;
    - um `$ref` ao lado de `allOf` sem `properties` ainda segue só o `$ref`;
    - o `updateCompany` reenvia o `address` como veio. Uma leitura sem a chave `complement` a mandaria ausente, mas hoje o servidor serializa `null`. Normalize quando uma etapa tocar a `CompaniesFacade`;
    - a mensagem de `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE` ficou curta por limite de linha. Revise na M7 E14.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Rótulo do histórico em minúsculas** ("hora prevista de chegada"), no estilo da lista de `ReceptionText.fieldLabels`, e não "Hora prevista de chegada", como a spec escreve.
  2. **A `LiveExpectedArrivalCheck` reaproveita o opt-in `ZENY_LIVE_BOOKING`**, sem variável nova no `app/build.gradle.kts`. Ela roda sempre junto da `LiveBookingFlowCheck` e cria uma reserva de ensaio a cada execução (`R-2026-000019` e `R-2026-000020` ficaram na demo do notebook).
  3. **Os 4 commits de documento do orquestrador sem trailer reconhecido não foram reescritos**, para não mudar SHAs que o ledger e as revisões citam.
- **Notas para a próxima etapa:**
  - **Pacote do Windows:** regenerado em `build/demo-package/` no fechamento, sobre o HEAD integrado (`VERSAO.txt`: `server_commit=c942a356df5f…`), com as imagens salvas de novo. Ele substitui o pacote da M5 E05 e leva também o `roteiro-m5.md`. A etapa entrou na lista "Validações acumuladas no Windows" do README como item 8.
  - **A demo do notebook ficou com as escritas das verificações** (reservas de ensaio, turno, caução). Recrie no dia do roteiro (regra 5).
  - **M6 E12:** o seed precisa de um usuário com o modelo Manutenção para o roteiro. A OS e o `PUT` dela seguem o ADR 0016: `assigneeEmployeeId`, `dueAt` e `thirdPartyName` "nulo ou omitido retira". Acrescente o `PUT` ao `PutBodyCompletenessTest`.
  - **M6 E08 e E13:** as exportações CSV/XLSX vêm como `HttpResponseTyped<Any>`.
  - **M7 E14 e E15:** veja acima as respostas do `zeny-front` sem provedor e a ordem das recusas (turno antes do Pix).
  - **Servidor:** o `run-gate.sh` e o `lib-roteiro.sh` novos recusam só o projeto `zeny`, não o `zeny-front`. Quem rodar o gate à mão com `-p zeny-front` derrubaria a demo. Nada do front os roda, e o pacote os leva só dentro de `server/`. É candidato a pedido `PF-NN` se um dia o front precisar do gate.

---

## E06 — Sincronizar com o servidor em `db424c51c752` (rodada 6) — #em-andamento

**Objetivo:** o front passa a apontar para a `main` do servidor em `db424c51c7525c6542fd3daff1b63e26f93f4fdc`. O pin e a cópia do contrato são trocados, e o SDK é regenerado com as 426 operações. O catálogo de erros cobre os códigos novos, e o webhook do terminal é caracterizado fora do `core`, como o do Pix. O `tools/server-env/` é refeito para o compose novo do servidor, que passou a ser o de produção (migração separada, três papéis de banco, backup, métricas e alertas), pela regra do [ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md), item 1. Ao fim, o `smokeTest` e as verificações ao vivo passam contra o servidor novo, e o M8 pode começar.

**Por que agora:** a regra 3 de `docs/roadmaps/README.md` manda sincronizar antes de um marco novo, e o M8 ([roadmap](roadmap-m8-pagamentos-fiscal-restaurante.md)) tem esta etapa como pré-requisito (regra 10). O servidor novo traz o cartão integrado, a devolução Pix, o token de cartão e a simulação do expurgo, e a VPS da inauguração roda um servidor posterior ao pin atual.

**Quando começa:** já. Até 2026-11-30 a etapa esperava 2026-12-04; a regra 9 do README, revista pelo usuário em 2026-11-30, a liberou antes da inauguração, com a tag de inauguração móvel.

**Dependências:** E05. A E05 está `#em-andamento`, "Aguardando o Windows", e conta como concluída pela regra 7 do README, como nas rodadas 4 e 5. O handoff registra que a base ainda não foi validada no Windows.

**Contexto (análise de 2026-11-30, `claude --agent arquiteto`, rodada automática):**

- **Pré-voo:** `tools/server-drift.sh` deu **aditivo (código 11)** em 2026-11-30, com o Docker ligado. O pin `c942a356df5f` está 248 commits atrás da `main` (`git log --oneline c942a356..main | wc -l`). O script listou o ambiente do servidor alterado (`docker/backup/`, `docker/caddy/`, `docker/compose.yaml`, `docker/compose.prod.yaml`, `docker/gate/`, `docker/postgres/`, `docker/prod/`, `docker/prometheus/`, `docker/storage/`) e pediu "Revise tools/server-env/ na próxima rodada". O `oasdiff changelog --level info` deu 22 mudanças: 0 `error`, 0 `warning` e 22 `info`.
- **Servidor**, de `c942a356df5f` a `db424c51c752` (merges `9e31b49`, `5d0a815`, `1ee60bd` e `db424c5` da M7 dele; `e252453`, `7e2254b`, `ab32050`, `2c4519e`, `ac3b308`, `5546f86`, `28c8209` e `1772346` da M8 dele):
  - **M7 do servidor (pagamentos), concluídas no intervalo:** E16 (devolução Pix no provedor), E17 (reembolso integrado na conta), E21 (guarda de PAN), E03 (cartão TEF), E18 (Smart POS pelo provedor), E22 (webhook do terminal e Smart POS na conta), E20 (token de cartão para garantia) e E19 (pré-autorização e captura TEF, só no `payments`: os endpoints saem na E04 dele).
  - **M8 do servidor (inauguração), concluídas no intervalo:** E10 (backup contínuo), E11 (ambiente de produção na VPS), E14 (migrações fora da `api`), E16 (expurgo dos dados sensíveis da FNRH), E17 (cadeia de dependências), E18 (alertas), E19 (pendências da FNRH agrupadas com a integração desligada) e E20 (correções da verificação de 28/11).
  - **Fora deste pin:** do M7 dele, a E24 (estorno de cartão), a E23 (pré-autorização no Smart POS), a E04 (caução integrada), a E05 (conciliação), o fiscal (E06 a E08) e os adaptadores reais (E09 a E11, `#bloqueada`); do M8 dele, o PDV e o restaurante (E01 a E06) e o channel manager (E07 a E09). Ficam para as próximas rodadas.
- **Contrato**, pelo diff estrutural de `git show <commit>:api/openapi.yaml` entre os dois commits e pelo oasdiff:
  - **Operações:** de 415 para 426. Nenhuma saiu. As 11 novas:
    - **`billing`** (6): `GET /api/v1/card-terminals`; `POST /folios/{folioId}/receipt-requests/{receiptRequestId}/card-result`; `/folios/{folioId}/refund-requests` (lista, pedido, leitura e `allocate`);
    - **`reservations`** (3): `/reservations/{id}/card-tokens` (lista, registro) e `…/{tokenId}/remove`;
    - **`guests`** (1): `GET /guests/sensitive-data-purge/simulation`;
    - **`payments`** (1): o webhook `POST /payments/webhooks/{code}/terminal`, com o esquema `paymentsWebhookToken`, chamado pelo provedor.
  - **Operações existentes que mudaram** (todas compatíveis):
    - `POST /folios/{folioId}/receipt-requests` ganhou o campo opcional `card` (`mode` `TEF` ou `SMART_POS` e `terminal`);
    - as respostas de `receipt-requests` (pedido, lista, leitura e `allocate`), de `payments` (lista, leitura, registro e `refund`) e da captura da caução (`…/card-pre-authorizations/{id}/capture`, em `payment.card`) ganharam o subobjeto opcional `card`;
    - `GET /reports/end-of-day-pending` ganhou o campo **obrigatório** `refundRequests` na resposta. O front lê essa operação desde a M6 E08.
  - **Schemas:** de 482 para 499, com 17 novos e nenhum removido. Nenhum campo entrou nos schemas dos `PUT` que o `core` usa (ADR 0016, item 6).
  - **Segurança:** nenhum esquema novo. O webhook do terminal usa o `paymentsWebhookToken` do Pix.
  - **Formas:** nenhum `oneOf` novo e nenhum `PATCH` novo.
  - **Códigos de erro novos:** cerca de 18, nas descrições: `CARD_AMOUNT_MISMATCH`, `CARD_NUMBER_NOT_ACCEPTED`, `CARD_REPORT_CONFLICT`, `CARD_TERMINAL_UNKNOWN`, `CARD_TOKEN_NOT_ACTIVE`, `CARD_TOKEN_NOT_FOUND`, `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`, `PAYMENT_CARD_TOKEN_INVALID`, `PAYMENT_INTENT_INVALID`, `PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED`, `PAYMENT_TEF_NOT_ENABLED`, `RECEIPT_REQUEST_NOT_CARD`, `RECEIPT_REQUEST_NOT_TEF`, `REFUND_REQUEST_NOT_FOUND`, `REFUND_REQUEST_NOT_INTEGRATED`, `REFUND_REQUEST_NOT_UNALLOCATED`, `RESERVATION_CARD_TOKEN_NOT_ALLOWED` e `UNKNOWN_PAYMENT`. Nenhum saiu. Quem dá o número exato é o `ContractErrorCodes` do `core`.
- **Comportamento novo, sem mudança no contrato** (capturas do brain `ZenyHotelManager - atualização m7-pagamentos-fiscal` E16 a E22 e `… m8-restaurante-distribuicao` E10, E11, E14, E16 e E19):
  - **Guarda de PAN:** texto que pareça um número de cartão (13 a 19 dígitos com Luhn) em qualquer campo de texto dos corpos de `billing`, `payments` e da caução do check-in dá `400 CARD_NUMBER_NOT_ACCEPTED`, no problema e no campo, sem eco. Isso alcança telas que o hotel já usa (recebimento manual, caução, observações da conta).
  - **Pendências da FNRH:** com a integração desligada, o fechamento grava uma pendência por tipo, em vez de uma por submissão. A tela de pendências do fechamento (M6 E08) mostra menos linhas.
  - **Expurgo dos dados sensíveis da FNRH** (raça/cor, deficiência e descrição do gênero), depois do prazo da Q-07 (30 dias), por um job semanal. O modo vem de `ZENY_GUESTS_SENSITIVE_DATA_PURGE_MODE`: `PURGE` no profile `local`, `SIMULATE` em produção. Permissão nova `guests.purge.simulate`, sugerida ao modelo do Gerente.
  - **Pagamentos desligados por padrão:** sem `allow-fake-provider`, `pix-provider`, `card-provider` e `tef.enabled` (este ligado só no profile `local`), o pedido de cartão dá `422 PAYMENT_TEF_NOT_ENABLED` ou `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`, e `GET /card-terminals` devolve a lista vazia.
- **`docker/` do servidor:** `git diff --stat c942a356df5f db424c51c752 -- docker/` mostra 52 arquivos. O que pesa no `zeny-front` está no [ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md), "Contexto": o `migrate`, o `db` construído com o pgBackRest, os serviços de backup, métricas e alertas, o profile `backup-target-local` e cerca de vinte variáveis novas no `.env.example`, várias delas segredos obrigatórios.
- **Pedidos ao servidor:** de PF-01 a PF-11, nenhum foi atendido com citação. Nenhuma captura do brain cita "atende PF-NN", e nenhum commit do intervalo nem documento da `main` do servidor cita um `PF-NN`. O PF-09 foi atendido sem citação, na seção "Depois do ensaio geral: limpar o banco e a data operacional da abertura" de `docs/operacao/implantacao.md` do servidor (commit `62e5c25`). Entram o PF-12 e o PF-13 ([`docs/pedidos-servidor.md`](../pedidos-servidor.md)).
- **Uso pelo front:**
  - **Telas existentes:** nada muda nesta etapa além das mensagens dos códigos novos. A tela de pendências do fechamento passa a receber `refundRequests`, que ela ainda não mostra (M8 E04).
  - **M8 ([roadmap](roadmap-m8-pagamentos-fiscal-restaurante.md)):** E01 (provedor falso no `zeny-front`), E02 (Smart POS e o cartão nos pagamentos), E03 (TEF), E04 (devolução Pix), E05 e E06 (tokens de cartão) e E07 (simulação do expurgo).
  - **Fora do desktop:** o webhook do terminal (`receiveTerminalWebhook`).

**Escopo:**

- **Pin e contrato:** `api/server-pin.properties` e `api/openapi.yaml` em `db424c51c752`, pelo mecanismo da E01.
- **SDK:** regenerar e compilar o contrato inteiro (ADR 0007, item 1). O teste de cobertura passa a amarrar as 426 operações.
- **Webhook fora do `core`:** caracterizar por teste que `receiveTerminalWebhook` declara só `paymentsWebhookToken` e que nenhuma fachada o chama, como a E05 fez com o `receivePixWebhook`.
- **`refundRequests` obrigatório:** a leitura das pendências do fechamento continua funcionando com o campo novo, por teste e ao vivo.
- **ADR 0016:** rodar o `PutBodyCompletenessTest` contra o contrato novo e registrar o resultado. A análise não achou campo novo nos `PUT` do `core`.
- **Catálogo de erros:** mensagens pt-BR para os códigos novos. A de `CARD_NUMBER_NOT_ACCEPTED` diz que o texto parece um número de cartão e que o sistema não aceita número de cartão, sem repetir o valor.
- **Ambiente** (ADR 0018, item 1): refazer `tools/server-env/` para o compose novo:
  - o override, o `up.sh`, o `down.sh`, o `gen-env.sh` (segredos novos), o `.env.example`, o `save-images.sh` (as imagens que sobem, inclusive `zeny-postgres`), o `package.sh` e o `LEIA-ME.md`;
  - o `zeny-front` sobe o mínimo, pela regra do ADR, com o modo do expurgo explícito;
  - estender as regressões de `tests/` aos arquivos novos do `docker/` do servidor (o pacote e o `LEIA-ME` nunca rodam o gate nem os procedimentos de produção do servidor);
  - registrar no handoff, arquivo por arquivo e serviço por serviço, o resultado e o motivo.
- **Subir e empacotar:** `zeny-front` em `db424c51c752` do zero (`down.sh -v` antes) e regenerar `build/demo-package/`, com as imagens.
- **Verificação:** o `smokeTest` e todas as verificações ao vivo existentes (`Live*Check` do `app`, do `core` e do `demo-seed`, do M1 ao M7), contra o `zeny-front` recriado e semeado.
- **Pedidos:** `docs/pedidos-servidor.md` sem mudança de estado.

**Fora de escopo:**

- todas as telas novas (M8);
- ligar o `FAKE_PSP` ou o mock do provedor no `zeny-front` (M8 E01, ADR 0018, item 2);
- mostrar `refundRequests` nas pendências do fechamento (M8 E04);
- o pacote de produção (`tools/prod-package/`), salvo se a troca do pin o quebrar. Ele só muda o servidor fixado no `VERSAO.txt`;
- disparar um fechamento manual no ambiente da etapa;
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [ ] `api/server-pin.properties` tem `commit=db424c51c7525c6542fd3daff1b63e26f93f4fdc`. O `sha256sum api/openapi.yaml` é igual ao `contract_sha256` e ao hash de `git -C /home/caio/repos/ZenyHotelManager show db424c51c752:api/openapi.yaml`. A análise mediu `a72baa11927067bc76d8899e260c72878e72d842c750cb7c62840bf141a3aef7`.
- [ ] `tools/server-drift.sh` sai com "igual" (código 0) logo após a troca, se a `main` do servidor ainda estiver em `db424c51c752`. Se ela tiver andado, a saída vai para o handoff, e o pin fica em `db424c51c752`.
- [ ] O SDK compila as 426 operações sem código à mão, e o teste de cobertura amarra os 426 `operationId` a métodos gerados.
- [ ] Um teste caracteriza `receiveTerminalWebhook` com o esquema `paymentsWebhookToken`, e nenhuma fachada do `core` o chama.
- [ ] Um teste da fachada das pendências do fechamento lê uma resposta com `refundRequests` (vazia e com um item) sem erro, e a verificação ao vivo da M6 E08 passa contra o servidor novo.
- [ ] O `PutBodyCompletenessTest` passa contra o contrato novo, e o handoff diz se algum `PUT` do `core` ganhou campo.
- [ ] O teste do catálogo de erros cobre todos os códigos do contrato novo, com mensagem pt-BR. A mensagem de `CARD_NUMBER_NOT_ACCEPTED` não traz o valor enviado (teste).
- [ ] `./gradlew build` e `bash tests/run.sh` verdes, e `./gradlew ktlintCheck detekt` verde.
- [ ] `zeny-front` sobe do zero em `db424c51c752` com readiness `UP`, sem tocar em outro projeto compose, e o `smokeTest` passa contra ele. O handoff lista os serviços que subiram, os que ficaram fora e o motivo de cada um (ADR 0018, item 1).
- [ ] `gen-env.sh` gera todos os segredos que o compose novo exige, e nenhum valor de segredo entra no Git nem no log (teste de `tests/`).
- [ ] Todas as verificações ao vivo existentes passam contra o `zeny-front` recriado e semeado. O handoff lista cada uma, com o resultado e o que foi corrigido, se algo foi.
- [ ] O pacote de `build/demo-package/` sobe seguindo só o `LEIA-ME` (no notebook, num diretório limpo), com as imagens salvas.
- [ ] Nenhuma tela que o hotel já usa muda de comportamento, salvo as mensagens dos códigos novos. O handoff lista as mensagens que podem aparecer em telas existentes (`CARD_NUMBER_NOT_ACCEPTED` no recebimento manual, na caução e nas observações).
- [ ] O handoff registra a condição para a produção: a atualização do hotel que levar esta etapa exige o servidor da VPS em `db424c51c752` ou depois, porque `refundRequests` é obrigatório na leitura das pendências.
- [ ] O usuário executou o roteiro acumulado no Windows com o pacote desta etapa, ou um mais recente, e aprovou. Pela regra 7 do README, essa validação entra na lista "Validações acumuladas no Windows" e não para o lote.
- [ ] O repositório do servidor fica igual antes e depois (`status --porcelain` e `worktree list`).

**Validação obrigatória:**

- `tools/server-drift.sh` → "igual" (ou o registro da defasagem nova).
- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` contra `zeny-front` em `db424c51c752` → verde.
- As verificações ao vivo `Live*Check` contra o mesmo ambiente → verdes.
- Roteiro acumulado executado pelo usuário no Windows (regra 7).

**Revisão humana:** sim. A etapa troca o servidor da build de demonstração e refaz o ambiente, e só o usuário executa o roteiro acumulado no Windows. A parada no Windows não segura o lote: a etapa fica "Aguardando o Windows" e entra na lista acumulada.

**Notas para o plano:**

- **Três fatias naturais:** pin, SDK e catálogo; o ambiente novo; a subida, as verificações ao vivo e o pacote. O ambiente é a parte grande. Se ele não couber numa fatia, o orquestrador divide a etapa, como fez com etapas do M4 e do M5.
- **Revisão de arquitetura obrigatória:** a etapa aplica o ADR 0018 e muda uma peça de runtime (o compose do `zeny-front`).
- **Compose novo:**
  - o `db` depende do `backup-target-certs`, que só existe no profile `backup-target-local`, e tem `archive_command` do pgBackRest. Confira, no `docker compose config` do commit fixado, o menor conjunto que sobe a `api` com readiness `UP`, e se a cadeia do backup pode ficar de fora sem editar o compose do servidor;
  - a `api` depende de `migrate: service_completed_successfully`. Um volume criado por um pin anterior não migra (o servidor manda recriar o banco), então `down.sh -v` antes;
  - o `.env.example` novo diz quais variáveis vazias impedem a subida. O `gen-env.sh` continua autocontido (H4 deste roadmap).
- **Memória:** meça o uso dos contêineres no notebook (`docker stats --no-stream`) e registre. Um Gradle por vez, como nas rodadas anteriores. O orquestrador do servidor pode estar ativo.
- **Expurgo:** deixe o modo explícito no override. A demonstração recria o banco no dia (regra 5), então o `PURGE` do profile `local` não apaga nada dela. Mesmo assim, o modo escolhido vai para o handoff.
- **Seed:** confira se o papel Gerente semeado recebe `guests.purge.simulate` e registre, para a M8 E07.
- **Ordem das verificações ao vivo:** valem as notas das E04 e E05. Rode as do `demo-seed` logo depois do seed.
- **Lista do README:** esta etapa entra na lista "Validações acumuladas no Windows" como a próxima entrada, com o pacote dela, que roda neste servidor.
- **Produção:** a build do hotel sai da tag `inauguracao-2026-12-03`, que acompanha a `main` verde até a linha de corte (regra 9 do README, "Tag de inauguração móvel"). Esta etapa só entra nela se o pin novo (`db424c51c752`) for ancestral da tag de inauguração do servidor; senão, a tag fica no merge anterior que cumpre a regra, e o handoff registra isso.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O ambiente novo não cabe no notebook.** Meça e registre. Se o mínimo do ADR 0018 ainda não couber, pare e relate: reduzir mais exige editar o compose do servidor, o que o ADR 0003 não permite.
- **Uma verificação ao vivo quebra no servidor novo.** É o que a etapa procura. Corrija a fachada, com teste, e registre no handoff.
- **A guarda de PAN recusa um texto que a demo usa** (observação ou referência com muitos dígitos no `demo-seed`). Ajuste o seed e registre.
- **A `main` do servidor anda de novo durante a etapa.** O pin fica em `db424c51c752`, o analisado, e a próxima rodada trata o resto.

**Evidências e handoff:**

- **Estado (2026-12-01): `#em-andamento`, "Aguardando o Windows".** A construção, o testador de etapa, a revisão final e a correção estão limpos, e a etapa foi integrada na `main`. Pela regra 7 do README (e pela regra 10, para as etapas mecânicas), a única pendência é o usuário executar o roteiro acumulado no Windows com o pacote desta etapa; é o item 12 da lista "Validações acumuladas no Windows". Para a escolha da próxima etapa e para o pré-requisito do M8, esta etapa conta como concluída: **o M8 pode começar pela M8 E01.** A base (E04 e E05) ainda não foi validada no Windows. A aprovação lá fecha a etapa `#concluida`; uma reprovação a reabre com uma rodada de correção.
- Plano: [`docs/superpowers/plans/2026-12-01-m0-sincronizacao-e06.md`](../superpowers/plans/2026-12-01-m0-sincronizacao-e06.md). Revisão de arquitetura (`revisor-arquitetura`, opus): rodada 0 aprovada com notas, 0 Críticos; corrigido sem re-revisão (I1–I6, I8 e os Menores aplicados; I7 não aplicado por ruling e depois acrescentado pela revisão final).
- Commits (`roadmap/m0-sincronizacao`, `MERGE_BASE` `62322149`): Task 1 `6558cb7..107ac4a` (pin, SDK, catálogo, webhook do terminal, `refundRequests`); Task 2 `107ac4a..dc789bf` (`tools/server-env/` no compose novo); Task 3 `dc789bf..68281db` (imagens, pacote, `LEIA-ME`, roteiros, regressão ao vivo); adaptação do testador `e8b2870..1677bcf`; testador de etapa `fe73bd1`; correção `3a82512` (desenvolvedor), `7daa356..086cbb8` (testador).
- Revisão final (`revisor-seguranca`, opus, sobre `62322149..1677bcfb`): **aprovado com ressalvas**, 0 Críticos. I1 (`Riscos:` sem autorização, pela reescrita dos oráculos do Recepcionista) e I2 (as flags de log sem PII do `db` passaram ao override sem teste) corrigidos pelo testador: a UI do Recepcionista não alcança escrita de Gestão, o servidor recusa com 403 a escrita de Gestão dele (ao vivo), e o `command` do `db` do front é comparado com o do pin. Menores M1, M3, M4 e M6 corrigidos; M2, M5 e M7 na dívida. Integridade (`--base 62322149`): exit 1, 17 apontamentos, todos justificados pela revisora (constantes do contrato, oráculos mais fortes ou falsos positivos). Scanner: `osv-scanner -L` nos 6 `gradle.lockfile`, 1430 pacotes, "No issues found"; nenhuma dependência mudou.
- Critérios verificados:
  - Pin `commit=db424c51c7525c6542fd3daff1b63e26f93f4fdc`; `sha256sum api/openapi.yaml` = `contract_sha256` = hash do `git show` do servidor = `a72baa11927067bc76d8899e260c72878e72d842c750cb7c62840bf141a3aef7`.
  - Pré-voo: a `main` do servidor andou durante a etapa (`64ed501fa714` às 07h, `f63bf43` às 09h41, merge da E25 do M7 dele); `tools/server-drift.sh` deu **aditivo (código 11)** contra a `main`, e o pin ficou em `db424c51c752`, como manda a etapa.
  - SDK com as 426 operações; `SdkAttackTest` amarra os 426 `operationId`. `receivePixWebhook` e `receiveTerminalWebhook` são as duas únicas operações com `paymentsWebhookToken` (`SdkPaymentsWebhookTest`, `SdkTerminalWebhookTest` pelo `MockEngine`), e nenhum fonte do `core` as referencia (`PaymentsWebhookBoundaryTest`).
  - `EndOfDayFacade.pending()` lê `refundRequests` vazio e com um item; sem o campo (servidor anterior), nulo ou de tipo errado, falha como `ApiError.IncompatibleResponse`, sem exceção solta (testes do desenvolvedor e do testador). A `LiveEndOfDayCheck` passou contra o servidor novo.
  - `PutBodyCompletenessTest` verde: nenhum `PUT` usado pelo `core` ganhou campo.
  - Catálogo de 450 para 468 códigos, 18 mensagens pt-BR novas. A de `CARD_NUMBER_NOT_ACCEPTED` diz que o texto parece um número de cartão e que o sistema não aceita número de cartão, sem eco do valor (com espaços, hífens, no `detail`, no `errors[].message` e no `title`).
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`, com `ktlintCheck` e `detekt` no grafo do `build`): verde no fim da construção (`1677bcfb`: `BUILD SUCCESSFUL`; 85 arquivos, 0 falhas, 1 com casos pulados, o do busybox) e rodado de novo no HEAD integrado, antes do merge (vermelho não entra na `main`).
  - `zeny-front` sobe do zero em `db424c51c752` com readiness `UP`, sem tocar no projeto `zeny` (projeto, volumes e redes `zeny-front_*`, só a 8088 publicada, nenhuma imagem `:dev`). **Serviços:** sobem `db` (imagem `zeny-postgres:db424c51c752`, construída pelo Dockerfile do servidor), `migrate` (uso único, termina `Exited 0`), `storage`, `storage-init` (uso único), `api` (`zeny-hotel-manager:db424c51c752`) e `proxy`. **Ficam fora:** `backup`, `storage-mirror`, `prometheus` e `alertmanager` (serviços de operação, tirados pelo override com `profiles: !override [zeny-front-operacao]`) e `backup-target-certs`, `backup-target`, `backup-target-init` (profile `backup-target-local`; o `depends_on` do `db` neles é `required: false`). `COMPOSE_PROFILES` é zerado em `compose()` de `lib.sh`. **Arquivamento do WAL desligado** (`archive_mode=off` no `command` do `db` pelo override): com ele ligado e sem destino, `pg_stat_archiver` deu `failed_count=18`; desligado, `0/0` depois de 3 min. O `command` do override copia o do servidor no pin, com as flags de log sem PII, e um teste compara os dois (a próxima rodada que mudar o pin reconfere). **Expurgo:** `ZENY_GUESTS_SENSITIVE_DATA_PURGE_MODE=SIMULATE` (igual à produção; nenhum dado da demo é apagado). **Memória** (notebook com 39 GB): `api` 731 MiB, `db` 75 MiB, `storage` 318 MiB, `proxy` 11 MiB; `free -g` de 19 para 12 GB livres.
  - `gen-env.sh` gera os 10 segredos (5 novos: senha do superusuário do banco, cifra do backup, chaves do espelho e senha do destino simulado) sem imprimi-los, com modo 600; `up.sh` recusa um `.env` de pin anterior, nomeando as chaves que faltam, sem subir contêiner (testes de `tests/`).
  - Seed (13 a 19 s) e `smokeTest` (1 teste, 0 pulados) verdes. Verificações ao vivo: das 58 classes `Live*Check`, 56 passaram sem falha; `LiveServerCheck` e `LiveServerAtaqueCheck` falhavam por expectativas anteriores ao M7 (o Recepcionista vê Gestão por quatro permissões de leitura desde a M6/M7; os modelos de papel são iguais entre os pins) e passaram depois da adaptação do testador (2/0/0 e 11/0/0, com o 403 novo). Não rodados, pelo handoff deles: `LiveRoomMapCheck.recoversAfterApiRestart` (queda da api) e `LiveReportsCheck.closingTheDayArchivesTheDayReport` (fechamento manual). A `LiveLoadCheck` (sem seed) e a `LiveEndOfDayCheck` fecham o dia como parte do próprio teste; o ambiente foi recriado e semeado depois. A `LiveExpiringPreAuthorizationCheck` precisou da caução ativa registrada pela API, como nas rodadas anteriores. A `LiveFolioAccountCheck` falhou uma vez no grupo e passou sozinha (dívida).
  - Pacote: `package.sh` e `save-images.sh` salvam só as 4 imagens que sobem; num diretório limpo, seguindo só o `LEIA-ME` (`docker load`, `up -d`, com `ZENY_HTTP_ADDRESS=127.0.0.1`), a readiness deu `UP`. O `build/demo-package/` do checkout principal foi regenerado no fechamento (abaixo).
  - Telas existentes: nenhuma mudou de comportamento. Mensagens novas que podem aparecer nelas: `CARD_NUMBER_NOT_ACCEPTED` no recebimento manual, na caução do check-in e nas observações da conta (guarda de PAN do servidor).
  - **Condição para a produção:** a atualização do hotel que levar esta etapa exige o servidor da VPS em `db424c51c752` ou depois, porque `refundRequests` é obrigatório na leitura das pendências do fechamento (sem ele, a tela de pendências mostra a falha de resposta incompatível). O pin é ancestral da tag `inauguracao-2026-12-03` do servidor (conferido em 2026-12-01).
  - O papel Gerente semeado recebe `guests.purge.simulate` (o Administrador também; os outros não), para a M8 E07. `GET /api/v1/card-terminals` responde `200 []`.
  - `docs/pedidos-servidor.md` sem mudança.
  - Servidor: `git status --porcelain` vazio antes e depois; a `worktree list` mudou só pelos SHAs que o orquestrador do servidor avançou durante a etapa (`main` em `f63bf43`, `roadmap/m7-pagamentos-fiscal`); nenhuma sessão do front escreveu lá (só `rev-parse`, `show`, `diff`, `log`, `archive`).
  - Validação no Windows: pendente (item 12 da lista acumulada).
  - Integração e tag (regra 9): merge `f2ca5bd8` na `main` (árvore igual à de `e7bc8f2b`, gate verde: `BUILD SUCCESSFUL`; `tests/run.sh` 86 arquivos, 0 falhas). A tag `inauguracao-2026-12-03` foi movida de `74e8c604` para `f2ca5bd8`; passa a entrar nela a M0 E06 (`Revisão humana: sim`, ainda não revisada no Windows: **confira antes de implantar**, e implante na VPS o servidor `db424c51c752` ou posterior). O roteiro de inauguração ganhou a linha dela em "Entrou depois da base".
- Dívida (Importante aberto: nenhum):
  - M2 — `FieldError.message` do servidor aparece cru em telas de gestão (`app/.../management/SaveFailure.kt:41`, `ReservationChangeState.kt:444`, `QuoteState.kt:151`, `OutOfOrderFormState.kt:358`). O contrato garante a guarda de PAN sem eco; como defesa em profundidade, o `ProblemMapper` pode trocar a mensagem do `FieldError` `CARD_NUMBER_NOT_ACCEPTED` pela do catálogo. Sugestão: na M8 E02.
  - M5 — `LiveFolioAccountCheck.reopensAClosedFolioWithTheManagerApproval` falhou uma vez no grupo, logo depois da `LiveCashierCheck`, e passou sozinha: possível dependência de estado entre verificações.
  - M7 — `ZENY_DB_MIGRATION_PASSWORD` e `ZENY_DB_PASSWORD` são fixas no `.env.example` (anterior à etapa; o `db` não publica porta).
  - O comentário "seis `PUT`" do `PutBodyCompletenessTest` pode estar defasado desde a M7 (o `clientSecret` do provedor de pagamento já diz "mantém o atual").
- Decisões para o usuário (tomadas pela análise pela opção recomendada; revisáveis):
  1. **A execução espera 2026-12-04** (regra 9), embora a análise tenha sido escrita em 2026-11-30. Alternativa descartada: sincronizar antes da inauguração, o que mudaria a `main` às vésperas da build e da branch de correção. **Revista pelo usuário em 2026-11-30:** a etapa começa já, e a tag de inauguração móvel (regra 9) protege a build.
  2. **Serviços do `zeny-front` e provedor falso** pelo [ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md). O provedor falso entra na M8 E01, e não aqui, para esta etapa continuar mecânica.
  3. **`.server/seed-secrets.env` não foi realinhado** à senha do admin nova (o `gen-env.sh --force` gerou outra; a escrita nesse arquivo foi negada ao desenvolvedor, e o orquestrador não a contornou). O seed e as verificações ao vivo rodaram exportando `ZENY_SEED_ADMIN_PASSWORD` a partir da `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env` num subshell. **Ação do usuário:** copiar a senha nova para `ZENY_SEED_ADMIN_PASSWORD` em `.server/seed-secrets.env`, ou seguir com o mesmo mapeamento.
  4. **Arquivamento do WAL desligado no `zeny-front`** (`archive_mode=off` pelo override), em vez de subir a cadeia do backup com o destino simulado. Prós: menos serviços e imagens no notebook e no Windows (ADR 0018); `pg_wal` não cresce. Contra: o `command` do `db` copia o do servidor e precisa ser reconferido a cada pin (há teste). Revisável.
  5. **Expurgo em `SIMULATE`** no `zeny-front`, igual à produção. Alternativa: `PURGE`, o padrão do profile `local`; descartada porque nada da demo precisa ser apagado e `SIMULATE` não apaga dado de um ambiente que dure mais de 30 dias. Revisável.
  6. **Recepcionista vê "Gestão" no menu** por quatro permissões de leitura e pick-up (`fnrh.domains.read`, `fnrh.submissions.read`, `printing.jobs.read`, `reservations.blocks.pickup`), desde a M6/M7, não por este pin. Nenhuma ação de escrita fica alcançável (teste) e o servidor recusa (403). Decisão de produto: se a área deve ficar oculta para ele, a mudança é no app.
  7. **Design §6.4 e ADR 0003 desatualizados:** falam em "quatro imagens" (`api`, `db`, `storage`, `proxy`); agora sobem `migrate` e o `db` construído (`zeny-postgres`). Pedir ao arquiteto a atualização do texto (nota M7 da revisão de arquitetura).
- Notas para a próxima etapa:
  - A M8 E01 liga o `FAKE_PSP` e o mock no `zeny-front` (ADR 0018, item 2) sobre este ambiente: o override já tem a lista fixa de serviços em `ZENY_FRONT_SERVICES` (`lib.sh`) e o `COMPOSE_PROFILES` zerado; um serviço novo do front entra nessa lista e no `save-images.sh`.
  - A próxima rodada do M0 que mudar o pin reconfere o `command` do `db` no override (o teste de `tests/test_server_env_lib.sh` falha se o do servidor mudar) e a lista `ZENY_FRONT_SERVICES`.
  - A `main` do servidor já está além do pin (`f63bf43`, com a E25 do M7 dele): a próxima análise automática da rodada (regra 10) trata o resto.

---

## E07 — Sincronizar com o servidor em `28e69a9fb17e` (rodada 7) — #em-andamento

**Objetivo:** o front passa a apontar para a `main` do servidor em `28e69a9fb17e196a23a6db0b2b5633f674b619b3`. O pin e a cópia do contrato são trocados, e o SDK é regenerado com as 438 operações. O catálogo de erros cobre os códigos novos, e as telas existentes toleram os valores novos de enum e os campos opcionais novos sem mudar o que enviam. Ao fim, o `smokeTest` e as verificações ao vivo passam contra o servidor novo, o pacote de demonstração é regenerado, e as etapas da leva da rodada 7 do M8 (E09 a E16) podem começar.

**Por que agora:** a regra 3 de `docs/roadmaps/README.md` manda sincronizar antes das telas novas, e o M8 ([roadmap](roadmap-m8-pagamentos-fiscal-restaurante.md)) tem a etapa mecânica mais recente como pré-requisito (regra 10). O servidor novo traz a caução por cartão integrada (na conta, no check-in e no acerto antes do check-out) e o estorno de cartão, que a recepção usa no dia a dia (prioridade 1 do M8).

**Dependências:** E06. A E06 está `#em-andamento`, "Aguardando o Windows", e conta como concluída pela regra 7 do README (complemento da regra 10), como nas rodadas 4 a 6. O handoff registra que a base ainda não foi validada no Windows.

**Contexto (análise de 2026-12-03, `claude --agent arquiteto`, rodada automática):**

- **Pré-voo:** `tools/server-drift.sh` deu **aditivo (código 11)** em 2026-12-03, com o Docker ligado: "Ambiente do servidor sem mudanças" e "No breaking changes to report, but the specs are different". O pin `db424c51c752` está 93 commits atrás da `main` (`git log --oneline db424c51c752..main | wc -l`). O `oasdiff changelog --level INFO` deu 20 mudanças: 0 `error`, 0 `warning` e 20 `info`.
- **Servidor**, de `db424c51c752` a `28e69a9fb17e` (merges `64ed501`, `f63bf43`, `2f1b8bf`, `e611b1c`, `d0ca6ed` e `28e69a9` da M7 dele):
  - **M7 do servidor, concluídas no intervalo:**
    - E24 (cancelamento da order vencida e estorno Smart POS com aprovação) e E25 (estorno TEF em duas fases);
    - E23 (pré-autorização no Smart POS) e E26 (captura e liberação dela);
    - E04 (caução por cartão integrada na conta, TEF e Smart POS) e E27 (caução no check-in e no walk-in, caução Pix e acerto da caução antes do check-out).
  - **Fora deste pin:** do M7 dele, a E28 (renovação da caução no fechamento do dia), a E05 (conciliação), o fiscal (E06 a E08), a E12 e os adaptadores reais (E09 a E11, `#bloqueada`); do M8 dele, o PDV e o restaurante (E01 a E06) e o channel manager (E07 a E09). Ficam para as próximas rodadas.
- **Contrato**, pelo diff de `git show <commit>:api/openapi.yaml` entre os dois commits e pelo oasdiff:
  - **Operações:** de 426 para 438 (`grep -c '^      operationId:'`). Nenhuma saiu. As 12 novas:
    - **`billing`** (8): `/folios/{folioId}/card-authorization-requests` (lista e pedido), `…/{id}` (leitura), `…/{id}/capture`, `…/{id}/card-result`, `…/{id}/release`, `…/{id}/release-result` e `/folios/{folioId}/refund-requests/{refundRequestId}/card-result`;
    - **`frontdesk`** (1): `POST /reservations/{id}/deposit-settlement`;
    - **`payments`** (3): `GET /card-authorization-provider-requests`, `POST …/{id}/retry` e `POST …/{id}/dismiss`, com `payments.integration.manage`.
  - **Operações existentes que mudaram** (todas compatíveis):
    - `POST /reservations/{id}/check-in` e `POST /walk-ins` ganharam o campo opcional `deposit` na requisição e na resposta. É anulável e sem valor padrão, então fica `Option.Undefined` pela regra do [ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md), item 2: o corpo enviado hoje não muda;
    - as respostas de `refund-requests` (lista, pedido, leitura e `allocate`) ganharam o campo opcional `provider.expiresAt`, e `provider.sending` ganhou o valor `CLIENT_REPORT` (`x-extensible-enum`);
    - `PaymentProviderRequestResponse.operation`, lido pela tela "Pedidos ao provedor" da M7 E14, ganhou `CANCEL_TERMINAL_OPERATION` e `CAPTURE_TERMINAL_AUTHORIZATION` (`x-extensible-enum`). Hoje o `PaymentProvidersText` traduz só os três valores antigos;
    - **só no texto:** o reembolso manual (`refundPayment`) de recebimento com devolução integrada (Pix, cartão Smart POS e cartão TEF com o TEF ligado) dá `422 REFUND_REQUIRES_PROVIDER`; o encerramento da conta (`closeFolio`) também é impedido pela caução integrada ativa, com os ids em `cardAuthorizationRequestIds`; o check-out recusa o late já lançado pelo acerto com outro valor (`409 LATE_CHECK_OUT_ALREADY_POSTED`); o `card-result` dos pedidos de recebimento reporta também a captura TEF de uma caução.
  - **Schemas:** de 499 para 514, com 15 novos e nenhum removido. Nenhum campo entrou nos schemas dos `PUT` que o `core` usa (ADR 0016, item 6), e nenhum campo saiu do `required` nem entrou nele num schema existente (ADR 0014, item 4).
  - **Segurança e formas:** nenhum esquema de segurança novo, nenhum `oneOf` e nenhum `PATCH` novos.
  - **Códigos de erro novos:** cerca de 14, nas descrições: `CARD_AUTHORIZATION_EXPIRED`, `CARD_AUTHORIZATION_MODE_NOT_SUPPORTED`, `CARD_AUTHORIZATION_NOT_ACTIVE`, `CARD_AUTHORIZATION_REQUEST_NOT_FOUND`, `CARD_AUTHORIZATION_REQUEST_NOT_TEF`, `CARD_CAPTURE_EXCEEDS_AUTHORIZED`, `CARD_CAPTURE_IN_PROGRESS`, `CARD_RELEASE_IN_PROGRESS`, `DEPOSIT_SETTLEMENT_IN_PROGRESS`, `LATE_CHECK_OUT_ALREADY_POSTED`, `REFUND_PARTIAL_NOT_SUPPORTED`, `REFUND_REQUEST_NOT_TEF`, `REFUND_REQUIRES_PROVIDER` e o código de falha `TEF_REFUND_EXPIRED`. Nenhum saiu. Quem dá o número exato é o `ContractErrorCodes` do `core`.
- **Comportamento novo, sem mudança no contrato** (capturas do brain `ZenyHotelManager - atualização m7-pagamentos-fiscal` E24, E25, E23, E26, E04 e E27):
  - **Reembolso manual de recebimento integrado recusado:** no `zeny-front`, o "Reembolsar" de um Pix pelo provedor (M8 E04), de uma venda Smart POS (M8 E02) ou de uma venda TEF (M8 E03, com o TEF ligado) passa a dar `REFUND_REQUIRES_PROVIDER`. A mensagem tem de apontar o caminho: "Devolver pelo provedor" no Pix; no cartão, a M8 E14 traz a ação. No hotel, sem provedor, nenhum recebimento é integrado, e nada muda.
  - **Ordem das recusas da devolução:** as recusas do provedor (`PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED` e afins) passam a vir antes da aprovação, também no Pix da M8 E04.
  - **Smart POS vencido:** quando uma intenção Smart POS vence com a order já enviada, o servidor pede o cancelamento da order ao provedor (`CANCEL_TERMINAL_OPERATION`). O mock do `zeny-front` (M8 E01) não tem essa rota, e o pedido falharia na fila de pedidos ao provedor.
  - **Provedor falso:** o fio do `FAKE_PSP` (`FakePspTerminalWire` e `FakePspPaymentProvider`) ganhou a pré-autorização, a captura (`POST /v1/orders/{id}/capture`), o cancelamento e o estorno no terminal. O mock do `zeny-front` não os atende ainda: isso é a M8 E09.
  - **Configuração:** duas chaves novas no `application.yaml`, com padrão (`zeny.payments.smart-pos.pre-authorization-validity: P7D` e o horizonte de aviso das cauções no fechamento, `P1D`). Nenhuma variável de ambiente nova e nenhuma mudança em `docker/`.
- **Pedidos ao servidor:** de PF-01 a PF-14, nenhum foi atendido. Nenhuma captura do brain cita "atende PF-NN", e nenhum commit do intervalo nem arquivo mudado no servidor cita um `PF-NN`. O PF-12 ganha mais uma etapa que o espera (a caução Pix no check-in, [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 3). Nenhum pedido novo ([`docs/pedidos-servidor.md`](../pedidos-servidor.md), rodada 7).
- **Uso pelo front:**
  - **Telas existentes:** nada muda além das mensagens dos códigos novos e dos textos dos dois valores novos de `operation` na tela "Pedidos ao provedor".
  - **M8 ([roadmap](roadmap-m8-pagamentos-fiscal-restaurante.md), leva da rodada 7):** E09 (o provedor falso com a pré-autorização, a captura, o cancelamento e o estorno), E10 e E11 (caução integrada na conta, Smart POS e TEF), E12 (caução no check-in e no walk-in), E13 (acerto da caução antes do check-out), E14 (estorno de cartão), E15 (pedidos ao provedor das pré-autorizações) e E16 (roteiro e atualização do hotel), pelo [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md).

**Escopo:**

- **Pin e contrato:** `api/server-pin.properties` e `api/openapi.yaml` em `28e69a9fb17e`, pelo mecanismo da E01.
- **SDK:** regenerar e compilar o contrato inteiro (ADR 0007, item 1). O teste de cobertura passa a amarrar as 438 operações.
- **Corpos que não mudam:** por teste, o corpo do check-in e o do walk-in que o `core` envia hoje continuam os mesmos, sem `deposit` (ADR 0014, item 2).
- **Valores novos de enum:** a leitura dos pedidos de devolução tolera `sending` `CLIENT_REPORT` e `expiresAt` (teste), e a tela "Pedidos ao provedor" ganha os textos pt-BR de `CANCEL_TERMINAL_OPERATION` e `CAPTURE_TERMINAL_AUTHORIZATION`.
- **ADR 0016:** rodar o `PutBodyCompletenessTest` contra o contrato novo e registrar o resultado.
- **Catálogo de erros:** mensagens pt-BR para os códigos novos. A de `REFUND_REQUIRES_PROVIDER` diz que o recebimento entrou por um provedor integrado e que a devolução é pelo provedor ("Devolver pelo provedor"), sem prometer uma ação que a tela ainda não tem para o cartão.
- **Ambiente:** confirmar que o `tools/server-env/` serve ao pin novo sem mudança (o `docker/` do servidor não mudou; o teste do `command` do `db` em `tests/test_server_env_lib.sh` continua verde), subir o `zeny-front` do zero em `28e69a9fb17e` (`down.sh -v` antes) e regenerar `build/demo-package/`, com as imagens.
- **Verificação:** o `smokeTest` e todas as verificações ao vivo existentes (`Live*Check` do `app`, do `core` e do `demo-seed`, do M1 ao M8), contra o `zeny-front` recriado e semeado, com o provedor falso ligado.
- **Pedidos:** `docs/pedidos-servidor.md` sem mudança de estado.

**Fora de escopo:**

- todas as telas novas (M8 E09 a E16);
- as rotas novas do mock do provedor falso (M8 E09). Exceção: se uma verificação ao vivo existente quebrar porque o mock não responde ao cancelamento da order vencida, a etapa acrescenta só essa rota e registra no handoff;
- o pacote de produção (`tools/prod-package/`), salvo se a troca do pin o quebrar. Ele só muda o servidor fixado no `VERSAO.txt`;
- disparar um fechamento manual no ambiente da etapa;
- qualquer escrita no repositório do servidor.

**Critérios de aceite:**

- [ ] `api/server-pin.properties` tem `commit=28e69a9fb17e196a23a6db0b2b5633f674b619b3`. O `sha256sum api/openapi.yaml` é igual ao `contract_sha256` e ao hash de `git -C /home/caio/repos/ZenyHotelManager show 28e69a9fb17e:api/openapi.yaml`. A análise mediu `32fdf7b7dc69ac82709aa826a21b74dc0ceaea2f2a098a0881ca85dcb60ff070`.
- [ ] `tools/server-drift.sh` sai com "igual" (código 0) logo após a troca, se a `main` do servidor ainda estiver em `28e69a9fb17e`. Se ela tiver andado, a saída vai para o handoff, e o pin fica em `28e69a9fb17e`.
- [ ] O SDK compila as 438 operações sem código à mão, e o teste de cobertura amarra os 438 `operationId` a métodos gerados.
- [ ] Um teste da fachada prova que o corpo do check-in e o do walk-in não trazem `deposit` e são iguais aos de antes da troca.
- [ ] Um teste lê um pedido de devolução com `sending` `CLIENT_REPORT` e `expiresAt` sem erro, e a tela "Pedidos ao provedor" mostra texto pt-BR para `CANCEL_TERMINAL_OPERATION` e `CAPTURE_TERMINAL_AUTHORIZATION` (teste).
- [ ] O `PutBodyCompletenessTest` passa contra o contrato novo, e o handoff diz se algum `PUT` do `core` ganhou campo.
- [ ] O teste do catálogo de erros cobre todos os códigos do contrato novo, com mensagem pt-BR.
- [ ] `./gradlew build` e `bash tests/run.sh` verdes, e `./gradlew ktlintCheck detekt` verde.
- [ ] `zeny-front` sobe do zero em `28e69a9fb17e` com readiness `UP`, sem tocar em outro projeto compose, e o `smokeTest` passa contra ele.
- [ ] Todas as verificações ao vivo existentes passam contra o `zeny-front` recriado e semeado. O handoff lista cada uma, com o resultado e o que foi corrigido, se algo foi. Com uma intenção Smart POS vencida no ambiente, a fila "Pedidos ao provedor" não ganha pedido `FAILED` por rota ausente no mock, ou o handoff registra a rota mínima acrescentada.
- [ ] O pacote de `build/demo-package/` sobe seguindo só o `LEIA-ME` (no notebook, num diretório limpo), com as imagens salvas.
- [ ] Nenhuma tela que o hotel já usa muda de comportamento, salvo as mensagens dos códigos novos. O handoff lista as mensagens que podem aparecer em telas existentes: `REFUND_REQUIRES_PROVIDER` no "Reembolsar" (só com recebimento integrado, que o hotel não tem), `LATE_CHECK_OUT_ALREADY_POSTED` no check-out (só depois de um acerto) e o encerramento da conta impedido pela caução integrada.
- [ ] O handoff registra a condição para a produção: a atualização do hotel que levar esta etapa exige o servidor da VPS em `28e69a9fb17e` ou depois. A tag `inauguracao-2026-12-03` do servidor está em `2f1b8bf`, anterior a este pin (conferido em 2026-12-03 com `merge-base --is-ancestor`).
- [ ] O usuário executou o roteiro acumulado no Windows com o pacote desta etapa, ou um mais recente, e aprovou. Pela regra 7 do README (complemento da regra 10), essa validação entra na lista "Validações acumuladas no Windows" e não para o lote.
- [ ] O repositório do servidor fica igual antes e depois (`status --porcelain` e `worktree list`).

**Validação obrigatória:**

- `tools/server-drift.sh` → "igual" (ou o registro da defasagem nova).
- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` contra `zeny-front` em `28e69a9fb17e` → verde.
- As verificações ao vivo `Live*Check` contra o mesmo ambiente → verdes.
- Roteiro acumulado executado pelo usuário no Windows (regra 7).

**Revisão humana:** sim. A etapa troca o servidor da build de demonstração, e só o usuário executa o roteiro acumulado no Windows. A parada no Windows não segura o lote: a etapa fica "Aguardando o Windows" e entra na lista acumulada (complemento da regra 10).

**Notas para o plano:**

- **Duas fatias naturais:** pin, SDK, catálogo e tolerâncias; a subida, as verificações ao vivo e o pacote. O ambiente não muda, ao contrário da E06.
- **Revisão de arquitetura:** dispensável pelas regras do `orquestrador` (nenhum ADR novo ou contrário, nenhum contrato público quebrado, nenhuma peça nova de runtime). O orquestrador decide e registra.
- **Seed:** confira se o seed continua verde com o provedor ligado e se os papéis semeados mudaram de permissão. Nenhuma permissão nova entrou no contrato (`payments.integration.manage` já existia).
- **Ordem das verificações ao vivo:** valem as notas das E04 a E06. Rode as do `demo-seed` logo depois do seed. As do M8 (`LiveFakePspCheck`, `LiveSmartPosCheck`, `LiveTefCheck`, `LiveProviderRefundCheck`, `LiveCardTokenCheck` e as outras da leva da rodada 6) usam o mock.
- **Segredos:** a nota 3 da E06 continua valendo: alinhe `ZENY_SEED_ADMIN_PASSWORD` à `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env` num subshell, se o usuário ainda não tiver copiado a senha.
- **Lista do README:** esta etapa entra na lista "Validações acumuladas no Windows" como a próxima entrada, com o pacote dela, que roda neste servidor.
- **Produção:** depois da linha de corte (noite de 02/12), a tag `inauguracao-2026-12-03` não anda mais (regra 9). Esta etapa vai ao hotel numa atualização posterior, com o servidor da VPS atualizado antes do front.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Uma verificação ao vivo do M8 quebra porque o servidor novo manda ao mock uma rota que ele não conhece** (o cancelamento da order vencida). Acrescente só a rota mínima, com teste, e registre. O resto do mock é da M8 E09.
- **Uma mensagem existente muda de sentido:** o "Reembolsar" de um Pix integrado no `zeny-front` passa a ser recusado. A verificação ao vivo que o usar é ajustada, e o handoff registra.
- **A `main` do servidor anda de novo durante a etapa.** O pin fica em `28e69a9fb17e`, o analisado, e a próxima rodada trata o resto.

**Rollback / migração:** a troca do pin é revertida pelo commit dela. O hotel não é afetado: a build dele sai da tag `inauguracao-2026-12-03`, e esta etapa só vai à produção numa atualização posterior, depois do servidor da VPS.

**Evidências e handoff:**

- Plano: [`docs/superpowers/plans/2026-12-03-m0-sincronizacao-e07.md`](../superpowers/plans/2026-12-03-m0-sincronizacao-e07.md). Revisão de arquitetura: dispensada (critério do passo 2 do `orquestrador`; nenhum ADR novo ou contrariado, nenhum contrato público quebrado, nenhuma peça nova de runtime).
- **Estado (2026-12-03): `#em-andamento`, "Aguardando o Windows".** A construção, o testador de etapa, a revisão final e a correção estão limpos, e a etapa foi integrada na `main`. Pela regra 7 do README (complemento da regra 10, etapas mecânicas), a única pendência é o usuário executar o roteiro acumulado no Windows com o pacote desta etapa; é o item 15 da lista "Validações acumuladas no Windows". Para a escolha da próxima etapa e para o pré-requisito do M8, esta etapa conta como concluída: **a leva da rodada 7 do M8 (E09 a E16) pode começar.** A base (E04 a E06) ainda não foi validada no Windows. A aprovação lá fecha a etapa `#concluida`; uma reprovação a reabre com uma rodada de correção.
- Commits (`roadmap/m0-sincronizacao`, `MERGE_BASE` `4b68b23c`, o commit do plano): Task 1 `4b68b23..48da013` (pin, contrato, SDK, catálogo, tolerâncias, rótulos das operações novas); Task 2 `48da013..8525ed2` (rota de cancelamento no mock `809175d`, documento da atualização do hotel `8525ed2`); testador de etapa `4b2939b`; correção `4227292` (desenvolvedor) e `562fb9d` (testador); comentário quebrado para o detekt `9abd555` e `orEmpty()` no ataque para o `detektTest` `b2297e1` (testador).
- Revisão final (`revisor-seguranca`, opus, sobre `4b68b23c..8525ed23`): **aprovado com ressalvas**, 0 Críticos, 0 Importantes, 5 Menores. M1 (justificativa e histórico do `atualizacao-m8.md`), M3 (guarda do `deposit` nos testes de resposta) e M4 (comentários que chamavam `db424c51c752` de "o pin") corrigidos; M2 e M5 nas notas para a M8. Dispensa da revisão de arquitetura conferida contra o diff: válida. Integridade (`--base 4b68b23`): exit 1, 2 apontamentos (`ASSERCAO_REMOVIDA` da constante 468 → 482 em `ErrorCatalogTest` e 426 → 438 em `SdkAttackTest`), justificados pela revisora como constantes do contrato. Scanner: `osv-scanner -L` nos 6 `gradle.lockfile`, 1430 pacotes, "No issues found"; nenhuma dependência mudou. Testador de etapa (sonnet): 0 defeitos; `ContractE07ParsingAtaqueTest` (10 casos: `deposit` nulo e hostil, `expiresAt` nulo, ausente e inválido, `sending` e `operation` desconhecidos, só sucesso ou `ApiError.IncompatibleResponse`, sem eco), `ErrorCatalogMultilineKeysAtaqueTest` (fecha a lacuna do teste de chave duplicada, que ignorava as 8 entradas multilinha) e `tests/test_fake_psp_cancel_ataque.sh`. Não atacou: verificações ao vivo, mutantes do catálogo, UI além de `PaymentProvidersText`.
- Critérios verificados:
  - Pin `commit=28e69a9fb17e196a23a6db0b2b5633f674b619b3`; `sha256sum api/openapi.yaml` = `contract_sha256` = hash do `git show` do servidor = `32fdf7b7dc69ac82709aa826a21b74dc0ceaea2f2a098a0881ca85dcb60ff070`.
  - Pré-voo: a `main` do servidor andou (`7b7a3ced0a97`); depois da troca, `tools/server-drift.sh` deu **avançou sem mudança no contrato (código 10)**, e o pin ficou em `28e69a9fb17e`, como manda a etapa. `gradlew`, `gradle/wrapper/` e `docker/` do servidor iguais entre os pins.
  - SDK com as 438 operações; `SdkAttackTest` amarra os 438 `operationId`; `paymentsWebhookToken` continua só em `receivePixWebhook` e `receiveTerminalWebhook`.
  - Corpos do check-in e do walk-in: `CheckInFacadeTest` e `WalkInFacadeTest` comparam o JSON enviado, chave por chave, com o de antes da troca, sem `deposit`; a resposta com `deposit` preenchido é lida sem erro.
  - `RefundRequestsFacadeTest` lê `sending` `CLIENT_REPORT` com `expiresAt`. O app não exibe `provider.sending` (sem rótulo novo). `PaymentProvidersText.operation`: `CANCEL_TERMINAL_OPERATION` → "Cancelamento no terminal", `CAPTURE_TERMINAL_AUTHORIZATION` → "Captura da pré-autorização".
  - `PutBodyCompletenessTest` verde: nenhum `PUT` usado pelo `core` ganhou campo.
  - Catálogo de 468 para 482 códigos, 14 mensagens pt-BR novas (`ErrorCatalogContractE07CodesTest`).
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`, com `ktlintCheck` e `detekt` no grafo do `build`): verde no fim da construção (`8525ed23`: `BUILD SUCCESSFUL`; 97 arquivos, 0 falhas, 1 com casos pulados, o do busybox). Depois da correção, o gate no `6bc347e` ficou **vermelho** em `:core:detekt` (`MaxLineLength` no comentário reescrito do `PutBodyCompletenessTest.kt:50`; `tests/run.sh` verde, 98 arquivos); o testador quebrou o comentário (`9abd555`); o gate seguinte (`99bf7c8`) ficou vermelho em `:core:detektTest` (`UseOrEmpty` no `ContractE07ParsingAtaqueTest`, antes mascarado pelo primeiro erro), o testador trocou por `orEmpty()` (`b2297e1`) e rodou `ktlintCheck detekt detektTest --continue` em todos os módulos, verde; o gate rodou de novo no HEAD integrado, antes do merge (vermelho não entra na `main`).
  - `zeny-front` recriado do zero em `28e69a9fb17e` (`down.sh -v` → `up.sh`, 2 min 24 s) com readiness `UP`: `api`, `db`, `fake-psp`, `proxy`, `storage` no ar, `migrate` e `storage-init` `Exited`; imagens `zeny-hotel-manager:28e69a9fb17e` e `zeny-postgres:28e69a9fb17e`; nenhum outro projeto tocado. `tools/server-env/` sem mudança (nomes do `.env.example` iguais aos do pin; o teste do `command` do `db` passou).
  - Seed (17,9 s; 12 a 14 s nas recriações) e `smokeTest` (1 teste, 0 pulados) verdes. Papéis semeados sem mudança de permissão (`guests.purge.simulate` só em Administrador e Gerente). `GET /api/v1/card-terminals`: 2 terminais (`RECEPCAO_01`, `RECEPCAO_02`), do seed da demo.
  - Verificações ao vivo: as 65 classes `Live*Check`, uma por vez, na ordem dos handoffs, todas verdes. A `LiveLoadCheck` rodou antes do seed; a `LiveEndOfDayCheck` em ambiente recriado e semeado; a `LiveExpiringPreAuthorizationCheck` depois de uma caução ativa registrada pela API. Não rodados, pelo handoff deles: `LiveRoomMapCheck.recoversAfterApiRestart` (queda da api) e `LiveReportsCheck.closingTheDayArchivesTheDayReport` (fechamento manual). Nenhuma correção de fachada ou seed foi necessária. Rodar `--tests '*Live*'` de uma vez dá falhas de ordem e estado (não defeito do front).
  - **Smart POS vencido:** com uma intenção Smart POS de 1 min, o servidor pediu `CANCEL_TERMINAL_OPERATION`, que ficou `FAILED` (`NOT_FOUND`, rota ausente no mock). A rota mínima `POST /v1/orders/{id}/cancel` entrou em `tools/server-env/fake-psp/mappings.json` (`809175d`, teste `tests/test_fake_psp_cancel.sh`), e o pedido passou a `SENT`. O resto do mock continua na M8 E09.
  - `REFUND_REQUIRES_PROVIDER`: nenhuma verificação ao vivo existente faz o "Reembolsar" manual de recebimento integrado; nada a ajustar.
  - Pacote: `package.sh` e `save-images.sh` (6 imagens); num diretório limpo, seguindo só o `LEIA-ME` (`docker load`, `gen-env.sh`, `up -d --pull never`, `ZENY_HTTP_ADDRESS=127.0.0.1`), readiness `UP`; `VERSAO.txt` com `server_commit=28e69a9fb17e…`. O `build/demo-package/` do checkout principal foi regenerado no fechamento, sobre o HEAD integrado.
  - Telas existentes: nenhuma mudou de comportamento. Mensagens novas que podem aparecer nelas: `REFUND_REQUIRES_PROVIDER` no "Reembolsar" (só com recebimento integrado, que o hotel não tem: "Este recebimento entrou por um provedor integrado; a devolução é feita pelo provedor (“Devolver pelo provedor”)."), `LATE_CHECK_OUT_ALREADY_POSTED` no check-out (só depois de um acerto), `DEPOSIT_SETTLEMENT_IN_PROGRESS` no check-out e `REFUND_PARTIAL_NOT_SUPPORTED` em "Devolver pelo provedor". O encerramento da conta impedido pela caução integrada usa o código existente `FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION` (mensagem inalterada).
  - **Condição para a produção:** a atualização do hotel que levar esta etapa exige o servidor da VPS em `28e69a9fb17e` ou depois (a build da `main` fixa o servidor nesse commit e gera o SDK do contrato dele). `git -C /home/caio/repos/ZenyHotelManager merge-base --is-ancestor 28e69a9fb17e inauguracao-2026-12-03` dá saída 1 em 2026-12-03: o pin **não** está na tag de inauguração do servidor, e o servidor da VPS precisa ser atualizado antes do front. `docs/implantacao/atualizacao-m8.md` passou a dizer isso (e a trocar a tag da conferência pela que a VPS vai rodar). A tag `inauguracao-2026-12-03` do front não se moveu: a linha de corte passou (regra 9).
  - `docs/pedidos-servidor.md` sem mudança.
  - Servidor: `git status --porcelain` vazio antes e depois; a `worktree list` mudou só pelos SHAs que o orquestrador do servidor avançou durante a etapa (`main` em `7b7a3ce`); nenhuma sessão do front escreveu lá (só `rev-parse`, `show`, `diff`, `log`, `merge-base`, `archive`).
  - Validação no Windows: pendente (item 15 da lista acumulada).
- Dívida (Importante aberto: nenhum):
  - M2 da revisão — a mensagem de `REFUND_REQUIRES_PROVIDER` aponta "Devolver pelo provedor", que hoje só existe no Pix (`FolioState.kt:417-421`); no `zeny-front`, o "Reembolsar" de uma venda Smart POS ou TEF recebe a frase sem o botão. Rever na M8 E14, quando a ação de cartão entrar.
  - M5 da revisão — a rota de cancelamento do mock não muda o estado da order (o `GET` continua `created`). Tratar na M8 E09, com as transições do mock.
  - `LiveServerCheck.adminAndReceptionistSeeTheirOwnShell` (do testador) falhou 1 vez em 6 (`ApiError.SessionEnded` em vez de `CancellationException`, corrida entre `close` e `me()`); passou nas 5 seguintes.
  - `RefundRequestProvider` descarta `expiresAt`; a M8 E14 vai precisar do prazo do `CLIENT_REPORT`.
- Decisões para o usuário (tomadas pela análise pela opção recomendada; revisáveis):
  1. **A E07 depende da E06 "Aguardando o Windows"**, como nas rodadas 4 a 6, e não espera a validação dela no Windows (complemento da regra 10).
  2. **As rotas novas do mock ficam na M8 E09**, e não aqui, para esta etapa continuar mecânica. A exceção é a rota mínima de cancelamento, se uma verificação existente quebrar sem ela. **Aplicada:** a rota de cancelamento entrou (`809175d`), porque o Smart POS vencido deixava `CANCEL_TERMINAL_OPERATION FAILED` na fila.
  3. **`docs/implantacao/atualizacao-m8.md` reescrito para o pin novo** (ruling do orquestrador), em vez de afrouxar as travas de teste que amarram o documento ao pin. Prós: qualquer build da `main` depois desta etapa leva `28e69a9fb17e`, e o documento passa a dizer a condição real (servidor da VPS em `28e69a9fb17e` ou depois, fora da tag de inauguração). Contra: o documento é o da leva da rodada 6, e a M8 E16 vai escrever o da rodada 7; até lá, quem levar só a leva da rodada 6 ao hotel a partir da `main` precisa do servidor novo. Revisável.
  4. **Senha do admin do seed:** `ZENY_SEED_ADMIN_PASSWORD` de `.server/seed-secrets.env` continua diferente da `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env` (decisão 3 da E06); o seed e as verificações rodaram com o alinhamento num subshell. **Ação do usuário:** copiar a senha para `.server/seed-secrets.env`, ou seguir com o mesmo mapeamento.
- Notas para a próxima etapa:
  - A leva da rodada 7 do M8 (E09 a E16) pode começar sobre este ambiente: `zeny-front` em `28e69a9fb17e`, com o provedor falso. A M8 E09 completa o mock (pré-autorização, captura, estorno e o estado da order cancelada).
  - Rode as verificações ao vivo uma classe por vez, na ordem da tabela do relatório desta etapa (a mesma das E04 a E06); juntas, elas interferem pelo estado.
  - A `main` do servidor já está além do pin (`7b7a3ced0a97`, sem mudança no contrato): a próxima análise automática da rodada (regra 10) trata o resto.

---

## Histórico de revisões

- 2026-11-10 — roadmap criado (`claude --agent arquiteto`), com a rodada 1. As rodadas seguintes entram como etapas novas, pelo `development-roadmap` em modo atualização.
- 2026-11-10 — E01 executada pelo `claude --agent orquestrador`: implementada, revisada e integrada na `main`. Fica `#em-andamento` aguardando a parada humana (readiness no Windows). H1, H3 e H4 confirmadas; H2 aberta.
- 2026-11-10 — E01 `#concluida` pelo `claude --agent orquestrador`, com a evidência do usuário: readiness `UP` no Windows pelo `LEIA-ME`. H2 confirmada. Não resta etapa elegível no M0 até a próxima rodada de sincronização.
- 2026-11-10 — `.gitattributes` acrescentado (Menor adiado da E01), com plano revisado e revisão final aprovada (`claude --agent orquestrador`).
- 2026-11-13 — análise da rodada 2 (`claude --agent arquiteto`, `development-roadmap` em modo atualização), contra a `main` do servidor em `57eb5fac5b8a` (271 commits à frente; pré-voo aditivo, código 11). Entra a E02, a etapa mecânica, com a revisão de `tools/server-env/` diante de `docker/gate/` no escopo. As capacidades novas foram distribuídas: M2 E07, M3 E03, M4 E02, M5 E01, M6 E08, M7 E10 e M7 E12. Decisões no [ADR 0009](../adr/0009-documentos-pdf-e-impressao.md). Nenhum `PF-NN` existia, nenhum foi aberto, e nenhuma captura "atende PF-NN" foi achada.
- 2026-11-13 — E02 executada pelo `claude --agent orquestrador`: pin e contrato em `57eb5fac5b8a` (335 operações), SDK regenerado, 24 mensagens de erro novas no `core`, `tools/server-env/` revisto (sem mudança, com testes de regressão para `docker/gate/`), `zeny-front` no ar e `smokeTest` verde no notebook, pacote regenerado. Revisão final aprovada com ressalvas, integrada na `main`. Fica `#em-andamento` aguardando a parada humana (roteiro do M1 no Windows).
- 2026-11-13 — o usuário decidiu acumular a validação no Windows até voltar a ter acesso a ele (regra 7 do README). A E02 fica `#em-andamento`, aguardando o Windows, e conta como concluída para dependências; o M2 pode começar (`claude --agent orquestrador`).
- 2026-11-15 — análise da rodada 3 (`claude --agent arquiteto`, `development-roadmap` em modo atualização) contra a `main` do servidor em `5e06f16d51ff`: 131 commits à frente, pré-voo aditivo (código 11), com 3 `warning` de `oneOf`. Entra a E03, a etapa mecânica, com a caracterização do primeiro `oneOf` no SDK, os rótulos do no-show e o aviso do fechamento automático nos roteiros. Decisão no [ADR 0010](../adr/0010-resposta-que-varia-com-a-permissao.md). A M6 E08 sai de `#bloqueada`. A regra 5 do README foi revista, porque a data operacional passa a avançar sozinha às 03:00. A M3 E04, a M3 E05, a M5 E02 e a M7 E10 ganharam notas. PF-01 e PF-02 continuam abertos, e nenhuma captura "atende PF-NN" foi achada.
- 2026-11-16 — E03 executada pelo `claude --agent orquestrador`: pin e contrato em `5e06f16d51ff`, o primeiro `oneOf` caracterizado como `HttpResponseTyped<JsonElement>` (o ADR 0010 não muda), rótulos do no-show no detalhe da reserva, aviso do fechamento automático no `LEIA-ME` e nos roteiros, `zeny-front` recriado e `smokeTest` verde no notebook, pacote regenerado. Revisão final aprovada com ressalvas, integrada na `main`. Fica `#em-andamento` aguardando o Windows (regra 7, item 3 da lista), e o M3 pode começar.
- 2026-11-17 — revogação do processo acelerado ([ADR 0012](../adr/0012-revoga-o-processo-acelerado.md), `claude --agent arquiteto`): a seção "Prompt acelerado" foi removida. O protocolo e o prompt de execução não mudaram, porque já remetem ao orquestrador para o ciclo por tarefa. Nenhuma etapa mudou.
- 2026-11-17 — E02 e E03 `#concluida`: o usuário aprovou a execução no Windows do `roteiro-m3.md` (entradas 1 e 3 da lista "Validações acumuladas no Windows" do README) (`claude --agent orquestrador`).
- 2026-11-20 — análise da rodada 4 (`claude --agent arquiteto`, `development-roadmap` em modo atualização) contra a `main` do servidor em `8c563cda0575`: 174 commits à frente, pré-voo aditivo (código 11, de 2026-11-19).
  - Entra a E04, a etapa mecânica.
  - O contrato passa de 335 para 376 operações, as 41 novas na tag `housekeeping`.
  - 34 campos de requisição deixaram de ser obrigatórios. Pelo [ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md), decidido pelo usuário em entrevista, o `core` os envia sempre explícitos.
  - O servidor passou a ler a entrada de forma estrita e responde `409 CONCURRENT_UPDATE`.
  - A governança foi para o M6 (E09 a E11) e para o M7 (E13). O [ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md), decidido pelo usuário em entrevista, tira a Camareira das tarefas no desktop.
  - De PF-01 a PF-06, todos seguem abertos, e nenhuma captura "atende PF-NN" foi achada.
- 2026-11-20 — E04 executada pelo `claude --agent orquestrador`, em dois lotes:
  - o primeiro foi interrompido no meio da Task 3; o segundo retomou pelo ledger;
  - pin, contrato e SDK estão em `8c563cda0575` (376 operações), com os campos do ADR 0014 explícitos;
  - o catálogo de erros tem 426 códigos, e `CONCURRENT_UPDATE` é `DEFINITIVE`;
  - o `zeny-front` foi recriado e semeado, e o `smokeTest`, todas as verificações ao vivo e a queda do servidor passaram;
  - `tools/server-env/` foi revisto e não mudou;
  - a revisão final ficou limpa depois de uma rodada de correção;
  - a etapa foi integrada na `main`.

  Fica `#em-andamento`, aguardando o Windows (regra 7, item 6 da lista), e o M5 pode começar. Não resta etapa elegível no M0 até a próxima rodada: a `main` do servidor já está em `6f8d3866036b`.
- 2026-11-26 — análise da rodada 5 (`claude --agent arquiteto`, `development-roadmap` em modo atualização) contra a `main` do servidor em `c942a356df5f`: 184 commits à frente, pré-voo aditivo (código 11, com o Docker ligado), oasdiff com 56 mudanças, todas `info`.
  - Entra a E05, a etapa mecânica. Ela depende da E04, que conta como concluída pela regra 7, como a E03 dependeu da E02.
  - O contrato passa de 376 para 415 operações, nas tags novas `maintenance`, `reporting` e `payments` e nos `receipt-requests` do `billing`. Nenhuma existente mudou.
  - A reserva ganhou `expectedArrivalTime`, que a alteração apaga se não reenviar. O [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md), decidido pelo usuário em entrevista, manda reenviar o valor lido.
  - A revisão de `tools/server-env/` diante de `docker/gate/` está no escopo. Ruling: o `zeny-front` não liga o `FAKE_PSP` nem o `fnrh-mock`.
  - As capacidades novas foram para o M6 (E08 ampliada, E12, E13 e E14) e para o M7 (E14 e E15).
  - De PF-01 a PF-06, todos seguem abertos, e nenhuma captura "atende PF-NN" foi achada.
  - Nenhuma tag mudou. **O próximo orquestrador começa pela M0 E05.**
- 2026-11-26 — E05 executada pelo `claude --agent orquestrador`:
  - pin, contrato e SDK estão em `c942a356df5f` (415 operações), e o webhook Pix foi caracterizado fora do `core`;
  - o catálogo de erros tem 450 códigos;
  - a alteração de reserva reenvia a hora prevista lida (ADR 0016), e o `PutBodyCompletenessTest` audita os 6 `PUT` do `core` contra o contrato;
  - o `zeny-front` foi recriado e semeado, e o `smokeTest`, todas as verificações ao vivo (com a nova `LiveExpectedArrivalCheck`) e a queda do servidor passaram;
  - `tools/server-env/` foi revisto e não mudou;
  - a revisão final ficou limpa depois de uma rodada de correção;
  - a etapa foi integrada na `main`.

  Fica `#em-andamento`, aguardando o Windows (regra 7, item 8 da lista, no gate do M6), e o M6 pode começar. Não resta etapa elegível no M0 até a próxima rodada.
- 2026-11-30 — análise da rodada 6 (`claude --agent arquiteto`, rodada automática da regra 10, sem usuário; `development-roadmap` em modo atualização) contra a `main` do servidor em `db424c51c752`: 248 commits à frente, pré-voo aditivo (código 11, com o Docker ligado), oasdiff com 22 mudanças, todas `info`, e o `docker/` do servidor com 52 arquivos mudados.
  - Entra a E06, a etapa mecânica. Ela depende da E05, que conta como concluída pela regra 7, e só começa a partir de 2026-12-04 (regra 9).
  - O contrato passa de 415 para 426 operações: cartão TEF e Smart POS, devolução Pix, tokens de cartão, a simulação do expurgo e o webhook do terminal. `refundRequests` entrou obrigatório nas pendências do fechamento.
  - O compose do servidor passou a ser o de produção. O [ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md) manda o `zeny-front` subir o mínimo e ligar o provedor falso (este na M8 E01). O [ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) fixa o cartão no desktop sem número de cartão. Os dois foram tomados pela opção recomendada e são revisáveis.
  - As telas novas foram para o roadmap novo do M8 (`roadmap-m8-pagamentos-fiscal-restaurante.md`), com a E06 como pré-requisito.
  - O PF-09 foi atendido sem citação. Entram o PF-12 e o PF-13. Os demais seguem abertos.
  - Nenhuma tag mudou.
- 2026-11-30 — regra 9 do README revista pelo usuário (`development-roadmap` em modo atualização): a E06 começa já, sem esperar 2026-12-04, e entra na tag de inauguração móvel se o pin novo estiver dentro da tag do servidor. Nenhuma tag de etapa mudou. **O próximo orquestrador começa pela E06.**
- 2026-12-01 — E06 executada pelo `claude --agent orquestrador` (lote automático): pin e contrato em `db424c51c752` (426 operações), 18 mensagens de erro novas, webhook do terminal caracterizado, `refundRequests` lido, `tools/server-env/` refeito para o compose novo pelo ADR 0018 (seis serviços, WAL sem arquivamento, expurgo `SIMULATE`), seed, `smokeTest` e verificações ao vivo verdes, pacote regenerado. Revisão final aprovada com ressalvas (0 Críticos; I1 e I2 corrigidos), integrada na `main`. Fica `#em-andamento`, "Aguardando o Windows" (item 12 da lista acumulada); o M8 pode começar.
- 2026-12-03 — análise da rodada 7 (`claude --agent arquiteto`, rodada automática da regra 10, sem usuário; `development-roadmap` em modo atualização) contra a `main` do servidor em `28e69a9fb17e`: 93 commits à frente, pré-voo aditivo (código 11, com o Docker ligado; `docker/` sem mudança), oasdiff com 20 mudanças, todas `info`.
  - Entra a E07 (sincronização), `#pendente`, que depende da E06 ("Aguardando o Windows", conta como concluída). Contrato de 426 para 438 operações: caução por cartão integrada, acerto da caução antes do check-out, estorno de cartão e pedidos ao provedor das pré-autorizações (M7 E23 a E27 e E04 do servidor).
  - As telas novas foram para o M8, nas etapas E09 a E16 (leva da rodada 7), pelo [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), tomado pela opção recomendada e revisável.
  - Nenhum pedido atendido e nenhum novo; o PF-12 ganha a caução Pix no check-in.
  - Condição para a produção: o servidor da VPS em `28e69a9fb17e` ou depois (a tag de inauguração do servidor está em `2f1b8bf`, anterior). Nenhuma tag mudou. **O próximo orquestrador começa pela E07.**
- 2026-12-03 — E07 executada pelo `claude --agent orquestrador` (lote automático): pin e contrato em `28e69a9fb17e` (438 operações), 14 mensagens de erro novas, corpos do check-in e do walk-in iguais, rótulos das duas operações novas na fila de pedidos ao provedor, rota mínima de cancelamento da order no mock, documento da atualização do hotel no pin novo; ambiente recriado, seed, `smokeTest` e as 65 verificações ao vivo verdes, pacote regenerado. Revisão final aprovada com ressalvas (0 Críticos, 0 Importantes; M1, M3 e M4 corrigidos), integrada na `main`. Fica `#em-andamento`, "Aguardando o Windows" (item 15 da lista acumulada); a leva da rodada 7 do M8 pode começar.
