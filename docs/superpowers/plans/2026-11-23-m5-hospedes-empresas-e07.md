# M5 E07 — Anexos do hóspede — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o perfil do hóspede ganha a aba Anexos: lista dos anexos, envio (foto de documento, foto de autorização de menor ou documento em PDF), retirada com confirmação e abertura em memória pelo download assinado, com "Salvar como…" só no destino que o usuário escolher.

**Architecture:** o `core` ganha a `GuestAttachmentsFacade`, que lista, envia (o `POST /api/v1/files` multipart e o vínculo), retira e baixa (a URL assinada e o conteúdo pela própria API do servidor configurado, com o `token` da URL). O `design` ganha o seletor de arquivo para abrir (o par do `SaveLocationChooser` de hoje) e generaliza o `PdfViewer` (título do salvar, aviso antes de gravar, impressão opcional, mensagem de arquivo ilegível), sem mudar o que a ficha, a confirmação e o extrato já mostram. No `app`, o `GuestAttachmentsState` entra na trava única de escrita do `GuestProfileState` (da E06), e um visualizador mostra a imagem (decodificada pelo Skia, em memória) ou o PDF (pelo `PdfViewer` generalizado, sem impressão).

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, Ktor (pelo `core`), SDK gerado pelo ogen (`FilesApi`, `GuestsApi`), PDFBox (o `PdfViewer` do `design`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E07 — Anexos do hóspede" (com "Contexto confirmado", "Restrições e invariantes" — a de anexos — e H2) e as "Notas para a próxima etapa" da E06; design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §6.4; ADRs 0007, 0008, 0009 (documentos e impressão), 0013 e 0014. Contrato: `api/openapi.yaml` (`listGuestAttachments`, `attachGuestFile`, `removeGuestAttachment`, `uploadFile`, `getFileDownloadUrl`, `downloadFileContent`). Base: os planos da E01 e da E06.

**Riscos:** autenticação ou autorização (`guests.attachments.read` para listar e abrir; `guests.attachments.manage` para enviar e retirar); dado pessoal ou segredo (os anexos são documentos de identidade e autorizações de menor; o `token` da URL assinada autoriza o download sem login); migração ou escrita destrutiva de dados (retirar apaga o arquivo do armazenamento); parsing de entrada externa não confiável (o arquivo escolhido pelo usuário e o nome dele vão no multipart; o corpo baixado é exibido como imagem ou PDF); concorrência (a trava única de escrita do perfil).

## Fatos do servidor fixado (`8c563cda0575`), conferidos em 2026-11-23

- Finalidades de hóspede: `guests.id-document-photo` e `guests.minor-authorization-photo` (JPEG ou PNG, regravadas sem EXIF/GPS) e `guests.document-pdf` (PDF), **todas sensíveis**, até 10 MB (`MAX_SIZE_BYTES = 10 * 1024 * 1024`). O tipo é detectado pelo conteúdo; extensão diferente do conteúdo dá `FILE_EXTENSION_MISMATCH`.
- `POST /api/v1/files` (multipart: `file`, `purpose`, `clientFileId` opcional): `clientFileId` tem de ser **UUIDv7 canônico** (`400 CLIENT_FILE_ID_INVALID`); repetir com o mesmo id devolve o mesmo anexo (`200`); id já usado com outro conteúdo, usuário ou finalidade dá `409 CLIENT_FILE_ID_CONFLICT`. Exige `guests.attachments.manage`. O SDK gerado escreve `filename="${file.fileName}"` sem escapar.
- `POST /api/v1/guests/{id}/attachments` (`{fileId}`): já vinculado ao perfil → `200` sem mudar nada; de outra finalidade, inexistente ou de outro registro → `422 GUEST_ATTACHMENT_INVALID`; `MERGED`/`ANONYMIZED` → `409`. Vincular e retirar não mudam a versão do perfil (só travam o registro).
- `POST …/attachments/{fileId}/remove`: apaga o arquivo do armazenamento; não vinculado → `404 GUEST_ATTACHMENT_NOT_FOUND`.
- `GET /api/v1/files/{id}/download-url` → `{url, expiresAt}`; para anexo sensível, a `url` é do **próprio servidor** (`<contexto>/api/v1/files/{id}/content?token=…`, montada com o endereço que o cliente usou), válida por 5 min; a emissão e cada download vão para a trilha. `GET /api/v1/files/{id}/content?token=` é público (o token autoriza), devolve o conteúdo original decifrado; token inválido ou de outro anexo → `403 DOWNLOAD_URL_INVALID`, vencido → `403 DOWNLOAD_URL_EXPIRED`.
- Os códigos de erro dos anexos que o contrato fixado declara já estão no `ErrorCatalog`.
- O `token` vem na `url` codificado (`.encode()` do servidor); o SDK codifica o parâmetro de novo, então o `core` o decodifica uma vez antes de passá-lo. `downloadFileContent` devolve `HttpResponseTyped<Any>`; o binário vem por `prepareDownloadFileContent` + `executeBytes`.
- Retirar anexo não é recusado pela situação do perfil ("apagar dado pessoal nunca é recusado"; o contrato só declara `409` de situação para o vínculo). A mesclagem não move os anexos, então o perfil `MERGED` guarda os dele.
- Repetir um `clientFileId` de anexo já apagado dá `409 CLIENT_FILE_ID_CONFLICT`: a intenção termina com o sucesso do envio.
- O PNG é regravado sem perda até 2048 px de lado e o servidor não confere o tamanho depois de regravar: o conteúdo baixado pode passar de 10 MB.

## Global Constraints

- Nada de JSON ou `code` cru na tela; `code` desconhecido mostra o `detail`; `errors[]` vai para o campo (design §6.2).
- Enums e finalidades: a finalidade é uma das três acima, convertida no `core`; outra lança `IllegalArgumentException` antes da rede. `contentType` e `purpose` lidos da lista são texto do servidor: finalidade desconhecida aparece como "Outro (`VALOR`)" e nunca falha (o contrato a declara como texto, não enum).
- Idempotência do envio: um `clientFileId` UUIDv7 por intenção do usuário ("Enviar" de um arquivo escolhido), reusado na nova tentativa da mesma intenção; o vínculo é idempotente no servidor. A intenção e os bytes guardados para a nova tentativa somem com o sucesso do envio, ao trocar de arquivo ou de finalidade, e ao fechar o perfil. Nenhuma outra operação deste plano declara `Idempotency-Key` nem aprovação.
- Trava única de escrita (E06): enviar e retirar anexo entram no `tryBeginWrite()`/`endWrite()` do `GuestProfileState` (uma escrita por vez; nenhuma com a edição dos Dados aberta; o perfil não fecha, não relê e não abre o sobrevivente com escrita em voo). Como não mudam a versão, não há releitura do perfil; a lista de anexos é relida.
- Permissões efetivas pelo construtor (ADR 0013): a aba Anexos só aparece com `guests.attachments.read`; "Enviar arquivo" só com `guests.attachments.manage` e o perfil `ACTIVE`; "Retirar" com `guests.attachments.manage` em qualquer situação do perfil (LGPD; o contrato não a recusa pela situação), como a revogação de consentimento da E06. O servidor continua decidindo (`403` tratado).
- LGPD e anexos (roadmap, "Restrições e invariantes"): o download sensível usa a URL assinada pelo conteúdo da API do servidor configurado, **sem cópia persistente fora do destino escolhido pelo usuário**: nada de arquivo temporário, cache de disco, preferências ou log com o conteúdo, o nome do arquivo, o `token` ou a `url`; os bytes ficam só em memória enquanto o visualizador está aberto e somem ao fechá-lo, ao trocar de aba, ao reler, ao fechar o perfil e ao trocar de sessão. A imagem é decodificada pelo Skia (`org.jetbrains.skia.Image.makeFromEncoded` ou equivalente em memória), nunca por `ImageIO.read(InputStream)` com o cache de arquivo padrão. Anexo não oferece "Imprimir" (decisão do orquestrador; o ADR 0009 trata da impressão dos documentos do servidor). "Salvar como…" avisa "O arquivo contém dados pessoais do hóspede. Guarde-o só em local protegido." e grava só no caminho escolhido. `toString` de tipos com bytes, nome, `token` ou `url` não os mostra.
- O nome do arquivo do usuário não vai ao servidor: o multipart leva um nome neutro, `anexo.<extensão>`, com a extensão do arquivo em minúsculas (`jpg`, `jpeg`, `png` ou `pdf`), sem aspas, barras nem quebras de linha (o SDK não escapa o nome).
- O download usa só o servidor configurado (ADR 0004): o `core` tira da `url` o `token`, decodificado uma vez, e baixa por `prepareDownloadFileContent(id, token)` com `executeBytes`; `url` sem `token`, ou de outro anexo (o `{id}` do caminho diferente do pedido), dá `IncompatibleResponse` sem seguir a URL. O conteúdo baixado tem teto de 20 MB (`executeBytes`, como o `MAX_PDF_BYTES`), por causa do PNG regravado. A causa do `IncompatibleResponse` nunca leva a `url` nem o `token`.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`GuestAttachmentResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Anexos"; finalidades `guests.id-document-photo` "Foto de documento", `guests.minor-authorization-photo` "Foto de autorização de menor", `guests.document-pdf` "Documento em PDF"; ações "Enviar arquivo", "Abrir", "Salvar como…", "Retirar".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektTest`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `design`, `app` e `demo-seed`; `design` → `app`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Arquivo escolhido inválido antes de gastar a rede:** maior que 10 MB, extensão que não casa com a finalidade (foto só `jpg`/`jpeg`/`png`; PDF só `pdf`), arquivo vazio ou ilegível: a tela diz o porquê e não envia; o arquivo grande não é lido inteiro para a memória. Testes na Task 2 (`fileOverTenMegabytesIsRefusedWithoutReading`, `extensionThatDoesNotMatchThePurposeIsRefused`).
2. **Envio que falha no meio** (o upload deu certo e o vínculo falhou, ou a rede caiu): a nova tentativa da mesma intenção reusa o `clientFileId` e não duplica o anexo; trocar de arquivo ou de finalidade é intenção nova. Testes na Task 1 (`uploadThenAttachReusesTheIntentClientFileId`) e na Task 2 (`retryAfterAttachFailureReusesTheSameIntent`).
3. **URL assinada malformada ou hostil** (sem `token`, de outro anexo, de outro host): o `core` nunca segue a URL; só usa o `token` contra o servidor configurado, e o que não casa vira `IncompatibleResponse`. `DOWNLOAD_URL_EXPIRED` (o usuário demorou) mostra a mensagem do catálogo e "Abrir" de novo pede uma URL nova. Testes na Task 1 (`downloadNeverFollowsTheSignedUrlHost`, `downloadUrlWithoutTokenOrForAnotherFileIsIncompatible`).
4. **Conteúdo que não abre** (imagem corrompida, PDF ilegível, tipo diferente do declarado): o visualizador mostra "Não foi possível abrir o arquivo." e ainda oferece "Salvar como…"; nada quebra a tela. Teste na Task 3 (`unreadableContentShowsTheMessageAndStillOffersSave`).
5. **Dado pessoal fora da memória:** nenhum arquivo escrito pelo app além do destino escolhido, nenhum `token`, `url` ou nome de arquivo em log ou `toString`. Teste na Task 3 (`openingAndSavingWriteOnlyTheChosenPath`, no molde do teste de disco da revelação da E01, com decodificação real e o `tmpdir` isolado que o `app/build.gradle.kts` já define na partida sem permissão de escrita durante a abertura — sem trocar a propriedade `java.io.tmpdir`, que o JDK guarda na carga —, para pegar temporário de passagem).

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 1), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 1. Rodada 0: bloqueado (I1 "Retirar" escondido fora de `ACTIVE`, contra o contrato e a LGPD; I2 o `PdfViewer`, o `PdfActions` e o `FileDialogSaveChooser` não atendiam ao aviso, à impressão, ao título e à mensagem, e a Task 3 não tocava o `design`; I3 a decodificação por `ImageIO` cria temporário que o teste não via; I4 o seletor de abrir sem teste e com filtro ignorado no Windows; 10 Menores). Rodada 1: aprovado com notas.
- **Notas Menores (aplicadas no texto):** N1 o teste de disco tira a escrita do `tmpdir` isolado em vez de trocar a propriedade; N2 o `AppRoot` monta os seletores com os títulos e o `GuestFileTools` leva o despachante de UI; N3 o download por `prepareDownloadFileContent` + `executeBytes` também na linha das Global Constraints.

