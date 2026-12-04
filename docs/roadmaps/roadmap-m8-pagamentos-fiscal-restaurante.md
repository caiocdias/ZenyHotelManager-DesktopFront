# Roadmap — M8 Pagamentos integrados, fiscal e restaurante

> Arquivo: `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md` · branch de execução: `roadmap/m8-pagamentos-fiscal-restaurante` · criado em 2026-11-30 · última revisão 2026-12-03

> **Pré-requisito:** a etapa mecânica mais recente do M0 (`docs/roadmaps/roadmap-m0-sincronizacao.md`; hoje a **E07**, rodada 7; as etapas E01 a E08 dependiam da E06, rodada 6) precisa estar `#concluida`, ou `#em-andamento` só "Aguardando o Windows", que conta como concluída pela regra 7 do `docs/roadmaps/README.md`. Este marco **não** espera o gate do M7: é a exceção à regra 1 da regra 10 do README (decisão do usuário em 2026-11-28). Se a `main` do servidor avançou além do pin, a rodada seguinte do M0 escreve as próximas etapas deste roadmap.

## Produção

Desde 03/12/2026 o hotel usa a build da tag `inauguracao-2026-12-03`. Até a linha de corte (noite de qua 02/12), a tag acompanha a `main` verde (regra 9 do `docs/roadmaps/README.md`, "Tag de inauguração móvel", decisão do usuário em 2026-11-30), então uma etapa deste marco integrada antes disso pode entrar na build de 03/12. Depois da linha de corte, o que este marco entrega vai à produção numa atualização posterior, nunca pela branch `hotfix/inauguracao`. Regras para a build que leva este marco:

- **Servidor antes do front.** A build que leva a M0 E06 exige o servidor da VPS em `db424c51c752` ou depois. Antes da linha de corte, a condição 3 da tag móvel garante isso: a tag do front só alcança o pin novo quando ele está dentro da tag do servidor. O `VERSAO.txt` do pacote de produção diz o servidor fixado.
- **Leva da rodada 7 (E09 a E16).** A build que leva a M0 E07 exige o servidor da VPS em `28e69a9fb17e` ou depois. Em 2026-12-03, a tag `inauguracao-2026-12-03` do servidor está em `2f1b8bf`, anterior a esse pin. Por isso, essa leva só vai ao hotel numa atualização posterior, com o servidor atualizado antes do front. A E16 escreve as condições.
- **Sem fornecedor, nada muda na tela.** Na VPS, as integrações não homologadas ficam desligadas (M8 E11 do servidor). As ações integradas deste marco só aparecem quando o servidor tem terminal, provedor ou permissão que as habilite. Cada etapa que muda uma tela que o hotel já usa diz isso nos critérios.
- **O provedor falso nunca vai à produção** ([ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md)), nem o simulador do TEF ([ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md)).

## Como usar

1. Inicie uma sessão limpa do Claude Code na raiz do repositório com `claude --agent orquestrador`.
2. Cole o "Prompt de execução". Ele executa 1 etapa por sessão na branch `roadmap/m8-pagamentos-fiscal-restaurante`; cada uma é planejada pelo plugin superpowers e executada pelas souls (subagentes do Second Brain).
3. A execução para para revisão. No fim do lote, o orquestrador integra a branch na `main` com merge local e deixa pronto o `git push origin main`, que fica com você.

Para não parar em cada pedido de permissão, libere antes os comandos de build/teste do projeto nas permissões do Claude Code.

Este roadmap **cresceu por rodada do M0** até a rodada 7: cada análise automática (regra 10 do README) acrescentou etapas com o próximo ID livre, para as operações novas do servidor, na prioridade abaixo. Por decisão do usuário em 2026-12-03, ele **fecha com a E16**: da rodada 8 em diante, as etapas das telas novas vão para um roadmap próprio, o M9 (`docs/roadmaps/prompt-rodada-m0.md`), com a mesma prioridade e o mesmo pré-requisito.

## Objetivo

A recepção recebe e devolve pagamentos pelos meios integrados do servidor: cartão no terminal (Smart POS e TEF), devolução Pix pelo provedor e garantia de reserva com cartão tokenizado. Depois vêm a caução integrada, a NFS-e no check-out e a conciliação, e então o restaurante (PDV, comandas, produção, café da manhã e lançamento no quarto, com a NFC-e), à medida que o servidor os entrega. Tudo é demonstrável no `zeny-front` com o provedor falso do servidor, e nada muda para o hotel enquanto ele não tiver fornecedor.

**Prioridade das etapas** (decisão do usuário em 2026-11-28):

1. o que a recepção usa no dia a dia: caução e pagamento integrado, NFS-e no check-out e conciliação;
2. o restaurante: PDV, comandas, produção, café da manhã e lançamento no quarto, com a NFC-e;
3. o resto.

## Contexto confirmado

- **Base:** M1 a M7 do front. Em especial: a conta, os pagamentos e as cauções (M4 E03, E09 e E10), a reabertura da conta (M4 E13), a aprovação de superior (M1), as pendências do fechamento (M6 E08), os provedores de pagamento e o Pix na conta (M7 E14 e E15, com a seção "Pedidos Pix", o diálogo "Pedir Pix" e a releitura a cada 5 s) e o editor de roles (M7 E05).
- **Servidor fixado:** `db424c51c752`, depois da M0 E06. As operações deste marco existem desde esse pin:

  | Área | Operações | Permissão |
  |---|---|---|
  | Cartão no terminal | `GET /api/v1/card-terminals`; `POST /api/v1/folios/{folioId}/receipt-requests` com `card` (`mode` `TEF` ou `SMART_POS`, `terminal`); `POST …/receipt-requests/{receiptRequestId}/card-result` | `billing.payments.receive` |
  | Cartão nos pagamentos | o subobjeto `card` (`mode`, `chargeStatus`, `held`, `requestStatus`, `terminalId`, `acquirer`, `verification`) nas respostas de `receipt-requests`, de `payments` e da captura da caução | `billing.folios.read` |
  | Devolução pelo provedor | `GET`/`POST /api/v1/folios/{folioId}/refund-requests`, `GET …/{refundRequestId}`, `POST …/{refundRequestId}/allocate`; `refundRequests` em `GET /reports/end-of-day-pending` | pedir com `billing.payments.refund` ou aprovação (limite `maxAmount`); alocar com `billing.payments.refund` |
  | Garantia com cartão | `GET`/`POST /api/v1/reservations/{id}/card-tokens`, `POST …/{tokenId}/remove` | ler com `reservations.reservations.read`; registrar e remover com `reservations.reservations.manage` |
  | LGPD | `GET /api/v1/guests/sensitive-data-purge/simulation` | `guests.purge.simulate` |
  | Fora do desktop | `POST /api/v1/payments/webhooks/{code}/terminal` (`paymentsWebhookToken`), chamado pelo provedor | — |

- **Regras do servidor** (capturas do brain `ZenyHotelManager - atualização m7-pagamentos-fiscal` E03, E16, E17, E18, E19, E20, E21 e E22 e `… m8-restaurante-distribuicao` E16; texto das operações em `api/openapi.yaml`):
  - **Nenhum pagamento nasce no pedido.** O servidor o registra quando o provedor confirma, ou quando o cliente reporta a venda TEF aprovada, no turno de quem pediu ou "a alocar".
  - **TEF em duas fases:** o cliente confirma a venda no terminal só depois de `200 RECORDED`. A operação `card-result` traz a tabela completa de `outcome` e `code`, com o que fazer em cada caso (confirmar, desfazer, repetir com a mesma chave, repetir com chave nova, escalar). A venda TEF fica `UNVERIFIED` até a conciliação.
  - **Smart POS:** a venda é confirmada pela consulta ao provedor, nunca pelo cliente. `held` com `PENDING` é "não cobre de novo"; com `EXPIRED` ou `FAILED` é "o dinheiro pode ter saído".
  - **Devolução Pix:** nenhum reembolso nasce no pedido. A linha de reembolso é registrada quando o provedor confirma. Com `APPROVAL_REQUIRED`, a repetição leva o `X-Approval-Token` e **outra** `Idempotency-Key`.
  - **Token de cartão:** o token vem do componente do provedor; o servidor nunca recebe número de cartão nem CVV, e o token e o titular nunca voltam na resposta do registro. Remover apaga o token e o titular na hora.
  - **Guarda de PAN:** texto que pareça número de cartão nos corpos de pagamento e de conta dá `400 CARD_NUMBER_NOT_ACCEPTED`, sem eco.
  - **Expurgo:** a simulação conta sem escrever e grava a consulta na trilha. A produção nasce em `SIMULATE`.
- **Servidor da rodada 7:** `28e69a9fb17e`, depois da M0 E07. As operações das etapas E09 a E16 existem desde esse pin (análise de 2026-12-03, na seção da M0 E07):

  | Área | Operações | Permissão |
  |---|---|---|
  | Caução por cartão integrada na conta | `GET`/`POST /api/v1/folios/{folioId}/card-authorization-requests`, `GET …/{id}`, `POST …/{id}/capture`, `POST …/{id}/release`; no TEF, `POST …/{id}/card-result` (pré-autorização) e `POST …/{id}/release-result` (liberação), e a captura TEF reportada em `POST …/receipt-requests/{receiptRequestId}/card-result` | ler com `billing.folios.read`; pedir, capturar, liberar e reportar com `billing.payments.receive` |
  | Caução no check-in e no walk-in | o campo opcional `deposit` (`CARD` com `card.mode` e `terminal`, ou `PIX`) em `POST /api/v1/reservations/{id}/check-in` e `POST /api/v1/walk-ins`, e os ids dela na resposta | as do check-in e do walk-in, mais `billing.payments.receive` |
  | Acerto da caução | `POST /api/v1/reservations/{id}/deposit-settlement` (corpo opcional `lateCheckOutFee`) | `frontdesk.stays.checkout` e `billing.payments.receive` |
  | Estorno de cartão | `POST /api/v1/folios/{folioId}/refund-requests` com recebimento Smart POS ou TEF (só total); no TEF, `provider.sending` `CLIENT_REPORT`, `provider.expiresAt` e `POST …/refund-requests/{refundRequestId}/card-result` | pedir com `billing.payments.refund` ou aprovação; reportar com `billing.payments.refund` ou ser quem pediu |
  | Pedidos ao provedor das pré-autorizações | `GET /api/v1/card-authorization-provider-requests`, `POST …/{id}/retry`, `POST …/{id}/dismiss` | `payments.integration.manage` |

- **Regras do servidor da rodada 7** (capturas do brain `ZenyHotelManager - atualização m7-pagamentos-fiscal` E23, E24, E25, E26, E04 e E27; texto das operações em `api/openapi.yaml` do pin):
  - **A caução integrada não muda o saldo** até ser capturada e não exige turno de caixa; a captura exige.
  - **Smart POS:** a captura e a liberação são confirmadas só pela consulta ao provedor. A liberação com envio `FAILED` ou `DISMISSED` segura o acerto e o encerramento da conta até o `retry` ou a conciliação.
  - **TEF:** a pré-autorização, a captura, a liberação e o estorno seguem o contrato de duas fases, cada um com a sua tabela de `outcome` e `code`.
  - **Estorno de cartão:** só total, uma devolução por venda. O "Reembolsar" manual de um recebimento integrado dá `422 REFUND_REQUIRES_PROVIDER`. No TEF, sem reporte até `expiresAt`, o estorno fica `FAILED` (`TEF_REFUND_EXPIRED`), e o valor volta ao reembolsável. O `nsu` do reporte é o do estorno, não o da venda.
  - **Acerto da caução:** é um passo explícito antes do check-out e responde `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` com os ids enquanto algo está pendente. Ele não pede devolução, só a sugere (`refundSuggestions`). O late lançado por ele tem chave, e o check-out com outro valor dá `409 LATE_CHECK_OUT_ALREADY_POSTED`.
  - **Desfazer o check-in** não libera a caução integrada nem o Pix pedidos no check-in.
- **Ambiente:** `zeny-front` pelo ADR 0003 e pelo ADR 0018. O provedor falso entra na E01.
- **Design:** [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../superpowers/specs/2026-11-10-front-desktop-design.md), §6.2; ADRs [0008](../adr/0008-fronteira-core-sdk.md), [0014](../adr/0014-campos-com-padrao-sempre-explicitos.md), [0016](../adr/0016-alteracao-reenvia-o-valor-lido.md), [0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), [0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md) e [0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md).
- **Comandos:** os do `CLAUDE.md` (build, testes, lint, verificação rápida, `smokeTest`, pacote de demonstração e de produção).

## Escopo

**Incluído:** as operações novas da rodada 6 do M0, nas etapas E01 a E08; as da rodada 7 (caução por cartão integrada, acerto da caução, estorno de cartão e pedidos ao provedor das pré-autorizações), nas etapas E09 a E16; e as que as próximas rodadas trouxerem para pagamentos, fiscal e restaurante.

**Fora de escopo** (até o servidor entregar; cada item entra por uma rodada do M0):

