# M5 E02 — Duplicados e mesclagem — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o gerente vê os pares de candidatos a duplicado na área Hóspedes, compara os dois perfis lado a lado, escolhe o que fica e os dados que vêm do outro e mescla; as reservas do absorvido passam ao sobrevivente. O `core` escolhe o ramo da resposta que varia com a permissão (ADR 0010) nas três escritas: mesclagem, restrição e retirada da restrição.

**Architecture:** o `core` ganha uma escolha de ramo genérica para `oneOf` sem discriminador (pelas propriedades obrigatórias que só um ramo exige, decodificando com o serializer gerado e falhando fechado) e uma fachada de curadoria do cadastro com os candidatos, a mesclagem (com o `If-Match` do sobrevivente e o `takeFromMerged` sempre explícito) e as duas escritas de restrição, todas devolvendo um resultado tipado (perfil completo com `ETag` ou resumo `{id, restricted}` com `ETag`). O `app` ganha, na área Hóspedes, o diálogo de duplicados (lista, comparação e mesclagem). O `demo-seed` ganha um par de duplicados com uma reserva no perfil que será absorvido.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, Ktor e kotlinx.serialization (pelo `core`), SDK gerado pelo ogen (as três escritas devolvem `HttpResponseTyped<JsonElement>`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E02 — Duplicados e mesclagem" (com a divisão e o critério revisto, "Contexto confirmado" e "Restrições e invariantes"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0007, 0008, 0010, 0013 e 0014. Contrato: `api/openapi.yaml` (`listGuestDuplicateCandidates`, `mergeGuests`, `restrictGuest`, `liftGuestRestriction`). Base: os planos e o código da E01, E06 e E07.

**Riscos:** autenticação ou autorização (`guests.profiles.read` para os candidatos e para o perfil completo na resposta; `guests.profiles.merge` para mesclar; `guests.restrictions.manage` para a restrição); dado pessoal ou segredo (a comparação mostra os dois perfis; documentos sempre mascarados); migração ou escrita destrutiva de dados (a mesclagem não tem volta: o absorvido fica `MERGED`); concorrência (`If-Match`/`412` do sobrevivente); parsing de entrada externa não confiável (o `core` escolhe e decodifica à mão o `JsonElement` das três escritas, falhando fechado, e decodifica os enums fechados `reasons`, `documentTypes` e `takeFromMerged`).

## Fatos do servidor fixado (`8c563cda0575`), conferidos em 2026-11-23

- `GET /api/v1/guests/duplicate-candidates` (`guestId`, `cursor`, `limit`): pares de perfis ativos com um documento igual (índice cego) ou o mesmo e-mail, cada par uma vez, o de menor id primeiro; `reasons` ⊂ {`DOCUMENT`, `EMAIL`} e `documentTypes` (enums fechados); `first` e `second` são `GuestResponse` com documentos mascarados. Exige `guests.profiles.read`.
- `POST /api/v1/guests/{id}/merge` (`If-Match` do sobrevivente obrigatório: ausente `428`, versão diferente `412`): o caminho é o sobrevivente, `mergedGuestId` fica `MERGED` com `mergedInto`, nunca apagado; o evento `GuestsMerged` move as reservas. `takeFromMerged` (enum fechado de campos do perfil) opcional, padrão nenhum. Recusas: `409 GUEST_MERGE_SAME_PROFILE`, `409 GUEST_ALREADY_MERGED`, `409 GUEST_MERGE_DOCUMENT_CONFLICT` (documento do mesmo tipo e país com números diferentes), `404 GUEST_NOT_FOUND`. Exige `guests.profiles.merge` (só o Gerente); **não declara aprovação** (sem `X-Approval-Token`) nem `Idempotency-Key`.
- `POST …/restrict` (`{reason}` até 500) e `POST …/lift-restriction` (sem corpo): exigem `guests.restrictions.manage`; perfil `MERGED`/`ANONYMIZED` → `409`. Sem `If-Match`.
- As três escritas respondem `oneOf: [GuestResponse, GuestWriteSummaryResponse]` sem discriminador; o completo exige `fullName`, o resumo exige `id` e `restricted`; a versão vai no `ETag` nos dois. O SDK gerado devolve `JsonElement` (que pode ser objeto, array, `null` ou escalar; o teste do `sdk` da M0 E03 caracteriza isso).
- A passagem das reservas ao sobrevivente é **assíncrona**: o evento `GuestsMerged` sai pelo outbox e é consumido por um listener do módulo de reservas. Logo depois da mesclagem, a reserva ainda pode apontar para o absorvido.
- O perfil `MERGED` não volta nas buscas (por nome nem por documento).
- Os códigos de erro da mesclagem já estão no `ErrorCatalog`; a mensagem de `GUEST_MERGE_DOCUMENT_CONFLICT` hoje não orienta a retirar o documento errado.

## Global Constraints

- Nada de JSON ou `code` cru na tela; `code` desconhecido mostra o `detail`; `errors[]` vai para o campo (design §6.2). O `JsonElement` nunca sai do `core` (ADR 0010, ADR 0008).
- Escolha do ramo (ADR 0010): pelo `required` que só um ramo exige (`fullName` → completo; `restricted` sem `fullName` → resumo); decodifica o ramo com o serializer gerado e o mesmo `Json` do `sdk`; nenhum ramo, os dois, ou ramo que não decodifica → `ApiError.IncompatibleResponse`, sem palpite. A função é genérica e reaproveitável pelas próximas respostas desse tipo; nem o corpo nem o motivo da falha levam dado do hóspede.
- Enums fechados (ADR 0007): `reasons`, `documentTypes` e `takeFromMerged`; valor fora deles na leitura dá `IncompatibleResponse`; na escrita, a fachada converte com `fromSerialOrNull` e lança `IllegalArgumentException` antes da rede.
- ADR 0014: o `takeFromMerged` vai sempre explícito, `[]` quando o gerente não escolheu nenhum.
- Concorrência (design §6.2): "Comparar" lê os dois perfis (`GuestVersion` de cada um, com o `ETag`), e a comparação mostra esses dados; a mesclagem usa o `ETag` do sobrevivente lido em "Comparar" (trocar o sobrevivente passa a usar o do outro). No `412`, relê os dois perfis e avisa "alguém alterou este registro", sem reenviar sozinho. Falha de rede ou `409 GUEST_ALREADY_MERGED` na mesclagem (sem `Idempotency-Key`, o resultado pode ser desconhecido) relê a lista de candidatos em vez de só mostrar o erro.
- Permissões efetivas pelo construtor (ADR 0013): a entrada "Duplicados" só aparece com `guests.profiles.read`; "Mesclar" só com `guests.profiles.merge`. Sem `guests.profiles.merge`, a mesclagem não é oferecida, e um `403` mostra a mensagem do catálogo (critério revisto: o contrato não tem aprovação na mesclagem).
- Resultado resumo (sem `guests.profiles.read`): a tela conclui a ação sem erro e sem tentar mostrar campos do perfil.
- Caixas do `takeFromMerged` (cada uma com o campo visível na comparação): `FULL_NAME` "Nome completo", `SOCIAL_NAME` "Nome social", `NATIONALITY` "Nacionalidade", `BIRTH_DATE` "Nascimento", `GENDER` "Gênero (com a descrição)", `EMAIL` "E-mail", `PHONE` "Telefone", `RESIDENCE` "País de residência e endereço", `PREFERENCES` "Preferências", `NOTES` "Observações". Excluídas, com o motivo: `COMPANY` (o vínculo com a empresa só ganha nome legível na E04), `SENSITIVE_DATA` (os valores nunca voltam pela API; não dá para ver o que se escolhe), `DIETARY_RESTRICTIONS` (dado de saúde preso ao consentimento do perfil). Sem a caixa, vale a regra do servidor: o sobrevivente mantém o que tem, e os campos vazios dele recebem os do absorvido (inclusive esses três); o cliente não evita isso, e a decisão vai assim para "Decisões para o usuário".
- Mesclar é irreversível: confirmação explícita que nomeia o perfil que fica e o que será absorvido ("O perfil absorvido fica como unificado e não volta.").
- LGPD: documentos só mascarados; nenhum dado de hóspede em log, cache ou `toString`.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`GuestResponse`, `DuplicateCandidateResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: entrada "Duplicados"; motivos `DOCUMENT` "Documento igual", `EMAIL` "Mesmo e-mail"; ações "Comparar", "Mesclar"; aviso de sucesso "Perfis unificados.".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektTest`, mais `:<módulo>:detektMain` (o gate roda o detekt com resolução de tipos), um trio por módulo tocado e por módulo que usa o que mudou (`core` → `design`, `app` e `demo-seed`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Corpo que casa com os dois ramos ou com nenhum** (por exemplo, um completo que passasse a ter `restricted`, `{}`, um array, `null` ou um escalar): falha fechado, nunca escolhe por ordem. Teste na Task 1 (`bodyMatchingBothBranchesIsIncompatible`, `bodyMatchingNoBranchIsIncompatible`).
2. **Escolher o sobrevivente errado ou mesclar sem querer:** a comparação deixa claro qual fica (marcado) e qual é absorvido, a troca é explícita, e a confirmação repete os dois nomes. Teste na Task 2 (`confirmationNamesSurvivorAndAbsorbed`, `swapSurvivorChangesTheMergePath`).
3. **Edição do sobrevivente entre "Comparar" e "Mesclar"**: o `If-Match` lido em "Comparar" dá `412`; relê os dois perfis e avisa, sem reenviar. Teste na Task 2 (`editBetweenCompareAndMergeGivesPreconditionFailed`).
4. **`409 GUEST_MERGE_DOCUMENT_CONFLICT`:** a mensagem do catálogo passa a dizer para retirar o documento errado antes (Task 1); o par continua na lista. Teste na Task 2 (`documentConflictShowsTheCatalogMessage`).
5. **Lista de candidatos longa ou que muda** (cursor; o par some depois de mesclado): a lista é relida depois da mesclagem e carrega mais pelo cursor. Teste na Task 2 (`pairDisappearsAfterMergeAndListPagesByCursor`).

## Revisão de arquitetura

- **Veredito:** aprovado (rodada 2), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 2. Rodada 0: bloqueado (I1 a releitura do `ETag` na confirmação anulava o `If-Match`; I2 o par do seed esbarrava na identidade por CPF e na idempotência depois da mesclagem; I3 a passagem da reserva é assíncrona; I4 nenhuma conferência do par do seed contra o servidor; I5 `Riscos:` sem parsing de entrada externa; I6 caixas do `takeFromMerged` sem lista e sem campo visível; I7 filtro `guestId` sem consumidor; 10 Menores). Rodada 1: bloqueado (N1 o sobrevivente já semeado ficaria sem e-mail e o par nunca seria apontado; 3 Menores). Rodada 2: aprovado.
- **Divisão e critério revisto:** julgados coerentes pelo revisor (o contrato fixado não declara aprovação na mesclagem; o servidor só exige `guests.profiles.merge`).

---

### Task 1: A escolha do ramo e a fachada de curadoria no `core`

**Objetivo:** o `core` lê o `JsonElement` das três escritas, escolhe o ramo pelo `required` e devolve um resultado tipado com o `ETag`; e expõe os candidatos a duplicado, a mesclagem e as duas escritas de restrição.

**Critérios de aceite:**
- Teste da função de escolha (ADR 0010; `internal` ao `core`, para o `JsonElement` nunca sair dele): ramo único escolhido pela propriedade exclusiva; `bodyMatchingBothBranchesIsIncompatible`; `bodyMatchingNoBranchIsIncompatible` com `{}`, array, `null` e escalar; ramo escolhido que não decodifica → `IncompatibleResponse`; a mensagem e a causa sem dado do corpo.
- `GuestCurationFacadeTest`, nas três escritas (mesclagem, restrição, retirada): um corpo com `fullName` vira o perfil completo, com o `ETag`; `{id, restricted}` vira o resumo (com o modelo gerado `GuestWriteSummaryResponse`), com o `ETag`; um corpo que não casa com nenhum ramo, ou casa com os dois, dá `IncompatibleResponse`; sem `ETag`, `IncompatibleResponse`.
- Mesclagem: `If-Match` do sobrevivente, `mergedGuestId` e `takeFromMerged` sempre explícito (`[]` sem escolha); campo fora do enum lança antes da rede; mesmo perfil nos dois lados lança antes da rede; `409 GUEST_MERGE_DOCUMENT_CONFLICT` e `412` tipados.
- Candidatos: página com cursor (`nextCursor` ausente ou em branco → `null`), filtro opcional por `guestId` (consumido pela verificação ao vivo da Task 3), `reasons` e `documentTypes` decodificados; valor fora do enum → `IncompatibleResponse`.
- Restrição: o motivo aparado vai no corpo; motivo em branco lança antes da rede; retirada sem corpo.
- A mensagem de `GUEST_MERGE_DOCUMENT_CONFLICT` no `ErrorCatalog` passa a orientar: "Os perfis têm documentos do mesmo tipo com números diferentes. Retire o documento errado de um deles antes de unificar." (teste do catálogo).
- Verificação: trio do `core` (`--tests '*Curation*' --tests '*OneOf*' --tests '*ErrorCatalog*'`, mais `detektMain`), e os trios do `app`, do `design` e do `demo-seed` (que usam o `core`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/http/` (a escolha de ramo, arquivo novo), `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestCurationFacade.kt` (novo, com os tipos do resultado), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`, `core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt`; testes em `core/src/test/...`.

**Tamanho:** ~45 min; 4 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Duplicados na área Hóspedes — lista, comparação e mesclagem

**Objetivo:** a área Hóspedes abre o diálogo "Duplicados" com os pares, compara um par lado a lado com os dois perfis lidos, escolhe o sobrevivente e os dados que vêm do absorvido e mescla com confirmação.

**Critérios de aceite:**
- `GuestDuplicatesStateTest`: a entrada só existe com `guests.profiles.read`; a lista carrega os pares com os motivos pelos rótulos fixos e os documentos mascarados, e carrega mais pelo cursor.
- "Comparar" lê os dois perfis pela porta (`GuestVersion` de cada um) e mostra lado a lado: nome, nome social, nascimento, nacionalidade, gênero (com a descrição), e-mail, telefone, país de residência e endereço, preferências, observações, documentos mascarados e VIP; o sobrevivente vem marcado e a troca é explícita (`swapSurvivorChangesTheMergePath`: o caminho e o `If-Match` passam ao outro perfil); as caixas do `takeFromMerged` são exatamente as das Global Constraints, com os rótulos fixos (teste fixa o mapeamento rótulo → valor); sem nenhuma escolha, vai `[]`.
- "Mesclar" só com `guests.profiles.merge`; sem ela, o botão não aparece, e um `403` mostra a mensagem do catálogo; a confirmação nomeia o sobrevivente e o absorvido e diz "O perfil absorvido fica como unificado e não volta." (`confirmationNamesSurvivorAndAbsorbed`).
- A mesclagem usa o `ETag` lido em "Comparar"; `editBetweenCompareAndMergeGivesPreconditionFailed` (relê os dois e avisa, sem reenviar); `documentConflictShowsTheCatalogMessage`; falha de rede e `409 GUEST_ALREADY_MERGED` releem a lista de candidatos; sucesso com perfil completo ou resumo avisa "Perfis unificados." sem ler campos do perfil no caso do resumo (`summaryResultConcludesWithoutProfileFields`); `pairDisappearsAfterMergeAndListPagesByCursor`; ao fechar o diálogo depois de uma mesclagem, a busca da área é refeita (o absorvido some dela).
- A mesclagem em voo não deixa fechar o diálogo nem disparar outra escrita.
- Verificação: trio do `app` (`--tests '*Guest*'`, mais `detektMain`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestsScreen.kt`, `GuestDuplicatesState.kt` novo, `GuestDuplicatesDialog.kt` novo, `GuestText.kt`), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; testes em `app/src/test/.../guests/`.

**Tamanho:** ~60 min; 6 arquivos de produção. Se passar, o desenvolvedor para e relata (a comparação e a mesclagem podem virar duas entregas na mesma fatia).

**Depende de:** Task 1.

### Task 3: O par de duplicados no seed e a verificação ao vivo

**Objetivo:** o `demo-seed` cria um par de duplicados que a demo mostra e mescla, com uma reserva futura no perfil que será absorvido; e uma verificação ao vivo prova, contra o `zeny-front`, que o par do seed aparece nos candidatos e que a mesclagem passa a reserva ao sobrevivente.

**Critérios de aceite:**
- Receita do par (sem `GUEST_MERGE_DOCUMENT_CONFLICT` e sem ambiguidade na busca do seeder): o sobrevivente é um `GuestSpec` **novo e dedicado ao par**, com um CPF fictício que nunca foi semeado e criado já com o e-mail fictício (não um `G<n>` existente, que nos ambientes já semeados ficaria sem e-mail, porque o seeder não escreve em hóspede achado); o absorvido tem o **mesmo e-mail** e um **passaporte** fictício (tipo diferente, sem CPF), e o seeder o acha pelo passaporte. O `GuestSpec` ganha o e-mail.
- Idempotência, inclusive depois que a demo mesclou o par: a reserva futura do absorvido tem um `externalId` fixo; se ela já existe, o par já foi semeado e o seeder não cria nada (`reseedAfterTheDemoMergedThePairCreatesNothing`, com o gateway falso); sem ela, acha ou cria cada perfil (o sobrevivente pelo CPF dedicado, o absorvido pelo passaporte) e cria a reserva (`interruptedSeedResumesWithoutDuplicatingThePair`); um ambiente já semeado antes da E02 ganha o par apontável (`alreadySeededEnvironmentGainsAPointablePair`). O relatório do seed lista o par.
- `LiveGuestMergeCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde das verificações ao vivo da área; o KDoc avisa que cada rodada deixa no `zeny-front` um perfil `MERGED`, irreversível):
  - **o par do seed:** acha o sobrevivente do seed pelo CPF fictício fixo e confere, sem mesclar, que `duplicateCandidates(guestId = <sobrevivente>)` traz o absorvido com o motivo `EMAIL` (o orquestrador roda o seed contra o `zeny-front` antes);
  - **a mesclagem:** cria um par próprio com o mesmo receituário (e-mail único da rodada) e uma reserva no que será absorvido (pelas fachadas do `core`, como as verificações ao vivo do M3), acha o par em "Duplicados" (paginando se preciso), mescla pela tela, confere o absorvido `MERGED` com `mergedInto` = sobrevivente e relê a reserva **com prazo limitado** (a passagem é assíncrona, pelo outbox) até o hóspede ser o sobrevivente, falhando com mensagem clara no fim do prazo. A regra "sem laço de espera" vale para os comandos de quem desenvolve, não para essa conferência; nada do hóspede vai para a saída além dos ids.
- Verificação: trio do `demo-seed` (`--tests '*Seed*'`, mais `detektMain`) e do `app` (`--tests '*Guest*'`), verdes; a verificação ao vivo roda pelo orquestrador. O tempo do seed é medido de novo na E05 (nota, não critério desta fatia).

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/` (o seeder de hóspedes e reservas, o gateway e a sua implementação pelo SDK, os dados fictícios e o relatório); a verificação ao vivo em `app/src/test/.../guests/`.

**Tamanho:** ~55 min; até 6 arquivos de produção (o passaporte fictício pode tocar `FictitiousDocuments.kt`).

**Depende de:** Task 1 (a fachada) e Task 2 (a tela que a verificação ao vivo usa).

## Interfaces

Produzidas pela Task 1 (`core`):

```kotlin
// com.zeny.desktop.core.http — a escolha genérica, internal ao core (o nome final é do construtor; ADR 0010 deixa a forma com ele)
// recebe o JsonElement, os ramos (propriedade exclusiva + serializer) e devolve o ramo decodificado ou lança IncompatibleResponse

// com.zeny.desktop.core.facade
sealed interface GuestWriteResult {
    val etag: String
    data class Full(val version: GuestVersion) : GuestWriteResult      // etag = version.etag
    data class Summary(val summary: GuestWriteSummaryResponse, override val etag: String) : GuestWriteResult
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
