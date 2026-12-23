# Registro de mudanças (SDD)

- Localize a mudança por ID em [`docs/superpowers/plans/`](../superpowers/plans/): `<id>/index.md`. A ordem e as dependências ficam no índice; o estado fica em cada ficha.
- Execute apenas fichas aprovadas e sem bloqueios, com as dependências revisadas e verificadas. Registre os resultados na ficha.
- Faça commits apenas nos passos previstos em `/sdd-executar` e `/sdd-validar`, no branch da mudança. Preserve trabalho local e segredos; não faça push, merge ou publicação.
- Gate local: `./gradlew build`, `./gradlew ktlintCheck detekt` e `bash tests/run.sh`, em sequência. Consulte o [CLAUDE.md](../../CLAUDE.md) para os comandos focados e as regras do projeto.
- Ao mudar a interface, consulte o contrato de [`app`](../modules/app.md) ou de [`design`](../modules/design.md), conforme o módulo tocado. Ao mudar fronteiras entre módulos, consulte a [arquitetura](../ARCHITECTURE.md).
