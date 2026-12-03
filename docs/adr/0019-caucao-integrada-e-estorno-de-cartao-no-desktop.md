# 0019 — Caução integrada e estorno de cartão no desktop: porta TEF com as operações da caução e do estorno, acerto só com caução integrada e caução do check-in só por cartão

- Estado: aceita · 2026-12-03 · tomada pelo arquiteto pela opção recomendada, na análise automática da rodada 7 do M0 (sem usuário; regra 10 do [README dos roadmaps](../roadmaps/README.md)); confirmada pelo usuário em entrevista em 2026-12-03 (opção recomendada)
- Substituída em parte pelo [ADR 0020](0020-deteccao-do-acerto-da-caucao-no-check-out.md): a frase das "mesmas chamadas de hoje" do item 2 e a consequência correspondente.
- Design: [spec](../superpowers/specs/2026-11-10-front-desktop-design.md) §1, §2 e §6.2 · relacionadas: [ADR 0008](0008-fronteira-core-sdk.md), [ADR 0014](0014-campos-com-padrao-sempre-explicitos.md), [ADR 0017](0017-cartao-no-desktop-sem-numero-do-cartao.md), [ADR 0018](0018-zeny-front-minimo-e-provedor-falso.md)
- Etapas que aplicam: M8 E10 a E14 ([roadmap do M8](../roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md)) e, na leitura do contrato, a M0 E07 ([roadmap do M0](../roadmaps/roadmap-m0-sincronizacao.md))

## Contexto

O servidor em `28e69a9fb17e` (M7 E23, E24, E25, E26, E04 e E27 dele) trouxe a caução por cartão integrada e o estorno de cartão. O que pesa no desktop, lido em `api/openapi.yaml` desse commit e nas capturas `ZenyHotelManager - atualização m7-pagamentos-fiscal` E24, E26 e E27 do brain:

- **Caução por cartão integrada na conta:** `POST /folios/{folioId}/card-authorization-requests`, com `card: {mode: TEF}` ou `{mode: SMART_POS, terminal}`, sem turno de caixa e sem mudar o saldo. A leitura traz a situação (`PENDING`, `AUTHORIZED`, `DECLINED`, `EXPIRED`, `CAPTURED`, `RELEASED`), o capturado, o liberado, a validade, a bandeira, os 4 últimos e o NSU.
  - **No Smart POS**, o servidor fala com o terminal: a captura (`…/capture`) e a liberação (`…/release`) são pedidas pelo desktop e confirmadas pela consulta ao provedor.
  - **No TEF**, o terminal é do hotel e o desktop fala com ele. A pré-autorização é reportada em `…/card-authorization-requests/{id}/card-result`. A captura é pedida em `…/capture`, feita no terminal e reportada em `…/receipt-requests/{receiptRequestId}/card-result`. A liberação é feita no terminal e reportada em `…/release-result`. As três seguem o contrato de duas fases, cada uma com a sua tabela de `outcome` e `code`. Na liberação, por exemplo, `DISCREPANCY` é "nada a desfazer, escale", e não "desfaça".
- **Estorno de cartão:** o reembolso manual (`POST …/payments/{id}/refund`) de um recebimento com devolução integrada (Pix, cartão Smart POS e cartão TEF com o TEF ligado) passa a dar `422 REFUND_REQUIRES_PROVIDER`. A devolução vai por `POST …/refund-requests`, só total no cartão (`422 REFUND_PARTIAL_NOT_SUPPORTED`). No TEF, a resposta vem com `provider.sending` `CLIENT_REPORT` e `provider.expiresAt`: o desktop estorna no terminal e reporta em `…/refund-requests/{id}/card-result` antes do prazo, com o NSU **do estorno**.
- **Caução no check-in e no walk-in:** o campo opcional `deposit` (`CARD`, com `card.mode` e `terminal`, ou `PIX`) pede a caução integrada na mesma transação do check-in, no lugar da caução manual. A resposta traz só os ids. Com `PIX`, exige turno aberto. Com qualquer forma, exige também `billing.payments.receive`.
- **Acerto da caução:** `POST /reservations/{id}/deposit-settlement` é um passo explícito antes do check-out. Ele lança as cobranças da noite da chegada e o late, captura das cauções por cartão `AUTHORIZED` só o saldo devido, libera a sobra (Smart POS pelo servidor; TEF listada como `TERMINAL_RELEASE`, para o desktop liberar no terminal), sugere as devoluções do excedente Pix (`refundSuggestions`, que o desktop pede uma a uma em `refund-requests`) e devolve o que falta em `remaining`. Enquanto algo está pendente, responde `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` com os ids. O check-out continua de transação única e passa a recusar o late já lançado pelo acerto com outro valor (`409 LATE_CHECK_OUT_ALREADY_POSTED`).

O ADR 0017 fixou a porta local do terminal TEF com três operações ("passar a venda, confirmar e desfazer"), o simulador como única implementação até a escolha do fornecedor e as ações integradas visíveis só quando o servidor ou a estação as habilitam. O hotel usa a build da tag `inauguracao-2026-12-03` desde 03/12/2026, sem fornecedor: nenhuma caução integrada, nenhum terminal Smart POS e nenhum TEF.

Ninguém decidiu ainda três pontos que o contrato deixa ao cliente: como a porta TEF cresce, quando o desktop chama o acerto, e quais formas de caução integrada o check-in oferece.

## Decisão

