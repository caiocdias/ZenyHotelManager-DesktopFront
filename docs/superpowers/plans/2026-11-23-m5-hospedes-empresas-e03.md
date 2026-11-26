# M5 E03 — Direitos do titular (LGPD) — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** no perfil do hóspede, exportar os dados do titular para um arquivo no destino que o usuário escolher, com aviso de dado pessoal, e anonimizar o perfil a pedido do titular, com confirmação dupla e aprovação de superior, mostrando a recusa por estadia ativa.

**Architecture:** o `core` ganha a `GuestRightsFacade` com as duas operações como `ApprovableAction` sem `Idempotency-Key` (o contrato não a declara). A exportação devolve **os bytes que o servidor mandou** (sem recodificar o modelo gerado), com teto de tamanho. O `app` ganha a aba "Direitos do titular" no perfil, com um `GuestRightsState` dentro do `GuestProfileState`; as duas ações passam pela trava única de escrita (E06): a exportação pede o destino antes de chamar o servidor e grava direto nele; a anonimização troca a versão do perfil. A aprovação chega por parâmetro desde o `AppRoot` (o `approveAction` do coordenador do M1), uma função por tipo de resultado, como no `FolioWiring`. Nenhuma dependência nova.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, kotlinx.serialization e Ktor (já no `core`), SDK gerado (`GuestsApi`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E03 — Direitos do titular (LGPD)" (com "Contexto confirmado" e "Restrições e invariantes" — LGPD e aprovação de superior); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0009 (decisão 2: sem arquivo temporário), 0013 e 0014. Contrato: `api/openapi.yaml` (`exportGuestData`, `anonymizeGuest`, `GuestDataExportResponse`, `PersonalDataSectionResponse`). Base: os planos da E01, da E06, da E07 e da E08.

**Riscos:** autenticação ou autorização (as duas ações são sensíveis: sem `guests.data.export` ou `guests.data.anonymize`, o servidor responde `403 APPROVAL_REQUIRED` e a repetição com o token de um superior conclui); dado pessoal ou segredo (o pacote exportado traz o número inteiro dos documentos e os dados sensíveis da FNRH decifrados); migração ou escrita destrutiva de dados (a anonimização é irreversível); concorrência (a trava única de escrita do perfil; uma aprovação por vez no coordenador); parsing de entrada externa não confiável (o corpo do pacote, com `data` de formato livre e tamanho sem limite no contrato, é lido e gravado em disco — mitigação: teto de 20 MB, conteúdo tratado como opaco, validado só como objeto JSON com `guestId`, nunca mostrado; o caminho de destino vem do seletor nativo).

## Fatos do contrato e do código, conferidos em 2026-11-23 (servidor fixado `8c563cda0575`)

- `POST /api/v1/guests/{id}/export`: devolve o `GuestDataExportResponse` na própria resposta (`guestId`, `guestIds`, `generatedAt`, `sections[]` com `name` e `data` em formato livre do módulo, `attachments[]`); nada fica guardado no servidor; o acesso vai para a trilha. Vale para o titular inteiro (o perfil e os absorvidos). `MERGED`: `409 GUEST_ALREADY_MERGED`; inexistente: `404 GUEST_NOT_FOUND`. Parâmetros: só o `id` e o `X-Approval-Token`; sem corpo, sem `Idempotency-Key`, sem `If-Match`.
- `POST /api/v1/guests/{id}/anonymize`: irreversível; devolve o `GuestResponse` (situação `ANONYMIZED`) com `ETag`. Ficam o id, a situação, os consentimentos, a nacionalidade, o país de residência, a UF, o município e o VIP; saem o nome, os contatos, o endereço de rua, a data de nascimento, o gênero, as preferências, as observações, as restrições alimentares, a empresa, a restrição, os dados sensíveis da FNRH, os documentos e os anexos. Estadia ativa: `409 GUEST_HAS_ACTIVE_STAY`; já anonimizado: `409 GUEST_ANONYMIZED`; `MERGED`: `409 GUEST_ALREADY_MERGED`. Mesmos parâmetros da exportação.
- Nas duas: sem a permissão, `403 APPROVAL_REQUIRED` com `action`, `permission` e `resourceRef`; com o token, `APPROVAL_TOKEN_INVALID`, `_EXPIRED`, `_USED`, `_MISMATCH` ou `APPROVER_NOT_ALLOWED`. O servidor confere a aprovação **antes** da estadia ativa: quem não tem a permissão gasta a aprovação e só então recebe o `409 GUEST_HAS_ACTIVE_STAY`. As mensagens de `GUEST_HAS_ACTIVE_STAY` ("O hóspede tem uma estadia em andamento."), `GUEST_ANONYMIZED`, `GUEST_ALREADY_MERGED` e `GUEST_NOT_FOUND` já estão no `ErrorCatalog`.
- No modelo de roles do servidor, `guests.data.export` e `guests.data.anonymize` vêm só no Gerente; a Recepcionista não as tem.
- O conteúdo de cada anexo listado no pacote sai pelo download assinado (E07); o pacote não o traz.
- `ApiExecutor.run` decodifica o corpo pelo modelo gerado (`ignoreUnknownKeys = true`, `encodeDefaults = false`): recodificar o modelo perderia campos fora do contrato fixado. O SDK tem `prepareExportGuestData`, que devolve o `HttpStatement`, e o `core` já tem o `executeBytes` com teto (usado no PDF e no anexo).
- Os dois "Salvar como" que existem gravam direto com `Files.write(destino, bytes)` (`PdfActions.kt`, `GuestAttachmentViewer.kt`); o ADR 0009 proíbe arquivo temporário.
- O `ApprovalCoordinator` aceita uma aprovação por vez; a segunda lança `ApprovalPendingException`.
- `GuestFileTools` é construído com 4 argumentos por posição em 7 arquivos de teste, um deles do testador.

## Global Constraints

- Nada de JSON, `code` cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). O JSON existe só dentro do arquivo exportado.
- Aprovação de superior: a ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1 (o `approveAction` com o coordenador que o `AppRoot` já entrega às outras áreas), e a repetição leva só o token (sem `Idempotency-Key`). Aprovação cancelada pelo usuário encerra a ação sem erro e sem efeito. `ApprovalPendingException` mostra "Há outra aprovação em andamento. Conclua-a e tente de novo." e não tem efeito.
- Permissões efetivas pelo construtor (ADR 0013): a aba "Direitos do titular" existe para quem abre o perfil; as duas ações são oferecidas com ou sem `guests.data.export`/`guests.data.anonymize` (sem elas, o servidor pede a aprovação). O servidor decide; nenhuma tela lê o `me`.
- Situação do perfil: `ACTIVE` oferece as duas ações; `ANONYMIZED` oferece só a exportação; `MERGED` não oferece nenhuma e mostra "Faça o pedido no perfil atual." (o contrato recusa com `409`).
- LGPD — exportação: o pacote é salvo **só onde o usuário escolher**, com o aviso fixo "O arquivo traz todos os dados pessoais do hóspede guardados no sistema, inclusive os números dos documentos e os dados sensíveis. Guarde-o só em local protegido e entregue-o apenas ao titular." mostrado **antes** de escolher o destino. O destino é pedido antes da chamada ao servidor (cancelar o destino não gera acesso na trilha). O arquivo é exatamente o corpo que o servidor mandou. A gravação é **direta no destino** (como os outros "Salvar como"; nada de arquivo temporário nem vizinho — ADR 0009); se a gravação falhar depois de abrir o destino, o arquivo parcial é apagado. Os bytes do pacote ficam só em memória entre a resposta e a gravação e saem do estado em seguida, com sucesso ou falha: nada de cache de disco, preferências, área de transferência ou log com o conteúdo; nenhum `toString` com dado do pacote. O app não abre nem mostra o conteúdo do pacote.
- LGPD — anonimização: confirmação dupla. Primeiro passo: o texto do que sai e do que fica (abaixo) e "Continuar"; segundo passo: digitar a palavra `ANONIMIZAR` (exata, maiúsculas, sem espaços) para habilitar "Anonimizar definitivamente". Fechar ou cancelar em qualquer passo não chama o servidor.
- Trava única de escrita (E06): **as duas ações** passam por `tryBeginWrite()`/`endWrite()` do `GuestProfileState`, da chamada ao servidor (inclusive o diálogo de aprovação aberto) até o fim da gravação ou da troca de versão: nenhuma com a edição dos Dados aberta nem com outra escrita em voo; o perfil não fecha, não relê e não abre o sobrevivente com elas em voo. A exportação não muda a versão (como o envio de anexo); a anonimização a troca.
- Sem `Idempotency-Key`: a anonimização com resultado desconhecido (rede) não é repetida sozinha; a tela avisa e relê o perfil (pelo `rereadVersion`, antes de soltar a trava) para mostrar a situação real. A exportação com falha não grava nada e pode ser repetida pelo botão.
- Depois de anonimizar: a versão nova do perfil passa a ser a guardada (pelo `ETag` da resposta; com `etag` vazio, o perfil é relido) e tudo o que o perfil mostra é limpo como numa releitura: o documento revelado, as escolhas dos dados sensíveis, o visualizador e a lista de anexos (relida: o servidor os apagou), os consentimentos relidos e a seção de restrição atualizada (`onVersionRead`); ao fechar o perfil, a busca de quem o abriu é refeita (`onClosedAfterSave`).
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Direitos do titular"; ações "Exportar os dados" e "Anonimizar o perfil"; título do seletor "Salvar os dados do titular"; nome sugerido `dados-do-titular.json`; avisos "Dados exportados." (seguido de " O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos." quando o pacote lista anexos) e "Perfil anonimizado."; "Exportando…" e "Anonimizando…" durante a ação; texto do primeiro passo da anonimização: "A anonimização não tem volta. Saem o nome, os contatos, o endereço, a data de nascimento, o gênero, os documentos, os anexos, as preferências, as observações, as restrições alimentares, os dados sensíveis, o vínculo com a empresa e a inclusão na lista de restrição. Ficam os consentimentos, a nacionalidade, o país, a UF, o município e a marca VIP. Vale também para os perfis unificados a este."
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Destino que não aceita a gravação** (pasta sem permissão, disco cheio, caminho inválido): a tela diz "Não foi possível salvar o arquivo." sem o caminho nem o conteúdo, apaga o arquivo parcial do destino e descarta os bytes; o usuário repete pelo botão. Teste na Task 2 (`writeFailureDeletesThePartialFileAndDropsTheBytes`).
2. **Aprovação cancelada ou recusada** (PIN errado, token vencido, aprovador sem a permissão, outra aprovação em andamento): cancelar encerra sem erro; a recusa mostra a mensagem do catálogo; nada é gravado nem anonimizado, e a trava se solta. Testes na Task 2 (`cancelledApprovalWritesNothing`, `pendingApprovalShowsTheMessage`) e na Task 3 (`cancelledApprovalDoesNotAnonymizeAndReleasesTheLock`).
3. **Rede que cai durante a anonimização:** a tela não afirma sucesso nem falha, relê o perfil e mostra a situação real; se a releitura também falha, manda fechar e abrir de novo. Teste na Task 3 (`unknownResultRereadsTheProfile`).
4. **Palavra de confirmação quase certa** (`anonimizar`, ` ANONIMIZAR `, `ANONIMIZAR.`): não habilita o botão. Teste na Task 3 (`onlyTheExactWordEnablesTheFinalButton`).
5. **Pacote fora do esperado** (corpo acima de 20 MB, corpo que não é objeto JSON ou sem `guestId`, campo fora do contrato fixado): os dois primeiros viram `IncompatibleResponse` e nada é gravado; o campo desconhecido chega intacto ao arquivo. Testes na Task 1 (`packageOverTheCapIsIncompatible`, `bodyThatIsNotThePackageIsIncompatible`, `unknownFieldsReachTheBytesUntouched`).

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 2), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 2. Rodada 0: bloqueado (I1 arquivo vizinho contra "nada de temporário" e o ADR 0009; I2 os bytes do pacote não estavam decididos, e recodificar o modelo perderia campos; I3 contagens sem consumidor; I4 `GuestApproval` contra a função por tipo; I5 três critérios sem teste nem comando; I6 a verificação ao vivo podia não provar a aprovação; I7 `Riscos:` sem parsing; 7 Menores). Rodada 1: bloqueado (N1 o teste de casca não chegava ao servidor com o seletor nativo; 2 Menores). Rodada 2: aprovado com notas.
- **Notas Menores (para a execução):** m1 as chaves dos `remember` do `AppRoot` levam os valores novos (a fábrica do `LocalGuestFileToolsFactory` junto com a janela; o `GuestApprovals`, ou o coordenador, na chave do abridor da recepção); m2 a Task 2 está no teto de ~60 min e 10 arquivos.

