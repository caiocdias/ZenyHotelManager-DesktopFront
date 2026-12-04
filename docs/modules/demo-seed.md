# Módulo `demo-seed`

Dois programas de linha de comando sobre o `core`, num mesmo módulo:

- **Seed da demo** (`seed/Main.kt:36`, `seed/DemoSeed.kt`): popula um servidor recém-criado com configuração, usuários, hóspedes, reservas e contas fictícias. É idempotente e determinístico: a mesma data operacional dá os mesmos dados ([ADR 0006](../adr/0006-marcos-por-valor-de-demo.md)). Sai como `demo-seed.jar` no pacote de demonstração.
- **Carga inicial de implantação** (`seed/load/LoadMain.kt:123`): lê um arquivo JSON com a configuração real do hotel e a grava na VPS. Sai como `zeny-load.jar` e não vai em nenhum pacote. Guia do operador: [`implantacao/carga-inicial.md`](../implantacao/carga-inicial.md).

## Regras e porquês

- **Acesso cru ao `sdk` num só lugar.** O `SeedCore` (`seed/sdk/SeedCore.kt:16`) e os `Sdk*Gateway` fazem o opt-in `@RawSdkAccess`. O resto do seed fala com portas (`*Gateway`), e os testes usam portas falsas. As preferências são só em memória, com `deviceId` próprio.
- **Segredos só pelo ambiente.** As senhas e os PINs vêm de `ZENY_SEED_*` ou `ZENY_LOAD_*`. Um argumento de linha de comando vence a variável, mas a documentação nunca mostra segredo como argumento nem valor literal, e `tests/test_seed_jar_ataque.sh` e `tests/test_load_docs.sh` conferem isso no `README.md`, no `CLAUDE.md` e nos guias. `Secret` (`seed/cli/Secret.kt:3`) esconde o valor no `toString`.
- **Relatório sem dado pessoal.** O seed imprime só contagens por tipo de item (LGPD). A falha da carga vira uma linha pt-BR sem pilha, sem o `detail` do servidor (que pode ecoar o que recebeu) e sem segredo.
- **Carga em três fases** (`seed/load/LoadRunner.kt:40`). (1) Valida o arquivo inteiro sem rede, em JSON estrito (`StrictJson.kt:6`: chave repetida, valor sem aspas e caractere de controle são recusados), e devolve todos os erros com o caminho JSON. (2) Lê o servidor e resolve todas as referências, sem escrever; com qualquer erro, recusa o arquivo. (3) Grava, na ordem das dependências, só o que ainda não existe. Com `--check`, para depois da fase 2. Depois de uma falha no meio, rodar de novo com o mesmo arquivo completa o resto.
- **Os roteiros leem o código do seed como texto.** Os testes dos roteiros de demonstração (`tests/test_roteiro_m*_ataque.sh` e outros) leem `data/DemoCatalog.kt` por expressão regular e o `enum SeedItem` de `data/SeedReport.kt`. Por isso o par de duplicados fica em `DuplicatePairCatalog.kt` e `CareGuestKind` fica fora do `SeedReport.kt`. Ao mudar nomes, CPFs ou itens desses arquivos, rode `bash tests/run.sh`.
- **Modelos de checklist da tarefa** (`seed/checklist/ChecklistSeeder.kt:39`). "Limpeza da UH (demo)" (`HOUSEKEEPING`) e "Inspeção da UH (demo)" (`INSPECTION`) vão restritos ao tipo de limpeza de saída das avulsas (`checkoutTypeOf`): sem a restrição, um modelo desses contextos vira o checklist de toda tarefa ou inspeção do ambiente. Nenhum item de foto é obrigatório, para o roteiro não depender de arquivo. Sem a porta das tarefas, ficam de fora; sem tipo ativo, só avisam.
- **Hora prevista de chegada** (`seed/data/DemoCatalog.kt:383`). Só a reserva `A2` leva 15:00, aplicada depois da lista de reservas: as linhas `r(...)` ficam no formato que os testes dos roteiros leem como texto. O `SdkBookingGateway` a envia como `HH:mm`, e sem hora o campo não vai ([ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md)). O roteiro do M6 (passo 60) a mostra.
- **Recriar a demo no mesmo dia.** O servidor fecha o dia sozinho às 03:00 do dia seguinte à criação do banco (no-show com multa, diárias lançadas, data avançada). O seed não muda esse horário: recrie (`down -v`, `up`, seed) no dia da demonstração, depois das 03:00 (regra 5 de [`roadmaps/README.md`](../roadmaps/README.md)).

## Testes

- **Unitários** em `demo-seed/src/test/`.
- **`smokeTest`** (`demo-seed/src/smokeTest/`). Semeia e confere um servidor real e fica fora de `check` e de `build`: `./gradlew smokeTest -PserverUrl=…`, com os segredos `ZENY_SEED_*`.
- **Verificações ao vivo.** Usam os opt-ins `ZENY_SEED_LIVE*`, `ZENY_LIVE_PAYMENTS`, `ZENY_LIVE_CARD_TOKEN`, `ZENY_LIVE_PURGE_SIMULATION` e `ZENY_LOAD_LIVE`, declarados como entradas da tarefa `test`. Credenciais nunca viram entrada da tarefa.
