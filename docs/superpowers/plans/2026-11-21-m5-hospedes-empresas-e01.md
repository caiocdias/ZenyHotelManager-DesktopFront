# M5 E01 — Busca e perfil do hóspede — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área Hóspedes busca por nome ou documento e abre o perfil com as abas Dados (com edição, `genderDescription` e o `vip` preservado) e Documentos (mascarados, com acréscimo, remoção e revelação que não sobrevive à tela); o diálogo de hóspede da M2 abre o mesmo perfil.

**Architecture:** o `core` ganha no `GuestsFacade` a leitura do perfil com o `ETag`, a edição completa com `If-Match` (todo campo do `GuestProfileRequest` explícito, ADR 0014) e as três ações de documento. O `app` ganha a pasta `guests/` com uma porta `GuestSource` sobre a fachada, *state holders* testáveis sem UI e as telas; a área `Area.GUESTS` passa a implementada. O número revelado vive só no *state holder* da aba de documentos e é apagado ao sair dela.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, Ktor (pelo `core`), SDK gerado pelo ogen, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E01 — Busca e perfil do hóspede" (com "Contexto confirmado" e "Restrições e invariantes"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.1, §6.2 e §6.5; ADRs 0008, 0010, 0013 e 0014. Contrato: `api/openapi.yaml` (`getGuest`, `listGuests`, `searchGuestsByDocument`, `updateGuest`, `addGuestDocument`, `removeGuestDocument`, `revealGuestDocument`).

**Riscos:** autenticação ou autorização (ações só com a permissão efetiva; revelar exige `guests.documents.reveal`); dado pessoal ou segredo (número do documento revelado, `genderDescription`); migração ou escrita destrutiva de dados (o `PUT` do perfil troca o perfil inteiro: campo omitido é apagado); concorrência (`If-Match`/`412` na edição).

## Global Constraints

