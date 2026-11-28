# M6 E11 — Achados e perdidos e danos — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área Governança ganha as abas "Achados" e "Danos": a equipe registra um item achado ou um dano numa UH ou numa área; quem gere os achados define a guarda, devolve (a quem) ou, vencido o prazo, descarta ou doa; quem gere os danos revisa (valor final, código de lançamento, reserva vinculada), cobra na conta aberta da reserva ou dispensa com o motivo; o seed cria um achado e um dano de demonstração.

**Architecture:** duas fachadas novas no `core`, `LostAndFoundFacade` e `DamageReportsFacade` (sobre a `HousekeepingApi` já ligada), com cursor nas listas, `ETag`/`If-Match` nas ações (as listas não trazem versão: a versão vem da leitura por id ao abrir o detalhe, como na E09) e dinheiro como `Money` (texto decimal, até 2 casas). As abas vivem em `HousekeepingTabs`, cada uma com a sua permissão efetiva (ADR 0013), e a escolha de UH e área reaproveita as opções do formulário da avulsa da E09. A cobrança escolhe entre as contas abertas da reserva vinculada (`FoliosFacade.reservationFolios`, M4) e o código entre os de lançamento ativos de tipo `CHARGE` ou `PENALTY` (`FoliosFacade.transactionCodes`), sempre com confirmação do valor e da conta. O seed ganha um `OccurrenceSeeder` pela fachada do `core`. Sem tópico em tempo real (o contrato não publica estas ocorrências): as abas têm "Atualizar" e seguem pela resposta das próprias escritas. Nenhuma dependência nova.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`HousekeepingApi`, `BillingApi` pela `FoliosFacade`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E11 — Achados e perdidos e danos" (com "Contexto confirmado", tarefas de governança, e os handoffs da E09 e da M4 — conta e lançamento); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §1, §2, §6.2 e §7; ADRs 0008, 0013, 0014, 0015 e 0016. Contrato: `api/openapi.yaml` (`listLostAndFoundItems`, `registerLostAndFoundItem`, `getLostAndFoundItem`, `changeLostAndFoundStoragePlace`, `returnLostAndFoundItem`, `discardLostAndFoundItem`, `donateLostAndFoundItem`, `listDamageReports`, `registerDamageReport`, `getDamageReport`, `reviewDamageReport`, `chargeDamageReport`, `waiveDamageReport`).

**Riscos:** autenticação ou autorização (`housekeeping.occurrences.report` com `OWN`/`ALL`, `housekeeping.lostfound.manage` e `housekeeping.damages.manage` decidem abas, ações e campos — o `returnedTo` e o vínculo à reserva só para quem gere —; a Camareira, `OWN`, não vê a área — ADR 0015); dado pessoal ou segredo (os textos livres — descrição, guarda, a quem foi devolvido, motivos — que o contrato manda não levar dado de hóspede, e o nome de quem recebeu o item); cálculo de valor monetário (custo estimado e valor final de 0,01 a 99999,99 com até 2 casas, como texto decimal; a cobrança lança na conta do hóspede); concorrência (`If-Match`/`412`/`428` em toda ação; `409 …_TRANSITION_NOT_ALLOWED`; duas sessões); migração ou escrita destrutiva de dados (descarte, doação e cobrança são finais; a cobrança lança na conta; o seed cria um achado e um dano no ambiente); parsing de entrada externa não confiável (`status` e `source` extensíveis; os valores digitados; os textos até 100, 200 e 500 caracteres).

## Fatos do contrato e do código, conferidos em 2026-11-27 (servidor fixado `c942a356df5f`)

