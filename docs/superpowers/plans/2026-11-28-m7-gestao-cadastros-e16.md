# M7 E16 — Conexão HTTPS, pacote de produção e roteiro de inauguração — Plano de implementação

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Cada tarefa é uma fatia vertical; o desenvolvedor decide os passos com TDD.

**Goal:** o app conecta a um servidor `https://` com a cadeia de confiança padrão do JDK (login, SSE e download de PDF), recusa certificado inválido com mensagem clara em pt-BR e sem opção de ignorar; o repositório gera o pacote de produção (JAR, instruções do JDK 25, atalho; sem seed nem servidor Docker) e traz o roteiro de inauguração contra a VPS.

**Architecture:** o `core` já usa o engine `Java` do Ktor (`java.net.http.HttpClient`) com o `SSLContext` padrão do JDK e já aceita `https` no `ServerUrl`; a fatia 1 só torna isso verificado e legível: a falha de TLS vira `ApiError.Network` com mensagem própria de certificado, a mensagem do login cita `https://`, e um servidor TLS de teste (o `HttpsServer` do JDK, com certificados gerados pelo `keytool` do próprio JDK no teste) prova conexão, SSE e PDF por HTTPS e a recusa do certificado inválido. A fatia 2 escreve o roteiro de inauguração. A fatia 3 cria `tools/prod-package/package.sh`, no molde do `tools/server-env/package.sh`, que monta `build/prod-package/` no checkout principal.

**Tech Stack:** Kotlin, Ktor 3.6.1 (engine `Java`), `com.sun.net.httpserver.HttpsServer` e `keytool` do JDK 25 (só nos testes), JUnit 5; bash para o pacote; Gradle 9.8.1.

**Spec:** `docs/roadmaps/roadmap-m7-gestao-cadastros.md`, seção "E16 — Conexão HTTPS, pacote de produção e roteiro de inauguração" (cópia em `etapa.md` do workspace); design `docs/superpowers/specs/2026-11-10-front-desktop-design.md` §6.2 e §6.3; ADR 0004 (endereço configurável) e ADR 0008 (fronteira `core`/`sdk`). Modelo do pacote: `tools/server-env/package.sh` e `tests/test_package.sh`. Modelo de roteiro: `docs/demo/roteiro-m5.md`.

**Riscos:** autenticação ou autorização (autenticidade do servidor por TLS: a senha e os tokens só saem por canal com certificado válido para o host; nenhum caminho para ignorar a validação); migração ou escrita destrutiva de dados (o `rm -rf` do diretório do pacote de produção no checkout principal); dado pessoal ou segredo (o pacote distribuído aos PCs do hotel nunca leva `.env` nem segredo, e as mensagens de rede e de certificado nunca ecoam a causa, a URL nem token — acrescentado pela revisão final).

## Fatos do código, conferidos em 2026-11-28

- `ServerUrl.parse` (`core/.../config/ServerUrl.kt`) já aceita `http` e `https`, com ou sem porta, sem caminho, query, fragmento ou userinfo; `LoginState` recusa caminho com `SERVER_WITH_PATH` e mostra `INVALID_SERVER = "Endereço inválido. Use http://endereço:porta."`.
- O engine é `Java.create()` (`ZenyCore.kt:89`, parâmetro `engine`; `ServerProbe.kt:35`, `engineFactory`), sem `SSLContext` próprio: vale o padrão do JDK, com verificação de host.
- As falhas de rede viram `ApiError.Network(cause)` (`ApiExecutor.kt:98-128`, `ServerProbe.kt:74`, `StreamConnection.kt:178`, `ReconnectPolicy.kt:51`), com a mensagem fixa "Não foi possível falar com o servidor. Confira o endereço e a rede.". `SignedDownload.kt:86` e `ReservationsFacade.kt:473` trocam a causa por uma que só guarda o nome da classe.
- O pacote de demo (`tools/server-env/package.sh`) escreve em `<checkout principal>/build/demo-package/`, confere os artefatos antes do único `rm -rf`, recusa symlink e caminho fora do checkout, grava `VERSAO.txt` e tem a salvaguarda de `.env`. Helpers: `tools/lib/common.sh` (`die`, `front_root`, `front_main_checkout`, `pin_get`, `pin_file`).

