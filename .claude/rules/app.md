---
paths:
  - "app/src/**"
---
- Nada de operação do `sdk` nem de `io.ktor.client`/`de.quati.ogen.client` aqui (detekt `ForbiddenImport`); o servidor só pela `ServerConnection` e pelas fachadas do `core`.
- Permissões só pelo conjunto que a casca entrega por parâmetro; nenhuma área lê o `me` (ADR 0013).
- Nenhum campo de número de cartão ou CVV, nem em demonstração; bandeira, 4 últimos e NSU fora de log e de `toString` (ADR 0017).
- O simulador TEF só liga por `-Dzeny.tef.simulator=true`; a decisão por `outcome`/`code` fica só em `tef/TefDecision.kt`, uma tabela por endpoint (ADR 0019).
- Tela sem JSON cru, código em inglês, UUID ou `version`; textos pt-BR nos `*Text.kt`.
- Verificação `Live*Check` nova tem opt-in `ZENY_LIVE_<ÁREA>` próprio e o declara como entrada da tarefa `test` em `app/build.gradle.kts`.
Detalhes: docs/modules/app.md.
