# M6 E03 — Execução de checklists — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** uma área nova, "Checklists", mostra a quem executa checklists as execuções que lhe cabem; ele assume uma de rotina ou inicia uma avulsa de um modelo publicado, responde os itens (com foto quando o item pede) e conclui; a concluída fica para consulta, com a foto. O seed passa a criar e publicar um modelo de checklist (H1).

**Architecture:** uma `ChecklistsFacade` nova no `core` lista os modelos ativos e as execuções, lê uma execução com `ETag`, inicia (avulsa ou de rotina), troca as respostas com `If-Match` (traduzindo os erros por posição para o `itemKey`), conclui (com o `422` de obrigatórios como tipo do `core`), envia a foto (`POST /api/v1/files`, finalidade `checklists.photo`) e a baixa. O download pela URL assinada, hoje privado no `GuestAttachmentsFacade`, vira um auxiliar interno compartilhado do `core`; a leitura segura do arquivo escolhido e a decodificação com teto, hoje privadas nos anexos de hóspede, viram auxiliares compartilhados do `app` — sem mudar o comportamento dos anexos. No `app`, o formulário de respostas é um componente próprio (`ChecklistAnswersState` + `ChecklistAnswersForm`, com uma `PhotoPort`), que a E10 reaproveita na tarefa e na inspeção. A área "Checklists" aparece com `checklists.executions.read` e segue o ciclo de vida das áreas (ADR 0013). O `demo-seed` ganha um seeder do modelo "Vistoria da UH", com a sessão do administrador, como os outros. Nenhuma dependência nova, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`ChecklistsApi`, `FilesApi`), `OpenFileChooser` do `design`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E03 — Execução de checklists" (com "Contexto confirmado", "Restrições e invariantes" e H1); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §6.2 e §7.2; ADRs 0008, 0009, 0013, 0014 e 0015. Contrato: `api/openapi.yaml` (`listChecklistTemplates`, `listChecklistExecutions`, `startChecklistExecution`, `getChecklistExecution`, `startScheduledChecklistExecution`, `replaceChecklistAnswers`, `completeChecklistExecution`, `createChecklistTemplate`, `publishChecklistTemplate`, `uploadFile`, `getFileDownloadUrl`). Base: os planos da E01 e da E02 e a M5 E07 (anexos).

