# M5 E07 — Anexos do hóspede — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o perfil do hóspede ganha a aba Anexos: lista dos anexos, envio (foto de documento, foto de autorização de menor ou documento em PDF), retirada com confirmação e abertura em memória pelo download assinado, com "Salvar como…" só no destino que o usuário escolher.

**Architecture:** o `core` ganha a `GuestAttachmentsFacade`, que lista, envia (o `POST /api/v1/files` multipart e o vínculo), retira e baixa (a URL assinada e o conteúdo pela própria API do servidor configurado, com o `token` da URL). O `design` ganha o seletor de arquivo para abrir (o par do `SaveLocationChooser` de hoje). No `app`, o `GuestAttachmentsState` entra na trava única de escrita do `GuestProfileState` (da E06), e um visualizador mostra a imagem ou o PDF só em memória.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, Ktor (pelo `core`), SDK gerado pelo ogen (`FilesApi`, `GuestsApi`), PDFBox (o `PdfViewer` do `design`), JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E07 — Anexos do hóspede" (com "Contexto confirmado", "Restrições e invariantes" — a de anexos — e H2) e as "Notas para a próxima etapa" da E06; design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §6.4; ADRs 0007, 0008, 0009 (documentos e impressão), 0013 e 0014. Contrato: `api/openapi.yaml` (`listGuestAttachments`, `attachGuestFile`, `removeGuestAttachment`, `uploadFile`, `getFileDownloadUrl`, `downloadFileContent`). Base: os planos da E01 e da E06.

**Riscos:** autenticação ou autorização (`guests.attachments.read` para listar e abrir; `guests.attachments.manage` para enviar e retirar); dado pessoal ou segredo (os anexos são documentos de identidade e autorizações de menor; o `token` da URL assinada autoriza o download sem login); migração ou escrita destrutiva de dados (retirar apaga o arquivo do armazenamento); parsing de entrada externa não confiável (o arquivo escolhido pelo usuário e o nome dele vão no multipart; o corpo baixado é exibido como imagem ou PDF); concorrência (a trava única de escrita do perfil).

## Fatos do servidor fixado (`8c563cda0575`), conferidos em 2026-11-23

- Finalidades de hóspede: `guests.id-document-photo` e `guests.minor-authorization-photo` (JPEG ou PNG, regravadas sem EXIF/GPS) e `guests.document-pdf` (PDF), **todas sensíveis**, até 10 MB (`MAX_SIZE_BYTES = 10 * 1024 * 1024`). O tipo é detectado pelo conteúdo; extensão diferente do conteúdo dá `FILE_EXTENSION_MISMATCH`.
- `POST /api/v1/files` (multipart: `file`, `purpose`, `clientFileId` opcional): `clientFileId` tem de ser **UUIDv7 canônico** (`400 CLIENT_FILE_ID_INVALID`); repetir com o mesmo id devolve o mesmo anexo (`200`); id já usado com outro conteúdo, usuário ou finalidade dá `409 CLIENT_FILE_ID_CONFLICT`. Exige `guests.attachments.manage`. O SDK gerado escreve `filename="${file.fileName}"` sem escapar.
- `POST /api/v1/guests/{id}/attachments` (`{fileId}`): já vinculado ao perfil → `200` sem mudar nada; de outra finalidade, inexistente ou de outro registro → `422 GUEST_ATTACHMENT_INVALID`; `MERGED`/`ANONYMIZED` → `409`. Vincular e retirar não mudam a versão do perfil (só travam o registro).
- `POST …/attachments/{fileId}/remove`: apaga o arquivo do armazenamento; não vinculado → `404 GUEST_ATTACHMENT_NOT_FOUND`.
- `GET /api/v1/files/{id}/download-url` → `{url, expiresAt}`; para anexo sensível, a `url` é do **próprio servidor** (`<contexto>/api/v1/files/{id}/content?token=…`, montada com o endereço que o cliente usou), válida por 5 min; a emissão e cada download vão para a trilha. `GET /api/v1/files/{id}/content?token=` é público (o token autoriza), devolve o conteúdo original decifrado; token inválido ou de outro anexo → `403 DOWNLOAD_URL_INVALID`, vencido → `403 DOWNLOAD_URL_EXPIRED`.
- Os códigos de erro dos anexos já estão no `ErrorCatalog`, menos `FILE_PURPOSE_MISMATCH` (422, o anexo é de outra finalidade), que a Task 1 acrescenta.

## Global Constraints