## Global Constraints

- Cadeia de confiança: só a padrão do JDK em produção. Nenhum `TrustManager`, `HostnameVerifier`, `SSLContext` próprio, propriedade `jdk.internal.httpclient.disableHostnameVerification` nem opção, flag, variável ou preferência para ignorar certificado em `core/src/main`, `app/src/main` e `demo-seed/src/main`.
- `http://` continua aceito (rede local); `https://` aceito com e sem porta (padrão 443).
- Mensagens fixas (texto exato):
  - endereço inválido: `Endereço inválido. Use https://endereço ou http://endereço:porta.`
  - certificado recusado: `O certificado do servidor não é válido para este endereço ou não é confiável. Confira o endereço e a data e a hora deste computador.`
- Certificado recusado continua sendo `ApiError.Network` (as capturas existentes de `ApiError.Network` seguem valendo); só a mensagem muda, escolhida pela cadeia de causas (`SSLHandshakeException`, `SSLPeerUnverifiedException`, `java.security.cert.CertificateException` ou `CertPathValidatorException` em qualquer nível). A causa nunca vai para a mensagem.
- Segredos: senha, tokens e URL assinada nunca em log, mensagem ou disco (design §6.2); o pacote nunca leva `.env`.
- Pacote de produção: `<checkout principal>/build/prod-package/`, com exatamente `app/zeny-desktop.jar`, `LEIA-ME.md`, `Zeny.cmd`, `roteiro-inauguracao.md` e `VERSAO.txt`; sem `demo-seed.jar`, `server/`, `images/`, `compose*`, `gen-env.sh`, `.env*`, `server-pin.properties` nem `roteiro-m*.md`.
- Nenhuma dependência nova de produção. Dependência de teste nova só se o JDK não bastar, com o catálogo e os lockfiles no mesmo commit.
- Verificação rápida: `./gradlew :<módulo>:test --tests '<filtro>' :<módulo>:ktlintCheck :<módulo>:detekt :<módulo>:detektMain :<módulo>:detektTest`, um grupo por módulo tocado e por módulo que usa o que mudou (`core` → `app` e `demo-seed`); script ou doc: `bash tests/run.sh tests/<arquivo>.sh`. Todo comando Gradle em primeiro plano, com `timeout 1200`. Nunca `./gradlew --stop`. Sem laço de espera.
- UI e docs em pt-BR; código e identificadores em inglês. O servidor (`/home/caio/repos/ZenyHotelManager`) é só leitura. Nunca `git clean` no checkout principal.
- Arquivos de teste com commit `Soul: testador` (os `*AtaqueTest*`, `tests/*_ataque.sh`) só o testador altera; o desenvolvedor para com DONE_WITH_CONCERNS se precisar mexer num deles.

## Review Focus

1. **Relógio do PC errado** (certificado "ainda não válido" ou vencido): a mesma mensagem de certificado, que manda conferir a data e a hora. Teste na Task 1 (`expiredCertificateIsRefusedWithTheCertificateMessage`).
2. **Certificado de outro host** (o IP da VPS digitado no lugar do nome, ou um cert válido para outro nome): recusado pela verificação de host, com a mensagem de certificado. Teste na Task 1 (`certificateForAnotherHostIsRefused`).
3. **Endereço `https://` sem porta, com `/` final, ou com caminho** (`https://hotel.exemplo.com.br`, `https://hotel.exemplo.com.br/`, `https://hotel.exemplo.com.br/api`): os dois primeiros aceitos; o terceiro recusado com `SERVER_WITH_PATH`. Teste na Task 1 (`httpsAddressesAreAcceptedWithoutPort`).
4. **Pacote gerado sem JAR, ou com um pacote anterior no lugar**: falha antes do `rm -rf`, com o pacote anterior intacto; nada de seed, servidor ou `.env` dentro. Teste na Task 3 (`tests/test_prod_package.sh`).
5. **"Testar" a conexão contra certificado inválido**: a sonda devolve `ProbeResult.Failed` com a mensagem de certificado, sem lançar. Teste na Task 1 (`probeReportsTheCertificateMessage`).