- a renovação da caução integrada no fechamento do dia (M7 E28 do servidor, fora do pin `28e69a9fb17e`);
- a caução Pix no check-in e no walk-in, que espera o `PF-12` ([ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 3). Até lá, a caução Pix se faz pelo "Pedir Pix" da conta;
- a conciliação de pagamentos e das pré-autorizações seguras (M7 E05 dele);
- o fiscal: NFS-e da hospedagem no check-out e NFC-e (M7 E06 a E08 dele);
- os adaptadores reais de Pix, adquirente e middleware fiscal (M7 E09 a E11 dele, `#bloqueada` pela Q-05);
- o restaurante: pontos de venda, cardápio, comandas, produção, fechamento de comanda, lançamento no quarto, café da manhã e relatórios (M8 E01 a E06 dele);
- o channel manager (M8 E07 a E09 dele);
- o webhook do terminal, chamado pelo provedor;
- o mobile.

## Restrições e invariantes

- **Regras transversais do design §6.2:** nada de JSON ou `code` cru; enum extensível tolerado (valor desconhecido de `outcome` no TEF é "não confirmar"); uma `Idempotency-Key` por intenção, com as exceções que o contrato descreve (o `card-result` depois de `5xx` e a repetição com aprovação usam chave nova); `ETag` e `If-Match` com `412` tratado; permissões efetivas, com o servidor decidindo.
- **Cartão** ([ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md)): nenhuma tela tem campo de número de cartão ou CVV, nem em demonstração. NSU, autorização, titular e token não vão para log nem para preferências; o token do provedor nunca é mostrado.
- **Provedor falso** ([ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md)): só no `zeny-front`. O pacote de produção não o leva, nem o simulador do TEF.
- **Hotel em produção:** nenhuma etapa muda comportamento que o hotel já usa sem necessidade. As ações integradas só aparecem quando o servidor as habilita (terminal configurado, provedor, permissão), e as que mudam uma tela existente dizem isso nos critérios.
- **Alterações:** `PUT` segue o [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md).
- **Aprovação:** ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- **Fronteira:** as features falam com o servidor só pelo `core` (ADR 0008). O terminal TEF é uma porta do `app` (ADR 0017).
- **Servidor:** é só leitura, e o commit fixado não muda no marco.
- **Idioma:** UI em pt-BR, código em inglês.

## Hipóteses e decisões em aberto

| # | Hipótese ou decisão | Impacto se errada / sem decisão | Etapa afetada |
|---|---|---|---|
| H1 | O protocolo do `FAKE_PSP` (`FakePspWire` e `FakePspTerminalWire` no servidor fixado) é reproduzível com WireMock por stubs e cenários, sem extensão própria, e o mock aprova ou recusa por uma ação documentada | A E01 cresce (extensão ou mock próprio) ou fica `#bloqueada` à espera do mock do servidor (PF-13) | E01 |
| H2 | Os terminais Smart POS de demonstração entram no `zeny-front` por `SPRING_APPLICATION_JSON` ou por arquivo montado, porque por variável de ambiente o Spring minuscula o apelido e derruba o boot (comentário de `zeny.payments.smart-pos.terminals` no `application.yaml` do servidor) | A E01 escolhe outro meio de configurar os terminais | E01 |
| H3 | **Caiu (E04, 2026-12-01):** todo recebimento manual tem intenção `MANUAL`, então `paymentIntentId` vem sempre preenchido; a ação liga ao pedido de recebimento Pix `RECORDED` e o `PF-14` pede o campo. Hipótese original: a resposta de um pagamento permite saber se ele entrou por um provedor integrado: `PaymentResponse.paymentIntentId` é "a intenção de pagamento confirmada que originou o recebimento", e com `method` Pix indicaria o Pix integrado (leitura do contrato, não verificada ao vivo) | Sem isso, a ação "Devolver pelo provedor" aparece em todo pagamento Pix, e a recusa `422 REFUND_REQUEST_NOT_INTEGRATED` manda para o reembolso manual | E04 |
| H4 | Não há evento de tempo real dos pedidos de recebimento e de devolução no pin (como na M7 E15) | As telas releem a cada 5 s com o diálogo aberto, como o "Pedir Pix" | E02, E03, E04 |
| D1 | Fornecedor do cartão, do TEF e da tokenização (Q-05 do servidor, sem decisão). Em 2026-12-03 o usuário confirmou que ainda não há fornecedor: a decisão é do servidor | Sem ele, o TEF real e o registro do token pelo componente não existem. A E03 entrega o simulador, e a E06 fica `#bloqueada` | E03, E06 (bloqueada até decidir) |
| D2 | [ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) e [ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md), tomados pelo arquiteto pela opção recomendada, sem o usuário (rodada automática). **Confirmados pelo usuário em 2026-12-03**, por entrevista | — | E01 a E06 |
| D3 | Leitura do pré-requisito: a etapa mecânica "Aguardando o Windows" conta como concluída (regra 7), como nos marcos anteriores. Tomada pela opção recomendada; **confirmada pelo usuário em 2026-12-03**, por entrevista | — | todas |
| H5 | O protocolo novo do `FAKE_PSP` (a pré-autorização com captura manual, `POST /v1/orders/{id}/capture`, o cancelamento e o estorno da order em `FakePspTerminalWire` do pin `28e69a9fb17e`) cabe no mock WireMock da E01, por stubs e cenários, com uma ação do operador por operação | A E09 cresce (extensão ou mock próprio) ou fica `#bloqueada` à espera do mock do servidor (PF-13) | E09 |
| H6 | Não há evento de tempo real dos pedidos de caução integrada nem do acerto no pin, como na H4 | As telas releem a cada 5 s com o diálogo aberto ou com pedido pendente na conta | E10, E11, E13 |
| H7 | **Confirmada na E11 (2026-12-03)** para a pré-autorização, a captura e a liberação TEF; o estorno fica com a E14. O TEF ligado no servidor do `zeny-front` (`tef.enabled`, ligado na E01) vale também para a pré-autorização, a captura, a liberação e o estorno TEF, sem chave nova (o `application.yaml` do pin só ganhou `pre-authorization-validity` e o horizonte de aviso, com padrão) | A E11 e a E14 ligam outra chave no override do `zeny-front` e registram | E11, E14 |
| D4 | [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md): a porta TEF ganha as operações da caução e do estorno, o acerto só é chamado com caução integrada ou Pix integrado, e a caução do check-in é só por cartão até o `PF-12`. Tomado pelo arquiteto pela opção recomendada, sem o usuário (rodada automática). **Confirmado pelo usuário em 2026-12-03**, por entrevista, junto com o [ADR 0020](../adr/0020-deteccao-do-acerto-da-caucao-no-check-out.md) | — | E10 a E14 |

## Definição global de pronto

- [ ] Comandos oficiais de build, teste e lint verdes.
- [ ] O `smokeTest` passa contra o `zeny-front` recriado, com o provedor falso ligado.
- [ ] Toda operação nova do pin tem tela no app, está numa etapa `#bloqueada` com o motivo, ou está listada como fora do desktop.
- [ ] Roteiro `docs/demo/roteiro-m8.md` (criado na E08 e estendido a cada leva) executado pelo usuário no Windows.
- [ ] O pacote de produção não leva o provedor falso nem o simulador do TEF, e a atualização do hotel tem as condições escritas.

## Protocolo de execução

Vale para toda execução deste roadmap. O planejamento e a execução de cada etapa são feitos pelo plugin superpowers; este protocolo diz como encadear as etapas e manter o roadmap em dia.

**Papéis**

| Papel | Soul | Usa |
|---|---|---|
| Orquestrador | `orquestrador` (a sessão principal, iniciada com `claude --agent orquestrador`) | este protocolo; atualiza tags e handoffs; roda a verificação mecânica dos testes |
| Planejador | `orquestrador` | `superpowers:writing-plans` |
| Implementador | `desenvolvedor` (sonnet medium; opus high na fatia de autenticação, autorização ou valor monetário), um subagente por fatia do plano, em série | `superpowers:subagent-driven-development`, prompt implementer |
| Testador | `testador` (sonnet medium; opus high com risco de autenticação, autorização ou valor monetário), uma vez por etapa, no fim, só quando o plano lista `Riscos:` | testes, sem tocar em código de produção |
| Revisor de plano | `revisor-arquitetura` (opus), uma rodada, só nas etapas que criam ou contrariam ADR, quebram contrato público, fazem migração destrutiva, mudam fronteira de módulo ou trazem peça nova de runtime | revisão do plano antes da execução |
| Revisor final | `revisor-seguranca` (opus), uma vez por etapa | revisão final da `subagent-driven-development` |
| Captura no brain | `brain-escriba` (sonnet) | publica a captura de atualização em `00 Inbox/` |

Souls: este protocolo exige `orquestrador`, `desenvolvedor`, `testador`, `revisor-seguranca` e `revisor-arquitetura`. Não há fallback: se a sessão não roda como `orquestrador` ou alguma dessas souls não está instalada, pare e diga ao usuário para configurar a máquina (skill `configurar-maquina`) ou iniciar com `claude --agent orquestrador`. O caminho inline (`superpowers:executing-plans`) não vale aqui.

**Branch**

- Toda execução acontece no worktree/branch `roadmap/m8-pagamentos-fiscal-restaurante`, criado ou retomado com `superpowers:using-git-worktrees`. Nunca execute na branch principal.
- Se a branch já existir com trabalho não integrado, continue nela. Se o lote anterior já foi integrado, crie a branch de novo a partir da `main` atualizada.
- Este roadmap é atualizado dentro da branch: tags e handoffs viajam com o código.

**Pré-voo do servidor**

Antes de escolher a etapa, confira o pré-requisito do cabeçalho e rode `tools/server-drift.sh`, registrando o resultado no relatório do lote:

- igual: siga;
- só acréscimos: siga, sem trocar o commit fixado;
- breaking change em operação usada pelo front: pare e recomende a rodada do M0.

O repositório do servidor é só leitura.

**Por etapa**

1. **Escolha:** a primeira etapa, na ordem do documento, marcada `#pendente` e com todas as dependências `#concluida`. Etapas `#bloqueada` e as que dependem delas ficam para trás.
2. **Conferência:** leia a seção da etapa, os handoffs das dependências e o código que eles citam. Se o código divergiu do que a etapa supõe, pare e relate.
3. **Início:** troque a tag para `#em-andamento` (índice e título).
4. **Plano:** use `superpowers:writing-plans`. A spec é a seção desta etapa mais o design citado em "Contexto confirmado"; as "Restrições e invariantes" entram como Global Constraints. Salve em `docs/superpowers/plans/AAAA-MM-DD-m8-pagamentos-fiscal-restaurante-eNN.md`. O plano é o contrato da etapa, em fatias, e passa pela revisão de arquitetura (`revisor-arquitetura`) quando a etapa a exige; as regras (forma do contrato, quando a revisão é obrigatória, rodadas, veredito, seção no plano) vivem só no `orquestrador`. A execução já está definida (abaixo): não pergunte ao usuário o método, apenas siga.
5. **Execução:** use `superpowers:subagent-driven-development` com esse plano, executado pelas souls conforme o ciclo por fatia, a verificação mecânica dos testes e a revisão final da etapa definidos no `orquestrador` (as regras de encaixe vivem só nele). Não invoque `superpowers:finishing-a-development-branch` ao fim da etapa: ele roda uma vez, no fim do lote.
6. **Fechamento:** publique a captura de atualização do brain, se o bloco "Second Brain" se aplica. Marque `#concluida` (índice e título) só com a revisão final limpa e cada critério de aceite verificado com evidência. Diante de impedimento real, marque `#bloqueada` e preencha "Bloqueios" com causa, evidência, impacto e ação de desbloqueio. Preencha "Evidências e handoff". Rulings do ledger que mudam contrato, escopo, segurança, dados ou algo caro de desfazer vão para "Decisões para o usuário".

**Second Brain**

Vale se o `CLAUDE.md` tiver a seção "Conhecimento do projeto no Second Brain"; senão, ignore este bloco.

- O contexto da sessão precisa trazer a linha `BRAIN: carregado (ZenyHotelManager-DesktopFront)`, injetada pelo hook. Sem ela, pare e relate.
- Na conferência de cada etapa, leia as notas de tema do brain ligadas a ela e as capturas pendentes do projeto que tratem do assunto: são a referência técnica do projeto.
- No fechamento de cada etapa que mudou algo descrito no brain (inclusive o estado do roadmap), o orquestrador manda o `brain-escriba` publicar em `00 Inbox/` do vault a captura `ZenyHotelManager-DesktopFront - atualização m8-pagamentos-fiscal-restaurante Eyy`, com o texto novo ou alterado de cada nota afetada e qual nota ele substitui ou complementa; o contrato de agente externo do vault fica com o `brain-escriba`. Nunca edite notas do brain nem registre referência técnica no `CLAUDE.md`.
- Pedido ao servidor (lacuna na API encontrada durante uma etapa): registre `PF-NN` em `docs/pedidos-servidor.md` e mande o `brain-escriba` publicar a captura `ZenyHotelManager - pedido do front PF-NN` seguida do título, conforme o design §8.

**Paradas**

Qualquer outra necessidade de intervenção é decidida pelo orquestrador pela opção recomendada, depois de avaliar prós e contras, com a ruling registrada; só decisão de arquitetura ou system design espera o usuário (regras em "Decisões" do `orquestrador`). O lote para ao concluir uma etapa com **Revisão humana: sim**, diante de decisão de arquitetura sem a qual nada mais anda, nas paradas que ficam com o usuário (push, deploy, publicação, instalação na máquina, apagar trabalho fora da etapa, segredo exposto), quando não resta etapa elegível e ao atingir o limite de etapas do prompt. Etapa que fica `#bloqueada` sem commit de código na branch não para o lote: o orquestrador segue para a próxima elegível que não depende dela. Etapa bloqueada com código na branch encerra o lote, e esse código não entra na principal (regras no fechamento do `orquestrador`).

**Fim do lote**

1. Use `superpowers:finishing-a-development-branch` com a integração já decidida: merge local na `main`, conforme o passo de fechamento do `orquestrador` (branch atualizada e com gate verde, `merge --no-ff`, repositório limpo e pronto para o próximo orquestrador). Push e deploy ficam com o usuário: o relatório termina com o comando `git push origin main` pronto.
2. Liste as "Decisões para o usuário" acumuladas, que já foram tomadas pela opção recomendada, com prós e contras, para revisão. As de arquitetura que esperam o usuário vão como entrevista: perguntas de múltipla escolha, cada uma com uma opção recomendada e justificada (no Claude Code, `AskUserQuestion` com a recomendada em primeiro lugar e o rótulo "(Recomendado)"). Registre as respostas no handoff das etapas e em "Hipóteses e decisões em aberto".

## Prompt de execução

```text
Execute o roadmap docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md deste repositório seguindo a seção "Protocolo de execução" dele, com o plugin superpowers.

Limite desta execução: no máximo 1 etapa concluída.

1. Confira a pré-condição do protocolo: esta sessão roda como orquestrador e as souls desenvolvedor, testador, revisor-seguranca e revisor-arquitetura estão disponíveis; se não, pare e diga como resolver. Leia CLAUDE.md (e AGENTS.md, se existir), docs/roadmaps/README.md e, no roadmap, o cabeçalho inteiro, o pré-requisito, a seção Produção, o protocolo e o índice. Se o pré-requisito não estiver atendido, pare e diga qual etapa do M0 falta. Se o CLAUDE.md exigir o Second Brain, confira a linha BRAIN: carregado no contexto e leia o hub. Rode git status e git branch -a.
2. Se alguma etapa estiver #em-andamento, retome-a a partir do ledger do superpowers e do handoff; não recomece trabalho já commitado.
3. Crie ou retome o worktree/branch roadmap/m8-pagamentos-fiscal-restaurante com superpowers:using-git-worktrees. Não trabalhe na branch principal.
4. Rode o pré-voo do servidor (tools/server-drift.sh) e siga a regra do protocolo.
5. Repita, uma etapa por vez: escolha a próxima etapa elegível, marque #em-andamento, planeje com superpowers:writing-plans (spec = seção da etapa + design citado), execute com superpowers:subagent-driven-development, feche a etapa e preencha o handoff conforme o protocolo.
6. Pare nas paradas do protocolo ou ao atingir o limite.
7. No fim, rode superpowers:finishing-a-development-branch com merge local na main, conforme o fechamento do orquestrador: tudo commitado, pronto para git push origin main e o repositório pronto para o próximo orquestrador. Depois, liste as decisões tomadas e apresente como entrevista com opção recomendada só as de arquitetura que esperam por mim.

O repositório do servidor (/home/caio/repos/ZenyHotelManager) é só leitura: nunca escreva nele. Não mexa na tag inauguracao-2026-12-03 nem na branch hotfix/inauguracao. Qualquer necessidade de intervenção: escolha a opção recomendada depois de uma avaliação crítica dos prós e contras e registre a ruling; intervenção humana só para decisão de arquitetura ou system design. Nunca faça push ou deploy. Não altere tags de etapas que não executou.

Ao parar, responda com: etapas concluídas e o resultado da revisão final de cada uma, a etapa atual e seu estado, o motivo da parada, as etapas #bloqueada com a ação de desbloqueio, o resultado do pré-voo, a branch e os commits do lote e o próximo passo sugerido.
```

## Índice de etapas

**Bloco A — Base (rodada 6 do M0)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E01 | Provedor falso de pagamentos no `zeny-front` | #concluida | — | `FAKE_PSP` ligado só no `zeny-front`, com o mock do protocolo, terminais de demonstração, TEF habilitado e o provedor configurado pelo seed |

**Bloco B — Recepção: pagamento integrado (prioridade 1; rodada 6 do M0)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E02 | Cartão no terminal Smart POS e o cartão nos pagamentos | #concluida | E01 | Recebimento por cartão no terminal do adquirente, com a situação ao vivo, e os dados do cartão nos pagamentos e na captura da caução |
| E03 | Cartão no terminal TEF | #concluida | E02 | Porta local do terminal TEF com o simulador e o reporte em duas fases pela tabela do contrato |
| E04 | Devolução Pix pelo provedor | #concluida | E01 | Pedido de devolução com aprovação, situação, alocação do "a alocar" e as devoluções nas pendências do fechamento |
| E05 | Garantia com cartão na reserva: lista e remoção | #concluida | E01 | Tokens da reserva com bandeira, 4 últimos, validade e situação, e a remoção |
| E06 | Registro do token pelo componente do provedor | #bloqueada | E05 | Registro do token de garantia sem número de cartão no desktop, pelo componente do provedor escolhido |

**Bloco C — O resto (prioridade 3; rodada 6 do M0)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E07 | Simulação do expurgo dos dados sensíveis | #concluida | — | Tela da simulação do expurgo da FNRH, só leitura, para quem tem `guests.purge.simulate` |

**Fechamento da leva da rodada 6**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E08 | Roteiro do M8 e atualização do hotel (leva da rodada 6) | #em-andamento | E02, E03, E04, E05, E07 | `roteiro-m8.md`, pacote de demonstração, condições da atualização de produção e validação no Windows |

**Bloco D — Base da rodada 7** (pré-requisito: M0 E07)

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E09 | Provedor falso: pré-autorização, captura, liberação e estorno no Smart POS | #concluida | E01 | O mock do `zeny-front` atende as rotas novas do `FAKE_PSP` do pin, com uma ação do operador para aprovar ou recusar cada operação |

**Bloco E — Recepção: caução integrada e estorno de cartão (prioridade 1; rodada 7)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E10 | Caução integrada no Smart POS, na conta | #concluida | E09 | Seção "Cauções integradas" da conta, com o pedido no terminal Smart POS, a situação ao vivo, a captura total ou parcial e a liberação |
| E11 | Caução integrada no TEF, na conta | #concluida | E10 | Pré-autorização, captura e liberação no terminal TEF da estação, pela porta TEF estendida (ADR 0019), com as tabelas de duas fases de cada endpoint |
| E12 | Caução integrada por cartão no check-in e no walk-in | #concluida | E11 | Opção "Caução no terminal" ao lado da caução manual, só com terminal Smart POS ou TEF disponível |
| E13 | Acerto da caução antes do check-out | #concluida | E11 | O check-out com caução integrada ou Pix integrado passa pelo acerto: capturas, liberações, devoluções sugeridas e o que resta; sem elas, o check-out fica igual |
| E14 | Estorno de cartão pelo provedor (Smart POS e TEF) | #concluida | E09, E11 | "Devolver pelo provedor" nas vendas de cartão integradas, com aprovação, e o estorno TEF no terminal reportado antes do prazo |
| E15 | Pedidos ao provedor das pré-autorizações | #concluida | E10 | Lista, reenvio e encerramento dos pedidos ao provedor das pré-autorizações na Gestão, com `payments.integration.manage` |

**Fechamento da leva da rodada 7**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E16 | Roteiro do M8 e atualização do hotel (leva da rodada 7) | #em-andamento | E08, E12, E13, E14, E15 | `roteiro-m8.md` estendido, pacote de demonstração, condições da atualização de produção da leva e validação no Windows |

---

## E01 — Provedor falso de pagamentos no `zeny-front` — #concluida

**Objetivo:** no `zeny-front`, o servidor usa o provedor falso `FAKE_PSP` para o Pix, a devolução e o cartão Smart POS, com um mock HTTP do protocolo dele, e o TEF fica habilitado. O seed configura o provedor pela API. O operador da demonstração aprova ou recusa uma cobrança, uma devolução ou uma venda no terminal por uma ação documentada. Nada disso vai ao pacote de produção.

**Por que agora:** todas as telas deste bloco dependem de um provedor. Sem ele, só as recusas aparecem na demonstração ([ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md), item 2). Isso também tira da M7 E14 e da E15 a limitação da H4 do M7.

**Dependências:** nenhuma neste roadmap. Exige o pré-requisito do cabeçalho (M0 E06).

**Escopo:**

- o mock do protocolo do `FAKE_PSP` no `tools/server-env/` (WireMock, imagem fixada por digest), só no projeto `zeny-front`: cobrança Pix, devolução e orders do terminal, com cenários de aprovação e recusa;
- o override do `zeny-front`: `allow-fake-provider`, o `FAKE_PSP` como provedor Pix e de cartão, a URL de homologação no mock, os terminais Smart POS de demonstração e o TEF habilitado;
- o `demo-seed` configura o provedor pela API (credencial fictícia gerada, ambiente de homologação, ligado), como o Administrador, sem imprimir o segredo;
- as ações do operador da demonstração (aprovar ou recusar a cobrança, a devolução e a order), documentadas no `LEIA-ME`;
- o pacote de demonstração e as imagens salvas levam o mock;
- as verificações ao vivo da M7 E14 e da E15 passam a esperar o provedor ligado. A recusa sem provedor continua provada por teste.

**Fora de escopo:**

- telas novas (E02 a E05);
- qualquer mudança no pacote de produção além da trava que prova a ausência do mock;
- adaptadores reais.

**Critérios de aceite:**

- [ ] Com o `zeny-front` recriado e semeado, `GET /api/v1/payment-providers/FAKE_PSP/status` responde com o provedor configurado e ligado, e `GET /api/v1/card-terminals` lista os terminais de demonstração.
- [ ] Ao vivo, um Pix pedido pela tela da M7 E15 é aprovado pela ação do mock e chega a `RECORDED`, com o pagamento na conta.
- [ ] Ao vivo, uma order Smart POS pedida pela API é aprovada pela ação do mock e chega a `RECORDED`, e outra, recusada, fica com `chargeStatus` `FAILED`.
- [ ] Ao vivo, um pedido TEF pela API cria a intenção sem `PAYMENT_TEF_NOT_ENABLED`.
- [ ] Um teste de `tests/` prova que o pacote de produção (`tools/prod-package/`) não leva o mock, nem a configuração do `FAKE_PSP`, nem o TEF habilitado.
- [ ] O segredo da credencial fictícia não aparece no log do seed nem em arquivo versionado (teste).
- [ ] O `LEIA-ME` do pacote descreve as ações do mock, e o pacote sobe seguindo só ele.
- [ ] O `zeny-front` continua sem tocar em outro projeto compose, e o mock não publica porta fora de `127.0.0.1`.

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` contra o `zeny-front` recriado → verde.
- As verificações ao vivo da M7 E14 e da E15, e as novas desta etapa → verdes.

**Revisão humana:** sim. A etapa traz uma peça nova de runtime ao ambiente de demonstração e muda o que a demonstração mostra em pagamentos.

**Notas para o plano:**

- **Revisão de arquitetura obrigatória:** peça nova de runtime (ADR 0018).
- O protocolo está no servidor fixado, em `src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake/` (`FakePspPaymentProvider`, `FakePspWire`, `FakePspTerminalWire`), e o servidor de testes em `src/test/kotlin/com/zeny/hotel/payments/FakePspTestServer.kt`. Leia por `git -C /home/caio/repos/ZenyHotelManager show db424c51c752:CAMINHO`, sem checkout (H1).
- A configuração está no `application.yaml` do servidor, em `zeny.payments` e `zeny.payments.providers.<código>`. Os terminais Smart POS não podem ir por variável de ambiente simples (H2).
- O `fnrh-mock` do `docker/gate/` do servidor é o modelo de WireMock com stubs montados, mas o `zeny-front` não usa o gate.
- A configuração do provedor pela API exige `payments.settings.manage` (só o Administrador semeado). O `clientSecret` "ausente mantém o atual" (ADR 0016, item 3).
- Ajuste a `LivePaymentProvidersCheck` e a `LiveReceiptRequestsCheck` (M7 E14 e E15) ao provedor ligado. Antes, elas esperavam `404 PAYMENT_PROVIDER_NOT_FOUND` e `422 PAYMENT_PIX_NOT_CONFIGURED`.
- Quando o servidor entregar o PF-13, o mock do front sai, e o `zeny-front` usa o do servidor.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O protocolo do `FAKE_PSP` muda numa rodada futura.** As verificações ao vivo quebram. Cada rodada do M0 compara os arquivos do protocolo entre os pins e acerta o mock.
- **Memória no notebook.** O WireMock é pequeno, mas meça e registre junto com o resto do ambiente.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-01 (`claude --agent orquestrador`, lote automático). **Revisão humana: sim** — o lote parou para o usuário revisar a demonstração do provedor falso (roteiro abaixo); a execução no Windows entrou na lista acumulada do README (entrada 13).
- **Plano:** `docs/superpowers/plans/2026-12-01-m8-pagamentos-fiscal-restaurante-e01.md`, 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): bloqueado na rodada 0 com 2 Críticos, corrigido sem re-revisão (C1: os pedidos de cartão ao vivo foram para o `demo-seed`, porque o `app` não tem cliente HTTP, ADR 0008; C2: a ação do operador virou Python executado por `docker compose run`, o mesmo comando no notebook e no Windows, sem bash, ADR 0003) e 6 Importantes aplicados.
- **Commits** (`8d9cdf97..` na branch `roadmap/m8-pagamentos-fiscal-restaurante`):
  - Task 1, mock e ação (`05b8f53..025398b`): serviço `fake-psp` (WireMock 3.13.2 por digest, sem porta, stubs em `tools/server-env/fake-psp/mappings.json`, `--max-request-journal-entries 1000`) e `fake-psp-acao` (python:3.13-slim por digest, profile `zeny-front-acoes`, `fake-psp/fake-psp.py`); a `api` com `allow-fake-provider`, `FAKE_PSP` no Pix e no cartão, TEF ligado, terminais `RECEPCAO_01`/`RECEPCAO_02` por `SPRING_APPLICATION_JSON` e os jobs de pagamentos em 10 s; marcador `@FAKE_PSP_DIR@` no `render_override`. A H1 vale: o estado por id sem extensão própria vem do `serveEventListeners` `webhook` nativo do WireMock 3, que registra a consulta pendente exata de cada pedido.
  - Task 2, seed (`025398b..914094f`, mais `83c58cd` do gate): o `demo-seed` liga o `FAKE_PSP` pela API (`PaymentProvidersFacade.updateSettings`, `HOMOLOGATION`, credencial `zeny-demo-<8 hex>` e segredo de 32 bytes de `SecureRandom`, novos a cada execução, só em memória); `404 PAYMENT_PROVIDER_NOT_FOUND` vira "pulado".
  - Task 3, verificações ao vivo e pacote (`914094f..86fc0ac`, mais `9ae3d35` do gate): `LiveFakePspCheck` (`app`), `LiveFakePspCardCheck` (`demo-seed`), `LivePaymentProvidersCheck` e `LiveReceiptRequestsCheck` com o provedor ligado; `save-images.sh` com as duas imagens novas; `LEIA-ME.md` §6 "Provedor falso de pagamentos"; `tests/test_prod_package_fake_psp.sh`.
  - Testador de etapa (`093e340`): ataque ao segredo no `DemoSeed.run` inteiro e à ação com `/__admin` hostil.
  - Correção da revisão final (`093e340..1691b5c`): ação sem Traceback nem eco de valor, `fake-psp.sh` fora do pacote, `docker tag` só com a tag ausente ou igual, `addSuppressed` na limpeza, trava do wiremock do gate sem versão fixa, `LEIA-ME` sobre o reinício do mock.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos. I1 coberto pelos testes do testador; I2 tratado no `LEIA-ME` (a persistência fica como dívida); I3 com o scanner das imagens anexado (ver Decisões); M1 a M4 corrigidos. Integridade (`--base 8d9cdf97`): 17 `ASSERCAO_REMOVIDA` e 3 `SEM_SOUL`, todos justificados pela revisora (verificações da M7 E14/E15 passaram ao provedor ligado; contagens de imagens e serviços; `@sha256` legítimo; os 3 `SEM_SOUL` são commits de documento do orquestrador com o trailer separado por linha em branco); na correção, 1 `ASSERCAO_REMOVIDA` (o `fake-psp.sh` saiu do pacote, e o teste passou a exigir a ausência). Scanner: `osv-scanner` nos 5 `gradle.lockfile` (1299 pacotes), "No issues found".
- **Critérios verificados** (ao vivo, `zeny-front` recriado do zero e semeado; seed em 8,2 s com "FAKE_PSP ligado (homologação)"):
  - [x] `GET /payment-providers/FAKE_PSP/status` configurado e ligado (`LivePaymentProvidersCheck`, `LiveFakePspCheck`); `GET /card-terminals` = `RECEPCAO_01`, `RECEPCAO_02` (`LiveFakePspCardCheck`).
  - [x] Pix pedido pelo `ReceiptRequestsFacade` (caminho da tela da M7 E15), aprovado pela ação do mock, `RECORDED` 34 s depois, pagamento na conta (`LiveFakePspCheck`).
  - [x] Order Smart POS aprovada → `RECORDED` (37 s); outra recusada → `card.chargeStatus` `FAILED` (`LiveFakePspCardCheck`).
  - [x] Pedido TEF cria a intenção sem `PAYMENT_TEF_NOT_ENABLED` (`LiveFakePspCardCheck`).
  - [x] O pacote de produção não leva mock, ação, `FAKE_PSP`, `allow-fake-provider` nem TEF habilitado (`tests/test_prod_package_fake_psp.sh`, com mutação conferida).
  - [x] O segredo não aparece na saída do seed nem em arquivo versionado (`PaymentProviderSeederTest`, `DemoSeedPaymentProviderAtaqueTest`, `tests/test_seed_provider_secret.sh`).
  - [x] O `LEIA-ME` descreve as ações, e o pacote gerado num diretório limpo subiu e aprovou um Pix só com os comandos dele; sem internet: `docker save`/`rmi`/`load` e `up --pull never` subiram.
  - [x] Nenhum outro projeto compose tocado; nenhuma porta do mock publicada (só o `proxy` tem `ports`).
  - [x] `smokeTest` verde (1 teste, 0 pulados); `LivePaymentCheck`, `LivePreAuthorizationCheck` e as `Live*Check` do `demo-seed` verdes. A recusa sem provedor segue provada por `PixRequestStateTest`, `FolioPixScreenTest` e `PaymentProvider*StateTest`.
  - [x] Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde no HEAD do fechamento (evidência no relatório do lote).
  - Memória: `fake-psp` 100 MiB (`docker stats --no-stream`). Espera do operador, da aprovação a `RECORDED`: 31 a 40 s (cadência de reconsulta de 30 s do servidor mais o job de 10 s).
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Ação do operador por `docker compose run` de uma imagem Python** (C2 da revisão de arquitetura), em vez de um gêmeo `.ps1`: um só código para o notebook e o Windows, testável no Linux; custa uma imagem a mais (~50 MB) no tar.
  2. **Vulnerabilidades do sistema base das imagens do mock aceitas como dívida** (`osv-scanner scan image`): wiremock 3.13.2 com 187 (9 Critical) em pacotes Ubuntu 26.04 da base `eclipse-temurin` e no `pebble`; python:3.13-slim com 79 (0 Critical) em pacotes Debian 13. São contêineres só da demonstração, sem porta publicada, fora da produção. A próxima rodada do M0 atualiza os digests.
  3. **Tag `inauguracao-2026-12-03` não movida.** A regra 9 do README manda movê-la no fechamento, mas o prompt deste lote proíbe mexer nela. Se o usuário quiser a E01 na build de 03/12: `git tag -f -a inauguracao-2026-12-03 <merge do lote na main> -m "..."` (a condição 3 vale: o pin `db424c51c752` já estava na tag). Como o provedor falso nunca vai à produção, a E01 não muda nada na build do hotel.
- **Dívida:**
  - O estado dos pedidos pendentes vive na memória do WireMock (`tools/server-env/fake-psp/fake-psp.py`, `compose.override.yaml`): reiniciar o `fake-psp` perde os pendentes (a devolução pendente é recusada, e o Pix e a order ficam presos), e o diário guarda 1000 pedidos. Documentado no `LEIA-ME` §6; a persistência em volume (stubs `persistent`) fica para depois.
  - Imagens do mock com vulnerabilidades do sistema base (Decisão 2).
- **Notas para a próxima etapa:**
  - E02 e E04: o mock já aprova ou recusa order e devolução (`fake-psp.sh aprovar|recusar terminal|devolucao`, ou o comando `docker compose` do `LEIA-ME`). As verificações ao vivo pagam na última conta aberta de reserva e deixam um turno aberto da Recepcionista.
  - O `core` não lê `GET /card-terminals` nem pede cartão: a E02 cria isso no `core`, e a `LiveFakePspCardCheck` do `demo-seed` pode migrar para o `app`.
  - Os nomes das variáveis da `api` seguem o binding relaxado do `application.yaml` do pin, sem `_` dentro das palavras (`ZENY_PAYMENTS_ALLOWFAKEPROVIDER`). Os terminais vão por `SPRING_APPLICATION_JSON`, com a chave entre colchetes (H2 confirmada).
  - Rodada do M0: compare `FakePspWire.kt` e `FakePspTerminalWire.kt` entre os pins e acerte o `mappings.json`. Quando o servidor entregar o PF-13, o mock do front sai.
  - Processo: o gate deste lote ficou vermelho duas vezes por `ImplicitDefaultLocale` no `detektMain` e no `detektTest`, que o `detekt` simples da verificação rápida não roda. Na verificação das fatias, inclua `:<módulo>:detektMain :<módulo>:detektTest`.

---

## E02 — Cartão no terminal Smart POS e o cartão nos pagamentos — #concluida

**Objetivo:** na conta da hospedagem, a recepção pede um recebimento por cartão de crédito ou de débito num terminal Smart POS do adquirente, escolhido na lista do servidor. A tela acompanha a situação até o servidor registrar o pagamento, ou mostra a recusa, o vencimento e a retenção para conferência como o contrato manda. Os pagamentos e a captura da caução passam a mostrar os dados do cartão quando o servidor os manda.

**Por que agora:** é o primeiro pagamento integrado de cartão e o que a recepção mais usa (prioridade 1). O Smart POS não depende de integração local, porque o servidor fala com o terminal.

**Dependências:** E01.

**Escopo:**

- **Terminais:** `GET /api/v1/card-terminals`. A ação "Cartão no terminal" aparece só quando a lista vem com algum terminal.
- **Pedido:** `POST /api/v1/folios/{folioId}/receipt-requests` com `method` `CREDIT_CARD` ou `DEBIT_CARD` e `card: {mode: SMART_POS, terminal}`, valor e sinal, no turno aberto do usuário (`Idempotency-Key`).
- **Situação:** a leitura do pedido, com `card.chargeStatus`, `held`, `requestStatus` e `verification`, cada combinação com um texto pt-BR que diz o que fazer (esperar, pedir de novo, não cobrar de novo, conferir antes).
- **Lista:** a seção de pedidos de recebimento da conta (hoje "Pedidos Pix", M7 E15) passa a mostrar os pedidos de cartão, com a forma e o terminal, e a alocação do "a alocar" vale para eles.
- **Cartão nos pagamentos:** o subobjeto `card` nas listas e no detalhe dos pagamentos e no resultado da captura da caução: modo, bandeira e 4 últimos quando houver, terminal e verificação ("não verificado" no TEF, "confirmado pelo provedor" no Smart POS).

**Fora de escopo:**

- o TEF (E03);
- estorno ou cancelamento da venda de cartão (M7 E24 do servidor, fora do pin);
- a conciliação (M7 E05 do servidor).

**Critérios de aceite:**

- [ ] Ao vivo no `zeny-front`, um recebimento Smart POS aprovado pela ação do mock (E01) termina `RECORDED`, e a conta mostra o pagamento com o terminal e "confirmado pelo provedor".
- [ ] Ao vivo, um recebimento recusado pela ação do mock mostra em pt-BR que a venda foi recusada e permite pedir de novo; o saldo não muda.
- [ ] Teste do *state holder* com repositório falso, um caso por combinação do contrato: `PENDING` com e sem `held`, `EXPIRED` e `FAILED` com `held` (não oferece "pedir de novo" sem conferência), `SUCCEEDED` com `held`, `requestStatus` `PENDING` e `FAILED`, e valor desconhecido de cada enum, que não derruba a tela.
- [ ] Um duplo clique no pedido cria um pedido só, e a repetição depois de erro de rede reaproveita a mesma `Idempotency-Key` (teste).
- [ ] Sem terminal na lista (como na VPS sem fornecedor), a conta não mostra a ação de cartão integrado, e a tela de recebimento manual fica igual à de antes (teste). Pagamento sem `card` aparece como antes.
- [ ] O diálogo não tem campo de texto além do valor, e nenhum dado do cartão vai para log ou preferências (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` com o provedor falso → verde.

**Revisão humana:** não

**Notas para o plano:**

- Reaproveite a fachada dos pedidos de recebimento e o diálogo do Pix da M7 E15 (`ReceiptRequestsFacade`, a releitura a cada 5 s, o tratamento de `CASHIER_SHIFT_REQUIRED` e de `FOLIO_CLOSED`). Os textos de `held` estão na descrição de `CardResponse.held` no contrato.
- A seção da conta muda de nome se passar a listar outras formas. Isso não muda nada que o hotel usa hoje, porque a M7 E15 entra na produção junto com esta etapa ou antes.
- `card.terminal` é o apelido da lista, nunca o id do adquirente.
- Partes independentes, para as ondas do plano: o cartão nos pagamentos não depende do diálogo do pedido.

**Bloqueios:** Nenhum. O bloqueio pela evidência ao vivo foi resolvido em 2026-12-01, na sessão seguinte do orquestrador:

- **Causa resolvida:** o `zeny-front` estava com o `proxy` e o `fake-psp` parados depois de um reinício, e as senhas do ambiente semeado às 14:51Z não batiam com nenhum arquivo de segredo (Recepcionista, Administrador com a senha nova do seed e com a inicial do `.server/zeny-front.env` → `401 INVALID_CREDENTIALS`).
- **Ação feita (ação 1 do desbloqueio, regra 5 do README):** `down.sh -v`, `up.sh` e o seed do `CLAUDE.md` com `ZENY_SEED_ADMIN_PASSWORD` tirado de `ZENY_ADMIN_PASSWORD` (nota 3 da M0 E06). O seed terminou em 7,6 s com "FAKE_PSP ligado (homologação)".
- **Evidência:** `LiveSmartPosCheck` em `dcb9bb9` com `ZENY_LIVE_SMARTPOS=1` e `.server/live-secrets.env`: 2 testes executados, 0 pulados, 0 falhas.

**Riscos e mitigação:**

- **Muitas combinações de situação.** A tabela de textos vem do contrato e é testada caso a caso.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-01 (`claude --agent orquestrador`, lote automático, em duas sessões). A primeira fez a construção, o testador de etapa, a revisão final e a correção, com o gate verde, e deixou a etapa `#bloqueada` só pela evidência ao vivo. A segunda recriou o `zeny-front`, rodou a `LiveSmartPosCheck` (verde) e integrou a branch na `main`. **Revisão humana: não.**
- **Plano:** `docs/superpowers/plans/2026-12-01-m8-pagamentos-fiscal-restaurante-e02.md`, 3 fatias. Revisão de arquitetura dispensada: operações existentes do pin pelo `core`, sem ADR novo ou contrário, sem contrato público quebrado, sem migração, fronteira ou runtime novo. A `revisor-seguranca` conferiu a dispensa contra o diff e a confirmou.
- **Commits** (`79487a7..99b67b6` na branch `roadmap/m8-pagamentos-fiscal-restaurante`, MERGE_BASE `79487a7`):
  - **Task 1** (`79487a7..db624a6`), cartão nos pagamentos: `CardText` (`mode`, `verification`, `sale`) e `PaymentRow.cardSale`, por exemplo "Smart POS · RECEPCAO_01 · confirmado pelo provedor". O aviso da captura da caução leva a mesma linha.
  - **Task 2** (`db624a6..810e003`), pedidos de cartão no `core` e na lista:
    - no `core`: `ReceiptRequestsFacade.cardTerminals()` e `requestCard(...)`, `CardMethod`, `CardReceiptInput` com `problems()`, e `ReceiptRequestCard` em `ReceiptRequest.card`;
    - na conta: a seção passou a "Pedidos de recebimento", com a forma e o terminal; "Alocar" vale para o cartão.
  - **Task 3** (`810e003..467ccb5`), o diálogo:
    - "Cartão no terminal" (`CardRequestState`, `CardDialogs`), com a tabela da situação em `CardText.situation`;
    - o botão `request-card` só aparece com terminal na lista;
    - a `LiveSmartPosCheck`, com o opt-in `ZENY_LIVE_SMARTPOS`.
  - **Testador de etapa** (`5d49b2b`): `CardRequestAttackTest`, 11 testes de concorrência, da tabela e de dados do cartão, todos verdes, sem defeito.
  - **Correção da revisão final** (`99b67b6`): I1, M1 a M5 e R2.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos.
  - **I1:** o teste de vazamento foi reescrito no molde HTTP do `PixRequestLeakTest`.
  - **Menores:**
    - M1: o `toString` de `CardReceiptInput` saiu sem o terminal;
    - M2: a verificação ao vivo não imprime mais o terminal;
    - M3: a releitura de terminais ficou sem corrida e não troca a escolha do usuário;
    - M4: os KDocs dizem "Pix e cartão";
    - M5: o `init` redundante saiu, e o `toString` de `CardSituation` ficou sem o texto.
  - Todos foram corrigidos em `99b67b6`, conferido no diff pelo orquestrador. Sem Crítico, por isso não houve re-revisão.
  - **Integridade:** `--base 79487a7` dá exit 0, sem apontamento, na construção e depois da correção.
  - **Scanner:** `osv-scanner` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found". O `settings-gradle.lockfile` ficou de fora porque o scanner não tem extrator para ele, e nenhuma dependência mudou.
- **Critérios:**
  - [x] Ao vivo, Smart POS aprovado → `RECORDED` 37 s depois da aprovação pela ação do mock, e o pagamento está na conta com o terminal e "confirmado pelo provedor" (`LiveSmartPosCheck.anApprovedSmartPosRequestIsRecordedWithTheCardOfTheTerminal`, 39,2 s; 2 terminais listados, `RECEPCAO_01` entre eles).
  - [x] Ao vivo, recusado → `chargeStatus` `FAILED`, "A venda foi recusada no terminal. O saldo não mudou; peça de novo se o hóspede quiser.", com "Pedir de novo" e o saldo igual (`LiveSmartPosCheck.aRefusedSmartPosRequestFailsOffersAskAgainAndLeavesTheBalance`, 39,9 s).
  - [x] Uma combinação do contrato por caso, com enums desconhecidos (`CardRequestStateTest`, 22 testes, e `CardRequestAttackTest`).
  - [x] Duplo clique cria um pedido só. A repetição depois de erro de rede reusa a chave, e "Pedir de novo" usa outra (`CardRequestStateTest`, `CardRequestAttackTest`).
  - [x] Sem terminal, ou com a leitura dos terminais falhando, a conta fica igual à de antes; pagamento sem `card` também (`FolioCardScreenTest.withoutTerminalsTheFolioIsTheSameAsBefore`, `FolioPaymentsStateTest`).
  - [x] Só o valor é campo de texto (`FolioCardScreenTest.theDialogHasOnlyTheAmountAsTextField`). Nenhum dado do cartão vai a log, preferências ou `toString` (`CardRequestLeakTest` no molde HTTP, `CardRequestAttackTest`).
  - [x] Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `467ccb5` e de novo em `99b67b6` (BUILD SUCCESSFUL; 91 arquivos, 0 falhas).
  - [x] Gate do projeto de novo no HEAD que entrou na `main`, antes do merge (evidência no relatório do lote).
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **`held` nulo com `FAILED` ou `EXPIRED` oferece "Pedir de novo".** Pelo contrato, `held` só é nulo fora da leitura do pedido Smart POS (TEF e pagamento). Tratar o nulo como retido bloquearia o TEF da E03 sem motivo. Custo se errado: um segundo pedido num caso que o servidor não produz hoje.
  2. **Fechar com o resultado desconhecido e abrir outro "Cartão no terminal" gera chave nova** (como no Pix; recomendação 3 da revisora). O aviso `UNCONFIRMED` manda conferir a conta antes. Alternativa: exigir a releitura de "Pedidos de recebimento" antes de liberar o botão. Fica para decidir na E03, que mexe no mesmo diálogo.
  3. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela. A E02 entrou na `main`; se o usuário a quiser na build de 03/12 (antes da linha de corte), a regra 9 do README diz como mover a tag. Sem terminal na VPS, a conta do hotel fica igual (critério verificado por teste).
  4. **`zeny-front` recriado do zero (`down.sh -v`) na retomada** para obter a evidência ao vivo: as senhas do ambiente anterior não estavam em nenhum arquivo de segredo. Os dados de demonstração foram refeitos pelo seed; nenhum trabalho foi perdido. Ação do usuário que continua aberta (nota 3 da M0 E06): copiar `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env` para `ZENY_SEED_ADMIN_PASSWORD` de `.server/seed-secrets.env`, ou seguir com o mesmo mapeamento.
- **Notas para a próxima etapa:**
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_SMARTPOS=1 timeout 600 ./gradlew :app:test --tests '*LiveSmartPosCheck*' --rerun)`, com o `zeny-front` semeado pelos arquivos de segredo. Cada teste leva ~40 s (a cadência de reconsulta do servidor).
  - E03 (TEF): reaproveite `CardRequestState`, `CardText.situation` e `CardReceiptInput`; o `CardRequest` do `core` hoje só monta `SMART_POS`.
  - O testador não atacou o `core` (o `ReceiptRequestsFacadeTest` dos desenvolvedores cobre o corpo e o domínio).
  - Processo: o `sleep` em segundo plano sem `timeout` explícito para em 10 min. Arme o temporizador com `timeout` maior.

---

## E03 — Cartão no terminal TEF — #concluida

**Objetivo:** na conta, a recepção recebe por cartão no terminal TEF da estação. O desktop cria a intenção no servidor, passa a venda pela porta local do terminal, reporta o resultado em `card-result` e confirma ou desfaz a venda no terminal conforme a resposta, pela tabela do contrato. Até a escolha do fornecedor, a porta tem só o simulador ([ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md)).

**Por que agora:** completa o pagamento integrado de cartão da prioridade 1, e o contrato de duas fases é a convenção que o TEF real e a caução TEF (quando o servidor publicar) vão seguir.

**Dependências:** E02 (a fachada dos pedidos de cartão, a lista e o cartão nos pagamentos).

**Escopo:**

- **Porta do terminal TEF** no `app`, com as operações de que o contrato precisa (passar a venda, confirmar e desfazer), e o **simulador**, que aprova ou recusa por escolha do operador e devolve dados fictícios coerentes com o contrato, sem pedir dados do cartão.
- **Configuração da estação:** o terminal TEF desta estação (identificador, padrão do contrato) e o liga-desliga do simulador, nas preferências locais. Sem terminal configurado, a ação TEF não aparece.
- **Pedido:** `POST …/receipt-requests` com `card: {mode: TEF}`.
- **Reporte:** `POST …/receipt-requests/{id}/card-result`, com a tabela de decisão do contrato num só lugar: `RECORDED` confirma; `DISCREPANCY` desfaz; `DECLINED` não confirma; `422 CARD_AMOUNT_MISMATCH`, `400` de validação e `404` desfazem; `409 CARD_REPORT_CONFLICT` não desfaz e escala; `409 CONCURRENT_UPDATE` repete com a mesma chave; `5xx` e timeout repetem com chave nova; `403` não confirma e pede um operador com a permissão; `409 RECEIPT_REQUEST_NOT_CARD` e `RECEIPT_REQUEST_NOT_TEF` não confirmam e escalam; o desconhecido não confirma.
- **Venda interrompida:** a regra do simulador para uma venda aprovada e não reportada, com o app fechado (ADR 0017, "Consequências").

**Fora de escopo:**

- um TEF real e a forma de integrá-lo (depende de D1);
- a caução TEF (pré-autorização, captura e liberação), que o servidor ainda não publicou (M7 E04 dele);
- estorno de cartão.

**Critérios de aceite:**

- [ ] Teste da tabela de decisão: um caso por linha da descrição de `card-result` no contrato, com a ação no terminal (confirmar, desfazer, nada) e a chave usada na repetição (a mesma ou nova). Um `outcome` desconhecido não confirma.
- [ ] Ao vivo no `zeny-front`, com o simulador aprovando, o recebimento TEF termina `RECORDED`, e a conta mostra o pagamento com "não verificado". Com o simulador recusando, nada muda no saldo.
- [ ] Ao vivo, o reporte repetido com o mesmo NSU e o mesmo terminal devolve o mesmo `outcome` e não cria um segundo pagamento.
- [ ] Teste: uma venda aprovada no simulador e não reportada é desfeita na abertura seguinte do app, e a tela diz isso.
- [ ] Teste: sem terminal TEF configurado na estação, a ação não aparece; com o servidor recusando `PAYMENT_TEF_NOT_ENABLED`, a mensagem é pt-BR e o terminal não é acionado.
- [ ] Um teste de `tests/` prova que o pacote de produção não liga o simulador. Sem configuração explícita, o app não oferece o simulador.
- [ ] Nenhum campo pede número de cartão ou CVV, e NSU, autorização e 4 últimos não vão para log nem para preferências (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde.

**Revisão humana:** sim. Estabelece a porta e o contrato de duas fases que o TEF real e a caução TEF vão repetir, e mexe com valor monetário.

**Notas para o plano:**

- **Revisão de arquitetura obrigatória:** aplica o ADR 0017 e cria uma porta nova no `app`.
- A tabela de decisão está na descrição de `reportCardResult` no `api/openapi.yaml` fixado. Teste contra o texto, linha a linha.
- O `card-result` não depende de turno aberto nem de conta aberta: o aprovado fica "a alocar" se preciso. O `403` pede a um operador com `billing.payments.receive` que repita o mesmo reporte.
- A guarda de PAN do servidor recusa `nsu` e `authorizationCode` que passem no Luhn com 13 dígitos ou mais. O simulador gera valores com até 12 dígitos.
- O identificador do terminal é guardado em maiúsculas pelo servidor.

**Bloqueios:** Nenhum.

**Riscos e mitigação:**

- **A porta não serve ao TEF real.** Ela segue as operações que o contrato exige, e não as de um fornecedor. A etapa do TEF real revisa a porta, se precisar, com o ADR.
- **Venda presa entre o terminal e o servidor.** A tabela e o teste da venda interrompida cobrem o caso. O que não couber vai para "Decisões para o usuário".

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-01 (`claude --agent orquestrador`, lote automático). **Revisão humana: sim, pendente:** o usuário revisa a porta `TefTerminal`, a tabela de decisão e a regra da venda interrompida (abaixo) antes da próxima etapa; o lote parou aqui por isso.
- **Plano:** `docs/superpowers/plans/2026-12-01-m8-pagamentos-fiscal-restaurante-e03.md`, 3 fatias. **Revisão de arquitetura** (obrigatória: aplica o ADR 0017 e cria a porta no `app`): `revisor-arquitetura` (opus), rodada 0, **aprovado com notas**, 0 Críticos; os Importantes I1 a I9 e os Menores foram aplicados no plano antes da execução.
- **Commits** (`d1804aa..bea321d` na branch `roadmap/m8-pagamentos-fiscal-restaurante`, MERGE_BASE `d1804aa`):
  - **Task 1** (`d1804aa..6d7398b`), `core`: `ReceiptRequestsFacade.requestTef` (`card: {mode: TEF}`, sem terminal) e `reportCardResult` (o `outcome` como texto), `TefReceiptInput` e `CardResultInput` com a validação local de `CardResultRequest` e `toString()` sem dados do cartão; a porta `ReceiptRequestSource` e o `ServerConnection` repassam os dois.
  - **Task 2** (`6d7398b..5451b2f`, fatia crítica, opus high), pacote `app/.../tef/`: a porta `TefTerminal` (passar a venda, confirmar, desfazer) com o `TefSimulator`; a `TefStation` (terminal da estação nas preferências, em maiúsculas; simulador só com `-Dzeny.tef.simulator=true`); a `TefInstanceLock` (`~/.zeny-desktop/tef.lock`); a `TefDecision`, a tabela do `card-result` num lugar só; o `TefSaleFlow`, com o diário `TefJournal` (fases `SELLING`, `REPORTING`, `RECORDED`, `ESCALATED`, sem NSU, autorização nem final) e a recuperação na abertura; `tests/test_prod_package_tef.sh`.
  - **Task 3** (`5451b2f..15eed7c`): a ação "Cartão TEF" (`request-tef`) na conta, o diálogo com o simulador ("Aprovar"/"Recusar"), o diálogo "Terminal TEF desta estação" no menu da casca, o aviso da venda interrompida depois do login (com "Conferido" para a venda para conferência) e a `LiveTefCheck` (opt-in `ZENY_LIVE_TEF`). O `TefDesk` nasce em `Main.kt` e chega à conta por `LocalTefDesk`.
  - **Testador de etapa** (`44075a8`, opus high): 19 testes de ataque verdes (chaves de cada repetição, `ApprovalRequired`, `outcome` desconhecido, a tela da conta descartada com o reporte em voo, trava, permissão, NSU com 13 dígitos); 2 defeitos, D1 e D2, que são os I2 e I1 da revisão.
  - **Correção da revisão final** (`44075a8..bea321d`): I1, I2, M1 a M5, com os testes vermelhos do testador colados sem mudança e verdes.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, **0 Críticos**.
  - **I1:** uma falha ao gravar o diário (disco cheio, `flush` que lança) podia levar a desfazer uma venda que o servidor gravou. Agora o `RECORDED` confirma mesmo sem gravar a fase, o `ESCALATED` que não grava tira a entrada do diário, e sem `REPORTING` gravado nada vai ao servidor e a venda é desfeita já (`7cc9701`).
  - **I2:** fechar o diálogo antes de a venda chegar ao simulador a deixava órfã e travava o TEF até reiniciar. Agora `TefSimulator.cancel(saleId)` lembra a venda cancelada, o fechamento da conta também cancela, e o diálogo diz "Aguardando o terminal…" (`fb0d81e`).
  - **Menores:** M1 o `Held` e o `Undone` que chegam com o diálogo fechado vão ao aviso da conta; M2 o `Zeny.cmd` zera `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS` e `_JAVA_OPTIONS`, que poderiam ligar o simulador na produção (`bea321d`); M3 o texto do `Failed`; M4 nome de teste; M5 `toString()` sem o terminal. M6 fica como dívida (abaixo).
  - Conferido no diff pelo orquestrador; sem Crítico, sem re-revisão.
  - **Integridade:** `check_test_integrity.py --base d1804aa` dá exit 0, sem apontamento, na construção (`15eed7c`) e depois da correção (`bea321d`).
  - **Scanner:** `osv-scanner` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou.
- **Critérios:**
  - [x] Tabela de decisão, um caso por linha do texto de `reportCardResult`, com a ação no terminal e a chave da repetição; `outcome` desconhecido não confirma (`TefDecisionTest`, `TefSaleFlowTest`, `TefSaleFlowAttackTest`).
  - [x] Ao vivo, simulador aprovando → `RECORDED`, e a conta tem o pagamento com `card.mode` `TEF` e "não verificado"; recusando → `DECLINED`, saldo igual (`LiveTefCheck`, `ZENY_LIVE_TEF=1`, em `15eed7c` pelo desenvolvedor e de novo em `bea321d` pelo orquestrador: 3 testes, 0 pulados, 0 falhas).
  - [x] Ao vivo, o mesmo reporte repetido (mesmo NSU e terminal, chave nova) → o mesmo `outcome` e um pagamento só (`LiveTefCheck.theSameReportRepeatedGivesTheSameOutcomeAndOnePayment`).
  - [x] A venda aprovada e não reportada é desfeita na abertura seguinte, e a tela diz isso (`TefSaleFlowTest`, `TefRecoveryNoticeTest`).
  - [x] Sem terminal configurado, ou sem simulador, a ação não aparece; `PAYMENT_TEF_NOT_ENABLED` dá o texto pt-BR e o terminal não é acionado (`FolioTefScreenTest`, `TefRequestStateTest.theServerRefusingTefShowsTheCatalogTextAndNeverTouchesTheTerminal`).
  - [x] O pacote de produção não liga o simulador (`tests/test_prod_package_tef.sh`, `tests/test_zeny_cmd_ataque.sh`), e sem a propriedade o app não o oferece (`TefStationTest`).
  - [x] Nenhum campo de número de cartão ou CVV; NSU, autorização e 4 últimos fora de log, preferências, diário e `toString` (`TefLeakTest`, `CardResultInput`).
  - [x] Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `15eed7c` e em `bea321d` (BUILD SUCCESSFUL; 92 arquivos, 0 falhas); lint dentro do `build`.
- **Dívida:**
  - M6: as preferências do diário e do simulador gravam com `flush` na thread da tela (`TefSaleFlow`, `TefDesk.recoverOnce`, `TefSimulator.choose`). Custo pequeno com poucas entradas; mover para `Dispatchers.IO` antes do TEF real.
  - O aviso da venda interrompida não tem teste ponta a ponta no `AppRoot` depois do login; só `TefRecoveryNotices` é testado isolado.
  - O cancelamento por venda é do `TefSimulator` (`cancel(saleId)`), e não da porta `TefTerminal`: o TEF real decide como cancelar uma venda que ainda não chegou ao terminal.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Venda interrompida (ADR 0017, "Consequências"):** aprovada e sem `RECORDED` recebido, ela é desfeita na abertura seguinte. Se o servidor gravou e a resposta se perdeu, fica pagamento na conta sem cobrança, para a conciliação. O diário não guarda o NSU, então a recuperação não repete o reporte. Alternativa: depois do login, a recuperação consultar o pedido no servidor antes de desfazer. Custo se errado: um pagamento `UNVERIFIED` sem cobrança, que a conciliação mostra.
  2. **Venda "para conferência" não é desfeita na recuperação** (`409 CARD_REPORT_CONFLICT`, `403`, `5xx` esgotado, `outcome` desconhecido): exceção à frase do ADR 0017 "desfaz a venda pendente", porque o contrato manda não desfazer no conflito e os outros podem ter gravado. Ela sai do diário no "Conferido".
  3. **Simulador por propriedade de JVM, não por preferência:** diverge da letra da etapa ("o liga-desliga do simulador, nas preferências locais") para que nada na tela possa ligá-lo e o pacote de produção nunca o ligue. Para a demonstração: `java "-Dzeny.tef.simulator=true" -jar app\zeny-desktop.jar` (linha nova no `tools/server-env/LEIA-ME.md`).
  4. **O disco do desktop ganhou dados além do design §6.2** (endereço, último login e id do dispositivo): o terminal da estação (`com/zeny/desktop/tef`), o diário da venda em andamento (`…/tef/journal`: ids, valor, terminal e fase) e as vendas pendentes do simulador (`…/tef/simulator`, no máximo 50), além de `~/.zeny-desktop/tef.lock`. Nada de NSU, autorização, bandeira ou final. Cabe uma nota no ADR 0017, que é revisável.
  5. **Uma instância do app por usuário com TEF:** sem a trava (outra instância aberta), a segunda não oferece o TEF nem roda a recuperação.
  6. **Teto de 3 reportes por venda,** somando as repetições com a mesma chave e com chave nova; esgotado, a venda fica para conferência com "Repetir o reporte" (chave nova) nesta sessão.
  7. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela. A E03 entrou na `main`; sem a propriedade do simulador, a conta do hotel fica igual (teste), e o `Zeny.cmd` de produção agora zera as opções de JVM herdadas do ambiente.
- **Notas para a próxima etapa:**
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_TEF=1 timeout 600 ./gradlew :app:test --tests '*LiveTefCheck*' --rerun)`, com o `zeny-front` semeado. Cada execução grava 2 pagamentos TEF e 1 pedido recusado na última conta aberta de reserva da demonstração.
  - E04 (devolução Pix) não depende desta etapa; a E08 (roteiro do M8) precisa da linha do simulador acima para o roteiro e o pacote de demonstração.
  - O testador não rodou a verificação ao vivo nem testes de mutantes.

