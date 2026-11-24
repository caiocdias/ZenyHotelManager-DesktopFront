# M5 E05 — Gate do marco M5 — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** entregar o M5 como build testável: o seed passa a deixar o que o roteiro do M5 mostra (um hóspede para anonimizar, um hóspede na lista de restrição e um anexo, além do par de duplicados que já existe), o roteiro `docs/demo/roteiro-m5.md` existe, acumula o do M4 e entra no pacote, e a definição de pronto é verificada num clone limpo e no ambiente recriado. A execução do roteiro no Windows fica com o usuário (`Revisão humana: sim`; regra 7 do README dos marcos).

**Architecture:** no `demo-seed`, um `GuestCareSeeder` novo, com a porta `GuestCareGateway` e o adaptador `SdkGuestCareGateway` (o padrão do `DuplicatePairSeeder` e do `FolioSeeder`), cria de forma idempotente os três itens, a partir de um catálogo próprio (`GuestCareCatalog`, fora do `DemoCatalog`, como o `DuplicatePairCatalog`: as travas dos roteiros leem o `DemoCatalog` por texto). O roteiro é um documento novo, no padrão do `roteiro-m4.md`, e o `tools/server-env/package.sh` passa a levá-lo. Nenhuma funcionalidade nova no `app`.

**Tech Stack:** Kotlin, Gradle, bash, Markdown.

**Spec:**
- a seção "E05 — Gate do marco M5" de `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, com as "Restrições e invariantes", a "Definição global de pronto" e as "Notas para a próxima etapa" dos handoffs da E01, E06, E07, E02, E08, E03 e E04 (o que cada uma deixou "Para a E05");
- `docs/roadmaps/README.md` (regra 5, a recriação no dia; regra 7, a validação no Windows; a lista "Validações acumuladas no Windows", itens 5 e 6) e o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md`, §7.2;
- o plano do gate do M4 (`docs/superpowers/plans/2026-11-19-m4-contas-caixa-checkout-e05.md`) como precedente do seed, do roteiro, do pacote e das travas.

Não há `ARCHITECTURE.md` no repositório.

**Riscos:** dado pessoal ou segredo (os dados do seed são fictícios; o `detail` do servidor ecoado pelo adaptador do seed; as senhas e o PIN no roteiro e no pacote); migração ou escrita destrutiva de dados (o seed escreve na demo; o roteiro manda recriar o ambiente, mesclar o par e anonimizar um hóspede, que não têm volta); concorrência (o seed rodado duas vezes não duplica nada); parsing de entrada externa não confiável (o arquivo de imagem que o seed gera e envia).

## Global Constraints