- Nada de JSON ou `code` cru na tela; `code` desconhecido mostra o `detail`; `errors[]` vai para o campo (design §6.2).
- Enums e finalidades: a finalidade é uma das três acima, convertida no `core`; outra lança `IllegalArgumentException` antes da rede. `contentType` e `purpose` lidos da lista são texto do servidor: finalidade desconhecida aparece como "Outro (`VALOR`)" e nunca falha (o contrato a declara como texto, não enum).
- Idempotência do envio: um `clientFileId` UUIDv7 por intenção do usuário ("Enviar" de um arquivo escolhido), reusado na nova tentativa da mesma intenção; o vínculo é idempotente no servidor. Nenhuma outra operação deste plano declara `Idempotency-Key` nem aprovação.
- Trava única de escrita (E06): enviar e retirar anexo entram no `tryBeginWrite()`/`endWrite()` do `GuestProfileState` (uma escrita por vez; nenhuma com a edição dos Dados aberta; o perfil não fecha, não relê e não abre o sobrevivente com escrita em voo). Como não mudam a versão, não há releitura do perfil; a lista de anexos é relida.
- Permissões efetivas pelo construtor (ADR 0013): a aba Anexos só aparece com `guests.attachments.read`; "Enviar" e "Retirar" só com `guests.attachments.manage` e o perfil `ACTIVE`. O servidor continua decidindo (`403` tratado).
- LGPD e anexos (roadmap, "Restrições e invariantes"): o download sensível usa a URL assinada pelo conteúdo da API do servidor configurado, **sem cópia persistente fora do destino escolhido pelo usuário**: nada de arquivo temporário, cache de disco, preferências ou log com o conteúdo, o nome do arquivo, o `token` ou a `url`; os bytes ficam só em memória enquanto o visualizador está aberto e somem ao fechá-lo. "Salvar como…" avisa "O arquivo contém dados pessoais do hóspede. Guarde-o só em local protegido." e grava só no caminho escolhido. `toString` de tipos com bytes, nome, `token` ou `url` não os mostra.
- O nome do arquivo do usuário não vai ao servidor: o multipart leva um nome neutro, `anexo.<extensão>`, com a extensão do arquivo em minúsculas (`jpg`, `jpeg`, `png` ou `pdf`), sem aspas, barras nem quebras de linha (o SDK não escapa o nome).
- O download usa só o servidor configurado (ADR 0004): o `core` tira da `url` o `token` e chama `downloadFileContent(id, token)` pelo SDK; `url` sem `token`, ou de outro anexo (o `{id}` do caminho diferente do pedido), dá `IncompatibleResponse` sem seguir a URL. O conteúdo baixado tem teto de 10 MB (`executeBytes`).
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`GuestAttachmentResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: aba "Anexos"; finalidades `guests.id-document-photo` "Foto de documento", `guests.minor-authorization-photo` "Foto de autorização de menor", `guests.document-pdf` "Documento em PDF"; ações "Enviar arquivo", "Abrir", "Salvar como…", "Retirar".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektTest`, um trio por módulo tocado e por módulo que usa o que mudou (`core` → `app`; `design` → `app`). Todo comando Gradle com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **Arquivo escolhido inválido antes de gastar a rede:** maior que 10 MB, extensão que não casa com a finalidade (foto só `jpg`/`jpeg`/`png`; PDF só `pdf`), arquivo vazio ou ilegível: a tela diz o porquê e não envia; o arquivo grande não é lido inteiro para a memória. Testes na Task 2 (`fileOverTenMegabytesIsRefusedWithoutReading`, `extensionThatDoesNotMatchThePurposeIsRefused`).
2. **Envio que falha no meio** (o upload deu certo e o vínculo falhou, ou a rede caiu): a nova tentativa da mesma intenção reusa o `clientFileId` e não duplica o anexo; trocar de arquivo ou de finalidade é intenção nova. Testes na Task 1 (`uploadThenAttachReusesTheIntentClientFileId`) e na Task 2 (`retryAfterAttachFailureReusesTheSameIntent`).
3. **URL assinada malformada ou hostil** (sem `token`, de outro anexo, de outro host): o `core` nunca segue a URL; só usa o `token` contra o servidor configurado, e o que não casa vira `IncompatibleResponse`. `DOWNLOAD_URL_EXPIRED` (o usuário demorou) mostra a mensagem do catálogo e "Abrir" de novo pede uma URL nova. Testes na Task 1 (`downloadNeverFollowsTheSignedUrlHost`, `downloadUrlWithoutTokenOrForAnotherFileIsIncompatible`).
4. **Conteúdo que não abre** (imagem corrompida, PDF ilegível, tipo diferente do declarado): o visualizador mostra "Não foi possível abrir o arquivo." e ainda oferece "Salvar como…"; nada quebra a tela. Teste na Task 3 (`unreadableContentShowsTheMessageAndStillOffersSave`).
5. **Dado pessoal fora da memória:** nenhum arquivo escrito pelo app além do destino escolhido, nenhum `token`, `url` ou nome de arquivo em log ou `toString`. Teste na Task 3 (`openingAndSavingWriteOnlyTheChosenPath`, no molde do teste de disco da revelação da E01).

