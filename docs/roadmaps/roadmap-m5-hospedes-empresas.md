# Roadmap — M5 Hóspedes e empresas

> Arquivo: `docs/roadmaps/roadmap-m5-hospedes-empresas.md` · branch de execução: `roadmap/m5-hospedes-empresas` · criado em 2026-11-10 · última revisão 2026-11-23

> **Pré-requisito:** a etapa E05 ("Gate do marco M4") de `docs/roadmaps/roadmap-m4-contas-caixa-checkout.md` precisa estar `#concluida`, ou aguardando o Windows pela regra 7. Se a `main` do servidor avançou desde a fixação, rode antes a rodada do M0 (`docs/roadmaps/README.md`, regra 3). Para este marco, essa rodada é a M0 E04 (servidor em `8c563cda0575`), que precisa estar `#concluida` ou aguardando o Windows antes da E01.

## Como usar

Inicie uma sessão limpa do Claude Code na raiz do repositório com `claude --agent orquestrador` e cole o "Prompt de execução". Ele executa até 4 etapas em sequência na branch `roadmap/m5-hospedes-empresas`. Cada etapa é planejada pelo plugin superpowers e executada pelas souls (subagentes do Second Brain), e a execução para para revisão. No fim do lote, o orquestrador integra a branch na `main` com merge local e deixa pronto o `git push origin main`, que fica com você. Para não parar em cada pedido de permissão, libere antes os comandos de build/teste do projeto nas permissões do Claude Code.

## Objetivo

O app passa a cuidar do cadastro de hóspedes e empresas com LGPD de verdade:

- busca e perfil completo do hóspede, com documentos sempre mascarados;
- revelação de documento só por ação própria, que o servidor registra na trilha;
- dados sensíveis da FNRH, anexos e consentimentos;
- duplicados e mesclagem, e lista de restrição;
- exportação dos dados do titular e anonimização, as duas com aprovação;
- empresas (pagadoras e clientes).

## Contexto confirmado

- **Base:** M1 a M4. O diálogo de hóspede da M2 E02 é o ponto de partida.
- **Operações do contrato** (`api/openapi.yaml`, commit fixado):
  - **perfil:**
    - `GET`/`POST /api/v1/guests`, `GET`/`PUT /api/v1/guests/{id}`;
    - `POST /api/v1/guests/search-by-document`;
    - `PUT /api/v1/guests/{id}/sensitive-data`.
  - **documentos:** `POST /api/v1/guests/{id}/documents`, `/documents/{documentId}/remove` e `/documents/{documentId}/reveal`.
  - **anexos:**
    - `GET`/`POST /api/v1/guests/{id}/attachments` e `/attachments/{fileId}/remove`;
    - `POST /api/v1/files`, `GET /api/v1/files/{id}/download-url` e `/content`.
  - **consentimentos:** `GET`/`POST /api/v1/guests/{id}/consents` e `/consents/{consentId}/revoke`.
  - **duplicados e restrição:**
    - `GET /api/v1/guests/duplicate-candidates`;
    - `POST /api/v1/guests/{id}/merge`;
    - `POST /api/v1/guests/{id}/restrict` e `/lift-restriction`.
  - **LGPD:** `POST /api/v1/guests/{id}/export` e `/anonymize`.
  - **empresas:**
    - `GET`/`POST /api/v1/companies`, `GET`/`PUT /api/v1/companies/{id}`;
    - `/deactivate` e `/reactivate`.
- **Regras do servidor:**
  - documento cifrado e achado por índice cego;
  - listagens mostram o documento mascarado;
  - revelar exige permissão e fica na trilha;
  - mesclagem repõe as reservas;
  - anonimização é recusada com estadia ativa e exige aprovação;
  - anexos sensíveis são cifrados e servidos por URL assinada de curta duração;
  - **descrição do gênero** (desde o pin `57eb5fac5b8a`, M5 E15 do servidor): `genderDescription` em `GuestProfileRequest` e `GuestResponse`, exigida pela FNRH quando o gênero é `OTHER`. É dado pessoal gravado cifrado, recusado com outro gênero (`400 GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER`) e apagado quando o gênero muda sem reenviá-la. Na mesclagem, acompanha o gênero (`GENDER`);
  - o servidor envia à FNRH de forma assíncrona e revalida os hóspedes a cada tentativa: um perfil editado depois do check-in pode deixar a submissão `INVALID` (decisão E08 (d) do servidor). A fila é da M7 E10.

  As fontes são a ARCHITECTURE §8.3, a nota do brain `ZenyHotelManager - Módulo files` e as notas de hóspedes ligadas ao hub do servidor, além dos gates do M3 e do M4 do servidor.
- **Desde o pin `8c563cda0575` (M0 E04)**, nenhuma operação deste marco mudou, mas três regras do servidor (M6 E18, E20 e E21 dele) valem para todas as escritas:
  - **Campos com valor padrão:** deixaram de ser obrigatórios no contrato, e o SDK os gera como `Option`. Neste marco, são `GuestProfileRequest.vip`, `CreateGuestRequest.documents` e `MergeGuestRequest.takeFromMerged`. O `core` os envia sempre explícitos ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). O `GuestProfileRequest` serve à criação e à alteração, e no `PUT` o `vip` omitido volta a `false`, apagando o valor gravado.
  - **Entrada estrita:**
    - `""` ou texto em branco em UUID, inteiro ou booleano dá `400 INVALID_FORMAT`;
    - primitivo ausente ou `null` dá `REQUIRED`;
    - data só vale como `YYYY-MM-DD`.

    "Sem valor" é omitir o campo ou mandar `null`, nunca `""`.
  - **`409 CONCURRENT_UPDATE`:** o servidor desfez a escrita, e uma nova tentativa é possível. A mensagem do catálogo diz isso (M0 E04).
- **Design:** [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../superpowers/specs/2026-11-10-front-desktop-design.md), §6.2 (LGPD no cliente) e §6.4 (`ZENY_STORAGE_PUBLIC_ENDPOINT` para as URLs assinadas).

## Escopo

**Incluído:**

- busca e perfil;
- documentos, com revelação;
- dados sensíveis da FNRH;
- anexos e consentimentos;
- duplicados e mesclagem;
- restrição;
- exportação e anonimização;
- empresas;
- seed ampliado;
- roteiro do M5.

**Fora de escopo:**

- configuração da FNRH e a fila de envio (lista, reenvio e encerramento das submissões), na M7 E10;
- anonimização por prazo, que é job do servidor no M10.

## Restrições e invariantes

- **Regras transversais do design §6.2:**
  - nada de JSON ou `code` cru;
  - enum extensível tolerado;
  - uma `Idempotency-Key` por intenção;
  - `ETag` e `If-Match` com `412` tratado;
  - permissões efetivas, com o servidor decidindo.
- **LGPD:**
  - o número do documento revelado aparece só na tela que o pediu, some ao sair dela e nunca vai para log, cache, área de transferência automática nem preferências;
  - nenhum dado de hóspede em log ou em cache de disco;
  - o pacote de exportação é salvo só onde o usuário escolher, com aviso de dado pessoal.
- **Anexos:** o download sensível usa a URL assinada ou o conteúdo pela API, sem cópia persistente fora do destino escolhido pelo usuário.
- **Aprovação de superior:** ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- **Seed:** só dados fictícios.
- **Servidor:** só leitura, e o commit fixado não muda no marco.
- **Idioma:** UI em pt-BR e código em inglês.

## Hipóteses e decisões em aberto

| # | Hipótese ou decisão | Impacto se errada / sem decisão | Etapa afetada |
|---|---|---|---|
| H1 | Os domínios oficiais da FNRH (`GET /api/v1/fnrh/domains/{domain}`) servem para os campos de seleção dos dados sensíveis sem credencial do Serpro, a partir da semente local do servidor. **Confirmada na E06** (2026-11-23): Gerente e Recepcionista têm `fnrh.domains.read`, e a verificação ao vivo mostrou as escolhas | Os campos viram texto livre validado pelo servidor (plano B implementado na E06) | E06 |
| H2 | As URLs assinadas abrem do app com `ZENY_STORAGE_PUBLIC_ENDPOINT` configurado como no design §6.4. Conferido no servidor em 2026-11-23: os três tipos de anexo de hóspede são sensíveis, e a URL deles é do próprio servidor (o endereço que o app usou), não do armazenamento | Sem efeito para os anexos de hóspede desde a E07 (2026-11-23): o app tira da URL só o `token` e baixa pelo servidor configurado (ADR 0004), sem seguir o host; o `.env` continua valendo para outros anexos futuros não sensíveis | E07 |

## Definição global de pronto

- [ ] Comandos oficiais de build, teste e lint verdes.
- [ ] `smokeTest` verde contra o ambiente recriado.
- [ ] Teste de que o documento revelado não é escrito em disco nem em log.
- [ ] Roteiro `docs/demo/roteiro-m5.md`, acumulando os anteriores, executado pelo usuário no Windows.
- [ ] Nenhuma etapa depende de pedido ao servidor.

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

- Toda execução acontece no worktree/branch `roadmap/m5-hospedes-empresas`, criado ou retomado com `superpowers:using-git-worktrees`. Nunca execute na branch principal.
- Se a branch já existir com trabalho não integrado, continue nela. Se o lote anterior já foi integrado, crie a branch de novo a partir da `main` atualizada.
- Este roadmap é atualizado dentro da branch: tags e handoffs viajam com o código.

**Pré-voo do servidor**

Antes de escolher a etapa, rode `tools/server-drift.sh` e registre o resultado no relatório do lote:

- igual: siga;
- só acréscimos: siga, sem trocar o commit fixado;
- breaking change em operação usada pelo front: pare e recomende a rodada do M0.

O repositório do servidor é só leitura.

**Por etapa**

1. **Escolha:** a primeira etapa, na ordem do documento, marcada `#pendente` e com todas as dependências `#concluida`. Etapas `#bloqueada` e as que dependem delas ficam para trás.
2. **Conferência:** leia a seção da etapa, os handoffs das dependências e o código que eles citam. Se o código divergiu do que a etapa supõe, pare e relate.
3. **Início:** troque a tag para `#em-andamento` (índice e título).
4. **Plano:** use `superpowers:writing-plans`. A spec é a seção desta etapa mais o design citado em "Contexto confirmado"; as "Restrições e invariantes" entram como Global Constraints. Salve em `docs/superpowers/plans/AAAA-MM-DD-m5-hospedes-empresas-eNN.md`. Antes de executar, o plano passa pela revisão de arquitetura do `orquestrador` (`revisor-arquitetura`); as regras (rodadas, veredito, seção no plano) vivem só nele. A execução já está definida (abaixo): não pergunte ao usuário o método, apenas siga.
5. **Execução:** use `superpowers:subagent-driven-development` com esse plano, executado pelas souls conforme o ciclo por tarefa, a verificação mecânica dos testes e a revisão final da etapa definidos no `orquestrador` (as regras de encaixe vivem só nele). Não invoque `superpowers:finishing-a-development-branch` ao fim da etapa: ele roda uma vez, no fim do lote.
6. **Fechamento:** publique a captura de atualização do brain, se o bloco "Second Brain" se aplica. Marque `#concluida` (índice e título) só com a revisão final limpa e cada critério de aceite verificado com evidência. Diante de impedimento real, marque `#bloqueada` e preencha "Bloqueios" com causa, evidência, impacto e ação de desbloqueio. Preencha "Evidências e handoff". Rulings do ledger que mudam contrato, escopo, segurança, dados ou algo caro de desfazer vão para "Decisões para o usuário".

**Second Brain**

Vale se o `CLAUDE.md` tiver a seção "Conhecimento do projeto no Second Brain"; senão, ignore este bloco.

- O contexto da sessão precisa trazer a linha `BRAIN: carregado (ZenyHotelManager-DesktopFront)`, injetada pelo hook. Sem ela, pare e relate.
- Na conferência de cada etapa, leia as notas de tema do brain ligadas a ela e as capturas pendentes do projeto que tratem do assunto: são a referência técnica do projeto.
- No fechamento de cada etapa que mudou algo descrito no brain (inclusive o estado do roadmap), o orquestrador manda o `brain-escriba` publicar em `00 Inbox/` do vault a captura `ZenyHotelManager-DesktopFront - atualização m5-hospedes-empresas Eyy`, com o texto novo ou alterado de cada nota afetada e qual nota ele substitui ou complementa; o contrato de agente externo do vault fica com o `brain-escriba`. Nunca edite notas do brain nem registre referência técnica no `CLAUDE.md`.
- Pedido ao servidor (lacuna na API encontrada durante uma etapa): registre `PF-NN` em `docs/pedidos-servidor.md` e mande o `brain-escriba` publicar a captura `ZenyHotelManager - pedido do front PF-NN` seguida do título, conforme o design §8.

**Paradas**

Qualquer outra necessidade de intervenção é decidida pelo orquestrador pela opção recomendada, depois de avaliar prós e contras, com a ruling registrada; só decisão de arquitetura ou system design espera o usuário (regras em "Decisões" do `orquestrador`). O lote para ao concluir uma etapa com **Revisão humana: sim**, diante de decisão de arquitetura sem a qual nada mais anda, nas paradas que ficam com o usuário (push, deploy, publicação, instalação na máquina, apagar trabalho fora da etapa, segredo exposto), quando não resta etapa elegível e ao atingir o limite de etapas do prompt. Etapa que fica `#bloqueada` não para o lote: o orquestrador segue para a próxima elegível que não depende dela.

**Fim do lote**

