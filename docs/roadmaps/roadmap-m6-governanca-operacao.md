# Roadmap — M6 Governança e operação

> Arquivo: `docs/roadmaps/roadmap-m6-governanca-operacao.md` · branch de execução: `roadmap/m6-governanca-operacao` · criado em 2026-11-10 · última revisão 2026-11-29

> **Pré-requisito:** a etapa E05 ("Gate do marco M5") de `docs/roadmaps/roadmap-m5-hospedes-empresas.md` está `#concluida`, ou conta como concluída pela regra 7 do README (desde 2026-11-26, aguardando o Windows). Se a `main` do servidor avançou desde a fixação, rode antes a rodada do M0 (`docs/roadmaps/README.md`, regra 3). A rodada 5 (análise de 2026-11-26) trouxe o resto do M6 do servidor: este marco começa depois da M0 E05, que fixa `c942a356df5f`.

## Recorte de inauguração (03/12/2026)

Decisão de prazo do usuário em 2026-11-27: um hotel real começa a usar o sistema em **2026-12-03 (quinta)**, com o servidor na VPS por HTTPS. Para a inauguração, o M6 encerrava com **E01 a E06, E08, E09 e E11 `#concluida`**, e E10, E12, E13, E14 e o gate E07 ficavam para depois. Desde 2026-11-28 (extensão do recorte, decisão do usuário), E13, E14 e E12 formam uma **segunda leva antes de 03/12**. A E10 e o gate E07 continuam para depois da inauguração, com as tags inalteradas (a E10 segue `#bloqueada` pela N7; ver o bloqueio dela).

- **Integração da primeira leva:** a branch `roadmap/m6-governanca-operacao` foi integrada na `main` em 2026-11-28 (quarto lote, sem etapa; o terceiro registrou a integração, mas o merge não chegou à `main`), com o recorte do M7 (`docs/roadmaps/roadmap-m7-gestao-cadastros.md`).
- **Segunda leva antes de 03/12 (extensão de 2026-11-28), nesta ordem:**
  1. **E13 (relatórios operacionais e arquivo do fechamento):** o painel do dia e os relatórios são o que o hotel usa desde o primeiro dia, e o PDF do dia fechado fica arquivado. O risco dela continua na H5 (o SDK gera `HttpResponseTyped<Any>` nas respostas CSV e XLSX, M0 E05).
  2. **E14 (hora prevista de chegada):** etapa pequena; o servidor já guarda a hora, e a M0 E05 garante que a alteração não a apaga.
  3. **E12 (ordens de serviço da manutenção):** a manutenção do hotel em operação, com o bloqueio da UH em OOO/OOS.

  Dependências conferidas em 2026-11-28: as três não têm dependência dentro deste roadmap e só exigem o servidor fixado em `c942a356df5f` ou depois (M0 E05), que é o pin atual (a M0 E05 conta como concluída pela regra 7). Nenhuma depende de pedido ao servidor: os pedidos abertos em `docs/pedidos-servidor.md` (PF-01 a PF-08) não citam as três. A E10 segue fora, bloqueada pela N7, e o gate E07 também, porque depende da E10. Linha de corte e entrega da build são as do recorte do M7: o que não estiver `#concluida` até a noite de qua 02/12 fica para depois da inauguração, e nenhuma etapa começa depois disso.
- **Validação no Windows:** sai do gate E07 e passa ao roteiro de inauguração da M7 E16, executado pelo usuário a partir das 12:00 de 03/12, depois da implantação (`docs/roadmaps/README.md`, regra 9). As etapas da segunda leva não mudam esse roteiro: a validação delas no Windows vai para a lista "Validações acumuladas no Windows" do README e para o gate E07, depois da inauguração.
- **Depois da inauguração:** as etapas restantes seguem este protocolo, a partir da `main` atualizada.
- **Tag de inauguração:** a build de 03/12 sai da tag anotada local `inauguracao-2026-12-03`, não da `main` (decisão do usuário em 2026-11-28). O orquestrador que fechar a última etapa pendente do conjunto formado pelo recorte do M7 e pela segunda leva do M6 cria a tag no merge dela na `main` (`git tag -a inauguracao-2026-12-03 -m ...`, sem push) e a registra no handoff. O que entra na `main` depois da tag vai à VPS numa atualização posterior. Correção para a build depois da tag vai numa branch `hotfix/inauguracao` criada da tag, com a tag movida para o merge dela e merge de volta na `main`.

## Como usar

Inicie uma sessão limpa do Claude Code na raiz do repositório com `claude --agent orquestrador` e cole o "Prompt de execução". Ele executa 1 etapa (2, se você for ficar longe) na branch `roadmap/m6-governanca-operacao`, cada uma planejada pelo plugin superpowers e executada pelas souls (subagentes do Second Brain), e para para revisão. No fim do lote, o orquestrador integra a branch na `main` com merge local e deixa pronto o `git push origin main`, que fica com você. Para não parar em cada pedido de permissão, libere antes os comandos de build/teste do projeto nas permissões do Claude Code.

## Objetivo

O desktop passa a fazer tudo o que o mobile fará na governança, e mais (decisão do usuário: o desktop é superconjunto do mobile). A governanta e o gerente podem:

- mudar o status de governança das UHs no mapa e registrar observações e sinalizações;
- abrir e liberar OOO/OOS com aprovação;
- ver o histórico e as divergências;
- executar checklists com respostas e fotos, e ver os relatórios de conformidade;
- ver as tarefas de governança do dia, distribuí-las entre as camareiras, executá-las e inspecioná-las, e registrar e tratar achados e danos. A Recepção consulta as tarefas, solicita a avulsa, gere os achados e cobra os danos. A Camareira fica no mobile ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md)).

Todos os usuários ganham o painel de notificações com contador em tempo real e as preferências. A escala do dia aparece para consulta. O gerente vê as pendências, acompanha e dispara o fechamento do dia.

Desde a rodada 5 do M0 (servidor em `c942a356df5f`), o marco cobre também a operação do servidor:

- as ordens de serviço da manutenção, com o bloqueio da UH;
- os relatórios operacionais e o painel do dia, com a exportação em CSV e XLSX;
- o arquivo do PDF do dia que o fechamento grava;
- a hora prevista de chegada nas telas da reserva.

## Contexto confirmado

- **Base:** M1 a M5, inclusive o mapa de UHs ao vivo (M1 E06) e o upload de anexos (M5 E01).
- **Operações do contrato** (`api/openapi.yaml`, commit fixado):
  - **UHs:**
    - `POST /api/v1/rooms/{id}/housekeeping-status`, `/housekeeping-observations` e `/service-flag`;
    - `GET /api/v1/rooms/{id}/status-history`;
    - `GET /api/v1/rooms/discrepancies`.
  - **OOO/OOS:**
    - `GET /api/v1/out-of-order`;
    - `POST /api/v1/rooms/{id}/out-of-order`;
    - `GET`/`PUT /api/v1/rooms/{id}/out-of-order/{periodId}`;
    - `POST /api/v1/rooms/{id}/out-of-order/{periodId}/release`.
  - **checklists:**
    - execuções: `GET`/`POST /api/v1/checklist-executions`, `GET /api/v1/checklist-executions/{id}`;
    - ciclo da execução: `POST /api/v1/checklist-executions/{id}/start` e `/complete`, `PUT /api/v1/checklist-executions/{id}/answers`;
    - relatórios: `GET /api/v1/checklist-reports/compliance`, `/failed-items` e `/location-history`.
  - **notificações:**
    - `GET /api/v1/notifications`, `/unread-count` e `/{id}`;
    - `POST /api/v1/notifications/{id}/read` e `/read-all`;
    - `GET`/`PUT /api/v1/notification-preferences`.
  - **escala:** `GET /api/v1/schedule`, `GET /api/v1/shifts` e `GET /api/v1/employees`.
  - **tempo real:** tópicos SSE `rooms` e `notifications` (ARCHITECTURE §10 do servidor; `notifications` é pessoal).
  - **fechamento do dia** (desde o pin `57eb5fac5b8a`, M6 E10 do servidor):
    - consultas, com `endofday.runs.read`, que o Gerente, o Recepcionista e o Financeiro têm no modelo: `GET /api/v1/end-of-day/runs`, `/{id}` e `/{id}/issues`;
    - ações: `POST /api/v1/end-of-day/runs` e `POST /api/v1/end-of-day/runs/{id}/resume`, com `Idempotency-Key` e `endofday.runs.execute` ou aprovação de superior (ações `endofday.run.start` e `endofday.run.resume`); respondem `201`/`200` com a execução no estado em que estiver (`RUNNING`, `FAILED` ou `COMPLETED`);
    - tópico SSE `end-of-day`, com o evento `endofday.run`;
    - avisos `notifications.end-of-day-pending` no painel.
    - **No pin `57eb5fac5b8a` o motor não tem etapas** (a M6 E11 do servidor está `#pendente`): o disparo manual responde `409 END_OF_DAY_NOT_CONFIGURED`, o automático registra `NO_STEPS` e a data operacional não avança.
    - **Desde o pin `5e06f16d51ff` (M0 E03), o motor tem as 8 etapas da M6 E11 do servidor**, nesta ordem:
      - `no-show` (as confirmadas com chegada pendente viram `NO_SHOW`, com a multa da política copiada na reserva, e a UH é solta);
      - `pending-departures` (a saída pendente vira pendência, sem check-out automático);
      - `room-charges` (diárias, pacotes e taxas, uma vez por reserva e noite);
      - `block-release` e `provisional-expiry`;
      - `card-pre-authorizations` (`NOT_APPLICABLE` até o M7 do servidor);
      - `occupied-rooms-dirty`;
      - `advance-business-date`, por último.

      O automático fecha a data às 03:00 do dia seguinte, o `endOfDayTime` padrão (regra 5 do README).
    - **Desde o pin `c942a356df5f` (M0 E05), o motor tem 11 etapas** (M6 E13 e E23 do servidor). Antes do avanço da data entram:
      - `daily-statistics` (800), o snapshot do dia, sem endpoint;
      - `end-of-day-reports` (900), que arquiva o PDF `DAY_REPORT`;
      - `end-of-day-pending` (950), que grava uma pendência por item, com os tipos `FOLIO_OPEN_BALANCE`, `CASHIER_SHIFT_OPEN`, `FNRH_SUBMISSION_PENDING` e `RECEIPT_UNALLOCATED`.

      A mensagem sai como `"<kind>: <detail>"`, só com número, código e situação. Uma falha deixa a execução `FAILED` e retomável, com a data parada.
    - **Pendências antes de fechar:** `GET /api/v1/reports/end-of-day-pending`, com `reporting.pending.read` e sem parâmetro de data. Traz quatro listas obrigatórias: `folios`, `cashierShifts`, `fnrhSubmissions` e `receiptRequests` (os Pix confirmados "a alocar"). Também sai em `…/csv` e `…/xlsx`.
- **Manutenção** (desde o pin `c942a356df5f`, M0 E05; M6 E07 e E08 do servidor, tag `maintenance`):
  - **OS:** `GET`/`POST /api/v1/work-orders` (cursor e filtros), `GET`/`PUT …/{id}` (`If-Match`), as ações `start`, `hold`, `resume`, `complete` e `cancel` (`If-Match`) e as observações `POST …/{id}/notes`;
  - **anexos:** `POST …/{id}/attachments` e `…/attachments/{fileId}/detach`, com as finalidades `maintenance.work-order-photo` (JPEG e PNG) e `maintenance.work-order-document` (PDF), até 10 MB;
  - **bloqueio da UH:** `POST …/{id}/room-block`, com OOO (aprovação de superior pelo `X-Approval-Token`) ou OOS. Concluir libera sem aprovação, e cancelar com bloqueio vigente pede a do `rooms`;
  - **permissões:** `maintenance.workorders.read`, `.request` e `.manage`. Nos modelos, o Gerente e a Manutenção têm as três com `ALL`, e a Governanta e a Recepção, `request` e `read`;
  - **avisos:** `notifications.urgent-work-order` a quem tem `manage`, ao abrir ou subir uma OS para `URGENT`;
  - a OS aberta por um item de checklist (origem `CHECKLIST`) e os comandos offline `maintenance.*` são do servidor e do app da manutenção.

  Fonte: capturas do brain `ZenyHotelManager - atualização m6-operacao-fechamento` E07 e E08.
- **Relatórios e arquivo** (desde o pin `c942a356df5f`; M6 E09 e E23 do servidor, tag `reporting`):
  - `GET /api/v1/reports/day-panel` (`days`), `/housekeeping` e `/maintenance` (período), cada um em JSON, `…/csv` (UTF-8 com BOM) e `…/xlsx` (`Cache-Control: no-store`). Erro sai sempre em `application/problem+json`;
  - `GET /api/v1/reports/archive?date=`: tipo, `fileId` e criação dos PDFs arquivados pelo fechamento. O download é pela URL do `files` (`GET /api/v1/files/{id}/download-url`), com trilha;
  - permissões `reporting.dashboard.read`, `.housekeeping.read`, `.maintenance.read`, `.pending.read` e `.archive.read`. O arquivo é do Gerente e do Financeiro.

  Fonte: capturas E09, E13 e E23 do servidor e as seções 11 e 12 do roteiro do M6 no `docker/gate/README.md` dele.
- **Hora prevista de chegada** (desde o pin `c942a356df5f`; M6 E22 do servidor): `expectedArrivalTime` (`time-local`, anulável) na criação (`POST /api/v1/bookings`, por reserva), na alteração (`PUT /api/v1/reservations/{id}`, que substitui: ausente ou nula apaga) e nas respostas da reserva e do histórico, como `"HH:mm:ss"`. O pick-up, a rooming list e o walk-in não a levam. A sugestão do plano de governança considera a hora.
- **Tarefas de governança** (desde o pin `8c563cda0575`, M0 E04; M6 E01 a E06 e E19 do servidor, tag `housekeeping`):
  - **tarefas:**
    - `GET /api/v1/housekeeping-tasks` (as da data, por padrão a data operacional, primeiro as UHs com chegada) e `GET /api/v1/housekeeping-tasks/{id}`;
    - `POST /api/v1/housekeeping-tasks`, a tarefa avulsa numa UH ou numa área.
  - **plano do dia:**
    - `GET /api/v1/assignment-plans/{date}`;
    - `POST …/{date}/suggest`, `PATCH /api/v1/assignment-plans/{date}` (o primeiro `PATCH` do contrato) e `POST …/{date}/publish`, todos com `If-Match`.
  - **execução:** `POST /api/v1/housekeeping-tasks/{id}/start`, `/pause`, `/resume`, `/refuse`, `/retry` e `/complete`, com `If-Match`. A conclusão leva as respostas do checklist da tarefa e conclui o checklist na mesma transação.
  - **inspeção:**
    - `POST /api/v1/housekeeping-tasks/{id}/inspection/start` e `/inspection/complete`, com `If-Match`;
    - `POST /api/v1/room-inspections`, a inspeção voluntária, que só aprova.
  - **achados e perdidos:**
    - `GET`/`POST /api/v1/lost-and-found-items` e `GET …/{id}`;
    - `PUT …/{id}/storage-place`;
    - `POST …/{id}/return`, `/discard` e `/donate`. Descartar e doar só valem depois do prazo de guarda.
  - **danos:**
    - `GET`/`POST /api/v1/damage-reports` e `GET …/{id}`;
    - `POST …/{id}/review`, `/charge` e `/waive`. A cobrança lança na conta aberta da reserva vinculada.
  - **permissões e papéis:** os modelos estão no [ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md). Resumo:
    - a Governanta e o Gerente distribuem, executam e inspecionam;
    - a Recepção consulta, solicita a avulsa, gere os achados e cobra os danos;
    - a Camareira (`OWN`) não lê as tarefas online e fica fora das tarefas no desktop (decisão do usuário, ADR 0015).
  - **tempo real:** o tópico SSE `housekeeping` exige `housekeeping.tasks.read`. Ele leva `housekeeping.assignment-plan` (só na publicação) e `housekeeping.task` (a cada transição e inspeção, com o `id` e a versão, sem dado de hóspede).
  - **avisos no painel:** `notifications.task-assigned` (à camareira, na publicação), `notifications.room-released` (UH que ficou pronta, a quem tem `housekeeping.tasks.read`), `notifications.inspection-rejected`, `housekeeping.task-conflict` e `housekeeping.lost-found-expired`.
  - **geração das tarefas:**
    - o check-out e a troca de UH geram a tarefa de saída;
    - a virada da data operacional gera as do dia (permanência, pré-chegada, faxinas programadas);
    - num banco recém-criado, só há tarefas depois de um check-out, de uma troca de UH, de uma avulsa ou de um fechamento.

    A migração do servidor cria os seis tipos de limpeza da SPEC. A configuração deles é da M7 E13.
  - **regras que a tela mostra:**
    - a conclusão leva a UH a Limpa, e a inspeção aprovada a Inspecionada;
    - a inspeção reprovada leva a UH a Suja e a tarefa a `REJECTED`, para refazer;
    - a recusa por "não perturbe" numa UH ocupada liga o sinal na UH, e numa UH vaga é aceita com `200`;
    - a tarefa alheia com `OWN` e a inexistente dão o mesmo `403`.

  Fontes: ARCHITECTURE §6.2, §7, §9 e §10 do servidor; capturas do brain `ZenyHotelManager - atualização m6-operacao-fechamento` E01 a E06, E19 e "fim do lote E20-E06".
- **Regras do servidor:**
  - OOO com aprovação de superior, refletido na disponibilidade e na marca de realocação;
  - OOO recusado em UH ocupada;
  - fotos de checklist reencodadas sem EXIF/GPS;
  - uma execução concluída uma vez, mesmo com reenvio.

  Detalhes nas notas do brain `ZenyHotelManager - Módulo rooms`, `ZenyHotelManager - Módulo checklists`, `ZenyHotelManager - Módulo notifications` e `ZenyHotelManager - Módulos hotel e staff`, e no gate do M2 do servidor.
- **Fora do desktop:** o fluxo offline (`/api/v1/sync/*`) é do app mobile (ARCHITECTURE §9). O desktop exige conexão.
- **Design:** [`docs/superpowers/specs/2026-11-10-front-desktop-design.md`](../superpowers/specs/2026-11-10-front-desktop-design.md), §1, §2 e §7.

## Escopo

**Incluído:**

- ações de governança nas UHs;
- OOO/OOS;
- histórico e divergências;
- execução de checklists;
- relatórios de checklist;
- notificações e preferências;
- escala do dia (consulta);
- fechamento do dia (E08, desbloqueada pela rodada 3 do M0: as etapas do fechamento estão no pin `5e06f16d51ff`);
- tarefas de governança: lista do dia, avulsa e distribuição (E09), execução e inspeção (E10), achados e perdidos e danos (E11), que chegaram na rodada 4 do M0;
- da rodada 5 do M0: as pendências antes do fechamento (E08), as ordens de serviço da manutenção (E12), os relatórios operacionais com a exportação e o arquivo do fechamento (E13) e a hora prevista de chegada (E14);
- seed ampliado;
- roteiro do M6.

**Fora de escopo:**

- modelos e rotinas de checklist, cadastro de pessoal e montagem da escala (M7);
- configuração da governança (tipos de limpeza com créditos e faxinas programadas), na M7 E13;
- a visão da Camareira sobre as próprias tarefas, que o servidor entrega só pela sincronização offline ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md));
- o app offline da manutenção (comandos `maintenance.*` e a fonte `maintenance-work-orders` do `sync`);
- o snapshot diário do fechamento, que não tem endpoint (os indicadores são do M10 do servidor);
- alocar um Pix "a alocar" e os provedores de pagamento (M7 E15 e E14). A E08 só mostra a pendência;
- a fila de envio à FNRH (M7 E10), embora as falhas dela cheguem ao painel desta E05 como `notifications.integration-failure`;
- sincronização offline;
- push (FCM), que é do mobile.

## Restrições e invariantes

- **Regras transversais do design §6.2:**
  - nada de JSON ou `code` cru;
  - enum extensível tolerado;
  - uma `Idempotency-Key` por intenção;
  - `ETag` e `If-Match` com `412` tratado;
  - permissões efetivas, com o servidor decidindo.
- **Aprovação de superior:** ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1.
- **Escritas** (desde o pin `8c563cda0575`):
  - campo com valor padrão no servidor vai sempre explícito ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md));
  - numa alteração por substituição (`PUT`), todo campo que a tela não edita vai com o valor lido, inclusive os anuláveis sem padrão ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md));
  - "sem valor" é campo ausente ou `null`, nunca `""` (a entrada estrita da M6 E20 do servidor);
  - `409 CONCURRENT_UPDATE` mostra a mensagem do catálogo, sem repetição automática.
- **Fotos:** o app envia o arquivo escolhido e não guarda cópia. A remoção de metadados é do servidor.
- **Arquivos no disco:** exportação em CSV ou XLSX e PDF do arquivo só vão para o disco por "Salvar como…", ação explícita do usuário, com o destino escolhido por ele, sem arquivo temporário ([ADR 0009](../adr/0009-documentos-pdf-e-impressao.md), item 2).
- **Notificações:** o painel mostra só as do usuário logado, e o contador vem do servidor.
- **Servidor:** é só leitura, e o commit fixado não muda no marco.
- **Idioma:** a UI fica em pt-BR; o código, em inglês.

## Hipóteses e decisões em aberto

| # | Hipótese ou decisão | Impacto se errada / sem decisão | Etapa afetada |
|---|---|---|---|
| H1 | Pelo desktop, o seed consegue criar modelos de checklist publicados e uma rotina, usando a API de modelos que o front só ganha no M7 | O roteiro do M6 usa uma execução avulsa de um modelo criado por `curl` | E03 |
| H2 | Alguma operação do contrato já dispara notificações para o painel (por exemplo, a diferença de caixa do M4) | O roteiro mostra o painel vazio e o contador zerado; a demonstração fica para depois | E05 |
| H3 | Na rodada do M0 que vier antes deste marco, o servidor já terá a M6 E11 dele (as etapas do fechamento e o avanço da data) | A E08 continua `#bloqueada`, e essa análise do M0 decide entre esperar ou tirar a E08 das dependências do gate, registrando no histórico | E08 — **confirmada (2026-11-15)** pela análise da rodada 3 do M0: a `main` do servidor em `5e06f16d51ff` tem a M6 E11 dele `#concluida`, e a M0 E03 fixa esse commit. A E08 passou a `#pendente` |
| H4 | O seed consegue pôr camareiras escaladas na data operacional (funcionários, turnos e escala pelas operações de `staff`), para a distribuição ter a quem atribuir. A distribuição recusa colaborador não escalado na data (`422 ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED`) | A sugestão deixa as tarefas sem camareira, e o roteiro mostra a publicação sem atribuição | E09, E07 — **confirmada (2026-11-27)** pela E09: contra o seed (escala da E06), a sugestão, a troca de camareira e a publicação deixaram as tarefas `ASSIGNED` com a camareira e a posição (`LiveHousekeepingTasksCheck`) |
| H5 | O ogen gera as respostas `text/csv` e XLSX com acesso aos bytes do corpo, que o `core` entrega à tela sem conversão. A M0 E05 registra o tipo gerado | Sem os bytes, a exportação precisa de outra decisão de arquitetura (ADR 0007), e a E13 se bloqueia nesse trecho | E13 — **confirmada (2026-11-28)** pela E13: o tipo gerado é `HttpResponseTyped<Any>`, mas as variantes `prepare*` do `ReportingApi` dão os bytes pelo `ApiExecutor.executeBytes`, como nos PDFs, sem código à mão no `sdk` |
| H6 | O seed consegue criar um usuário com o modelo Manutenção e uma OS, pelas operações de `users` e `work-orders` | O roteiro faz as ações da OS como Gerente, que tem as mesmas permissões | E12, E07 — **não confirmada (2026-11-29)** pela E12: o seed não ganhou o usuário (exigiria um segredo novo), e o roteiro faz a gestão como Gerente. A E12 achou que o modelo Manutenção não lê as UHs (PF-10 e a entrevista no handoff da E12) |

## Definição global de pronto

- [ ] Comandos oficiais de build, teste e lint verdes.
- [ ] `smokeTest` verde contra o ambiente recriado.
- [ ] Roteiro `docs/demo/roteiro-m6.md`, acumulando os anteriores, executado pelo usuário no Windows.
- [ ] Nenhuma etapa depende de pedido ao servidor.

## Protocolo de execução

Vale para toda execução deste roadmap. O planejamento e a execução de cada etapa são feitos pelo plugin superpowers; este protocolo diz como encadear as etapas e manter o roadmap em dia.

**Papéis**

