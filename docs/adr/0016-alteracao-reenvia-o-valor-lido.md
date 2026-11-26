# 0016 — Alteração por substituição: o `core` reenvia o valor lido de todo campo que a tela não edita

- Estado: aceita · 2026-11-26 · decidida pelo usuário em entrevista (a opção recomendada), na análise da rodada 5 do M0
- Design: [spec](../superpowers/specs/2026-11-10-front-desktop-design.md) §6.1 e §6.2 · estende: [ADR 0014](0014-campos-com-padrao-sempre-explicitos.md) · relacionadas: [ADR 0007](0007-gerador-do-sdk.md), [ADR 0008](0008-fronteira-core-sdk.md)
- Etapa que aplica primeiro: M0 E05 ([roadmap do M0](../roadmaps/roadmap-m0-sincronizacao.md))

## Contexto

No servidor em `c942a356df5f` (M6 E22 dele), a reserva ganhou a hora prevista de chegada, `expectedArrivalTime`. O campo entrou em `ReservationRequest`, `ReservationChangeRequest`, `ReservationResponse` e `ReservationStateResponse`. Ele é anulável e não tem valor padrão. O contrato diz, em `ReservationChangeRequest.expectedArrivalTime`: "Como os pedidos especiais, a alteração substitui: ausente ou nula apaga a hora." A captura do brain `ZenyHotelManager - atualização m6-operacao-fechamento E22` repete o aviso ao front: "a alteração de reserva precisa reenviar `expectedArrivalTime`, ou a hora é apagada (D2)".

Hoje a fachada da alteração (`BookingsFacade.changeRequestOf`, no `core`) não manda o campo. Pelo ADR 0014, item 2, isso é o certo: "`Option.Undefined` fica para o campo realmente opcional, isto é, 'sem valor' (anulável e sem padrão)". Só que o mesmo ADR promete, nas consequências, que "nenhum `PUT` do front apaga dado por omissão". Com o pin novo, as duas frases se contradizem. A primeira alteração feita pelo desktop apagaria a hora que outro cliente gravou, como o app mobile ou, no M8 do servidor, as OTAs.

O problema não é só deste campo. Os `PUT` do contrato substituem o recurso, e cada rodada do M0 pode acrescentar um campo anulável num schema que o front já envia. Pelo contrato em `c942a356df5f`, o `core` e o `demo-seed` usam hoje estes `PUT`, com campos fora do `required`:

- no `core`: `updateCompany`, `updateFolio`, `updateGuest`, `recordGuestSensitiveData`, `changeReservation` e `updateTrace`;
- no `demo-seed`: `updateHotel` e `updateHotelTaxSettings`.

## Decisão

Numa **alteração por substituição** (o `PUT` de um recurso que a tela leu antes), o `core` manda explícito todo campo da requisição. Isso vale também para os anuláveis sem padrão:

1. Campo que a tela edita: vai o valor que a tela decidiu. "Apagar" é `null` explícito, por decisão da tela. Pela entrada estrita do servidor, nunca vai `""`.
2. Campo que a tela não edita: vai o **valor lido** do recurso, inclusive quando ele é nulo. O state holder guarda a leitura que abriu a edição e a passa à fachada. Com `If-Match`, essa leitura é a mesma versão que o `PUT` substitui.
3. `Option.Undefined` numa alteração só vale para o campo cuja ausência o contrato descreve como "mantém o atual". É o caso do segredo que a leitura nunca devolve, como `PaymentProviderSettingsRequest.clientSecret` ("Ausente: mantém o atual"). Nesse caso, vale o texto do contrato.
4. Na criação, nada muda: segue o ADR 0014, e `Option.Undefined` continua sendo "sem valor".
5. A regra é verificada por teste da fachada. Uma alteração que não mexe no campo reenvia o valor lido, e uma que o apaga manda `null`.
6. A cada rodada do M0, a análise lista os campos que entraram nos schemas dos `PUT` que o front já usa. A etapa mecânica aplica a regra a eles, e as etapas pendentes que vão escrever outros `PUT` ganham a nota.

O `demo-seed` não altera recurso lido. Ele escreve a configuração inicial de um banco recém-criado e manda o que decide. A regra vale para ele só quando ele relê um recurso para alterá-lo.

## Alternativas descartadas

- **Expor o campo na tela já, na etapa mecânica.** Resolveria a hora prevista, mas poria trabalho de tela numa etapa de sincronização. E o próximo campo novo num `PUT` voltaria ao mesmo problema, porque não haveria regra geral. A tela da hora prevista entra numa etapa própria (M6 E14).
- **Aceitar o apagamento até uma etapa expor o campo.** Hoje o desktop é o único cliente que altera reservas, então o risco imediato é baixo. Mas o dado gravado por outro cliente seria apagado sem aviso, contra a consequência que o ADR 0014 promete.
- **Mudar o item 2 do ADR 0014 só para a reserva.** Seriam duas regras para o mesmo caso, e a escolha dependeria de ler o texto de cada campo no contrato.

## Consequências

- O ADR 0014 continua valendo para os campos com padrão. Este ADR fecha a lacuna dos anuláveis sem padrão nas alterações, e a consequência "nenhum `PUT` do front apaga dado por omissão" passa a ser verdade também para eles.
- A M0 E05 aplica a regra ao `expectedArrivalTime` da alteração de reserva. Ela também confere, nos outros `PUT` que o `core` usa, que todo campo fora do `required` já vai explícito. O que faltar é corrigido com teste.
- As etapas que vão escrever `PUT` ganham a nota. É o caso das ordens de serviço da M6 E12, onde `assigneeEmployeeId`, `dueAt` e `thirdPartyName` "nulo ou omitido retira", e dos cadastros do M7.
- O JSON das alterações fica um pouco maior. A leitura não muda.
- Se o servidor um dia passar a aceitar `PATCH` com semântica de mesclagem nesses recursos, a regra continua valendo para os `PUT`.