1. Use `superpowers:finishing-a-development-branch` com a integração já decidida: merge local na `main`, conforme o passo de fechamento do `orquestrador` (branch atualizada e com gate verde, `merge --no-ff`, repositório limpo e pronto para o próximo orquestrador). Push e deploy ficam com o usuário: o relatório termina com o comando `git push origin main` pronto.
2. Liste as "Decisões para o usuário" acumuladas, que já foram tomadas pela opção recomendada, com prós e contras, para revisão. As de arquitetura que esperam o usuário vão como entrevista: perguntas de múltipla escolha, cada uma com uma opção recomendada e justificada (no Claude Code, `AskUserQuestion` com a recomendada em primeiro lugar e o rótulo "(Recomendado)"). Registre as respostas no handoff das etapas e em "Hipóteses e decisões em aberto".

## Prompt de execução

```text
Execute o roadmap docs/roadmaps/roadmap-m5-hospedes-empresas.md deste repositório seguindo a seção "Protocolo de execução" dele, com o plugin superpowers.

Limite desta execução: no máximo 4 etapas concluídas.

1. Confira a pré-condição do protocolo: esta sessão roda como orquestrador e as souls desenvolvedor, testador, revisor-seguranca e revisor-arquitetura estão disponíveis; se não, pare e diga como resolver. Leia CLAUDE.md (e AGENTS.md, se existir), docs/roadmaps/README.md e, no roadmap, o cabeçalho inteiro, o pré-requisito, o protocolo e o índice. Se o CLAUDE.md exigir o Second Brain, confira a linha BRAIN: carregado no contexto e leia o hub. Rode git status e git branch -a.
2. Se alguma etapa estiver #em-andamento, retome-a a partir do ledger do superpowers e do handoff; não recomece tarefas já commitadas.
3. Crie ou retome o worktree/branch roadmap/m5-hospedes-empresas com superpowers:using-git-worktrees. Não trabalhe na branch principal.
4. Rode o pré-voo do servidor (tools/server-drift.sh) e siga a regra do protocolo.
5. Repita, uma etapa por vez: escolha a próxima etapa elegível, marque #em-andamento, planeje com superpowers:writing-plans (spec = seção da etapa + design citado), execute com superpowers:subagent-driven-development, feche a etapa e preencha o handoff conforme o protocolo.
6. Pare nas paradas do protocolo ou ao atingir o limite.
7. No fim, rode superpowers:finishing-a-development-branch com merge local na main, conforme o fechamento do orquestrador: tudo commitado, pronto para git push origin main e o repositório pronto para o próximo orquestrador. Depois, liste as decisões tomadas e apresente como entrevista com opção recomendada só as de arquitetura que esperam por mim.

O repositório do servidor (/home/caio/repos/ZenyHotelManager) é só leitura: nunca escreva nele. Qualquer necessidade de intervenção: escolha a opção recomendada depois de uma avaliação crítica dos prós e contras e registre a ruling; intervenção humana só para decisão de arquitetura ou system design. Nunca faça push ou deploy. Não altere tags de etapas que não executou.

Ao parar, responda com: etapas concluídas e o resultado da revisão final de cada uma, a etapa atual e seu estado, o motivo da parada, as etapas #bloqueada com a ação de desbloqueio, o resultado do pré-voo, a branch e os commits do lote e o próximo passo sugerido.
```

## Índice de etapas

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E01 | Busca e perfil do hóspede | #concluida | — | Busca, perfil com a aba de dados e edição, documentos com revelação; o diálogo de hóspede da M2 abre o perfil |
| E06 | Dados sensíveis, consentimentos e dados complementares | #concluida | E01 | Abas de dados sensíveis da FNRH e de consentimentos no perfil; edição do endereço, das preferências e da restrição alimentar |
| E07 | Anexos do hóspede | #concluida | E06 | Aba de anexos no perfil: envio, remoção e abertura pelo download assinado |
| E02 | Duplicados e mesclagem | #concluida | E01 | Candidatos a duplicado e mesclagem, com a escolha do ramo da resposta que varia com a permissão (ADR 0010) para as três escritas |
| E08 | Restrição e o perfil a partir da recepção | #concluida | E02 | Lista de restrição no perfil e aviso na recepção; "Ver perfil" no diálogo de hóspede da M2 |
| E03 | Direitos do titular (LGPD) | #concluida | E01 | Exportação dos dados e anonimização com aprovação |
| E04 | Empresas | #concluida | E01 | Busca, cadastro, edição, desativação e reativação de empresas |
| E05 | Gate do marco M5 | #em-andamento | E02, E03, E04, E06, E07, E08 | Seed ampliado, roteiro do M5 e definição de pronto verificada |

---

## E01 — Busca e perfil do hóspede — #concluida

**Objetivo:** a área Hóspedes permite buscar por nome ou documento e abrir o perfil, com duas abas nesta etapa (as outras chegam na E06):

- **dados:** com edição;
- **documentos:** sempre mascarados, com acréscimo, remoção e o botão "revelar", que mostra o número só naquela tela e informa que o acesso fica registrado.

O diálogo de hóspede da M2 passa a abrir o perfil completo: **movido para a E02** em 2026-11-21 (ruling do orquestrador), porque a fiação nos três diálogos da recepção e das reservas passava do limite de 12 arquivos da fatia, e a E02 já mexe no mesmo diálogo para o aviso de restrição.

> **Divisão (2026-11-21, orquestrador):** a E01 original cobria seis grupos de operações (perfil, documentos, dados sensíveis, anexos, consentimentos e domínios da FNRH) e não cabia nas 3 fatias de até ~60 min e 12 arquivos de produção que um plano comporta. Ficaram aqui a busca, o perfil, a aba de dados e a de documentos, com os critérios correspondentes. As abas de dados sensíveis, anexos e consentimentos foram para a nova **E06**, com os critérios do anexo e dos dados sensíveis e as hipóteses H1 e H2. O objetivo do marco não mudou.

**Por que agora:** é a peça de LGPD mais visível para o gerente, e as demais etapas do marco partem dela.

**Dependências:** nenhuma dentro deste roadmap (exige o gate do M4).

**Escopo:**

- **Perfil:**
  - `GET`/`POST /api/v1/guests`, `GET`/`PUT /api/v1/guests/{id}`;
  - `POST /api/v1/guests/search-by-document`.
- **Documentos:** `POST /api/v1/guests/{id}/documents`, `/remove` e `/reveal`.
- **Descrição do gênero:** campo `genderDescription` na aba de dados, visível e exigido só com o gênero `OTHER`. Ao trocar o gênero, o campo some e a tela avisa que a descrição será apagada.

**Fora de escopo:** dados sensíveis, anexos e consentimentos (E06); a edição do endereço, das preferências e da restrição alimentar (E06) e do vínculo com a empresa (E04), que nesta etapa aparecem só para leitura e são reenviados com o valor lido no `PUT`; o cadastro de hóspede pela área (continua no seletor da M2); mesclagem (E02) e exportação e anonimização (E03).

**Critérios de aceite:**

- [x] As listagens e o perfil mostram o documento só mascarado.
- [x] "Revelar" mostra o número e, ao sair da tela, ele não fica em memória de tela nem em disco. Teste do *state holder* e teste de que nenhum arquivo escrito pelo app contém o número.
- [x] A revelação aparece na trilha de auditoria do servidor, conferida por `curl` em `GET /api/v1/audit-entries` como administrador.
- [x] Gênero `OTHER` com descrição grava e reaparece no perfil. Mandar descrição com outro gênero mostra em pt-BR a recusa `GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER`, sem `code` cru. A descrição não vai para log nem para cache (teste do *state holder*).
- [x] Editar o perfil de um hóspede VIP sem mexer no VIP mantém o VIP. Um teste da fachada prova que o `PUT` reenvia o `vip` lido ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)), e um campo opcional limpo na tela vai como ausente ou `null`, nunca como `""`.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- ARCHITECTURE §8.3 do servidor: o documento inteiro sai só por ação própria, com permissão e trilha.
- Partes independentes: depois da busca e da casca do perfil, as abas usam operações distintas e não dependem umas das outras (documentos: `…/documents`, com `/remove` e `/reveal`).
- Desde a M0 E04, o `GuestsFacade` já envia `vip` e `documents` explícitos na criação (o diálogo de hóspede da M2). A edição segue a mesma regra, com o valor lido do perfil: o `vip` é o caso que apaga dado se for omitido (ADR 0014; handoff da M6 E20 do servidor).
- O testador da M0 E04 sugeriu, para esta etapa, uma guarda estática contra construtor futuro que omita um campo do ADR 0014.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-23): `#concluida`.** Interrompida a pedido do usuário em 2026-11-21 antes da revisão final, retomada no lote de 2026-11-23: testador de etapa concluído, revisão final com uma rodada de correção e re-revisão escopada **aprovada**. Captura no brain: não se aplica (o `CLAUDE.md` não tem a seção do Second Brain).
- **Retomada (2026-11-23):**
  - gate em `a9e1c25` vermelho só pelo ktlint de um teste do testador (`2a4f0dd`); o testador o corrigiu (`6cae54c`) e atacou o que tinha ficado de fora (`643246e`, 17 testes: `GuestProfileConflictAtaqueTest` 8 e `GuestConcurrencyAtaqueTest` 9), com o `409 CONCURRENT_UPDATE` no `core` e no estado, as respostas antigas da busca por documento e do `loadMore`, a escrita de documento contra a edição e os enums fechados (`gender`, `status`, tipo de documento → `IncompatibleResponse`). Achou o defeito **D1**: a edição dos Dados abria com uma escrita de documento em voo e salvava com o `If-Match` velho (412 provocado pelo próprio usuário, com o digitado descartado);
  - **revisão final** (`revisor-seguranca`, opus) sobre `e50ffda..643246e`: bloqueada por 1 Crítico (C1 = D1), 0 Importantes, 3 Menores (m1 KDoc deslocado; m2 lista da busca velha depois de salvar; m3 falha local mostrada como erro de rede, inalcançável). Os 9 `ASSERCAO_REMOVIDA` da integridade foram julgados justificados; scanner limpo; seção "Revisão de arquitetura" coerente com o ledger;
  - **rodada 2** (a única desta retomada; a rodada 1 foi a do gate de `8f42158`): `8362f05` (desenvolvedor: `canEdit` exige que não haja escrita de documento em voo, cobrindo acréscimo e retirada; m1) e `e5c3f22` (testador: o teste do D1 fortalecido, com a variante da retirada). Re-revisão escopada (opus): **aprovada**, C1 e m1 resolvidos, sem achado novo.
- **Plano:** [`docs/superpowers/plans/2026-11-21-m5-hospedes-empresas-e01.md`](../superpowers/plans/2026-11-21-m5-hospedes-empresas-e01.md), em 3 fatias. A revisão de arquitetura (`revisor-arquitetura`, opus) bloqueou nas rodadas 0 e 1 e aprovou com notas na rodada 2:
  - rodada 0: intenção e aprovação que o contrato não tem, `ETag` velho depois de mexer em documento, fiação pelo `ServerConnection` e pela M2, corte de escopo sem registro e log sem teste;
  - rodada 1: o gênero é enum fechado (ADR 0007), e um `CompositionLocal` contrariava o ADR 0013.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `e50ffda`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `3383b7d` (início e divisão da E01), `8ec5950` (plano), `b957e4e` e `9197bc6` (correções do plano), `9ab9f9f` (aprovação), `16b688c` ("Ver perfil" para a E02), `4abf085` e `8c40f13` (roteiros);
  - **Task 1** (`core`), `9ab9f9f..dd6524f`: perfil com `ETag`, `PUT` completo com `If-Match` e todos os campos explícitos (ADR 0014), guarda estática do `GuestProfileRequest`, ações de documento e `GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER` no catálogo. Revisão de fatia (sonnet): aprovada, 0 Críticos e 0 Importantes;
  - **Task 2** (área Hóspedes, busca, perfil e aba Dados), `dd6524f..e53c884`: 4 commits do desenvolvedor e `e53c884` do testador, que adaptou 4 testes de ataque dele (Hóspedes deixou de ser área sem tela). Revisão de fatia (opus): aprovada, 0 Críticos e 0 Importantes; os 9 `ASSERCAO_REMOVIDA` foram julgados justificados;
  - **Task 3** (aba Documentos com revelação), `e53c884..8f42158`: 7 commits e 2 rodadas de correção (`8e44e5a`, `21faabd`, `8f42158`). Revisão de fatia (opus): bloqueou com 2 Importantes (a verificação ao vivo falhava, e acrescentar documento com a edição aberta provocava 412 do próprio cliente); a re-revisão escopada aprovou;
  - correção do gate: `39866f5` (desenvolvedor, `detektTest`) e `0063161` (testador, leitura de `IMPLEMENTED_AREAS` independente de quebra de linha);
  - testador de etapa: `2a4f0dd` (22 testes: `GuestProfileFacadeAtaqueTest` 7, `GuestStatesAtaqueTest` 11, `GuestDataFormAtaqueTest` 4; sem defeito de produção), `6cae54c` (ktlint) e `643246e` (17 testes; o D1);
  - rodada 2 do fim da etapa: `8362f05` (desenvolvedor) e `e5c3f22` (testador).