---

## E04 — Devolução Pix pelo provedor — #concluida

**Objetivo:** num pagamento Pix que entrou pelo provedor, a recepção pede a devolução de parte ou de todo o valor, com motivo, e passa pela aprovação de superior quando o servidor pede. A tela acompanha a situação até o provedor confirmar, quando o servidor registra o reembolso na conta, e quem tem turno aberto aloca um pedido "a alocar". As devoluções "a alocar" aparecem nas pendências do fechamento.

**Por que agora:** completa o Pix da M7 E15 com a volta do dinheiro, que a recepção precisa no cancelamento e no check-out (prioridade 1).

**Dependências:** E01.

**Escopo:**

- **Pedido:** `POST /api/v1/folios/{folioId}/refund-requests` (`paymentId`, valor, motivo), no turno aberto do usuário, com `APPROVAL_REQUIRED` pelo diálogo do M1 e a repetição com o `X-Approval-Token` e outra `Idempotency-Key`.
- **Leitura:** a lista por conta e a leitura do pedido, com `status`, o provedor e o código da recusa.
- **Alocação:** `POST …/refund-requests/{id}/allocate`, com `billing.payments.refund`.
- **Pendências do fechamento:** a lista `refundRequests` na tela da M6 E08, com o caminho para alocar.
- **Recusas em pt-BR:** `REFUND_REQUEST_NOT_INTEGRATED` (com o caminho do reembolso manual do M4), `PAYMENT_NOT_REFUNDABLE`, `REFUND_EXCEEDS_REFUNDABLE`, `FOLIO_CLOSED`, `PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED`, `CASHIER_SHIFT_REQUIRED`.

**Fora de escopo:**

- estorno de cartão (M7 E24 do servidor);
- o reembolso manual, que já existe (M4).

**Critérios de aceite:**

- [ ] Ao vivo no `zeny-front`, um Pix pago pela ação do mock é devolvido em parte: o pedido fica `AWAITING_REFUND`, a ação do mock confirma, e a conta mostra o reembolso `RECORDED` com o saldo certo.
- [ ] Ao vivo, uma devolução recusada pelo mock fica `FAILED`, com o código em pt-BR, e o valor volta ao reembolsável.
- [ ] Teste: com `APPROVAL_REQUIRED`, o diálogo do M1 abre, e a repetição leva o token e uma `Idempotency-Key` diferente da primeira. Repetir depois de erro de rede, sem aprovação, reaproveita a mesma chave.
- [ ] Teste: o pedido não muda o saldo até `RECORDED`, e o "a alocar" também não.
- [ ] Teste: as pendências do fechamento mostram as devoluções "a alocar" quando a lista vem com itens; com a lista vazia, a tela fica como antes.
- [ ] O motivo não vai para log (teste). Na VPS sem provedor, nenhum pagamento existente ganha ação nova, salvo se a H3 cair (veja as notas).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde.

**Revisão humana:** não

**Notas para o plano:**

- **H3:** confira ao vivo se `paymentIntentId` vem preenchido só no recebimento que entrou pelo provedor. Se vier, a ação "Devolver pelo provedor" aparece só nele. Se não, ela aparece nos pagamentos Pix e trata `REFUND_REQUEST_NOT_INTEGRATED`. Registre a escolha e, nesse caso, abra um `PF-NN` para o campo.
- A repetição com aprovação usa chave nova, ao contrário da regra geral de uma chave por intenção. Confira como o diálogo do M1 gera a chave da repetição nas outras ações sensíveis.
- O motivo fica no reembolso registrado e nunca na trilha nem na resposta do pedido.
- Partes independentes, para as ondas do plano: as pendências do fechamento não dependem do diálogo do pedido.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Chave de idempotência errada na repetição com aprovação** devolveria a recusa guardada. O teste do critério cobre.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-01 (`claude --agent orquestrador`, lote automático). **Revisão humana: não.** Pré-voo aditivo (código 11, servidor em `e611b1c130fa`, pin `db424c51c752` mantido).
- **Plano:** `docs/superpowers/plans/2026-12-01-m8-pagamentos-fiscal-restaurante-e04.md`, 3 fatias. Revisão de arquitetura dispensada (operações do pin pelo `core`, aprovação pelo ajudante existente; sem ADR novo ou contrário, contrato quebrado, migração, fronteira ou runtime novo); a `revisor-seguranca` confirmou a dispensa contra o diff. `Riscos:` autorização, dado pessoal ou segredo e, depois da revisão final (I1), concorrência.
- **Commits** (`fe3a4017..470b7cde` na branch `roadmap/m8-pagamentos-fiscal-restaurante`, MERGE_BASE `fe3a4017`):
  - **Task 1** (`41c031f..356e912`), `core`: `RefundRequestsFacade` (`request` como `ApprovableAction`, com a chave da `Intent` sem token e chave nova com o `X-Approval-Token`; `list` de todas as páginas, `get`, `allocate`), `ProviderRefundInput` com `problems()` e `toString()` sem motivo, `RefundRequestStatuses`; `EndOfDayPending.refunds` (`PendingRefund`), que antes era lido e descartado.
  - **Task 2** (`356e912..a8b601d`), `app`: porta `RefundRequestSource`, seção "Pedidos de devolução" na conta (situação, recusa em pt-BR, "Alocar" nos `UNALLOCATED` com `billing.payments.refund`) e a seção "Devoluções a alocar" na aba "Pendências" do fechamento, só com itens.
  - **Task 3** (`a8b601d..4f78979`, mais `13f8854` do gate): diálogo "Devolver pelo provedor" (`ProviderRefundState`: valor sugerido do reembolsável, motivo, aprovação pelo diálogo do M1, releitura de 5 s com o diálogo aberto), o botão só no pagamento Pix que é o `paymentId` de um pedido de recebimento Pix `RECORDED` da conta, a `LiveProviderRefundCheck` (opt-in `ZENY_LIVE_PROVIDER_REFUND`) e a linha no `tools/server-env/LEIA-ME.md` §6. O gate da construção ficou vermelho uma vez pelo texto do catálogo com duas frases (`ApiErrorAttackTest`), corrigido em `13f8854`.
  - **Testador de etapa** (`f5ebc4d`, opus high): 12 testes de ataque verdes (aprovação de ponta a ponta pela porta real do `core` contra servidor HTTP local, visibilidade do botão, concorrência da releitura e do "Alocar"); 1 defeito, D1 (= M4 da revisão).
  - **Correção da revisão final** (`f2d5a2d..470b7cd`): D1/M4, M1, M2, M5, M6, M7 e M8(b) (`261dcb2`); o teste do D1 do testador entrou sem mudança de asserção (`470b7cd`, só formatação e nome).
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, **0 Críticos**.
  - **I1:** o `Riscos:` não citava concorrência; o plano foi corrigido (`f2d5a2d`) e o testador, ainda em execução, recebeu o eixo.
  - **Menores:** M1 o texto de `PAYMENT_REFUND_PROVIDER_NOT_CONFIGURED` não fala mais em "cartão"; M2 o teste do `REFUND_EXCEEDS_REFUNDABLE` prende o valor digitado e uma chamada só; M3 coberto pelo `ProviderRefundApprovalKeyAttackTest` do testador; M4 a conta é relida uma vez quando o pedido do diálogo vira `RECORDED` (`skipNextFolioNotice`); M5 parâmetros novos do `FolioWiring` no fim; M6 KDoc do "Alocar"; M7 o opt-in nas entradas do `tasks.test`; M8(b) `PROVIDER_NOT_DONE` (recusa do provedor no pin) traduzido no catálogo.
  - Sem Crítico, por isso sem re-revisão; a correção foi conferida no diff pelo orquestrador.
  - **Integridade** (`check_test_integrity.py --base fe3a4017`): exit 1, na construção e depois da correção. `ASSERCAO_REMOVIDA` em `EndOfDayFacadeTest` (a asserção prendia o descarte de `refundRequests`; trocada por asserções mais fortes, prevista no plano) e dois `SEM_SOUL` (`41c031f`, `5e78629`, commits só de documento do orquestrador com o trailer separado do `Co-Authored-By` por linha em branco); a revisora julgou os três justificados.
  - **Scanner:** `osv-scanner` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou.