| Papel | Soul | Usa |
|---|---|---|
| Orquestrador | `orquestrador` (a sessão principal, iniciada com `claude --agent orquestrador`) | este protocolo; atualiza tags e handoffs; roda a verificação mecânica dos testes |
| Planejador | `orquestrador` | `superpowers:writing-plans` |
| Implementador | `desenvolvedor` (sonnet), um subagente por fatia do plano, em série | `superpowers:subagent-driven-development`, prompt implementer |
| Testador | `testador` (sonnet), uma vez por etapa, no fim, só quando o plano lista `Riscos:` | testes, sem tocar em código de produção |
| Revisor de plano | `revisor-arquitetura` (opus), uma rodada, só nas etapas que criam ou contrariam ADR, mudam fronteira de módulo ou trazem peça nova de runtime | revisão do plano antes da execução |
| Revisor final | `revisor-seguranca` (opus), uma vez por etapa | revisão final da `subagent-driven-development` |
| Captura no brain | `brain-escriba` (sonnet) | publica a captura de atualização em `00 Inbox/` |

Souls: este protocolo exige `orquestrador`, `desenvolvedor`, `testador`, `revisor-seguranca` e `revisor-arquitetura`. Não há fallback: se a sessão não roda como `orquestrador` ou alguma dessas souls não está instalada, pare e diga ao usuário para configurar a máquina (skill `configurar-maquina`) ou iniciar com `claude --agent orquestrador`. O caminho inline (`superpowers:executing-plans`) não vale aqui.

**Branch**

- Toda execução acontece no worktree/branch `roadmap/m6-governanca-operacao`, criado ou retomado com `superpowers:using-git-worktrees`. Nunca execute na branch principal.
- Se a branch já existir com trabalho não integrado, continue nela. Se o lote anterior já foi integrado, crie a branch de novo a partir da `main` atualizada.
- Este roadmap é atualizado dentro da branch: tags e handoffs viajam com o código.

**Pré-voo do servidor**

Antes de escolher a etapa, rode `tools/server-drift.sh` e registre o resultado no relatório do lote:

- igual: siga;
- só acréscimos: siga, sem trocar o commit fixado;
- breaking change em operação usada pelo front: pare e recomende a rodada do M0.

O repositório do servidor é só leitura.

**Por etapa**

1. **Escolha:** a primeira etapa, na ordem do documento, marcada `#pendente` e com todas as dependências `#concluida`. Etapas `#bloqueada` e as que dependem delas ficam para trás. Enquanto valer o recorte de inauguração (seção "Recorte de inauguração (03/12/2026)"), vale a ordem da segunda leva do recorte (E13, E14, E12), não a do documento: a primeira delas `#pendente` com as dependências atendidas. A E10 (`#bloqueada` pela N7) e o gate E07 não são elegíveis até a inauguração; sem etapa da segunda leva elegível, o lote só integra a branch.
2. **Conferência:** leia a seção da etapa, os handoffs das dependências e o código que eles citam. Se o código divergiu do que a etapa supõe, pare e relate.
3. **Início:** troque a tag para `#em-andamento` (índice e título).
4. **Plano:** use `superpowers:writing-plans`. A spec é a seção desta etapa mais o design citado em "Contexto confirmado"; as "Restrições e invariantes" entram como Global Constraints. Salve em `docs/superpowers/plans/AAAA-MM-DD-m6-governanca-operacao-eNN.md`. O plano é o contrato da etapa, em fatias, e passa pela revisão de arquitetura (`revisor-arquitetura`, uma rodada) só quando a etapa cria ou contraria ADR, muda fronteira de módulo ou traz peça nova de runtime; as regras (forma do contrato, veredito, seção no plano) vivem só no `orquestrador`. A execução já está definida (abaixo): não pergunte ao usuário o método, apenas siga.
5. **Execução:** use `superpowers:subagent-driven-development` com esse plano, executado pelas souls conforme o ciclo da etapa (fatias em série, sem revisão por fatia, testador de etapa só quando o plano lista `Riscos:`, uma rodada de correção no fim), a verificação mecânica dos testes e a revisão final da etapa definidos no `orquestrador` (as regras de encaixe vivem só nele). Não invoque `superpowers:finishing-a-development-branch` ao fim da etapa: ele roda uma vez, no fim do lote.
6. **Fechamento:** publique a captura de atualização do brain, se o bloco "Second Brain" se aplica. Marque `#concluida` (índice e título) só com a revisão final limpa e cada critério de aceite verificado com evidência. Diante de impedimento real, marque `#bloqueada` e preencha "Bloqueios" com causa, evidência, impacto e ação de desbloqueio. Preencha "Evidências e handoff". Rulings do ledger que mudam contrato, escopo, segurança, dados ou algo caro de desfazer vão para "Decisões para o usuário".

**Second Brain**

Vale se o `CLAUDE.md` tiver a seção "Conhecimento do projeto no Second Brain"; senão, ignore este bloco.

- O contexto da sessão precisa trazer a linha `BRAIN: carregado (ZenyHotelManager-DesktopFront)`, injetada pelo hook. Sem ela, pare e relate.
- Na conferência de cada etapa, leia as notas de tema do brain ligadas a ela e as capturas pendentes do projeto que tratem do assunto: são a referência técnica do projeto.
- No fechamento de cada etapa que mudou algo descrito no brain (inclusive o estado do roadmap), o orquestrador manda o `brain-escriba` publicar em `00 Inbox/` do vault a captura `ZenyHotelManager-DesktopFront - atualização m6-governanca-operacao Eyy`, com o texto novo ou alterado de cada nota afetada e qual nota ele substitui ou complementa; o contrato de agente externo do vault fica com o `brain-escriba`. Nunca edite notas do brain nem registre referência técnica no `CLAUDE.md`.
- Pedido ao servidor (lacuna na API encontrada durante uma etapa): registre `PF-NN` em `docs/pedidos-servidor.md` e mande o `brain-escriba` publicar a captura `ZenyHotelManager - pedido do front PF-NN` seguida do título, conforme o design §8.

**Paradas**

Qualquer outra necessidade de intervenção é decidida pelo orquestrador pela opção recomendada, depois de avaliar prós e contras, com a ruling registrada; só decisão de arquitetura ou system design espera o usuário (regras em "Decisões" do `orquestrador`). O lote para ao concluir uma etapa com **Revisão humana: sim**, diante de decisão de arquitetura sem a qual nada mais anda, nas paradas que ficam com o usuário (push, deploy, publicação, instalação na máquina, apagar trabalho fora da etapa, segredo exposto), quando não resta etapa elegível e ao atingir o limite de etapas do prompt. Etapa que fica `#bloqueada` não para o lote: o orquestrador segue para a próxima elegível que não depende dela.

**Fim do lote**

1. Use `superpowers:finishing-a-development-branch` com a integração já decidida: merge local na `main`, conforme o passo de fechamento do `orquestrador` (branch atualizada e com gate verde, `merge --no-ff`, repositório limpo e pronto para o próximo orquestrador). Push e deploy ficam com o usuário: o relatório termina com o comando `git push origin main` pronto.
2. Liste as "Decisões para o usuário" acumuladas, que já foram tomadas pela opção recomendada, com prós e contras, para revisão. As de arquitetura que esperam o usuário vão como entrevista: perguntas de múltipla escolha, cada uma com uma opção recomendada e justificada (no Claude Code, `AskUserQuestion` com a recomendada em primeiro lugar e o rótulo "(Recomendado)"). Registre as respostas no handoff das etapas e em "Hipóteses e decisões em aberto".

## Prompt de execução

```text
Execute o roadmap docs/roadmaps/roadmap-m6-governanca-operacao.md deste repositório seguindo a seção "Protocolo de execução" dele, com o plugin superpowers.

Limite desta execução: no máximo 1 etapa concluída (suba para 2 só quando for ficar longe; cada etapa a mais na mesma sessão custa bem mais tokens).

1. Confira a pré-condição do protocolo: esta sessão roda como orquestrador e as souls desenvolvedor, testador, revisor-seguranca e revisor-arquitetura estão disponíveis; se não, pare e diga como resolver. Leia CLAUDE.md (e AGENTS.md, se existir), docs/roadmaps/README.md e, no roadmap, o cabeçalho inteiro, o pré-requisito, o protocolo e o índice. Se o CLAUDE.md exigir o Second Brain, confira a linha BRAIN: carregado no contexto e leia o hub. Rode git status e git branch -a.
2. Se alguma etapa estiver #em-andamento, retome-a a partir do ledger do superpowers e do handoff; não recomece tarefas já commitadas.
3. Crie ou retome o worktree/branch roadmap/m6-governanca-operacao com superpowers:using-git-worktrees. Não trabalhe na branch principal.
4. Rode o pré-voo do servidor (tools/server-drift.sh) e siga a regra do protocolo.
5. Repita, uma etapa por vez: escolha a próxima etapa elegível, marque #em-andamento, planeje com superpowers:writing-plans (spec = seção da etapa + design citado), execute com superpowers:subagent-driven-development, feche a etapa e preencha o handoff conforme o protocolo.
6. Pare nas paradas do protocolo ou ao atingir o limite.
7. No fim, rode superpowers:finishing-a-development-branch com merge local na main, conforme o fechamento do orquestrador: tudo commitado, pronto para git push origin main e o repositório pronto para o próximo orquestrador. Depois, liste as decisões tomadas e apresente como entrevista com opção recomendada só as de arquitetura que esperam por mim.

O repositório do servidor (/home/caio/repos/ZenyHotelManager) é só leitura: nunca escreva nele. Qualquer necessidade de intervenção: escolha a opção recomendada depois de uma avaliação crítica dos prós e contras e registre a ruling; intervenção humana só para decisão de arquitetura ou system design. Nunca faça push ou deploy. Não altere tags de etapas que não executou.

Ao parar, responda com: etapas concluídas e o resultado da revisão final de cada uma, a etapa atual e seu estado, o motivo da parada, as etapas #bloqueada com a ação de desbloqueio, o resultado do pré-voo, a branch e os commits do lote e o próximo passo sugerido.
```

## Índice de etapas

O marco tem 14 etapas, acima da referência de 12, e o índice as agrupa em blocos. A divisão em dois arquivos ficou para o usuário decidir (histórico de 2026-11-26); em 2026-12-03 ele decidiu manter um arquivo só.

**Bloco A — Mapa, checklists, notificações e escala**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E01 | Governança no mapa de UHs | #concluida | — | Status de governança, observações, sinalização, histórico e divergências |
| E02 | OOO e OOS | #concluida | E01 | Lista, abertura, edição e liberação com aprovação |
| E03 | Execução de checklists | #concluida | — | Execuções pendentes e avulsas, respostas, fotos e conclusão |
| E04 | Relatórios de checklist | #concluida | E03 | Conformidade por modelo, itens mais reprovados e histórico por local |
| E05 | Notificações | #concluida | — | Painel, contador ao vivo, marcar como lida e preferências |
| E06 | Escala do dia | #concluida | — | Consulta da escala, dos turnos e de quem está trabalhando hoje |

**Bloco B — Fechamento do dia e tarefas de governança**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E08 | Fechamento do dia | #concluida | — | Pendências antes de fechar (com o Pix a alocar), execuções do fechamento com as 11 etapas e as pendências, disparo manual com aprovação, retomada e andamento ao vivo |
| E09 | Tarefas do dia e distribuição | #concluida | — | Lista das tarefas por data, tarefa avulsa, plano do dia sugerido, ajustado e publicado, tópico `housekeeping` |
| E10 | Execução e inspeção das tarefas | #concluida | E09, E03 | Iniciar, pausar, retomar, recusar, tentar de novo e concluir com checklist; inspeção da tarefa e voluntária |
| E11 | Achados e perdidos e danos | #concluida | E09 | Registro, guarda, devolução, descarte e doação dos achados; revisão, cobrança na conta e dispensa dos danos |

**Bloco C — Manutenção, relatórios e hora prevista (rodada 5 do M0)**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E12 | Ordens de serviço da manutenção | #concluida | — | Lista, abertura, edição, ações, observações e anexos da OS; bloqueio da UH em OOO/OOS com aprovação |
| E13 | Relatórios operacionais e arquivo do fechamento | #concluida | — | Painel do dia, relatórios de governança e de manutenção, exportação em CSV e XLSX e o PDF do dia arquivado |
| E14 | Hora prevista de chegada | #concluida | — | A hora na nova reserva, na alteração e no detalhe da reserva |

**Gate**

| ID | Etapa | Estado | Dependências | Entrega principal |
|---|---|---|---|---|
| E07 | Gate do marco M6 | #em-andamento | E02, E04, E05, E06, E08, E10, E11, E12, E13, E14 | Seed ampliado, roteiro do M6 e definição de pronto verificada |

---

## E01 — Governança no mapa de UHs — #concluida

**Objetivo:** no mapa de UHs (M1), a governanta muda o status de governança de uma UH, registra observações e marca ou desmarca a sinalização de serviço. No painel lateral ela vê o histórico de status, e numa aba própria vê as divergências entre governança e recepção. As mudanças aparecem em tempo real nos outros clientes.

**Por que agora:** transforma o mapa só de leitura no centro da operação.

**Dependências:** nenhuma dentro deste roadmap (exige o gate do M5).

**Escopo:**

- Ações sobre a UH: `POST /api/v1/rooms/{id}/housekeeping-status`, `/housekeeping-observations` e `/service-flag`.
- Histórico: `GET /api/v1/rooms/{id}/status-history`.
- Divergências: `GET /api/v1/rooms/discrepancies`.
- Ações visíveis só com a permissão correspondente.

**Fora de escopo:** tarefas de governança (E09 a E11).

**Critérios de aceite:**

- [x] Como Governanta do seed, mudar o status de uma UH a atualiza no mapa de outra sessão em até 2 s.
- [x] Como Recepcionista, as ações sem permissão não aparecem e, se forçadas, o `403` é tratado.
- [x] O histórico mostra a mudança com o autor e a hora no fuso do hotel.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front` com duas sessões.

**Revisão humana:** não

**Notas para o plano:**

- Partes independentes, para as ondas do plano: a aba de divergências só lê `GET /api/v1/rooms/discrepancies` e não depende das ações sobre a UH nem do histórico. O histórico (`…/status-history`) é leitura à parte das três ações.
- Desde o pin `8c563cda0575` (M0 E04), o status de governança também muda pelas tarefas. A conclusão leva a UH a Limpa, a inspeção aprovada a Inspecionada, e a reprovada de volta a Suja (E10). O mapa recebe essas mudanças pelo tópico `rooms`, como as manuais, e o histórico mostra o autor que o servidor manda.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-26): `#concluida`.** Pré-voo no início do lote: `igual (código 0)`, pin `c942a356df5f`.
- **Plano:** [`docs/superpowers/plans/2026-11-26-m6-governanca-operacao-e01.md`](../superpowers/plans/2026-11-26-m6-governanca-operacao-e01.md), com 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): rodada 0 bloqueada (I1 enums fechados do contrato tratados como extensíveis; I2 `Riscos:` sem dado pessoal; I3 ciclo de vida e versão dos estados do painel; I4 fiação da `AreaContent` e a regra do `C-M6`; I5 testes de tela sem nome; 13 Menores); rodada 1 aprovada com notas.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `2f18d14`:
  - documentação: `2f18d14` (início), `cc79f18` (plano), `39cad6f` (correção do plano), `878edaa` (aprovação) e o commit deste handoff. Os três commits do plano ficaram com o `Soul: orquestrador` fora do parágrafo de trailers (aviso `SEM_SOUL` da integridade, julgado justificado pela revisão final: só o plano mudou neles);
  - **Task 1**, `878edaa..73a62a5`: o `core` lê o status com `ETag`, muda a governança com `If-Match`, registra a ocupação encontrada e a sinalização, lê o histórico em páginas, as divergências e os nomes dos usuários (`UserNames`, só id → nome) (`73a62a5`). Revisão de fatia (`revisor-seguranca`, sonnet): aprovada, 0 Críticos e 0 Importantes;
  - **Task 2**, `73a62a5..7a4b528`: o `core` recusa `ETag` em branco (`53dc5c3`), o estado das ações do painel (`5cd7de2`), o painel e a fiação da casca com sessão, permissões e `SessionUser` (`da8d3ee`), pelo desenvolvedor; o testador adaptou o ataque de sessão do mapa ao comportamento novo (`ee350ef`). Revisão de fatia (`revisor-seguranca`, opus): 2 Importantes (leitura de `ETag` sem ação a oferecer; sem "Tentar de novo" no painel) corrigidos na rodada 1 (`7a4b528`), re-revisão limpa;
  - **Task 3**, `7a4b528..42d44b6`: a porta e o `AuthorNames` (`85259be`), o histórico no painel (`3360f17`), a aba Divergências (`dfa8984`) e a `LiveRoomGovernanceCheck` (`42d44b6`). Revisão de fatia (`revisor-seguranca`, opus): 0 Críticos, 1 Importante de lacuna de teste (o filtro de duplicados do histórico), levado ao testador de etapa;
  - **testador de etapa:** `c32bfd7` (20 testes novos) e `66f4821` (teste vermelho do D1);
  - **correção do fim da etapa, rodada 1:** `38d3650` (desenvolvedor: D1, a chave do `remember` dos autores e o limite da releitura);
  - **correção do fim da etapa, rodada 2:** `f6016df` (desenvolvedor: N1, o aviso da escrita mantido depois de uma releitura).
- **Revisão final** (`revisor-seguranca`, opus):
  - sobre `2f18d14..42d44b6`: aprovada com ressalvas, 0 Críticos, 1 Importante (esta decisão em "Decisões para o usuário"), 3 Menores. Scanner limpo; seção "Revisão de arquitetura" coerente com o ledger; `Riscos:` sem omissão;
  - re-revisão de `42d44b6..38d3650` (com os 20 testes do testador, julgados legítimos): D1, a lacuna do filtro de duplicados e os dois Menores resolvidos, mas a correção do D1 trouxe o N1 (a limpeza da mensagem podia apagar o aviso de resultado desconhecido ou de `412`): bloqueada;
  - re-revisão de `38d3650..f6016df`: N1 resolvido, com testes das três sequências, e a decisão do autor conferida neste handoff. **Veredito final: aprovado**, 0 Críticos e 0 Importantes em aberto.
- **Critérios verificados:**
  - **Mudar o status de uma UH como Governanta atualiza o mapa de outra sessão em até 2 s:** `LiveRoomGovernanceCheck` contra o `zeny-front` (Governanta pelo state holder real; mapa da Recepcionista noutra sessão): 52 a 54 ms. JUnit: 4 testes, 0 pulados, 0 falhas, no HEAD `42d44b6`, rodada pelo desenvolvedor (saída no relatório dele) e de novo pelo orquestrador (contagem lida do XML logo depois; o arquivo foi sobrescrito em seguida pelo gate, que pula as verificações ao vivo). As rodadas de correção não mexeram no que a verificação exercita além das mensagens do painel.
  - **Recepcionista sem as ações e o `403` tratado:** `RoomActionsStateTest.actionsFollowThePermissions` e `forbiddenIsShownAndKeepsThePanel`; ao vivo, a Recepcionista só tem a sinalização, e a transição forçada recebe o `403` do servidor com a mensagem do catálogo, sem mudar a versão.
  - **Histórico com autor e hora no fuso do hotel:** `RoomHistoryStateTest.ownChangeShowsTheUserNameAndHotelTime`; ao vivo, a mudança da Governanta aparece com o nome dela, a origem "Manual" e a hora no fuso do hotel.
  - **Divergências:** `RoomDiscrepanciesStateTest` e `RoomDiscrepanciesScreenTest`; ao vivo, uma observação "Vaga" numa UH ocupada aparece na aba e é desfeita.
  - **Gate do projeto** em `b087b3e` (`f6016df` mais o primeiro commit deste handoff): `./gradlew build` BUILD SUCCESSFUL (7 min 2 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados (busybox ausente, como antes).
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `42d44b6`; nenhuma dependência mudou depois): 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes), "No issues found".
  - **Integridade** (`check_test_integrity.py --base 2f18d14`, em `f6016df`): exit 0, nenhum apontamento; 3 avisos `SEM_SOUL` nos commits do plano, justificados.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  - **Autor do histórico e das divergências.** O contrato só dá o UUID (`changedBy`, `observedBy`). Regra: nulo → "Sistema"; o usuário da sessão → o nome dele, que a casca já leu; com `iam.users.read` (só o Gerente, nos modelos) → o nome lido de `GET /api/v1/users`, uma vez por área e sessão; senão → "Outro usuário". Nunca o UUID. Alternativas descartadas: só "Sistema", o próprio usuário e "Outro usuário", sem ler `/users` (o Gerente perderia os nomes); um pedido ao servidor por um nome no histórico (ADR 0005), que não pode virar dependência. Efeito visível: para a Governanta e a Recepção, as mudanças de colegas aparecem como "Outro usuário". Custo de mudar: trocar a fonte dos nomes no `AuthorNames` (por exemplo, `GET /api/v1/employees`, que a Governanta lê, se o seed vincular colaborador a usuário).
  - **O `ShellState` guarda o usuário da sessão** (`SessionUser`, id e nome) junto com as permissões, e a casca o entrega à área Governança por parâmetro, como o ADR 0013 manda para as permissões.
- **Notas para a próxima etapa:**
  - A E02 (OOO e OOS) usa o mesmo painel: o `RoomActionsState` e o ciclo `remember(source, sessionId, permissions, roomId)` + `onStatus` são o molde. Os rótulos da área ficam todos em `RoomDisplay.kt`.
  - A verificação ao vivo nova é `ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveRoomGovernanceCheck' --rerun`, com `ZENY_LIVE_HOUSEKEEPER_*` e `ZENY_LIVE_VIEWER_*`. Ela grava observações no ambiente (o servidor só acrescenta) e desfaz a divergência e a situação de governança.
  - Copie o XML do JUnit da verificação ao vivo para o workspace logo depois de rodá-la: o gate o sobrescreve com os testes pulados.
  - Menor aberto: quando a releitura disparada por uma escrita de resultado desconhecido também falha, a mensagem de rede substitui o aviso "Não foi possível confirmar a alteração." (teste `writeWarningSurvivesTheRereadAfterAFailedRead` fixa o comportamento). A tela nunca repete a escrita sozinha; a correção sugerida é juntar as duas mensagens no `catch` de `read()`.
  - Menores aceitos: a medida dos 2 s parte de uma sondagem de 5 ms; o `FakeRoomsSource` monta `UserNames` por reflexão; trocar de aba descarta os estados do painel; o histórico só acompanha a versão do mapa; "Outro (VALOR)" sem limite de comprimento.
  - O caminho com `iam.users.read` (Gerente) não tem prova ao vivo; o roteiro do gate (E07) pode cobri-lo.

---

## E02 — OOO e OOS — #concluida

**Objetivo:** o gerente e a governanta veem a lista de períodos fora de ordem e fora de serviço. Eles abrem um período numa UH, com datas e motivo, editam e liberam. Quando o servidor exige, a ação passa pela aprovação de superior. O mapa e a disponibilidade refletem a mudança.

**Por que agora:** mostra a ligação entre a operação e as reservas, porque o OOO marca realocação.

**Dependências:** E01.

**Escopo:**

- Lista: `GET /api/v1/out-of-order`.
- Abertura: `POST /api/v1/rooms/{id}/out-of-order`.
- Consulta e edição: `GET`/`PUT /api/v1/rooms/{id}/out-of-order/{periodId}`.
- Liberação: `POST /api/v1/rooms/{id}/out-of-order/{periodId}/release`.

**Fora de escopo:** ordens de serviço de manutenção e o bloqueio pela OS (E12).

**Critérios de aceite:**