- Nada de JSON ou `code` cru na tela; `code` desconhecido mostra o `detail`; `errors[]` vai para o campo (design §6.2).
- Enum extensível: valor desconhecido aparece como "Outro (`VALOR`)" e nunca falha (`core/types/ExtensibleEnum.kt`).
- Nenhuma operação desta etapa (`updateGuest`, `addGuestDocument`, `removeGuestDocument`, `revealGuestDocument`) declara `Idempotency-Key` nem aprovação no contrato fixado: as escritas usam `executor.execute` sem `Intent`, como `ReservationsFacade.assignRoom`. O `403` mostra a mensagem do catálogo; não há caminho de aprovação nesta etapa.
- `ETag` lido guardado na edição e enviado no `If-Match`; no `412`, recarregar e avisar "alguém alterou este registro". Toda resposta de escrita do perfil traz `ETag` novo, e o estado passa a usar o novo.
- Permissões efetivas da sessão (ADR 0013): o conjunto chega a cada *state holder* pelo construtor (`permissions: Set<String>`); ações só aparecem com a permissão (`guests.profiles.read`, `guests.profiles.manage`, `guests.documents.reveal`), e o servidor continua decidindo (`403` tratado).
- LGPD: o número revelado aparece só na tela que o pediu, some ao sair dela e nunca vai para log, cache, área de transferência automática nem preferências. Nenhum dado de hóspede em log ou cache de disco; `toString` de tipo com dado pessoal não mostra o dado.
- ADR 0014: campo com padrão sempre explícito; o `PUT` reenvia o `vip` lido. "Sem valor" é omitir ou `null`, nunca `""` (entrada estrita do servidor). Data só `YYYY-MM-DD`.
- `409 CONCURRENT_UPDATE`: mensagem do catálogo; o usuário pode tentar de novo.
- Gênero é enum fechado no contrato (ADR 0007): perfil com valor fora dos quatro dá `IncompatibleResponse` na leitura; a fachada converte o `gender` da edição com `fromSerialOrNull` e lança `IllegalArgumentException` antes da rede fora de `FEMALE`, `MALE`, `OTHER` e `NOT_INFORMED`, como já faz com o tipo de documento. "Outro (`VALOR`)" vale só para `x-extensible-enum`; o tipo de documento e o `status` do perfil também são enums fechados e seguem a mesma regra do gênero.
- Escopo da aba Dados nesta etapa: edita nome, nome social, e-mail, telefone, nascimento, nacionalidade, país de residência, gênero, descrição do gênero, observações e `vip`. Endereço, preferências, restrição alimentar e empresa aparecem só para leitura e são reenviados com o valor lido (a edição deles vai para a E06 e a E04, ruling do orquestrador). O cadastro de hóspede continua só no seletor da M2; a área não oferece "Novo hóspede".
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Comandos de verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **O `PUT` apaga o que o formulário não mostra.** Endereço, preferências, `companyId` e `dietaryRestrictions` não são editados nesta etapa, mas o `PUT` troca tudo: a fachada os reenvia com o valor lido. Trocar o país de residência de BR para outro com endereço gravado dá `400 ADDRESS_REQUIRES_BRAZIL_RESIDENCE`: a tela avisa no campo do país antes de enviar e, se a recusa vier, mostra a mensagem do catálogo nesse campo. Testes na Task 1 (`updateResendsEveryFieldTheFormDoesNotEdit`) e na Task 2 (`residenceCountryWarnsWhenAddressIsRecorded`).
2. **Número revelado vazando** por `toString`, mensagem de exceção, log (stdout/stderr), preferências, área de transferência ou arquivo temporário. Testes na Task 1 (`revealedDocumentToStringHidesTheNumber`) e na Task 3 (`revealedNumberIsNeverWrittenToDiskNorLog`).
3. **Perfil `MERGED` ou `ANONYMIZED` aberto pelo id** (o diálogo da M2 ou um link antigo): a tela mostra o estado, não oferece edição nem ações de documento e, no `MERGED`, oferece abrir o sobrevivente (`mergedInto`). Teste na Task 2 (`mergedProfileIsReadOnlyAndPointsToSurvivor`).
4. **`412` ao salvar:** recarrega o perfil, avisa "alguém alterou este registro" e não reenvia sozinho. Teste na Task 2 (`preconditionFailedReloadsAndWarns`).
5. **Busca com entrada curta ou inválida:** nome com menos de 2 caracteres não vai ao servidor e mostra a dica; número de documento inválido mostra a mensagem do `DOCUMENT_NUMBER_INVALID` no campo. Teste na Task 2 (`shortNameIsNotSentAndShowsHint`, `invalidDocumentNumberGoesToTheField`).

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 2), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 2. Rodada 0: bloqueado (I1 intenção e aprovação que o contrato não tem; I2 `ETag` velho depois de mexer em documento; I3 fiação pelo `ServerConnection` e pela M2; I4 corte de escopo sem registro e `ADDRESS_REQUIRES_BRAZIL_RESIDENCE`; I5 log sem teste). Rodada 1: bloqueado (N1 gênero é enum fechado, ADR 0007; N2 `CompositionLocal` contrariava o ADR 0013, item 2). Rodada 2: aprovado com notas.
- **Notas Menores (aplicadas no texto):** S1 parâmetro novo sempre por último e com padrão `null`; S2 Task 3 no limite de 12 arquivos, relatar se passar; S3 o teste de casca cobre também a nova reserva; S4 tipo de documento e `status` também são enums fechados.

---

### Task 1: Perfil, edição e documentos no `core`

**Objetivo:** o `GuestsFacade` lê o perfil com o `ETag`, busca por nome com cursor, edita o perfil inteiro com `If-Match` e todos os campos explícitos, e acrescenta, retira e revela documentos. O catálogo de erros ganha `GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER`.