- **Seed idempotente (design §7.2):** rodar o seed de novo não duplica nada e não desfaz o que a demo fez. Cada item do `GuestCareSeeder` é conferido antes de ser criado: os hóspedes pelo CPF fictício; a restrição pelo perfil lido (já na lista: mantém; fora dela porque a demo a retirou: **não** a recoloca — o seed só restringe o perfil que ele acabou de criar); o anexo pela lista de anexos do perfil (já tem um: mantém).
- **Hóspede para anonimizar:** o seed o procura pelo CPF e, se não achar, cria. Como o CPF sai na anonimização, depois de a demo anonimizá-lo o seed rodado de novo cria outro: isso é aceito e desejado (a demo pode repetir o passo), e o relatório diz "hóspede para anonimizar: criado" ou "já existia". Nada mais do seed depende dele.
- **Só dados fictícios (roadmap, "Restrições e invariantes"):** nomes "Hóspede Fictício …", CPFs de `FictitiousDocuments`, motivo da restrição fixo e genérico ("Motivo fictício da demonstração: pendência em estadia anterior."), imagem gerada em memória (um PNG pequeno com um retângulo liso e o texto "DOCUMENTO FICTÍCIO"), sem foto nem documento real.
- **Anexo do seed:** finalidade `guests.id-document-photo`, no hóspede da lista de restrição do próprio `GuestCareCatalog` (o seed o conhece pelo CPF, sem depender do `DemoCatalog`), para a aba Anexos ter o que mostrar sem depender do envio feito na demo. O envio usa um `clientFileId` UUIDv7 por execução e o nome neutro `anexo.png`; o seed precisa de `guests.attachments.manage` no usuário com que escreve (o administrador): sem a permissão ou com o envio recusado, o seed avisa no relatório e segue, sem falhar.
- **Relatório do seed:** ganha as linhas dos três itens (criado ou já existia), no padrão da linha do par de duplicados; a contagem de hóspedes e a de reservas refletem o que o seed criou de fato.
- **Tempo do seed:** menos de 2 minutos contra o ambiente recriado (critério 2 da etapa; o orquestrador mede).
- **Adaptador do seed:** sobre o `sdk`, no padrão do `SdkFolioGateway`; o `detail` do servidor não sai na mensagem nem na causa da exceção (redigido como nos outros adaptadores).
- **`smokeTest`:** continua verde contra o ambiente recriado; se ele confere contagens do seed, é atualizado para as novas (o desenvolvedor confere `demo-seed/src/smokeTest/`).
- **Roteiro do M5 (`docs/demo/roteiro-m5.md`):** acumula o `roteiro-m4.md` (que acumula os anteriores), no mesmo formato (passos numerados, "Resultado esperado", "Reprovação" nos passos que mudam dados, folha de senhas sem senha impressa, comandos do Windows PowerShell 5.1), e mostra o M5 depois dos passos do M4:
  1. área Hóspedes: buscar por nome e por documento; abrir o perfil; editar um dado e ver o VIP preservado;
  2. Documentos: acrescentar um documento, revelar o número (some ao trocar de aba e ao fechar) e retirar;
  3. Dados FNRH e Consentimentos: gravar raça/cor e deficiência; conceder e revogar o consentimento de restrição alimentar;
  4. Anexos: ver o anexo do seed, abrir, "Salvar como…" com o aviso, enviar um arquivo e retirar;
  5. Duplicados: o par do seed, comparar, mesclar (não tem volta: só volta recriando a demo) e ver a reserva no perfil que fica;
  6. Lista de restrição: o hóspede restrito do seed com o aviso no perfil; incluir e retirar com motivo; o aviso no seletor da recepção (nova reserva ou walk-in) e "Ver perfil" — com a tentativa de Esc e de clique fora com o perfil aberto por cima (nota da E08);
  7. Direitos do titular: exportar os dados (aviso, destino, arquivo salvo, "O conteúdo dos anexos não vai no arquivo…") e conferir que o arquivo existe; anonimizar, como **Gerente**, um hospedado para ver a recusa "O hóspede tem uma estadia em andamento." (nota da E03: como Recepção a aprovação é gasta antes da recusa); anonimizar o hóspede para anonimizar do seed como Recepção, com a aprovação do Gerente, as duas confirmações e a palavra `ANONIMIZAR`; conferir o Esc e o clique fora nos passos (nota da E03);
  8. Empresas: cadastrar com CNPJ inválido (erro no campo) e com um CNPJ fictício válido dado no roteiro; editar; vincular a empresa a um hóspede; desativar e ver que ela não aparece como pagadora na conta; reativar.
  Cada texto entre aspas do roteiro existe no código (as travas do testador conferem). O roteiro diz que a recriação vale só para o dia (regra 5), que a mesclagem e a anonimização não têm volta e que o seed rodado de novo recria o hóspede para anonimizar, e mostra a saída real do seed (as contagens e as linhas novas). Os passos 0 a 39 do M4 ficam iguais, salvo onde citam o arquivo do roteiro, a lista de arquivos do pacote, a saída do seed e as remissões ao fim.
- **Pacote e documentos:** o `tools/server-env/package.sh` leva o `roteiro-m5.md` além dos anteriores, no padrão de como leva o do M4; o `tools/server-env/LEIA-ME.md` e o `README.md` passam a apontar o `roteiro-m5.md` como o atual.
- **Arquivos do testador:** confira `git log --format=%B -- <arquivo> | grep -c '^Soul: testador'` antes de alterar um teste ou script de `tests/`; com contagem maior que zero, não o altere e reporte `DONE_WITH_CONCERNS` com o que ele acusa (as travas do roteiro e do pacote são do testador: elas ganham o M5 num despacho escopado dele, antes da revisão da fatia).
- **Verificação da tarefa:** `timeout 1500 ./gradlew :demo-seed:test :demo-seed:ktlintCheck :demo-seed:detekt :demo-seed:detektMain :demo-seed:detektTest`; script de `tools/` ou `tests/`: `bash tests/run.sh tests/<arquivo>.sh`. Em primeiro plano; nunca `./gradlew --stop`; nenhum laço de espera. O desenvolvedor não roda o seed nem verificações ao vivo (não há credenciais na sessão dele).

## Review Focus

