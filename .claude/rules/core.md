---
paths:
  - "core/src/**"
---
- O `core` é a única porta das features para o `sdk` (ADR 0008); `apis` e `executor` ficam atrás de `@RawSdkAccess`.
- Toda escrita com `Idempotency-Key` recebe uma `Intent`; a repetição por falha de rede leva a mesma chave, e a repetição aprovada gira a chave.
- Campo com padrão no servidor vai sempre explícito em `Option.Some` (ADR 0014); num `PUT`, o campo que a tela não edita reenvia o valor lido, `null` inclusive (ADR 0016). Nunca `""`.
- `oneOf` sem discriminador: escolha o ramo com `decodeOneOf` e falhe fechado com `IncompatibleResponse` (ADR 0010).
- Dado de hóspede, token, cartão e PIN nunca em log nem em `toString` (sobrescreva com `***`); a causa de `IncompatibleResponse` não leva a mensagem do parser.
- Cada regra de corpo de requisição tem teste da fachada com `MockEngine` (o corpo enviado traz o campo).
Detalhes: docs/modules/core.md.
