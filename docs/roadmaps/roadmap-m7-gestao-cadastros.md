# Roadmap — M7 Gestão e cadastros

> Arquivo: `docs/roadmaps/roadmap-m7-gestao-cadastros.md` · branch de execução: `roadmap/m7-gestao-cadastros` · criado em 2026-11-10 · última revisão 2026-11-29

> **Pré-requisito:** a etapa E07 ("Gate do marco M6") de `docs/roadmaps/roadmap-m6-governanca-operacao.md` precisa estar `#concluida`. Se a `main` do servidor avançou desde a fixação, rode antes a rodada do M0 (`docs/roadmaps/README.md`, regra 3). Para a inauguração de 03/12/2026 valem as exceções da seção "Recorte de inauguração (03/12/2026)", logo abaixo.

## Recorte de inauguração (03/12/2026)

Decisão de prazo do usuário em 2026-11-27: um hotel real começa a usar o sistema em **2026-12-03 (quinta)**, com o servidor na VPS por HTTPS (D2 do servidor). Este marco chega a essa data só com a conexão de produção e o que o hotel usa no cadastro inicial; as demais etapas ficam para depois da inauguração, com as tags inalteradas.

- **Ordem do recorte:** E16, E06, E01, E02, E03, E18, E17, E05, E07, E04. A E18 corrige o que a verificação de 28/11 achou no código já integrado, por isso vem primeiro. A E04 (grupos, bloqueios e inventário) entrou em 2026-11-28: captação de grupos é aquisição de clientes; depende só da E01, concluída. A E07 inclui o cadastro de pacotes que a E03 deixou para depois dela, porque um pacote exige código de lançamento.
- **Calendário:** de sáb 28/11 a qua 02/12, execução das etapas do recorte, uma por sessão, em paralelo com o servidor; qui 03/12 até as 12:00, entrega da build (ver abaixo), sem etapa nova; a partir das 12:00 de qui 03/12, o usuário implanta na VPS, cadastra os dados reais pelas telas, valida no Windows com o roteiro de inauguração do front e faz o ensaio geral. O ritmo medido é de cerca de 3 h por etapa, e os lotes param por cota: o recorte é conservador de propósito.
- **Linha de corte:** o que não estiver `#concluida` até a noite de qua 02/12 sai do recorte. O que de E05 e E07 não estiver concluído vira carga na E17.
- **Entrega da build (qui 03/12, até as 12:00):** o pacote de produção da E16 gerado da `main` com o gate verde, com o `VERSAO.txt` (commit do front e servidor fixado). Nenhuma etapa começa depois da linha de corte. Na manhã de 03/12, só se fecha e integra o lote em andamento e se gera o pacote.
- **Exceção ao pré-requisito (gate do M6):** por decisão de prazo do usuário em 2026-11-27, vale o recorte do M6 (`docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "Recorte de inauguração (03/12/2026)"): o M6 encerra para a inauguração com E01 a E06, E08, E09 e E11 concluídas e a branch dele integrada na `main`. As etapas do recorte começam assim, sem o gate E07 do M6.
- **Exceção à regra 3 do `docs/roadmaps/README.md` (rodada do M0):** revista pelo usuário em 2026-11-30: a rodada 6 (M0 E06) começa já, sem esperar a inauguração (regra 9 do README). A `main` do servidor só avança com acréscimos, porque o `.github/scripts/check-api-breaking.sh` do servidor barra breaking change em `/api/v1`, e o pré-voo da regra 2 continua valendo: se acusar breaking change em operação usada pelo front, o lote para.
- **Escolha:** enquanto o recorte tiver etapa não concluída, o passo "Escolha" do protocolo pega a primeira etapa elegível na ordem do recorte, não na do documento.
- **Depois do recorte, antes de 03/12:** E10, E13, E08, E09, E12, E14 e E15, nessa ordem, com a mesma exceção ao pré-requisito. Entraram na `main` depois da tag de 29/11; desde 2026-11-30 entram na build de 03/12 quando a tag móvel as alcança (item abaixo). Com o recorte concluído, a "Escolha" segue esta ordem.
- **Tag de inauguração:** a build de 03/12 sai da tag anotada local `inauguracao-2026-12-03`, não da `main` (decisão do usuário em 2026-11-28). Ela foi criada em 2026-11-29 no merge da M6 E12 (`0b007411`). Desde 2026-11-30 (decisão do usuário), a tag acompanha a `main` verde até a linha de corte, pelas condições da regra 9 do `docs/roadmaps/README.md` ("Tag de inauguração móvel"), e a build de 29/11 fica na tag `inauguracao-2026-12-03-base`, como plano B. Depois da linha de corte, correção para a build vai numa branch `hotfix/inauguracao` criada da tag, com a tag movida para o merge dela e merge de volta na `main`.
- **Fica para depois da inauguração:** o gate E11 e as telas que dependem da rodada 6 do M0 (fiscal, caução integrada, restaurante).

## Como usar

1. Inicie uma sessão limpa do Claude Code na raiz do repositório com `claude --agent orquestrador`.
2. Cole o "Prompt de execução". Ele executa 1 etapa (2, se você for ficar longe) na branch `roadmap/m7-gestao-cadastros`; cada uma é planejada pelo plugin superpowers e executada pelas souls (subagentes do Second Brain).
3. A execução para para revisão. No fim do lote, o orquestrador integra a branch na `main` com merge local e deixa pronto o `git push origin main`, que fica com você.

Para não parar em cada pedido de permissão, libere antes os comandos de build/teste do projeto nas permissões do Claude Code.

## Objetivo

O administrador e o gerente configuram o hotel inteiro pelo app, sem depender do `demo-seed` nem de `curl`. O marco cobre:

- UHs, tipos, áreas e características;
- tarifas: temporadas, planos, derivação, preços e restrições em massa, pacotes e políticas;
- grupos e bloqueios, com o limite de overbooking;
- usuários, roles, permissões e sessões;
- dados, políticas e impostos do hotel, com o logotipo;
- pontos de caixa, códigos de lançamento e roteamento;
- modelos e rotinas de checklist;
- configuração da governança: tipos de limpeza e faxinas programadas;
- pessoal e escala;
- configuração da FNRH e fila de envio;
- impressoras, agentes de impressão e fila de impressão;
- trilha de auditoria;
- provedores de pagamento integrado e o Pix na conta (desde a rodada 5 do M0).

Ao fim, o front cobre todo o contrato do commit fixado, exceto o que é do mobile (`sync`, push), do agente de impressão (`/api/v1/print-agents/me/*`) e do provedor de pagamento (o webhook Pix).

## Contexto confirmado

- **Base:** M1 a M6, com o design system, a aprovação de superior e o upload de arquivos.
- **Operações do contrato** (`api/openapi.yaml`, commit fixado):

  | Área | Operações |
  |---|---|
  | UHs | `/api/v1/rooms`, `/room-types`, `/areas`, `/room-features`, com `deactivate`/`reactivate` |
  | Tarifas | `/api/v1/seasons`, `/rate-plans` (com `derivation`, `prices`, `prices/bulk-update`, `prices/bulk-remove`, `restrictions`, `restrictions/bulk-update`), `/packages`, `/cancellation-policies`, `/guarantee-policies` |
  | Grupos e bloqueios | `/api/v1/room-blocks` (com `pick-up` e `rooming-list`), `/room-type-inventory/overbooking-limit` e `/recount` |
  | Acesso | `/api/v1/users` (com `roles`, `reset-password`, `reset-pin`, `sessions`), `/roles` (com `duplicate`), `/permissions`, `/auth/sessions` |
  | Hotel | `/api/v1/hotel`, `/hotel/operational-settings`, `/hotel/policies`, `/hotel/tax-settings`, `/files` |
  | Financeiro | `/api/v1/cash-points`, `/transaction-codes`, `/routing-rules` |
  | Checklists | `/api/v1/checklist-templates` (com `publish` e `versions`), `/checklist-routines` |
  | Governança (configuração) | `/api/v1/cleaning-types` e `/scheduled-cleanings`, com `deactivate`/`reactivate` (desde o pin `8c563cda0575`, M0 E04) |
  | Pessoal | `/api/v1/departments`, `/employees`, `/shifts`, `/schedule-patterns`, `/schedule/entries`, `/schedule/generate` |
  | FNRH | `/api/v1/fnrh/settings` (com `clear-credentials`), `/fnrh/requesters`, `/fnrh/domains` (com `refresh`), `/fnrh/status`, `/fnrh/submissions` (com `retry` e `dismiss`) |
  | Impressão | `/api/v1/print-agents` (com `deactivate` e `rotate-token`), `/printers` (com `deactivate`), `/print-jobs`, e os `POST …/print` de `/reservations/{id}/registration-card`, `/reservations/{id}/confirmation` e `/folios/{id}/statement` |
  | Auditoria | `/api/v1/audit-entries` |
  | Pagamentos (desde o pin `c942a356df5f`, M0 E05) | `/api/v1/payment-providers/{code}/settings` (`GET`/`PUT`, com `clear-credentials` e `webhook-secret`) e `/status`; `/api/v1/payment-provider-requests` (com `retry` e `dismiss`); `/api/v1/folios/{folioId}/receipt-requests` (com `allocate`) |

  As linhas de FNRH (submissões e `clear-credentials`) e de Impressão existem desde o pin `57eb5fac5b8a` (M0 E02).

  O webhook `POST /api/v1/payments/webhooks/{code}/pix` (esquema `paymentsWebhookToken`) é chamado pelo provedor, servidor a servidor, e fica fora do desktop.

- **Regras do servidor:**
  - **Delegação (RF-ACS-09, ARCHITECTURE §8.2):**
    - ninguém concede o que não tem;
    - só um administrador gere administradores;
    - o último administrador ativo não é desativado;
    - usuários e roles nunca são apagados, só desativados.
  - **Tarifas:** tarifa publicada alterada com aprovação sem mudar o preço congelado das reservas.
  - **Credenciais:** credenciais da FNRH cifradas e nunca devolvidas em claro.
  - **Envio à FNRH** (M5 E08 e E16 do servidor): uma submissão por evento, com ordem causal por reserva. São 8 tentativas, de 1 min a 1 h. `FAILED` e `INVALID` seguram a fila da reserva até `retry` ou `dismiss`. Sem credencial, tudo fica `PENDING` sem gastar tentativa, e ao ligar a integração sai todo o acumulado. `clear-credentials` apaga usuário, senha e CPF padrão e desliga a integração. A homologação com o Serpro (M5 E09 do servidor) está `#bloqueada`.
  - **Impressão** (M5 E10 do servidor): o agente de impressão é um cliente na LAN, em repositório próprio, e fica fora do desktop (design §2). O token do agente aparece uma única vez, na criação e na troca. Cadastrar agentes e impressoras exige `printing.agents.manage`, que só o Administrador tem. Listar impressoras e jobs exige `printing.jobs.read`.
  - **Logotipo e cabeçalho:** o logotipo do hotel fica em `files`.
  - **Pagamentos integrados** (M7 E01, E14, E02 e E15 do servidor; capturas `ZenyHotelManager - atualização m7-pagamentos-fiscal` E01, E14, E02 e E15):
    - **provedor:** cada provedor (`code`) tem credencial cifrada, ambiente e liga/desliga. Configurar exige `payments.settings.manage`, e ver o status e os pedidos ao provedor exige `payments.integration.manage`. O segredo do cliente nunca volta (`secretSet`). O segredo do webhook (`zpw_…`) aparece só na resposta que o gera (`Cache-Control: no-store`), e gerar de novo invalida o anterior;
    - **pedidos ao provedor:** as escritas no provedor viram pedidos `PENDING`, `SENT`, `FAILED` ou `DISMISSED`, enviados por job. Só `FAILED` aceita `retry` e `dismiss`;
    - **Pix na conta:** o pedido de recebimento cria a cobrança no provedor, no turno de caixa aberto de quem pede (sem turno, `422 CASHIER_SHIFT_REQUIRED`). Nenhum pagamento nasce no pedido: o servidor o registra quando o provedor confirma (`AWAITING_PAYMENT → RECORDED`). Se não houver turno aberto ou a conta estiver encerrada, o pedido fica `UNALLOCATED` ("a alocar") até alguém alocá-lo. O copia e cola só sai com a cobrança pendente e não segurada (`held`). Com o provedor fora do ar, a resposta é `201` sem copia e cola, e o `GET` o mostra depois;
    - **no `zeny-front`:** o `FAKE_PSP` fica desligado (`zeny.payments.allow-fake-provider: false`, `pix-provider: ""`), e o pedido dá `422 PAYMENT_PIX_NOT_CONFIGURED` (ruling da rodada 5 do M0, H4);
    - **fora do pin `c942a356df5f`:** a devolução Pix (E16 e E17 do servidor), o cartão integrado, a caução integrada, a conciliação, os adaptadores reais e o fiscal.

  Detalhes nas notas do brain:
  - `ZenyHotelManager - Segurança, autenticação e autorização`;
  - `ZenyHotelManager - Módulo rates`;
  - `ZenyHotelManager - Módulo rooms`;
  - `ZenyHotelManager - Módulos hotel e staff`;
  - `ZenyHotelManager - Módulo checklists`;
  - `ZenyHotelManager - Módulo billing (contas, roteamento e taxa de serviço)`;
  - `ZenyHotelManager - Módulo fnrh`;
  - `ZenyHotelManager - Auditoria`.
- **Design:** [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../superpowers/specs/2026-11-10-front-desktop-design.md), §6.2 e §7.

## Escopo

**Incluído:** os grupos de cadastro e gestão listados no Objetivo, os provedores de pagamento e o Pix na conta (E14 e E15), o roteiro do M7 e, para a inauguração de 03/12, a conexão HTTPS com o pacote de produção e o roteiro de inauguração (E16) e a carga inicial de implantação (E17).

**Fora de escopo:**

- sincronização offline e push (mobile);
- o agente de impressão e as rotas dele (`/api/v1/print-agents/me/*`, esquema `printAgentToken`): outro repositório (ADR 0009);
- o webhook Pix (`/api/v1/payments/webhooks/**`, esquema `paymentsWebhookToken`), chamado pelo provedor;
- fechamento do dia (M6 E08 do front);
- manutenção corretiva, relatórios operacionais e hora prevista, que chegaram na rodada 5 do M0 e estão no M6 do front (E12 a E14);
- funcionalidades que o servidor ainda não tem, que entram por rodadas do M0:
  - o resto do M7 do servidor: devolução Pix, cartão, caução integrada, conciliação, adaptadores reais e fiscal;
  - PDV e distribuição (M8 do servidor).

## Restrições e invariantes

- **Regras transversais do design §6.2:**
  - nada de JSON ou `code` cru;
  - enum extensível tolerado;
  - uma `Idempotency-Key` por intenção;
  - `ETag` e `If-Match` com `412` tratado;
  - permissões efetivas, com o servidor decidindo.
- **Autorização:** o front nunca decide regras de delegação nem de escopo. Mostra só o que o usuário pode conceder, a partir das próprias permissões efetivas, e trata o `403` do servidor.
- **Segredos e credenciais:** senhas, PINs, credenciais da FNRH e dos provedores de pagamento, o token do agente de impressão e o segredo do webhook vão só no corpo da requisição ou da resposta. Nunca ficam em log, preferências nem campo pré-preenchido. A credencial gravada aparece como "configurada", nunca em claro. O token do agente e o segredo do webhook aparecem uma vez, com cópia explícita, e somem ao fechar o diálogo. O copia e cola do Pix também não vai para log nem para disco.
- **Alterações:** numa alteração por substituição (`PUT`), todo campo que a tela não edita vai com o valor lido ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md)), salvo o que o contrato descreve como "mantém o atual", como o `clientSecret` do provedor.
- **Exclusão:** cadastros são desativados, não apagados, conforme o contrato.
- **Aprovação:** ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- **Servidor:** é só leitura, e o commit fixado não muda no marco.
- **Idioma:** UI em pt-BR, código em inglês.

## Hipóteses e decisões em aberto

| # | Hipótese ou decisão | Impacto se errada / sem decisão | Etapa afetada |
|---|---|---|---|
| H1 | O catálogo `GET /api/v1/permissions` traz descrição, escopos suportados e chaves de limite suficientes para montar o editor de roles sem tabela fixa no front. **Confirmada na E05:** a descrição vem em pt-BR; só o módulo precisa de rótulo no front (`RolesText.kt`) | O editor precisa de rótulos em pt-BR mantidos no front, com risco de defasagem no M0 | E05 |
| H2 | A configuração da FNRH pode ser editada e testada sem credencial real do Serpro, mostrando o status "não configurada" (Q-12 do servidor em aberto) | A tela fica só com a leitura do status até a credencial existir | E10 |
| H3 | Sem um agente de impressão real, a fila se demonstra com um agente e uma impressora cadastrados pelo app: o job fica pendente e aparece na lista de jobs | O roteiro mostra só o cadastro, e o envio fica para quando houver agente | E12 |
| H4 | Ruling da rodada 5 do M0: o `zeny-front` não liga o `FAKE_PSP` nem cria um mock do provedor Pix, pelo mesmo critério do `fnrh-mock` (nota da E10). Hipótese: na rodada do M0 antes deste marco, o servidor já terá o mock do provedor no gate dele (M7 E12 do servidor), e o `zeny-front` pode adotá-lo. Adotar é peça nova de runtime: decisão do usuário, por entrevista, nessa rodada | Sem o provedor, a E14 mostra o status "não encontrado" ou "não configurado", e a E15 só demonstra a recusa `PAYMENT_PIX_NOT_CONFIGURED`. O caminho feliz fica provado por teste com repositório falso | E14, E15 |

## Definição global de pronto

- [ ] Comandos oficiais de build, teste e lint verdes.
- [ ] O `smokeTest` passa contra o ambiente recriado.
- [ ] Roteiro `docs/demo/roteiro-m7.md`, acumulando os anteriores, executado pelo usuário no Windows. Inclui configurar uma UH, uma tarifa e um usuário só pelo app.
- [ ] Toda operação do contrato fixado tem tela no app ou está listada como fora do desktop (mobile, agente de impressão ou provedor de pagamento) no handoff do gate.

## Protocolo de execução

Vale para toda execução deste roadmap. O planejamento e a execução de cada etapa são feitos pelo plugin superpowers; este protocolo diz como encadear as etapas e manter o roadmap em dia.

**Papéis**

| Papel | Soul | Usa |
|---|---|---|
| Orquestrador | `orquestrador` (a sessão principal, iniciada com `claude --agent orquestrador`) | este protocolo; atualiza tags e handoffs; roda a verificação mecânica dos testes |
| Planejador | `orquestrador` | `superpowers:writing-plans` |
| Implementador | `desenvolvedor` (sonnet), um subagente por fatia do plano, em série | `superpowers:subagent-driven-development`, prompt implementer |
| Testador | `testador` (sonnet), uma vez por etapa, no fim, só quando o plano lista `Riscos:` | testes, sem tocar em código de produção |
| Revisor de plano | `revisor-arquitetura` (opus), uma rodada, só nas etapas que criam ou contrariam ADR, mudam fronteira de módulo ou trazem peça nova de runtime | revisão do plano antes da execução |
| Revisor final | `revisor-seguranca` (opus), uma vez por etapa | revisão final da `subagent-driven-development` |
| Captura no brain | `brain-escriba` (sonnet) | publica a captura de atualização em `00 Inbox/` |

Souls: este protocolo exige `orquestrador`, `desenvolvedor`, `testador`, `revisor-seguranca` e `revisor-arquitetura`. Não há fallback: se a sessão não roda como `orquestrador` ou alguma dessas souls não está instalada, pare e diga ao usuário para configurar a máquina (skill `configurar-maquina`) ou iniciar com `claude --agent orquestrador`. O caminho inline (`superpowers:executing-plans`) não vale aqui.

**Branch**

- Toda execução acontece no worktree/branch `roadmap/m7-gestao-cadastros`, criado ou retomado com `superpowers:using-git-worktrees`. Nunca execute na branch principal.
- Se a branch já existir com trabalho não integrado, continue nela. Se o lote anterior já foi integrado, crie a branch de novo a partir da `main` atualizada.
- Este roadmap é atualizado dentro da branch: tags e handoffs viajam com o código.

**Pré-voo do servidor**

Antes de escolher a etapa, rode `tools/server-drift.sh` e registre o resultado no relatório do lote:

- igual: siga;
- só acréscimos: siga, sem trocar o commit fixado;
- breaking change em operação usada pelo front: pare e recomende a rodada do M0.

O repositório do servidor é só leitura.

**Por etapa**

1. **Escolha:** a primeira etapa, na ordem do documento, marcada `#pendente` e com todas as dependências `#concluida`. Etapas `#bloqueada` e as que dependem delas ficam para trás. Enquanto o recorte de inauguração tiver etapa não concluída, vale a ordem do recorte (seção "Recorte de inauguração (03/12/2026)"), não a do documento.
2. **Conferência:** leia a seção da etapa, os handoffs das dependências e o código que eles citam. Se o código divergiu do que a etapa supõe, pare e relate.
3. **Início:** troque a tag para `#em-andamento` (índice e título).
4. **Plano:** use `superpowers:writing-plans`. A spec é a seção desta etapa mais o design citado em "Contexto confirmado"; as "Restrições e invariantes" entram como Global Constraints. Salve em `docs/superpowers/plans/AAAA-MM-DD-m7-gestao-cadastros-eNN.md`. O plano é o contrato da etapa, em fatias, e passa pela revisão de arquitetura (`revisor-arquitetura`, uma rodada) só quando a etapa cria ou contraria ADR, muda fronteira de módulo ou traz peça nova de runtime; as regras (forma do contrato, veredito, seção no plano) vivem só no `orquestrador`. A execução já está definida (abaixo): não pergunte ao usuário o método, apenas siga.
5. **Execução:** use `superpowers:subagent-driven-development` com esse plano, executado pelas souls conforme o ciclo da etapa (fatias em série, sem revisão por fatia, testador de etapa só quando o plano lista `Riscos:`, uma rodada de correção no fim), a verificação mecânica dos testes e a revisão final da etapa definidos no `orquestrador` (as regras de encaixe vivem só nele). Não invoque `superpowers:finishing-a-development-branch` ao fim da etapa: ele roda uma vez, no fim do lote.
6. **Fechamento:** publique a captura de atualização do brain, se o bloco "Second Brain" se aplica. Marque `#concluida` (índice e título) só com a revisão final limpa e cada critério de aceite verificado com evidência. Diante de impedimento real, marque `#bloqueada` e preencha "Bloqueios" com causa, evidência, impacto e ação de desbloqueio. Preencha "Evidências e handoff". Rulings do ledger que mudam contrato, escopo, segurança, dados ou algo caro de desfazer vão para "Decisões para o usuário".

**Second Brain**

Vale se o `CLAUDE.md` tiver a seção "Conhecimento do projeto no Second Brain"; senão, ignore este bloco.

- O contexto da sessão precisa trazer a linha `BRAIN: carregado (ZenyHotelManager-DesktopFront)`, injetada pelo hook. Sem ela, pare e relate.
- Na conferência de cada etapa, leia as notas de tema do brain ligadas a ela e as capturas pendentes do projeto que tratem do assunto: são a referência técnica do projeto.
- No fechamento de cada etapa que mudou algo descrito no brain (inclusive o estado do roadmap), o orquestrador manda o `brain-escriba` publicar em `00 Inbox/` do vault a captura `ZenyHotelManager-DesktopFront - atualização m7-gestao-cadastros Eyy`, com o texto novo ou alterado de cada nota afetada e qual nota ele substitui ou complementa; o contrato de agente externo do vault fica com o `brain-escriba`. Nunca edite notas do brain nem registre referência técnica no `CLAUDE.md`.
- Pedido ao servidor (lacuna na API encontrada durante uma etapa): registre `PF-NN` em `docs/pedidos-servidor.md` e mande o `brain-escriba` publicar a captura `ZenyHotelManager - pedido do front PF-NN` seguida do título, conforme o design §8.

**Paradas**

Qualquer outra necessidade de intervenção é decidida pelo orquestrador pela opção recomendada, depois de avaliar prós e contras, com a ruling registrada; só decisão de arquitetura ou system design espera o usuário (regras em "Decisões" do `orquestrador`). O lote para ao concluir uma etapa com **Revisão humana: sim**, diante de decisão de arquitetura sem a qual nada mais anda, nas paradas que ficam com o usuário (push, deploy, publicação, instalação na máquina, apagar trabalho fora da etapa, segredo exposto), quando não resta etapa elegível e ao atingir o limite de etapas do prompt. Etapa que fica `#bloqueada` não para o lote: o orquestrador segue para a próxima elegível que não depende dela.

**Fim do lote**

1. Use `superpowers:finishing-a-development-branch` com a integração já decidida: merge local na `main`, conforme o passo de fechamento do `orquestrador` (branch atualizada e com gate verde, `merge --no-ff`, repositório limpo e pronto para o próximo orquestrador). Push e deploy ficam com o usuário: o relatório termina com o comando `git push origin main` pronto.
2. Liste as "Decisões para o usuário" acumuladas, que já foram tomadas pela opção recomendada, com prós e contras, para revisão. As de arquitetura que esperam o usuário vão como entrevista: perguntas de múltipla escolha, cada uma com uma opção recomendada e justificada (no Claude Code, `AskUserQuestion` com a recomendada em primeiro lugar e o rótulo "(Recomendado)"). Registre as respostas no handoff das etapas e em "Hipóteses e decisões em aberto".

## Prompt de execução

```text
Execute o roadmap docs/roadmaps/roadmap-m7-gestao-cadastros.md deste repositório seguindo a seção "Protocolo de execução" dele, com o plugin superpowers.

Limite desta execução: no máximo 1 etapa concluída (suba para 2 só quando for ficar longe; cada etapa a mais na mesma sessão custa bem mais tokens).

1. Confira a pré-condição do protocolo: esta sessão roda como orquestrador e as souls desenvolvedor, testador, revisor-seguranca e revisor-arquitetura estão disponíveis; se não, pare e diga como resolver. Leia CLAUDE.md (e AGENTS.md, se existir), docs/roadmaps/README.md e, no roadmap, o cabeçalho inteiro, o pré-requisito, o protocolo e o índice. Se o CLAUDE.md exigir o Second Brain, confira a linha BRAIN: carregado no contexto e leia o hub. Rode git status e git branch -a.
2. Se alguma etapa estiver #em-andamento, retome-a a partir do ledger do superpowers e do handoff; não recomece tarefas já commitadas.
3. Crie ou retome o worktree/branch roadmap/m7-gestao-cadastros com superpowers:using-git-worktrees. Não trabalhe na branch principal.
4. Rode o pré-voo do servidor (tools/server-drift.sh) e siga a regra do protocolo.
5. Repita, uma etapa por vez: escolha a próxima etapa elegível, marque #em-andamento, planeje com superpowers:writing-plans (spec = seção da etapa + design citado), execute com superpowers:subagent-driven-development, feche a etapa e preencha o handoff conforme o protocolo.
6. Pare nas paradas do protocolo ou ao atingir o limite.
7. No fim, rode superpowers:finishing-a-development-branch com merge local na main, conforme o fechamento do orquestrador: tudo commitado, pronto para git push origin main e o repositório pronto para o próximo orquestrador. Depois, liste as decisões tomadas e apresente como entrevista com opção recomendada só as de arquitetura que esperam por mim.

O repositório do servidor (/home/caio/repos/ZenyHotelManager) é só leitura: nunca escreva nele. Qualquer necessidade de intervenção: escolha a opção recomendada depois de uma avaliação crítica dos prós e contras e registre a ruling; intervenção humana só para decisão de arquitetura ou system design. Nunca faça push ou deploy. Não altere tags de etapas que não executou.

Ao parar, responda com: etapas concluídas e o resultado da revisão final de cada uma, a etapa atual e seu estado, o motivo da parada, as etapas #bloqueada com a ação de desbloqueio, o resultado do pré-voo, a branch e os commits do lote e o próximo passo sugerido.
```

## Índice de etapas

**Bloco A — Estrutura e comercial**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E01 | UHs, tipos, áreas e características | #concluida | — | Cadastro completo das UHs e do que as classifica |
| E02 | Temporadas, planos e derivação | #concluida | E01 | Temporadas, planos tarifários e plano derivado |
| E03 | Preços, restrições, pacotes e políticas | #concluida | E02 | Grade de preços e restrições em massa, pacotes, políticas de cancelamento e garantia |
| E04 | Grupos, bloqueios e inventário | #concluida | E01 | Bloqueios com pick-up e rooming list, limite de overbooking e recontagem |

**Bloco B — Acesso e hotel**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E05 | Usuários, roles e sessões | #concluida | — | Usuários, editor de roles com escopo e limites, senha, PIN e sessões |
| E06 | Dados e parâmetros do hotel | #concluida | — | Dados com logotipo, parâmetros operacionais, políticas e impostos |
| E07 | Financeiro: caixas, códigos e roteamento | #concluida | — | Pontos de caixa, códigos de lançamento e regras de roteamento |

**Bloco C — Operação, pessoal e conformidade**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E08 | Modelos e rotinas de checklist | #concluida | — | Editor de modelos com rascunho, publicação e versões, e rotinas |
| E09 | Pessoal e montagem da escala | #concluida | — | Departamentos, funcionários, turnos, padrões e geração da escala |
| E10 | FNRH e trilha de auditoria | #concluida | E05 | Configuração da FNRH, limpeza da credencial, CPF solicitante, domínios, status, fila de envio e consulta da auditoria |
| E12 | Impressoras, agentes e fila de impressão | #concluida | E05 | Cadastro de agentes (token exibido uma vez) e impressoras, fila de jobs e "Enviar à impressora do hotel" nas telas de documento |
| E13 | Tipos de limpeza e faxinas programadas | #concluida | — | Tipos de limpeza com créditos por tipo de UH e modelo de checklist, faxinas programadas por UH ou área |

**Bloco D — Pagamentos integrados (rodada 5 do M0)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E14 | Provedores de pagamento | #concluida | — | Configuração do provedor com a credencial, segredo do webhook exibido uma vez, status e pedidos ao provedor com `retry` e `dismiss` |
| E15 | Pix na conta | #concluida | E14 | Pedido de recebimento Pix na conta com o copia e cola, situação ao vivo pela leitura, lista dos pedidos e alocação do "a alocar" |

**Inauguração (recorte de 03/12/2026)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E16 | Conexão HTTPS, pacote de produção e roteiro de inauguração | #concluida | — | Login e SSE por `https://` com a cadeia padrão do JDK, pacote de produção sem seed e o roteiro de inauguração contra a VPS |
| E18 | Correções da verificação de 28/11 | #concluida | — | Fechamento do dia sem cancelamento silencioso, `http://` só na rede local, virada do dia sem permissão de fechamento, roteiro e `Zeny.cmd` completos |
| E17 | Carga inicial de implantação | #concluida | — | Carga idempotente pela API, a partir de um arquivo do usuário, da configuração sem tela no recorte |

**Gate**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E11 | Gate do marco M7 | #pendente | E03, E04, E06, E07, E08, E09, E10, E12, E13, E15, E16, E17, E18 | Roteiro do M7, cobertura do contrato e definição de pronto verificada |

---

## E01 — UHs, tipos, áreas e características — #concluida

**Objetivo:** o gerente cadastra, edita, desativa e reativa UHs, tipos de UH, áreas e características. O mapa de UHs reflete os cadastros.

**Por que agora:** as UHs e os tipos são a base de tarifas e bloqueios, o resto do bloco A.

**Dependências:** nenhuma dentro deste roadmap (exige o gate do M6).

**Escopo:** `GET`/`POST`/`PUT` e `deactivate`/`reactivate` de `/api/v1/rooms`, `/room-types`, `/areas` e `/room-features`.

**Fora de escopo:** status e OOO (M6).

**Critérios de aceite:**

- [x] Criar um tipo e uma UH nova pelo app faz a UH aparecer no mapa e na disponibilidade (M3).
- [x] Número de UH duplicado mostra o erro no campo, em pt-BR.
- [x] Desativar uma UH a tira do mapa operacional, e reativar a devolve.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: áreas e características são cadastros que não referenciam outros no contrato (`AreaResponse`, `RoomFeatureResponse`) e não dependem um do outro. O tipo escolhe características (`featureIds`), e a UH escolhe o tipo e as características (`roomTypeId`, `featureIds`), só por leitura.

Desde o pin `8c563cda0575` (M0 E04), `RoomRequest.featureIds`, `RoomTypeRequest.featureIds` e `RoomTypeRequest.displayOrder` são opcionais no contrato, com valor padrão no servidor. O mesmo DTO serve à criação e à alteração, e no `PUT` o campo omitido volta ao padrão e apaga o valor gravado. A fachada os envia sempre explícitos, com o valor lido na alteração ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)), e um teste da fachada prova isso.

Recorte de inauguração: priorize o fluxo que o hotel usa no cadastro inicial; o que for secundário (relatórios, histórico, exportação) pode virar resíduo registrado no handoff, sem bloquear a etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote 3 do M7, orquestrador, não interativo).
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e01.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e01.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR contrariado, contrato público, migração, fronteira de módulo nem peça nova de runtime); a revisora conferiu a dispensa contra o diff e a manteve. `Riscos:` autorização e concorrência.
- Commits: `a249a21..f04c286` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (`RoomRegistryFacade` no `core`, seção "UHs" na Gestão, abas Características e Áreas): `4e6024f` e `ed0470c`.
  - Fatia 2 (aba Tipos): `899488a`.
  - Fatia 3 (aba UHs, `RoomMapOpeningTest` e o roteiro de inauguração): `f7dcd4f`.
  - Testador de etapa: `87ef24e`. Correção da revisão final: `f04c286`. Plano e tag: `a249a21`.
- Revisão final (`revisor-seguranca`, opus, `e13ea9b..f7dcd4f`): **bloqueada / com correções**, com 1 Crítico, 2 Importantes e 7 Menores.
  - C1: as escolhas de tipo e característica ficavam velhas entre as abas, e no hotel vazio a primeira UH não tinha tipo para escolher sem sair da seção. Corrigido em `f04c286` (`refreshChoices()` ao selecionar as abas UHs e Tipos), provado por `ManagementAreaTest.aTypeCreatedInTheTypesTabIsOfferedByTheRoomsTab` e `aFeatureCreatedInTheFeaturesTabIsOfferedByTheTypeForm`.
  - I1: "Editar A" seguido de "Novo" podia virar um `PUT` em A. Corrigido com um token de abertura (`RoomFeaturesStateTest.openingACreateFormDiscardsAnEditReadStillInFlight`).
  - I2: a inspeção manual contra o `zeny-front` não foi feita (ver "Decisões para o usuário").
  - M1 (releitura que falha depois de salvar mantém a lista), M2 (falha das características não esconde Tipos nem UHs), M3 (`ROOM_OCCUPIED` no `ErrorCatalog`) e M6 (teste de composição) corrigidos em `f04c286`.
  - Re-revisão escopada (opus, `f7dcd4f..f04c286`, com os ataques do testador): **aprovada com ressalvas**, 0 Críticos, todos os achados pedidos corrigidos, 2 Menores novos (na Dívida).
  - Integridade (`check_test_integrity.py --base e13ea9b`, HEAD `f04c286`): exit 0, "OK: nenhum apontamento". A mudança em `tests/test_roteiro_inauguracao.sh` (do desenvolvedor) tira só o E01 do laço do texto antigo e fixa a linha nova; a revisora a julgou justificada.
  - Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Testador de etapa (`87ef24e`, `RoomRegistryAtaqueTest`): 19 ataques, todos verdes, sem defeito de produção.
  - Autorização: a Gestão abre com `rooms.registry.manage` e não com `read`; só `manage`, sem leitura, não lê nada; `403` ao criar e ao abrir a edição tratados.
  - Concorrência: o `ETag` velho nunca é reusado depois de "Recarregar" nas quatro abas; duplo clique em salvar e em "Criar" manda uma requisição; desativar em voo ignora a segunda confirmação.
  - `ROOM_OCCUPIED` (desativar UH ocupada, fora do contrato): a tela mostra o `detail` do servidor em pt-BR, e a UH segue ativa.
  - Não atacado: o Compose real de cada aba, `412` ao desativar ou reativar, `reload()` com envio em voo e a troca de abas (onde estava o C1).
- Critérios verificados. Gate em `f04c286`: `./gradlew build` com BUILD SUCCESSFUL em 6m57s, e `bash tests/run.sh` com 80 arquivos e 0 falhas (1 com casos pulados, o `test_gen_env_ataque.sh`, por falta de busybox, como antes).
  - [x] Tipo e UH novos no mapa e na disponibilidade: `ManagementAreaTest.aTypeCreatedInTheTypesTabIsOfferedByTheRoomsTab` (tipo criado na aba Tipos é oferecido na aba UHs e a UH é criada), `RoomRegistryRoomsStateTest.createSendsEveryFieldAndReloads`, `RoomMapOpeningTest.mapReReadsStatusesWhenOpened` (o mapa relê `/rooms/status` a cada abertura) e `AvailabilityStateTest.reloadShowsNewCounts` (a disponibilidade vem do servidor a cada consulta). Sem inspeção ao vivo.
  - [x] Número duplicado no campo, em pt-BR: `RoomRegistryRoomsStateTest.duplicateNumberMarksTheNumberField` e o ataque com caixa diferente (`101a` × `101A`).
  - [x] Desativar tira do mapa, reativar devolve: `RoomRegistryRoomsStateTest.deactivateAndReactivateAskConfirmationAndReload` e `RoomMapOpeningTest` (o servidor só lista as UHs ativas em `/rooms/status`). Sem inspeção ao vivo.
  - [x] Build, teste e lint oficiais verdes (o gate acima).
- Dívida:
  - M4: abrir a seção "UHs" dispara sete leituras paginadas, inclusive das abas não visitadas (states criados por seção, não por aba).
  - M5: `featureIds` com `maxItems: 50` não é validado localmente; o `400` vira mensagem geral.
  - M7: `SaveFailure.kt:26` trata `IllegalArgumentException` (id não UUID) como erro de rede.
  - Menores da re-revisão: `RegistryListState.refreshChoices` engole a falha em silêncio (a aba UHs fica sem opções de tipo e sem aviso) e não cancela o job anterior (corrida estreita entre duas releituras).
  - Fora do escopo da re-revisão: `reload()` durante um envio em voo deixa o `update` atrasado chamar `adopt` num formulário fechado (preexistente na base da Task 1).
  - Enum fechado do SDK: um `kind` de área ou uma `key` de característica fora do contrato fixado derruba a lista daquela aba com `IncompatibleResponse` (no contrato são enums fechados, não extensíveis; `unknownAreaKindIsNotDecodedBySdkAndIsIncompatible` fixa o comportamento).
  - Tempo real: o servidor não publica a criação nem a desativação de UH no tópico `rooms` do SSE (o `RoomRegistryChanged` é só interno); um mapa já aberto em outra estação só reflete o cadastro ao reabrir ou no `Ready`/`Reset`.
- Decisões para o usuário (já tomadas pela opção recomendada e revisáveis):
  - **A "Gestão" passa a abrir também com `rooms.registry.manage`.** Continua só com permissões de gestão: `rooms.registry.read` sozinha não a abre. Dentro dela, a seção "UHs" aparece com `rooms.registry.read`, e a escrita exige `rooms.registry.manage`.
    - A favor: segue a decisão da E06 (leitura não abre a Gestão) e o padrão de permissão por área.
    - Contra: quem só lê o cadastro não o consulta pela Gestão; vê as UHs pelo mapa.
    - Para reverter: acrescentar `rooms.registry.read` a `Area.MANAGEMENT` e ajustar `AreasTest` e o `RoomRegistryAtaqueTest`.
  - **Sem inspeção ao vivo nesta etapa (I2 da revisão final).** O `zeny-front` estava de pé só na rede do Docker (8080/tcp, 8088 fechada, IP do contêiner inalcançável da WSL), e recriá-lo com a porta mexeria no estado de outra sessão. Os critérios ficam provados por teste; a confirmação contra o servidor fica com o usuário, na seção 4 do `roteiro-inauguracao.md` (cadastrar características, áreas, tipos e UHs, nessa ordem, e conferir o mapa).
- Notas para a próxima etapa:
  - A Gestão tem agora a escolha de seção ("Hotel" e "UHs"). A E02 e a E03 (tarifas), a E05 (usuários) e a E07 (financeiro) acrescentam as suas seções em `ManagementArea.kt`.
  - Para reaproveitar: a base `RegistryListState<R, I>` com `RegistryListScreen` (lista com inativos, criar, editar com `If-Match` e `412`, desativar e reativar com confirmação, `409` de duplicidade no campo, um envio por vez, token de abertura e `refreshChoices()` para listas de escolha de outra aba), o padrão `RegistryVersion<T>` da `RoomRegistryFacade` (a criação também devolve o `ETag`) e o fake `RoomRegistryFixtures.kt` dos testes.
  - A linha "UHs e tipos" do `roteiro-inauguracao.md` já aponta "Gestão → UHs (características, áreas, tipos e UHs, nessa ordem)".
  - Pré-voo deste lote: aditivo (código 11), pin `c942a356df5f` × `main` do servidor `e252453f2df3`; pin mantido.

---

## E02 — Temporadas, planos e derivação — #concluida

**Objetivo:** o gerente cadastra temporadas e planos tarifários e define um plano derivado de outro, por exemplo um percentual sobre o base, ou remove a derivação. Desativa e reativa planos.

**Por que agora:** os preços (E03) dependem dos planos.

**Dependências:** E01.

**Escopo:**

- **Temporadas:** `GET`/`POST`/`PUT` em `/api/v1/seasons`, com `deactivate`/`reactivate`.
- **Planos:** `GET`/`POST`/`PUT` em `/api/v1/rate-plans`, com `deactivate`/`reactivate`.
- **Derivação:** `PUT /api/v1/rate-plans/{id}/derivation` e `POST /api/v1/rate-plans/{id}/derivation/remove`.

**Fora de escopo:** grade de preços (E03).

**Critérios de aceite:**

- [x] Um plano derivado criado pelo app aparece na cotação (M3) com o valor calculado pelo servidor.
- [x] Alterar um plano publicado que exige aprovação abre o diálogo de aprovação.
- [x] A edição concorrente trata o `412`.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- O preço fica congelado na reserva existente (gate do M4 do servidor).
- Partes independentes, para as ondas do plano: o plano tarifário não referencia temporada no contrato (`RatePlanResponse`), então o cadastro de temporadas não depende do de planos. A derivação depende do plano.
- Recorte de inauguração: priorize o fluxo que o hotel usa no cadastro inicial; o que for secundário (relatórios, histórico, exportação) pode virar resíduo registrado no handoff, sem bloquear a etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote 4 do M7, orquestrador, não interativo).
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e02.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e02.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR contrariado, contrato público, migração, fronteira de módulo nem peça nova de runtime); a revisora conferiu a dispensa contra o diff e a manteve. `Riscos:` autorização, concorrência e valor monetário.
- Commits: `68e863d..9f68238` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (`RateRegistryFacade` no `core`, seção "Tarifas" na Gestão, aba Temporadas, `RegistryListState` com a permissão de escrita no construtor): `516c64a` e `18c0659`.
  - Fatia 2 (aba Planos): `905acff`.
  - Fatia 3 (derivação com aprovação, regra na lista, cotação e roteiro de inauguração): `c4b0a11` e `1e72b9f`.
  - Testador de etapa: `0d22a17`. Correção da revisão final: `9f68238`. Plano e tag: `68e863d`.
- Revisão final (`revisor-seguranca`, opus, `775649f..1e72b9f`): **bloqueada / com correções**, com 1 Crítico, 2 Importantes e 6 Menores.
  - C1: depois do `412` da derivação, "Recarregar" adiantava o `ETag` do formulário do plano sem repreenchê-lo, e o `PUT` seguinte desfazia em silêncio a alteração de outro usuário. Corrigido em `9f68238`: versão vinda de releitura deixa o formulário em "Recarregar" (`staleOffered`) sem trocar o `ETag`, e a derivação não abre com o formulário velho (`RatePlanRevisionTest.reloadAfterDerivation412LeavesThePlanFormStaleAndSaveSendsNothing`, `responseWithoutEtagRereadsAndLeavesTheFormStale`, `derivationCannotOpenWhilePlanFormIsStale`).
  - I1: quem tinha `rates.prices.manage` sem `rates.plans.manage` não chegava à derivação. Corrigido: abre o plano só leitura e deriva (`pricesManagerWithoutPlansManageOpensThePlanReadOnlyAndDerives`).
  - I2: sem `rooms.registry.read`, o `403` dos tipos de UH sumia e levava as políticas junto. Corrigido: as quatro listas de escolha são lidas de forma independente, com aviso em pt-BR; sem a permissão, os tipos não são lidos.
  - M1 (valor desconhecido de canal ou regime travado), M2 (regra malformada vira "regra não reconhecida"), M3 (estado de Planos içado; o fechamento fecha a derivação), M4, M5 (testes do ramo sem `ETag` e do `PUT` com `description` nula) e M6 (gate com a saída inteira) corrigidos.
  - Re-revisão escopada (opus, `1e72b9f..9f68238`, com os ataques do testador): **aprovada com ressalvas**, 0 Críticos, 0 Importantes, todos os achados corrigidos, 5 Menores novos (na Dívida).
  - Integridade (`check_test_integrity.py --base 775649f`, HEAD `9f68238`): exit 0, "OK: nenhum apontamento". As mudanças em testes próprios do desenvolvedor (perfis de `ManagementAreaTest`, `RatePlansStateTest`, `RatePlanDerivationStateTest`) e em `tests/test_roteiro_inauguracao.sh` foram julgadas justificadas.
  - Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Testador de etapa (`0d22a17`, `RateRegistryAtaqueTest`): 15 ataques, todos verdes, sem defeito de produção.
  - Valor monetário: conversão pt-BR do percentual e do valor (limites `-100` e ±1.000.000,00, sinal, milhar, "1,2,3", "--5", "1e3", espaços, U+2212) e exatidão do decimal enviado.
  - Concorrência: `412` da derivação sem reuso do `ETag` velho; duplo envio, recarregar em voo e duplo confirmar a retirada mandam uma requisição; temporada A × B em voo.
  - Temporadas de 366 dias (bissexto), de 1 dia, de 367 (recusada) e 29/02 inválido; 4 testes de composição do diálogo da derivação.
  - Não atacado: `403` na tela, a fachada no `core`, plano com valor fora do contrato além do teste existente e criar plano duas vezes.
- Critérios verificados. Gate em `9f68238`: `./gradlew build` com BUILD SUCCESSFUL em 6m51s, e `bash tests/run.sh` com 80 arquivos e 0 falhas (1 com casos pulados, o `test_gen_env_ataque.sh`, por falta de busybox, como antes).
  - [x] Plano derivado na cotação com o valor do servidor: `QuoteStateTest.derivedPlanFromServerIsShownWithServerTotal` (o painel mostra o plano e o total que `quoteStay` devolve, sem lista local de planos) e `RatePlanDerivationStateTest` (a derivação definida pelo app vai ao servidor, que calcula o preço na leitura). Sem inspeção ao vivo.
  - [x] Plano publicado com aprovação: `RatePlanDerivationStateTest.approvalRequiredRetriesWithTokenAndSameEtag` (o `APPROVAL_REQUIRED` abre o diálogo do M1 pelo `ApprovalCoordinator` real e a repetição leva o token e o mesmo `If-Match`) e `cancellingApprovalSendsNothing`. No contrato, só a derivação de plano publicado é ação sensível; o `PUT` do plano não pede aprovação.
  - [x] `412` tratado: `SeasonsStateTest.preconditionFailedOffersReloadAndDoesNotRewrite`, `RatePlansStateTest.preconditionFailedOffersReloadAndDoesNotRewrite`, `RatePlanDerivationStateTest.staleVersionOffersReloadAndReloadAdoptsTheFreshRead`, `RatePlanRevisionTest` e os ataques `staleDerivationNeverReusesTheOldEtagAndReloadGivesTheFreshOne` e `dialogOn412ReplacesSaveWithReloadAndLocksTheForm`.
  - [x] Build, teste e lint oficiais verdes (o gate acima).
- Dívida:
  - Menores da re-revisão: `openDerivation` só se guarda por `staleOffered` no estado (o `saving`/`opening` é barrado só pelo botão); `ManagementAreaTest` não prova em UI os campos desligados de quem só deriva nem os avisos `plans-warning-*`; com o estado içado, as 5 leituras da aba Planos rodam ao entrar em "Tarifas", mesmo sem abrir a aba.
  - Testes do testador: o nome `dialogShowsPerPersonChipsOnlyForAmountAndHidesWritesWithoutPermission` promete um caso de permissão que o teste seguinte é quem cobre; `dialogState` usa um `CoroutineScope(Dispatchers.Unconfined)` nunca cancelado.
  - Observação do testador: a lista mostra o negativo com U+2212, mas o campo só aceita o hífen.
  - Herdada da E01: `RegistryListState.refreshChoices` engole a falha em silêncio nas abas de UHs (nos Planos, o I2 trocou isso por avisos).
- Decisões para o usuário (já tomadas pela opção recomendada e revisáveis):
  - **A "Gestão" passa a abrir também com `rates.prices.manage`.** Temporadas e derivação exigem essa permissão no contrato. Dentro dela, "Tarifas" aparece com `rates.plans.read`; temporadas e derivação escrevem com `rates.prices.manage`, e planos com `rates.plans.manage`. Quem só deriva abre o plano só leitura.
    - A favor: segue o padrão da E06 e da E01 (permissão de gestão abre a Gestão; leitura não abre).
    - Contra: um papel só de preços passa a ver a Gestão.
    - Para reverter: tirar `rates.prices.manage` de `Area.MANAGEMENT` e ajustar `AreasTest`.
  - **Plano com canal ou regime fora do contrato fixado não é editado pelo app.** O request fecha esses enums, e reenviar sem o valor o apagaria (ADR 0016). O formulário mostra "Outro (<valor>)", trava o campo e recusa salvar com "Este plano tem um valor que esta versão do app não conhece; atualize o app para editá-lo.".
    - Contra: o gerente não edita esse plano até atualizar o app (só acontece se o servidor ganhar um canal ou regime novo antes de uma rodada do M0).
  - **Sem inspeção ao vivo nesta etapa.** O `zeny-front` estava de pé só na rede do Docker (sem a 8088 publicada; `curl` em `127.0.0.1:8088` deu `000`), e recriá-lo mexeria no ambiente de outra sessão. Os critérios ficam provados por teste; a confirmação contra o servidor fica com o usuário, na seção 4 do `roteiro-inauguracao.md` (temporadas e planos em "Gestão → Tarifas").
- Notas para a próxima etapa:
  - A E03 (preços, restrições, pacotes e políticas) acrescenta abas à seção "Tarifas" (`RatesSection.kt`) e reaproveita a `RateRegistryFacade` (já lê políticas de cancelamento, de garantia e pacotes). Num hotel sem políticas cadastradas, o plano não pode ser criado: o formulário diz qual política falta, e a E03 (ou a carga da E17) as cria.
  - O plano reenvia no `PUT` o `packageIds` lido (pacotes não são editáveis na E02); a E03 passa a editá-los.
  - `DerivationNumbers` (`RatePlanDerivationState.kt`) é o parser pt-BR de decimal com sinal (o `MoneyInput` do `design` fixa escala 2 e não aceita negativo); a grade de preços da E03 pode reaproveitá-lo ou o `MoneyInput`.
  - `RegistryListState` recebe agora `managePermission`, ganchos `onAdopted`/`onFormClosed`, `adoptExternal` e `offerReloadFor` (versão vinda de releitura deixa o formulário em "Recarregar").
  - A linha "Temporadas e planos" do `roteiro-inauguracao.md` aponta "Gestão → Tarifas (temporadas e planos; a derivação na aba Planos)".
  - Pré-voo deste lote: aditivo (código 11), pin `c942a356df5f` mantido.

---

## E03 — Preços, restrições, pacotes e políticas — #concluida

**Objetivo:** o gerente edita a grade de preços por plano, tipo e data, com atualização e remoção em massa, e as restrições, também em massa. Cadastra pacotes e as políticas de cancelamento e de garantia.

**Por que agora:** completa a área comercial.

**Dependências:** E02.

**Escopo:**

- **Preços:** `GET /api/v1/rate-plans/{id}/prices` e `POST /api/v1/rate-plans/{id}/prices/bulk-update` e `/prices/bulk-remove`.
- **Restrições:** `GET /api/v1/rate-plans/{id}/restrictions` e `POST /api/v1/rate-plans/{id}/restrictions/bulk-update`.
- **Pacotes e políticas:** `/api/v1/packages`, `/cancellation-policies` e `/guarantee-policies` (`GET`/`POST`/`PUT`, `deactivate`/`reactivate`).

**Fora de escopo:** distribuição para OTAs (servidor M8).

**Critérios de aceite:**

- [x] Atualizar em massa os preços de um período muda a cotação (M3) desse período.
- [x] A grade mostra os valores em BRL, e uma entrada inválida é recusada no campo.
- [x] Uma política de cancelamento criada pelo app aparece como opção ao criar um plano.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: pacotes, políticas de cancelamento e políticas de garantia são três cadastros de recursos distintos. Eles não dependem uns dos outros nem das grades de preços e de restrições.

Desde o pin `8c563cda0575` (M0 E04), estes campos são opcionais no contrato, com valor padrão no servidor: `PackageRequest.includedInRate` (DTO de criação e alteração), `RatePlanCreateRequest.packageIds`, `RatePriceUpdateRequest.weekdays`, `RatePriceRemovalRequest.weekdays`, os quatro campos de `RestrictionUpdateRequest` e `LimitRequest.unlimited`. A fachada os envia sempre explícitos ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). No PUT do pacote, o `includedInRate` omitido apagaria o valor gravado. Nas grades, "vazio = todos" precisa ser a escolha da tela, nunca a omissão.

Recorte de inauguração: priorize o fluxo que o hotel usa no cadastro inicial; o que for secundário (relatórios, histórico, exportação) pode virar resíduo registrado no handoff, sem bloquear a etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- A grade fica grande. Paginar por mês e tipo.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote 5 do M7, orquestrador, não interativo), com dívida e com os pacotes como resíduo.
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e03.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e03.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR contrariado, contrato público, migração, fronteira de módulo nem peça nova de runtime); a revisora conferiu a dispensa contra o diff e a manteve. `Riscos:` autorização, valor monetário, escrita destrutiva de dados e concorrência.
- Commits: `26d953f..4fa4f10` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (`RateCatalogFacade` no `core`, abas Cancelamento e Garantia, o formulário do plano relê as escolhas ao abrir): `038f24e` e `564a5bc`.
  - Fatia 2 (`RatePricingFacade`, aba Preços com a grade do mês por tipo de UH em BRL, gravar e retirar em massa com aprovação, `RateSelectionState`): `f6a41e2` e `7cf0bc6`.
  - Fatia 3 (restrições em massa com "manter", "definir" e "retirar", aba Restrições, `rates.restrictions.manage` abre a Gestão, roteiro de inauguração): `8c682f4`, `934598c` e `5aedc3a`.
  - Correção do gate (`HasPlatformType` no `:app:detektMain`): `fa0a277`. Testador de etapa: `ebe562d`. Correção da revisão final: `4fa4f10`. Plano e tag: `26d953f`.
- Revisão final (`revisor-seguranca`, opus, `26d953f..fa0a277`): **bloqueada**, com 1 Crítico, 1 Importante e 6 Menores.
  - C1: a gravação de preços mandava `children[].amount = null` nas faixas vazias, e o servidor recusa (`amount` é obrigatório; "a faixa omitida fica sem preço de criança"). Todo "Gravar preços" sem preço de criança falharia contra o servidor real. Corrigido em `4fa4f10`: só as faixas com valor vão no `children` (`[]` se nenhuma), com o aviso das vazias e a recusa local sem as faixas lidas (`RatePricingFacadeTest.emptyChildBandsAreOmittedSoAServerThatRefusesNullAmountAccepts`, com um `MockEngine` que recusa o nulo como o servidor).
  - I1: sem `rooms.registry.read`, o `403` dos tipos de UH derrubava a leitura dos planos em Preços e Restrições. Corrigido: planos e temporadas são lidos à parte, e os tipos só com a permissão, senão o aviso `NO_ROOM_TYPES_PERMISSION`.
  - M1 (caminhos `prices.*` e `set.*` dos `errors[]` marcam o campo), M2 (faixas carregando desligam "Gravar"), M3 (`tabs.indexOf(tab)`), M4 (plano sem tipos com mensagem própria), M5 (`ensureActive` no lugar de `runCatching`) e M6 (`ExplicitDefaultFieldsTest` com os campos novos) corrigidos.
  - Re-revisão escopada (opus, `fa0a277..4fa4f10`, com os testes do testador): **aprovada com ressalvas**, 0 Críticos, 0 Importantes, todos os achados tratados (M4 parcial), 1 Menor novo (na Dívida).
  - Integridade (`check_test_integrity.py --base 26d953f`, HEAD `4fa4f10`): exit 0, "OK: nenhum apontamento". As mudanças em testes do desenvolvedor (`PriceBulkStateTest`, `RatePricingFacadeTest`, `ManagementAreaTest`, `RateRegistryFixtures.kt`, `ExplicitDefaultFieldsTest`, `tests/test_roteiro_inauguracao.sh`) foram julgadas justificadas. Os dois commits da fatia 1 saíram sem trailer `Soul:` e foram reescritos com o mesmo conteúdo.
  - Scanner: `osv-scanner` 2.7.1 (`scan --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Testador de etapa (`ebe562d`, `RatePricingAtaqueTest` e `RatePricingFacadeAtaqueTest`): 15 ataques, 14 verdes e 1 vermelho, corrigido no código.
  - Defeito: `RatePricingFacade.updatePrices` aceitava 3 casas no `core` (a tela já recusava). Corrigido em `4fa4f10`: recusa acima de 2 casas e envia sempre 2.
  - Verdes: U+2212, negativo, `1,234.50`, `1e3`, NaN e estouro recusados; 0,00 e 1.000.000,00 aceitos; 366 dias aceitos e 367 recusados sem rede, em preços e restrições; multa com 4 casas aceita e 5 recusada; duplo confirmar a retirada manda uma requisição; "definir" e "retirar" do mesmo campo recusados; `403` tipado.
  - Não atacado: visibilidade por permissão na UI, `412` das políticas, mês inicial com relógio e as telas Compose.
- Critérios verificados. Gate em `4fa4f10`: `./gradlew build` com BUILD SUCCESSFUL em 12m52s, e `bash tests/run.sh` com 80 arquivos e 0 falhas (1 com casos pulados, o `test_gen_env_ataque.sh`, por falta de busybox, como antes). Sem inspeção ao vivo.
  - [x] Preços em massa mudam a cotação: `RatePricingFacadeTest.bulkUpdateSendsTheSelectionAndValuesExactly` (tipos, período ou temporada, `weekdays` e valores exatos vão ao servidor, que calcula a cotação) e `PriceGridStateTest.afterBulkUpdateTheMonthIsReadAgainFromTheServer`; a cotação (M3) mostra o total que o servidor devolve (`QuoteStateTest`, sem mudança).
  - [x] BRL e entrada inválida recusada no campo: `PriceGridStateTest.gridShowsBrlValuesAndMarksUnpricedAndObsoleteBands` e `PriceBulkStateTest.invalidMoneyIsRefusedInTheFieldWithoutNetwork`, mais os ataques de valor digitado.
  - [x] Política criada aparece no plano: `RateCatalogStateTest.cancellationPolicyCreatedHereIsOfferedWhenCreatingAPlan`.
  - [x] Build, teste e lint oficiais verdes (o gate acima).
- Resíduo: **pacotes** (`/api/v1/packages` e a escolha de `packageIds` no plano) ficaram fora. O pacote exige um código de lançamento de consumo (`transactionCodeId`, `CHARGE`), cujo cadastro é da E07, e o plano funciona sem pacote (o regime cobre o café). O plano continua reenviando o `packageIds` lido (ADR 0016).
- Dívida:
  - Menor da re-revisão: com `rooms.registry.read`, uma falha na leitura dos tipos é engolida e a grade diz "Este plano não tem tipos de UH para mostrar"; o certo é `RateRegistryText.ROOM_TYPES_FAILED`, como em `RatePlansState`.
  - `canSend` também bloqueia "Retirar" enquanto as faixas de criança carregam (inofensivo).
  - Testes do testador: `spacesAroundOrInsideTheMoneyNeverChangeTheAmount` só afirma algo quando o valor é enviado; `amountIsAlwaysSentInPlainNotationWithTwoDecimals` aceita "1000" além de "1000.00".
  - O mês inicial das grades de Preços e Restrições vem de `LocalDate.now()` (relógio injetável), não da data operacional do hotel; um período no passado volta `422 *_PERIOD_IN_PAST` com a mensagem do catálogo.
  - A aba Restrições não lê só a restrição geral (sem `roomTypeId`), embora o contrato permita; sem tipos de UH, grava "Geral do plano" mas não a mostra.
  - As telas `PriceBulkDialog`, `RestrictionGridScreen` e `RestrictionBulkDialog` só têm teste de estado, sem teste de UI.
  - As dívidas da E02 continuam.
- Decisões para o usuário (já tomadas pela opção recomendada e revisáveis):
  - **Pacotes ficam para depois da E07 (ou para a carga da E17).**
    - A favor: o pacote depende de código de lançamento (E07, pendente no recorte), e o plano funciona sem pacote; a etapa coube em 3 fatias dentro do limite de tamanho.
    - Contra: um pacote como o de Réveillon não se cadastra pelo app antes da inauguração.
    - Para reverter: uma fatia nova com a aba Pacotes na `RateCatalogFacade` e o `packageIds` no formulário do plano, depois da E07.
  - **`rates.restrictions.manage` passa a abrir a "Gestão"**, como `rates.prices.manage` na E02. Contra: um papel só de restrições vê a Gestão. Para reverter: tirar a permissão de `Area.MANAGEMENT` e ajustar `AreasTest`.
  - **Faixa de criança vazia é omitida na gravação**, em vez de ir com valor nulo (o Review Focus 1 do plano cedeu ao contrato). O efeito "sem preço de criança" se mantém, e o diálogo avisa antes de enviar. Sem conseguir ler as faixas do hotel (`hotel.settings.read`), gravar preços é recusado localmente, porque regravar a data troca as faixas dela.
  - **Sem `rooms.registry.read`, as abas Preços e Restrições mostram o motivo, mas não leem nem gravam por tipo de UH.** A alternativa seria mostrar os tipos pelo id, sem nome (decisão de produto).
  - **Sem inspeção ao vivo nesta etapa.** O `zeny-front` estava de pé só na rede do Docker (`curl` em `127.0.0.1:8088` deu `000`), e recriá-lo mexeria no ambiente de outra sessão. A confirmação fica com o usuário, na seção 4 do `roteiro-inauguracao.md`, com uma gravação de preço **sem** preço de criança (o caso do C1).
- Notas para a próxima etapa:
  - `RateSelectionState`/`RateSelectionInput` (`RateSelection.kt`, `RatePricingFacade.kt`) é o modelo de seleção em massa (tipos × período ou temporada × dias da semana, com "Todos os dias" e "Geral do plano" explícitos), reaproveitável nos bloqueios (E04).
  - Os textos novos ficaram em `RestrictionText.kt` e em funções de topo em `RatePricingSource.kt`, porque `RateRegistryText` está no limite de funções do detekt.
  - `RegistryListState.startCreate()` e `edit()` agora são `open`.
  - A verificação rápida não roda o `detektMain` (detekt com tipos), e o gate pegou um `HasPlatformType` que ela deixou passar. Vale incluir `:app:detektMain` na verificação das fatias.
  - A linha "Preços e políticas" do `roteiro-inauguracao.md` aponta "Gestão → Tarifas (Cancelamento, Garantia, Preços e Restrições)".
  - Pré-voo deste lote: aditivo (código 11), pin `c942a356df5f` mantido.

---

## E04 — Grupos, bloqueios e inventário — #concluida

**Objetivo:** o gerente cria bloqueios de UHs para grupos e acompanha o pick-up. Ele importa ou edita a rooming list, ajusta o limite de overbooking por tipo e pede a recontagem do inventário.

**Por que agora:** completa a gestão de reservas que ficou de fora no M3.

**Dependências:** E01.

**Escopo:**

- **Bloqueios:** `GET`/`POST`/`PUT /api/v1/room-blocks` e `POST /api/v1/room-blocks/{id}/pick-up` e `/rooming-list`.
- **Inventário:** `POST /api/v1/room-type-inventory/overbooking-limit` e `/recount`.

**Fora de escopo:** eventos (servidor M10).

**Critérios de aceite:**

- [x] Um bloqueio criado pelo app reduz a disponibilidade, e o pick-up de uma reserva aparece no bloqueio.
- [x] Mudar o limite de overbooking exige a permissão e reflete no inventário.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: os bloqueios (`/api/v1/room-blocks`) e o inventário (`/api/v1/room-type-inventory/overbooking-limit` e `/recount`) usam operações distintas e não dependem um do outro.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote do M7, orquestrador, não interativo). Fecha o recorte de inauguração do M7.
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e04.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e04.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR criado ou contrariado, contrato público, migração, fronteira de módulo nem peça nova de runtime); a revisora conferiu a dispensa contra o diff e a manteve. `Riscos:` concorrência (e dado pessoal, acrescentado pela revisão final, I3).
- Commits: `7906aaa..eed65ae` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (seção "Grupos" da Gestão, aba "Inventário": consulta por tipo e período, limite de overbooking, recontagem; `RoomInventoryFacade`): `31a9779`.
  - Fatia 2 (aba "Bloqueios": lista por cursor, detalhe por tipo e noite, criar com `Idempotency-Key` e alterar com `If-Match`; `RoomBlocksFacade`; linha no roteiro de inauguração): `e1dcf43` e `68fb96a`.
  - Fatia 3 (pick-up e rooming list no detalhe do bloqueio): `dd0b5a5` e `1ee3e41`.
  - Testador de etapa: `f8184b3`, `9bcbe20` e `eed65ae`. Correção da revisão final: `1753b02` e `b525fa9`. Plano e tag: `7906aaa`.
- Revisão final (`revisor-seguranca`, opus, `8da76a0..1ee3e41`): **bloqueada**, com 1 Crítico, 3 Importantes e 8 Menores.
  - C1: depois de um resultado desconhecido, editar o formulário gerava `Idempotency-Key` nova e podia duplicar o bloqueio, o pick-up ou a rooming list. Corrigido em `1753b02` com o padrão `unconfirmed`/`closeOnly` do `NewReservationState` (entradas travadas, nova tentativa com a mesma chave; 5xx guardado só fecha); os testes que fixavam o comportamento antigo foram invertidos.
  - I1: a recontagem omitia `from`/`to`, que têm padrão no servidor (ADR 0014). Agora a tela exige as duas datas, pré-preenchidas com a data operacional e +30 dias.
  - I2: os tipos de UH eram lidos uma vez e a falha era engolida. Agora são relidos ao abrir o detalhe e o pick-up, com aviso claro e o rótulo "Tipo de UH não carregado"; a alteração não exige os planos.
  - I3: dado pessoal fora do `Riscos:`. O testador provou que o `toString()` de `BlockReservationInput`, `BlockPickUpInput` e `RoomingListInput` mostrava `specialRequests` e `childAges`; corrigido em `b525fa9`.
  - M2, M3, M5, M6 (trava de "Remover reserva" com a busca aberta), M7 e M8 corrigidos em `1753b02`.
  - Re-revisão escopada (opus, `1ee3e41..eed65ae`, com os ataques do testador): **todos os achados tratados**, sem Crítico nem Importante novo; Menores novos na Dívida.
  - Integridade (`check_test_integrity.py --base 8da76a0`, HEAD `eed65ae`): exit 1, um apontamento, `DEV_TESTE_DO_TESTADOR` em `b525fa9` (`RoomBlocksPrivacyAtaqueTest.kt`): o desenvolvedor tirou só as duas `@Ignore("DEFEITO…")` e o import junto com a correção de produção; a revisora o julgou justificado.
  - Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Testador de etapa (sonnet): 16 ataques de concorrência (`RoomBlocksFacadeAtaqueTest`, `GroupsConcurrencyAtaqueTest`: `ETag` nunca reusado depois de reler, duplo clique, chave por intenção, `Idempotent-Replayed`, `IDEMPOTENCY_KEY_IN_USE`) e os de dado pessoal (`GroupsPrivacyAtaqueTest`, `RoomBlocksPrivacyAtaqueTest`). Um defeito de produção (I3), corrigido. Não atacado: o Compose das telas.
- Gate: em `1ee3e41` verde; em `b525fa9` vermelho só em `:core:detektTest` (propriedade sem uso num teste do testador, corrigida em `eed65ae`); em `eed65ae` `./gradlew build` BUILD SUCCESSFUL e `bash tests/run.sh` com 84 arquivos e 0 falhas (1 com casos pulados, o `test_gen_env_ataque.sh`, por falta de busybox, como antes).
- Critérios verificados:
  - [x] Bloqueio reduz a disponibilidade e o pick-up aparece no bloqueio: `RoomBlockFormStateTest.createdBlockRereadsTheListAndTheInventory` (depois do `201`, a lista e a grade do Inventário são relidas do servidor, que conta o `blocked`) e `BlockPickUpStateTest.successShowsTheBookingCodeAndRereadsTheBlock` (o detalhe relido mostra `pickedUp` e `totalPickedUp`). Sem inspeção ao vivo.
  - [x] Limite de overbooking exige a permissão e reflete no inventário: `InventoryStateTest.withoutManageOnlyReads` e `limitChangeRereadsTheShownInventory`, e `ManagementAreaGroupsTest`/`AreasTest` (seção e área por permissão). Sem inspeção ao vivo.
  - [x] Build, teste e lint oficiais verdes (o gate acima).
- Decisões para o usuário (já tomadas pela opção recomendada, revisáveis):
  - A inspeção manual contra o `zeny-front` não foi feita: a sessão não tinha os segredos do seed. Recomendado: conferir no roteiro de inauguração (linha "Bloqueios de grupo e overbooking") criar um bloqueio, ver o `blocked` no Inventário, fazer um pick-up e mudar o limite.
  - A rooming list é editada no app (até 30 linhas), sem importar arquivo: importar traria parsing de entrada externa. Recomendado: manter; importação de planilha entra numa etapa própria se o hotel pedir.
  - Cada reserva do pick-up e da rooming list leva no máximo um hóspede (o principal) escolhido entre os perfis; sem escolha, o titular é o principal. Acompanhantes pelo detalhe da reserva (M3).
  - A seção "Grupos" fica na Gestão (não na área Reservas), e a área Gestão passa a abrir também com `reservations.blocks.manage`, `reservations.blocks.pickup` e `reservations.inventory.manage`.
  - A recontagem exige as duas datas (padrão: a data operacional e +30 dias), por causa do ADR 0014; recontar o horizonte inteiro pede digitar o fim.
  - A origem do pick-up oferece as 5 origens da nova reserva (sem `WEBSITE` e `OTA`, canais de integração).
- Dívida:
  - M1: o titular aparece só como "Hóspede" ou "Empresa" na lista e no detalhe (o contrato devolve só o id).
  - M4: as colunas das grades do Inventário e do detalhe não têm largura fixa e não alinham.
  - M6: os diálogos de bloqueio e de pick-up não têm teste Compose.
  - Da re-revisão: o pick-up aberto enquanto os tipos são lidos usa o detalhe capturado (trocar de detalhe nesse meio abre sobre o anterior); `e.asApiError()` descartado em `RoomBlocksState.ensureRoomTypes`; KDoc do `InventoryState` desatualizado e a recontagem herda o teto de 366 dias da consulta (o servidor aceita até 730); `roomingListUnknownRetryReusesTheKeyAndAddedRowStartsANewOne` tem nome que promete mais do que testa; os asserts de `PickUpRow`/`UnitLine` em `GroupsPrivacyAtaqueTest` passam trivialmente.
- Notas para a próxima etapa:
  - Com a E04, o recorte de inauguração do M7 está concluído. A tag `inauguracao-2026-12-03` **não** foi criada: a segunda leva do M6 (E13, E14 e E12) segue `#pendente`, e quem fechar a última etapa pendente desse conjunto cria a tag no merge dela.
  - Pela ordem "Depois do recorte, antes de 03/12", a próxima etapa do M7 é a E10 (FNRH e trilha de auditoria), que depende só da E05, concluída.
  - `GroupsSource` e `RoomBlocksFacade` têm `@Suppress("TooManyFunctions")`; quem acrescentar operação de bloqueio (a liberação, quando chegar ao pin) deve reavaliar a divisão.

---

## E05 — Usuários, roles e sessões — #concluida

**Objetivo:** o administrador gerencia o acesso:

- cria e edita usuários e atribui roles;
- redefine a senha e o PIN;
- desativa e reativa usuários e vê e revoga as sessões deles;
- cria, edita, duplica, desativa e reativa roles num editor de permissões com escopo e limites.

Todo usuário vê e revoga as próprias sessões.

**Por que agora:** é a última peça de configuração. Até aqui o acesso vinha do seed.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:**

- **Usuários:** `/api/v1/users` (`GET`/`POST`/`PUT`, `roles`, `reset-password`, `reset-pin`, `deactivate`/`reactivate`, `sessions` e `revoke`).
- **Roles:** `/api/v1/roles` (`GET`/`POST`/`PUT`, `duplicate`, `deactivate`/`reactivate`).
- **Catálogo e sessões próprias:** `GET /api/v1/permissions`, `GET /api/v1/auth/sessions` e `POST /api/v1/auth/sessions/{id}/revoke`.

**Fora de escopo:** qualquer regra de delegação no cliente (o servidor decide).

**Critérios de aceite:**

- [ ] Criar uma role pelo app, atribuí-la a um usuário novo e fazer login com ele mostra o menu correspondente.
- [ ] Um Gerente tentando conceder uma permissão que não tem recebe a recusa do servidor em pt-BR.
- [ ] Desativar o último administrador mostra a recusa do servidor em pt-BR.
- [ ] Revogar a sessão de um usuário logado em outra janela leva essa janela ao login no próximo refresh.
- [ ] Senha e PIN digitados não aparecem em log nem em preferências (teste).

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front` com duas sessões.

**Revisão humana:** sim. É autorização: um erro no editor de roles se propaga para todo o acesso do hotel.

**Notas para o plano:**

- Delegação, escopos e limites estão na ARCHITECTURE §8.2 do servidor e na nota `ZenyHotelManager - Segurança, autenticação e autorização`.
- Partes independentes, para as ondas do plano: as sessões próprias (`/api/v1/auth/sessions`) não dependem dos cadastros de usuários e de roles. O editor de roles não depende do cadastro de usuários, que só lê a lista de roles para atribuir.
- Desde o pin `8c563cda0575` (M0 E04), o catálogo de permissões traz as dez do `housekeeping` (ADR 0015). `housekeeping.tasks.execute` e `housekeeping.occurrences.report` aceitam `OWN` (a dona é a camareira atribuída ou quem registrou). Aviso do servidor (M6 E06 dele): ao conceder `housekeeping.damages.manage`, o editor avisa que ela lança danos na conta do hóspede sem precisar de `billing.postings.create`.
- Um usuário com `housekeeping.tasks.execute` só em `OWN` não vê as tarefas no desktop ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md)). O editor não esconde a combinação, mas a descrição do escopo `OWN` dessa permissão diz que ela vale no app da camareira.
- Recorte de inauguração: priorize o fluxo que o hotel usa no cadastro inicial; o que for secundário (relatórios, histórico, exportação) pode virar resíduo registrado no handoff, sem bloquear a etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O catálogo não basta para rótulos amigáveis (H1). Manter um mapa de rótulos em pt-BR no front, conferido a cada rodada do M0.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28. **Revisão humana pendente:** a inspeção manual contra o `zeny-front` com duas sessões (abaixo) fica com o usuário, e o lote parou para ela.
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e05.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e05.md). A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `a888317..9979c1f` na `roadmap/m7-gestao-cadastros`.
  - Task 1, a `AccessFacade` no `core` e "Minhas sessões" na casca: `dba5ba6..39c07c1`.
  - Task 2, "Perfis de acesso" e o editor de concessões (fatia crítica, opus): `39c07c1..32cbb30`.
  - Task 3, "Usuários", senha, PIN, sessões do usuário e o roteiro: `32cbb30..7f123b4`.
  - Correção do gate (`detektMain`): `a912f54`.
  - Testador de etapa: `8fbc41c`, `34d620b` e `9979c1f`.
  - Rodada de correção: `4f7c9c8`.
- Revisão final (`revisor-seguranca`, opus, `a888317..a912f54`): **aprovado com ressalvas, 0 Críticos**, 2 Importantes e 3 Menores. O testador de etapa (opus/high) escreveu 25 testes, dos quais 2 ficaram vermelhos de propósito, pelo mesmo defeito: a aprovação cancelada deixava senha e PIN nos campos. Uma rodada de correção tratou tudo:
  - I1: uma concessão lida sem uma chave de limite declarada ganhava `max "0"` no `PUT`. O servidor compara as concessões por igualdade estrutural, então passava a vê-la como "mudada" e recusava com `403 GRANT_EXCEEDS_OWN_PERMISSIONS` o gerente que só renomeava o perfil. Agora a concessão não editada vai exatamente como foi lida, e a chave ausente só entra, em "0", quando o usuário edita escopo ou limite. O teste do testador que fixava o comportamento antigo foi corrigido por ele.
  - I2: o teste de segredos em log e preferências passou a usar a conexão real (`CoreConnection` e `ZenyCore` contra um servidor HTTP local), com `PreferencesSettings` sobre um nó temporário.
  - O defeito do testador (a aprovação cancelada agora esvazia senha e PIN) e os Menores M3 (`SecretInput` mascarado), M4 (ordem das sessões e diálogo sem fechar durante o envio) e M5 (documentado no `draftOf`).
  - Sem Crítico, não houve re-revisão: o orquestrador conferiu no diff da correção cada Importante.
- Critérios verificados:
  - Perfil criado, atribuído e menu do login novo: `RoleEditorStateTest`, `UserFormStateTest` (criar com perfis) e `ShellStateTest.menuFollowsTheSessionPermissions` (o menu vem do `me()`, ADR 0013). A prova ao vivo fica na inspeção manual.
  - Gerente concedendo o que não tem: a permissão fora das efetivas não pode ser marcada (`permissionOutsideOwnIsNotGrantable`). O `403 GRANT_EXCEEDS_OWN_PERMISSIONS` aparece em pt-BR e o formulário fica (`grantExceedingOwnShowsTheRefusal`, `roleExceedingOwnShowsTheRefusal`).
  - Último administrador: `409 LAST_ADMINISTRATOR` aparece em pt-BR e o usuário continua ativo (`deactivatingTheLastAdministratorShowsTheRefusal`).
  - Sessão revogada leva ao login no próximo refresh: `RevokedSessionChainAtaqueTest` (testador) prova a cadeia inteira no `core`. O refresh `401 REFRESH_TOKEN_INVALID` leva a `SessionState.Ended`, e depois disso nenhum token é enviado. `AppControllerTest.endedSessionReturnsToLoginWithNotice` cobre a volta ao login.
  - Senha e PIN fora de log e de preferências: `UsersStateTest.secretsNeverReachLogsOrPreferences`, pela conexão real e com `java.util.prefs` real, e `UserFormStateAtaqueTest` (testador).
  - Gate: verde no HEAD do fechamento. O resultado vai na mensagem do merge na `main`. Integridade `--base a888317`: exit 0, nenhum apontamento. Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
  - Inspeção manual com duas sessões (validação obrigatória): **pendente, com o usuário**. O `zeny-front` estava de pé, mas é compartilhado com outras sessões, e a etapa pede inspeção humana. Roteiro sugerido:
    1. entrar como administrador numa janela e criar um perfil;
    2. criar um usuário com esse perfil, entrar com ele na outra janela e conferir o menu;
    3. como gerente, tentar conceder uma permissão que ele não tem;
    4. tentar desativar o último administrador;
    5. revogar a sessão da outra janela e conferir que ela vai ao login no próximo refresh, em até 15 min ou ao vencer o access.

    Cada janela usa um usuário diferente: o servidor mantém uma sessão por usuário e dispositivo.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - A sessão corrente não tem "Revogar" em "Minhas sessões"; para encerrá-la, "Sair".
  - Uma concessão nova nasce com `max "0"` em cada chave de limite declarada (o teto que o servidor dá à chave omitida), explícito (ADR 0014). Na concessão lida, a chave ausente só é enviada quando a concessão é editada.
  - A aprovação cancelada esvazia senha e PIN digitados, e o resto do formulário fica.
  - Os rótulos em pt-BR dos 19 módulos do catálogo ficam no front (`RolesText.kt`, H1). Por exemplo, `iam` aparece como "Usuários e acesso". Vale uma conferência de texto.
  - As sessões de um usuário abrem num diálogo, pelo botão "Sessões" na linha da lista, e não numa aba.
  - O perfil do sistema (Administrador) pode ser duplicado; o servidor decide.
- Notas para a próxima etapa:
  - A E07 acrescenta a sua seção em `ManagementArea.kt`, como fizeram "Perfis de acesso" e "Usuários".
  - A carga inicial (E17) aceita concessões que omitem chaves de limite. O editor agora as reenvia como lidas, mas vale a carga passar a exigir todas as chaves declaradas (ADR 0014).
  - A verificação da tarefa do `app` precisa de `:app:detektMain :app:detektTest`: o `:app:detekt` não faz a análise com tipos, e o gate caiu nisso uma vez nesta etapa.
  - Sem ataque do testador: as telas Compose, o PIN do aprovador no diálogo do M1 e o critério 1 ao vivo.

---

## E06 — Dados e parâmetros do hotel — #concluida

**Objetivo:** o administrador edita os dados do hotel, com o logotipo enviado como arquivo, os parâmetros operacionais, as políticas (horários de check-in e check-out, early e late) e as taxas. O topo do app mostra o logotipo.

**Por que agora:** deixa a demo com a identidade do hotel e fecha a configuração geral.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:**

- **Dados do hotel:** `GET`/`PUT /api/v1/hotel`.
- **Parâmetros, políticas e taxas:** `GET`/`PUT /api/v1/hotel/operational-settings`, `/hotel/policies` e `/hotel/tax-settings`.
- **Logotipo:** `POST /api/v1/files` e `GET /api/v1/files/{id}/download-url`.

**Fora de escopo:** avanço da data operacional, que é do servidor no M6 dele.

**Critérios de aceite:**

- [x] Trocar o logotipo pelo app faz ele aparecer no topo depois de recarregar.
- [x] Mudar o horário de check-in muda a cotação de early (M2) conforme a política nova.
- [x] A edição concorrente trata o `412`.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: os dados do hotel (com o logotipo), os parâmetros operacionais, as políticas e as taxas são quatro recursos distintos (`/hotel`, `/hotel/operational-settings`, `/hotel/policies` e `/hotel/tax-settings`) e não dependem uns dos outros.

Recorte de inauguração: priorize o fluxo que o hotel usa no cadastro inicial; o que for secundário (relatórios, histórico, exportação) pode virar resíduo registrado no handoff, sem bloquear a etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote 2 do M7, orquestrador).
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e06.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e06.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR contrariado, contrato público, migração, fronteira de módulo nem peça nova de runtime); a revisora conferiu a dispensa contra o diff e a manteve.
- Commits: `6423bf7..3fdb468` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (fachada, área "Gestão", aba Dados e logotipo no topo): `02bb499`, `c6bbea1` e `df11a6f`, mais o ajuste do testador em 4 ataques da casca que fixavam a "Gestão (em breve)": `d756ead`.
  - Fatia 2 (Políticas): `b11a614`.
  - Fatia 3 (Parâmetros, Taxas e roteiro de inauguração): `8e1277b`, `9a8a1b3`, `9dc0565` e `7c6e30c`.
  - Correção do gate vermelho no fim da construção (`detektMain` com 5 `LongParameterList` e o roteiro do M1 com "Gestão (em breve)"): `38e6a6f`.
  - Testador de etapa: `9deb003`. Correção da revisão final: `3fdb468`. Documentos do orquestrador: `6423bf7`, `4d261e0`, `1600c20` e `82a6c9b`.
- Revisão final (`revisor-seguranca`, opus, `6423bf7..38e6a6f`): **aprovada com ressalvas**, com 0 Críticos, 4 Importantes e 5 Menores.
  - Corrigidos na rodada única (`3fdb468`, conferidos no diff pelo orquestrador; sem Crítico, sem re-revisão):
    - I1: a recusa `CHILD_AGES_INVALID` perdia o campo e a mensagem do servidor; agora marca `childMaxAge`, `childAgeBands[i]` e `childAgeBands[i].label`;
    - I2: o logotipo era decodificado na thread de UI; agora num contexto de decodificação;
    - M1: o nome do hotel no topo esperava o download do logotipo;
    - M2: faltava o caso da imagem acima do teto no teste do topo;
    - M5: um `@Suppress("LongParameterList")` desnecessário.
  - I3 (a `ManagementArea` sem teste) e I4 (`Riscos:` sem autorização e concorrência) foram ao testador de etapa: `ManagementAreaAtaqueTest` e os ataques de 412 de `HotelValoresAtaqueTest`. O plano ganhou os dois riscos em `82a6c9b`.
  - Integridade (`check_test_integrity.py --base 6423bf7`, HEAD `3fdb468`): exit 1, com 6 `ASSERCAO_REMOVIDA` e 1 `SEM_SOUL`, todos julgados justificados pela revisora. As 6 asserções removidas são da "Gestão (em breve)", trocadas por asserções da Gestão implementada. O `SEM_SOUL` é o commit do plano (`4d261e0`), com o trailer separado do `Co-Authored-By` por uma linha em branco.
  - `@Suppress` acrescentados e aceitos pela revisora: `LongParameterList` nos 5 campos Compose da Gestão (precedente em `AppRoot.kt`) e `InjectDispatcher` em 2 testes.
  - Scanner: `osv-scanner` 2.7.1 sobre os 6 `gradle.lockfile` (1429 pacotes), com "No issues found". Nenhuma dependência mudou. O comando precisa de `--no-ignore`, porque o `.gitignore` do checkout principal ignora `.claude/` e esconde os lockfiles do worktree.
- Testador de etapa (`9deb003`): 26 ataques, todos verdes, sem defeito de produção.
  - `LogoPickAtaqueTest`: a extensão sai do conteúdo, não do nome; 2 MB exatos passam e 2 MB + 1 é recusado; link, pasta e vazio são recusados.
  - `ImageDecodeAtaqueTest`: lixo, HTML de 404, PDF e dimensões gigantes viram `null`, sem exceção.
  - `HotelValoresAtaqueTest`: percentual em pontos (`10.0000` = 10%), dinheiro sem `Double`, `HH:mm` estrito, `412` sem reenvio e o `ETag` velho nunca reusado depois de "Recarregar".
  - `ManagementAreaAtaqueTest`: só `iam.users.manage` mostra o aviso sem abas; `manage` sem `read` não abre a seção; `read` sem `manage` deixa as abas só leitura; sessão diferente deixa o quadro vazio; `onHotelChanged` dispara depois de salvar e não depois de um `412`.
  - Os nomes de campo de `errors[]` do early e do late foram conferidos no servidor (`HotelPolicy.kt`).
  - Não atacado: o download real do logotipo por HTTP (404 e 403), o multipart do envio, o endereço e o CNPJ da aba Dados, e a concorrência no próprio servidor.
- Critérios verificados. Gate em `3fdb468`: `./gradlew build` com BUILD SUCCESSFUL em 4m50s, e `bash tests/run.sh` com 80 arquivos e 0 falhas. Um arquivo teve casos pulados: o `test_gen_env_ataque.sh`, que já pulava antes, por falta de busybox.
  - [x] Logotipo no topo depois de recarregar: `HotelDataStateTest.chosenLogoIsUploadedThenSavedWithTheHotel` (escolha → `uploadLogo` → `logoFileId` no salvar) e `ShellStateTest.topBarShowsTheLogoAfterReload` (o topo relê ao salvar pela aba Dados e no `reload()`). Também `topBarShowsNoLogoWhenItCannotBeRead` e `hotelNameShowsWhileTheLogoDownloadIsStillSuspended`.
  - [x] Cotação de early com a política nova: `HotelPoliciesStateTest.checkInTimeChangeIsSentAsHourMinute` (o check-in novo vai em `HH:mm`, com o resto da política lida) e `CheckInStateTest.earlyQuoteIsReadOnEveryOpening` (o check-in do M2 pede a cotação ao servidor a cada abertura, sem cache). O cálculo é do servidor. A inspeção ao vivo contra o `zeny-front` não foi feita (ruling abaixo) e fica para o roteiro de inauguração.
  - [x] `412` na edição concorrente: `preconditionFailedOffersReload` nos 4 states (Dados, Políticas, Parâmetros e Taxas), mais os ataques de `HotelValoresAtaqueTest`.
  - [x] Build, teste e lint oficiais verdes (o gate acima).
- Dívida:
  - M3: desde que todas as áreas foram implementadas, nenhum teste exercita o bloqueio de `select` de uma área "(em breve)" no modo de desenvolvimento. O caso fica latente até a próxima área nova.
  - M4: o percentual recusa o ponto decimal (`10.5`) e o horário exige 2 dígitos (`9:30`). Não há risco de troca de escala, mas o uso fica mais áspero. O `HotelValoresAtaqueTest` fixa a recusa local de `10.5` e de `1.000,50`, que são ambíguos.
  - A inspeção manual contra o `zeny-front` não foi feita: o ambiente estava de pé, mas sem porta publicada no host.
- Decisões para o usuário (já tomadas pela opção recomendada e revisáveis):
  - **A leitura não abre a "Gestão".** A área continua só com as permissões de gestão (`iam.users.manage`, `iam.roles.manage`, `hotel.settings.manage` e `rates.plans.manage`), como fixava `AreasAtaqueTest.readPermissionsNeverOpenManagement`. Dentro dela, a seção "Hotel" aparece com `hotel.settings.read`, e a edição exige `hotel.settings.manage`. O plano previa acrescentar `hotel.settings.read` à área e foi corrigido na execução.
    - A favor: a Recepcionista e o Financeiro não veem a "Gestão", como antes.
    - Contra: quem só lê não consulta os dados do hotel pelo app. Ele vê só o nome e o logotipo no topo.
    - Para reverter: acrescentar `hotel.settings.read` a `Area.MANAGEMENT` e ajustar os ataques da casca.
  - **Sem inspeção ao vivo nesta etapa.** O `zeny-front` estava de pé só na rede do Docker (8080/tcp, 8088 fechada), e recriá-lo com a porta mexeria no estado de outra sessão. Os critérios ficam provados por teste, e a confirmação do servidor fica para a validação do usuário.
  - **O logotipo aceita PNG, JPEG e WEBP até 2 MB**, conferidos pelo conteúdo antes da rede. O download tem teto de 4 MB, e a imagem passa pelo teto de lado e de pixels do `decodeImage`.
- Notas para a próxima etapa:
  - A área "Gestão" (`app/.../management/ManagementArea.kt`) tem hoje só a seção "Hotel", com as abas Dados, Políticas, Parâmetros e Taxas. As próximas etapas do recorte (E01, E02, E03, E05 e E07) acrescentam as suas seções a ela.
  - Para reaproveitar:
    - `SaveFailure.kt` (o `412`, a recusa com campo e o só leitura);
    - `FieldInput.kt` (`HH:mm`, inteiro e valor em pt-BR, sem `Double`);
    - o padrão `HotelVersion<T>` com `ETag` da `HotelSettingsFacade`.
  - O percentual do contrato é em pontos (`12.5` = 12,5%), e não em fração.
  - Todas as áreas do enum estão em `IMPLEMENTED_AREAS`: a casca não mostra mais nenhuma "(em breve)".
  - A linha "Dados do hotel" do `roteiro-inauguracao.md` já aponta "Gestão → Hotel".

---

## E07 — Financeiro: caixas, códigos e roteamento — #concluida

**Objetivo:** o gerente cadastra pontos de caixa, códigos de lançamento e regras de roteamento (que lançamento vai para qual conta). Pode desativar e reativar cada um.

**Por que agora:** completa a configuração do financeiro usado no M4.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:** `/api/v1/cash-points`, `/transaction-codes` e `/routing-rules`, com `GET`/`POST`/`PUT` e `deactivate`/`reactivate`.

**Fora de escopo:** contas a receber (servidor M10).

**Critérios de aceite:**

- [ ] Um código de lançamento criado pelo app aparece como opção ao lançar numa conta (M4).
- [ ] Uma regra de roteamento criada pelo app manda as diárias para a conta da empresa pagadora numa reserva nova.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: pontos de caixa e códigos de lançamento são cadastros que não se referenciam no contrato (`CashPointResponse`, `TransactionCodeResponse`). As regras de roteamento escolhem códigos de lançamento (`transactionCodeIds`), só por leitura.

Desde o pin `8c563cda0575` (M0 E04), `CashPointRequest.blindClose` e `TransactionCodeCreateRequest.serviceChargeApplies` são opcionais no contrato, com valor padrão no servidor. O `CashPointRequest` serve à criação e à alteração, e no `PUT` o `blindClose` omitido voltaria ao fechamento cego. A fachada os envia sempre explícitos ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). Já o `TransactionCodeUpdateRequest.serviceChargeApplies` é obrigatório.

Recorte de inauguração: priorize o fluxo que o hotel usa no cadastro inicial; o que for secundário (relatórios, histórico, exportação) pode virar resíduo registrado no handoff, sem bloquear a etapa.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote 9 do M7, orquestrador, não interativo), com dívida. Inclui os pacotes que a E03 deixou (resíduo pago).
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e07.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e07.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR criado ou contrariado, contrato, migração, fronteira de módulo nem runtime novo); a revisora conferiu a dispensa contra o diff e a manteve. `Riscos:` concorrência.
- Commits: `5b44c6d..544fab6` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (`FinanceRegistryFacade` no `core`; "Gestão → Financeiro", abas Caixas e Códigos; `billing.cashpoints.manage` e `billing.codes.manage` abrem a Gestão): `e40666c` e `9673384`.
  - Fatia 2 (pacotes na `RateCatalogFacade`, aba "Pacotes" em Tarifas, escolha de `packageIds` no plano): `39917a9` e `a5219c8`.
  - Fatia 3 (`FolioRoutingFacade`: regras de roteamento e abertura da conta da empresa; diálogo "Roteamento" no painel da conta da reserva): `d2a74fa` e `04e100c`.
  - Testador de etapa: `7a8e46d`. Rodada de correção: `4cc352e` e `544fab6` (texto do roteiro). Plano e tag: `5b44c6d`.
- Revisão final (`revisor-seguranca`, opus, `5b44c6d..04e100c`): **aprovado com ressalvas, 0 Críticos**, 1 Importante e 7 Menores.
  - I1: o roteiro de inauguração mandava conferir a diária roteada depois do fechamento, numa reserva que já tinha saído, e o check-out da seção 10 seria recusado com a conta da empresa em aberto. Corrigido: a seção 10 explica que o check-out lança a diária da noite já roteada, que a recusa com o saldo devido da conta da empresa é a conferência e que é preciso receber também o saldo da conta da empresa (sem contas a receber até o M10). O orquestrador ajustou o texto da correção em `544fab6`: a diária nasce dentro da transação do check-out (contrato `checkOutReservation`, tudo ou nada), então não aparece na conta antes de concluir.
  - M1 a M5 e M7 corrigidos em `4cc352e`: só a empresa original vira "Tentar de novo" na abertura em resultado desconhecido; abrir a conta não troca o destino de uma regra em desconhecido; depois de aberta, "Conta C-… aberta para <empresa>." e a abertura desligada; falha ao ler as contas da reserva mostra o erro e "Tentar de novo"; `pricing`/`postingRhythm` desconhecidos do pacote mostram "Outro (valor)" e recusam salvar; KDoc das permissões de caixas. M6(b): testes de `403` no roteamento, e o `403` do desativar, que a releitura apagava, passou a aparecer.
  - Sem Crítico, não houve re-revisão: o orquestrador conferiu no diff da correção o Importante.
  - Integridade (`check_test_integrity.py --base 5b44c6d`, HEAD `544fab6`): exit 1, três `ASSERCAO_REMOVIDA` julgados justificados pela revisora (`packageLabels` virou a escolha `packageChoices`; duas linhas do roteiro trocadas pela tela real). Os dois commits da fatia 1 saíram sem trailer `Soul:` e foram reescritos com o mesmo conteúdo.
  - Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Testador de etapa (`7a8e46d`: `RoutingFormAtaqueTest`, `FinanceAtaqueTest`, `PackagesAtaqueTest`, `FinanceScreensAtaqueTest`): 39 ataques, 39 verdes, nenhum defeito. Cobriu `412` nos `PUT`, duplo clique e `Idempotency-Key` reusada no desconhecido (regra e conta), ADR 0014/0016 nos `PUT`, critério exclusivo, período, 50 códigos e a taxa de serviço. Não atacado: as telas de Caixas e de Roteamento (`RoutingDialog`), o wiring do `ServerConnection` e o servidor real.
- Critérios verificados (sem inspeção ao vivo):
  - [x] Código de lançamento criado pelo app aparece ao lançar numa conta: `PostingFormStateTest.codeCreatedInManagementIsOfferedWhenPosting` (o "Lançar" relê os códigos ativos a cada abertura).
  - [x] Regra de roteamento manda as diárias para a conta da empresa pagadora numa reserva nova: `FolioRoutingFacadeTest.createRuleSendsSourceTargetGroupAndStartExactly` (grupo `ROOM`, início, sem fim, origem e destino exatos, com `Idempotency-Key`), `FolioRoutingFacadeTest.openCompanyFolioSendsReservationOwnerAndPayer` e `RoutingStateTest.dailyRatesToTheCompanyFolioCreatesTheRuleWithRoomGroup`. O servidor aplica a regra no lançamento (nota do brain do `billing`). A prova ao vivo fica com o usuário, nas seções 6 e 10 do `roteiro-inauguracao.md`.
  - [x] Build, teste e lint oficiais verdes: gate em `544fab6` (linhas-chave na mensagem do merge na `main`).
  - Inspeção manual contra o `zeny-front` (validação obrigatória): **pendente, com o usuário**. O `zeny-front` respondia (`401` em `127.0.0.1:8088`), mas a sessão não interativa não tem as credenciais `ZENY_*`.
- Dívida:
  - Dois testes do testador em `RoutingFormAtaqueTest` fixam a semântica do estado (abrir outra conta depois do sucesso é uma intenção nova; no desconhecido, repete a empresa original). M2 e M3 ficaram travados só na tela (`canOpenFor`), não no método do estado.
  - Sem teste Compose da `PackagesScreen` inteira (a marca "(inativo)" do pacote no plano, o ritmo desligado em `PER_STAY`) e do `RoutingDialog`; o testador cobriu parte das telas de Pacotes e Códigos.
  - Na lista de regras, a regra por códigos mostra só a quantidade de códigos (os nomes exigiriam `billing.codes.read`).
  - O aviso `TOO_MANY_CODES` fica na mensagem até o próximo envio (observação do testador).
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - **O roteamento fica no painel da conta da reserva, não na "Gestão".** O contrato liga a regra a duas contas (`sourceFolioId`, `targetFolioId`); não é um cadastro do hotel. Contra: o gerente não vê todas as regras do hotel numa lista só. Para reverter: uma lista em "Contas e caixa" sobre `GET /routing-rules`.
  - **A conta da empresa é uma segunda conta da reserva** (`POST /folios` com dono `RESERVATION` e `payerCompanyId`), aberta no próprio diálogo de roteamento; a reserva nasce com uma conta só. A alternativa, uma conta de dono `COMPANY` (a conta corrente da empresa), não é encerrada no check-out da reserva e fica para quando houver contas a receber (M10). Contra: até o M10, a conta da empresa precisa ser quitada no check-out.
  - **`Riscos:` só concorrência**, com o testador em sonnet: o preço do pacote e a taxa de serviço usam os parsers já existentes, sem cálculo de valor no front. Contra: menos ataque no valor digitado do que um testador opus/high.
  - **"Incluso na diária" nasce desmarcado** na criação do pacote (o ADR 0014 só exige o valor explícito).
  - **`billing.codes.manage` sem `billing.codes.read` abre a "Gestão" sem seção**, como o plano pede.
  - **`endsOn` vai `null` explícito** na regra sem fim, em vez de omitido.
  - **Sem inspeção ao vivo nesta etapa** (sem credenciais na sessão não interativa); a confirmação fica no `roteiro-inauguracao.md`, seções 6 e 10.
- Notas para a próxima etapa:
  - A E04 (grupos e bloqueios) é a próxima do recorte. O bloqueio abre conta de dono `GROUP`, com a empresa titular como pagadora (servidor); o roteamento da E07 serve só a contas de reserva.
  - `FinanceRegistryFacade.transactionCodes(activeOnly)` e `FinanceText.kind`/`revenueGroup` servem a qualquer tela que escolha código ou grupo de receita. `CompanyList` agora depende de `CompanyPageSource`, que `FolioAccountSource` e `RoutingSource` estendem.
  - A carga inicial (E17) ainda aceita `cashPoints` e `transactionCodes`; com a E07 concluída, eles têm tela, e o `docs/implantacao/carga-inicial.md` pode dizer isso.
  - Pré-voo deste lote: aditivo (código 11, alvo `ac3b30835d9e`), pin `c942a356df5f` mantido.

---

## E08 — Modelos e rotinas de checklist — #concluida

**Objetivo:** a governanta cria e edita o rascunho de um modelo de checklist, com itens, tipos de resposta e exigência de foto. Ela publica o modelo como versão nova, consulta as versões e cria rotinas que geram execuções.

**Por que agora:** completa os checklists executados no M6.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:**

- **Modelos:** `/api/v1/checklist-templates` (`GET`/`POST`/`PUT`, `publish`, `versions`, `deactivate`/`reactivate`).
- **Rotinas:** `/api/v1/checklist-routines` (`GET`/`POST`/`PUT`, `deactivate`/`reactivate`).

**Fora de escopo:** ações de checklist sobre estoque (servidor M9).

**Critérios de aceite:**

- [x] Um modelo criado e publicado pelo app pode ser executado na tela do M6.
- [x] Editar o rascunho depois de publicar não muda a versão publicada.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Desde o pin `8c563cda0575` (M0 E04), `CreateChecklistTemplateRequest.applicability` e `ChecklistRoutineRequest.weekdays` são opcionais no contrato, com valor padrão no servidor. O `ChecklistRoutineRequest` serve à criação e à alteração, e no `PUT` o `weekdays` omitido apagaria os dias gravados. A fachada os envia sempre explícitos ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). No `UpdateChecklistTemplateRequest`, `sections` e `applicability` são obrigatórios.
- A governança usa modelos de checklist. O tipo de limpeza vincula um modelo (`checklistTemplateId`, M7 E13), e a inspeção da tarefa usa o modelo de contexto `INSPECTION` que valha para ela (M6 E10). O editor mostra os contextos que o servidor aceita, sem lista fixa no app.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29. Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte").
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11); o pin `c942a356df5f` não mudou.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e08.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e08.md), com 3 fatias e `Riscos:` concorrência. A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `33cab7c..7d63df7` na `roadmap/m7-gestao-cadastros`:
  - Task 1, modelos (`d372b1d..596d92d`): `ChecklistConfigFacade` no `core` e a seção "Checklists" da "Gestão", com a aba "Modelos" e o editor do rascunho (`ChecklistDraft`); o testador atualizou o `AreasAtaqueTest` ao contrato novo (`596d92d`);
  - Task 2, publicação e versões (`596d92d..0650cda`);
  - Task 3, rotinas (`0650cda..652ac29`): a aba "Rotinas";
  - correção do gate (`9741484`): `LongParameterList` no `detektTest` de um teste do `core`;
  - testador de etapa (`78a16f7`): 14 testes de ataque (concorrência, `412`, ADR 0014 e 0016), um deles vermelho por defeito do código;
  - correção da revisão final (`7d63df7`).
- Revisão final (`revisor-seguranca`, opus, `33cab7c..9741484`): **aprovado com ressalvas, 0 Críticos**, 3 Importantes e 8 Menores. Uma rodada de correção, sem re-revisão porque não houve Crítico, tratou:
  - I1: o editor passou a recusar modelo sem seção, seção sem item e mais de 300 itens no modelo, em pt-BR, em vez do "dados inválidos" genérico do servidor;
  - I2: o identificador gerado do item e da opção não começa mais com `-` nem `_`, e uma tentativa de salvar recusada não fixa mais os identificadores;
  - I3: a aba "Rotinas" relê os modelos, setores e locais ao criar e ao editar, e um modelo recém-publicado na aba "Modelos" já aparece;
  - o teste vermelho do testador e o M2: publicação feita com a releitura falha relê a lista e mostra "Versão N publicada";
  - M3, M4, M6, M7 e M8: "Salvar" desligado no modelo inativo; remover item ou seção com ação lida é recusado; testes fortalecidos; KDocs; a recusa de conteúdo mostra o texto do servidor com a localização.
- Critérios verificados:
  - Modelo criado e publicado pelo app executado na tela do M6: `ChecklistConfigFacadeTest.createTemplateSendsAllFieldsExplicitly`, `ChecklistTemplatesStateTest.createdTemplateAppearsInNameOrderUnpublished` e `publishShowsTheNewVersionAndRereadsTheTemplate`. Ao vivo, pela API contra o `zeny-front` com o login da Governanta: modelo com item `PHOTO` obrigatório criado (`201`), publicado (`201`, versão 1) e executado avulso como o M6 faz (`201`, `IN_PROGRESS`, versão 1).
  - Editar o rascunho depois de publicar não muda a versão: `ChecklistVersionsStateTest.versionContentStaysAfterDraftEdit` e `ChecklistConfigFacadeTest.versionReadsTheFrozenContent`. Ao vivo: `PUT` do rascunho `200`, `hasUnpublishedChanges` `true`, `publishedVersion` 1, e `GET …/versions/1` idêntico ao anterior.
  - Concorrência: `If-Match` velho deu `412` no `PUT` do modelo, no `publish` e no `PUT` da rotina, ao vivo e nos testes (`ChecklistConfigAtaqueTest`, `ChecklistConfigFacadeAtaqueTest`); rotina semanal `201` e diária com `weekdays: []` `200`. Os cadastros `E08INSP` ficaram desativados no `zeny-front`; a execução avulsa da inspeção ficou `IN_PROGRESS` (o contrato não tem cancelamento).
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde em `7d63df7`, com BUILD SUCCESSFUL e 84 arquivos, 0 falhas. Integridade `--base 33cab7c`: exit 1, um `ASSERCAO_REMOVIDA` no `AreasAtaqueTest`, justificado pela revisora (o testador atualizou a própria asserção ao critério da Task 1). Scanner: `osv-scanner` (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - A aplicabilidade, as condições (`visibleWhen`) e as ações dos itens aparecem só para leitura e voltam como estão no `PUT` (ADR 0016); o modelo novo nasce sem aplicabilidade (o modelo geral do contexto). As ações de estoque e enxoval são do servidor M9; os editores de aplicabilidade e de condições ficam para uma etapa futura, se o usuário quiser.
  - A chave do item e o valor da opção são gerados pelo app a partir do rótulo e não aparecem na tela; depois de aceitos pelo servidor, não mudam.
  - Seção nova "Checklists" na "Gestão", fora da "Governança", porque os modelos servem também à manutenção, ao restaurante e a eventos. `checklists.templates.manage` e `checklists.routines.manage` abrem a área "Gestão"; a seção aparece com `checklists.templates.read` ou `checklists.routines.read`.
  - O `docs/demo/roteiro-inauguracao.md` não mudou: ele descreve a build da tag de inauguração, e esta etapa entra depois dela.
- Dívida (Menores abertos):
  - M1: depois do `412`, o aviso e "Recarregar" relêem a lista e fecham o formulário; a releitura automática do formulário não existe. É o padrão herdado das abas da E01 à E13.
  - As datas das versões aparecem no fuso do computador (helper `AccessText.dateTime` já usado no app), não no do hotel.
  - Não atacado pelo testador: a UI Compose do editor, a concorrência real de coroutines, a edição do rascunho com um envio em voo e o `403`/`400` de conteúdo ao vivo.
  - O RED dos testes do `app` não foi capturado à parte em todas as fatias.
- Notas para a próxima etapa:
  - A aba "Tipos de limpeza" (E13) passa a oferecer os modelos de contexto `HOUSEKEEPING` publicados por esta etapa, e a inspeção da tarefa (M6 E10) usa os de contexto `INSPECTION`.
  - `RegistryListState` ganhou `refusalMessage` (mensagem da recusa por aba) e `writeOpen` (escrita do item aberto fora do "Salvar", com `WriteResult`), neutros para as abas antigas.

---

## E09 — Pessoal e montagem da escala — #concluida

**Objetivo:** o gerente cadastra departamentos, funcionários, turnos e padrões de escala. Ele gera a escala de um período a partir dos padrões e ajusta entradas avulsas. A tela de consulta do M6 mostra o resultado.

**Por que agora:** completa a área de pessoal.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:**

- **Cadastros:**
  - `/api/v1/departments`, `/employees`, `/shifts` e `/schedule-patterns`;
  - `GET`/`POST`/`PUT` e `deactivate`/`reactivate` onde houver.
- **Escala:** `POST /api/v1/schedule/generate` e `/schedule/entries`.

**Fora de escopo:** folha de pagamento (fora da v1).

**Critérios de aceite:**

- [ ] Gerar a escala da semana a partir de um padrão criado pelo app a mostra na tela de escala (M6).
- [ ] Uma entrada avulsa aparece na data escolhida.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Desde o pin `8c563cda0575` (M0 E04), `CreateSchedulePatternRequest.weekdays` é opcional no contrato, com valor padrão no servidor, e a fachada o envia sempre explícito ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). No `SchedulePatternRequest` da alteração, o `weekdays` é obrigatório.
- A distribuição das tarefas de governança (M6 E09) só atribui a quem está escalado na data (`422 ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED`). O servidor avisa quem saiu da escala pelo cadastro do `staff` (M6 E03 dele). O roteiro mostra uma camareira escalada aqui e disponível no plano do dia.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29. Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte").
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11) no início da etapa (base `c942a356df5f` × `main` do servidor `1772346d1985`); o pin não mudou. Na retomada do fechamento, o script saiu com código 2 (Docker indisponível no WSL, imagem do oasdiff não inspecionável); a `main` do servidor continuava em `1772346d1985`, por isso valeu o resultado anterior.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e09.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e09.md), com 3 fatias e `Riscos:` concorrência, dado pessoal e (depois da revisão final) escrita destrutiva feita pelo servidor. A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `732d81a..d14304a` na `roadmap/m7-gestao-cadastros`:
  - Task 1, setores e turnos (`e07101a..f51059f`): `StaffConfigFacade` no `core` e a seção "Pessoal" da "Gestão", com as abas "Setores" e "Turnos"; o testador corrigiu o próprio `AreasAtaqueTest` do M6 ao critério novo (a "Gestão" abre com `staff.employees.manage` ou `staff.schedule.manage`) em `f51059f`;
  - Task 2, colaboradores e padrões (`f51059f..afdab34`): as abas "Colaboradores" (com o vínculo a usuário) e "Padrões" (12x36, 6x1 e fixo, com `weekdays` sempre explícito, ADR 0014);
  - Task 3, montar escala (`afdab34..54bd194`): a aba "Montar escala" (gerar o período e lançar entrada avulsa) e o `LiveStaffConfigCheck`;
  - testador de etapa (`0bd8775`): 18 testes de ataque (5 no `core`, 13 no `app`), todos verdes, nenhum defeito;
  - plano (`d724c44`): escrita destrutiva acrescentada aos `Riscos:`;
  - correção da revisão final (`d14304a`).
- Revisão final (`revisor-seguranca`, opus, `732d81a..54bd194`): **aprovado com ressalvas, 0 Críticos**, 3 Importantes e 7 Menores. Uma rodada de correção, sem re-revisão porque não houve Crítico, tratou:
  - I1: a confirmação de desativar colaborador dizia "Nada é apagado; dá para reativar depois"; agora diz que as entradas de turno e troca a partir da data operacional saem da escala, inclusive as lançadas à mão, e que reativar não as traz de volta;
  - I2: as abas "Turnos", "Colaboradores", "Padrões" e "Montar escala" relêem as escolhas (setores, colaboradores, turnos) ao serem abertas; um colaborador criado numa aba aparece nas outras sem sair da seção;
  - I3: `Riscos:` do plano com a escrita destrutiva; o testador de etapa não foi redespachado (roda uma vez), e a cobertura vem do teste do texto da desativação, de `StaffConfigFacadeTest.generateSendsPeriodAndOptionalFiltersAsJsonNull` (escopo exato) e de `ScheduleBuildFlowTest` (entradas manuais mantidas na regeração);
  - M1 a M6: recusas com o vocabulário da tela ("colaborador" e "setor", não "funcionário" e "departamento"); "Padrões" e "Montar escala" sem `staff.employees.read` não lêem as escolhas e dizem por quê; trocar o filtro com o formulário aberto não o fecha mais; recusas do vínculo marcam o campo; "Gerar" e "Lançar" desligados até a leitura terminar; M7 (processo): o arquivo do gate traz o HEAD.
- Critérios verificados:
  - Gerar a escala da semana a partir de um padrão criado pelo app a mostra na tela de escala do M6: `ScheduleBuildFlowTest.generatedWeekShowsInTheScheduleArea` (padrão criado pelo estado da aba "Padrões", lido pelo `ScheduleState` do M6) e `StaffConfigFacadeTest.generateSendsPeriodAndOptionalFiltersAsJsonNull`. Ao vivo, `LiveStaffConfigCheck` contra o `zeny-front` (admin): geração de 2026-11-29 a 2026-12-05 com `created=2`, e o colaborador de teste lido pela `StaffFacade.scheduleOf` no turno em 2026-11-29 e 2026-12-01.
  - Uma entrada avulsa aparece na data escolhida: `ScheduleBuildFlowTest.recordedDayOffShowsOnTheChosenDate` e `StaffConfigFacadeTest.recordEntriesSendsShiftOnlyForShiftAndSwap`. Ao vivo: folga lançada e lida em 2026-12-01. Resíduo no `zeny-front`: o colaborador e o padrão `E09LIVE-192f9bff` desativados e a folga manual (a regeração a manteve, `keptManual=1`).
  - Concorrência e dado pessoal: `preconditionFailedRereadsTheForm` e `doubleClickSavesOnce` nas quatro abas de cadastro, `doubleClickGeneratesOnce` e `doubleClickRecordsOnce`, `personalDataStaysOutOfToString` e `noteStaysOutOfToString`, e os 18 testes do testador (`StaffConfigFacadeAtaqueTest`, `StaffConfigAtaqueTest`).
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde em `d14304a`: a metade `./gradlew build` com BUILD SUCCESSFUL e o `tests/run.sh` com 84 arquivos, 0 falhas, 1 com casos pulados (o `tests/run.sh` foi rodado de novo no mesmo HEAD depois de a sessão anterior cair no meio dele). Também verde em `54bd194`, antes da correção. Integridade `--base 732d81a`: exit 1, um `ASSERCAO_REMOVIDA` no `AreasAtaqueTest` (`f51059f`), justificado pela revisora (o testador trocou a própria asserção por uma igualdade exata mais forte). Scanner: `osv-scanner` (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - `DepartmentResponse.key` e `SchedulePatternResponse.kind` são enums fechados no contrato (sem `x-extensible-enum`). O SDK recusa valor desconhecido (`IncompatibleResponse`), como no resto do projeto; se o servidor acrescentar uma chave ou um tipo, a lista cai até a rodada do M0. A tela já mostra "Outro" para valor desconhecido, caso o contrato passe a declará-los extensíveis.
  - A "Gestão" passa a abrir com `staff.employees.manage` ou `staff.schedule.manage`, e a seção "Pessoal" aparece com `staff.employees.read` ou `staff.schedule.read`. O teste de ataque do M6 que dizia o contrário foi corrigido pelo testador; a área "Escala" continua com as regras do M6.
  - `APPROVAL_REQUIRED` não tem tratamento próprio nas abas de pessoal, como na E13: nenhuma operação de `staff` declara aprovação no contrato. Se o servidor passar a exigir, a tela mostra a mensagem genérica em vez do diálogo do M1.
  - O `docs/demo/roteiro-inauguracao.md` não mudou: ele descreve a build da tag de inauguração, e esta etapa entra depois dela.
- Dívida (Menores e não atacados):
  - Depois do `412`, o aviso e "Recarregar" relêem a lista e fecham o formulário, o padrão herdado das abas da E01 à E13.
  - Não atacado pelo testador: as telas Compose (`*Screen.kt`), o adaptador real em `ServerConnection`, o `LiveStaffConfigCheck`, a concorrência real entre abas e o `detail` do `412` do servidor. O desligar de "Gerar" e "Lançar" durante a leitura tem teste do estado (`loadingIsTrueUntilTheChoicesAreRead`), não da tela.
  - O RED do `app` foi capturado por mutação na Task 3, não à parte em todas as fatias.
- Notas para a próxima etapa:
  - A distribuição das tarefas de governança (M6 E09) só atribui a quem está escalado: uma camareira escalada em "Montar escala" fica disponível no plano do dia.
  - `RegistryListState` ganhou `supportsDeactivation` (padrão `true`), `canToggle` e `deactivateQuestion`, neutros para as abas antigas. O `LiveStaffConfigCheck` só roda com `ZENY_LIVE_STAFF=1`.

---

## E10 — FNRH e trilha de auditoria — #concluida

**Objetivo:** o administrador cuida da FNRH e consulta a trilha de auditoria:

- edita a configuração da FNRH, e a credencial aparece só como "configurada";
- limpa a credencial, o que desliga a integração;
- define e desativa o CPF solicitante de cada usuário;
- atualiza os domínios oficiais e vê o status da integração;
- acompanha a fila de envio: submissões por situação, com os erros por campo das `INVALID`, e reenvia ou encerra as `FAILED` e `INVALID`;
- consulta a trilha com filtros por período, ator e recurso.

**Por que agora:** fecha a conformidade, que é argumento de venda.

**Dependências:** E05, para escolher o usuário do CPF solicitante.

**Escopo:**

- **FNRH:**
  - `GET`/`PUT /api/v1/fnrh/settings` e `POST /api/v1/fnrh/settings/clear-credentials` (`If-Match`, confirmação explícita);
  - `GET /api/v1/fnrh/requesters`, `PUT /api/v1/fnrh/requesters/{userId}` e `POST /api/v1/fnrh/requesters/{userId}/deactivate`;
  - `GET /api/v1/fnrh/domains/{domain}` e `POST /api/v1/fnrh/domains/refresh`;
  - `GET /api/v1/fnrh/status`;
  - fila de envio: `GET /api/v1/fnrh/submissions?status=…` (cursor, `fnrh.submissions.read`) e `POST /api/v1/fnrh/submissions/{id}/retry` e `/dismiss` (`fnrh.submissions.manage`), com o código da reserva levando ao detalhe dela (M2 E01).
- **Auditoria:** `GET /api/v1/audit-entries`.

**Fora de escopo:**

- homologação e envio real ao Serpro (M5 E09 do servidor, `#bloqueada`);
- o WireMock da FNRH no `zeny-front` (`docker/gate/fnrh-mock` do servidor). Ruling da análise da rodada 2 do M0: não adotar por ora. Esta etapa reavalia, por rodada do M0, se a demo deve mostrar submissões `SENT`.

**Critérios de aceite:**

- [ ] Gravar a configuração sem credencial real mostra o status que o servidor devolver, em pt-BR (H2).
- [ ] A credencial gravada nunca reaparece em claro na tela (teste do *state holder*).
- [ ] A trilha mostra a revelação de documento feita no M5, com os valores mascarados como o servidor manda.
- [ ] Contra o seed, sem credencial, as submissões dos check-ins aparecem `PENDING`, com operação e situação em pt-BR, e um valor desconhecido aparece como "Outro (VALOR)".
- [ ] `retry` e `dismiss` numa submissão que não está `FAILED` nem `INVALID` mostram em pt-BR a recusa do servidor (`FNRH_SUBMISSION_NOT_RETRYABLE` ou `FNRH_SUBMISSION_NOT_DISMISSABLE`). Teste do *state holder* com repositório falso para os casos `FAILED` e `INVALID`.
- [ ] "Limpar credencial" pede confirmação, envia `If-Match` e trata o `412` com recarga e aviso. Depois dela, o status mostra a integração desligada.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** a nota `ZenyHotelManager - Módulo fnrh` traz o saneamento, os domínios e a semântica da desativação do CPF solicitante. As submissões não trazem dado de hóspede além de ids e do código da reserva, e os erros dos dados sensíveis vêm neutros (`person.sensitiveData`, decisão E08 (e) do servidor). A tela orienta a abrir o perfil (M5 E01) e não tenta adivinhar o campo. Ao ligar a integração, sai todo o acumulado (nota da M5 E08 do servidor): a tela de configuração avisa isso antes de gravar a credencial. Desde o pin `5e06f16d51ff` (M0 E03; M6 E14 do servidor), o no-show do fechamento do dia também vai à fila. A tela dá rótulo pt-BR próprio à operação `NO_SHOW` e à falha `REMOTE_NO_SHOW` de `FnrhSubmissionResponse`, que são `x-extensible-enum`.

Partes independentes, para as ondas do plano: a trilha de auditoria (`GET /api/v1/audit-entries`) não depende de nada da FNRH. Dentro da FNRH, a fila de envio (`/fnrh/submissions`) não depende da configuração, dos domínios nem do CPF solicitante.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Sem credencial (Q-12 do servidor), o status fica sempre "não configurado". Mostrar isso como estado esperado.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29. Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte").
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11); o pin `c942a356df5f` não mudou.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e10.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e10.md), com 3 fatias. A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `0b00741..16f20a5` na `roadmap/m7-gestao-cadastros`.
  - Task 1, "Gestão → Auditoria" (`AuditFacade`, filtros por período, ator e recurso, valores antes e depois): `a8466ab..52affae`.
  - Task 2, "Gestão → FNRH", aba "Fila de envio" com o status (`FnrhFacade`, `retry`/`dismiss`, detalhe da reserva ao lado, rótulos da FNRH num `FnrhText` compartilhado com o fechamento): `52affae..6c14ff3`.
  - Task 3, abas "Configuração", "Solicitantes" e "Domínios": `6c14ff3..827b74d`.
  - Pedido `PF-11` em `docs/pedidos-servidor.md`: `c981d6c` e `3895876`.
  - Testador de etapa: `a1b0241`.
  - Rodada de correção: `16f20a5`.
- Revisão final (`revisor-seguranca`, opus, `0b00741..3895876`): **aprovado com ressalvas, 0 Críticos**, 4 Importantes e 9 Menores. O testador de etapa (sonnet) escreveu 27 testes de ataque, um deles vermelho de propósito: `AuditValues` cortava um texto longo no meio de um par surrogate. Uma rodada de correção tratou:
  - I1: o aviso de "Limpar credencial" passou a dizer que o CPF solicitante padrão também é apagado.
  - I2: sem `iam.users.read`, os solicitantes aparecem como "Usuário (nome indisponível)", e não mais como "Usuário removido".
  - I3: "Descartar" uma submissão pede confirmação.
  - I4: a evidência ao vivo foi refeita com o resultado JUnit.
  - O defeito do testador.
  - Os Menores M1 (tipos de entidade da trilha), M2/M3 (`fnrh.domains.read` abre a seção e a área; o ramo morto saiu), M5, M6 (testes fracos), M7 e M8 (`:` no usuário recusado no campo, `FNRH_USERNAME_INVALID` catalogado).
  - Sem Crítico, não houve re-revisão: o orquestrador conferiu no diff da correção cada Importante e o defeito do testador.
- Critérios verificados:
  - Gravar sem credencial real mostra o status do servidor em pt-BR (H2): `FnrhSettingsStateTest.saveRereadsTheStatus` e `FnrhQueueStateTest.notConfiguredStatusIsAnExpectedState`. Ao vivo, `LiveFnrhCheck` contra o `zeny-front` leu "Não configurada" e "Homologação".
  - Credencial nunca em claro: `FnrhSettingsStateTest` (`passwordIsNeverPrefilled`, `typedSecretsAreClearedAfterSaveFailureAndCancel`, `secretsNeverReachLogsOrPreferences`, pela conexão real e com `java.util.prefs` real) e `FnrhSettingsAtaqueTest` (testador). O CPF mascarado nunca é reenviado: `maskedCpfIsNeverSent`.
  - Revelação de documento na trilha com os valores mascarados: `AuditStateTest.documentRevealShowsMaskedValues`, com o código real `guests.guest-document.reveal`, e `AuditValuesAtaqueTest`. Ao vivo, `LiveAuditCheck` leu 0 revelações no `zeny-front` de hoje (nenhuma foi feita nesse ambiente). A conferência visual fica para o roteiro.
  - Submissões dos check-ins `PENDING` contra o seed, com operação e situação em pt-BR e "Outro (VALOR)": `LiveFnrhCheck` leu 47 `PENDING` na primeira página. Os rótulos são cobertos por `FnrhTextTest`.
  - `retry`/`dismiss` fora de `FAILED`/`INVALID` mostram a recusa em pt-BR: `FnrhQueueStateTest.notRetryableRefusalShowsPortugueseAndReloads`, e os casos `FAILED` e `INVALID` com repositório falso (`retryFailedReturnsToPending`, `dismissInvalidBecomesDismissed`). O duplo clique manda uma requisição só (`doubleClickSendsOneRequest` e `FnrhQueueAtaqueTest`).
  - "Limpar credencial" com confirmação, `If-Match` e `412`: `FnrhSettingsStateTest` (`clearAsksConfirmationAndSendsIfMatch`, `clearPreconditionFailedRereadsAndWarns`, `afterClearStatusShowsDisabled`).
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde no HEAD do fechamento; o resultado vai na mensagem do merge na `main`. Integridade `--base 0b00741`: exit 0, nenhum apontamento, com um aviso `SEM_SOUL` no commit do plano (`a8466ab`, do orquestrador). Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - **CPF padrão da FNRH (PF-11):** no pin, o `PUT /fnrh/settings` sem `defaultRequesterCpf` apaga o CPF padrão, e o `GET` só o devolve mascarado. Por isso, com um CPF padrão gravado, toda gravação da configuração exige redigitá-lo ou marcar "Remover o CPF padrão". O pedido `PF-11` pede ao servidor que o ausente mantenha o atual, como já acontece com a senha.
  - O usuário do Serpro vem pré-preenchido com o valor lido. O servidor o devolve em claro e o apagaria com `null`. Senha e CPF nunca vêm pré-preenchidos.
  - Os valores antes e depois da trilha aparecem como linhas "campo: valor", com o caminho técnico do campo, sem tradução.
  - O erro neutro `person.sensitiveData` orienta a abrir o perfil pela reserva, que abre ao lado, sem diálogo de perfil direto na Gestão.
  - O filtro de ator "Sistema" é aplicado no cliente, página a página, porque não há parâmetro no servidor.
  - `fnrh.domains.read`, `fnrh.settings.manage`, `fnrh.submissions.read`, `fnrh.submissions.manage` e `audit.read` abrem a área "Gestão".
  - As escritas da FNRH não passam pelo diálogo de aprovação: o módulo `fnrh` do servidor não pede aprovação.
- Dívida (Menores abertos):
  - M4: `AuditValues` trunca globalmente, por profundidade e por linhas, e um ramo cortado esconde os campos irmãos que vêm depois dele.
  - M9: a Task 2 escreveu o código do app antes dos testes, e as abas Configuração e Solicitantes não têm teste de UI, só de estado e de seção.
- Notas para a próxima etapa:
  - A E12 (impressão) e a E14 (provedores) acrescentam a sua seção em `ManagementArea.kt`, como fizeram "FNRH" e "Auditoria". Os testes de seção por permissão ficam em classes próprias (`ManagementAreaAuditTest`, `ManagementAreaFnrhTest`), porque o detekt `LargeClass` barra crescer a `ManagementAreaTest`.
  - `LiveFnrhCheck` e `LiveAuditCheck` usam o opt-in `ZENY_LIVE_FNRH=1` e as variáveis `ZENY_LIVE_FNRH_LOGIN`/`_PASSWORD` (o administrador do seed), lidas de `<checkout principal>/.server/live-secrets.env` num subshell.
  - A trilha só reconhece os tipos de entidade de `AuditText.ENTITY_LABELS`. Os demais aparecem como "Outro (tipo)".
  - Sem ataque do testador: as fachadas do `core`, as telas Compose, `FnrhRequestersState`, `FnrhDomainsState` e `AuditState`, inclusive o filtro "Sistema".

---

## E12 — Impressoras, agentes e fila de impressão — #concluida

**Objetivo:** o administrador cadastra os agentes de impressão e as impressoras do hotel e acompanha a fila de jobs:

- ao criar um agente, ou ao trocar o token dele, o token aparece uma única vez, para ser copiado para o agente;
- as telas de documento (ficha da M2 E07, confirmação da M3 E03 e extrato da M4 E02) ganham "Enviar à impressora do hotel", ao lado da impressão local (ADR 0009).

**Por que agora:** completa a impressão pelo modelo central do servidor, que o mobile também usa, e cobre as rotas de impressão do contrato.

**Dependências:** E05, para os papéis e as permissões de impressão.

**Escopo:**

- **Agentes:** `GET`/`POST /api/v1/print-agents`, `GET /api/v1/print-agents/{id}`, `POST …/{id}/deactivate` e `POST …/{id}/rotate-token`.
- **Impressoras:** `GET`/`POST /api/v1/printers`, `GET`/`PUT /api/v1/printers/{id}` e `POST …/{id}/deactivate`, com o tipo (`x-extensible-enum`: `THERMAL_ESCPOS`, `A4_PDF`) em pt-BR.
- **Fila:** `GET /api/v1/print-jobs` (cursor, filtros por situação e impressora) e o `POST /api/v1/print-jobs` manual, se fizer sentido na tela (decidir no plano e registrar no handoff).
- **Envio de documento:** `POST /api/v1/reservations/{id}/registration-card/print`, `/confirmation/print` e `POST /api/v1/folios/{id}/statement/print`. Cada um leva `Idempotency-Key` e uma impressora ativa escolhida de `GET /api/v1/printers`. A ação só aparece com a permissão efetiva e com pelo menos uma impressora ativa.

**Fora de escopo:**

- o agente de impressão e as rotas `/api/v1/print-agents/me/*` (ADR 0009, design §2);
- a impressão local, que já existe desde a M2 E07.

**Critérios de aceite:**

- [x] Criar um agente mostra o token uma vez, com "copiar". Fechar o diálogo o apaga da tela, e ele não aparece em log, preferências nem disco (teste do *state holder*).
- [x] Uma impressora cadastrada para o agente aparece ativa. Desativá-la a tira da escolha das telas de documento.
- [x] "Enviar à impressora do hotel" na ficha de um hospedado cria um job que aparece na fila (H3), e repetir após erro de rede reaproveita a mesma `Idempotency-Key` (teste).
- [x] `UNKNOWN_PRINTER` e `PRINTER_INACTIVE` aparecem em pt-BR, sem `code` cru.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** sem agente, um job fica `PENDING` para sempre, e a tela deixa isso claro. O README do servidor, seção "Impressão", e a nota `ZenyHotelManager - Módulo printing`, se já existir no brain, trazem os detalhes do agente (long-poll, SSE, confirmação e reenvio). O front não implementa nada disso.

*Nota da M0 E02 (2026-11-13, ruling R4):* o `core` não serve às 5 operações `/api/v1/print-agents/me/*`, que usam o esquema `printAgentToken`. O `AuthPlugin` (`core/.../session/AuthPlugin.kt:34-37`) põe o `Bearer` do usuário em qualquer requisição com `ogenAuthAttr` não vazio, e o `ApiExecutor` (`core/.../http/ApiExecutor.kt:81-87`) transforma o `401` dela em `SessionEnded`: chamar uma dessas rotas pelo `core` encerraria a sessão do usuário. Esta etapa não as chama (as rotas do agente ficam fora do desktop, ADR 0009). Se o plano precisar delas, a correção recomendada é o `AuthPlugin` e o `ApiExecutor` só tratarem como sessão de usuário as requisições cujo requisito se chame `bearerAuth`, falhando fechado. O teste `SdkAttackTest.printAgentOperationsDeclarePrintAgentTokenScheme` caracteriza o atributo.

Partes independentes, para as ondas do plano: o envio de documento entra em três telas diferentes (ficha, confirmação e extrato), que não dependem umas das outras; as três só leem as impressoras ativas. A fila de jobs é leitura à parte dos cadastros. O cadastro de impressoras depende do de agentes (`agentId` em `PrinterResponse`).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O token copiado vai parar na área de transferência, fora do controle do app. Copiar só por ação explícita e avisar na tela.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29. Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte").
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11); o pin `c942a356df5f` não mudou.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e12.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e12.md), com 3 fatias. A revisão de arquitetura foi dispensada: a etapa executa a decisão 3 do ADR 0009, não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `4a0b3fe..` o fechamento, na `roadmap/m7-gestao-cadastros`.
  - Task 1, `PrintingFacade` no `core` (agentes, impressoras, fila e os três `…/print`) e "Gestão → Impressão → Agentes", com o token exibido uma vez: `d688346..02ea4c9`.
  - Task 2, abas "Impressoras" (cadastro, alteração com `If-Match`/`412`, desativação) e "Fila" (filtros por situação e impressora, cursor): `02ea4c9..a480745`.
  - Task 3, "Enviar à impressora do hotel" no diálogo compartilhado da ficha, da confirmação e do extrato, e o `LivePrintingCheck`: `a480745..bcbcb59`.
  - Testador de etapa: `4ce627f`. Rodada de correção: `e937f9b`.
- Revisão final (`revisor-seguranca`, opus, `4a0b3fe..bcbcb59`): **aprovado com ressalvas, 0 Críticos**, 2 Importantes e 9 Menores. O testador de etapa (sonnet) escreveu 20 testes de ataque, 3 vermelhos de propósito: a leitura tardia de uma alteração de impressora abandonada preenchia o cadastro novo ou a alteração seguinte (2), e a Fila dizia "Impressora removida" quando a leitura das impressoras falhava. Uma rodada de correção tratou tudo:
  - I1: o envio de documento e os dois cadastros sem `Idempotency-Key` passaram a usar o `classifyWriteFailure` do `core`. No resultado incerto (502/504, resposta incompatível, `IDEMPOTENCY_KEY_IN_USE`), o envio mantém a chave e os cadastros mostram "confira a lista antes de tentar de novo".
  - I2: a alteração de impressora descarta a leitura superada (geração do formulário e id alvo). Sem isso, os dados e o `ETag` de A podiam ser gravados em B, porque o `ETag` é só a versão.
  - Os Menores M1 a M9: o diálogo do token só fecha por "Fechar"; aviso na troca de token incerta; "Atualizar" na Fila e nas Impressoras; "Impressora não identificada" na falha de leitura; `permissions` na chave do `remember` da confirmação; aviso de falha na leitura dos agentes; o `LivePrintingCheck` desativa o agente e a impressora num `finally`; três testes fracos reforçados; "Tentar de novo" na leitura das impressoras do diálogo de documento.
  - Os 3 testes do testador ficaram verdes sem alteração. Sem Crítico, não houve re-revisão: o orquestrador conferiu I1 e I2 no diff da correção.
- Critérios verificados:
  - Token uma vez, com "Copiar", apagado ao fechar, fora de log, preferências e disco: `PrintAgentsStateTest` (`createShowsTokenOnceAndCloseClearsIt`, `tokenNeverReachesLogsOrPreferences`, pelo *state holder* depois da correção, `stateToStringHidesTheToken`), `PrintingFacadeTest.issuedTokenToStringHidesTheToken` e `PrintingAttackTest` (testador).
  - Impressora cadastrada aparece ativa e, desativada, sai da escolha: `PrintersStateTest.createdPrinterAppearsActive` e `DocumentPrintStateTest.inactivePrintersAreNotOffered`. Ao vivo, o `LivePrintingCheck` desativou a impressora e conferiu que ela saiu das ativas.
  - Envio da ficha de um hospedado cria um job na fila (H3) e a repetição após erro de rede reaproveita a `Idempotency-Key`: `LivePrintingCheck` contra o `zeny-front` (`ZENY_LIVE_PRINTING=1`, JUnit 1 teste, 0 falhas) leu 1 job `PENDING`; `DocumentPrintStateTest.retryAfterNetworkErrorReusesTheKey` e `DocumentPrintAttackTest`.
  - `UNKNOWN_PRINTER` e `PRINTER_INACTIVE` em pt-BR: `DocumentPrintStateTest.unknownOrInactivePrinterShowsPortugueseAndRereads`.
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde em `bcbcb59` (84 arquivos, 0 falhas) e no HEAD do fechamento; o resultado vai na mensagem do merge na `main`. Integridade `--base 4a0b3fe`: exit 0, nenhum apontamento, com o aviso `SEM_SOUL` no commit do plano (`d688346`, do orquestrador). Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile`, "No issues found". Nenhuma dependência mudou.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - **`POST /api/v1/print-jobs` manual sem tela:** exige `printing.jobs.manage` e conteúdo base64 arbitrário; os documentos do hotel chegam à fila pelas três telas. Fica na tabela de cobertura do gate E11 como sem tela.
  - Todas as impressoras ativas entram na escolha do documento, de qualquer tipo: o servidor renderiza no formato do tipo (térmica em ESC/POS, A4 em PDF).
  - O token do agente vai para a área de transferência só no clique em "Copiar", com aviso, e não é limpo de lá automaticamente.
  - Cadastrar agente ou impressora não tem `Idempotency-Key` no contrato: o resultado incerto não repete sozinho, avisa e relê a lista.
  - Quem tem só `printing.jobs.read` vê o agente da impressora como "Agente não identificado": a lista de agentes exige `printing.agents.manage`.
  - `printing.agents.manage` e `printing.jobs.read` abrem a área "Gestão".
  - O envio de documento não passa pelo diálogo de aprovação: os controllers do servidor não pedem aprovação.
  - O desenvolvedor da Task 3 religou o contêiner `zeny-front-proxy-1`, que estava parado (Exited 127), para o check ao vivo. Cada execução do `LivePrintingCheck` cria um agente e uma impressora no `zeny-front` e os desativa no fim.
- Dívida: nenhuma (os Importantes e os Menores foram corrigidos).
- Notas para a próxima etapa:
  - A E14 (provedores de pagamento) acrescenta a sua seção em `ManagementArea.kt`, como "Impressão"; os testes de seção ficam numa classe própria (`ManagementAreaPrintingTest` é o modelo), por causa do detekt `LargeClass`.
  - O segredo do webhook da E14 aparece uma vez, como o token do agente: `PrintAgentsState` e o diálogo do token (`DialogProperties` sem fechar por clique fora nem Esc) são o modelo.
  - Escrita sem `Idempotency-Key`: use `classifyWriteFailure` para separar o resultado incerto do definitivo.
  - `LivePrintingCheck` usa o opt-in `ZENY_LIVE_PRINTING=1` e as variáveis do administrador do seed, lidas de `<checkout principal>/.server/live-secrets.env` num subshell.
  - Sem ataque do testador: as telas Compose, a fachada do `core`, o `LivePrintingCheck`, a permissão na casca e o `5xx` no envio (depois coberto pela correção do I1).

---

## E13 — Tipos de limpeza e faxinas programadas — #concluida

**Objetivo:** a governanta e o gerente configuram a governança pelo app:
- os **tipos de limpeza**: código, nome, prioridade padrão, se exige inspeção, troca de enxoval, o modelo de checklist vinculado e os créditos por tipo de UH;
- as **faxinas programadas** de cada UH ou área: tipo e frequência, com a próxima data calculada pelo servidor.

Os dois são desativados e reativados sem apagar nada.

**Por que agora:** é a configuração por trás das tarefas do M6 (E09 a E11), que até aqui usam os seis tipos da carga inicial do servidor.

**Dependências:** nenhuma dentro deste roadmap (exige o gate do M6). O vínculo de modelo usa os modelos da E08, só por leitura.

**Escopo:**

- **Tipos de limpeza:**
  - `GET`/`POST /api/v1/cleaning-types`, `GET`/`PUT …/{id}`, com `If-Match` no `PUT`;
  - `POST …/{id}/deactivate` e `/reactivate`.
- **Faxinas programadas:**
  - `GET`/`POST /api/v1/scheduled-cleanings`, `GET`/`PUT …/{id}`, com `If-Match` no `PUT`;
  - `POST …/{id}/deactivate` e `/reactivate`.
- **Permissões:** leitura com `housekeeping.config.read` e escrita com `housekeeping.config.manage`, que, no modelo, são do Gerente e da Governanta (ADR 0015).

**Fora de escopo:**

- as tarefas que esses cadastros geram (M6 E09 a E11);
- o editor de modelos de checklist (E08).

**Critérios de aceite:**

- [x] Criar um tipo com créditos para dois tipos de UH o mostra na lista em ordem de código. Repetir um tipo de UH nos créditos mostra em pt-BR a recusa `CLEANING_TYPE_CREDIT_DUPLICATED` no campo.
- [x] Desativar um tipo com faxina programada ativa mostra em pt-BR a recusa `CLEANING_TYPE_HAS_ACTIVE_SCHEDULES`. Depois de desativar a faxina, o tipo é desativado.
- [x] Programar uma faxina numa UH mostra a próxima data calculada pelo servidor. Editar a frequência a recalcula, e a edição concorrente trata o `412`.
- [x] Um `PUT` de tipo de limpeza que tira o vínculo do modelo manda `null`, nunca `""` (teste da fachada; entrada estrita da M6 E20 do servidor).

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Regras do servidor (M6 E01 dele):
  - créditos de 1 a 100, até 200 linhas, e cada tipo de UH uma vez só;
  - código repetido, mesmo de um tipo desativado, dá `409 CLEANING_TYPE_CODE_ALREADY_IN_USE`;
  - o `PUT` do tipo troca os créditos inteiros, e a chave estável (`key`) não muda;
  - a faxina programada só troca o tipo e a frequência, e o local e a última faxina ficam;
  - reativar uma faxina mantém a próxima data antiga, mesmo vencida.
- Os seis tipos da carga inicial têm chave de sistema (`CHECKOUT`, `STAYOVER`, `TOUCH_UP`, `DEEP_CLEAN`, `PRE_ARRIVAL`, `TURNDOWN`), e a abertura de cama vem desativada. A geração automática das tarefas usa essas chaves. A tela mostra a chave, mas não a deixa editar.
- Desde a entrada estrita (M6 E20 do servidor), `credits: 1.5` ou `frequencyDays: 7.5` dão `400 INVALID_FORMAT`, e a tela só aceita inteiro.
- Partes independentes, para as ondas do plano: tipos de limpeza e faxinas programadas são cadastros distintos. A faxina escolhe o tipo só por leitura.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29. Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte").
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11); o pin `c942a356df5f` não mudou.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e13.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e13.md), com 2 fatias. A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `6a6f4a1..09ad61a` na `roadmap/m7-gestao-cadastros`:
  - Task 1, tipos de limpeza (`70a0a85..f55b46a`): `HousekeepingConfigFacade` no `core` e a seção "Governança" da "Gestão", com a aba "Tipos de limpeza";
  - Task 2, faxinas programadas (`f55b46a..25ddb7f`): a aba "Faxinas programadas";
  - testador de etapa (`5c58799`): 8 testes de ataque (concorrência, créditos ocultos, recusas e a regressão de `RegistryListState.fail`), todos verdes;
  - correção da revisão final (`09ad61a`).
- Revisão final (`revisor-seguranca`, opus, `6a6f4a1..25ddb7f`): **aprovado com ressalvas, 0 Críticos**, 1 Importante e 7 Menores. A mudança compartilhada em `RegistryListState.fail` (o campo é marcado pelo código de recusa em qualquer status, não só no 409) não quebra as outras abas, porque os mapas delas só têm códigos `*_ALREADY_IN_USE`. Uma rodada de correção, sem re-revisão porque não houve Crítico, tratou:
  - I1: a aba "Tipos de limpeza" lia os tipos de UH sem conferir `rooms.registry.read`, e uma falha nessa leitura derrubava também a dos modelos, com textos falsos e UUID cru. Agora as duas leituras são independentes, há um aviso próprio, o identificador aparece curto e a repetição também é conferida contra os créditos ocultos;
  - M1, M2, M3, M5, M6 e M7: a fonte falsa usa 422 como o contrato; o teste de 403 confere o texto pt-BR nas duas abas; o filtro de modelo ativo passou a ser exercitado; os comentários foram atualizados; há aviso quando os tipos não são lidos na aba de faxinas; a data malformada é lida de forma tolerante.
- Critérios verificados:
  - Tipo com créditos para dois tipos de UH, na lista em ordem de código, e o tipo de UH repetido com a recusa em pt-BR no campo: `HousekeepingConfigFacadeTest.createCleaningTypeSendsAllFieldsExplicitly`, `CleaningTypesStateTest` (`createdTypeAppearsInCodeOrder`, `repeatedRoomTypeIsRefusedLocally`, `duplicatedCreditRefusalMarksTheCreditsField`). Ao vivo, pela API contra o `zeny-front`: `201`, lista em ordem de código, e o crédito repetido deu `400 CLEANING_TYPE_CREDIT_DUPLICATED`.
  - Desativar o tipo com faxina ativa e depois da faxina desativada: `CleaningTypesStateTest.deactivateWithActiveSchedulesShowsThePortugueseRefusal` e `ScheduledCleaningsStateTest.afterDeactivatingTheScheduleTheTypeDeactivates`. Ao vivo: `422 CLEANING_TYPE_HAS_ACTIVE_SCHEDULES` e, depois de desativar a faxina, `200`.
  - Próxima data do servidor, recálculo e `412`: `ScheduledCleaningsStateTest` (`createdScheduleShowsServerNextDue`, `editFrequencyShowsTheRecalculatedNextDue`, `preconditionFailedRereadsTheForm`) e `HousekeepingConfigAtaqueTest` (testador). Ao vivo: com a última faxina em 28/11 e frequência 7, a próxima data veio 05/12; com frequência 3, veio 01/12. O `If-Match` velho deu `412`.
  - Tirar o vínculo do modelo manda `null`, nunca `""`: `HousekeepingConfigFacadeTest.updateWithoutTemplateSendsJsonNull`. Ao vivo: `null` deu `200` e `""` deu `400 VALIDATION_FAILED`.
  - A inspeção ao vivo foi pela API, com o login do Gerente do seed. A tela fica para o roteiro do gate (E11). Os cadastros criados na inspeção (`E13INSP…` e duas faxinas) ficaram desativados no `zeny-front`.
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde no HEAD do fechamento `09ad61a`, com BUILD SUCCESSFUL e 84 arquivos, 0 falhas. Integridade `--base 6a6f4a1`: exit 0, nenhum apontamento. Scanner: `osv-scanner` (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - `housekeeping.config.manage` abre a área "Gestão", e a seção "Governança" aparece com `housekeeping.config.read`.
  - Sem `rooms.registry.read`, a aba "Tipos de limpeza" não oferece tipos de UH para crédito novo, mas mantém os créditos lidos no `PUT` e avisa por quê.
  - Os créditos de tipos de UH inativos não aparecem para edição e voltam como estão no `PUT` (ADR 0016).
  - O `docs/demo/roteiro-inauguracao.md` não mudou: ele descreve a build da tag de inauguração, e esta etapa entra depois dela.
- Dívida (Menores abertos):
  - M4: depois do `412`, "Recarregar" fecha o formulário e apaga o aviso (`RegistryListState.reload` → `closeForm`). O usuário reabre a edição à mão. É o padrão herdado das abas da E01 à E07, e mudar só aqui criaria comportamento diferente entre as abas.
  - O teste de duplo clique em desativar e reativar confere a ordem de execução, mas a fonte falsa não segura o toggle em voo (nota do testador).
  - O RED do `app` não foi capturado à parte na Task 1 nem na correção do I1.
- Notas para a próxima etapa:
  - A E08 (modelos de checklist) pode reaproveitar `HousekeepingConfigFacade.housekeepingTemplates()` como referência do filtro (ativo, contexto `HOUSEKEEPING`, versão publicada). O vínculo da aba "Tipos de limpeza" passa a oferecer os modelos que a E08 publicar.
  - `strictInt(text, range)` em `HousekeepingConfigSource.kt` é o leitor de inteiro estrito (entrada estrita da M6 E20 do servidor) e pode ser reaproveitado.

---

## E14 — Provedores de pagamento — #concluida

**Objetivo:** o gerente cuida dos provedores de pagamento integrado pelo app:

- vê e edita a configuração de um provedor: liga e desliga, escolhe o ambiente e grava o identificador e o segredo do cliente. O segredo gravado aparece só como "configurado";
- limpa a credencial, o que desliga o provedor;
- gera o segredo do webhook, que aparece uma única vez, para ser copiado para o provedor;
- vê o status do provedor (configurado, ligado, ambiente, último sucesso e última falha) e as contagens dos pedidos;
- acompanha os pedidos ao provedor por situação e reenvia ou encerra os que falharam.

**Por que agora:** é a configuração por trás do Pix na conta (E15), no mesmo bloco dos cadastros com credencial (FNRH, E10, e agentes de impressão, E12). Chegou com a rodada 5 do M0.

**Dependências:** nenhuma dentro deste roadmap. Exige o servidor fixado em `c942a356df5f` ou depois (M0 E05).

**Escopo:**

- **Configuração:** `GET`/`PUT /api/v1/payment-providers/{code}/settings` (`If-Match`), `POST …/settings/clear-credentials` e `POST …/settings/webhook-secret` (os dois com `If-Match` e confirmação explícita), com `payments.settings.manage`.
- **Status:** `GET /api/v1/payment-providers/{code}/status`, com `payments.integration.manage`.
- **Pedidos ao provedor:** `GET /api/v1/payment-provider-requests` (cursor, filtro por situação) e `POST …/{id}/retry` e `/dismiss`, com `payments.integration.manage`.
- **Menu e ações:** pelas permissões efetivas (ADR 0013).

**Fora de escopo:**

- o webhook Pix, que o provedor chama;
- adaptadores reais e homologação com um PSP (M7 E09 e E10 do servidor, `#bloqueada`);
- ligar o `FAKE_PSP` ou um mock do provedor no `zeny-front` (H4).

**Critérios de aceite:**

- [ ] Gravar a configuração mostra o status que o servidor devolver, em pt-BR. Um código sem adaptador mostra `PAYMENT_PROVIDER_NOT_FOUND` em pt-BR, como estado esperado no `zeny-front` (H4).
- [ ] O segredo do cliente nunca reaparece em claro. Uma edição que não troca o segredo não manda `clientSecret` ("ausente mantém o atual"), e trocar de ambiente sem o segredo mostra `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE` no campo (teste da fachada e do *state holder*).
- [ ] Gerar o segredo do webhook o mostra uma vez, com "copiar". Fechar o diálogo o apaga da tela, e ele não aparece em log, preferências nem disco (teste do *state holder*). Gerar de novo avisa que o anterior deixa de valer.
- [ ] "Limpar credencial" pede confirmação, envia `If-Match` e trata o `412` com recarga e aviso. Depois dela, o status mostra o provedor desligado.
- [ ] `retry` e `dismiss` num pedido que não está `FAILED` mostram em pt-BR a recusa `PAYMENT_REQUEST_INVALID_TRANSITION`. Uma situação ou um resultado de falha desconhecidos aparecem como "Outro (VALOR)".

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** sim. É a primeira tela do front que grava credencial de um sistema externo de pagamento e mostra um segredo de serviço. O erro custaria caro e serve de modelo para os provedores seguintes.

**Notas para o plano:**

- O `code` é texto (`^[A-Z][A-Z0-9_]{0,29}$`), e o contrato não tem operação que liste os provedores. Confira no servidor fixado de onde a tela tira os códigos, como o provedor Pix configurado ou uma lista conhecida, e registre no handoff. O `MANUAL` não tem adaptador e dá `404`.
- O `PUT` segue o [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md), com a exceção do item 3: `clientSecret` ausente mantém o segredo atual, e em branco dá `400`.
- O segredo do webhook não tem `Idempotency-Key` (a resposta guardada traria o segredo em claro). Repetir gera outro, e o `If-Match` antigo recebe `412`. A tela não repete sozinha depois de erro de rede: relê a configuração e mostra se `webhookSecretSet` mudou.
- A lista de pedidos não traz a referência enviada nem o id remoto, e o status não guarda texto do provedor.
- Partes independentes, para as ondas do plano: o status e a lista de pedidos são leituras à parte da configuração.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O segredo copiado vai para a área de transferência, fora do controle do app. Copiar só por ação explícita e avisar na tela, como no token do agente (E12).

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29, com **revisão humana pendente** (`Revisão humana: sim`): a inspeção manual contra o `zeny-front` e a conferência da tela de credencial ficam com o usuário. Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte").
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11); o pin `c942a356df5f` não mudou.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e14.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e14.md), com 3 fatias. A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo. A revisora confirmou a dispensa contra o diff.
- Commits: `256ba46..` o fechamento, na `roadmap/m7-gestao-cadastros`.
  - Plano: `2e7bc91`.
  - Task 1, `PaymentProvidersFacade` no `core` (configuração, limpeza, segredo do webhook, status e pedidos) e "Gestão → Pagamentos → Configuração": `2e7bc91..0726c2f`.
  - Task 2, segredo do webhook exibido uma vez e aba "Status", com a escolha do provedor compartilhada (`PaymentProviderChoice.kt`): `0726c2f..04ff8fc`.
  - Task 3, aba "Pedidos ao provedor" (filtro, cursor, `retry` e `dismiss`) e `LivePaymentProvidersCheck`: `04ff8fc..9161adc`.
  - Testador de etapa: `8641e7d`. Rodada de correção: `b34b32a`.
- Revisão final (`revisor-seguranca`, opus, `256ba46..9161adc`): **aprovado com ressalvas, 0 Críticos**, 2 Importantes e 8 Menores. O testador de etapa (sonnet) escreveu 9 testes de ataque, 1 vermelho de propósito: com o filtro trocado e a leitura falhando, "Carregar mais" mandava o cursor do filtro anterior. Uma rodada de correção tratou:
  - I1: a releitura depois de uma falha incerta na geração do segredo do webhook relê o provedor original e só se aplica se a pessoa não trocou de provedor no meio (antes, punha o `ETag` e as marcas do provedor anterior no formulário do novo).
  - I2: teste de que `clientId` vazio vai como `null` explícito (ADR 0016).
  - O defeito do testador (M4): a releitura zera o cursor, e trocar de filtro limpa as linhas.
  - Os Menores M1 (o diálogo do segredo diz o provedor), M2 (abas e troca de provedor desligadas com a geração em voo), M3 ("Gerar segredo do webhook" desligado com edição pendente, com o motivo), M5 (`201` sem `ETag` mantém o segredo e relê a versão), M6 (testes de UI reforçados) e M8 (docstring do check ao vivo).
  - Sem Crítico, não houve re-revisão: o orquestrador conferiu I1 e I2 no diff da correção.
- Critérios verificados:
  - Gravar mostra o status do servidor em pt-BR; código sem adaptador mostra `PAYMENT_PROVIDER_NOT_FOUND` como estado esperado: `PaymentProviderSettingsStateTest` (`saveShowsWhatTheServerReturned`, `notFoundIsAnExpectedState`) e `PaymentProviderStatusStateTest.notFoundIsAnExpectedState`. Ao vivo, `LivePaymentProvidersCheck` contra o `zeny-front` (`ZENY_LIVE_PAYMENTS=1`, JUnit 1 teste, 0 falhas): `FAKE_PSP` e `MANUAL` dão `404 PAYMENT_PROVIDER_NOT_FOUND` em `settings` e `status` (H4), e a lista de pedidos vem vazia.
  - Segredo do cliente nunca em claro, ausente mantém o atual, troca de ambiente sem segredo no campo: `PaymentProvidersFacadeTest.updateWithoutSecretOmitsTheKey` (confere no JSON que a chave `clientSecret` não existe), `PaymentProviderSettingsStateTest` (`secretIsNeverPrefilled`, `editWithoutSecretSendsNoSecret`, `environmentChangeWithoutSecretShowsRefusalInTheSecretField`, `typedSecretIsClearedAfterSaveSuccessFailureAndCancel`, `secretsNeverReachLogsOrPreferences`, com servidor HTTP real, `java.util.prefs` real e captura do log).
  - Segredo do webhook uma vez, com "Copiar", apagado ao fechar, fora de log, preferências e disco; gerar de novo avisa: `webhookSecretShownOnceAndCloseClearsIt`, `webhookSecretNeverReachesLogsOrPreferences`, `stateToStringHidesTheWebhookSecret`, `regenerateWarnsThePreviousStopsWorking`, `networkFailureOnWebhookSecretDoesNotRetryAndRereads` e os ataques do testador (`closingWhileTheWebhookSecretIsInFlightNeverShowsIt`, `malformedWebhookSecretResponseDoesNotLeakTheSecretInTheError`).
  - "Limpar credencial" com confirmação, `If-Match`, `412` e o provedor desligado depois: `clearAsksConfirmationAndCancelSendsNothing`, `clearSendsIfMatch`, `clearPreconditionFailedRereadsAndWarns`, `afterClearStatusShowsDisabled`.
  - `retry`/`dismiss` fora de `FAILED` com `PAYMENT_REQUEST_INVALID_TRANSITION` em pt-BR e "Outro (VALOR)": `PaymentProviderRequestsStateTest` (`invalidTransitionShowsPortugueseAndRereads`, `unknownStatusOperationAndFailureShowOther`) e `PaymentProvidersTextTest`.
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde em `9161adc` (84 arquivos, 0 falhas) e no HEAD do fechamento; o resultado vai na mensagem do merge na `main`. Integridade `--base 256ba46`: exit 0, nenhum apontamento, antes e depois da correção. Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found". Nenhuma dependência mudou.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - **De onde vêm os códigos de provedor:** o contrato não lista provedores, e no pin o único adaptador é o `FAKE_PSP` (o `MANUAL` não tem e dá `404`). A seção oferece os códigos conhecidos do front (`KNOWN_PAYMENT_PROVIDER_CODES` em `PaymentProvidersText.kt`, hoje só `FAKE_PSP`) e um campo "Outro código", validado pelo padrão do contrato. O código escolhido não vai para preferências. Quando o servidor ganhar um adaptador real, o código entra nessa lista; se o servidor passar a listar os provedores, a lista sai.
  - `404 PAYMENT_PROVIDER_NOT_FOUND` aparece como estado esperado, sem tom de erro: no `zeny-front` e na VPS, sem adaptador, é o que a tela mostra (H4).
  - `PAYMENT_REQUEST_INVALID_TRANSITION` e `PAYMENT_REQUEST_NOT_FOUND` ganharam texto local na aba de pedidos; o `ErrorCatalog` fala de "cobrança" e ficou como está, porque a E15 o usa. O texto de `PAYMENT_PROVIDER_SECRET_REQUIRED_FOR_ENVIRONMENT_CHANGE` no catálogo passou a "Informe o segredo do cliente para trocar o ambiente."
  - O segredo do webhook vai para a área de transferência só no clique em "Copiar", com aviso, e não é limpo de lá automaticamente (como o token do agente, E12).
  - O segredo gerado aparece mesmo se a pessoa trocou de provedor durante a geração, com o provedor no título, porque o anterior já deixou de valer.
  - `payments.settings.manage` e `payments.integration.manage` abrem a área "Gestão".
- Dívida:
  - M7: `APPROVAL_REQUIRED` mostra a mensagem do catálogo em vez do diálogo do M1, como as seções FNRH e Impressão. O módulo `payments` do pin não pede aprovação.
  - TDD: a Task 1 escreveu o código do `app` antes dos testes; as Tasks 2 e 3 tiveram vermelho de compilação, não de asserção. A revisora julgou os testes como de comportamento real.
  - O teste de Esc do diálogo do segredo passa, mas não prova que a tecla chega ao diálogo no harness. A troca de provedor com a geração em voo fica bloqueada só na UI.
- Notas para a próxima etapa:
  - A E15 (Pix na conta) usa o provedor desta etapa; no `zeny-front`, sem provedor (H4), o pedido dá `PAYMENT_PIX_NOT_CONFIGURED`.
  - `LivePaymentProvidersCheck` usa o opt-in `ZENY_LIVE_PAYMENTS=1` e as variáveis do administrador do seed, lidas de `<checkout principal>/.server/live-secrets.env` num subshell.
  - Sem ataque do testador: as telas Compose e a troca de provedor com o diálogo do segredo aberto.

---

## E15 — Pix na conta — #concluida

**Objetivo:** na conta da hospedagem (M4), a recepção pede um recebimento por Pix: escolhe o valor (e se é sinal) e mostra ao hóspede o copia e cola, com a validade. A tela acompanha a situação do pedido até o servidor registrar o pagamento na conta. A conta lista os pedidos de recebimento, e quem tem turno aberto aloca um pedido "a alocar" (pago quando não havia turno aberto ou com a conta encerrada).

**Por que agora:** é a primeira forma de recebimento integrada do servidor e o uso do provedor da E14. Chegou com a rodada 5 do M0.

**Dependências:** E14 (o provedor configurado). Exige o servidor fixado em `c942a356df5f` ou depois (M0 E05).

**Escopo:**

- **Pedido:** `POST /api/v1/folios/{folioId}/receipt-requests` (`Idempotency-Key`), com `method = PIX`, valor, sinal e validade, no turno de caixa aberto do usuário.
- **Leitura:** `GET /api/v1/folios/{folioId}/receipt-requests` (cursor, filtro por situação) e `GET …/{receiptRequestId}`, com o subobjeto `pix` (`txid`, copia e cola, validade, situação da cobrança e do envio, `held`).
- **Alocação:** `POST …/{receiptRequestId}/allocate` (`Idempotency-Key`, sem corpo).
- **Permissões:** pedir e alocar com `billing.payments.receive`, ler com `billing.folios.read`.

**Fora de escopo:**

- devolução Pix e reembolso integrado (E16 e E17 do servidor, fora do pin);
- conciliação de divergências (E05 do servidor);
- o QR Code como imagem, se exigir biblioteca nova sem decisão (nota abaixo).

**Critérios de aceite:**

- [ ] No `zeny-front`, sem provedor (H4), pedir um Pix mostra em pt-BR a recusa `PAYMENT_PIX_NOT_CONFIGURED`, e nada muda na conta.
- [ ] Teste do *state holder* com repositório falso: o pedido mostra o copia e cola e a validade. Sem o copia e cola (`requestStatus` `PENDING`, provedor fora do ar), a tela avisa e relê depois. Com `held = true`, a tela não mostra o copia e cola e explica que o pagamento está em conferência.
- [ ] O pedido não muda o saldo da conta até o pagamento ser registrado (`RECORDED`), e o "a alocar" também não entra no saldo.
- [ ] Alocar sem turno aberto mostra `CASHIER_SHIFT_REQUIRED`, e numa conta encerrada mostra `FOLIO_CLOSED` com o caminho da reabertura (M4 E13), em pt-BR. Repetir a alocação depois de erro de rede reaproveita a mesma `Idempotency-Key` (teste).
- [ ] O copia e cola não vai para log, preferências nem disco, e só é copiado por ação explícita (teste do *state holder*).

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Decisões do servidor (M7 E15 dele; captura `ZenyHotelManager - atualização m7-pagamentos-fiscal E15`):
  - o pagamento só nasce confirmado, registrado pelo servidor ao receber a confirmação do provedor, no turno pedido ou no turno aberto de quem pediu;
  - sem turno ou com a conta encerrada, o pedido fica `UNALLOCATED`;
  - cobrança vencida ou recusada não muda o pedido, e a situação vem da cobrança (`chargeStatus`);
  - a repetição do `POST` com a mesma chave devolve a resposta guardada, inclusive o copia e cola, mesmo com a cobrança já paga. A tela relê a situação depois.
- Não há evento SSE do pedido no contrato: a situação vem da leitura. Confira no servidor fixado se o `PaymentSucceeded` publica algo num tópico que o app já assina, como o da conta. Se não, a tela relê com um intervalo enquanto o diálogo está aberto e registra a escolha no handoff.
- O "a alocar" aparece também nas pendências do fechamento (M6 E08). Esta etapa dá o caminho para tratá-lo.
- **QR Code:** o servidor manda só o copia e cola. Mostrar o QR exige gerá-lo no app, com uma biblioteca nova no catálogo. A escolha é do planejador, registrada no handoff, se for uma biblioteca pequena, só JVM e sem rede. Se não houver uma assim, a etapa entrega só o copia e cola, e o QR vira decisão do usuário.
- Partes independentes, para as ondas do plano: a lista e a alocação não dependem do diálogo do pedido.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Sem provedor no `zeny-front` (H4), o caminho feliz não aparece na demo. Ele é provado por teste com repositório falso, e a rodada do M0 antes deste marco reavalia o mock.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29 (`Revisão humana: não`). Entra na `main` depois da tag `inauguracao-2026-12-03` e vai à VPS numa atualização posterior (recorte, "Depois do recorte"). A base (E14) tem a revisão humana pendente.
- Pré-voo: `tools/server-drift.sh` → aditivo (código 11, alvo `1ee60bd00ae7`); o pin `c942a356df5f` não mudou.
- Plano: [`docs/superpowers/plans/2026-11-29-m7-gestao-cadastros-e15.md`](../superpowers/plans/2026-11-29-m7-gestao-cadastros-e15.md), com 3 fatias. A revisão de arquitetura foi dispensada: a etapa não cria nem contraria ADR, não quebra contrato, não muda fronteira e não traz runtime novo (a biblioteca do QR é dependência de código, escolhida pelo planejador conforme a nota da etapa). A revisora confirmou a dispensa contra o diff.
- Commits: `9817c24..` o fechamento, na `roadmap/m7-gestao-cadastros`.
  - Plano: `c0da0dd`.
  - Task 1, `ReceiptRequestsFacade` no `core` e o diálogo "Pedir Pix" (copia e cola, validade, releitura): `c0da0dd..84253fe`.
  - Task 2, seção "Pedidos Pix" na conta (filtro, cursor e "Alocar"): `84253fe..bcb48ce`.
  - Task 3, QR em memória (`io.nayuki:qrcodegen` 1.8.0) e `LiveReceiptRequestsCheck`: `bcb48ce..549dbdf`.
  - Testador de etapa: `fbd20ce`. Emenda do plano: `c4a65d1`. Rodada de correção: `be388a4`, `76fae25`.
- Revisão final (`revisor-seguranca`, opus, `9817c24..549dbdf`): **aprovado com ressalvas, 0 Críticos**, 1 Importante e 11 Menores. O testador de etapa (sonnet) escreveu 15 testes de ataque (respostas tardias, cursor, `held`, chave repetida), todos verdes, sem defeito. Uma rodada de correção tratou:
  - I1: o diálogo relê a lista "Pedidos Pix" ao criar o pedido e quando a releitura chega a `UNALLOCATED`, sem reler a conta (antes, o "a alocar" só aparecia trocando de filtro ou reabrindo a conta).
  - Os Menores M1 (texto grande demais para o QR não derruba a composição; fica só o copia e cola), M2 (`reload()` destrava a alocação depois de um `5xx` guardado), M3 ("Tentar de novo" na falha da primeira página), M6 (KDoc), M7 (o aviso MIT do `qrcodegen` vai no `zeny-desktop.jar`, em `META-INF/third-party-notices/qrcodegen-1.8.0/LICENSE`, exigido pelo `verifyDesktopJar`), M8 (a resposta repetida com a mesma chave é conferida por um `GET` antes de mostrar o copia e cola), M9 (testes de `RECEIPT_REQUEST_NOT_FOUND` e `RECEIPT_REQUEST_METHOD_NOT_SUPPORTED`, e a asserção do teste de preferências que se cumpria sozinha), M10 (o check ao vivo pula fora de endereço local e documenta o turno aberto) e M11 (`PAYMENT_INVALID` só no campo do valor). O M5 (plano desatualizado quanto a `SUCCEEDED`) foi emendado no plano.
  - Sem Crítico, não houve re-revisão: o orquestrador conferiu o I1 no diff da correção.
- Critérios verificados:
  - `PAYMENT_PIX_NOT_CONFIGURED` em pt-BR sem mudar a conta: `PixRequestStateTest.pixNotConfiguredShowsPortugueseAndLeavesTheFolio`. Ao vivo, `LiveReceiptRequestsCheck` contra o `zeny-front` (`ZENY_LIVE_PIX=1`, Recepcionista): a recusa `CASHIER_SHIFT_REQUIRED` vem antes; com o turno aberto (`CX-2026-000001`, fundo zero, deixado aberto), `422 PAYMENT_PIX_NOT_CONFIGURED`, e saldo, pagamentos e lista de pedidos (0) iguais.
  - Copia e cola e validade; `PENDING` sem copia e cola avisa e relê; `held` esconde e explica: `requestShowsCopyAndPasteAndExpiry`, `pendingWithoutCopyAndPasteWarnsAndRereads`, `heldHidesCopyAndPasteAndExplains`, e os ataques do testador (`PixRequestStateAtaqueTest`).
  - Saldo só muda com `RECORDED`, e o "a alocar" não entra: `requestDoesNotRereadTheFolio`, `recordedRereadsTheFolio`, `unallocatedDoesNotRereadTheFolio`, `requestRereadsTheListButNotTheFolio`, `unallocatedRereadsTheListButNotTheFolio`, `ReceiptRequestsStateTest.unallocatedRowDoesNotChangeTheBalance`.
  - Alocar: `CASHIER_SHIFT_REQUIRED` com "Abrir turno", `FOLIO_CLOSED` com o caminho da reabertura, mesma `Idempotency-Key` depois de erro de rede: `allocateShiftRequiredOffersOpenShift`, `allocateFolioClosedShowsReopenPath`, `allocateNetworkFailureRetryReusesTheKey`, `doubleClickAllocatesOnce` e o ataque do testador com a mesma `Intent`.
  - Copia e cola fora de log, preferências e disco, copiado só por clique: `copyOnlyOnExplicitClickWithNotice`, `closeClearsCopyAndPaste`, `stateToStringHidesCopyAndPaste`, `PixRequestLeakTest` (servidor HTTP real, `java.util.prefs` real, captura de JUL, stdout e stderr), `ReceiptRequestsFacadeTest.toStringHidesCopyAndPaste`; o QR é desenhado em `Canvas`, e o guarda `tests/test_pdf_disk_apis_ataque.sh` cobre `app/src/main`.
  - Gate (`./gradlew build` e `bash tests/run.sh`): verde em `549dbdf` e em `76fae25` (84 arquivos, 0 falhas; 1 com casos pulados, `test_gen_env_ataque.sh`, por falta do `busybox`, de antes desta etapa). Integridade `--base 9817c24`: exit 0, nenhum apontamento, antes e depois da correção. Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1430 pacotes, com o `qrcodegen`), "No issues found".
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - **QR Code com `io.nayuki:qrcodegen` 1.8.0** (MIT, Java puro, sem dependências transitivas, sem rede), só no `app`, desenhado em memória. O aviso MIT vai no JAR. Alternativa: só o copia e cola, sem dependência nova.
  - **Releitura a cada 5 s com o diálogo aberto:** o pin não publica evento de tempo real do pedido nem da cobrança (os tópicos são `rooms`, `housekeeping`, `notifications` e `end-of-day`). Para ao fechar, em `RECORDED` ou `UNALLOCATED`, ou com a cobrança `FAILED` ou `EXPIRED`. `SUCCEEDED` não para: o servidor registra o pedido pelo outbox, depois da cobrança.
  - Fechar o diálogo com o resultado desconhecido relê a conta (M4, aceito): é leitura do servidor, como no recebimento manual.
  - O copia e cola vai para a área de transferência só no clique em "Copiar", com aviso, e não é limpo de lá automaticamente (como o segredo do webhook, E14).
- Dívida:
  - `APPROVAL_REQUIRED` mostra a mensagem do catálogo em vez do diálogo do M1, como na E14 (o `requestReceipt` e o `allocate` do pin não pedem aprovação).
  - TDD: na Task 1, os testes de UI e de vazamento vieram depois do código; na Task 2, o vermelho só veio por mutação. A revisora julgou os testes como de comportamento real.
  - O guarda de disco não barra `FileOutputStream`, `Files.write` nem `ImageIO.write`: "o QR não escreve em disco" se sustenta pela inspeção.
  - O teste do QR compara a matriz com a saída do próprio `QrCode.encodeText`; nenhum leitor real de QR foi usado.
  - A "Inspeção manual contra `zeny-front`" ficou só com o check ao vivo: sem provedor (H4), o caminho feliz não aparece na tela.
- Notas para a próxima etapa:
  - `LiveReceiptRequestsCheck` usa o opt-in `ZENY_LIVE_PIX=1`, a Recepcionista do seed (`ZENY_LIVE_VIEWER_*`) e só roda contra endereço local; deixa um turno de caixa aberto no `zeny-front` (a recriação da regra 5 limpa).
  - Sem ataque do testador: a fachada do `core`, as telas Compose e o QR.
  - O "a alocar" também aparece nas pendências do fechamento (M6 E08); o caminho de alocá-lo é a seção "Pedidos Pix" da conta.

---

## E16 — Conexão HTTPS, pacote de produção e roteiro de inauguração — #concluida

**Objetivo:** o app conecta a um servidor `https://` (hoje `app/src/main/kotlin/com/zeny/desktop/app/login/LoginState.kt` só aceita `http://endereço:porta`), usando a cadeia de confiança padrão do JDK (certificado Let's Encrypt da VPS), e o SSE e os downloads de PDF passam a funcionar por HTTPS. A etapa também gera o pacote de produção e escreve o roteiro de inauguração, a validação no Windows contra a VPS.

**Por que agora:** o servidor de produção fica na VPS, só por HTTPS (D2 do servidor, decidida em 2026-11-27), e a inauguração é em 03/12. É a primeira etapa do recorte de inauguração.

**Dependências:** nenhuma.

**Escopo:**

- Endereço do servidor no login: `https://` aceito e `http://` continua aceito para a rede local; certificado inválido recusado com mensagem clara em pt-BR, sem opção de ignorar.
- O núcleo HTTP, o SSE e os downloads de PDF por HTTPS, com a cadeia de confiança padrão do JDK.
- Pacote de produção (a criar): o JAR do app, as instruções de instalação do JDK 25 nos PCs do hotel e o atalho; sem `demo-seed` e sem servidor Docker local.
- `docs/demo/roteiro-inauguracao.md` (a criar): a validação no Windows contra a VPS, que substitui a lista acumulada da regra 7 do `docs/roadmaps/README.md`. O cenário: login, mapa de UHs ao vivo, reserva manual, check-in com ficha, lançamento, pagamento manual, check-out e fechamento do dia, com os cadastros feitos pelas telas do recorte (e a carga da E17).

**Fora de escopo:** certificado próprio ou CA privada; instalador nativo e atualização automática do app; a configuração do servidor na VPS (M8 E11 do servidor).

**Critérios de aceite:**

- [x] O login aceita um endereço `https://` e continua aceitando `http://` (teste).
- [x] Contra um servidor TLS de teste, a conexão, um evento SSE e o download de um PDF funcionam por HTTPS (teste de conexão).
- [x] Um certificado inválido (autoassinado ou de outro host) é recusado com mensagem clara em pt-BR, sem opção de ignorar (teste).
- [x] O pacote de produção traz o JAR, as instruções do JDK 25 e o atalho, e não traz o `demo-seed` nem arquivos do servidor Docker local (conferência do pacote registrada no handoff).
- [x] `docs/demo/roteiro-inauguracao.md` cobre, passo a passo e contra a VPS, o cenário do escopo.
- [x] Comandos oficiais de build, teste e lint verdes.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Teste de conexão contra o servidor TLS de teste → verde.
- O roteiro é executado pelo usuário no Windows a partir das 12:00 de 03/12, depois da implantação, fora da sessão (não para o lote).

**Revisão humana:** não

**Notas para o plano:**

- Primeira etapa do recorte de inauguração. O servidor TLS de teste vive no próprio teste, sem depender da VPS nem do `zeny-front`; a forma fica para o plano.
- A mensagem de endereço inválido atual (`INVALID_SERVER` em `LoginState.kt`) cita só `http://`.
- O pacote de demo atual (`build/demo-package/`, com o `VERSAO.txt`) é o modelo; o de produção deixa de fora o seed e o servidor Docker.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- PC do hotel com o relógio errado ou com JDK antigo recusa o certificado: as instruções e o roteiro conferem a versão do JDK 25 e a hora do Windows.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-28 (lote 1 do M7, orquestrador). A validação no Windows é o próprio roteiro de inauguração, a partir das 12:00 de 03/12.
- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e16.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e16.md), 3 fatias. Revisão de arquitetura **dispensada** (sem ADR contrariado, contrato público, migração, fronteira de módulo nem peça nova de runtime); a revisora conferiu a dispensa contra o diff e a manteve.
- Commits: `c589a3c..608874e` na `roadmap/m7-gestao-cadastros`, mais o commit de fechamento.
  - Fatia 1 (HTTPS): `cee0580..efb2601`.
  - Fatia 2 (roteiro): `f071031`.
  - Fatia 3 (pacote): `65481f2`.
  - Ajustes do testador em testes dele que fixavam o comportamento antigo: `25d1f17` e `6507f62`.
  - Testador de etapa: `39f88f8` e `19f2e17`.
  - Correção: `968487c..608874e`.
  - Os 5 primeiros SHAs foram reescritos só na mensagem, com as árvores iguais: o trailer `Soul:` estava num parágrafo separado, e o git não o lia.
- Revisão final (`revisor-seguranca`, opus, `c589a3c..6507f62`): **aprovada com ressalvas**, com 0 Críticos, 1 Importante e 6 Menores.
  - O Importante (I1) era a falta de "dado pessoal ou segredo" em `Riscos:` do plano. Foi acrescentado em `54a8010` e levado ao testador de etapa.
  - Corrigidos na rodada única:
    - M1: a mensagem de certificado se perdia no download pelo armazenamento e na busca;
    - M3: a trava anti-bypass não lia o `Zeny.cmd` nem os `build.gradle.kts`;
    - M4: o teste da sonda no login só repassava a mensagem;
    - M5: dois textos da tabela de problemas do roteiro não batiam com a tela;
    - M6: a premissa "servidor sem TLS" do design §3.
  - O M2 ficou como dívida (abaixo).
  - Integridade (`check_test_integrity.py --base c589a3c`, HEAD `608874e`): exit 1, com 4 `ASSERCAO_REMOVIDA`, todas julgadas justificadas pela revisora. Três são as mensagens antigas trocadas pela spec, mantida a igualdade exata. A quarta é a contagem do README, que passou de 7 para 8 linhas, com um assert novo da linha.
  - Scanner: `osv-scanner` 2.7.1 sobre os 6 `gradle.lockfile` (1429 pacotes), com "No issues found". Nenhuma dependência mudou.
- Testador de etapa (`39f88f8`, `19f2e17`):
  - Sem defeito: não há bypass de TLS, o redirecionamento (302 e de https para http) não é seguido nem vaza `Authorization`, e o pacote tem só os 5 arquivos.
  - D1, corrigido: certificado inválido no armazenamento mostrava a mensagem genérica (o mesmo problema do M1).
  - D2, corrigido: um `.env.local` passava pela salvaguarda do pacote.
  - Não atacado: hardlink de uma origem para um segredo, inspeção do JAR em busca de `.env`, o `app` e mutantes.
- Critérios verificados. Gate em `608874e`: `./gradlew build` com BUILD SUCCESSFUL em 11m9s, e `bash tests/run.sh` com 80 arquivos e 0 falhas. Um arquivo teve casos pulados: o `test_gen_env_ataque.sh`, que já pulava antes, por falta de busybox.
  - [x] `https://` e `http://` no login: `LoginStateTest.httpsAddressesAreAcceptedWithoutPort` (com e sem porta e com `/` final; endereço com caminho é recusado).
  - [x] Conexão, SSE e PDF por HTTPS contra o servidor TLS de teste, que é o `HttpsServer` do JDK com certificados gerados pelo `keytool` no teste: `HttpsConnectionTest.apiCallWorksOverHttps`, `sseEventArrivesOverHttps` e `pdfDownloadWorksOverHttps`, mais o `HttpsConnectionAtaqueTest`.
  - [x] Certificado inválido recusado com a mensagem em pt-BR e sem opção de ignorar:
    - `selfSignedCertificateIsRefusedByTheDefaultChain`, com o `Java.create()` de produção;
    - `certificateForAnotherHostIsRefused` e `expiredCertificateIsRefusedWithTheCertificateMessage`;
    - `ServerProbeTest.probeReportsTheCertificateMessage` e `HttpsStorageCertificateTest`;
    - `NoCertificateBypassTest`, que barra `TrustManager`, `HostnameVerifier`, `SSLContext` e semelhantes nos fontes de produção e nos `build.gradle.kts`.
  - [x] Pacote de produção: `bash tools/prod-package/package.sh` → `build/prod-package/` do checkout principal. Testes: `tests/test_prod_package.sh` e `tests/test_prod_package_ataque.sh`. Conferência do pacote real, gerado com o JAR real em `65481f2` (68 MB):
    - `LEIA-ME.md`;
    - `VERSAO.txt`, com `front_commit`, `front_dirty=false`, `server_commit=c942a35…` e o sha256 do JAR;
    - `Zeny.cmd`, em CRLF;
    - `app/zeny-desktop.jar`;
    - `roteiro-inauguracao.md`;
    - e nada de `demo-seed`, `server/`, `compose`, `.env` ou `roteiro-m*`.
  - [x] Roteiro [`docs/demo/roteiro-inauguracao.md`](../demo/roteiro-inauguracao.md), conferido por `tests/test_roteiro_inauguracao.sh`. Cobre:
    - os pré-requisitos (JDK 25 e a data e a hora do Windows), a instalação e o login por `https://`;
    - os cadastros iniciais e o mapa ao vivo;
    - a reserva, o check-in com ficha, o lançamento, o pagamento e o check-out;
    - o fechamento do dia e os problemas comuns.
  - [x] Build, teste e lint oficiais verdes (o gate acima).
- Dívida:
  - M2, em `core/.../error/ApiError.kt`: todo `SSLHandshakeException` vira a mensagem de certificado, inclusive o handshake interrompido por proxy, firewall ou cifra incompatível. O usuário é mandado conferir a data e a hora sem motivo, mas a conexão continua recusada.
  - O SSE, diante de uma falha permanente de certificado, segue a política de reconexão de sempre, que a etapa não mudou.
- Decisões para o usuário (já tomadas pela opção recomendada e revisáveis):
  - **Mensagem de certificado para todo `SSLHandshakeException` (M2).**
    - A favor: nenhuma falha real de certificado fica com a mensagem genérica.
    - Contra: a dica de data e hora engana quando a falha é da rede.
    - Para reverter: exigir `CertificateException`, `CertPathValidatorException` ou `SSLPeerUnverifiedException` na cadeia de causas.
  - **`http://` continua aceito para qualquer host.** É o que a spec pede, para a rede local. Um `http://` digitado para a VPS mandaria a senha em claro, mas a VPS só responde por HTTPS. Uma melhoria possível é avisar quando o host com `http://` não é da rede local.
  - **`Zeny.cmd` fica em LF no repositório, e o `package.sh` o converte para CRLF.** Não foi criada a regra `*.cmd` no `.gitattributes`, para preservar a lista fechada de `tests/test_gitattributes_ataque.sh`. Um `.cmd` copiado direto do repositório sairia em LF.
  - **Fechamento do dia no ensaio geral.** O roteiro avisa que o fechamento manual avança a data operacional da VPS. Ele também só fecha o dia no ensaio, com dados de ensaio e antes da carga real. Falta decidir com o servidor (M8 E11 dele) se o ensaio geral roda no banco de produção, que depois teria de ser recriado, ou num banco separado.
  - **A URL direta ao armazenamento aceita `http://`.** É uma decisão anterior (a foto do checklist, no M6). Na VPS, o `ZENY_STORAGE_PUBLIC_ENDPOINT` precisa ser `https://`, para a assinatura não trafegar em claro. Isso fica na configuração do servidor.
- Notas para a próxima etapa:
  - A seção "Cadastros iniciais" do `roteiro-inauguracao.md` tem uma linha por etapa do recorte (E06, E01, E02, E03, E05, E07) e uma para a carga da E17. Cada etapa, ao concluir, troca na sua linha o "quando concluída" pela tela real.
  - O `build/prod-package/` atual saiu de `65481f2`. Em 03/12, gere de novo a partir da `main` com o gate verde (`./gradlew :app:desktopJar` e `bash tools/prod-package/package.sh`) e confira o `VERSAO.txt` (`front_dirty=false`).
  - O `demo-seed` (`SeedArgs.kt:31`) ainda tem a mensagem antiga de endereço ("Use http://endereço:porta."). O seed não vai ao pacote de produção. A E17 (carga contra a VPS por `https://`) deve conferir se a CLI dela aceita e cita `https://`.
  - O núcleo HTTP já fala HTTPS com a cadeia padrão do JDK. Para testes de TLS, há o servidor de teste em `TestTlsServer.kt` (`core/src/test/.../http/`).

---

## E18 — Correções da verificação de 28/11 — #concluida

**Objetivo:** corrigir os três defeitos Importantes e as lacunas do roteiro e do pacote achados na verificação independente de 2026-11-28 (sobre a `main` em `34ed598`, intervalo `e042c89..34ed598`), antes da tag de inauguração.

**Por que agora:** o código está na `main` e vai para o hotel em 03/12. Um defeito pode mandar a senha sem criptografia, e os outros escondem a virada do dia.

**Dependências:** nenhuma.

**Escopo:**

- Fechamento do dia: trocar de área durante a chamada de fechar não pode cancelá-la sem aviso. A chamada roda no escopo da sessão ou, se cancelada, registra resultado desconhecido, e a tela avisa ao voltar. A verificação apontou `endofday/EndOfDayWrites.kt:106`, com o escopo da área de `EndOfDayScreen.kt:87`.
- Endereço do servidor: `http://` é aceito só para endereço privado (`localhost`, `127.0.0.0/8`, `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16` e nomes `.local`). Para outro host, a tela recusa e pede `https://`. A verificação apontou `core/config/ServerUrl.kt:17`.
- Virada do dia sem `endofday.runs.read`: a data operacional é relida ao entrar na área e quando chega tarefa de data mais nova. Assim, a Governanta não publica o plano de um dia já fechado. A verificação apontou `shell/ShellState.kt:256` e `HousekeepingTasksState.kt:212,379`.
- Menores:
  - a derivação de plano não aceita `0.500` como R$ 500 (`RatePlanDerivationState.kt:25`);
  - a lista de tarefas não volta às primeiras 50 ao recarregar sozinha (`HousekeepingTasksState.kt:287`).
- `docs/demo/roteiro-inauguracao.md`:
  - plano B se E05, E07 ou E17 não fecharem;
  - como limpar ou recriar o banco da VPS depois do ensaio geral e qual data operacional ela deve ter na abertura real, remetendo ao procedimento do servidor (`docs/operacao/implantacao.md` do servidor; se ele não cobrir, registrar o pedido `PF-NN`);
  - em "Problemas comuns": o mapa que não atualiza (SSE no proxy) e a troca do JAR numa versão nova;
  - como outra pessoa muda o status da UH na seção 5;
  - o que fazer com pendência da FNRH que não se resolve na seção 11.
- `Zeny.cmd`: mensagem clara quando falta `javaw`, e preferência pelo JDK 25 sobre um Java antigo no `PATH`.

**Fora de escopo:** os Menores da "Dívida" de E16, E06, E01 e E02 que a verificação não citou; mudar o ambiente `zeny-front`.

**Critérios de aceite:**

- [x] Teste: trocar de área durante o fechar não perde o resultado; a tela mostra o resultado, ou o resultado desconhecido, ao voltar.
- [x] Teste: `http://192.168.0.10:8088` e `http://localhost:8088` são aceitos, `http://hotel.exemplo.com` é recusado com a mensagem, e `https://` continua aceito.
- [x] Teste: usuário sem `endofday.runs.read` vê a data nova depois da virada, ao entrar na área ou ao chegar tarefa de data mais nova.
- [x] Teste: `0.500` não vira 500 na derivação.
- [x] O roteiro e o `Zeny.cmd` trazem cada item do escopo (inspeção do diff).
- [x] Gate do projeto verde.

**Validação obrigatória:**

- Gate do projeto (linha "gate do projeto" do `CLAUDE.md`) → verde.

**Revisão humana:** não

**Notas para o plano:** `Riscos:` inclui autenticação ou autorização, porque o `http://` leva a senha. Os achados e as linhas vêm do relatório da verificação de 2026-11-28; confira as linhas no código atual antes de planejar.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Recusar `http://` fora da rede local pode quebrar quem testa com IP público sem TLS: a mensagem explica e o roteiro cita.

**Evidências e handoff:**

- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e18.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e18.md). Revisão de arquitetura dispensada (sem ADR, contrato, migração, fronteira nem peça de runtime; a §6.3 do design já previa `http://` só na rede local); a revisão final confirmou a dispensa contra o diff.
- Commits: `bb62196..` (MERGE_BASE `bb62196`, depois do plano), na `roadmap/m7-gestao-cadastros`:
  - Task 1 (conexão): `f727bce` (`Zeny.cmd`), `35613a0` (roteiro e PF-09), `399ee60` (`ServerUrl.check` no login e no resolvedor), `f50b04a` (nome `PLAIN_HTTP_OUTSIDE_LAN`, para o teste-trava contra bypass de certificado); testador `9431d20` (hosts `.local` nos testes de ataque que esperavam `http://` público aceito).
  - Task 2 (fechamento na sessão): `b17748a`.
  - Task 3 (data, derivação, páginas): `0946cd5`, `2844981`, `ec25a82`.
  - Testador de etapa: `957cc04` (25 casos em 5 arquivos e `tests/test_zeny_cmd_ataque.sh`, todos verdes, nenhum defeito).
  - Correção da revisão final: `54f512a`, `72a5ade`, `fe236ba`, `070c4eb` (desenvolvedor); `d0dc1e0`, `d7f44bc` (testador).
- Revisão final (`revisor-seguranca`, opus, sobre `bb62196..20784a2`): 0 Críticos, 2 Importantes, 7 Menores. Corrigidos na rodada única: I1 (seis ataques ao `.env` que passavam sem testar o parser, agora com hosts `.local`), I2 (a ligação casca ← governança ganhou teste de UI, `HousekeepingNewerDateShellAtaqueTest`, confirmado por mutação), M1 (o login trata o resultado inteiro do `check`, e o `AppController.login` recusa `http://` fora da rede local sem conectar), M2 (a recarga das páginas tem limite) e M4 (plano B com o login próprio do gerente). Sem Crítico, sem re-revisão; o orquestrador conferiu no diff que cada Importante foi tratado.
- Gate: `./gradlew build` + `bash tests/run.sh` verde no HEAD integrado (linhas-chave no relatório do lote). Scanner: `osv-scanner` 2.7.1 (`scan source --no-ignore -r .`) sobre os 6 `gradle.lockfile` (1429 pacotes), "No issues found"; nenhuma dependência mudou. Integridade (`--base bb62196`): exit 1, só `ASSERCAO_REMOVIDA` de troca de host para `.local` (mudança deliberada de contrato) e do teste próprio do "Atualizar" (asserções mais fortes), todos justificados pela revisora.
- Critérios verificados:
  - [x] Trocar de área durante o fechar não perde o resultado nem o desconhecido: `EndOfDayShellTest` (`leavingTheAreaKeepsTheStartResult`, `leavingTheAreaKeepsTheUnknownOutcome`, `leavingTheAreaKeepsTheResumeResult`, `returningWhileInFlightDoesNotResend`, `sessionEndDropsThePendingWrite`) e `EndOfDaySessionAtaqueTest`.
  - [x] `http://192.168.0.10:8088` e `http://localhost:8088` aceitos, `http://hotel.exemplo.com` recusado com "Endereço sem criptografia fora da rede local. Use https://endereço.", `https://` aceito: `ServerUrlTest`, `LoginStateTest`, `ServerUrlPlainHttpAttackTest`, `LoginPlainHttpAtaqueTest`, `AppControllerTest::plainHttpOutsideLanIsRefusedWithoutConnecting`.
  - [x] Sem `endofday.runs.read`, a data nova aparece ao entrar na área ou ao chegar tarefa de data mais nova: `ShellStateTest::selectingAnAreaRereadsTheBusinessDate`, `staleBusinessDateReadDoesNotWin`, `HousekeepingTasksStateTest::newerTaskDateRereadsTheBusinessDate`, `planOfAClosedDayIsNotPublished`, `HousekeepingNewerDateShellAtaqueTest`.
  - [x] `0.500` não vira 500: `RatePlanDerivationStateTest::leadingZeroThousandsIsRefused`, `DerivationAmountAtaqueTest`.
  - [x] Roteiro e `Zeny.cmd` com cada item do escopo: inspeção do diff pela revisora; `tests/test_roteiro_inauguracao.sh`, `tests/test_prod_package.sh`, `tests/test_zeny_cmd_ataque.sh`.
  - [x] Gate do projeto verde.
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - **`http://` público recusado só no app, não no `demo-seed`** (R3): a regra fica em `ServerUrl.check`, aplicada no login, no `AppController.login` e no endereço inicial; o `ServerUrl.parse` segue estrutural, e o `demo-seed` e o `smokeTest` (ferramentas de desenvolvimento, fora do pacote de produção) ainda aceitam `http://` para qualquer host. Contra: um ponto de entrada novo de endereço precisa lembrar do `check` (a defesa no `AppController` cobre o login).
  - **`http://[::1]` aceito como loopback** (R4), além da lista da spec. Nomes de rótulo único (`http://RECEPCAO-PC:8088`), CGNAT/Tailscale (`100.64.0.0/10`) e IPv6 ULA ficam recusados pela lista fechada; se o hotel usar um deles sem TLS, a lista precisa crescer.
  - **"Atualizar" manual também mantém as páginas carregadas** (R6), como a recarga automática.
  - **Plano B do roteiro com o login próprio do gerente** (R8), nunca o do administrador. O roteiro não diz como esse login é criado sem a E05 e sem a carga: depende de E05 ou E17.
  - **PF-09** registrado (limpar o banco da VPS depois do ensaio e a data operacional da abertura); a captura está na Inbox do brain. Até a resposta, o responsável pelo servidor decide como limpar.
- Dívida (Menores abertos, não bloqueiam):
  - M3 `tools/prod-package/Zeny.cmd`: não testado em Windows real (`chcp 65001`, ordem do `for /d` entre `jdk-25.*`, `where javaw` na pasta atual). Testar no PC do hotel antes de 03/12 nos três cenários (Temurin, só `JAVA_HOME`, sem Java).
  - M5 janela de um GET no "Publicar" do plano da governança; o servidor recusa com `422 ASSIGNMENT_PLAN_DATE_INVALID`. Observação do testador: sem evento de tarefa, a virada só aparece ao trocar de área.
  - M6 a confirmação aberta de "Fechar o dia" reaparece ao voltar à área (segura: a data é relida antes do envio).
  - M7 valor fixo da derivação aceita `0001` (observação do testador).
- Notas para a próxima etapa: a escrita do fechamento vive em `EndOfDaySession` (criada no `SessionShell` de `AppRoot.kt`, junto da aprovação), e a governança avisa a casca da data nova por `onNewerBusinessDate`. Testes que usam `http://<host>` no login ou no resolvedor precisam de host da rede local (`*.local`). O gate roda `detektTest`: o trio da verificação rápida (`detekt`) não o cobre.

---

## E17 — Carga inicial de implantação — #concluida

**Objetivo:** carregar pela API, a partir de um arquivo que o usuário preenche (modelo gerado pela etapa), a configuração que ainda não tem tela no recorte de inauguração: tipos de limpeza, modelos de checklist mínimos, setores, departamentos e turnos mínimos e o que mais a governança automática precisar para funcionar. Na linha de corte, também usuários e roles (se a E05 não estiver concluída) e pontos de caixa e códigos de lançamento (se a E07 não estiver concluída).

**Por que agora:** as telas desses cadastros (E08, E09, E13) ficam para depois da inauguração, e sem eles a governança automática não funciona no hotel real; o `demo-seed` só cria o catálogo fictício.

**Dependências:** nenhuma dentro do roadmap.

**Escopo:**

- Ferramenta de carga (a criar) que reaproveita a infraestrutura do `demo-seed`, sem o catálogo fictício.
- Modelo do arquivo de carga gerado pela ferramenta, com o que o usuário preenche.
- Validação do arquivo inteiro antes da primeira escrita.
- Execução contra a VPS com o admin do `.env`.

**Fora de escopo:** o catálogo fictício e as reservas da demo; o que tem tela no recorte e foi concluído (hotel, UHs, tarifas e, se concluídas, a E05 e a E07); a recriação do ambiente.

**Critérios de aceite:**

- [x] A carga é idempotente: rodar duas vezes com o mesmo arquivo não duplica nada (teste).
- [x] O arquivo inválido é recusado, com os erros listados, antes de qualquer escrita (teste).
- [x] A carga roda contra a VPS com o admin do `.env`; na sessão, isso se prova contra o `zeny-front` sem o `demo-seed`, e a senha do admin não vai para log nem para o arquivo de carga.
- [x] Depois da carga num ambiente sem o `demo-seed`, o fechamento do dia gera as tarefas de governança da nova data (teste ou execução registrada no handoff).
- [x] Comandos oficiais de build, teste e lint verdes.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Carga duas vezes contra o `zeny-front` recriado sem o `demo-seed` → sem duplicata.

**Revisão humana:** não

**Notas para o plano:**

- Recorte de inauguração: a E17 vem antes da E05 e da E07 na ordem do recorte, então o arquivo já traz usuários e roles e pontos de caixa e códigos de lançamento como seções opcionais. Na linha de corte, o usuário preenche só as das etapas não concluídas.
- O que a governança automática exige (tipos de limpeza com créditos, modelos de checklist, faxinas) se confere no contrato do commit fixado e nas notas da E13 e da M6 E09.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Carga parcial por falha no meio: a validação prévia e a idempotência deixam rodar de novo até completar.

**Evidências e handoff:**

- Plano: [`docs/superpowers/plans/2026-11-28-m7-gestao-cadastros-e17.md`](../superpowers/plans/2026-11-28-m7-gestao-cadastros-e17.md). Revisão de arquitetura obrigatória (ferramenta real de produção dentro do `demo-seed` e formato de arquivo novo): aprovado com notas, 0 C, 9 I e 12 M, todos aplicados no plano.
- Commits: `a29c500..ef743d6` na `roadmap/m7-gestao-cadastros`. Task 1 (arquivo, leitura estrita, modelo e linha de comando) `a29c500..0738c69`; Task 2 (execução, idempotência e governança, com a verificação ao vivo) `0738c69..b4e6f15`; Task 3 (acesso, pessoal, financeiro e o guia `docs/implantacao/carga-inicial.md`) `b4e6f15..51deb1f`; gate e documentos `51deb1f..c1d784c`; testador de etapa `c1d784c..80405c2`; rodada de correção `80405c2..ef743d6`.
- Revisão final (`revisor-seguranca`, opus, `a29c500..c1d784c`): **aprovado com ressalvas, 0 Críticos**, 3 Importantes e 7 Menores. O testador de etapa (opus/high) deixou 5 testes vermelhos de propósito (3 defeitos: controle cru aceito em texto, chave desconhecida gigante ecoada no erro, taxa de serviço fora de `CHARGE` recusada só na fase 3). Uma rodada de correção tratou os 3 defeitos, os 3 Importantes e M1–M5:
  - I1: as regras da taxa de serviço na fase 1; na fase 2, a leitura de `GET /permissions`, com a recusa, sem escrita, de permissão ou chave de limite fora do catálogo.
  - I2: o guia ensina `Read-Host -MaskInput` (PS 7.1+) ou `-AsSecureString` com `NetworkCredential` (PS 5.1), e o `tests/test_load_docs.sh` recusa literal atribuído a `$env:ZENY_LOAD_*`.
  - I3: pela via do guia, com uma tabela por item dos campos comparados e não comparados. O código continua sem comparar o conteúdo do modelo, o `lastDoneOn` da faxina e o cargo, o e-mail e o telefone do colaborador: o `lastDoneOn` avança com o uso e daria "diferente" falso.
  - M6 (o `zeny-load.jar` leva o seed inteiro) e M7 (o tipo novo é criado antes do modelo) ficaram como nota.
  - Sem Crítico, não houve re-revisão: o orquestrador conferiu no diff da correção cada Importante.
- Critérios verificados:
  - Idempotência: testes do `LoadRunner*` e, ao vivo (Task 2, `zeny-front` recriado sem o seed), a 2ª carga deu "já existia" em todos os itens.
  - Arquivo inválido recusado antes de escrever: `LoadFileReader*Test`, `LoadRunnerAccessTest` (zero escritas) e, ao vivo em `ef743d6`, o `--check` recusou a concessão `nao.existe.read` com `$.roles[0].grants[1].permission`, exit 1, e aceitou o modelo gerado, exit 0.
  - Contra o servidor sem o seed: `LiveLoadCheck` verde (Task 2). A senha do admin não aparece na saída nem no arquivo: testes de redação, e o valor real não apareceu na saída do `--check`.
  - Fechamento do dia: completou num ambiente sem o seed e gerou 1 tarefa `SCHEDULED` em 2026-11-29, a da faxina carregada. O ambiente foi restaurado com o `demo-seed` (7,5 s).
  - Gate: verde no HEAD do fechamento, com o resultado na mensagem do merge na `main`. Integridade `--base a29c500`: exit 0 (`SEM_SOUL` em `09660dd` e `c1d784c`, documentos do orquestrador, justificados). Scanner: `osv-scanner` 2.7.1, 6 lockfiles e 1429 pacotes, "No issues found".
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis):
  - A carga vive como segundo ponto de entrada do `demo-seed` (`zeny-load.jar`, tarefas `load` e `loadJar`), separada do catálogo fictício pela trava `tests/test_load_fence.sh`. Descartados: um módulo novo `deploy-load` e um módulo de infraestrutura comum. O jar leva também o seed, executável por `-cp` (M6).
  - O arquivo é JSON estrito (`version: 1`, chave desconhecida recusada, parser próprio que recusa chave repetida e controle cru). Os campos com padrão são obrigatórios no arquivo (ADR 0014).
  - As senhas provisórias e os PINs dos usuários vêm de variáveis `ZENY_LOAD_USER_*` nomeadas no arquivo, exigidas só para o usuário novo.
  - Atualização de existentes: só os tipos de limpeza (créditos mesclados, nunca removidos, e vínculo de modelo). O `PUT` vale também em tipo inativo, sem reativá-lo ("atualizado (inativo)"). Os outros itens existentes ficam como estão.
  - O `--check` exige sessão (confere as referências e o catálogo de permissões) e precisa de `iam.permissions.read` no administrador quando o arquivo tem roles.
  - O gate rodou mais de duas vezes nesta etapa: duas falhas só de lint e de documentação foram corrigidas em vez de bloquear a etapa antes da linha de corte.
- Notas para a próxima etapa:
  - A E05 e a E07 (próximas do recorte) podem reaproveitar as regras locais já escritas: a taxa de serviço em `AccessFinanceSections` e as concessões contra `GET /permissions` em `AccessFinanceResolution`.
  - O que não ficar pronto delas na linha de corte vai pelas seções `roles`, `users`, `cashPoints` e `transactionCodes` do arquivo de carga.
  - A verificação da tarefa do `demo-seed` precisa de `:demo-seed:detektMain :demo-seed:detektTest`, porque o `:demo-seed:detekt` não faz a análise com tipos que o `build` faz.
  - Sem ataque do testador: a senha do admin igual à de um usuário e o `SdkLoadGateway` contra o SDK real além do `SdkLoadGatewayTest`.

---

## E11 — Gate do marco M7 — #pendente

**Objetivo:** o M7 entregue como build testável. O roteiro do M7 mostra a configuração feita só pelo app. Há uma tabela de cobertura do contrato fixado, com cada operação ligada a uma tela ou marcada como do mobile ou do agente de impressão. A definição de pronto é verificada num clone limpo e no Windows.

**Por que agora:** fecha a cobertura do servidor fixado.

**Dependências:** E03, E04, E06, E07, E08, E09, E10, E12, E13, E15, E16, E17, E18.

**Escopo:**

- `docs/demo/roteiro-m7.md` (a criar), acumulando os roteiros anteriores;
- tabela de cobertura do contrato no handoff;
- pacote atualizado;
- verificação num clone limpo.

**Fora de escopo:** funcionalidade nova.

**Critérios de aceite:**

- [ ] Clone limpo: build, teste e lint verdes.
- [ ] O `smokeTest` passa, e o seed roda em menos de 2 minutos.
- [ ] A tabela de cobertura liga cada operação do contrato fixado a uma tela, a "mobile" (`sync`, `push-devices`), a "agente de impressão" (`/print-agents/me/*`) ou a "provedor de pagamento" (`/payments/webhooks/**`).
- [ ] O usuário executou o roteiro no Windows, do jeito que está escrito, e aprovou na parada da etapa.

**Validação obrigatória:**

- Comandos oficiais num clone limpo → verdes.
- O `smokeTest` passa.
- O usuário executou o roteiro.

**Revisão humana:** sim. É o gate do marco e fecha a cobertura do servidor fixado.

**Notas para o plano:** na tabela de cobertura, as 41 operações da tag `housekeeping` (desde o pin `8c563cda0575`) se ligam às telas do M6 (E09 a E11) e desta E13. Os comandos offline `housekeeping.*` e as fontes `housekeeping-tasks` e `housekeeping-inspections` são do `sync`, ou seja, "mobile" ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md)).

Desde o pin `c942a356df5f` (M0 E05), as 13 operações de `maintenance` se ligam à M6 E12, e as 13 de `reporting`, à M6 E08 e à E13. As 8 de `payments` sem o webhook se ligam à E14, as 4 de `receipt-requests`, à E15, e o webhook, a "provedor de pagamento". Os comandos offline `maintenance.*` e a fonte `maintenance-work-orders` são do `sync`. O roteiro do M7 mostra a configuração do provedor e a recusa do Pix sem provedor, salvo se a H4 mudar.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum além dos anteriores.

**Evidências e handoff:**

- Plano: —
- Commits: —
- Revisão final: —
- Critérios verificados: —
- Decisões para o usuário: —
- Notas para a próxima etapa: —

---

## Histórico de revisões

- 2026-11-10 — roadmap criado (`claude --agent arquiteto`).
- 2026-11-13 — análise da rodada 2 do M0 (`claude --agent arquiteto`, servidor `57eb5fac5b8a`). A E10 ganha a fila de envio à FNRH (lista, `retry` e `dismiss`) e a limpeza da credencial. Ficou registrada a ruling de não adotar o WireMock da FNRH no `zeny-front` por ora. Entra a E12 (impressoras, agentes e fila de impressão, com "Enviar à impressora do hotel" nas telas de documento; [ADR 0009](../adr/0009-documentos-pdf-e-impressao.md)), e o gate E11 passa a depender dela e a separar na cobertura as rotas do agente de impressão. O fechamento do dia saiu de "Fora de escopo" e foi para a M6 E08. O marco tem 12 etapas, no limite de referência. Nenhuma tag mudou.
- 2026-11-17 — revogação do processo acelerado ([ADR 0012](../adr/0012-revoga-o-processo-acelerado.md), `claude --agent arquiteto`): a seção "Prompt acelerado" foi removida. O protocolo e o prompt de execução não mudaram, porque já remetem ao orquestrador para o ciclo por tarefa. As etapas E01 a E07, a E10 e a E12 ganharam, em "Notas para o plano", as partes que não dependem uma da outra, para o plano formar ondas; as relações entre cadastros foram conferidas no contrato fixado (`api/openapi.yaml`). Objetivo, escopo e critérios de aceite não mudaram, e nenhuma tag mudou.
- 2026-11-15 — análise da rodada 3 do M0 (`claude --agent arquiteto`, servidor `5e06f16d51ff`). A E10 ganhou a nota do no-show na fila da FNRH (`NO_SHOW` e `REMOTE_NO_SHOW`). Nenhuma tag mudou.
- 2026-11-20 — análise da rodada 4 do M0 (`claude --agent arquiteto`, servidor `8c563cda0575`).
  - Entra a E13 (tipos de limpeza e faxinas programadas), com as 12 operações de configuração da governança, no bloco C. O gate E11 passa a depender dela.
  - O marco tem agora 13 etapas.
  - Objetivo, "Contexto confirmado" e escopo ganharam a configuração da governança, e as tarefas saíram de "Fora de escopo".
  - A E01, a E03, a E07, a E08 e a E09 ganharam a nota dos campos com padrão sempre explícitos ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md), decidido pelo usuário em entrevista).
  - A E05 ganhou as permissões do `housekeeping`, com o aviso do `damages.manage` e o [ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md). A E09 ganhou a escala da camareira, e a E11 ganhou a nota da cobertura.
- 2026-11-26 — análise da rodada 5 do M0 (`claude --agent arquiteto`, servidor `c942a356df5f`). Chegaram os pagamentos integrados da M7 do servidor (E01, E14, E02 e E15 dele), com 13 operações.
  - Entram duas etapas, no bloco D novo: E14 (provedores de pagamento, `Revisão humana: sim`) e E15 (Pix na conta; depende da E14). O gate E11 passa a depender da E15 e a separar na cobertura o webhook Pix, como "provedor de pagamento".
  - O marco tem agora 15 etapas, acima da referência de 12, já agrupadas em blocos. A divisão em dois arquivos fica para o usuário decidir.
  - Nasce a H4 (ruling): o `zeny-front` não liga o `FAKE_PSP` nem cria mock do provedor. A rodada do M0 antes deste marco reavalia, por entrevista se for adotar uma peça de runtime.
  - Objetivo, "Contexto confirmado", escopo, restrições e a definição de pronto ganharam os pagamentos, o webhook fora do desktop e o [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md), decidido pelo usuário em entrevista. A manutenção, os relatórios e a hora prevista saíram de "Fora de escopo" e foram para o M6 (E12 a E14).
  - Nenhuma tag existente mudou.
  - Nenhuma tag mudou.
- 2026-11-27 — **recorte de inauguração** (um hotel real começa a usar o sistema em 2026-12-03, com o servidor na VPS por HTTPS; decisão de prazo do usuário, aplicada pela skill `development-roadmap` no modo atualização). Seção nova "Recorte de inauguração (03/12/2026)": ordem E16, E06, E01, E02, E03, E17, E05, E07, com a linha de corte na noite de 2026-12-01 (o que de E05 e E07 não estiver concluído vira carga na E17), exceção ao pré-requisito (vale o recorte do M6), exceção à regra 3 (a rodada 6 do M0 fica para depois; o front segue em `c942a356df5f`, com o pré-voo valendo) e "Escolha" pela ordem do recorte. Etapas novas, no bloco "Inauguração": **E16** (conexão HTTPS, pacote de produção e roteiro de inauguração) e **E17** (carga inicial de implantação); o gate E11 passa a depender delas, e o marco tem agora 17 etapas. As etapas do recorte (E06, E01, E02, E03, E05, E07) ganharam a nota do recorte em "Notas para o plano", sem mudar o escopo. Protocolo e prompt alinhados ao novo ciclo das souls (sem revisão por fatia, revisão de arquitetura numa rodada só quando a etapa cria ou contraria ADR, muda fronteira de módulo ou traz peça nova de runtime, testador só com `Riscos:`, uma rodada de correção no fim, uma etapa por sessão). Nenhuma etapa renumerada; nenhuma tag existente mudou.
- 2026-11-27 — **prazo da build** (correção do usuário no mesmo dia): a implantação na VPS começa em qui 03/12, com a build entregue até as 12:00. A execução vai até qua 02/12, e a linha de corte passa para a noite de qua 02/12. A manhã de 03/12 fica só para integrar o lote em andamento e gerar a build. A implantação, o smoke test, o cadastro dos dados reais, a validação no Windows e o ensaio geral ficam com o usuário, a partir das 12:00 de 03/12. Tags inalteradas.
- 2026-11-28 — **lote 1 do M7** (orquestrador): a E16 (conexão HTTPS, pacote de produção e roteiro de inauguração), a primeira do recorte, fechou `#concluida`. A revisão final saiu com 0 Críticos. Pré-voo: aditivo (código 11, alvo `8b8917d5089d`), sem trocar o pin. A próxima do recorte é a E06.
- 2026-11-28 — **lote 3 do M7** (orquestrador, não interativo): a E01 (UHs, tipos, áreas e características) fechou `#concluida`. A revisão final bloqueou com 1 Crítico (escolhas velhas entre as abas), corrigido na rodada única; a re-revisão escopada aprovou com ressalvas, com 0 Críticos. Pré-voo: aditivo (código 11, alvo `e252453f2df3`), sem trocar o pin. A próxima do recorte é a E02.
- 2026-11-28 — **lote 4 do M7** (orquestrador, não interativo): a E02 (temporadas, planos e derivação) fechou `#concluida`. A revisão final bloqueou com 1 Crítico (o "Recarregar" do `412` da derivação adiantava o `ETag` do formulário do plano e permitia desfazer a alteração de outro usuário), corrigido na rodada única com os 2 Importantes; a re-revisão escopada aprovou com ressalvas, com 0 Críticos. Pré-voo: aditivo (código 11), sem trocar o pin. A próxima do recorte é a E03.
- 2026-11-28 — **lote 5 do M7** (orquestrador, não interativo): a E03 (preços, restrições e políticas) fechou `#concluida`, com os pacotes como resíduo (dependem dos códigos de lançamento da E07). A revisão final bloqueou com 1 Crítico (faixa de criança vazia ia com `amount` nulo, que o servidor recusa), corrigido na rodada única; a re-revisão escopada aprovou com ressalvas, com 0 Críticos. Pré-voo: aditivo (código 11, alvo `ab320503d1fa`), sem trocar o pin. A próxima do recorte é a E17.
- 2026-11-28 — **segunda leva do recorte de inauguração** (decisões do usuário): etapa nova **E18** (correções da verificação de 28/11), logo depois da E03 na ordem do recorte; a **E04** entra no fim do recorte (captação de grupos); os pacotes deixados pela E03 entram na E07; a build de 03/12 sai da tag `inauguracao-2026-12-03`; depois do recorte, antes de 03/12, seguem E10, E13, E08, E09, E12, E14 e E15, que vão à VPS numa atualização posterior. Tags inalteradas.
- 2026-11-28 — **lote 6 do M7** (orquestrador, não interativo): a E18 (correções da verificação de 28/11) fechou `#concluida`. A revisão final aprovou com ressalvas (0 Críticos, 2 Importantes de teste e 7 Menores); os Importantes e três Menores foram corrigidos na rodada única. `http://` passa a valer só para a rede local no app; o `demo-seed` fica fora (decisão revisável no handoff). Pedido PF-09 ao servidor (limpar o banco da VPS depois do ensaio). Pré-voo: aditivo (código 11, alvo `e87166751a7e`), sem trocar o pin. A próxima do recorte é a E17.
- 2026-11-28 — **lote 7 do M7** (orquestrador, não interativo): a E17 (carga inicial de implantação) fechou `#concluida`, retomada duas vezes depois de sessões encerradas no meio da rodada de correção. A revisão final aprovou com ressalvas (0 Críticos), e a rodada única corrigiu os 3 defeitos do testador, os 3 Importantes e 5 Menores. Pré-voo: aditivo (código 11), sem trocar o pin. A próxima do recorte é a E05.
- 2026-11-28 — **lote 8 do M7** (orquestrador, não interativo): a E05 (usuários, roles e sessões) fechou `#concluida`, com a revisão humana pendente: a inspeção com duas sessões fica com o usuário. A revisão final aprovou com ressalvas (0 Críticos), e a rodada única corrigiu os 2 Importantes, os 3 Menores e o defeito do testador. Pré-voo: aditivo (código 11), sem trocar o pin. A próxima do recorte é a E07.
- 2026-11-28 — **lote 9 do M7** (orquestrador, não interativo): a E07 (financeiro: caixas, códigos, pacotes e roteamento) fechou `#concluida`, com os pacotes que a E03 deixou. A revisão final aprovou com ressalvas (0 Críticos); a rodada única corrigiu o Importante (roteiro do check-out com a conta da empresa) e 6 Menores; o testador de etapa não achou defeito. A inspeção ao vivo fica com o usuário, no roteiro de inauguração. Pré-voo: aditivo (código 11, alvo `ac3b30835d9e`), sem trocar o pin. A próxima do recorte é a E04.
- 2026-11-28 — **lote 11 do M7** (orquestrador, não interativo), sem etapa. Com a E04, o recorte do M7 está concluído. As etapas de "Depois do recorte, antes de 03/12" (E10 em diante) só entram na `main` depois da tag `inauguracao-2026-12-03`, e a tag depende da segunda leva do M6 (E13, E14 e E12), toda `#pendente`. Ruling: nenhuma etapa do M7 é elegível para um lote integrado agora, e o lote passa a vez à segunda leva do M6. Opções pesadas:
  - integrar a E10 antes da tag: poria na build de 03/12 o que o usuário mandou para uma atualização posterior;
  - executar a E10 sem integrar: encerraria o laço do `rodar_lotes.sh` com `parado` e seguraria a segunda leva do M6, que vai para a build.
  
  Custo, se a ruling estiver errada: a E10 atrasa até a volta do M7 na fila, depois do M6. Pré-voo: aditivo (código 11, alvo `5546f865d391`), sem trocar o pin. Nenhuma tag mudou. **A próxima é a E10, quando a tag existir.** Quem fechar a última etapa da segunda leva do M6 cria a tag.
- 2026-11-29 — **lote da E09 do M7** (orquestrador, não interativo): a E09 (pessoal e montagem da escala) fechou `#concluida`, retomada numa sessão nova depois de a anterior cair no meio do gate pós-correção. A revisão final aprovou com ressalvas (0 Críticos, 3 Importantes, 7 Menores), e a rodada única corrigiu os Importantes e os Menores; gate verde em `d14304a`. Pré-voo da retomada com código 2 (Docker indisponível no WSL), valendo o aditivo (código 11) do início da etapa, com o mesmo alvo `1772346d1985`. A próxima elegível é a E12.
- 2026-11-29 — **lote da E14 do M7** (orquestrador, não interativo): a E14 (provedores de pagamento) fechou `#concluida`, com a revisão humana pendente (`Revisão humana: sim`): o lote para para o usuário conferir a tela de credencial e o segredo do webhook. A revisão final aprovou com ressalvas (0 Críticos, 2 Importantes, 8 Menores), e a rodada única corrigiu os Importantes, 7 Menores e o defeito do testador. Pré-voo: aditivo (código 11), sem trocar o pin. A próxima elegível é a E15.
- 2026-11-29 — **lote da E15 do M7** (orquestrador, não interativo): a E15 (Pix na conta) fechou `#concluida` (`Revisão humana: não`). A revisão final aprovou com ressalvas (0 Críticos, 1 Importante, 11 Menores), o testador de etapa não achou defeito, e a rodada única corrigiu o Importante e 9 Menores. Entrou a dependência `io.nayuki:qrcodegen` 1.8.0 (QR em memória, aviso MIT no JAR). Pré-voo: aditivo (código 11, alvo `1ee60bd00ae7`), sem trocar o pin. Com a E15, todas as etapas do M7 fora do gate estão concluídas. A E11 (gate) tem as dependências concluídas, mas o recorte a deixa para depois da inauguração de 03/12: antes disso, não há etapa elegível neste roadmap.
- 2026-11-30 — regra 9 do README revista pelo usuário (`development-roadmap` em modo atualização): a M0 E06 começa já, e a tag `inauguracao-2026-12-03` acompanha a `main` verde até a linha de corte, com a build de 29/11 na tag `inauguracao-2026-12-03-base`. O item "Tag de inauguração" e a exceção à regra 3 do recorte foram atualizados; as etapas de "Depois do recorte" entram na build de 03/12 quando a tag as alcança. Nenhuma tag de etapa mudou.
- 2026-12-01 — **lote do M7 sem etapa** (orquestrador, não interativo). A única etapa não concluída é o gate E11, com as dependências concluídas, mas o recorte de inauguração o deixa para depois de 03/12 ("Fica para depois da inauguração"). Ruling: nenhuma etapa elegível, e o lote só registra o pré-voo. Opções pesadas: começar a E11 agora anteciparia um gate que pede a execução do roteiro no Windows e a verificação num clone limpo contra um contrato que ainda vai mudar com a rodada 6 do M0, gastando a cota que a M0 E06 e a build de 03/12 usam; esperar custa só adiar o gate até depois da inauguração, como o usuário decidiu. Custo, se a ruling estiver errada: o gate atrasa um lote. Pré-voo: aditivo (código 11, alvo `0da6c62360c3`), sem trocar o pin; o ambiente do servidor mudou (`docker/`), a rever em `tools/server-env/` na próxima rodada do M0. Gate: a `main` estava vermelha em `bash tests/run.sh` (`tests/test_docs_ataque.sh`: o estado do PF-09 em `docs/pedidos-servidor.md` era "entregue (sem citação)", fora do vocabulário, desde a análise da rodada 6, `377a247e`). Ruling: o lote corrigiu só a forma da linha (estado `entregue`; o "sem citação" foi para a coluna do commit de entrega), porque a tag de inauguração só acompanha a `main` verde; se o estado devesse ser outro (por exemplo `aceito`, até a M0 E06 sincronizar o servidor que o contém), a próxima rodada do M0 o ajusta. Nenhuma tag mudou. **A próxima é a E11, depois de 03/12.**
- 2026-12-01 — **tag de inauguração movida** (mesmo lote, regra 9 do README, "Tag de inauguração móvel"): primeiro fechamento de lote desde a regra. A tag `inauguracao-2026-12-03` sai da base `0b007411` e vai para o merge deste lote na `main`, com gate verde (`./gradlew build` e `bash tests/run.sh`), nenhuma etapa `#bloqueada` com código no que ele leva, e o pin `c942a356df5f` ancestral da tag `inauguracao-2026-12-03` do servidor (`2fb1075`). Passam a entrar as M7 E10, E13, E08, E09, E12, E14 e E15. O `docs/demo/roteiro-inauguracao.md` ganhou a subseção "Entrou depois da base" (dentro da seção 4, porque o teste fixa as 12 seções), com os passos de cada uma, e o parágrafo da limpeza do banco passou a citar a seção do servidor que atende o PF-09. **Revisão antes de implantar:** a M7 E14 (provedores de pagamento, `Revisão humana: sim`) entra na tag sem a revisão humana feita; o usuário confere a tela de credencial e o segredo do webhook antes de implantar.
- 2026-12-01 — **segundo lote do M7 sem etapa** (orquestrador, não interativo). A única etapa não concluída continua sendo o gate E11, que o recorte de inauguração deixa para depois de 03/12; vale a ruling do lote anterior de hoje (nenhuma etapa elegível). Pré-voo: aditivo (código 11, pin `db424c51c752` × alvo `2f1b8bf02f05`), ambiente do servidor sem mudanças; pin mantido. A branch `roadmap/m7-gestao-cadastros` foi avançada para a `main` (`c9952ce3`, com a M0 E06 e a M8 E01). **Tag de inauguração movida** (regra 9 do README, "Tag de inauguração móvel"): sai de `f2ca5bd8` (merge da M0 E06) e vai para o merge deste lote na `main`, que leva a M8 E01. Condições: gate do projeto verde no HEAD do lote (o mesmo da árvore do merge), nenhuma etapa `#bloqueada` com código no que ele leva, e o pin `db424c51c752` ancestral da tag `inauguracao-2026-12-03` do servidor (`db424c5`). Ruling: o lote da M8 E01 não moveu a tag porque o prompt do M8 o proíbe e deixou a escolha ao usuário; o prompt deste lote não proíbe, e a regra 9 diz que as etapas do M8 entram na tag pelas mesmas condições. Opções pesadas: mover segue a decisão do usuário de 2026-11-30 e mantém a tag na `main` verde, sem risco para o hotel, porque a M8 E01 não muda código de produção nem o pacote de produção (`git diff f2ca5bd8 c9952ce3 -- app/src/main core/src/main sdk design tools/prod-package` vazio); não mover deixaria a tag atrás da `main` sem motivo das três condições. Custo, se a ruling estiver errada: `git tag -f -a inauguracao-2026-12-03 f2ca5bd8 -m "..."` volta a tag. O `docs/demo/roteiro-inauguracao.md` ganhou, em "Entrou depois da base", a frase da M8 E01 (sem passo novo: o provedor falso nunca vai à VPS). **Revisão antes de implantar:** a M7 E14 (provedores de pagamento) e a M8 E01 (provedor falso, só no ambiente de demonstração) têm `Revisão humana: sim` pendente. Nenhuma tag de etapa mudou. **A próxima é a E11, depois de 03/12.**