**Riscos:** autenticação ou autorização (`checklists.executions.read`/`.execute` com escopo `OWN` ou `ALL`; só o executor responde e conclui; `checklists.templates.read` para escolher o modelo); dado pessoal ou segredo (a observação do item — o contrato avisa "Não escreva dado de hóspede", porque a manutenção vê a ordem; as fotos; o `token` da URL assinada do download; os nomes dos executores); concorrência (as respostas com `If-Match`/`412`; a rotina que outro candidato assume primeiro; a foto ainda subindo quando se salva); migração ou escrita destrutiva de dados (o `PUT` das respostas substitui a lista inteira, e uma foto que sai é desvinculada; o modelo publicado no ambiente não se apaga); parsing de entrada externa não confiável (números e quantidades digitados; o arquivo da foto escolhido no disco; o conteúdo da versão do modelo vindo do servidor, com condições entre itens).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- `GET /api/v1/checklist-templates` (`context`, `active`, cursor): em ordem de nome; `ChecklistTemplateSummaryResponse` com `id`, `name`, `context`, `active`, `publishedVersion` (anulável), `version`. Exige `checklists.templates.read`.
- `GET /api/v1/checklist-executions` (`status` `PENDING | IN_PROGRESS | COMPLETED`, `context`, `businessDate`, cursor): da mais nova à mais antiga, sem respostas; com `OWN`, só as de que o usuário é executor ou candidato. `ChecklistExecutionSummaryResponse`: `id`, `templateId`, `versionNumber`, `context`, `status`, `executorId` (nulo na pendente de rotina), `candidateIds`, `routineId`, `businessDate`, `subject`, `version`.
- `POST /api/v1/checklist-executions` (`templateId` **ou** `context`+`attributes`): inicia com a última versão publicada; o executor é o usuário. `400 CHECKLIST_EXECUTION_INVALID`, `422 CHECKLIST_NO_APPLICABLE_TEMPLATE`, `CHECKLIST_TEMPLATE_INACTIVE`, `CHECKLIST_TEMPLATE_NOT_PUBLISHED`. `201 ChecklistExecutionResponse` (`execution`, `answers`, `checklistVersion` com as seções e os itens). Não declara `Idempotency-Key`.
- Itens da versão: `key`, `label`, `type` (`CHECK | QUANTITY | NUMBER | TEXT | SINGLE_CHOICE | MULTI_CHOICE | PHOTO`), `required`, `options[]`, `unit`, `visibleWhen` (o item só aparece se o item `itemKey`, anterior, tiver a resposta `answer`; **transitiva**: um item cuja condição cita um item oculto também fica oculto — `ChecklistAnswers.kt:122-134` do servidor).
- Limites das respostas no servidor (`ChecklistAnswers.kt:80-83`): quantidade de 0 a 999999, com até 3 casas; número com até 4 casas (pode ser negativo); texto até 2000; escolha até 40; observação até 500.
- `POST …/{id}/start` (rotina): o primeiro candidato assume; `409 CHECKLIST_EXECUTION_ALREADY_STARTED`; `403 RESOURCE_OUT_OF_SCOPE`.
- `GET …/{id}`: com as respostas, a versão usada e o `ETag` (todas as respostas de execução trazem `ETag`, `ChecklistExecutionsController.kt:104-174`); `404 CHECKLIST_EXECUTION_NOT_FOUND`.
- `PUT …/{id}/answers`: a lista **substitui** as respostas; fotos novas vinculadas, as que saem desvinculadas. `If-Match` (`428`/`412`); `403 CHECKLIST_EXECUTOR_REQUIRED`; `409 CHECKLIST_EXECUTION_NOT_STARTED`/`_ALREADY_COMPLETED`; `400` com `errors[]` cujo `field` é **posicional** (`answers[2].quantity`, `ChecklistAnswers.kt:89` e `:99`), não o `itemKey`; `422 CHECKLIST_PHOTO_NOT_FOUND`/`_INVALID`. A resposta com `photoMissing = true` (foto do offline que não chegou) não tem como ser reenviada pelo desktop: um `PUT` a apaga.
- `POST …/{id}/complete`: confere os obrigatórios visíveis; `422 CHECKLIST_REQUIRED_ITEMS_MISSING` com as chaves na extensão `missingItems`; de novo, `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED`. `ApiError.Problem.extensions` é `internal` ao `core` (ADR 0008); o padrão é a fachada traduzir pelo `code` num tipo próprio (`CheckOutFacade.kt:95-118`).
- Foto: finalidade `checklists.photo`, JPEG ou PNG até 10 MB, **reencodada** no servidor (o PNG regravado pode passar dos 10 MB; o download dos anexos usa teto de 20 MB, `GuestAttachmentsFacade.kt:17-18`). Envia quem tem `.execute`; baixa quem tem `.read` (com `OWN`, só quem enviou).
- Execuções das tarefas de governança: a tarefa e a inspeção abrem execuções próprias; concluí-las por aqui não deixa a tarefa para trás (a tarefa e a inspeção concluem com o checklist "já concluído por fora" e ignoram as `answers` — `POST /api/v1/housekeeping-tasks/{id}/complete` e `HousekeepingInspections.kt:268-270`, `completeExecutionIfOpen`).
- Modelos (`ChecklistsPermissions` do servidor): `templates.read`/`.manage` e `reports.read` — Gerente e Governanta (`ALL`); `executions.read`/`.execute` — Gerente e Governanta (`ALL`); Camareira, Manutenção e Garçom (`OWN`). A área Governança só aparece com `rooms.status.read` (Gerente, Recepção, Governanta).
- `CreateChecklistTemplateRequest.applicability` está na lista do ADR 0014 (vai explícito). `publishChecklistTemplate` exige `If-Match` (`openapi.yaml:2562-2579`). Um modelo `INSPECTION` sem aplicabilidade vira o modelo geral de toda inspeção de tarefa (`TemplateResolution.kt:39-43`, `HousekeepingInspections.kt:386-392`), o que mudaria a E10 e o roteiro.
- `core`: `GuestAttachmentsFacade` tem, privados, `tokenFor`, `withoutUrlInFailure` e `DownloadFailure` (o download pela URL assinada sem segui-la). `app`: `GuestAttachmentsState.kt:429-466` tem, privados, `read`/`readBounded` (só arquivo regular, `NOFOLLOW_LINKS`, tamanho antes de ler, leitura com teto); `GuestAttachmentViewer.decodeImage` é `internal` em `app.guests`; o seletor nativo chega pelas ferramentas de arquivo do `AppRoot` (`guestFileTools`, `GuestFileTools.kt`).
- O catálogo traz `CHECKLIST_EXECUTOR_REQUIRED` como "Informe quem executa o checklist." (`ErrorCatalog.kt:292`), contra o sentido do servidor (só o executor responde e conclui).
- `demo-seed`: todos os seeders usam a sessão do administrador inicial (`AdminContext`, `DemoSeed.kt:79-104`; design §7.2); as portas são ligadas no corpo do `AdminContext` (como `guestCare`, linhas 66 e 102), e os adaptadores ficam em `seed/sdk/`. O construtor do `AdminContext` é travado por teste do testador (`DemoSeed.kt:56-58`).

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2).
- Enums do contrato são fechados: valor fora do contrato vira `ApiError.IncompatibleResponse` e cai no erro com "Tentar de novo"; `when` exaustivos.
- Respostas: só o campo do tipo do item vai preenchido; os outros anuláveis sem padrão vão `Option.Undefined` (ADR 0014, item 2); `itemKey` sempre. Resposta de item oculto (inclusive pela transitividade) não é enviada nem exigida. Texto aparado; em branco é "sem resposta".
- Observação do item: o campo mostra sempre "Não escreva dado de hóspede (nome, documento, contato): a manutenção vê a ordem." e respeita 500 caracteres.
- Validação local antes de "Concluir": obrigatório visível sem resposta mostra "Responda este item." no item; quantidade de 0 a 999999 com até 3 casas, número com até 4 casas (pode ser negativo), vírgula ou ponto, sem notação científica; escolha só entre as opções. O servidor continua decidindo: os obrigatórios do `422` e os erros do `400` chegam ao item pelo `itemKey` (tradução no `core`).
- `ETag`/`If-Match`: o `ETag` da leitura mais recente; `412`/`428` mostram "O checklist foi alterado em outra sessão. As respostas foram recarregadas; confira e salve de novo.", relêem e mantêm o que o usuário mudou desde a leitura.
- Conclusão idempotente: "Concluir" grava as respostas (se mudaram) e conclui; `409 CHECKLIST_EXECUTION_ALREADY_COMPLETED` vira sucesso (relê e mostra a concluída); resultado desconhecido relê: concluída → sucesso; senão "Não foi possível confirmar a conclusão." Nunca duas conclusões.
- Início avulso sem `Idempotency-Key`: resultado desconhecido avisa "Não foi possível confirmar o início. Confira a lista antes de iniciar de novo." e refaz a lista. Assumir a rotina: `409 _ALREADY_STARTED` mostra "Outra pessoa já assumiu esta execução." e refaz a lista.
- Foto: o arquivo escolhido pelo seletor nativo passa pela leitura segura compartilhada (só arquivo regular, sem seguir link, tamanho antes de ler, teto de 10 MB, só `.jpg`/`.jpeg`/`.png`), recusada no item antes da rede; uma `clientFileId` por escolha (repetir o envio da mesma escolha não duplica); sem cópia nem temporário (ADR 0009); "Salvar" e "Concluir" ficam desabilitados enquanto uma foto sobe. A foto mostrada vem do download em memória (teto de 20 MB, o do molde), decodificada pelo auxiliar com teto; a URL e o `token` nunca vão a log, `toString` nem mensagem.
- Resposta com `photoMissing` (vinda do aparelho): o item mostra "Foto do aparelho ainda não chegou." e conta como respondido; se o usuário salvar pelo desktop, essa resposta se perde — o formulário avisa isso no item antes de salvar (decisão do orquestrador, a registrar).
- Permissões efetivas pelo construtor (ADR 0013): a área "Checklists" aparece com `checklists.executions.read`; iniciar, assumir, responder e concluir só com `checklists.executions.execute`; "Nova execução" só com `checklists.templates.read`. Responder e concluir só na `IN_PROGRESS` de que o usuário da sessão (`SessionUser.id`) é o executor; as outras abrem para leitura. O `403` mostra a mensagem do catálogo. Nenhuma tela lê o `me`.
- Executor na tela: pelo `AuthorNames`; executor nulo (pendente de rotina) mostra "Sem executor".
- LGPD: observação, texto livre, nomes e fotos nunca vão a log nem a `toString`; o `toString` dos tipos gerados não é interpolado em mensagem nem exceção.
- Features não chamam o `sdk` (ADR 0008).
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: área "Checklists"; filtros "Pendentes", "Em andamento", "Concluídas"; ações "Nova execução", "Assumir", "Abrir", "Salvar", "Concluir", "Tentar de novo", "Carregar mais", "Atualizar"; diálogo "Nova execução" com "Modelo"; marcação "OK", "Não OK", "Não se aplica"; foto "Escolher foto", "Trocar foto", "Remover foto"; "Observação"; situação "Pendente", "Em andamento", "Concluída"; vazio "Nenhuma execução."; "Executor: <nome>" ou "Sem executor".
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Script de `tests/` que lê `Areas.kt` por texto (`tests/test_roteiro_m1_ataque.sh`): `bash tests/run.sh tests/test_roteiro_m1_ataque.sh` continua verde. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` só o testador altera (inclusive o teste que trava o construtor do `AdminContext`); o desenvolvedor para (DONE_WITH_CONCERNS) se a compilação ou a extração exigir mexer num deles.

## Review Focus

1. **Condição entre itens que muda depois de respondida, inclusive em cadeia** (`B` aparece com `A = NOT_OK`, e `C` com `B` = uma opção; o usuário responde `B` e `C` e troca `A` para `OK`): `B` e `C` somem, as respostas não vão nem são exigidas, e voltam vazias se `A` voltar. Teste na Task 2 (`hiddenItemAnswersAreDroppedTransitively`).
2. **Número digitado de formas diferentes** ("4,5", "4.5", " 3 ", "1e3", "-2", "1,2345" e "1,23456", texto): vírgula e ponto aceitos; "-2" aceito no número e recusado na quantidade; casas acima do limite recusadas; notação científica e texto recusados no item. Teste na Task 2 (`numbersAreParsedOrRefusedInTheItem`).
3. **Foto inválida, que falha no envio ou ainda subindo** (PDF renomeado, 12 MB, link simbólico, rede cai, clicar "Concluir" durante o envio): recusada no item antes da rede; a falha deixa "Tentar de novo" com a mesma `clientFileId`; "Salvar" e "Concluir" desabilitados durante o envio. Teste na Task 2 (`photoIsCheckedSentOnceAndBlocksSaving`).
4. **Conclusão repetida ou com resultado desconhecido** (clique duplo, rede cai depois de o servidor concluir): uma só conclusão; a tela termina na concluída. Teste na Task 3 (`completingTwiceEndsInOneCompletion`).
5. **Rotina que outro candidato assume primeiro**: a segunda sessão vê "Outra pessoa já assumiu esta execução." e a lista se refaz. Teste na Task 3 (`routineTakenByAnotherShowsTheMessage`).

## Revisão de arquitetura

- **Veredito:** aprovado (rodada 2), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 2. Rodada 0: bloqueado (I-1 aba na Governança excluía os executores `OWN`; I-2 erros por item sem contrato entre o `core` e o formulário; I-3 a foto sem contrato e o código sensível privado; I-4 teto de 10 MB no download; I-5 seeder com a sessão do Gerente; I-6 modelo `INSPECTION` viraria o de toda inspeção; I-7 idempotência do seeder; I-8 fatias no teto; 12 Menores). Rodada 1: bloqueado (R-1 a área nova quebrava testes do testador sem programação; R-2 um `SeedItem` novo quebraria seis scripts; 5 Menores). Rodada 2: aprovado, sem achado aberto.
- **Notas:** a falta de `ARCHITECTURE.md` fica como nota; as decisões do orquestrador estão no ledger e vão a "Decisões para o usuário" no fechamento.

---

### Task 1: Checklists no `core`, o download compartilhado e o modelo do seed

**Objetivo:** o `core` lista modelos e execuções, inicia, assume, troca as respostas com `If-Match`, conclui com os erros por item tipados e envia e baixa a foto; o download pela URL assinada passa a ser um auxiliar compartilhado; o `demo-seed` cria e publica o modelo "Vistoria da UH".

**Critérios de aceite:**
- `ChecklistsFacadeTest.templatesPageReadsOnlyActive` (`active = true`; cursor em branco como fim) e `executionsPageSendsTheFilters` (`status` e `businessDate` quando dados; sem `context`, que nenhuma tela filtra).
- `executionVersionReturnsTheEtag` (`ChecklistExecutionVersion(detail, etag)`; sem `ETag`, `IncompatibleResponse`; `404` tipado).
- `startSendsOnlyTheTemplate` (`templateId`, o resto `Undefined`, sem `Idempotency-Key`; `422 CHECKLIST_TEMPLATE_*` tipados) e `startScheduledAssumes` (`409 _ALREADY_STARTED` tipado); os dois devolvem `ChecklistExecutionVersion`.
- `replaceAnswersSendsIfMatchAndOnlyTheTypedField` (o campo do tipo, o resto `Undefined`; `If-Match` do `ETag` de `current`; `ETag` em branco lança antes da rede; `412`/`428` tipados; devolve a versão nova) e `answerErrorsAreTranslatedToItemKeys`: o `400` com `errors[].field` `answers[i].<campo>` vira `ChecklistAnswersRejected(byItemKey: Map<String, String>, general: List<String>)`, com o `itemKey` da posição `i` da lista enviada e a mensagem pt-BR do código; campo sem índice vai para `general`.
- `completeTranslatesMissingItems`: `complete(id)` devolve `ChecklistCompletion.Completed(detail)`; o `422 CHECKLIST_REQUIRED_ITEMS_MISSING` vira `ChecklistCompletion.ItemsMissing(keys)` (lendo `missingItems` dentro do `core`); o `409 _ALREADY_COMPLETED` vira `ChecklistCompletion.AlreadyCompleted`; os outros erros sobem como `ApiError`. Este leitor é o que a E10 reaproveita no `422` da conclusão da tarefa.
- `uploadPhotoUsesTheClientFileId` (finalidade `checklists.photo`, extensão `jpg`/`jpeg`/`png`, a `clientFileId` dada; extensão ou tamanho > 10 MB lançam `LocalValidationException` antes da rede; devolve o `fileId`) e `downloadPhotoUsesTheSharedSignedDownload` (teto de 20 MB; sem a URL nem o `token` na falha).
- Download compartilhado: `tokenFor`, `withoutUrlInFailure` e `DownloadFailure` saem do `GuestAttachmentsFacade` para um auxiliar `internal` do `core` (`SignedDownload.kt`), usado pelas duas fachadas; os testes existentes do `GuestAttachmentsFacade` continuam verdes sem mudança.
- Catálogo: os `CHECKLIST_*` que faltarem ganham mensagem pt-BR, e `CHECKLIST_EXECUTOR_REQUIRED` passa a "Só quem executa o checklist pode responder e concluir."
- `toStringHidesAnswerContent` (`ChecklistAnswer`, `ChecklistExecutionVersion`, `PhotoUpload`, `ChecklistAnswersRejected` sem texto, observação nem bytes).
- `demo-seed`: `ChecklistGateway` (porta, em `seed/checklist/`), `SdkChecklistGateway` (em `seed/sdk/`) e `ChecklistSeeder`, ligados no corpo do `AdminContext` (como `guestCare`, sem mudar o construtor) e rodando com a sessão do administrador. O modelo "Vistoria da UH" é de contexto `OTHER` (não `INSPECTION`, para não virar o checklist de toda inspeção de tarefa), com `applicability` explícita e vazia, seção "Quarto" com `bed` "Cama arrumada" `CHECK` obrigatório, `minibar` "Itens do frigobar" `QUANTITY` com unidade "un", `damage_note` "Descreva o dano" `TEXT` visível só com `bed = NOT_OK` e `photo` "Foto do quarto" `PHOTO` obrigatória. `ChecklistSeederTest`: não existe → cria e publica (o `If-Match` da publicação com o `ETag` da criação); existe ativo sem `publishedVersion` → publica, com o `If-Match` do `ETag` lido de `GET /api/v1/checklist-templates/{id}` (não montado a partir do `version` do resumo); existe publicado → nada. No `SeedReport` (`data/SeedReport.kt`), o modelo entra **numa linha própria**, no molde de `attachment(created)` e `duplicatePair(created)` (`SeedReport.kt:65-81`) — "Modelo de checklist: criado e publicado" / "publicado" / "já existia" —, e **não** como item novo do enum `SeedItem`, porque a seção 5.8 de `tests/test_roteiro_m1_ataque.sh` exige que os rótulos do `SeedItem` sejam exatamente as linhas do `roteiro-m1.md`, e os scripts de m2 a m5 e o `test_gate_m1_ataque.sh` leem o `SeedReport.kt`.
- Verificação: grupo do `core` (`--tests '*Checklist*' --tests '*GuestAttachments*'`), do `app` (`--tests '*Guest*' --tests '*Room*'`) e do `demo-seed` (`--tests '*Checklist*' --tests '*Seed*'`), verdes; `bash tests/run.sh tests/test_roteiro_m1_ataque.sh tests/test_roteiro_m2_ataque.sh tests/test_roteiro_m3_ataque.sh tests/test_roteiro_m4_ataque.sh tests/test_roteiro_m5_ataque.sh tests/test_gate_m1_ataque.sh`, verde.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`ChecklistsFacade.kt` novo, `SignedDownload.kt` novo, `GuestAttachmentsFacade.kt`), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`, `core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt`; `demo-seed/src/main/kotlin/com/zeny/desktop/seed/` (`checklist/ChecklistGateway.kt`, `checklist/ChecklistSeeder.kt`, `sdk/SdkChecklistGateway.kt`, novos; `DemoSeed.kt`; `data/SeedReport.kt`); testes em `core/src/test/.../facade/` e `demo-seed/src/test/...`.

