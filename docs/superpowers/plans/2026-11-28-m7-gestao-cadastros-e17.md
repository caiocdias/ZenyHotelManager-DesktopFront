# M7 E17 — Carga inicial de implantação — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` novo, em série.

**Goal:** o administrador carrega pela API, a partir de um arquivo JSON que ele preenche (modelo gerado pela ferramenta), a configuração que ainda não tem tela no recorte de inauguração, de forma idempotente e com o arquivo inteiro validado antes da primeira escrita.

**Architecture:** a ferramenta é um segundo ponto de entrada do módulo `demo-seed` (pacote novo `com.zeny.desktop.seed.load`, classe principal `com.zeny.desktop.seed.load.LoadMainKt`), que reaproveita a sessão do administrador (`AdminSignIn`, `SdkSessionFactory`), os adaptadores `Sdk*Gateway` onde servem e o padrão "confere antes de criar" do seed, sem o `DemoCatalog` nem nenhum dado fictício (trava estática `tests/test_load_fence.sh`). A execução tem três fases: (1) ler e validar o arquivo inteiro, sem rede; (2) com a sessão aberta, ler o servidor (ativos e inativos) e resolver todas as referências do arquivo — cada uma existe no próprio arquivo ou no servidor —, recusando o arquivo com a lista de erros se faltar alguma ou se houver ambiguidade, ainda sem escrever; (3) escrever na ordem das dependências, cada item criado só se ainda não existe pela chave natural. O arquivo usa JSON lido com `kotlinx.serialization.json` (`Json.parseToJsonElement`, já no classpath do `demo-seed` pelo `sdk`), sem plugin nem dependência nova. Nenhum segredo vai no arquivo: ele só nomeia a variável de ambiente `ZENY_LOAD_USER_*` que guarda a senha provisória e o PIN de cada usuário. A carga roda do notebook contra a VPS por `https://`; o pacote de produção não a leva.

**Tech Stack:** Kotlin/JVM 25, Gradle 9.8.1, `kotlinx.serialization.json` (árvore `JsonElement`), `core` e `sdk` do projeto, JUnit 5 com `kotlin-test`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E17 — Carga inicial de implantação" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.1, §6.2 e §7.2 e o contrato `api/openapi.yaml` do pin `c942a356df5f`.

**Riscos:** autenticação ou autorização (cria roles com concessões e limites e usuários); dado pessoal ou segredo (senha do administrador, senhas provisórias e PINs, nomes de colaboradores e logins); parsing de entrada externa não confiável (o arquivo de carga, inclusive os nomes de variável que ele cita); escrita destrutiva de dados (o `PUT` do tipo de limpeza troca a lista inteira de créditos — mitigado pela mescla: nunca remove linha lida); concorrência (`If-Match` e `412` no tipo de limpeza — no `412`, relê e mescla de novo sobre a leitura nova, uma vez, nunca reenvia o corpo antigo).

## Decisões (vão ao handoff, em "Decisões para o usuário")