- **Achados:** `GET /api/v1/lost-and-found-items` (do mais recente; filtro `expired` — `true`, `false` ou omitido —; cursor), `GET …/{id}` (`404 HOUSEKEEPING_LOST_FOUND_NOT_FOUND`, também o de outro usuário com `OWN`). `LostAndFoundItemResponse`: `id`, `roomId`/`areaId` (um dos dois), `description` (até 500), `storagePlace?` (até 100), `status` (`STORED|RETURNED|DISCARDED|DONATED`, extensível), `source` (`MANUAL|OFFLINE|CHECKLIST`, extensível), `expired` (guardado e vencido; sempre falso fora de `STORED`), `foundAt`, `reportedBy`, `returnedTo?` (só em `RETURNED` e só para quem tem `housekeeping.lostfound.manage`), `disposalReason?`, `resolvedAt?`, `resolvedBy?`, `createdAt`, `updatedAt`. **Sem `version`**: o `ETag` vem no `GET …/{id}` e nas ações. Leitura: `housekeeping.lostfound.manage` (todos) ou `housekeeping.occurrences.report` (com `OWN`, só os próprios).
- `POST /api/v1/lost-and-found-items` (`housekeeping.occurrences.report`, qualquer escopo): `{roomId | areaId (exatamente um), description (obrigatória, até 500), storagePlace? (até 100)}` → `201`, `STORED`, origem `MANUAL`. Recusas: `HOUSEKEEPING_OCCURRENCE_LOCATION_INVALID`, `HOUSEKEEPING_OCCURRENCE_UNKNOWN_LOCATION`, `HOUSEKEEPING_DATA_INVALID` no campo.
- Ações do achado (`housekeeping.lostfound.manage`, só `ALL`; `If-Match`, `412`/`428`; fora de `STORED`, `409 HOUSEKEEPING_LOST_FOUND_TRANSITION_NOT_ALLOWED`): `PUT …/{id}/storage-place {storagePlace}` (fica `STORED`); `POST …/{id}/return {returnedTo (até 200)}` → `RETURNED`, a qualquer tempo; `POST …/{id}/discard {reason (até 500)}` → `DISCARDED` e `POST …/{id}/donate {reason}` → `DONATED`, só vencidos (`409 HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` antes do prazo, sem mudança). Respondem o item com o `ETag` novo.
- **Danos:** `GET /api/v1/damage-reports` (do fato mais recente; cursor; sem filtro), `GET …/{id}` (`404 HOUSEKEEPING_DAMAGE_NOT_FOUND`). `DamageReportResponse`: `id`, `roomId`/`areaId`, `description`, `estimatedCost?`, `finalAmount?`, `transactionCodeId?`, `reservationId?`, `folioId?` e `postingId?` (os três só para quem tem `housekeeping.damages.manage`), `status` (`REPORTED|REVIEWED|CHARGED|WAIVED`, extensível), `source` (`MANUAL|OFFLINE|CHECKLIST`, extensível), `waiverReason?`, `occurredAt`, `reportedBy`, `reviewedAt?`/`reviewedBy?`, `resolvedAt?`/`resolvedBy?`, `createdAt`, `updatedAt`. **Sem `version`** (o `ETag` no `GET …/{id}` e nas ações). Leitura: `housekeeping.damages.manage` (todos) ou `housekeeping.occurrences.report` (com `OWN`, só os próprios).
- `POST /api/v1/damage-reports` (`housekeeping.occurrences.report`): `{roomId | areaId, description (obrigatória, até 500), estimatedCost? (0 a 99999.99, 2 casas)}` → `201`, `REPORTED`; numa UH ocupada vincula a reserva hospedada nela desde antes do fato.
- Ações do dano (`housekeeping.damages.manage`, só `ALL`; `If-Match`; fora do status, `409 HOUSEKEEPING_DAMAGE_TRANSITION_NOT_ALLOWED`): `review {finalAmount (> 0 e até 99999.99), transactionCodeId (ativo, `CHARGE` ou `PENALTY`), reservationId?}` em `REPORTED`/`REVIEWED` → `REVIEWED` — **substitui o vínculo inteiro: para mantê-lo, envie o `reservationId` atual; nulo ou omitido retira** (`HOUSEKEEPING_DAMAGE_UNKNOWN_TRANSACTION_CODE`, `…_TRANSACTION_CODE_INVALID`, `…_UNKNOWN_RESERVATION`, `…_RESERVATION_INVALID`); `charge {folioId}` → `CHARGED`, um lançamento na conta aberta da reserva vinculada, sem taxa de serviço (`HOUSEKEEPING_DAMAGE_NOT_REVIEWED`, `…_NO_RESERVATION`, `…_UNKNOWN_FOLIO`, `…_FOLIO_INVALID`, e do `billing` `TRANSACTION_CODE_INACTIVE`, `ROUTING_TARGET_CLOSED`, `FOLIO_CLOSED`; o roteamento pode desviar o lançamento, e o `folioId` gravado é o da conta final; não exige `billing.postings.create`); `waive {reason (até 500)}` em `REPORTED`/`REVIEWED` → `WAIVED`. Respondem o dano com o `ETag` novo.
- **Modelos (servidor fixado, `HousekeepingPermissions.kt`):** `housekeeping.occurrences.report` — Gerente, Governanta e Recepção `ALL`, Camareira `OWN`; `housekeeping.lostfound.manage` — Gerente, Governanta e Recepção (o roadmap diz "sem a Governanta"; o servidor dá a ela); `housekeeping.damages.manage` — Gerente e Recepção. A Camareira não tem `rooms.status.read` nem `rooms.registry.read` nem `housekeeping.tasks.read` e não vê a área (ADR 0015): ela não registra achados nem danos pelo desktop.
- Catálogo (`ErrorCatalog.kt`): todos os códigos acima já têm mensagem.
- `core`: `Money` (`core/types/Money.kt`); `FoliosFacade.reservationFolios(reservationId)` e `transactionCodes()` (M4); `ReservationsFacade.reservation(id)` (o código da reserva). `app`: `HousekeepingTabs`/`tabsOf` em `rooms/RoomDiscrepanciesScreen.kt`; as opções de UH (número, com `rooms.status.read`) e área (nome, com `rooms.registry.read`) do `HousekeepingRequestFormState` (E09); `MoneyInput` e `FolioText.money` (M4) para digitar e mostrar dinheiro.