**Tamanho:** ~60 min; 10 arquivos de produção (3 deles com mudanças de poucas linhas). Se estourar, o desenvolvedor para e reporta DONE_WITH_CONCERNS: o orquestrador replaneja.

**Depende de:** nenhuma.

### Task 2: O formulário de respostas e a foto

**Objetivo:** um componente próprio, sem depender da área, mostra uma versão de modelo com as respostas, aplica as condições, valida localmente, escolhe, envia e mostra a foto e devolve as respostas — pronto para a Task 3 e para a E10.

**Critérios de aceite:**
- Leitura segura e decodificação compartilhadas: `read`/`readBounded` de `GuestAttachmentsState.kt` e o `decodeImage` de `GuestAttachmentViewer.kt` saem para `app/src/main/kotlin/com/zeny/desktop/app/files/` (`SafeFileRead.kt`, `ImageDecode.kt`), usados pelos anexos de hóspede e pelos checklists; em `app.guests` fica um `internal fun decodeImage` que delega ao auxiliar novo (o `GuestAttachmentViewerStateTest.kt:375-376` o chama sem qualificar); os testes existentes dos anexos continuam verdes sem mudança.
- `PhotoPort` (`suspend fun pick(): PhotoPick` — o seletor nativo mais a leitura segura, com o resultado selado `PhotoPick.Picked(PhotoUpload)`, `PhotoPick.Refused(message)` e `PhotoPick.Cancelled`, para a recusa do disco aparecer no item —, `suspend fun upload(photo: PhotoUpload, clientFileId: String): String`, `suspend fun download(fileId: String): ByteArray`). Nesta fatia, só a interface, a implementação da leitura (`pickPhotoFrom(chooser)`, testável com um seletor falso) e o uso no estado; a ligação no `AppRoot`, com as ferramentas de arquivo da casca, é da Task 3.
- `ChecklistAnswersStateTest` (`ChecklistAnswersState(version, answers, photos, scope)`):
  - `everyItemTypeIsEditable`; `hiddenItemAnswersAreDroppedTransitively` (Review Focus 1); `numbersAreParsedOrRefusedInTheItem` (Review Focus 2);
  - `requiredVisibleItemsAreCheckedBeforeCompleting` (`validate()` marca "Responda este item.", sem rede);
  - `serverErrorsGoToTheirItems` (`showMissing(keys)` e `showRejected(ChecklistAnswersRejected)`: por `itemKey`; chave desconhecida e `general` no aviso do formulário);
  - `photoIsCheckedSentOnceAndBlocksSaving` (Review Focus 3; `uploading` verdadeiro durante o envio; "Remover foto" limpa a resposta);
  - `photoMissingFromTheDeviceIsShownAndWarned`;
  - `noteShowsTheGuestDataWarningAndLimit`;
  - `answersReturnsOnlyVisibleAnsweredItems` e `changedKeys()`;
  - `toString` sem conteúdo.