---

### Task 1: Anexos no `core` e as peças de arquivo do `design`

**Objetivo:** o `core` lista, envia (upload + vínculo), retira e baixa anexos de hóspede, com o nome neutro no multipart e o download só pelo servidor configurado; o `design` ganha o seletor de abrir arquivo e o `PdfViewer` generalizado para mostrar um anexo.

**Critérios de aceite:**
- `GuestAttachmentsFacadeTest.listDecodesTheAttachments`: a lista decodifica `fileId`, `purpose`, `contentType`, `sizeBytes`, `attachedAt`; id que não é UUID lança `IllegalArgumentException` antes da rede.
- `uploadThenAttachReusesTheIntentClientFileId`: `upload(guestId, input, intent)` faz o `POST /api/v1/files` com `purpose`, o `clientFileId` da intenção (UUIDv7 canônico: versão 7 e variante RFC 9562, conferidas no teste) e o nome `anexo.<ext>`, e depois o vínculo com o `fileId` devolvido; a mesma intenção manda o mesmo `clientFileId`; finalidade fora das três ou extensão fora de `jpg`/`jpeg`/`png`/`pdf` lança antes da rede; nada do nome original chega ao corpo.
- `removeCallsTheRemoveEndpoint` e o `404 GUEST_ATTACHMENT_NOT_FOUND` tipado.
- `downloadNeverFollowsTheSignedUrlHost`: com uma `url` de outro host, a requisição de conteúdo vai ao servidor configurado, com o `token` tirado da `url` e decodificado uma vez (um caso com caractere reservado no `token`); `downloadUrlWithoutTokenOrForAnotherFileIsIncompatible` (a mensagem e a causa sem a `url` nem o `token`); corpo acima de 20 MB é `IncompatibleResponse`; `403 DOWNLOAD_URL_EXPIRED` tipado com a mensagem do catálogo.
- `toString` de `AttachmentUpload`, `AttachmentIntent` e `AttachmentContent` sem bytes nem ids (teste).
- `design`: `OpenFileChooser` com a implementação AWT `FileDialog` em modo de abrir (título por parâmetro; filtro por `FilenameFilter` e também por `dialog.file = "*.jpg;*.jpeg;*.png"`, porque o Windows ignora o `FilenameFilter`); as partes puras testadas: o mapeamento do resultado do diálogo (como o `saveDialogResult`) e o predicado das extensões.
- `design`: `FileDialogSaveChooser` com o título por parâmetro (padrão "Salvar ficha de registro", sem mudar os usos atuais); `PdfViewer` com "Imprimir" opcional e um aviso opcional mostrado antes de gravar no "Salvar como…"; `PdfDocumentState` com a mensagem de arquivo ilegível por parâmetro (padrão "Não foi possível abrir a ficha."). Testes do `design` provam os padrões inalterados e as variantes.
- Verificação: trio do `core` (`--tests '*Attachment*'`), trio do `design` (`--tests '*Pdf*' --tests '*Chooser*'`, obrigatório), trio do `app` e do `demo-seed` (o que usa o `core`), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestAttachmentsFacade.kt` (novo, com os tipos), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt` (a fachada e o `FilesApi` em `Apis`); `design/src/main/kotlin/com/zeny/desktop/design/pdf/` (`PdfActions.kt`, `PdfViewer.kt`, `PdfDocumentState.kt`) e o seletor de abrir ao lado (`OpenFileChooser.kt` novo); testes em `core/src/test/.../facade/` e `design/src/test/...`.