## Global Constraints

- Nada de JSON, `code` cru, enum cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). Valor extensível desconhecido: "Outro (VALOR)".
- Rótulos: achado `STORED` "Guardado", `RETURNED` "Devolvido", `DISCARDED` "Descartado", `DONATED` "Doado", e "Prazo de guarda vencido" quando `expired`; dano `REPORTED` "Registrado", `REVIEWED` "Revisado", `CHARGED` "Cobrado", `WAIVED` "Dispensado"; origem `MANUAL` "Registro manual", `OFFLINE` "App móvel", `CHECKLIST` "Checklist". Ações: "Registrar achado", "Definir guarda", "Devolver", "Descartar", "Doar", "Registrar dano", "Revisar", "Cobrar", "Dispensar". Filtro dos achados: "Todos", "Vencidos", "No prazo".
- Local: "UH <número>" ou o nome da área, como na E09 ("UH"/"Área" sem a leitura ou desconhecido). Reserva vinculada: "Reserva <código>" (pela leitura da reserva, com `reservations.read`; sem ela, "Reserva vinculada"); sem vínculo, "Sem reserva". Conta: o rótulo da conta da M4. Dinheiro: o formato da M4 (`FolioText.money`).
- Escritas: `If-Match` com a versão da leitura por id ao abrir o detalhe (ações desligadas até ela chegar; falha mostra o erro com "Tentar de novo") ou do `ETag` da última ação; `412` — e o `428` — relê e mostra "O registro mudou desde a última leitura. Confira e tente de novo.", sem repetir; `409 …_TRANSITION_NOT_ALLOWED` e `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` mostram a mensagem do catálogo e relêem; `409 CONCURRENT_UPDATE` mostra a mensagem do catálogo, sem repetição automática; o estado depois da escrita vem da resposta e substitui a linha da lista; botões desabilitados em voo; uma escrita por clique. Nenhuma escrita tem `Idempotency-Key` (o contrato não a declara): falha de rede, resposta ilegível ou 5xx relê a lista e mostra "Não foi possível confirmar a ação. Atualize antes de tentar de novo.", sem reenviar.
- Campos (ADR 0014 e entrada estrita): `roomId` ou `areaId`, exatamente um; textos aparados, nunca `""` (opcional vazio vai ausente; obrigatório vazio é recusado no campo antes da rede), nos limites do contrato (descrição e motivos 500, guarda 100, a quem 200); dinheiro em `Money` (texto decimal com ponto e até 2 casas, sem milhar), custo estimado de 0 a 99999,99, valor final de 0,01 a 99999,99, recusados no campo antes da rede; **a revisão envia sempre o `reservationId` atual** lido do dano, salvo quando a pessoa escolhe "Retirar o vínculo" (então nulo).
- Cobrança: a escolha da conta lista só as contas abertas da reserva vinculada (sem vínculo, "Cobrar" não aparece e a tela diz "Sem reserva vinculada, o dano só pode ser dispensado."); a confirmação mostra o valor final, o código e a conta e avisa que o lançamento vai à conta do hóspede; o código de lançamento da revisão lista só os ativos de tipo `CHARGE` ou `PENALTY`.
- Textos livres: os campos de descrição, guarda, a quem, motivo do descarte, da doação e da dispensa mostram "Não escreva dado do hóspede (nome, documento, contato)."; o campo "a quem" mostra "Registre só o nome de quem recebeu o item.", e o descarte, a doação e a dispensa avisam também "O texto fica gravado no registro.".
- Permissões efetivas pelo construtor (ADR 0013): aba "Achados" com `housekeeping.occurrences.report` ou `housekeeping.lostfound.manage`; aba "Danos" com `housekeeping.occurrences.report` ou `housekeeping.damages.manage`; registrar com `housekeeping.occurrences.report`; as ações do achado com `housekeeping.lostfound.manage`; as do dano com `housekeeping.damages.manage`; o "a quem" e o vínculo, só para quem gere; o local escolhido com as leituras de UH e área da E09. Nenhuma tela lê o `me`.
- LGPD: descrição, guarda, a quem, motivos e o código da reserva fora de `toString` e de log; os textos livres só no detalhe.
- Seed: idempotente; sessão do administrador; linha própria no `SeedReport` (nunca `SeedItem`); o achado numa UH vaga e o dano numa UH com hospedagem do seed (para nascer vinculado), criados depois das reservas e das hospedagens.
- Features não chamam o `sdk` (ADR 0008). UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Verificação rápida (com o `detektMain`/`detektTest` que o `build` roda): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Script que lê `Areas.kt` ou o `SeedReport.kt` por texto: `bash tests/run.sh tests/test_roteiro_m1_ataque.sh tests/test_roteiro_m2_ataque.sh tests/test_roteiro_m3_ataque.sh tests/test_roteiro_m4_ataque.sh tests/test_roteiro_m5_ataque.sh tests/test_gate_m1_ataque.sh` continua verde. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- Regra C-M6: arquivos de teste com commit `Soul: testador` só o testador altera; o orquestrador despacha o testador logo depois do desenvolvedor que os deixar vermelhos; parâmetros novos entram no fim, com padrão.
- Commits com `Soul: <soul>` e `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` no mesmo parágrafo final.

