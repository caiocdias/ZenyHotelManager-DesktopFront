---
revisao: 2
pendencias: []
---
# ui-zeny — Identidade visual e usabilidade do Zeny Hotel Manager

**ID:** `ui-zeny` · **Revisão:** 2 · **Branch:** `roadmap/ui-zeny` · **Base inspecionada do marco:** `820918bd` · **Base do delta de C01:** `39b4a68b`

## Objetivo

Dar ao desktop a identidade do Zeny Smart Hotel e tornar os fluxos de operação mais fáceis de ler e usar com mouse e teclado. Recepção, reservas e caixa precisam reconhecer a ação seguinte e distinguir falha de confirmação; governança e manutenção precisam distinguir estados de UH e de tarefas; gestão precisa navegar por cadastros densos sem perder contexto. O primeiro marco demonstra a mudança de ponta a ponta: abrir o JAR, identificar a marca, entrar ou trocar a senha em uma janela baixa, reconhecer a resposta e navegar na casca conforme o perfil.

## O que existe hoje

- `app/src/main/kotlin/com/zeny/desktop/app/Main.kt` (`main`, `ConnectedApp`) envolve `AppRoot` com `ZenyTheme`. `app/src/main/kotlin/com/zeny/desktop/app/AppRoot.kt` escolhe `LoginScreen`, `PasswordChangeScreen` ou `ShellScreen`, e `AreaContent` encaminha as 11 áreas implementadas. Leia somente as linhas 199–240, 249–295 e 408–432 na base.
- `design/src/main/kotlin/com/zeny/desktop/design/theme/Theme.kt` (`ZenyColors`, `ZenyColorScheme`) usa azul-petróleo `#0B5563`, secundária `#8A6D3B` e parte dos padrões Material 3. `design/src/main/kotlin/com/zeny/desktop/design/layout/AppScaffold.kt` usa essas cores nomeadas no menu. `design/src/main/kotlin/com/zeny/desktop/design/feedback/StatusChip.kt` (`StatusTone`, `StatusChip`) mapeia cores semânticas separadamente. No mapa, `app/src/main/kotlin/com/zeny/desktop/app/rooms/RoomMapScreen.kt` (`Tile`) mostra rótulos de estado além da cor.
- `app/src/main/kotlin/com/zeny/desktop/app/login/LoginScreens.kt` (`FormPanel`, `Message`, `Hint`) monta as duas telas de acesso. O painel centrado de 420 dp não rola; mensagens de resultado não têm semântica de anúncio. `app/src/main/kotlin/com/zeny/desktop/app/login/LoginState.kt` (`testConnection`, `submit`) fornece os resultados e mantém as validações.
- `app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt` (`visibleAreas`) filtra pelo conjunto efetivo do `me`; `app/src/main/kotlin/com/zeny/desktop/app/shell/ShellScreen.kt` envia ao `AppScaffold` só os itens retornados. A coluna de menu tem largura de 220 dp e não rola. `TopBar` exibe nome do hotel e, se presente, a imagem que `app/src/main/kotlin/com/zeny/desktop/app/shell/ShellState.kt` (`readHotel`, `readLogo`) obtém pelo `ServerConnection` e pela porta de configurações. `app/src/main/kotlin/com/zeny/desktop/app/management/HotelDataState.kt` (`chooseLogo`) administra esse ativo do servidor.
- A cadeia existente é UI → estado → `ServerConnection`/fachadas de `core` → servidor fixado. O contrato em `api/openapi.yaml` inclui `/api/v1/meta/version`, `/api/v1/auth/login`, `/api/v1/auth/password`, `/api/v1/auth/me`, `/api/v1/auth/logout`, `/api/v1/hotel` e `/api/v1/hotel/business-date`. `docs/modules/app.md`, `docs/modules/design.md` e o design aprovado (§§6.1–6.3) confirmam as fronteiras. Na revisão de fluxos críticos, seguir o código atual: o §6.2 da especificação inicial diz que a aprovação reusa a chave; `core/src/main/kotlin/com/zeny/desktop/core/http/ApiExecutor.kt` (`executeApproved`) e `docs/ARCHITECTURE.md` confirmam chave nova nessa transição. Uma correção visual não muda esse contrato.

