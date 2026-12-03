# M8 E08 — Roteiro do M8 e atualização do hotel (leva da rodada 6) — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** fechar a leva da rodada 6 com uma build testável: o `docs/demo/roteiro-m8.md` existe, começa pela recriação e mostra, com o resultado esperado de cada passo, o Pix pelo provedor falso (E01), o Smart POS (E02), o TEF simulado (E03), a devolução Pix pelo provedor (E04), a garantia com cartão (E05) e a simulação do expurgo (E07), com as ações do mock; o pacote de demonstração o leva; e o `docs/implantacao/atualizacao-m8.md` diz ao usuário as condições da atualização do hotel, o que muda na tela sem fornecedor e o que só aparece com fornecedor. A execução no Windows e a decisão da atualização ficam com o usuário (`Revisão humana: sim`; regra 7 do README dos marcos).

**Architecture:** só documentos e o script do pacote de demonstração. O roteiro é um documento novo, no formato do `roteiro-m5.md` (passos numerados, "Resultado esperado", "Reprovação" nos passos que mudam dados, comandos do Windows PowerShell 5.1, nenhuma senha impressa), mas **não acumula** os roteiros anteriores: vai do zero (instalação, imagens, `.env`, `up -d`, seed, app) só até o que a leva da rodada 6 entrega. O `tools/server-env/package.sh` passa a levá-lo, como leva o `roteiro-m5.md`. A seção de atualização do hotel é um documento novo em `docs/implantacao/`, ao lado da `carga-inicial.md`; o pacote de produção (`tools/prod-package/`) não muda. Nenhuma mudança em `app`, `core`, `design`, `sdk` ou `demo-seed`.

**Tech Stack:** Markdown, bash (`tests/run.sh` e as fixtures de `tests/lib/`).

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E08 — Roteiro do M8 e atualização do hotel" (cópia em `etapa.md` do workspace), com a seção "Produção", as "Restrições e invariantes" e os handoffs ("Evidências e handoff") das E01, E02, E03, E04, E05 e E07, que dizem o que cada etapa mostra, como a ação aparece e o que muda (ou não) para o hotel; `docs/roadmaps/README.md`, regras 5, 7 e 9; `tools/server-env/LEIA-ME.md` §6 (as ações do mock); o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §7.2; ADRs [0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) e [0018](../../adr/0018-zeny-front-minimo-e-provedor-falso.md). Precedente do roteiro, do pacote e das travas: o plano do gate do M5 (`docs/superpowers/plans/2026-11-24-m5-hospedes-empresas-e05.md`).

Não há `ARCHITECTURE.md` no repositório.

**Riscos:** dado pessoal ou segredo (o roteiro, o pacote e o documento da atualização não podem trazer senha, PIN, token do provedor, NSU, autorização ou titular reais, nem levar o provedor falso ou o simulador do TEF à produção).

## Global Constraints

- **Cartão (ADR 0017):** nenhum passo pede número de cartão ou CVV, nem em demonstração; o roteiro não mostra o token do provedor.
- **Provedor falso (ADR 0018):** só no `zeny-front`. O roteiro e o documento da atualização dizem que o pacote de produção não leva o mock nem o simulador do TEF; nada deste plano muda `tools/prod-package/`.
- **Recriação no dia (regra 5):** o roteiro começa pela recriação (`down -v`, `gen-env.sh --force` só depois do `down -v`, `up -d --pull never` depois do `docker load`, o seed) e diz que ela vale só para o dia em que é feita. Antes, no PowerShell, `$env:COMPOSE_PROFILES = $null` (entrada 12 da lista do Windows no README dos marcos).
- **Nenhuma senha digitada numa linha do PowerShell:** só nas janelas de credencial, no prompt sem eco e na tela do app, como no `roteiro-m5.md`.
- **Ordem do roteiro (é a ordem das verificações ao vivo do fechamento):** E01 (Pix pedido pelo "Pedir Pix" e aprovado pela ação `fake-psp-acao aprovar pix`), E02 (Smart POS aprovado e outro recusado, pela ação `… terminal`), E03 (o diálogo "Terminal TEF desta estação" e a ação "Cartão TEF" com o simulador aprovando e recusando; venda TEF "não verificada"), E04 ("Devolver pelo provedor" num Pix do provedor, com a aprovação do Gerente, e a ação `… devolucao`), E05 (a "Garantia com cartão" da `DEMO-FUT-F1`, com a remoção), E07 (o Gerente abre a "Gestão" › "Expurgo de dados sensíveis"). Cada passo diz o perfil (Recepcionista, Gerente) e a espera de até ~40 s depois da ação do mock (LEIA-ME §6).
- **Textos da tela entre aspas** no roteiro existem no código de `app/src/main` (o desenvolvedor confere com `grep` e lista no relatório); as ações do mock são copiadas do `tools/server-env/LEIA-ME.md` §6, com o projeto `zeny-front` e os arquivos do pacote.
- **Atualização do hotel (`docs/implantacao/atualizacao-m8.md`):** diz, para o usuário que implanta:
  1. as condições: servidor da VPS em `db424c51c752` ou depois (o `commit` de `api/server-pin.properties`), e se esse commit já está dentro da tag `inauguracao-2026-12-03` do servidor (conferido só com leitura: `git -C /home/caio/repos/ZenyHotelManager merge-base --is-ancestor <pin> inauguracao-2026-12-03`; o resultado e a data da conferência vão no documento);
  2. as permissões a conceder por papel para cada ação nova (a tabela "Contexto confirmado" do roadmap: `billing.payments.receive`, `billing.payments.refund`, `reservations.reservations.read`, `reservations.reservations.manage`, `guests.purge.simulate`), dizendo quais já existiam antes do servidor novo e quais são novas, conferido no código do servidor fixado (só leitura) ou no `api/openapi.yaml`;
  3. o que muda na tela sem fornecedor: nada, salvo o que cada etapa registrou no handoff (por exemplo, o que aparece só com a permissão nova; os dados do cartão nos pagamentos só existem se houver venda com cartão integrado);
  4. o que só aparece com fornecedor (terminal configurado, provedor ligado, TEF habilitado): Smart POS, TEF, devolução Pix pelo provedor, garantia com cartão; e a E06 (registro do token) bloqueada pela escolha do fornecedor (D1);
  5. que o pacote de produção não leva o provedor falso nem o simulador do TEF (os testes `tests/test_prod_package_fake_psp.sh` e `tests/test_prod_package_tef.sh`), e que a implantação fica com o usuário.
