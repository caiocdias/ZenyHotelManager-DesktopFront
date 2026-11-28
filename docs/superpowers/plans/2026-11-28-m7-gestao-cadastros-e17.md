# M7 E17 — Carga inicial de implantação — Plano

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:subagent-driven-development. Cada `### Task` é uma fatia vertical, executada por um `desenvolvedor` novo, em série.

**Goal:** o administrador carrega pela API, a partir de um arquivo JSON que ele preenche (modelo gerado pela ferramenta), a configuração que ainda não tem tela no recorte de inauguração, de forma idempotente e com o arquivo inteiro validado antes da primeira escrita.

**Architecture:** a ferramenta é um segundo ponto de entrada do módulo `demo-seed` (pacote novo `com.zeny.desktop.seed.load`, classe principal `com.zeny.desktop.seed.load.LoadMainKt`), que reaproveita a sessão do administrador (`AdminSignIn`, `SdkSessionFactory`), os adaptadores `Sdk*Gateway` e o padrão "confere antes de criar" do seed, sem o `DemoCatalog` nem nenhum dado fictício. A execução tem três fases: (1) ler e validar o arquivo inteiro, sem rede; (2) com a sessão aberta, ler o servidor e resolver todas as referências do arquivo (tipos de UH, UHs, áreas, setores, modelos, roles, usuários), recusando o arquivo com a lista de erros se faltar alguma, ainda sem escrever; (3) escrever na ordem das dependências, cada item criado só se ainda não existe pela chave natural. O arquivo usa JSON lido com `kotlinx.serialization.json` (`Json.parseToJsonElement`, já no classpath do `demo-seed` pelo `sdk`), sem plugin nem dependência nova. Nenhum segredo vai no arquivo: ele só nomeia a variável de ambiente que guarda a senha provisória e o PIN de cada usuário.

**Tech Stack:** Kotlin/JVM 25, Gradle 9.8.1, `kotlinx.serialization.json` (árvore `JsonElement`), `core` e `sdk` do projeto, JUnit 5 com `kotlin-test`.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E17 — Carga inicial de implantação" (cópia em `etapa.md` do workspace), com o design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §7.2 e o contrato `api/openapi.yaml` do pin `c942a356df5f`.

**Riscos:** autenticação ou autorização (cria roles com concessões e usuários); dado pessoal ou segredo (senha do administrador, senhas provisórias e PINs, nomes de colaboradores); parsing de entrada externa não confiável (o arquivo de carga).

## Global Constraints

- Regras transversais do design §6.2: nada de JSON ou `code` cru para o operador; enum extensível tolerado; uma `Idempotency-Key` por intenção; `ETag` e `If-Match` com `412` tratado; permissões efetivas, com o servidor decidindo.
- Autorização: a ferramenta nunca decide regra de delegação nem de escopo; o `403` e o `422` do servidor viram uma linha em pt-BR e o código de saída 1.
- Segredos: senhas e PINs vão só no corpo da requisição; nunca em log, saída, mensagem de erro, `toString`, arquivo de carga nem modelo gerado. Use o tipo `Secret` existente (`demo-seed/src/main/kotlin/com/zeny/desktop/seed/cli/Secret.kt`).
- Alterações por `PUT`: todo campo que a carga não define vai com o valor lido (ADR 0016); campos com padrão sempre explícitos (ADR 0014).
- Exclusão: a carga nunca desativa nem apaga nada; só cria, e atualiza apenas os tipos de limpeza já existentes (créditos e modelo vinculado).
- Endereço: a ferramenta aplica `ServerUrl.check` (E18): `http://` só na rede local; `https://` aceito.
- Idioma: mensagens ao operador e documentação em pt-BR; código e identificadores em inglês.
- Servidor: só leitura; o pin não muda. Nenhuma dependência nova no catálogo.
- Fora de escopo: o catálogo fictício, as reservas da demo, hotel, UHs, áreas, tipos de UH e tarifas (têm tela), a recriação do ambiente.