- **Onde a carga vive:** segundo ponto de entrada no `demo-seed` (escolhida: reaproveita sessão, adaptadores e redação de segredos sem nova fronteira de build). Descartadas: módulo `deploy-load` novo (exigiria extrair a infraestrutura comum para outro módulo ou depender do `demo-seed` inteiro) e módulo de infraestrutura compartilhado (mais uma fronteira). A separação do catálogo fictício é garantida pela trava `tests/test_load_fence.sh`; o ADR 0006 continua valendo para o seed.
- **Formato:** JSON lido em árvore, com `version: 1` e recusa de chave desconhecida. Descartados: YAML/TOML (dependência nova) e CSV (não representa listas aninhadas).
- **Segredos dos usuários:** variável de ambiente nomeada no arquivo, restrita a `ZENY_LOAD_USER_[A-Z0-9_]{1,60}`. Descartados: arquivo separado de segredos e prompt interativo.
- **Atualização de existentes:** só os tipos de limpeza existentes são atualizados (créditos mesclados e vínculo de modelo quando o arquivo o define); qualquer outro item existente fica como está e o relatório avisa a divergência. Inativos não são reativados.

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru para o operador; enum extensível tolerado; uma `Idempotency-Key` por intenção; `ETag` e `If-Match` com `412` tratado; permissões efetivas, com o servidor decidindo; dinheiro com `BigDecimal`, nunca `Double`.
- Autorização: a ferramenta nunca decide regra de delegação nem de escopo; o `403` e o `422` do servidor viram uma linha em pt-BR e o código de saída 1.
- Segredos: senhas e PINs vão só no corpo da requisição; nunca em log, saída, mensagem de erro, `toString`, arquivo de carga nem modelo gerado. Use o tipo `Secret` existente (`demo-seed/src/main/kotlin/com/zeny/desktop/seed/cli/Secret.kt`).
- Dado pessoal: o relatório e as mensagens não trazem nome de pessoa nem `login`; identificam o item pelo caminho no arquivo (`$.users[2]`).
- Alterações por `PUT`: todo campo que a carga não define vai com o valor lido (ADR 0016); campos com padrão sempre explícitos (ADR 0014).
- Exclusão: a carga nunca desativa, reativa nem apaga nada, e nunca remove linha de crédito lida.
- Endereço: a ferramenta aplica `ServerUrl.check` (E18): `http://` só na rede local; `https://` aceito.
- Idioma: mensagens ao operador e documentação em pt-BR; código e identificadores em inglês.
- Servidor: só leitura; o pin não muda. Nenhuma dependência nova no catálogo.
- Fora de escopo: o catálogo fictício, as reservas da demo, hotel, UHs, áreas, tipos de UH e tarifas (têm tela), a escala (E09 / M6 E06), a recriação do ambiente.

## Review Focus

1. Arquivo com erro em mais de um lugar (chave desconhecida, tipo errado, referência que não está nem no arquivo nem no servidor): o operador vê **todos** os erros, cada um com o caminho no arquivo (`$.cleaningTypes[2].credits[0].roomType`), e nada é escrito — inclusive quando o erro só aparece na fase 2.
2. Segunda execução com o mesmo arquivo depois de uma falha no meio da primeira (inclusive entre criar e publicar um modelo): completa o que faltou sem duplicar, e o relatório diz "criado" / "já existia" / "atualizado" por item.
3. Variável de ambiente nomeada no arquivo fora do padrão `ZENY_LOAD_USER_*`, ausente, vazia ou fora do tamanho (senha 12–128, PIN 4–8): erro de validação com o nome da variável, nunca com o valor.
4. Tipo de limpeza de sistema (`CHECKOUT`, `STAYOVER`, …) no arquivo: a carga atualiza créditos (mesclados) e modelo pelo `PUT` com `If-Match`, reenviando os campos lidos; a `key` do servidor não muda (não vai no corpo); uma segunda execução sem diferença não faz `PUT`.
5. JSON malformado, vazio, BOM UTF-8, UTF-8 inválido, chave repetida no mesmo objeto, arquivo maior que 1 MiB, número com fração ou entre aspas onde o contrato pede inteiro: recusado com mensagem em pt-BR, sem pilha.


## Revisão de arquitetura

- **Veredito:** aprovado com notas (`revisor-arquitetura`, opus, rodada única, agente `acf393f552f7442de`). 0 Críticos, 9 Importantes, 12 Menores.
- **Aplicados no plano:** I1 (seção "Decisões" com as alternativas, trava `tests/test_load_fence.sh`, design §6.1), I2 (créditos mesclados, campo ausente reenvia o lido, divergência no relatório), I3 (variáveis restritas a `ZENY_LOAD_USER_*`, sem repetir senha), I4 (`createRole` próprio com `limits`, sem `ensureRole`), I5 (overload do `AdminSignIn.open` com a dica da variável), I6 (opt-ins ao vivo no `build.gradle.kts` e `test_seed_live_optins.sh`), I7 (chaves sem diferenciar maiúsculas, inativos lidos, ambiguidade é erro), I8 (modelo `HOUSEKEEPING` com `context`/`applicability` explícitos, rascunho publicado na retomada), I9 (`Riscos:` com escrita destrutiva e concorrência; critério ao vivo com `LiveLoadCheck` e tipo de UH na pré-condição; `resetPin` retirado), M1–M11.
- **Notas não verificadas pelo revisor (ficam para a execução):** se o servidor aceita `PUT` num tipo de limpeza inativo (`TURNDOWN`); unicidade de nome de setor, turno e modelo (tratada como ambiguidade); pré-condições do fechamento do dia manual num ambiente sem reservas; comportamento de chave JSON repetida no `parseToJsonElement` da versão travada (a regra é recusar; o leitor precisa detectar).

