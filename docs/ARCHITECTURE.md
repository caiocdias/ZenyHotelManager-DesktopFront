# Arquitetura

Cliente desktop do Zeny Hotel Manager, um PMS de um único hotel com até 30 UHs. Atende recepção, gerência e governança e é o superconjunto do mobile, com a exceção do [ADR 0015](adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md). O app é em Compose Multiplatform Desktop (Kotlin, JDK 25), sem Node ([ADR 0001](adr/0001-stack-compose-desktop.md)). O desenho aprovado está em [`superpowers/specs/2026-11-10-front-desktop-design.md`](superpowers/specs/2026-11-10-front-desktop-design.md).

## Módulos e fronteiras

```
api/openapi.yaml ──ogen──▶ sdk ──▶ core ──▶ design ──▶ app
                                     └────────────────▶ app
                                     └──▶ demo-seed
```

| Módulo | O que é | Fronteira |
|---|---|---|
| `sdk` | Cliente Ktor gerado pelo ogen a partir de `api/openapi.yaml` no build ([ADR 0007](adr/0007-gerador-do-sdk.md)). Não é versionado; `sdk/src/` só tem testes que caracterizam o código gerado. | Nada escrito à mão no código gerado. |
| `core` | A única porta das features para o servidor: sessão, executor HTTP, erros, tempo real e uma fachada por área (`core/.../facade/`). | Só ele (e o `demo-seed`) usa as operações do `sdk` ([ADR 0008](adr/0008-fronteira-core-sdk.md)). Doc: [`modules/core.md`](modules/core.md). |
| `design` | Componentes Compose reutilizáveis: tema, tabela, formulário, entradas, diálogos, aprovação e o visualizador de PDF em memória. | Não expõe tipos do PDFBox. Doc: [`modules/design.md`](modules/design.md). |
| `app` | A janela: login, casca e as áreas (`reception`, `reservations`, `folio`, `cashier`, `guests`, `housekeeping`, `management`, `reports`…), além da porta TEF da estação. | Chega ao `core` pela interface `ServerConnection`. Doc: [`modules/app.md`](modules/app.md). |
| `demo-seed` | Dois programas: o seed idempotente da demo e a carga inicial de implantação (`load`). | Faz o opt-in do acesso cru ao `sdk` num único lugar. Doc: [`modules/demo-seed.md`](modules/demo-seed.md). |

O build garante a fronteira de duas formas. O detekt barra, em `app` e `design`, os imports das operações do `sdk` e do cliente HTTP (`config/detekt/detekt.yml:11`). O acesso cru exige o opt-in `@RawSdkAccess` (`core/src/main/kotlin/com/zeny/desktop/core/RawSdkAccess.kt:7`), e suprimir o erro de opt-in também é barrado.

## Fluxos principais

- **Login e sessão.** O `AppController` (`app/.../AppController.kt:50`) cria uma conexão por endereço digitado. O endereço vem da preferência salva, de `ZENY_SERVER_URL` no ambiente ou num `.env` ao lado do JAR, ou do padrão `http://localhost:8088` ([ADR 0004](adr/0004-endereco-do-servidor-configuravel.md); `ServerUrlResolver.kt:17`). Os tokens ficam só em memória: em disco vão só o endereço, o último login e o id do dispositivo.
- **Permissões.** A casca (`ShellState`) lê o `me` e entrega o conjunto de permissões às áreas por parâmetro. Nenhuma área lê o `me` por conta própria, e o conjunto morre com a sessão ([ADR 0013](adr/0013-fonte-unica-de-permissoes-por-sessao.md)).
- **Leitura e escrita.** Área → porta da área (`ReceptionSource`, …) → `CoreConnection` → fachada do `core` → `ApiExecutor` → operação gerada. Cada escrita é uma `Intent`, que carrega uma `Idempotency-Key`. O `403 APPROVAL_REQUIRED` abre o diálogo de aprovação do superior, e a escrita é repetida com `X-Approval-Token` e uma chave nova.
- **Tempo real.** Há uma conexão SSE por sessão com a união dos tópicos assinados. Ela reconecta com o `Last-Event-ID` e espera de 1 s até um teto de 30 s (`core/.../realtime/`).
- **Documentos.** O PDF é baixado pelo `core` e renderizado em memória no `design`. Nada vai ao disco, salvo por "Salvar como…" ([ADR 0009](adr/0009-documentos-pdf-e-impressao.md)).
- **Cartão.** O desktop nunca vê número de cartão. O TEF entra por uma porta local do `app` (hoje só um simulador), e o Smart POS e o Pix passam pelo servidor ([ADR 0017](adr/0017-cartao-no-desktop-sem-numero-do-cartao.md), [ADR 0019](adr/0019-caucao-integrada-e-estorno-de-cartao-no-desktop.md)).

