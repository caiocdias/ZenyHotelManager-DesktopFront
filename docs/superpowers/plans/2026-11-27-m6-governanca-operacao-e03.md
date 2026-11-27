# M6 E03 — Execução de checklists — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área Governança ganha a aba "Checklists": quem executa vê as execuções que lhe cabem, assume uma de rotina ou inicia uma avulsa de um modelo publicado, responde os itens (com foto quando o item pede) e conclui; a execução concluída fica para consulta, com a foto. O seed passa a criar e publicar um modelo de checklist (H1).

**Architecture:** uma `ChecklistsFacade` nova no `core` lê os modelos ativos e a versão publicada, lista as execuções, lê uma execução com `ETag`, inicia (avulsa ou de rotina), troca as respostas com `If-Match`, conclui, envia a foto (`POST /api/v1/files`, finalidade `checklists.photo`, com `clientFileId`) e baixa a foto (molde do `GuestAttachmentsFacade`). No `app`, o formulário de respostas é um componente próprio (`ChecklistAnswersState` + `ChecklistAnswersForm`), que recebe a versão do modelo e as respostas lidas e devolve as respostas — a E10 o reaproveita na tarefa e na inspeção. A aba usa o ciclo de vida da E01/E02 (`remember` com a chave da porta, do `sessionId` e das permissões; `close` no `DisposableEffect`). O `demo-seed` ganha um seeder do modelo "Vistoria da UH", criado e publicado pela API se ainda não existir. Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`ChecklistsApi`, `FilesApi`), `OpenFileChooser` do `design`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E03 — Execução de checklists" (com "Contexto confirmado", "Restrições e invariantes" e H1); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0009, 0013 e 0014. Contrato: `api/openapi.yaml` (`listChecklistTemplates`, `getChecklistTemplateVersion`, `listChecklistExecutions`, `startChecklistExecution`, `getChecklistExecution`, `startScheduledChecklistExecution`, `replaceChecklistAnswers`, `completeChecklistExecution`, `createChecklistTemplate`, `publishChecklistTemplate`, `uploadFile`, `getFileDownloadUrl`). Base: os planos da E01 e da E02 (área Governança) e a M5 E07 (anexos: envio com `clientFileId`, seletor nativo, visualização em memória).