- **Critérios:**
  - [x] Ao vivo, Pix pago pela ação do mock e devolvido em parte: o pedido fica `AWAITING_REFUND` com o saldo igual, a ação confirma, e a conta tem o reembolso `RECORDED` 37 s depois, com o saldo subindo o valor devolvido (`LiveProviderRefundCheck`, em `4f78979`: 1 teste, 0 pulados, 0 falhas, 2 min 14 s; o pedido exigiu aprovação, porque a Recepcionista não tem `billing.payments.refund`, e a verificação aprovou com o aprovador do ambiente).
  - [x] Ao vivo, devolução recusada pela ação do mock → `FAILED`, com o texto em pt-BR e o reembolsável de volta ao de antes (mesma verificação; o código `PROVIDER_NOT_DONE` passou a ter texto próprio na correção).
  - [x] Com `APPROVAL_REQUIRED`, o diálogo do M1 abre, e a repetição leva o token e outra `Idempotency-Key`; repetir depois de erro de rede, sem aprovação, reaproveita a chave (`RefundRequestsFacadeTest`, `ProviderRefundStateTest`, `ProviderRefundApprovalKeyAttackTest`).
  - [x] O pedido não muda o saldo até `RECORDED`, nem o "a alocar" (`ProviderRefundStateTest`, `RefundRequestsStateTest`).
  - [x] As pendências do fechamento mostram as devoluções "a alocar" com itens; com a lista vazia, a aba fica como antes (`EndOfDayPendingRefunds*Test`).
  - [x] O motivo e o token não vão para log, `toString` nem preferências (`ProviderRefundLeakTest`, servidor HTTP real). Na VPS sem provedor, nenhum pagamento ganha ação nova: o botão exige um pedido de recebimento Pix `RECORDED` ligado ao pagamento (`ProviderRefundScreenTest`, `ProviderRefundVisibilityAttackTest`).
  - [x] Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `13f8854` e de novo em `470b7cd` (BUILD SUCCESSFUL; 92 arquivos, 0 falhas); lint dentro do `build`.
- **Dívida:**
  - O `ProviderRefundDoubleRereadTest` repete os 4 testes de visibilidade do `ProviderRefundVisibilityAttackTest` (a cópia levou o arquivo inteiro).
  - `RefundRequestsState.skipNextFolioNotice()`: se a leitura silenciada for descartada por uma leitura mais nova, o silêncio passa para a seguinte, e um `RECORDED` visto só nela não relê a conta (custo: a conta relida no próximo evento ou ao reabrir).
  - Um pedido por abertura do diálogo: depois de enviado, um novo pedido exige fechar e reabrir.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **H3 caiu:** a ação "Devolver pelo provedor" fica só no pagamento ligado a um pedido de recebimento Pix `RECORDED` da conta, e não em todo Pix (como a nota da etapa sugeria). Evita um botão que sempre falha com `REFUND_REQUEST_NOT_INTEGRATED` na VPS. Custo: um Pix integrado que chegue à conta por outro caminho fica sem o botão (resta o "Reembolsar"); uma leitura a mais de pedidos de recebimento por leitura da conta. Pedido ao servidor: `PF-14` (`docs/pedidos-servidor.md`; captura no brain em 2026-12-01).
  2. **O motivo continua visível no campo travado do diálogo aberto** depois de enviado; a regra "a tela não o mostra depois" vale para a lista, a resposta e as reaberturas.
  3. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela. A E04 entrou na `main`; sem pedido de recebimento Pix `RECORDED`, a conta do hotel fica igual (teste), e o fechamento sem devoluções também.
- **Notas para a próxima etapa:**
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_PROVIDER_REFUND=1 timeout 900 ./gradlew :app:test --tests '*LiveProviderRefundCheck*' --rerun)`, com o `zeny-front` semeado. Cada execução grava 1 Pix, 1 devolução `RECORDED` e 1 `FAILED` na última conta aberta de reserva, e usa o aprovador `ZENY_LIVE_APPROVER_*`.
  - E08 (roteiro do M8): a devolução se aprova ou recusa com `fake-psp-acao aprovar|recusar devolucao <id>` (`LEIA-ME` §6); como a Recepcionista não tem `billing.payments.refund`, o roteiro passa pela aprovação do Gerente.
  - O testador não atacou a queda de conexão real de ponta a ponta, o `ApprovalCoordinator` real de ponta a ponta, a releitura dupla quando é a releitura de 5 s que vê o `RECORDED`, nem o "Alocar" com conta encerrada ou sem turno de ponta a ponta.
  - Processo: o `sleep` em segundo plano sem `timeout` explícito para em 10 min; e o trailer `Soul:` precisa estar no mesmo parágrafo do `Co-Authored-By`.

---

## E05 — Garantia com cartão na reserva: lista e remoção — #concluida

**Objetivo:** no detalhe da reserva, a recepção vê os cartões de garantia (bandeira, 4 últimos, validade, situação e prazo do expurgo; o titular só no ativo) e remove um token ativo, com confirmação. O registro pelo desktop fica para a E06.

**Por que agora:** a garantia de reserva com cartão é parte da caução e do no-show (prioridade 1). Listar e remover não dependem do fornecedor e já dão à recepção o caminho de apagar um token a pedido do hóspede (LGPD).

**Dependências:** E01 (o provedor de cartão falso, sem o qual o seed não registra o token de demonstração).

**Escopo:**

- `GET /api/v1/reservations/{id}/card-tokens` e `POST …/{tokenId}/remove` (`Idempotency-Key`), com as recusas `CARD_TOKEN_NOT_FOUND` e `CARD_TOKEN_NOT_ACTIVE` em pt-BR;
- a seção "Garantia com cartão" no detalhe da reserva;
- o `demo-seed` registra pela API um token fictício numa reserva de demonstração, sem número de cartão.

**Fora de escopo:**

- registrar o token pelo desktop (E06);
- cobrar com o token (nenhuma operação do pin recebe o id do token, salvo a remoção).

**Critérios de aceite:**

- [x] Ao vivo no `zeny-front`, a reserva semeada mostra o token ativo com bandeira, 4 últimos e validade. Remover pede confirmação, e depois a linha mostra "removido", sem o titular.
- [x] Teste: o token do provedor nunca aparece na tela nem no log; o titular aparece só no token ativo; uma situação desconhecida não derruba a tela.
- [x] Teste: sem `reservations.reservations.manage`, a remoção não aparece; com a lista vazia, a seção não aparece, e o detalhe da reserva fica como antes.
- [x] Repetir a remoção depois de erro de rede reaproveita a mesma `Idempotency-Key` (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde.

**Revisão humana:** não

**Notas para o plano:**

- O registro pelo seed exige o provedor de cartão "com conexão" (E01). Os campos têm formato fixo no contrato (`CardTokenRequest`), e o servidor recusa o que parecer número de cartão.
- O titular é dado pessoal: trate como os outros dados do hóspede (fora de log e de preferências).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Nenhum relevante além dos da E01.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-01 (`claude --agent orquestrador`, lote automático). Revisão humana: não.
- **Plano:** `docs/superpowers/plans/2026-12-01-m8-pagamentos-fiscal-restaurante-e05.md`, 2 fatias. Revisão de arquitetura dispensada (operações do pin pelo `core`, ADR 0017 seguido sem mudança; sem ADR novo ou contrário, contrato quebrado, migração, fronteira ou runtime novo); a `revisor-seguranca` confirmou a dispensa contra o diff. `Riscos:` autorização e dado pessoal ou segredo.
- **Commits** (`372277db..` na branch `roadmap/m8-pagamentos-fiscal-restaurante`):
  - **Task 1** (`372277d..802fe1a`): `core` com `ReservationsFacade.cardTokens` e `removeCardToken` (`Idempotency-Key` da `Intent`), `ReservationCardToken` sem campo de token e com o titular só no `ACTIVE` (descartado em `REMOVED`/`PURGED` mesmo que o servidor o mande), `CardTokenStatuses`; `demo-seed` com `CardTokenSeeder`, que registra na reserva `DEMO-FUT-F1` (`CardTokenSeeder.RESERVATION_EXTERNAL_ID`) um token fictício `VISA` `4242` `12/2030` (token aleatório de `SecureRandom`, nunca 13 dígitos seguidos) depois de ligar o `FAKE_PSP`; provedor ausente ou `422 PAYMENT_CARD_PROVIDER_NOT_CONFIGURED` → "pulado".
  - **Task 2** (`802fe1a..bd19a23`, mais `053721a` do gate): seção "Garantia com cartão" no `ReservationDetailPanel` (`CardTokensSection.kt`), lida pela `ReceptionSource`; "Remover" só no `ACTIVE`, com confirmação, nos donos com gestão (Recepção, Reservas, Pendências) e só com `reservations.reservations.manage`; FNRH e fechamento sem remoção; `LiveCardTokenCheck` (opt-in `ZENY_LIVE_CARD_TOKEN`) e a linha no `tools/server-env/LEIA-ME.md` §6. O gate da construção ficou vermelho uma vez (`ZENY_LIVE_CARD_TOKEN` sem `inputs.property` da tarefa `test`), corrigido em `053721a`.
  - **Testador de etapa** (`9a073b7`, opus high): 19 testes de ataque verdes (permissão nos três donos, idempotência da remoção com 403/500/502/`IDEMPOTENCY_KEY_IN_USE`/duplo clique, respostas atrasadas de outra reserva, leitura 503/403, situações sem titular); 0 defeitos de produção.
  - **Correção da revisão final** (`053721a..547c479`): M2 no código (`1b1f65b`: cancelar depois de resultado desconhecido relê a lista); I1, M1, M3 e M4 nos testes (`547c479`: chave nova no mesmo estado depois de 200 e de 409, erro de leitura com "Tentar de novo" de ponta a ponta, lista vazia com a árvore igual à de antes, limpeza do token extra no `finally` da verificação ao vivo).
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos, 1 Importante (I1, lacuna de teste da chave nova) e 4 Menores, todos tratados na rodada de correção (conferido no diff; sem Crítico, sem re-revisão). Scanner: `osv-scanner` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou. Integridade (`--base 372277db`, também depois da correção): nenhum apontamento.
- **Critérios verificados:**
  - [x] Ao vivo no `zeny-front` semeado: `DEMO-FUT-F1` tem o token `ACTIVE` `VISA` `4242` `12/2030` com titular; um token extra registrado é removido pelo `core` e fica `REMOVED` sem titular, com o semeado ainda `ACTIVE` (`LiveCardTokenCheck`, 1 teste, 0 pulados, 0 falhas, de novo em `547c479`). A confirmação e a linha "Removido" na tela: `CardTokensTest`.
  - [x] Token nunca na tela nem no log, titular só no ativo, situação desconhecida como "Outro (FROZEN)": `ReservationCardToken*Test` (`core`), `CardTokensTest`, `CardTokensAtaqueTest`, `DemoSeedCardTokenAtaqueTest`.
  - [x] Sem `reservations.reservations.manage`, sem "Remover"; lista vazia sem seção e com o detalhe igual ao de antes: `CardTokensTest`, `CardTokensOwnersAtaqueTest`.
  - [x] Repetir a remoção depois de erro de rede usa a mesma `Idempotency-Key`; resposta definitiva gera outra: testes do `core` e `CardTokensTest`/`CardTokensAtaqueTest`.
  - [x] Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `053721a` (BUILD SUCCESSFUL; 92 arquivos, 0 falhas) e no HEAD do fechamento (relatório do lote); lint dentro do `build`.
  - Produção: sem token na reserva (a VPS sem provedor de cartão), a seção não aparece e o detalhe fica igual (teste).
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela. A E05 entrou na `main`; sem token de cartão na reserva, o detalhe do hotel fica igual (teste).
  2. **5xx com `Problem` na remoção fecha o diálogo e relê** (resultado guardado sob a chave; repetir só devolveria o mesmo 5xx); só falha de rede, `IDEMPOTENCY_KEY_IN_USE` ou 5xx de proxy mantêm "Tentar de novo" com a mesma chave. Regra única do resultado desconhecido do M4.
- **Dívida:** nenhuma da revisão. Fora da etapa, apontado pelo testador: o `app` mostra o `detail` do servidor quando o `code` não está no catálogo (comportamento preexistente do `ErrorCatalog`; todos os códigos da E05 estão no catálogo).
- **Notas para a próxima etapa:**
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/seed-secrets.env; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_CARD_TOKEN=1 timeout 900 ./gradlew :demo-seed:test --tests '*LiveCardTokenCheck*' --rerun)`, com o `zeny-front` semeado pelo seed desta etapa; cada execução deixa um token `REMOVED` a mais na `DEMO-FUT-F1`.
  - E06 (ainda `#bloqueada` pelo fornecedor, D1): o registro pelo desktop usa a porta do `core` a criar no molde de `removeCardToken`; o seed já tem a porta `CardTokenGateway.register`. E08: o roteiro mostra a seção na `DEMO-FUT-F1` e a remoção.

---

## E06 — Registro do token pelo componente do provedor — #bloqueada

**Objetivo:** a recepção registra o cartão de garantia de uma reserva pelo componente do provedor escolhido, que gera o token sem que o desktop veja o número do cartão, e o desktop grava o token com `POST /api/v1/reservations/{id}/card-tokens`.

**Por que agora:** fecha a garantia com cartão (prioridade 1), mas depende do fornecedor.

**Dependências:** E05.

**Escopo:** o componente do provedor embutido no desktop conforme o ADR da integração (a escrever com o fornecedor), o registro com `Idempotency-Key` e as recusas `PAYMENT_CARD_TOKEN_INVALID`, `RESERVATION_CARD_TOKEN_NOT_ALLOWED`, `CARD_NUMBER_NOT_ACCEPTED` e `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED` em pt-BR.

**Fora de escopo:** qualquer campo de número de cartão no desktop ([ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md)).

**Critérios de aceite:**

- [ ] O registro grava o token gerado pelo componente, e a lista da E05 o mostra ativo.
- [ ] Nenhum número de cartão passa pelo código do desktop (inspeção e teste conforme o componente).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação em homologação do provedor escolhido.

**Revisão humana:** sim. Primeira integração com o provedor de cartão real.

**Notas para o plano:** o servidor não tem operação de tokenização nem expõe a configuração pública do componente no pin. Quando o fornecedor existir, a rodada do M0 avalia se falta um `PF-NN` para isso.

**Bloqueios:**

- **Causa:** o provedor de cartão não foi escolhido (Q-05 do servidor), e o registro exige o componente de tokenização dele.
- **Evidência:** `registerReservationCardToken` no `api/openapi.yaml` em `db424c51c752` guarda "o token que o componente do provedor gerou"; o `zeny.payments.card-provider` do servidor é vazio por padrão, e o único provedor é o `FAKE_PSP`, sem componente; os adaptadores reais (M7 E09 e E10 do servidor) estão `#bloqueada`.
- **Impacto:** a recepção não registra cartão de garantia pelo desktop. A lista e a remoção (E05) funcionam.
- **Ação de desbloqueio:** o usuário escolhe o provedor de cartão; o servidor integra o adaptador e, se preciso, expõe a configuração do componente; o arquiteto escreve o ADR da integração do componente no desktop. Então registrar a decisão em D1 e trocar a tag desta etapa para `#pendente` (índice e título).

**Riscos e mitigação:**

- O componente pode exigir navegador embutido. A decisão vai no ADR da integração.

**Evidências e handoff:**

- Plano: —
- Commits: —
- Revisão final: —
- Critérios verificados: —
- Decisões para o usuário: —
- Notas para a próxima etapa: —

---

## E07 — Simulação do expurgo dos dados sensíveis — #concluida

**Objetivo:** quem tem `guests.purge.simulate` abre, na gestão, a simulação do expurgo dos dados sensíveis da FNRH: o modo do job, o prazo, o instante de corte e as contagens (no prazo, a expurgar, retidos por estadia e pela FNRH), cada uma explicada em pt-BR. A tela só lê e avisa que a consulta fica na trilha de auditoria.

**Por que agora:** é a revisão que antecede ligar o modo `PURGE` em produção (procedimento do servidor em `docs/operacao/implantacao.md`). Sem a tela, a revisão exige `curl`. Prioridade 3.

**Dependências:** nenhuma neste roadmap.

**Escopo:** `GET /api/v1/guests/sensitive-data-purge/simulation` e a entrada no menu de gestão, só com a permissão.

**Fora de escopo:** ligar ou mudar o modo (configuração do host do servidor); a trilha (já na M7 E10).

**Critérios de aceite:**

- [x] Ao vivo no `zeny-front`, o Gerente semeado abre a simulação e vê as contagens, o modo e o prazo, e a trilha de auditoria mostra a consulta.
- [x] Teste: cada contagem tem rótulo e explicação pt-BR, e um modo desconhecido não derruba a tela.
- [x] Teste: sem `guests.purge.simulate`, a entrada não aparece no menu. Na VPS, os papéis criados antes do servidor novo não têm a permissão, e o menu fica como antes até alguém concedê-la.

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde.

**Revisão humana:** não

**Notas para o plano:**

- A M0 E06 registra se o Gerente semeado recebe a permissão. Se não, o seed a concede (perfil de demonstração).
- A descrição de cada campo está em `SensitiveDataPurgeSimulationResponse` no contrato.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Nenhum relevante.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-02 (`claude --agent orquestrador`, lote automático). Revisão humana: não.
- **Plano:** `docs/superpowers/plans/2026-12-02-m8-pagamentos-fiscal-restaurante-e07.md`, 2 fatias. Revisão de arquitetura dispensada (operação do pin pelo `core`, no molde das seções da "Gestão"; sem ADR novo ou contrário, contrato quebrado, migração, fronteira ou runtime novo); a `revisor-seguranca` confirmou a dispensa contra o diff. `Riscos:` autenticação ou autorização.
- **Commits** (`a3ef2073..` na branch `roadmap/m8-pagamentos-fiscal-restaurante`):
  - **Task 1** (`fdd29ed..40a733a`, mais `7384254` do gate): `core` com `GuestPurgeFacade.simulation()` (`ZenyCore.guestPurge`), `PurgeSimulation` (os dez campos do contrato; modo cru, inclusive desconhecido) e `PurgeModes`; `LivePurgeSimulationCheck` (opt-in `ZENY_LIVE_PURGE_SIMULATION`) e a linha no `tools/server-env/LEIA-ME.md` §6. O gate da construção ficou vermelho uma vez (`inputs.property` do opt-in quebrado em várias linhas, recusado pela trava de `tests/test_seed_live_optins*.sh`), corrigido em `7384254`.
  - **Task 2** (`40a733a..0ccd759`): seção "Expurgo de dados sensíveis" na "Gestão" (`PurgeSimulationSource`, `PurgeSimulationState`, `PurgeSimulationScreen`, `PurgeSimulationText`), pedida só com `guests.purge.simulate`; a permissão entrou no conjunto da área `MANAGEMENT`; a ação `guests.sensitive-data-purge.simulate` ganhou o rótulo "Simulação do expurgo de dados sensíveis" na "Auditoria". A seção lê ao abrir e só de novo por "Simular de novo", desabilitado durante a leitura.
  - **Testador de etapa** (`33f514f`, `2373386`, opus high): 19 testes de ataque (fuso lido uma vez, cliques repetidos, nada relê sozinho, `asOf` com deslocamento, nenhum texto cru, Gerente antigo com `audit.read` sem a seção); 1 defeito de produção: `403` sem corpo de problema oferecia "Tentar de novo".
  - **Correção da revisão final** (`2373386..bdc744a`): o defeito do testador; `408`/`429` com "Tentar de novo"; `4xx` limpa o quadro anterior; margem de 2 min no relógio da verificação ao vivo; testes de autorização reforçados (I2).
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos, 2 Importantes (I1 e I2, lacunas de teste) e 6 Menores. I1 coberto pelo teste do testador (`noTextOnScreenHasJsonFieldNamesOrRawMode`); I2, M1, M2 e M4 corrigidos em `bdc744a` (conferido no diff; sem Crítico, sem re-revisão); M3 coberto pelo testador; M5 (TDD invertido na Task 2) e M6 (saída bruta ao vivo só no relatório) ficam como notas. Scanner: `osv-scanner` nos 7 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou. Integridade (`--base a3ef2073`, também depois da correção): nenhum apontamento.
- **Critérios verificados:**
  - [x] Ao vivo no `zeny-front` (servidor `db424c51c752`): o Gerente semeado lê a simulação (modo `SIMULATE`, prazo 30 dias, teto 30 dias, contagens 0); a Recepcionista recebe `403`; a trilha tem a entrada `guests.sensitive-data-purge.simulate` do Gerente (`LivePurgeSimulationCheck`, 1 teste, 0 pulados, 0 falhas, em `bdc744a`). A tela: `PurgeSimulationScreenTest` e `PurgeSimulationScreenEdgeTest`.
  - [x] Cada contagem com rótulo e explicação pt-BR, modo desconhecido como "Outro (ARCHIVE)": `PurgeSimulationScreenTest`, `PurgeSimulationStateTest`, `PurgeSimulationScreenEdgeTest`, `GuestPurgeFacadeTest`, `GuestPurgeFacadeEdgeTest`.
  - [x] Sem `guests.purge.simulate`, nem a seção nem a porta; áreas iguais às de antes: `AreasTest`, `ManagementAreaPurgeSimulationTest`, `ManagementAreaPurgeSimulationEdgeTest`.
  - [x] Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `7384254` e em `bdc744a` (BUILD SUCCESSFUL; 92 arquivos, 0 falhas); lint dentro do `build`.
  - Produção: os papéis da VPS criados antes do servidor novo não têm `guests.purge.simulate`; o menu fica igual até alguém concedê-la no editor de perfis (M7 E05).
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela. A E07 entra na `main`; sem a permissão nova, nada muda na tela do hotel (teste).
  2. **A seção lê ao abrir** (cada abertura grava uma entrada na trilha), sem botão "Simular" antes da primeira leitura. Alternativa: exigir um clique antes de ler.
  3. **O Gerente semeado não tem `audit.read`**, então não vê a própria consulta na "Auditoria" do app; a verificação ao vivo lê a trilha como administrador. Se o usuário quiser o Gerente lendo a trilha, é concessão no perfil (seed ou servidor).
- **Dívida:** Menor: a linha de igualdade `visibleAreas(role) == visibleAreas(role - "guests.purge.simulate")` de `AreasTest` é tautológica (as asserções ao lado e os testes da `ManagementArea` cobrem o ponto).
- **Notas para a próxima etapa:**
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/seed-secrets.env; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_PURGE_SIMULATION=1 timeout 900 ./gradlew :demo-seed:test --tests '*LivePurgeSimulationCheck*' --rerun)`; cada execução grava uma entrada na trilha. No `zeny-front`, as contagens são todas 0.
  - E08: o roteiro abre a seção como Gerente; a seção de atualização do hotel lista `guests.purge.simulate` entre as permissões a conceder.
  - Ambiente: depois de reiniciar o Docker, `proxy` e `fake-psp` do `zeny-front` ficam `Exited`; o `up -d --pull never` do LEIA-ME os sobe sem reseed.

---

## E08 — Roteiro do M8 e atualização do hotel (leva da rodada 6) — #em-andamento

**Objetivo:** existe o `docs/demo/roteiro-m8.md` (a criar), que o usuário executa no Windows com o pacote de demonstração, mostrando o Smart POS, o TEF simulado, a devolução Pix, a garantia com cartão e a simulação do expurgo, com as ações do mock. Existe também a seção de atualização do hotel: o que muda para a recepção, as condições (servidor da VPS, permissões a conceder) e o que só aparece com fornecedor.

**Por que agora:** fecha a leva da rodada 6 com uma build testável (regra dos marcos) e prepara a atualização de produção.

**Dependências:** E02, E03, E04, E05, E07.

**Escopo:** o roteiro, o pacote de demonstração regenerado, a seção de atualização do hotel e as verificações ao vivo de todas as etapas da leva.

**Fora de escopo:** a implantação na VPS (fica com o usuário); a E06.

**Critérios de aceite:**

- [ ] O roteiro começa pela recriação (regra 5) e cobre cada etapa da leva, com o resultado esperado de cada passo.
- [ ] Todas as verificações ao vivo das etapas da leva passam juntas contra o `zeny-front` recriado e semeado, na ordem do roteiro.
- [ ] A seção de atualização do hotel lista as condições (servidor da VPS em `db424c51c752` ou depois; permissões novas a conceder), o que muda na tela sem fornecedor (nada, salvo o que cada etapa registrou) e o que só aparece com fornecedor.
- [ ] O pacote de produção gerado da `main` não leva o mock nem o simulador (os testes das E01 e E03).
- [ ] O usuário executou o roteiro no Windows com o pacote desta etapa e aprovou.

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` → verde.
- Roteiro executado pelo usuário no Windows.

**Revisão humana:** sim. Só o usuário executa o roteiro no Windows e decide a atualização do hotel.

**Notas para o plano:** a próxima rodada do M0 pode acrescentar etapas a este roadmap. Esta etapa fecha só a leva da rodada 6; a leva seguinte terá o próprio fechamento.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O seed fica lento com o provedor e os tokens.** Meça e registre. **Medido (2026-12-02):** 13,3 s contra o `zeny-front` recriado (20 s com o Gradle), com o provedor e o token de garantia.

**Evidências e handoff:**