---

### Task 1: Arquivo de carga — modelo, leitura, validação, modelo gerado e linha de comando

**Objetivo:** o operador gera o modelo do arquivo, preenche e valida o arquivo inteiro sem tocar o servidor. Entrega o modelo de dados do arquivo, o leitor/validador estrito, o gerador do modelo, a linha de comando da carga, as tarefas Gradle e a trava contra o catálogo fictício, com a fase 3 ainda ausente.

**Critérios de aceite:**
- `LoadFileReaderTest`: um arquivo com todas as seções válidas vira `LoadFile` com os valores do JSON; seções omitidas viram listas vazias.
- `LoadFileReaderTest`: um arquivo com três erros em seções diferentes (chave desconhecida, `credits: 1.5`, `frequencyDays: 0`) devolve `LoadFileResult.Invalid` com os três erros, cada um com o caminho JSON (`$.cleaningTypes[0].credits[0].credits`), em pt-BR.
- `LoadFileReaderTest`: JSON malformado, vazio, com BOM (aceito, o BOM é ignorado), UTF-8 inválido (recusado, decoder com `CodingErrorAction.REPORT`), chave repetida no mesmo objeto (recusada), maior que 1 MiB (recusado sem ler o resto), `version` diferente de `1` e duplicatas de chave natural dentro do próprio arquivo (dois tipos com o mesmo `code`, dois usuários com o mesmo `login` em maiúsculas diferentes) são tratados como diz o caso.
- `LoadFileReaderTest`: as regras do servidor conferidas localmente: créditos de 1 a 100, até 200 linhas por tipo e cada tipo de UH uma vez só; `frequencyDays` inteiro de 1 a 365; número entre aspas recusado; faxina com exatamente um entre `room` e `area`; horário `HH:mm`; `login` de 3 a 100 caracteres com letras, dígitos e `. _ @ + -`; códigos (`cleaningTypes[].code`, `transactionCodes[].code`) em `^[A-Z0-9_-]{1,20}$`; concessão com escopo entre os do contrato (conforme `api/openapi.yaml`); `serviceChargeRate` lido de `JsonPrimitive.content` para `BigDecimal`; modelo de checklist com `context` e `applicability` explícitos (ADR 0014).
- `LoadFileReaderTest`: `passwordEnv`/`pinEnv` fora de `^ZENY_LOAD_USER_[A-Z0-9_]{1,60}$` (casos `ZENY_LOAD_ADMIN_PASSWORD`, `ZENY_SEED_ADMIN_PASSWORD`, `PATH`) e o mesmo nome de `passwordEnv` em dois usuários dão erro com o caminho `$.users[i].passwordEnv`.
- `LoadSecretsTest`: usuário que nomeia `passwordEnv`/`pinEnv` com a variável ausente, vazia ou fora de 12–128 (senha) / 4–8 dígitos (PIN) dá erro com o nome da variável; nenhuma mensagem nem `toString` contém o valor.
- `LoadTemplateTest`: o modelo gerado por `LoadTemplate.render()` é lido por `LoadFileReader` sem erro, traz um exemplo de cada seção e nenhum valor de segredo (só nomes de variável `ZENY_LOAD_USER_*`).
- `LoadArgsTest`: `--template ARQUIVO` grava o modelo e não abre sessão; `--template` sobre arquivo existente recusa sem sobrescrever; `--file ARQUIVO` exige `--server` e `--admin-login` (ou `ZENY_LOAD_SERVER`, `ZENY_LOAD_ADMIN_LOGIN`) e a senha só por `ZENY_LOAD_ADMIN_PASSWORD` (e a nova, opcional, por `ZENY_LOAD_ADMIN_NEW_PASSWORD`), sem argumento de linha de comando para senha; `--check` valida sem escrever; `http://hotel.exemplo.com` recusado por `ServerUrl.check`.
- `./gradlew :demo-seed:load --args="--help"` imprime o uso; `./gradlew :demo-seed:loadJar` gera `demo-seed/build/libs/zeny-load.jar` executável, ligado ao `assemble` por uma linha própria (`tasks.assemble { dependsOn(loadJar) }`, sem tocar a do `seedJar`, que `tests/test_seed_jar_ataque.sh` confere literalmente); `tests/test_load_jar.sh` confere `java -jar … --help`.
- `tests/test_load_fence.sh`: nenhum arquivo de `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/` cita `com.zeny.desktop.seed.data.`, `DemoCatalog`, `FictitiousDocuments` nem `GuestCareCatalog`, por import ou nome qualificado; o teste prova que acha uma citação plantada.
- Verificação rápida verde: `./gradlew :demo-seed:test --tests 'com.zeny.desktop.seed.load.*' :demo-seed:ktlintCheck :demo-seed:detekt` e `bash tests/run.sh tests/test_load_jar.sh` e `bash tests/run.sh tests/test_load_fence.sh`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/` (novo), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/` (novo), `demo-seed/build.gradle.kts` (tarefas `load` e `loadJar`, no padrão de `run` e `seedJar`), `tests/test_load_jar.sh` e `tests/test_load_fence.sh` (novos).