## Servidor fixado e sincronização

O front fala com um commit do servidor, registrado em `api/server-pin.properties`. `api/openapi.yaml` é a cópia byte a byte do contrato desse commit ([ADR 0002](adr/0002-servidor-fixado-e-contrato-copiado.md)). Quem troca o pin é o marco M0, numa rodada de análise mais uma etapa mecânica (`docs/roadmaps/roadmap-m0-sincronizacao.md`, com `tools/server-pin.sh` e `tools/server-drift.sh`). O que falta na API vira um pedido `PF-NN` ([`pedidos-servidor.md`](pedidos-servidor.md), [ADR 0005](adr/0005-pedidos-ao-servidor-pelo-brain.md)). O repositório do servidor é só leitura.

## Ambiente, pacotes e testes

- **Ambiente local do servidor.** Fica em `tools/server-env/`: projeto compose `zeny-front`, porta 8088, estado em `.server/` do checkout principal, só o mínimo do servidor e o provedor falso de pagamentos ([ADR 0003](adr/0003-ambiente-do-servidor-isolado.md), [ADR 0018](adr/0018-zeny-front-minimo-e-provedor-falso.md)). A referência de operação é o `README.md`, com o `tools/server-env/LEIA-ME.md` para o Windows.
- **Pacotes.** O de demonstração (`tools/server-env/package.sh` → `build/demo-package/`) leva o app, o seed, o ambiente do servidor e o provedor falso. O de produção (`tools/prod-package/package.sh` → `build/prod-package/`) leva só o app, sem o provedor falso, e nunca liga o simulador TEF (`-Dzeny.tef.simulator=true`); testes do pacote provam isso. O `desktopJar` é um JAR único, com os nativos de Linux x64 e Windows x64.
- **Testes unitários.** Cada módulo tem os seus em `src/test`. Os do `app` e do `design` incluem testes de UI do Compose.
- **Verificações ao vivo.** São classes `Live*Check` do `app` e do `demo-seed` e ficam puladas sem a variável `ZENY_LIVE_*` (ou `ZENY_SEED_LIVE*`) igual a `1`. Elas gravam no servidor do `zeny-front`.
- **`smokeTest`.** Semeia e confere um servidor real e fica fora de `check`.
- **`noDiskTest`** (`design`). Prova que o PDFBox não grava em disco e entra no `check`.
- **`tests/*.sh`.** Testes em bash das ferramentas, dos pacotes e da documentação, rodados por `bash tests/run.sh`. Os `*_ataque.sh` são os do testador. Alguns conferem o texto do `README.md` e do `CLAUDE.md`.
- **Build.** Gradle 9.8.1 pelo wrapper, com o JDK 25 por toolchain. As versões ficam só em `gradle/libs.versions.toml`, com lockfiles estritos por projeto. Lint com ktlint e detekt, que tem resolução de tipos em `detektMain` e `detektTest`.

## Processo

As decisões ficam em [`adr/`](adr/); ADR em estado de proposta espera o usuário. O estado do trabalho está em [`roadmaps/`](roadmaps/README.md), um roadmap por marco, com as regras gerais no `README.md` de lá. Os roteiros de demonstração ficam em [`demo/`](demo/) e a implantação no hotel, em [`implantacao/`](implantacao/).