- **Decisão da atualização do hotel (usuário, 2026-12-03, por entrevista, opção recomendada):** o hotel não recebe esta leva sozinha. A atualização é uma só, com as levas das rodadas 6 e 7, depois de a E16 ser aprovada no Windows (no gate do M6, com a lista acumulada). Falta só o Windows (entrada 14).
- **Estado (2026-12-02, 23:50): `#em-andamento`, "Aguardando o Windows e a decisão da atualização do hotel"** (`claude --agent orquestrador`, lote automático). **Revisão humana: sim, pendente.** A construção, o testador de etapa, a revisão final, a correção, o gate, o `smokeTest`, as verificações ao vivo da leva e o pacote estão limpos, e a etapa foi integrada na `main`. Faltam só o usuário executar o `roteiro-m8.md` no Windows com o pacote desta etapa (regra 7 do README; entrada 14 da lista "Validações acumuladas no Windows") e decidir a atualização do hotel pelo `docs/implantacao/atualizacao-m8.md`. A aprovação fecha a etapa `#concluida`; uma reprovação a reabre com uma rodada de correção. Pré-voo aditivo (código 11, servidor em `28e69a9fb17e`, pin `db424c51c752` mantido).
- **Plano:** `docs/superpowers/plans/2026-12-02-m8-pagamentos-fiscal-restaurante-e08.md`, 2 fatias. Revisão de arquitetura dispensada (só documentos e o `package.sh` da demonstração copiando mais um arquivo; sem ADR, contrato, migração, fronteira ou runtime novo); a `revisor-seguranca` confirmou a dispensa contra o diff. `Riscos:` dado pessoal ou segredo.
- **Commits** (`7cff228..8a56710` na branch `roadmap/m8-pagamentos-fiscal-restaurante`):
  - **Task 1** (`f2ac226..29a4d25`): `docs/demo/roteiro-m8.md` (do zero, sem acumular os roteiros do M1 ao M5: preparação, recriação no dia, E01 Pix pelo provedor, E02 Smart POS, E03 TEF simulado, E04 devolução Pix com aprovação, E05 garantia com cartão, E07 expurgo, "Erros comuns" e "Recomeçar do zero"); o `tools/server-env/package.sh` exige e leva o `roteiro-m8.md`; LEIA-ME e README apontam o M8 como a leva atual e o `roteiro-m5.md` como a demo acumulada do M1 ao M5; `tests/test_roteiro_m8.sh`.
  - **Travas do testador** (`8bb7e45..cdb6b5f`, despacho escopado): fixtures e travas do pacote com o `roteiro-m8.md` e `tests/test_package_roteiro_m8_ataque.sh`; `cdb6b5f` tira do índice um relatório de workspace versionado por engano em `ae381ec`.
  - **Task 2** (`cdb6b5f..db3a7ed`): os roteiros do M1 ao M5 listam o `roteiro-m8.md` no conteúdo do pacote; `docs/implantacao/atualizacao-m8.md` (condições, permissões por papel, o que muda sem fornecedor, o que só aparece com fornecedor, pacote de produção); `tests/test_atualizacao_m8.sh`.
  - **Testador de etapa** (`265142c`, sonnet): `tests/test_etapa_m8_ataque.sh` (ação do mock no passo certo e igual ao LEIA-ME §6, rótulos em negrito no app, nenhum dado pessoal, cartão, senha em linha do PowerShell ou permissão inexistente, pacote de produção sem o provedor falso), com mutantes detectados; 0 defeitos de produto.
  - **Correção da revisão final** (`8a56710`): I1 e M1 a M7.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos, 1 Importante e 7 Menores, todos corrigidos: I1 (o documento tratava `c942a356df5f` como o servidor do hotel; a build da inauguração já exige `db424c51c752`), M1 (o TEF nunca aparece na produção), M2 ("nunca liga o simulador": o código está no JAR), M3 (causas do "Pedir Pix" e do "Cartão no terminal"), M4 (wrappers redundantes nos testes), M5 (trava das aspas com os rótulos em negrito), M6 (linha "Expurgo em" na garantia), M7 (regerar o pacote de produção da `main`). Conferido no diff; sem Crítico, sem re-revisão. Scanner: `osv-scanner` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou. Integridade (`--base 7cff228`, também depois da correção): exit 1, 3 `ASSERCAO_REMOVIDA` (o ponteiro do roteiro atual em `tests/test_docs.sh` e a marca "(gate atual)" → "(leva atual" em `tests/test_package_roteiro_m3_ataque.sh`), julgadas justificadas pela revisora (a trava ficou mais forte).
- **Critérios verificados:**
  - [x] O roteiro começa pela recriação (regra 5) e cobre E01, E02, E03, E04, E05 e E07, com o resultado esperado de cada passo: `tests/test_roteiro_m8.sh`, `tests/test_etapa_m8_ataque.sh`.
  - [x] Todas as verificações ao vivo da leva passaram juntas, na ordem do roteiro, contra o `zeny-front` recriado do zero (`down.sh -v` e `up.sh` em 38 s, servidor `db424c51c752`) e semeado, em `db3a7ed`: `LivePaymentProvidersCheck` 1/0/0, `LiveFakePspCheck` 2/0/0, `LiveReceiptRequestsCheck` 1/0/0, `LiveFakePspCardCheck` 3/0/0, `LiveSmartPosCheck` 2/0/0, `LiveTefCheck` 3/0/0, `LiveProviderRefundCheck` 1/0/0, `LiveCardTokenCheck` 1/0/0, `LivePurgeSimulationCheck` 1/0/0 (15 testes, 0 pulados, 0 falhas). `smokeTest`: 1 teste, 0 pulados. A correção depois disso só mudou documentos e testes de shell.
  - [x] A seção de atualização do hotel (`docs/implantacao/atualizacao-m8.md`) lista as condições (servidor da VPS em `db424c51c752` ou depois; `merge-base --is-ancestor db424c51c752 inauguracao-2026-12-03` no servidor → 0, conferido também pelo orquestrador), as permissões a conceder (`guests.purge.simulate` é a única nova desde `c942a356df5f`), o que muda sem fornecedor e o que só aparece com fornecedor: `tests/test_atualizacao_m8.sh`.
  - [x] O pacote de produção gerado da branch não leva o mock nem liga o simulador: gerado num clone temporário em `265142c` (`front_dirty=false`; arquivos `LEIA-ME.md`, `VERSAO.txt`, `Zeny.cmd`, `app/zeny-desktop.jar`, `roteiro-inauguracao.md`; nenhum texto do provedor falso; o JAR sem entradas `fakepsp` nem `wiremock`), mais `tests/test_prod_package_fake_psp.sh` e `tests/test_prod_package_tef.sh` no gate. O `build/prod-package/` do checkout principal (o da inauguração) não foi tocado.
  - [ ] O usuário executou o roteiro no Windows com o pacote desta etapa e aprovou: pendente (regra 7).
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `db3a7ed` (95 arquivos, 0 falhas) e em `8a56710` (96 arquivos, 0 falhas); lint dentro do `build`.
  - Pacote de demonstração regenerado em `build/demo-package/` do checkout principal: `VERSAO.txt` com `front_commit=8a567101…`, `front_dirty=false`, servidor `db424c51c752`, `roteiro-m1.md` a `roteiro-m5.md` e `roteiro-m8.md`, e `images/zeny-server-images.tar` regravado por `save-images.sh`.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela. A E08 só traz documentos e o pacote de demonstração; a build da inauguração não muda.
  2. **O `roteiro-m8.md` não acumula os roteiros anteriores:** vai do zero só até a leva da rodada 6; os roteiros do M6 e do M7 não existem, e o acumulado do M1 ao M5 segue no `roteiro-m5.md`. Alternativa: juntar os passos do `roteiro-m5.md`.
  3. **A atualização do hotel vive em `docs/implantacao/atualizacao-m8.md`** e não entra no pacote de produção (o pacote é o da inauguração). A remissão no fim do roteiro cita o caminho sem ".md", porque a trava `roteiro_check_md_refs` do testador recusa `.md` citado que não vai no pacote. Alternativa: copiar o documento no `prod-package.sh`.
  4. **A coluna "papel sugerido" das permissões é sugestão da demonstração:** só `guests.purge.simulate` → Gerente está confirmado no servidor; `billing.payments.refund` vai sugerido ao Gerente (a Recepcionista pede aprovação), os demais à Recepcionista. Quem decide é o hotel.
  5. **O pacote de produção do critério 4 foi gerado num clone temporário**, para não sobrescrever o `build/prod-package/` do checkout principal, que é o da inauguração de 03/12. Para levar a leva ao hotel, regere o pacote da `main` (`./gradlew :app:desktopJar` e `bash tools/prod-package/package.sh`).
- **Dívida:** nenhuma em aberto da revisão final.
- **Notas para a próxima etapa:**
  - **`.server/seed-secrets.env` continua desalinhado** com a senha do administrador do `zeny-front` (nota 3 da M0 E06): o seed e as verificações ao vivo rodaram exportando `ZENY_SEED_ADMIN_PASSWORD` e `ZENY_LIVE_ADMIN_PASSWORD` a partir da `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env`, num subshell. **Ação do usuário:** copiar essa senha para `ZENY_SEED_ADMIN_PASSWORD` em `.server/seed-secrets.env` (e para `ZENY_LIVE_ADMIN_PASSWORD` em `.server/live-secrets.env`).
  - As verificações ao vivo deixam dados na demo (Pix, venda Smart POS e TEF, devolução, token removido, entrada na trilha): recrie o `zeny-front` antes de executar o roteiro.
  - O roteiro não foi executado na tela: o saldo citado do hóspede vem do roteiro do M5, e a posição do botão "Terminal TEF desta estação" e a linha do pagamento TEF foram descritas pelo código; o roteiro manda anotar o saldo e comparar.
  - A próxima rodada do M0 pode acrescentar etapas a este roadmap; esta etapa fecha só a leva da rodada 6.

---

## E09 — Provedor falso: pré-autorização, captura, liberação e estorno no Smart POS — #concluida

**Objetivo:** o mock do provedor falso no `zeny-front` (E01) atende as rotas novas do protocolo do `FAKE_PSP` no pin `28e69a9fb17e`: a order de pré-autorização (captura manual), a captura total ou parcial da order autorizada, o cancelamento da order (a liberação e a order vencida) e o estorno da venda. Uma ação do operador aprova ou recusa cada uma, como as da E01. Com isso, as etapas E10, E14 e E15 são demonstráveis ao vivo.

**Por que agora:** a caução Smart POS e o estorno Smart POS só são confirmados pela consulta ao provedor. Sem o mock, nada disso aparece na demo.

**Dependências:** E01. Pré-requisito do bloco: a M0 E07 (o servidor em `28e69a9fb17e`).

**Escopo:**

- **Stubs** das rotas novas que o servidor fixado chama, lidas em `FakePspTerminalWire` e `FakePspPaymentProvider` do pin (só leitura) e nos testes `FakePspTerminal*WireTest` do servidor: a order com captura manual, a captura (`POST /v1/orders/{id}/capture`, com `X-Idempotency-Key`), o cancelamento e o estorno, com o estado por order.
- **Ação do operador** (`fake-psp-acao`): aprovar ou recusar a pré-autorização, a captura, o cancelamento e o estorno, e listar o que está pendente, como as ações da E01 (`LEIA-ME` §6).
- **Verificação ao vivo nova**, que exercita pelo servidor do `zeny-front` cada operação nova com aprovação e com recusa.
- `tools/server-env/LEIA-ME.md` §6 com as ações novas.

**Fora de escopo:**

- as telas (E10, E14 e E15);
- o TEF, que não passa pelo provedor (o simulador da estação é do `app`, na E11 e na E14);
- o pacote de produção, que continua sem o mock (teste da E01).

**Critérios de aceite:**

- [x] Ao vivo, uma pré-autorização Smart POS pedida pela API (`POST …/card-authorization-requests` com `SMART_POS`) fica `AUTHORIZED` depois da ação de aprovar, e outra fica `DECLINED` depois da ação de recusar.
- [x] Ao vivo, a captura parcial de uma pré-autorização aprovada fica `CAPTURED`, com o capturado e o liberado somando o pré-autorizado, e a liberação de outra fica `RELEASED`.
- [x] Ao vivo, o estorno de uma venda Smart POS aprovada pela E02 (`POST …/refund-requests`) fica com o reembolso `RECORDED` depois da ação de aprovar, e outro fica `FAILED` depois da ação de recusar.
- [x] Uma intenção Smart POS que vence com a order enviada não deixa pedido `FAILED` na fila "Pedidos ao provedor" por rota ausente (verificação ao vivo ou leitura da fila).
- [x] As verificações ao vivo da leva da rodada 6 (as nove da E08) continuam verdes.
- [x] O pacote de produção continua sem o mock (`tests/test_prod_package_fake_psp.sh`), e nenhum dado de cartão real aparece nos stubs.

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` recriado e semeado → verde.

**Revisão humana:** não

**Notas para o plano:**

- **H5:** confira cedo se o WireMock da E01 basta (cenários e o `serveEventListeners` `webhook` por order). Se não bastar, pare e registre antes de inventar um mock próprio: o ADR 0018 só admite o mínimo, e o `PF-13` pede o mock do servidor.
- A captura do Smart POS não está documentada na API Orders do adquirente real (captura M7 E26 do servidor). O mock segue o fio do `FAKE_PSP`, que é a fonte aqui.
- A revisão de arquitetura do plano é decisão do orquestrador: o mock já é peça de runtime do `zeny-front` (ADR 0018), e a etapa só o estende.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O protocolo do provedor falso tem estado demais para stubs** (captura parcial, sobra liberada). Use cenários por order e meça. Se não couber, aplique a H5.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-03 (`claude --agent orquestrador`, lote automático). Revisão humana: não. Pré-voo: código 10 (o servidor avançou de `28e69a9fb17e` para `7b7a3ced0a97` sem mudança no contrato; pin mantido).
- **Plano:** `docs/superpowers/plans/2026-12-03-m8-pagamentos-fiscal-restaurante-e09.md`, 2 fatias. Revisão de arquitetura dispensada (estende o mock do ADR 0018 sem peça nova, ADR, contrato, migração nem fronteira); a `revisor-seguranca` confirmou a dispensa contra o diff. `Riscos:` dado pessoal ou segredo; depois da revisão final (I-4), também parsing de entrada externa não confiável e cálculo de valor monetário (só no mock da demonstração).
- **H5 vale:** tudo coube em stubs, registros dinâmicos (`serveEventListeners` `webhook`) e na ação Python, sem extensão nem mock próprio, e o override do compose não mudou. A order de captura manual ecoa `capture_mode: manual` (sem o eco o servidor a descarta). A captura e o cancelamento são respondidos na hora, mas o servidor só os confirma pela consulta `GET /v1/orders/{id}`, então a pré-autorização, a captura, a liberação e o estorno têm ação do operador (`fake-psp-acao aprovar|recusar preautorizacao|captura|liberacao|estorno <id>`, ids `ORD…`, `CAP…`, `LIB…`, `EST…`/`EST…-N`). O cancelamento da intenção de recebimento comum vencida (rota `order-cancelada` da M0 E07) continua automático.
- **Commits** (`f36f8512..` na branch `roadmap/m8-pagamentos-fiscal-restaurante`):
  - Task 1 (`f36f8512..20f0605b`): stubs da order manual, da captura e do cancelamento em `tools/server-env/fake-psp/mappings.json`, tipos novos na `fake-psp.py`, `LEIA-ME` §6, `tests/test_fake_psp_preautorizacao*.sh` e `LiveFakePspPreAuthorizationCheck` (`demo-seed`).
  - Task 2 (`20f0605b..b5230a64`): estorno (`POST /v1/orders/{id}/refund`), `tests/test_fake_psp_estorno*.sh` e `LiveFakePspCardRefundCheck` (`demo-seed`).
  - Testador de etapa (`ab32c460`, `35aafc8d`): `tests/test_fake_psp_e09_ataque.sh` e `tests/test_fake_psp_e09_campos_ataque.sh` (segredo, cartão, id hostil, diário hostil por campo, conta da captura); 0 defeitos, mutantes mortos (7 de 9 e 6 de 6; os 2 sobreviventes são quase equivalentes ou cobertos por outro teste).
  - Correção da revisão final (`9a076ee3`, `5200f761`).
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos, 4 Importantes e 5 Menores, todos corrigidos e conferidos no diff (sem Crítico, sem re-revisão): I-1 (a liberação ganhou ação do operador; o servidor a confirma pela consulta), I-2 (estorno recusado pode ser pedido de novo, com id próprio por pedido), I-3 (a verificação lê também os pedidos `FAILED` das intenções de captura; a recusa do estorno confere `PROVIDER_NOT_DONE`), I-4 (linha `Riscos:` completada e coberta pelo testador), M-1 (`terminal` e valor validados antes de virar stub com template), M-2, M-3, M-4, M-5. Scanner: `osv-scanner scan source -L` nos 5 `gradle.lockfile` (1299 pacotes), "No issues found"; nenhuma dependência nem imagem mudou. Integridade (`--base f36f8512`): exit 1, 1 `ASSERCAO_REMOVIDA` em `tests/test_fake_psp.sh` (stubs da venda aprovada de 3 para 4, por causa do estorno; julgada justificada) e 1 `SEM_SOUL` no commit de documento `492531d5` do orquestrador (trailer num parágrafo separado).
- **Critérios verificados** (ao vivo, `zeny-front` recriado do zero e semeado; contagens tests/skipped/failures):
  - [x] Pré-autorização `AUTHORIZED` pela ação de aprovar e `DECLINED` pela de recusar: `LiveFakePspPreAuthorizationCheck` 1/0/0.
  - [x] Captura parcial `CAPTURED` com capturado + liberado = pré-autorizado (55,23 + 36,82 = 92,05 na última execução) e o pagamento `RECORDED`; liberação `RELEASED` depois da ação de aprovar: mesma verificação.
  - [x] Estorno de venda Smart POS com reembolso `RECORDED` pela ação de aprovar e `FAILED` (`PROVIDER_NOT_DONE`) pela de recusar: `LiveFakePspCardRefundCheck` 1/0/0.
  - [x] Nenhum pedido `FAILED` por rota ausente: a verificação lê a fila `card-authorization-provider-requests` e os pedidos `FAILED` das intenções de captura (0). O vencimento da intenção Smart POS comum não foi reproduzido ao vivo: vale `tests/test_fake_psp_cancel.sh` (M0 E07, verde no gate), com a rota inalterada.
  - [x] Regressão da leva da rodada 6, numa recriação, em `b5230a64`: `LivePaymentProvidersCheck` 1/0/0, `LiveFakePspCheck` 2/0/0, `LiveReceiptRequestsCheck` 1/0/0, `LiveSmartPosCheck` 2/0/0, `LiveTefCheck` 3/0/0, `LiveProviderRefundCheck` 1/0/0, `LiveFakePspCardCheck` 3/0/0, `LiveCardTokenCheck` 1/0/0, `LivePurgeSimulationCheck` 1/0/0; `smokeTest` 1/0/0. Depois da correção (que só mudou a ação nos tipos de cartão e as verificações novas), numa nova recriação: `LiveFakePspCardCheck` 3/0/0, `LiveFakePspCardRefundCheck` 1/0/0, `LiveFakePspPreAuthorizationCheck` 1/0/0.
  - [x] Pacote de produção sem o mock (`tests/test_prod_package_fake_psp.sh` no gate) e stubs só com bandeira e 4 últimos fictícios (`tests/test_fake_psp_e09_ataque.sh`, `tests/test_fake_psp_*_mappings.sh`).
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `b5230a64` (102 arquivos, 0 falhas) e em `35aafc8d` (104 arquivos, 0 falhas); o único caso pulado é o de `tests/test_gen_env_ataque.sh` (busybox ausente), anterior à etapa.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **A liberação da caução tem ação do operador no mock** (achado I-1): o operador aprova (caução `RELEASED`) ou recusa (a caução fica segura depois da margem do servidor). Alternativa: liberação automática, sem mostrar a recusa na demonstração.
  2. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela, e a leva da rodada 7 exige o servidor em `28e69a9fb17e`, fora da tag do servidor. A E09 só muda o mock da demonstração.
- **Dívida:** nenhuma em aberto da revisão final.
- **Notas para a próxima etapa:**
  - E10: a demonstração ao vivo da caução Smart POS usa `fake-psp-acao aprovar|recusar preautorizacao`, depois `captura` ou `liberacao` (o `listar` mostra o pendente). A captura recusada deixa a caução segura (`UNKNOWN_STATE`), regra do servidor. O padrão de chamada à API das verificações é o `SeedCore` com `RawSdkAccess`, porque o `core` ainda não tem as fachadas da caução integrada (a E10 as cria).
  - E14: o estorno Smart POS pede aprovação do Gerente para a Recepcionista (`APPROVAL_REQUIRED`); a verificação usa o PIN do seed.
  - As verificações ao vivo deixam dados na demo (cauções, estornos, vendas): recrie o `zeny-front` antes de um roteiro.
  - `.server/seed-secrets.env` continua desalinhado com a senha do administrador (nota da E08): as verificações rodaram exportando a senha de `.server/zeny-front.env` num subshell.

---

## E10 — Caução integrada no Smart POS, na conta — #concluida

**Objetivo:** na conta da hospedagem, a recepção pede uma caução por cartão no terminal Smart POS do adquirente, acompanha a situação até a pré-autorização ficar `AUTHORIZED` ou ser recusada, e depois captura (total ou parcialmente) ou libera a caução. A conta mostra as cauções integradas numa seção própria, ao lado das cauções manuais, que não mudam.

**Por que agora:** a caução é o que a recepção mais usa depois do recebimento (prioridade 1), e o Smart POS não depende de integração local.

**Dependências:** E09.

**Escopo:**

- **Lista e leitura:** `GET …/card-authorization-requests` e `GET …/{id}`, numa seção "Cauções integradas" da conta. Cada linha mostra o modo, a situação, o valor, o capturado, o liberado, a validade, a bandeira e os 4 últimos, o terminal e, no Smart POS, `requestStatus`, `held` e `releaseStatus` com um texto pt-BR que diz o que fazer. A seção só aparece quando a lista tem itens ou quando a ação de pedir está disponível.
- **Pedido:** "Caução no terminal", com o valor e o terminal da lista de `GET /card-terminals`, por `POST …/card-authorization-requests` (`Idempotency-Key`), sem turno de caixa. A ação aparece nas mesmas condições do "Cartão no terminal" da E02.
- **Captura:** total ou parcial (`POST …/{id}/capture`), no turno aberto. A resposta é um pedido de recebimento `AWAITING_PAYMENT`, acompanhado pela situação de cartão da E02 até o pagamento ser registrado.
- **Liberação:** `POST …/{id}/release`, sem turno, também com a conta encerrada.
- **Encerramento da conta:** o `409 FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION` com `cardAuthorizationRequestIds` aponta as cauções integradas da seção.
- **Recusas em pt-BR:** `CARD_AUTHORIZATION_EXPIRED`, `CARD_AUTHORIZATION_NOT_ACTIVE`, `CARD_CAPTURE_EXCEEDS_AUTHORIZED`, `CARD_CAPTURE_IN_PROGRESS`, `CARD_RELEASE_IN_PROGRESS`, `CARD_TERMINAL_UNKNOWN`, `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`, `CASHIER_SHIFT_REQUIRED` e `FOLIO_CLOSED` (as mensagens vêm da M0 E07; a etapa liga cada uma ao passo certo).

**Fora de escopo:**

- o TEF (E11);
- a caução pedida no check-in (E12) e o acerto antes do check-out (E13);
- a renovação da caução (M7 E28 do servidor, fora do pin);
- a conciliação das pré-autorizações seguras (`held`), que fica com a M7 E05 do servidor.

**Critérios de aceite:**

- [x] Ao vivo no `zeny-front`, uma caução Smart POS aprovada pela ação do mock (E09) aparece `AUTHORIZED` na seção, com a validade, a bandeira e os 4 últimos, e o saldo da conta não muda.
- [x] Ao vivo, a captura parcial dela registra o pagamento do valor capturado na conta e mostra a caução `CAPTURED`, com a sobra liberada; a liberação de outra caução a deixa `RELEASED`, sem pagamento.
- [x] Ao vivo, uma caução recusada pelo mock aparece `DECLINED`, com o texto pt-BR, e a conta permite pedir outra.
- [x] Teste do *state holder*, um caso por situação e por combinação de `requestStatus`, `held` e `releaseStatus` do contrato, com valor desconhecido de cada enum sem derrubar a tela.
- [x] Um duplo clique no pedido, na captura ou na liberação faz uma chamada só, e a repetição depois de erro de rede reaproveita a mesma `Idempotency-Key` (teste).
- [x] Sem terminal na lista e sem caução integrada na conta (como na VPS sem fornecedor), a conta fica igual à de antes: nem a seção nem a ação aparecem (teste). A seção das cauções manuais não muda.
- [x] O diálogo não tem campo de texto além do valor, e nenhum dado do cartão (NSU, autorização, 4 últimos) vai para log, preferências ou `toString` (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` com o provedor falso → verde.

**Revisão humana:** não

**Notas para o plano:**

- Reaproveite da E02 a lista de terminais, a situação de cartão (`CardText.situation`) e a releitura de 5 s (H6). O pedido de recebimento da captura é um pedido de recebimento comum, já listado em "Pedidos de recebimento".
- A captura exige turno, e o pedido e a liberação não: os botões seguem a mesma regra.
- A leitura da conta faz mais uma chamada (a lista de cauções integradas). Meça no teste da conta que, sem itens e sem terminal, nenhuma ação nova aparece.
- Partes independentes, para as ondas do plano: a lista e a leitura no `core` não dependem do diálogo.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Muitas combinações de situação.** A tabela de textos vem do contrato e é testada caso a caso, como na E02.
- **Valor monetário:** a captura parcial e a sobra são do servidor; a tela só mostra. O valor digitado passa pela validação do contrato (até 2 casas) antes de enviar.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-03 (`claude --agent orquestrador`, lote automático). Revisão humana: não. Pré-voo: aditivo (código 11; a `main` do servidor em `473daeeac524`; pin `28e69a9fb17e` mantido).
- **Plano:** `docs/superpowers/plans/2026-12-03-m8-pagamentos-fiscal-restaurante-e10.md`, 3 fatias. Revisão de arquitetura dispensada (fachada nova no `core` pelo ADR 0008, porta nova no `FolioWiring`; sem ADR, contrato, migração, fronteira ou runtime novo); a `revisor-seguranca` confirmou a dispensa contra o diff. `Riscos:` dado pessoal ou segredo; cálculo de valor monetário; concorrência. Nenhuma fatia crítica (o front não calcula valor).
- **Commits** (`be7136dd..8b00bcaa` na branch `roadmap/m8-pagamentos-fiscal-restaurante`):
  - Task 1 (`be7136dd..2da5d10b`): `CardAuthorizationsFacade` (página de até 200 e leitura; `nsu` e `authorizationCode` não mapeados), registrada em `ZenyCore`; porta `CardAuthorizationSource`, `CardAuthorizationText` (tabela de situações do plano), `CardAuthorizationsState` (releitura de 5 s com geração) e `CardAuthorizationSection` na conta.
  - Task 2 (`2da5d10b..f9a3343c`): pedido "Caução no terminal" (`requestSmartPos`, sem `expiresInMinutes`, como o `requestCard` da E02), diálogo só com o valor e a escolha do terminal, `Intent` reaproveitada depois de erro de rede, recusas por código.
  - Task 3 (`f9a3343c..71f78b94`): captura (total ou parcial, no turno, acompanhando o pedido de recebimento com `CardText.situation`) e liberação (com confirmação, sem turno); `LiveCardAuthorizationCheck` (`ZENY_LIVE_CARD_AUTH=1`).
  - Correção do gate (`59e3a125`): `detektMain` (parâmetros não usados, `CardAuthorizationRowActions`).
  - Testador de etapa (`72f00324`, opus high): `CardAuthorizationsFacadeAttackTest` e `CardAuthorizationAttackTest`, 14 testes, 1 defeito (D1: o terminal no `toString` do `CardAuthorizationInput`).
  - Correção da revisão final (`8b00bcaa`): I1, I2 (= D1), M1 a M4.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, 0 Críticos, 2 Importantes e 4 Menores, todos corrigidos e conferidos no diff (sem Crítico, sem re-revisão): I1 (a caução com captura a caminho, `AUTHORIZED` com `captureReceiptRequestId`, segue relida, sem botões e com "Captura enviada; aguardando a confirmação do provedor."; a releitura da conta relê a seção), I2 (o `toString` do pedido sem o terminal e `CardAuthorizationLeakTest` ponta a ponta), M1 (sem Capturar/Liberar com `releaseStatus`), M2 (só no `SMART_POS`), M3 (a captura relê a seção em toda recusa), M4. Sugestões não aplicadas: S1 (constantes de cartão num `CardRules.kt`), S2 (nota no ADR 0014 sobre o `expiresInMinutes` omitido no Smart POS, precedente da E02) e S3. Scanner: `osv-scanner scan source` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou (o `settings-gradle.lockfile` não tem extrator no osv). Integridade (`--base be7136dd`, também depois da correção): exit 0, sem apontamentos.
