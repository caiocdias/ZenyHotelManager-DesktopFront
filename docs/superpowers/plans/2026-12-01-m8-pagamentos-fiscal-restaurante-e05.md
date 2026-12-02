# M8 E05 — Garantia com cartão na reserva: lista e remoção — plano

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada `### Task` é uma fatia vertical; o desenvolvedor escolhe os passos de TDD dentro dela.

**Goal:** no detalhe da reserva, a recepção vê os cartões de garantia (bandeira, 4 últimos, validade, situação e prazo do expurgo; o titular só no ativo) e remove um token ativo, com confirmação; o `demo-seed` registra pela API um token fictício numa reserva de demonstração.

**Architecture:** o `core` ganha a leitura e a remoção dos tokens da reserva (`GET /reservations/{id}/card-tokens` e `POST …/{tokenId}/remove`, com a `Idempotency-Key` da `Intent`), num tipo de domínio que não tem campo para o token do provedor e só carrega o titular no `ACTIVE`. O `demo-seed` registra o token de demonstração pela porta de gateway dele (SDK pelo `SeedCore`, como os outros `Sdk*Gateway`), depois de ligar o `FAKE_PSP` (E01). O `app` ganha a seção "Garantia com cartão" no `ReservationDetailPanel`, lida pela porta `ReceptionSource` junto com o detalhe, e o diálogo de confirmação da remoção. Fronteira pelo ADR 0008: o `app` só fala pelo `core`.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), SDK gerado do `api/openapi.yaml` (`ReservationsApi`: `listReservationCardTokens`, `removeReservationCardToken`, `registerReservationCardToken`), kotlin.test com `MockEngine` no `core` e no `demo-seed`, testes de estado e de UI do Compose em `app/src/test/kotlin/com/zeny/desktop/app/reception/`.

**Spec:** `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`, seção "E05 — Garantia com cartão na reserva: lista e remoção" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2, os ADRs [0008](../../adr/0008-fronteira-core-sdk.md) e [0017](../../adr/0017-cartao-no-desktop-sem-numero-do-cartao.md) e os schemas `CardTokensResponse`, `CardTokenListItemResponse`, `CardTokenResponse` e `CardTokenRequest` de `api/openapi.yaml`.

**Riscos:** autenticação ou autorização (a remoção só aparece com `reservations.reservations.manage` nas permissões efetivas; o servidor decide, e `403` vira mensagem em pt-BR); dado pessoal ou segredo (o titular é dado pessoal e só aparece no token `ACTIVE`; o token do provedor nunca é lido para a tela, mostrado, logado nem gravado em preferências; o token fictício do seed não sai na saída do seed).

## Global Constraints

- **Fronteira** (ADR 0008): o `app` (inclusive `app/src/test`) não usa `io.ktor.client` nem `RawSdkAccess`; o que é novo de rede entra no `core`.
- **Cartão** (ADR 0017): nenhuma tela tem campo de número de cartão ou CVV. Titular e token não vão para log, `toString`, mensagem de erro nem preferências; o token do provedor nunca é mostrado. O tipo de domínio do `core` não tem campo para o token.
- **Titular só no ativo:** mesmo que o servidor mande `holderName` num token que não é `ACTIVE`, o `core` o descarta.
- **Regras do design §6.2:** nada de JSON ou `code` cru na tela; `status` é enum extensível: valor desconhecido vira "Outro (VALOR)" pelo `ExtensibleEnumLabels` e não derruba a seção; uma `Idempotency-Key` por intenção de remoção (a mesma enquanto o resultado é desconhecido, inclusive depois de erro de rede; resposta definitiva gera outra).
- **Hotel em produção:** reserva sem token (lista vazia) não mostra a seção, e o detalhe fica como antes; falha na leitura dos tokens não derruba o detalhe (a seção mostra o erro dela, como as outras seções do detalhe).
- **Textos:** situação `ACTIVE` "Ativo", `REMOVED` "Removido", `PURGED` "Expurgado"; validade `MM/AAAA`; 4 últimos como "•••• 4242". Recusas pelo `ErrorCatalog`, que já tem `CARD_TOKEN_NOT_FOUND`, `CARD_TOKEN_NOT_ACTIVE`, `RESERVATION_CARD_TOKEN_NOT_ALLOWED`, `PAYMENT_CARD_TOKEN_INVALID` e `PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`.
- Nunca `./gradlew --stop`; um Gradle por vez; "daemon disappeared" → repetir uma vez. Todo comando longo com `timeout` (no máximo 20 min por comando); nenhum laço de espera sem teto.
- A verificação de cada fatia é a verificação rápida do `CLAUDE.md` e inclui `:<módulo>:detektMain :<módulo>:detektTest` (o `detekt` simples não as roda; lição da E01).
- Docs e textos de UI em pt-BR; código e identificadores em inglês. Commits em pt-BR com o trailer `Soul: desenvolvedor` no mesmo parágrafo do `Co-Authored-By`.
- O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura.