**Tamanho:** ~55 min; 6 arquivos de produção (`LoadFile.kt`, `LoadFileReader.kt`, `LoadSecrets.kt`, `LoadTemplate.kt`, `LoadArgs.kt`, `LoadMain.kt`) mais o `build.gradle.kts`.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `data class LoadFile(val version: Int, val departments: List<DepartmentLoad>, val shifts: List<ShiftLoad>, val checklistTemplates: List<ChecklistTemplateLoad>, val cleaningTypes: List<CleaningTypeLoad>, val scheduledCleanings: List<ScheduledCleaningLoad>, val roles: List<RoleLoad>, val users: List<UserLoad>, val employees: List<EmployeeLoad>, val cashPoints: List<CashPointLoad>, val transactionCodes: List<TransactionCodeLoad>)`, com as chaves naturais: setor por `name` (ou `key` dos seis pré-carregados: `RECEPTION`, `HOUSEKEEPING`, …), turno por (`department`, `name`), modelo de checklist por `name`, tipo de limpeza por `code`, faxina por (`room` número ou `area` nome, `cleaningType` code), role por `name` (sem diferenciar maiúsculas), usuário por `login` (sem diferenciar maiúsculas), colaborador pelo `userLogin` vinculado ou por (`department`, `name`), ponto de caixa por `name` (sem diferenciar maiúsculas), código de lançamento por `code`. Referências a tipo de UH por `code`, UH por `number`, área por `name`. Campos dos itens: os do `*Request` correspondente do contrato, com referências por chave natural no lugar de ids; `RoleLoad` traz `grants` com escopo e `limits` explícitos. Cada item guarda o próprio caminho no arquivo (`path: String`) para as mensagens.
- `UserLoad(login, name, roles: List<String>, passwordEnv: String, pinEnv: String?)`; `toString` sem nome nem `login`. Idem `EmployeeLoad`.
- `data class LoadError(val path: String, val message: String)`; `sealed interface LoadFileResult { data class Ok(val file: LoadFile); data class Invalid(val errors: List<LoadError>) }`.
- `object LoadFileReader { fun read(bytes: ByteArray): LoadFileResult }`.
- `object LoadSecrets { fun resolve(file: LoadFile, env: Map<String, String>): LoadSecretsResult }` com `Ok(val passwords: Map<String, Secret>, val pins: Map<String, Secret>)` pelo `login` normalizado, ou `Invalid(errors)`.
- `object LoadTemplate { fun render(): String }`.
- `data class LoadConfig(val server: ServerUrl, val adminLogin: String, val adminPassword: Secret, val adminNewPassword: Secret?, val file: Path, val checkOnly: Boolean)`; `LoadArgs.parse(args, env): LoadParse` (`Ok`, `Template(path)`, `Help`, `Invalid(message)`).
- `fun runLoadCli(args: List<String>, env: Map<String, String>, out: PrintStream, err: PrintStream, load: suspend (LoadConfig, LoadFile, LoadSecretsResult.Ok, (String) -> Unit) -> Int): Int`, com códigos 0 concluído/ajuda/modelo gravado, 1 falha da carga ou arquivo recusado, 2 uso inválido. Nesta fatia, `load` é um parâmetro; a Task 2 liga a implementação.

