# Pedidos do front ao servidor

Quando faltar algo na API, o front não remenda o servidor (ele é só leitura aqui). Pede pelo Second Brain, e este arquivo controla o que foi pedido. Regras: [design §8](superpowers/specs/2026-11-10-front-desktop-design.md) e [ADR 0005](adr/0005-pedidos-ao-servidor-pelo-brain.md).

## Como pedir

Uma captura nova em `00 Inbox/` do brain, chamada:

```
ZenyHotelManager - pedido do front PF-NN <título>
```

Ela traz:

- o motivo (a tela ou o fluxo que precisa);
- a operação desejada (método, caminho, campos);
- a etapa do front que espera por ela;
- o commit fixado do contrato (`api/server-pin.properties`);
- a prioridade.

O pedido é publicado pelo `brain-escriba` ou pelo orquestrador do front, no fechamento da etapa que encontrou a lacuna.

## Estados

| Estado | Significado |
|---|---|
| `aberto` | pedido feito, sem resposta do servidor |
| `aceito` | o servidor planejou uma etapa que o atende |
| `entregue` | a entrega está no servidor e o M0 a sincronizou (commit de entrega registrado) |
| `recusado` | o servidor decidiu não atender |

## Dependência de etapa

A etapa do front que depende de um pedido fica `#bloqueada`, com a ação de desbloqueio **"PF-NN entregue e sincronizado pelo M0"**. Quando o pedido vira `entregue`, a etapa volta a `#pendente`.

A resposta do servidor é a captura de fechamento da etapa dele, que cita **"atende PF-NN"**. O M0 (análise) do front a lê junto com o contrato e o resultado do `tools/server-drift.sh`.

**Antes de 17/11 (demo) nenhuma etapa depende de pedido.** A demo usa só o que o servidor já tem.

## Controle