## Review Focus

1. **Revisão que apaga o vínculo sem querer** (a pessoa só muda o valor): o `reservationId` lido vai de volta; só "Retirar o vínculo" manda nulo. Teste na Task 2 (`reviewKeepsTheCurrentReservation`).
2. **Cobrança dupla e resultado desconhecido** (dois cliques; rede cai depois do `POST`): uma escrita por clique, sem reenvio; o resultado desconhecido relê e avisa; a segunda tentativa num dano já `CHARGED` dá `409` em pt-BR. Teste na Task 2 (`chargeIsSentOnceAndUnknownOutcomeRereads`).
3. **Valores no limite** (`0`, `0,00`, `99999,99`, `100000`, `1,234`, `1.234,56`, vazio): aceitos ou recusados no campo, antes da rede, sem o valor ecoado na mensagem. Teste na Task 2 (`moneyFieldsFollowTheContractLimits`).
4. **Perfil que registra sem gerir** (a Governanta nos danos; quem só tem `occurrences.report` `OWN`): vê só o que o servidor devolve, registra, e não vê "a quem", o vínculo nem as ações de gestão. Testes nas Tasks 1 e 2 (`reporterSeesNoManagementOrReturnedTo`, `governessRegistersDamagesWithoutManaging`).
5. **Ação com versão velha** (outra sessão devolveu o item; a lista sem versão): `412`/`428` relê e avisa; a versão vem da leitura por id ao abrir. Testes nas Tasks 1 e 2 (`staleVersionRereadsTheItem`, `staleVersionRereadsTheDamage`).

---

## Revisão de arquitetura