- **Arquivos do testador:** antes de alterar um script de `tests/`, confira `git log --format=%B -- <arquivo> | grep -c '^Soul: testador'`; com contagem maior que zero, não o altere: crie um teste novo seu ou reporte `DONE_WITH_CONCERNS` com o que ele acusa.
- **Não rode o `tools/server-env/package.sh` nem o `tools/prod-package/package.sh` de verdade** (eles escrevem em `build/` do checkout principal, que o orquestrador regenera no fechamento); prove o pacote pelos testes com o front falso de `tests/lib/fixtures.sh`. Não rode o seed, o `smokeTest` nem verificações ao vivo.
- Nunca `./gradlew --stop`; um Gradle por vez; todo comando longo com `timeout` (no máximo 20 min); nenhum laço de espera.
- Docs em pt-BR; commits em pt-BR com o trailer `Soul: desenvolvedor` no mesmo parágrafo do `Co-Authored-By`. O repositório do servidor é só leitura.

## Review Focus

1. **Senha ou segredo no roteiro ou no documento** (uma senha de exemplo, `ZENY_SEED_*=valor`, NSU ou token): o teste da Task 1 e o da Task 2 acusam padrões de senha atribuída e o token do seed. Teste: `tests/test_roteiro_m8.sh` e `tests/test_atualizacao_m8.sh`.
2. **Texto entre aspas do roteiro que não existe no app** (o usuário procura um botão que não está lá): o teste da Task 1 confere cada texto entre aspas dos passos do M8 contra `app/src/main`. Teste: `tests/test_roteiro_m8.sh`.
3. **Pacote de demonstração sem o `roteiro-m8.md`**, ou o `package.sh` sem o arquivo versionado falhando calado: o teste da Task 1 monta o pacote com o front falso e confere o arquivo; sem o roteiro no front falso, o script sai com erro. Teste: `tests/test_roteiro_m8.sh` (ou um teste novo de pacote do desenvolvedor).
4. **Permissão citada no documento que não existe no contrato** (o usuário procura no editor de roles e não acha): o teste da Task 2 confere cada código de permissão citado contra `api/openapi.yaml`. Teste: `tests/test_atualizacao_m8.sh`.
5. **Servidor da condição diferente do pin** (o documento diz um commit e o `api/server-pin.properties` outro): o teste da Task 2 confere o prefixo do pin. Teste: `tests/test_atualizacao_m8.sh`.

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-12-02).
- **O que foi conferido para dispensar:** a etapa só escreve documentos (o roteiro e a atualização do hotel) e faz o `tools/server-env/package.sh` copiar mais um arquivo; não cria nem contraria ADR (aplica o 0017 e o 0018 como estão; não há `ARCHITECTURE.md`); não quebra contrato público, não migra dados, não muda fronteira de módulo e não traz peça nova de runtime; nenhuma mudança em `app`, `core`, `design`, `sdk`, `demo-seed` nem no pacote de produção. Os gates do M4 e do M5, de mesma forma, tiveram a revisão dispensada.
- A `revisor-seguranca` confere esta dispensa contra o diff na revisão final.

---

### Task 1: O roteiro do M8 e o pacote de demonstração

