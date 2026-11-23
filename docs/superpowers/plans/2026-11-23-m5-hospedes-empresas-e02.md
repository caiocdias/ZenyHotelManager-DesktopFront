# M5 E02 — Duplicados e mesclagem — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o gerente vê os pares de candidatos a duplicado na área Hóspedes, compara os dois perfis lado a lado, escolhe o que fica e os dados que vêm do outro e mescla; as reservas do absorvido passam ao sobrevivente. O `core` escolhe o ramo da resposta que varia com a permissão (ADR 0010) nas três escritas: mesclagem, restrição e retirada da restrição.

**Architecture:** o `core` ganha uma escolha de ramo genérica para `oneOf` sem discriminador (pelas propriedades obrigatórias que só um ramo exige, decodificando com o serializer gerado e falhando fechado) e uma fachada de curadoria do cadastro com os candidatos, a mesclagem (com o `If-Match` do sobrevivente e o `takeFromMerged` sempre explícito) e as duas escritas de restrição, todas devolvendo um resultado tipado (perfil completo com `ETag` ou resumo `{id, restricted}` com `ETag`). O `app` ganha, na área Hóspedes, o diálogo de duplicados (lista, comparação e mesclagem). O `demo-seed` ganha um par de duplicados com uma reserva no perfil que será absorvido.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, Ktor e kotlinx.serialization (pelo `core`), SDK gerado pelo ogen (as três escritas devolvem `HttpResponseTyped<JsonElement>`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E02 — Duplicados e mesclagem" (com a divisão e o critério revisto, "Contexto confirmado" e "Restrições e invariantes"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0007, 0008, 0010, 0013 e 0014. Contrato: `api/openapi.yaml` (`listGuestDuplicateCandidates`, `mergeGuests`, `restrictGuest`, `liftGuestRestriction`). Base: os planos e o código da E01, E06 e E07.

**Riscos:** autenticação ou autorização (`guests.profiles.read` para os candidatos e para o perfil completo na resposta; `guests.profiles.merge` para mesclar; `guests.restrictions.manage` para a restrição); dado pessoal ou segredo (a comparação mostra os dois perfis; documentos sempre mascarados); migração ou escrita destrutiva de dados (a mesclagem não tem volta: o absorvido fica `MERGED`); concorrência (`If-Match`/`412` do sobrevivente).

## Fatos do servidor fixado (`8c563cda0575`), conferidos em 2026-11-23

- `GET /api/v1/guests/duplicate-candidates` (`guestId`, `cursor`, `limit`): pares de perfis ativos com um documento igual (índice cego) ou o mesmo e-mail, cada par uma vez, o de menor id primeiro; `reasons` ⊂ {`DOCUMENT`, `EMAIL`} e `documentTypes` (enums fechados); `first` e `second` são `GuestResponse` com documentos mascarados. Exige `guests.profiles.read`.
- `POST /api/v1/guests/{id}/merge` (`If-Match` do sobrevivente obrigatório: ausente `428`, versão diferente `412`): o caminho é o sobrevivente, `mergedGuestId` fica `MERGED` com `mergedInto`, nunca apagado; o evento `GuestsMerged` move as reservas. `takeFromMerged` (enum fechado de campos do perfil) opcional, padrão nenhum. Recusas: `409 GUEST_MERGE_SAME_PROFILE`, `409 GUEST_ALREADY_MERGED`, `409 GUEST_MERGE_DOCUMENT_CONFLICT` (documento do mesmo tipo e país com números diferentes), `404 GUEST_NOT_FOUND`. Exige `guests.profiles.merge` (só o Gerente); **não declara aprovação** (sem `X-Approval-Token`) nem `Idempotency-Key`.
- `POST …/restrict` (`{reason}` até 500) e `POST …/lift-restriction` (sem corpo): exigem `guests.restrictions.manage`; perfil `MERGED`/`ANONYMIZED` → `409`. Sem `If-Match`.
- As três escritas respondem `oneOf: [GuestResponse, GuestWriteSummaryResponse]` sem discriminador; o completo exige `fullName`, o resumo exige `id` e `restricted`; a versão vai no `ETag` nos dois. O SDK gerado devolve `JsonElement`.

## Global Constraints

- Nada de JSON ou `code` cru na tela; `code` desconhecido mostra o `detail`; `errors[]` vai para o campo (design §6.2). O `JsonElement` nunca sai do `core` (ADR 0010, ADR 0008).
- Escolha do ramo (ADR 0010): pelo `required` que só um ramo exige (`fullName` → completo; `restricted` sem `fullName` → resumo); decodifica o ramo com o serializer gerado e o mesmo `Json` do `sdk`; nenhum ramo, os dois, ou ramo que não decodifica → `ApiError.IncompatibleResponse`, sem palpite. A função é genérica e reaproveitável pelas próximas respostas desse tipo; nem o corpo nem o motivo da falha levam dado do hóspede.
- Enums fechados (ADR 0007): `reasons`, `documentTypes` e `takeFromMerged`; valor fora deles na leitura dá `IncompatibleResponse`; na escrita, a fachada converte com `fromSerialOrNull` e lança `IllegalArgumentException` antes da rede.
- ADR 0014: o `takeFromMerged` vai sempre explícito, `[]` quando o gerente não escolheu nenhum.
- Concorrência: a mesclagem usa o `ETag` do sobrevivente lido logo antes (releitura do perfil do sobrevivente ao confirmar); no `412`, relê o par e avisa "alguém alterou este registro", sem reenviar sozinho.
- Permissões efetivas pelo construtor (ADR 0013): a entrada "Duplicados" só aparece com `guests.profiles.read`; "Mesclar" só com `guests.profiles.merge`. Sem `guests.profiles.merge`, a mesclagem não é oferecida, e um `403` mostra a mensagem do catálogo (critério revisto: o contrato não tem aprovação na mesclagem).
- Resultado resumo (sem `guests.profiles.read`): a tela conclui a ação sem erro e sem tentar mostrar campos do perfil.
- Mesclar é irreversível: confirmação explícita que nomeia o perfil que fica e o que será absorvido ("O perfil absorvido fica como unificado e não volta.").
- LGPD: documentos só mascarados; nenhum dado de hóspede em log, cache ou `toString`.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`GuestResponse`, `DuplicateCandidateResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: entrada "Duplicados"; motivos `DOCUMENT` "Documento igual", `EMAIL` "Mesmo e-mail"; ações "Comparar", "Mesclar"; aviso de sucesso "Perfis unificados.".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektTest`, mais `:<módulo>:detektMain` (o gate roda o detekt com resolução de tipos), um trio por módulo tocado e por módulo que usa o que mudou (`core` → `design`, `app` e `demo-seed`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Corpo que casa com os dois ramos ou com nenhum** (por exemplo, um completo que passasse a ter `restricted`, ou `{}`): falha fechado, nunca escolhe por ordem. Teste na Task 1 (`bodyMatchingBothBranchesIsIncompatible`, `bodyMatchingNoBranchIsIncompatible`).
2. **Escolher o sobrevivente errado ou mesclar sem querer:** a comparação deixa claro qual fica (marcado) e qual é absorvido, a troca é explícita, e a confirmação repete os dois nomes. Teste na Task 2 (`confirmationNamesSurvivorAndAbsorbed`, `swapSurvivorChangesTheMergePath`).
3. **`412` na mesclagem** (alguém editou o sobrevivente entre a leitura e a confirmação): relê e avisa, sem reenviar. Teste na Task 2 (`preconditionFailedOnMergeRereadsAndWarns`).
4. **`409 GUEST_MERGE_DOCUMENT_CONFLICT`:** mensagem do catálogo que diz para retirar o documento errado antes; o par continua na lista. Teste na Task 2 (`documentConflictShowsTheCatalogMessage`).
5. **Lista de candidatos longa ou que muda** (cursor; o par some depois de mesclado): a lista é relida depois da mesclagem e carrega mais pelo cursor. Teste na Task 2 (`pairDisappearsAfterMergeAndListPagesByCursor`).

## Revisão de arquitetura

(preenchida depois da revisão)

---

### Task 1: A escolha do ramo e a fachada de curadoria no `core`

**Objetivo:** o `core` lê o `JsonElement` das três escritas, escolhe o ramo pelo `required` e devolve um resultado tipado com o `ETag`; e expõe os candidatos a duplicado, a mesclagem e as duas escritas de restrição.

**Critérios de aceite:**
- Teste da função genérica de escolha (ADR 0010): ramo único escolhido pela propriedade exclusiva; `bodyMatchingBothBranchesIsIncompatible`; `bodyMatchingNoBranchIsIncompatible`; ramo escolhido que não decodifica → `IncompatibleResponse`; a mensagem e a causa sem dado do corpo.
- `GuestCurationFacadeTest`, nas três escritas (mesclagem, restrição, retirada): um corpo com `fullName` vira o perfil completo, com o `ETag`; `{id, restricted}` vira o resumo, com o `ETag`; um corpo que não casa com nenhum ramo, ou casa com os dois, dá `IncompatibleResponse`; sem `ETag`, `IncompatibleResponse`.
- Mesclagem: `If-Match` do sobrevivente, `mergedGuestId` e `takeFromMerged` sempre explícito (`[]` sem escolha); campo fora do enum lança antes da rede; mesmo perfil nos dois lados lança antes da rede; `409 GUEST_MERGE_DOCUMENT_CONFLICT` e `412` tipados.
- Candidatos: página com cursor (`nextCursor` ausente ou em branco → `null`), filtro opcional por `guestId`, `reasons` e `documentTypes` decodificados.
- Restrição: o motivo aparado vai no corpo; motivo em branco lança antes da rede (o servidor exige motivo); retirada sem corpo.
- Códigos de erro da mesclagem no `ErrorCatalog` (`GUEST_MERGE_SAME_PROFILE`, `GUEST_MERGE_DOCUMENT_CONFLICT` e o que faltar), com teste do catálogo.
- Verificação: trio do `core` (`--tests '*Curation*' --tests '*OneOf*' --tests '*ErrorCatalog*'`, mais `detektMain`), e os trios do `app`, do `design` e do `demo-seed` (que usam o `core`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/http/` (a escolha de ramo, arquivo novo), `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestCurationFacade.kt` (novo, com os tipos do resultado), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`, `core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt`; testes em `core/src/test/...`.

**Tamanho:** ~45 min; 4 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Duplicados na área Hóspedes — lista, comparação e mesclagem

**Objetivo:** a área Hóspedes abre o diálogo "Duplicados" com os pares, compara um par lado a lado, escolhe o sobrevivente e os dados que vêm do absorvido e mescla com confirmação.

**Critérios de aceite:**
- `GuestDuplicatesStateTest`: a entrada só existe com `guests.profiles.read`; a lista carrega os pares com os motivos pelos rótulos fixos e os documentos mascarados, e carrega mais pelo cursor; "Comparar" mostra os dois perfis lado a lado (nome, nome social, nascimento, nacionalidade, e-mail, telefone, residência, documentos mascarados, VIP), com o sobrevivente marcado e a troca explícita (`swapSurvivorChangesTheMergePath`); os campos de `takeFromMerged` escolhidos por caixas com rótulos em pt-BR; sem nenhuma escolha, vai `[]`.
- "Mesclar" só com `guests.profiles.merge`; sem ela, o botão não aparece, e um `403` mostra a mensagem do catálogo; a confirmação nomeia o sobrevivente e o absorvido e diz "O perfil absorvido fica como unificado e não volta." (`confirmationNamesSurvivorAndAbsorbed`).
- Ao confirmar, relê o perfil do sobrevivente para o `ETag` e mescla; `preconditionFailedOnMergeRereadsAndWarns`; `documentConflictShowsTheCatalogMessage`; sucesso com perfil completo ou resumo avisa "Perfis unificados." sem ler campos do perfil no caso do resumo (`summaryResultConcludesWithoutProfileFields`); `pairDisappearsAfterMergeAndListPagesByCursor`.
- A mesclagem em voo não deixa fechar o diálogo nem disparar outra escrita.
- Verificação: trio do `app` (`--tests '*Guest*'`, mais `detektMain`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestsScreen.kt`, `GuestDuplicatesState.kt` novo, `GuestDuplicatesDialog.kt` novo, `GuestText.kt`), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; testes em `app/src/test/.../guests/`.

**Tamanho:** ~60 min; 6 arquivos de produção.

**Depende de:** Task 1.

### Task 3: O par de duplicados no seed e a verificação ao vivo

**Objetivo:** o `demo-seed` cria um par de duplicados que a demo mostra e mescla, com uma reserva futura no perfil que será absorvido; e uma verificação ao vivo prova a mesclagem e a passagem da reserva contra o `zeny-front`.

**Critérios de aceite:**
- O seed cria, de forma idempotente (rodar de novo não duplica), dois perfis fictícios que o servidor aponta como candidatos e que **não** caem em `GUEST_MERGE_DOCUMENT_CONFLICT` (por exemplo, o mesmo e-mail fictício, sem documento do mesmo tipo e país com números diferentes), e uma reserva futura no perfil que será absorvido; teste do seeder com o gateway falso, no molde dos seeders existentes; o relatório do seed lista o par.
- O tempo do seed continua medido (a E05 confere o limite de 2 minutos).
- `LiveGuestMergeCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde das verificações ao vivo da área): cria um par próprio com e-mail único da rodada e uma reserva no que será absorvido (pelas fachadas do `core`, como as verificações ao vivo do M3), acha o par em "Duplicados", mescla pela tela, confere o absorvido `MERGED` com `mergedInto` = sobrevivente e a reserva com o hóspede = sobrevivente; nada do hóspede vai para a saída além dos ids.
- Verificação: trio do `demo-seed` (`--tests '*Seed*'`, mais `detektMain`) e do `app` (`--tests '*Guest*'`), verdes; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/` (o seeder de hóspedes e reservas, o gateway e a sua implementação pelo SDK, os dados fictícios e o relatório); a verificação ao vivo em `app/src/test/.../guests/`.

**Tamanho:** ~50 min; até 5 arquivos de produção.

**Depende de:** Task 1 (a fachada) e Task 2 (a tela que a verificação ao vivo usa).

## Interfaces

Produzidas pela Task 1 (`core`):

```kotlin
// com.zeny.desktop.core.http — a escolha genérica (o nome final é do construtor; ADR 0010 deixa a forma com ele)
// recebe o JsonElement, os ramos (propriedade exclusiva + serializer) e devolve o ramo decodificado ou lança IncompatibleResponse

// com.zeny.desktop.core.facade
sealed interface GuestWriteResult {
    val etag: String
    data class Full(val version: GuestVersion) : GuestWriteResult      // etag = version.etag
    data class Summary(val guestId: String, val restricted: Boolean, override val etag: String) : GuestWriteResult
}
class GuestCurationFacade internal constructor(/* GuestsApi, ApiExecutor */) {
    suspend fun duplicateCandidates(cursor: String?, guestId: String? = null): Page<DuplicateCandidateResponse>
    suspend fun merge(survivor: GuestVersion, mergedGuestId: String, takeFromMerged: Set<String>): GuestWriteResult
    suspend fun restrict(guestId: String, reason: String): GuestWriteResult
    suspend fun liftRestriction(guestId: String): GuestWriteResult
}
// ZenyCore: val guestCuration: GuestCurationFacade
```

Produzidas pela Task 2 (`app`, pacote `com.zeny.desktop.app.guests`):

```kotlin
interface GuestSource {
    // + as da E01, E06 e E07
    suspend fun duplicateCandidates(cursor: String?): Page<DuplicateCandidateResponse>
    suspend fun mergeGuests(survivor: GuestVersion, mergedGuestId: String, takeFromMerged: Set<String>): GuestWriteResult
}
```

A E08 consome `GuestCurationFacade.restrict`/`liftRestriction` e o `GuestWriteResult`.