1. **A porta TEF do `app` ganha as operações da caução e do estorno, na mesma interface.** São quatro operações novas: pré-autorizar, capturar uma pré-autorização (pelo NSU dela), liberar uma pré-autorização e estornar uma venda (pelo terminal e pelo NSU da venda original). Cada uma termina, como a venda, em confirmar ou desfazer no terminal, conforme a resposta do servidor.
   - O simulador implementa todas, sem pedir dado de cartão, e continua fora do pacote de produção (ADR 0017).
   - As tabelas de decisão por `outcome` e `code` ficam juntas num só lugar do desktop, **uma por endpoint**: a venda e a captura TEF (`receipt-requests/{id}/card-result`), a pré-autorização (`card-authorization-requests/{id}/card-result`), a liberação (`…/release-result`) e o estorno (`refund-requests/{id}/card-result`). Cada uma é testada caso a caso contra o texto do contrato do pin, e um `outcome` ou `code` desconhecido é sempre "não confirmar".
   - A operação interrompida (app fechado entre a aprovação no terminal e o reporte) segue a regra da venda: o simulador desfaz a pendente na abertura seguinte. Quando a tabela do endpoint manda "não desfaça" ou "nada a desfazer", o desktop não desfaz e mostra o aviso de escalar.
2. **O desktop só chama o acerto da caução quando a reserva tem caução integrada ou Pix integrado.** O acerto é o primeiro passo do check-out quando alguma conta da reserva tem um pedido de caução por cartão fora de estado final (`PENDING` ou `AUTHORIZED`) ou um pedido de recebimento Pix `RECORDED`. Sem isso, o check-out faz exatamente as mesmas chamadas de hoje. O diálogo do check-out mostra o acerto como um passo:
   - as capturas e as liberações pedidas, com a situação ao vivo;
   - no TEF, a captura e a liberação no terminal da estação, pela porta do item 1;
   - as devoluções sugeridas, cada uma pelo diálogo "Devolver pelo provedor" (M8 E04), com a aprovação quando o servidor pede;
   - o que resta em `remaining`, pelo recebimento de hoje.
   
   `409 DEPOSIT_SETTLEMENT_IN_PROGRESS` vira "aguardando", com os pedidos citados, e a repetição usa outra `Idempotency-Key`, como o contrato manda.
3. **A caução integrada no check-in e no walk-in é só por cartão, por enquanto.** A opção aparece ao lado da caução manual, só quando há terminal Smart POS na lista do servidor ou TEF configurado na estação. A caução Pix no check-in espera o `PF-12` (a leitura das formas de recebimento habilitadas), porque hoje o desktop não sabe se o Pix está ligado no servidor. Até lá, a caução Pix se faz depois do check-in, pelo "Pedir Pix" da conta (M7 E15), e o acerto a reconhece, porque as sugestões de devolução valem para todo recebimento Pix integrado da conta.

## Alternativas descartadas

- **Uma porta por operação de cartão** (uma para a venda, outra para a caução, outra para o estorno). O terminal real é um só, e o adaptador do fornecedor implementaria todas de qualquer forma. Portas separadas multiplicam a configuração por estação e a recuperação da operação interrompida.
- **Uma tabela de decisão só para os quatro endpoints.** As tabelas diferem justamente nos casos perigosos: `DISCREPANCY` da liberação não se desfaz, e o `404` do estorno manda desfazer, ao contrário do `404` da liberação. Uma tabela única esconderia essas diferenças.
- **Chamar o acerto em todo check-out.** Mudaria o fluxo que o hotel usa todo dia sem necessidade: o late e as cobranças da noite passariam a ser lançados pelo acerto, haveria mais uma chamada e apareceriam recusas novas. Isso contraria a regra de produção do M8.
- **Acerto só por um botão separado na conta ou na reserva.** O operador esqueceria o passo, e o check-out falharia com `FOLIO_BALANCE_NOT_ZERO` ou `FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION`, sem dizer o que fazer.
- **Caução Pix no check-in sempre visível, com o servidor recusando quando o Pix está desligado.** O ADR 0017 já descartou essa forma: seria um botão que sempre falha, numa tela que a recepção usa todo dia.
- **Manter o "Reembolsar" manual nos recebimentos integrados e deixar o servidor recusar com `REFUND_REQUIRES_PROVIDER`.** Cada linha teria uma ação que sempre falha. A M8 E14 troca a ação pela "Devolver pelo provedor" nesses recebimentos, e a mensagem do código novo (M0 E07) aponta o caminho até lá.

## Consequências

- A M8 E10 e a E11 (caução na conta, Smart POS e TEF), a E12 (caução no check-in), a E13 (acerto) e a E14 (estorno) aplicam esta decisão. A revisão de arquitetura do plano é obrigatória na primeira etapa que estende a porta TEF (a E11) e na do acerto (a E13).
- O check-out ganha um ramo novo, que só existe com caução integrada. Um teste de cada etapa que toca o check-out prova que, sem ela, a sequência de chamadas é a de antes.
- O `PF-12` passa a ter mais uma etapa que espera por ele: quando entregue, a caução Pix entra no check-in numa etapa nova.
- A primeira integração com um TEF real (ADR 0017, "Consequências") passa a cobrir também a pré-autorização, a captura, a liberação e o estorno.
- **Confirmada pelo usuário** em 2026-12-03, por entrevista, pela opção recomendada, junto com a emenda do ADR 0020. Antes disso, era revisável por ter sido tomada sem ele.