- **Veredito:** dispensada pelo orquestrador (2026-11-27).
- **O que conferi para dispensar:** a etapa não cria nem contraria decisão de ADR (as abas na Governança seguem a decisão da E09; as permissões seguem o ADR 0015, cuja tabela já dá `housekeeping.lostfound.manage` à Governanta e `housekeeping.damages.manage` só ao Gerente e à Recepção; o item 2 dele pede à E11 conferir a Camareira, e ela fica fora por não ler UHs nem áreas); não muda contrato público, persistência nem formato persistido (só consome operações do servidor fixado); não mexe em fronteira de módulo (as fachadas novas ficam no `core`, as telas no `app`, o seed pelo `core` — ADR 0008); nenhuma peça nova de runtime nem dependência. A cobrança usa o `billing` pelo servidor, com a escolha de conta e de código da M4.

---

### Task 1: Os achados e perdidos

**Objetivo:** a aba "Achados" lista os itens (com o filtro de vencidos), abre o detalhe, registra um item numa UH ou numa área, e quem gere define a guarda, devolve, descarta ou doa, com `If-Match` e as recusas em pt-BR.

**Critérios de aceite:**
- `LostAndFoundFacadeTest`: `itemsReadEveryPageWithTheFilter` (o `expired` enviado só quando escolhido; a ordem da resposta preservada; os campos nos tipos do `core`; `version` nula na lista); `itemReadsWithItsVersion` (a versão do `ETag`; `404` tipado); `registerSendsExactlyOneLocation` (`roomId` ou `areaId`; `storagePlace` ausente quando vazio; textos aparados; os limites recusados antes da rede, sem o valor na mensagem); `actionsSendIfMatchAndTheirBody` (guarda, devolução, descarte e doação); `refusalsAreTyped` (`412`, `428`, `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED`, `…_TRANSITION_NOT_ALLOWED`, `HOUSEKEEPING_OCCURRENCE_*`, `HOUSEKEEPING_DATA_INVALID`); `toString` sem textos. A fachada entra no `ZenyCore` como `core.lostAndFound`.
- Porta: `OccurrencesSource` (nova, em `app.housekeeping`; `ServerConnection.occurrencesSource(): OccurrencesSource? = null`) com as leituras e escritas dos achados e as opções de local (UHs e áreas, como a E09).
- `LostAndFoundStateTest`: `registeredItemShowsStoredInTheList` (critério 1: o item da resposta entra na lista `STORED`, sem esperar); `discardBeforeExpiryShowsTheRefusal` (critério 1: `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` em pt-BR, relido, nada muda); `returnRecordsToWhomForManagersOnly` (critério 2: "Devolver" grava a quem; o "a quem" aparece só com `housekeeping.lostfound.manage`); `reporterSeesNoManagementOrReturnedTo` (Review Focus 4); `staleVersionRereadsTheItem` (Review Focus 5); `discardAndDonateWarnTheTextIsRecorded` (critério 5: os avisos de texto livre); `expiredFilterReloads`; `unknownStatusShowsOther`; `unknownOutcomeRereadsWithoutResending`; `writesAreDisabledInFlight`; `toString` sem textos.
- Abas: `HousekeepingTabs` ganha "Achados" com `housekeeping.occurrences.report` ou `housekeeping.lostfound.manage`; a área Governança continua com a regra da E09 (a Camareira não a vê); `lostAndFoundTabFollowsThePermissions`.
- Telas (`LostAndFoundScreenTest`): `hk-tab-lostfound`, `lf-filter`, `lf-item-<índice>`, `lf-detail`, `lf-detail-close`, `lf-register`, `lf-register-room`, `lf-register-area`, `lf-register-description`, `lf-register-storage`, `lf-register-submit`, `lf-storage`, `lf-return`, `lf-return-to`, `lf-discard`, `lf-donate`, `lf-reason`, `lf-confirm`, `lf-error`, `lf-refresh`, `lf-empty`, `lf-more`.
- Verificação: grupo do `core` (`--tests '*LostAndFound*'`), do `app` (`--tests '*LostAndFound*' --tests '*Housekeeping*' --tests '*Shell*' --tests '*AppRoot*'`) e do `demo-seed` (`--tests '*Seed*'`), verdes; os scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/LostAndFoundFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; `app/src/main/kotlin/com/zeny/desktop/app/housekeeping/` (`OccurrencesSource.kt`, `LostAndFoundState.kt`, `LostAndFoundScreen.kt`, `OccurrenceText.kt`, novos); `app/src/main/kotlin/com/zeny/desktop/app/rooms/RoomDiscrepanciesScreen.kt` (a aba); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `core/src/test/...` e `app/src/test/.../housekeeping/`.