## Revisão de arquitetura

- **Veredito:** dispensada (orquestrador, 2026-11-28).
- **O que foi conferido para dispensar:** a etapa não cria nem contraria ADR (segue o 0004 — o endereço continua configurável na tela, agora também `https://` — e o 0008; não há `ARCHITECTURE.md`); não muda contrato público, schema nem formato persistido (a preferência do endereço já guarda o texto da URL); não toca migração; não muda fronteira de módulo (o TLS fica no `core`, que já é a única porta de rede); não traz peça nova de runtime (usa o engine `Java` e o `SSLContext` padrão do JDK já em uso; o servidor TLS de teste é do JDK e só existe nos testes; o pacote é um script de montagem, como o de demo). O design §3 (Restrições) registra "o servidor sem TLS até o M8 dele": é um fato do servidor, não uma decisão do front, e a D2 do servidor (2026-11-27, decisão do usuário) o superou; a premissa fica anotada para atualização do design no handoff.

---

### Task 1: HTTPS no login, no núcleo HTTP, no SSE e no PDF

**Objetivo:** o login aceita `https://`, e contra um servidor TLS de teste a sonda, uma chamada da API, um evento SSE e o download de um PDF funcionam pelo código real do `core`; certificado autoassinado, de outro host ou vencido é recusado com a mensagem de certificado, sem opção de ignorar.

**Critérios de aceite:**
- `LoginStateTest.httpsAddressesAreAcceptedWithoutPort`: `https://hotel.exemplo.com.br`, `https://hotel.exemplo.com.br/` e `https://hotel.exemplo.com.br:8443` passam por `submit` até o `backend.login`; `http://192.168.0.10:8088` continua passando; `https://hotel.exemplo.com.br/api` dá `SERVER_WITH_PATH`; `ftp://x` e `hotel` dão a nova mensagem de endereço inválido (texto exato das Global Constraints).
- `LoginStateTest.certificateFailureShowsTheCertificateMessage`: backend que lança `ApiError.Network(SSLHandshakeException("…"))` → `message` igual à mensagem de certificado; o mesmo no `testConnection` (`probeMessage`).
- `ApiErrorTest` (ou o teste existente de `ApiError` no `core`) `networkMessageDependsOnTheCause`: `IOException` → a mensagem atual; `SSLHandshakeException`, `SSLPeerUnverifiedException`, `CertificateException` e `CertPathValidatorException` (diretas ou como causa de uma `IOException`) → a mensagem de certificado; o texto da causa nunca aparece em `userMessage`.
- `HttpsConnectionTest` (`core/src/test/kotlin/com/zeny/desktop/core/http/`), contra o servidor TLS de teste em `127.0.0.1` porta efêmera, com o engine `Java` configurado com um `SSLContext` que confia só na CA de teste:
  - `apiCallWorksOverHttps`: uma chamada pelo `createCoreHttpClient` + `ApiExecutor` (por exemplo `meta/version` ou o login) responde e é lida;
  - `sseEventArrivesOverHttps`: o `StreamConnection` (ou o `RealtimeClient` do `core`) recebe um evento SSE servido pelo servidor TLS;
  - `pdfDownloadWorksOverHttps`: o download de um PDF pelo caminho do `core` (`downloadSigned` ou a fachada de documentos) traz os bytes servidos (`%PDF-` no início);
  - `selfSignedCertificateIsRefusedByTheDefaultChain`: com `Java.create()` sem configuração (o padrão de produção) contra o servidor com cert autoassinado → `ApiError.Network` com a mensagem de certificado;
  - `certificateForAnotherHostIsRefused`: cert assinado pela CA de teste mas só para `outro.exemplo` → recusado, mesma mensagem;
  - `expiredCertificateIsRefusedWithTheCertificateMessage`: cert da CA de teste já vencido → recusado, mesma mensagem.