- **Gate do projeto:** em `8f42158`, vermelho (`:app:detektTest` e `tests/test_roteiro_m1_ataque.sh`); em `8c40f13`, verde; em `a9e1c25`, vermelho (ktlint do `2a4f0dd`); em `643246e`, vermelho só pelo teste do D1 (3300 testes, 1 falha); **em `e5c3f22`, verde**: BUILD SUCCESSFUL e `tests/run.sh` com 73 arquivos, 0 falhas e 1 com casos pulados.
- **Verificação mecânica** (`--base e50ffda`, em `e5c3f22`): exit 1, com os 9 `ASSERCAO_REMOVIDA` da Task 2 (Hóspedes deixou de ser "(em breve)"), julgados justificados na revisão de fatia e na revisão final; a rodada 2 (`--base 643246e`) saiu com exit 0.
- **Scanner** (em `643246e`; a rodada 2 não mexeu em dependência): `osv-scanner scan source -r --no-ignore .` leu os 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes): "No issues found".
- **Revisão final:** bloqueada (C1) em `643246e`; **aprovada** na re-revisão escopada de `643246e..e5c3f22`.
- **Verificação ao vivo** (`LiveGuestProfileCheck`, `ZENY_LIVE_GUESTS=1`, contra o `zeny-front`): falhou em `56a2f59` (o campo da busca mostrava o CPF digitado) e em `21faabd` (duas raízes na captura); **passou em `8f42158`** (1 teste, 0 pulados, 0 falhas). As capturas `app/build/live/guest-masked.png` e `guest-gender.png` mostram só `CPF ***9796 · BR` e o gênero "Outro" com a descrição relida. Cada execução deixa no `zeny-front` um hóspede "Hóspede Verificação E01" com CPF gerado, porque o contrato não apaga.
- **Critérios verificados:**
  1. Documento só mascarado nas listagens e no perfil: testes da busca e do perfil; captura `guest-masked.png`.
  2. "Revelar" some ao sair e não vai a disco nem a log: `GuestDocumentsStateTest` (ocultar, trocar de aba, fechar, resposta atrasada descartada), `revealedNumberIsNeverWrittenToDiskNorLog` e, do testador, a variante pelo `ZenyCore` real.
  3. Revelação na trilha: `curl` como administrador em `GET /api/v1/audit-entries` mostrou `guests.guest-document.reveal` do documento `01a1fc7d-c8bf-7656-9e1d-f367c40916e0` (2026-11-21T05:04:27Z).
  4. Gênero `OTHER` com descrição grava e reaparece: `LiveGuestProfileCheck` e `guest-gender.png`; recusa em pt-BR e descrição fora de log: `GuestEditStateTest`.
  5. VIP preservado e campo limpo como `null`: o teste da fachada (`GuestProfileFacadeTest`, `vip` e campos não editados reenviados, nunca `""`) e o do estado (`GuestEditStateTest`, perfil VIP salvo sem mexer no VIP envia `vip = true`).
- **Decisões para o usuário** (tomadas pela opção recomendada):
  - **Divisão da E01** em E01 e E06, porque não cabia em 3 fatias. A E05 passou a depender da E06.
  - **Escopo da aba Dados:** edita também o `vip`. Endereço, preferências e restrição alimentar ficam só para leitura e foram para a E06; o vínculo com a empresa foi para a E04, que passou a depender da E01. Custo: o gerente não edita o endereço até a E06.
  - **Sem "Novo hóspede" na área:** o cadastro continua no seletor da M2.
  - **"Ver perfil" no diálogo de hóspede da M2 foi para a E02**, porque passaria do limite de 12 arquivos da fatia. A E02 já mexe nesse diálogo. Custo: o atalho chega uma etapa depois.
  - **"Retirar" documento pede confirmação**, por ser ação destrutiva sobre dado pessoal.
  - **Roteiros do M1 ao M4:** o menu passou a mostrar "Hóspedes" sem "(em breve)".
- **Notas para a próxima etapa:**
  - O número digitado na busca por documento fica no campo até fechar a área (decisão de produto para a E02 ou a E06).
  - `GuestProfileState.replaceVersion` não sobe a geração; uma `reload()` em voo poderia sobrescrever a versão nova (hoje sem caminho pela UI).
  - Menores registrados, sem correção: `IllegalArgumentException` local mostrada como erro de rede (inalcançável pela tela); `DOCUMENT_NUMBER_INVALID` com a mensagem genérica do catálogo.
  - **Para a E06** (que mexe na aba Dados): depois de salvar o perfil e fechar o diálogo, a linha da busca continua com o nome e o VIP antigos até uma nova busca (m2 da revisão final); e o "Editar" some sem explicação enquanto um documento é gravado (sugestão s1 da re-revisão: uma frase curta ou o botão desativado).
  - **Para a E02:** o `GuestProfileDialog` não confere `guests.profiles.read` sozinho (Task 2 m4): o `GuestProfileOpener` só pode ser entregue com essa permissão, e o teste de casca deve cobrir o caso sem ela.
  - Não atacado pelo testador: testes de mutação (a sensibilidade foi argumentada, e a do D1 provada pelo gate vermelho).
  - A `main` do servidor avançou para `1001da7ab562` em 2026-11-21 e para `2e610c7e81e3` em 2026-11-23 (pré-voo aditivo, código 11; o ambiente mudou só em `docker/gate/`). O pin fica em `8c563cda0575` até o fim do marco.

---

## E06 — Dados sensíveis, consentimentos e dados complementares — #concluida

**Objetivo:** o perfil do hóspede ganha duas abas e completa a aba Dados:

- **dados sensíveis da FNRH**, com as seleções vindas dos domínios oficiais;
- **consentimentos**, com concessão e revogação;
- na aba **Dados**, a edição do endereço, das preferências e da restrição alimentar.

> Criada em 2026-11-21 pela divisão da E01 (ver a nota na E01).
>
> **Divisão (2026-11-23, orquestrador):** os anexos foram para a nova **E07**, com o critério do anexo e a hipótese H2. Eles somam um envio multipart, o vínculo, a remoção, o download pela URL assinada, a abertura em memória e o "salvar como", e não cabiam nas 3 fatias de até ~60 min e 12 arquivos de produção ao lado do resto. O objetivo do marco não mudou.

**Por que agora:** completa o perfil antes da mesclagem e da LGPD, que mostram os mesmos dados.

**Dependências:** E01.

**Escopo:**

- **Dados sensíveis:** `PUT /api/v1/guests/{id}/sensitive-data`.
- **Seleções da FNRH:** valores de `GET /api/v1/fnrh/domains/{domain}` (H1).
- **Consentimentos:** `GET`/`POST /api/v1/guests/{id}/consents` e `/revoke`.
- **Endereço, preferências e restrição alimentar** na aba Dados (vindos da E01, que os mostra só para leitura): edição pelo `PUT /api/v1/guests/{id}`, com o `If-Match` e todo o resto do perfil reenviado com o valor lido (ADR 0014). A restrição alimentar exige o consentimento ativo `DIETARY_RESTRICTIONS` (`422 DIETARY_RESTRICTIONS_REQUIRE_CONSENT`), e o endereço exige residência no Brasil (`400 ADDRESS_REQUIRES_BRAZIL_RESIDENCE`).

**Fora de escopo:** anexos (E07); mesclagem (E02) e exportação e anonimização (E03).

**Critérios de aceite:**

- [x] Os dados sensíveis gravados não aparecem em nenhuma listagem.
- [x] Um consentimento concedido aparece na aba e, revogado, mostra a revogação.
- [x] Editar o endereço, as preferências e a restrição alimentar (com o consentimento ativo) grava e reaparece no perfil, sem apagar o resto (o `vip` e os demais campos reenviados).

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Partes independentes: dados sensíveis (`…/sensitive-data`) e consentimentos (`…/consents`) usam operações distintas e não dependem uma da outra; a restrição alimentar depende do consentimento.
- Da E01 (revisão final e re-revisão): depois de salvar o perfil e fechar o diálogo, a linha da busca continua com o nome e o VIP antigos até uma nova busca; e o "Editar" some sem explicação enquanto um documento é gravado.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante (H1 tem o plano B na própria hipótese).

**Evidências e handoff:**

- **Estado (2026-11-23): `#concluida`.** Revisão final com uma rodada de correção e re-revisão escopada **aprovada**. Captura no brain: não se aplica (o `CLAUDE.md` não tem a seção do Second Brain).
- **Plano:** [`docs/superpowers/plans/2026-11-23-m5-hospedes-empresas-e06.md`](../superpowers/plans/2026-11-23-m5-hospedes-empresas-e06.md), em 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueada na rodada 0 (I1 corrida de versão na releitura depois do consentimento; I2 restrição alimentar travada podia ir `null` e apagar dado de saúde; I3 revogação escondida fora de `ACTIVE`, contra a regra de LGPD do contrato; I4 UF sem regra de enum fechado; 10 Menores) e aprovada com notas na rodada 1.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `53ee553`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `98759bb` (início), `a395fe1` (plano e divisão da E07), `4a4d955` (correção do plano), `b2f85e1` (aprovação);
  - **Task 1** (`core`: `GuestPrivacyFacade`, tipos de entrada, `PUT` com endereço, preferências e restrição da edição, `SENSITIVE_DATA_INVALID` no catálogo), `b2f85e1..a81ee0d`. Revisão de fatia (sonnet): aprovada; a lacuna Importante (o reenvio dos valores lidos ficou no `app` sem teste) foi coberta na Task 2;
  - **Task 2** (aba Consentimentos, trava única de escrita, edição de endereço, preferências e restrição alimentar), `a81ee0d..33b2980`. Revisão de fatia (opus): aprovada, 0 Críticos e 0 Importantes;
  - **Task 3** (aba Dados FNRH, busca refeita depois de salvar, `LiveGuestPrivacyCheck` e 5 Menores da Task 2), `33b2980..422e10a`. Revisão de fatia (opus): aprovada, 0 Críticos e 0 Importantes;
  - testador de etapa: `d4edd7c` e `0261dbe` (26 testes: `GuestPrivacyFacadeAtaqueTest` 9 e `GuestPrivacyAtaqueTest` 17), com 2 defeitos (D1 a falha da gravação sensível sumia ao trocar de aba; D2 o sobrevivente aberto na aba Dados FNRH não lia as escolhas);
  - rodada 1 do fim da etapa: `0efafaa` (desenvolvedor: D1, D2 e 4 Menores).
- **Gate do projeto:** em `422e10a`, verde; **em `0efafaa`, verde**: BUILD SUCCESSFUL e `tests/run.sh` com 73 arquivos, 0 falhas e 1 com casos pulados (`test_gen_env_ataque.sh`, sem busybox).
- **Verificação mecânica** (`--base 53ee553`, em `0efafaa`): exit 1, com 3 `ASSERCAO_REMOVIDA` em `GuestProfileFacadeTest.kt` (o `PUT` deixou de copiar do perfil lido endereço, preferências e restrição; substituídos por testes mais fortes), julgados justificados na revisão de fatia e na final.
- **Scanner** (em `422e10a`; a rodada não mexeu em dependência): `osv-scanner scan source -r --no-ignore .` leu os 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes): "No issues found".
- **Revisão final** (`revisor-seguranca`, opus): em `422e10a`, aprovada com ressalvas (1 Importante: a falha da gravação dos dados sensíveis sumia ao trocar de aba); **aprovada** na re-revisão escopada de `422e10a..0efafaa`.
- **Verificação ao vivo** (`LiveGuestPrivacyCheck`, `ZENY_LIVE_GUESTS=1`, contra o `zeny-front` em `8c563cda0575`): **passou em `422e10a`** (1 teste, 0 pulados, 0 falhas, hóspede `01a20945-8c8b-70fd-b0cd-9f4b487f204f`). As capturas `app/build/live/guest-privacy-data.png`, `guest-privacy-sensitive.png` e `guest-privacy-revoked.png` mostram o endereço, as preferências e a restrição relidos com o VIP mantido, só "Dados sensíveis gravados" com o formulário em branco, e a restrição vazia depois da revogação. O proxy do `zeny-front` estava parado (saiu há 2 dias) e foi subido com `tools/server-env/up.sh`, sem mexer nos volumes.
- **Critérios verificados:**
  1. Dados sensíveis fora de qualquer listagem: `GuestsAreaTest.theRecordedSensitiveLabelAppearsNowhere` (as quatro abas e a busca relida) e a captura `guest-privacy-sensitive.png`.
  2. Consentimento concedido aparece e, revogado, mostra a revogação: `GuestConsentsStateTest` e a verificação ao vivo.
  3. Endereço, preferências e restrição (com o consentimento ativo) gravam e reaparecem sem apagar o resto: `GuestEditStateTest` (`savingWithoutTouchingTheNewFieldsResendsTheReadValues`, VIP preservado, restrição travada reenvia o lido) e a verificação ao vivo.
- **Decisões para o usuário** (tomadas pela opção recomendada):
  - **Divisão da E06** em E06 e E07 (anexos), porque não cabia em 3 fatias; a E05 passou a depender da E07.
  - **Revogar consentimento em qualquer situação do perfil** (inclusive anonimizado e unificado), como o contrato permite (LGPD art. 8º §5º); conceder só no perfil ativo.
  - **Restrição alimentar travada reenvia o valor lido** no `PUT` (sem consentimento ativo conhecido, nunca apaga).
  - **Escolhas de deficiência** = opções da FNRH sem o "Sim", seguidas dos tipos (o servidor faz o inverso no envio à FNRH); sem `fnrh.domains.read` ou com os domínios fora do ar, campo de código validado pelo servidor.
  - **Valores sensíveis ficam no formulário quando a gravação falha** (para corrigir o código recusado) e somem ao gravar, sair da aba, reler ou fechar.
