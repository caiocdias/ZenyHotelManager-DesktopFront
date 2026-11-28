# M7 E06 — Dados e parâmetros do hotel — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o administrador edita pelo app, na área "Gestão", os dados do hotel (com o logotipo enviado como arquivo), as políticas (check-in, check-out, early, late, faixas de criança, textos), os parâmetros operacionais e as taxas, com `If-Match` e o `412` tratado; o topo do app mostra o logotipo.

**Architecture:** uma fachada nova no `core`, `HotelSettingsFacade`, é a única porta para `/hotel`, `/hotel/operational-settings`, `/hotel/policies`, `/hotel/tax-settings` e para o logotipo em `/files` (finalidade `hotel.logo`); toda leitura devolve o valor com o `ETag`, e toda alteração manda o `If-Match` e devolve a nova versão. No `app`, a área `Area.MANAGEMENT` ("Gestão") passa a ser implementada, com a seção "Hotel" em quatro abas (Dados, Políticas, Parâmetros, Taxas), cada aba com um state holder no padrão `*Source`/`*State`/`*Screen`/`*Text` das áreas existentes. A casca lê o `logoFileId` junto com o nome do hotel e mostra a imagem no topo. As próximas etapas do recorte (E01, E02, E03, E05, E07) acrescentam seções à mesma área.

**Tech Stack:** Kotlin, Compose Multiplatform (desktop), Ktor (engine `Java`), SDK gerado (`sdk`), JUnit 5, Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E06 — Dados e parâmetros do hotel" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7; ADR 0008 (fronteira `core`/`sdk`), ADR 0013 (fonte única de permissões), ADR 0014 e ADR 0016 (alteração reenvia o valor lido). Contrato: `api/openapi.yaml`, operações `getHotel`/`updateHotel`, `getHotelOperationalSettings`/`updateHotelOperationalSettings`, `getHotelPolicies`/`updateHotelPolicies`, `getHotelTaxSettings`/`updateHotelTaxSettings`, `uploadFile`, `getFileDownloadUrl`; schemas `HotelRequest`, `HotelResponse`, `AddressDto`, `OperationalSettingsDto`, `PolicySettingsDto`, `EarlyLateDto`, `ChildAgeBandDto`, `TaxSettingsDto`.

**Riscos:** parsing de entrada externa não confiável (o arquivo de imagem escolhido no disco para o logotipo e os bytes do logotipo baixados do armazenamento, decodificados no topo de toda sessão); cálculo de valor monetário (taxa de serviço, ISS e taxa de turismo por pessoa-noite, e o preço do early e do late: texto da tela ↔ decimal do contrato, sem perda nem troca de escala entre percentual e fração); autenticação ou autorização (a abertura da "Gestão" e da seção "Hotel" por permissão, a edição só com `hotel.settings.manage`) e concorrência (duas edições do mesmo recurso, com o `412`) — acrescentados pela revisão final.

## Fatos do código, conferidos em 2026-11-28

