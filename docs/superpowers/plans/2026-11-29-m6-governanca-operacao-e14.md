# M6 E14 — Hora prevista de chegada — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a recepção informa a hora prevista de chegada ao criar e ao alterar uma reserva, pode retirá-la, e a vê no detalhe da reserva e no histórico, em `HH:mm`, hora local do hotel.

**Architecture:** o `core` ganha o campo em `BookingInput` e o manda em `POST /api/v1/bookings`; a alteração já reenvia a hora lida (M0 E05, ADR 0016) e passa a mandar a hora editada. Um helper único do `app` (`ArrivalTimeText`) valida o texto digitado e formata a hora do servidor; o detalhe e o histórico usam o mesmo helper. Sem conversão de fuso.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK ogen gerado (`Option<String?>`), JUnit/kotlin.test, testes de UI `runDesktopComposeUiTest`.

**Spec:** `docs/roadmaps/roadmap-m6-governanca-operacao.md`, seção "E14 — Hora prevista de chegada", e o item "Hora prevista de chegada" de "Contexto confirmado" (linha 106). Cópia da seção no workspace: `etapa.md`.

**Riscos:** nenhum.

## Global Constraints

- Nada de JSON ou `code` cru na tela; o histórico mostra rótulos em pt-BR, nunca o nome do campo (`expectedArrivalTime`).
- Uma `Idempotency-Key` por intenção: a hora faz parte da intenção da nova reserva (mudar a hora é outra intenção).
- `ETag` e `If-Match` com `412` tratado (já existe na alteração; a hora vem da mesma leitura do `ETag`).
- Numa alteração por substituição (`PUT`), todo campo que a tela não edita vai com o valor lido (ADR 0016). "Sem valor" é campo ausente ou `null`, nunca `""`.
- `409 CONCURRENT_UPDATE` mostra a mensagem do catálogo, sem repetição automática.
- O servidor responde `"HH:mm:ss"` e aceita `HH:mm` ou `HH:mm:ss`. Mostre `HH:mm`, sem conversão de fuso: é hora local do hotel.
- Fora de escopo: walk-in, pick-up e rooming list (o servidor não aceita a hora neles); reordenar listas pela hora.
- UI em pt-BR; código e identificadores em inglês. O `toString` dos inputs não precisa mostrar a hora (não é sensível, mas pode).
- Verificação da tarefa: o trio do `CLAUDE.md` (`./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`) para cada módulo tocado e para `app` quando o `core` muda. Não rode a suíte inteira nem `./gradlew build`; nunca `./gradlew --stop`.

## Review Focus

1. Abrir a alteração e confirmar sem tocar na hora: a hora lida (`"14:30:00"`) vai igual, e "Nada mudou." continua valendo (o campo mostra `14:30`, e `14:30` digitado de volta não conta como mudança).
2. Hora digitada com espaços (` 9:05 `), sem zero à esquerda (`9:05`), `24:00`, `12:60`, `1430`, `14h30`: aceitar `9:05` como `09:05`; recusar o resto no campo, sem ir à rede.
3. `400 VALIDATION_FAILED` com o campo `reservations[0].expectedArrivalTime` (nova reserva) ou `expectedArrivalTime` (alteração): a mensagem aparece junto do campo da hora, não na lista solta.
4. Leitura com a hora ausente (`Option.Undefined`), `null` ou fora do formato: o detalhe mostra "Não informada" (ausente/nula) ou o texto recebido sem quebrar (fora do formato).
5. Histórico de uma alteração que só mudou a hora: a linha diz "Hora prevista de chegada: 14:30 → 16:00" (ou "— → 14:30", "14:30 → —" ao informar ou retirar).

## Revisão de arquitetura

**Aprovado com notas** (`revisor-arquitetura`, opus, uma rodada, 2026-11-29).

- **Histórico:** o orquestrador dispensou a revisão (sem ADR novo ou contrariado, sem quebra de contrato, migração, fronteira ou runtime novo). A revisão final do código (`revisor-seguranca`) invalidou a dispensa: o critério da Task 1 mandava `Option.Some(null)` na criação sem hora, contra o ADR 0016, item 4, e o ADR 0014, item 2. O plano foi corrigido (`Option.Undefined`) e só então revisado.
- **Correções feitas no código, na rodada de correção da etapa:** leitura fora de `HH:mm(:ss)` com o campo intocado manda o valor lido, sem `INVALID` (ADR 0016, item 2); `ArrivalTimeText` passa de `reservations` para `reception`, sem a dependência `reception → reservations`; a checagem ao vivo roda com `ZENY_LIVE_BOOKING=1` e guarda o XML como evidência.
- **Notas (dívida):** `ArrivalTimeText.parse` repete a convenção de `design/input/DateInput.kt` (`InputResult<T>`); um `TimeInput`/`TimeField` em `design/input` e a unificação com `app/management/FieldInput.kt` (`typedTime`, que recusa `9:05`) ficam para uma etapa futura.
- **Conferido (nota da etapa):** o painel do dia (M2 E01) não traz a hora; o campo só existe em `ReservationRequest`, `ReservationChangeRequest`, `ReservationResponse` e `ReservationStateResponse`, então a hora aparece no detalhe e no histórico.

