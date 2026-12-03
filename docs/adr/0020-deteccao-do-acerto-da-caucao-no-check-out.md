# 0020 — Detecção do acerto da caução no check-out: as leituras são as únicas chamadas novas, e a falha delas bloqueia

- Estado: aceita · 2026-12-03 · decisão do usuário, por entrevista, na M8 E13 (opção recomendada)
- Substitui: a frase "Sem isso, o check-out faz exatamente as mesmas chamadas de hoje" do item 2 do [ADR 0019](0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md) e a consequência "a sequência de chamadas é a de antes". O resto do ADR 0019 continua em vigor.
- Relacionadas: [ADR 0008](0008-fronteira-core-sdk.md), [ADR 0019](0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md)
- Etapa que aplica: M8 E13 ([roadmap do M8](../roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md))

## Contexto

O ADR 0019, item 2, manda o check-out chamar o acerto da caução só quando alguma conta da reserva tem caução por cartão `PENDING` ou `AUTHORIZED` ou pedido de recebimento Pix `RECORDED`. Sem isso, o check-out faria "exatamente as mesmas chamadas de hoje".

Só que o `FolioResponse` do pin `28e69a9fb17e` não diz se a conta tem caução integrada ou Pix integrado. Para saber, o desktop precisa ler as cauções integradas e os pedidos de recebimento de cada conta. Na revisão de arquitetura do plano da E13 (ruling R3), essa leitura foi aceita, com a nota de ajustar o ADR. A revisão final da etapa apontou que o texto do ADR 0019 continuava dizendo o contrário.

## Decisão

1. **A conferência do assistente de check-out lê, por conta da reserva, as cauções integradas e os pedidos de recebimento `RECORDED`, em todas as páginas** (`app/.../reception/CheckOutState.kt`, `needsSettlement`). Essas leituras são as únicas chamadas novas do check-out sem caução integrada. As escritas e as leituras de antes continuam iguais e na mesma ordem (`CheckOutUnchangedTest`). As duas listas exigem `billing.folios.read`, a mesma permissão da conferência de antes, então nenhuma recusa nova aparece por permissão.
2. **A falha dessas leituras é falha da conferência.** Mostra o mesmo texto e o mesmo "Tentar de novo" e bloqueia "Concluir", como a falha das leituras de antes. O desktop não supõe "nada a acertar" sem ter lido.
3. **Sem as portas no `FolioWiring`** (cauções integradas e pedidos de recebimento), nenhuma dessas leituras é feita, e o assistente é o de antes.

## Alternativas descartadas

- **A falha das leituras vira "nada a acertar"**, e o servidor recusa o check-out se houver caução ativa. O check-out seguiria funcionando num servidor sem as rotas da rodada 7. Mas o desktop concluiria sem ter conferido, e a recusa do servidor chegaria sem o passo do acerto que diz o que fazer.
- **Detectar só depois da recusa do check-out** (`FOLIO_HAS_ACTIVE_PRE_AUTHORIZATION` ou saldo credor). Contraria o acerto como primeiro passo, que o ADR 0019 fixou.
- **Pedir ao servidor um campo na reserva ou na conta** que diga se há o que acertar. É um pedido `PF` possível, mas a E13 não pode esperar por ele. Se o servidor o entregar, um ADR novo troca as leituras pelo campo.

## Consequências

- **Produção:** num servidor da VPS anterior a `28e69a9fb17e`, as leituras de detecção falham, e o check-out fica bloqueado. Por isso, a leva da rodada 7 só vai ao hotel com o servidor atualizado antes do front, condição que a M8 E16 escreve na atualização do hotel.
- Todo check-out com as portas ligadas faz pelo menos duas leituras a mais por conta.
- Sem `billing.payments.receive`, uma reserva com Pix `RECORDED`, mesmo com saldo zero, mostra o passo do acerto com "Peça a quem recebe pagamentos para acertar a caução." e não conclui pelo assistente.