- **Notas para a próxima etapa (E07, que mexe nas mesmas abas e no `GuestProfileState`):**
  - Resíduo do D1: no plano B (campo de código), a recusa `SENSITIVE_DATA_INVALID` vai para o `disabilityError`, que ainda é zerado ao trocar de aba; com o usuário em outra aba durante a gravação, a recusa some (copiar o erro pendente para o `error` antes de zerar).
  - O aviso de releitura falha diz "recarregue antes de editar", mas não há botão de recarregar com o perfil carregado; trocar o texto (ou criar a ação) e zerar o aviso no `replaceVersion`.
  - A aba Consentimentos não mostra "Gravando…" durante a própria escrita; o rótulo "Consentimentos" quebra em duas linhas.
  - A busca refeita depois de salvar volta à primeira página; a coluna de documentos da linha fica velha depois de acrescentar ou retirar documento (só a edição dos Dados refaz a busca).
  - O código de deficiência digitado no plano B vai só sem os espaços das pontas; passar para maiúsculas evitaria a recusa de "fisica".
  - A verificação ao vivo confere a busca sem relê-la depois de gravar os dados sensíveis (a prova unitária relê). Na próxima rodada ao vivo, guardar o XML antes do gate, que o sobrescreve.

---

## E07 — Anexos do hóspede — #concluida

**Objetivo:** o perfil do hóspede ganha a aba Anexos, com envio, remoção e abertura pelo download assinado.

> Criada em 2026-11-23 pela divisão da E06 (ver a nota na E06).

**Por que agora:** completa o perfil antes da mesclagem e da LGPD, que mostram os mesmos dados.

**Dependências:** E06 (mexe nas mesmas abas do perfil).

**Escopo:**

- **Anexos:**
  - `GET`/`POST /api/v1/guests/{id}/attachments` e `/remove`;
  - `POST /api/v1/files`, `GET /api/v1/files/{id}/download-url` e `/content`.

**Fora de escopo:** mesclagem (E02) e exportação e anonimização (E03).

**Critérios de aceite:**

- [x] O anexo enviado aparece no perfil e abre pelo download assinado contra `zeny-front`.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- As restrições de LGPD e de anexos valem inteiras: download sensível pela URL assinada ou pelo conteúdo da API, sem cópia persistente fora do destino escolhido pelo usuário.
- Conferido no servidor fixado (2026-11-23): as finalidades de hóspede são `guests.id-document-photo` e `guests.minor-authorization-photo` (JPEG ou PNG, reencodadas) e `guests.document-pdf` (PDF), todas sensíveis e de até 10 MB. O anexo sensível sai por uma URL do próprio servidor (`/api/v1/files/{id}/content?token=…`), e cada emissão e download vão para a trilha. Listar e baixar exigem `guests.attachments.read`; enviar, vincular e retirar, `guests.attachments.manage`.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- URL assinada inacessível (H2): sem efeito para os anexos de hóspede (o app baixa pelo servidor configurado com o `token`).

**Evidências e handoff:**

- **Estado (2026-11-23): `#concluida`.** Revisão final aprovada (0 Críticos, 0 Importantes), com duas rodadas de correção no fim da etapa (o `detektMain` do gate e o defeito do testador) e a re-revisão escopada **aprovada**. Captura no brain: não se aplica.
- **Plano:** [`docs/superpowers/plans/2026-11-23-m5-hospedes-empresas-e07.md`](../superpowers/plans/2026-11-23-m5-hospedes-empresas-e07.md), em 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueada na rodada 0 (I1 "Retirar" escondido fora de `ACTIVE`; I2 o `PdfViewer`, o salvar e o seletor não atendiam ao aviso, à impressão e ao título; I3 a decodificação por `ImageIO` criaria temporário invisível ao teste; I4 o seletor de abrir sem teste e com filtro ignorado no Windows; 10 Menores) e aprovada com notas na rodada 1.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `79d40c4`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `32a851f` (início), `673f60a` (plano), `bbb4627` (correção do plano), `1c8201c` (aprovação);
  - **Task 1** (`core`: `GuestAttachmentsFacade`; `design`: seletor de abrir, `FileDialogSaveChooser` com título, `PdfViewer` generalizado), `1c8201c..b3b74a3`, com a rodada 1 da fatia (I1: o `token` da URL assinada vazava na causa de `ApiError.Network` num timeout; corrigido em `71be7d4`). O testador corrigiu à parte um flake anterior do `PdfActionsTest` (`34d21f5`);
  - **Task 2** (aba Anexos: lista, envio, retirada, abas roláveis), `b3b74a3..4f69320`, com a rodada 1 da fatia (I1: o bloco de envio aparecia durante a retirada);
  - **Task 3** (abrir em memória, "Salvar como…", resíduos da E06, `LiveGuestAttachmentCheck`), `4f69320..440cdef`;
  - rodada 1 do fim da etapa (gate): `a0c0afc` (`PdfViewerOptions`; `@Suppress` justificado no `GuestProfileDialog`);
  - testador de etapa: `2ec84f2` e `d8438ed` (23 testes: `GuestAttachmentsFacadeAtaqueTest` 8 e `GuestAttachmentsAtaqueTest` 15), com 1 defeito (tipo que não é PNG/JPEG decodificado como imagem);
  - rodada 2 do fim da etapa: `bcf0061`, `a36dded`, `daf726f` (só PNG e JPEG vão ao Skia, com teto de dimensões lido do cabeçalho; "Abrir" não apaga o porquê de um envio pendente; a verificação ao vivo retira o anexo se cair no meio).
- **Gate do projeto:** em `440cdef`, vermelho só no `detektMain` (dois `LongParameterList`); em `a0c0afc`, verde; **em `daf726f`, verde**: BUILD SUCCESSFUL e `tests/run.sh` com 73 arquivos, 0 falhas e 1 com casos pulados.
- **Verificação mecânica** (`--base 79d40c4`, em `daf726f`): exit 1, com 3 `ASSERCAO_REMOVIDA` em testes do desenvolvedor (o texto do aviso de releitura e o código de deficiência em maiúsculas, resíduos da E06), julgados justificados na revisão de fatia e na final.
- **Scanner** (em `440cdef`; nenhuma dependência mudou depois): `osv-scanner scan source -r --no-ignore .` leu os 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes): "No issues found".
- **Verificação ao vivo** (contra o `zeny-front` em `8c563cda0575`): `LiveGuestAttachmentCheck` passou em `440cdef` e de novo em `daf726f`, junto com a `LiveGuestPrivacyCheck` e a `LiveGuestProfileCheck` (1 teste, 0 pulados, 0 falhas cada). A trilha, consultada como administrador, mostra para o anexo `01a209d7-c0ed-72fc-b555-6c9f1cf04512`: `files.file.upload`, `files.file.attach`, `guests.guest-attachment.attach`, `files.file.issue-download-url`, `files.file.download`, `files.file.delete` e `guests.guest-attachment.remove`.
- **Critério verificado:** o anexo enviado aparece no perfil e abre pelo download assinado contra o `zeny-front` (verificação ao vivo e trilha acima; teste de disco `GuestAttachmentsDiskTest` com o `core` real, um PNG e um PDF decodificados de verdade, `tmpdir` sem escrita e nada gravado fora do destino escolhido).
- **Decisões para o usuário** (tomadas pela opção recomendada; a partir de 2026-11-23, também por instrução do usuário de substituir a revisão humana):
  - **Anexo sem "Imprimir"** (o ADR 0009 trata da impressão dos documentos do servidor).
  - **Nome neutro `anexo.<ext>` no envio**: o servidor não recebe o nome original (o SDK não escapa o nome e ele pode ter dado pessoal).
  - **Download pelo `token` contra o servidor configurado**, sem seguir a URL assinada (ADR 0004); a H2 deixa de valer para os anexos de hóspede.
  - **"Retirar" em qualquer situação do perfil** (inclusive unificado), como a revogação de consentimento da E06; "Enviar arquivo" só no perfil ativo.
  - **Os bytes de um envio que falhou ficam em memória** para o "Tentar de novo" até o sucesso, a troca de arquivo ou finalidade, ou o fechamento do perfil.
  - **O aviso de dado pessoal no "Salvar como…" é uma etapa de confirmação** (Cancelar/Continuar).
  - **"Abrir" fica fora da trava única de escrita** (é leitura; um download por vez).
  - **Abas roláveis** no perfil (cinco abas).
- **Riscos residuais (registrados, sem correção):**
  - o PDF do anexo não é regravado pelo servidor e é interpretado pelo PDFBox no cliente: um PDF hostil enviado por quem tem `guests.attachments.manage` pode prender uma thread ou estourar memória; fechar o visualizador não interrompe a renderização em curso;
  - entre a conferência dos atributos e a abertura, um processo local pode trocar o arquivo escolhido por um FIFO, e a leitura trava (com a trava de escrita presa);
  - "somem" quer dizer que a referência aos bytes é solta e o coletor os recolhe; o `ByteArray` não é zerado (zerar corromperia um salvar em curso, e há outras cópias que o app não controla).
- **Notas para a próxima etapa:**
  - Menores sem correção: com um envio pendente, um "Abrir" que falha deixa o erro dele ao lado do "Tentar de novo" e um "Abrir" seguinte não o limpa; o filtro de formato olha o tipo declarado, não o formato que o `Codec` reconhece (GIF/WebP rotulado como PNG ainda é decodificado); nenhum teste isola o teto de 40 megapixels; o `OutOfMemoryError` de uma imagem-bomba só é contido pelo teto de dimensões; o teste de disco não captura logs do JUL e usa um PDF de página em branco (sem fonte nem JPEG embutido); "Gravando…" sem constante; `awaitRenders` do `PdfActionsTest` sem prazo; trocar a finalidade com envio em voo só pela API.
  - **Para a E02:** a busca refeita depois de salvar volta à primeira página, e a coluna de documentos da linha fica velha depois de escrever documento (só a edição dos Dados refaz a busca).
  - Comportamento no Windows não verificado (alvo da demo): o filtro `*.jpg;*.jpeg;*.png` do `FileDialog` nativo e o envio a partir de uma pasta do OneDrive. Entra no roteiro do gate (E05).
  - Processo: dois commits intermediários da rodada 2 entraram com o lint vermelho (corrigido no seguinte); o desenvolvedor commitou com o detekt falhando num comando encadeado.

---

## E02 — Duplicados e mesclagem — #concluida

**Objetivo:** o gerente vê os candidatos a duplicado, compara dois perfis lado a lado e mescla um no outro, e as reservas passam ao perfil que fica. O `core` passa a escolher o ramo da resposta que varia com a permissão (ADR 0010) nas três escritas (mesclagem, restrição e retirada da restrição).

> **Divisão (2026-11-23, orquestrador):** a E02 original somava a escolha do ramo do `oneOf`, os candidatos, a comparação e a mesclagem, o par de duplicados no seed, a restrição no perfil e na recepção e o "Ver perfil" nos três diálogos da M2, e não cabia nas 3 fatias de até ~60 min e 12 arquivos de produção. Ficaram aqui o `core` das três escritas, os duplicados e a mesclagem; a restrição na tela e o perfil a partir da recepção foram para a nova **E08**.
>
> **Critério revisto (2026-11-23, orquestrador, pela instrução do usuário de substituir a revisão humana):** o contrato fixado não declara aprovação na mesclagem (sem `X-Approval-Token` nem `APPROVAL_REQUIRED`; o servidor só exige `guests.profiles.merge`, dada ao Gerente). O critério "sem permissão, a mesclagem abre o diálogo de aprovação" virou "sem `guests.profiles.merge`, a mesclagem não é oferecida, e o `403` mostra a mensagem do catálogo". Vai para "Decisões para o usuário".

**Por que agora:** mostra o cuidado com a qualidade do cadastro.

**Dependências:** E01.

**Escopo:**

- **Duplicados:** `GET /api/v1/guests/duplicate-candidates`.
- **Mesclagem:** `POST /api/v1/guests/{id}/merge`, com o `If-Match` do sobrevivente.
- **Restrição no `core`:** `POST /api/v1/guests/{id}/restrict` e `/lift-restriction` na fachada, pela mesma escolha de ramo (a tela é da E08).
- **Seed:** um par de duplicados, com uma reserva futura no perfil que será absorvido.

**Fora de escopo:** nenhuma regra de deduplicação no cliente; a restrição na tela e o "Ver perfil" da recepção (E08).

**Critérios de aceite:**

- [x] O seed tem um par de duplicados. Ele aparece nos candidatos e, depois de mesclado, as reservas do perfil absorvido passam ao perfil que fica (conferido pela reserva, cujo hóspede passa a ser o sobrevivente).
- [x] Sem `guests.profiles.merge`, a mesclagem não é oferecida, e o `403` mostra a mensagem do catálogo.
- [x] Teste da fachada do `core` ([ADR 0010](../adr/0010-resposta-que-varia-com-a-permissao.md)), nas três escritas:
  - um corpo com `fullName` vira o perfil completo, com o `ETag`;
  - `{id, restricted}` vira o resumo, com o `ETag`;
  - um corpo que não casa com nenhum ramo, ou casa com os dois, dá `IncompatibleResponse`.
