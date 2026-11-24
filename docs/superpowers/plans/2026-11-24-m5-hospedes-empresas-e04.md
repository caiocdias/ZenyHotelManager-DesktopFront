# M5 E04 — Empresas — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** a área Hóspedes ganha a aba Empresas, com busca, cadastro com CNPJ validado, edição com `If-Match`, desativação e reativação; o perfil do hóspede escolhe a empresa vinculada; e a empresa desativada não aparece como opção de pagador na conta.

**Architecture:** a `CompaniesFacade` do `core` (hoje só leitura para o pagador da conta, M4) ganha a busca completa, a leitura com `ETag` e as quatro escritas, com todos os campos sempre explícitos (ADR 0014). O `app` ganha a porta `CompanySource` e a aba Empresas dentro da área Hóspedes (busca, diálogo de cadastro e edição, desativar e reativar). O vínculo do hóspede com a empresa entra na edição da aba Dados pelo `PUT /api/v1/guests/{id}` que já existe, com o resto do perfil reenviado. A escolha do pagador da conta (M4 E12) não muda: ela já lista só as ativas. Nenhuma dependência nova.

**Tech Stack:** Kotlin, Compose Multiplatform Desktop, SDK gerado (`GuestsApi`), `DocumentInput` e `MoneyInput` do `design`, JUnit; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m5-hospedes-empresas.md`, seção "E04 — Empresas" (com "Contexto confirmado" e "Restrições e invariantes"); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2; ADRs 0008, 0013 e 0014. Contrato: `api/openapi.yaml` (`listCompanies`, `createCompany`, `getCompany`, `updateCompany`, `deactivateCompany`, `reactivateCompany`, `CompanyRequest`, `CompanyResponse`; `GuestProfileRequest.companyId`). Base: os planos da E01 e da E06 (edição do perfil) e a M4 E12 (pagador da conta).

**Riscos:** autenticação ou autorização (`guests.companies.read` para ver; `guests.companies.manage` para escrever; o servidor decide); dado pessoal ou segredo (nome, e-mail e telefone da pessoa de contato da empresa; o vínculo do hóspede com a empresa); concorrência (edição com `ETag`/`If-Match` e `412`; a trava única de escrita do perfil na troca do vínculo); parsing de entrada externa não confiável (CNPJ digitado, com ou sem pontuação, numérico ou alfanumérico; valor do limite de crédito); migração ou escrita destrutiva de dados (o `PUT` da empresa troca todos os dados: campo omitido é apagado, e o endereço reenviado é justamente o que a tela não edita; o `PUT` do hóspede passa a levar o `companyId` escolhido, e um `null` indevido desvincula a empresa).

## Fatos do contrato e do código, conferidos em 2026-11-24 (servidor fixado `8c563cda0575`)

- `GET /api/v1/companies`: em ordem de nome; filtros `name` (trecho da razão social ou do nome fantasia, de 2 a 200 caracteres), `cnpj` (com ou sem pontuação), `active` (`true` só ativas, `false` só desativadas, omitido = todas), `cursor` e `limit`. Exige `guests.companies.read`.
- `POST /api/v1/companies` (`CompanyRequest`): exige `guests.companies.manage`; CNPJ com dígito verificador errado: `400 VALIDATION_FAILED` (campo `cnpj`, `INVALID_FORMAT`); CNPJ já usado por outra empresa, inclusive desativada: `409 CNPJ_ALREADY_IN_USE`. Não declara `Idempotency-Key`.
- `GET /api/v1/companies/{id}`: `404 COMPANY_NOT_FOUND`. `PUT /api/v1/companies/{id}`: troca todos os dados; exige `If-Match` (ausente: `428`; versão diferente: `412`); mesmos erros de CNPJ.
- `POST …/deactivate`: nada é apagado e o CNPJ continua dela; perfis novos não a recebem (`422 COMPANY_INACTIVE`). `POST …/reactivate`. As duas exigem `guests.companies.manage`, devolvem a `CompanyResponse` e não declaram `If-Match` nem `Idempotency-Key`. No servidor fixado, `create`, `get`, `update`, `deactivate` e `reactivate` respondem todos com o `ETag` da versão (`CompaniesController`), embora o contrato não declare o cabeçalho.
- `CompanyRequest`: obrigatórios `cnpj` (14 caracteres sem pontuação, `^[0-9A-Z]{12}\d{2}$`) e `legalName` (até 200); opcionais anuláveis `tradeName` (200), `stateRegistration` (30), `municipalRegistration` (30), `email` (254), `billingEmail` (254), `phone` (30), `contactName` (200), `creditLimit` (decimal BRL com até 2 casas) e `address` (`GuestAddressDto`). `CompanyResponse` acrescenta `id`, `active`, `createdAt`, `updatedAt`.
- As mensagens de `COMPANY_NOT_FOUND`, `COMPANY_INACTIVE`, `CNPJ_ALREADY_IN_USE` e `UNKNOWN_COMPANY` já estão no `ErrorCatalog`.
- `core`: `CompaniesFacade.activeCompanyPage(name, cursor, limit)` (com `active = true`) e `company(id)` devolvem `CompanyChoice(id, name)` e servem à escolha do pagador da conta (`FolioAccountSource`, M4 E12). `GuestsFacade.update` reenvia o `companyId` lido (a E01 deixou o vínculo só para leitura); `GuestProfileEdit` não tem `companyId`.
- `design`: `DocumentInput.parse` confere o CNPJ numérico ou alfanumérico, com dígitos verificadores, e tira a pontuação; `MoneyInput` trata o valor em reais.
- `app`: a aba Dados mostra "Empresa vinculada" sem o nome (`GuestDataTab`); a edição é o `GuestEditState`; a área Hóspedes é o `GuestsArea` do `AppRoot`, que compõe o `GuestsScreen`.

## Global Constraints

- Nada de JSON, `code` cru nem id na tela; `code` desconhecido mostra o `detail`; `errors[]` do `400` vai para o campo (o `cnpj` com `INVALID_FORMAT` mostra "CNPJ inválido." no campo) (design §6.2).
- Campos sempre explícitos (a convenção do projeto para escritas que trocam o registro inteiro, como o `GuestsFacade.update` com `Option.Some(null)`; o ADR 0014 trata dos campos com valor padrão): o `CompanyRequest` vai com todos os campos, e o opcional sem valor vai como `null` explícito, nunca omitido nem `""`; texto em branco vira `null`. O `PUT` reenvia o que a tela não edita (o `address`) como foi lido.
- O endereço da empresa não é editado nesta etapa: no cadastro vai `null`; na edição, o lido é reenviado sem mudança (decisão do orquestrador, a registrar em "Decisões para o usuário" com a alternativa; nenhuma etapa do roadmap edita o endereço da empresa). O "atalho para escolher a empresa como pagadora" do escopo da etapa é a escolha de pagador da conta que a M4 E12 entregou (idem).
- CNPJ: validado no cliente pelo `DocumentInput` (só `DocumentKind.CNPJ`; um CPF mostra "Informe um CNPJ."), enviado sem pontuação e em maiúsculas; na tela aparece formatado quando é numérico. O servidor continua decidindo (o `400` e o `409` vão para o campo).
- Limite de crédito: valor em reais pelo `MoneyInput` do `design`, levado ao `core` como `Money` (design §6.1 e §6.2: dinheiro com `BigDecimal`, como o `FoliosFacade.updateFolio` já faz); o `core` converte para o decimal do contrato e recusa negativo; vazio é `null`; negativo é recusado também no campo.
- `ETag`/`If-Match`: a edição usa o `ETag` lido com a empresa; `412` mostra "A empresa foi alterada por outra pessoa. Os dados foram recarregados; confira e salve de novo.", relê a empresa e mantém o diálogo aberto com os valores do servidor. Desativar e reativar não levam `If-Match` e devolvem a versão nova com o `ETag`, que passa a ser a guardada. Toda `CompanyVersion` tem `ETag`: resposta sem ele é `IncompatibleResponse`. Desativar ou reativar com resultado desconhecido (rede): a tela avisa "Não foi possível confirmar a alteração." e relê a empresa (as duas são idempotentes no servidor).
- Sem `Idempotency-Key` no cadastro: com resultado desconhecido (rede), a tela não repete sozinha; avisa "Não foi possível confirmar o cadastro. Busque pelo CNPJ antes de cadastrar de novo." (o `409 CNPJ_ALREADY_IN_USE` protege a repetição).
- Permissões efetivas pelo construtor (ADR 0013): a aba Empresas só existe com `guests.companies.read`; "Nova empresa", "Editar", "Desativar" e "Reativar" só com `guests.companies.manage`; a escolha da empresa do hóspede na aba Dados só com `guests.companies.read` (além de `guests.profiles.manage`, que a edição já exige). O `403` mostra a mensagem do catálogo. Nenhuma tela lê o `me`.
- Vínculo do hóspede: a troca vai pelo `PUT /api/v1/guests/{id}` da edição dos Dados, com o resto do perfil reenviado e o `companyId` sempre explícito (`null` = sem empresa); a busca oferece só empresas ativas; `422 COMPANY_INACTIVE` e `UNKNOWN_COMPANY` mostram a mensagem do catálogo no campo. A empresa já vinculada e hoje desativada continua mostrada, com "(desativada)", e só sai se o usuário a trocar ou tirar.
- LGPD: nome, e-mail e telefone do contato nunca vão para log nem `toString`.
- Features não chamam o `sdk` (ADR 0008): só fachadas do `core`; modelos gerados de leitura (`CompanyResponse`) podem ser usados.
- UI em pt-BR; código e identificadores em inglês. Servidor só leitura.
- Rótulos fixos: abas da área "Hóspedes" e "Empresas"; "Nova empresa"; campos "Razão social", "Nome fantasia", "CNPJ", "Inscrição estadual", "Inscrição municipal", "E-mail", "E-mail de cobrança", "Telefone", "Contato", "Limite de crédito"; filtro "Ativas", "Desativadas", "Todas"; ações "Editar", "Desativar", "Reativar"; situação "Desativada"; confirmação "Desativar a empresa? Ela deixa de aparecer como pagadora e não pode ser vinculada a novos perfis."; no perfil, campo "Empresa" com "Escolher empresa", "Trocar" e "Sem empresa".
- Verificação rápida (CLAUDE.md): `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`). Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.

## Review Focus

1. **CNPJ digitado de formas diferentes** (com pontuação, com espaços, minúsculas no alfanumérico, 13 ou 15 caracteres, um CPF): o válido é normalizado e aceito; o inválido mostra o erro no campo sem ir à rede. Testes na Task 2 (`cnpjIsNormalizedAndValidatedBeforeTheNetwork`).
2. **Busca com filtro curto ou vazio** (nome com 1 letra, CNPJ incompleto): nome com menos de 2 caracteres lista sem o filtro de nome; CNPJ inválido mostra o erro no campo da busca e não chama a porta. Testes na Task 2 (`shortNameListsWithoutTheNameFilter`, `invalidCnpjFilterIsRefusedLocally`).
3. **Edição concorrente e empresa que mudou por baixo** (outra pessoa editou, desativou ou a empresa sumiu): `412` relê e mantém o diálogo; `404` fecha o diálogo com a mensagem e refaz a busca. Testes na Task 2 (`preconditionFailedRereadsAndKeepsTheDialog`, `notFoundClosesTheDialogAndRefreshes`).
4. **Limite de crédito fora do formato** (vírgula e ponto, três casas, negativo, texto): o campo mostra o erro e nada vai à rede. Teste na Task 2 (`creditLimitIsParsedAsMoneyOrRefused`).
5. **Empresa vinculada que foi desativada depois:** o perfil a mostra com "(desativada)" e a edição dos outros dados salva sem erro (o `companyId` reenviado é o mesmo); trocar para uma desativada é recusado pelo servidor e a mensagem aparece no campo. Testes na Task 3 (`linkedInactiveCompanyIsShownAndKeptOnSave`, `inactiveCompanyRefusalGoesToTheField`).

## Revisão de arquitetura

- **Veredito:** aprovado com notas (rodada 1), `revisor-arquitetura`, modelo opus.
- **Rodadas:** 1. Rodada 0: bloqueado (I1 desativar e reativar devolvem `ETag`, e o plano dizia que não; I2 o limite de crédito em texto, fora do `Money` do `core`; I3 `Riscos:` sem a escrita destrutiva; 9 Menores). Rodada 1: aprovado com notas.
- **Notas Menores:** N1 a justificativa do `active = true` e o teste da empresa desativada (aplicada no texto); N2 o `GuestsScreen.kt` e a dependência das abas na Task 3 (aplicada no texto); N3 a Task 3 está no teto de ~60 min — se estourar, a regra da área (Comercial e Eventos) é a parte a separar; N4 a mudança da regra da área vai para "Decisões para o usuário", com a alternativa de manter a área só com `guests.profiles.read`.

---

### Task 1: Empresas e o vínculo do hóspede no `core`

**Objetivo:** o `core` busca, lê com `ETag`, cadastra, edita, desativa e reativa empresas, com os campos sempre explícitos, e a edição do perfil do hóspede passa a levar o `companyId` escolhido.

**Critérios de aceite:**
- `CompaniesFacadeTest.searchSendsTheFilters`: `search(name, cnpj, active, cursor)` manda `name` só com 2 caracteres ou mais (aparado e cortado em 200, o limite do contrato), `cnpj` sem pontuação e em maiúsculas, `active` como `true`, `false` ou ausente, e devolve `Page<CompanyResponse>` com o `nextCursor` em branco como nulo; `activeCompanyPage` continua como está, e `CompanyChoice` ganha `active: Boolean = true` por último (lido do `CompanyResponse.active` nas duas leituras do `core`; o `company(id)` devolve também as desativadas, para o perfil mostrar "(desativada)"; o padrão `true` mantém sem mudança `app/.../folio/FolioAccountFormState.kt`, que monta um `CompanyChoice` com o pagador vigente da conta sem conferir a situação — nada na conta lê `active` —, e os testes de ataque da conta; para o padrão não mascarar o mapeamento, `companyReturnsAnInactiveCompanyAsInactive` lê uma empresa desativada e confere `active = false`) e um `toString` sem o nome (`companyChoiceToStringHidesTheName`: a razão social de um MEI é nome de pessoa).
- `profileReturnsTheCompanyWithEtag`: `profile(id)` devolve `CompanyVersion(company, etag)`; sem `ETag`, `IncompatibleResponse`; `404 COMPANY_NOT_FOUND` tipado.
- `createSendsEveryFieldExplicitly`: o corpo do `POST` traz todas as chaves do `CompanyRequest`; opcional sem valor (nulo ou em branco) vai como `null` explícito, nunca omitido nem `""`; `cnpj` sem pontuação e em maiúsculas; `creditLimit` (`Money`) convertido para o decimal do contrato, com ponto e até 2 casas; `address` como `null`; sem `Idempotency-Key`. Devolve `CompanyVersion`.
- `updateSendsIfMatchAndKeepsTheReadAddress`: o `PUT` leva o `ETag` de `current` no `If-Match` e reenvia o `address` lido; `412` e `428` tipados; `current` sem `ETag` lança antes da rede.
- `createAndUpdateTypedErrors`: `400 VALIDATION_FAILED` com o campo `cnpj` chega como erro de campo; `409 CNPJ_ALREADY_IN_USE` com a mensagem do catálogo.
- `deactivateAndReactivateReturnTheNewVersion`: os dois `POST` sem corpo, sem `If-Match` e sem `Idempotency-Key`; devolvem `CompanyVersion` com o `ETag` da resposta; `everyVersionNeedsAnEtag`: `create`, `profile`, `update`, `deactivate` e `reactivate` sem `ETag` na resposta dão `IncompatibleResponse`.
- `localRefusals`: id que não é UUID, `legalName` em branco, CNPJ fora do formato `^[0-9A-Z]{12}\d{2}$` (depois de normalizado) e `creditLimit` negativo lançam `LocalValidationException` antes da rede, sem o valor na mensagem.
- `GuestProfileFacadeTest.updateSendsTheChosenCompany`: `GuestProfileEdit` ganha `companyId: String?` **sem valor padrão** (ADR 0014); o `PUT` do hóspede o manda sempre explícito (`null` = sem empresa); id que não é UUID lança `LocalValidationException`; os chamadores existentes passam a informar o `companyId` lido (nenhum apaga por omissão).
- `CompaniesFacadeTest.toStringHidesContactData`: `toString` de `CompanyEdit` e de `CompanyVersion` sem dado de contato.
- Verificação: grupo do `core` (`--tests '*Compan*' --tests '*GuestProfile*'`), do `app` (`--tests '*Guest*' --tests '*Folio*'`) e do `demo-seed`, verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/facade/` (`CompaniesFacade.kt`, `GuestProfile.kt`, `GuestsFacade.kt`); `app/src/main/kotlin/com/zeny/desktop/app/guests/GuestEditState.kt` (só para continuar compilando: repassa o `companyId` lido); testes em `core/src/test/.../facade/` e os do `app` que constroem `GuestProfileEdit`.

