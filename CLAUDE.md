# CLAUDE.md

## Projeto

Cliente desktop do Zeny Hotel Manager, em Compose Multiplatform (ADR 0001). Módulos: `sdk` (gerado do contrato, não versionado), `core` (única porta das features para o `sdk`), `design`, `app` e `demo-seed`. Docs em pt-BR; código e identificadores em inglês. O repositório do servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Visão geral e ferramentas: `README.md`.

## Stack e comandos

Kotlin, Compose Multiplatform e Gradle 9.8.1 (wrapper). Versões só em `gradle/libs.versions.toml`.

| Para quê | Comando |
|---|---|
| build | `./gradlew build` |
| testes | `./gradlew test` e `bash tests/run.sh` |
| lint | `./gradlew ktlintCheck detekt` |
| run | `./gradlew :app:run` |
| JAR | `./gradlew :app:desktopJar` → `app/build/libs/zeny-desktop.jar` |
| seed | `./gradlew :demo-seed:run --args="--server http://localhost:8088 --admin-login <login>"`, com os segredos por variáveis de ambiente (veja `--help` e `tools/server-env/LEIA-ME.md`) |
| JAR do seed | `./gradlew :demo-seed:seedJar` → `demo-seed/build/libs/demo-seed.jar` |
| carga inicial | `./gradlew :demo-seed:load --args="--file carga.json --check --server https://<endereço> --admin-login <login>"` (sem `--check` para gravar), com as senhas por variáveis de ambiente (veja `--help` e `docs/implantacao/carga-inicial.md`) |
| JAR da carga | `./gradlew :demo-seed:loadJar` → `demo-seed/build/libs/zeny-load.jar` (não confunda com o `demo-seed.jar`) |
| pacote de produção | `./gradlew :app:desktopJar` e `bash tools/prod-package/package.sh` → `build/prod-package/` do checkout principal (sem seed nem servidor) |
| ambiente do servidor | `tools/server-env/up.sh` e `tools/server-env/down.sh` (projeto `zeny-front`, porta 8088; veja o `README.md`) |
| smokeTest | `./gradlew smokeTest -PserverUrl=http://127.0.0.1:8088`, com os segredos pelas variáveis `ZENY_SEED_*` (fora de `check` e de `build`) |
| travas | `./gradlew resolveAndLockAll --write-locks` |
| verificação rápida | `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt`, com `<módulo>` em `sdk`, `core`, `design`, `app` ou `demo-seed` e `<filtro>` na classe ou no padrão dos testes do que a tarefa tocou (`--tests` pode repetir). Um trio por módulo tocado e por módulo que usa o que mudou (`sdk` → `core` → `design`, `app` e `demo-seed`; `design` → `app`). Script de `tools/` ou `tests/`: `bash tests/run.sh tests/<arquivo>.sh` |
| gate do projeto | `./gradlew build` + `bash tests/run.sh` |

- O hook de fim de turno roda `./gradlew test ktlintCheck detekt` (`.claude/verificacao.json`) quando o código mudou.
- Regrave os lockfiles no mesmo commit que muda catálogo ou plugin.
- Nunca `./gradlew --stop`: o Gradle 9.8.1 e o `~/.gradle` são compartilhados com o servidor.
- A memória é curta: um Gradle por vez. Se o build falhar com "daemon disappeared", repita uma vez.

## Armadilhas

- O estado do ambiente do servidor (`.server/`, com o `.env` cujas chaves estão presas ao volume do banco, `build/demo-package/` e `build/prod-package/`) fica no checkout principal, mesmo quando o script roda de um worktree.
- O servidor fecha o dia sozinho às 03:00 do dia seguinte à criação do banco: recrie a demo (`down.sh -v`, `up.sh`, seed) no próprio dia, depois das 03:00.
- As `Live*Check` são puladas sem `ZENY_LIVE_<ÁREA>=1` (ou `ZENY_SEED_LIVE*`). Um `test` verde não prova o comportamento contra o servidor.
- `tests/*.sh` conferem o texto deste arquivo e do `README.md`: seções, a tabela de comandos e o que é proibido (parar o daemon, push, segredo). Depois de editá-los, rode `bash tests/run.sh tests/test_docs.sh tests/test_etapa_ataque.sh tests/test_seed_jar_ataque.sh tests/test_load_docs.sh`.
- Nos docs, segredo só como variável de ambiente com `<marcador>`, nunca como argumento nem valor literal.
- Testes de tela que abrem `FileDialog` travam ou lançam: use os seletores falsos dos testes de casca.

## Onde está cada coisa (leia quando…)

- Visão geral, módulos, fluxos, testes e build → `docs/ARCHITECTURE.md` (antes de criar módulo ou mexer em fronteira).
- Mexeu em `core/`, `design/`, `app/` ou `demo-seed/` → `docs/modules/<módulo>.md`. As regras curtas de cada um carregam sozinhas de `.claude/rules/`.
- Antes de mudar fronteira de módulo, contrato, dependência, sessão, cartão, PDF ou corpo de requisição → `docs/adr/` (decisões em vigor).
- Design aprovado → `docs/superpowers/specs/2026-11-10-front-desktop-design.md`.
- Marcos, regras dos lotes e estado das etapas → `docs/roadmaps/README.md` e `docs/roadmaps/roadmap-m*.md` (execute com `/dev:etapa <roadmap>`). Sincronizar com o servidor é o M0 (`roadmap-m0-sincronizacao.md`).
- Faltou algo na API → pedido `PF-NN` em `docs/pedidos-servidor.md` (ADR 0005); nunca remende o servidor.
- Operar o ambiente e os pacotes → `README.md`, `tools/server-env/LEIA-ME.md` e `tools/prod-package/LEIA-ME.md`. Roteiros de demo: `docs/demo/`. Implantação: `docs/implantacao/`.

## Git

- Trabalhe em branch `roadmap/<slug>`.
- Nunca faça push nem deploy.
- Commits em pt-BR, no estilo do histórico. Commits das souls levam o trailer `Soul:`.
- Nunca `git clean` no checkout principal: apagaria `.server/`, `build/demo-package/` e `build/prod-package/`.

## Decisões do usuário

As decisões são tomadas por entrevista, com uma opção recomendada. Elas ficam registradas em `docs/adr/`; consulte lá em vez de copiar aqui. ADR em estado de proposta espera a decisão do usuário.