- [x] Com o resumo (quem não tem `guests.profiles.read`), a tela da mesclagem conclui a ação sem erro e sem tentar mostrar campos do perfil.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Desde o pin `5e06f16d51ff` (M0 E03), `restrictGuest`, `liftGuestRestriction` e `mergeGuests` respondem `oneOf: [GuestResponse, GuestWriteSummaryResponse]`, sem discriminador (M6 E17 do servidor; ARCHITECTURE §7 dele). Com `guests.profiles.read` vem o perfil inteiro; sem ela, só `{id, restricted}`. A versão vai no `ETag`. O SDK gerado devolve `HttpResponseTyped<JsonElement>` nas três.
- O tratamento está decidido no ADR 0010. O `core` escolhe o ramo pelo `required`: o completo exige `fullName`, e o resumo exige `restricted`. Ele decodifica com o serializer gerado e devolve um resultado tipado, falhando fechado. Esta é a primeira etapa que implementa a regra. Faça a escolha do ramo reaproveitável para as próximas respostas desse tipo.
- O tipo que o ogen gera para essas respostas está caracterizado no teste do `sdk` da M0 E03 (ver o handoff dela).
- Desde o pin `8c563cda0575`, o `takeFromMerged` do `MergeGuestRequest` é opcional no contrato, e o padrão do servidor é nenhum dado do absorvido. A fachada o envia sempre explícito, `[]` quando o gerente não escolheu nenhum (ADR 0014).
- Mesclar com documento do mesmo tipo e país e números diferentes dá `409 GUEST_MERGE_DOCUMENT_CONFLICT`: o par do seed não pode cair nisso.
- Partes independentes, para as ondas do plano: a escolha do ramo do ADR 0010 é a peça comum das três escritas e vem antes. Depois dela, a mesclagem (com a lista de candidatos) e a restrição não dependem uma da outra.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Mesclar por engano na demo (a mesclagem não tem volta). Confirmação que nomeia os dois perfis, e o roteiro usa o par do seed criado para isso.

**Evidências e handoff:**

- **Estado (2026-11-23): `#concluida`.** Revisão final aprovada (0 Críticos, 0 Importantes), com duas rodadas no fim da etapa (o `tests/run.sh` do gate e os Menores da revisão final) e a re-revisão escopada **aprovada**. Captura no brain: não se aplica.
- **Plano:** [`docs/superpowers/plans/2026-11-23-m5-hospedes-empresas-e02.md`](../superpowers/plans/2026-11-23-m5-hospedes-empresas-e02.md), em 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueada nas rodadas 0 (I1 a releitura do `ETag` na confirmação anulava o `If-Match`; I2 o par do seed esbarrava na identidade por CPF e na idempotência; I3 a passagem da reserva é assíncrona; I4 nenhuma conferência do par do seed no servidor; I5 `Riscos:` sem parsing; I6 caixas do `takeFromMerged` sem lista; I7 filtro `guestId` sem consumidor) e 1 (N1 o sobrevivente já semeado ficaria sem e-mail) e aprovada na rodada 2.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `fc7bcb4`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `1785457` (início), `5259ba8` (plano e divisão da E08), `2d090ab` e `c5b82e0` (correções do plano), `364d0db` (aprovação);
  - **Task 1** (`core`: escolha `internal` do ramo do `oneOf`, ADR 0010; `GuestCurationFacade`; mensagem do `GUEST_MERGE_DOCUMENT_CONFLICT`), `364d0db..aedcbb2`;
  - **Task 2** (diálogo "Duplicados": lista, comparação, troca, caixas, confirmação e mesclagem; três Menores do `core`), `aedcbb2..88f1f1b`, com a rodada 1 da fatia (I1: a confirmação não distinguia perfis de mesmo nome);
  - **Task 3** (par de duplicados no seed e `LiveGuestMergeCheck`), `88f1f1b..e22dbef`;
  - rodada 1 do fim da etapa (gate): `c7a0d17` e `10283be` (o par saiu do `DemoCatalog` para o `DuplicatePairCatalog`, porque os testes dos roteiros leem o catálogo por regex; o par roda por último; contagem simétrica; mensagem da verificação ao vivo);
  - testador de etapa: `e44127d` (29 testes em 5 `*AtaqueTest.kt` e a trava `tests/test_live_guest_merge_ataque.sh`), sem defeito;
  - rodada 2 do fim da etapa: `7b0ff28` (aviso de que os campos vazios do perfil que fica recebem os do absorvido; recusa local tratada como definitiva).
- **Gate do projeto:** em `e22dbef`, `tests/run.sh` vermelho (7 scripts dos roteiros); em `10283be`, verde; **em `7b0ff28`, verde**: BUILD SUCCESSFUL e `tests/run.sh` com 74 arquivos, 0 falhas e 1 com casos pulados.
- **Verificação mecânica** (`--base fc7bcb4`, em `7b0ff28`): exit 0, nenhum apontamento.
- **Scanner** (em `10283be`; nenhuma dependência mudou depois): 6 `gradle.lockfile`, "No issues found".
- **Seed contra o `zeny-front`:** em `e22dbef`, "par de duplicados: criado"; em `10283be`, a repetição deu 14 hóspedes e 12 reservas já existentes e "par de duplicados: já existia".
- **Verificação ao vivo** (`LiveGuestMergeCheck`, contra o `zeny-front` em `8c563cda0575`): passou em `e22dbef` e em `10283be` (2 testes, 0 pulados, 0 falhas): o par do seed aparece nos candidatos pelo `guestId` com o motivo "Mesmo e-mail"; a mesclagem pela tela deixa o absorvido `MERGED` com `mergedInto` = sobrevivente, e a reserva do absorvido passa ao sobrevivente (passagem assíncrona, relida com prazo).
- **Critérios verificados:**
  1. O par do seed aparece nos candidatos e, depois de mesclado, a reserva passa ao perfil que fica: verificação ao vivo acima.
  2. Sem `guests.profiles.merge`, a mesclagem não é oferecida e o `403` mostra a mensagem do catálogo: `GuestDuplicatesStateTest`.
  3. Fachada nas três escritas (completo, resumo, nenhum ou os dois ramos): `GuestCurationFacadeTest`, `OneOfBranchTest` e `GuestCurationFacadeAtaqueTest`.
  4. Com o resumo, a tela conclui sem ler campos do perfil: `summaryResultConcludesWithoutProfileFields`.
- **Decisões para o usuário** (tomadas pela opção recomendada, pela instrução de 2026-11-23):
  - **Divisão da E02** em E02 e E08 (restrição na tela e "Ver perfil" na recepção); a E05 passou a depender da E08.
  - **Critério da aprovação revisto:** o contrato fixado não declara aprovação na mesclagem; sem `guests.profiles.merge`, a mesclagem não é oferecida e o `403` mostra o catálogo. Quando o servidor ganhar aprovação na mesclagem, uma etapa liga o diálogo do M1.
  - **Caixas do `takeFromMerged`:** dez campos visíveis na comparação; `COMPANY`, `SENSITIVE_DATA` e `DIETARY_RESTRICTIONS` fora das caixas. Pela regra do servidor, os campos vazios do sobrevivente recebem os do absorvido mesmo sem marcar (inclusive esses três); a tela avisa isso.
  - **Par do seed por e-mail igual** (sobrevivente dedicado com CPF; absorvido com passaporte), com a reserva do absorvido como marca de idempotência: depois que a demo mescla o par, o seed não o recria (é preciso recriar a demo); uma reserva da marca cancelada também conta como semeada.
  - **A passagem das reservas é conferida pela reserva**, não por uma seção nova no perfil.
- **Notas para a próxima etapa:**
  - **Para a E08:** a comparação não mostra a restrição, que se propaga na mesclagem; funções de texto de endereço e preferências duplicadas entre `GuestText` e `GuestDataTab`; o `catch` de `IllegalArgumentException` na mesclagem pega mais que a recusa local (sugestão: um tipo próprio de validação local); o texto "Compare os perfis de novo" com a comparação ainda aberta; botão "Tentar de novo" quando a releitura da lista falha; o limite de 500 caracteres do motivo da restrição não é conferido na fachada.
  - **Para a E05:** os roteiros do M1 ao M3 mostram o seed com 12 hóspedes e 11 reservas; o seed agora imprime 14 e 12 e a linha "par de duplicados"; o roteiro do M5 deve usar o par do seed (e lembrar que, mesclado, só volta recriando a demo).
  - Cada rodada da `LiveGuestMergeCheck` deixa no `zeny-front` dois hóspedes (um `MERGED`, irreversível) e uma reserva futura "ENSAIO E02".
  - Os testes dos roteiros leem o `DemoCatalog.kt` por expressão regular (frágil); trocar por uma fonte estruturada numa etapa futura.

---

## E08 — Restrição e o perfil a partir da recepção — #concluida

**Objetivo:** o gerente inclui ou retira um hóspede da lista de restrição, com motivo, no perfil; o hóspede restrito mostra o aviso no perfil e no diálogo de hóspede da recepção; e esse diálogo abre o perfil completo por "Ver perfil".

> Criada em 2026-11-23 pela divisão da E02 (ver a nota na E02).

**Por que agora:** completa o cuidado com o cadastro e liga a recepção ao perfil.

**Dependências:** E02 (as escritas de restrição no `core`).

**Escopo:**

- **Restrição na tela:** incluir e retirar, com motivo, pela fachada da E02.
- **Perfil a partir da recepção** (vindo da E01): "Ver perfil" no diálogo de hóspede da M2. Nota da E01: o parâmetro novo não pode ir por último em `WalkInDialog` e `NewReservationDialog`, que têm chamadas com lambda final para o `onClose` (inclusive em testes de ataque do testador); ele entra logo antes do `onClose`.

**Fora de escopo:** nenhuma regra de deduplicação no cliente.

**Critérios de aceite:**

- [x] O hóspede restrito mostra o aviso no perfil e no diálogo de hóspede da recepção.
- [x] O diálogo de hóspede da recepção (`GuestPickerPanel`, no check-in, no walk-in e na nova reserva) abre o perfil completo por "Ver perfil", com o `GuestProfileOpener` entregue por parâmetro (ADR 0013) só quando a conexão tem a fonte de hóspedes e a sessão tem `guests.profiles.read`; teste de casca pelo `AppRoot` nos dois caminhos (check-in e nova reserva).
- [x] Com o resumo (quem não tem `guests.profiles.read`), a tela da restrição conclui a ação sem erro e sem tentar mostrar campos do perfil.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Da E01 (Task 2 m4): o `GuestProfileDialog` não confere `guests.profiles.read` sozinho; o `GuestProfileOpener` só é entregue com essa permissão, e o teste de casca cobre o caso sem ela.
- Da E07: a busca refeita depois de salvar volta à primeira página, e a coluna de documentos da linha fica velha depois de escrever documento (só a edição dos Dados refaz a busca).
- A escrita de restrição sobe a versão do perfil: entra na trava única de escrita do `GuestProfileState` (E06).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-23): `#concluida`.** Revisão final (`revisor-seguranca`, opus) "com correções" (0 Críticos, 1 Importante), com duas rodadas no fim da etapa (o `detektMain` do gate; o Importante da revisão e os 3 defeitos do testador) e a re-revisão escopada **aprovada** (pronto para merge: sim). Captura no brain: não se aplica.
- **Plano:** [`docs/superpowers/plans/2026-11-23-m5-hospedes-empresas-e08.md`](../superpowers/plans/2026-11-23-m5-hospedes-empresas-e08.md), em 3 fatias. Revisão de arquitetura **dispensada** (nenhum ADR criado ou contrariado, nenhum contrato público, persistência, fronteira de módulo nem peça de runtime); a revisora conferiu a dispensa contra o diff e a considerou válida.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `dc2c083`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `0b27f32` (início), `f790b15` (plano);
  - **Task 1** (lista de restrição no perfil: aviso, incluir, trocar o motivo e retirar, na trava única; resumo do ADR 0010; limite de 500 na fachada), `f790b15..66cff59`;
  - **Task 2** (aviso de restrição e "Ver perfil" no seletor da recepção; `GuestProfileOpener` montado no `AppRoot`), `66cff59..e31cd85`;
  - **Task 3** (resíduos da E02: restrição na comparação dos duplicados, `LocalValidationException`, "Tentar de novo", textos sem duplicação; `LiveGuestRestrictionCheck`), `e31cd85..24baf0a`;
  - rodada 1 do fim da etapa (gate): `b209af0` (o objeto anônimo do abridor virou lambda);
  - testador de etapa: `5574c46` e `e4dda53` (30 testes em 5 `*AtaqueTest.kt`; 4 vermelhos documentavam 3 defeitos);
  - rodada 2 do fim da etapa: `3abcb95` (o titular restrito já preenchido no check-in mostra o aviso; o hóspede escolhido acompanha o perfil que salvou; o perfil aberto pelo seletor fica numa camada fora do painel condicional e só fecha pelo próprio "Fechar"; a pergunta de retirar e o formulário do motivo fecham quando o perfil deixa de ser `ACTIVE`).