- `HotelFacade` (`core/.../facade/Facades.kt:76`) só lê `getHotel` (nome e `configured`) e a data operacional; `HotelInfo(tradeName, configured)` alimenta `ShellState.readHotelName()` (`app/.../shell/ShellState.kt:254`), que mostra o nome no `TopBar` (`ShellScreen.kt:64`). Falha na leitura vira "nome desconhecido", sem derrubar a casca.
- `Area.MANAGEMENT` ("gestao", "Gestão") existe em `app/.../shell/Areas.kt` com `iam.users.manage`, `iam.roles.manage`, `hotel.settings.manage`, `rates.plans.manage`, mas não está em `IMPLEMENTED_AREAS`, e `AreaContent` (`AppRoot.kt:342`) cai no `else -> EmptyState`.
- Padrão de versão: `ReservationsFacade.reservationVersion` lê `response.etag` e, sem ele, lança `ApiError.IncompatibleResponse`; `ApiError.PreconditionFailed` é o `412` ("Alguém alterou este registro. Recarregue e tente de novo."), tratado nos states (`OutOfOrderFormState`, `TraceFormState`, `FolioAccountFormState`).
- Upload e download de imagem: `ChecklistsFacade.uploadPhoto` (multipart com nome fixo, `clientFileId`, teto antes da rede) e `downloadPhoto` (`downloadSignedOrDirect` com o `storage` do `ZenyCore`, teto de bytes, sem URL nem token em mensagem); no `app`, `files/SafeFileRead.kt` (`readSafely`) e `files/ImageDecode.kt` (`decodeImage`, com teto de lado e de pixels).
- Servidor (só leitura, `HotelFilePurposes.kt`): `hotel.logo` aceita PNG, JPEG e WEBP até 2 MB, upload com `hotel.settings.manage` e download com `hotel.settings.read`, não sensível.
- A cotação de early do check-in (M2) vem do servidor (`ReceptionSource.earlyLateQuote` → `core.reservations.earlyLateQuote`), pedida a cada abertura do diálogo: o front não guarda a política.
- `docs/demo/roteiro-inauguracao.md`, seção "4. Cadastros iniciais", linha "Dados do hotel": "tela da etapa E06 do recorte (quando concluída) ou carga inicial (E17)".

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru na tela (enum mostrado por rótulo em pt-BR, com o valor desconhecido mostrado como "Outro (<valor>)" e preservado); `ETag` e `If-Match` com `412` tratado; permissões efetivas da sessão (ADR 0013), com o servidor decidindo e o `403` tratado.
- Permissões: `Area.MANAGEMENT` mantém o conjunto atual, só de permissões de gestão (leitura nunca abre a "Gestão", decisão fixada por `AreasAtaqueTest.readPermissionsNeverOpenManagement`); dentro dela, a seção "Hotel" aparece com `hotel.settings.read`; editar e enviar o logotipo exigem `hotel.settings.manage` (sem ela, as abas ficam só leitura, sem botão de salvar). O logotipo do topo aparece para quem tem `hotel.settings.read` (a permissão de download do `hotel.logo`). Corrigido na execução da Task 1 (ruling do orquestrador).
- Alteração por substituição (ADR 0016): todo campo que a tela não edita vai com o valor lido da mesma versão; campo opcional apagado vai `null` explícito, nunca `""`.
- `412`: a mensagem de `ApiError.PreconditionFailed` e a ação "Recarregar", que relê o recurso (nova versão) e descarta a edição; nenhuma regravação automática.
- Recusa do servidor (`400` com `errors[]`, `422 LOGO_FILE_INVALID`, `INVALID_TIMEZONE`, `CHECK_TIMES_INCOHERENT` etc.): a mensagem do catálogo de erros do `core` e, quando há campo em `errors[]`, o erro no campo correspondente; o formulário mantém o que foi digitado.
- Logotipo: só `png`, `jpg`, `jpeg` e `webp`, até 2 MB, conferidos pelo `readSafely` antes da rede; o multipart leva `logotipo.<extensão>`, nunca o nome do arquivo do usuário; o download tem teto de 4 MB e a imagem passa pelo `decodeImage`; imagem ilegível ou acima do teto não aparece e não derruba o topo. A URL assinada, a assinatura e o `token` nunca vão a log, mensagem nem disco.
- Horários: `HH:mm` (sem segundos) na tela e no contrato (`time-local`).
- Valores: percentuais da tela em pt-BR com vírgula (`10` ou `10,5` → o decimal do contrato na mesma escala que a leitura devolve; a escala — fração `0.10` ou percentual `10` — é conferida no contrato e no servidor só leitura antes de codificar e fixada num teste); dinheiro em reais com vírgula; nada de `Double` no caminho do valor (só `BigDecimal` ou o `Money` existente).
- Fora de escopo: avanço da data operacional.
- Nenhuma dependência nova. Verificação rápida: `timeout 1200 ./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`); doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- UI e docs em pt-BR; código e identificadores em inglês. O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.
- Arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `tests/*_ataque.sh`) só o testador altera; o desenvolvedor para com DONE_WITH_CONCERNS se precisar mexer num deles.

## Review Focus

