# M5 E08 — Restrição e o perfil a partir da recepção — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o gerente inclui ou retira um hóspede da lista de restrição, com motivo, no perfil; o hóspede restrito mostra o aviso no perfil e no seletor de hóspede da recepção; e esse seletor abre o perfil completo por "Ver perfil".

**Architecture:** o `core` já tem as escritas (`GuestCurationFacade.restrict` e `liftRestriction`, com o `oneOf` do ADR 0010); a porta `GuestSource` do `app` as ganha, e um `GuestRestrictionState` novo, dentro do `GuestProfileState`, entra na trava única de escrita (E06). Na recepção, o `GuestPick` passa a levar a restrição, o `GuestPickerPanel` mostra o aviso e recebe por parâmetro um `GuestProfileOpener` (declarado no pacote `reception`, implementado no `AppRoot` sobre o `GuestProfileDialog`), entregue só com a fonte de hóspedes e `guests.profiles.read` (ADR 0013). Nenhuma operação nova do contrato, nenhum módulo novo.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`GuestsApi`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E08 — Restrição e o perfil a partir da recepção" (com "Contexto confirmado" e "Restrições e invariantes") e as "Notas para a próxima etapa" da E02 ("Para a E08"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0010, 0013 e 0014. Contrato: `api/openapi.yaml` (`restrictGuest`, `liftGuestRestriction`, `GuestRestrictionResponse`, `GuestWriteSummaryResponse`, `RestrictGuestRequest`). Base: os planos da E01, da E06 e da E02.

**Riscos:** autenticação ou autorização (`guests.restrictions.manage` para incluir e retirar; `guests.profiles.read` para o "Ver perfil"; o servidor decide); dado pessoal ou segredo (o motivo da restrição e o perfil completo aberto de dentro da recepção); concorrência (a trava única de escrita do perfil).

## Fatos do contrato fixado (`8c563cda0575`), conferidos em 2026-11-23

- `POST /api/v1/guests/{id}/restrict` (`{reason}`, até 500 caracteres): inclui ou, de novo, troca o motivo. `POST …/lift-restriction`: fora da lista, não muda nada. As duas exigem `guests.restrictions.manage`; em perfil `MERGED` dão `409 GUEST_ALREADY_MERGED` e em `ANONYMIZED`, `409 GUEST_ANONYMIZED` (as duas mensagens já estão no `ErrorCatalog`). Não declaram `Idempotency-Key`, `If-Match` nem aprovação.
- A resposta é o `oneOf` do ADR 0010: `GuestResponse` com `guests.profiles.read`, senão `GuestWriteSummaryResponse` (`id`, `restricted`); a versão nova vai no `ETag`. O `core` devolve `GuestWriteResult.Full` ou `.Summary` (E02).
- `GuestResponse.restriction` (nulo fora da lista): `reason`, `since` (instante) e `restrictedBy` (UUID, nulo = o sistema). As buscas de hóspede devolvem `GuestResponse`.

## Global Constraints