## Escopo e marcos

| Marco | Resultado demonstrável | Depende de |
|---|---|---|
| 1 — Acesso e navegação | Aplicar os papéis Material 3 da marca via tema, mostrar a assinatura visual antes do login e completar acesso → casca autorizada com janela baixa e teclado. | JAR e servidor já fixados; PDF original local para a extração. |
| 2 — Balcão e caixa | Harmonizar topo da casca e os padrões reutilizados de tabelas, filtros, formulários, diálogos e mensagens enquanto se percorre Recepção, Reservas, Hóspedes/Empresas e Contas e caixa. Validar mapa/ocupação, check-in, conta, pagamentos e check-out: ação principal, confirmação, falha, retomada e contexto preservado. | 1 |
| 3 — Operação do dia | Aplicar os padrões em Governança, Checklists, Escala, Manutenção, Fechamento do dia, Relatórios e notificações; validar status com texto, atualização ao vivo, estados vazios e ações por papel. | 2 |
| 4 — Gestão e acabamento | Cobrir as seções da Gestão, Minhas sessões, aprovação, exportação, visualizador e impressão. Conferir cobertura das 11 áreas de `AreaContent` e dos diálogos acessíveis por elas, tamanhos e escala do Windows e os fluxos críticos que cruzam áreas. | 3 |

Só o marco 1 tem fichas executáveis nesta revisão. As áreas em curso entram no inventário conforme `AreaContent` da base do lote; não incluir telas ausentes nem antecipar funcionalidades de roadmaps. O tema chega a todas as áreas desde o primeiro marco; padronização de conteúdo e tratamento de casos específicos são graduais.

## Decisões propostas e garantias

1. **Material 3 claro sobre a marca oficial.** A página única do `assets/ZENY HOTEL - MARCA ATUALIZADA (1).pdf` foi renderizada localmente com PDFBox 3.0.8. O vermelho vetorial `(0,5725; 0,1216; 0,1098)` corresponde a `#921F1C`; o raster confirma `#231F20` no lettering, `#000000` no texto auxiliar e `#FFFFFF` no fundo. Usar vermelho para ação/seleção, carvão para leitura e branco/marfim para superfícies. Tons auxiliares são escolhas da UI, não valores oficiais da marca. Manter fontes já instaladas, tipografia existente no primeiro marco e sem tema escuro ou dependência nova agora. Em contraste com reestilizar cada área de uma vez, mudar o tema compartilhado primeiro reduz retrabalho e permite demonstrar um fluxo completo; exige verificar usos diretos da cor e contrastes em telas densas.
2. **Assinatura do produto no acesso, marca configurável na casca.** Extrair PNG do PDF uma vez, com fundo branco, no classpath do app; usar sem rede e com os títulos atuais como fallback. O PDF em `assets/` é trabalho local preexistente não rastreado e não será incluído. No topo autenticado, manter o logotipo configurado pelo hotel e, na falta dele, o nome já fornecido pelo estado. Usar a marca de um hotel como fallback do topo poderia identificar incorretamente uma estação conectada a outro hotel.
3. **Melhorias incrementais de acessibilidade.** Contêineres roláveis onde há corte, ordem de foco natural, contraste de textos ≥4,5:1 e de contornos necessários ≥3:1; status e erros seguem com texto. O marco 1 entrega semântica de anúncio no acesso; validar o anúncio efetivo no Windows, além do teste da árvore Compose. Os tamanhos das fichas medem o conteúdo em dp; não são um novo tamanho mínimo de janela. A base de comparação e os limites mais amplos dos módulos serão refinados por marco.
4. **Preservar a operação.** Continuam os textos pt-BR e `ApiError.userMessage`, senhas mascaradas e fora de registros, regras de sessão, escopo por permissão (ADR 0013), troca de senha, estado na troca de área, tempo real, formatos, validações, aprovações, intenção/repetição, concorrência e privacidade. Sem mudanças no pin, API, `core`, SDK, seed, gravação de preferências, conteúdo de PDFs ou comportamento de impressão. Nenhuma migração nem flag específica: se um lote falhar, manter o último JAR aprovado na mesma base de servidor, ou reverter os commits do lote no branch da mudança em uma ação posterior autorizada.