1. **Hotel ainda não configurado** (`configured = false`, só o fuso preenchido): a aba Dados abre com os campos vazios e o fuso lido, e salvar manda o fuso lido; o topo mostra "hotel não configurado" e nenhum logotipo. Teste na Task 1 (`unconfiguredHotelOpensEmptyWithTheReadTimezone`).
2. **Logotipo inválido ou ausente no topo** (`logoFileId` nulo, download `404`, bytes que não são imagem, imagem acima do teto, usuário sem `hotel.settings.read`): o topo mostra só o nome, sem erro e sem travar a casca. Teste na Task 1 (`topBarShowsNoLogoWhenItCannotBeRead`).
3. **Duas pessoas editando a mesma política**: o segundo `PUT` recebe `412`, a tela mostra a mensagem e "Recarregar", e a edição não é regravada sozinha. Testes nas Tasks 1, 2 e 3 (`preconditionFailedOffersReload` em cada state).
4. **Percentual digitado com vírgula, com `%`, vazio ou fora da faixa** (`10,5`, `10%`, ``, `150`): `10,5` e `10%` viram o mesmo decimal; vazio na taxa de turismo é "não cobrada" (`null`); vazio no ISS ou na taxa de serviço é erro local; fora da faixa vai ao servidor e a recusa aparece no campo. Teste na Task 3 (`percentInputRoundTripsWithoutScaleChange`).
5. **Faixas de criança editadas fora de ordem ou com buraco** (0–5, 7–11): a tela não reordena nem corrige sozinha; manda o que foi digitado e mostra a recusa `CHILD_AGES_INVALID` no campo. Teste na Task 2 (`childAgeBandsAreSentAsTypedAndRefusalIsShown`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-28).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0008 — a fachada nova fica no `core`, única porta para o `sdk` —, o 0013, o 0014 e o 0016; não há `ARCHITECTURE.md`); não quebra contrato público (só consome operações que já existem no contrato fixado; nada persistido no front muda); não toca migração; não muda fronteira de módulo (fachada no `core`, telas no `app`, como nas áreas anteriores; a área "Gestão" já existia no enum); não traz peça nova de runtime nem dependência.

---

### Task 1: Dados do hotel, logotipo e a área "Gestão"

**Objetivo:** a área "Gestão" passa a existir no app com a seção "Hotel"; a aba "Dados" lê e edita os dados do hotel (nome fantasia, razão social, CNPJ, Cadastur, inscrição municipal, regime tributário, fuso e endereço), envia o logotipo escolhido no disco e o grava no hotel; o topo do app mostra o logotipo, relido ao salvar e ao recarregar a casca.

**Critérios de aceite:**
- `HotelSettingsFacadeTest` (`core/src/test/.../facade/`, com o `MockEngine` dos testes de fachada existentes):
  - `hotelReadCarriesTheEtag`: `hotel()` devolve o `HotelResponse` e o `ETag`; resposta sem `ETag` → `ApiError.IncompatibleResponse`;
  - `updateHotelSendsIfMatchAndEveryField`: `updateHotel` manda `If-Match` com o `ETag` lido e todos os campos de `HotelRequest`, com os opcionais vazios como `null` explícito (nunca `""`) e o `logoFileId` lido quando a tela não trocou o logotipo;
  - `updateHotelPreconditionFailed`: `412` → `ApiError.PreconditionFailed`;
  - `uploadLogoChecksBeforeTheNetwork`: extensão fora de `png`/`jpg`/`jpeg`/`webp` ou acima de 2 MB → `LocalValidationException` sem requisição; válido → multipart com `purpose=hotel.logo`, `clientFileId` e nome `logotipo.<extensão>`, devolvendo o id;
  - `downloadLogoHasACapAndNoUrlInErrors`: corpo acima de 4 MB → `IncompatibleResponse`; nenhuma mensagem nem causa contém a URL assinada ou o `token`.
- `HotelDataStateTest` (`app/src/test/.../management/`), com um `HotelSettingsSource` falso:
  - `unconfiguredHotelOpensEmptyWithTheReadTimezone` (Review Focus 1);
  - `savingSendsTheReadVersionAndShowsTheNewOne`: salvar manda o `ETag` lido; a resposta vira a nova versão;
  - `preconditionFailedOffersReload` (Review Focus 3): `412` mostra a mensagem do `PreconditionFailed` e "Recarregar"; recarregar relê e troca a versão; a edição não é reenviada;
  - `serverRefusalKeepsTheFormAndMarksTheField`: `400 VALIDATION_FAILED` com `cnpj` em `errors[]` marca o campo CNPJ e mantém o que foi digitado;
  - `readOnlyWithoutManagePermission`: sem `hotel.settings.manage`, não há salvar nem envio de logotipo;
  - `chosenLogoIsUploadedThenSavedWithTheHotel`: arquivo escolhido → `uploadLogo` → o id vai no `logoFileId` do próximo salvar; recusa do `readSafely` mostra a mensagem em pt-BR sem chamar o servidor.