## Review Focus

1. Arquivo com erro em mais de um lugar (chave desconhecida, tipo errado, referência inexistente no servidor): o operador vê **todos** os erros, cada um com o caminho no arquivo (`cleaningTypes[2].credits[0].roomType`), e nada é escrito — inclusive quando o erro só aparece na fase 2 (referência ao servidor).
2. Segunda execução com o mesmo arquivo depois de uma falha no meio da primeira: completa o que faltou sem duplicar, e o relatório diz "criado" / "já existia" / "atualizado" por item.
3. Variável de ambiente nomeada no arquivo ausente, vazia ou fora do tamanho (senha 12–128, PIN 4–8): erro de validação com o nome da variável, nunca com o valor.
4. Tipo de limpeza de sistema (`CHECKOUT`, `STAYOVER`, …) no arquivo: a carga atualiza créditos e modelo pelo `PUT` com `If-Match`, reenviando os campos lidos e mantendo a `key`; uma segunda execução sem diferença não faz `PUT`.
5. JSON malformado, arquivo vazio, BOM UTF-8, arquivo maior que 1 MiB, número com fração onde o contrato pede inteiro (`credits: 1.5`): recusado com mensagem em pt-BR, sem pilha.

---

### Task 1: Arquivo de carga — modelo, leitura, validação, modelo gerado e linha de comando

**Objetivo:** o operador gera o modelo do arquivo, preenche e valida o arquivo inteiro sem tocar o servidor. Entrega o modelo de dados do arquivo, o leitor/validador estrito, o gerador do modelo, a linha de comando da carga e as tarefas Gradle, com a fase 3 ainda ausente (o comando `--check` vale até a fase 1 nesta fatia).

**Critérios de aceite:**
- `LoadFileReaderTest`: um arquivo com todas as seções válidas vira `LoadFile` com os valores do JSON; seções omitidas viram listas vazias.
- `LoadFileReaderTest`: um arquivo com três erros em seções diferentes (chave desconhecida, `credits: 1.5`, `frequencyDays: 0`) devolve `LoadFileResult.Invalid` com os três erros, cada um com o caminho JSON (`$.cleaningTypes[0].credits[0].credits`), em pt-BR.
- `LoadFileReaderTest`: JSON malformado, vazio, com BOM (aceito, o BOM é ignorado), maior que 1 MiB (recusado sem ler o resto), `version` diferente de `1` e duplicatas de chave natural dentro do próprio arquivo (dois tipos com o mesmo `code`, dois usuários com o mesmo `login`) são tratados como diz o caso.
- `LoadFileReaderTest`: as regras do servidor conferidas localmente: créditos de 1 a 100, até 200 linhas por tipo e cada tipo de UH uma vez só; `frequencyDays` inteiro ≥ 1; faxina com exatamente um entre `room` e `area`; horário `HH:mm`; `login` não vazio; concessão com escopo entre os do contrato (`ALL`, `OWN`, … conforme `api/openapi.yaml`).
- `LoadSecretsTest`: usuário que nomeia `passwordEnv`/`pinEnv` com a variável ausente, vazia ou fora de 12–128 (senha) / 4–8 dígitos (PIN) dá erro com o nome da variável; nenhuma mensagem nem `toString` contém o valor.
- `LoadTemplateTest`: o modelo gerado por `LoadTemplate.render()` é lido por `LoadFileReader` sem erro, traz um exemplo de cada seção e nenhum valor de segredo (só nomes de variável `ZENY_LOAD_*`).
- `LoadArgsTest`: `--template ARQUIVO` grava o modelo e não abre sessão; `--file ARQUIVO` exige `--server` e `--admin-login` (ou `ZENY_LOAD_SERVER`, `ZENY_LOAD_ADMIN_LOGIN`) e a senha só por `ZENY_LOAD_ADMIN_PASSWORD` (sem argumento de linha de comando para senha); `--check` valida sem escrever; `http://hotel.exemplo.com` recusado por `ServerUrl.check`; `--template` sobre arquivo existente recusa sem sobrescrever.
- `./gradlew :demo-seed:load --args="--help"` imprime o uso; `./gradlew :demo-seed:loadJar` gera `demo-seed/build/libs/zeny-load.jar` executável (`java -jar … --help`, conferido por `tests/test_load_jar.sh`).
- Verificação rápida verde: `./gradlew :demo-seed:test --tests 'com.zeny.desktop.seed.load.*' :demo-seed:ktlintCheck :demo-seed:detekt` e `bash tests/run.sh tests/test_load_jar.sh`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/` (novo), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/` (novo), `demo-seed/build.gradle.kts` (tarefas `load` e `loadJar`, no padrão de `run` e `seedJar`), `tests/test_load_jar.sh` (novo).