## Critérios do primeiro marco

| ID | Entrada → ação → resultado observável | Tarefa e prova |
|---|---|---|
| C01 | Ao abrir acesso, casca ou área com controles Material 3, a ação primária e a área selecionada passam de azul-petróleo para `#921F1C`; superfície branca e texto `#231F20` deixam a leitura legível. Pares de texto ≥4,5:1 e contorno necessário ≥3:1, incluindo o “Testar” habilitado no Login e chips de situação habilitados e desmarcados em Reservas. Marcar ou desmarcar uma situação em Reservas exibe ou remove um visto com contraste ≥3:1. Erro permanece `#B3261E` e os tons de status são preservados. | [T01](T01.md): paleta e contornos renderizados; [T06](T06.md): indicador do filtro, com verificação de UI e comparação visual no lote. |
| C02 | Em conteúdo de 640×320 dp, percorrer Login e Troca obrigatória com Tab e rolagem permite ver, focar e acionar “Entrar”, “Trocar senha” e “Sair”, sem recortar campos ou perder valores. Em 1366×768 dp, o painel continua centralizado e limitado a 420 dp. As senhas continuam mascaradas e as ações disparam uma única vez. | [T02](T02.md): testes de UI com viewport fixo e porta falsa; verificação de teclado e rolagem no lote. |
| C03 | Abrir Login ou Troca obrigatória a partir do JAR com rede indisponível mostra a assinatura do PDF em proporção, com fundo branco, antes do título atual. Com PNG indisponível ou ilegível, o título e as ações permanecem e não há espaço reservado para a imagem nem falha de abertura. A troca do logo pela Gestão continua valendo só para o topo autenticado. | [T03](T03.md): teste de UI e inspeção da entrada PNG no JAR; regressão de logo da casca no lote. |
| C04 | No acesso, acionar “Testar” ou enviar um login recusado, ou receber uma falha de troca obrigatória, atualiza a mensagem pt-BR visível em uma região de anúncio discreta. Sem resultado não há texto de resultado; o aviso inicial de sessão e a instrução estática de senha mantêm sua função e não viram anúncios dinâmicos. Senha e causa técnica não entram no anúncio. | [T04](T04.md): testes de semântica e fluxo com portas falsas; leitor de tela no lote. |
| C05 | Com as 11 áreas autorizadas e conteúdo de 1024×400 dp, rolar o menu até “Gestão” ou alcançá-la por Tab e ativá-la com Enter abre a área uma vez; a seleção fica identificada na semântica, o topo e a área de conteúdo não rolam junto. Sem permissão de Gestão, a entrada segue ausente, mesmo ao rolar; uma seleção ausente segue sem item selecionado. | [T05](T05.md): regressão de UI do `AppScaffold`, testes da casca e demonstração com dois perfis. |

## Ordem

| Ordem | Ficha | Dependências |
|---|---|---|
| 1 | [T01 — Tema da marca](T01.md) | — |
| 2 | [T06 — Indicador de situação marcada em Reservas](T06.md) | T01 |
| 3 | [T02 — Acesso em janela baixa](T02.md) | — |
| 4 | [T03 — Logotipo no acesso e no JAR](T03.md) | T02 |
| 5 | [T04 — Anúncio de mensagens no acesso](T04.md) | T02 |
| 6 | [T05 — Menu navegável em janela baixa](T05.md) | — |

T02, T03 e T04 alteram as mesmas telas e testes; executar em sequência para validar o resultado acumulado. T01 e T05 usam módulos já compiláveis sem as outras fichas. Repetir os testes de T02 após inserir a marca, pois ela ocupa altura útil.

## Riscos, comparação e testes