---

### Task 1: A hora na nova reserva

**Objetivo:** a nova reserva tem o campo opcional "Hora prevista de chegada", validado antes do envio, que vai em `expectedArrivalTime` da reserva no `POST /api/v1/bookings`; o `400` do servidor sobre ele aparece no campo.

**Critérios de aceite:**
- `BookingInput(expectedArrivalTime = "14:30")` gera o corpo com `expectedArrivalTime = Option.Some("14:30")` na reserva; `null` deixa o campo ausente (`Option.Undefined`), como manda o ADR 0016, item 4 (e o ADR 0014, item 2) na criação — teste em `core/src/test/kotlin/com/zeny/desktop/core/facade/BookingsFacadeTest.kt`.
- `ArrivalTimeText.parse` (testes em `app/src/test/kotlin/com/zeny/desktop/app/reception/ArrivalTimeTextTest.kt`): `""`/`"  "` → `Blank`; `"14:30"` → `Valid("14:30")`; `" 9:05 "` → `Valid("09:05")`; `"14:30:00"` → `Valid("14:30")`; `"24:00"`, `"12:60"`, `"1430"`, `"14h30"`, `"ab:cd"` → `Invalid`. `ArrivalTimeText.display("14:30:00") == "14:30"`, `display("14:30") == "14:30"`, `display(null) == null`, `display("lixo") == "lixo"`.
- No `NewReservationState`: hora inválida deixa `arrivalTimeError == ArrivalTimeText.INVALID` e não chama a fachada; hora válida vai no `BookingInput`; a hora entra em `NewReservationIntentInputs` (mudar a hora gera chave nova) — teste em `NewReservationStateTest` (ou o teste do state holder já existente).
- `400 VALIDATION_FAILED` com `errors[].field` terminado em `expectedArrivalTime` vai para `arrivalTimeError`, e não para `fieldErrors` — mesmo teste.
- Verificação: `./gradlew :core:test --tests '*BookingsFacade*' :core:ktlintCheck :core:detekt :app:test --tests '*ArrivalTimeText*' --tests '*NewReservation*' :app:ktlintCheck :app:detekt` verde.

**Áreas tocadas:** `core/.../facade/BookingsFacade.kt`; `app/.../reception/ArrivalTimeText.kt` (novo; nasceu em `reservations` e passou a `reception` na correção); `app/.../reservations/` (`NewReservationState.kt`, `NewReservationDialog.kt`); testes correspondentes.

**Tamanho:** ~35 min; 4 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `core`: `BookingInput.expectedArrivalTime: String? = null` (último parâmetro, com padrão, para não quebrar os chamadores do `demo-seed` e dos testes); vai sem conversão, e `null` não vai (`Option.Undefined`).
- `app/src/main/kotlin/com/zeny/desktop/app/reception/ArrivalTimeText.kt`:
  - `sealed interface ArrivalTimeParse { data object Blank; data class Valid(val hhmm: String); data object Invalid }`
  - `object ArrivalTimeText { const val LABEL = "Hora prevista de chegada"; const val INVALID = "Informe a hora no formato HH:mm, de 00:00 a 23:59."; const val NOT_INFORMED = "Não informada"; fun parse(typed: String): ArrivalTimeParse; fun display(value: String?): String?; fun isArrivalTimeField(field: String): Boolean }` — `display` devolve `HH:mm` quando o valor casa `HH:mm` ou `HH:mm:ss`, `null` para nulo ou em branco, e o próprio texto quando não casa; `isArrivalTimeField` é `field == "expectedArrivalTime" || field.endsWith(".expectedArrivalTime")`.
- `NewReservationState`: `var arrivalTime: String` (texto do campo) e `val arrivalTimeError: String?` (validação local ou do servidor). Campo no diálogo com `Modifier.testTag("new-reservation-arrival-time")`, rótulo `ArrivalTimeText.LABEL`, dica "HH:mm, opcional".

