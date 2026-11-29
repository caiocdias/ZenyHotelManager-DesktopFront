# Relatório do testador, M7 E09 (diff 732d81a2..54bd1946)

## Atacado
Concorrência (If-Match, 412, duplo clique), dado pessoal (toString/erros), 403, horários HH:mm, weekdays e nulos explícitos, bordas de período, SWAP/SHIFT, base compartilhada (supportsDeactivation).

## Testes novos
Core, `StaffConfigFacadeAtaqueTest` (5): preconditionFailedOnEveryPutIsTypedAndSentOnlyOnce; forbiddenOnEveryWriteShowsAPortugueseMessageWithoutRetry; personalDataNeverLeaksIntoTheErrorsTheFacadeThrows; shiftTimesGoAsHourAndMinuteEvenWithSecondsOrEqualEnds; fixedPatternSendsEveryChosenWeekdayByItsContractName.

App, `StaffConfigAtaqueTest` (13): preconditionFailedKeepsTheNoticeAndLocksSaveInEveryEditableTab; secondSaveSendsTheEtagReturnedByTheFirstSaveInEveryEditableTab; doubleClickOnReactivateSendsOnce; registriesWithoutDeactivationNeverAskToToggleEvenWithManage; emailThatIsNotAnAddressIsRefusedAndBlankEmailGoesAsNull; overlongEmployeeFieldsAreRefusedWithoutNetwork; employeeFormStateAndErrorsKeepPersonalDataOutOfToString; editingToAnotherKindSendsEmptyWeekdaysAndClearedEndAsNull; fixedPatternWithEveryWeekdayAndSameDayEndIsAccepted; generationStartingOnTheBusinessDateIsAccepted; generationInFlightBlocksRecordingAndTheOtherWayAround; failedGenerationCanBeTriedAgainAndSendsOneRequestEachTime; switchingTheEntryKindAwayFromShiftDropsTheChosenShift.

## Resultado
Comando: `timeout 1800 ./gradlew :core:test --tests '*StaffConfigFacadeAtaqueTest' --tests '*StaffConfigFacadeTest' :app:test --tests '*StaffConfigAtaqueTest' --tests '*StaffConfig*' --tests '*ScheduleBuild*' --tests '*Areas*' --tests '*ManagementArea*' --tests '*StateTest' :core:ktlintCheck :core:detekt :app:ktlintCheck :app:detektMain :app:detektTest` -> BUILD SUCCESSFUL. Resultados XML: core 27 testes, 0 falhas; app 2245 testes, 0 falhas, 3 skipped (preexistentes, não meus). 18 testes novos, todos verdes. Nenhum teste vermelho, nenhum defeito de produção encontrado.
Um erro meu inicial (permissão do turno é `staff.employees.manage`, não a de escala) foi corrigido no teste; não era defeito.

## Testes existentes suspeitos
Nenhum alterado. Observação: os `preconditionFailedRereadsTheForm` existentes não afirmavam o texto do aviso; o meu novo afirma.

## Não atacado
Telas Compose (`*Screen.kt`), `ServerConnection` (adaptador real), `LiveStaffConfigCheck`, concorrência real entre abas, o 412 no corpo `detail` do servidor, logs em tempo de execução (só leitura estática: sem println/logger nos arquivos novos), regressão das outras abas além da suíte `*StateTest` existente passar.