**Tamanho:** ~60 min; 6 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aba Anexos — lista, envio e retirada

**Objetivo:** o perfil mostra a aba Anexos com a lista e, com a permissão, envia um arquivo escolhido no disco e retira um anexo com confirmação, dentro da trava única de escrita.

**Critérios de aceite:**
- `GuestAttachmentsStateTest`: a aba só existe com `guests.attachments.read`; a lista carrega ao abrir a aba pela primeira vez (e na releitura do perfil), com a finalidade pelo rótulo fixo (ou "Outro (`VALOR`)"), o tamanho legível e o instante no fuso do hotel; sem `guests.attachments.manage`, sem "Enviar arquivo" nem "Retirar"; com perfil não `ACTIVE`, sem "Enviar arquivo", mas com "Retirar" (`removeIsOfferedOnAMergedProfile`).
- Envio: escolher a finalidade e o arquivo (pelo `OpenFileChooser`), `fileOverTenMegabytesIsRefusedWithoutReading` (o tamanho vem do sistema de arquivos antes de ler; a leitura é no despachante de E/S, fora da thread de UI), `extensionThatDoesNotMatchThePurposeIsRefused`, arquivo vazio recusado; o envio entra na trava única (`attachmentWriteIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAnUploadIsInFlight`, `onlyOneProfileWriteAtATime` com documento, consentimento e dados sensíveis); ao terminar, a lista é relida e o aviso diz "Arquivo enviado."; `retryAfterAttachFailureReusesTheSameIntent` (a falha mostra a mensagem do catálogo e "Tentar de novo" reusa a intenção); `intentEndsOnSuccessOnAnotherFileAndOnClose` (sucesso, trocar arquivo ou finalidade e fechar o perfil descartam a intenção e os bytes; o mesmo arquivo enviado de novo depois de retirado usa intenção nova).
- Retirada: confirmação "Retirar o anexo? O arquivo é apagado e não pode ser recuperado."; dentro da trava; ao terminar, a lista é relida.
- O perfil não fecha com envio ou retirada em voo.
- As peças de arquivo chegam por parâmetro desde o `AppRoot` (ADR 0013, como o `FileDialogSaveChooser` da ficha): um `GuestFileTools(open: OpenFileChooser, save: SaveLocationChooser, io: CoroutineDispatcher, ui: CoroutineDispatcher)` — montado no `AppRoot` com `FileDialogOpenChooser(window, "Enviar arquivo")`, `FileDialogSaveChooser(window, "Salvar anexo")`, o despachante de E/S e o despachante AWT que o `AppRoot` já usa para o `PdfActions` — passa pela `GuestsScreen` e pelo `GuestProfileDialog` (parâmetro novo antes do `onClose`, com padrão `null`: sem ele, a aba não oferece enviar nem abrir) até o `GuestAttachmentsState`.
- Com cinco abas, os rótulos não quebram em duas linhas (abas roláveis ou rótulos que cabem; resíduo da E06), com teste de tela.
- A porta ganha também `downloadAttachment` (usada na Task 3), implementada no `ServerConnection`.
- Verificação: trio do `app` (`--tests '*Guest*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestAttachmentsState.kt` novo, `GuestAttachmentsTab.kt` novo, `GuestText.kt`, `GuestsScreen.kt`, `GuestFileTools.kt` novo), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`, `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (as peças com a janela); testes em `app/src/test/.../guests/`.