## Revisão de arquitetura

- **Veredito:** dispensada. Conferido: a etapa usa operações que já existem no pin (`db424c51c752`) pelo `core` (ADR 0008) e segue o ADR 0017 sem mudá-lo (nenhum campo de cartão; o token nunca exposto); não cria nem contraria ADR ou ARCHITECTURE; não quebra contrato público (só acrescenta métodos e tipos ao `core` e uma etapa ao seed); sem migração, sem fronteira nova de módulo e sem peça nova de runtime (o provedor falso de cartão já entrou na E01). A `revisor-seguranca` confere a dispensa contra o diff na revisão final.

## Review Focus

1. Token `REMOVED` ou `PURGED` que chega com `holderName` preenchido (servidor velho ou bug): o titular não aparece. Teste na Task 1 (core) e na Task 2 (tela).
2. Remoção com `409 CARD_TOKEN_NOT_ACTIVE` (outra estação removeu antes): mensagem do catálogo, a lista é relida e a linha passa a "Removido"; a próxima remoção usa chave nova. Teste na Task 2.
3. Erro de rede na remoção e "Tentar de novo": mesma `Idempotency-Key`; depois de `200`, a próxima intenção usa outra. Teste na Task 1 (core) e na Task 2 (estado).
4. Leitura dos tokens com `403` (quem não tem `reservations.reservations.read` vê o detalhe por outra rota) ou `5xx`: o detalhe abre; a seção some (403) ou mostra o erro com "Tentar de novo" (5xx). Teste na Task 2.
5. Reserva trocada no painel enquanto a lista do anterior ainda chega: a resposta atrasada é descartada e não mostra os cartões de outra reserva. Teste na Task 2.

---

### Task 1: Tokens de cartão no `core` e o token de demonstração no `demo-seed`

**Objetivo:** o `core` lista e remove os tokens de garantia de uma reserva, sem nunca expor o token do provedor e com o titular só no ativo; o `demo-seed` registra pela API um token fictício numa reserva futura confirmada de demonstração, depois de ligar o provedor.

**Áreas tocadas:** `core` (`core/src/main/kotlin/com/zeny/desktop/core/facade/ReservationsFacade.kt` ou um arquivo novo `ReservationCardTokens.kt` no mesmo pacote para os tipos) e testes em `core/src/test/kotlin/com/zeny/desktop/core/facade/`; `demo-seed` (`demo-seed/src/main/kotlin/com/zeny/desktop/seed/booking/` ou `…/payments/`: porta e seeder do token; `…/seed/sdk/` com o gateway pelo SDK; `DemoSeed.kt` na ordem das etapas) e testes em `demo-seed/src/test/kotlin/com/zeny/desktop/seed/`.