- **Critérios verificados:**
  - [x] Caução Smart POS aprovada pela ação do mock aparece `AUTHORIZED`, com validade, bandeira e 4 últimos, e o saldo não muda: `LiveCardAuthorizationCheck` 1/0/0 em `71f78b94` e de novo em `8b00bcaa` (o `zeny-front` não foi recriado; servidor `28e69a9fb17e`).
  - [x] Captura parcial registra o pagamento do valor capturado e deixa a caução `CAPTURED` com capturado + liberado = valor; a liberação de outra a deixa `RELEASED` sem pagamento: mesma verificação.
  - [x] Caução recusada pelo mock fica `DECLINED` ("Recusada") e a conta permite pedir outra: mesma verificação.
  - [x] Teste do *state holder* por situação e por combinação de `requestStatus`, `held` e `releaseStatus`, com valor desconhecido de cada enum: `CardAuthorizationTextTest`, `CardAuthorizationsStateTest`, `CardAuthorizationAttackTest`.
  - [x] Duplo clique faz uma chamada só, e a repetição depois de erro de rede reaproveita a `Idempotency-Key`: `CardAuthorizationRequestState*Test`, `CardAuthorizationCaptureStateTest`, `CardAuthorizationReleaseStateTest`, `CardAuthorizationsFacadeAttackTest`.
  - [x] Sem terminal e sem caução integrada, a conta fica igual (nem seção nem ação); a seção das cauções manuais não mudou: `FolioCardAuthorizationsTest`, `CardAuthorizationSectionTest`; `PreAuthorizationSection` intocada.
  - [x] O diálogo só tem o campo do valor, e nenhum dado do cartão vai para log, preferências ou `toString`: testes de tela (`hasSetTextAction`), `CardAuthorizationLeakTest`, `CardAuthorizationsFacadeAttackTest`.
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `59e3a125` e em `8b00bcaa` (104 arquivos, 0 falhas; o único pulado é o de `tests/test_gen_env_ataque.sh`, busybox ausente, anterior à etapa); em `71f78b94` falhou no `:app:detektMain` e foi corrigido.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **"Encerramento da conta" fora da etapa:** o desktop não chama `POST /folios/{id}/close` (não há ação de encerrar a conta), então o `409 FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION` com `cardAuthorizationRequestIds` não tem onde aparecer. Alternativa: criar a ação de encerrar numa etapa futura.
  2. **Valor no formato pt-BR da E02:** "1.000,50" vale R$ 1.000,50 e "92.05" é recusado, como no `MoneyInput` do "Cartão no terminal".
  3. **Sem "Pedir de novo" no diálogo:** depois de `DECLINED`, o diálogo fecha e o botão da seção pede outra caução.
  4. **Só a primeira página (200) das cauções da conta** é lida, sem "Carregar mais".
  5. **`expiresInMinutes` não é enviado no pedido Smart POS** (a janela é a do modo no servidor), como na E02; a revisora sugere registrar essa exceção ao ADR 0014 (S2).
- **Dívida:**
  - Menor (orquestrador, depois da correção): uma captura recusada pelo provedor depois do pedido (a caução fica segura, `UNKNOWN_STATE` no mock) deixa a linha `AUTHORIZED` com `captureReceiptRequestId`: ela é relida a cada 5 s enquanto a conta está aberta e mostra "Captura enviada; aguardando a confirmação do provedor." sem botões, até a conciliação. Arquivo: `app/src/main/kotlin/com/zeny/desktop/app/folio/CardAuthorizationText.kt` (`captureInFlight`).
- **Notas para a próxima etapa:**
  - E11 (TEF): Capturar e Liberar hoje exigem `mode == SMART_POS` (`FolioState.actionable`); a E11 abre o TEF ali, com o diálogo de captura reportando pelo `card-result`. O `core` não mapeia `nsu` (a captura TEF precisa dele: decida o mapeamento sem levá-lo a `toString` nem a log).
  - E13: o `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` com `cardAuthorizationRequestIds` aponta as linhas da seção "Cauções integradas" (`CardAuthorizationsState.items`).
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; export ZENY_LIVE_ADMIN_PASSWORD="$(grep ^ZENY_ADMIN_PASSWORD= <checkout principal>/.server/zeny-front.env | cut -d= -f2-)"; ZENY_LIVE_CARD_AUTH=1 timeout 1200 ./gradlew :app:test --tests '*LiveCardAuthorizationCheck*' --rerun)`, ~2,5 min. Ela deixa cauções e um turno de caixa aberto na demo: recrie o `zeny-front` antes de um roteiro.
  - `.server/seed-secrets.env` e `.server/live-secrets.env` continuam desalinhados com a senha do administrador (nota da E08).

---

## E11 — Caução integrada no TEF, na conta — #concluida

**Objetivo:** na conta, a recepção pede a caução por cartão no terminal TEF da estação. O desktop cria o pedido no servidor, passa a pré-autorização pela porta TEF, reporta em `card-result` e confirma ou desfaz no terminal conforme a resposta. A captura e a liberação também passam pelo terminal: o desktop pede a captura no servidor, captura no terminal e reporta pelo pedido de recebimento; a liberação é feita no terminal e reportada em `release-result`. Até a escolha do fornecedor, a porta tem só o simulador ([ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) e [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 1).

**Por que agora:** completa a caução integrada da E10 no outro modo de cartão e estende a porta TEF que a E14 também usa.

**Dependências:** E10. Usa a porta TEF e o simulador da E03.

**Escopo:**

- **Porta TEF:** as operações de pré-autorizar, capturar uma pré-autorização (pelo NSU dela) e liberar uma pré-autorização, cada uma com confirmar e desfazer, no simulador.
- **Pré-autorização:** `POST …/card-authorization-requests` com `card: {mode: TEF}`, a operação no terminal e o reporte em `…/{id}/card-result`, pela tabela de `outcome` e `code` desse endpoint.
- **Captura:** `POST …/{id}/capture`, a captura no terminal e o reporte em `…/receipt-requests/{receiptRequestId}/card-result`, pela tabela da E03.
- **Liberação:** a liberação no terminal e o reporte em `…/{id}/release-result`, pela tabela própria (`DISCREPANCY` é "nada a desfazer, escale"; as recusas de formato são "refaça a liberação").
- **Operação interrompida:** a regra da E03 (o simulador desfaz a pendente na abertura seguinte), salvo onde a tabela manda não desfazer.
- **Recusas em pt-BR** novas no TEF: `CARD_AUTHORIZATION_MODE_NOT_SUPPORTED`, `CARD_AUTHORIZATION_REQUEST_NOT_TEF`, `PAYMENT_TEF_NOT_ENABLED`, `CARD_REPORT_CONFLICT` e `CARD_AMOUNT_MISMATCH`.

**Fora de escopo:**

- o estorno TEF (E14);
- a caução no check-in (E12) e o acerto (E13);
- um TEF real (ADR 0017, "Consequências").

**Critérios de aceite:**

- [x] Ao vivo no `zeny-front`, com o simulador, uma caução TEF aprovada no simulador fica `AUTHORIZED` depois do reporte `RECORDED`, e o simulador recebe a confirmação.
- [x] Ao vivo, a captura parcial dela termina com o pagamento do capturado registrado e a caução `CAPTURED`, e a liberação de outra termina `RELEASED`.
- [x] Teste de cada tabela (pré-autorização, captura e liberação), caso a caso contra o texto do contrato do pin: confirmar, desfazer, repetir com a mesma chave, repetir com chave nova e escalar, e `outcome` ou `code` desconhecido sempre como "não confirmar".
- [x] Teste: uma liberação com `DISCREPANCY` nunca chama "desfazer" no terminal, e um `409 CARD_REPORT_CONFLICT` nunca desfaz em nenhuma das três operações.
- [x] Teste: o app fechado entre a aprovação no simulador e o reporte desfaz a operação pendente na abertura seguinte, salvo onde a tabela manda não desfazer.
- [x] Sem o TEF configurado na estação (como no hotel), nada muda na conta (teste). O pacote de produção continua sem ligar o simulador (`tests/test_prod_package_tef.sh`).
- [x] Nenhum dado do cartão (NSU, autorização, 4 últimos) vai para log, preferências ou `toString` (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` com o simulador → verde.

**Revisão humana:** não

**Notas para o plano:**

- **Revisão de arquitetura obrigatória:** é a primeira etapa que estende a porta TEF pelo ADR 0019.
- As tabelas ficam juntas no lugar da tabela da E03, uma por endpoint (ADR 0019, item 1). Não junte numa só: a liberação e o estorno diferem da venda justamente nos casos perigosos.
- **H7:** confira se o TEF ligado da E01 vale para a pré-autorização TEF. Se o servidor recusar com `PAYMENT_TEF_NOT_ENABLED`, a chave nova vai para o override do `zeny-front` e para o handoff.
- A captura TEF usa o NSU da pré-autorização, que vem na leitura do pedido de caução (`nsu`). Ele nunca é mostrado nem logado.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Tabela errada num caso perigoso** (desfazer o que o servidor gravou). Os testes caso a caso e o ataque do testador cobrem; `Riscos:` do plano inclui valor monetário.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-03 (`claude --agent orquestrador`, lote automático). Revisão humana: não. Pré-voo: aditivo (código 11; a `main` do servidor em `473daeeac524`; pin `28e69a9fb17e` mantido).
- **Plano:** `docs/superpowers/plans/2026-12-03-m8-pagamentos-fiscal-restaurante-e11.md`, 3 fatias. **Revisão de arquitetura** (obrigatória: primeira etapa que estende a porta TEF pelo ADR 0019): `revisor-arquitetura` (opus), rodada 0, **aprovado com notas**, 0 Críticos; os Importantes I1 a I6 e os Menores M1, M3 e M4 foram aplicados no plano antes da execução (a captura "a caminho" decidida pelo `card.chargeStatus`, a conferência do tipo nas repetições, a migração do diário em `Riscos:`, o teste da tabela da captura e o NSU só por leitura dedicada). `Riscos:` valor monetário, concorrência, dado pessoal ou segredo, autorização e migração de dados. Fatia crítica: a Task 2 (opus high).
- **Commits** (`4de60f93..666b0a20` na branch `roadmap/m8-pagamentos-fiscal-restaurante`, MERGE_BASE `4de60f93`):
  - Plano e tag (`2538aa69`, `cca50029`).
  - **Task 1** (`cca50029..47827a9f`), `core`: `CardAuthorizationsFacade.requestTef` (`card: {mode: TEF}`, sem terminal nem `expiresInMinutes`), `authorizationNsu` (leitura dedicada; a `CardAuthorization`, o `page()` e o `get()` não levam o NSU), `reportAuthorizationResult` e `reportReleaseResult` (reaproveitam o `CardResultInput` da E03); a porta `CardAuthorizationSource`, o `ServerConnection` e o falso de teste.
  - **Task 2** (`47827a9f..d1fe6aa4`, fatia crítica, opus high), pacote `app/.../tef/`: `TefOperationKind`, `TefOperation` e `TefPrompt`; a porta `TefTerminal` com `preAuthorize`, `capture` e `release` pelo NSU da pré-autorização; o simulador nas quatro operações; em `TefDecision.kt`, `TefAuthorizationDecision` e `TefReleaseDecision` ao lado da tabela da venda (que vale para a captura), escolhidas por `tefDecisionFor`; o `TefSaleFlow` com `runPreAuthorization`, `runCapture`, `runRelease` e `retryAuthorizationReport`, o mesmo `Mutex` e a recuperação das quatro operações; o diário com o tipo como último campo (o registro de 5 campos da E03 é lido como venda) e o campo `targetId`.
  - **Task 3** (`d1fe6aa4..7fe774f6`): a ação "Caução TEF" (`request-card-authorization-tef`) na seção "Cauções integradas", Capturar e Liberar nas linhas TEF com o TEF disponível na estação, a captura "a caminho" decidida pelo `card.chargeStatus` do pedido de recebimento (`FAILED`/`EXPIRED` devolvem os botões, `PENDING` dá o texto) e a `LiveCardAuthorizationTefCheck` (`ZENY_LIVE_CARD_AUTH_TEF=1`).
  - **Testador de etapa** (`0b2a1579`, opus high): `TefCautionAttackTest` e `FolioTefAuthorizationAttackTest`, 19 testes verdes, 0 defeitos.
  - **Correção da revisão final** (`693b1494`, desenvolvedor; `666b0a20`, o testador ajustou o próprio teste ao M2, de acordo).
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, **0 Críticos, 0 Importantes**, 5 Menores. As tabelas da pré-autorização e da liberação batem linha a linha com o contrato; `CARD_REPORT_CONFLICT` nunca desfaz, e a liberação nunca desfaz `DISCREPANCY` nem `404`. Corrigidos e conferidos no diff (sem Crítico, sem re-revisão): M1 (o "Repetir o reporte" que termina em `RECORDED` relê a seção e a conta), M2 (a falha da leitura do NSU mostra o texto do catálogo; NSU em branco mantém o texto antigo), M3 (a liberação relê a caução e só aciona o terminal se ela ainda aceita liberação; senão "A caução mudou de situação; confira a seção."), M4 (asserção do `TefPrompt` inteiro). M5 vai às decisões abaixo. Scanner: `osv-scanner scan source -L` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou. Integridade (`--base 4de60f93`, também depois da correção): exit 1, 2 `SEM_SOUL` (os commits de documento do orquestrador `2538aa69` e `cca50029`: a linha `Soul: orquestrador` ficou separada do `Co-Authored-By` por uma linha em branco) e 4 `ASSERCAO_REMOVIDA` (o `prompt` do simulador trocou de `TefSale` para `TefPrompt`), todos julgados justificados pela revisora.
- **Critérios verificados:**
  - [x] Caução TEF aprovada no simulador fica `AUTHORIZED` depois do `RECORDED`, e o simulador recebe a confirmação; a captura parcial registra o pagamento do capturado e deixa a caução `CAPTURED`; a liberação de outra a deixa `RELEASED`: `LiveCardAuthorizationTefCheck` contra o `zeny-front` (servidor `28e69a9fb17e`), em `7fe774f6` pelo desenvolvedor e em `666b0a20` pelo orquestrador (1 teste, 0 pulados, 0 falhas). **H7 confirmada:** o TEF ligado na E01 vale para a caução, sem chave nova.
  - [x] Teste de cada tabela caso a caso: `TefAuthorizationDecisionTest`, `TefReleaseDecisionTest`, `TefCaptureDecisionTest`, `TefDecisionTest` (E03) e `TefCautionAttackTest`.
  - [x] `DISCREPANCY` na liberação nunca chama "desfazer", e `409 CARD_REPORT_CONFLICT` nunca desfaz nas três operações: testes do flow e `TefCautionAttackTest`.
  - [x] Operação interrompida desfeita na abertura seguinte, salvo `RECORDED` (confirma) e `ESCALATED` (para conferência), nas três operações; o registro de 5 campos é lido como venda: testes do flow e do diário.
  - [x] Sem o TEF na estação, a conta fica como na E10 (nem "Caução TEF" nem botões nas linhas TEF): `FolioTefAuthorizationScreenTest`; `tests/test_prod_package_tef.sh` verde no gate.
  - [x] Nenhum dado do cartão (NSU da pré-autorização, NSU, autorização, 4 últimos) em log, preferências ou `toString`: `FolioTefAuthorizationLeakTest` e os testes de vazamento da Task 2.
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `7fe774f6` e em `666b0a20` (BUILD SUCCESSFUL; 104 arquivos, 0 falhas; o único pulado é o de `tests/test_gen_env_ataque.sh`, anterior à etapa); lint dentro do `build`.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Ação separada "Caução TEF"** na seção da conta, ao lado da "Caução no terminal" (Smart POS), como o "Cartão TEF" da E03. Alternativa: uma ação só com a escolha do terminal no diálogo.
  2. **Operação interrompida sem resposta é desfeita na abertura seguinte, nas três operações** (decisão 1 da E03 estendida): se o servidor gravou e a resposta se perdeu, uma pré-autorização fica `AUTHORIZED` sem bloqueio no cartão, uma captura fica paga sem cobrança e uma liberação fica `RELEASED` com o cartão ainda bloqueado até a validade; a conciliação mostra a diferença. Alternativa: depois do login, consultar o pedido no servidor antes de desfazer.
  3. **Liberação com `DISCREPANCY` ou `404 CARD_AUTHORIZATION_REQUEST_NOT_FOUND`** fica pendente no terminal, sem confirmar nem desfazer ("nada a desfazer, escale"); TEFs reais costumam desfazer sozinhos o que não foi confirmado, e isso precisa ser revisto com o fornecedor (ADR 0017, "Consequências"). As recusas de formato ("refaça a liberação") desfazem a liberação pendente e pedem ao operador que libere de novo.
  4. **`404` da pré-autorização:** só `CARD_AUTHORIZATION_REQUEST_NOT_FOUND` desfaz; outro `404` escala (o texto do endpoint cita o código; a venda da E03 desfaz em qualquer `404`).
  5. **`expiresInMinutes` não é enviado no pedido TEF** (a janela é a do servidor), como nas E02, E03 e E10: exceção à letra do ADR 0014, que pede os campos com padrão sempre explícitos.
  6. **Linha TEF sem TEF na estação** mostra uma nota de que a captura e a liberação são feitas no terminal TEF de uma estação configurada. No hotel não há linha TEF (TEF desligado no servidor), então a conta dele não muda.
  7. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela, e o pin desta leva (`28e69a9fb17e`) não está na tag do servidor.
- **Dívida:**
  - O1 (testador): um registro do diário com tipo desconhecido (por exemplo, de uma versão futura com o estorno da E14, lido depois de voltar a esta versão) é descartado em silêncio, sem desfazer nem avisar. Arquivo: `app/src/main/kotlin/com/zeny/desktop/app/tef/TefJournal.kt`.
  - O2 (testador): as repetições com a mesma chave e com chave nova dividem um só limite de 3 tentativas, herdado da E03 (`TefSaleFlow.kt`).
  - A seção lê o pedido de recebimento de cada linha TEF com captura pedida em cada releitura (1 `GET` por linha), até `FAILED`, `EXPIRED` ou valor desconhecido (`CardAuthorizationTefState.kt`).
  - Os commits `2538aa69` e `cca50029` (plano e roadmap) não trazem o trailer `Soul:` legível pelo git; não foram reescritos para não mudar os SHAs das fatias.
- **Notas para a próxima etapa:**
  - E12 (caução no check-in): a opção "Caução no terminal" do check-in pode usar `TefSaleFlow.runPreAuthorization` com o id da caução devolvido pelo check-in; `TefStation.available` decide o TEF.
  - E14 (estorno): acrescente `REFUND` a `TefOperationKind`, uma tabela própria em `TefDecision.kt` (o `404` do estorno desfaz, ao contrário da liberação) e confira a dívida O1.
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; export ZENY_LIVE_ADMIN_PASSWORD="$(grep ^ZENY_ADMIN_PASSWORD= <checkout principal>/.server/zeny-front.env | cut -d= -f2-)"; ZENY_LIVE_CARD_AUTH_TEF=1 timeout 1200 ./gradlew :app:test --tests '*LiveCardAuthorizationTefCheck*' --rerun)`, ~1 min. Cada execução deixa 2 cauções TEF e 1 pagamento na demo: recrie o `zeny-front` antes de um roteiro.
  - `.server/seed-secrets.env` e `.server/live-secrets.env` continuam desalinhados com a senha do administrador (nota da E08).

---

## E12 — Caução integrada por cartão no check-in e no walk-in — #concluida

**Objetivo:** no check-in de uma reserva e no walk-in, a recepção escolhe, no lugar da caução manual, a caução por cartão no terminal (Smart POS ou TEF da estação), pedida na mesma transação do check-in pelo campo `deposit`. Depois do check-in, o desktop acompanha a caução como na conta: no Smart POS, pela leitura; no TEF, passando a pré-autorização no terminal e reportando (E11).

**Por que agora:** é o momento em que a recepção pede a caução no dia a dia (prioridade 1), e as E10 e E11 já têm o acompanhamento na conta.

**Dependências:** E11.

**Escopo:**

- **Check-in e walk-in:** a opção "Caução no terminal" ao lado da caução manual (uma ou outra, nunca as duas), com o valor e o terminal, enviada em `deposit` (`method` `CARD`, `card.mode` e, no Smart POS, `terminal`).
- **Visibilidade:** a opção aparece só com terminal Smart POS na lista do servidor ou com o TEF configurado na estação, e com `billing.payments.receive` ([ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 3).
- **Depois do check-in:** com os ids de `deposit` da resposta, o desktop abre o acompanhamento da caução da E10 (Smart POS) ou passa a pré-autorização no terminal da E11 (TEF).
- **Recusas:** `400 VALIDATION_FAILED` e `CARD_TERMINAL_UNKNOWN` no campo `deposit.…`, o `403` sem `billing.payments.receive` antes de qualquer escrita, e as recusas do `billing` com o campo em `deposit.…`, ligadas ao campo certo do diálogo.
- **Desfazer o check-in:** o aviso do diálogo diz que a caução integrada não é liberada sozinha e aponta a seção da conta.

**Fora de escopo:**

- a caução Pix no check-in, que espera o `PF-12` (ADR 0019, item 3). A caução Pix continua possível pelo "Pedir Pix" da conta;
- o acerto antes do check-out (E13).

**Critérios de aceite:**

- [x] Ao vivo no `zeny-front`, um check-in com caução Smart POS deixa a reserva hospedada e a caução `PENDING` na conta, e a ação do mock a leva a `AUTHORIZED`.
- [x] Ao vivo, um walk-in com caução TEF, com o simulador, deixa a caução `AUTHORIZED` depois do reporte `RECORDED`.
- [x] Teste: o corpo do check-in e o do walk-in sem a opção são iguais aos de antes (sem `deposit`, ADR 0014, item 2), e com a opção não levam `preAuthorization`.
- [x] Teste: sem terminal Smart POS e sem TEF na estação (como no hotel), o diálogo de check-in e o de walk-in ficam iguais aos de antes.
- [x] Teste: cada recusa de `deposit.…` aparece no campo do diálogo, e o check-in recusado não deixa nada gravado na tela (a reserva continua como estava).
- [x] O diálogo não ganha campo de texto além do valor, e nenhum dado do cartão vai para log ou preferências (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde.

**Revisão humana:** não

**Notas para o plano:**

- **Muda uma tela que o hotel usa** (o check-in e o walk-in), mas só com terminal ou TEF: o critério da tela igual sem eles é o que protege a produção.
- A resposta do check-in traz só os ids. A situação vem da leitura da conta (E10).
- O check-in com `deposit` exige `billing.payments.receive` além das permissões de hoje; sem ela, a opção não aparece, e o servidor recusaria com `403`.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **A Recepcionista do seed pode não ter `billing.payments.receive`** em algum perfil. Confira no seed e registre.

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-03 (`claude --agent orquestrador`, lote automático `claude -p`). Revisão humana: não. Pré-voo: aditivo (código 11; a `main` do servidor em `348dec58f7bd`; pin `28e69a9fb17e` mantido).
- **Plano:** `docs/superpowers/plans/2026-12-03-m8-pagamentos-fiscal-restaurante-e12.md`, 3 fatias. Revisão de arquitetura **dispensada** (aplica o ADR 0019, item 3, sem mudá-lo; `expiresInMinutes` segue o precedente das E02, E03, E10 e E11; corpo sem a opção idêntico; sem migração, fronteira ou runtime novo); a `revisor-seguranca` **confirmou** a dispensa contra o diff. `Riscos:` dado pessoal ou segredo; cálculo de valor monetário; concorrência. Nenhuma fatia crítica.
- **Divergência registrada:** o check-in e o walk-in do desktop não têm caução manual (ela é feita na conta, `PreAuthorizationSection`); a opção "Caução no terminal" entra sozinha, e "uma ou outra" fica garantido porque o corpo nunca leva `preAuthorization`.
- **Commits** (`0a056730..a03490ae` na branch `roadmap/m8-pagamentos-fiscal-restaurante`, MERGE_BASE `0a056730`):
  - Plano e tag (`edd0994f`).
  - Task 1 (`edd0994f..1b6e2d77`): `StayDepositMode` e `StayDepositInput` no `core`, `deposit` opcional em `CheckInInput` e `WalkInInput` (`CARD`, `card.mode`, `terminal` só no Smart POS; nunca `preAuthorization` nem `expiresInMinutes`); `StayDepositOptionState` (visibilidade, modo, terminal, valor e as recusas de `deposit.…` por campo).
  - Task 2 (`1b6e2d77..b4ac33e8`): a opção no diálogo de check-in, com a caução dentro da `Intent`; `StayDepositFollowUpState` (Smart POS relido a cada 5 s enquanto `PENDING`; TEF pela `TefCautionRun` e `runPreAuthorization` da E11); `StayDepositSection`; aviso do desfazer check-in.
  - Task 3 (`b4ac33e8..f5c737f9`): o walk-in com a mesma opção e o mesmo acompanhamento; `LiveStayDepositCheck` (`ZENY_LIVE_STAY_DEPOSIT=1`).
  - Correções do gate (`bee46f7b`: 6 achados do `detektMain`, com a `StayDepositWiring` nas fábricas do `AppRoot`; `2875fa10`: 2 `InjectDispatcher` do `detektTest`).
  - Testador de etapa (`d676afc3`, opus high): 26 testes (`StayDepositLeakTest` ponta a ponta com HTTP real, `StayDepositOptionAttackTest`, `UndoCheckInDepositLoadTest`, ataques no check-in e no walk-in), 2 vermelhos pelo mesmo defeito (D1 = I1).
  - Correção da revisão final (`a03490ae`): I1, M1, M2, M3 (parte do desenvolvedor), M4 e M5.
- **Revisão final** (`revisor-seguranca`, opus): aprovado com ressalvas, **0 Críticos**, 2 Importantes e 7 Menores. Corrigidos e conferidos no diff (sem Crítico, sem re-revisão): **I1** (a recusa `CARD_TERMINAL_UNKNOWN` com a releitura vazia escondia a opção com a caixa marcada e travava o "Confirmar" sem mensagem; agora a opção segue visível com o erro e a caixa desmarcável, e o modo não troca sozinho; os 2 testes vermelhos do testador ficaram verdes sem alteração), **I2** (o vazamento só era provado por `toString`: fechado pelo `StayDepositLeakTest` do testador), M1 (aviso de que fechar cancela a caução TEF que espera a escolha), M2 (o aviso de escalar do TEF vai ao novo recado do cabeçalho da recepção, `ReceptionNotice`), M3 (recusa em `deposit` no walk-in; `onChanged` não chamado), M4 (o teste "diálogo igual" compara de fato), M5 (código morto). M6 e M7 ficaram nas decisões e na dívida.
- **Verificação mecânica:** `check_test_integrity.py --base 0a056730` exit 0 até `2875fa10`; depois da correção, exit 1 com 1 `DEV_TESTE_DO_TESTADOR` em `CheckInDialogTest.kt`, falso positivo conferido no diff (a mudança é no teste do próprio desenvolvedor, M4; os testes do testador no arquivo ficaram intactos).
- **Scanner:** `osv-scanner` nos 6 `gradle.lockfile` (1430 pacotes), "No issues found"; nenhuma dependência mudou.
- **Critérios verificados:**
  - [x] Check-in com caução Smart POS → reserva `IN_HOUSE`, caução `PENDING` na conta, e a ação do mock (`aprovar preautorizacao`) a leva a `AUTHORIZED`: `LiveStayDepositCheck` contra o `zeny-front` (servidor `28e69a9fb17e`), verde em `f5c737f9` e de novo em `a03490ae`.
  - [x] Walk-in com caução TEF, com o simulador → `AUTHORIZED` depois do reporte `RECORDED`: mesma verificação, nas duas execuções.
  - [x] Corpo sem a opção igual ao de antes (sem `deposit`) e, com ela, sem `preAuthorization` nem `expiresInMinutes`: `StayDepositFacadeTest` (JSON enviado).
  - [x] Sem terminal Smart POS e sem TEF (como no hotel), os diálogos de check-in, walk-in e desfazer iguais aos de antes: `CheckInDepositDialogTest`, `WalkInDepositDialogTest`, `UndoCheckInDepositWarningTest`, `StayDepositOptionStateTest`.
  - [x] Cada recusa de `deposit.…` no campo do diálogo, sem nada gravado na tela: `CheckInDepositStateTest`, `WalkInDepositRefusalTest`, `StayDepositTerminalGoneTest`, `StayDepositOptionStateTest`.
  - [x] Só o campo do valor a mais, e nenhum dado do cartão em log, preferências ou `toString`: testes de tela (`hasSetTextAction`) e `StayDepositLeakTest`.
  - Gate do projeto (`./gradlew build` + `bash tests/run.sh`) verde em `2875fa10` e em `a03490ae` (BUILD SUCCESSFUL; 104 arquivos, 0 falhas; o único pulado é o de `tests/test_gen_env_ataque.sh`, anterior à etapa); vermelho em `f5c737f9` (`detektMain`) e em `bee46f7b` (`detektTest`, escondido pelo fail-fast), corrigidos.
  - Risco do seed: a Recepcionista tem `billing.payments.receive` (template `RECEPTIONIST` do servidor), e a verificação ao vivo usou a opção com ela.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  1. **Sem caução manual no check-in do desktop:** a opção entra sozinha (ver "Divergência registrada"). Alternativa: uma etapa nova que leve a caução manual ao check-in.
  2. **`expiresInMinutes` não é enviado na caução do check-in e do walk-in**, como nas E02, E03, E10 e E11: já são 5 endpoints com a mesma exceção à letra do ADR 0014 (achado M6 da revisora). Recomendado: emendar o ADR 0014 com a exceção "janela do provedor fica com o padrão do servidor"; alternativa: enviar um valor fixo em todos.
  3. **Recado do cabeçalho da recepção (`ReceptionNotice`)** para o aviso de escalar do TEF que termina com o diálogo fechado (M2). Só aparece com o TEF na estação; no hotel não aparece.
  4. **Fechar o diálogo com o simulador TEF esperando a escolha cancela a pré-autorização** (regra da E11), agora com aviso; o pedido fica `PENDING` no servidor até vencer, e a caução se pede de novo pela "Caução TEF" da conta. Alternativa: retomar a pré-autorização de um pedido existente na conta.
  5. **Tag `inauguracao-2026-12-03` não movida:** o prompt do lote proíbe mexer nela, e o pin desta leva (`28e69a9fb17e`) não está na tag do servidor.
- **Dívida:**
  - M7 (revisora): o aviso do desfazer check-in depende da leitura assíncrona dos terminais; numa estação só com Smart POS, a linha aparece depois do `GET /card-terminals`. Mostrar pelo predicado de permissão e portas mudaria o diálogo do hotel. Arquivo: `app/src/main/kotlin/com/zeny/desktop/app/reception/StayActionDialogs.kt` (e o `UndoCheckInState`).
  - Cada abertura dos diálogos de check-in e walk-in, para quem tem `billing.payments.receive`, faz um `GET /card-terminals` a mais.
  - Não atacado pelo testador: a operação TEF real dentro do acompanhamento (só o simulador), a `StayDepositWiring` privada do `AppRoot` e mutantes de produção.
- **Notas para a próxima etapa:**
  - E13 (acerto): a caução pedida no check-in aparece na seção "Cauções integradas" da conta como as da E10 e E11; o acerto a encontra por lá.
  - Verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; export ZENY_LIVE_ADMIN_PASSWORD="$(grep ^ZENY_ADMIN_PASSWORD= <checkout principal>/.server/zeny-front.env | cut -d= -f2-)"; ZENY_LIVE_STAY_DEPOSIT=1 timeout 1200 ./gradlew :app:test --tests '*LiveStayDepositCheck*' --rerun)`, ~1 min. Cada execução consome uma chegada `CONFIRMED` de hoje do seed e grava um walk-in e duas cauções: recrie o `zeny-front` antes de um roteiro.
  - `.server/seed-secrets.env` e `.server/live-secrets.env` continuam desalinhados com a senha do administrador (nota da E08).