1. **Seed rodado duas vezes** não duplica o hóspede restrito, a restrição nem o anexo. Teste: `secondRunKeepsEverything` (Task 1).
2. **A demo retirou a restrição e o seed roda de novo:** o seed não a recoloca. Teste: `liftedRestrictionIsNotPutBack` (Task 1).
3. **Envio do anexo recusado ou sem permissão:** o seed avisa e segue, com os outros itens criados. Teste: `refusedUploadWarnsAndGoesOn` (Task 1).
4. **`detail` marcado do servidor** não sai na mensagem nem na causa. Teste: `serverDetailIsRedacted` (Task 1).
5. **Texto entre aspas do roteiro que não existe no código, ou pacote sem o `roteiro-m5.md`:** as travas do testador acusam (Task 2, despacho escopado).

## Interfaces

- `demo-seed/.../data/GuestCareCatalog.kt` (Task 1): os três itens — `GuestCareSpec(toAnonymize: CareGuestSpec, restricted: CareGuestSpec, restrictionReason: String, attachmentPurpose: String)`, com nome, CPF fictício, nascimento e nacionalidade em `CareGuestSpec`.
- `demo-seed/.../guestcare/GuestCareGateway.kt` (Task 1): `interface GuestCareGateway { suspend fun guestId(cpf: String): String?; suspend fun createGuest(spec: CareGuestSpec): String; suspend fun isRestricted(guestId: String): Boolean; suspend fun restrict(guestId: String, reason: String); suspend fun attachmentCount(guestId: String): Int; suspend fun attach(guestId: String, purpose: String, extension: String, bytes: ByteArray) }`; `SdkGuestCareGateway` sobre o `sdk`.
- `demo-seed/.../guestcare/GuestCareSeeder.kt` (Task 1): `GuestCareSeeder(gateway, report).seed(spec: GuestCareSpec)`, chamado pelo `DemoSeed` depois do `DuplicatePairSeeder`.
- `SeedReport` (Task 1): `careGuest(kind, created: Boolean)` e `attachment(created: Boolean)`, com as linhas "hóspede para anonimizar: criado | já existia", "hóspede na lista de restrição: criado | já existia" e "anexo de hóspede: criado | já existia".

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-24).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (não há `ARCHITECTURE.md`); não muda contrato público (o seed só consome operações do contrato fixado, como os outros seeders: criar hóspede, incluir na lista de restrição, enviar e vincular anexo), persistência, fronteira de módulo nem traz peça nova de runtime; nenhuma mudança no `app`, no `core` nem no `design`. O `GuestCareSeeder` segue o padrão dos seeders e adaptadores existentes, e o roteiro e o pacote seguem o gate do M4, cujo plano também teve a revisão dispensada.
- A `revisor-seguranca` confere esta dispensa contra o diff na revisão final.

---

### Task 1: O seed do cuidado com o cadastro

**Objetivo:** o `GuestCareSeeder`, a porta, o adaptador e o catálogo (Interfaces), ligados no `DemoSeed`, com as linhas do relatório, pelas Global Constraints.