**Critérios de aceite:**
- Um teste da fachada prova que o `PUT` de um perfil VIP com `edit.vip = true` envia `vip = true`, e que cada campo que o formulário não edita (`address`, `preferences`, `companyId`, `dietaryRestrictions`) vai com o valor lido; um campo opcional limpo (texto em branco) vai como `null` explícito ou ausente, nunca `""`. Conferido por `./gradlew :core:test --tests '*GuestProfileFacade*'`.
- Guarda estática do ADR 0014 (sugestão do testador da M0 E04): um teste compara as propriedades do `GuestProfileRequest` gerado (pelo descritor de serialização) com as que o `update` preenche e falha se alguma ficar `Option.Undefined` — um campo novo no contrato quebra o teste em vez de ser apagado em silêncio. Mesmo filtro.
- O `If-Match` leva o `ETag` lido; leitura, edição, acréscimo e retirada de documento sem `ETag` na resposta viram `IncompatibleResponse`; o `412` chega como erro tipado com a mensagem do catálogo (`PRECONDITION_FAILED`). Mesmo filtro.
- Nenhuma escrita desta etapa envia `Idempotency-Key` (o contrato não a declara nessas operações). Mesmo filtro.
- `genderDescription` vai só como o usuário mandou (a fachada não decide), e o catálogo traduz `GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER` para pt-BR. Conferido por `./gradlew :core:test --tests '*GuestProfileFacade*' --tests '*ErrorCatalog*'`.
- A revelação devolve um tipo cujo `toString` não mostra o número, e o número não aparece em mensagem de erro. Mesmo filtro.
- `./gradlew :core:ktlintCheck :core:detekt` e o trio do `app` (`:app:test --tests '*Guest*'`) verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`GuestsFacade.kt`, um arquivo novo de tipos do perfil se o desenvolvedor preferir), `core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt`; testes em `core/src/test/kotlin/com/zeny/desktop/core/facade/` e `core/src/test/kotlin/com/zeny/desktop/core/error/`.

**Tamanho:** ~45 min; 2–3 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `data class GuestVersion(val guest: GuestResponse, val etag: String)` — `toString` sem dado pessoal.
- `data class GuestProfileEdit(val fullName: String, val socialName: String?, val email: String?, val phone: String?, val birthDate: BusinessDate?, val nationality: String?, val residenceCountry: String?, val gender: String?, val genderDescription: String?, val notes: String?, val vip: Boolean)` — `toString` = `"GuestProfileEdit(***)"`; `gender` é o valor serial do enum (`FEMALE`, `MALE`, `OTHER`, `NOT_INFORMED` ) ou `null`; fora desses, `IllegalArgumentException` antes da rede.
- `data class GuestDocumentInput(val type: String, val number: String, val issuingCountry: String?)` — `toString` sem o número; mesma regra de país do `create` (documentos brasileiros sem país).
- `class RevealedDocument(val documentId: String, val type: String, val issuingCountry: String, val number: String)` — `toString` sem o número.
- Em `GuestsFacade`:
  - `suspend fun profile(id: String): GuestVersion`
  - `suspend fun searchPage(name: String, cursor: String?, limit: Int = 50): Page<GuestResponse>` (`core/http/CursorPager.kt`), nome aparado.
  - `suspend fun update(current: GuestVersion, edit: GuestProfileEdit): GuestVersion` — `If-Match` = `current.etag`; o corpo leva os campos de `edit` e, dos demais, o valor de `current.guest`; texto em branco vira `null`.
  - `suspend fun addDocument(guestId: String, input: GuestDocumentInput): GuestVersion` — o servidor sobe a versão e devolve `ETag` novo.
  - `suspend fun removeDocument(guestId: String, documentId: String): GuestVersion` — idem.
  - `suspend fun revealDocument(guestId: String, documentId: String): RevealedDocument`
  - `searchByName`, `searchByDocument` e `create` existentes continuam com a mesma assinatura.
- Id que não é UUID lança `IllegalArgumentException` antes da rede, sem o id na mensagem (regra atual da fachada). Escritas sem `Intent` (`executor.execute` sem chave).

### Task 2: Área Hóspedes — busca, perfil e aba Dados

**Objetivo:** a área Hóspedes aparece no menu para quem tem `guests.profiles.read`, busca por nome (paginada) ou por documento e lista os resultados com o documento mascarado; abrir um resultado mostra o perfil com as abas Dados e Documentos (a de Documentos, vazia até a Task 3, mostra só a lista mascarada). A aba Dados mostra o perfil (endereço, preferências, restrição alimentar e empresa só para leitura) e, com `guests.profiles.manage`, edita os campos listados nos Global Constraints, inclusive o `vip`: `genderDescription` visível e exigido só com o gênero `OTHER`; ao trocar o gênero de `OTHER` para outro, o campo some e a tela avisa que a descrição será apagada. Com endereço gravado, trocar o país de residência de BR para outro mostra o aviso no campo antes de enviar.