- **Gate do projeto:** em `24baf0a`, vermelho (`:app:detektMain`, `ObjectLiteralToLambda` no `AppRoot.kt`); em `b209af0`, verde; **em `3abcb95`, verde**: BUILD SUCCESSFUL in 5m 11s e `tests/run.sh` com 74 arquivos, 0 falhas e 1 com casos pulados.
- **Verificação mecânica** (`--base dc2c083`, em `3abcb95`): exit 1, um `ASSERCAO_REMOVIDA` em `GuestDuplicatesStateTest.kt` (o texto "Compare os perfis de novo" saiu por critério da Task 3), julgado justificado pela revisora nas duas revisões; nenhum aviso.
- **Scanner** (`osv-scanner scan -r --no-ignore .`, em `b209af0`; nenhuma dependência mudou depois): 6 `gradle.lockfile` (1.429 pacotes), "No issues found". O `--no-ignore` é necessário no worktree, que fica numa pasta ignorada pelo git.
- **Verificação ao vivo** (`LiveGuestRestrictionCheck`, contra o `zeny-front` em `8c563cda0575`): passou em `24baf0a` e em `3abcb95` (1 teste, 0 pulados, 0 falhas): inclui na lista pela tela do perfil, vê o aviso, a busca do seletor da recepção devolve o hóspede com o aviso, retira e o aviso some.
- **Critérios verificados:**
  1. Aviso no perfil e no diálogo da recepção: `GuestRestrictionStateTest`, `GuestRestrictionSectionTest`, `GuestPickerPanelTest.restrictedResultShowsTheNotice`, `CheckInDialogTest.restrictedHolderShowsTheNoticeWithoutSwappingTheGuest` e a verificação ao vivo.
  2. "Ver perfil" com o `GuestProfileOpener` por parâmetro, só com a fonte de hóspedes e `guests.profiles.read`: `GuestProfileFromPickerShellTest` (check-in e nova reserva pelo `AppRoot`, e os dois casos de ausência).
  3. Com o resumo, a tela conclui sem ler campos do perfil: `GuestRestrictionStateTest.summaryResultConcludesWithoutProfileFields` e os ataques do caminho do resumo.
- **Decisões para o usuário** (tomadas pela opção recomendada, pela instrução de 2026-11-23):
  - **Com o resumo (ADR 0010), o aviso aparece sem o motivo** ("Hóspede na lista de restrição") até o perfil ser reaberto, e só o `ETag` é trocado. Alternativa: reler o perfil (proibida pelo critério 3).
  - **Resultado desconhecido da escrita de restrição:** a tela não repete sozinha; avisa e relê o perfil. As duas escritas são idempotentes no servidor, então repetir pelo botão é seguro.
  - **O aviso do seletor mostra o motivo da restrição** a quem busca hóspedes na recepção (o servidor já mostra o motivo nos alertas da reserva e do check-in).
  - **O perfil aberto pela recepção é o perfil completo**, com revelar documento e editar conforme as permissões da sessão, igual ao da área Hóspedes.
  - **"Ver perfil" existe só nos resultados da busca**, não ao lado do hóspede já escolhido.
  - **O `detektMain` entra na verificação rápida das fatias** (o `detekt` simples não roda as regras com resolução de tipos; o gate pegou isso na E07 e na E08).
- **Notas para a próxima etapa:**
  - Menores estacionados: "Ver perfil" do check-in não trava com a alocação de UH em voo; recusa muda quando a trava falha por outra escrita em voo; o erro do motivo aparece abaixo do formulário, não no campo; o texto do aviso está em dobro (`GuestText` e `ReceptionText`); `canRetryList` sem `!merging`; `assertEquals` do motivo fictício na verificação ao vivo; o padrão de `ReceptionSource.guestPick` não leva a restrição (só a conexão real sobrescreve); o `GuestPickerPanel` exige o `GuestProfileLayer` ao lado (anotar no KDoc); no walk-in e na nova reserva, o painel de busca recolhe quando o perfil salvo é o do escolhido; a releitura do escolhido falha em silêncio.
  - Testes do testador a melhorar: `withoutProfilesReadThereIsNoRetry` e `viewProfileIsAbsentWithoutProfilesRead` passam por vacuidade; dois nomes prometem mais do que verificam.
  - Não verificável por teste: "Fechar" e a confirmação do diálogo de origem inertes com o perfil por cima, e o Esc entre os dois diálogos (modalidade da janela real). **Para a E05:** incluir no roteiro do M5 um passo que abre "Ver perfil" no check-in e tenta o Esc e o clique fora.
  - Cada rodada da `LiveGuestRestrictionCheck` deixa no `zeny-front` um hóspede "ENSAIO E08 <sufixo>", fora da lista.
  - O walk-in não tem teste de casca do "Ver perfil" (a fiação é a mesma do check-in).

---

## E03 — Direitos do titular (LGPD) — #concluida

**Objetivo:** no perfil, o gerente exporta os dados do titular e salva o pacote onde escolher, com aviso de dado pessoal. Também anonimiza o perfil a pedido do titular: com aprovação, recusado com estadia ativa, e com confirmação explícita, porque não tem volta.

**Por que agora:** completa a LGPD no front, que é um argumento forte para o gerente.

**Dependências:** E01.

**Escopo:**

- **Exportar:** `POST /api/v1/guests/{id}/export`, salvando onde o usuário escolher.
- **Anonimizar:** `POST /api/v1/guests/{id}/anonymize`, com a confirmação dupla e o diálogo de aprovação.

**Fora de escopo:** anonimização por prazo (servidor M10).

**Critérios de aceite:**

- [x] A exportação de um hóspede do seed gera o arquivo no destino escolhido e em nenhum outro lugar (teste do caminho escrito).
- [x] Anonimizar um hóspede com estadia ativa mostra a mensagem do `code` em pt-BR e não muda nada.
- [x] Anonimizar um hóspede sem estadia, com aprovação do Gerente: o perfil passa a mostrar os dados anonimizados, e a ação aparece na trilha.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: exportar (`…/export`) e anonimizar (`…/anonymize`) usam operações distintas e não dependem uma da outra.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Anonimizar por engano na demo. Exigir a confirmação dupla e usar no roteiro um hóspede criado para isso.

**Evidências e handoff:**

- **Estado (2026-11-24): `#concluida`.** Revisão final (`revisor-seguranca`, opus) "com correções" (0 Críticos, 1 Importante), com uma rodada de correção no fim da etapa e a re-revisão escopada **aprovada** (pronto para merge: sim). Captura no brain: não se aplica.
- **Plano:** [`docs/superpowers/plans/2026-11-23-m5-hospedes-empresas-e03.md`](../superpowers/plans/2026-11-23-m5-hospedes-empresas-e03.md), em 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueada na rodada 0 (I1 arquivo vizinho contra o ADR 0009; I2 os bytes do pacote não estavam decididos; I3 contagens sem consumidor; I4 duas formas de aprovação; I5 critérios sem teste; I6 a verificação ao vivo podia não provar a aprovação; I7 `Riscos:` sem parsing) e na rodada 1 (N1 o teste de casca não chegava ao servidor com o seletor nativo), e **aprovada com notas na rodada 2**.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `5494d6f`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `243f784` a `89d82c7` (início, plano, duas correções e a aprovação);
  - **Task 1** (`core`: `GuestRightsFacade`, com a exportação em bytes do servidor, teto de 20 MB, e a anonimização; o token de aprovação no caminho em bytes do `ApiExecutor`), `89d82c7..eeb9d42`;
  - **Task 2** (aba "Direitos do titular" e a exportação: aviso, destino antes da chamada, gravação direta só no destino, dentro da trava única; `GuestApprovals` montado no `AppRoot`; `LocalGuestFileToolsFactory`), `eeb9d42..cf2064d`;
  - **Task 3** (anonimização com confirmação dupla e aprovação; `LiveGuestRightsCheck`), `cf2064d..e673b95`;
  - testador de etapa: `8f8c777` e `b9f4460` (21 testes em 2 `*AtaqueTest.kt`; 3 vermelhos documentavam 1 defeito, o mesmo Importante da revisão final);
  - rodada 1 do fim da etapa: `06bd9bc` (a releitura que volta `ANONYMIZED` depois de um resultado desconhecido ou de um `409` limpa a tela como no sucesso e marca a busca como velha; erro 5xx na anonimização é resultado desconhecido; saiu a sobrecarga antiga do `GuestProfileDialog`).
- **Gate do projeto:** em `e673b95`, verde; **em `06bd9bc`, verde**: BUILD SUCCESSFUL in 4m 38s e `tests/run.sh` com 74 arquivos, 0 falhas e 1 com casos pulados.
- **Verificação mecânica** (`--base 5494d6f`, em `06bd9bc`): exit 0, nenhum apontamento.
- **Scanner** (`osv-scanner scan -r --no-ignore .`, em `e673b95`; nenhuma dependência mudou depois): 6 `gradle.lockfile`, "No issues found".
- **Verificação ao vivo** (`LiveGuestRightsCheck`, contra o `zeny-front` em `8c563cda0575`): passou em `e673b95` e em `06bd9bc` (3 testes, 0 pulados, 0 falhas).
- **Critérios verificados:**
  1. A exportação gera o arquivo no destino escolhido e em nenhum outro lugar: `GuestRightsDiskTest.exportWritesOnlyTheChosenPath` (com o `tmpdir` sem escrita e o `user.home` isolado) e o caso 1 ao vivo (um hóspede do seed; arquivo JSON com `guestId` e `sections`, nenhum outro arquivo no diretório).
  2. Anonimizar com estadia ativa mostra a mensagem do `code` e não muda nada: `activeStayShowsTheCatalogMessageAndChangesNothing` e o caso 2 ao vivo (um hospedado do seed; o perfil continua `ACTIVE`).
  3. Anonimizar sem estadia, com a aprovação do Gerente: o caso 3 ao vivo roda com a sessão da Recepção, falha se o servidor não pedir a aprovação, aprova com o Gerente, e o perfil relido está `ANONYMIZED` e sem o nome. **Trilha** (`GET /api/v1/audit-entries?entityType=guests.guest&entityId=01a20b93-db7e-75da-9a29-a5afd1df948c`, como administrador): 200, com a entrada `guests.guest.anonymize` de 2026-11-24T03:22:50Z, com aprovação.
- **Decisões para o usuário** (tomadas pela opção recomendada, pela instrução de 2026-11-23):
  - **As duas ações aparecem para quem abre o perfil, com ou sem a permissão**; sem ela, o servidor pede a aprovação de um superior. Alternativa: esconder de quem não tem a permissão (o caminho da aprovação ficaria inalcançável).
  - **O destino é pedido antes da chamada de exportação**, para que cancelar não deixe acesso na trilha.
  - **O arquivo exportado é o JSON do servidor, byte a byte**, até 20 MB; **o conteúdo dos anexos não vai junto** (a tela avisa e manda abrir pela aba Anexos). Um pacote com os anexos seria etapa nova.
  - **Gravação direta no destino, sem arquivo temporário** (ADR 0009); numa falha depois de abrir, o parcial é apagado — um arquivo pré-existente escolhido para sobrescrever pode se perder nessa falha.
  - **A exportação também passa pela trava única do perfil**: não se exporta com a edição dos Dados aberta.
  - **Segunda confirmação da anonimização pela palavra `ANONIMIZAR`** digitada.
  - **Depois de uma releitura falha, a ação de anonimizar continua habilitada**: repetir exige de novo a confirmação dupla e a aprovação, e o servidor responde `409` se a primeira tinha ocorrido.
  - **Com `409 GUEST_ANONYMIZED`** (outra pessoa anonimizou antes), a tela mostra "Perfil anonimizado." em vez da mensagem do catálogo.
- **Notas para a próxima etapa:**
  - **Para a E05 (roteiro e seed):** o servidor confere a aprovação **antes** da estadia ativa: a Recepção gasta a aprovação do Gerente e só então vê a recusa; o roteiro deve mostrar a recusa com a sessão do Gerente. Usar no roteiro um hóspede criado para anonimizar (o seed precisa dele). Conferir na janela real o Esc e o clique fora com o aviso da exportação e com os passos da anonimização abertos sobre o perfil, e o diálogo de aprovação por cima do perfil (não verificável por teste).
  - Cada rodada da `LiveGuestRightsCheck` deixa no `zeny-front` um hóspede "ENSAIO E03" anonimizado (irreversível), um acesso de exportação e uma tentativa de anonimização na trilha de hóspedes do seed. O caso 2 seria destrutivo se o servidor deixasse de recusar.
  - Menores estacionados: o `status` da resposta da exportação é fixo em 200; a validação do pacote monta a árvore JSON inteira (irrelevante até 20 MB); `assertNoPackageInMemory` só vê campos declarados; `closingDuringTheWriteReleasesTheLockAndShowsNothingAfterwards` não confere o disco; uma asserção trivial em `connectionDroppedMidBodyIsNetworkNeverPartialBytes`.
  - A conferência da trilha foi feita por um script do orquestrador fora do versionamento (login de administrador e `GET /api/v1/audit-entries`); o `core` não lê a trilha (M7).

---

## E04 — Empresas — #concluida

**Objetivo:** a área Hóspedes ganha a aba Empresas, com busca, cadastro com CNPJ validado, edição, desativação e reativação. A empresa pode ser escolhida como pagadora na conta (M4).

**Por que agora:** as empresas são pagadoras e clientes, e o gerente espera vê-las.

**Dependências:** E01 (a aba Dados do perfil, para o vínculo do hóspede com a empresa; nota da divisão de 2026-11-21).

**Escopo:**

- **Busca e cadastro:** `GET`/`POST /api/v1/companies`, `GET`/`PUT /api/v1/companies/{id}`.
- **Ciclo de vida:** `/deactivate` e `/reactivate`.
- **Conta (M4):** atalho para escolher a empresa como pagadora.

**Fora de escopo:** contas a receber (servidor M10).

**Critérios de aceite:**

