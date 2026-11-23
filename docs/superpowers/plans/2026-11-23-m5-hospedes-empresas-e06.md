# M5 E06 — Dados sensíveis, consentimentos e dados complementares — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o perfil do hóspede ganha a aba Consentimentos (conceder e revogar) e a aba Dados FNRH (raça/cor e deficiência, só de escrita), e a aba Dados passa a editar o endereço, as preferências e a restrição alimentar (esta só com o consentimento ativo), sem apagar o resto do perfil.

**Architecture:** o `core` ganha a `GuestPrivacyFacade` (dados sensíveis, consentimentos e as escolhas de deficiência a partir dos domínios da FNRH) e o `GuestProfileEdit` passa a levar endereço, preferências e restrição alimentar, que o `PUT` deixa de copiar do perfil lido. No `app`, a porta `GuestSource` cresce, o `GuestProfileState` ganha dois estados de aba (`GuestConsentsState` e `GuestSensitiveState`) e uma trava única de escrita: nenhuma escrita de outra aba com a edição aberta, e nenhuma edição com escrita em voo, porque toda escrita do perfil sobe o `ETag`.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, Ktor (pelo `core`), SDK gerado pelo ogen, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E06 — Dados sensíveis, consentimentos e dados complementares" (com "Contexto confirmado", "Restrições e invariantes" e H1); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0007, 0008, 0013 e 0014. Contrato: `api/openapi.yaml` (`recordGuestSensitiveData`, `listGuestConsents`, `grantGuestConsent`, `revokeGuestConsent`, `listFnrhDomainValues`, `updateGuest`). Base: o plano e o código da E01 (`docs/superpowers/plans/2026-11-21-m5-hospedes-empresas-e01.md`).

**Riscos:** autenticação ou autorização (`guests.profiles.manage` para toda escrita; `fnrh.domains.read` para as escolhas da FNRH); dado pessoal ou segredo (raça/cor, deficiência e restrição alimentar são dados sensíveis; endereço é dado pessoal); migração ou escrita destrutiva de dados (o `PUT` troca o perfil inteiro; os dois campos dos dados sensíveis nulos apagam; revogar o consentimento `DIETARY_RESTRICTIONS` apaga a restrição alimentar); concorrência (`If-Match`/`412` na edição contra escritas de outras abas que sobem a versão).

## Fatos do servidor fixado (`8c563cda0575`), conferidos em 2026-11-23

- `PUT …/sensitive-data`: sem `If-Match`; "define o valor" dos dois campos (`raceColor`, `disability`), e os dois nulos apagam. Os valores ficam cifrados e **nunca voltam** pela API: o perfil só traz `hasSensitiveData`. A resposta é o perfil com `ETag`. Exige `guests.profiles.manage`; perfil `MERGED` ou `ANONYMIZED` dá `409 GUEST_ALREADY_MERGED`/`GUEST_ANONYMIZED`.
- `raceColor`: enum fechado `WHITE`, `BLACK`, `BROWN`, `YELLOW`, `INDIGENOUS`, `NOT_DECLARED`. `disability`: código do domínio da FNRH. O servidor o envia à FNRH assim: `NAO` e `NAOINFORMAR` são a própria opção (domínio `disability-options`); qualquer outro é um tipo (domínio `disability-types`: `FISICA`, `AUDITIVA_SURDEZ`, `VISUAL`, `INTELECTUAL`, `MULTIPLA`…) com a opção `SIM`.
- `GET /api/v1/fnrh/domains/{domain}` devolve `[{code, label}]` da semente local (sem Serpro) e exige `fnrh.domains.read`, que o Gerente e a Recepcionista têm (H1 confirmada para os papéis da demo).
- Consentimentos: `purpose` ∈ {`MARKETING`, `DIETARY_RESTRICTIONS`} e `source` ∈ {`IN_PERSON`, `PAPER_FORM`, `PHONE`, `EMAIL`, `WEBSITE`}, enums fechados. Conceder com um ativo da mesma finalidade devolve o ativo (200). Revogar marca a revogação (o registro fica), apaga a restrição alimentar no `DIETARY_RESTRICTIONS` e nunca é recusado pela situação do perfil. As respostas não trazem `ETag`, mas a escrita é no agregado do hóspede.
- `GuestProfileRequest`: `address` (`GuestAddressDto`: `street`, `number`, `complement?`, `district`, `city`, `ibgeCityCode` de 7 dígitos, `state` UF, `postalCode` `\d{5}-?\d{3}`), `preferences` (`GuestPreferencesDto`: `bed`, `floor`, `pillow`, até 60), `dietaryRestrictions` (até 500; sem o consentimento ativo, `422 DIETARY_RESTRICTIONS_REQUIRE_CONSENT`); endereço sem residência no Brasil dá `400 ADDRESS_REQUIRES_BRAZIL_RESIDENCE`. Todos esses códigos já estão no `ErrorCatalog`.