**Critérios de aceite:**
- Teste do *state holder* da busca: resultados mostram só o `maskedNumber`; nome com menos de 2 caracteres não chama a fonte e mostra dica; `DOCUMENT_NUMBER_INVALID` vai para o campo do número. `./gradlew :app:test --tests '*GuestSearchState*'`.
- Teste do *state holder* da edição: `genderDescription` só com `OTHER` (exigida, até 100 caracteres); trocar de `OTHER` para outro gênero esconde o campo, mostra o aviso e envia `genderDescription = null`; a recusa `GENDER_DESCRIPTION_REQUIRES_OTHER_GENDER` aparece em pt-BR, sem `code` cru; `412` recarrega e avisa; `403` mostra a mensagem do catálogo; um perfil VIP salvo sem mexer no VIP envia `vip = true`; `residenceCountryWarnsWhenAddressIsRecorded`; o `toString` do estado não mostra a descrição, e o teste captura stdout/stderr durante editar e salvar e confere que a descrição não aparece. `./gradlew :app:test --tests '*GuestEditState*'`.
- Teste do perfil: `MERGED`/`ANONYMIZED` sem edição nem ações, `MERGED` oferece abrir `mergedInto`; sem `guests.profiles.manage`, sem botão de editar; a versão guardada é trocada pela de toda escrita. `./gradlew :app:test --tests '*GuestProfileState*'`.
- `Area.GUESTS` em `IMPLEMENTED_AREAS`; conexão sem `guestSource()` (as falsas dos testes) mostra um aviso no lugar da área, sem falhar — os testes de casca que usam `Area.GUESTS` como "outra área" (`ReservationsShellAtaqueTest`, `RoomMapShellAtaqueTest`, `RoomMapShellTest`) e o `AreasTest` continuam verdes ou são ajustados (os de ataque, pelo testador: o desenvolvedor relata no relatório). `./gradlew :app:test --tests '*Area*' --tests '*Shell*'`; `:app:ktlintCheck :app:detekt` verdes.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (novo: fonte, *state holders*, telas e textos), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt` (`fun guestSource(): GuestSource? = null` na interface, implementado em `CoreConnection`, no padrão das outras fontes), `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`, `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (o `Area.GUESTS ->`); testes em `app/src/test/kotlin/com/zeny/desktop/app/guests/` e os do menu.

**Tamanho:** ~60 min; 10–12 arquivos de produção.

**Depende de:** Task 1.

**Interfaces:**
- Consome da Task 1: `GuestVersion`, `GuestProfileEdit`, `GuestsFacade.profile/searchPage/searchByDocument/update`.
- Produz:
  - `interface GuestSource` em `app/guests/GuestSource.kt`, com `searchByName(name: String, cursor: String?): Page<GuestResponse>`, `searchByDocument(type: String, number: String, issuingCountry: String?): List<GuestResponse>`, `profile(id: String): GuestVersion`, `update(current: GuestVersion, edit: GuestProfileEdit): GuestVersion`; `ServerConnection.guestSource(): GuestSource?`, implementado em `CoreConnection` sobre o `GuestsFacade`.
  - `class GuestProfileState(source: GuestSource, guestId: String, permissions: Set<String>, scope: CoroutineScope)` — carrega pelo id, guarda o `GuestVersion`, `reload()`, `replaceVersion(v: GuestVersion)` (toda escrita troca a versão guardada), a aba selecionada e `close()`; a Task 3 estende com a aba de documentos.
  - `class GuestSearchState(source: GuestSource, permissions: Set<String>, scope: CoroutineScope)` e `class GuestEditState(...)` com `permissions` também pelo construtor.
  - `@Composable fun GuestProfileDialog(source: GuestSource, guestId: String, permissions: Set<String>, onClose: () -> Unit)`, usado pela área e, na Task 3, pelo seletor da M2.