- `ChecklistAnswersFormTest` (tela): `checklist-item-<key>`, `checklist-check-<key>-<OK|NOT_OK|NOT_APPLICABLE>`, `checklist-number-<key>`, `checklist-text-<key>`, `checklist-choice-<key>-<valor>`, `checklist-photo-<key>`, `checklist-photo-remove-<key>`, `checklist-photo-retry-<key>`, `checklist-note-<key>`, `error-<key>`, `checklist-form-message`; `readOnly = true` sem campos editáveis, com a foto pelo download.
- Verificação: grupo do `app` (`--tests '*ChecklistAnswers*' --tests '*Guest*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/checklists/` (`ChecklistAnswersState.kt`, `ChecklistAnswersForm.kt`, `ChecklistText.kt`, `PhotoPort.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/files/` (`SafeFileRead.kt`, `ImageDecode.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/guests/GuestAttachmentsState.kt` e `GuestAttachmentViewer.kt` (só passam a chamar os auxiliares); testes em `app/src/test/.../checklists/`.

**Tamanho:** ~60 min; 8 arquivos de produção (2 com mudança de poucas linhas).

**Depende de:** Task 1 (`ChecklistAnswer`, `ChecklistCheck`, `PhotoUpload`, `ChecklistAnswersRejected`, `uploadPhoto`, `downloadPhoto`).

### Task 3: A área "Checklists"

**Objetivo:** a área nova lista as execuções do usuário, inicia a avulsa, assume a de rotina, abre, salva e conclui com o formulário da Task 2, e mostra a concluída para consulta.

**Critérios de aceite:**
- Área: `Area.CHECKLISTS("checklists", "Checklists", setOf("checklists.executions.read"))` em `Areas.kt`, **logo depois de `HOUSEKEEPING` e antes de `MANAGEMENT`** (o menu segue a ordem do enum), e em `IMPLEMENTED_AREAS`; `AreaContent` chama `ChecklistsArea(connection, sessionId, permissions, user)`. O desenvolvedor atualiza os testes dele que enumeram as áreas (`AreasTest.kt:150-155`, o `IMPLEMENTED_AREAS`; `ShellStateTest`, se enumerar `Area.entries`). Os do testador — `AreasAtaqueTest.kt` (a fixture do Gerente, linhas 19-35, ganha `checklists.executions.read`, que o Gerente real tem; `managerSeesEveryAreaThroughRatesPlansManage`), `LiveServerAtaqueCheck.kt:329-339` (o conjunto das áreas prontas) e `tests/test_roteiro_m1_ataque.sh`, se ele exigir — **o orquestrador despacha o testador logo depois do desenvolvedor desta fatia**, antes da revisão dela; a verificação da fatia é a do conjunto (desenvolvedor + testador).
- Porta: `ChecklistsSource` com `ServerConnection.checklistsSource(): ChecklistsSource? = null` (o padrão das outras portas); sem a porta, o aviso "Checklists indisponíveis nesta conexão."; o `FakeChecklistsSource` dos testes.
- `AuthorNames` passa a receber uma porta mínima (`UserNamesSource { suspend fun userNames(): UserNames }`), que `RoomsSource` e `ChecklistsSource` estendem; as chamadas existentes continuam compilando.
- `ChecklistListStateTest`: filtros "Pendentes" (inclui as de rotina que o usuário pode assumir), "Em andamento", "Concluídas"; cada linha mostra o modelo (nome pelos modelos ativos; sem ele, "Checklist"), a situação, o executor ("Sem executor" quando nulo) e a data; "Carregar mais"; lê ao abrir a área e no "Atualizar"; erro com "Tentar de novo"; `newExecutionNeedsTemplatesRead`.
- `ChecklistExecutionStateTest`:
  - `startAvulsoFromAPublishedTemplate` (só modelos ativos com versão publicada; o início abre a execução; critério 1 da etapa até a conclusão, com a foto);
  - `unknownStartResultWarnsAndRefreshes`; `routineTakenByAnotherShowsTheMessage` (Review Focus 5);
  - `onlyTheExecutorAnswersAndCompletes`;
  - `saveSendsTheReadEtag`, `preconditionFailedRereadsAndKeepsTheChangedItems`;
  - `completingTwiceEndsInOneCompletion` (Review Focus 4 e critério 2 da etapa);
  - `missingRequiredShowsTheItemError` (critério 3: local e pelo `ItemsMissing` do servidor);
  - `completedShowsAnswersAndPhoto`.
- Telas (`ChecklistsScreenTest`): `checklists-filter-<PENDING|IN_PROGRESS|COMPLETED>`, `checklist-row-<índice>`, `checklist-new`, `checklist-template-<índice>`, `checklist-start`, `checklist-assume-<índice>`, `checklist-open-<índice>`, `checklist-save`, `checklist-complete`, `checklists-more`, `checklists-empty`, `checklists-refresh`, `checklist-execution-message`; teste de casca `ChecklistsShellTest.checklistsAreaFollowsTheExecutionsPermission`.
- Ciclo de vida: os estados nascem no `ChecklistsArea` com `remember(source, sessionId, permissions)` e fecham no `DisposableEffect`; o `AuthorNames` da área com a chave da porta, do `sessionId`, das permissões e do usuário; a `PhotoPort` da Task 2 é ligada aqui, no `AppRoot`, com as ferramentas de arquivo da casca (como `guestFileTools`) e a fachada.
- Verificação: grupo do `app` (`--tests '*Checklist*' --tests '*Shell*' --tests '*AppRoot*' --tests '*Areas*' --tests '*Room*'`), verde; `bash tests/run.sh tests/test_roteiro_m1_ataque.sh` verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/checklists/` (`ChecklistsSource.kt`, `ChecklistListState.kt`, `ChecklistExecutionState.kt`, `ChecklistsScreen.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`; `app/src/main/kotlin/com/zeny/desktop/app/rooms/AuthorNames.kt` e `RoomsSource.kt` (a porta mínima); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../checklists/` e a casca.

**Tamanho:** ~60 min; 9 arquivos de produção (3 com poucas linhas). A verificação ao vivo **não** está nesta fatia: vai ao testador de etapa (decisão do orquestrador, pelo teto).

**Depende de:** Task 1 (a fachada) e Task 2 (`ChecklistAnswersState`, `ChecklistAnswersForm`, `PhotoPort`).

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveChecklistCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`, com `ZENY_LIVE_HOUSEKEEPER_*`; credenciais nunca impressas; com o opt-in, a falta do modelo "Vistoria da UH" publicado falha com "rode o seed"): (1) a Governanta inicia uma avulsa do modelo do seed pelos state holders reais, responde todos os itens visíveis com uma foto PNG gerada em memória e conclui: a execução relida está `COMPLETED`, com a foto baixável; (2) a segunda conclusão pela fachada recebe `AlreadyCompleted`, e a lista de concluídas tem a execução uma vez; (3) a conclusão sem a foto obrigatória marca o item localmente, e a forçada pela fachada devolve `ItemsMissing` com `photo`; no fim, a execução do cenário 3 é concluída com a foto, para não acumular `IN_PROGRESS`. O orquestrador roda o seed antes e a verificação depois, guardando o XML.

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade
class GuestAttachmentsFacade   // molde do envio com clientFileId e do download assinado
class AttachmentIntent         // gera a clientFileId (v7)
class LocalValidationException(message: String) : IllegalArgumentException(message)
class AccountFacade { suspend fun userNames(): UserNames }
// app.rooms (E01)
class AuthorNames(source: RoomsSource, permissions: Set<String>, user: SessionUser?) { suspend fun authorOf(userId: String?): String }
// app.shell
data class SessionUser(val id: String, val name: String); enum class Area; val IMPLEMENTED_AREAS
```

Produzidas pela Task 1:

```kotlin
// core.facade
enum class ChecklistCheck { OK, NOT_OK, NOT_APPLICABLE }
data class ChecklistAnswer(val itemKey: String, val check: ChecklistCheck? = null, val quantity: BigDecimal? = null, val number: BigDecimal? = null,
    val text: String? = null, val choice: String? = null, val choices: List<String>? = null, val photoFileId: String? = null, val note: String? = null)
data class ChecklistExecutionFilter(val status: ExecutionStatus?, val businessDate: BusinessDate?)
data class ChecklistExecutionVersion(val detail: ChecklistExecutionResponse, val etag: String)
class ChecklistAnswersRejected(val byItemKey: Map<String, String>, val general: List<String>) : Exception()
sealed interface ChecklistCompletion { data class Completed(val detail: ChecklistExecutionResponse); data class ItemsMissing(val keys: List<String>); data object AlreadyCompleted }
data class PhotoUpload(val bytes: ByteArray, val extension: String)
class ChecklistsFacade {
    suspend fun templates(cursor: String?, limit: Int = 50): Page<ChecklistTemplateSummaryResponse>
    suspend fun executions(filter: ChecklistExecutionFilter, cursor: String?, limit: Int = 50): Page<ChecklistExecutionSummaryResponse>
    suspend fun execution(id: String): ChecklistExecutionVersion
    suspend fun start(templateId: String): ChecklistExecutionVersion
    suspend fun startScheduled(id: String): ChecklistExecutionVersion
    suspend fun replaceAnswers(current: ChecklistExecutionVersion, answers: List<ChecklistAnswer>): ChecklistExecutionVersion   // lança ChecklistAnswersRejected
    suspend fun complete(id: String): ChecklistCompletion
    suspend fun uploadPhoto(input: PhotoUpload, clientFileId: String): String
    suspend fun downloadPhoto(fileId: String): ByteArray
}
// ZenyCore: val checklists: ChecklistsFacade
```

Produzidas pela Task 2:

```kotlin
// app.files
internal fun readSafely(path: Path, maxBytes: Long, extensions: Set<String>): ChosenFile.Read   // o nome final fica com o desenvolvedor
internal fun decodeImage(bytes: ByteArray): ImageBitmap?
// app.checklists
sealed interface PhotoPick { data class Picked(val photo: PhotoUpload); data class Refused(val message: String); data object Cancelled }
interface PhotoPort { suspend fun pick(): PhotoPick; suspend fun upload(photo: PhotoUpload, clientFileId: String): String; suspend fun download(fileId: String): ByteArray }
class ChecklistAnswersState(version: ChecklistVersionResponse, answers: List<ChecklistAnswerResponse>, photos: PhotoPort, scope: CoroutineScope) {
    val uploading: Boolean
    fun validate(): Boolean; fun answers(): List<ChecklistAnswer>; fun changedKeys(): Set<String>
    fun reload(version: ChecklistVersionResponse, answers: List<ChecklistAnswerResponse>, keep: Set<String> = emptySet())
    fun showMissing(keys: List<String>); fun showRejected(rejected: ChecklistAnswersRejected); fun close()
}
@Composable fun ChecklistAnswersForm(state: ChecklistAnswersState, readOnly: Boolean = false)
```

Produzidas pela Task 3:

```kotlin
// app.rooms
interface UserNamesSource { suspend fun userNames(): UserNames }   // RoomsSource : UserNamesSource
class AuthorNames(source: UserNamesSource, permissions: Set<String>, user: SessionUser?)
// app.checklists
interface ChecklistsSource : UserNamesSource { /* as operações da fachada usadas pela área */ }
class ChecklistListState; class ChecklistExecutionState
// app.shell: Area.CHECKLISTS
```