- [x] Abrir um OOO numa UH livre do seed com a aprovação do Gerente: a UH muda no mapa, e a disponibilidade do período (M3) cai.
- [x] Abrir um OOO numa UH ocupada mostra a mensagem do `code` em pt-BR.
- [x] Liberar o período devolve a UH, e a lista atualiza.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** desde o pin `c942a356df5f` (M0 E05), um período também nasce de uma OS (E12), com o motivo "OS <número>" e o nome do responsável. A lista o mostra como os outros. Liberar à mão no `rooms` um período de OS é permitido: a conclusão da OS não falha por isso. O `PUT` do período segue o [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md).

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-26-m6-governanca-operacao-e02.md`](../superpowers/plans/2026-11-26-m6-governanca-operacao-e02.md), com 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): rodada 0 bloqueada (I1 o painel não mostraria o bloqueio, porque abrir um período não muda a versão da UH; I2 Áreas tocadas incompletas e sem fonte dos números das UHs; I3 fatias acima do teto; I4 `Riscos:` sem dado pessoal; I5 `ETag` da edição e filtro `roomId` sem consumidor; 8 Menores); rodada 1 aprovada com notas.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `4de7b9e`:
  - documentação: `4de7b9e` (início), `49e26fe` (plano), `d3d1546` (correção do plano), `d549a70` (aprovação) e o commit deste handoff;
  - **Task 1**, `d549a70..a8bcf09`: a `OutOfOrderFacade` no `core` (lista, período com `ETag`, abrir, editar e liberar como ações aprováveis, sem `Idempotency-Key`). Revisão de fatia (`revisor-seguranca`, sonnet): 0 Críticos e 0 Importantes;
  - **Task 2**, `a8bcf09..fe49d48`: a porta e o `roomNumber` do mapa (`e06ba6f`), o estado da lista com a liberação (`867adf9`) e a aba "Bloqueios" (`fe49d48`). Revisão de fatia (`revisor-seguranca`, opus): 0 Críticos, 1 Importante de lacuna de teste (levado ao testador de etapa);
  - **Task 3**, `fe49d48..9751560`: a mensagem da lista no "Atualizar" (`210b62e`), o estado do formulário (`3b199a4`), o painel com o bloqueio sem mudar a versão (`78c20be`), a ligação do formulário ao painel e à lista (`736e431`) e a `LiveOutOfOrderCheck` (`9751560`). Revisão de fatia (`revisor-seguranca`, opus): 0 Críticos e 0 Importantes;
  - **correção do fim da etapa:** `a31aa25` (o gate do fim da construção ficou vermelho em `:app:detektMain`, `LongParameterList`; `@Suppress` comentado, porque as chamadas por posição dos testes do testador já usam cinco parâmetros) e `a8b6267` (o aviso do formulário some com a lista, o `onDone` relê a lista mostrada, "Tentar de novo" na leitura da edição);
  - **testador de etapa:** `22d54bb`, `a87e644`, `bb6f1c6` e `ea1ecba` (25 testes, sem defeito de produção).
- **Revisão final** (`revisor-seguranca`, opus) sobre `4de7b9e..a8b6267`: aprovada com ressalvas, 0 Críticos, 1 Importante (a verificação ao vivo não provava a aprovação do critério 1, coberto pelo testador com a `LiveOutOfOrderAtaqueCheck`), 4 Menores; seção "Revisão de arquitetura" coerente com o ledger; `Riscos:` sem omissão. Re-revisão de `a8b6267..ea1ecba` (os 25 testes do testador, julgados legítimos e fortes): o Importante resolvido. **Veredito final: aprovado com ressalvas**, 0 Críticos e 0 Importantes em aberto; as ressalvas são os Menores adiados abaixo e três de força de teste (a segunda metade de `loadMoreFollowsTheShownFilterNotTheFieldsTypedWithoutRefresh` é vazia; `wrongPinShowsTheDialogMessageWithoutASecondRun` não prova que o PIN é limpo; `confirmationNamesTheRoomAndTheChosenReturnStatus` confere só o sufixo).
- **Critérios verificados:**
  - **Abrir um OOO numa UH livre com a aprovação do Gerente; a UH muda no mapa e a disponibilidade cai:** `LiveOutOfOrderCheck` e `LiveOutOfOrderAtaqueCheck` contra o `zeny-front`, no HEAD `ea1ecba`, pelo orquestrador: 3 e 2 testes, 0 pulados, 0 falhas (XML guardados logo depois). A Governanta, sem `rooms.outoforder.manage` (o ataque falha se ela tiver), abre pelo `OutOfOrderFormState` real com o PIN do Gerente; o mapa da Recepcionista mostra "Fora de ordem" em até 2 s; o painel aberto mostra o bloqueio; a disponibilidade do tipo da UH cai 1 em cada dia (sondada, porque o servidor recalcula depois do commit). Testes de estado: `openGoesThroughApproval`, `panelShowsTheBlockOpenedWithoutVersionChange`.
  - **OOO numa UH ocupada mostra a mensagem em pt-BR:** `occupiedRoomShowsTheCatalogMessage` (aprovação e depois `422 OUT_OF_ORDER_ROOM_OCCUPIED`) e o teste ao vivo 2: "A UH está ocupada e não pode ser bloqueada.", nada criado.
  - **Liberar devolve a UH e a lista atualiza:** `releaseAsksForConfirmation` e o teste ao vivo 3: o mapa deixa de mostrar a sobreposição, a UH volta à situação de retorno escolhida (o ataque abre com uma situação diferente da atual e a confere) e a lista se refaz.
  - **Gate do projeto** em `ea1ecba`: `./gradlew build` BUILD SUCCESSFUL (4 min 12 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados (busybox ausente).
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `9751560`; nenhuma dependência mudou depois): 6 `gradle.lockfile` (sdk 190, design 361, app 359, core 194, demo-seed 194 e buildscript 131 pacotes), "No issues found".
  - **Integridade** (`check_test_integrity.py --base 4de7b9e`, em `ea1ecba`): exit 0, nenhum apontamento, nenhum aviso.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  - **Quem vê as ações de OOO.** Abrir, editar e liberar OOO aparecem com `rooms.outoforder.read`; sem `rooms.outoforder.manage`, o servidor pede a aprovação de um superior. OOS só com `rooms.outofservice.manage`, sem aprovação. Efeitos: a Recepcionista, que entra na área por `rooms.status.read`, também ganha "Bloquear UH", "Editar" e "Liberar" de OOO, só com o PIN de um superior; a Manutenção não chega à área (`Areas.kt` exige `rooms.status.read`), então o OOS fica na prática com o Gerente. Alternativas descartadas: exigir `manage` (impede a Governanta de abrir, contra o critério 1) e usar `rooms.status.manage` como substituto (não é a permissão efetiva da ação).
  - **Textos criados fora dos rótulos fixos do plano:** `"Até" não pode ser antes de "De".`, o diálogo "Liberar bloqueio" com o botão "Liberar", "Informe o início.", "Informe o fim.", "O fim não pode ser antes do início.", "O bloqueio pode ter no máximo 365 dias." e os dois limites de tamanho do motivo e do responsável; a confirmação usa o rótulo da situação com maiúscula ("…a UH volta a Limpa.").
  - **`@Suppress("LongParameterList")`** em `HousekeepingTabs`, `RoomMapScreen` e `RoomDetailPanel`, com comentário, como na `AreaContent`.
- **Notas para a próxima etapa:**
  - A verificação rápida do `CLAUDE.md` (`:detekt`) não roda o `:detektMain`, que o `build` roda: inclua `:<módulo>:detektMain :<módulo>:detektTest` no trio dos despachos.
  - A verificação ao vivo dos bloqueios é `ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveOutOfOrderCheck' --tests '*LiveOutOfOrderAtaqueCheck' --rerun`; cada teste libera o que abre.
  - Menores aceitos ou adiados: a mensagem de data ilegível aparece duas vezes (o `DateField` não tem etiqueta para o texto de apoio; correção no `design`); a confirmação da liberação usa a situação de retorno da linha lida; o `reload()` depois de uma liberação pode passar por cima de um filtro novo pedido durante a escrita; a lista pode ficar em "carregando" se "Até" ficar inválido antes da primeira leitura; uma aprovação já pendente faria a escrita mostrar "Não foi possível confirmar…" sem ter enviado nada (o diálogo modal impede); "Bloquear UH" só aparece para quem tem alguma ação de status (a Manutenção não veria, quando chegar à área); o `RoomMapShellTest.Fake.grant` não acusa mais uma aprovação inesperada.

---

## E03 — Execução de checklists — #concluida

**Objetivo:** o usuário vê as execuções pendentes que lhe cabem, assume uma de rotina ou inicia uma avulsa a partir de um modelo publicado, responde os itens (com foto quando o item pede) e conclui. A execução concluída fica para consulta.

**Por que agora:** é a funcionalidade que o mobile terá. O desktop precisa fazê-la também (decisão do usuário).

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:**

- Execuções:
  - `GET`/`POST /api/v1/checklist-executions` e `GET /api/v1/checklist-executions/{id}`;
  - `POST /api/v1/checklist-executions/{id}/start` e `/complete`;
  - `PUT /api/v1/checklist-executions/{id}/answers`.
- Modelos e versões, só para leitura: `GET /api/v1/checklist-templates` e `/{id}/versions/{number}`.
- Fotos enviadas por `POST /api/v1/files`.

**Fora de escopo:** editor de modelos e rotinas (M7) e fluxo offline.

**Critérios de aceite:**

- [x] Iniciar uma execução avulsa de um modelo do seed, responder todos os itens com uma foto e concluir: a execução aparece concluída, com a foto.
- [x] Concluir duas vezes, simulando reenvio, gera uma só conclusão no servidor.
- [x] Item obrigatório sem resposta mostra o erro no campo, vindo do servidor ou de validação local.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- A semântica de "uma entrada da execução na trilha na conclusão" e a idempotência foram decididas no gate do M2 do servidor (ajuste da E07 dele).
- Desde o pin `8c563cda0575` (M0 E04), a tarefa de governança e a inspeção abrem execuções de checklist próprias (`checklistExecutionId` na tarefa e na inspeção). Elas são concluídas pela conclusão da tarefa ou da inspeção, na mesma transação (ARCHITECTURE §6.2 do servidor). O plano confere no servidor como essas execuções aparecem na lista de pendentes e o que um `…/complete` direto faz com elas. A tela não pode oferecer a conclusão por aqui, se ela deixar a tarefa para trás.
- O formulário de respostas, com foto, é reaproveitado pela execução e pela inspeção da tarefa (E10). Faça-o como componente próprio, que recebe a versão do modelo e devolve as respostas.
- Desde o pin `c942a356df5f` (M0 E05; M6 E08 do servidor), um item reprovado pode abrir uma ordem de serviço (origem `CHECKLIST`), e a manutenção vê a observação do item. O contrato avisa: "Não escreva dado de hóspede". O campo de observação do formulário mostra esse aviso.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O seed não consegue criar o modelo (H1). Criar por `curl` no roteiro.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e03.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e03.md), com 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): rodada 0 bloqueada (8 Importantes: a aba na Governança excluía os executores `OWN`; erros por item sem contrato; a foto sem contrato e o código sensível privado; o teto do download; o seeder com o Gerente; o modelo `INSPECTION` viraria o de toda inspeção; a idempotência do seeder; o tamanho das fatias); rodada 1 bloqueada (a área nova quebrava testes do testador sem programação; um `SeedItem` novo quebraria seis scripts); rodada 2 aprovada.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `6043b4c`:
  - documentação: `6043b4c` (início), `9d59bb1` (plano), `79950e1` e `18355c7` (correções do plano), `dff27b3` (aprovação) e o commit deste handoff;
  - **Task 1**, `dff27b3..d611944`: o download assinado extraído para `SignedDownload.kt` (`c177b5b`), a `ChecklistsFacade` com os erros por item tipados (`7cd7791`) e o seeder do modelo "Vistoria da UH" (`d611944`). Revisão de fatia (`revisor-seguranca`, opus): 0 Críticos, 0 Importantes;
  - **Task 2**, `d611944..e5a5c45`: a leitura segura e a decodificação extraídas para `app.files` (`87494c2`), a `PhotoPort` (`d2665a3`), o estado (`3c048f8`) e a tela (`e5a5c45`) do formulário de respostas. Revisão de fatia (opus): 0 Críticos, 2 Importantes (a decisão do `photoMissing`, tratada na Task 3; uma lacuna de teste, levada ao testador);
  - **Task 3**, `e5a5c45..776d945`: os Menores da Task 2 (`c7d9d95`), a porta mínima dos nomes (`bd8a25e`), a porta e a lista (`fed7899`), o estado da execução (`3d738d3`), a tela (`c674b68`), a área na casca (`9668dc7`), o testador nos ataques de áreas (`c1f4d06`) e a rodada 1 (`4f9dedd`, `f5d79df`, `776d945`: a concluída por fora relê sem as respostas locais, o formulário bloqueado com a gravação em voo, as linhas limpas na troca de filtro). Revisão de fatia (opus): 1 Importante corrigido na rodada 1;
  - **testador de etapa:** `b7c5dcf` (a `LiveChecklistCheck`), `a4f6780`, `9f9df94` e `d735ec7` (o teste vermelho do D1);
  - **correção do fim da etapa:** `cafa8be` (observação sem resposta), `ed34bf6` (texto da concluída por fora) e `160d26f` (D1: a foto pela URL direta do armazenamento).
- **Revisão final** (`revisor-seguranca`, opus) sobre `6043b4c..776d945`: aprovada com ressalvas, 0 Críticos, 0 Importantes, 6 Menores; os dois `ASSERCAO_REMOVIDA` da integridade (as listas de áreas com a área nova) julgados justificados; seção "Revisão de arquitetura" coerente com o ledger; `Riscos:` sem omissão. Re-revisão de `776d945..160d26f` (os testes do testador, julgados bons e não triviais, e a correção): D1, M1 e M2 resolvidos; a decisão do D1 aceita (o risco que sobra é um servidor comprometido disparar GETs cegos sem credencial). **Veredito final: aprovado com ressalvas**, 0 Críticos e 0 Importantes em aberto; as ressalvas são Menores: o corpo de erro da URL direta é lido sem teto; a URL direta vale em http (exigir https fora de loopback numa produção); a `LiveChecklistCheck` toma a primeira `IN_PROGRESS` da lista em vez da que abriu; e três lacunas pequenas de teste (releitura de outro executor não concluída, `confirmCompletion` com a releitura falhando, `showCompleted` sem `checklistVersion`).
- **Critérios verificados:**
  - **Avulsa de um modelo do seed, todos os itens com foto, concluída com a foto:** `LiveChecklistCheck` contra o `zeny-front`, no HEAD `160d26f`, pelo orquestrador: 4 testes, 0 pulados, 0 falhas (XML guardado logo depois). A Governanta inicia pelos state holders reais, responde com um PNG gerado em memória e conclui; a execução relida está `COMPLETED`, e a foto baixa e aparece (`completedExecutionPhotoDownloadsAndShows`). O seed rodou antes: "Modelo de checklist: criado e publicado".
  - **Concluir duas vezes gera uma só conclusão:** ao vivo, a segunda conclusão pela fachada recebe `AlreadyCompleted`, e a execução aparece uma vez entre as concluídas; `completingTwiceEndsInOneCompletion`.
  - **Item obrigatório sem resposta mostra o erro no campo:** ao vivo, o item marcado localmente e `ItemsMissing(["photo"])` do servidor; `missingRequiredShowsTheItemError`.
  - **Gate do projeto** em `160d26f`: `./gradlew build` BUILD SUCCESSFUL (4 min 56 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `776d945`; nenhuma dependência mudou depois): 6 `gradle.lockfile`, "No issues found".
  - **Integridade** (`check_test_integrity.py --base 6043b4c`, em `160d26f`): exit 1 com os 2 `ASSERCAO_REMOVIDA` das listas de áreas, justificados (substituídos por igualdade exata com a área nova).
- **Decisões para o usuário** (tomadas pela opção recomendada, com a delegação do usuário de 2026-11-27; revisáveis):
  - **Área própria "Checklists"** (aparece com `checklists.executions.read`, logo depois de "Governança"), e não uma aba da Governança: a Manutenção e o Garçom chegam aos checklists deles. Alternativa descartada: a aba (excluiria quem tem só `OWN`).
  - **Foto do checklist pela URL direta do armazenamento.** A finalidade `checklists.photo` não é sensível, e o servidor devolve a URL S3 assinada do armazenamento. O desktop a aceita de qualquer host http/https sem userinfo, pede-a como veio, **sem** a credencial da sessão nem outros cabeçalhos, sem seguir redirecionamento, com teto de 20 MB e sem a URL em mensagem. Alternativas descartadas: só a mesma origem do servidor (quebraria a demo padrão, `127.0.0.1` × `localhost`, e qualquer armazenamento à parte) e reescrever a URL para o servidor (quebra a assinatura). Custo: um servidor comprometido faria o desktop baixar de um host qualquer, sem credenciais. Para outra máquina da rede, `ZENY_STORAGE_PUBLIC_ENDPOINT` continua precisando apontar para um endereço que ela alcance (o roteiro já diz).
  - **Concluir por aqui uma execução aberta por tarefa** é permitido: a tarefa e a inspeção concluem e ignoram as respostas.
  - **O modelo do seed** é de contexto `OTHER` (não `INSPECTION`, que viraria o checklist de toda inspeção de tarefa); a H1 fica parcial: não há rotina semeada, e "Assumir" só tem teste unitário.
  - **A resposta `photoMissing` do aparelho** se perde se o usuário salvar pelo desktop (o contrato não permite reenviá-la); o item avisa antes.
  - **Download assinado e leitura segura do disco extraídos** para auxiliares compartilhados (`SignedDownload.kt`, `app.files`), sem mudar os anexos de hóspede.
  - Textos criados além dos rótulos fixos (por exemplo "Iniciar", "Cancelar", "Voltar", "Responda o item para guardar a observação.", "Checklist concluído em outra sessão; as respostas não gravadas aqui foram descartadas.") e a linha do seed "Modelo de checklist: …", que o roteiro do M6 deve citar igual.
- **Notas para a próxima etapa:**
  - A E04 (relatórios) e a E10 (tarefa e inspeção) reaproveitam a `ChecklistsFacade`, o `ChecklistCompletion`/`ChecklistAnswersRejected` (o leitor do `422` com `missingItems`) e o formulário (`ChecklistAnswersState`/`ChecklistAnswersForm` com uma `PhotoPort`).
  - A verificação ao vivo é `ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveChecklistCheck' --rerun`, depois do seed; ela conclui o que abre.
  - Menores adiados: os enums de entrada mapeados por nome; o seeder aborta o seed numa recusa; a lista trata erro local de leitura como rede; os nomes dos modelos relidos a cada primeira página; o texto livre cortado em 2000 sem contador; "Enviando a foto…" com o seletor aberto; o título "Enviar arquivo" do seletor.

---

## E04 — Relatórios de checklist — #concluida

**Objetivo:** o gerente vê três relatórios: conformidade por modelo, itens mais reprovados e histórico por local. Cada um tem filtros de período e um gráfico simples onde ajudar.

**Por que agora:** é a visão gerencial que fecha a governança na demo.

**Dependências:** E03.

**Escopo:** `GET /api/v1/checklist-reports/compliance`, `/failed-items` e `/location-history`.

**Fora de escopo:** relatórios gerenciais do servidor (M10 dele).

**Critérios de aceite:**

- [x] Os três relatórios carregam contra o seed, com os números iguais aos da API.
- [x] Um período sem dados mostra o estado vazio em pt-BR.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** partes independentes, para as ondas do plano: os três relatórios usam operações distintas e não dependem uns dos outros. O que eles têm em comum é o filtro de período.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e04.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e04.md), com 2 fatias. Revisão de arquitetura **dispensada** pelo orquestrador (três leituras no padrão das fachadas, um parâmetro opcional no fim de `ChecklistsFacade.start`, sem ADR, contrato público, persistência, fronteira de módulo nem peça de runtime); a revisão final conferiu a dispensa contra o diff e a julgou procedente.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `ad10a88`:
  - documentação: `ad10a88` (início), `5ec05b5` (plano), `f7c32b9` (concorrência acrescentada ao `Riscos:` pela revisão final) e o commit deste handoff;
  - **Task 1**, `5ec05b5..7d90dce`: a `ChecklistReportsFacade` e a UH como sujeito opcional da avulsa (`7d90dce`). Revisão de fatia (`revisor-seguranca`, sonnet): 0 Críticos, 0 Importantes;
  - **Task 2**, `7d90dce..fbe5297`: as taxas validadas pelo padrão do contrato (`520e635`), a porta com os relatórios e as UHs (`6fab60e`) e a aba "Relatórios" (`fbe5297`). Revisão de fatia (opus): 0 Críticos, 1 Importante de lacuna de teste (levado ao testador);
  - **testador de etapa:** `358d4ce` (a `LiveChecklistReportsCheck`) e `bb40726` (19 testes: concorrência, o 403 com o texto literal, `rooms()`, o `core`), sem defeito de produção.
- **Revisão final** (`revisor-seguranca`, opus) sobre `ad10a88..fbe5297`: aprovada com ressalvas, 0 Críticos, 1 Importante de processo (o `Riscos:` sem concorrência, corrigido no plano e levado ao testador), Menores; scanner limpo; integridade sem apontamentos. Re-revisão de `fbe5297..bb40726` (os 19 testes e a verificação ao vivo do testador, julgados sólidos): o Importante resolvido, nada novo. **Veredito final: aprovado com ressalvas**, 0 Críticos e 0 Importantes em aberto; as ressalvas são os Menores adiados abaixo. Nota: cada rodada da `LiveChecklistReportsCheck` deixa duas avulsas concluídas na primeira UH ativa do ambiente, então os números da demo mudam a cada rodada (o teste compara o crescimento, não o valor absoluto).
- **Critérios verificados:**
  - **Os três relatórios carregam contra o seed, com os números da API:** `LiveChecklistReportsCheck` contra o `zeny-front`, no HEAD `bb40726`, pelo orquestrador: 2 testes, 0 pulados, 0 falhas (XML guardado logo depois). A Governanta conclui duas avulsas do modelo "Vistoria da UH" com a UH como sujeito (a cama reprovada numa, aprovada na outra); pelos state holders reais, a conformidade do modelo, o item `bed` entre os mais reprovados e o histórico da UH são idênticos ao que a fachada lê da API no mesmo período, e a conformidade cresce exatamente pelas duas conclusões.
  - **Período sem dados mostra o estado vazio em pt-BR:** ao vivo, o período de um ano atrás mostra os três estados vazios; `emptyAndInvertedPeriodsAreHandled`.
  - **Gate do projeto** em `bb40726`: `./gradlew build` BUILD SUCCESSFUL (4 min 5 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `fbe5297`; o testador só acrescentou testes): 6 `gradle.lockfile`, "No issues found".
  - **Integridade** (`check_test_integrity.py --base ad10a88`, em `bb40726`): exit 0, nenhum apontamento.
- **Decisões para o usuário** (tomadas pela opção recomendada, com a delegação de 2026-11-27; revisáveis):
  - A aba "Relatórios" fica na área "Checklists" e aparece com `checklists.reports.read`; a área só aparece com `checklists.executions.read` (Gerente e Governanta têm as duas; um papel só com os relatórios não chega à aba).
  - O histórico por local cobre só UH (`rooms.room`); as áreas comuns ficam para depois.
  - A avulsa com UH existe só no `core` (`ChecklistsFacade.start(templateId, roomId)`); a tela da E03 continua iniciando sem local, então uma avulsa pela tela não entra no histórico da UH.
  - O período padrão é de 30 dias até a data operacional; "De" e "Até" em branco consultam sem limite (o servidor aceita); a taxa arredonda para uma casa (`HALF_UP`) só na tela; a barra é um `LinearProgressIndicator` já usado no projeto.
- **Notas para a próxima etapa:**
  - A verificação ao vivo é `ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveChecklistReportsCheck' --rerun`; ela conclui o que abre.
  - Menores adiados: o período digitado é sobrescrito pelo padrão se a data operacional chegar depois; uma falha em "Carregar mais" esconde as páginas já lidas; o histórico fica em branco com a UH escolhida antes da data operacional; o aviso de período inválido fica depois de um "Tentar de novo" de outra seção; hotel sem UH ativa mostra a linha de UHs vazia; `ExecutionStatus.valueOf` por nome.

---

## E05 — Notificações — #concluida

**Objetivo:** o topo do app tem um sino com o contador de não lidas, atualizado em tempo real pelo tópico pessoal `notifications`. O painel lista as notificações, abre o detalhe, marca uma ou todas como lidas e dá acesso às preferências do usuário.

**Por que agora:** o servidor já gera notificações, como a diferença de caixa (M3 do servidor), e o painel dá vida ao app.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:**

- Lista e contador: `GET /api/v1/notifications`, `/unread-count` e `/{id}`.
- Leitura: `POST /api/v1/notifications/{id}/read` e `/read-all`.
- Preferências: `GET`/`PUT /api/v1/notification-preferences`.
- Tópico SSE `notifications`.

**Fora de escopo:** push (FCM) e dispositivos de push, que são do mobile.

**Critérios de aceite:**