**Tamanho:** ~50 min; 6 arquivos de produção (`LoadFile.kt`, `LoadFileReader.kt`, `LoadSecrets.kt`, `LoadTemplate.kt`, `LoadArgs.kt`, `LoadMain.kt`) mais o `build.gradle.kts`.

**Depende de:** nenhuma.

**Interfaces (produz):**
- `data class LoadFile(val version: Int, val departments: List<DepartmentLoad>, val shifts: List<ShiftLoad>, val checklistTemplates: List<ChecklistTemplateLoad>, val cleaningTypes: List<CleaningTypeLoad>, val scheduledCleanings: List<ScheduledCleaningLoad>, val roles: List<RoleLoad>, val users: List<UserLoad>, val employees: List<EmployeeLoad>, val cashPoints: List<CashPointLoad>, val transactionCodes: List<TransactionCodeLoad>)`, com as chaves naturais: setor por `name` (ou `key` dos seis pré-carregados: `RECEPTION`, `HOUSEKEEPING`, …), turno por (`department`, `name`), modelo de checklist por `name`, tipo de limpeza por `code`, faxina por (`room` número ou `area` nome, `cleaningType` code), role por `name`, usuário por `login`, colaborador por (`department`, `name`) ou pelo `userLogin` vinculado, ponto de caixa por `name`, código de lançamento por `code`. Referências a tipo de UH por `code`, UH por `number`, área por `name`. Campos dos itens: os do `*Request` correspondente do contrato, com referências por chave natural no lugar de ids.
- `UserLoad(login, name, roles: List<String>, passwordEnv: String, pinEnv: String?)`; `toString` sem nomes de pessoa.
- `data class LoadError(val path: String, val message: String)`; `sealed interface LoadFileResult { data class Ok(val file: LoadFile); data class Invalid(val errors: List<LoadError>) }`.
- `object LoadFileReader { fun read(bytes: ByteArray): LoadFileResult }`.
- `object LoadSecrets { fun resolve(file: LoadFile, env: Map<String, String>): LoadSecretsResult }` com `Ok(val passwords: Map<String, Secret>, val pins: Map<String, Secret>)` pelo `login`, ou `Invalid(errors)`.
- `object LoadTemplate { fun render(): String }`.
- `data class LoadConfig(val server: ServerUrl, val adminLogin: String, val adminPassword: Secret, val adminNewPassword: Secret?, val file: Path, val checkOnly: Boolean)`; `LoadArgs.parse(args, env): LoadParse` (`Ok`, `Template(path)`, `Help`, `Invalid(message)`).
- `fun runLoadCli(args: List<String>, env: Map<String, String>, out: PrintStream, err: PrintStream, load: suspend (LoadConfig, LoadFile, LoadSecretsResult.Ok, (String) -> Unit) -> Int): Int`, com códigos 0 concluído/ajuda/modelo gravado, 1 falha da carga ou arquivo recusado, 2 uso inválido. Nesta fatia, `load` é um parâmetro; a Task 2 liga a implementação.

### Task 2: Execução da carga — referências, idempotência e governança

