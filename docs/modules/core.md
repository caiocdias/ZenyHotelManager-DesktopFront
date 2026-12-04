# Módulo `core`

O `core` é a única porta das features para o servidor ([ADR 0008](../adr/0008-fronteira-core-sdk.md)). Recebe as operações geradas no `sdk` e devolve às features tipos e erros prontos para a tela, sem JSON cru, código em inglês, UUID ou `version` à vista (design §6.2).

## Peças

- **`ZenyCore`** (`core/src/main/kotlin/com/zeny/desktop/core/ZenyCore.kt:106`): o `core` de um servidor, com o cliente HTTP, o `AuthPlugin`, a sessão, o tempo real e as fachadas. Para trocar de servidor, crie outro `ZenyCore` e, no antigo, chame `session.logout()` e `close()`. `apis` e `executor` são acesso cru, atrás do opt-in `@RawSdkAccess` (`RawSdkAccess.kt:7`).
- **Fachadas** (`core/.../facade/`): uma por área do servidor. Devolvem os modelos gerados do `sdk` (o `app` pode usar os modelos, não as operações) ou tipos próprios, quando a tela precisa de menos.
- **`ApiExecutor`** (`http/ApiExecutor.kt:44`): traduz cada chamada em `ApiResponse` ou `ApiError`. Só 2xx é sucesso, porque o cliente não segue redirecionamento.
- **Erros** (`error/`): `ApiError` (`ApiError.kt:57`) é selado. `Problem` traz o RFC 9457 com o `code`, e o `ErrorCatalog` (`ErrorCatalog.kt:546`) dá a mensagem pt-BR pelo código. Um `detail` só aparece quando é texto de pessoa.
- **Sessão** (`session/`): `TokenStore` guarda o par de tokens só em memória. O `Authenticator` (`Authenticator.kt:36`) é o dono do refresh, em voo único. O `SessionManager` cuida de login, logout e troca de senha.
- **Tempo real** (`realtime/RealtimeClient.kt:33`): uma conexão SSE por sessão, com a união dos tópicos assinados.
- **Tipos** (`types/`): `Money` (BRL com a escala recebida), `BusinessDate` (sem fuso), `HotelClock` (instantes no fuso do hotel, nunca no da JVM) e `ExtensibleEnumLabels` (um valor desconhecido vira "Outro (VALOR)").

## Regras e porquês

- **Idempotência e aprovação.** Cada ação do usuário é uma `Intent` (`http/Intent.kt:7`) com uma `Idempotency-Key`. Um reenvio por falha de rede leva a mesma chave e o mesmo token de aprovação. Depois de `403 APPROVAL_REQUIRED`, a repetição com `X-Approval-Token` usa chave nova (decisão D2). As poucas escritas que o contrato deixa sem chave usam `executeWithoutKey`.
- **Falha de escrita** (`error/WriteFailure.kt:30`): `DEFINITIVE` quer dizer que o servidor não fez a escrita. `UNKNOWN` (rede, resposta ilegível, sessão encerrada, `IDEMPOTENCY_KEY_IN_USE`) quer dizer que repetir leva a mesma chave. `UNKNOWN_STORED` é um `5xx` do servidor numa escrita com chave: a resposta ficou guardada sob a chave e repetir devolve o mesmo erro, então a tela manda conferir antes de refazer.
- **Refresh.** Um `401`, uma resposta ilegível ou um `SessionEnded` no refresh encerram a sessão, porque o servidor já pode ter girado o par. Rede e outros status são transitórios e mantêm o par.
- **Campos com padrão do servidor.** Vão sempre explícitos, em `Option.Some`, na criação e na alteração ([ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md)). Num `PUT`, todo campo que a tela não edita leva o valor lido, inclusive `null` ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md)). `Option.Undefined` fica para "sem valor" na criação e para o campo que o contrato descreve como "ausente: mantém o atual". Nunca mande `""`: o servidor recusa. Cada regra é coberta por teste da fachada.
- **`oneOf` sem discriminador** ([ADR 0010](../adr/0010-resposta-que-varia-com-a-permissao.md)). O ogen entrega `JsonElement`, e o `core` escolhe o ramo pela propriedade obrigatória exclusiva (`http/OneOfBranch.kt:26`). Nenhum ramo, ou mais de um, dá `ApiError.IncompatibleResponse`, sem palpite.
- **Esquemas de segurança.** O `AuthPlugin` põe o `Bearer` da sessão em toda operação com `ogenAuthAttr` não vazio (`session/AuthPlugin.kt:34`), inclusive nas de `printAgentToken`. As rotas `/api/v1/print-agents/me/*` ficam fora do desktop, e ninguém as chama. Antes de chamar uma delas, restrinja o `Bearer` a `bearerAuth` e falhe fechado nos outros esquemas.
- **Dado pessoal e segredos.** Nunca aparecem em log nem em `toString`. Os tipos com dado de hóspede, token, cartão ou PIN sobrescrevem `toString` com `***`. A causa de `IncompatibleResponse` leva só o tipo da falha, porque a mensagem do parser ecoa o corpo (no login, com os tokens).
- **Ações das tarefas de governança** (`facade/HousekeepingExecutionFacade.kt`). Sem `Idempotency-Key` (o contrato não a declara), sempre com `If-Match` e a versão do `ETag` novo. A resposta das ações não traz `notes` nem `rejectedItems`; a conclusão da inspeção junta à tarefa os itens reprovados da própria inspeção (`:192`). O `422 CHECKLIST_REQUIRED_ITEMS_MISSING` vira `ChecklistItemsMissing`, e o `400` que aponta `answers[n]`, a recusa por item da E03.
- **Permissões.** `account.me()` é lido só pela casca do `app` ([ADR 0013](../adr/0013-fonte-unica-de-permissoes-por-sessao.md)). Quem decide é o servidor, e o `403` é tratado em cada ação.

## Testes

Os testes ficam em `core/src/test/kotlin/com/zeny/desktop/core/<pacote>/`, um `<Fachada>Test` por fachada com o `MockEngine` do Ktor; os `*AtaqueTest` e `*AttackTest` são do testador. A tarefa `test` isola `java.util.prefs` e `java.io.tmpdir` em `core/build/tmp/`. As verificações ao vivo do `core` só rodam com `ZENY_LIVE_REALTIME=1`.