### Task 2: Execução da carga — referências, idempotência e governança

**Objetivo:** com o arquivo válido, a ferramenta abre o administrador, resolve todas as referências contra o arquivo e o servidor antes de escrever e carrega, sem duplicar, setores, turnos, modelos de checklist (criados e publicados), tipos de limpeza (novos criados; existentes, inclusive os de sistema, com créditos mesclados e modelo atualizado por `PUT` com `If-Match`) e faxinas programadas. Depois da carga num ambiente sem o `demo-seed`, o fechamento do dia gera as tarefas de governança da nova data.

**Critérios de aceite:**
- `LoadRunnerTest` (portas falsas): a carga de um arquivo cria cada item uma vez; a segunda execução com o mesmo arquivo não chama nenhuma criação nem `PUT` e o relatório marca tudo "já existia".
- `LoadRunnerTest`: referência que não está nem no arquivo nem no servidor (tipo de UH, UH, área, setor, modelo) em qualquer seção, nome com mais de um resultado no servidor (setor, turno, modelo), e modelo vinculado a tipo de limpeza que não é do contexto `HOUSEKEEPING` ou está inativo dão a lista de erros com o caminho e **nenhuma** escrita (as portas falsas registram zero chamadas de escrita).
- `LoadRunnerTest`: registro existente inativo (ou com maiúsculas diferentes) conta como "já existia (inativo)" e não é recriado nem reativado; faxina existente inativa aparece "(inativa)".
- `LoadRunnerTest`: falha no meio (a porta falsa lança na terceira criação) sai com código 1 e uma linha em pt-BR; a segunda execução completa sem duplicar; rascunho de modelo deixado entre criar e publicar é publicado na segunda execução com o `ETag` lido (padrão do `ChecklistSeeder`), e o tipo é vinculado.
- `LoadRunnerTest`: tipo existente com créditos lidos para 3 tipos de UH e arquivo com 1 → `PUT` com os 3, um deles alterado, com o `ETag` lido e todos os campos lidos que o arquivo não define (ADR 0016); `checklistTemplate` ausente no arquivo reenvia o `checklistTemplateId` lido (inclusive `null`) e o corpo nunca leva `""`; `name`/`defaultPriority`/`requiresInspection` divergentes do arquivo vão com o valor lido e o relatório diz "atualizado; campos do arquivo ignorados: …"; `412` relê, mescla de novo e tenta uma vez.
- `LoadRunnerTest`: a saída da carga e as mensagens de erro não contêm a senha do administrador (teste com uma senha marcada que procura o valor em toda a saída).
- `AdminSignInTest` (existente, estendido): o overload novo `open(login, password, newPassword, newPasswordHint)` cita na mensagem a dica passada (`ZENY_LOAD_ADMIN_NEW_PASSWORD` na carga); o `open(SeedConfig)` mantém a dica `--admin-new-password (ou ZENY_SEED_ADMIN_NEW_PASSWORD)`.
- `LiveLoadCheck` (`demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/LiveLoadCheck.kt`, opt-in `ZENY_LOAD_LIVE=1`, no padrão de `LiveConfigCheck`), rodada com `(set -a; . <arquivo de segredos do tools/server-env>; set +a; ZENY_LOAD_LIVE=1 ZENY_LOAD_SERVER=http://127.0.0.1:8088 ./gradlew :demo-seed:test --tests '*LiveLoad*' --rerun)` contra o `zeny-front` recriado **sem** o `demo-seed` (`tools/server-env`: `down -v`, `up -d`): com um tipo de UH, uma área e uma UH criados pela própria verificação como pré-condição, a carga de um arquivo com um modelo de checklist, créditos num tipo de sistema e uma faxina programada na área roda duas vezes sem duplicata (contagem por listagem) e o fechamento do dia manual (`EndOfDayFacade` do `core`) gera ao menos a tarefa da faxina na nova data. A execução vai ao relatório da fatia com as linhas-chave; a senha vem só de variável de ambiente.
- `demo-seed/build.gradle.kts` declara `ZENY_LOAD_LIVE` e `ZENY_LOAD_SERVER` como `inputs.property(... environmentVariable(...).orElse(""))` de `tasks.test` (nunca senha); `bash tests/run.sh tests/test_seed_live_optins.sh` verde.
- Verificação rápida verde: `./gradlew :demo-seed:test --tests 'com.zeny.desktop.seed.load.*' --tests 'com.zeny.desktop.seed.people.AdminSignIn*' :demo-seed:ktlintCheck :demo-seed:detekt` e `bash tests/run.sh tests/test_seed_live_optins.sh`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/` (runner, resolução de referências, relatório, portas), `demo-seed/src/main/kotlin/com/zeny/desktop/seed/sdk/` (adaptador `SdkLoadGateway` sobre `seed.core` e as `<Tag>Api`, com `@OptIn(RawSdkAccess)` como os demais; `SdkStaffGateway` e `SdkChecklistGateway` só onde servirem — os modelos daqui são `HOUSEKEEPING` e as listagens incluem inativos), `demo-seed/src/main/kotlin/com/zeny/desktop/seed/people/UserSeeder.kt` (overload do `AdminSignIn.open`), `demo-seed/build.gradle.kts` (opt-ins ao vivo), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/`, `demo-seed/src/test/kotlin/com/zeny/desktop/seed/people/AdminSignInTest.kt`.