- `ShellStateTest` (ou o teste existente da casca): `topBarShowsTheLogoAfterReload` (com `logoFileId` e bytes de imagem válidos, a casca expõe a imagem; depois de salvar um logotipo novo pela aba Dados ou de `reload()`, expõe a nova) e `topBarShowsNoLogoWhenItCannotBeRead` (Review Focus 2).
- `AreasTest` (existente): `Area.MANAGEMENT` está em `IMPLEMENTED_AREAS`, com o mesmo conjunto de permissões de antes (só `hotel.settings.read` não a abre).
- Verificação da tarefa: os trios da verificação rápida para `core` (`*HotelSettingsFacade*`, `*Facades*`) e `app` (`*HotelData*`, `*Shell*`, `*Areas*`, `*AppRoot*`), e `:demo-seed:compileKotlin :demo-seed:ktlintCheck :demo-seed:detekt` se `HotelFacade`/`HotelInfo` mudarem de forma.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`HotelSettingsFacade.kt`, novo; `Facades.kt`, `HotelInfo` ganha `logoFileId: String?`), `core/.../ZenyCore.kt` (expõe `hotelSettings`); `app/src/main/kotlin/com/zeny/desktop/app/management/` (novo: `ManagementArea.kt` com a seção "Hotel" e as abas, `HotelSettingsSource.kt`, `HotelDataState.kt`, `HotelDataScreen.kt`, `HotelSettingsText.kt`), `app/.../session/ServerConnection.kt` (implementa a `HotelSettingsSource` e o logotipo do topo), `app/.../shell/` (`Areas.kt`, `ShellState.kt`, `ShellScreen.kt`), `app/.../AppRoot.kt` (`Area.MANAGEMENT -> ManagementArea(...)`, com o aviso à casca para reler o topo ao salvar); testes em `core/src/test/.../facade/` e `app/src/test/.../{management,shell}/`.

**Tamanho:** ~60 min; 11 arquivos de produção.

**Depende de:** nenhuma.

**Interfaces (produz, para as Tasks 2 e 3):**
- `core`: `data class HotelVersion<T>(val value: T, val etag: String)`; em `HotelSettingsFacade`: `suspend fun hotel(): HotelVersion<HotelResponse>`, `suspend fun updateHotel(input: HotelInput, etag: String): HotelVersion<HotelResponse>`, `suspend fun uploadLogo(input: LogoUpload, clientFileId: String): String`, `suspend fun downloadLogo(fileId: String): ByteArray`, e o mesmo par ler/alterar para os outros três recursos: `operationalSettings()`/`updateOperationalSettings(value: OperationalSettingsDto, etag: String)`, `policies()`/`updatePolicies(value: PolicySettingsDto, etag: String)`, `taxSettings()`/`updateTaxSettings(value: TaxSettingsDto, etag: String)`, todos devolvendo `HotelVersion<…>` (a Task 1 já cria os seis métodos dos outros recursos, que são passagem direta com o `ETag`; as Tasks 2 e 3 só os consomem e testam). `ZenyCore.hotelSettings: HotelSettingsFacade`.
- `app`: `interface HotelSettingsSource` com os mesmos métodos (implementada pela `ServerConnection`); `@Composable fun ManagementArea(connection: ServerConnection, sessionId: String?, permissions: Set<String>, onHotelChanged: () -> Unit)`, com as abas "Dados", "Políticas", "Parâmetros" e "Taxas" (as duas últimas e "Políticas" com `EmptyState` até as Tasks 2 e 3); um helper de 412/recusa/só-leitura reaproveitável pelos states das abas, no mesmo pacote.

### Task 2: Políticas do hotel

**Objetivo:** a aba "Políticas" lê e edita a política inteira: horários de check-in e check-out, janela de arrumação, early check-in e late check-out (horário limite e preço, cada um ligável ou desligado), idade limite e faixas etárias de criança (acrescentar, editar e remover faixas), texto da estadia e texto adicional das confirmações.

**Critérios de aceite:**
- `HotelSettingsFacadeTest.updatePoliciesSendsIfMatchAndTheWholePolicy`: `updatePolicies` manda `If-Match` e o `PolicySettingsDto` inteiro; early ou late desligado vai `null` explícito; `412` → `PreconditionFailed`.
- `HotelPoliciesStateTest` (`app/src/test/.../management/`):
  - `checkInTimeChangeIsSentAsHourMinute`: trocar o check-in de `14:00` para `13:00` manda `checkInTime` `13:00` (sem segundos) com o resto da política lida; horário digitado inválido (`25:00`, `1300`, `13:00:30`) é erro local, sem requisição;
  - `earlyAndLateCanBeTurnedOffAndOn`: desligar o early manda `earlyCheckIn = null`; ligar exige horário e preço;
  - `feeInputUsesBrazilianDecimal`: `50,00` → `"50.00"` no `fee`, sem `Double`;
  - `childAgeBandsAreSentAsTypedAndRefusalIsShown` (Review Focus 5);
  - `preconditionFailedOffersReload` (Review Focus 3);
  - `serverRefusalShowsTheMessage`: `400 CHECK_TIMES_INCOHERENT`, `CLEANING_WINDOW_TOO_LONG` e `EARLY_CHECK_IN_INVALID` mostram a mensagem em pt-BR do catálogo (os códigos que faltarem no `ErrorCatalog` do `core` entram nele).