**Tamanho:** ~60 min; 10 arquivos de produção.

**Depende de:** Task 1.

### Task 3: Abrir e salvar o anexo, os resíduos da E06 e a verificação ao vivo

**Objetivo:** "Abrir" baixa o anexo pela URL assinada e o mostra em memória (imagem ou PDF), "Salvar como…" grava só no destino escolhido com o aviso de dado pessoal, os resíduos Menores da E06 saem, e uma verificação ao vivo prova a etapa contra o `zeny-front`.

**Critérios de aceite:**
- `GuestAttachmentViewerStateTest` (ou no estado da aba): "Abrir" chama o download e abre o visualizador; imagem (`image/jpeg`, `image/png`) decodificada pelo Skia em memória; PDF pelo `PdfViewer` generalizado da Task 1, sem "Imprimir" (o `PdfActions` recebe um `PrintDialog` que nunca é chamado, com `printable = false`), com a mensagem "Não foi possível abrir o arquivo."; `unreadableContentShowsTheMessageAndStillOffersSave`; `DOWNLOAD_URL_EXPIRED` mostra a mensagem e "Abrir" de novo pede uma URL nova; `viewerClosesAndDropsTheBytes` ao fechar o visualizador, trocar de aba, reler, fechar o perfil e trocar de sessão (o estado não guarda mais a referência).
- "Salvar como…": o `SaveLocationChooser` com o título "Salvar anexo", o nome sugerido neutro (`anexo-<finalidade curta>.<ext>`), o aviso fixo de dado pessoal antes de gravar, gravação só no caminho escolhido, no despachante de E/S; cancelar não grava nada; vale para imagem e PDF.
- `openingAndSavingWriteOnlyTheChosenPath`: abrir (decodificação real de um PNG e de um PDF) e salvar com `user.home` isolado e o `tmpdir` isolado da partida sem permissão de escrita durante a abertura (sem trocar a propriedade `java.io.tmpdir`); a imagem abre mesmo assim; nenhum arquivo novo fora do destino escolhido; nenhum texto de saída com o nome, o `token` ou a `url`.
- Resíduos da E06 (handoff dela), cada um com teste: (a) no plano B da aba Dados FNRH, a recusa `SENSITIVE_DATA_INVALID` não some ao trocar de aba (o erro pendente do campo passa para o `error` antes de zerar); (b) o aviso de releitura falha passa a "Não foi possível reler o perfil. Feche e abra de novo antes de editar." e some quando uma escrita seguinte troca a versão; (c) a aba Consentimentos mostra "Gravando…" durante a própria escrita; (d) o código de deficiência digitado no plano B vai em maiúsculas.
- `LiveGuestAttachmentCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde das verificações ao vivo da área): num hóspede criado para isso, envia um PNG gerado no teste como "Foto de documento", vê o anexo na lista, abre (os bytes baixados decodificam como imagem) e retira; nada do hóspede ou do arquivo vai para a saída além dos ids. O orquestrador confere na trilha (`GET /api/v1/audit-entries` como administrador) a emissão da URL e o download.
- Verificação: trio do `app` (`--tests '*Guest*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestAttachmentsState.kt`, `GuestAttachmentsTab.kt`, `GuestAttachmentViewer.kt` novo, `GuestText.kt`, `GuestSensitiveState.kt`, `GuestProfileState.kt`, `GuestConsentsTab.kt`); testes em `app/src/test/.../guests/` e a verificação ao vivo ao lado das outras da área.