**Critérios de aceite:**
- `GuestCareSeederTest` (novo, porta falsa): `createsTheThreeItemsOnAFreshServer`; `secondRunKeepsEverything`; `liftedRestrictionIsNotPutBack` (hóspede restrito achado e fora da lista: não chama `restrict`); `anonymizedGuestIsCreatedAgain` (o CPF não é mais achado: cria outro e o relatório diz "criado"); `refusedUploadWarnsAndGoesOn`; `reportLinesSayCreatedOrKept`.
- `SdkGuestCareGatewayTest` (novo, `MockEngine`): `createGuestSendsOnlyFictitiousData`; `restrictSendsTheReason`; `attachUploadsWithAUuidV7ClientFileIdAndTheNeutralName` (`anexo.png`, finalidade `guests.id-document-photo`, o vínculo com o `fileId` devolvido); `serverDetailIsRedacted`.
- `GuestCareCatalogTest`: os CPFs são de `FictitiousDocuments`, distintos dos do `DemoCatalog` e do `DuplicatePairCatalog`; os nomes começam por "Hóspede Fictício"; o PNG gerado decodifica como imagem e tem menos de 100 KB.
- O `DemoCatalog.kt` não muda (as travas dos roteiros o leem por texto): `bash tests/run.sh` continua verde.
- O `smokeTest` compila e, se confere contagens, está atualizado (o desenvolvedor diz no relatório o que ele confere).
- Verifica: `timeout 1500 ./gradlew :demo-seed:test :demo-seed:ktlintCheck :demo-seed:detekt :demo-seed:detektMain :demo-seed:detektTest` e `bash tests/run.sh`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/guestcare/` (novos: `GuestCareGateway.kt`, `GuestCareSeeder.kt`), `demo-seed/.../sdk/SdkGuestCareGateway.kt` (novo), `demo-seed/.../data/GuestCareCatalog.kt` (novo), `demo-seed/.../data/SeedReport.kt`, `demo-seed/.../DemoSeed.kt`, e a fiação do `sdk` do seed (o que monta os adaptadores); `demo-seed/src/smokeTest/` se preciso; testes do `demo-seed`.

**Tamanho:** ~55 min; 7 arquivos de produção (4 novos).

**Depende de:** nenhuma.

### Task 2: O roteiro do M5, o pacote e os documentos que o apontam

**Objetivo:** o `docs/demo/roteiro-m5.md`, o `package.sh` levando-o, e o `LEIA-ME.md` e o `README.md` apontando-o como o atual, pelas Global Constraints. As travas do roteiro e do pacote (`tests/test_roteiro_*`, `tests/test_package_roteiro_*`, `tests/test_docs.sh` se for do testador) são do testador: o desenvolvedor não as altera; reporta `DONE_WITH_CONCERNS` com o que elas acusarem, e o orquestrador despacha o testador, escopado, para estendê-las ao M5 antes da revisão da fatia.

**Critérios de aceite:**
- O roteiro existe, acumula o do M4 (os passos 0 a 39 iguais, salvo nas citações do arquivo, da lista do pacote, da saída do seed e das remissões ao fim) e cobre os oito blocos do M5 das Global Constraints, na ordem, cada passo com "Resultado esperado" e "Reprovação"; diz o que não tem volta (mesclar, anonimizar) e a recriação no dia; mostra a saída do seed como o `SeedReport` a imprime (com as linhas da Task 1 e a do par de duplicados); cada texto entre aspas dos passos novos existe no código (conferido pelo desenvolvedor com `grep`, e listado no relatório).
- O roteiro não traz senha, PIN nem dado real; o CNPJ de exemplo é fictício e válido (dígitos verificadores certos; o desenvolvedor diz no relatório como o gerou).
- `bash tools/server-env/package.sh` (com os JARs gerados antes por `timeout 1500 ./gradlew :app:desktopJar :demo-seed:seedJar`) põe o `roteiro-m5.md` em `build/demo-package/`; os testes de pacote existentes continuam verdes ou acusam só a falta do M5 nas travas do testador (listado no relatório).
- Verifica: os comandos acima e `bash tests/run.sh` (todos os scripts), com a lista do que as travas do testador acusam.

**Áreas tocadas:** `docs/demo/roteiro-m5.md` (novo), `tools/server-env/package.sh`, `tools/server-env/LEIA-ME.md`, `README.md`.

**Tamanho:** ~60 min; 1 script, 2 documentos e o roteiro. Se passar de 60 min, o desenvolvedor para e devolve ao orquestrador.

**Depende de:** Task 1 (as linhas do relatório do seed, os nomes dos hóspedes do `GuestCareCatalog` que o roteiro cita).

---

## Fora de escopo, por decisão do plano

- Funcionalidade nova no `app`.
- Rodar o roteiro no Windows: fica com o usuário (regra 7).

## Fechamento (orquestrador)

- **Clone limpo:** num clone novo do branch, em pasta temporária: `./gradlew build`, `bash tests/run.sh` e `./gradlew ktlintCheck detekt` verdes (critério 1).
- **Ambiente recriado no dia (regra 5):** `down -v`, `up -d`, o seed (tempo medido: menos de 2 minutos; e de novo, para a idempotência), o `smokeTest` (critério 2) e as verificações ao vivo do M5 (`LiveGuestProfileCheck`, `LiveGuestPrivacyCheck`, `LiveGuestAttachmentCheck`, `LiveGuestMergeCheck`, `LiveGuestRestrictionCheck`, `LiveGuestRightsCheck`, `LiveCompanyCheck`).
- **Pacote:** `./gradlew :app:desktopJar :demo-seed:seedJar` e `tools/server-env/package.sh`; o `VERSAO.txt` com o `front_commit`.
- **Windows (regra 7):** a etapa fica `#em-andamento`, "Aguardando o Windows", na lista "Validações acumuladas no Windows" do README dos marcos, junto com os itens 5 (M4 E05) e 6 (M0 E04).

## Testador de etapa

Uma vez, sobre `MERGE_BASE..HEAD`, com foco nos `Riscos:`: o seed rodado duas vezes, com a restrição retirada, com o hóspede anonimizado, sem permissão de anexo e com o servidor recusando cada escrita; o `detail` marcado em todos os caminhos do `SdkGuestCareGateway`; a imagem gerada (tamanho, formato, sem metadado); o roteiro com texto entre aspas que não existe no código, sem senha impressa e com os passos do M4 intactos; o pacote sem o `roteiro-m5.md`.