- [x] Cadastrar uma empresa com CNPJ inválido mostra o erro no campo, e com CNPJ válido ela aparece na busca.
- [x] A edição concorrente trata o `412`.
- [x] Uma empresa desativada não aparece como opção de pagador.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** a E01 deixou o vínculo do hóspede com a empresa (`companyId` do perfil) só para leitura; esta etapa oferece escolher a empresa do hóspede na aba Dados do perfil, pelo `PUT /api/v1/guests/{id}` com o resto do perfil reenviado (ADR 0014).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-24): `#concluida`.** Revisão final (`revisor-seguranca`, opus) sem Crítico nem Importante; a re-revisão dos testes do testador e da correção achou um Importante novo (perda de atualização depois de desativar ou reativar), corrigido na rodada seguinte, e a última re-revisão saiu **aprovada** (pronto para merge: sim). Captura no brain: não se aplica.
- **Plano:** [`docs/superpowers/plans/2026-11-24-m5-hospedes-empresas-e04.md`](../superpowers/plans/2026-11-24-m5-hospedes-empresas-e04.md), em 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueada na rodada 0 (I1 desativar e reativar devolvem `ETag`, e o plano dizia que não; I2 o limite de crédito em texto, fora do `Money` do `core`; I3 `Riscos:` sem a escrita destrutiva) e **aprovada com notas na rodada 1**.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `2f038be`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `f87d0c1` e os dois antes dele (início com o plano, a correção e a aprovação);
  - **Task 1** (`core`: `CompaniesFacade` completa, `CompanyEdit` com `Money`, `CompanyVersion` sempre com `ETag`, `CompanyChoice.active`; `companyId` sem padrão no `GuestProfileEdit`), `f87d0c1..5404faa` — inclui `47998bb`, o ajuste mecânico de uma linha em dois testes do testador;
  - **Task 2** (aba Empresas: busca, cadastro e edição com erro no campo e `412`, desativar e reativar), `5404faa..a874557`;
  - **Task 3** (a empresa do hóspede na aba Dados; depois de cadastrar, a busca pelo CNPJ da empresa nova; a área Hóspedes para a sessão só de empresas; o teste do pagador; `LiveCompanyCheck`), `a874557..6d2cb71`;
  - gate do fim da construção: `4909a8e` (o testador atualizou um teste dele que afirmava que `CompanyChoice` só tinha `id` e `name`);
  - testador de etapa: `c095203`, `5c28aa7` e `e1b140d` (23 testes em 5 `*AtaqueTest.kt`; 1 vermelho documentava 1 defeito);
  - rodada 1 do fim da etapa: `562a429` (o limite de crédito sai sempre no formato do contrato; depois de uma mudança de situação com resultado desconhecido, o formulário é refeito com o que foi relido; o `GuestDataView` sem padrão para a empresa);
  - rodada 2 do fim da etapa: `367e1e8` (depois de desativar ou reativar com sucesso, se os dados devolvidos diferem dos que o formulário tinha, ele é refeito e a tela avisa como no `412`).
- **Gate do projeto:** em `6d2cb71`, vermelho (o teste do testador desatualizado); em `4909a8e` e em `562a429`, verde; **em `367e1e8`, verde**: BUILD SUCCESSFUL in 4m 16s e `tests/run.sh` com 74 arquivos, 0 falhas e 1 com casos pulados.
- **Verificação mecânica** (`--base 2f038be`, em `367e1e8`): exit 1, um `ASSERCAO_REMOVIDA` em `FolioAccountFacadeAttackTest.kt` (o testador trocou `setOf("id", "name")` pelo conjunto com `active`, no próprio teste), julgado justificado pela revisora; nenhum aviso.
- **Scanner** (`osv-scanner scan -r --no-ignore .`, em `4909a8e`; nenhuma dependência mudou depois): 6 `gradle.lockfile`, "No issues found".
- **Verificação ao vivo** (`LiveCompanyCheck`, contra o `zeny-front` em `8c563cda0575`): passou em `6d2cb71`, em `562a429` e em `367e1e8` (3 testes, 0 pulados, 0 falhas).
- **Critérios verificados:**
  1. CNPJ inválido mostra o erro no campo, e com CNPJ válido a empresa aparece na busca: `CompanyFormStateTest.cnpjIsNormalizedAndValidatedBeforeTheNetwork`, `createdCompanyAppearsEvenWhenThePreviousFilterWouldHideIt`, `CompaniesShellAtaqueTest.registeringACompanyWithTheInactiveFilterOnShowsItInTheList` e o caso 1 ao vivo (achada por nome e por CNPJ).
  2. A edição concorrente trata o `412`: `preconditionFailedRereadsAndKeepsTheDialog` e o caso 2 ao vivo (`ETag` velho: a mensagem e a releitura).
  3. A empresa desativada não aparece como opção de pagador: `FolioAccountFormStateTest.inactiveCompanyIsNotOfferedAsPayer`, os testes do `core` que conferem `active = true` na leitura do pagador, e o caso 3 ao vivo.
- **Decisões para o usuário** (tomadas pela opção recomendada, pela instrução de 2026-11-23):
  - **A área Hóspedes aparece também para quem só tem `guests.companies.read`** (o papel Comercial e Eventos), abrindo direto na aba Empresas, sem a busca nem o perfil de hóspedes. Alternativa: manter a área só com `guests.profiles.read` (o Comercial não chegaria às empresas).
  - **O endereço da empresa não é editado**: no cadastro vai vazio; na edição, o que foi lido é reenviado. Alternativa: uma etapa pequena para o endereço (nenhuma etapa do roadmap o edita hoje).
  - **O "atalho para escolher a empresa como pagadora" é a escolha de pagador da conta da M4 E12**; esta etapa só provou que a desativada não aparece. Alternativa: um atalho novo a partir da aba Empresas.
  - **Depois de cadastrar, a busca passa a ser pelo CNPJ da empresa nova, em "Todas"** (o filtro anterior é trocado), para ela sempre aparecer.
  - **`CompanyChoice` ganhou `active`** (para o perfil mostrar "(desativada)"), e o testador atualizou o teste estrutural dele; o CNPJ continua fora do tipo.
  - **Dois testes do testador ganharam do desenvolvedor uma linha mecânica** (`companyId = null,` no construtor), porque o campo novo é obrigatório e eles não compilavam; a revisora julgou justificado.
  - **Contagem das rodadas do fim da etapa:** o conserto do gate (o testador atualizando o próprio teste) não foi contado como rodada de correção do desenvolvedor; assim a correção do Importante da re-revisão foi a segunda e última rodada, e não um bloqueio. É uma leitura do teto de 2 rodadas favorável ao avanço; se você entender que a etapa devia ter ficado `#bloqueada` naquele ponto, o que ela corrigiu a mais foi só `367e1e8`.
  - **Reativar não pede confirmação** (é reversível); desativar pede.
- **Notas para a próxima etapa:**
  - **Para a E05 (roteiro):** o roteiro usa um CNPJ fictício válido; mostrar a empresa desativada sumindo das opções de pagador; a sessão do Comercial e Eventos não existe no seed (a regra da área só de empresas tem teste de casca, sem passo de roteiro).
  - **`Money.toApi()` não normaliza a escala**: o `FoliosFacade.updateFolio` (M4) pode enviar o limite de crédito da conta com zeros à direita ou três casas, fora do formato do contrato (pela tela não se alcança, porque o `MoneyInput` limita a 2 casas). A correção foi feita só na fachada de empresas; o certo é normalizar no `Money.toApi()`.
  - Menores estacionados: o seletor de empresa do hóspede (`GuestCompanyPicker`) é quase cópia do `CompanyList` do pagador; uma `LocalValidationException` no `CompanyFormState` viraria mensagem de rede (hoje inalcançável); a mensagem do resultado desconhecido de desativar e reativar não diz que os dados foram recarregados (um teste do testador compara o texto); o nome da empresa pisca no perfil a cada escrita; duas leituras do nome ao abrir a edição; a comparação de dados depois de desativar é estrita (pode avisar sem mudança real, para o lado seguro).
  - Testes a melhorar: `inactiveCompanyIsNotOfferedAsPayer` confere o falso; asserção trivial em `CompaniesShellAtaqueTest.kt:134`.
  - O vínculo do hóspede com a empresa não tem verificação ao vivo (só o `core` e o estado).
  - Cada rodada da `LiveCompanyCheck` deixa no `zeny-front` empresas "ENSAIO E04".

---

## E05 — Gate do marco M5 — #em-andamento

**Objetivo:** o M5 entregue como build testável. O seed tem duplicados, anexos e um hóspede para anonimizar, o roteiro do M5 existe e a definição de pronto foi verificada num clone limpo e no Windows.

**Por que agora:** fecha o marco e passa a ser a build da demo.

**Dependências:** E02, E03, E04, E06, E07, E08.

**Escopo:**

- seed ampliado;
- `docs/demo/roteiro-m5.md` (a criar), acumulando os roteiros anteriores;
- pacote atualizado;
- verificação num clone limpo.

**Fora de escopo:** funcionalidade nova.

**Critérios de aceite:**

- [x] Clone limpo: build, teste e lint verdes.
- [x] `smokeTest` verde, e o seed termina em menos de 2 minutos.
- [ ] O usuário executou o roteiro no Windows, do jeito que está escrito, e aprovou na parada da etapa.

**Validação obrigatória:**

- Comandos oficiais num clone limpo → verdes.
- `smokeTest` → verde.
- Roteiro executado pelo usuário.

**Revisão humana:** sim. Gate do marco e nova build da demo.

**Notas para o plano:**

- **Windows acumulado do M4 (decisão do usuário de 2026-11-20; regra 7 do README, item 5 da lista "Validações acumuladas no Windows"):** a execução no Windows desta etapa cobre também a M4 E05. O `roteiro-m5.md` acumula o `roteiro-m4.md` (passos 27 a 39 da hospedagem: turno, consumo, pagamento, caução, check-out), e o pacote desta etapa substitui o de `b3e9b37`. A aprovação do usuário fecha esta etapa e também a M4 E05 `#concluida`; uma reprovação reabre a etapa de origem do defeito com uma rodada de correção.
- **Windows acumulado da M0 E04 (item 6 da mesma lista):** a mesma execução cobre a troca do servidor para `8c563cda0575`, e a aprovação fecha também a M0 E04. O pacote desta etapa já roda nesse servidor.
- **Seed no servidor novo:** desde a M0 E04, o check-out gera a tarefa de saída da governança, e o fechamento automático das 03:00 gera as tarefas do dia. O seed e o roteiro não mostram tarefas (M6), mas o tempo do seed é medido de novo contra o limite de 2 minutos.


**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum além dos anteriores.

**Evidências e handoff:**

- **Estado (2026-11-26): `#em-andamento`, Aguardando o Windows** (regra 7 do README dos marcos, item 7 de "Validações acumuladas no Windows"). O código está pronto e foi revisado. A revisão final (`revisor-seguranca`, opus) saiu sem Crítico nem Importante, e a re-revisão escopada da rodada de correção foi **aprovada**. O clone limpo e o `smokeTest` estão verdes, o pacote foi regenerado e a branch foi integrada na `main`. Falta só o usuário executar o `roteiro-m5.md` no Windows. A mesma execução cobre a M4 E05 (item 5) e a M0 E04 (item 6). A aprovação fecha as três `#concluida` e conclui o M5. Uma reprovação reabre a etapa de origem do defeito com uma rodada de correção. Pela regra 7, a E05 conta como concluída para a regra 1. Captura no brain: não se aplica (o `CLAUDE.md` não tem a seção do Second Brain).
- **Plano:** [`docs/superpowers/plans/2026-11-24-m5-hospedes-empresas-e05.md`](../superpowers/plans/2026-11-24-m5-hospedes-empresas-e05.md), em 2 fatias. A revisão de arquitetura foi **dispensada**: o seed só consome operações do contrato fixado, e nada muda no `app`, no `core` nem no `design`, o mesmo caso do gate do M4. Na revisão final, a revisora julgou a dispensa procedente.
- **Commits** (branch `roadmap/m5-hospedes-empresas`, `MERGE_BASE` `06b13e4`, todos com o trailer `Soul:`):
  - documentos do orquestrador: `b118043` (início, plano e dispensa) e o commit deste handoff;
  - **Task 1** (seed do cuidado com o cadastro: `GuestCareSeeder`, a porta `GuestCareGateway`, o `SdkGuestCareGateway` e o `GuestCareCatalog`; o hóspede para anonimizar, o hóspede na lista de restrição e o anexo dele; as três linhas novas do relatório), `b118043..06537b9`. Revisão de fatia (sonnet): aprovada, 0 Crítico e 0 Importante. Depois veio `577df5b`: a falha ao gerar a imagem vira aviso. Ele não teve revisão de fatia própria e foi revisado na revisão final;
  - **Task 2** (o `roteiro-m5.md`, com 1.619 linhas e os passos 40 a 47 do M5 depois dos 0 a 39 do M4; o `package.sh`; o `LEIA-ME.md` e o `README.md`), `577df5b..d419950`. Os commits `5238ab4` e `f412e4c` são do desenvolvedor. O `d419950` é do testador, que estendeu as travas do roteiro e do pacote ao M5, com 55 mutantes. Revisão de fatia (sonnet): aprovada, 0 Crítico e 0 Importante;
  - testador de etapa: `3243d9f`, ataque ao seed (recusas, eco do servidor, a imagem e a fiação), com 3 vermelhos: o `catch (Throwable)` da geração da imagem engolia `OutOfMemoryError`, `StackOverflowError` e a interrupção;
  - rodada 1 do fim da etapa: `51b5ed2`, `46bfc3b`, `391385c` e `4e9149a`, do desenvolvedor. Eles estreitam a captura da imagem e fazem a listagem de anexos recusada avisar e seguir (Menor 1). No roteiro, o passo 43.3 passa a explicar o filtro `*.jpg;*.jpeg;*.png` da janela "Enviar arquivo" (Menor 2), e o anexo e o JSON do titular passam a ser salvos em `C:\zeny-demo\documentos-da-demo`, fora do OneDrive (Menor 3). Por fim, `8f7e02d`, do testador, reescreve o próprio teste da listagem recusada para o contrato "avisa e segue", acrescenta 6 testes e aperta a trava do passo 43.