### Task 3: Aba Documentos com revelação e o perfil a partir da M2

**Objetivo:** a aba Documentos lista os documentos mascarados e, com `guests.profiles.manage`, acrescenta e retira; com `guests.documents.reveal`, "Revelar" mostra o número só naquela aba, com o aviso "Este acesso fica registrado na trilha de auditoria". O número some ao trocar de aba, ao fechar o perfil, ao ocultar e quando o *state holder* é fechado; nunca vai para a área de transferência (o código de `app/guests/` não usa a área de transferência). O `GuestPickerPanel` da M2 ganha "Ver perfil" em cada resultado, que abre o `GuestProfileDialog`. O acesso chega **por parâmetro** (ADR 0013, item 2): `GuestPickerPanel(state, profileOpener: GuestProfileOpener? = null)`, e os três diálogos que o mostram (`CheckInDialog`, `WalkInDialog`, `NewReservationDialog`, este pelo `NewReservationHost`) ganham o mesmo parâmetro opcional e o repassam. O parâmetro novo entra sempre por último, com padrão `null`, em `GuestPickerPanel`, `CheckInDialog`, `WalkInDialog`, `NewReservationDialog` e `ReceptionScreen`, para as chamadas por posição dos testes atuais continuarem valendo; se passar de 12 arquivos de produção, o desenvolvedor relata em vez de seguir. Quem monta os diálogos (`ReceptionScreen` e o `AppRoot`, onde estão a conexão e o conjunto de permissões da sessão) constrói o `GuestProfileOpener` com `connection.guestSource()` só quando ela existe e a sessão tem `guests.profiles.read`; sem ele, o botão não aparece. O `GuestPickerState` e os estados que o montam (`CheckInState`, `WalkInState`, `NewReservationState`) não mudam. Uma verificação ao vivo (`LiveGuestProfileCheck`, opt-in `ZENY_LIVE_GUESTS=1`) percorre o fluxo contra o `zeny-front`.

**Critérios de aceite:**
- Teste do *state holder* (`GuestDocumentsState`): revelar mostra o número; trocar de aba, fechar ou ocultar o apaga (o estado não guarda mais referência ao número; `toString` nunca o mostra); acrescentar e retirar recarregam a lista mascarada e trocam a versão do `GuestProfileState` pela devolvida — depois de acrescentar um documento, a próxima edição envia no `If-Match` o `ETag` novo; erros do catálogo em pt-BR (`DOCUMENT_ALREADY_RECORDED`, `GUEST_DOCUMENT_NOT_FOUND`, `403`). `./gradlew :app:test --tests '*GuestDocumentsState*'`.
- Teste de disco e log (`revealedNumberIsNeverWrittenToDiskNorLog`), no molde do `core/src/test/.../TokenLeakTest.kt` e com as preferências e o `java.io.tmpdir` isolados do `app/build.gradle.kts`: captura stdout e stderr ao revelar, ocultar e fechar; depois, nem a saída capturada nem nenhum arquivo regular sob esses diretórios ou sob o diretório de trabalho do teste contém o número. `./gradlew :app:test --tests '*GuestDocumentsDisk*'`.
- Nenhum uso de área de transferência em `app/guests/`: `! grep -rnE 'Clipboard' app/src/main/kotlin/com/zeny/desktop/app/guests`.
- O `GuestPickerPanel` mostra "Ver perfil" só com `profileOpener` não nulo e abre o perfil do hóspede da linha; os testes atuais do seletor continuam verdes sem mudança. `./gradlew :app:test --tests '*GuestPicker*'`.
- Teste de casca, no molde do `ReceptionShellTest`: pelo `AppRoot`, com uma conexão falsa que tem `guestSource()` e uma sessão com `guests.profiles.read`, o seletor do check-in e o da nova reserva (pelo `NewReservationHost`) mostram "Ver perfil" e abrem o perfil; sem `guests.profiles.read`, ou sem `guestSource()`, não mostram. `./gradlew :app:test --tests '*GuestProfileShell*'`.
- `LiveGuestProfileCheck` (pulada sem o opt-in, como as outras `Live*Check`; o opt-in entra no `outputs.upToDateWhen` do `app/build.gradle.kts`): com o usuário `ZENY_LIVE_VIEWER_*` (se ele não tiver `guests.documents.reveal` ou `guests.profiles.manage`, com `ZENY_LIVE_ADMIN_*` para essas ações), cria um hóspede próprio de verificação com dados fictícios (nome "Hóspede Verificação E01" e CPF válido gerado por execução; cada execução deixa um hóspede no `zeny-front`, porque o contrato não apaga), busca por nome e por documento, confere que a tela mostra só o mascarado, revela, confere o número na tela e que ele some ao trocar de aba, grava gênero `OTHER` com descrição e relê, e salva capturas em `app/build/live/`. Imprime o id do hóspede e do documento para o orquestrador conferir a trilha por `curl` em `GET /api/v1/audit-entries` como administrador. Conferida por `(set -a; . <live-secrets.env>; set +a; ZENY_LIVE_GUESTS=1 timeout 1200 ./gradlew :app:test --tests '*LiveGuestProfileCheck' --rerun)`, que o orquestrador roda (o desenvolvedor só a compila e confere que ela pula sem o opt-in).
- `:app:ktlintCheck :app:detekt` verdes.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (aba, estado de documentos e `GuestProfileOpener`; a `GuestSource` e a implementação dela ganham as três ações), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt` (se a implementação da fonte estiver nele), `app/src/main/kotlin/com/zeny/desktop/app/reception/` (`GuestPickerPanel.kt`, `CheckInDialog.kt`, `WalkInDialog.kt`, `ReceptionScreen.kt`), `app/src/main/kotlin/com/zeny/desktop/app/reservations/` (`NewReservationDialog.kt`, `NewReservationHost.kt`), `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (construir o `GuestProfileOpener` e repassá-lo), `app/build.gradle.kts` (só o opt-in); testes em `app/src/test/kotlin/com/zeny/desktop/app/guests/` e `app/src/test/kotlin/com/zeny/desktop/app/reception/`.

