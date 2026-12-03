---
paths:
  - "sdk/**"
  - "api/**"
---
- O código do `sdk` é gerado pelo ogen de `api/openapi.yaml` no build e não é versionado; nada se escreve à mão nele (ADR 0007).
- `api/openapi.yaml` é cópia byte a byte do contrato do commit em `api/server-pin.properties`; só `tools/server-pin.sh`, numa etapa do M0, os troca (ADR 0002).
- `sdk/src/test/` só caracteriza o código gerado (por exemplo, o `JsonElement` dos `oneOf`).