**Objetivo:** com o arquivo válido, a ferramenta abre o administrador, resolve todas as referências contra o servidor antes de escrever e carrega, sem duplicar, setores, turnos, modelos de checklist (criados e publicados), tipos de limpeza (novos criados; existentes, inclusive os de sistema, com créditos e modelo atualizados por `PUT` com `If-Match`) e faxinas programadas. Depois da carga num ambiente sem o `demo-seed`, o fechamento do dia gera as tarefas de governança da nova data.

**Critérios de aceite:**
- `LoadRunnerTest` (portas falsas): a carga de um arquivo cria cada item uma vez; a segunda execução com o mesmo arquivo não chama nenhuma criação nem `PUT` e o relatório marca tudo "já existia".
- `LoadRunnerTest`: referência inexistente no servidor (tipo de UH, UH, área, setor, modelo) em qualquer seção dá a lista de erros com o caminho e **nenhuma** escrita (as portas falsas registram zero chamadas de escrita).
- `LoadRunnerTest`: falha no meio (a porta falsa lança na terceira criação) sai com código 1 e uma linha em pt-BR; a segunda execução completa sem duplicar.
- `LoadRunnerTest`: tipo de limpeza existente com créditos diferentes recebe um `PUT` com o `ETag` lido e todos os campos lidos que o arquivo não define (ADR 0016); `412` relê e tenta uma vez; o vínculo de modelo retirado vai `null`, nunca `""`.
- `LoadRunnerTest`: a saída da carga e as mensagens de erro não contêm a senha do administrador (teste com uma senha marcada que procura o valor em toda a saída).
- `tests/test_load_live.sh` ou uma verificação ao vivo opt-in (`ZENY_LOAD_LIVE=1`, no padrão de `LiveConfigCheck`): contra o `zeny-front` recriado **sem** o `demo-seed` (`tools/server-env`: `down -v`, `up -d`), com uma área e uma UH criadas pela própria verificação como pré-condição, a carga de um arquivo com um modelo de checklist, créditos num tipo de sistema e uma faxina programada na área roda duas vezes sem duplicata (contagem por listagem) e o fechamento do dia manual (fachada do `core` do M6 E08) gera ao menos a tarefa da faxina na nova data. A execução é registrada no relatório da fatia com as linhas-chave; a senha vem só de variável de ambiente.
- Verificação rápida verde: `./gradlew :demo-seed:test --tests 'com.zeny.desktop.seed.load.*' :demo-seed:ktlintCheck :demo-seed:detekt`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/` (runner, resolução de referências, relatório, portas), `demo-seed/src/main/kotlin/com/zeny/desktop/seed/sdk/` (adaptador `SdkLoadGateway` sobre `seed.core` e as `<Tag>Api`, reaproveitando `SdkStaffGateway` e `SdkChecklistGateway` onde servirem), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/`.

**Tamanho:** ~60 min; até 8 arquivos de produção.

**Depende de:** Task 1 (`LoadFile`, `LoadError`, `LoadSecretsResult.Ok`, `LoadConfig`, `runLoadCli`).

**Interfaces (produz):**
- `interface LoadGateway` com as leituras usadas na fase 2 (`roomTypes()`, `rooms()`, `areas()`, `departments()`, `shifts()`, `checklistTemplates()`, `cleaningTypes()`, `scheduledCleanings()`) e as escritas da fase 3 (`createDepartment`, `createShift`, `createChecklistTemplate` + `publishChecklistTemplate`, `createCleaningType`, `updateCleaningType(id, etag, request)`, `createScheduledCleaning`); a Task 3 acrescenta as de roles, usuários, colaboradores, pontos de caixa e códigos de lançamento.
- `class LoadRunner(gateway: LoadGateway, report: LoadReport)` com `suspend fun run(file: LoadFile, secrets: LoadSecretsResult.Ok): LoadOutcome` (`Done(report)` ou `Refused(errors: List<LoadError>)`), com as fases 2 e 3 separadas: nenhuma escrita antes de a resolução terminar sem erro.
- `class LoadReport` com uma linha por item: `criado`, `já existia` ou `atualizado`, sem nome de pessoa nem segredo.
- `object LoadProgram { suspend fun run(config: LoadConfig, file: LoadFile, secrets: LoadSecretsResult.Ok, out: (String) -> Unit): Int }`, ligado em `LoadMain.kt` no lugar do parâmetro da Task 1; com `checkOnly`, para depois da fase 2.