- Nada de JSON, `code` cru nem id na tela; `code` desconhecido mostra o `detail` (design §6.2). O `restrictedBy` (UUID) não é mostrado.
- Permissões efetivas pelo construtor (ADR 0013): "Incluir na lista de restrição", "Trocar o motivo" e "Retirar da lista" só com `guests.restrictions.manage` e o perfil `ACTIVE`; o `403` do servidor mostra a mensagem do catálogo. Nenhuma tela lê o `me` por conta própria.
- Trava única de escrita (E06): incluir e retirar passam por `tryBeginWrite()`/`endWrite()` do `GuestProfileState`; nenhuma com a edição dos Dados aberta nem com outra escrita em voo; o perfil não fecha, não relê e não abre o sobrevivente com a escrita em voo. A escrita sobe a versão: a nova passa a ser a guardada antes de soltar a trava.
- ADR 0010: com o resumo, a tela conclui pelo `restricted` do resumo e pelo `ETag`, sem ler nem tentar reler campos do perfil.
- Sem `Idempotency-Key` (o contrato não a declara): a escrita com resultado desconhecido (rede) não é repetida sozinha; a tela avisa e relê o perfil para mostrar o estado real (as duas escritas são idempotentes no servidor, então repetir pelo botão é seguro).
- LGPD: o motivo da restrição e os dados do hóspede nunca vão para log, `toString`, cache de disco nem preferências. O perfil aberto pela recepção segue as mesmas regras do perfil da área Hóspedes (o documento revelado some ao fechar).
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: "Lista de restrição"; "Incluir na lista de restrição"; "Trocar o motivo"; "Retirar da lista"; campo "Motivo"; aviso "Hóspede na lista de restrição" (seguido de ": <motivo>" quando o motivo é conhecido); botão "Ver perfil".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektTest`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Motivo inválido antes da rede:** em branco, só espaços ou com mais de 500 caracteres depois de aparado: a tela mostra o erro no campo e não envia; a fachada também recusa (501 caracteres lança antes da rede; 500 passa). Testes na Task 1 (`blankOrTooLongReasonIsRefusedWithoutCallingTheSource`, `reasonLongerThan500IsRefusedBeforeTheNetwork`).
2. **Resultado desconhecido da escrita** (a rede cai depois do envio): a tela não afirma nem sucesso nem falha, relê o perfil e mostra o estado real; com a releitura também falha, o aviso manda fechar e abrir de novo. Teste na Task 1 (`unknownResultRereadsTheProfile`).
3. **Perfil que mudou por baixo** (mesclado ou anonimizado por outro usuário enquanto o diálogo estava aberto): o `409` mostra a mensagem do catálogo, o perfil é relido e as ações somem. Teste na Task 1 (`conflictOnMergedProfileShowsTheCatalogMessageAndRereads`).
4. **"Ver perfil" de dentro de um diálogo com escrita em curso** (check-in confirmando, cadastro de hóspede gravando): o botão fica desabilitado enquanto o diálogo de origem está ocupado, e o diálogo de origem não fecha nem confirma com o perfil aberto por cima. Testes na Task 2 (`viewProfileIsDisabledWhileTheHostDialogIsBusy`).
5. **Sessão sem `guests.profiles.read` ou conexão sem a fonte de hóspedes:** o "Ver perfil" não existe (não aparece desabilitado), e o aviso de restrição do seletor aparece só com o que a busca devolveu. Testes de casca na Task 2 (`viewProfileIsAbsentWithoutProfilesRead`, `viewProfileIsAbsentWithoutTheGuestSource`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-23).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008, o 0010, o 0013 e o 0014 como estão); não muda contrato público, schema nem formato persistido (as duas operações e o `oneOf` já estão no `core` desde a E02; o `GuestPick`, a porta `GuestSource` e o `GuestProfileOpener` são tipos internos do módulo `app`); não toca persistência nem migração; não muda fronteira de módulo ou serviço (nenhum módulo Gradle novo, nenhuma dependência nova entre módulos; o abridor é declarado em `reception` e implementado no `AppRoot`, sem `reception` depender de `guests`); e não traz peça nova de runtime. O `LocalValidationException` é subclasse de `IllegalArgumentException`: quem captura o tipo antigo continua funcionando.
- A `revisor-seguranca` confere esta dispensa contra o diff na revisão final.

---

### Task 1: Lista de restrição no perfil

**Objetivo:** o perfil mostra o aviso do hóspede restrito (motivo e desde quando) e, com a permissão, inclui na lista com motivo, troca o motivo e retira, dentro da trava única de escrita, concluindo também com o resumo do ADR 0010.

**Critérios de aceite:**
- `GuestCurationFacadeTest.reasonLongerThan500IsRefusedBeforeTheNetwork`: o motivo aparado com 501 caracteres lança `IllegalArgumentException` antes da rede, sem o texto na mensagem; com 500, vai.
- `GuestRestrictionStateTest.restrictedProfileShowsTheNoticeWithReasonAndSince`: com `restriction` no perfil, o aviso "Hóspede na lista de restrição: <motivo>" e a linha "Desde <data e hora no fuso do hotel>" aparecem (o fuso vem do `businessDay()` da porta, como nos consentimentos; se a leitura do fuso falha, a linha "Desde" não é mostrada e o aviso fica); sem `restriction`, nada.
- `actionsOnlyWithManagePermissionOnAnActiveProfile`: sem `guests.restrictions.manage`, ou com o perfil `MERGED`/`ANONYMIZED`, nenhuma das três ações existe; o aviso continua.
- `restrictSendsTheTrimmedReasonAndReplacesTheVersion`: "Incluir na lista de restrição" abre o campo "Motivo"; confirmar chama a porta com o motivo aparado; com `GuestWriteResult.Full`, a versão guardada passa a ser a nova (o `ETag` novo vale para a edição seguinte) e o aviso aparece; "Trocar o motivo" faz o mesmo num restrito, com o campo começando vazio; `liftAsksForConfirmationAndClearsTheNotice`: "Retirar da lista" pede a confirmação "Retirar o hóspede da lista de restrição?" e, confirmada, o aviso some.
- `blankOrTooLongReasonIsRefusedWithoutCallingTheSource`: erro no campo ("Informe o motivo." e "O motivo tem no máximo 500 caracteres."), sem chamada.
- `summaryResultConcludesWithoutProfileFields` (critério 3 da etapa): com `GuestWriteResult.Summary`, a ação conclui sem erro, o aviso passa a "Hóspede na lista de restrição" (sem motivo) ou some, conforme o `restricted` do resumo; o `ETag` guardado passa a ser o do resumo; a porta `profile()` **não** é chamada de novo; nenhum campo do `GuestResponse` antigo é reescrito.
- Trava única: `restrictionWriteIsRefusedWhileEditIsOpen`, `editIsBlockedWhileARestrictionWriteIsInFlight`, `profileDoesNotDismissWhileARestrictionWriteIsInFlight`.
- `forbiddenShowsTheCatalogMessage` (403), `conflictOnMergedProfileShowsTheCatalogMessageAndRereads` (409 `GUEST_ALREADY_MERGED`: mensagem do catálogo, perfil relido, ações somem), `unknownResultRereadsTheProfile` (falha de rede: aviso "Não foi possível confirmar a alteração da lista de restrição." e releitura pelo `rereadVersion` antes de soltar a trava).
- `GuestRestrictionSectionTest` (teste de tela): a seção aparece no corpo do perfil, acima das abas, com as etiquetas de teste `guest-restriction-notice`, `guest-restrict`, `guest-restriction-reason`, `guest-restriction-confirm`, `guest-restriction-lift`; `toString` do estado sem o motivo.
- Ao fechar um perfil cuja restrição mudou, `onClosedAfterSave` também é chamado (a busca de quem abriu fica velha).
- Verificação: trio do `core` (`--tests '*GuestCuration*'`), trio do `app` (`--tests '*Guest*'`) e do `demo-seed` (usa o `core`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestCurationFacade.kt`; `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestRestrictionState.kt` novo, `GuestRestrictionSection.kt` novo, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestText.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; testes em `core/src/test/.../facade/` e `app/src/test/.../guests/` (com o `FakeGuestSource`).