**Tamanho:** ~60 min; 9 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Os danos

**Objetivo:** a aba "Danos" lista os danos, abre o detalhe e registra um dano numa UH ou numa área (com o custo estimado); quem gere revisa (valor final, código de lançamento e o vínculo à reserva), cobra na conta aberta da reserva com confirmação, ou dispensa com o motivo.

**Critérios de aceite:**
- `DamageReportsFacadeTest`: `damagesReadEveryPage`; `damageReadsWithItsVersion`; `registerSendsTheCostAsDecimalText` (`estimatedCost` ausente quando vazio; `Money` como texto decimal com ponto); `reviewSendsTheReservationAsGiven` (o `reservationId` presente quando dado, nulo explícito ao retirar); `chargeAndWaiveSendIfMatchAndTheirBody`; `refusalsAreTyped` (os `HOUSEKEEPING_DAMAGE_*` do contrato, `TRANSACTION_CODE_INACTIVE`, `ROUTING_TARGET_CLOSED`, `FOLIO_CLOSED`, `412`, `428`); `toString` sem textos. A fachada entra no `ZenyCore` como `core.damages`.
- Porta: `OccurrencesSource` ganha as leituras e escritas dos danos, `transactionCodes()` (ativos, `CHARGE` ou `PENALTY`), `openFolios(reservationId)` (as abertas da reserva, pela `FoliosFacade.reservationFolios`) e `reservationCode(reservationId)`.
- `DamageReportsStateTest`: `reviewThenChargeLandsOnTheFolio` (critério 3: registrar numa UH ocupada — o vínculo vem da resposta —, revisar com valor e código, cobrar com a conta escolhida e confirmada; o dano fica `CHARGED` com a conta e o lançamento); `chargeBeforeReviewShowsTheRefusal` (critério 4: `HOUSEKEEPING_DAMAGE_NOT_REVIEWED` em pt-BR); `waiveRecordsTheReason` (critério 4: `WAIVED` com o motivo, sem conta nem lançamento); `withoutReservationOnlyWaives` (sem vínculo, sem "Cobrar", com o aviso); `reviewKeepsTheCurrentReservation` (Review Focus 1); `chargeIsSentOnceAndUnknownOutcomeRereads` (Review Focus 2); `moneyFieldsFollowTheContractLimits` (Review Focus 3); `governessRegistersDamagesWithoutManaging` (Review Focus 4: a Governanta, sem `housekeeping.damages.manage`, registra e vê só o que o servidor devolve, sem vínculo nem ações); `staleVersionRereadsTheDamage` (Review Focus 5); `waiveWarnsTheTextIsRecorded` (critério 5); `transactionCodesAreOnlyActiveChargesOrPenalties`; `unknownStatusShowsOther`; `writesAreDisabledInFlight`; `toString` sem textos nem código da reserva.
- Abas: "Danos" com `housekeeping.occurrences.report` ou `housekeeping.damages.manage` (`damagesTabFollowsThePermissions`).
- Telas (`DamageReportsScreenTest`): `hk-tab-damages`, `dm-item-<índice>`, `dm-detail`, `dm-detail-close`, `dm-register`, `dm-register-room`, `dm-register-area`, `dm-register-description`, `dm-register-cost`, `dm-register-submit`, `dm-review`, `dm-review-amount`, `dm-review-code`, `dm-review-unlink`, `dm-review-submit`, `dm-charge`, `dm-charge-folio`, `dm-charge-confirm`, `dm-waive`, `dm-waive-reason`, `dm-waive-submit`, `dm-error`, `dm-refresh`, `dm-empty`, `dm-more`.
- Verificação: grupo do `core` (`--tests '*Damage*'`), do `app` (`--tests '*Damage*' --tests '*Housekeeping*' --tests '*Shell*' --tests '*AppRoot*'`), verdes; os scripts das Global Constraints, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/DamageReportsFacade.kt` (novo), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; `app/src/main/kotlin/com/zeny/desktop/app/housekeeping/` (`DamageReportsState.kt`, `DamageForms.kt` — revisão, cobrança e dispensa —, `DamageReportsScreen.kt`, novos; `OccurrencesSource.kt`, `OccurrenceText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/rooms/RoomDiscrepanciesScreen.kt` (a aba); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `core/src/test/...` e `app/src/test/.../housekeeping/`.

**Tamanho:** ~60 min; 11 arquivos de produção.

**Depende de:** Task 1 (`OccurrencesSource`, `OccurrenceText`, a aba ao lado).

### Task 3: O achado e o dano do seed

**Objetivo:** o seed cria, idempotente, um item achado numa UH vaga e um dano numa UH com hospedagem do seed (vinculado à reserva pelo servidor), para o roteiro do gate mostrar a guarda, a devolução, a revisão e a cobrança.

**Critérios de aceite:**
- `OccurrenceSeeder` (em `seed/housekeeping/`, com a porta no próprio arquivo e o adaptador sobre `seed.core.lostAndFound` e `seed.core.damages`, sem adaptador SDK novo), ligado no corpo do `AdminContext` (sem mudar o construtor), depois das reservas e das hospedagens: o achado "Guarda-chuva preto (demonstração)", guarda "Recepção, armário 1", numa UH vaga do seed; o dano "Mancha no carpete (demonstração)", custo estimado 150.00, numa UH com hospedagem do seed (sem hospedagem, cai para uma UH vaga com `report.warn`, sem falhar); a idempotência pela descrição: antes de criar, lê as listas (todas as páginas) e não cria se já existe registro com a mesma descrição (`occurrenceSeedIsIdempotent`); linha própria no `SeedReport` ("Achados e danos: N criados, M já existiam"), nunca `SeedItem`; `toString` sem textos.
- Verificação: grupo do `demo-seed` (`--tests '*Occurrence*' --tests '*Seed*'`), verde; os scripts das Global Constraints, verdes.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/` (`housekeeping/OccurrenceSeeder.kt`, novo; `DemoSeed.kt`; `data/SeedReport.kt`); testes em `demo-seed/src/test/...`.