**Tamanho:** ~60 min; até 9 arquivos de produção.

**Depende de:** Task 1 (`LoadFile`, `LoadError`, `LoadSecretsResult.Ok`, `LoadConfig`, `runLoadCli`).

**Interfaces (produz):**
- `interface LoadGateway` com as leituras usadas na fase 2, incluindo inativos (`roomTypes()`, `rooms()`, `areas()`, `departments()`, `shifts()`, `checklistTemplates()` com contexto, estado e versão publicada, `cleaningTypes()` com `ETag`, `scheduledCleanings()`) e as escritas da fase 3 (`createDepartment`, `createShift`, `createChecklistTemplate`, `publishChecklistTemplate(id, etag)`, `createCleaningType`, `updateCleaningType(id, etag, request)`, `createScheduledCleaning`); a Task 3 acrescenta as de roles, usuários, colaboradores, pontos de caixa e códigos de lançamento.
- `class LoadRunner(gateway: LoadGateway, report: LoadReport)` com `suspend fun run(file: LoadFile, secrets: LoadSecretsResult.Ok, checkOnly: Boolean): LoadOutcome` (`Done(report)`, `Checked` ou `Refused(errors: List<LoadError>)`), com as fases 2 e 3 separadas: nenhuma escrita antes de a resolução terminar sem erro; com `checkOnly`, para depois da fase 2.
- `class LoadReport` com uma linha por item, identificado pelo caminho: `criado`, `já existia`, `já existia (inativo)`, `já existia (diferente do arquivo, não alterado)` ou `atualizado`, sem nome de pessoa, `login` nem segredo.
- `object LoadProgram { suspend fun run(config: LoadConfig, file: LoadFile, secrets: LoadSecretsResult.Ok, out: (String) -> Unit): Int }`, ligado em `LoadMain.kt` no lugar do parâmetro da Task 1.
- `AdminSignIn.open(login: String, password: Secret, newPassword: Secret?, newPasswordHint: String): S`.

### Task 3: Seções de acesso, pessoal e financeiro, e o guia de implantação

**Objetivo:** a carga também cria, sem duplicar, roles com concessões e limites, usuários com senha provisória e PIN vindos das variáveis nomeadas no arquivo, colaboradores (com o usuário vinculado pelo `login`; exigidos pela distribuição das tarefas, que "balanceia os créditos entre as camareiras escaladas" — a escala fica fora, E09), pontos de caixa e códigos de lançamento — as seções opcionais que o usuário preenche na linha de corte se a E05 ou a E07 não estiverem concluídas — e o operador tem o guia de uso.

