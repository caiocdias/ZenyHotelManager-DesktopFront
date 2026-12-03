---
paths:
  - "demo-seed/**"
---
- O acesso cru ao `sdk` fica só no `SeedCore` e nos `Sdk*Gateway`; o resto fala com portas, que os testes trocam por falsas.
- Senha e PIN só por variável de ambiente (`ZENY_SEED_*`, `ZENY_LOAD_*`) e no tipo `Secret`; nenhuma mensagem, relatório ou doc mostra o valor.
- Relatório só com contagens; falha da carga sem pilha e sem o `detail` do servidor.
- Os testes dos roteiros leem `data/DemoCatalog.kt` e o `enum SeedItem` de `data/SeedReport.kt` como texto: ao mexer neles, rode `bash tests/run.sh`.
- O seed é idempotente e determinístico; a carga nunca reescreve o que já existe no servidor.
Detalhes: docs/modules/demo-seed.md.
