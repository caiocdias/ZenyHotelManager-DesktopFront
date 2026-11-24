# M5 E03 — Direitos do titular (LGPD) — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** no perfil do hóspede, exportar os dados do titular para um arquivo no destino que o usuário escolher, com aviso de dado pessoal, e anonimizar o perfil a pedido do titular, com confirmação dupla e aprovação de superior, mostrando a recusa por estadia ativa.

**Architecture:** o `core` ganha a `GuestRightsFacade` com as duas operações como `ApprovableAction` sem `Idempotency-Key` (o contrato não a declara), no molde do `approvableWithoutKey` que já existe. O `app` ganha a aba "Direitos do titular" no perfil, com um `GuestRightsState` dentro do `GuestProfileState`: a exportação pede o destino antes de chamar o servidor e grava só nele; a anonimização entra na trava única de escrita (E06) e troca a versão do perfil. A aprovação chega por parâmetro desde o `AppRoot` (o coordenador do M1), como nas outras áreas. Nenhuma dependência nova.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, kotlinx.serialization (já no `core`), SDK gerado (`GuestsApi`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E03 — Direitos do titular (LGPD)" (com "Contexto confirmado" e "Restrições e invariantes" — LGPD e aprovação de superior); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0013 e 0014. Contrato: `api/openapi.yaml` (`exportGuestData`, `anonymizeGuest`, `GuestDataExportResponse`, `PersonalDataSectionResponse`). Base: os planos da E01, da E06, da E07 e da E08.

**Riscos:** autenticação ou autorização (as duas ações são sensíveis: sem `guests.data.export` ou `guests.data.anonymize`, o servidor responde `403 APPROVAL_REQUIRED` e a repetição com o token de um superior conclui); dado pessoal ou segredo (o pacote exportado traz o número inteiro dos documentos e os dados sensíveis da FNRH decifrados); migração ou escrita destrutiva de dados (a anonimização é irreversível); concorrência (a trava única de escrita do perfil).

## Fatos do contrato fixado (`8c563cda0575`), conferidos em 2026-11-23

- `POST /api/v1/guests/{id}/export`: devolve o `GuestDataExportResponse` na própria resposta (`guestId`, `guestIds`, `generatedAt`, `sections[]` com `name` e `data` em formato livre do módulo, `attachments[]`); nada fica guardado no servidor; o acesso vai para a trilha. Vale para o titular inteiro (o perfil e os absorvidos). `MERGED`: `409 GUEST_ALREADY_MERGED`; inexistente: `404 GUEST_NOT_FOUND`. Parâmetros: só o `id` e o `X-Approval-Token`; sem corpo, sem `Idempotency-Key`, sem `If-Match`.
- `POST /api/v1/guests/{id}/anonymize`: irreversível; devolve o `GuestResponse` (situação `ANONYMIZED`). Ficam o id, a situação, os consentimentos, a nacionalidade, o país de residência, a UF, o município e o VIP; sai todo o resto (nome, contatos, endereço de rua, nascimento, gênero, preferências, observações, restrição alimentar, empresa, restrição, dados sensíveis, documentos e anexos). Estadia ativa: `409 GUEST_HAS_ACTIVE_STAY`; já anonimizado: `409 GUEST_ANONYMIZED`; `MERGED`: `409 GUEST_ALREADY_MERGED`. Mesmos parâmetros da exportação.
- Nas duas: sem a permissão, `403 APPROVAL_REQUIRED` com `action`, `permission` e `resourceRef`; com o token, `APPROVAL_TOKEN_INVALID`, `_EXPIRED`, `_USED`, `_MISMATCH` ou `APPROVER_NOT_ALLOWED`. As mensagens de `GUEST_HAS_ACTIVE_STAY`, `GUEST_ANONYMIZED`, `GUEST_ALREADY_MERGED` e `GUEST_NOT_FOUND` já estão no `ErrorCatalog`.
- O conteúdo de cada anexo listado no pacote sai pelo download assinado (E07); o pacote não o traz.

## Global Constraints

- Nada de JSON, `code` cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). O JSON existe só dentro do arquivo exportado.
- Aprovação de superior: a ação recusada com `APPROVAL_REQUIRED` passa pelo diálogo do M1 (o coordenador de aprovação que o `AppRoot` já entrega às outras áreas), e a repetição leva só o token (sem `Idempotency-Key`). Aprovação cancelada pelo usuário encerra a ação sem erro e sem efeito.
- Permissões efetivas pelo construtor (ADR 0013): a aba "Direitos do titular" existe para quem abre o perfil; as duas ações são oferecidas com ou sem `guests.data.export`/`guests.data.anonymize` (sem elas, o servidor pede a aprovação). O servidor decide; nenhuma tela lê o `me`.
- Situação do perfil: `ACTIVE` oferece as duas ações; `ANONYMIZED` oferece só a exportação; `MERGED` não oferece nenhuma e mostra "Faça o pedido no perfil atual." (o contrato recusa com `409`).
- LGPD — exportação: o pacote é salvo **só onde o usuário escolher**, com o aviso fixo "O arquivo contém todos os dados pessoais do hóspede, inclusive documentos e dados sensíveis. Guarde-o só em local protegido e entregue-o apenas ao titular." mostrado **antes** de escolher o destino. O destino é pedido antes da chamada ao servidor (cancelar o destino não gera acesso na trilha). Os bytes do pacote ficam só em memória entre a resposta e a gravação e saem do estado em seguida, com sucesso ou falha: nada de arquivo temporário, cache de disco, preferências, área de transferência ou log com o conteúdo; nenhum `toString` com dado do pacote. O app não abre nem mostra o conteúdo do pacote.
- LGPD — anonimização: confirmação dupla. Primeiro passo: o texto do que sai e do que fica (abaixo) e "Continuar"; segundo passo: digitar a palavra `ANONIMIZAR` (exata, maiúsculas) para habilitar "Anonimizar definitivamente". Fechar ou cancelar em qualquer passo não chama o servidor.
- Trava única de escrita (E06): a anonimização passa por `tryBeginWrite()`/`endWrite()` do `GuestProfileState` (nenhuma com a edição dos Dados aberta nem com outra escrita em voo; o perfil não fecha com ela em voo, inclusive enquanto o diálogo de aprovação está aberto). A exportação não muda o perfil e não entra na trava, mas só uma exportação por vez e nenhuma com a anonimização em voo.
- Sem `Idempotency-Key`: a anonimização com resultado desconhecido (rede) não é repetida sozinha; a tela avisa e relê o perfil para mostrar a situação real. A exportação com falha não grava nada e pode ser repetida pelo botão.
- Depois de anonimizar: a versão nova do perfil passa a ser a guardada (pelo `ETag` da resposta; sem `ETag`, o perfil é relido), o documento revelado, os dados sensíveis escolhidos e o visualizador de anexo saem do estado, e ao fechar o perfil a busca de quem o abriu é refeita (`onClosedAfterSave`).
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Direitos do titular"; ações "Exportar os dados" e "Anonimizar o perfil"; título do seletor "Salvar os dados do titular"; nome sugerido `dados-do-titular.json`; avisos "Dados exportados." e "Perfil anonimizado."; texto do primeiro passo da anonimização: "A anonimização não tem volta. Saem o nome, os contatos, o endereço, a data de nascimento, os documentos, os anexos, as preferências, as observações e os dados sensíveis. Ficam os consentimentos, a nacionalidade, o país, a UF, o município e a marca VIP. Vale também para os perfis unificados a este."
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Destino que não aceita a gravação** (pasta sem permissão, disco cheio, caminho inválido): a tela diz "Não foi possível salvar o arquivo." sem o caminho completo nem o conteúdo, não deixa arquivo parcial no destino e descarta os bytes; o usuário repete pelo botão. Teste na Task 2 (`writeFailureLeavesNoPartialFileAndDropsTheBytes`).
2. **Aprovação cancelada ou recusada** (PIN errado, token vencido, aprovador sem a permissão): cancelar encerra sem erro; a recusa mostra a mensagem do catálogo; nos dois casos nada é gravado nem anonimizado, e a trava se solta. Testes na Task 2 (`cancelledApprovalWritesNothing`) e na Task 3 (`cancelledApprovalDoesNotAnonymizeAndReleasesTheLock`).
3. **Rede que cai durante a anonimização:** a tela não afirma sucesso nem falha, relê o perfil e mostra a situação real; se a releitura também falha, manda fechar e abrir de novo. Teste na Task 3 (`unknownResultRereadsTheProfile`).
4. **Palavra de confirmação quase certa** (`anonimizar`, ` ANONIMIZAR `, `ANONIMIZAR.`): não habilita o botão. Teste na Task 3 (`onlyTheExactWordEnablesTheFinalButton`).
5. **Perfil que mudou por baixo** (anonimizado ou unificado por outro usuário com a aba aberta): o `409` mostra a mensagem do catálogo, o perfil é relido e as ações se ajustam à situação nova. Testes na Task 2 (`exportOnAMergedProfileShowsTheCatalogMessageAndRereads`) e na Task 3 (`conflictRereadsTheProfile`).