**Riscos:** autenticação ou autorização (`checklists.executions.read`/`.execute` com escopo `OWN` ou `ALL`; só o executor responde e conclui; `checklists.templates.read` para escolher o modelo); dado pessoal ou segredo (a observação do item — o contrato avisa "Não escreva dado de hóspede", porque a manutenção vê a ordem; as fotos; a URL assinada do download com o `token`); concorrência (as respostas com `If-Match`/`412`; a rotina que outro candidato assume primeiro); migração ou escrita destrutiva de dados (o `PUT` das respostas substitui a lista inteira, e uma foto que sai é desvinculada); parsing de entrada externa não confiável (números e quantidades digitados; o arquivo da foto escolhido no disco; o conteúdo da versão do modelo vindo do servidor, com condições entre itens).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/checklist-templates` (`context`, `active`, cursor): em ordem de nome, sem conteúdo; `ChecklistTemplateSummaryResponse` com `id`, `name`, `context`, `active`, `publishedVersion` (anulável). Exige `checklists.templates.read`.
- `GET …/checklist-templates/{id}/versions/{number}`: `ChecklistVersionResponse` (`sections[].items[]`: `key`, `label`, `type` — `CHECK | QUANTITY | NUMBER | TEXT | SINGLE_CHOICE | MULTI_CHOICE | PHOTO` —, `required`, `options[]` nas escolhas, `unit` em `QUANTITY`/`NUMBER`, `visibleWhen` anulável: o item só aparece se o item `itemKey`, anterior, tiver a resposta `answer` — num `CHECK`, `OK`/`NOT_OK`/`NOT_APPLICABLE`; numa escolha, o valor de uma das opções, e na múltipla basta estar marcada). `404 CHECKLIST_VERSION_NOT_FOUND`.
- `GET /api/v1/checklist-executions` (`status` `PENDING | IN_PROGRESS | COMPLETED`, `context`, `routineId`, `businessDate`, `subjectType`, `subjectId`, cursor): da mais nova à mais antiga, sem respostas; com `OWN`, só as de que o usuário é executor ou candidato. `ChecklistExecutionSummaryResponse`: `id`, `templateId`, `versionNumber` (anulável na pendente de rotina), `context`, `status`, `executorId`, `candidateIds`, `routineId`, `businessDate`, `subject`, `version`.
- `POST /api/v1/checklist-executions` (`templateId` **ou** `context`+`attributes`; nunca os dois): inicia com a última versão publicada; o executor é o usuário. `400 CHECKLIST_EXECUTION_INVALID`, `422 CHECKLIST_NO_APPLICABLE_TEMPLATE`, `CHECKLIST_TEMPLATE_INACTIVE`, `CHECKLIST_TEMPLATE_NOT_PUBLISHED`. Responde `201 ChecklistExecutionResponse` (`execution`, `answers`, `checklistVersion`). Não declara `Idempotency-Key`.
- `POST …/{id}/start` (rotina): o primeiro candidato assume; `409 CHECKLIST_EXECUTION_ALREADY_STARTED`; `403 RESOURCE_OUT_OF_SCOPE` com `OWN` sem ser candidato.
- `GET …/{id}`: com as respostas e a versão usada, e o `ETag`; `404 CHECKLIST_EXECUTION_NOT_FOUND`.
- `PUT …/{id}/answers` (`answers[]`: `itemKey` obrigatório; `check`, `quantity`, `number`, `text` até 2000, `choice` até 40, `choices[]`, `photoFileId`, `note` até 500, todos anuláveis e sem padrão): a lista **substitui** as respostas gravadas; fotos novas são vinculadas e as que saem, desvinculadas. `If-Match` (ausente `428`, diferente `412`); `403 CHECKLIST_EXECUTOR_REQUIRED`; `409 CHECKLIST_EXECUTION_NOT_STARTED`, `CHECKLIST_EXECUTION_ALREADY_COMPLETED`; `400` com o campo em `errors[]` (`CHECKLIST_ANSWER_UNKNOWN_ITEM`, `_DUPLICATED`, `_INVALID`); `422 CHECKLIST_PHOTO_NOT_FOUND`, `CHECKLIST_PHOTO_INVALID`.
- `POST …/{id}/complete` (sem corpo, sem `If-Match`): confere os obrigatórios **visíveis** (o oculto não é exigido e a resposta dele sai); `422 CHECKLIST_REQUIRED_ITEMS_MISSING` com as chaves em `missingItems`; conclui uma vez; de novo: `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED`.
- Foto: `POST /api/v1/files` com a finalidade `checklists.photo` — JPEG ou PNG até 10 MB, reencodada no servidor (sem EXIF/GPS, lado até 2048 px); envia quem tem `checklists.executions.execute`, baixa quem tem `.read` (com `OWN`, só quem enviou). Na resposta, a foto de outra finalidade, de outro usuário ou de outro registro: `422 CHECKLIST_PHOTO_INVALID`.
- Execuções das tarefas de governança (desde o pin `8c563cda0575`): a tarefa e a inspeção abrem execuções próprias (`checklistExecutionId`), normais na lista, `IN_PROGRESS` com o executor da tarefa. Concluí-las por aqui **não deixa a tarefa para trás**: a conclusão da tarefa com o checklist "já concluído por fora" conclui a tarefa e ignora as `answers` (descrição de `POST /api/v1/housekeeping-tasks/{id}/complete`).
- Modelos (`ChecklistsPermissions` do servidor): `templates.read`/`.manage` e `reports.read` — Gerente e Governanta (`ALL`); `executions.read`/`.execute` — Gerente e Governanta (`ALL`), Camareira, Manutenção e Garçom (`OWN`).
- Catálogo: os códigos `CHECKLIST_*` citados — o desenvolvedor confere no `ErrorCatalog` e acrescenta o que faltar, com mensagem pt-BR (nada de `code` cru na tela).
- `core`: `GuestAttachmentsFacade` é o molde do envio com `clientFileId` (`AttachmentIntent`), da extensão aceita por finalidade e do download pela URL assinada sem segui-la (`tokenFor`, corpo limitado, sem a URL na falha). `app`: `GuestAttachmentsState`/`GuestAttachmentViewer` (M5 E07) mostram imagem em memória, sem arquivo temporário (ADR 0009). `design`: `OpenFileChooser`.
- `demo-seed`: os seeders seguem o par `<X>Gateway` (porta) + `Sdk<X>Gateway` (adaptador) + `<X>Seeder`, idempotentes por nome; o Gerente semeado tem `checklists.templates.manage`.

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail`; `errors[]` do `400` vai ao item de mesmo `itemKey` (design §6.2).
- Enums do contrato (`type`, `status`, `context`, `check`) são fechados (sem `x-extensible-enum`): valor fora do contrato vira `ApiError.IncompatibleResponse` na leitura e cai no erro com "Tentar de novo"; `when` exaustivos, sem ramo "Outro".
- Respostas: só o campo do tipo do item vai preenchido; os outros anuláveis sem padrão vão `Option.Undefined` (ADR 0014, item 2); `itemKey` sempre. Resposta de item oculto pela condição não é enviada. Texto aparado; em branco é "sem resposta".
- Observação do item: o campo "Observação" mostra sempre o aviso "Não escreva dado de hóspede (nome, documento, contato): a manutenção vê a ordem." e respeita 500 caracteres.
- Validação local antes de "Concluir": obrigatório **visível** sem resposta mostra "Responda este item." no item, sem ir à rede; número e quantidade aceitam vírgula ou ponto, recusam texto no item; escolha só entre as opções da versão. O servidor continua decidindo (`422 CHECKLIST_REQUIRED_ITEMS_MISSING` marca os itens de `missingItems`).
- `ETag`/`If-Match` nas respostas: o `ETag` da leitura mais recente da execução; `412` mostra "O checklist foi alterado em outra sessão. As respostas foram recarregadas; confira e salve de novo.", relê e mantém o que o usuário digitou só nos itens que ele mudou desde a leitura (os demais vêm do servidor); `428` segue o mesmo caminho.
- Conclusão idempotente para o usuário: "Concluir" grava as respostas (se houver mudança) e conclui; `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED` na conclusão é tratado como sucesso (relê e mostra a concluída); resultado desconhecido (rede) relê a execução: concluída → sucesso; senão, "Não foi possível confirmar a conclusão." e "Concluir" de novo (que, se o servidor já concluiu, recebe o `409` e mostra a concluída). Nunca duas conclusões.
- Início avulso sem `Idempotency-Key`: com resultado desconhecido, a tela não repete sozinha, avisa "Não foi possível confirmar o início. Confira a lista antes de iniciar de novo." e refaz a lista. Assumir a rotina: `409 CHECKLIST_EXECUTION_ALREADY_STARTED` mostra "Outra pessoa já assumiu esta execução." e refaz a lista.
- Foto: o app envia o arquivo escolhido pelo seletor nativo (JPEG ou PNG, até 10 MB, recusado no item antes da rede se for outro tipo ou maior), uma `clientFileId` por escolha (repetir o envio da mesma escolha não duplica), e **não guarda cópia** nem cria arquivo temporário (ADR 0009); a remoção de metadados é do servidor. A foto da execução aparece por download em memória, sem a URL nem o `token` em log, `toString` ou mensagem.
- Permissões efetivas pelo construtor (ADR 0013): a aba "Checklists" existe com `checklists.executions.read`; iniciar, assumir, responder e concluir só com `checklists.executions.execute`; a escolha do modelo para a avulsa só com `checklists.templates.read` (sem ela, "Nova execução" não aparece). Responder e concluir só na execução `IN_PROGRESS` de que o usuário da sessão (`SessionUser.id`) é o executor; as outras abrem só para leitura. O `403` mostra a mensagem do catálogo. Nenhuma tela lê o `me`.
- Execuções de tarefa: aparecem como as outras; concluir por aqui é permitido (a tarefa não fica para trás). Decisão do orquestrador, a registrar em "Decisões para o usuário".
- Autor e executor na tela: o `AuthorNames` da área (E01), nunca o UUID.
- LGPD: observação, texto livre e fotos nunca vão a log nem a `toString`; o `toString` dos tipos gerados (`ChecklistAnswerResponse`, `ChecklistExecutionResponse`) não é interpolado em mensagem nem exceção.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Checklists"; filtros "Pendentes", "Em andamento", "Concluídas"; ações "Nova execução", "Assumir", "Abrir", "Salvar", "Concluir", "Tentar de novo"; diálogo "Nova execução" com "Modelo"; na marcação, "OK", "Não OK" e "Não se aplica"; "Escolher foto", "Trocar foto", "Tirar foto"; "Observação"; situação "Pendente", "Em andamento", "Concluída"; vazio "Nenhuma execução."; executor "Executor: <nome>".
- Verificação rápida (CLAUDE.md, mais o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `RoomMapAtaqueSupport.kt`) só o testador altera; parâmetros novos de `HousekeepingTabs` e do `HousekeepingArea` entram no fim, com padrão; o desenvolvedor para (DONE_WITH_CONCERNS) se a compilação exigir mexer num arquivo do testador.

