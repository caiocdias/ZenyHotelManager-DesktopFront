# Testador E02 (79487a79..467ccb5e)

## Atacado
Riscos 1 e 2 e a tabela da situação, sobre `CardRequestState`, `CardText`, `ReceiptRequestRow`, `PaymentRow`, `ReceiptRequestCard`. A suíte dos desenvolvedores já era densa (CardRequestStateTest 21, FolioCardScreenTest 6, CardRequestLeakTest); atacou-se o que ela não cobria.

## Testes novos (`app/src/test/.../folio/CardRequestAttackTest.kt`, 11, todos verdes)
1. staleReadOfTheOldRequestAfterAskAgainAndANewRequestIsDiscarded: leitura velha chega depois de "Pedir de novo" + novo pedido; não registra nem muda a situação.
2. requestAnswerArrivingAfterCloseIsDiscardedAndNeverPolls: resposta do pedido depois de fechar (mesmo RECORDED): sem onRecorded, sem lista, sem releitura.
3. terminalListArrivingAfterCloseIsDiscarded: lista de terminais tardia não chega ao painel.
4. unknownTerminalWithFailingListReadKeepsTheListClearsTheChoiceAndDoesNotRepeat.
5. afterUnknownTerminalChoosingAnotherSendsWithANewKey.
6. askAgainIsRefusedWhileTheResultIsUnknown: com resultado desconhecido, nada de "Pedir de novo"; repetição reusa a chave.
7. askAgainOnAHeldFailureChangesNothing.
8. doubleClickAfterAskAgainCreatesOneMoreRequest.
9. pollFailureArrivingAfterCloseLeavesNoWarning.
10. situationCombinationsOutside...: held+requestStatus FAILED, RECORDED/UNALLOCATED com cobrança FAILED/EXPIRED, SUCCEEDED+FAILED, enums em minúscula ou vazios: nunca oferecem pedir de novo.
11. cardDataStaysOutOfToStringOfTheRowsRequestsAndCard: `ReceiptRequestRow`, `PaymentRow`, `ReceiptRequest`, `ReceiptRequestCard` sem terminal, adquirente, bandeira e final (o LeakTest antigo não cobria as linhas).

## Verificação
`timeout 1200 ./gradlew :app:test --tests '*Card*' --tests '*ReceiptRequest*' --tests '*FolioPayments*' :app:ktlintCheck :app:detekt :app:detektMain :app:detektTest` -> BUILD SUCCESSFUL. Contagens: CardRequestAttackTest 11/0 falhas; CardRequestStateTest 21; CardRequestLeakTest 1; CardTextTest 4; FolioCardScreenTest 6; FolioPaymentsStateTest 7; ReceiptRequestsScreenTest 14; demais verdes; skips só dos `Live*Check` (existentes, exigem servidor). Não rodei `:core` (não adicionei teste lá).

## Defeitos
Nenhum defeito de produção encontrado; nenhum teste vermelho.

## Observações (não são testes vermelhos)
- `CardReceiptInput` (core, `ReceiptRequestsFacade.kt:~67`) é data class sem `toString` próprio: imprime o `terminal`. Não está na lista de tipos do risco e nada o loga hoje, mas foge do padrão dos vizinhos (`ReceiptRequestCard` oculta). Sugestão ao orquestrador: decidir se oculta.
- `held == null` com `FAILED`/`EXPIRED` oferece "Pedir de novo" (só `held == true` bloqueia); decisão de contrato a confirmar, não testei.

## Não atacado
`LiveSmartPosCheck` (fora do escopo, sem credencial); `:core` facade além do já testado; mutação manual do código (limite de tempo).

## Commit
Ver `git log` (assunto: test(app): ataques ao pedido de cartão ... Soul: testador).