**Tamanho:** ~60 min; 7 arquivos de produção.

**Depende de:** Task 1 e Task 2.

## Interfaces

Produzidas pela Task 1:

```kotlin
// core, pacote com.zeny.desktop.core.facade
/** Um arquivo a enviar: a finalidade (uma das três), a extensão e os bytes; toString sem bytes. */
class AttachmentUpload(val purpose: String, val extension: String, val bytes: ByteArray)
/** A intenção de um envio: o clientFileId UUIDv7, reusado na nova tentativa e descartado com o sucesso. */
class AttachmentIntent { val clientFileId: String }
/** O conteúdo baixado, só em memória; toString sem bytes. */
class AttachmentContent(val bytes: ByteArray, val contentType: String?)
class GuestAttachmentsFacade internal constructor(/* GuestsApi, FilesApi, ApiExecutor */) {
    suspend fun attachments(guestId: String): List<GuestAttachmentResponse>
    suspend fun upload(guestId: String, input: AttachmentUpload, intent: AttachmentIntent): GuestAttachmentResponse
    suspend fun remove(guestId: String, fileId: String)
    suspend fun download(fileId: String): AttachmentContent
}
// ZenyCore: val guestAttachments: GuestAttachmentsFacade

// design
fun interface OpenFileChooser { fun choose(extensions: Set<String>): java.nio.file.Path? }
class FileDialogOpenChooser(window: java.awt.Frame?, title: String) : OpenFileChooser
// FileDialogSaveChooser(window, title = "Salvar ficha de registro")
// PdfViewer(..., printable: Boolean = true, saveNotice: String? = null)
// PdfDocumentState(bytes, scope, unreadableMessage = "Não foi possível abrir a ficha.")
```