## Review Focus

1. **Condição entre itens que muda depois de respondida** (o item `B` só aparece com `A = NOT_OK`; o usuário responde `B` e depois troca `A` para `OK`): `B` some, a resposta dele não é enviada nem exigida, e volta vazia se `A` voltar a `NOT_OK`. Teste na Task 2 (`hiddenItemAnswerIsDroppedAndNotRequired`).
2. **Número digitado de formas diferentes** ("4,5", "4.5", " 3 ", "1e3", "-2", texto, vazio num obrigatório): vírgula e ponto aceitos; texto e notação científica recusados no item; vazio num obrigatório recusa só na conclusão. Teste na Task 2 (`numbersAreParsedOrRefusedInTheItem`).
3. **Foto inválida ou que falha no envio** (um PDF renomeado, 12 MB, a rede cai no meio): tipo e tamanho recusados no item antes da rede; a falha de rede deixa o item sem foto com "Tentar de novo" e repete com a mesma `clientFileId`. Teste na Task 2 (`photoIsCheckedLocallyAndRetriedWithTheSameClientFileId`).
4. **Conclusão repetida ou com resultado desconhecido** (clique duplo, rede cai depois de o servidor concluir): uma só conclusão no servidor; a tela termina na concluída. Teste na Task 3 (`completingTwiceEndsInOneCompletion`) e na verificação ao vivo.
5. **Rotina que outro candidato assume primeiro** (duas sessões em "Assumir"): a segunda vê "Outra pessoa já assumiu esta execução." e a lista se refaz. Teste na Task 3 (`routineTakenByAnotherShowsTheMessage`).