### Task 3: Seções de acesso, pessoal e financeiro, e o guia de implantação

**Objetivo:** a carga também cria, sem duplicar, roles com concessões, usuários com senha provisória e PIN vindos das variáveis nomeadas no arquivo, colaboradores (com o usuário vinculado pelo `login`), pontos de caixa e códigos de lançamento — as seções opcionais que o usuário preenche na linha de corte se a E05 ou a E07 não estiverem concluídas — e o operador tem o guia de uso.

**Critérios de aceite:**
- `LoadRunnerAccessTest`: role nova criada com exatamente as concessões do arquivo; role existente (pelo nome, sem diferenciar maiúsculas) não é alterada e aparece "já existia"; concessão recusada pelo servidor (`403`/`422`) vira uma linha em pt-BR com o caminho, sem decidir delegação no front.
- `LoadRunnerAccessTest`: usuário novo criado com a senha provisória e o PIN das variáveis e as roles do arquivo; usuário existente não tem senha, PIN nem roles mexidos ("já existia"); a resolução recusa antes de escrever role citada que não está nem no arquivo nem no servidor.
- `LoadRunnerAccessTest`: colaborador vinculado a `userLogin` criado depois do usuário; existente (pelo vínculo ou por setor e nome) não duplica; `toString` e relatório sem nome de pessoa.
- `LoadRunnerFinanceTest`: ponto de caixa por `name` e código de lançamento por `code` criados uma vez; a segunda execução não cria nada; `blindClose` e os campos com padrão vão sempre explícitos (ADR 0014).
- Ordem da fase 3 conferida por teste: setores → turnos → modelos → tipos de limpeza → faxinas → roles → usuários → colaboradores → pontos de caixa → códigos de lançamento.
- `docs/implantacao/carga-inicial.md` (novo, pt-BR): como gerar o modelo, cada seção e chave natural, as variáveis `ZENY_LOAD_*` (a senha do administrador do `.env` do servidor só por `ZENY_LOAD_ADMIN_PASSWORD`), `--check` antes da carga, rodar de novo depois de falha, e que a carga não apaga nem desativa nada; `docs/demo/roteiro-inauguracao.md` ganha o passo da carga, depois do cadastro de hotel, UHs e tarifas pelas telas, e o `README.md` a linha do comando; `tests/test_load_docs.sh` confere que o guia cita cada seção do modelo e cada variável.
- Verificação rápida verde: `./gradlew :demo-seed:test --tests 'com.zeny.desktop.seed.load.*' :demo-seed:ktlintCheck :demo-seed:detekt` e `bash tests/run.sh tests/test_load_docs.sh`.

**Áreas tocadas:** `demo-seed/src/main/kotlin/com/zeny/desktop/seed/load/`, `demo-seed/src/main/kotlin/com/zeny/desktop/seed/sdk/` (reaproveitando `SdkUserGateway.ensureRole`/`createUser`/`resetPin` e `SdkStaffGateway`), `demo-seed/src/test/kotlin/com/zeny/desktop/seed/load/`, `docs/implantacao/`, `docs/demo/roteiro-inauguracao.md`, `README.md`, `tests/test_load_docs.sh`.

**Tamanho:** ~60 min; até 8 arquivos de produção.

**Depende de:** Task 2 (`LoadGateway`, `LoadRunner`, `LoadReport`, `LoadProgram`).

**Interfaces (consome):** as da Task 2; acrescenta a `LoadGateway` `roles()`, `users()`, `employees()`, `cashPoints()`, `transactionCodes()`, `createRole`, `createUser`, `resetPin`, `createEmployee`, `createCashPoint`, `createTransactionCode`.