## Global Constraints

- Nada de JSON ou `code` cru na tela; `code` desconhecido mostra o `detail`; `errors[]` vai para o campo (design §6.2).
- Enums deste plano (`raceColor`, `purpose`, `source`, `status`) são fechados no contrato (ADR 0007): valor fora deles na leitura dá `IncompatibleResponse`; na escrita, a fachada converte com `fromSerialOrNull` e lança `IllegalArgumentException` antes da rede.
- Nenhuma operação deste plano declara `Idempotency-Key` nem aprovação: as escritas usam `executor.execute` sem `Intent`, como na E01. O `403` mostra a mensagem do catálogo.
- `ETag`: a edição guarda o lido e o envia no `If-Match`; no `412`, relê e avisa (como na E01). Toda escrita do perfil sobe a versão: a resposta com `ETag` troca a versão guardada; a escrita sem `ETag` (consentimentos) é seguida de uma releitura do perfil.
- Trava única de escrita no perfil: nenhuma escrita de documento, consentimento ou dados sensíveis com a edição dos Dados aberta, e nenhuma edição aberta (nem "Editar" oferecido) com qualquer dessas escritas em voo. O perfil não fecha com escrita em voo.
- Permissões efetivas pelo construtor (ADR 0013): ações de escrita só com `guests.profiles.manage` e o perfil `ACTIVE`; o servidor continua decidindo (`403` tratado).
- LGPD: raça/cor, deficiência, restrição alimentar e endereço nunca vão para log, cache de disco, preferências nem `toString` (tipos de entrada e *state holders* com `toString` sem o dado). Os dados sensíveis só existem no formulário até a gravação terminar; depois dela o formulário se esvazia.
- ADR 0014: o `PUT` do perfil continua mandando todo campo explícito (com o `vip`), e o corpo dos dados sensíveis manda os dois campos sempre (`Option.Some`, `null` quando vazio). "Sem valor" é omitir ou `null`, nunca `""`.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados (`GuestAddressDto`, `GuestPreferencesDto`, `ConsentResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: raça/cor `WHITE` "Branca", `BLACK` "Preta", `BROWN` "Parda", `YELLOW` "Amarela", `INDIGENOUS` "Indígena", `NOT_DECLARED` "Não declarada"; finalidade `MARKETING` "Marketing", `DIETARY_RESTRICTIONS` "Restrições alimentares"; origem `IN_PERSON` "Presencial", `PAPER_FORM` "Formulário em papel", `PHONE` "Telefone", `EMAIL` "E-mail", `WEBSITE` "Site". Abas: "Dados", "Documentos", "Dados FNRH", "Consentimentos".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektTest`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Dados sensíveis com um campo vazio apagam o valor gravado dele.** Os valores nunca voltam, então o formulário começa vazio mesmo com `hasSensitiveData`; gravar só a raça/cor apagaria a deficiência gravada. A tela avisa "Gravar substitui os dois valores; o que ficar em branco é apagado", e gravar os dois vazios com dados gravados pede confirmação de apagar. Testes na Task 1 (`recordSensitiveDataAlwaysSendsBothFields`) e na Task 3 (`savingBothEmptyWithRecordedDataAsksToErase`).
2. **`412` provocado pelo próprio cliente** quando um consentimento ou os dados sensíveis são gravados com a edição aberta, ou a edição abre com essas escritas em voo (o D1 da E01, agora em três abas). Testes na Task 2 (`consentWriteIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAConsentWriteIsInFlight`, `consentWriteRereadsTheProfileETag`) e na Task 3 (`sensitiveWriteIsRefusedWhileEditIsOpen`, `editIsBlockedWhileASensitiveWriteIsInFlight`).
3. **Revogar `DIETARY_RESTRICTIONS` apaga a restrição alimentar.** A confirmação diz isso, e depois da revogação a aba Dados mostra a restrição vazia e o campo travado, sem reenviar o valor antigo num `PUT` seguinte. Teste na Task 2 (`revokingDietaryConsentWarnsAndClearsTheField`).
4. **Endereço parcial ou malformado.** Ou todos os campos obrigatórios do endereço ou nenhum (nenhum = `address` nulo, "Remover endereço"); CEP e código IBGE validados no formato antes de enviar; `errors[]` com `address.<campo>` vai ao campo. Teste na Task 2 (`partialAddressIsNotSentAndPointsToTheMissingFields`, `addressFieldErrorsGoToTheirFields`).
5. **Domínios da FNRH indisponíveis** (`403` sem `fnrh.domains.read`, rede, lista vazia): a aba não quebra; a deficiência vira campo de texto com o código, validado pelo servidor (H1, plano B). Teste na Task 3 (`disabilityFallsBackToTextWhenDomainsFail`).

## Revisão de arquitetura

(preenchida depois da revisão)

---

### Task 1: Dados sensíveis, consentimentos e o `PUT` completo no `core`

**Objetivo:** o `core` expõe as operações de dados sensíveis, consentimentos e escolhas de deficiência, e o `PUT` do perfil envia o endereço, as preferências e a restrição alimentar da edição.

**Critérios de aceite:**
- `GuestPrivacyFacadeTest.recordSensitiveDataAlwaysSendsBothFields`: o corpo do `PUT …/sensitive-data` tem sempre `raceColor` e `disability` (o vazio como `null`), e a resposta vira `GuestVersion` com o `ETag`; sem `ETag`, `IncompatibleResponse`.
- `GuestPrivacyFacadeTest.grantAndRevokeConvertTheEnumsBeforeTheNetwork`: finalidade ou origem fora do enum lança `IllegalArgumentException` sem requisição; as válidas vão no corpo; a lista de consentimentos decodifica os campos de revogação e substituição.
- `GuestPrivacyFacadeTest.disabilityChoicesCombineOptionsAndTypes`: lê `disability-options` e `disability-types` e devolve as opções sem o `SIM`, seguidas dos tipos, na ordem do servidor.
- `GuestProfileFacadeTest.updateSendsAddressPreferencesAndDietaryFromTheEdit` (substitui a parte correspondente de `updateResendsEveryFieldTheFormDoesNotEdit`, que continua provando o `companyId` lido): o `PUT` leva `address`, `preferences` e `dietaryRestrictions` da edição; preferência e restrição em branco vão como `null`; `address = null` vai como `null` explícito; a guarda estática do `GuestProfileRequest` continua verde.
- `toString` de `SensitiveDataInput` e de `GuestProfileEdit` sem o dado (teste).
- Verificação: trio do `core` (`--tests '*Guest*'`) e trio do `app` (`--tests '*Guest*'`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`GuestPrivacyFacade.kt` novo, `GuestProfile.kt`, `GuestsFacade.kt`), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt` (a fachada e o `FNRHApi` nas `SdkApis`); `app/src/main/kotlin/com/zeny/desktop/app/guests/GuestEditState.kt` só para montar o `GuestProfileEdit` novo com os valores lidos (comportamento da tela inalterado); testes em `core/src/test/.../facade/`.

**Tamanho:** ~40 min; 5 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aba Consentimentos e a edição do endereço, das preferências e da restrição alimentar

**Objetivo:** o perfil mostra e altera os consentimentos, e a aba Dados edita o endereço, as preferências e a restrição alimentar (esta só com o consentimento ativo), com a trava única de escrita.

**Critérios de aceite:**
- `GuestConsentsStateTest`: carrega a lista junto com o perfil; conceder (finalidade e origem escolhidas) e revogar (origem escolhida, com confirmação) chamam a porta e, ao terminar, releem a lista e o perfil (`consentWriteRereadsTheProfileETag`: a edição aberta depois salva com o `ETag` relido); sem `guests.profiles.manage` ou com perfil não `ACTIVE`, sem ações; o consentimento revogado mostra quando e por qual origem, e o substituído numa unificação diz isso.
- Trava: `consentWriteIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAConsentWriteIsInFlight` e o perfil sem fechar com a escrita em voo; enquanto qualquer escrita está em voo na aba Dados, o lugar do "Editar" mostra "Aguarde a gravação terminar para editar." (sugestão s1 da E01).
- `revokingDietaryConsentWarnsAndClearsTheField`: a confirmação da revogação de "Restrições alimentares" diz "Revogar apaga as restrições alimentares gravadas."; depois dela, a restrição relida é vazia e o campo fica travado.
- `GuestEditStateTest`: endereço, preferências e restrição editáveis; restrição alimentar só com o consentimento `DIETARY_RESTRICTIONS` ativo (sem ele, o campo travado com "Exige o consentimento \"Restrições alimentares\" ativo."); `partialAddressIsNotSentAndPointsToTheMissingFields`; CEP fora de `\d{5}-?\d{3}` e código IBGE fora de 7 dígitos não são enviados; "Remover endereço" envia `address = null`; `addressFieldErrorsGoToTheirFields` (`errors[]` com `address.postalCode` etc.); `422 DIETARY_RESTRICTIONS_REQUIRE_CONSENT` vai ao campo da restrição; perfil VIP salvo sem mexer no VIP continua enviando `vip = true`.
- Depois de salvar o perfil e fechar o diálogo, a busca da área é refeita e a linha mostra o nome e o VIP novos (m2 da E01; teste do estado da busca ou da tela).
- Verificação: trio do `app` (`--tests '*Guest*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestConsentsState.kt` novo, `GuestConsentsTab.kt` novo, `GuestEditState.kt`, `GuestDataTab.kt`, `GuestText.kt`, `GuestsScreen.kt`, `GuestSearchState.kt`), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt` (a porta sobre as fachadas); testes em `app/src/test/.../guests/` (com o `FakeGuestSource`).

**Tamanho:** ~60 min; 11 arquivos de produção.

**Depende de:** Task 1.

### Task 3: Aba Dados FNRH e a verificação ao vivo da etapa

**Objetivo:** o perfil grava ou apaga os dados sensíveis da FNRH sem nunca mostrá-los, e uma verificação ao vivo prova a etapa contra o `zeny-front`.

**Critérios de aceite:**
- `GuestSensitiveStateTest`: a aba diz "Dados sensíveis gravados" ou "Nenhum dado sensível gravado" pelo `hasSensitiveData`, sem nenhum valor; as escolhas de deficiência vêm de `disabilityChoices()` carregadas ao abrir a aba pela primeira vez, mais "Não informar" (vazio); raça/cor pelos rótulos fixos; gravar envia os dois campos, troca a versão do perfil pela resposta, esvazia o formulário e avisa "Dados sensíveis gravados."; a tela mostra antes de gravar "Gravar substitui os dois valores; o que ficar em branco é apagado."; `savingBothEmptyWithRecordedDataAsksToErase` (confirmação "Apagar os dados sensíveis gravados?"); `disabilityFallsBackToTextWhenDomainsFail` (campo de código, com a recusa do servidor no campo); `sensitiveWriteIsRefusedWhileEditIsOpen` e `editIsBlockedWhileASensitiveWriteIsInFlight`; sem `guests.profiles.manage`, sem formulário; `toString` do estado sem os valores.
- Teste de que, depois de gravar, nenhum texto da tela do perfil nem da busca contém o rótulo gravado (os dados sensíveis não aparecem em nenhuma listagem).
- `LiveGuestPrivacyCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde da `LiveGuestProfileCheck`), contra o `zeny-front`: num hóspede criado para isso e marcado VIP, concede "Restrições alimentares", edita endereço (residência BR), preferências e restrição, salva e relê os três com o VIP mantido; grava raça/cor e deficiência e vê "Dados sensíveis gravados" sem nenhum valor na aba nem na busca; revoga o consentimento e vê a revogação e a restrição vazia. Nada do hóspede vai para a saída do teste além do id.
- Verificação: trio do `app` (`--tests '*Guest*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestSensitiveState.kt` novo, `GuestSensitiveTab.kt` novo, `GuestText.kt`), `ServerConnection.kt`; testes em `app/src/test/.../guests/` e a verificação ao vivo ao lado da `LiveGuestProfileCheck`.

**Tamanho:** ~50 min; 7 arquivos de produção.

**Depende de:** Task 1 e Task 2 (a trava única de escrita e as abas do `GuestProfileState`).

## Interfaces

Produzidas pela Task 1 (`core`, pacote `com.zeny.desktop.core.facade`):

```kotlin
/** Raça/cor (valor serial do enum, ou null) e o código de deficiência da FNRH (ou null). toString sem o dado. */
data class SensitiveDataInput(val raceColor: String?, val disability: String?)

/** Uma escolha de domínio da FNRH. */
data class FnrhChoice(val code: String, val label: String)

class GuestPrivacyFacade internal constructor(/* GuestsApi, FNRHApi, ApiExecutor */) {
    suspend fun recordSensitiveData(guestId: String, input: SensitiveDataInput): GuestVersion
    suspend fun consents(guestId: String): List<ConsentResponse>
    suspend fun grantConsent(guestId: String, purpose: String, source: String): ConsentResponse
    suspend fun revokeConsent(guestId: String, consentId: String, source: String): ConsentResponse
    suspend fun disabilityChoices(): List<FnrhChoice>
}
// ZenyCore: val guestPrivacy: GuestPrivacyFacade

// GuestProfileEdit ganha (sem valor padrão, para nenhum chamador apagar por omissão):
//   val address: GuestAddressDto?, val preferences: GuestPreferencesDto, val dietaryRestrictions: String?
```

Produzidas pela Task 2 (`app`, pacote `com.zeny.desktop.app.guests`):

```kotlin
interface GuestSource {
    // + as da E01
    suspend fun consents(guestId: String): List<ConsentResponse>
    suspend fun grantConsent(guestId: String, purpose: String, source: String): ConsentResponse
    suspend fun revokeConsent(guestId: String, consentId: String, source: String): ConsentResponse
}
enum class GuestTab { DATA, DOCUMENTS, CONSENTS }   // Task 3 acrescenta SENSITIVE ("Dados FNRH") antes de CONSENTS
class GuestProfileState {
    val consents: GuestConsentsState
    val writeBusy: Boolean            // documentos ou consentimentos (Task 3: ou dados sensíveis) em voo
    fun rereadVersion()               // relê o perfil depois de uma escrita sem ETag, sem fechar a edição nem o aviso
}
class GuestConsentsState { val hasActiveDietaryConsent: Boolean; val busy: Boolean }
```

Produzidas pela Task 3: `GuestSource.recordSensitiveData(guestId, input): GuestVersion`, `GuestSource.disabilityChoices(): List<FnrhChoice>`, `GuestProfileState.sensitive: GuestSensitiveState` (com `busy`).