## Revisão de arquitetura

(preenchida depois da revisão)

---

### Task 1: Anexos no `core`

**Objetivo:** o `core` lista, envia (upload + vínculo), retira e baixa anexos de hóspede, com o nome neutro no multipart e o download só pelo servidor configurado.

**Critérios de aceite:**
- `GuestAttachmentsFacadeTest.listDecodesTheAttachments`: a lista decodifica `fileId`, `purpose`, `contentType`, `sizeBytes`, `attachedAt`; id que não é UUID lança `IllegalArgumentException` antes da rede.
- `uploadThenAttachReusesTheIntentClientFileId`: `upload(guestId, input)` faz o `POST /api/v1/files` com `purpose`, o `clientFileId` da intenção (UUIDv7 canônico) e o nome `anexo.<ext>`, e depois o vínculo com o `fileId` devolvido; chamar de novo com a mesma intenção manda o mesmo `clientFileId`; finalidade fora das três lança antes da rede; o nome com aspas, barras ou quebras de linha nunca chega ao corpo.
- `removeCallsTheRemoveEndpoint` e o `404 GUEST_ATTACHMENT_NOT_FOUND` tipado.
- `downloadNeverFollowsTheSignedUrlHost`: com uma `url` de outro host, a requisição de conteúdo vai ao servidor configurado, com o `token` tirado da `url`; `downloadUrlWithoutTokenOrForAnotherFileIsIncompatible`; corpo acima de 10 MB é `IncompatibleResponse`; `403 DOWNLOAD_URL_EXPIRED` tipado com a mensagem do catálogo.
- `FILE_PURPOSE_MISMATCH` no `ErrorCatalog` (teste do catálogo).
- `toString` de `AttachmentUpload` e `AttachmentContent` sem bytes nem nome (teste).
- Verificação: trio do `core` (`--tests '*Attachment*' --tests '*ErrorCatalog*'`), verde.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/GuestAttachmentsFacade.kt` (novo, com os tipos), `core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt` (a fachada e o `FilesApi` em `Apis`), `core/src/main/kotlin/com/zeny/desktop/core/error/ErrorCatalog.kt`; testes em `core/src/test/.../facade/` e `.../error/`.

**Tamanho:** ~40 min; 3 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aba Anexos — lista, envio e retirada

**Objetivo:** o perfil mostra a aba Anexos com a lista e, com a permissão, envia um arquivo escolhido no disco e retira um anexo com confirmação, dentro da trava única de escrita.

**Critérios de aceite:**
- `GuestAttachmentsStateTest`: a aba só existe com `guests.attachments.read`; a lista carrega ao abrir a aba pela primeira vez (e na releitura do perfil), com a finalidade pelo rótulo fixo (ou "Outro (`VALOR`)"), o tamanho legível e o instante no fuso do hotel; sem `guests.attachments.manage` ou com perfil não `ACTIVE`, sem "Enviar arquivo" nem "Retirar".
- Envio: escolher a finalidade e o arquivo (pelo seletor do `design`), `fileOverTenMegabytesIsRefusedWithoutReading` (o tamanho vem do sistema de arquivos antes de ler), `extensionThatDoesNotMatchThePurposeIsRefused`, arquivo vazio recusado; o envio entra na trava única (`attachmentWriteIsRefusedWhileEditIsOpen`, `editIsBlockedWhileAnUploadIsInFlight`, `onlyOneProfileWriteAtATime` com documento, consentimento e dados sensíveis); ao terminar, a lista é relida e o aviso diz "Arquivo enviado."; `retryAfterAttachFailureReusesTheSameIntent` (a falha mostra a mensagem do catálogo e "Tentar de novo" reusa a intenção; trocar arquivo ou finalidade cria intenção nova).
- Retirada: confirmação "Retirar o anexo? O arquivo é apagado e não pode ser recuperado."; dentro da trava; ao terminar, a lista é relida.
- O perfil não fecha com envio ou retirada em voo.
- O seletor de abrir arquivo no `design` (`OpenFileChooser`, `fun interface` com a implementação AWT `FileDialog` em modo de abrir, com filtro pelas extensões da finalidade) é entregue à área por parâmetro desde o `AppRoot`, como o `FileDialogSaveChooser` (teste do estado com um falso).
- Verificação: trio do `design` (`--tests '*Chooser*'`, se houver teste) e trio do `app` (`--tests '*Guest*'`), verdes.

**Áreas tocadas:** `design/src/main/kotlin/com/zeny/desktop/design/` (o seletor de abrir, ao lado do de salvar); `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestSource.kt`, `GuestProfileState.kt`, `GuestProfileDialog.kt`, `GuestAttachmentsState.kt` novo, `GuestAttachmentsTab.kt` novo, `GuestText.kt`, `GuestsScreen.kt` para repassar o seletor), `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`, `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` (o seletor com a janela); testes em `app/src/test/.../guests/`.

**Tamanho:** ~60 min; 10 arquivos de produção.

**Depende de:** Task 1.

### Task 3: Abrir e salvar o anexo, os resíduos da E06 e a verificação ao vivo

**Objetivo:** "Abrir" baixa o anexo pela URL assinada e o mostra em memória (imagem ou PDF), "Salvar como…" grava só no destino escolhido com o aviso de dado pessoal, os resíduos Menores da E06 saem, e uma verificação ao vivo prova a etapa contra o `zeny-front`.

**Critérios de aceite:**
- `GuestAttachmentViewerStateTest` (ou no estado da aba): "Abrir" chama o download e abre o visualizador; imagem (`image/jpeg`, `image/png`) decodificada em memória; PDF pelo `PdfViewer`/`PdfDocumentState` do `design`, só em memória; `unreadableContentShowsTheMessageAndStillOffersSave`; `DOWNLOAD_URL_EXPIRED` mostra a mensagem e "Abrir" de novo funciona; fechar o visualizador descarta os bytes (o estado não guarda mais a referência).
- "Salvar como…": o `SaveLocationChooser` do `design` com o nome sugerido neutro (`anexo-<finalidade curta>.<ext>`), o aviso fixo de dado pessoal antes de gravar, gravação só no caminho escolhido; cancelar não grava nada.
- `openingAndSavingWriteOnlyTheChosenPath`: abrir e salvar com um `tmpdir`/`user.home` isolados e um falso do seletor; nenhum arquivo novo fora do destino escolhido, e nenhum texto de log com o nome, o `token` ou a `url`.
- Resíduos da E06 (handoff dela), cada um com teste: (a) no plano B da aba Dados FNRH, a recusa `SENSITIVE_DATA_INVALID` não some ao trocar de aba (o erro pendente do campo passa para o `error` antes de zerar); (b) o aviso de releitura falha passa a "Não foi possível reler o perfil. Feche e abra de novo antes de editar." e some quando uma escrita seguinte troca a versão; (c) a aba Consentimentos mostra "Gravando…" durante a própria escrita; (d) o código de deficiência digitado no plano B vai em maiúsculas.
- `LiveGuestAttachmentCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde das verificações ao vivo da área): num hóspede criado para isso, envia um PNG gerado no teste como "Foto de documento", vê o anexo na lista, abre (os bytes baixados são uma imagem legível) e retira; nada do hóspede ou do arquivo vai para a saída além dos ids. O orquestrador confere na trilha (`GET /api/v1/audit-entries` como administrador) a emissão da URL e o download.
- Verificação: trio do `app` (`--tests '*Guest*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestAttachmentsState.kt`, `GuestAttachmentsTab.kt`, `GuestAttachmentViewer.kt` novo, `GuestText.kt`, `GuestSensitiveState.kt`, `GuestProfileState.kt`, `GuestConsentsTab.kt`), `AppRoot.kt` (o seletor de salvar e o despachante de E/S, como no `RegistrationCardState`); testes em `app/src/test/.../guests/` e a verificação ao vivo ao lado das outras da área.