**Tamanho:** ~30 min; 3 arquivos de produção.

**Depende de:** Tasks 1 e 2 (`LostAndFoundFacade`, `DamageReportsFacade` no `ZenyCore`).

### Verificação ao vivo (testador de etapa)

O testador de etapa escreve a `LiveOccurrencesCheck` (opt-in por `ZENY_LIVE_HOUSEKEEPING=1`; com `ZENY_LIVE_URL`, `ZENY_LIVE_HOUSEKEEPER_*` e `ZENY_LIVE_RECEPTIONIST_*`/`ZENY_LIVE_VIEWER_*`; credenciais nunca impressas; exige o seed do dia), pelos estados reais: (1) a Governanta registra um item achado numa UH do seed: ele aparece `STORED` na lista; descartar antes do prazo mostra `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` em pt-BR e nada muda (critério 1); (2) a Recepcionista devolve o item com "a quem"; o "a quem" aparece para ela e não para quem só registra (critério 2; se o ambiente não tiver um perfil só de registro, pela leitura da Governanta, que gere achados no modelo, conferir o campo como a fachada o devolve e registrar no relatório); (3) a Governanta registra um dano numa UH ocupada do seed; a Recepcionista o revisa com valor e código de lançamento e cobra: o lançamento aparece na conta da hospedagem lida pela `FoliosFacade` em outra sessão (critério 3); (4) cobrar um dano não revisado mostra `HOUSEKEEPING_DAMAGE_NOT_REVIEWED` em pt-BR; dispensar grava o motivo, e o dano não aparece na conta (critério 4). Ela deixa no ambiente os registros que criou e o lançamento da cobrança (o servidor não os apaga). O orquestrador roda o seed antes e a verificação uma vez, guardando o XML.

## Decisões de desenho (com as alternativas descartadas)