**Tamanho:** ~45 min; ~6 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para a Task 2):** pacote `com.zeny.desktop.core.facade`:
- `data class ReservationCardToken(val id: String, val brand: String, val last4: String, val expiryMonth: Int, val expiryYear: Int, val status: String, val holderName: String?, val createdAt: String, val endedAt: String?, val purgeAfter: String?)` — `holderName` só preenchido quando `status == "ACTIVE"`; `toString()` sem o titular (`holderName=***` quando presente).
- `object CardTokenStatuses { const val ACTIVE = "ACTIVE"; const val REMOVED = "REMOVED"; const val PURGED = "PURGED" }`.
- `ReservationsFacade.cardTokens(reservationId: String): List<ReservationCardToken>` (na ordem do servidor, do mais novo ao mais antigo).
- `ReservationsFacade.removeCardToken(reservationId: String, tokenId: String, intent: Intent): ReservationCardToken` (usa `intent.key` como `Idempotency-Key`; a resposta não tem titular).
- No `demo-seed`: uma constante pública com o que identifica a reserva do token de demonstração (por exemplo, o nome do hóspede ou o código da reserva semeada) para a verificação ao vivo da Task 2 encontrá-la, e a porta do registro, para a verificação registrar um token extra.

**Critérios de aceite:**
- `ReservationCardToken` não tem propriedade de token, e o teste do `core` com `MockEngine` confere que um corpo com `token` (campo a mais) e `holderName` num item `REMOVED` gera um item sem titular, e que `toString()` de um item ativo não contém o nome — `./gradlew :core:test --tests '*CardToken*'`.
- Repetir `removeCardToken` com a mesma `Intent` depois de falha de rede manda a mesma `Idempotency-Key`; uma `Intent` nova manda outra — mesmo comando.
- `403`, `404 CARD_TOKEN_NOT_FOUND` e `409 CARD_TOKEN_NOT_ACTIVE` sobem como `ApiError` com o `code` (o texto vem do catálogo) — mesmo comando.
- O seed, com o `FAKE_PSP` ligado, registra 1 token (bandeira `VISA`, 4 últimos `4242`, validade `12/2030`, titular fictício só com letras e espaços, token aleatório por execução no formato `A-Za-z0-9_.:-` sem sequência de 13 ou mais dígitos) numa reserva futura `CONFIRMED` de demonstração, com `Idempotency-Key`; com o provedor pulado (`ProviderSeedResult.SKIPPED`) ou `422 PAYMENT_CARD_PROVIDER_NOT_CONFIGURED`, o token é pulado com uma linha "pulado" na saída, sem falhar o seed — `./gradlew :demo-seed:test --tests '*CardToken*'`.
- O token fictício e o titular não aparecem na saída do seed (teste que captura a saída de `DemoSeed.run` com o gateway falso, no molde do `DemoSeedPaymentProviderAtaqueTest`) — `./gradlew :demo-seed:test --tests '*CardToken*'`.
- Verificação rápida: `timeout 1200 ./gradlew :core:test --tests '*CardToken*' --tests '*ReservationsFacade*' :core:ktlintCheck :core:detektMain :core:detektTest :demo-seed:test --tests '*CardToken*' --tests '*DemoSeed*' :demo-seed:ktlintCheck :demo-seed:detektMain :demo-seed:detektTest` verde.

### Task 2: A seção "Garantia com cartão" no detalhe da reserva e a verificação ao vivo

**Objetivo:** o detalhe da reserva mostra os cartões de garantia e, para quem tem `reservations.reservations.manage`, remove um token ativo depois de confirmação; uma verificação ao vivo prova isso contra o `zeny-front` semeado.