- A cotação de early do check-in (M2) segue pedida ao servidor a cada abertura do diálogo, sem cache: teste existente de `CheckInState` citado no relatório, ou um novo `earlyQuoteIsReadOnEveryOpening` se não houver.
- Verificação da tarefa: os trios para `core` (`*HotelSettingsFacade*`, `*ErrorCatalog*`) e `app` (`*HotelPolicies*`, `*CheckIn*`).

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (`HotelPoliciesState.kt`, `HotelPoliciesScreen.kt`, novos; `ManagementArea.kt` e `HotelSettingsText.kt`), `core/.../error/ErrorCatalog.kt` (códigos das políticas, se faltarem); testes em `app/src/test/.../management/` e `core/src/test/.../facade/`.

**Tamanho:** ~45 min; 4 arquivos de produção.

**Depende de:** Task 1 (`HotelSettingsFacade`, `HotelSettingsSource`, `ManagementArea` e o helper de 412).

### Task 3: Parâmetros operacionais, taxas e o roteiro de inauguração

**Objetivo:** a aba "Parâmetros" edita o horário do fechamento do dia, a retenção de achados e perdidos (dias), o aviso e a expiração da pré-reserva (horas); a aba "Taxas" edita a taxa de serviço padrão, o ISS e a taxa de turismo por pessoa-noite (vazia = não cobrada); o roteiro de inauguração aponta a tela real dos dados do hotel.

**Critérios de aceite:**
- `HotelSettingsFacadeTest.updateOperationalSettingsAndTaxesSendIfMatch`: os dois `update…` mandam `If-Match` e o DTO inteiro; `tourismFeePerPersonNight` vazio vai `null` explícito; `412` → `PreconditionFailed`.
- `HotelOperationalStateTest`: `endOfDayTimeIsSentAsHourMinute` (com o aviso na tela de que o horário do fechamento muda quando o dia fecha sozinho); números inteiros inválidos (`-1`, `abc`, vazio) são erro local; `OPERATIONAL_SETTING_INVALID` com o campo em `errors[]` marca o campo; `preconditionFailedOffersReload`.
- `HotelTaxStateTest`: `percentInputRoundTripsWithoutScaleChange` (Review Focus 4), com a escala do contrato fixada no teste (leitura → tela → envio sem mudar o valor); `SERVICE_CHARGE_RATE_INVALID`, `ISS_RATE_INVALID` e `TOURISM_FEE_INVALID` mostram a mensagem; `preconditionFailedOffersReload`.
- `docs/demo/roteiro-inauguracao.md`: a linha "Dados do hotel" de "4. Cadastros iniciais" passa a dizer "Gestão → Hotel (dados, logotipo, políticas, parâmetros e taxas)", e o passo do login confere o logotipo no topo; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde (se o teste fixa o texto antigo, o desenvolvedor para com DONE_WITH_CONCERNS para o testador ajustar).
- Verificação da tarefa: os trios para `core` (`*HotelSettingsFacade*`) e `app` (`*HotelOperational*`, `*HotelTax*`), e `bash tests/run.sh tests/test_roteiro_inauguracao.sh`.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/management/` (`HotelOperationalState.kt`, `HotelOperationalScreen.kt`, `HotelTaxState.kt`, `HotelTaxScreen.kt`, novos; `ManagementArea.kt` e `HotelSettingsText.kt`), `core/.../error/ErrorCatalog.kt` (códigos, se faltarem), `docs/demo/roteiro-inauguracao.md`; testes em `app/src/test/.../management/` e `core/src/test/.../facade/`.

**Tamanho:** ~50 min; 7 arquivos de produção.

**Depende de:** Task 1 (`HotelSettingsFacade`, `HotelSettingsSource`, `ManagementArea` e o helper de 412).