- [x] Fechar um turno com diferença como Recepcionista (M4) faz o contador do Gerente, em outra sessão, subir em até 2 s, sem recarregar (H2).
- [x] "Marcar todas como lidas" zera o contador.
- [x] As preferências gravadas reaparecem ao reabrir.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front` com duas sessões.

**Revisão humana:** não

**Notas para o plano:** o tópico `notifications` é pessoal e não exige permissão (ARCHITECTURE §10 do servidor). Desde o pin `57eb5fac5b8a`, o painel também recebe `notifications.integration-failure` (submissão da FNRH `FAILED` ou `INVALID`, só com o código da reserva) e `notifications.end-of-day-pending`, os dois obrigatórios no painel. O rótulo de cada tipo sai em pt-BR, e um tipo desconhecido não quebra a tela.

Desde o pin `8c563cda0575` (M0 E04), a governança emite cinco tipos:
- `notifications.task-assigned`, à camareira, na publicação do plano;
- `notifications.room-released`, a quem tem `housekeeping.tasks.read`, quando uma UH fica pronta;
- `notifications.inspection-rejected`;
- `housekeeping.task-conflict`, a quem distribui as tarefas;
- `housekeeping.lost-found-expired`, a quem gere os achados.

Nenhum deles é obrigatório no painel, e nenhum traz dado de hóspede. A `room-released` é a que a Recepção mais verá: um H2 positivo sem depender do caixa.

Desde o pin `c942a356df5f` (M0 E05), a manutenção emite `notifications.urgent-work-order` (captura da E07 do servidor; confira o nome no código do servidor fixado). Ela vai a quem tem `maintenance.workorders.manage`, menos o autor, e leva número, local e categoria, sem a descrição. O rótulo sai em pt-BR, e o detalhe pode levar à OS (E12), se ela já existir no app.

Partes independentes, para as ondas do plano: as preferências (`/api/v1/notification-preferences`) não dependem do painel nem do contador.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e05.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e05.md), com 3 fatias. Revisão de arquitetura **dispensada** pelo orquestrador (fachada no padrão, tempo real do M1, parâmetro com padrão no `ShellScreen`); a revisão final conferiu a dispensa contra o diff e a julgou procedente. As Interfaces da Task 1 foram corrigidas no meio da etapa (`54e54e1`): o tipo gerado da notificação virou `AppNotification` do `core`, com `toString` sem título nem corpo (LGPD).
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `0c55d97`:
  - documentação: `0c55d97` (início), `ff3cf14` (plano), `54e54e1` (correção das Interfaces) e o commit deste handoff;
  - **Task 1**, `ff3cf14..f7d1631`: a `NotificationsFacade` (`37b5a7c`) e o `AppNotification` com `toString` mascarado (`f7d1631`, rodada 1). Revisão de fatia (sonnet): spec ❌ na rodada 0 (o `toString` do tipo gerado), resolvida na rodada 1;
  - **Task 2**, `f7d1631..b224e66`: o estado do sino e do painel (`e25f165`), a porta (`827a725`) e o sino no topo da casca (`b224e66`). Revisão de fatia (opus): 0 Críticos, 0 Importantes;
  - **Task 3**, `b224e66..0fc27d0`: o contador relido ao abrir o painel e as linhas limpas na troca de filtro (`8d2368b`), o estado (`efa71bf`) e o diálogo (`7b9548c`) das preferências, a ligação e o sino só na sessão da casca (`0fc27d0`). Revisão de fatia (sonnet): 0 Críticos, 0 Importantes;
  - **testador de etapa:** `9dc510d`, `c62b666` (10 ataques, um vermelho: D1) e `323c22b` (o critério 1 pela diferença de caixa);
  - **correção do fim da etapa:** `d9d8497` (D1: reabrir as preferências com a leitura em voo apagava o "carregando").
  - **correção do fim da etapa, rodada 2:** `db839b9` (testador: o turno de caixa da verificação ao vivo exige também `ZENY_LIVE_CASHIER=1`; aviso se o turno aberto por ela ficar aberto numa falha; a senha nova do administrador primeiro).
- **Revisão final** (`revisor-seguranca`, opus) sobre `0c55d97..0fc27d0`: aprovada com ressalvas, 0 Críticos, 0 Importantes, 6 Menores; scanner limpo; integridade sem apontamentos. Re-revisão de `0fc27d0..323c22b`: D1 e a H2/critério 1 resolvidos; 1 Importante nos testes (a verificação ao vivo gravava no caixa só com o opt-in de governança) e 3 Menores, corrigidos na rodada 2 (`db839b9`). Re-revisão de `323c22b..08755a6`: tudo resolvido. **Veredito final: aprovado com ressalvas**, 0 Críticos e 0 Importantes em aberto.
- **Critérios verificados:**
  - **Fechar um turno com diferença como Recepcionista faz o contador de outra sessão subir em até 2 s, sem recarregar:** `LiveNotificationsCheck` contra o `zeny-front`: 2 testes, 0 pulados, 0 falhas (XML do testador, copiado logo depois). A Recepcionista abre e fecha com diferença o turno `CX-2026-000003` pelo `CashierState` real; no `NotificationsState` real do **administrador** (que tem `billing.shifts.review`; o ambiente não tem credencial do Gerente além do PIN de aprovação), o contador vai de 0 a 1 até 4 ms depois da resposta do fechamento, e a notificação mais nova é a `billing.cashier-shift-difference`. A H2 é positiva.
  - **"Marcar todas como lidas" zera o contador:** ao vivo, o contador relido vai de 1 a 0 e o servidor confirma; `readAllRereadsInsteadOfZeroing`.
  - **As preferências gravadas reaparecem ao reabrir:** ao vivo, pelo diálogo real, e a verificação as devolve ao valor original; `savedPreferencesComeBackOnReopen`.
  - **Gate do projeto** em `323c22b`: `./gradlew build` BUILD SUCCESSFUL (4 min 8 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `0fc27d0`; nenhuma dependência mudou depois): "No issues found".
  - **Integridade** (`check_test_integrity.py --base 0c55d97`, em `323c22b`): exit 0, nenhum apontamento.
- **Decisões para o usuário** (tomadas pela opção recomendada, com a delegação de 2026-11-27; revisáveis):
  - O sino aparece para todo usuário autenticado, no topo da casca, só quando a sessão ativa é a da casca; o rótulo de cada tipo vem da `description` das preferências do servidor, e tipo fora delas mostra "Aviso".
  - A verificação ao vivo usa o administrador como observador do aviso de caixa, por falta de credencial do Gerente no ambiente.
  - Correção registrada: o plano partiu de uma ruling errada (que o servidor não tinha aviso de diferença de caixa, por ter olhado só o módulo `notifications`); o testador a desmentiu e o critério foi provado pelo caminho original.
  - Texto criado além dos rótulos fixos: "As notificações pararam de se atualizar."
- **Notas para a próxima etapa:**
  - A verificação ao vivo é `ZENY_LIVE_HOUSEKEEPING=1 ZENY_LIVE_CASHIER=1 ./gradlew :app:test --tests '*LiveNotificationsCheck' --rerun` (o teste do turno exige os dois opt-ins; o das preferências só o primeiro), com `ZENY_LIVE_RECEPTIONIST_*`/`VIEWER_*` e `ZENY_LIVE_ADMIN_*`. **Cada rodada abre e fecha um turno de caixa com diferença da Recepcionista** (já há `CX-2026-000002` e `CX-2026-000003` no ambiente) e marca como lidas as notificações do administrador; se a Recepcionista tiver turno aberto, ela falha sem fechá-lo.
  - Menores adiados: o 404 do "marcar como lida" testado de forma fraca (`NotificationsStateTest`); toda mensagem com o painel aberto volta à primeira página; dois "Fechar" com o detalhe aberto; "Não lidas" mantém a lida até a releitura; as caixas das preferências sem rótulo de leitor de tela; o painel fica aberto sob o diálogo; sem "Tentar de novo" na leitura do diálogo; `NotificationText` depende de `ReceptionText`; o `init { subscribe() }` dentro do `remember`; uma recusa local viraria "resultado desconhecido" nas preferências (inalcançável).

---

## E06 — Escala do dia — #concluida

**Objetivo:** a tela "Escala" mostra quem trabalha hoje, e em outra data escolhida, por departamento e turno, só para consulta.

**Por que agora:** é barata e completa a visão operacional. A montagem da escala vai para o M7.

**Dependências:** nenhuma dentro deste roadmap.

**Escopo:** `GET /api/v1/schedule`, `GET /api/v1/shifts`, `GET /api/v1/employees` e `GET /api/v1/departments`.

**Fora de escopo:** cadastro de funcionários, turnos e padrões, e a geração da escala (M7).

**Critérios de aceite:**

- [x] Contra o seed (com escala criada por ele ou por `curl`), a escala de hoje mostra os funcionários por turno.
- [x] Trocar a data recarrega a escala.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:** nenhuma.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e06.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e06.md), com 2 fatias. Revisão de arquitetura **dispensada** pelo orquestrador (fachada no `core` e área nova nos moldes da E03, seeder no padrão revisado; nenhum contrato, persistência, fronteira ou peça de runtime nova); a revisão final conferiu a dispensa contra o diff e a julgou procedente. A linha `Riscos:` ganhou, depois da revisão final, escrita destrutiva e concorrência (`a11881e`).
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `5399a0d`:
  - documentação: `5399a0d` (início), `1b9202b` (plano), `a11881e` (riscos) e o commit deste handoff;
  - **Task 1**, `1b9202b..c16ec37`: a `StaffFacade` no `core` (`3ffe1eb`), o `StaffSeeder` com turnos, colaboradores e 14 dias de escala (`d44d73b`), o `when` exaustivo do tipo (`29df74d`) e o turno achado sem diferenciar maiúsculas, com o colaborador desativado tratado (`c16ec37`). Revisão de fatia (opus): 1 Importante (a busca do turno sensível a maiúsculas, que o servidor não é), resolvido na rodada 1;
  - **Task 2**, `c16ec37..fd84dd3`: o estado (`a35cfd3`), a tela (`3b7a434`) e a área "Escala" na casca (`cbbd714`); o testador adaptou os testes dele que enumeram as áreas (`fd84dd3`). Revisão de fatia (opus): 0 Críticos, 0 Importantes;
  - **testador de etapa:** `5a0a753`, `fa53748` e `50ddd0b` (27 testes, nenhum vermelho; a `LiveScheduleCheck`).
- **Revisão final** (`revisor-seguranca`, opus) sobre `5399a0d..fd84dd3`: aprovada com ressalvas, 0 Críticos, 1 Importante de processo (a linha `Riscos:` sem escrita destrutiva e concorrência), resolvido em `a11881e` e atacado pelo testador; scanner limpo. Re-revisão de `fd84dd3..50ddd0b`: Importante resolvido, testes novos fortes e íntegros. **Veredito final: aprovado com ressalvas**, 0 Críticos e 0 Importantes em aberto.
- **Critérios verificados:**
  - **A escala de hoje mostra os funcionários por turno, contra o seed:** o seed contra o `zeny-front` cria "Escala: 5 turnos, 7 colaboradores, 84 entradas" (idêntico em três execuções, idempotente). `LiveScheduleCheck` em `50ddd0b` (rodada pelo orquestrador): 2 testes, 0 pulados, 0 falhas; pelo `ScheduleState` real da Governanta, 27/11 mostra 6 entradas em 3 setores, iguais às que a fachada lê da API.
  - **Trocar a data recarrega a escala:** ao vivo, "Próximo dia" recarrega e 28/11 mostra a folga da segunda camareira em "Ausências"; `changingTheDateReloads` e `dateIsParsedAndStaleResponsesDiscarded`.
  - **Gate do projeto** em `50ddd0b`: `./gradlew build` BUILD SUCCESSFUL (4 min 10 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `fd84dd3`; nenhuma dependência mudou depois): 6 `gradle.lockfile`, "No issues found".
  - **Integridade** (`check_test_integrity.py --base 5399a0d`, em `50ddd0b`): exit 1 com 3 `ASSERCAO_REMOVIDA` (a lista de áreas e a ordem do menu com a área nova), julgados justificados nas duas revisões: substituídos por asserções exatas iguais ou mais fortes.
- **Decisões para o usuário** (tomadas pela opção recomendada, com a delegação de 2026-11-27; revisáveis):
  - Área própria "Escala" com `staff.schedule.read`, entre "Checklists" e "Gestão"; com escopo `OWN` (Camareira, Manutenção, Garçom) o servidor devolve só a própria escala; os nomes dos setores só com `staff.employees.read` (senão "Setor").
  - O seed passa a criar pessoal: 5 turnos nos setores pré-carregados, 7 colaboradores (Recepcionista, Governanta e Gerente ligados aos usuários semeados; fictícios sem e-mail nem telefone) e a escala de hoje a hoje+13, **regravada como `MANUAL` a cada execução** (substitui lançamentos manuais nesse período desses colaboradores).
  - O Gerente é colaborador da Administração sem escala (nenhum turno nesse setor).
  - Com "Hoje" em voo, "Próximo dia" parte da data mostrada.
  - A `note` da entrada não aparece na tela (texto livre, LGPD).
- **Notas para a próxima etapa:**
  - A verificação ao vivo é `ZENY_LIVE_HOUSEKEEPING=1 ./gradlew :app:test --tests '*LiveScheduleCheck' --rerun`, com `ZENY_LIVE_HOUSEKEEPER_*`; exige o seed do dia (escala vazia hoje falha com "rode o seed"). Só lê.
  - A E09 (H4) pode contar com colaboradores e escala semeados (a Governança tem "Manhã" e "Tarde", com duas camareiras fictícias).
  - Menores adiados: "Hoje" em voo seguido de texto ilegível ou incompleto sobrescreve o campo (`ScheduleState`; o `setDate` inválido não cancela o "Hoje"); o aviso de data inválida duplicado depois do blur (o `supportingText` do campo e o `error-date`); a asserção tautológica de `ScheduleStateTest.emptyScheduleSaysSo` (o texto já é conferido na tela); seeds simultâneos podem duplicar os fictícios; o nome `staffIsSeededAfterTheUsers…` promete mais que verifica; o escopo `OWN` não foi exercitado ao vivo (sem credencial de Camareira ou Manutenção).

---

## E08 — Fechamento do dia — #concluida

**Objetivo:** o gerente acompanha e opera o fechamento do dia pelo app:

- antes de disparar, vê as pendências do fechamento no estado corrente: contas encerradas com saldo, turnos de caixa abertos, submissões à FNRH não enviadas e os Pix confirmados "a alocar";
- vê a lista das execuções por data operacional, com as etapas em ordem (início, fim e resultado de cada uma) e as pendências de cada execução;
- acompanha uma execução em andamento ao vivo;
- dispara o fechamento manual da data corrente, com aprovação de superior quando não tiver a permissão;
- retoma uma execução que falhou.

O topo do app passa a mostrar a data operacional nova quando o fechamento avança.

**Por que agora:** o fechamento é o que faz a data andar e lança as diárias. É a rotina da operação noturna, e a tela fecha o M6.

**Dependências:** nenhuma dentro deste roadmap. Exige o gate do M5 e o servidor fixado em `c942a356df5f` ou depois (M0 E05), por causa das pendências e das 11 etapas.

**Escopo:**

- **Pendências antes de fechar:** `GET /api/v1/reports/end-of-day-pending`, com `reporting.pending.read`. Traz as quatro listas: contas (`folios`), turnos (`cashierShifts`), FNRH (`fnrhSubmissions`) e Pix a alocar (`receiptRequests`). Quando o item traz o id ou o número, ele leva à tela que o app já tem: a conta (M4), o turno de caixa (M4) ou a reserva (M2). A exportação em CSV e XLSX fica na E13.
- **Consultas:** `GET /api/v1/end-of-day/runs` (cursor), `/{id}` e `/{id}/issues` (cursor).
- **Ações:** `POST /api/v1/end-of-day/runs` (data operacional corrente, de `GET /api/v1/hotel/business-date`) e `POST /api/v1/end-of-day/runs/{id}/resume`, com `Idempotency-Key` e o diálogo de aprovação do M1.
- **Tempo real:** tópico `end-of-day`. Ao receber `endofday.run`, a tela relê a execução. No `reset`, recarrega.
- **Recusas em pt-BR:** `END_OF_DAY_ALREADY_CLOSED`, `END_OF_DAY_RUN_EXISTS` (com e sem `runId`; sem ele, reler a execução da data), `END_OF_DAY_DATE_MISMATCH` (com `currentBusinessDate`), `END_OF_DAY_NOT_CONFIGURED`, `END_OF_DAY_RUN_NOT_RESUMABLE` e `END_OF_DAY_RUN_IN_PROGRESS`.
- **Data no topo:** atualizada quando uma execução chega a `COMPLETED`.

**Fora de escopo:**

- o arquivo dos PDFs do dia e as exportações em CSV e XLSX (E13);
- o snapshot diário, que não tem endpoint;
- alocar o Pix a alocar (M7 E15), que aqui só aparece;
- configuração do horário do fechamento (`endOfDayTime`), que é da M7 E06;
- check-out automático, que o servidor nunca faz.

**Critérios de aceite:**

- [x] As pendências antes de fechar mostram as quatro listas do servidor, em pt-BR, sem `code` cru. Uma lista vazia mostra o estado vazio. No `zeny-front`, com o Pix desligado, "Pix a alocar" fica vazia. Um teste do *state holder* com repositório falso mostra um Pix a alocar com o número da conta, o valor e a confirmação no fuso do hotel, e uma forma desconhecida como "Outro (VALOR)".
- [x] Com um turno de caixa deixado aberto, ele aparece nas pendências antes de fechar e, depois do fechamento, como pendência `CASHIER_SHIFT_OPEN` da etapa `end-of-day-pending`, com o texto do servidor.
- [x] Contra o seed, o fechamento manual como Gerente termina em `COMPLETED`, mostra as 11 etapas na ordem do servidor, cada uma com o resultado, e a data operacional do topo avança sem recarregar.
- [x] Como Recepcionista, sem `endofday.runs.execute`, o disparo abre o diálogo de aprovação. Aprovado pelo Gerente, executa uma vez só (mesma `Idempotency-Key`).
- [x] Um disparo que responde `RUNNING` continua atualizando pela tela, via `end-of-day`, até o estado final, sem reenviar o `POST`.
- [x] A saída pendente do seed aparece como pendência da execução, com o texto do servidor e sem dado pessoal além do que ele manda.
- [x] Depois do fechamento, uma chegada confirmada do seed que não fez check-in aparece no detalhe da reserva como "Não compareceu", com a linha de no-show no histórico, ou, se o servidor recusou a multa, como pendência da execução.
- [x] Teste do *state holder*: `409 END_OF_DAY_RUN_EXISTS` sem `runId` relê a execução da data, e um `status` desconhecido aparece como "Outro (VALOR)".

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`, num ambiente recriado só para isso, porque o fechamento avança a data: rode o seed de novo antes do roteiro.

**Revisão humana:** não. O gate (E07) mostra o fechamento ao usuário.

**Notas para o plano:**

- O fechamento muda a data operacional do ambiente. O roteiro do gate precisa deixá-lo por último ou recriar o ambiente depois (regra 5 de `docs/roadmaps/README.md`).
- Decisões do servidor, M6 E10 dele: uma execução por data; `201` síncrono com espera de até 30 s (`zeny.endofday.manual-wait`); `FAILED` só sai por retomada manual; o automático age só até 24 h depois do horário devido.
- A repetição com a mesma `Idempotency-Key` devolve a resposta guardada, que pode ser `RUNNING`. O estado atual vem do `GET` ou do tópico, nunca da repetição.
- A rodada 3 do M0 revisou o escopo diante da M6 E11 do servidor. A E11 não mudou o contrato do fechamento: nenhuma operação nova e nenhum código de erro novo, e `kind` e `stepName` das pendências são texto livre (`EndOfDayIssueResponse`), mostrados como o servidor manda. As etapas e a ordem estão em "Contexto confirmado".
- Decisões do servidor, M6 E11 dele, que a tela precisa mostrar sem esconder:
  - se o servidor recusa a multa de no-show (conta encerrada ou código `MULTA-NOSHOW` desativado), o no-show inteiro não acontece, e a reserva vira pendência a cada fechamento;
  - uma etapa que falha não avisa as pendências que gravou: elas aparecem só no `GET …/issues`;
  - o avanço que esgota o prazo fica `FAILED` até a retomada manual.
- O seed do M2 põe todas as chegadas e os day use na data operacional. Logo, um fechamento logo depois do seed gera no-shows e pendências de saída: é o material dos critérios, não defeito.
- **Desde o pin `c942a356df5f` (M0 E05; M6 E13 e E23 e M7 E15 do servidor):**
  - as 11 etapas e os tipos de pendência estão em "Contexto confirmado". A tela continua mostrando as etapas e os `kind` como o servidor manda, sem lista fixa;
  - no `zeny-front` a FNRH não tem credencial, então as submissões do seed ficam `PENDING`. Cada fechamento levanta uma pendência `FNRH_SUBMISSION_PENDING` por submissão acumulada (decisão Q-12 do servidor). É esperado: a tela não as esconde, e o roteiro avisa;
  - as pendências da execução saem para `endofday.runs.read`, e as antes de fechar exigem `reporting.pending.read`. Nos modelos, as duas coincidem. Mesmo assim, a tela lê as duas pelas permissões efetivas (ADR 0013);
  - o pedido "a alocar" não entra no saldo da conta (RN-03 do servidor): a tela não o soma;
  - o valor vem como texto decimal, e a forma (`method`) é extensível.
- Partes independentes, para as ondas do plano: as pendências antes de fechar usam outra operação e não dependem das execuções nem do tópico `end-of-day`.

**Bloqueios:** Nenhum bloqueio conhecido. O bloqueio registrado na rodada 2 do M0 (motor sem etapas no pin `57eb5fac5b8a`) caiu na rodada 3: a M6 E11 do servidor está em `5e06f16d51ff`, fixado pela M0 E03 (H3 e histórico).

**Riscos e mitigação:**

- Se o M6 do front começar antes da M0 E05 ser integrada, o servidor fixado não tem as pendências nem as 11 etapas. A regra 3 do README impede isso: a M0 E05 vem antes do M6.
- O fechamento grava o snapshot e o PDF do dia. Num ambiente fechado antes, as datas antigas ficam sem PDF (sem recomposição, D5 da E13 do servidor). A E13 mostra a data sem arquivo como estado vazio.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e08.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e08.md), com 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): rodada 0 bloqueada com 8 Importantes (resultado desconhecido com prazo igual à espera do servidor, data enviada diferente da confirmada, execução nova e versão no tópico, data do topo só com a área aberta, "Ir para o caixa" em turno alheio, fatias não verticais, critérios sem teste, critério 4 × D2), todos corrigidos; rodada 1 **aprovada com notas**.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `9bdf560`:
  - documentação: `9bdf560` (início), `451d863`, `136172b` e `f8e4e30` (plano e revisão) e o commit deste handoff. Nos quatro primeiros o `Soul: orquestrador` ficou num parágrafo separado do `Co-Authored-By` e o git não o lê como trailer (aviso `SEM_SOUL`, julgado justificado: só documentos);
  - **Task 1** (pendências antes de fechar e a área), `f8e4e30..cebf137`: `651d5c8` (core), `7206ec3` (área e aba "Pendências"); o testador adaptou os ataques das áreas (`e6a68c4`) e corrigiu as fixtures de papéis na rodada 1 (`cebf137`). Revisão de fatia (opus): 1 Importante (fixtures do Gerente, Recepcionista e Financeiro sem as permissões do fechamento), resolvido;
  - **Task 2** (execuções ao vivo e data do topo), `cebf137..7e1d305`: `fffe76d`, `dd8ea7e`, `fa288e7`; rodada 1 `52f7db1`, `7e1d305`. Revisão de fatia (opus): 1 Importante (o primeiro `Ready` era ignorado na aba e na casca), resolvido com 4 Menores;
  - **Task 3** (disparo e retomada), `7e1d305..f6f3681`: `297b409` (core, prazo de 60 s), `f6f3681` (aba, com `EndOfDayWrites.kt`). Revisão de fatia (opus): 0 Críticos, 0 Importantes;
  - **testador de etapa:** `fe956e3`, `0d73aa9` (`LiveEndOfDayCheck`), `54a5e9c` e `aabc233` (12 testes novos; 1 vermelho real);
  - **correção do fim da etapa, rodada 1:** `9b6325f` (o detalhe vai à versão maior depois do disparo, o vermelho do testador; `END_OF_DAY_ALREADY_CLOSED` abre a execução da data) e `4560f9f` ("Pendências" relê ao voltar à aba).