Produzidas pela Task 2 (`app`, pacote `com.zeny.desktop.app.guests`):

```kotlin
class GuestFileTools(val open: OpenFileChooser, val save: SaveLocationChooser, val io: CoroutineDispatcher, val ui: CoroutineDispatcher)
interface GuestSource {
    // + as da E01 e da E06
    suspend fun attachments(guestId: String): List<GuestAttachmentResponse>
    suspend fun uploadAttachment(guestId: String, input: AttachmentUpload, intent: AttachmentIntent): GuestAttachmentResponse
    suspend fun removeAttachment(guestId: String, fileId: String)
    suspend fun downloadAttachment(fileId: String): AttachmentContent
}
enum class GuestTab { DATA, DOCUMENTS, SENSITIVE, CONSENTS, ATTACHMENTS }
class GuestProfileState { val attachments: GuestAttachmentsState }   // recebe o GuestFileTools? pelo construtor
```

Produzidas pela Task 3: o visualizador do anexo (`GuestAttachmentViewer`), aberto pelo `GuestAttachmentsState`.

## Destino dos resíduos da E06

- Para esta etapa: (a) a (d) na Task 3; o rótulo que quebra, na Task 2.
- A busca refeita volta à primeira página e a coluna de documentos fica velha depois de escrever documento: para a E02, que mexe na área Hóspedes e no diálogo de hóspede.
- O XML da verificação ao vivo sobrescrito pelo gate: processo do orquestrador (copia o XML da rodada ao vivo para o workspace antes do gate).
- H2: o app não depende mais do host da URL assinada; registrado no handoff, na linha da H2 do roadmap e numa nota ao §6.4 do design no fechamento da etapa.