---

### Task 2: A hora na alteração, no detalhe e no histórico

**Objetivo:** a alteração mostra a hora lida em `HH:mm`, deixa editar e retirar; o detalhe da reserva mostra a hora; o histórico mostra a mudança da hora com o rótulo "Hora prevista de chegada" e os valores antes e depois em `HH:mm`.

**Critérios de aceite:**
- `ReservationChangeState` (testes em `ReservationChangeStateTest.kt`): ao carregar a leitura com `"14:30:00"`, `arrivalTime == "14:30"`; confirmar sem mexer na hora (e mudando outra coisa) manda `expectedArrivalTime = "14:30:00"` (o valor lido, sem conversão); digitar `14:30` de novo sem outra mudança dá "Nada mudou."; digitar `16:00` manda `"16:00"`; `retireArrivalTime()` (ou campo vazio) manda `null`; hora inválida deixa `arrivalTimeError == ArrivalTimeText.INVALID` sem ir à rede; `400` com o campo `expectedArrivalTime` aparece em `arrivalTimeError` (ou em `fieldErrors["expectedArrivalTime"]` mostrado junto do campo, com `"expectedArrivalTime"` em `placedFields`). Os testes do 412 com releitura da M0 E05 continuam verdes.
- Detalhe (`ReservationDetailState`, testes no teste do detalhe já existente): a reserva com `expectedArrivalTime = Some("14:30:00")` tem `view.arrivalTime == "14:30"`; `Undefined` ou `Some(null)` → `ArrivalTimeText.NOT_INFORMED`. O painel mostra `Field(ArrivalTimeText.LABEL, view.arrivalTime)` depois de "Período".
- Histórico: a entrada `CHANGE` com `changedFields = ["expectedArrivalTime"]`, `before.expectedArrivalTime = Some("14:30:00")` e `after.expectedArrivalTime = Some("16:00:00")` tem o detalhe contendo `"Hora prevista de chegada: 14:30 → 16:00"`; antes nulo → `"— → 14:30"`; depois nulo → `"14:30 → —"`; e nunca contém `expectedArrivalTime`. O texto "Alterou: …" continua listando os campos (o rótulo em `ReceptionText.fieldLabels` pode ficar minúsculo nessa lista). Teste em `ReceptionTextTest.kt` ou no teste do detalhe.
- Ao vivo (inspeção contra `zeny-front`, servidor em `http://127.0.0.1:8088`): estenda `LiveExpectedArrivalCheck` para criar uma reserva com `14:30` pelo `NewReservationState` real (ou pela fachada com `BookingInput.expectedArrivalTime = "14:30"`), ler `14:30` no detalhe, alterar outra coisa e manter a hora, retirar e ler sem hora, e conferir a linha do histórico. Rode com os segredos de `/home/caio/repos/ZenyHotelManager-DesktopFront/.server/live-secrets.env` carregados no ambiente (`set -a; . <arquivo>; set +a` no mesmo comando; nunca imprima os valores) e `timeout 900`. Se a checagem for pulada (`assumeTrue`), diga isso no relatório.
- Verificação: `./gradlew :app:test --tests '*ReservationChange*' --tests '*ReservationDetail*' --tests '*ReceptionText*' --tests '*ArrivalTimeText*' :app:ktlintCheck :app:detekt` verde, mais a `LiveExpectedArrivalCheck`.

**Áreas tocadas:** `app/.../reservations/` (`ReservationChangeState.kt`, `ReservationChangeDialog.kt`); `app/.../reception/` (`ReservationDetailState.kt`, `ReservationDetailPanel.kt`, `ReceptionText.kt` se precisar); testes correspondentes e `LiveExpectedArrivalCheck.kt`.

**Tamanho:** ~45 min; 5 arquivos de produção.

**Depende de:** Task 1 (`ArrivalTimeText`, `BookingInput.expectedArrivalTime`).

**Interfaces (consome):** `ArrivalTimeText.parse/display/isArrivalTimeField/LABEL/INVALID/NOT_INFORMED` e `BookingInput.expectedArrivalTime` da Task 1; `ReservationChangeInput.expectedArrivalTime: String?` já existe (M0 E05).

**Interfaces (produz):** `ReservationChangeState.arrivalTime: String`, `ReservationChangeState.arrivalTimeError: String?`, `ReservationChangeState.retireArrivalTime()`; campo com `Modifier.testTag("reservation-change-arrival-time")` e botão "Retirar" com `Modifier.testTag("reservation-change-arrival-time-retire")`; `ReservationDetailView.arrivalTime: String`.