- `ServerProbeTest.probeReportsTheCertificateMessage`: a sonda com o `engineFactory` padrão contra o servidor de cert autoassinado → `ProbeResult.Failed` com a mensagem de certificado.
- `NoCertificateBypassTest` (no `core`, lendo os fontes de `core/src/main`, `app/src/main` e `demo-seed/src/main` pelo caminho do projeto) ou um `tests/test_no_tls_bypass.sh`: nenhum dos termos `TrustManager`, `HostnameVerifier`, `disableHostnameVerification`, `SSLContext`, `trustAll`, `insecure` nos fontes de produção.
- Verificação da tarefa: os grupos da verificação rápida para `core` (filtros dos testes acima e das classes tocadas), `app` (`LoginState*`) e `demo-seed` (compilação: `--tests '*'` restrito ao que usa `ApiError`, ou só `:demo-seed:compileKotlin` + lint), verdes.

**Áreas tocadas:** `core/src/main/kotlin/com/zeny/desktop/core/error/ApiError.kt` (mensagem da `Network` pela causa); `app/src/main/kotlin/com/zeny/desktop/app/login/LoginState.kt` (`INVALID_SERVER`); testes em `core/src/test/kotlin/com/zeny/desktop/core/http/` (`HttpsConnectionTest.kt`, novo; servidor e certificados de teste num helper do mesmo pacote, por exemplo `TestTlsServer.kt`, gerando os keystores com o `keytool` de `System.getProperty("java.home")/bin` num diretório temporário do teste, sem certificado versionado), `core/src/test/.../error/`, `core/src/test/.../facade/` (sonda) e `app/src/test/.../login/LoginStateTest.kt`.

**Tamanho:** ~55 min; 2 arquivos de produção.

**Depende de:** nenhuma.

### Task 2: Roteiro de inauguração

**Objetivo:** `docs/demo/roteiro-inauguracao.md` guia o usuário, no Windows e contra a VPS por HTTPS, da instalação do pacote de produção ao fechamento do dia, no formato dos roteiros anteriores (passo, ação, resultado esperado, tabela de problemas).

**Critérios de aceite:**
- O roteiro tem, nesta ordem, as seções: pré-requisitos (JDK 25 conferido com `java -version`; data, hora e fuso do Windows automáticos; o endereço `https://` da VPS dado pelo usuário, escrito como `https://<endereço da VPS>`); instalação do pacote de produção (pasta `C:\Zeny`, `Zeny.cmd`, atalho na área de trabalho por "Enviar para > Área de trabalho (criar atalho)"); login (campo Servidor com `https://`, "Testar" mostrando "Servidor encontrado", senha inicial e troca de senha); cadastros iniciais; mapa de UHs ao vivo; reserva manual; check-in com ficha de registro em PDF; lançamento na conta; pagamento manual; check-out; fechamento do dia; problemas comuns.
- A seção de cadastros iniciais é uma tabela "o que cadastrar / como" com dados do hotel, UHs e tipos, temporadas e planos, preços, usuários e roles, caixas e códigos, e a coluna "como" diz "tela da etapa <ID> do recorte (quando concluída) ou carga inicial (E17)"; uma nota diz que cada etapa do recorte atualiza a sua linha.
- O fechamento do dia avisa, antes do botão, que o fechamento manual avança a data operacional da VPS e que, no ensaio geral, só se fecha o dia com dados de ensaio, antes da carga real.
- A tabela de problemas cobre: certificado recusado (mensagem de certificado: conferir data e hora do Windows e o endereço digitado, nunca o IP no lugar do nome); `UnsupportedClassVersionError` ou `java` não reconhecido (JDK 25); "Não foi possível falar com o servidor" (rede, endereço, VPS fora do ar).
- O roteiro não cita `demo-seed`, `docker`, `down -v`, `localhost` nem `http://` como endereço da VPS, e não traz senha nem token real.
- `tests/test_roteiro_inauguracao.sh` (novo) confere as seções na ordem, as frases-chave acima e os termos proibidos; `bash tests/run.sh tests/test_roteiro_inauguracao.sh` verde, e `bash tests/run.sh tests/test_docs.sh` verde (links do doc novo).