**Critérios de aceite:**
- `LoadRunnerAccessTest`: role nova criada por `createRole(RoleRequest)` com exatamente as concessões e os `limits` do arquivo, sempre explícitos; role existente (pelo nome, sem diferenciar maiúsculas, ativa ou não) não é alterada e aparece "já existia" (ou "já existia (diferente do arquivo, não alterado)" se as concessões diferem); concessão recusada pelo servidor (`403`/`422`) vira uma linha em pt-BR com o caminho, sem decidir delegação no front. O `SdkUserGateway.ensureRole` do seed não é usado.
- `LoadRunnerAccessTest`: usuário novo criado (reaproveitando `SdkUserGateway.createUser`) com a senha provisória e o PIN das variáveis e as roles do arquivo; usuário existente (login com maiúsculas diferentes inclusive) não tem senha, PIN nem roles mexidos ("já existia"); a resolução recusa antes de escrever role citada que não está nem no arquivo nem no servidor.
- `LoadRunnerAccessTest`: colaborador vinculado a `userLogin` criado depois do usuário; existente (pelo vínculo ou por setor e nome) não duplica; `toString` e relatório sem nome de pessoa nem `login`.
- `LoadRunnerFinanceTest`: ponto de caixa por `name` (sem diferenciar maiúsculas) e código de lançamento por `code` (incluindo inativos) criados uma vez; a segunda execução não cria nada; `blindClose` e os campos com padrão vão sempre explícitos (ADR 0014); `serviceChargeRate` como `BigDecimal`.
- `LoadRunnerOrderTest`: a ordem da fase 3 é setores → turnos → modelos → tipos de limpeza → faxinas → roles → usuários → colaboradores → pontos de caixa → códigos de lançamento.
- `docs/implantacao/carga-inicial.md` (novo, pt-BR): como gerar o modelo, cada seção e chave natural, as variáveis `ZENY_LOAD_*` (a senha do administrador do `.env` do servidor só por `ZENY_LOAD_ADMIN_PASSWORD`; as dos usuários por `ZENY_LOAD_USER_*`), `--check` antes da carga, rodar de novo depois de falha, que a carga não apaga, desativa nem reativa nada e mescla créditos, que roda do notebook contra a VPS por `https://` (não vai no pacote de produção), o aviso para não confundir `zeny-load.jar` com `demo-seed.jar` (que criaria dados fictícios no hotel real), e onde guardar e quando apagar o arquivo (traz nomes de colaboradores). `docs/demo/roteiro-inauguracao.md` ganha o passo da carga, depois do cadastro de hotel, UHs e tarifas pelas telas; o `README.md` e a tabela de comandos do `CLAUDE.md` ganham as linhas `load` e `loadJar`; o design §6.1 ganha, na linha do `demo-seed`, "e a carga inicial de implantação (`seed.load`), sem dado fictício".
- `tests/test_load_docs.sh`: o guia cita cada seção do modelo e cada variável; nenhuma `ZENY_LOAD_*PASSWORD` ou `*PIN` recebe valor literal no guia, no README nem no CLAUDE.md (no padrão de `tests/test_seed_jar_ataque.sh`).
- Verificação rápida verde: `./gradlew :demo-seed:test --tests 'com.zeny.desktop.seed.load.*' :demo-seed:ktlintCheck :demo-seed:detekt` e `bash tests/run.sh tests/test_load_docs.sh` e `bash tests/run.sh tests/test_seed_jar_ataque.sh`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/`, `demo-seed/src/main/kotlin/com/zeny/desktop/seed/sdk/` (`SdkLoadGateway`; reaproveitando `SdkUserGateway.createUser` e `SdkStaffGateway`), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/`, `docs/implantacao/`, `docs/demo/roteiro-inauguracao.md`, `docs/superpowers/specs/2026-11-10-front-desktop-design.md` (§6.1), `README.md`, `CLAUDE.md`, `tests/test_load_docs.sh`.

**Tamanho:** ~60 min; até 8 arquivos de produção.

**Depende de:** Task 2 (`LoadGateway`, `LoadRunner`, `LoadReport`, `LoadProgram`).

**Interfaces (consome):** as da Task 2; acrescenta a `LoadGateway` `roles()`, `users()`, `employees()`, `cashPoints()`, `transactionCodes()` (todos com inativos), `createRole`, `createUser`, `createEmployee`, `createCashPoint`, `createTransactionCode`.