**Tamanho:** ~55 min; 4 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Aba Empresas — busca, cadastro, edição, desativar e reativar

**Objetivo:** a área Hóspedes ganha a aba Empresas: a busca por nome, por CNPJ e por situação, o cadastro e a edição num diálogo com validação no campo e `If-Match`, e desativar e reativar com confirmação.

**Critérios de aceite:**
- `CompanySearchStateTest`: a aba só existe com `guests.companies.read` (`tabIsOfferedOnlyWithCompaniesRead`); a busca começa por "Ativas", lista em páginas ("Carregar mais"), mostra o nome fantasia (ou a razão social), o CNPJ formatado e "Desativada" nas desativadas; `shortNameListsWithoutTheNameFilter`, `invalidCnpjFilterIsRefusedLocally`; a resposta de uma busca mais velha é descartada (`staleSearchIsDiscarded`).
- `CompanyFormStateTest`: "Nova empresa" e "Editar" só com `guests.companies.manage`; `cnpjIsNormalizedAndValidatedBeforeTheNetwork` (inclusive o CPF: "Informe um CNPJ."), "Razão social" obrigatória ("Informe a razão social."), `creditLimitIsParsedAsMoneyOrRefused`, limites de tamanho do contrato no campo; `createdCompanyAppearsInTheSearch` (critério 1 da etapa: depois de salvar, a busca é refeita e a empresa aparece); `serverCnpjErrorsGoToTheField` (`400` com o campo `cnpj` e `409 CNPJ_ALREADY_IN_USE`); `serverFieldErrorsGoToTheirFields` (os `errors[]` do servidor para `email`, `billingEmail`, `phone` e `creditLimit` aparecem no campo de mesmo nome; campo desconhecido vai para o aviso do formulário); `unknownCreateResultWarnsAndDoesNotRepeat`.
- Edição: abre com os dados lidos por `profile(id)`; `saveSendsTheReadEtag`; `preconditionFailedRereadsAndKeepsTheDialog` (critério 2 da etapa: mensagem fixa do `412`, valores recarregados, diálogo aberto, novo salvar com o `ETag` novo); `notFoundClosesTheDialogAndRefreshes`; `dialogDoesNotDismissWhileWriting`.
- Desativar e reativar: `deactivateAsksForConfirmation` (texto fixo), a versão devolvida passa a ser a guardada e a linha da busca se atualiza; a edição seguinte salva com o `ETag` devolvido (`editAfterDeactivateUsesTheReturnedEtag`); `unknownLifecycleResultWarnsAndRereads`; `forbiddenShowsTheCatalogMessage`.
- `CompaniesScreenTest` (tela): etiquetas `guests-tab-guests`, `guests-tab-companies`, `company-search-name`, `company-search-cnpj`, `company-filter-active`, `company-filter-inactive`, `company-filter-all`, `company-result-<índice>`, `company-new`, `company-dialog`, `company-save`, `company-deactivate`, `company-reactivate`, `error-cnpj`, `error-legalName`, `error-email`, `error-billingEmail`, `error-phone`, `error-creditLimit`; `toString` dos estados sem dado.
- Fiação (ADR 0013), com teste de casca pelo `AppRoot` (`CompaniesShellTest`): `companiesTabOpensWithCompaniesRead` e `companiesTabIsAbsentWithoutCompaniesRead`; a porta `CompanySource` vem de `connection.companySource()` (nula em conexão sem ela: a aba não existe); o estado nasce com a chave da porta, do `sessionId` e das permissões, como o da busca de hóspedes.
- Verificação: grupo do `app` (`--tests '*Compan*' --tests '*Guest*' --tests '*AppRoot*'`), verde.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`CompanySource.kt` novo, `CompanySearchState.kt` novo, `CompanyFormState.kt` novo, `CompaniesScreen.kt` novo, `CompanyDialog.kt` novo, `CompanyText.kt` novo, `GuestsScreen.kt` para as abas da área); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt`; testes em `app/src/test/.../guests/` e a casca em `app/src/test/.../app/`.

**Tamanho:** ~60 min; 9 arquivos de produção.

**Depende de:** Task 1 (`CompaniesFacade.search`, `profile`, `create`, `update`, `deactivate`, `reactivate`, `CompanyEdit`, `CompanyVersion`).

### Task 3: A empresa do hóspede, o pagador e a verificação ao vivo

**Objetivo:** a aba Dados do perfil mostra o nome da empresa vinculada e a edição escolhe, troca ou tira a empresa; a escolha do pagador da conta continua sem as desativadas, com teste; uma verificação ao vivo prova a etapa contra o `zeny-front`.

**Critérios de aceite:**
- `GuestEditStateTest.companyIsChosenAmongTheActiveOnes`: com `guests.companies.read`, a edição mostra o campo "Empresa" com a vinculada (o nome lido por `company(id)`; se a leitura falha, "Empresa vinculada"), "Escolher empresa"/"Trocar" (busca por nome entre as ativas, em páginas, pela porta) e "Sem empresa"; salvar manda o `companyId` escolhido (`null` só quando o usuário escolhe "Sem empresa": `companyIsNeverClearedByOmission`) com o resto do perfil; sem `guests.companies.read`, o campo não é editável e o `companyId` lido é reenviado (`companyIsKeptWithoutCompaniesRead`).
- `linkedInactiveCompanyIsShownAndKeptOnSave` e `inactiveCompanyRefusalGoesToTheField` (`422 COMPANY_INACTIVE` e `UNKNOWN_COMPANY` no campo "Empresa").
- `GuestProfileStateTest.companyNameIsReadWithTheProfile` e `GuestDataTabTest.dataViewShowsTheCompanyName`: o `GuestProfileState` lê o nome da empresa vinculada (`company(id)` pela porta) a cada versão lida ou trocada, só com `guests.companies.read`; a visão de leitura mostra "Empresa: <nome>" (com "(desativada)" quando for o caso); sem a permissão, ou com a leitura falhando, continua "Empresa vinculada" (`companyNameFallsBackWithoutPermissionOrOnFailure`); a resposta de uma leitura mais velha é descartada.
- Área Hóspedes para quem só cuida de empresas (o papel Comercial e Eventos tem `guests.companies.read` sem `guests.profiles.read`): a área aparece com `guests.profiles.read` **ou** `guests.companies.read`; a aba "Hóspedes" (a busca e o perfil) só com `guests.profiles.read`; com só `guests.companies.read`, a área abre direto na aba Empresas. Numa sessão só de empresas, o estado da busca de hóspedes não é criado (a porta de hóspedes não é chamada). Testes: `AreasTest.guestsAreaIsOfferedWithCompaniesReadAlone` e, na casca, `CompaniesShellTest.companiesOnlySessionOpensTheAreaOnTheCompaniesTab` (confere a aba Empresas aberta, a ausência de `guests-tab-guests` e nenhuma chamada à porta de hóspedes); `bash tests/run.sh tests/test_roteiro_m1_ataque.sh` continua verde (ele lê o `Areas.kt` por texto).
- A troca do vínculo é a edição dos Dados que já existe: mesma trava, mesmo `If-Match` e mesmo tratamento do `412` (os testes existentes da edição não mudam).
- `FolioAccountFormStateTest.inactiveCompanyIsNotOfferedAsPayer` (critério 3 da etapa): a escolha do pagador pede só as ativas à porta (`activeCompanyPage`) e uma empresa desativada não aparece entre as opções; nenhuma mudança de produção na conta é esperada (se o teste revelar que é, a correção entra aqui).
- `LiveCompanyCheck` (opt-in por `ZENY_LIVE_GUESTS=1`, no molde da `LiveGuestRestrictionCheck`; escreve com a sessão que tiver `guests.companies.manage`, senão com `ZENY_LIVE_ADMIN_*`), com nada além dos ids na saída:
  1. cadastrar com CNPJ inválido mostra o erro no campo e não cria; com um CNPJ fictício válido novo (gerado no teste, com dígitos verificadores), a empresa "ENSAIO E04 <sufixo>" aparece na busca por nome e por CNPJ;
  2. editar a empresa com um `ETag` velho (outra sessão a alterou antes) mostra a mensagem do `412` e recarrega;
  3. desativada, ela some das opções de pagador (`activeCompanyPage`) e aparece no filtro "Desativadas"; reativada, volta.
  O orquestrador roda: `(set -a; . <arquivo de credenciais>; set +a; ZENY_LIVE_GUESTS=1 timeout 540 ./gradlew :app:test --tests '*LiveCompanyCheck' --rerun)`, com a contagem conferida no XML do JUnit (3 testes, 0 pulados).
- Verificação: grupo do `app` (`--tests '*Guest*' --tests '*Compan*' --tests '*Folio*' --tests '*AppRoot*' --tests '*Shell*' --tests '*Areas*'`), verde; a verificação ao vivo roda pelo orquestrador.

**Áreas tocadas:** `app/src/main/kotlin/com/zeny/desktop/app/guests/` (`GuestEditState.kt`, `GuestDataTab.kt`, `GuestSource.kt`, `GuestText.kt`, `GuestProfileState.kt`); `app/src/main/kotlin/com/zeny/desktop/app/session/ServerConnection.kt`; `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt`, `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` e `app/src/main/kotlin/com/zeny/desktop/app/guests/GuestsScreen.kt` (a área com só a aba Empresas); testes em `app/src/test/.../guests/`, `.../folio/`, `.../shell/` e a casca (com a verificação ao vivo).

**Tamanho:** ~60 min; 9 arquivos de produção.

**Depende de:** Task 1 (`GuestProfileEdit.companyId`, `CompaniesFacade`) e Task 2 (`CompanyText`; a `CompanySource`, que a verificação ao vivo usa; as abas da área no `GuestsScreen` e o `CompaniesShellTest`).

## Interfaces

Existentes, consumidas:

```kotlin
// core.facade
data class CompanyChoice(val id: String, val name: String)   // a Task 1 acrescenta `active: Boolean = true` e o toString sem o nome
class CompaniesFacade { suspend fun activeCompanyPage(name: String?, cursor: String?, limit: Int = 50): Page<CompanyChoice>
                        suspend fun company(companyId: String): CompanyChoice }