**Áreas tocadas:** `docs/demo/roteiro-inauguracao.md` (novo); `tests/test_roteiro_inauguracao.sh` (novo).

**Tamanho:** ~35 min; 1 arquivo de produção (o roteiro).

**Depende de:** nenhuma (as mensagens que o roteiro cita são as das Global Constraints).

### Task 3: Pacote de produção

**Objetivo:** `bash tools/prod-package/package.sh` monta `<checkout principal>/build/prod-package/` com o JAR do app, o `LEIA-ME.md` de instalação, o atalho `Zeny.cmd`, o roteiro de inauguração e o `VERSAO.txt`, sem seed nem servidor.

**Critérios de aceite:**
- `tools/prod-package/package.sh` (sem argumentos; `-h`/`--help` mostra o uso; argumento extra → código 2), no molde do `tools/server-env/package.sh` e com os helpers de `tools/lib/common.sh`: confere antes do único `rm -rf` que `app/build/libs/zeny-desktop.jar` (do checkout onde o script está) é ZIP íntegro, que `docs/demo/roteiro-inauguracao.md`, `tools/prod-package/LEIA-ME.md` e `tools/prod-package/Zeny.cmd` são arquivos regulares, não symlink, e que `build` e `build/prod-package` são diretórios reais dentro do checkout principal; não chama o Gradle nem o Docker e não lê a árvore do servidor.
- O pacote tem exatamente os arquivos das Global Constraints. `VERSAO.txt`: `front_commit=`, `front_dirty=`, `server_commit=` (do pin) e `zeny-desktop.jar sha256=`. Salvaguarda: qualquer `.env`/`*.env` no pacote → pacote removido e código 1.
- `tools/prod-package/LEIA-ME.md`: instalar o JDK 25 (Eclipse Temurin 25, instalador `.msi` para Windows x64, com "Set JAVA_HOME" e "Add to PATH"), conferir com `java -version` num PowerShell novo, conferir data, hora e fuso automáticos do Windows, copiar a pasta para `C:\Zeny`, criar o atalho do `Zeny.cmd` na área de trabalho, primeiro login com `https://<endereço da VPS>`, e apontar o `roteiro-inauguracao.md`. Sem `demo-seed`, `docker` nem `.env`.
- `tools/prod-package/Zeny.cmd`: abre o app sem console com o `javaw` do PATH e o JAR relativo à pasta do `.cmd` (`%~dp0app\zeny-desktop.jar`), com fim de linha CRLF (conferir o `.gitattributes`).
- `tests/test_prod_package.sh` (novo), no molde de `tests/test_package.sh` (checkout falso em diretório temporário, JAR falso válido): pacote completo e só com os arquivos esperados; `VERSAO.txt` com as quatro linhas; JAR ausente ou truncado → código 1 com o pacote anterior intacto; symlink em `build/prod-package` → recusado sem apagar; `.env` plantado → removido e código 1; nenhum `demo-seed`, `server/`, `compose` ou `roteiro-m` no pacote. `bash tests/run.sh tests/test_prod_package.sh` verde.
- `README.md` ganha a linha do pacote de produção (comando e destino), ao lado da do pacote de demo.

**Áreas tocadas:** `tools/prod-package/package.sh`, `tools/prod-package/LEIA-ME.md`, `tools/prod-package/Zeny.cmd` (novos); `.gitattributes` (se o `.cmd` precisar de regra); `README.md`; `tests/test_prod_package.sh` (novo).

**Tamanho:** ~45 min; 4 arquivos de produção.

**Depende de:** Task 2 (`docs/demo/roteiro-inauguracao.md`, copiado para o pacote).

## Interfaces

- Task 1 produz: `ApiError.Network(cause)` com `userMessage` igual à mensagem de certificado quando a cadeia de causas tem falha de TLS ou de certificado; `LoginState` com a nova `INVALID_SERVER`. Nenhuma assinatura pública muda.
- Task 2 produz: `docs/demo/roteiro-inauguracao.md`.
- Task 3 consome `docs/demo/roteiro-inauguracao.md` (Task 2) e produz `tools/prod-package/package.sh` → `<checkout principal>/build/prod-package/`.