- **Gate do projeto:**
  - em `d419950`, verde: BUILD SUCCESSFUL in 4m 2s e `tests/run.sh` com 77 arquivos e 0 falhas;
  - em `3243d9f`, vermelho, só pelos 3 testes do testador: `:demo-seed:test` com 835 testes e 3 falhas;
  - **em `8f7e02d`, verde**: BUILD SUCCESSFUL e `tests/run.sh` com 77 arquivos, 0 falhas e 1 com casos pulados.
- **Clone limpo** (critério 1; clone novo da branch em `8f7e02d`, numa pasta temporária):
  - `./gradlew build`: BUILD SUCCESSFUL in 8m 20s, com 6580 testes JUnit, 0 falhas e 78 pulados (os `Live*Check` e as verificações ao vivo);
  - `bash tests/run.sh`: 77 arquivos, 0 falhas e 5 com casos pulados, todos por falta do servidor real, do Docker ou do busybox, que o clone não tem;
  - `./gradlew ktlintCheck detekt`: BUILD SUCCESSFUL.
- **Verificação mecânica:**
  - `--base 06b13e4`, em `8f7e02d`: exit 1, com 2 `ASSERCAO_REMOVIDA`. Em `tests/test_docs.sh`, o "siga `roteiro-m4.md`" passou ao M5. Em `tests/test_package_roteiro_m3_ataque.sh`, o mutante do roteiro ausente passou de m5 para m6. Os dois foram julgados justificados na revisão da fatia 2, na revisão final e na re-revisão;
  - `--base 3243d9f`, a rodada 1: exit 0.
- **Scanner** (`osv-scanner scan -r --no-ignore .`, em `d419950`; nenhuma dependência mudou depois): leu os 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes) e deu "No issues found".
- **Revisão final:** `revisor-seguranca`, opus, sobre `06b13e4..d419950`. Veredito "Com correções": 0 Crítico, 0 Importante e 4 Menores. Os Menores 1 a 3 e os vermelhos do testador (que são o Menor 4) foram corrigidos na rodada 1. A **re-revisão escopada** (opus) sobre `d419950..8f7e02d`, que inclui os testes do testador, deu "All findings addressed, no new Critical/Important breakage".
- **Ambiente e seed** (critério 2). O `zeny-front` foi recriado do zero em 2026-11-24, no servidor `8c563cda0575`. Com o JAR de `577df5b`, o seed rodou duas vezes:
  - 1ª execução: exit 0, "Concluído em 8,6 s.", com hóspedes 16, reservas 12, check-ins 7 e consumos 14, mais "par de duplicados: criado", "hóspede para anonimizar: criado", "hóspede na lista de restrição: criado" e "anexo de hóspede: criado";
  - 2ª execução: "Concluído em 1,9 s.", com tudo "já existia".
  - `smokeTest`: BUILD SUCCESSFUL, 1 teste, 0 pulados, 0 falhas.
  - Verificações ao vivo do M5: `LiveGuestProfileCheck`, `LiveGuestPrivacyCheck`, `LiveGuestAttachmentCheck`, `LiveGuestMergeCheck`, `LiveGuestRestrictionCheck`, `LiveGuestRightsCheck` e `LiveCompanyCheck` somaram 12 testes, 0 pulados e 0 falhas.
  - Em 2026-11-26 o Docker Desktop estava desligado no notebook, e a demo não foi recriada de novo. A rodada 1 só mudou caminhos de falha do seed (a imagem e a listagem recusada), cobertos por testes. A recriação do dia (regra 5) é o começo do roteiro.
- **Pacote:** regenerado em `build/demo-package/` do checkout principal a partir do merge `53bd5f5`, com o `VERSAO.txt` assim: `front_commit=53bd5f5`, `front_dirty=false`, servidor `8c563cda0575`, `zeny-desktop.jar` sha256 `d22ff084…` e `demo-seed.jar` sha256 `96097752…`. Traz do `roteiro-m1.md` ao `roteiro-m5.md` e, desde 2026-11-26, `images/zeny-server-images.tar` (424 MB), gerado com `tools/server-env/save-images.sh` depois que o usuário ligou o Docker.
- **Windows adiado (2026-11-26, decisão do usuário):** "podemos pular o windows agora para avançar nos marcos e testar depois". Por padrão, a execução do roteiro vai para o gate do M6 (M6 E07), com o `roteiro-m6.md`, que acumula este (regra 7 do README dos marcos).
- **Critérios verificados:**
  1. Clone limpo, com build, teste e lint verdes: ver "Clone limpo" acima.
  2. `smokeTest` verde e seed em menos de 2 minutos: ver "Ambiente e seed" acima.
  3. Execução do roteiro no Windows: **pendente**, com o usuário (regra 7).
- **Decisões para o usuário** (tomadas pela opção recomendada; os prós e contras estão no relatório do lote):
  - **Pré-voo sem o oasdiff** (2026-11-26, Docker desligado): classificado à mão como aditivo, e **confirmado pela ferramenta** no mesmo dia, depois que o usuário ligou o Docker: "Resultado: aditivo (código 11)". Entre `2e610c7e81e3`, já classificado como aditivo pela ferramenta, e `c942a356df5f`, a `main` do servidor só acrescenta: o Pix do M7, com caminhos, esquemas e a tag `payments`, e `receiptRequests` obrigatório numa resposta do fechamento do dia, que o front não usa. Rode o pré-voo de novo com o Docker ligado antes da rodada do M0 que precede o M6.
  - **O seed não falha quando a listagem de anexos é recusada**: avisa e segue, pela Global Constraint do plano. O teste do testador que afirmava o contrário foi reescrito por ele.
  - **Pasta da demo para arquivos com dado pessoal:** o roteiro manda salvar o anexo e o JSON do titular em `C:\zeny-demo\documentos-da-demo`, fora do OneDrive, coerente com o aviso do app. Os PDFs do passo 13 continuam na pasta Documentos (são fictícios).
  - **Sem rodada 2 para o Menor novo da re-revisão** (o `java.lang.Error` puro de "No physical fonts found" não é capturado). Ele fica como resíduo, porque as máquinas da demo têm fontes. Custo, se a decisão estiver errada: numa JRE Linux sem fontes, o seed falha depois de criar os hóspedes e a restrição, e rodá-lo de novo numa máquina com fontes converge.
- **Notas para a próxima etapa** (resíduos Menores, sem correção):
  - `GuestCareSeeder.generateImage()`: acrescentar `catch (e: VirtualMachineError) { throw e }` e capturar `Error` como aviso, com o caso `Error("Probable fatal error: No physical fonts found.")` no teste; o KDoc de `GuestCareSeederAtaqueTest` ainda cita o `catch (Throwable)`.
  - O aviso "sem permissão ou listagem recusada" também aparece para `ApiError.Network` e `SessionEnded`. É impreciso, mas não vaza nada.
  - Da Task 1: um envio que passa com o vínculo recusado deixa arquivo órfão no servidor; `isRestricted` não tem uso em produção; duas rodadas simultâneas do seed podem criar o mesmo CPF.
  - `noWriteOrReadLeaksTheServerEcho…` passa em silêncio quando a chamada não falha.
  - O JSON do titular sobrevive em `C:\zeny-demo\documentos-da-demo` se o usuário pular a limpeza do fim (o roteiro renomeia a pasta para `zeny-demo-antiga` numa tentativa seguinte).
  - Só a janela real do Windows confirma: o Esc e o clique fora com o perfil por cima, a passagem assíncrona da reserva do par, a busca devolvendo o hóspede que fica, a disponibilidade em +40 dias e o filtro da janela "Enviar arquivo".
  - Testador de etapa: o report file dele não ficou no workspace. A entrega é o `3243d9f`, e o que ele atacou está na mensagem do commit.
  - A `main` do servidor está em `c942a356df5f` (184 commits à frente do pin). A rodada do M0 vem antes do M6 (regra 3).

---

## Histórico de revisões

- 2026-11-10 — roadmap criado (`claude --agent arquiteto`).
- 2026-11-13 — análise da rodada 2 do M0 (`claude --agent arquiteto`, servidor `57eb5fac5b8a`). A E01 ganha a descrição do gênero (`genderDescription`). "Fora de escopo" foi corrigido: o servidor já envia à FNRH, e a fila vai para a M7 E10. A M6 E17 do servidor, ainda pendente, vai reduzir o corpo das respostas de `restrict`, `lift-restriction` e `merge` para quem não tem `guests.profiles.read`. A E02 deve reler o contrato na rodada do M0 que vier antes deste marco. Nenhuma tag mudou.
- 2026-11-15 — análise da rodada 3 do M0 (`claude --agent arquiteto`, servidor `5e06f16d51ff`). A M6 E17 do servidor chegou: as três escritas de restrição e mesclagem respondem com um `oneOf` (perfil completo ou resumo). A E02 ganhou dois critérios e notas, e o tratamento ficou decidido no [ADR 0010](../adr/0010-resposta-que-varia-com-a-permissao.md), por entrevista com o usuário. Nenhuma tag mudou.
- 2026-11-17 — revogação do processo acelerado ([ADR 0012](../adr/0012-revoga-o-processo-acelerado.md), `claude --agent arquiteto`): a seção "Prompt acelerado" foi removida. O protocolo e o prompt de execução não mudaram, porque já remetem ao orquestrador para o ciclo por tarefa. A E01, a E02 e a E03 ganharam, em "Notas para o plano", as partes que não dependem uma da outra, para o plano formar ondas. Objetivo, escopo e critérios de aceite não mudaram, e nenhuma tag mudou.
- 2026-11-20 — análise da rodada 4 do M0 (`claude --agent arquiteto`, servidor `8c563cda0575`).
  - O pré-requisito passa a citar a M0 E04.
  - "Contexto confirmado" ganhou as três regras novas do servidor: campos com padrão sempre explícitos ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md), decidido pelo usuário em entrevista), entrada estrita e `409 CONCURRENT_UPDATE`.
  - A E01 ganhou um critério (o `vip` preservado na edição) e uma nota, e a E02 ganhou uma nota (o `takeFromMerged`).
  - A E05 também valida no Windows a M0 E04.
  - Nenhuma tag mudou.
- 2026-11-21 — primeiro lote do M5 (`claude --agent orquestrador`), interrompido a pedido do usuário antes da revisão final da E01. A E01 foi dividida em E01 (busca, perfil, dados e documentos) e E06 (dados sensíveis, anexos e consentimentos), porque não cabia nas 3 fatias de um plano; a E05 passa a depender também da E06, e as hipóteses H1 e H2 passam à E06. O marco tem 6 etapas. A E01 entrou `#em-andamento`.
- 2026-11-23 — segundo lote do M5 (`claude --agent orquestrador`). Pré-voo aditivo (código 11; a `main` do servidor em `2e610c7e81e3`); o pin fica em `8c563cda0575`.
  - A E01 foi retomada (testador de etapa, revisão final com uma rodada de correção) e fechou `#concluida`.
  - A E06 foi dividida: os anexos viraram a nova **E07**. A E06 (dados sensíveis, consentimentos e endereço/preferências/restrição) e a E07 (anexos) fecharam `#concluida`.
  - A E02 foi dividida: a restrição na tela e o "Ver perfil" da recepção viraram a nova **E08**. O critério da aprovação na mesclagem foi revisto, porque o contrato fixado não a declara. A E02 (duplicados e mesclagem, com a escolha do ramo do `oneOf` do ADR 0010 e o par de duplicados no seed) fechou `#concluida`.
  - O marco tem 8 etapas; a E05 depende da E02, E03, E04, E06, E07 e E08. A H1 foi confirmada; a H2 deixou de valer para os anexos de hóspede.
  - A partir de 2026-11-23, por instrução do usuário, as decisões que esperariam a revisão humana foram tomadas pela opção recomendada e estão em "Decisões para o usuário" de cada etapa.
  - Próxima elegível: a **E08** (depende da E02); depois E03 e E04.
- 2026-11-24 — terceiro lote do M5 (`claude --agent orquestrador`): a E08, a E03 e a E04 fecharam `#concluida`, e a E05 começou. A revisão de arquitetura da E05 foi dispensada; as duas fatias foram construídas e revisadas; a revisão final saiu sem Crítico nem Importante. O lote parou antes da rodada de correção, sem merge na `main`.
- 2026-11-26 — quarto lote do M5 (`claude --agent orquestrador`). A E05 foi retomada pela rodada de correção do fim da etapa. Ela corrigiu os 3 vermelhos do testador e os Menores 1 a 3 da revisão final, e a re-revisão escopada foi aprovada. O clone limpo deu verde, e o pacote foi regenerado. A E05 fica `#em-andamento`, **aguardando o Windows** (item 7 da lista do README dos marcos), junto com a M4 E05 e a M0 E04. A branch foi integrada na `main`. O pré-voo não fechou, porque o Docker estava desligado. A leitura do diff do contrato o classificou como aditivo: a `main` do servidor está em `c942a356df5f`, e o pin segue em `8c563cda0575`. Não resta etapa elegível no M5. Nenhuma tag mudou.
- 2026-11-26 — por decisão do usuário, a validação no Windows da E05 fica para depois, por padrão no gate do M6 (regra 7 do README dos marcos). O pré-voo com o Docker ligado deu aditivo (código 11), e o pacote ganhou as imagens do servidor. Nenhuma tag mudou.
