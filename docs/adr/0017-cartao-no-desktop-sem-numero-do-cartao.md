# 0017 — Cartão no desktop: nenhum número de cartão, terminal TEF por uma porta local e tokenização pelo componente do provedor

- Estado: aceita · 2026-11-30 · tomada pelo arquiteto pela opção recomendada, na análise automática da rodada 6 do M0 (sem usuário; regra 10 do [README dos roadmaps](../roadmaps/README.md)); confirmada pelo usuário em entrevista em 2026-12-03 (opção recomendada)
- Design: [spec](../superpowers/specs/2026-11-10-front-desktop-design.md) §1, §2 e §6.2 · relacionadas: [ADR 0008](0008-fronteira-core-sdk.md), [ADR 0018](0018-zeny-front-minimo-e-provedor-falso.md)
- Etapas que aplicam: M8 E02, E03, E05 e E06 ([roadmap do M8](../roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md))

## Contexto

O servidor em `db424c51c752` (M7 E03, E18, E19, E20, E21 e E22 dele) trouxe o cartão integrado, em dois modos, e o token de cartão para garantia de reserva:

- **TEF:** o terminal é do hotel. O servidor cria a intenção (`POST /folios/{folioId}/receipt-requests` com `card: {mode: TEF}`), e **o cliente** passa a venda no terminal e a reporta em `POST …/receipt-requests/{id}/card-result`, num contrato de duas fases. O cliente só confirma a venda no terminal depois de a resposta dizer `RECORDED`. Em `DISCREPANCY` e nas recusas que o contrato lista, ele desfaz a venda. Em `409 CARD_REPORT_CONFLICT`, ele **não** desfaz. O servidor não fala com o terminal TEF e não tem provedor TEF: a venda fica `UNVERIFIED` até a conciliação.
- **Smart POS:** o terminal é do adquirente. O servidor manda a order ao terminal pelo provedor e confirma a venda pela consulta a ele. O cliente só escolhe o terminal (`GET /card-terminals`) e acompanha a leitura.
- **Token de cartão:** `POST /reservations/{id}/card-tokens` guarda "o token que o componente do provedor gerou", com a bandeira, os 4 últimos, o titular e a validade. O servidor não tem operação de tokenização: o token nasce no cliente, no componente do provedor.
- **Guarda de PAN (M7 E21 dele, RNF-10):** o servidor nunca recebe número de cartão. Texto que pareça um PAN nos corpos de pagamento e de conta dá `400 CARD_NUMBER_NOT_ACCEPTED`, sem eco.

Nenhum fornecedor foi escolhido: o adquirente, o TEF e o provedor de cartão (Q-05 do servidor) seguem em aberto, e os adaptadores reais (M7 E09 e E10 dele) estão `#bloqueada`. O servidor tem só o provedor falso `FAKE_PSP`, que atende o Pix, a devolução Pix e o Smart POS. O TEF e a tokenização não têm falso no servidor, porque acontecem do lado do cliente.

O desktop é um app Compose Multiplatform empacotado num JAR (ADR 0001). Ele roda no Windows da recepção.

## Decisão

1. **O desktop nunca captura, guarda nem transmite número de cartão ou CVV.** Nenhuma tela tem campo para eles, nem em modo de demonstração. O cartão é lido pelo terminal (TEF ou Smart POS) ou pelo componente do provedor. O desktop só vê o que o terminal devolve: NSU, autorização, bandeira, 4 últimos e o código de recusa.
2. **O terminal TEF entra por uma porta local do `app`**, uma interface com as operações que o contrato de duas fases exige: passar a venda, confirmar e desfazer. A porta é do desktop, e não do `core`: o `core` continua sendo só a porta das features para o `sdk` (ADR 0008), e o terminal não é o servidor.
   - Até a escolha do fornecedor, a única implementação é um **simulador**. Ele aprova ou recusa por escolha do operador, sem pedir dados do cartão, e devolve dados fictícios coerentes com o contrato (NSU, autorização, bandeira e 4 últimos).
   - O simulador só existe ligado por configuração explícita da estação, que o pacote de demonstração liga e o pacote de produção (`tools/prod-package/`) nunca liga. Uma verificação do pacote prova isso.
   - O terminal TEF é configurado por estação (preferência local do desktop). Sem terminal configurado, a ação de cartão TEF não aparece.
   - A tabela de decisão por `outcome` e `code` do `card-result` fica num só lugar do desktop, testada caso a caso contra o texto do contrato.
3. **O Smart POS não precisa de porta local.** O desktop pede, mostra a situação pela leitura e nunca confirma nada por conta própria. A ação aparece só quando `GET /card-terminals` devolve algum terminal.
4. **A tokenização do cartão para garantia espera o fornecedor.** O registro do token pelo desktop exige o componente do provedor escolhido, embutido de forma a nunca expor o número ao desktop. Até lá, o desktop lista e remove tokens (operações que não dependem do componente), e o `demo-seed` registra um token fictício pela API, para a demonstração da lista.

## Alternativas descartadas

- **O operador digita o resultado do TEF** (NSU, autorização e 4 últimos lidos do comprovante de uma maquininha avulsa). O contrato de duas fases supõe um terminal que espera a confirmação. Numa maquininha avulsa a venda já está confirmada, e o recebimento manual com cartão do M4 já cobre esse caso. Digitar à mão também erra com facilidade.
- **Um formulário de cartão no desktop, mesmo só para o provedor falso, para gerar o token.** Ensinaria às telas o caminho errado e poria o desktop no escopo do PCI-DSS. A guarda de PAN do servidor recusaria o número de qualquer forma.
- **A porta do terminal TEF no `core`.** Misturaria no `core` uma integração local que não passa pelo servidor, contra o ADR 0008.
- **Mostrar as ações de cartão integrado sempre e deixar o servidor recusar.** No hotel em produção, sem fornecedor, isso seria um botão que sempre falha, numa tela que a recepção usa todo dia.

## Consequências

- A primeira integração com um TEF real é uma etapa nova, com fornecedor escolhido. Ela troca o simulador por um adaptador na mesma porta e decide como o desktop fala com o TEF (biblioteca nativa, serviço local ou outro). É decisão de arquitetura e espera o usuário.
- A recuperação de uma venda interrompida, com o app fechado entre a aprovação no terminal e o reporte, segue o que o terminal real oferecer. O simulador desfaz a venda pendente na abertura seguinte, como fazem os TEF de mercado, e o plano da M8 E03 registra a regra.
- No hotel em produção, sem fornecedor, nada muda nas telas de recebimento: as ações integradas só aparecem quando há terminal.
- A M8 E06 (registro do token pelo componente) nasce `#bloqueada` até a escolha do provedor de cartão.
- **Confirmada pelo usuário** em 2026-12-03, por entrevista, pela opção recomendada. Antes disso, era revisável por ter sido tomada sem ele.