---

### Task 1: As duas operações no `core`

**Objetivo:** o `core` exporta os dados do titular (os bytes do servidor) e anonimiza o perfil, cada uma como ação que pode pedir aprovação, sem `Idempotency-Key`, com tipos que não vazam dado pessoal.

**Critérios de aceite:**
- `GuestRightsFacadeTest.exportReturnsTheServerBytes`: `export(guestId)` devolve uma `ApprovableAction<GuestDataExport>`; `run(null)` faz o `POST …/export` sem corpo, sem `Idempotency-Key` e sem `X-Approval-Token`; `GuestDataExport.json` é **byte a byte** o corpo da resposta (por `prepareExportGuestData` e o `executeBytes` do `core`, estendido para levar o token de aprovação — nunca o modelo recodificado); `hasAttachments` é verdadeiro quando `attachments` do pacote não é vazio.
- `unknownFieldsReachTheBytesUntouched`: um corpo com um campo fora do contrato (na raiz e dentro de `sections[].data`) e com os opcionais dos anexos nulos ou ausentes sai igual nos bytes.
- `packageOverTheCapIsIncompatible` (teto de 20 MB) e `bodyThatIsNotThePackageIsIncompatible` (não é objeto JSON, ou sem `guestId`): `ApiError.IncompatibleResponse`, com a causa sem o conteúdo.
- `exportWithApprovalTokenSendsOnlyTheToken`: `run("tok")` repete com `X-Approval-Token: tok` e sem `Idempotency-Key`.
- `exportTypedErrors`: `403 APPROVAL_REQUIRED` vira `ApiError.ApprovalRequired` com `action`, `permission` e `resourceRef`; `409 GUEST_ALREADY_MERGED` e `404 GUEST_NOT_FOUND` tipados com a mensagem do catálogo (o corpo de erro do caminho em bytes é tratado como nas outras chamadas).
- `anonymizeReturnsTheNewVersion`: `anonymize(guestId)` devolve uma `ApprovableAction<GuestVersion>` (pelo `approvableWithoutKey`); `run(null)` e `run("tok")` como acima; o resultado é o `GuestVersion` com o `GuestResponse` (`ANONYMIZED`) e o `ETag` da resposta; sem `ETag`, `etag` vazio (o chamador relê).
- `anonymizeTypedErrors`: `409 GUEST_HAS_ACTIVE_STAY`, `409 GUEST_ANONYMIZED`, `409 GUEST_ALREADY_MERGED` e `403 APPROVAL_REQUIRED` tipados.
- `invalidIdIsRefusedBeforeTheNetwork`: id que não é UUID lança `LocalValidationException` nas duas, sem o valor na mensagem.
- `toStringHidesThePackage`: `GuestDataExport.toString()` não traz bytes nem ids.
- Verificação: grupo do `core` (`--tests '*GuestRights*'` e os testes existentes do executor, `--tests '*ApiExecutor*' --tests '*Attachment*' --tests '*Document*'`, que usam o `executeBytes`), do `app` e do `demo-seed` (usam o `core`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestRightsFacade.kt` (novo, com `GuestDataExport`), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`, `core/src/main/kotlin/com/zeny/desktop/core/http/ApiExecutor.kt` (o token de aprovação no caminho em bytes, com padrão que não muda os usos atuais); testes em `core/src/test/.../facade/`.

**Tamanho:** ~45 min; 3 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aba "Direitos do titular" e a exportação

**Objetivo:** o perfil ganha a aba "Direitos do titular"; "Exportar os dados" mostra o aviso de dado pessoal, pede o destino, chama o servidor (com a aprovação, se pedida) e grava o pacote só no destino escolhido.

**Critérios de aceite:**
- `GuestRightsStateTest.tabAndExportFollowTheProfileStatus`: a aba existe para todo perfil aberto; `ACTIVE` e `ANONYMIZED` oferecem a exportação (a anonimização entra na Task 3, que estende este teste); `MERGED` nenhuma ação, com "Faça o pedido no perfil atual."; sem as peças de arquivo (`GuestFileTools` nulo), a exportação não é oferecida.
- `exportAsksForTheDestinationBeforeCallingTheServer`: "Exportar os dados" mostra o aviso fixo de dado pessoal com "Continuar"/"Cancelar"; "Continuar" abre o `SaveLocationChooser` com o nome sugerido `dados-do-titular.json`; cancelar o aviso ou o seletor não chama a porta nem reserva a trava.
- `exportWritesOnlyTheChosenPath` (critério 1 da etapa; teste de disco no molde do `GuestAttachmentsDiskTest`, com `user.home` isolado e o `tmpdir` isolado da partida sem permissão de escrita durante a exportação): o arquivo no destino tem exatamente os bytes do pacote; nenhum outro arquivo novo no diretório do destino, no `user.home` nem no `tmpdir`; nenhum texto de saída com o conteúdo; o aviso "Dados exportados." aparece (com a frase dos anexos quando `hasAttachments`: `noticeMentionsTheAttachmentsWhenThePackageListsThem`); `bytesAreDroppedAfterSuccessAndAfterFailure`.
- `writeFailureDeletesThePartialFileAndDropsTheBytes`: gravação direta no destino (`Files.write`), no despachante de E/S; em falha depois de o destino ter sido aberto ou criado pela gravação, ele é apagado (`deleteIfExists`); se a gravação nem chegou a abri-lo (por exemplo, arquivo existente somente leitura), nada é apagado (`failureBeforeOpeningKeepsAnExistingFile`); a mensagem "Não foi possível salvar o arquivo." não traz o caminho.
- Trava única: `exportIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAnExportIsInFlight`, `profileDoesNotDismissWhileAnExportIsInFlight` (inclusive com a aprovação aberta), `onlyOneProfileWriteAtATime` (com documento e restrição); o botão mostra "Exportando…".
- Aprovação: o estado recebe um `GuestApprovals` (duas funções, uma por tipo de resultado, do mesmo tipo usado em `CheckInState`: `suspend (ApprovableAction<T>) -> ApiResponse<T>?`, nulo = cancelada); `approvalRequiredRunsTheApprovalAndRepeatsWithTheToken`, `cancelledApprovalWritesNothing`, `pendingApprovalShowsTheMessage` (`ApprovalPendingException`), e a recusa da aprovação mostra a mensagem do catálogo.
- `exportOnAMergedProfileShowsTheCatalogMessageAndRereads` (409: mensagem do catálogo e `rereadVersion` antes de soltar a trava) e `networkFailureShowsTheMessageAndAllowsRetry`.
- `GuestFileToolsTest.exportChooserHasItsOwnTitle`: `GuestFileTools` ganha `saveExport: SaveLocationChooser` **por último, com padrão igual ao `save`** (os 7 testes que o constroem por posição não mudam); `guestFileTools(window)` do `AppRoot` monta-o com `FileDialogSaveChooser(window, "Salvar os dados do titular")` (o teste confere o `title`); o seletor roda em `GuestFileTools.ui` e a gravação em `GuestFileTools.io` (conferido no teste de estado com despachantes de teste distintos: `chooserRunsOnUiAndTheWriteOnIo`).
- Fiação da aprovação (ADR 0013), com teste de casca pelo `AppRoot` no molde do `GuestProfileFromPickerShellTest` — `GuestRightsShellTest`: `guestsAreaProfileRunsTheApprovalOnExport` (área Hóspedes), `receptionOpenerProfileRunsTheApprovalOnExport` (o `GuestProfileOpener` da recepção) e `withoutCoordinatorTheForbiddenShowsTheCatalogMessage` (fora da casca, a ação segue sem aprovação e o `403` mostra a mensagem do catálogo). Para o teste de casca chegar ao servidor sem o seletor nativo (o `guestFileTools(window)` monta um `FileDialog`, que sem tela lança e com tela trava o teste), o `AppRoot` ganha um `CompositionLocal` `LocalGuestFileToolsFactory` (ao lado do `LocalWindowFrame`; valor padrão: a fábrica nativa `::guestFileTools`), lido nos dois pontos que montam as peças de arquivo (`GuestsArea` e `rememberGuestProfileOpener`); o `GuestRightsShellTest` o provê com um seletor falso que devolve um caminho de um diretório do teste, e confere que o arquivo foi gravado lá depois da aprovação. O `AppRoot` monta o `GuestApprovals` com o `approveAction` e o coordenador nos dois pontos; o `GuestProfileDialog` ganha o parâmetro antes do `onClose`, com padrão nulo, e ele entra na chave do `remember` do estado.
- `GuestRightsTabTest` (tela): etiquetas `guest-tab-rights`, `guest-export`, `guest-export-warning`, `guest-export-continue`, `guest-rights-notice`, `guest-rights-error`; `toString` do estado sem dado.
- Verificação: grupo do `app` (`--tests '*Guest*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestRightsState.kt` novo, com o `GuestApprovals`, `GuestRightsTab.kt` novo, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestsScreen.kt`, `GuestFileTools.kt`, `GuestText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../guests/` (com o `FakeGuestSource`) e a casca em `app/src/test/.../app/`.

**Tamanho:** ~60 min; 10 arquivos de produção.

**Depende de:** Task 1 (`GuestRightsFacade.export`, `GuestDataExport`).

### Task 3: Anonimização e a verificação ao vivo

**Objetivo:** "Anonimizar o perfil" pede a confirmação dupla e a aprovação, anonimiza dentro da trava única, mostra o perfil anonimizado e a recusa por estadia ativa; uma verificação ao vivo prova a etapa contra o `zeny-front`.

**Critérios de aceite:**
- `GuestRightsStateTest.anonymizeNeedsBothConfirmations`: "Anonimizar o perfil" (só em `ACTIVE`) abre o primeiro passo com o texto fixo; "Continuar" abre o segundo; `onlyTheExactWordEnablesTheFinalButton` (`ANONIMIZAR`); cancelar ou fechar em qualquer passo não chama a porta e limpa a palavra digitada; os passos fecham se o perfil relido deixa de ser `ACTIVE`.
- `anonymizeReplacesTheVersionAndShowsTheAnonymizedProfile` (critério 3 da etapa, parte de tela): com o resultado, a versão guardada passa a ser a nova (pelo `ETag`; com `etag` vazio, o perfil é relido), o aviso "Perfil anonimizado." aparece, o aviso de situação do perfil passa a ser o de anonimizado, as ações de edição somem, a aba passa a oferecer só a exportação, e `onClosedAfterSave` é chamado ao fechar; `everythingShownIsClearedAsInAReload` (documento revelado, escolhas sensíveis, visualizador, lista de anexos relida, consentimentos relidos, seção de restrição atualizada).
- `activeStayShowsTheCatalogMessageAndChangesNothing` (critério 2 da etapa): `409 GUEST_HAS_ACTIVE_STAY` mostra "O hóspede tem uma estadia em andamento." e a versão guardada não muda.
- Aprovação: `approvalRequiredRunsTheApprovalAndRepeatsWithTheToken`, `cancelledApprovalDoesNotAnonymizeAndReleasesTheLock`, `pendingApprovalShowsTheMessage`.
- Trava única: `anonymizeIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAnonymizeIsInFlight`, `profileDoesNotDismissWhileAnonymizeIsInFlight` (inclusive com a aprovação aberta), `exportAndAnonymizeExcludeEachOther` (nos dois sentidos).
- `unknownResultRereadsTheProfile` (rede: aviso "Não foi possível confirmar a anonimização." e releitura antes de soltar a trava) e `conflictRereadsTheProfile` (`409 GUEST_ANONYMIZED` ou `GUEST_ALREADY_MERGED`).
- `GuestRightsTabTest` (tela): etiquetas `guest-anonymize`, `guest-anonymize-step1`, `guest-anonymize-continue`, `guest-anonymize-word`, `guest-anonymize-confirm`, `guest-anonymize-cancel`.
- `LiveGuestRightsCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde da `LiveGuestRestrictionCheck`; a aprovação usa `ZENY_LIVE_APPROVER_LOGIN`/`ZENY_LIVE_APPROVER_PIN`, como a `LiveStayActionsCheck`), três casos, com nada do hóspede na saída além dos ids:
  1. exporta um hóspede do seed para um diretório temporário do teste e confere que o arquivo existe, é JSON válido com `guestId` e `sections`, e que nenhum outro arquivo apareceu nesse diretório; apaga o arquivo no fim;
  2. anonimizar um hóspede com estadia ativa (um hospedado do seed) mostra a mensagem do catálogo e o perfil continua `ACTIVE` (a sessão da Recepção aprova antes, porque o servidor confere a aprovação primeiro);
  3. num hóspede criado para isso ("ENSAIO E03 <sufixo>"), a sessão da **Recepção** (`ZENY_LIVE_VIEWER_*`, sem `guests.data.anonymize`) anonimiza pela tela: a verificação **falha** se o servidor não pedir a aprovação (`APPROVAL_REQUIRED` não visto), aprova com o Gerente (`ZENY_LIVE_APPROVER_*`), e o perfil relido está `ANONYMIZED` e sem o nome; imprime o id do hóspede anonimizado, para a conferência da trilha.
- Trilha (critério 3 da etapa, "a ação aparece na trilha"): o orquestrador confere com `curl` como administrador, `GET /api/v1/audit-entries?entityType=guests.guest&entityId=<id impresso>`, que existe a entrada com a ação `guests.guest.anonymize`, e registra a linha no handoff.
- Verificação: grupo do `app` (`--tests '*Guest*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestRightsState.kt`, `GuestRightsTab.kt`, `GuestProfileState.kt`, `GuestText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; testes em `app/src/test/.../guests/` (com a verificação ao vivo).

**Tamanho:** ~55 min; 6 arquivos de produção.

**Depende de:** Task 1 (`GuestRightsFacade.anonymize`) e Task 2 (`GuestRightsState`, `GuestRightsTab`, `GuestApprovals`).

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade
fun interface ApprovableAction<T : Any> { suspend fun run(approvalToken: String?): ApiResponse<T> }
internal fun <T : Any> ApiExecutor.approvableWithoutKey(call: suspend (CallOptions) -> HttpResponseTyped<T>): ApprovableAction<T>
class LocalValidationException(message: String) : IllegalArgumentException(message)
data class GuestVersion(val guest: GuestResponse, val etag: String)
// app.guests.GuestProfileState: tryBeginWrite(), endWrite(), replaceVersion(v), rereadVersion(guestId, onDone)
// app.guests.GuestFileTools(open, save, io, ui); design.pdf.SaveLocationChooser.choose(suggestedName): Path?
// app.AppRoot: approveAction(approval: ApprovalCoordinator?, action) — a aprovação das outras áreas
```

Produzidas pela Task 1:

```kotlin
// core.facade
/** O pacote exportado, só em memória: os bytes do servidor; toString sem conteúdo. */
class GuestDataExport(val json: ByteArray, val hasAttachments: Boolean)
class GuestRightsFacade internal constructor(/* GuestsApi, ApiExecutor */) {
    fun export(guestId: String): ApprovableAction<GuestDataExport>
    fun anonymize(guestId: String): ApprovableAction<GuestVersion>
}
// ZenyCore: val guestRights: GuestRightsFacade
```

Produzidas pela Task 2:

```kotlin
// app.guests.GuestSource
fun exportGuestData(guestId: String): ApprovableAction<GuestDataExport>
// app.guests (em GuestRightsState.kt) — uma função por tipo de resultado, como o FolioWiring
class GuestApprovals(
    val export: suspend (ApprovableAction<GuestDataExport>) -> ApiResponse<GuestDataExport>?,
    val anonymize: suspend (ApprovableAction<GuestVersion>) -> ApiResponse<GuestVersion>?,
)
class GuestRightsState(/* profile, source, files, approvals, scope */)   // GuestProfileState.rights
enum class GuestTab { …, RIGHTS("Direitos do titular") }
// GuestFileTools(open, save, io, ui, saveExport: SaveLocationChooser = save)
// GuestProfileDialog(source, guestId, permissions, onClosedAfterSave, files, approvals: GuestApprovals? = null, onClose)
```

Produzida pela Task 3:

```kotlin
// app.guests.GuestSource
fun anonymizeGuest(guestId: String): ApprovableAction<GuestVersion>
```