**Tamanho:** ~60 min; 11–12 arquivos de produção (a maioria das mudanças na recepção e nas reservas é só repassar um parâmetro).

**Depende de:** Task 1 e Task 2.

**Interfaces:**
- Consome: `GuestDocumentInput`, `RevealedDocument`, `GuestsFacade.addDocument/removeDocument/revealDocument` (Task 1); `GuestSource`, `ServerConnection.guestSource()`, `GuestProfileState.replaceVersion` e `GuestProfileDialog` (Task 2).
- Produz: `GuestSource.addDocument(guestId: String, input: GuestDocumentInput): GuestVersion`, `removeDocument(guestId: String, documentId: String): GuestVersion`, `revealDocument(guestId: String, documentId: String): RevealedDocument`; `class GuestDocumentsState(profile: GuestProfileState, source: GuestSource, permissions: Set<String>, scope: CoroutineScope)` com `reveal(documentId)`, `hide()`, `add(...)`, `remove(documentId)` e `close()`; `class GuestProfileOpener(val source: GuestSource, val permissions: Set<String>)` e o parâmetro `profileOpener: GuestProfileOpener? = null` em `GuestPickerPanel`, `CheckInDialog`, `WalkInDialog` e `NewReservationDialog`. A E06 acrescenta as abas seguintes ao `GuestProfileState`.

> **Ruling durante a execução (2026-11-21):** a parte "Ver perfil no `GuestPickerPanel` da M2" da Task 3 (o `GuestProfileOpener` nos três diálogos, no `ReceptionScreen`, no `NewReservationHost` e no `AppRoot`, e o teste `*GuestProfileShell*`) foi movida para a **E02**: a Task 3 chegou a 10 arquivos de produção sem ela, e ela pedia mais 7. A E02 já mexe no mesmo diálogo para o aviso de restrição. Em `WalkInDialog` e `NewReservationDialog` o parâmetro não pode ir por último (há chamadas com lambda final para o `onClose`); ele entra logo antes do `onClose`. O critério correspondente está na E02 do roadmap.