**Tamanho:** ~55 min; 8 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aviso de restrição e "Ver perfil" no seletor da recepção

**Objetivo:** o seletor de hóspede do check-in, do walk-in e da nova reserva mostra o aviso do hóspede restrito e abre o perfil completo por "Ver perfil", com o abridor entregue por parâmetro desde o `AppRoot`.

**Critérios de aceite:**
- `GuestPickerPanelTest.restrictedResultShowsTheNotice`: o resultado da busca cujo `GuestResponse` traz `restriction` mostra "Hóspede na lista de restrição: <motivo>" (etiqueta `guest-restricted-<índice>`); os demais, não. O `GuestPick` leva o motivo (`restriction: String?`), e o `toString` continua `GuestPick(***)`. O hóspede já escolhido (titular do walk-in e da nova reserva, principal do check-in) mostra o mesmo aviso ao lado do nome.
- `viewProfileOpensTheProfileOfThatResult`: com o abridor, cada resultado tem "Ver perfil" (etiqueta `guest-view-profile-<índice>`), que chama o abridor com o id daquele hóspede; sem o abridor (`null`), o botão não existe.
- `viewProfileIsDisabledWhileTheHostDialogIsBusy`: com o diálogo de origem ocupado (o mesmo critério que hoje trava a busca: `isLocked()`/`searching`/`creating`), o botão fica desabilitado; com o perfil aberto por cima, "Fechar" e a confirmação do diálogo de origem ficam atrás do perfil (o perfil é um diálogo modal).
- `closingAProfileThatWasSavedRefreshesTheNameSearch`: ao fechar um perfil que salvou (dados ou restrição), a última busca por nome é refeita; se a última busca foi por documento (o número não fica no estado), os resultados são limpos com o aviso "Busque de novo para ver os dados atualizados.".
- Fiação (ADR 0013): `fun interface GuestProfileOpener` no pacote `reception`; o `AppRoot` monta a implementação sobre o `GuestProfileDialog` (com as `permissions` da casca e as peças de arquivo da janela) **só** quando `connection.guestSource()` não é nulo e `guests.profiles.read` está nas permissões, e a entrega por parâmetro até o `GuestPickerPanel`: em `CheckInDialog`, `WalkInDialog` e `NewReservationDialog`, o parâmetro novo entra logo antes do `onClose` (as chamadas com lambda final continuam compilando, inclusive os testes de ataque existentes, que não mudam).
- Testes de casca pelo `AppRoot`, nos dois caminhos: `checkInPickerOpensTheGuestProfile` e `newReservationPickerOpensTheGuestProfile` (o perfil abre com o nome do hóspede e fecha voltando ao diálogo de origem, com o estado dele intacto); `viewProfileIsAbsentWithoutProfilesRead` e `viewProfileIsAbsentWithoutTheGuestSource`.
- Verificação: trio do `app` (`--tests '*GuestPicker*' --tests '*CheckIn*' --tests '*WalkIn*' --tests '*NewReservation*' --tests '*AppRoot*' --tests '*Reception*' --tests '*Reservations*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/reception/` (`ReceptionSource.kt`, `GuestPickerState.kt`, `GuestPickerPanel.kt`, `GuestProfileOpener.kt` novo, `CheckInDialog.kt`, `WalkInDialog.kt`, `ReceptionScreen.kt`); `app/src/main/kotlin/com/zeny/desktop/app/reservations/` (`NewReservationDialog.kt`, `NewReservationHost.kt`); `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../reception/`, `.../reservations/` e `app/src/test/.../app/` (casca).

**Tamanho:** ~60 min; 10 arquivos de produção.

**Depende de:** nenhuma.

### Task 3: Resíduos da E02 e a verificação ao vivo

**Objetivo:** os resíduos Menores que a E02 deixou para esta etapa saem, e uma verificação ao vivo prova a restrição contra o `zeny-front`.

**Critérios de aceite:**
- `GuestDuplicatesStateTest.comparisonShowsTheRestrictionOfEachProfile`: a comparação dos duplicados mostra, para cada perfil, "Hóspede na lista de restrição: <motivo>" quando há; e, quando só o absorvido é restrito, o aviso fixo "A restrição do perfil absorvido passa ao perfil que fica." (a restrição se propaga na mesclagem; nota da E02).
- `localRefusalIsATypedValidationFailure`: a `GuestCurationFacade` lança um tipo próprio, `LocalValidationException` (subclasse de `IllegalArgumentException`, no pacote `core.facade`, mensagem sem dado do hóspede), nas recusas locais (id inválido, campo fora do enum, motivo em branco ou longo, perfil unificado com ele mesmo, sobrevivente sem `ETag`); o `GuestDuplicatesState` e o `GuestRestrictionState` capturam só esse tipo como recusa local definitiva; outra `IllegalArgumentException` segue o caminho de erro genérico (`otherIllegalArgumentIsNotTreatedAsLocalRefusal`).
- `staleComparisonTextIsNotShownWhileTheComparisonIsOpen`: o texto "Compare os perfis de novo" só aparece quando a comparação foi fechada pela falha; `listRereadFailureOffersRetry`: quando a releitura da lista de pares falha, há "Tentar de novo" (etiqueta `guest-duplicates-retry`) que relê.
- As funções de texto de endereço e de preferências deixam de existir em dobro: `GuestDataTab` usa as do `GuestText` (os testes de tela existentes da aba Dados e da comparação continuam verdes, sem mudar).
- `LiveGuestRestrictionCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde da `LiveGuestMergeCheck`): num hóspede criado para isso ("ENSAIO E08"), como Gerente, inclui na lista com motivo pela tela do perfil, vê o aviso; a busca por nome do seletor da recepção devolve o hóspede com o aviso; retira e o aviso some; nada do hóspede vai para a saída além dos ids. O orquestrador roda.
- Verificação: trio do `core` (`--tests '*GuestCuration*'`), trio do `app` (`--tests '*Guest*'`) e do `demo-seed`, verdes; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`GuestCurationFacade.kt`, `LocalValidationException.kt` novo); `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestDuplicatesState.kt`, `GuestDuplicatesDialog.kt`, `GuestRestrictionState.kt`, `GuestText.kt`, `GuestDataTab.kt`); testes em `core/src/test/.../facade/` e `app/src/test/.../guests/` (com a verificação ao vivo).

**Tamanho:** ~50 min; 7 arquivos de produção.

**Depende de:** Task 1 (o `GuestRestrictionState` e os textos do aviso em `GuestText`) e Task 2 (o `restriction` do `GuestPick`, que a verificação ao vivo lê).

## Interfaces

Existentes (E02), consumidas pela Task 1:

```kotlin
// core.facade
class GuestCurationFacade { suspend fun restrict(guestId: String, reason: String): GuestWriteResult
                            suspend fun liftRestriction(guestId: String): GuestWriteResult }
sealed interface GuestWriteResult { val etag: String
    data class Full(val version: GuestVersion); data class Summary(val summary: GuestWriteSummaryResponse, override val etag: String) }
// app.guests.GuestProfileState: tryBeginWrite(), endWrite(), replaceVersion(v), rereadVersion(guestId, onDone)
```

Produzidas pela Task 1:

```kotlin
// app.guests.GuestSource
suspend fun restrictGuest(guestId: String, reason: String): GuestWriteResult
suspend fun liftGuestRestriction(guestId: String): GuestWriteResult
// app.guests
class GuestRestrictionState(/* profile, source, permissions, scope */)   // GuestProfileState.restriction
object GuestText { const val RESTRICTED: String /* "Hóspede na lista de restrição" */
                   fun restricted(reason: String?): String /* com ": <motivo>" quando há */ }
// GuestProfileState: internal fun replaceEtag(etag: String)  — troca só o ETag da versão guardada (resumo do ADR 0010)
```

Produzidas pela Task 2:

```kotlin
// app.reception
data class GuestPick(val id: String, val summary: HolderSummary, val restriction: String? = null)
fun interface GuestProfileOpener {
    /** Mostra o perfil completo de [guestId] por cima do diálogo de origem; [onClose] recebe se o perfil salvou. */
    @Composable fun Profile(guestId: String, onClose: (saved: Boolean) -> Unit)
}
@Composable fun GuestPickerPanel(state: GuestPickerState, profileOpener: GuestProfileOpener? = null)
```

Produzida pela Task 3:

```kotlin
// core.facade
class LocalValidationException(message: String) : IllegalArgumentException(message)
```