**Tamanho:** ~60 min; 8 arquivos de produção.

**Depende de:** Task 1 e Task 2.

## Interfaces

Produzidas pela Task 1 (`core`, pacote `com.zeny.desktop.core.facade`):

```kotlin
/** Um arquivo a enviar: a finalidade (uma das três), a extensão do arquivo e os bytes; toString sem nome nem bytes. */
class AttachmentUpload(val purpose: String, val extension: String, val bytes: ByteArray)

/** A intenção de um envio: o clientFileId UUIDv7 reusado na nova tentativa. */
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
```

Produzidas pela Task 2 (`design` e `app`):

```kotlin
// design
fun interface OpenFileChooser { fun choose(extensions: Set<String>): java.nio.file.Path? }
class FileDialogOpenChooser(window: java.awt.Frame?) : OpenFileChooser

// app, pacote com.zeny.desktop.app.guests
interface GuestSource {
    // + as da E01 e da E06
    suspend fun attachments(guestId: String): List<GuestAttachmentResponse>
    suspend fun uploadAttachment(guestId: String, input: AttachmentUpload, intent: AttachmentIntent): GuestAttachmentResponse
    suspend fun removeAttachment(guestId: String, fileId: String)
}
enum class GuestTab { DATA, DOCUMENTS, SENSITIVE, CONSENTS, ATTACHMENTS }
class GuestProfileState { val attachments: GuestAttachmentsState }
```

Produzidas pela Task 3: `GuestSource.downloadAttachment(fileId): AttachmentContent`; o visualizador recebe as fábricas de `PdfDocumentState` e do salvar (`SaveLocationChooser`, despachantes) pelo construtor, como o `RegistrationCardState`.