- **Revisão final** (`revisor-seguranca`, opus) sobre `9bdf560..f6f3681`: aprovada com ressalvas, 0 Críticos, 0 Importantes, 3 Menores novos (F1 a F3, corrigidos ou cobertos na rodada 1); triagem dos Menores adiados: só o teste da repetição aprovada com resultado desconhecido antes do merge (feito pelo testador). Re-revisão de `f6f3681..aabc233` (a correção e os testes do testador, julgados legítimos e fortes): **aprovada com ressalvas**, 0 Críticos e 0 Importantes; a ressalva era a verificação ao vivo, que rodou verde depois.
- **Critérios verificados:**
  - **`LiveEndOfDayCheck`** em `aabc233`, rodada pelo orquestrador uma vez no `zeny-front` recriado e semeado (seed 8,0 s): 1 teste, 0 pulados, 0 falhas. Pelos estados reais: a Recepcionista abre o turno `CX-2026-000001` e o deixa aberto; as pendências antes de fechar mostram 0 contas, 1 turno, 25 envios à FNRH e **0 Pix a alocar** (critério 1); o disparo da Recepcionista pede aprovação, o Gerente aprova pelo PIN, **2 POSTs (sem e com token) e 1 execução da data** (critério 4, pela D2); `COMPLETED` com as 11 etapas na ordem do servidor (`no-show` … `advance-business-date`), cada uma com o resultado, e o **topo 27/11/2026 → 28/11/2026 sem `reload`** (critério 3); pendências da execução `CASHIER_SHIFT_OPEN`=1, `PENDING_DEPARTURE`=2 e `FNRH_SUBMISSION_PENDING`=29, com o texto do servidor (critérios 2 e 6); uma chegada confirmada sem check-in aparece como "Não compareceu", com o histórico (critério 7); o turno é fechado no fim. O ambiente foi recriado e semeado de novo depois (regra 5).
  - **Testes de estado:** `pixToAllocateShowsFolioAmountAndConfirmation` e `pendingShowsUnknownMethodAndNegativeBalance` (critério 1); `runningResponseFollowsTheTopicWithoutAnotherPost`, `runningRunFollowsTheTopic` e `newerTopicVersionBeforeTheStartResponseIsNotLost` (critério 5); `runExistsWithoutRunIdRereadsTheRunOfTheDate` e `unknownStatusShowsOther` (critério 8); `startGoesThroughApprovalOnce`, `resumeGoesThroughApprovalOnce` e `approvedStartWithUnknownOutcomeNeverPostsAgain` (critério 4).
  - **Gate do projeto** em `aabc233`: `./gradlew build` BUILD SUCCESSFUL (4 min 49 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `f6f3681`; nenhuma dependência mudou depois): 6 `gradle.lockfile`, "No issues found".
  - **Integridade** (`check_test_integrity.py --base 9bdf560`, em `aabc233`): exit 1, com 3 `SEM_SOUL` (os commits de documento do orquestrador) e 2 `ASSERCAO_REMOVIDA` (a ordem das áreas e o Financeiro, substituídas por asserções exatas mais fortes), julgados justificados nas revisões.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  - Área própria "Fechamento do dia", com `endofday.runs.read` ou `reporting.pending.read`, entre "Escala" e "Gestão", com as abas "Pendências" e "Execuções", cada uma com a sua permissão.
  - **A casca assina o tópico `end-of-day`** (com `endofday.runs.read`) e relê a data do topo a cada execução, em qualquer área; quem não tem a permissão vê a data nova só no próximo `reload`.
  - "Ir para o caixa" só no turno do próprio usuário: o app não tem tela do turno de outro operador. Navegar até ele seria escopo novo.
  - "Fechar o dia" pede confirmação com a data e o aviso de irreversível; a data enviada é a confirmada, relida antes do `POST`; se ela muda com o diálogo aberto, o diálogo fecha sem enviar.
  - Disparo e retomada com prazo de 60 s no `core` (maior que a espera de 30 s do servidor); o resultado desconhecido mostra "Não foi possível confirmar o resultado do fechamento…", relê e abre a execução, sem reenviar; um novo disparo depois disso é outra confirmação, com `Intent` nova.
  - `END_OF_DAY_RUN_EXISTS` e `END_OF_DAY_ALREADY_CLOSED` mostram a mensagem do catálogo e abrem a execução da data.
  - "Pendências" relê ao voltar à aba; um fechamento automático com o usuário parado nela só aparece pelo "Atualizar".
  - "Retomar" só na execução `FAILED`; a `RUNNING` presa por queda (que o contrato também aceita) fica fora da tela.
- **Para o arquiteto:** o texto do critério 4 ("mesma `Idempotency-Key`") e o design §6.2 diante da D2 (ADR 0007): a repetição aprovada leva chave nova uma vez; o critério foi verificado pela D2, como na M2 E04.
- **Notas para a próxima etapa:**
  - A verificação ao vivo é `(set -a; . <arquivo 600>; set +a; ZENY_LIVE_END_OF_DAY=1 ./gradlew :app:test --tests '*LiveEndOfDayCheck*' --rerun --max-workers=2)`, com `ZENY_LIVE_VIEWER_*`/`RECEPTIONIST_*` e `ZENY_LIVE_APPROVER_*`. **Ela fecha a data do ambiente**: rode-a uma vez por `zeny-front` recriado e semeado, e recrie depois. O `--rerun` é obrigatório (o `app/build.gradle.kts` não declara `ZENY_LIVE_END_OF_DAY` como entrada).
  - Tags além do plano: `eod-open-folio-pix-<i>`, `eod-open-reservation-fnrh-<i>`, `eod-pending-error`, `eod-runs`, `eod-folio-dialog`, `eod-folio-dialog-close`, `eod-run-detail-close`.
  - Menores adiados: `askStart` sem guarda contra leitura velha da data (o `confirmStart` relê); a asserção de `staleAskStartReadNeverSendsTheOldDate` passa com a lista vazia; uma falha da `LiveEndOfDayCheck` pode mostrar o texto de uma pendência (número de turno ou UH) no relatório local; a `LiveEndOfDayCheck` não confere se o servidor é local (o opt-in é a única barreira); `listError` compartilhado entre "Carregar mais" e a releitura do tópico; duas leituras de `/runs` ao abrir a aba (a inicial e a do primeiro `Ready`); `EndOfDayRunsState.kt` com ~500 linhas e `EndOfDayScreen.kt` com 341 (o próximo a crescer deve ser dividido); `rememberFolioWiring` passou a `internal` e é usado por `app.endofday` (mover para `folio/` se outro o reutilizar).

---

## E09 — Tarefas do dia e distribuição — #concluida

**Objetivo:** a área Governança mostra as tarefas de uma data (por padrão, a data operacional), na ordem do servidor: primeiro as UHs com chegada, depois pela prioridade. Cada tarefa mostra a situação, o tipo de limpeza, a UH ou a área, a camareira e os créditos. A tela abre o detalhe e solicita uma tarefa avulsa numa UH ou numa área. A Governanta e o Gerente montam o plano do dia: pedem a sugestão do servidor, ajustam (movem, atribuem ou retiram tarefas) e publicam. A lista e o plano se atualizam ao vivo pelo tópico `housekeeping`.

**Por que agora:** é a rotina da governanta todas as manhãs, e as etapas E10 e E11 partem desta área.

**Dependências:** nenhuma dentro deste roadmap (exige o gate do M5 e o servidor fixado em `8c563cda0575` ou depois, M0 E04).

**Escopo:**

- **Tarefas:** `GET /api/v1/housekeeping-tasks` (com a data) e `GET /api/v1/housekeeping-tasks/{id}`; `POST /api/v1/housekeeping-tasks` (avulsa).
- **Plano do dia:**
  - `GET /api/v1/assignment-plans/{date}`, com o `404 ASSIGNMENT_PLAN_NOT_FOUND` tratado como "sem plano";
  - `POST …/{date}/suggest`, `PATCH /api/v1/assignment-plans/{date}` e `POST …/{date}/publish`, todos com `If-Match`.
- **Tempo real:** o tópico `housekeeping`, assinado só com `housekeeping.tasks.read`. `housekeeping.task` relê a tarefa, `housekeeping.assignment-plan` relê o plano, e o `reset` recarrega.
- **Menu:** a área aparece com `housekeeping.tasks.read`. As ações seguem as permissões efetivas: avulsa com `housekeeping.tasks.request`, plano com `housekeeping.assignments.manage`.

**Fora de escopo:**

- execução e inspeção (E10);
- achados e danos (E11);
- tipos de limpeza e faxinas programadas (M7 E13);
- a visão da Camareira ([ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md)).

**Critérios de aceite:**

- [x] Como Governanta, a lista da data operacional do seed mostra as tarefas na ordem do servidor, e uma situação desconhecida aparece como "Outro (VALOR)".
- [x] Uma avulsa criada como Recepcionista aparece na lista dela na hora e na da Governanta ao atualizar. A publicação do plano feita pela Governanta atualiza a lista do Gerente, em outra sessão, em até 2 s, sem recarregar.
- [x] Sugerir, mover uma tarefa para outra camareira e publicar deixa as tarefas `ASSIGNED`, com a camareira e a posição do plano. Uma publicação com versão velha trata o `412`, relendo o plano.
- [x] Como Recepcionista, a área mostra a lista e a avulsa, sem as ações do plano. Um usuário só com `OWN` em `housekeeping.tasks.execute` (a Camareira do seed) não vê a área (ADR 0015).
- [x] As recusas da distribuição aparecem em pt-BR no campo ou na tarefa, sem `code` cru. Entre elas, `ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED` e `ASSIGNMENT_TASK_NOT_ASSIGNABLE`.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front` com duas sessões.

**Revisão humana:** não

**Notas para o plano:**

- Num banco recém-criado, não há tarefas até um check-out, uma troca de UH, uma avulsa ou um fechamento. Confira o que o seed já faz. Se faltar material, a etapa amplia o seed com check-outs ou avulsas (ver H4 para a distribuição).
- O tópico `housekeeping` só publica a publicação do plano, as transições da execução e a inspeção (ARCHITECTURE §10 do servidor). A criação da avulsa, a sugestão e o ajuste não publicam, então a lista tem "Atualizar", e quem escreveu segue pelo retorno da escrita.
- É o primeiro `PATCH` do contrato. A fachada do `core` usa o método gerado pelo ogen, caracterizado na M0 E04.
- O plano tem `If-Match` em toda escrita, e só a publicação muda as tarefas. A sugestão e o ajuste mexem só no rascunho.
- A tarefa terminada sai do plano publicado sem aviso (D12 da M6 E04 do servidor).
- O `employeeId` nulo num item do `PATCH` deixa a tarefa no plano sem camareira (descrição da operação).
- Desde o pin `c942a356df5f` (M0 E05; M6 E22 do servidor), a sugestão do plano considera a hora prevista de chegada da reserva (E14). A tela mostra a ordem que o servidor devolve, sem reordenar.
- Partes independentes, para as ondas do plano: a lista com a avulsa e o plano do dia usam operações distintas. O tópico `housekeeping` serve aos dois e vem antes.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- A distribuição sem camareira escalada no seed (H4). O roteiro mostra a publicação sem atribuição, e a lacuna fica registrada.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e09.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e09.md), com 3 fatias. Revisão de arquitetura (`revisor-arquitetura`, opus): rodada 0 bloqueada com 6 Importantes (versão da tarefa da lista inexistente no contrato, origem dos dados das tarefas do plano, chave do setor ausente no `core` e regra de turno, Task 2 acima de 12 arquivos, renomear a role do PF-01, dependência não declarada), todos corrigidos; rodada 1 **aprovada com notas**. Depois da revisão da Task 1, a Task 3 ganhou o critério dos nomes das camareiras na aba "Tarefas" (nenhuma fatia o cobria).
- **Retomada:** a sessão do orquestrador foi fechada no meio da Task 1 (core commitado em `e18a330`, app sem commit). Um desenvolvedor novo conferiu e completou o trabalho herdado, sem descartá-lo.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `8ee88e1`:
  - documentação: `8ee88e1` (início), `cedd4cb`, `2478fe2` (PF-07), `6b2a915`, `25ed700` (plano e revisão), `4b96223` (critério novo da Task 3) e o commit deste handoff;
  - **Task 1** (aba "Tarefas" ao vivo), `25ed700..495a969`: `e18a330` (core), `a7c5549` (app); o testador adaptou os ataques do mapa à regra das abas (`495a969`). Revisão de fatia (opus): aprovada, 0 Críticos, 0 Importantes;
  - **Task 2** (avulsa e seed), `4b96223..0d86726`: `b355281` (core), `3d02919` (app), `e86e236` (seed e role de demo); o testador adaptou os ataques do `UserSeeder` à segunda role (`0d86726`). Revisão de fatia (opus): aprovada, 0 Críticos, 0 Importantes; as 28 asserções trocadas (uma role → duas) julgadas justificadas;
  - **Task 3** (plano do dia e nomes), `0d86726..9de10d4`: `c2f1a7f` (core, `HousekeepingPlanFacade`, `Department.key`), `9de10d4` (aba "Plano do dia"). Revisão de fatia (opus): aprovada, 0 Críticos, 0 Importantes;
  - **testador de etapa:** `5c61a2f` (ataques; 2 vermelhos reais) e `a563153` (`LiveHousekeepingTasksCheck`);
  - **correção do fim da etapa, rodada 1:** `9a43b4c` (resultado desconhecido da avulsa como o `core` classifica: o vermelho do testador), `a550dc9` (a data operacional da avulsa relida quando falha, com aviso), `3007f52` (UH estável da terceira avulsa do seed), `6ed47b0` (`ASSIGNMENT_TASK_NOT_ASSIGNABLE` sem linha à vista vai à mensagem do plano).
- **Revisão final** (`revisor-seguranca`, opus) sobre `8ee88e1..9de10d4`: **aprovada com ressalvas**, 0 Críticos, 0 Importantes, 3 Menores novos; triagem: só a data operacional lida uma vez pelo formulário antes do merge. Seção "Revisão de arquitetura" × ledger: batem. Re-revisão de `9de10d4..6ed47b0` (a correção e os testes do testador, julgados legítimos e fortes): os 4 achados resolvidos, 0 Críticos, 0 Importantes.
- **Critérios verificados:**
  - **`LiveHousekeepingTasksCheck`**, rodada pelo orquestrador no `zeny-front` semeado, em `a563153` e de novo em `6ed47b0`: 4 testes, 0 pulados, 0 falhas. Pelos estados reais: a Governanta vê as tarefas da data operacional na ordem do servidor, iguais às da API (critério 1); a avulsa da Recepcionista aparece na lista dela na hora e na da Governanta ao "Atualizar" (critério 2); a Governanta sugere, move uma tarefa para a outra camareira escalada e publica, e as tarefas ficam `ASSIGNED` com a camareira e a posição (critério 3); a outra sessão viu a atribuição em 104 ms e 81 ms, sem recarregar (critério 2); a publicação com a versão anterior recebe `412` e a tela relê o plano (critério 3); a Recepcionista não tem a aba "Plano do dia" (critério 4).
  - **Testes de estado e de casca:** `unknownStatusShowsOther` (critério 1); `requestAppearsInTheListAtOnce` e `publicationUpdatesAnotherSessionList` (critério 2); `suggestMoveAndPublishAssignTheTasks` e `staleVersionPublishRereadsThePlan` (critério 3); `receptionistSeesListAndRequest`, `receptionistHasNoPlanTab`, `housekeepingAreaFollowsTasksRead` e `AreasTest.housekeepingIsOfferedWithStatusOrTasksRead` (critério 4: a Camareira, só com `housekeeping.tasks.execute`, não vê a área; o ambiente não tem credencial da Camareira para a verificação ao vivo); `distributionRefusalsLandOnTheFieldOrTheTask` e `notAssignableWithoutAVisibleTaskGoesToThePlanMessage` (critério 5).
  - **Seed** contra o `zeny-front`: "Tarefas de governança: 3 avulsas criadas" e "perfis: 1 criados, 1 já existiam"; reexecuções (também com o código da correção) com 0 criadas e 3 já existiam, e perfis 0/2.
  - **Gate do projeto** em `6ed47b0`: `./gradlew build` BUILD SUCCESSFUL (4 min 57 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `9de10d4`; nenhuma dependência mudou na etapa): 6 `gradle.lockfile`, "No issues found".
  - **Integridade** (`check_test_integrity.py --base 8ee88e1`, em `6ed47b0`): exit 1, com 28 `ASSERCAO_REMOVIDA` nos testes do `UserSeeder` (uma role de demo → duas, com asserções iguais ou mais fortes), julgadas justificadas nas revisões.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  - **Perfil de demo da Recepção (PF-07):** o seed dá à Recepcionista a role "Consulta de tipos de limpeza (demo)" (`housekeeping.config.read` `ALL`), porque a avulsa exige o tipo e o modelo padrão da Recepção não lê os tipos. Efeito colateral: a Recepcionista do seed também lê os créditos e as faxinas programadas (só leitura). Com o modelo padrão, a avulsa fica indisponível para a Recepção no desktop, com o aviso, até o servidor atender o PF-07.
  - Tarefas e plano como abas da Governança ("Tarefas" e "Plano do dia"); a área aparece com `rooms.status.read` ou `housekeeping.tasks.read`, e "Mapa", "Divergências" e "Bloqueios" só com `rooms.status.read`.
  - A avulsa sem `Idempotency-Key` (o contrato não a tem): resposta ilegível, sessão encerrada, 5xx (com ou sem corpo) e falha de rede contam como resultado desconhecido, com o aviso fixo e a lista relida, sem reenvio; o `409 HOUSEKEEPING_TASK_ALREADY_EXISTS` impede a duplicata.
  - "Sugerir" sobre um plano já existente refaz o rascunho sem pedir confirmação (o plano não pedia); um clique errado desfaz os ajustes. Acrescentar a confirmação é uma mudança pequena, se o usuário quiser.
  - Mover uma tarefa a leva ao fim da lista da camareira escolhida; não há reordenação dentro de uma camareira.
  - "Fora do plano" mostra só as `PENDING` da data; as de datas anteriores entram pela sugestão.
- **Para o arquiteto:** o ADR 0015 chama de "(PF-07)" a alternativa descartada da leitura `OWN`; hoje o PF-07 é outro pedido (tipos de limpeza legíveis com `housekeeping.tasks.request`).
- **Notas para a próxima etapa (E10 e E11):**
  - A verificação ao vivo é `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_HOUSEKEEPING=1 timeout 1200 ./gradlew :app:test --tests '*LiveHousekeepingTasksCheck' --rerun)`. Exige o seed do dia e deixa no ambiente uma avulsa nova e o plano publicado a cada execução. O ambiente não tem senha do Gerente (só o PIN do aprovador): a "outra sessão" é a Recepcionista.
  - **Obrigatório na E10:** o estado do plano relê tudo (plano, todas as páginas das tarefas, as de outra data, a escala e os setores) a cada `housekeeping.task`, mesmo com a aba fechada; a execução multiplica esses eventos. Coalesça as releituras ou releia só com a aba visível, e guarde os setores.
  - A lista "Tarefas" volta à primeira página (50) a cada recarga automática (`housekeeping.assignment-plan`, `reset`, id desconhecido da data); uma rajada de ids desconhecidos reinicia a carga. A E10 deve preservar as páginas carregadas.
  - Menores adiados: a resposta da lista da mesma geração pode sobrescrever uma releitura por id mais nova; os nomes de tipos e áreas são lidos uma vez por abertura da área; a escala que falha por rede deixa o seletor vazio sem aviso, e o seletor mantém a camareira depois de `ASSIGNMENT_EMPLOYEE_NOT_SCHEDULED`; `ASSIGNMENT_TASK_NOT_ASSIGNABLE` com ids mistos marca só os visíveis; o diálogo da avulsa sem UH nem área (perfil sem as duas leituras) fica sem aviso; `AdHocTaskSpec` do seed com `notes` no `toString` (texto fixo de demo); a data operacional do formulário não é relida na virada do dia; alguns testes comparam constantes. `HousekeepingPlanState.kt` tem 475 linhas (a montagem pura está em `HousekeepingPlanView.kt`): o próximo a crescer deve ser dividido.
  - Tags além do plano: `hk-plan-target-*` (o seletor de camareira) e `hk-request-date-error`. As tags `hk-plan-move-<n>` e `hk-plan-remove-<n>` usam o índice da linha.

---

## E10 — Execução e inspeção das tarefas — #concluida

**Objetivo:** no detalhe da tarefa, a Governanta ou o Gerente registra a execução: inicia, pausa, retoma, recusa (não perturbe ou recusa do hóspede), tenta de novo e conclui, respondendo o checklist da tarefa, com foto quando o item pede. Depois, inspeciona a UH: inicia e conclui a inspeção, aprovando ou reprovando com os itens reprovados. Também há a inspeção voluntária de uma UH limpa. O mapa de UHs e a lista mostram o efeito ao vivo.

**Por que agora:** fecha o ciclo da limpeza que o mapa (E01) mostra, e é o que o desktop faz no lugar do mobile, pela Governanta (ADR 0015).

**Dependências:** E09 e E03 (o formulário de respostas do checklist).

**Escopo:**

- **Execução:** `POST /api/v1/housekeeping-tasks/{id}/start`, `/pause`, `/resume`, `/refuse`, `/retry` e `/complete`, com `If-Match`. A conclusão leva as respostas, a observação de ocupação e as fotos enviadas por `POST /api/v1/files`.
- **Inspeção:** `POST /api/v1/housekeeping-tasks/{id}/inspection/start` e `/inspection/complete`, com `If-Match`; `POST /api/v1/room-inspections`, a voluntária.
- **Ações por permissão:** execução com `housekeeping.tasks.execute`, inspeção com `housekeeping.inspections.perform`.

**Fora de escopo:**

- comandos offline e o feed da camareira (mobile; ADR 0015);
- o editor dos modelos de checklist de limpeza e de inspeção (M7 E08).

**Critérios de aceite:**

- [ ] Como Governanta, iniciar e concluir uma tarefa de saída do seed com o checklist respondido leva a tarefa a aguardar inspeção (ou a concluída, se o tipo não exige inspeção) e a UH a Limpa no mapa de outra sessão, em até 2 s.
- [ ] Concluir com item obrigatório sem resposta mostra o erro no item (`CHECKLIST_REQUIRED_ITEMS_MISSING`), e nada muda.
- [ ] A inspeção reprovada leva a UH a Suja e a tarefa a `REJECTED`, com os itens reprovados. Iniciar de novo a refaz, e a inspeção aprovada leva a UH a Inspecionada.
- [ ] Recusar por "não perturbe" uma tarefa de UH ocupada liga o sinal na UH. "Tentar de novo" devolve a tarefa a `ASSIGNED`.
- [ ] Uma ação com a versão velha trata o `412`, relendo a tarefa. Uma transição que o servidor recusa (`HOUSEKEEPING_TASK_TRANSITION_NOT_ALLOWED`) aparece em pt-BR.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front` com duas sessões.

**Revisão humana:** não

**Notas para o plano:**

- Decisões do servidor (M6 E04 e E05 dele):
  - `start` só até a data operacional, e a tarefa de data posterior dá `422 HOUSEKEEPING_TASK_NOT_DUE`;
  - quando a Governanta inicia a tarefa, ela vira a executora do checklist, e a foto obrigatória é de quem iniciou;
  - `AWAITING_INSPECTION` só quando a conclusão deixou a inspeção pendente na UH;
  - `answers` não nulo numa tarefa sem checklist dá `400`;
  - `foundGuestCount` sem `foundOccupancy` dá `REQUIRED`;
  - numa tarefa sem modelo de inspeção, o `inspection/complete` abre e conclui numa chamada, e com modelo, sem início, dá `409 HOUSEKEEPING_INSPECTION_NOT_STARTED`;
  - numa UH limpa com inspeção pendente, a inspeção voluntária dá `409 HOUSEKEEPING_INSPECTION_USE_TASK`.
- A resposta das ações traz a tarefa com a versão nova: a tela segue com ela, sem reler. O tópico `housekeeping` atualiza as outras sessões.
- Partes independentes, para as ondas do plano: a execução e a inspeção usam operações distintas. A inspeção voluntária é independente das duas.

**Bloqueios:** Nenhum bloqueio conhecido. **Desbloqueada em 2026-12-03:** o usuário respondeu à pergunta do N7, por entrevista, pela opção 1 (recomendada): ficar com o revisor. O próximo orquestrador declara no plano que a Task 3 depende das Tasks 1 e 2, junta os itens reprovados à tarefa no `HousekeepingExecutionFacade.completeInspection` (`core`), retoma a revisão de arquitetura (rodada 3), grava a seção "Revisão de arquitetura" e executa. O registro do bloqueio fica abaixo, como histórico.

- **Causa (histórico):** divergência persistente na revisão de arquitetura do plano. Depois de 2 rodadas de correção, o `revisor-arquitetura` ainda bloqueia por 1 Importante (N7): a Task 3 usa o `InspectionOutcome` da Task 2 (os itens reprovados vêm de `inspection.rejectedItems`) sem declarar a dependência, e o arquivo que junta os itens à tarefa não está nas Áreas dela. Pelo protocolo do orquestrador, bloqueio depois da 2ª rodada vai ao usuário.
- **Evidência:** rodada 0 bloqueada (1 Crítico, 4 Importantes, 8 Menores), rodada 1 bloqueada (1 Importante, 6 Menores) e rodada 2 bloqueada (1 Importante), todas pelo mesmo revisor (opus). O plano está em `b2d9f2c`, sem a seção "Revisão de arquitetura" preenchida.
- **Impacto:** nenhum código da E10 foi escrito (só documentos: início, plano, PF-08). A E11 não depende da E10 e segue; o gate E07 depende dela.
- **Ação de desbloqueio:** a resposta do usuário à pergunta das "Decisões para o usuário" abaixo. Com a opção recomendada, o próximo orquestrador aplica a correção do N7 no plano, retoma a revisão (rodada 3), grava a seção "Revisão de arquitetura" e executa.
- **Recorte de inauguração (2026-11-27):** a decisão N7 fica para depois da inauguração de 03/12. Até lá, a pergunta não é levada ao usuário e a etapa segue `#bloqueada`.