| PF-NN | título | estado | captura | etapa do front | commit de entrega |
|---|---|---|---|---|---|
| PF-01 | Setores dos recados legíveis com `frontdesk.traces.manage` | aberto | `ZenyHotelManager - pedido do front PF-01 Setores dos recados legíveis com frontdesk.traces.manage` (2026-11-15) | M2 E05 (não depende; tira a role extra do seed quando entregue) | — |
| PF-02 | Histórico do desfazer check-in com a aprovação do superior | aberto | `ZenyHotelManager - pedido do front PF-02 Histórico do desfazer check-in com a aprovação do superior` (2026-11-15) | M2 E06 (não depende; o roteiro do M2 deixa de prometer "Com aprovação de superior" nessa linha do histórico até a entrega) | — |
| PF-03 | Trocar o titular e os hóspedes de uma reserva antes do check-in | aberto | `ZenyHotelManager - pedido do front PF-03 Trocar o titular e os hóspedes de uma reserva antes do check-in` (2026-11-17) | M3 E03 (não depende; a tela de alteração ganha a troca de titular e de hóspedes quando entregue) | — |
| PF-04 | Prévia da multa de cancelamento da reserva | aberto | `ZenyHotelManager - pedido do front PF-04 Prévia da multa de cancelamento da reserva` (2026-11-17) | M3 E04 (não depende; o diálogo de cancelamento passa a mostrar o valor e o prazo antes de confirmar quando entregue) | — |
| PF-05 | Nomes do tipo de UH e do plano nas combinações indisponíveis da cotação | aberto | `ZenyHotelManager - pedido do front PF-05 Nomes do tipo de UH e do plano nas combinações indisponíveis da cotação` (2026-11-17) | M3 E02 (não depende; a linha de "Indisponíveis" da cotação passa a mostrar os nomes em vez do código do plano quando entregue) | — |
| PF-06 | Prévia do novo total antes de salvar a alteração de uma reserva | aberto | `ZenyHotelManager - pedido do front PF-06 Prévia do novo total antes de salvar a alteração de uma reserva` (2026-11-17) | M3 E03 (não depende; o diálogo de alteração passa a mostrar o novo total antes de salvar quando entregue) | — |
| PF-07 | Tipos de limpeza ativos legíveis com `housekeeping.tasks.request` | aberto | `ZenyHotelManager - pedido do front PF-07 Tipos de limpeza ativos legíveis com housekeeping.tasks.request` (2026-11-27) | M6 E09 (não depende; o seed dá `housekeeping.config.read` à Recepção pelo perfil de demo, que sai quando entregue) | — |
| PF-08 | Inspeção aberta legível na leitura da tarefa de governança | aberto | `ZenyHotelManager - pedido do front PF-08 Inspeção aberta legível na leitura da tarefa de governança` (2026-11-27) | M6 E10 (não depende; na mesma sessão o desktop guarda a inspeção que abriu, e fora dela mostra um aviso para concluir na sessão que abriu) | — |
| PF-09 | Procedimento para limpar o banco da VPS depois do ensaio geral e fixar a data operacional da abertura | entregue | `ZenyHotelManager - pedido do front PF-09 Procedimento para limpar o banco da VPS depois do ensaio geral e fixar a data operacional da abertura` (2026-11-28) | M7 E18 (não depende; o roteiro de inauguração remete a `docs/operacao/implantacao.md` do servidor e a este pedido, e até a entrega o responsável pelo servidor decide como limpar o banco) | `62e5c25` (servidor, sem citação do PF-09; documentação, seção "Depois do ensaio geral: limpar o banco e a data operacional da abertura" de `docs/operacao/implantacao.md`, na `main` desde antes de `db424c51c752`). Não depende do pin; a M0 E06 fixa um servidor que o contém |
| PF-10 | Número da UH e nome da área legíveis na ordem de serviço para o modelo Manutenção | aberto | `ZenyHotelManager - pedido do front PF-10 Número da UH e nome da área legíveis na ordem de serviço para o modelo Manutenção` (2026-11-29) | M6 E12 (não depende; sem `rooms.status.read` e `rooms.registry.read`, o modelo Manutenção vê "UH —" na lista e no detalhe da OS e não escolhe local na abertura; até a entrega, o hotel pode acrescentar essas leituras ao perfil da manutenção em Gestão → Usuários e roles) | — |
| PF-11 | `PUT /api/v1/fnrh/settings` sem `defaultRequesterCpf` mantém o CPF padrão atual, como a senha | aberto | `ZenyHotelManager - pedido do front PF-11 PUT da configuração da FNRH sem o CPF padrão mantém o atual` (2026-11-29) | M7 E10 (não depende; no pin `c942a356df5f`, o `PUT` grava o CPF como chega e o apaga quando ele falta, e o `GET` só o devolve mascarado, com os 2 últimos dígitos. A tela de configuração exige redigitar o CPF padrão ou marcar "Remover o CPF padrão" a cada gravação. Pedido: ausente mantém o atual, como `password`, e um campo explícito, ou `null` documentado, para remover) | — |
| PF-12 | Formas de recebimento integrado disponíveis para o cliente | aberto | `ZenyHotelManager - pedido do front PF-12 Formas de recebimento integrado disponíveis para o cliente` (2026-11-30) | M8 E02 e E03 (não dependem; sem a leitura, o Smart POS aparece só com terminal na lista, e o TEF só com terminal configurado na estação, e o servidor desligado responde `422 PAYMENT_TEF_NOT_ENABLED` ao pedir. O pedido: uma leitura com `billing.payments.receive` que diga se o Pix, o cartão TEF e o cartão Smart POS estão habilitados, sem credencial nem segredo). Desde a rodada 7, também a caução Pix no check-in e no walk-in ([ADR 0019](adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 3): fica fora da M8 E12 até a entrega, e a caução Pix se faz pelo "Pedir Pix" da conta; entregue, entra numa etapa nova do M8 | — |
| PF-13 | Mock do provedor falso `FAKE_PSP` reaproveitável no `docker/gate/` | aberto | `ZenyHotelManager - pedido do front PF-13 Mock do provedor falso FAKE_PSP reaproveitável no docker/gate` (2026-11-30) | M8 E01 (não depende; até a entrega, o `zeny-front` mantém um mock próprio do protocolo do `FAKE_PSP`, pelo ADR 0018. O pedido: o WireMock do gate do M7 do servidor publicado como o `fnrh-mock`, com stubs do Pix, da devolução e das orders do terminal e um jeito documentado de aprovar ou recusar) | — |
| PF-14 | O recebimento diz se entrou por um provedor integrado (devolução pelo provedor possível) | aberto | `ZenyHotelManager - pedido do front PF-14 Recebimento diz se entrou por um provedor integrado` (2026-12-01) | M8 E04 (não depende; no pin `db424c51c752` todo recebimento manual tem uma intenção `MANUAL`, então `PaymentResponse.paymentIntentId` vem sempre preenchido e não distingue o Pix integrado. Até a entrega, a conta liga "Devolver pelo provedor" ao pagamento que é o `paymentId` de um pedido de recebimento Pix `RECORDED` da mesma conta. O pedido: no `PaymentResponse`, o provedor da intenção (por exemplo `provider`, com `MANUAL` no manual) ou um booleano `providerRefundable`, com `billing.folios.read`) | — |

## Rodadas de análise do M0

Registro de cada análise do M0: pedidos atendidos, pedidos novos e o que o servidor entregou por conta própria e que o front aguarda.

| Rodada | Data | Servidor analisado | Pedidos atendidos | Pedidos novos | Observações |
|---|---|---|---|---|---|
| 2 | 2026-11-13 | `57eb5fac5b8a` (pin anterior `ca9f9e2f9808`) | nenhum: não havia `PF-NN`, e nenhuma captura do brain cita "atende PF-NN" | nenhum | O servidor entregou sem pedido a FNRH assíncrona, os documentos em PDF, a impressão e o motor do fechamento, distribuídos nos marcos pelo [ADR 0009](adr/0009-documentos-pdf-e-impressao.md) e pela M0 E02. Ficam esperando o próprio roadmap do servidor, sem pedido: as etapas do fechamento (M6 E11 dele), que desbloqueiam a M6 E08 do front, e os rótulos da FNRH na ficha (M6 E15 dele) |
| 3 | 2026-11-15 | `5e06f16d51ff` (pin anterior `57eb5fac5b8a`) | nenhum: PF-01 e PF-02 seguem `aberto`; nenhuma captura do brain e nenhum documento do servidor (`main` e branches `roadmap/m5-recepcao-fnrh` e `roadmap/m6-operacao-fechamento`) cita "atende PF-NN" | nenhum | Chegaram sem pedido os dois itens que a rodada 2 deixou esperando: as etapas do fechamento (M6 E11 dele), que tiram a M6 E08 do front de `#bloqueada`, e os rótulos da FNRH na ficha (M6 E15). Também chegaram o no-show na FNRH (M6 E14) e o corpo mínimo das escritas de restrição e mesclagem (M6 E17), com o primeiro `oneOf` do contrato, tratado no [ADR 0010](adr/0010-resposta-que-varia-com-a-permissao.md). Sincronização: M0 E03 |
| 4 | 2026-11-20 | `8c563cda0575` (pin anterior `5e06f16d51ff`) | nenhum: de PF-01 a PF-06, todos seguem `aberto`. Nenhuma captura do brain (Inbox, arquivo e notas) cita "atende PF-NN", nenhum commit do intervalo cita um `PF-NN`, e nenhuma operação existente mudou | nenhum | Chegaram sem pedido: a governança (M6 E01 a E06 e E19 dele, 41 operações) e as regras transversais da M6 E18, E20 e E21 dele. Isso inclui a entrada estrita, o `409 CONCURRENT_UPDATE` e 34 campos de requisição que deixaram de ser obrigatórios, tratados no [ADR 0014](adr/0014-campos-com-padrao-sempre-explicitos.md). A visão da Camareira não é pedida: o [ADR 0015](adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md) a deixa no mobile. Sincronização: M0 E04 |
| 5 | 2026-11-26 | `c942a356df5f` (pin anterior `8c563cda0575`) | nenhum: de PF-01 a PF-06, todos seguem `aberto`. Nenhuma captura do brain (Inbox, arquivo e notas) cita "atende PF-NN", e nenhum commit do intervalo nem documento das branches `roadmap/m6-operacao-fechamento` e `roadmap/m7-pagamentos-fiscal` cita um `PF-NN`. Nenhuma operação existente mudou | nenhum | Chegaram sem pedido: o resto do M6 do servidor (ordens de serviço, relatórios com o painel do dia, o arquivo e as pendências do fechamento e a hora prevista de chegada) e o Pix da M7 dele (provedores, pedidos ao provedor, webhook e recebimento na conta), com 39 operações. A hora prevista, que o `PUT` da reserva apaga se não for reenviada, é tratada no [ADR 0016](adr/0016-alteracao-reenvia-o-valor-lido.md), sem pedido. Sincronização: M0 E05 |
| 6 | 2026-11-30 | `db424c51c752` (pin anterior `c942a356df5f`) | o PF-09, sem citação: o procedimento está em `docs/operacao/implantacao.md` do servidor (`62e5c25`). Os outros (PF-01 a PF-08, PF-10 e PF-11) seguem `aberto`: nenhuma captura do brain cita "atende PF-NN", e nenhum commit do intervalo nem documento da `main` do servidor cita um `PF-NN` | PF-12 e PF-13 | Chegaram sem pedido: o cartão TEF e Smart POS, a devolução Pix, o token de cartão, a guarda de PAN e a simulação do expurgo (11 operações; M7 E03, E16 a E22 e M8 E16 do servidor), e o compose de produção (M8 E10, E11, E14 e E18 dele). Decisões nos [ADR 0017](adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) e [ADR 0018](adr/0018-zeny-front-minimo-e-provedor-falso.md). Sincronização: M0 E06; telas: M8 |
| 7 | 2026-12-03 | `28e69a9fb17e` (pin anterior `db424c51c752`) | nenhum: de PF-01 a PF-08 e de PF-10 a PF-14, todos seguem `aberto`. Nenhuma captura do brain cita "atende PF-NN", e nenhum commit do intervalo nem arquivo mudado no servidor cita um `PF-NN`. O PF-14 continua necessário: o `PaymentResponse` não ganhou o provedor da intenção | nenhum. O PF-12 ganha mais uma etapa que espera por ele (a caução Pix no check-in, [ADR 0019](adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md), item 3) | Chegaram sem pedido: a caução por cartão integrada na conta (TEF e Smart POS), a caução no check-in e no walk-in, o acerto da caução antes do check-out, o estorno de cartão Smart POS e TEF e os pedidos ao provedor das pré-autorizações (12 operações; M7 E23 a E27 e E04 do servidor). Decisão no [ADR 0019](adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md). Sincronização: M0 E07; telas: M8 E09 a E16 |