---

### Task 1: As duas operações no `core`

**Objetivo:** o `core` exporta os dados do titular e anonimiza o perfil, cada uma como ação que pode pedir aprovação, sem `Idempotency-Key`, com tipos que não vazam dado pessoal.

**Critérios de aceite:**
- `GuestRightsFacadeTest.exportReturnsThePackageAsJsonBytes`: `export(guestId)` devolve uma `ApprovableAction`; `run(null)` faz o `POST …/export` sem corpo, sem `Idempotency-Key` e sem `X-Approval-Token`; o resultado traz o JSON do pacote em UTF-8 (`GuestDataExport.json`), com `guestId`, `guestIds`, `generatedAt`, todas as `sections` (o `data` de formato livre preservado campo a campo, inclusive aninhado, nulo e número) e `attachments`, mais as contagens `profileCount` (tamanho de `guestIds`) e `attachmentCount`.
- `exportWithApprovalTokenSendsOnlyTheToken`: `run("tok")` repete com `X-Approval-Token: tok` e sem `Idempotency-Key`.
- `exportTypedErrors`: `403 APPROVAL_REQUIRED` vira `ApiError.ApprovalRequired` com `action`, `permission` e `resourceRef`; `409 GUEST_ALREADY_MERGED` e `404 GUEST_NOT_FOUND` tipados com a mensagem do catálogo.
- `anonymizeReturnsTheNewVersion`: `anonymize(guestId)` devolve uma `ApprovableAction`; `run(null)` e `run("tok")` como acima; o resultado é o `GuestVersion` com o `GuestResponse` (`ANONYMIZED`) e o `ETag` da resposta; sem `ETag`, `etag` vazio (o chamador relê).
- `anonymizeTypedErrors`: `409 GUEST_HAS_ACTIVE_STAY`, `409 GUEST_ANONYMIZED`, `409 GUEST_ALREADY_MERGED` e `403 APPROVAL_REQUIRED` tipados.
- `invalidIdIsRefusedBeforeTheNetwork`: id que não é UUID lança `LocalValidationException` nas duas, sem o valor na mensagem.
- `toStringHidesThePackage`: `GuestDataExport.toString()` não traz bytes nem ids.
- Verificação: grupo do `core` (`--tests '*GuestRights*'`), do `app` e do `demo-seed` (usam o `core`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestRightsFacade.kt` (novo, com `GuestDataExport`), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt`; testes em `core/src/test/.../facade/`.

**Tamanho:** ~35 min; 2 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aba "Direitos do titular" e a exportação

**Objetivo:** o perfil ganha a aba "Direitos do titular"; "Exportar os dados" mostra o aviso de dado pessoal, pede o destino, chama o servidor (com a aprovação, se pedida) e grava o pacote só no destino escolhido.

**Critérios de aceite:**
- `GuestRightsStateTest.tabAndActionsFollowTheProfileStatus`: a aba existe para todo perfil aberto; `ACTIVE` e `ANONYMIZED` oferecem a exportação (a anonimização entra na Task 3, que estende este teste); `MERGED` nenhuma, com "Faça o pedido no perfil atual.".
- `exportAsksForTheDestinationBeforeCallingTheServer`: "Exportar os dados" mostra o aviso fixo de dado pessoal com "Continuar"/"Cancelar"; "Continuar" abre o `SaveLocationChooser` com o nome sugerido `dados-do-titular.json`; cancelar o aviso ou o seletor não chama a porta.
- `exportWritesOnlyTheChosenPath` (critério 1 da etapa; teste de disco no molde do `GuestAttachmentsDiskTest`, com `user.home` isolado e o `tmpdir` isolado da partida sem permissão de escrita durante a exportação): o arquivo no destino tem exatamente os bytes do pacote; nenhum outro arquivo novo; nenhum texto de saída com o conteúdo; o aviso "Dados exportados." aparece; depois, o estado não guarda os bytes (`bytesAreDroppedAfterSuccessAndAfterFailure`).
- `writeFailureLeavesNoPartialFileAndDropsTheBytes`: a gravação é feita num arquivo vizinho no mesmo diretório do destino e movida para o nome final (ou, em falha, apagada); a mensagem "Não foi possível salvar o arquivo." não traz o caminho.
- Aprovação: `approvalRequiredRunsTheApprovalAndRepeatsWithTheToken` (o estado recebe a função de aprovação por parâmetro, do mesmo tipo usado em `CheckInState`: `suspend (ApprovableAction<T>) -> ApiResponse<T>?`, nulo = cancelada), `cancelledApprovalWritesNothing`, e a recusa da aprovação mostra a mensagem do catálogo.
- `exportOnAMergedProfileShowsTheCatalogMessageAndRereads` (409) e `networkFailureShowsTheMessageAndAllowsRetry`; `onlyOneExportAtATime` (o botão desabilita com a exportação em curso; "Exportando…").
- A gravação roda no despachante de E/S das peças de arquivo (`GuestFileTools.io`) e o seletor no de UI (`GuestFileTools.ui`); o `AppRoot` monta para o perfil um seletor de salvar com o título "Salvar os dados do titular" (campo novo em `GuestFileTools`, sem mudar o "Salvar anexo"); sem as peças de arquivo, a exportação não é oferecida.
- Fiação da aprovação (ADR 0013): o `AppRoot` entrega o coordenador de aprovação ao perfil nos dois pontos em que o monta (a área Hóspedes e o `GuestProfileOpener` da recepção), por parâmetro até o `GuestProfileState`; fora da casca (sem coordenador), a ação segue sem aprovação e o `403` mostra a mensagem do catálogo.
- `GuestRightsTabTest` (tela): etiquetas `guest-tab-rights`, `guest-export`, `guest-export-warning`, `guest-export-continue`, `guest-rights-notice`, `guest-rights-error`; `toString` do estado sem dado.
- Verificação: grupo do `app` (`--tests '*Guest*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestRightsState.kt` novo, `GuestRightsTab.kt` novo, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestsScreen.kt`, `GuestFileTools.kt`, `GuestText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../guests/` (com o `FakeGuestSource`).

**Tamanho:** ~60 min; 10 arquivos de produção.

**Depende de:** Task 1 (`GuestRightsFacade.export`, `GuestDataExport`).

### Task 3: Anonimização e a verificação ao vivo

**Objetivo:** "Anonimizar o perfil" pede a confirmação dupla e a aprovação, anonimiza dentro da trava única, mostra o perfil anonimizado e a recusa por estadia ativa; uma verificação ao vivo prova a etapa contra o `zeny-front`.

**Critérios de aceite:**
- `GuestRightsStateTest.anonymizeNeedsBothConfirmations`: "Anonimizar o perfil" abre o primeiro passo com o texto fixo; "Continuar" abre o segundo; `onlyTheExactWordEnablesTheFinalButton` (`ANONIMIZAR`); cancelar ou fechar em qualquer passo não chama a porta e limpa a palavra digitada.
- `anonymizeReplacesTheVersionAndShowsTheAnonymizedProfile` (critério 3 da etapa, parte de tela): com o resultado, a versão guardada passa a ser a nova (pelo `ETag`; com `etag` vazio, o perfil é relido), o aviso "Perfil anonimizado." aparece, o aviso de situação do perfil passa a ser o de anonimizado, as ações de edição somem, a aba passa a oferecer só a exportação, e `onClosedAfterSave` é chamado ao fechar; `revealedDocumentSensitiveChoicesAndViewerAreDropped`.
- `activeStayShowsTheCatalogMessageAndChangesNothing` (critério 2 da etapa): `409 GUEST_HAS_ACTIVE_STAY` mostra "O hóspede tem uma estadia em andamento." e a versão guardada não muda.
- Aprovação: `approvalRequiredRunsTheApprovalAndRepeatsWithTheToken`, `cancelledApprovalDoesNotAnonymizeAndReleasesTheLock`.
- Trava única: `anonymizeIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAnonymizeIsInFlight`, `profileDoesNotDismissWhileAnonymizeIsInFlight` (inclusive com a aprovação aberta), `exportIsBlockedWhileAnonymizeIsInFlight`.
- `unknownResultRereadsTheProfile` (rede: aviso "Não foi possível confirmar a anonimização." e releitura antes de soltar a trava) e `conflictRereadsTheProfile` (`409 GUEST_ANONYMIZED` ou `GUEST_ALREADY_MERGED`).
- `GuestRightsTabTest` (tela): etiquetas `guest-anonymize`, `guest-anonymize-step1`, `guest-anonymize-continue`, `guest-anonymize-word`, `guest-anonymize-confirm`, `guest-anonymize-cancel`.
- `LiveGuestRightsCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde da `LiveGuestRestrictionCheck`; a aprovação usa `ZENY_LIVE_APPROVER_LOGIN`/`ZENY_LIVE_APPROVER_PIN`, como a `LiveStayActionsCheck`), três casos, com nada do hóspede na saída além dos ids:
  1. exporta um hóspede do seed para um diretório temporário do teste e confere que o arquivo existe, é JSON válido com `guestId` e `sections`, e que nenhum outro arquivo apareceu nesse diretório; apaga o arquivo no fim;
  2. anonimizar um hóspede com estadia ativa (um hospedado do seed) mostra a mensagem do catálogo e o perfil continua `ACTIVE` (se a sessão pedir aprovação antes, aprova e confere a recusa do servidor);
  3. num hóspede criado para isso ("ENSAIO E03 <sufixo>"), anonimiza pela tela com a aprovação do Gerente quando pedida; o perfil relido está `ANONYMIZED` e sem o nome.
  O orquestrador roda e confere a trilha de auditoria.
- Verificação: grupo do `app` (`--tests '*Guest*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestRightsState.kt`, `GuestRightsTab.kt`, `GuestProfileState.kt`, `GuestText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; testes em `app/src/test/.../guests/` (com a verificação ao vivo).

**Tamanho:** ~55 min; 6 arquivos de produção.

**Depende de:** Task 1 (`GuestRightsFacade.anonymize`) e Task 2 (`GuestRightsState`, `GuestRightsTab`, a função de aprovação no perfil).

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
```

Produzidas pela Task 1:

```kotlin
// core.facade
/** O pacote exportado, só em memória: o JSON em UTF-8 e as contagens; toString sem conteúdo. */
class GuestDataExport(val json: ByteArray, val profileCount: Int, val attachmentCount: Int)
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
// app.guests
/** A aprovação do perfil: roda a ação, pede a aprovação se o servidor exigir e repete; nulo = cancelada. */
interface GuestApproval { suspend fun <T : Any> run(action: ApprovableAction<T>): ApiResponse<T>? }
class GuestRightsState(/* profile, source, files, approval, scope */)   // GuestProfileState.rights
enum class GuestTab { …, RIGHTS("Direitos do titular") }
// GuestFileTools: + val saveExport: SaveLocationChooser
// GuestProfileDialog(source, guestId, permissions, onClosedAfterSave, files, approval: GuestApproval? = null, onClose)
```

Produzida pela Task 3:

```kotlin
// app.guests.GuestSource
fun anonymizeGuest(guestId: String): ApprovableAction<GuestVersion>
```