**Objetivo:** o `docs/demo/roteiro-m8.md`, pelas Global Constraints; o `tools/server-env/package.sh` levando-o como `roteiro-m8.md`; o `tools/server-env/LEIA-ME.md` (linhas 5 e 149) e o `README.md` (linha 18) apontando-o como o roteiro da leva atual do M8, com o `roteiro-m5.md` como a demo acumulada do M1 ao M5.

**Critérios de aceite:**
- O roteiro começa pela preparação e pela recriação no dia (regra 5) e cobre E01, E02, E03, E04, E05 e E07, nessa ordem, cada passo com "Resultado esperado" e, nos que mudam dados, "Reprovação"; tem "Erros comuns" e "Recomeçar do zero"; diz quanto esperar depois de cada ação do mock e que o seed rodado de novo não desfaz o que a demo fez; lista os arquivos do pacote, incluindo o `roteiro-m8.md`.
- Nenhuma senha, PIN, token, NSU ou titular real; nenhum campo de número de cartão ou CVV — `bash tests/run.sh tests/test_roteiro_m8.sh` (novo).
- Cada texto entre aspas dos passos do M8 existe em `app/src/main` — mesmo teste.
- O pacote montado com o front falso (`tests/lib/fixtures.sh`) tem `roteiro-m8.md`, e sem o arquivo versionado o `package.sh` sai com erro — mesmo teste, ou um teste novo do desenvolvedor.
- `bash tests/run.sh` inteiro verde, ou só com o que as travas do testador acusam, listado no relatório.

**Áreas tocadas:** `docs/demo/roteiro-m8.md` (novo), `tools/server-env/package.sh`, `tools/server-env/LEIA-ME.md`, `README.md`, `tests/test_roteiro_m8.sh` (novo).

**Tamanho:** ~55 min; 1 script e 3 documentos (1 novo). Se passar de 60 min, pare e devolva ao orquestrador.

**Depende de:** nenhuma.

### Task 2: A atualização do hotel

**Objetivo:** o `docs/implantacao/atualizacao-m8.md`, com os cinco itens das Global Constraints, e a remissão a ele no fim do `roteiro-m8.md` e no `README.md`.

**Critérios de aceite:**
- O documento traz as condições (com o pin e o resultado da conferência contra a tag do servidor), a tabela de permissões por ação (nova ou já existente), o que muda sem fornecedor (com a etapa de origem de cada item), o que só aparece com fornecedor e o pacote de produção sem o mock e sem o simulador.
- Cada código de permissão citado existe em `api/openapi.yaml`; o commit da condição é o prefixo do `commit` de `api/server-pin.properties`; nenhuma senha, token ou segredo — `bash tests/run.sh tests/test_atualizacao_m8.sh` (novo).
- `bash tests/run.sh` inteiro verde.

**Áreas tocadas:** `docs/implantacao/atualizacao-m8.md` (novo), `docs/demo/roteiro-m8.md`, `README.md`, `tests/test_atualizacao_m8.sh` (novo).

**Tamanho:** ~35 min; 2 documentos (1 novo).

**Depende de:** Task 1 (o `roteiro-m8.md`, onde entra a remissão).

---

## Fora de escopo, por decisão do plano

- Funcionalidade nova no app, no `core` ou no seed; a E06.
- O pacote de produção e o `roteiro-inauguracao.md` (a tag `inauguracao-2026-12-03` não se move neste lote).
- Rodar o roteiro no Windows e implantar: ficam com o usuário.

## Fechamento (orquestrador)

- **Ambiente recriado no dia (regra 5):** `down -v`, `up -d`, o seed (tempo medido, risco da etapa), o `smokeTest` e as verificações ao vivo da leva, na ordem do roteiro: `LivePaymentProvidersCheck`, `LiveFakePspCheck`, `LiveReceiptRequestsCheck`, `LiveFakePspCardCheck`, `LiveSmartPosCheck`, `LiveTefCheck`, `LiveProviderRefundCheck`, `LiveCardTokenCheck`, `LivePurgeSimulationCheck`.
- **Pacote de demonstração:** `./gradlew :app:desktopJar :demo-seed:seedJar` e `tools/server-env/package.sh`; o `VERSAO.txt` com o `front_commit`.
- **Pacote de produção (critério 4):** gerado num clone temporário da branch, para não sobrescrever o `build/prod-package/` do checkout principal (o da inauguração), e conferido sem o mock nem o simulador; mais os testes `test_prod_package_fake_psp.sh` e `test_prod_package_tef.sh` no gate.
- **Windows (regra 7):** a etapa fica `#em-andamento`, "Aguardando o Windows", e entra na lista "Validações acumuladas no Windows" do README dos marcos.

## Testador de etapa

Uma vez, sobre `MERGE_BASE..HEAD`, com foco no risco: o roteiro e o documento com senha, PIN, token ou NSU; texto entre aspas que não existe no app; ação do mock com o tipo errado ou fora do LEIA-ME; o pacote sem o `roteiro-m8.md`; permissão citada que não existe; o pacote de produção levando algo do provedor falso ou do simulador.