**Áreas tocadas:** `app` (`app/src/main/kotlin/com/zeny/desktop/app/reception/`: `ReceptionSource.kt` com a leitura e a remoção pela porta, `ReservationDetailState.kt` com os tokens na `ReservationDetailView` ou num estado próprio da seção, `ReservationDetailPanel.kt` com a seção, um arquivo novo para a seção e o diálogo de confirmação, como `CardTokensSection.kt`; os donos do painel que oferecem a remoção: `ReceptionScreen.kt` e `app/src/main/kotlin/com/zeny/desktop/app/reservations/ReservationsScreen.kt`/`PendingTab.kt`/`ReservationDialogs.kt`), testes em `app/src/test/kotlin/com/zeny/desktop/app/reception/`; a verificação ao vivo `LiveCardTokenCheck` em `demo-seed/src/test/kotlin/com/zeny/desktop/seed/` (opt-in `ZENY_LIVE_CARD_TOKEN`, como as outras `Live*Check`); a linha dela em `tools/server-env/LEIA-ME.md` §6.

**Tamanho:** ~55 min; ~7 arquivos de produção.

**Depende de:** Task 1 (`ReservationCardToken`, `CardTokenStatuses`, `ReservationsFacade.cardTokens`, `ReservationsFacade.removeCardToken` e a constante e a porta do seed).

**Interfaces (consome):** as da Task 1. Decisão: a remoção aparece nos donos do painel que já oferecem ações de gestão da reserva (Recepção, Reservas e Pendências) quando o usuário tem `reservations.reservations.manage` nas permissões efetivas; nos painéis só de leitura (fila da FNRH, fechamento do dia) a seção aparece sem a remoção.

**Critérios de aceite:**
- Com tokens, a seção "Garantia com cartão" lista, para cada um, bandeira, "•••• <4 últimos>", validade `MM/AAAA`, situação em pt-BR, o prazo do expurgo quando houver e o titular só no `ACTIVE`; nenhum texto da tela contém o token — teste de UI do Compose — `./gradlew :app:test --tests '*CardToken*'`.
- Situação desconhecida (`"FROZEN"`) aparece como "Outro (FROZEN)" e não derruba a seção — mesmo comando.
- Sem `reservations.reservations.manage`, nenhum botão "Remover"; com a lista vazia, a seção não aparece e o detalhe tem os mesmos nós de antes (teste com a mesma reserva sem tokens) — mesmo comando.
- "Remover" só no `ACTIVE`, abre a confirmação ("Remover o cartão •••• 4242 desta reserva? O token é apagado na hora e não pode ser recuperado."); cancelar não chama a porta; confirmar chama, relê a lista e a linha passa a "Removido", sem titular — mesmo comando.
- Erro de rede na remoção mostra "Tentar de novo", que repete com a mesma `Idempotency-Key`; `409 CARD_TOKEN_NOT_ACTIVE` mostra o texto do catálogo e relê — teste de estado — mesmo comando.
- Os itens 4 e 5 do Review Focus (leitura com `403`/`5xx` e resposta atrasada de outra reserva) — mesmo comando.
- Ao vivo (`LiveCardTokenCheck`, com `ZENY_LIVE_CARD_TOKEN=1` e os segredos do `.server/live-secrets.env` do checkout principal): a reserva semeada tem um token `ACTIVE` com `VISA`, `4242`, `12/2030` e titular; a verificação registra um token extra pela porta do seed, o remove pelo `core` e confere `REMOVED` sem titular, com o token semeado ainda `ACTIVE` — `(set -a; . <checkout principal>/.server/live-secrets.env; set +a; ZENY_LIVE_CARD_TOKEN=1 timeout 900 ./gradlew :demo-seed:test --tests '*LiveCardTokenCheck*' --rerun)` com 1 teste, 0 pulados. Se o `zeny-front` não estiver de pé e semeado com o seed novo, o desenvolvedor o recria pelo `tools/server-env/LEIA-ME.md` (só o projeto compose `zeny-front`) e semeia antes.
- Verificação rápida: `timeout 1200 ./gradlew :app:test --tests '*CardToken*' --tests '*ReservationDetail*' --tests '*Reception*' --tests '*Reservations*' :app:ktlintCheck :app:detektMain :app:detektTest :demo-seed:ktlintCheck :demo-seed:detektTest` verde.