---

## E13 — Acerto da caução antes do check-out — #concluida

**Objetivo:** quando a reserva tem caução integrada ou Pix integrado, o check-out passa antes pelo acerto da caução (`POST /reservations/{id}/deposit-settlement`). O diálogo mostra as capturas e as liberações pedidas, com a situação ao vivo; no TEF, faz a captura e a liberação no terminal da estação. Ele oferece as devoluções sugeridas do excedente Pix, uma a uma, pelo diálogo "Devolver pelo provedor", e mostra o que resta a receber. Depois de tudo confirmado, o check-out encontra saldo zero e segue como hoje. Sem caução integrada nem Pix integrado, o check-out não muda ([ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 2).

**Por que agora:** sem o acerto, a caução integrada pedida nas E10 a E12 segura o check-out (`FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION` ou saldo credor), e a recepção não teria como sair.

**Dependências:** E11. Usa o diálogo "Devolver pelo provedor" da E04.

**Escopo:**

- **Quando acertar:** o check-out chama o acerto como primeiro passo só se alguma conta da reserva tem pedido de caução por cartão `PENDING` ou `AUTHORIZED`, ou pedido de recebimento Pix `RECORDED`.
- **Acerto:** `POST …/deposit-settlement` com o late cotado, se houver (`lateCheckOutFee`), e a `Idempotency-Key`. A resposta é mostrada por conta: capturas, liberações (`SERVER_RELEASE` ou `TERMINAL_RELEASE`), sugestões de devolução e `remaining`.
- **TEF:** as capturas TEF passam pelo terminal e são reportadas pelo pedido de recebimento, e as liberações `TERMINAL_RELEASE` são feitas no terminal e reportadas em `release-result`, pelas tabelas da E11.
- **Devoluções sugeridas:** cada uma abre o diálogo "Devolver pelo provedor" com o recebimento e o valor da sugestão, com a aprovação quando o servidor pede.
- **Pendente:** `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` vira "aguardando", com os pedidos citados (`cardAuthorizationRequestIds`, `receiptRequestIds`, `refundRequestIds`), e a repetição usa outra `Idempotency-Key`.
- **Check-out:** o mesmo late do acerto, e `409 LATE_CHECK_OUT_ALREADY_POSTED` (com `postedFee`) tratado com o valor lançado.
- **Recusas em pt-BR:** `CASHIER_SHIFT_REQUIRED` (com caução a capturar), `EARLY_LATE_NOT_OFFERED`, `EARLY_LATE_FEE_CHANGED`, `RESERVATION_TRANSITION_NOT_ALLOWED`.

**Fora de escopo:**

- devolver o excedente sem passar pelo pedido de cada sugestão (o servidor não o faz; decisão em aberto dele);
- a conciliação das capturas seguras (M7 E05 do servidor);
- o check-out com contas a receber (M10 do servidor).

**Critérios de aceite:**

- [ ] Ao vivo no `zeny-front`, uma hospedagem com caução Smart POS `AUTHORIZED` e consumo menor que ela passa pelo acerto: a captura do consumo é aprovada pelo mock, a sobra é liberada, e o check-out conclui com saldo zero.
- [ ] Ao vivo, uma hospedagem com caução TEF passa pelo acerto com a captura e a liberação no simulador, e o check-out conclui.
- [ ] Ao vivo, uma hospedagem com Pix pago acima do consumo recebe a sugestão de devolução; a devolução pedida pelo diálogo (com aprovação) e confirmada pelo mock leva o check-out a concluir.
- [ ] Teste: sem caução integrada e sem Pix integrado, o check-out faz exatamente as chamadas de antes, na mesma ordem, e o diálogo fica igual.
- [ ] Teste: `DEPOSIT_SETTLEMENT_IN_PROGRESS` mostra os pedidos pendentes e não conclui; a repetição usa chave nova, e a repetição depois de erro de rede reaproveita a chave.
- [ ] Teste: o late enviado no check-out é o mesmo do acerto, e `LATE_CHECK_OUT_ALREADY_POSTED` mostra o valor lançado e permite repetir com ele.
- [ ] Nenhum dado do cartão nem o motivo da devolução vão para log ou preferências (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde, e a verificação ao vivo do check-out do M4 continua verde.

**Revisão humana:** não

**Notas para o plano:**

- **Revisão de arquitetura obrigatória:** a etapa aplica o ADR 0019, item 2, num fluxo que o hotel usa todo dia.
- **Muda uma tela que o hotel usa** (o check-out), mas só com caução integrada ou Pix integrado, que o hotel não tem sem fornecedor. O critério das chamadas iguais é o que protege a produção.
- O acerto lança as cobranças da noite da chegada e o late. Se o hóspede desiste do check-out depois do acerto, eles ficam lançados (custo aceito pelo servidor); o diálogo avisa antes de acertar.
- O `CheckOutState` (M4) já guarda o late da intenção e reenvia o mesmo valor. Confira como o acerto entra nessa guarda.
- Partes independentes, para as ondas do plano: o acerto no `core` não depende do diálogo.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Valor monetário e fluxo de saída:** a etapa entra no caminho do dinheiro. `Riscos:` do plano inclui valor monetário e concorrência (dois operadores acertando a mesma reserva).

**Evidências e handoff:**

- **Estado:** `#concluida` em 2026-12-03 (`/dev:etapa`, sessão retomada no worktree da branch). Plano: `docs/superpowers/plans/2026-12-03-m8-pagamentos-fiscal-restaurante-e13.md` (3 fatias, revisão de arquitetura aprovada com notas, todas aplicadas). **Commits** `0edc0283..` na branch: core e porta (`28f4ed92`, `9135a8c1`), passo do acerto e seção (`65d69ebd`, `8829819c`), TEF e devolução sugerida (`3cfb8ff2`, `3216ee27`), ataque do testador (`3162d07a`, 4 vermelhos), correção dos vermelhos (`6d0d5bd8`), opt-in e doc (`dac37b19`), correção da revisão (`22ddb18d`), ADR 0020 (`0d310872`); a `main` (`a1984678`) foi trazida para a branch antes do gate.
- **Revisão final** (`dev:revisor`): aprovado com notas, 0 Críticos, 2 Importantes e 5 Menores. I1 (o texto do ADR 0019 contrariava as leituras de detecção) → ADR 0020, por decisão do usuário. I2 (o teste de vazamento não cobria o NSU do TEF nem o motivo em log e preferências) → coberto em `DepositSettlementLeakTest`. M1 ("Fechar" e Esc com o acerto em voo) → corrigido com `DepositSettlementCloseTest`. Integridade (`checa_testes.py`): limpo.
- **Critérios verificados:** os 3 ao vivo (`LiveDepositSettlementCheck` 3/0/0: Smart POS, TEF no simulador e Pix com aprovação, todos até o check-out) e `LiveCheckOutCheck` 1/0/0, no `zeny-front` recriado e semeado (servidor `28e69a9fb17e`), em `0d310872`; chamadas iguais sem acerto (`CheckOutUnchangedTest`); `IN_PROGRESS` com chave nova e a mesma chave depois de erro de rede (`DepositSettlementStateTest`, `DepositSettlementAttackTest`); o late do acerto no check-out e o `LATE_CHECK_OUT_ALREADY_POSTED` (`CheckOutLatePostedTest`, `DepositSettlementStateTest`); nada de cartão nem do motivo em log ou preferências (`DepositSettlementLeakTest`). Gate verde em `0d310872`, dividido por causa do teto de 10 min da ferramenta: o `app:test` em duas metades (6529 testes, 0 falhas), o `build -x :app:test` e os 104 arquivos de `tests/run.sh` em três partes (0 falhas; o pulado `test_gen_env_ataque.sh` é anterior).
- **Decisões para o usuário:** (1) ADR 0020 aceito na entrevista: as leituras de detecção são as únicas chamadas novas, e a falha delas bloqueia o check-out; a leva só vai ao hotel com o servidor em `28e69a9fb17e` ou depois. (2) Pela opção recomendada: "Repetir sem late" e "A saída tardia lançada foi estornada." quando o `postedFee` é zero; o "Reembolsável" do diálogo da devolução sugerida é o do recebimento, e o valor vem preenchido com a sugestão; a devolução pedida pela sugestão segura "Concluir" enquanto aguarda o provedor e é relida a cada 5 s com o diálogo fechado.
- **Dívida:** (M2) a falha transitória da leitura dos pagamentos depois do acerto deixa "Recebimento não encontrado" sem nova tentativa até reabrir; (M3) sem `billing.payments.receive`, uma reserva com Pix `RECORDED` e saldo zero não sai pelo assistente (registrado no ADR 0020); (M4) depois do segundo `LATE_CHECK_OUT_ALREADY_POSTED`, "Acertar a caução" volta e reabre o "Repetir"; (M5) falta teste da árvore do diálogo sem acerto. O opt-in `ZENY_LIVE_STAY_DEPOSIT` (E12) não é entrada da tarefa `test` em `app/build.gradle.kts`.
- **Notas para a próxima etapa:** o `build` inteiro e o `tests/run.sh` inteiro passam de 10 min nesta máquina; divida-os como acima. O seed dá hospedagens para uma só rodada da `LiveDepositSettlementCheck`: recrie o `zeny-front` antes de repetir, e antes de um roteiro. A E14 (estorno) pode reaproveitar o `onRequest` do `ProviderRefundState`. Comando ao vivo: o do cabeçalho de `LiveDepositSettlementCheck.kt`.

---

## E14 — Estorno de cartão pelo provedor (Smart POS e TEF) — #concluida

**Objetivo:** numa venda de cartão integrada (Smart POS ou TEF), a recepção pede o estorno total pelo provedor, com aprovação de superior quando o servidor pede. No Smart POS, a tela acompanha até o provedor confirmar. No TEF, o desktop estorna no terminal da estação e reporta o resultado antes do prazo, pela tabela do contrato. Nos recebimentos integrados, "Devolver pelo provedor" toma o lugar do "Reembolsar" manual, que o servidor passou a recusar com `REFUND_REQUIRES_PROVIDER`.

**Por que agora:** completa o cartão das E02 e E03 com a volta do dinheiro, como a E04 fez com o Pix (prioridade 1).

**Dependências:** E09 (o estorno no mock) e E11 (a porta TEF estendida). Usa o diálogo da E04.

**Escopo:**

- **Smart POS:** `POST …/refund-requests` com o recebimento de cartão e o valor total, pelo diálogo da E04, com a aprovação e a releitura.
- **TEF:** o mesmo pedido, que volta com `provider.sending` `CLIENT_REPORT` e `provider.expiresAt`. Depois vêm o estorno no terminal pela porta TEF (pelo terminal e pelo NSU da venda original, lidos no pagamento) e o reporte em `…/refund-requests/{id}/card-result`, com o NSU do estorno, pela tabela desse endpoint. O prazo aparece no diálogo.
- **Ação na linha:** "Devolver pelo provedor" nos recebimentos de cartão integrados (com `card.mode`) e no Pix ligado a pedido `RECORDED` (como hoje). O "Reembolsar" manual sai dessas linhas e continua nos recebimentos manuais. Se o servidor recusar a devolução integrada de uma venda TEF com `PAYMENT_TEF_NOT_ENABLED`, o diálogo oferece o reembolso manual.
- **Recusas em pt-BR:** `REFUND_PARTIAL_NOT_SUPPORTED`, `REFUND_REQUEST_NOT_TEF`, `TEF_REFUND_EXPIRED` (o valor volta ao reembolsável) e `REFUND_REQUIRES_PROVIDER`.

**Fora de escopo:**

- o estorno parcial de cartão (o servidor não aceita);
- o estorno da captura de uma caução Smart POS (o servidor a marca como não estornável pela order até a M7 E10 dele);
- o reembolso manual de um estorno recusado pelo adquirente (sem caminho no servidor).

**Critérios de aceite:**

- [ ] Ao vivo no `zeny-front`, o estorno de uma venda Smart POS aprovado pela ação do mock termina com o reembolso `RECORDED` na conta e o saldo certo; outro, recusado, fica `FAILED`, com o texto pt-BR.
- [ ] Ao vivo, o estorno de uma venda TEF com o simulador termina com o reembolso `RECORDED` depois do reporte `RECORDED` com o NSU do estorno.
- [ ] Teste da tabela do estorno TEF, caso a caso contra o texto do contrato (o `404` desfaz, o `409 CARD_REPORT_CONFLICT` não desfaz, o NSU da venda nunca vai no reporte), com `outcome` ou `code` desconhecido como "não confirmar".
- [ ] Teste: com `APPROVAL_REQUIRED`, o diálogo do M1 abre, e a repetição leva o token e outra `Idempotency-Key`; o reporte TEF depois de `5xx` usa chave nova, e depois de `409 CONCURRENT_UPDATE` a mesma.
- [ ] Teste: nos recebimentos manuais, a linha fica igual à de antes, com o "Reembolsar"; nos integrados, só "Devolver pelo provedor". Na VPS sem provedor, nenhum recebimento muda de ação.
- [ ] Nenhum dado do cartão nem o motivo vão para log, preferências ou `toString` (teste).

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde, e a `LiveProviderRefundCheck` da E04 continua verde.

**Revisão humana:** não

**Notas para o plano:**

- O NSU e o terminal da venda original estão no pagamento (`nsu` e `card.terminalId`), não no pedido de devolução.
- Quem reporta o estorno TEF precisa de `billing.payments.refund` ou ser quem pediu; a aprovação do pedido já cobre o reporte, sem nova aprovação.
- **H7:** confira se o estorno TEF exige outra chave no servidor do `zeny-front`.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Prazo do estorno TEF:** sem reporte até `expiresAt`, o servidor recusa o estorno, e o valor volta ao reembolsável. A tela mostra o prazo, e a operação interrompida segue a regra da E11.

**Evidências e handoff:**

- Plano (`/dev:etapa`, sessão única; a E08 só espera o Windows e conta como concluída pela regra 7):
  1. **core** (`RefundRequestsFacade`): `RefundRequestProvider.expiresAt`; `reportCardResult(folioId, refundRequestId, CardResultInput, intent)` em `reportRefundCardResult`, devolvendo o `outcome` como veio (como o do pedido de recebimento). Teste em `RefundRequestsFacadeTest` (corpo, chave, NSU, ids inválidos antes da rede). `RefundRequestSource` e `ServerConnection` ganham o método; o falso de teste também.
  2. **porta TEF** (`app/.../tef/`): `TefOperationKind.REFUND`; `TefTerminal.refund(op, saleNsu)`; o simulador o atende; `TefRefundDecision` em `TefDecision.kt` pela tabela de `reportRefundCardResult` (`RECORDED` confirma; `DISCREPANCY` desfaz e escala; `DECLINED` sem desfazer; os 4 "nada gravado" e **qualquer `404`** desfazem; `409 CARD_REPORT_CONFLICT` e `REFUND_REQUEST_NOT_TEF` escalam sem desfazer; `CONCURRENT_UPDATE`/`IDEMPOTENCY_KEY_IN_USE` mesma chave; `5xx`/rede chave nova; `403` escala; desconhecido "não confirmar"). `TefSaleFlow.runRefund` e `retryRefundReport`; textos e o aviso de interrompida. Testes: `TefRefundDecisionTest` (caso a caso), flow (NSU do estorno no reporte, nunca o da venda; chave nova depois de `5xx`, a mesma depois de `409 CONCURRENT_UPDATE`), diário com `REFUND` (dívida O1 da E11 conferida).
  3. **conta** (`FolioState`, `PaymentRow`, `ProviderRefundState`/`Dialogs`, `RefundRequestText`): `PaymentRow` ganha `cardMode` e o NSU/terminal da venda TEF (fora do `toString`). "Devolver pelo provedor" também nos recebimentos com `card.mode` `SMART_POS` ou `TEF` (TEF só com o TEF da estação); "Reembolsar" sai dessas linhas e das Pix integradas. No cartão, o valor fica travado no total. Com `CLIENT_REPORT`, o diálogo mostra o prazo e corre o estorno no terminal (simulador na tela) e o reporte; `PAYMENT_TEF_NOT_ENABLED` oferece "Reembolsar manualmente". Recusas pt-BR pelo `ErrorCatalog`. Testes de tela/estado: visibilidade (manual igual, integrado só provedor, sem provedor nada muda), aprovação com outra chave, prazo, fluxo TEF, vazamento (`toString`).
  4. **Ao vivo:** `LiveCardRefundCheck` (`ZENY_LIVE_CARD_REFUND=1`): venda Smart POS + estorno aprovado (`RECORDED`, saldo) e recusado (`FAILED`); venda TEF + estorno TEF reportado com o NSU do estorno (`RECORDED`). A `LiveProviderRefundCheck` de novo.
  5. Docs: `docs/modules/app.md` e `core.md` no mesmo commit. Riscos: prazo do estorno (mostrado; interrompido segue a regra da E11), `card` nulo em pagamento manual de cartão (conferido ao vivo), H7 (conferida ao vivo).
- **Estado:** `#concluida` em 2026-12-03 (`/dev:etapa`, lote automático). Revisão humana: não. **Commits** `15b5e139..46bd7a52`: plano; `f91437d1` (core `reportCardResult` e `expiresAt`; porta TEF `REFUND`, `TefRefundDecision`, `runRefund`/`retryRefundReport`); `9ab4dce7` (conta: ação na linha, valor travado, prazo, estorno no terminal, atalho manual); `34ec61c6` (`LiveCardRefundCheck`, opt-in `ZENY_LIVE_CARD_REFUND`); `46bd7a52` (correção da revisão).
- **Revisão** (`dev:revisor`): aprovado com notas, 0 Críticos. Corrigidos: I1 (o estorno TEF ia ao terminal da estação, não ao da venda: agora só a estação com o terminal da venda o faz), I2 (sem o estorno TEF nesta estação, a linha mantém o "Reembolsar" e o servidor decide; `REFUND_REQUEST_NOT_INTEGRATED` também oferece o manual, porque `PAYMENT_TEF_NOT_ENABLED` não está no contrato de `requestRefund`), M1 (captura de caução fica como antes), M3 (o teste de `toString` aprova no simulador). M2 vira dívida. Integridade: limpa; dois testes da E11 usavam `REFUND` como tipo desconhecido do diário e passaram a `FUTURE_KIND` (mesma asserção), e o da E04 que fixava o "Reembolsar" no Pix integrado passou a exigir a ausência (pedido da spec).
- **Critérios verificados:** [x] Smart POS ao vivo: estorno aprovado `RECORDED` com o saldo de volta ao de antes da venda; recusado `FAILED` com texto pt-BR (`LiveCardRefundCheck` 2/0/0, em `34ec61c6` e `46bd7a52`). [x] TEF ao vivo: `CLIENT_REPORT` com prazo, reporte `RECORDED` com o NSU do estorno, pedido `RECORDED`; **H7 confirmada** (sem chave nova). [x] Tabela: `TefRefundDecisionTest`, `TefRefundFlowTest`. [x] Aprovação e chaves: `CardProviderRefundStateTest`, `RefundRequestsFacadeTest`. [x] Visibilidade: `CardProviderRefundScreenTest`, `ProviderRefundScreenTest`. [x] Vazamento: `CardProviderRefundStateTest`. `LiveProviderRefundCheck` 1/0/0. Gate verde em `34ec61c6` e `46bd7a52` (build; 104 arquivos de shell, 0 falhas; o pulado é o `test_gen_env_ataque.sh`, anterior), rodado em partes porque o comando inteiro passa de 10 min.
- **Dívida:** M2 — "Repetir o reporte" do estorno TEF só existe no diálogo aberto; fechado, o estorno retido fica para a recuperação na abertura seguinte e o prazo pode vencer (`ProviderRefundState.kt`). A seção "Pedidos de devolução" poderia oferecê-lo.
- **Decisões para o usuário** (opção recomendada, revisáveis): 1. o estorno TEF só sai na estação cujo terminal é o da venda (alternativa: qualquer terminal, se o fornecedor aceitar NSU de outro terminal); 2. a venda TEF sem estorno possível nesta estação mantém o "Reembolsar" manual, e o servidor recusa com `REFUND_REQUIRES_PROVIDER` se o TEF estiver ligado (alternativa: nenhuma ação na linha); 3. o estorno TEF corre já ao chegar o `CLIENT_REPORT`, sem botão extra (alternativa: botão "Estornar no terminal").
- **Notas para a próxima etapa:** E16: o roteiro ganha a devolução da venda Smart POS (`fake-psp-acao aprovar|recusar estorno <id>`) e TEF (simulador, no terminal da venda), LEIA-ME §6 já descreve. Cada `LiveCardRefundCheck` grava 3 vendas e 3 estornos na última conta aberta de reserva: recrie antes de um roteiro.

---

## E15 — Pedidos ao provedor das pré-autorizações — #concluida

**Objetivo:** na Gestão, quem tem `payments.integration.manage` vê os pedidos ao provedor de cartão das pré-autorizações (o início da order e o cancelamento dela), com a situação, as tentativas e a última falha, e reenvia ou encerra à mão um pedido `FAILED`, como já faz com os pedidos ao provedor da M7 E14.

**Por que agora:** uma liberação Smart POS com envio `FAILED` ou `DISMISSED` segura o acerto e o encerramento da conta até o reenvio ou a conciliação. Sem esta tela, a recepção ficaria sem saída (prioridade 1, apoio à E13).

**Dependências:** E10.

**Escopo:**

- `GET /api/v1/card-authorization-provider-requests` (filtro `status`, cursor), `POST …/{id}/retry` e `POST …/{id}/dismiss`, na área "Pedidos ao provedor" da Gestão (M7 E14), numa seção ou aba "Pré-autorizações".
- Textos pt-BR das operações (`START_TERMINAL_AUTHORIZATION`, `CANCEL_TERMINAL_AUTHORIZATION`) e das situações, com valor desconhecido tolerado.
- Recusas: `PAYMENT_REQUEST_INVALID_TRANSITION` e `PAYMENT_REQUEST_NOT_FOUND`.

**Fora de escopo:** a conciliação (M7 E05 do servidor).

**Critérios de aceite:**

- [ ] Ao vivo no `zeny-front`, um pedido de pré-autorização que falhou pela ação do mock aparece `FAILED`; "Reenviar" o leva a `PENDING`, e "Encerrar" outro o leva a `DISMISSED`.
- [ ] Teste: a seção só aparece com `payments.integration.manage`, e a lista existente dos pedidos ao provedor fica igual.
- [ ] Teste: a paginação por cursor lê todas as páginas, e o filtro de situação é enviado.
- [ ] Teste: "Reenviar" e "Encerrar" só aparecem em `FAILED`; a recusa de transição aparece em pt-BR.

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- Verificação ao vivo nova contra o `zeny-front` → verde.

**Revisão humana:** não

**Notas para o plano:** reaproveite a tela e o estado dos pedidos ao provedor da M7 E14 (`PaymentProviderRequestsState`). A resposta não traz a referência enviada ao provedor nem o id da order, e a tela não os pede.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **Falha difícil de provocar ao vivo.** Se a ação do mock da E09 não produzir um `FAILED`, a prova é por teste com repositório falso, e o handoff registra.

**Evidências e handoff:**

- Plano (sessão `/dev:etapa`, 2026-12-03):
  1. `core`: `PaymentProvidersFacade` ganha `authorizationRequests(status, cursor)`, `retryAuthorizationRequest(id)` e `dismissAuthorizationRequest(id)` sobre `listCardAuthorizationProviderRequests`/`retry…`/`dismiss…`, no mesmo `PaymentProviderRequest` (sem `authorizationId`, a tela não o mostra). Teste: `PaymentProvidersFacadeTest` (status e cursor no fio, `nextCursor` vazio = última, UUID inválido antes da rede).
  2. `app`: `PaymentProvidersSource` ganha as três; `ProviderRequestQueue` (`PAYMENTS`, `CARD_AUTHORIZATIONS`) escolhe as chamadas no `PaymentProviderRequestsState` (padrão `PAYMENTS`: a aba existente fica igual). Textos de `START_TERMINAL_AUTHORIZATION` e `CANCEL_TERMINAL_AUTHORIZATION` em `PaymentProvidersText`.
  3. Aba nova "Pré-autorizações" em `PaymentsSection`, só com `payments.integration.manage`, reaproveitando `PaymentProviderRequestsScreen`. Wiring em `ServerConnection`.
  4. Testes: `PaymentAuthorizationRequestsStateTest` (todas as páginas pelo cursor, filtro enviado à fila certa, Reenviar/Encerrar só em `FAILED`, `PAYMENT_REQUEST_INVALID_TRANSITION` e `…_NOT_FOUND` em pt-BR, valor desconhecido tolerado); `ManagementAreaPaymentsTest` (aba só com a permissão; a aba "Pedidos ao provedor" segue chamando só a fila de pagamentos).
  5. Mock: ação nova `fake-psp.py falhar preautorizacao` (stub de prioridade 1, cenário de uso único, que responde `400` à próxima order manual: o servidor marca o pedido `FAILED` já, `VALIDATION` permanente). Teste de shell `tests/test_fake_psp_falhar.sh` com o servidor admin falso; LEIA-ME §6.
  6. `LiveAuthorizationProviderRequestsCheck` (`ZENY_LIVE_AUTH_REQUESTS=1`, declarado no `app/build.gradle.kts`): arma a falha duas vezes, pede duas cauções Smart POS, espera os dois `START_TERMINAL_AUTHORIZATION` `FAILED`; Reenviar → `PENDING`, Encerrar o outro → `DISMISSED`; a repetição do encerramento dá a recusa em pt-BR.
  7. Docs: `docs/modules/app.md` (aba), `docs/modules/core.md` (fachada).
  - Riscos: o `400` do mock pegar a order de outra demo em curso (mitigado: uso único, só order manual); a pré-autorização falha seguir `PENDING` até vencer (fica na demo; registrar).
- **Commits** (`1dfeb993..b362002e`): fachada (`7eab882d`), aba "Pré-autorizações" (`17fce46d`), ação `falhar preautorizacao` do mock (`fdaaa785`), `LiveAuthorizationProviderRequestsCheck` (`a75f2ddc`), doc do `app` (`b2903192`), detekt do teste ao vivo (`b362002e`).
- **Revisão final** (`dev:revisor`): aprovado com notas, 0 Críticos, 0 Importantes, 3 Menores registrados sem correção: (1) ao vivo, "Reenviar" e "Encerrar" com sucesso chamam a fonte direto, e só a recusa passa pelo estado; a escolha da fila no estado é provada por `PaymentAuthorizationRequestsStateTest`. (2) A falha armada no mock não aparece no `listar` nem se desarma; ela é consumida na próxima caução Smart POS. (3) A verificação ao vivo deixa duas cauções na última conta de reserva, e a `PENDING` abre o acerto no check-out até vencer: recrie o `zeny-front` antes do roteiro, como já diz a nota da E08. `checa_testes.py`: limpo.
- **Critérios verificados:**
  - [x] Ao vivo, contra o `zeny-front` (servidor `28e69a9fb17e`): `LiveAuthorizationProviderRequestsCheck` com 1 teste, 0 pulados e 0 falhas, em 7,2 s. Os dois `START_TERMINAL_AUTHORIZATION` ficam `FAILED` (`VALIDATION`), "Reenviar" leva um a `PENDING` e "Encerrar" leva o outro a `DISMISSED`. Encerrar de novo dá a recusa em pt-BR.
  - [x] A aba só aparece com `payments.integration.manage`, e a aba antiga chama só a fila de pagamentos (`ManagementAreaPaymentsTest`).
  - [x] Cursor e filtro: `PaymentAuthorizationRequestsStateTest` e `PaymentProvidersFacadeTest`.
  - [x] Ações só em `FAILED` e recusas `…_INVALID_TRANSITION`/`…_NOT_FOUND` em pt-BR: `PaymentAuthorizationRequestsStateTest`.
  - [x] Gate verde em `b362002e`. A primeira rodada caiu no `detektTest` do teste ao vivo e foi corrigida. Na segunda, `./gradlew build` passou em 8 min 58 s, mas o limite de 10 min da ferramenta cortou o `tests/run.sh`. Os 22 arquivos restantes rodaram à parte: 0 falhas.
- **Decisões para o usuário:** nenhuma nova. A aba reaproveita a tela das intenções, e o `authorizationId` não é mostrado, como diz a nota do plano.
- **Dívida:** nenhuma Importante. Os Menores 2 e 3 podem entrar na E16 (roteiro: recriar a demo; `listar` mostrar a falha armada).
- **Notas para a próxima etapa:** a verificação ao vivo leu a senha do administrador da `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env`, num subshell; `.server/live-secrets.env` segue desalinhado (nota da E08). A E16 já pode começar: E12 a E15 estão concluídas, e a E08, "Aguardando o Windows", conta como concluída pela regra 7.

---

## E16 — Roteiro do M8 e atualização do hotel (leva da rodada 7) — #em-andamento

**Objetivo:** o `docs/demo/roteiro-m8.md` ganha a leva da rodada 7 (caução Smart POS e TEF na conta, caução no check-in, acerto antes do check-out, estorno de cartão e pedidos ao provedor das pré-autorizações), com as ações do mock e do simulador. O usuário executa o roteiro no Windows com o pacote de demonstração. A atualização do hotel ganha as condições da leva: o servidor da VPS em `28e69a9fb17e` ou depois, as permissões a conceder e o que só aparece com fornecedor.

**Por que agora:** fecha a leva da rodada 7 com uma build testável (regra dos marcos) e prepara a atualização de produção.

**Dependências:** E08, E12, E13, E14 e E15. A E08 conta como concluída enquanto estiver só "Aguardando o Windows" (regra 7 do README), e esta etapa estende o roteiro e o documento de atualização que ela criou.

**Escopo:** o roteiro estendido, o pacote de demonstração regenerado, a seção da leva em `docs/implantacao/atualizacao-m8.md` e as verificações ao vivo das duas levas.

**Fora de escopo:** a implantação na VPS e a atualização do servidor (ficam com o usuário).

**Critérios de aceite:**

- [ ] O roteiro começa pela recriação (regra 5) e cobre cada etapa da leva da rodada 7, com o resultado esperado de cada passo.
- [ ] Todas as verificações ao vivo das duas levas passam juntas contra o `zeny-front` recriado e semeado, na ordem do roteiro.
- [ ] A atualização do hotel lista as condições da leva (servidor da VPS em `28e69a9fb17e` ou depois, que hoje não está na tag `inauguracao-2026-12-03` do servidor; permissões a conceder), o que muda na tela sem fornecedor (nada, salvo o que cada etapa registrou) e o que só aparece com fornecedor.
- [ ] O pacote de produção gerado da `main` não leva o mock nem liga o simulador (os testes das E01 e E03).
- [ ] O usuário executou o roteiro no Windows com o pacote desta etapa e aprovou.

**Validação obrigatória:**

- `./gradlew build` + `bash tests/run.sh` → verdes; `./gradlew ktlintCheck detekt` → verde.
- `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088` → verde.
- Roteiro executado pelo usuário no Windows.

**Revisão humana:** sim. Só o usuário executa o roteiro no Windows e decide a atualização do hotel.

**Notas para o plano:** esta etapa fecha a leva da rodada 7 e o roadmap; as rodadas seguintes vão para o M9 (decisão do usuário em 2026-12-03). A execução no Windows segue a regra 7 do README e entra na lista "Validações acumuladas no Windows", que o usuário executa de uma vez no gate do M6 (M6 E07), com o `roteiro-m8.md` desta etapa junto. **Atualização do hotel (decisão do usuário em 2026-12-03):** uma só, com as levas das rodadas 6 e 7 (o servidor da VPS antes, em `28e69a9fb17e` ou depois), e só depois de o `roteiro-m8.md` desta etapa ser aprovado no Windows. O `docs/implantacao/atualizacao-m8.md` já registra a decisão.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- **O roteiro fica longo** com as duas levas. Mantenha uma seção por leva, como a E08 fez, e meça o tempo do seed. **Medido (2026-12-03):** seed em 31,0 s (45 s com o Gradle) contra o `zeny-front` recriado.

**Evidências e handoff:**

- Plano (sessão `/dev:etapa`, 2026-12-03, no worktree `.claude/worktrees/roadmap-m8-pagamentos-fiscal-restaurante`, porque a branch está presa a ele):
  1. Testes primeiro: `tests/test_roteiro_m8_rodada7.sh` (passos da leva da rodada 7 na ordem E10, E11, E14, E12, E13, E15; cada um com "Resultado esperado" e "Reprovação"; a ação do mock certa em cada passo, copiada do LEIA-ME §6; nenhuma ação nos passos do TEF; `falhar preautorizacao` antes do pedido que falha; a recriação antes de tudo) e a extensão de `tests/test_atualizacao_m8.sh` (permissão `payments.integration.manage`, condições da leva da rodada 7, E09 a E15 em "Sem fornecedor" e "Com fornecedor"). As travas da E08 que fixam números de passo (`tests/test_etapa_m8_ataque.sh`, faixa das aspas em `tests/test_roteiro_m8.sh`) passam a achar o passo pelo título.
  2. `docs/demo/roteiro-m8.md`: título e introdução das duas levas; correções da leva 6 que a 7 mudou (o `listar` tem sete listas; "Devolver pelo provedor" também nas vendas de cartão integradas); passos novos depois da garantia: caução Smart POS na conta (E10, com a captura parcial, a recusa, a liberação e duas cauções que falham para a E15), caução TEF na conta (E11), estorno de cartão (E14), caução no check-in e no walk-in (E12), acerto antes do check-out (E13); depois do expurgo, "Pré-autorizações" na Gestão (E15). "Erros comuns" e "Rodar o seed de novo" atualizados.
  3. `docs/implantacao/atualizacao-m8.md`: as duas levas, as condições (servidor em `28e69a9fb17e` ou depois, fora da tag), a permissão `payments.integration.manage`, o que muda sem e com fornecedor por etapa da leva 7.
  4. Verificações ao vivo das duas levas, juntas, contra o `zeny-front` recriado (`down.sh -v`, `up.sh`) e semeado, na ordem do roteiro, mais o `smokeTest`. Pacote de demonstração regenerado no fim.
  5. Gate dividido (o `build` e o `tests/run.sh` passam de 10 min), `checa_testes.py`, revisão `dev:revisor`, handoff e merge.
  - Riscos: as verificações ao vivo gastam hospedagens do seed (uma rodada por recriação; a ordem importa); outro Gradle da máquina (memória curta); textos do roteiro não executados na tela (a trava das aspas confere contra `app/src/main`).
- **Estado (2026-12-03): `#em-andamento`, "Aguardando o Windows"** (regra 7 do README; entrada 16 da lista "Validações acumuladas no Windows", na execução única do gate do M6). **Revisão humana: sim, pendente** só no Windows e na decisão da atualização do hotel. Integrada na `main`; conta como concluída para a regra 1.
- **Commits** (`b51e4493..` na branch): plano (`b51e4493`); roteiro com a leva da rodada 7 e as travas (`add3442f`: passos 14 a 18 e 21, `listar` com sete listas, "Devolver pelo provedor" nas vendas de cartão, `falhar preautorizacao` no bloco do LEIA-ME §6, `tests/test_roteiro_m8_rodada7.sh`, travas da E08 achando os passos novos); atualização do hotel com as duas levas e entrada 16 do README (`dd34e493`); correções da revisão (`7dfc0c98`, `7989813f`); handoff.
- **Revisão final** (`dev:revisor`): primeira rodada "bloqueado": 1 Crítico (o 18.2 esperava uma liberação que o acerto não pede com uma caução só, `FolioDepositSettlementRules.plan` no servidor), 2 Importantes (a trava que fixava esse erro; a `LiveTefCheck` dada como verde sem causa) e 1 Menor (o 21.3 podia recusar a caução errada). Todos corrigidos em `7dfc0c98`. Re-revisão escopada: Crítico resolvido, "aprovado com notas", com 1 Importante novo (o 21.3 pedia o valor que a aba não mostra), corrigido em `7989813f` (o 21.1 identifica a reenviada pela conta).
- **Critérios verificados:**
  - [x] O roteiro começa pela recriação (passo 0 e passos 1 a 5) e cobre E10, E11, E14, E12, E13 e E15, cada um com "Resultado esperado" e "Reprovação": `tests/test_roteiro_m8_rodada7.sh` e `tests/test_roteiro_m8.sh` (cada texto entre aspas e rótulo em negrito dos passos 6 a 22 existe em `app/src/main`).
  - [x] As verificações ao vivo das duas levas passaram em sequência, na ordem do roteiro, contra o `zeny-front` recriado (`down.sh -v`, `up.sh`, servidor `28e69a9fb17e`) e semeado (31,0 s): `LivePaymentProvidersCheck` 1/0/0, `LiveFakePspCheck` 2/0/0, `LiveReceiptRequestsCheck` 1/0/0, `LiveFakePspCardCheck` 3/0/0, `LiveSmartPosCheck` 2/0/0, `LiveTefCheck` com 1 falha em 3 na primeira rodada e 3/0/0 na repetição e depois da correção, `LiveProviderRefundCheck` 1/0/0, `LiveCardTokenCheck` 1/0/0, `LiveFakePspPreAuthorizationCheck` 1/0/0, `LiveCardAuthorizationCheck` 1/0/0, `LiveCardAuthorizationTefCheck` 1/0/0, `LiveFakePspCardRefundCheck` 1/0/0, `LiveCardRefundCheck` 2/0/0, `LiveStayDepositCheck` 2/0/0, `LiveDepositSettlementCheck` 3/0/0, `LiveCheckOutCheck` 1/0/0, `LivePurgeSimulationCheck` 1/0/0, `LiveAuthorizationProviderRequestsCheck` 1/0/0; `smokeTest` 1/0/0. A falha da `LiveTefCheck` era corrida do teste: o `card-result` devolve o desfecho do `payments`, e o pedido só fica `RECORDED` no ouvinte do `PaymentSucceeded` (`ReceiptRequestService.kt:300-372` no pin); a verificação passou a reler com teto de 15 s e deu 3/0/0 ao vivo.
  - [x] A atualização do hotel (`docs/implantacao/atualizacao-m8.md`) lista as condições da leva (servidor em `28e69a9fb17e` ou depois; `merge-base --is-ancestor` contra a tag `inauguracao-2026-12-03`, hoje em `66c6082`, deu 1: fora da tag), as permissões (nenhuma nova na leva 7; `payments.integration.manage` e `frontdesk.stays.checkout` já existiam em `c942a356df5f`), o que muda sem fornecedor por etapa (E09 a E15) e o que só aparece com fornecedor: `tests/test_atualizacao_m8.sh`.
  - [x] O pacote de produção não leva o mock nem liga o simulador: `tests/test_prod_package_fake_psp.sh`, `tests/test_prod_package_tef.sh` e `tests/test_etapa_m8_ataque.sh` no gate; nenhuma mudança em `tools/prod-package/`.
  - [ ] O usuário executou o roteiro no Windows e aprovou: pendente (regra 7, entrada 16).
  - Gate (`./gradlew build` + `bash tests/run.sh`, dividido pelo teto de 10 min): verde em `dd34e493` (build em 7 min 36 s; 106 arquivos, 0 falhas, o pulado de sempre `test_gen_env_ataque`) e de novo em `7989813f`, depois das correções (build em 8 min 6 s; 106 arquivos, 0 falhas). `checa_testes.py`: limpo.
- **Decisões para o usuário** (opção recomendada; revisáveis):
  1. O roteiro acumula as duas levas num arquivo só (passos 14 a 18 e 21 da leva 7, entre os da leva 6), na ordem das verificações ao vivo, em vez de um `roteiro-m8-rodada7.md` separado.
  2. O passo 18 pede duas cauções para mostrar captura e liberação no acerto; com uma caução só, o servidor só captura (a sobra o provedor libera).
  3. O LEIA-ME §6 ganhou a linha `falhar preautorizacao` no bloco dos comandos, para o roteiro copiá-la igual.
- **Dívida:** nenhuma Importante aberta. Menor: a `LiveDepositSettlementCheck` aprova a liberação só quando ela aparece no `listar`, então não prova que o acerto pede liberação (o roteiro agora a exige com duas cauções; a prova é a regra do servidor).
- **Pacote de demonstração:** regenerado em `build/demo-package/` do checkout principal a partir da HEAD da branch (o `front_commit` está no `VERSAO.txt`, servidor `28e69a9fb17e`), com `images/zeny-server-images.tar` regravado por `save-images.sh`.
- **Notas para a próxima etapa:** recrie o `zeny-front` antes de executar o roteiro (as verificações ao vivo gastam as hospedagens do seed). `.server/seed-secrets.env` e `.server/live-secrets.env` seguem desalinhados com a senha do administrador (nota da E08): o seed rodou com a `ZENY_ADMIN_PASSWORD` de `.server/zeny-front.env`, e as verificações com a senha nova do seed, num subshell. O roteiro não foi executado na tela. A seção "Produção" do roadmap cita a tag do servidor em `2f1b8bf`; em 2026-12-03 ela está em `66c6082`, ainda sem o pin. Este roadmap fecha com a E16; a E06 segue `#bloqueada` (D1).

---

## Histórico de revisões

- 2026-11-30 — roadmap criado pela análise automática da rodada 6 do M0 (`claude --agent arquiteto`, regra 10 do README, sem usuário; `development-roadmap`), contra o servidor em `db424c51c752`.
  - Pré-requisito: a M0 E06, e não o gate do M7 (exceção à regra 1, decisão do usuário em 2026-11-28).
  - Etapas E01 a E08 para as 10 operações novas do desktop (o webhook do terminal fica fora). A E06 nasce `#bloqueada` pelo fornecedor de cartão (D1).
  - Decisões tomadas pela opção recomendada e revisáveis: [ADR 0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) (cartão sem número no desktop, porta TEF local com simulador, tokenização pelo componente), [ADR 0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md) (provedor falso só no `zeny-front`), D3 (leitura do pré-requisito) e as ações integradas visíveis só quando o servidor as habilita.
  - A caução integrada, a NFS-e, a conciliação e o restaurante ainda não existem no servidor e entram pelas próximas rodadas.
- 2026-11-30 — regra 9 do README revista pelo usuário (`development-roadmap` em modo atualização): a M0 E06 começa já, sem esperar 2026-12-04, e a seção "Produção" passa a admitir que uma etapa deste marco integrada antes da linha de corte entre na build de 03/12 pela tag móvel. Nenhuma tag de etapa mudou.
- 2026-12-01 — lote automático da E01 (`claude --agent orquestrador`): o `zeny-front` ganha o mock do `FAKE_PSP` (WireMock) e a ação do operador, o seed liga o provedor, e as verificações ao vivo provam Pix, Smart POS e TEF. Pré-voo aditivo (código 11), servidor em `f63bf43d9edd`, pin `db424c51c752` mantido. A E01 fecha `#concluida`, com **Revisão humana: sim**: o lote para para o usuário revisar. A execução no Windows entra na lista acumulada do README (entrada 13). A tag de inauguração não foi movida (o prompt do lote proíbe). A próxima elegível é a E02.
- 2026-12-01 — lote automático da E02 (`claude --agent orquestrador`): cartão no terminal Smart POS e o cartão nos pagamentos construídos, testados, revisados (0 Críticos) e corrigidos, com o gate verde em `99b67b6`; a etapa fica `#bloqueada` só pela evidência ao vivo (login da Recepcionista do `zeny-front` com senha fora dos arquivos de segredo, e recriação negada pelo classificador). Sem merge na `main`.
- 2026-12-01 — retomada da E02 (`claude --agent orquestrador`, lote automático): pré-voo aditivo (código 11, servidor em `0f303acaacc0`, pin mantido). O `zeny-front` foi recriado e semeado pelos arquivos de segredo, a `LiveSmartPosCheck` passou (2 testes, 0 pulados), e a E02 fecha `#concluida` e entra na `main`. A próxima elegível é a E03.
- 2026-12-01 — lote automático da E03 (`claude --agent orquestrador`): pré-voo aditivo (código 11, servidor em `0f303acaacc0`, pin mantido). Cartão no terminal TEF construído em 3 fatias (porta `TefTerminal` com o simulador, tabela de decisão do `card-result`, venda interrompida), com a revisão de arquitetura aprovada com notas, o testador de etapa (2 defeitos), a revisão final (0 Críticos; I1 e I2 corrigidos) e a `LiveTefCheck` verde. Integrada na `main`; o lote parou pela revisão humana da etapa.
- 2026-12-01 — lote automático da E04 (`claude --agent orquestrador`): pré-voo aditivo (código 11, servidor em `e611b1c130fa`, pin mantido). Devolução Pix pelo provedor em 3 fatias (fachada no `core`, seção "Pedidos de devolução" e pendências do fechamento, diálogo com aprovação e `LiveProviderRefundCheck` verde), testador de etapa, revisão final com 0 Críticos e correção, gate verde em `470b7cd`. A H3 caiu e virou o `PF-14`. Fecha `#concluida`; a próxima elegível é a E05.
- 2026-12-01 — lote automático da E05 (`claude --agent orquestrador`): pré-voo aditivo (código 11, servidor em `d0ca6edbeb99`, pin mantido). Garantia com cartão na reserva em 2 fatias (tokens no `core` e no seed, seção "Garantia com cartão" com a remoção e a `LiveCardTokenCheck`); testador de etapa, revisão final (0 Críticos) e correção limpos; `#concluida` e integrada na `main`.
- 2026-12-02 — lote automático da E07 (`claude --agent orquestrador`): pré-voo aditivo (código 11, servidor em `d0ca6edbeb99`, pin mantido). Simulação do expurgo dos dados sensíveis em 2 fatias (fachada no `core` com a `LivePurgeSimulationCheck`; seção na "Gestão" com `guests.purge.simulate`), testador de etapa (1 defeito), revisão final com 0 Críticos e correção, gate verde em `bdc744a`. Fecha `#concluida`; a próxima elegível é a E08.
- 2026-12-02 — lote automático da E08 (`claude --agent orquestrador`): pré-voo aditivo (código 11, servidor em `28e69a9fb17e`, pin mantido). Roteiro do M8 (`docs/demo/roteiro-m8.md`, do zero) e atualização do hotel (`docs/implantacao/atualizacao-m8.md`) em 2 fatias, travas do testador estendidas, testador de etapa (0 defeitos), revisão final com 0 Críticos (I1 e 7 Menores corrigidos), gate verde em `8a56710`. O `zeny-front` foi recriado e semeado (13,3 s), e o `smokeTest` e as 9 verificações ao vivo da leva passaram juntas. Pacote de demonstração regenerado. Integrada na `main`; fica `#em-andamento`, "Aguardando o Windows e a decisão da atualização do hotel" (entrada 14 da lista do README). A tag de inauguração não foi movida (o prompt do lote proíbe). Nenhuma etapa elegível restante nesta leva (a E06 segue `#bloqueada` pela D1).
- 2026-12-03 — análise automática da rodada 7 do M0 (`claude --agent arquiteto`, regra 10 do README, sem usuário; `development-roadmap` em modo atualização), contra o servidor em `28e69a9fb17e` (seção da M0 E07).
  - O pré-requisito passa a ser a M0 E07.
  - Entram as etapas E09 a E16, para as 12 operações novas e os campos novos do check-in e do walk-in: o mock com a pré-autorização, a captura, o cancelamento e o estorno (E09); a caução integrada na conta, Smart POS e TEF (E10 e E11); a caução no check-in (E12); o acerto antes do check-out (E13); o estorno de cartão (E14); os pedidos ao provedor das pré-autorizações (E15); e o fechamento da leva (E16).
  - Decisões tomadas pela opção recomendada e revisáveis: [ADR 0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md) (D4: porta TEF estendida, acerto só com caução integrada ou Pix integrado, caução do check-in só por cartão até o `PF-12`), H5 a H7 e a ordem das etapas (caução antes do estorno, pela prioridade 1).
  - "Fora de escopo" atualizado: saíram a caução integrada, o estorno e a pré-autorização Smart POS; entraram a renovação da caução (M7 E28 do servidor) e a caução Pix no check-in (`PF-12`).
  - Produção: a leva exige o servidor da VPS em `28e69a9fb17e` ou depois, ainda fora da tag de inauguração do servidor (`2f1b8bf`). Nenhuma tag mudou. **A próxima execução é a M0 E07; depois dela, este roadmap segue pela E09.**
- 2026-12-03 — decisões pendentes tomadas pelo usuário em entrevista, todas pela opção recomendada: os ADRs [0017](../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), [0018](../adr/0018-zeny-front-minimo-e-provedor-falso.md) e [0019](../adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md) e a D3 confirmados; ainda sem fornecedor (D1, a E06 segue `#bloqueada`); a atualização do hotel é uma só, com as levas 6 e 7, depois da E16 aprovada no Windows; e este roadmap fecha com a E16, e as rodadas seguintes vão para o M9. Nenhuma tag de etapa mudou.
- 2026-12-03 — sessão `/dev:etapa` da E16 (lote automático): `roteiro-m8.md` com a leva da rodada 7 (passos 14 a 18 e 21) e `atualizacao-m8.md` com as duas levas; verificações ao vivo das duas levas e `smokeTest` verdes contra o `zeny-front` recriado; revisão (1 Crítico, corrigido) e re-revisão "aprovado com notas"; gate verde em `7989813f`. Integrada na `main`; fica `#em-andamento`, "Aguardando o Windows" (entrada 16 do README), e o roadmap fecha com ela.