**Riscos e mitigação:**

- O seed sem modelo de checklist de limpeza ou de inspeção. A tarefa conclui sem checklist, e o critério do item obrigatório usa um modelo criado pelo seed (H1).

**Evidências e handoff:**

- **Estado (2026-12-03): `#concluida`** (sessão única do `/dev:etapa`, branch `roadmap/m6-governanca-operacao` recriada da `main` `786384e1`), desbloqueada pela resposta do usuário ao N7 (ver "Bloqueios"). Estado anterior (2026-11-27): `#bloqueada`, antes da execução.
- **Handoff (2026-12-03):**
  - **Commits:** `6063d207` (plano), `b1ee503f` (core: `HousekeepingExecutionFacade`; N7 aplicado, a conclusão da inspeção junta os itens reprovados à tarefa), `3188d1d2` (execução e inspeção no detalhe), `0649430b` ("Inspecionar UH" no mapa), `9ffdc43a` (painel e retomada do checklist), `1c28008a` (releituras coalescidas), `c611bc31` (modelos do seed), `a88987e7` (docs dos módulos), `7e9e3bb4` (detekt), `d9db5c33` (correção da revisão) e o commit deste handoff.
  - **Revisão** (`dev:revisor`): aprovado com notas, 1 Importante (a inspeção aberta se perdia ao fechar o detalhe com o início em voo) e 1 Menor (resposta velha regredia a tarefa das ações), corrigidos com teste (`closingWithTheInspectionStartInFlightKeepsItInTheSession`, `olderWrittenTaskDoesNotRegressTheActions`). Gate: `./gradlew build` verde no HEAD; `bash tests/run.sh` verde (106 arquivos, em duas partes por causa do teto de 10 min) antes da correção, que só tocou código e testes do `app`. `checa_testes.py`: limpo.
  - **Critérios (pelo cliente, com a porta falsa que simula as transições do servidor):** 1 `startPauseResumeComplete`, `completionWithoutInspectionEndsDone`; 2 `missingRequiredItemsLandOnTheItems`; 3 `inspectionWithChecklistRejectsWithTheItems`, `inspectionApprovedCompletesTheTask`; 4 `refuseAndRetry`; 5 `staleVersionRereadsTheTask`, `preconditionRequiredAlsoRereads`, `transitionRefusedShowsTheCatalogAndRereads`. O efeito no mapa de outra sessão (UH Limpa/Suja/Inspecionada, sinal de não perturbe) é do servidor e chega pelo tópico `rooms` da E01; **a inspeção manual com duas sessões no `zeny-front` não foi feita** (sessão sem usuário) e vai à lista de validações do gate E07.
  - **Dívida:** sem `LiveHousekeepingExecutionCheck` (verificação ao vivo); o plano do dia nasce "visível" e relê por evento até a aba ser aberta e fechada uma vez (Menor da revisão); a data operacional do detalhe é lida uma vez, sem nova tentativa (Menor); "Reprovar" sem checklist conclui sem confirmação (Menor); `HousekeepingTasksState.kt` tem ~660 linhas (dividir no próximo crescimento).
  - **Decisões para o usuário** (tomadas pela opção recomendada, revisáveis): sem souls nem rodada 3 do `revisor-arquitetura` (o `/dev:etapa` substitui o protocolo antigo; o N7 foi aplicado como a opção 1 pedia); a porta da execução é uma interface própria (`HousekeepingExecutionSource`) em vez de crescer a `HousekeepingTasksSource`; o registro das inspeções abertas é por sessão no processo (`OpenInspections.forSession`), não persiste ao reiniciar o app (até o PF-08); sem a porta das tarefas, o seed não cria os modelos de limpeza e de inspeção.
  - **Notas para a próxima etapa (gate E07):** o roteiro do M6 deve citar as linhas `Modelo de checklist "Limpeza da UH (demo)": …` e `Modelo de checklist "Inspeção da UH (demo)": …` do seed e dizer para concluir a inspeção na mesma sessão que a abriu.
- **Plano curto (2026-12-03):** segue o plano detalhado abaixo, com a correção do N7 aplicada (a Task 3 depende das Tasks 1 e 2; os itens reprovados entram na tarefa devolvida por `HousekeepingExecutionFacade.completeInspection`, no `core`). Sem souls nem testador: a mesma sessão implementa, com TDD, e um revisor independente lê o diff no fim.
  1. **Task 1 (execução):** `core` — `HousekeepingExecutionFacade` (6 ações com `If-Match`/`ETag`, `TaskCompletion`, `RefusalReason`, `ChecklistItemsMissing`), `HousekeepingTask.checklistExecutionId`, `ZenyCore.housekeepingExecution`; `app` — porta (`HousekeepingTasksSource`), `open` lendo por id, `applyWritten`, `HousekeepingExecutionState` e `HousekeepingExecutionPanel` no detalhe. Testes: `HousekeepingExecutionFacadeTest`, `HousekeepingExecutionStateTest`, `HousekeepingTasksStateTest` (critérios 1, 2, 4 e 5).
  2. **Task 2 (inspeção):** `core` — `startInspection`, `completeInspection` (tarefa devolvida com `rejectedItems` da inspeção), `inspectRoom`; `app` — `OpenInspections` da sessão, inspeção no estado e no painel, "Inspecionar UH" no `RoomActionsState`. Testes do critério 3, da inspeção aberta e da voluntária.
  3. **Task 3 (depende das Tasks 1 e 2):** releituras coalescidas do plano (só com a aba visível, setores guardados), páginas preservadas na recarga da lista, `rejectedItems` no detalhe e os modelos de limpeza e de inspeção no seed (restritos ao tipo de saída).
  - **Riscos:** versão velha e eventos da própria ação (regra de versão única na lista); observações perdidas pela resposta das ações; inspeção aberta fora da sessão (aviso fixo, PF-08); arquivos grandes (`HousekeepingTasksState` 512 linhas, `HousekeepingPlanState` 497): extrair em arquivos novos em vez de crescer.
  - **Verificação:** verificação rápida por módulo tocado antes de cada commit; gate no fim; a verificação ao vivo só se o ambiente `zeny-front` estiver de pé.
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e10.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e10.md), com 3 fatias: a execução da tarefa (com o checklist de limpeza pelo formulário da E03, as respostas enviadas na conclusão), a inspeção (com a inspeção voluntária no mapa) e as releituras coalescidas da E09 mais os modelos de checklist do seed.
- **Revisão de arquitetura** (`revisor-arquitetura`, opus):
  - rodada 0 bloqueada: C1 — a inspeção aberta não se acha pela lista de execuções (o sujeito do checklist da inspeção é `housekeeping.inspection` mais o id da inspeção, conferido no servidor fixado); I1 — dois donos da tarefa aberta e a versão regredindo; I2 — `open` não lia por id; I3 — Task 2 acima de 12 arquivos; I4 — a linha do seed quebrava testes e o texto do roteiro;
  - rodada 1 bloqueada: a Task 2 ainda acima de 12 arquivos;
  - rodada 2 bloqueada: N7 (acima).
- **Pedido ao servidor:** PF-08 "Inspeção aberta legível na leitura da tarefa de governança" (`docs/pedidos-servidor.md`; captura `00 Inbox/2026-11-27 - ZenyHotelManager - pedido do front PF-08 …`). A E10 não depende dele: na mesma sessão, o desktop guarda a inspeção que abriu; fora dela, mostra um aviso e nunca conclui sem checklist.
- **Commits:** `e888322` (início), `e826708` (plano), `68136f6` (revisão e PF-08), `b2d9f2c` (segunda revisão) e o commit deste bloqueio, todos de documento (`Soul: orquestrador`).
- **Decisões para o usuário:**
  - **Pergunta (respondida pelo usuário em 2026-12-03, por entrevista: opção 1, a recomendada):** como seguir com o plano da E10 depois do bloqueio da 2ª rodada (N7)? Opções: (1, recomendada) ficar com o revisor: declarar que a Task 3 depende das Tasks 1 e 2, juntar os itens reprovados à tarefa no `HousekeepingExecutionFacade.completeInspection` (`core`) e fazer a rodada 3; (2) tirar da etapa os itens reprovados no detalhe (era Menor; o critério 3 se cumpre pela resposta da inspeção) e fazer a rodada 3; (3) aprovar o plano sem nova rodada, com a correção da opção 1 aplicada pelo orquestrador.
  - Tomadas pela opção recomendada (revisáveis): os modelos de checklist de limpeza e de inspeção do seed, restritos ao tipo de limpeza de saída, revertem a decisão da E03 (`OTHER`) só para essas tarefas; a inspeção que fica aberta quando o app fecha não se conclui pelo desktop até o PF-08 (o roteiro diz para concluir na mesma sessão); "Inspecionar UH" (inspeção voluntária registrada no servidor) convive com a transição manual "Inspecionada" da E01; a "tarefa de saída do seed" do critério 1 é uma avulsa do seed com o tipo de limpeza de saída (o seed não faz check-out).
- **Notas para a próxima etapa:** o plano já traz os fatos do contrato e do servidor fixado conferidos (ações, inspeção, sujeito do checklist, aplicabilidade dos modelos, permissões) e as notas obrigatórias que vieram da E09 (Task 3).

---

## E11 — Achados e perdidos e danos — #concluida

**Objetivo:** na área Governança, a equipe registra um item achado ou um dano numa UH ou numa área. Quem gere os achados define o local de guarda, devolve o item (a quem) ou, depois do prazo de guarda, descarta ou doa. Quem gere os danos revisa (valor final, código de lançamento, reserva vinculada), cobra na conta aberta da reserva ou dispensa, com o motivo.

**Por que agora:** completa a governança com o que mais aparece na operação e liga a governança à conta do hóspede (M4).

**Dependências:** E09 (a área Governança).

**Escopo:**

- **Achados:**
  - `GET`/`POST /api/v1/lost-and-found-items`, `GET …/{id}` e `PUT …/{id}/storage-place`;
  - `POST …/{id}/return`, `/discard` e `/donate`, com `If-Match`.
- **Danos:**
  - `GET`/`POST /api/v1/damage-reports` e `GET …/{id}`;
  - `POST …/{id}/review`, `/charge` e `/waive`, com `If-Match`.
- **Permissões:**
  - registrar e ver os próprios com `housekeeping.occurrences.report`;
  - gerir com `housekeeping.lostfound.manage` (no modelo, do Gerente, da Governanta e da Recepção) e `housekeeping.damages.manage` (do Gerente e da Recepção, sem a Governanta), conforme a tabela do ADR 0015 e o servidor fixado (corrigido na execução da E11, 2026-11-27).

**Fora de escopo:**

- o registro offline (mobile);
- o lançamento manual na conta, que é da M4.

**Critérios de aceite:**

- [x] Registrar um item achado numa UH do seed o mostra `STORED` na lista. Descartar antes do prazo mostra em pt-BR a recusa `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` e não muda nada.
- [x] Devolver o item grava a quem, e o "a quem" só aparece para quem gere os achados.
- [x] Registrar um dano numa UH ocupada, revisar com valor e código de lançamento e cobrar faz o lançamento aparecer na conta da hospedagem (M4), em outra sessão.
- [x] Cobrar um dano não revisado mostra em pt-BR a recusa `HOUSEKEEPING_DAMAGE_NOT_REVIEWED`. Dispensar grava o motivo, e o dano não aparece na conta.
- [x] As telas de descarte, doação e dispensa avisam que o texto livre fica gravado e não deve levar dado pessoal.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- Avisos do servidor ao front (M6 E06 dele, fim do lote E20–E06):
  - o custo vai como texto decimal, até 2 casas e `99999.99`;
  - na revisão do dano, a tela envia o `reservationId` atual;
  - descarte, doação e dispensa levam o aviso de texto livre.
- A cobrança lança pela `BillingApi` do servidor só com `housekeeping.damages.manage`. A conta precisa ser uma conta aberta da reserva vinculada: inexistente dá `400 HOUSEKEEPING_DAMAGE_UNKNOWN_FOLIO`, e encerrada ou de outro dono dá `409 HOUSEKEEPING_DAMAGE_FOLIO_INVALID`. Reaproveite a escolha de conta da M4.
- O dano que vem de uma tarefa de saída ou de troca de UH nunca vincula reserva (ARCHITECTURE §6.2 do servidor). Os achados e danos que um checklist abre (`OPEN_OCCURRENCE`) aparecem com origem `CHECKLIST`.
- Confira o que a Camareira (`OWN`) consegue com o modelo padrão. Por exemplo, se ela lê as UHs e as áreas para escolher o local. Registre no handoff (ADR 0015, item 2).
- Partes independentes, para as ondas do plano: achados e danos usam operações distintas e não dependem um do outro.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Um dano cobrado por engano na demo. A cobrança pede confirmação com o valor e a conta, e o roteiro usa um hóspede do seed criado para isso.

**Evidências e handoff:**

- **Estado (2026-11-27): `#concluida`.**
- **Plano:** [`docs/superpowers/plans/2026-11-27-m6-governanca-operacao-e11.md`](../superpowers/plans/2026-11-27-m6-governanca-operacao-e11.md), com 3 fatias. Revisão de arquitetura **dispensada** (nenhum gatilho: sem ADR criado ou contrariado, sem contrato público, persistência, fronteira de módulo nem peça nova de runtime); a revisão final confirmou a dispensa contra o diff.
- **Commits** na branch `roadmap/m6-governanca-operacao`, com `MERGE_BASE` `59a270c`:
  - documentação: `59a270c` (início), `815279b` (plano), `dc22192` (o PF-08 na tabela de controle, que fazia `test_docs_ataque.sh` falhar) e o commit deste handoff;
  - **Task 1** (achados), `815279b..edb7cde`: `6c86929` (core, `LostAndFoundFacade`), `edb7cde` (aba "Achados"). Revisão de fatia (opus): aprovada, 0 Críticos, 0 Importantes;
  - **Task 2** (danos), `edb7cde..f318682`: `d6c8a96` (core, `DamageReportsFacade`), `f318682` (aba "Danos"). Revisão de fatia (opus): aprovada, 0 Críticos, 0 Importantes;
  - **Task 3** (seed), `f318682..5612660`: `5612660` (`OccurrenceSeeder`). Revisão de fatia (sonnet): aprovada;
  - **testador de etapa:** `b3dd1a1` (ataques, `CoreOccurrenceGatewayTest`, `OccurrenceSeederAtaqueTest`, `LiveOccurrencesCheck`; 3 vermelhos reais);
  - **correção do fim da etapa, rodada 1:** `d890b41` (os achados esperam a releitura depois de uma recusa e não reenviam o registro de resultado desconhecido) e `367b468` (a confirmação da cobrança exige o código e o valor, e mostra o titular da conta).
- **Revisão final** (`revisor-seguranca`, opus) sobre `59a270c..dc22192`: **aprovada com ressalvas**, 0 Críticos, 2 Importantes (o registro de achado reenviável depois de resultado desconhecido; a confirmação da cobrança sem o código e com o aviso "conta do hóspede" para conta faturada a empresa), ambos corrigidos na rodada 1. Re-revisão de `dc22192..367b468` (sonnet; a correção e os testes do testador, julgados legítimos e fortes): os achados resolvidos, 0 Críticos, 0 Importantes.
- **Critérios verificados:**
  - **`LiveOccurrencesCheck`**, rodada pelo orquestrador no `zeny-front` semeado, em `b3dd1a1` e de novo em `367b468`: 4 testes, 0 pulados, 0 falhas. Pelos estados reais: a Governanta registra um achado numa UH do seed e ele aparece `STORED`; descartar antes do prazo mostra `HOUSEKEEPING_LOST_FOUND_NOT_EXPIRED` em pt-BR e nada muda (critério 1); a Recepcionista devolve com "a quem", visível a quem gere — a Recepcionista e a Governanta, que no modelo gere os achados (critério 2); um dano numa UH ocupada é revisado com valor e código e cobrado, e o lançamento aparece na conta lida em outra sessão (critério 3); cobrar um dano não revisado mostra `HOUSEKEEPING_DAMAGE_NOT_REVIEWED` em pt-BR, e a dispensa grava o motivo sem lançamento (critério 4).
  - **Testes de estado:** `registeredItemShowsStoredInTheList`, `discardBeforeExpiryShowsTheRefusal` (critério 1); `returnRecordsToWhomForManagersOnly`, `reporterSeesNoManagementOrReturnedTo` (critério 2); `reviewThenChargeLandsOnTheFolio`, `reviewKeepsTheCurrentReservation` (critério 3); `chargeBeforeReviewShowsTheRefusal`, `waiveRecordsTheReason`, `withoutReservationOnlyWaives` (critério 4); `discardAndDonateWarnTheTextIsRecorded`, `waiveWarnsTheTextIsRecorded` (critério 5).
  - **Seed** contra o `zeny-front`: "Achados e danos: 2 criados, 0 já existiam"; a segunda execução, "0 criados, 2 já existiam".
  - **Gate do projeto** em `367b468`: `./gradlew build` BUILD SUCCESSFUL (9 min 29 s) e `bash tests/run.sh` com 77 arquivos, 0 falhas, 1 com casos pulados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `5612660`; nenhuma dependência mudou na etapa): 6 `gradle.lockfile`, "No issues found".
  - **Integridade** (`check_test_integrity.py --base 59a270c`, em `367b468`): exit 0, nenhum apontamento.
- **Decisões para o usuário** (tomadas pela opção recomendada; revisáveis):
  - Abas "Achados" e "Danos" na área Governança, cada uma com a sua permissão.
  - A revisão do dano mantém ou retira o vínculo à reserva; trocar por outra reserva hospedada ficou fora (exigiria a busca de hospedadas na tela do dano).
  - A Camareira fica fora das ocorrências no desktop: ela tem `housekeeping.occurrences.report` `OWN`, mas não lê UHs nem áreas e não vê a área (ADR 0015, item 2); os registros dela vêm do app móvel.
  - A Governanta gere os achados (o servidor e o ADR 0015 dão a ela `housekeeping.lostfound.manage`; o texto antigo desta seção dizia o contrário e foi corrigido).
  - Nenhuma escrita tem `Idempotency-Key` (o contrato não a declara): o resultado desconhecido fecha o formulário ou a ação, relê e avisa, sem reenviar.
  - "Cobrar" só aparece num dano `REVIEWED` com reserva vinculada; a confirmação exige o código e o valor, mostra a conta com o titular ("· Empresa pagadora definida" quando faturada a empresa, sem o nome) e diz "O lançamento vai à conta escolhida.".
  - O seed é idempotente pela descrição dos registros de demonstração (o contrato não tem chave natural).
- **Notas para a próxima etapa:**
  - A verificação ao vivo é `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_HOUSEKEEPING=1 timeout 1200 ./gradlew :app:test --tests '*LiveOccurrencesCheck' --rerun)`. Exige o seed do dia e deixa no ambiente os registros que cria e um lançamento de cobrança a cada execução.
  - Menores adiados: as recusas definitivas da cobrança (`FOLIO_CLOSED`, `ROUTING_TARGET_CLOSED`, `…_FOLIO_INVALID`) deixam o painel com a mesma lista de contas; uma resposta tardia da lista pode reverter uma linha escrita (o detalhe fica certo); um dano cobrado em outra sessão mostra "Conta da reserva" sem o rótulo da M4; a revisão pré-preenche o valor final com o custo estimado; o formulário de registro sem as leituras de UH e área fica vazio sem aviso; a carga de locais e os limites de texto se repetem entre achados e danos; o aviso de registro não confirmado dos achados não é limpo por um registro seguinte; o seed escolhe a UH do dano pela hospedagem do catálogo, sem conferir no servidor, e uma falha ao ler os danos depois de criar o achado perde a linha do relatório.

---

## E12 — Ordens de serviço da manutenção — #concluida

**Objetivo:** a área Manutenção mostra as ordens de serviço (OS), com filtros por situação, UH, área, prioridade e responsável. A Recepção, a Governanta e o Gerente abrem uma OS numa UH ou numa área, com categoria, prioridade, descrição e prazo. Quem gere as OS (a Manutenção e o Gerente):

- edita a OS e atribui um responsável ou um terceiro, com os custos;
- inicia, pausa com motivo, retoma, conclui com notas e custos ou cancela com motivo;
- registra observações e anexa fotos e PDFs;
- bloqueia a UH em OOO, com aprovação de superior, ou em OOS.

Concluir a OS libera o bloqueio, e a UH volta Suja no mapa.

**Por que agora:** é a outra metade da operação, e a OS com OOO liga a manutenção ao mapa (E01, E02) e à disponibilidade (M3). Chegou com a rodada 5 do M0.

**Dependências:** nenhuma dentro deste roadmap. Exige o servidor fixado em `c942a356df5f` ou depois (M0 E05). O bloqueio aparece no mapa pelo tópico `rooms`, sem depender da E02.

**Escopo:**

- **OS:** `GET`/`POST /api/v1/work-orders`, `GET`/`PUT /api/v1/work-orders/{id}` (`If-Match`) e `POST …/{id}/notes`.
- **Ações:** `POST …/{id}/start`, `/hold`, `/resume`, `/complete` e `/cancel`, com `If-Match`. O `cancel` de uma OS com bloqueio vigente passa pelo diálogo de aprovação do M1.
- **Anexos:** envio por `POST /api/v1/files`, com as finalidades `maintenance.work-order-photo` e `maintenance.work-order-document`; `POST …/{id}/attachments` e `…/attachments/{fileId}/detach`; o download pela URL do `files`, como nos anexos do hóspede (M5).
- **Bloqueio da UH:** `POST …/{id}/room-block` (`If-Match`), com o `X-Approval-Token` do diálogo de aprovação no OOO.
- **Menu e ações:** a área aparece com `maintenance.workorders.read`. Abrir exige `request`, e gerir exige `manage`, sempre pelas permissões efetivas (ADR 0013).

**Fora de escopo:**

- o app offline da manutenção e a OS aberta por checklist, que o servidor cria sozinho (aparece na lista com origem `CHECKLIST`);
- o relatório de manutenção (E13);
- fornecedores e estoque de peças (M9 do servidor).

**Critérios de aceite:**