- **Abas "Achados" e "Danos" na Governança**, como a E09 fez com as tarefas; a área não muda de regra. Descartada uma área "Ocorrências" (dividiria a rotina da governança em dois lugares).
- **Duas fachadas, uma por recurso**, no molde das da E09; descartada uma fachada só de ocorrências (passaria de ~400 linhas).
- **O vínculo na revisão: manter ou retirar.** A revisão reenvia o vínculo lido (aviso do servidor e ADR 0016) e oferece "Retirar o vínculo". Trocar por outra reserva hospedada fica fora desta etapa (exigiria a busca de reservas hospedadas na tela do dano); vai às "Decisões para o usuário".
- **A conta da cobrança entre as abertas da reserva vinculada**, pela leitura da M4, com confirmação do valor e da conta; descartado digitar o id da conta.
- **A Camareira fora:** ela tem `housekeeping.occurrences.report` `OWN`, mas não lê UHs nem áreas e não vê a área (ADR 0015); os registros dela vêm do app móvel (origem `OFFLINE`).
- **A Governanta gere os achados:** o servidor dá `housekeeping.lostfound.manage` a ela (o roadmap dizia o contrário); a tela segue as permissões efetivas.
- **O seed idempotente pela descrição**, porque o contrato não tem chave natural para estas ocorrências.

## Interfaces

Produzidas pela Task 1:

```kotlin
// core.facade
data class LostAndFoundItem(val id: String, val roomId: String?, val areaId: String?, val description: String, val storagePlace: String?, val status: String, val source: String, val expired: Boolean, val foundAt: Instant, val returnedTo: String?, val disposalReason: String?, val resolvedAt: Instant?, val version: Long?)   // toString sem textos
data class LostAndFoundRequest(val roomId: String?, val areaId: String?, val description: String, val storagePlace: String?)
class LostAndFoundFacade {
    suspend fun items(expired: Boolean?, cursor: String?, limit: Int): Page<LostAndFoundItem>
    suspend fun item(id: String): LostAndFoundItem
    suspend fun register(input: LostAndFoundRequest): LostAndFoundItem
    suspend fun changeStoragePlace(id: String, version: Long, storagePlace: String): LostAndFoundItem
    suspend fun returnItem(id: String, version: Long, returnedTo: String): LostAndFoundItem
    suspend fun discard(id: String, version: Long, reason: String): LostAndFoundItem
    suspend fun donate(id: String, version: Long, reason: String): LostAndFoundItem
}
// ZenyCore: val lostAndFound: LostAndFoundFacade

// app.housekeeping
interface OccurrencesSource { /* achados: items, item, register, storagePlace, return, discard, donate; locais: roomNumbers, areas */ }
class LostAndFoundState(source: OccurrencesSource, scope: CoroutineScope, permissions: Set<String>)
object OccurrenceText
```

Produzidas pela Task 2:

```kotlin
// core.facade
data class DamageReport(val id: String, val roomId: String?, val areaId: String?, val description: String, val estimatedCost: Money?, val finalAmount: Money?, val transactionCodeId: String?, val reservationId: String?, val folioId: String?, val postingId: String?, val status: String, val source: String, val waiverReason: String?, val occurredAt: Instant, val version: Long?)   // toString sem textos
data class DamageRequest(val roomId: String?, val areaId: String?, val description: String, val estimatedCost: Money?)
data class DamageReview(val finalAmount: Money, val transactionCodeId: String, val reservationId: String?)
class DamageReportsFacade {
    suspend fun damages(cursor: String?, limit: Int): Page<DamageReport>
    suspend fun damage(id: String): DamageReport
    suspend fun register(input: DamageRequest): DamageReport
    suspend fun review(id: String, version: Long, input: DamageReview): DamageReport
    suspend fun charge(id: String, version: Long, folioId: String): DamageReport
    suspend fun waive(id: String, version: Long, reason: String): DamageReport
}
// ZenyCore: val damages: DamageReportsFacade
// OccurrencesSource: + damages, damage, registerDamage, review, charge, waive, transactionCodes, openFolios, reservationCode
class DamageReportsState(source: OccurrencesSource, scope: CoroutineScope, permissions: Set<String>)
```

Produzidas pela Task 3: `OccurrenceSeeder` (com a porta `OccurrenceGateway` no próprio arquivo).