- **Linha de base:** antes de executar a primeira ficha, conferir `820918bd` ou identificar diferenças da base atual; registrar capturas com dados fictícios de Login, Troca obrigatória, casca com perfis Recepcionista/Gerente, e um exemplo de tela densa do catálogo de componentes. Usar o mesmo servidor/fixtures, dimensões e escala antes/depois. Os pontos a comparar são cor da ação, quantidade de controles alcançáveis, ordem do foco, apresentação de falha, última área alcançável e ausência de mudanças nas permissões. Os tamanhos compactos C02/C05 são reproduções de teste; no Windows, usar também 1366×768 px a 100% e 125%, anotando área útil e foco. Cortes em áreas que ainda não foram reformadas ficam no inventário; regressões causadas pelo lote devem ser corrigidas.
- **Verificação por ficha:** testes de Compose UI no JVM com backend falso e testes existentes de estado, sem sleeps. `app/build.gradle.kts` liga `:app:test` ao JAR real e fornece `zeny.desktopJar`. `gradle/libs.versions.toml` define Compose Multiplatform 1.12.2; seguir o padrão `runComposeUiTest` v2 do próprio projeto.
- **Verificação do lote:** rodar, em sequência, `./gradlew build`, `./gradlew ktlintCheck detekt` e `bash tests/run.sh`. Confirmar os testes novos realmente executados. Não há workflow de CI versionado neste checkout; esses são os comandos do gate local e o hook descrito em `CLAUDE.md` cobre testes e lint. A verificação de pacote usa `./gradlew :app:desktopJar` → `app/build/libs/zeny-desktop.jar`; abrir o JAR de uma pasta sem `assets/` via `java -jar`. O gate e os `Live*Check` sem opt-in não demonstram acesso a servidor real nem acessibilidade nativa.
- **Integração:** usar ambiente isolado `zeny-front` já disponível e dados sintéticos. Adaptar apenas os passos 6–9 de `docs/demo/roteiro-m6.md`: testar servidor, entrar como Recepcionista e Gerente, abrir Governança → Mapa de UHs, conferir número e rótulo de status de uma UH e sair. O roteiro menciona o modo de desenvolvimento e lista menos áreas em um parágrafo introdutório; validar no modo padrão usando `Area` e as permissões efetivas. A Recepcionista da demo tem Gestão, mas não tem Checklists nem Escala; usar também a fixture sem Gestão nos testes de casca. Exercitar troca obrigatória com conta de teste, erro de credencial, menu curto e topo com e sem logo configurado. Para os anúncios, usar NVDA no Windows, habilitando a [Java Access Bridge conforme a documentação do Compose Desktop](https://kotlinlang.org/docs/multiplatform/compose-desktop-accessibility.html#enabling-accessibility-on-windows) na estação de teste. Registrar capturas sem segredos, perfil, escala, resultado e quem verificou. Se faltar ambiente ou Windows, registrar essa evidência como pendente; não usar VPS/produção nem etapas de recriação destrutiva para este marco.
- **Riscos a observar:** vermelho oficial perto do erro Material; conservar distinção por função e texto, e verificar componente em foco e estados do mapa. Recortar a marca sem deformar nem retrabalhar a assinatura; verificar decodificação no JAR. Rolagem local evita alterar as áreas que já têm suas próprias listas e tabelas. A ponte de acessibilidade do desktop depende do sistema; teste semântico não substitui o ensaio com Narrador.

## Dúvidas e próxima ação

Na revisão 1, não havia decisão bloqueante identificada para o marco 1. Se o PDF local não estiver disponível na hora de T03, solicitar o original identificado acima antes de trocar a fonte da marca.

Evidência da apresentação da revisão 1: inspeção de código, documentação e testes existentes; leitura e amostragem do PDF; cálculo dos contrastes propostos.

Conferência da revisão 1: `HEAD` em `820918bd`, no branch `roadmap/ui-zeny`, sem diferenças nos arquivos rastreados em relação à base. O plano e o PDF original já estavam presentes como arquivos não rastreados. As fontes e os pontos de verificação conferidos não exigiram mudança de escopo, critérios, dependências ou testes previstos.

O delta da revisão 2 cobre apenas [T01](T01.md) e [T06](T06.md). Retomar com `/sdd-executar ui-zeny T01`; revisar e verificar a correção de T01 antes de iniciar T06. Revisar e verificar T02 antes de iniciar T03 ou T04. As capturas de referência, a comparação visual em execução, a validação no Windows e o gate do marco seguem pendentes.

Atualização para o ciclo remoto: a ficha T03 já tem implementação e parecer de revisão.
Corrigir o achado de C03 e fazer nova revisão. A verificação de T02 permanece necessária.

## Registro