- [ ] Como Recepcionista, abrir uma OS numa UH do seed a mostra `OPEN` na lista, com o número `OS-AAAA-NNNNNN`, sem as ações de gestão.
- [ ] Como Manutenção (ou Gerente), iniciar, pausar com motivo, retomar e concluir com os custos leva a OS a `DONE`, sem ações. Uma ação com a versão velha trata o `412`, relendo a OS. A transição recusada (`WORK_ORDER_TRANSITION_NOT_ALLOWED`) aparece em pt-BR.
- [ ] Bloquear a UH em OOO como Manutenção abre o diálogo de aprovação. Aprovado pelo Gerente, a UH fica em OOO no mapa de outra sessão em até 2 s. Concluir a OS a libera, e a UH volta Suja.
- [ ] Trocar o local de uma OS com bloqueio vigente mostra em pt-BR a recusa `WORK_ORDER_LOCATION_LOCKED`, e bloquear uma OS de área mostra `WORK_ORDER_NOT_ROOM`.
- [ ] Anexar uma foto e um PDF os mostra na OS. Vincular um arquivo já vinculado a outra OS mostra `FILE_ALREADY_ATTACHED` em pt-BR.
- [ ] Um teste da fachada prova que o `PUT` reenvia o valor lido do responsável, do terceiro e do prazo quando a tela não os muda, e manda `null` quando a tela os retira ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md)).
- [ ] Os campos de texto livre (descrição, motivo, notas e observações) avisam que não devem levar dado de hóspede.

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front` com duas sessões.

**Revisão humana:** não

**Notas para o plano:**

- Decisões do servidor (M6 E07 dele; captura `ZenyHotelManager - atualização m6-operacao-fechamento E07`):
  - o `POST` ignora responsável, terceiro e custos. Eles entram pelo `PUT`, que exige os três custos (de 0,00 a 99999,99, texto decimal);
  - `DONE` e `CANCELLED` são finais, e editar ou agir neles dá `409 WORK_ORDER_TRANSITION_NOT_ALLOWED`;
  - com `manage` em `OWN`, a OS alheia dá `403`, não `404`;
  - os anexos não mudam a versão nem o `ETag` da OS;
  - concluir libera o OOO sem aprovação (U3 do servidor), e cancelar com bloqueio vigente pede a do `rooms`;
  - a ordem das recusas do `room-block` está na captura: `400` do corpo, `403` sem `manage`, `404`, `412`, OS final, de área ou já bloqueada, `403 APPROVAL_REQUIRED` e as regras do `rooms`.
- A aprovação do OOO fica presa à OS e à UH (`resourceRef` com as duas). Reaproveite o diálogo do M1, que já repete a ação com o `X-Approval-Token`.
- O texto livre da OS não vai à trilha do servidor, mas a manutenção o lê. O contrato pede que a descrição não leve dado de hóspede.
- O modelo de papel Manutenção existe no servidor. O seed ganha um usuário com ele, se a H6 se confirmar.
- Partes independentes, para as ondas do plano: a lista com a abertura, as ações, os anexos e o bloqueio da UH usam operações distintas. O bloqueio depende da OS aberta, e os anexos dependem do envio de arquivo do M5.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- Um OOO aberto por engano na demo. O bloqueio pede confirmação com a UH e o período, e o roteiro usa uma UH livre do seed.

**Evidências e handoff:**

- Estado: `#concluida` em 2026-11-29 (lote do M6, orquestrador, não interativo). Fecha a segunda leva do recorte de inauguração e o conjunto da tag `inauguracao-2026-12-03`.
- **Plano:** `docs/superpowers/plans/2026-11-29-m6-governanca-operacao-e12.md`, 3 fatias em série. **Revisão de arquitetura feita por dúvida** (a etapa aplica os ADRs 0014 e 0016 num `PUT` novo; a dispensa da E14 caiu no ADR 0016): `revisor-arquitetura` (opus) bloqueou com 1 Crítico (os custos contradiziam o `MoneyInput` da E11) e 9 Importantes; tudo corrigido no plano sem re-revisão.
- **Commits** (`86df530..b6d8a0d`):
  - Task 1 (`WorkOrdersFacade` no `core`), `d4b873c..c632269`: `c632269`;
  - Task 2 (área "Manutenção": lista, filtros, abertura, detalhe, ações, observações), `c632269..bbd1a1d`: `89d703b`; o testador adaptou o próprio `AreasAtaqueTest` à área nova em `bbd1a1d` (`C-M6`);
  - Task 3 (edição, anexos, bloqueio da UH, `LiveWorkOrdersCheck`), `bbd1a1d..b7ae8ce`: `4749ac0` e `b7ae8ce`;
  - lint que o gate pegou: `7357d1d`;
  - testador de etapa (opus): `ecd1963` (14 testes, 1 vermelho real: arquivo escolhido durante releitura sumia sem aviso);
  - rodada de correção: `db89198` e `e154c58`; correção mínima depois da re-revisão: `edb711b`.
- **Revisão final** (`revisor-seguranca`, opus) sobre `86df530..7357d1d`: bloqueada por 1 Crítico (gate vermelho por 1 lint em teste), 1 Importante (I1, abaixo) e 7 Menores. Rodada única em `db89198..e154c58` (o Crítico, o vermelho do testador corrigido no código, I1 parcial, M1–M5). A re-revisão escopada (`7357d1d..104cad2`) achou 1 Crítico novo, criado pela própria rodada: a sugestão da revisora de baixar o PDF só por `downloadSigned` quebrava todo PDF de OS (o servidor devolve URL direta para `maintenance.work-order-document`). Ruling: correção mínima que volta ao comportamento já aprovado (`edb711b`), com o ao vivo abrindo o PDF. Segunda re-revisão (`104cad2..b6d8a0d`): **aprovada**, 0 Críticos e 0 Importantes; os testes do testador julgados legítimos e fortes.
- **Critérios verificados:**
  - 1 (Recepcionista abre OS `OPEN`, `OS-AAAA-NNNNNN`, sem gestão), 2 (iniciar, pausar, retomar, concluir com custos → `DONE`; `412` relê; `WORK_ORDER_TRANSITION_NOT_ALLOWED` em pt-BR), 4 (`WORK_ORDER_LOCATION_LOCKED`, `WORK_ORDER_NOT_ROOM`) e 5 (foto e PDF anexados e abertos; `FILE_ALREADY_ATTACHED`): `LiveWorkOrdersCheck` contra o `zeny-front`, 1/0 em `edb711b` (OS-2026-000018 e OS-2026-000019; PDF de 594 bytes), mais `WorkOrdersStateTest`, `WorkOrderDetailStateTest`, `WorkOrderAttachmentsStateTest` e `MaintenanceScreenTest`.
  - 3 (OOO): o mapa da sessão da Governanta mostrou a UH em OOO em 46 ms, e concluir liberou a UH, que voltou Suja (ao vivo, como administrador). **O diálogo de aprovação como Manutenção está provado só por teste** (`WorkOrderBlockStateTest`, `WorkOrdersFacadeTest.blockRoomRepeatsWithApprovalToken`): o seed não tem usuário Manutenção (H6), e o Gerente não precisa de aprovação no OOO.
  - 6 (ADR 0016): `WorkOrdersFacadeTest.updateResendsReadAssigneeThirdPartyAndDueWhenUnchanged`, `updateSendsNullWhenCleared` e `updateResendsReadNullsAsNullNotAbsent`.
  - 7 (aviso de dado de hóspede): `MaintenanceScreenTest.freeTextFieldsWarnAboutGuestData`.
  - **Gate do projeto** em `b6d8a0d`: `./gradlew build --continue` BUILD SUCCESSFUL e `bash tests/run.sh` "84 arquivos, 0 falhas, 1 com casos pulados". Antes, vermelho de lint em `b7ae8ce` (`:app:detektMain`) e em `7357d1d` (`:core:detektTest`, escondido pelo fail-fast da primeira rodada).
  - **Integridade** (`check_test_integrity.py --base 86df530`): 3 `ASSERCAO_REMOVIDA` (a vizinhança antiga de `END_OF_DAY` e `REPORTS` no menu), justificados; `--base 104cad2`: 2 `ASSERCAO_REMOVIDA` do teste do PDF que nunca rodava, invertido, justificados.
  - **Scanner** (`osv-scanner scan -r --no-ignore .`): 6 `gradle.lockfile`, "No issues found"; nenhuma dependência mudou.
- **Dívida** (Importantes e Menores abertos):
  - **I1 — o papel Manutenção não vê a UH:** sem `rooms.status.read`, `rooms.registry.read` e `staff.employees.read` no modelo do servidor, a lista e o detalhe mostram "UH —", e a abertura fica sem local (`app/.../maintenance/WorkOrdersState.kt`, `WorkOrderLabels.kt`, `WorkOrderOpenDialog.kt`). A confirmação do bloqueio já não mostra "UH —" como confirmada. Pedido PF-10 aberto; decisão de arquitetura em "Decisões para o usuário".
  - M7 — a verificação ao vivo não faz um `PUT` aceito (o critério 6 está provado pelo teste da fachada).
  - m-N2 — `MaintenanceAtaqueTest.typedFreeTextNeverAppearsInAnyToStringOfTheArea` pula em silêncio se `list.form` for nulo (falta `assertNotNull`; teste do testador).
  - O ao vivo supõe que o segundo anexo é o PDF (`LiveWorkOrdersCheck.kt:364`); `SESSION` e `ROOM` com o mesmo valor em `WorkOrdersFacadeTest`; `NO_ROOM_NUMBER` também quando a UH não está no mapa lido.
- **Decisões para o usuário** (tomadas pela opção recomendada, revisáveis):
  - **H6 sem usuário Manutenção no seed:** o seed exigiria um segredo novo que o ambiente não tem, e a falta quebraria o seed; o roteiro faz a gestão como Gerente. Custo: a visão do papel Manutenção real só aparece na inauguração.
  - **Origem padrão da OS pelas permissões** (`manage` → Manutenção; `housekeeping.assignments.manage` → Governança; senão Recepção), editável na abertura; `CHECKLIST` nunca é oferecida.
  - **Prazo sem o fuso do hotel:** campo desabilitado com "Fuso do hotel indisponível." e o prazo lido em UTC com o rótulo "UTC", nunca o fuso da JVM.
  - **A lista de OS só atualiza por "Atualizar"**, sem tempo real próprio (o contrato não tem tópico de OS); o bloqueio aparece no mapa pelo tópico `rooms`.
  - **A verificação ao vivo escreve no `zeny-front`:** cria OS (que ficam concluídas ou canceladas, com os anexos) e abre e libera um OOO numa UH vaga, que volta Suja.
  - **Entrevista (arquitetura; respondida pelo usuário em 2026-12-03 pela opção 1, a recomendada) — como o técnico de manutenção vê o número da UH?** Sem código novo: o hotel concede as permissões ao perfil da manutenção, e o front espera o PF-10.
    1. **(Recomendado)** Por enquanto, o hotel acrescenta `rooms.status.read` e `rooms.registry.read` (e, se quiser os nomes, `staff.employees.read`) ao perfil da manutenção em Gestão → Usuários e roles, e o front espera o PF-10 do servidor. Sem código novo antes de 03/12 e sem contrariar o design (o desktop não usa o `sync`).
    2. O front lê os números pela fonte `rooms` do `sync` offline (`rooms.offline.read`, que o modelo Manutenção tem). Resolve sem o servidor, mas contraria o design ("o fluxo offline é do mobile") e pede um ADR.
    3. Deixar como está até o PF-10, só com o aviso no roteiro.
- **Notas para a próxima etapa:**
  - A `WorkOrdersFacade` (`core/.../facade/WorkOrdersFacade.kt`) cobre toda a tag `maintenance`; as escritas devolvem `WorkOrderVersion` com o `ETag` novo, e notas e anexos mantêm o `ETag`. O download de anexo de OS usa o `downloadSignedOrDirect` nas duas finalidades (o servidor devolve URL direta para as não sensíveis).
  - O pacote `app/.../maintenance/` traz a fonte, os estados e as telas; o `WorkOrderDetailState.send` devolve se a escrita começou.
  - A verificação ao vivo: `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_WORK_ORDERS=1 timeout 1200 ./gradlew :app:test --tests '*LiveWorkOrdersCheck' --rerun --max-workers=2)`.
  - A validação no Windows desta etapa entra na lista "Validações acumuladas no Windows" do README (entrada 11) e vai ao gate E07.

---

## E13 — Relatórios operacionais e arquivo do fechamento — #concluida

**Objetivo:** o Gerente vê, numa área Relatórios:

- o painel do dia, com as UHs e as chegadas, saídas e hospedados dos próximos dias;
- o relatório de governança e o de manutenção de um período;
- o arquivo do fechamento: os PDFs do dia que o servidor gravou, por data, abertos no visualizador do app.

Cada relatório, e as pendências do fechamento (E08), podem ser salvos em CSV ou XLSX por "Salvar como…".

**Por que agora:** é a visão gerencial da operação e o registro do dia fechado. Chegou com a rodada 5 do M0.

**Dependências:** nenhuma dentro deste roadmap. Exige o servidor fixado em `c942a356df5f` ou depois (M0 E05).

**Escopo:**

- **Relatórios:** `GET /api/v1/reports/day-panel` (`days`), `/housekeeping` e `/maintenance` (período), em JSON.
- **Exportação:** as operações `…/csv` e `…/xlsx` desses três e de `/reports/end-of-day-pending`, gravadas só por "Salvar como…" ([ADR 0009](../adr/0009-documentos-pdf-e-impressao.md), item 2).
- **Arquivo:** `GET /api/v1/reports/archive?date=` e o PDF pelo `GET /api/v1/files/{id}/download-url`, no visualizador em memória do ADR 0009.
- **Menu:** cada relatório aparece com a sua permissão (`reporting.dashboard.read`, `.housekeeping.read`, `.maintenance.read`, `.pending.read` e `.archive.read`), pelas permissões efetivas (ADR 0013).

**Fora de escopo:**

- os relatórios de checklist (E04);
- os indicadores do snapshot diário (M10 do servidor);
- imprimir os relatórios pela fila do servidor (M7 E12).

**Critérios de aceite:**

- [x] Os três relatórios carregam contra o seed, com os números iguais aos da API, e um período sem dados mostra o estado vazio em pt-BR. Um período inválido mostra `REPORT_PERIOD_INVALID` em pt-BR. *(`LiveReportsCheck` contra o `zeny-front` semeado: o painel de 2026-11-29 e a governança e a manutenção de 2026-11-01 a 2026-11-29 pelo estado do app iguais à `ReportsFacade` direta; estado vazio em `periodScreensShowTheEmptyState` e `emptyPeriodShowsEmptyState`; `periodInvalidShowsCatalogMessage` mostra "O período do relatório está inválido.".)*
- [x] "Salvar como…" grava o CSV e o XLSX com os bytes que o servidor mandou. Nada vai para o disco sem a ação, e não há arquivo temporário (teste). *(`FileExportTest.savedFileHasTheServerBytes` (BOM e os 256 valores de byte), `cancelWritesNothing`, `noOtherFileInTheFolder`, `FileExportAtaqueTest`; `dayPanelExportSavesOnlyOnAction`, `periodExportSavesOnlyOnAction` e a exportação das pendências da E08 em `EndOfDayPendingExportTest`.)*
- [x] Depois de um fechamento manual, o arquivo da data mostra o `DAY_REPORT`, e abrir mostra o PDF no visualizador. Uma data sem fechamento mostra o estado vazio. *(`LiveReportsCheck.closingTheDayArchivesTheDayReport` em `bb8eceb`: fechamento manual de 2026-11-29 `COMPLETED`, o arquivo lista "Relatório do dia" e "Abrir" carrega o PDF (`%PDF-`) no visualizador pela porta real; a data sem fechamento listou vazio; `archiveEmptyDate`.)*
- [x] Sem a permissão de um relatório, ele não aparece no menu, e o `403` forçado é tratado. A Camareira do seed não vê a área. *(`reportsAreaNeedsAReportingPermission`, `sectionsFollowPermissions`, `periodSectionsFollowPermissions`, `pendingReadAloneOpensEndOfDayButNotReports`, o `403` em cada seção no `ReportsAtaqueTest` e em cada operação no `ReportsFacadeAtaqueTest`; a Camareira não tem `reporting.*` no modelo do servidor.)*
- [x] O token de acesso só vai à origem do servidor configurado: uma URL de download de outra origem não recebe o `Authorization` (teste do `core`). *(`ReportsFacadeTest.archivedPdfNeverCallsAnotherOrigin` e o `ReportsFacadeAtaqueTest`: outra origem, relativa, userinfo, `ftp:`, `file:`, `//host`, sufixo de host e `token` duplicado só pedem ao servidor configurado.)*

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`, com um fechamento manual num ambiente recriado só para o arquivo (regra 5 do README).

**Revisão humana:** não

**Notas para o plano:**

- O tipo que o ogen gera para as respostas em CSV e XLSX está no handoff da M0 E05 (H5).
- O CSV vem em UTF-8 com BOM, e o XLSX vem com `Cache-Control: no-store`. Os relatórios não trazem nome de hóspede, mas o arquivo salvo sai do controle do app. O "Salvar como…" avisa onde o arquivo fica.
- O PDF do dia é um anexo sensível (`reporting.day-report`). O download deixa trilha no servidor. O roteiro do M6 do servidor (seção 11) confere que a URL de download é do próprio servidor, relativa ou na mesma origem. O `core` segue a mesma regra.
- Datas fechadas antes do pin `c942a356df5f` ficam sem arquivo, sem recomposição.
- Partes independentes, para as ondas do plano: o painel, os dois relatórios e o arquivo usam operações distintas. A exportação é um componente comum, que vem antes.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O SDK não dá acesso aos bytes das respostas em CSV e XLSX (H5). A M0 E05 descobre isso antes, e a exportação para nesse trecho, como decisão de arquitetura (ADR 0007).

**Evidências e handoff:**

- **Plano:** `docs/superpowers/plans/2026-11-28-m6-governanca-operacao-e13.md`, 3 fatias em série. Revisão de arquitetura **dispensada**: sem ADR novo ou contrariado (a H5 se resolve pelo caminho dos PDFs, `prepare*` + `executeBytes`, sem código à mão no `sdk`), sem contrato quebrado, sem fronteira nova, sem peça de runtime; a `revisor-seguranca` confirmou a dispensa contra o diff.
- **Commits** (`a792264..bb8eceb`):
  - Task 1 (`ReportsFacade`, `StaffFacade.employees`, `FileExport` no `design`, exportação das pendências da E08), `8e839de..fa76338`: `36436e4`, `b5c7b42`, `fa76338`;
  - Task 2 (área "Relatórios", painel do dia, arquivo do fechamento, `LiveReportsCheck`), `c731ab2..b1e0e92`: `e18be62`, `afe29db`; o testador adaptou o próprio `AreasAtaqueTest` à área nova em `b1e0e92`;
  - Task 3 (governança e manutenção do período), `b1e0e92..ebe1f9d`: `1407700`, mais `ffcbfa8` e `ebe1f9d` (lint de tipos e de testes que o gate pegou);
  - testador de etapa (opus): `fc3f501`, `1de41da`, `b126b91` (40 testes novos, 3 vermelhos reais: decimais fora do padrão do contrato);
  - rodada de correção: `bb8eceb`.
- **Revisão final** (`revisor-seguranca`, opus) sobre `a792264..ebe1f9d`: bloqueada por 1 Crítico (a verificação ao vivo do critério 3 falhou por defeito do próprio teste, sem evidência de abrir o PDF real), 1 Importante (o visualizador da produção não era o coberto pelos testes) e 9 Menores. Rodada única em `bb8eceb` com tudo, inclusive os 3 vermelhos do testador (corrigidos no código). Re-revisão escopada de `ebe1f9d..bb8eceb`: **aprovada com ressalvas**, 0 Críticos e 0 Importantes; os testes do testador julgados legítimos e fortes.
- **Critérios verificados:** os cinco, com a evidência ao lado de cada um.
  - **Gate do projeto** em `bb8eceb`: `./gradlew build` BUILD SUCCESSFUL e `bash tests/run.sh` com "84 arquivos, 0 falhas, 1 com casos pulados". As duas saídas vermelhas do fim da construção (`:app:detektMain` em `1407700` e `:app:detektTest` em `ffcbfa8`) eram de lint, corrigidas antes da revisão.
  - **Integridade dos testes** (`check_test_integrity.py --base a792264`): 2 `ASSERCAO_REMOVIDA` (a ordem antiga do menu em `AreasAtaqueTest` e `AreasTest`), justificados pela revisora: trocados pela ordem com "Relatórios".
  - **Scanner** (`osv-scanner scan -r --no-ignore .`, em `1407700`; nenhuma dependência mudou na etapa): 6 `gradle.lockfile`, "No issues found".
  - **Verificação ao vivo:** `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_REPORTS=1 timeout 1200 ./gradlew :app:test --tests '*LiveReportsCheck' --rerun --max-workers=2)`, e o mesmo com `ZENY_LIVE_REPORTS_CLOSE=1` para o teste que **fecha a data do ambiente**. Os dois verdes em `bb8eceb`. Depois deles, o `zeny-front` foi recriado e semeado (seed 7,6 s) e voltou para 2026-11-28 sem execuções.
- **Decisões para o usuário** (tomadas pela opção recomendada, revisáveis):
  - **O nome sugerido do "Salvar como…" é composto pelo app** (`painel-do-dia-<data>`, `governanca-<de>-a-<até>`, `manutencao-<de>-a-<até>`, `pendencias-do-fechamento`, `relatorio-do-dia-<data>.pdf`), sem o `Content-Disposition` do servidor. Isso tira um parsing de entrada externa. Custo: o nome não segue o do servidor.
  - **A verificação ao vivo entra como administrador, não como Gerente**, porque os segredos ao vivo não têm credencial de Gerente. A visão do Gerente real fica para o roteiro no Windows.
  - **O fechamento manual no `zeny-front`** foi feito pela própria verificação ao vivo, que fecha o dia, seguida de recriação e seed, como na E08.
- **Notas para a próxima etapa:**
  - A H5 está resolvida: as respostas CSV e XLSX saem pelas variantes `prepare*` do `ReportingApi` e pelo `ApiExecutor.executeBytes`, e o tipo de conteúdo é conferido pelo `mediaTypeMatches`.
  - O `FileExport` (`design/.../export/`) é o "Salvar como…" de bytes. A mensagem de salvo está em `ExportSaveResult.Saved.message`, e a fábrica no `app`, em `app/.../export/FileExports.kt`. Quem chama compõe um nome seguro.
  - A validação no Windows desta etapa entra na lista "Validações acumuladas no Windows" do README (entrada 9) e vai ao gate E07.
  - **Menores adiados** (re-revisão):
    - `ArchiveLine.canOpen` tem padrão `true`;
    - `ArchiveState.open` não confere `canOpen` (a regra só existe na tela);
    - não há teste de UI do "Abrir" oculto no tipo desconhecido nem da ligação por `LaunchedEffect` das datas padrão;
    - as pastas temporárias dos ataques novos não são apagadas.
  - Nos commits das souls, o `Soul:` saiu duas vezes num parágrafo separado do `Co-Authored-By`, e o git não o lê como trailer. Foi corrigido na hora; vale lembrar no despacho.

---

## E14 — Hora prevista de chegada — #concluida

**Objetivo:** a recepção informa a hora prevista de chegada ao criar ou alterar uma reserva, pode retirá-la e a vê no detalhe da reserva e no histórico. A hora é a local do hotel.

**Por que agora:** o servidor a guarda desde a M6 E22 dele, e a sugestão do plano de governança (E09) a usa. A M0 E05 já garante que a alteração não a apaga ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md)), e esta etapa a põe na tela.

**Dependências:** nenhuma dentro deste roadmap. Exige o servidor fixado em `c942a356df5f` ou depois (M0 E05).

**Escopo:**

- **Nova reserva** (M3 E03): o campo opcional `expectedArrivalTime` em cada reserva de `POST /api/v1/bookings`.
- **Alteração** (M3 E03): o campo editável no `PUT /api/v1/reservations/{id}`, com "retirar" mandando `null`.
- **Leitura:** o detalhe da reserva e o histórico (`before` e `after`) mostram a hora em `HH:mm`.

**Fora de escopo:**

- o walk-in, o pick-up e a rooming list, que o servidor não aceita com a hora (D5 da E22 dele);
- reordenar listas pela hora no app. A ordem é a que o servidor devolve.

**Critérios de aceite:**

- [x] Criar uma reserva com a hora 14:30 a mostra no detalhe. Alterar outra coisa mantém a hora, e "retirar" a apaga (teste da fachada e inspeção). *(`BookingsFacadeTest.createBookingSendsExpectedArrivalTimeOrOmitsIt` ("14:30" vai; sem hora o campo fica ausente, ADR 0016 item 4); `ReservationChangeArrivalTimeEditTest` (a hora lida `"14:30:00"` vai igual ao mudar outra coisa, `14:30` digitado de volta dá "Nada mudou.", `16:00` vai, "Retirar" manda `null`, leitura fora do formato intocada vai como lida); `ReservationDetailArrivalTimeTest`; ao vivo contra o `zeny-front`, `LiveExpectedArrivalCheck` com `ZENY_LIVE_BOOKING=1`: `tests="2" skipped="0" failures="0"`, "reserva R-2026-000022: hora 14:30 criada, lida, mantida e retirada".)*
- [x] Uma hora fora do formato é recusada no campo antes do envio, e o `400 VALIDATION_FAILED` do servidor aparece no campo, se chegar. *(`ArrivalTimeTextTest` (`24:00`, `12:60`, `1430`, `14h30`, `ab:cd` recusadas; ` 9:05 ` vira `09:05`); `NewReservationStateTest` e `ReservationChangeArrivalTimeEditTest` (inválida não chama a fachada; o `400` com `reservations[0].expectedArrivalTime` ou `expectedArrivalTime` vai ao campo); `NewReservationDialogTest.arrivalTimeServerErrorShowsUnderTheField` e `ReservationChangeDialogTest.arrivalTimeServerErrorShowsUnderTheField` (a mensagem aparece sob o campo).)*
- [x] O histórico mostra a mudança da hora com o rótulo "Hora prevista de chegada", sem o nome cru do campo. *(`ReservationDetailArrivalTimeTest`: "Hora prevista de chegada: 14:30 → 16:00", "— → 14:30" e "14:30 → —", sem `expectedArrivalTime` no texto; ao vivo, o histórico mostrou "Hora prevista de chegada: 14:30 → —".)*

**Validação obrigatória:**

- Comandos oficiais de build, teste e lint → verdes.
- Inspeção manual contra `zeny-front`.

**Revisão humana:** não

**Notas para o plano:**

- O servidor responde `"HH:mm:ss"` e aceita `HH:mm` ou `HH:mm:ss`. Mostre `HH:mm`, sem conversão de fuso: é hora local do hotel.
- Confira se o painel do dia (M2 E01) usa uma operação que traz a hora. As listas da recepção não mudaram nesta rodada, então a hora só aparece onde a tela lê a reserva.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:** nenhum relevante.

**Evidências e handoff:**

- Plano: `docs/superpowers/plans/2026-11-29-m6-governanca-operacao-e14.md`, em 2 fatias, com `Riscos: nenhum` (sem testador de etapa). Revisão de arquitetura: o orquestrador a dispensou, e a revisão final invalidou a dispensa (um critério da Task 1 contrariava o ADR 0016, item 4). O plano foi corrigido e revisado pelo `revisor-arquitetura` (opus, uma rodada): **aprovado com notas**.
- Commits (`42e9f31..`, sexto lote do M6):
  - `e89d0e0` e `45c3a31`: início e plano (orquestrador);
  - **Task 1**, `1bde6c7`: a hora na nova reserva, com o `ArrivalTimeText` (desenvolvedor, sonnet);
  - **Task 2**, `3c51a2d`: a hora na alteração, no detalhe e no histórico, e a `LiveExpectedArrivalCheck` ampliada (desenvolvedor, sonnet);
  - `e295928`: o `detektTest` do `core`, depois do primeiro gate vermelho;
  - `27e9f26`: correção do plano (orquestrador); `48bdb8f`: rodada de correção da revisão final; `bcf85dd`: aviso da hospedada citado nos roteiros M3 a M5 (orquestrador).
- Revisão final (`revisor-seguranca`, opus): **com correções**: 1 Crítico, 2 Importantes e 7 Menores. Uma rodada de correção e a re-revisão escopada (opus) deram **todos os achados tratados, sem quebra nova**:
  - **C1:** na criação, a hora ausente ia como `null` explícito, contra o ADR 0016, item 4, e o ADR 0014, item 2. Agora o campo fica ausente (`Option.Undefined`), e as escritas sem hora ficam iguais às de antes;
  - **I1:** a evidência ao vivo passou a ser o XML da execução (`skipped="0"`);
  - **I2:** testes de UI do campo nos dois diálogos;
  - **M1 a M4:** o aviso da hospedada cita a hora; a leitura fora do formato não trava a alteração; `confirm()` limpa o erro anterior; a hora não muda com a intenção travada;
  - **M5, em parte:** o `ArrivalTimeText` foi para o pacote `reception`, sem o ciclo de pacotes.
- Verificação mecânica: os 2 `SEM_SOUL` (commits de documento do orquestrador, com o trailer num parágrafo separado) e as asserções trocadas na `LiveExpectedArrivalCheck`, no `BookingsFacadeTest` e no aviso da hospedada foram justificados pela revisora. Scanner (`osv-scanner scan source -r --no-ignore .`): 6 lockfiles, "No issues found". Pré-voo: aditivo (código 11), pin mantido em `c942a356df5f`.
- Critérios verificados: os três, com a evidência em cada um acima.
- Decisões para o usuário (já tomadas, revisáveis):
  - **A hora fica editável com o hóspede em casa.** O servidor aceita, e o aviso do diálogo passou a dizer "Hóspede em casa: só a saída, o segmento, os pedidos e a hora prevista de chegada podem mudar.". Os roteiros M3 a M5 citam o texto novo. Recomendado: manter, porque a governança usa a hora no plano do dia. A alternativa é travar o campo com o hóspede em casa.
  - **Sem hora, a criação omite o campo** (ADR 0016, item 4). Não há o que decidir; só fica registrado que a ruling inicial (`null` explícito) foi revogada.
- Dívida:
  - `ArrivalTimeText.parse` repete a convenção de `design/input/DateInput.kt` (`InputResult<T>`), e `app/management/FieldInput.kt` (`typedTime`) tem outra regra de `HH:mm`, que recusa `9:05`. Proposta para uma etapa futura: um `TimeInput` e um `TimeField` em `design/input`, usados pelos dois.
  - Os campos de hora dos dois diálogos repetem a mesma configuração de `OutlinedTextField` (M6 da revisão).
  - Processo, fora da etapa: o trio de verificação do `CLAUDE.md` (`:<módulo>:detekt`) não cobre o `detektTest`, e o gate pegou isso. Recomendado acrescentar `:<módulo>:detektTest` ao trio.
- Notas para a próxima etapa:
  - A próxima da segunda leva é a **E12** (ordens de serviço da manutenção).
  - A validação no Windows da E14 entrou na lista "Validações acumuladas no Windows" do README (item 10).
  - Cada execução da `LiveExpectedArrivalCheck` cria reservas de ensaio no `zeny-front`.

---

## E07 — Gate do marco M6 — #em-andamento

**Objetivo:** o M6 entregue como build testável. O seed passa a ter modelos de checklist com execuções, uma escala com camareiras e tarefas de governança na data operacional, com um item achado e um dano. Desde a rodada 5 do M0, ele tem também um usuário Manutenção (H6) e uma reserva com hora prevista. O roteiro do M6 fica escrito, e a definição de pronto é verificada num clone limpo e no Windows.

**Por que agora:** fecha o marco e vira a build de demo.

**Dependências:** E02, E04, E05, E06, E08, E10, E11, E12, E13, E14.

**Escopo:**

- seed ampliado (design §7.2);
- `docs/demo/roteiro-m6.md` (a criar), acumulando os anteriores, com o fechamento do dia no fim (ele avança a data);
- pacote atualizado;
- verificação num clone limpo.

**Fora de escopo:** funcionalidade nova.

**Critérios de aceite:**

- [ ] Clone limpo: build, teste e lint verdes.
- [ ] `smokeTest` verde, e o seed termina em menos de 2 minutos.
- [ ] O usuário executou o roteiro no Windows, do jeito que está escrito, e aprovou na parada da etapa.

**Validação obrigatória:**

- Comandos oficiais num clone limpo → verdes.
- `smokeTest` → verde.
- Roteiro executado pelo usuário.

**Revisão humana:** sim. É o gate do marco e a nova build de demo.

**Notas para o plano:**

- O roteiro segue a manhã da governanta: tarefas do dia e plano publicado (E09); execução, inspeção reprovada e refeita (E10); achado e dano cobrado na conta (E11). Os passos são feitos pela Governanta, pelo Gerente e pela Recepção, sem passo da Camareira no desktop (ADR 0015). O fechamento do dia continua por último (regra 5).
- O fechamento também gera as tarefas do dia seguinte (desde a M0 E04): depois dele, a lista da nova data já tem tarefas de permanência.
- **Execução única no Windows (decisão do usuário de 2026-12-03, por entrevista):** este gate executa de uma vez toda a lista pendente de "Validações acumuladas no Windows" do README (entradas 5 a 15, mais a M8 E16), com o pacote dele: o `roteiro-m6.md` e o `roteiro-m8.md` (levas das rodadas 6 e 7). A aprovação libera a atualização do hotel com o M8 (`docs/implantacao/atualizacao-m8.md`).
- **Windows acumulado do M5 (decisão do usuário de 2026-11-26; regra 7 do README, itens 5 a 8 da lista "Validações acumuladas no Windows"):** salvo se o usuário marcar antes, a execução no Windows desta etapa cobre também a M5 E05, a M4 E05, a M0 E04 e a M0 E05. O `roteiro-m6.md` acumula o `roteiro-m5.md`, e a aprovação fecha também as quatro `#concluida`. O pacote roda no servidor em `c942a356df5f` (M0 E05), então as entradas 5 a 7 passam a ser validadas nele.
- **Da rodada 5 do M0:** o roteiro mostra também:
  - as pendências antes de fechar (E08);
  - a OS com OOO: aberta pela Recepção ou pela Governanta, bloqueada pela Manutenção com a aprovação do Gerente e concluída (E12);
  - o painel do dia e um relatório salvo em CSV ou XLSX (E13);
  - a hora prevista numa reserva (E14).

  O arquivo do PDF do dia só existe depois de um fechamento. Ele entra depois do fechamento do roteiro, que continua por último (regra 5), ou numa nova recriação.