## Revisão de arquitetura

(pendente)

---

### Task 1: Checklists no `core` e o modelo do seed

**Objetivo:** o `core` lê modelos, versões e execuções, inicia, assume, troca as respostas com `If-Match`, conclui e envia e baixa a foto; o `demo-seed` cria e publica o modelo "Vistoria da UH".

**Critérios de aceite:**
- `ChecklistsFacadeTest.templatesPageSendsTheFilters` (`active = true` e `context` quando dado; `Page<ChecklistTemplateSummaryResponse>`, cursor em branco como fim) e `templateVersionReadsTheNumber` (`404 CHECKLIST_VERSION_NOT_FOUND` tipado).
- `executionsPageSendsTheFilters` (`status`, `context`, `businessDate` quando dados).
- `executionVersionReturnsTheEtag`: `execution(id)` devolve `ChecklistExecutionVersion(execution, etag)`; sem `ETag`, `IncompatibleResponse`; `404 CHECKLIST_EXECUTION_NOT_FOUND` tipado.
- `startSendsOnlyTheTemplate` (`templateId` e os outros campos `Undefined`; sem `Idempotency-Key`; erros `422 CHECKLIST_TEMPLATE_*` tipados) e `startScheduledAssumes` (`409 CHECKLIST_EXECUTION_ALREADY_STARTED` tipado). Os dois devolvem `ChecklistExecutionVersion`.
- `replaceAnswersSendsIfMatchAndOnlyTheTypedField`: o corpo leva, por resposta, `itemKey` e só o campo do tipo do item (`ChecklistAnswer` do `core`), o resto `Undefined`; `If-Match` do `ETag` de `current`; `current.etag` em branco lança antes da rede; `412`/`428` e `400` com `errors[]` tipados; devolve a versão nova com o `ETag`.
- `completeSendsNoBody`: devolve `ChecklistExecutionResponse`; `422 CHECKLIST_REQUIRED_ITEMS_MISSING` chega com as chaves de `missingItems` acessíveis (`ApiError` com o corpo do problema, como o `ProblemMapper` já expõe extensões — o desenvolvedor confere e, se faltar, acrescenta a leitura de `missingItems` no `ProblemMapper`, com teste); `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED` tipado.
- `uploadPhotoUsesTheClientFileId`: `uploadPhoto(input, intent)` manda a finalidade `checklists.photo`, a extensão aceita (`jpg`, `jpeg`, `png`) e o `clientFileId` da intenção; extensão ou tamanho (> 10 MB) fora lançam `LocalValidationException` antes da rede; devolve o `fileId`. `downloadPhoto(fileId)` segue o `GuestAttachmentsFacade.download` (sem seguir a URL, `token` fora de mensagem e causa, corpo limitado a 10 MB).
- `toStringHidesAnswerContent`: `ChecklistAnswer`, `ChecklistExecutionVersion` e `PhotoUpload` sem texto, observação nem bytes.
- `demo-seed`: `ChecklistSeederTest` — `ChecklistGateway` (porta) + `SdkChecklistGateway` + `ChecklistSeeder`: se não houver modelo ativo com o nome "Vistoria da UH", cria (contexto `INSPECTION`, seção "Quarto" com `bed` "Cama arrumada" `CHECK` obrigatório, `minibar` "Itens do frigobar" `QUANTITY` com unidade "un", `damage_note` "Descreva o dano" `TEXT` visível só com `bed = NOT_OK`, `photo` "Foto do quarto" `PHOTO` obrigatória) e publica; existindo, não faz nada (idempotente); entra no `SeedReport`. O seeder roda com a sessão do Gerente semeado.
- Verificação: grupo do `core` (`--tests '*Checklist*'`), do `app` (`--tests '*Room*'`) e do `demo-seed` (`--tests '*Checklist*' --tests '*Seed*'`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/ChecklistsFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`, `core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt` (códigos que faltarem) e, se preciso, `core/.../error/ProblemMapper.kt`; `demo-seed/src/main/kotlin/com/zeny/desktop/seed/checklist/` (`ChecklistGateway.kt`, `SdkChecklistGateway.kt`, `ChecklistSeeder.kt`, novos) e o ponto de entrada do seed que chama os seeders; testes em `core/src/test/.../facade/` e `demo-seed/src/test/...`.

**Tamanho:** ~60 min; 7 a 8 arquivos de produção. Está no teto: se estourar, o seeder passa à Task 3 e o desenvolvedor reporta DONE_WITH_CONCERNS.

**Depende de:** nenhuma.

### Task 2: O formulário de respostas

**Objetivo:** um componente próprio, sem depender da aba, mostra uma versão de modelo com as respostas, aplica as condições entre itens, valida localmente, envia a foto e devolve as respostas — pronto para a execução avulsa (Task 3) e para a tarefa e a inspeção (E10).

**Critérios de aceite:**
- `ChecklistAnswersStateTest` (`ChecklistAnswersState(version, answers, photos: PhotoPort, scope)`, sem a porta da área):
  - `everyItemTypeIsEditable` (marcação "OK"/"Não OK"/"Não se aplica"; quantidade e número com unidade; texto; escolha única e múltipla só entre as opções; foto);
  - `hiddenItemAnswerIsDroppedAndNotRequired` (Review Focus 1);
  - `numbersAreParsedOrRefusedInTheItem` (Review Focus 2);
  - `requiredVisibleItemsAreCheckedBeforeCompleting` (`validate()` marca "Responda este item." e devolve `false`, sem rede);
  - `serverMissingItemsAndFieldErrorsGoToTheirItems` (`missingItems` e `errors[]` por `itemKey`; chave desconhecida vai para o aviso do formulário);
  - `photoIsCheckedLocallyAndRetriedWithTheSameClientFileId` (Review Focus 3); "Tirar foto" limpa a resposta;
  - `noteShowsTheGuestDataWarningAndLimit`;
  - `answersReturnsOnlyVisibleAnsweredItems` (`answers(): List<ChecklistAnswer>`) e `changedKeys()` (os itens mudados desde a última carga, para o `412`);
  - `toString` sem conteúdo.
- `ChecklistAnswersFormTest` (tela, só leitura e edição): etiquetas `checklist-item-<key>`, `checklist-check-<key>-<OK|NOT_OK|NOT_APPLICABLE>`, `checklist-number-<key>`, `checklist-text-<key>`, `checklist-choice-<key>-<valor>`, `checklist-photo-<key>`, `checklist-photo-remove-<key>`, `checklist-note-<key>`, `error-<key>`, `checklist-form-message`; modo só leitura (`readOnly = true`) sem campos editáveis, com a foto pela porta de download.
- A foto passa por uma porta pequena (`PhotoPort`: `upload(PhotoChoice, clientFileId)`, `download(fileId)`), para a E10 ligar a sua.
- Verificação: grupo do `app` (`--tests '*ChecklistAnswers*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/checklists/` (`ChecklistAnswersState.kt`, `ChecklistAnswersForm.kt`, `ChecklistText.kt`, `PhotoPort.kt`, novos); testes em `app/src/test/.../checklists/`.

**Tamanho:** ~60 min; 4 arquivos de produção.

**Depende de:** Task 1 (`ChecklistAnswer`, `PhotoUpload`, os tipos de leitura).

### Task 3: A aba "Checklists" e a verificação ao vivo

**Objetivo:** a área Governança ganha a aba "Checklists", com a lista filtrada, a nova execução avulsa, assumir a de rotina, abrir, salvar e concluir com o formulário da Task 2, e a concluída para consulta; uma verificação ao vivo prova os três critérios contra o `zeny-front`.

**Critérios de aceite:**
- `RoomsSource` ou uma porta própria `ChecklistsSource` (decisão do desenvolvedor, no padrão da área; no `ServerConnection` sobre `core.checklists`; fake estendido).
- `ChecklistListStateTest`: a aba existe com `checklists.executions.read`; filtros "Pendentes" (inclui as de rotina que o usuário pode assumir), "Em andamento", "Concluídas"; cada linha mostra o modelo (nome lido pelos modelos ativos; sem ele, "Checklist"), a situação, o executor pelo `AuthorNames` e a data; lê ao abrir a aba e no "Atualizar"; erro com "Tentar de novo"; `newExecutionNeedsTemplatesRead`.
- `ChecklistExecutionStateTest`:
  - `startAvulsoFromAPublishedTemplate` (a lista de modelos ativos com versão publicada; o início abre a execução; critério 1 da etapa até a conclusão);
  - `unknownStartResultWarnsAndRefreshes`; `routineTakenByAnotherShowsTheMessage` (Review Focus 5);
  - `onlyTheExecutorAnswersAndCompletes` (outra execução abre só para leitura);
  - `saveSendsTheReadEtag`, `preconditionFailedRereadsAndKeepsTheChangedItems`;
  - `completingTwiceEndsInOneCompletion` (Review Focus 4 e critério 2 da etapa: duas conclusões seguidas, ou o resultado desconhecido seguido de nova tentativa, terminam numa conclusão só; o `409 ALREADY_COMPLETED` vira a concluída);
  - `missingRequiredShowsTheItemError` (critério 3 da etapa: local e do servidor);
  - `completedShowsAnswersAndPhoto` (a concluída abre só para leitura, com a foto pelo download).
- Telas (`ChecklistsScreenTest`): `housekeeping-tab-checklists`, `checklists-filter-<PENDING|IN_PROGRESS|COMPLETED>`, `checklist-row-<índice>`, `checklist-new`, `checklist-template-<índice>`, `checklist-start`, `checklist-assume-<índice>`, `checklist-open-<índice>`, `checklist-save`, `checklist-complete`, `checklists-empty`, `checklists-refresh`, `checklist-execution-message`.
- Ciclo de vida: os estados nascem no `HousekeepingArea` com `remember(source, sessionId, permissions)` e fecham no `DisposableEffect`; a aba entra em `HousekeepingTabs` com o parâmetro novo no fim e com padrão.
- `LiveChecklistCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, no molde da `LiveOutOfOrderCheck`; com `ZENY_LIVE_HOUSEKEEPER_*`; credenciais nunca impressas; só ids e contagens na saída; com o opt-in, a falta do modelo "Vistoria da UH" publicado **falha** com a mensagem "rode o seed", nunca pula):
  1. a Governanta inicia uma avulsa do modelo do seed pelo state holder real, responde todos os itens visíveis com uma foto PNG pequena gerada no teste (em memória) e conclui: a execução lida de novo está `COMPLETED`, com a foto (o `photoFileId` baixa) (critério 1);
  2. concluir duas vezes (a segunda chamada direto na fachada, simulando o reenvio) termina numa só conclusão: a segunda recebe `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED`, e a lista de concluídas tem a execução uma vez (critério 2);
  3. concluir sem a foto obrigatória mostra o erro no item, local; forçando a conclusão pela fachada, o `422 CHECKLIST_REQUIRED_ITEMS_MISSING` traz a chave `photo` (critério 3).
  O orquestrador roda: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_HOUSEKEEPING=1 timeout 540 ./gradlew :app:test --tests '*LiveChecklistCheck' --rerun)`, com o XML do JUnit (3 testes, 0 pulados) copiado para o workspace logo depois. Antes, ele roda o seed contra o `zeny-front` para criar o modelo.
- Verificação: grupo do `app` (`--tests '*Checklist*' --tests '*Room*' --tests '*Shell*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/checklists/` (`ChecklistListState.kt`, `ChecklistExecutionState.kt`, `ChecklistsScreen.kt`, `ChecklistsSource.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/rooms/RoomDiscrepanciesScreen.kt` (a aba); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../checklists/` (com a verificação ao vivo).

**Tamanho:** ~60 min; 7 arquivos de produção. Está no teto: se estourar, a verificação ao vivo passa ao testador de etapa e o desenvolvedor reporta DONE_WITH_CONCERNS.

**Depende de:** Task 1 (a fachada) e Task 2 (`ChecklistAnswersState`, `ChecklistAnswersForm`, `PhotoPort`).

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade
class GuestAttachmentsFacade { suspend fun upload(...); suspend fun download(fileId: String): AttachmentContent }   // molde
data class AttachmentIntent(val clientFileId: String)   // ou o equivalente do M5 E07
class LocalValidationException(message: String) : IllegalArgumentException(message)
// app.rooms (E01/E02)
class AuthorNames { suspend fun authorOf(userId: String?): String }
fun HousekeepingTabs(map, source, sessionId, permissions, authors, blocks = null, form = null)
// app.shell
data class SessionUser(val id: String, val name: String)
```

Produzidas pela Task 1:

```kotlin
// core.facade
data class ChecklistAnswer(val itemKey: String, val check: ChecklistCheck? = null, val quantity: BigDecimal? = null, val number: BigDecimal? = null,
    val text: String? = null, val choice: String? = null, val choices: List<String>? = null, val photoFileId: String? = null, val note: String? = null)
enum class ChecklistCheck { OK, NOT_OK, NOT_APPLICABLE }
data class ChecklistExecutionVersion(val detail: ChecklistExecutionResponse, val etag: String)
data class PhotoUpload(val bytes: ByteArray, val extension: String)
class ChecklistsFacade {
    suspend fun templates(cursor: String?, limit: Int = 50): Page<ChecklistTemplateSummaryResponse>   // só ativas
    suspend fun templateVersion(templateId: String, number: Int): ChecklistVersionResponse
    suspend fun executions(filter: ChecklistExecutionFilter, cursor: String?, limit: Int = 50): Page<ChecklistExecutionSummaryResponse>
    suspend fun execution(id: String): ChecklistExecutionVersion
    suspend fun start(templateId: String): ChecklistExecutionVersion
    suspend fun startScheduled(id: String): ChecklistExecutionVersion
    suspend fun replaceAnswers(current: ChecklistExecutionVersion, answers: List<ChecklistAnswer>): ChecklistExecutionVersion
    suspend fun complete(id: String): ChecklistExecutionResponse
    suspend fun uploadPhoto(input: PhotoUpload, clientFileId: String): String   // fileId
    suspend fun downloadPhoto(fileId: String): ByteArray
}
// ZenyCore: val checklists: ChecklistsFacade
// demo-seed: ChecklistGateway, SdkChecklistGateway, ChecklistSeeder ("Vistoria da UH")
```

Produzidas pela Task 2:

```kotlin
// app.checklists
interface PhotoPort { suspend fun upload(choice: PhotoChoice, clientFileId: String): String; suspend fun download(fileId: String): ByteArray }
class ChecklistAnswersState(version: ChecklistVersionResponse, answers: List<ChecklistAnswerResponse>, photos: PhotoPort, scope: CoroutineScope) {
    fun validate(): Boolean; fun answers(): List<ChecklistAnswer>; fun changedKeys(): Set<String>
    fun reload(version: ChecklistVersionResponse, answers: List<ChecklistAnswerResponse>, keep: Set<String> = emptySet())
    fun showServerErrors(problem: ApiError.Problem); fun close()
}
@Composable fun ChecklistAnswersForm(state: ChecklistAnswersState, readOnly: Boolean = false)
```

Produzidas pela Task 3:

```kotlin
// app.checklists
class ChecklistListState; class ChecklistExecutionState   // construtores no padrão da área (porta, escopo, permissões, AuthorNames, SessionUser)
```