class LocalValidationException(message: String) : IllegalArgumentException(message)
data class GuestProfileEdit(/* …, sem companyId */); class GuestsFacade { suspend fun update(current: GuestVersion, edit: GuestProfileEdit): GuestVersion }
// design.input: DocumentInput.parse(text): InputResult<Document>; MoneyInput
```

Produzidas pela Task 1:

```kotlin
// core.facade
/** Os campos que a tela edita; texto em branco vira null explícito; toString sem dado de contato. */
data class CompanyEdit(
    val legalName: String, val tradeName: String?, val cnpj: String,
    val stateRegistration: String?, val municipalRegistration: String?,
    val email: String?, val billingEmail: String?, val phone: String?, val contactName: String?,
    val creditLimit: Money?,    // o core converte para o decimal do contrato e recusa negativo
)
data class CompanyVersion(val company: CompanyResponse, val etag: String)
class CompaniesFacade {
    suspend fun search(name: String?, cnpj: String?, active: Boolean?, cursor: String?): Page<CompanyResponse>
    suspend fun profile(companyId: String): CompanyVersion
    suspend fun create(edit: CompanyEdit): CompanyVersion
    suspend fun update(current: CompanyVersion, edit: CompanyEdit): CompanyVersion
    suspend fun deactivate(companyId: String): CompanyVersion
    suspend fun reactivate(companyId: String): CompanyVersion
}
// GuestProfileEdit: + val companyId: String?   (sem padrão)
```

Produzidas pela Task 2:

```kotlin
// app.guests
interface CompanySource { /* search, profile, create, update, deactivate, reactivate — espelho da fachada */ }
object CompanyText { fun cnpj(raw: String): String /* formatado quando numérico */ ; fun name(company: CompanyResponse): String }
// ServerConnection: fun companySource(): CompanySource? = null
```

Produzidas pela Task 3:

```kotlin
// app.guests.GuestSource
suspend fun activeCompanies(name: String?, cursor: String?): Page<CompanyChoice>
suspend fun company(companyId: String): CompanyChoice
```