**Bloqueios:** Nenhum bloqueio conhecido.

**Riscos e mitigação:**

- O seed passa de 2 minutos com os checklists, a escala e as tarefas. Paralelizar as criações ou reduzir o volume.

**Evidências e handoff:**

- Plano (sessão `/dev:etapa` de 2026-12-03, branch `roadmap/m6-governanca-operacao`):
  1. **Seed (TDD):** `ReservationSpec` ganha `expectedArrivalTime` (opcional); a chegada `A2` do `DemoCatalog` vai com 15:00, e o `SdkBookingGateway` a envia como `HH:mm`. Testes: catálogo (`DemoCatalogTest`) e o pedido montado pelo gateway. O usuário Manutenção fica fora (H6, decisão da E12: exigiria um segredo novo). Os modelos de checklist, a escala, as tarefas e os achados e danos já vêm das E06, E09, E10 e E11.
  2. **`docs/demo/roteiro-m6.md`:** cópia do `roteiro-m5.md` (passos 0 a 47 iguais, salvo o "(este)", a folha, a saída do seed no 5.8 e as remissões ao "No fim") mais os passos do M6, na manhã da governanta: mapa e governança (E01), OOO (E02), escala (E06), tarefas e plano publicado (E09), execução e inspeção reprovada e refeita (E10, na mesma sessão), checklist avulso e relatórios (E03/E04), achado e dano cobrado (E11), notificações (E05), OS com OOO (E12, como Gerente pela H6), hora prevista (E14), painel do dia e relatório em CSV/XLSX (E13) e, por último, pendências e fechamento do dia (E08) com o PDF do dia arquivado (E13). Os textos citados vêm do código (`app/src/main`).
  3. **Travas:** `tests/test_roteiro_m6.sh` (travas genéricas de `tests/lib/roteiro_checks.sh`, passos 0 a 47 iguais ao M5, estrutura e reprovação dos passos do M6, fechamento por último, saída do seed lida do código, aspas e negritos do M6 existindo no código).
  4. **Pacote:** `tools/server-env/package.sh` copia o `roteiro-m6.md`; `LEIA-ME.md`, `README.md` e os testes do pacote acompanham.
  5. **Verificação:** gate (`./gradlew build` + `bash tests/run.sh`), clone limpo (build, teste e lint), `zeny-front` recriado (`down.sh -v`, `up.sh`), seed cronometrado (< 2 min), `smokeTest`, pacote de demonstração regenerado com `save-images.sh`.
  6. **Fechamento (regra 7):** sem o Windows, a etapa fica `#em-andamento`, "Aguardando o Windows", e entra como entrada 17 da lista acumulada do README (a execução única do roteiro-m6 e do roteiro-m8).
  - Riscos: o roteiro longo com textos não executados na tela (mitigado pela trava das aspas e negritos); outro Gradle na máquina (memória curta); recriar o `zeny-front` apaga o que outras sessões deixaram nele (é o ambiente da demo; a E16 do M8 já o recriou hoje).
- **Estado (2026-12-04): `#em-andamento`, "Aguardando o Windows"** (regra 7 do README, entrada 17 da lista acumulada). Integrada na `main`.
- Commits: `8c927acc` (plano), `0ae8facc` (seed: A2 com hora prevista 15:00), `52f1c2e0` (roteiro do M6, pacote, travas `test_roteiro_m6.sh` e `test_package_roteiro_m6.sh`, listas dos roteiros e do `LEIA-ME`), `2f314d79` (correções da revisão) e o commit deste handoff.
- Revisão final (`dev:revisor`): aprovado com notas; 1 Importante (a `Foto do quarto` obrigatória da `Vistoria da UH` faltava no passo 56) e 2 Menores (a contagem `status de UH` do seed repetido; o técnico da Manutenção precisa de aprovação no OOO), todos corrigidos em `2f314d79`, com trava nova que morde. Gate: `./gradlew build` verde e `tests/run.sh` (108 arquivos) verde em `52f1c2e0`; as correções só mudaram o roteiro e a trava dele (reexecutadas verdes). `checa_testes.py`: limpo.
- Critérios: [x] clone limpo (`git clone` da branch em `/tmp`): build, teste e lint verdes, módulo a módulo e no `./gradlew build` final; [x] `zeny-front` recriado (`down.sh -v`, `up.sh`), seed em 23,5 s, `smokeTest` 1/0/0; [ ] execução do roteiro no Windows pelo usuário (pendente).
- Pacote: `build/demo-package/` do checkout principal, `front_commit=2f314d79`, servidor `28e69a9fb17e`, com `roteiro-m6.md`, `roteiro-m8.md` e `images/zeny-server-images.tar` (`save-images.sh`).
- Decisões para o usuário (tomadas pela opção recomendada, revisáveis): o `roteiro-m6.md` usa a preparação do `roteiro-m8.md` (`docker load`) e os passos 6 a 47 do M5, com os menus dos passos 7 e 8 atualizados (o M5 estava velho: a Recepcionista hoje vê 9 áreas, inclusive "Gestão"; o Gerente, 11), conferidos pelas permissões do servidor semeado; sem usuário Manutenção no seed (H6); o seed ganha só a hora prevista da A2.
- Dívida: os passos 6 a 47 vêm do M5 e só foram conferidos estaticamente; outro texto velho do M5 diante do app atual só aparece na execução no Windows. Os textos dos passos do M6 batem com literais do código (trava), mas não foram executados na tela.
- Notas: recrie o ambiente no Windows no dia da execução, depois das 03:00 (regra 5); execute o `roteiro-m6.md` e depois, numa recriação nova, o `roteiro-m8.md`. A aprovação fecha esta etapa e as entradas 5 a 16 da lista.

---

## Histórico de revisões

- 2026-11-10 — roadmap criado (`claude --agent arquiteto`).
- 2026-11-13 — análise da rodada 2 do M0 (`claude --agent arquiteto`, servidor `57eb5fac5b8a`). Entra a E08 (fechamento do dia), que nasce `#bloqueada`: o motor do servidor ainda não tem etapas, porque a M6 E11 dele está pendente. O gate E07 passa a depender dela. Nasce a H3. A E05 ganha a nota dos tipos de notificação novos (`integration-failure` e `end-of-day-pending`). Nenhuma tag existente mudou.
- 2026-11-15 — análise da rodada 3 do M0 (`claude --agent arquiteto`, servidor `5e06f16d51ff`). A E08 sai de `#bloqueada` para `#pendente`, porque a M6 E11 do servidor (as 8 etapas do fechamento e o avanço da data) está no commit que a M0 E03 fixa. A H3 foi confirmada, e o escopo da E08 foi revisto: o contrato do fechamento não mudou. Entraram um critério de no-show e notas com as decisões da E11 do servidor.
- 2026-11-17 — revogação do processo acelerado ([ADR 0012](../adr/0012-revoga-o-processo-acelerado.md), `claude --agent arquiteto`): a seção "Prompt acelerado" foi removida. O protocolo e o prompt de execução não mudaram, porque já remetem ao orquestrador para o ciclo por tarefa. A E01, a E04 e a E05 ganharam, em "Notas para o plano", as partes que não dependem uma da outra, para o plano formar ondas. Objetivo, escopo e critérios de aceite não mudaram, e nenhuma tag mudou.
- 2026-11-20 — análise da rodada 4 do M0 (`claude --agent arquiteto`, servidor `8c563cda0575`). A governança do servidor (M6 E01 a E06 e E19 dele) chegou com 41 operações.
  - Entram três etapas: E09 (tarefas do dia e distribuição), E10 (execução e inspeção; depende da E09 e da E03) e E11 (achados e perdidos e danos). O gate E07 passa a depender da E10 e da E11.
  - O marco tem agora 11 etapas.
  - A configuração da governança foi para a M7 E13.
  - Pelo [ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md), decidido pelo usuário em entrevista, as tarefas no desktop são da Governanta, do Gerente e da Recepção, e a Camareira fica no mobile.
  - Objetivo, "Contexto confirmado", escopo e restrições ganharam a governança, o [ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md) e a entrada estrita. Nasce a H4 (camareiras escaladas no seed).
  - A E01, a E03 e a E05 ganharam notas, e o gate ganhou objetivo e notas.
  - Nenhuma tag existente mudou.
- 2026-11-26 — análise da rodada 5 do M0 (`claude --agent arquiteto`, servidor `c942a356df5f`). O resto do M6 do servidor chegou: ordens de serviço (E07 e E08 dele), relatórios e painel do dia (E09), hora prevista (E22), snapshot e arquivo do fechamento (E23 e E13). Também chegou o Pix na conta da M7 dele, que pesa no fechamento.
  - Entram três etapas, no bloco C: E12 (ordens de serviço da manutenção), E13 (relatórios operacionais, exportação e arquivo do fechamento) e E14 (hora prevista de chegada). O gate E07 passa a depender delas.
  - O marco tem agora 14 etapas, acima da referência de 12. O índice ganhou blocos, e a divisão em dois arquivos fica para o usuário decidir.
  - A E08 ganhou as pendências antes de fechar (`/reports/end-of-day-pending`, com o `receiptRequests` do Pix a alocar), as 11 etapas e os tipos de pendência novos: objetivo, escopo, fora de escopo, dois critérios novos, um revisto, notas e riscos.
  - A E02, a E03, a E05 e a E09 ganharam notas, e o gate ganhou objetivo, dependências e notas.
  - "Contexto confirmado", escopo e restrições ganharam a manutenção, os relatórios, a hora prevista e o [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md), decidido pelo usuário em entrevista. Nasceram a H5 (bytes do CSV e do XLSX no SDK) e a H6 (usuário Manutenção no seed).
  - Nenhuma tag existente mudou. O marco começa pela M6 E01, depois da M0 E05.
- 2026-11-27 — **recorte de inauguração** (um hotel real começa a usar o sistema em 2026-12-03; decisão de prazo do usuário, aplicada pela skill `development-roadmap` no modo atualização). Seção nova "Recorte de inauguração (03/12/2026)": o M6 encerra para a inauguração com E01 a E06, E08, E09 e E11 concluídas; E10, E12, E13, E14 e o gate E07 ficam para depois, sem mudar as tags. A E10 segue `#bloqueada`, com a decisão N7 adiada para depois da inauguração. O próximo passo do M6 é só integrar a branch na `main` (gate do projeto e merge local), sem executar etapa, e a "Escolha" do protocolo não acha etapa elegível enquanto o recorte valer. Protocolo e prompt alinhados ao novo ciclo das souls (sem revisão por fatia, revisão de arquitetura numa rodada só quando a etapa cria ou contraria ADR, muda fronteira de módulo ou traz peça nova de runtime, testador só com `Riscos:`, uma rodada de correção no fim, uma etapa por sessão). Nenhuma tag mudou.
- 2026-11-27 — **prazo da build** (correção do usuário no mesmo dia): a implantação na VPS começa em qui 03/12, com a build entregue até as 12:00. A execução vai até qua 02/12, e a linha de corte passa para a noite de qua 02/12. A manhã de 03/12 fica só para integrar o lote em andamento e gerar a build. A implantação, o smoke test, o cadastro dos dados reais, a validação no Windows e o ensaio geral ficam com o usuário, a partir das 12:00 de 03/12. Tags inalteradas.
- 2026-11-28 — terceiro lote do M6 (`claude --agent orquestrador`, não interativo), sem etapa: pelo recorte de inauguração nenhuma etapa é elegível, e o lote só integrou a branch na `main` (gate do projeto e merge local). Pré-voo sem o oasdiff (Docker indisponível na WSL): o diff do contrato de `c942a356df5f` à `main` do servidor em `8b8917d5089d` (111 commits) foi classificado à mão como aditivo, com caminhos e esquemas novos de `billing` e `payments` (terminais de cartão, resultado do cartão, pedidos de reembolso, webhook do terminal), o campo opcional `card` no pedido de recebimento e a lista `refundRequests` na resposta de `/reports/end-of-day-pending`; o pin não mudou. Tags inalteradas. **O próximo orquestrador segue para a M7 E16.**
- 2026-11-28 — quarto lote do M6 (`claude --agent orquestrador`, não interativo), sem etapa. O terceiro lote registrou a integração, mas o merge não chegou à `main`, que seguia em `e042c89` (M6 E01–E06); este lote integrou a branch (gate do projeto e merge local), levando a E08, a E09, a E11 e o recorte do M7. Pré-voo com o oasdiff: aditivo (código 11), sem breaking change, pin `c942a356df5f` × `main` do servidor `8b8917d5089d`, ambiente do servidor sem mudanças. Pin mantido. Tags inalteradas.
- 2026-11-28 — **extensão do recorte de inauguração** (decisão do usuário; skill `development-roadmap` no modo atualização): segunda leva antes de 03/12, na ordem E13 (relatórios operacionais e arquivo do fechamento), E14 (hora prevista de chegada) e E12 (ordens de serviço da manutenção). O passo "Escolha" deixa de dizer que nenhuma etapa é elegível e segue a ordem da segunda leva. Dependências conferidas, nenhuma ajustada: as três só exigem o pin em `c942a356df5f` (M0 E05) e nenhuma depende de pedido ao servidor aberto. A E10 (bloqueada pela N7) e o gate E07 continuam fora. Linha de corte e build as do recorte do M7. Tags inalteradas.
- 2026-11-28 — a build de 03/12 sai da tag `inauguracao-2026-12-03`, criada por quem fechar a última etapa pendente do recorte do M7 e da segunda leva do M6 (decisão do usuário). Tags inalteradas.
- 2026-11-28 — quinto lote do M6 (`claude --agent orquestrador`, não interativo): a **E13** (relatórios operacionais e arquivo do fechamento), primeira da segunda leva, fechou `#concluida`, com a revisão final aprovada com ressalvas depois de uma rodada de correção. A H5 foi confirmada. A próxima da segunda leva é a E14. Pré-voo aditivo (pin mantido).
- 2026-11-29 — sexto lote do M6 (`claude --agent orquestrador`, não interativo): a **E14** (hora prevista de chegada), segunda da segunda leva, fechou `#concluida`. A revisão final pediu correções (1 Crítico: a criação mandava `null` explícito sem hora, contra o ADR 0016, item 4). Depois de uma rodada de correção, a re-revisão deu todos os achados tratados. A revisão de arquitetura do plano saiu "aprovada com notas", depois que a revisão final invalidou a dispensa. A próxima da segunda leva é a E12. Pré-voo aditivo (pin mantido).
- 2026-11-29 — quinto lote do M6 (`claude --agent orquestrador`, não interativo): a E12 (ordens de serviço da manutenção) fechou `#concluida`, com revisão de arquitetura do plano, testador de etapa, revisão final e duas re-revisões (a última aprovada, 0 Críticos e 0 Importantes) e verificação ao vivo contra o `zeny-front`. Fecha a segunda leva do recorte de inauguração e o conjunto da tag `inauguracao-2026-12-03`, criada no merge na `main`. Pedido novo ao servidor: PF-10 (número da UH e nome da área para o modelo Manutenção), com a entrevista no handoff da E12. O handoff da E13, que estava por engano na seção da E12, voltou à seção da E13. Pré-voo aditivo (código 11), pin `c942a356df5f` × `main` do servidor `28c8209aae8b`; pin mantido.
- 2026-12-01 — sétimo lote do M6 (`claude --agent orquestrador`, não interativo), sem etapa: a segunda leva (E13, E14 e E12) está concluída, e pelo recorte de inauguração a E10 (`#bloqueada` pela N7) e o gate E07 só voltam depois de 03/12. A branch não tinha trabalho fora da `main` e só avançou para ela. Pré-voo com o oasdiff: aditivo (código 11), pin `c942a356df5f` × `main` do servidor `64ed501fa714`; pin mantido. Tags inalteradas. **Depois da inauguração, o próximo orquestrador leva a decisão N7 da E10 ao usuário.**
- 2026-12-03 — decisões do usuário em entrevista, pela opção recomendada: a E10 sai de `#bloqueada` para `#pendente` (N7: o plano fica com o revisor, rodada 3); a entrevista da manutenção da E12 fica com as permissões concedidas pelo hotel ao perfil, até o PF-10; o roadmap continua num arquivo só; a validação no Windows pendente é executada numa execução só no gate E07, com o `roteiro-m8.md` junto. As decisões revisáveis das etapas concluídas foram confirmadas em bloco.
- 2026-12-04 — sessão `/dev:etapa` da E07 (lote automático): seed com a hora prevista da A2, `roteiro-m6.md` (acumula o M5, preparação do M8, passos 48 a 63 do M6 com o fechamento por último) no pacote, travas novas; gate, clone limpo, seed (23,5 s) e `smokeTest` verdes; revisão aprovada com notas, achados corrigidos. Integrada na `main`; fica `#em-andamento`, "Aguardando o Windows" (entrada 17 do README).
