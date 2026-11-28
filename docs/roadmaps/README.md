# Marcos de desenvolvimento — Zeny Hotel Manager (front-end desktop)

> Criado em 2026-11-10 · fonte: [design](../superpowers/specs/2026-11-10-front-desktop-design.md) §7 e [ADR 0006](../adr/0006-marcos-por-valor-de-demo.md)

O front desktop está dividido em **oito marcos**. Cada um termina numa **build testável conectada ao servidor**: um JAR do app, o `demo-seed` e um roteiro de demo que o usuário executa clicando no gate (`Revisão humana: sim`). A ordem segue o **valor para a demo de 17/11/2026**, não as camadas do servidor. A configuração que a operação exige é criada pela API pelo `demo-seed`.

O servidor de referência é o commit fixado em `api/server-pin.properties` ([ADR 0002](../adr/0002-servidor-fixado-e-contrato-copiado.md)), rodando no ambiente isolado `zeny-front` ([ADR 0003](../adr/0003-ambiente-do-servidor-isolado.md)).

## Mapa dos marcos

| Marco | Roadmap | Etapas | Entrega (build testável) | Depende de |
|---|---|---|---|---|
| M0 | [Sincronização com o servidor](roadmap-m0-sincronizacao.md) | 1 por rodada | Commit fixado, contrato copiado, pré-voo de defasagem, ambiente do servidor e pacote do Windows. Repete-se a cada avanço do servidor | — |
| M1 | [Fundação e mapa de UHs](roadmap-m1-fundacao.md) | 7 | Projeto Gradle, SDK gerado, núcleo HTTP e sessão, design system, login com endereço do servidor, menu por permissão, aprovação de superior, tempo real, `demo-seed` e mapa de UHs ao vivo | M0 E01 |
| M2 | [Recepção do dia](roadmap-m2-recepcao-do-dia.md) | 7 | Painel do dia, check-in com alocação, ficha de registro em PDF (visualizador e impressão local), walk-in, troca de UH, desfazer check-in e recados | M1 e M0 E02 |
| M3 | [Reservas](roadmap-m3-reservas.md) | 6 | Busca, disponibilidade e cotação, nova reserva e alteração com a confirmação em PDF, cancelar e reativar, pendências. Depois do gate, a revisão adiada do processo acelerado (E06) | M2 e M0 E03 |
| M4 | [Contas, caixa e check-out](roadmap-m4-contas-caixa-checkout.md) | 11 | Fonte única de permissões e regra única do resultado desconhecido, conta da hospedagem com extrato em PDF, turno de caixa, pagamentos e cauções, check-out | M3, com a E06 |
| M5 | [Hóspedes e empresas](roadmap-m5-hospedes-empresas.md) | 8 | Perfil completo (com a descrição do gênero da FNRH), documentos com trilha, dados sensíveis, consentimentos e anexos, duplicados e mesclagem, restrição, LGPD, empresas | M4 |
| M6 | [Governança e operação](roadmap-m6-governanca-operacao.md) | 14 | Status de governança, OOO/OOS, checklists, notificações, escala do dia, fechamento do dia com as pendências (rodadas 3 e 5 do M0), tarefas de governança: distribuição, execução, inspeção, achados e danos (rodada 4 do M0), ordens de serviço da manutenção, relatórios operacionais com o arquivo do fechamento e hora prevista de chegada (rodada 5 do M0) | M5 e M0 E05 |
| M7 | [Gestão e cadastros](roadmap-m7-gestao-cadastros.md) | 17 | UHs, tarifas, bloqueios, usuários e roles, hotel, financeiro, modelos de checklist, tipos de limpeza e faxinas programadas, pessoal, FNRH com a fila de envio, auditoria, impressoras e agentes de impressão, provedores de pagamento e Pix na conta (rodada 5 do M0); para a inauguração de 03/12, conexão HTTPS, pacote de produção, roteiro de inauguração e carga inicial | M6 (ou o recorte de inauguração dele, regra 9) |

```mermaid
flowchart LR
  M0 --> M1 --> M2 --> M3 --> M4 --> M5 --> M6 --> M7
  M0 -. "repete a cada avanço do servidor" .-> M0
```

O gate de cada marco é um dia de trabalho (o usuário faz um gate por dia). Se 17/11 chegar no meio de um marco, a demo usa a build do último gate concluído. O M6 e o M7 provavelmente ficam para depois da demo (design §7.1).

## Regras para todos os marcos

1. **Um marco por vez.** O marco N só começa quando o gate do marco N−1 está `#concluida`.
2. **Pré-voo em toda execução.** Antes de escolher a etapa, o orquestrador roda `tools/server-drift.sh` (criado na M0 E01) e trata o resultado:
   - **igual:** segue;
   - **avançou só com acréscimos:** registra no relatório e segue;
   - **breaking change em operação usada pelo front:** para e recomenda o M0.

   Não se troca o servidor fixado no meio de um marco.
3. **Sincronize antes de começar um marco.** Se a `main` do servidor avançou, a rodada do M0 vem antes da primeira etapa do marco seguinte. Ela tem duas partes:
   - a análise, feita por `claude --agent arquiteto` com `development-roadmap` em modo atualização, que acrescenta etapas e atualiza `docs/pedidos-servidor.md`;
   - a etapa mecânica, executada pelo orquestrador.
4. **O repositório do servidor é só leitura.** Nenhuma sessão do front escreve em `/home/caio/repos/ZenyHotelManager`, nem com worktree, checkout ou arquivo novo. O que faltar na API vira pedido `PF-NN` pelo brain ([ADR 0005](../adr/0005-pedidos-ao-servidor-pelo-brain.md)). Até 17/11, nenhuma etapa depende de pedido.
5. **Recriar a demo.** O roteiro de cada gate começa pela recriação: `down -v`, `up -d` e `demo-seed`. Num banco novo, a data operacional é o dia da recriação. Desde o servidor em `5e06f16d51ff` (M0 E03), ela avança sozinha: o servidor fecha o dia às 03:00 do dia seguinte, o horário padrão do fechamento (`endOfDayTime`). Nesse fechamento:
   - as chegadas confirmadas sem check-in viram no-show, com multa;
   - as diárias são lançadas;
   - a data passa ao dia seguinte;
   - desde o servidor em `8c563cda0575` (M0 E04), as tarefas de governança da nova data são geradas;
   - desde o servidor em `c942a356df5f` (M0 E05), o snapshot e o PDF do dia são gravados, e as pendências do estado corrente viram pendências da execução.

   Por isso, a recriação vale só para o dia em que é feita. Recrie no mesmo dia do roteiro ou da demo, depois das 03:00, e nunca deixe um ambiente recriado na véspera para usar no dia seguinte. O seed não muda o horário do fechamento. Esse horário é a última hora possível antes da demo; um horário depois do meio-dia fecharia no mesmo dia. O fechamento manual só entra num roteiro a partir do M6 (E08), por último ou seguido de nova recriação.
6. **Push e deploy ficam com o usuário.** A execução commita na branch `roadmap/<slug>` e, no fim do lote, faz merge local na `main`.
7. **Validação no Windows acumulada (temporária).** O usuário decidiu em 2026-11-13 que, enquanto estiver sem acesso ao Windows (até domingo, 2026-11-15, pelo menos), o lote não para por isso. Em 2026-11-15 ele estendeu a regra: a validação no Windows fica para o fim do M3, no gate dele (M3 E05), que executa a lista acumulada de uma vez. Em 2026-11-20 ele a estendeu de novo: a validação do M4 (M4 E05) fica para o fim do M5, no gate dele (M5 E05), que executa a lista acumulada com o `roteiro-m5.md`. Em 2026-11-26 ele a estendeu outra vez ("podemos pular o windows agora para avançar nos marcos e testar depois"): a validação do M5 (M5 E05, com as entradas 5 e 6 que ela leva) fica para depois. O orquestrador fixou o momento padrão no fim do M6, no gate dele (M6 E07), com o `roteiro-m6.md`, salvo se o usuário marcar a execução antes. A regra vale até ele mesmo tirá-la deste README. Enquanto ela valer:
   - Uma etapa com `Revisão humana: sim` cuja **única** pendência é o usuário executar algo no Windows não para o lote. Isso cobre roteiro de gate, pacote e readiness lá. O orquestrador:
     - verifica no notebook tudo o que dá;
     - gera o pacote;
     - deixa a etapa `#em-andamento`, com "Aguardando o Windows" no estado do handoff;
     - acrescenta a etapa à lista "Validações acumuladas no Windows" abaixo;
     - segue para a próxima etapa.
   - Para a escolha da próxima etapa e para a regra 1, essa etapa conta como concluída. Quem depende dela registra no próprio handoff que a base ainda não foi validada no Windows.
   - O orquestrador não retoma essa etapa só para esperar o usuário.
   - Revisão humana que não é no Windows continua parando o lote. Isso inclui entrevista de arquitetura e decisão de produto.
   - Quando o usuário voltar ao Windows, ele executa a lista na ordem, com o pacote mais recente:
     - cada aprovação fecha a etapa `#concluida`;
     - uma reprovação reabre a etapa com uma rodada de correção, antes de qualquer etapa nova.
8. **Processo acelerado (revogado).** Valeu de 2026-11-16 a 2026-11-17, pelo [ADR 0011](../adr/0011-processo-acelerado-ate-a-demo.md), e foi revogado pelo [ADR 0012](../adr/0012-revoga-o-processo-acelerado.md): o ciclo padrão das souls passou a trazer o que ele buscava. Desde a revogação:
   - nenhuma etapa nova entra por esta regra, e os roadmaps não têm mais o "Prompt acelerado";
   - toda execução segue o ciclo completo do orquestrador, com a `revisor-seguranca` em cada tarefa e na revisão final e com o scanner;
   - a etapa só fecha `#concluida` com a revisão final limpa e a evidência de cada critério de aceite;
   - as etapas que fecharam por esta regra mantêm no handoff a linha `Revisão de segurança: adiada (ADR 0011)` e a entrada na lista "Revisões de segurança adiadas" abaixo. Essa lista é o escopo da dívida de revisão;
   - **a dívida é paga antes do M4**, na M3 E06 (decisão do usuário em 2026-11-17, por entrevista; ADR 0012). O M4 só começa com a M3 E06 `#concluida`.
9. **Inauguração em 03/12/2026.** Por decisão de prazo do usuário em 2026-11-27, um hotel real começa a usar o sistema em 2026-12-03 (quinta), com o servidor na VPS por HTTPS. Valem os recortes de inauguração do [M6](roadmap-m6-governanca-operacao.md#recorte-de-inauguração-03122026) e do [M7](roadmap-m7-gestao-cadastros.md#recorte-de-inauguração-03122026), com duas exceções:
   - **à regra 1:** o M7 começa sem o gate do M6 (E07). O M6 encerra para a inauguração com E01 a E06, E08, E09 e E11 concluídas e a branch dele integrada na `main`; E10, E12, E13, E14 e o gate E07 ficam para depois;
   - **à regra 3:** a rodada 6 do M0 fica para depois da inauguração, e o front segue fixado em `c942a356df5f`. A `main` do servidor só avança com acréscimos (o `.github/scripts/check-api-breaking.sh` do servidor barra breaking change em `/api/v1`), e o pré-voo da regra 2 continua valendo: se acusar breaking change em operação usada pelo front, o lote para.

   A regra 7 termina no roteiro de inauguração da M7 E16 (`docs/demo/roteiro-inauguracao.md`, a criar), executado pelo usuário no Windows contra a VPS a partir das 12:00 de 03/12, depois da implantação, que substitui a lista acumulada. Até lá, a lista acumulada continua valendo, e o usuário pode adiantar a validação com o pacote atual no sábado (2026-11-28). Depois da inauguração, as etapas que ficaram fora do recorte seguem as regras normais.

## Revisões de segurança adiadas

Etapas executadas pela regra 8 sem a `revisor-seguranca`, na ordem em que fecharam. Cada entrada traz:
- a etapa;
- o intervalo de commits na branch do roadmap, `<MERGE_BASE da etapa>..<HEAD no fechamento>`. Os SHAs se preservam no merge na `main`;
- a saída da `check_test_integrity.py --base <MERGE_BASE>` (exit e apontamentos);
- os achados estacionados no ledger.

**Paga em 2026-11-17** pela M3 E06 (`#concluida`); o M4 pode começar. A M3 E06 pagou a lista inteira, antes do M4 (ADR 0012). A revisão cobre `a300a23..HEAD`, com o scanner e a `check_test_integrity.py --base a300a23`. Os achados Críticos e Importantes são corrigidos nela.

1. **M3 E02 — Disponibilidade e cotação.**
   - **Paga em 2026-11-17 pela M3 E06**: a revisão final das correções (`f727fc6..45c4ce4`) saiu com 0 Críticos, e os Importantes da revisão adiada (`A-I1`, `B-I1`) foram corrigidos. Os destinos estão no handoff da M3 E06.
   - Commits: `b6aafa9..2ad4b09` na `roadmap/m3-reservas`.
   - Integridade (`--base b6aafa9`): exit 1. `MERGE_IGNORADO` no merge da `main` (`141b5ba`, só documentos) e 3 `DEV_TESTE_DO_TESTADOR` (`cd502bd`, `4b84767`, `1e65a58`), já julgados justificados na revisão por tarefa.
   - Já revisado por tarefa (`revisor-seguranca`): Tasks 1–8, `70c49e9..d26f9dd`. Sem revisão: a Task 9 (`141b5ba..006c8d8`), o testador de etapa (`006c8d8..2ad4b09`) e a revisão final do intervalo.
   - Achados estacionados: as dívidas menores das "Notas para a próxima etapa" da E02, no roadmap do M3.
2. **M3 E03 — Nova reserva e alteração.**
   - **Paga em 2026-11-17 pela M3 E06**: a revisão final das correções (`f727fc6..45c4ce4`) saiu com 0 Críticos, e os Importantes da revisão adiada (`A-I1`, `B-I1`) foram corrigidos. Os destinos estão no handoff da M3 E06.
   - Commits: `5cbac31..87f03cb` na `roadmap/m3-reservas`.
   - Integridade (`--base 5cbac31`): exit 1. Um `SKIP_ADICIONADO` em `tests/test_live_booking_ataque.sh` (`87f03cb`), falso positivo: a linha `nao_tem '@Disabled'` é a trava que proíbe desligar a verificação ao vivo.
   - Nenhuma tarefa teve revisão de código. O testador de etapa atacou o intervalo inteiro, sem defeito.
   - Achados estacionados: as observações do testador e as dívidas das "Notas para a próxima etapa" da E03, no roadmap do M3.
3. **M3 E04 — Cancelar, reativar e pendências.**
   - **Paga em 2026-11-17 pela M3 E06**: a revisão final das correções (`f727fc6..45c4ce4`) saiu com 0 Críticos, e os Importantes da revisão adiada (`A-I1`, `B-I1`) foram corrigidos. Os destinos estão no handoff da M3 E06.
   - Commits: `fc7a0b3..72e4316` na `roadmap/m3-reservas`.
   - Integridade (`--base fc7a0b3`): exit 1. Dois `SKIP_ADICIONADO` em `tests/test_live_lifecycle_ataque.sh`, falsos positivos: as linhas `nao_tem '@Disabled'` e `nao_tem '@Ignore'` são a trava que proíbe desligar a verificação ao vivo.
   - Nenhuma tarefa teve revisão de código. O testador de etapa atacou o intervalo inteiro, sem defeito.
   - Achados estacionados: as observações do testador e as dívidas das "Notas para a próxima etapa" da E04, no roadmap do M3.
4. **M3 E05 — Gate do marco M3 (só o trecho feito antes da revogação; a etapa segue `#em-andamento`).**
   - **Paga em 2026-11-17 pela M3 E06**: a revisão final das correções (`f727fc6..45c4ce4`) saiu com 0 Críticos, e os Importantes da revisão adiada (`A-I1`, `B-I1`) foram corrigidos. Os destinos estão no handoff da M3 E06.
   - Commits: `830f296..920dcd2` na `roadmap/m3-reservas`.
   - Integridade (`--base 830f296 --head 920dcd2`): exit 0, nenhum apontamento.
   - Só a Task 1 tem código (`e8a1542..920dcd2`: o `FutureSeeder` e a porta `FutureGateway`, no `demo-seed`), e ela não teve revisão de código nem testador. Os outros dois commits do intervalo são documentos do orquestrador (a tag e o plano). O restante da etapa segue o processo normal (ADR 0012).
   - Achados estacionados: nenhum no ledger da etapa.

## Validações acumuladas no Windows

Desde 2026-11-27, esta lista termina no roteiro de inauguração da M7 E16, executado pelo usuário a partir das 12:00 de 03/12 (regra 9).

**Pendentes: as entradas 5 (M4 E05), 6 (M0 E04) e 7 (M5 E05), a executar juntas numa execução só, adiada pelo usuário em 2026-11-26 para depois: por padrão no gate do M6 (M6 E07), com o `roteiro-m6.md`, que acumula o do M5, ou antes, com o `roteiro-m5.md` e o pacote da M5 E05, se o usuário marcar. A entrada 8 (M0 E05, executada em 2026-11-26) vai para a mesma execução no gate do M6, com o pacote dela, que roda no servidor `c942a356df5f`.** As quatro primeiras entradas foram aprovadas pelo usuário em 2026-11-17 ("A demo que rodei no windows deu certo"), numa execução só do `roteiro-m3.md` com o pacote de `a800b25` (o da entrada 4), e as etapas fecharam `#concluida`: M0 E02, M2 E06, M0 E03 e M3 E05. A regra 7 continua valendo até o usuário tirá-la deste README.

Pendentes da regra 7, na ordem em que entraram (histórico). Por decisão do usuário (2026-11-15), são executadas juntas no fim do M3, no gate dele, com o roteiro do M3 (que acumula o do M2 e o do M1) e o pacote mais recente:

1. **M0 E02** (servidor em `57eb5fac5b8a`): executar o `roteiro-m3.md` do pacote mais recente, do zero; ele acumula o do M2 e o do M1 (decisão da M3 E05). Para não construir a imagem no Windows, fazer antes o `docker load` de `images/zeny-server-images.tar`. A aprovação fecha a etapa `#concluida`.
2. **M2 E06** (gate do M2): a mesma execução do `roteiro-m3.md` da entrada 1. A aprovação fecha também esta etapa `#concluida`; uma reprovação a reabre com uma rodada de correção.
3. **M0 E03** (servidor em `5e06f16d51ff`): a mesma execução do `roteiro-m3.md` da entrada 1, com o pacote desta etapa ou um mais recente. A aprovação fecha também esta etapa `#concluida`; uma reprovação a reabre com uma rodada de correção.
4. **M3 E05** (gate do M3): a mesma execução do `roteiro-m3.md` da entrada 1, com o pacote de `build/demo-package/` gerado em 2026-11-17 (`VERSAO.txt`: `front_commit=a800b25`, com as correções da M3 E06; a revisão final delas saiu limpa depois, sem mudar a produção) ou um mais recente. Este é o gate em que o usuário decidiu executar a lista inteira (decisão de 2026-11-15). As notas para a execução estão no handoff da M3 E05. A aprovação fecha também esta etapa `#concluida`; uma reprovação a reabre com uma rodada de correção.
5. **M4 E05** (gate do M4, entrou em 2026-11-19; por decisão do usuário de 2026-11-20, executada no gate do M5, com o `roteiro-m5.md`, que acumula o do M4, e o pacote da M5 E05): até lá, o pacote de referência é o de `build/demo-package/` gerado em 2026-11-19 (`VERSAO.txt`: `front_commit=b3e9b37`, servidor `5e06f16d51ff`), com o `roteiro-m4.md` (que acumula o do M3, o do M2 e o do M1); antes, o `docker load` de `images/zeny-server-images.tar` e a recriação (`down -v`, `up -d`, o seed). No notebook, o seed, o `smokeTest` e todas as verificações ao vivo do M4 já passaram (handoff da M4 E05). A aprovação fecha a E05 `#concluida` e conclui o M4; uma reprovação a reabre com uma rodada de correção. Desde 2026-11-20, o pacote de referência até o gate do M5 é o da entrada 6, que leva o M4 inteiro sobre o servidor novo.
6. **M0 E04** (servidor em `8c563cda0575`, entrou em 2026-11-20): a mesma execução da entrada 5, com o `roteiro-m5.md`, no gate do M5, e o pacote da M5 E05. Até lá, o pacote de referência é o de `build/demo-package/` regenerado no fechamento da E04 (servidor `8c563cda0575`; o `front_commit` está no `VERSAO.txt`), com o `roteiro-m4.md`. Antes, faça o `docker load` de `images/zeny-server-images.tar`, que traz a imagem nova, e a recriação do zero (`down -v`, `up -d`, o seed): o servidor mudou, e os volumes antigos não servem. No notebook, o seed, o `smokeTest`, todas as verificações ao vivo e a queda do servidor já passaram (handoff da M0 E04). A aprovação fecha a M0 E04 `#concluida`; uma reprovação a reabre com uma rodada de correção.
7. **M5 E05** (gate do M5, entrou em 2026-11-26): executar o `roteiro-m5.md` do pacote de `build/demo-package/` regenerado no fechamento da E05 (o `front_commit` está no `VERSAO.txt`; servidor `8c563cda0575`), do zero. Ele acumula o do M4, o do M3, o do M2 e o do M1, e esta é a execução das entradas 5 e 6. O pacote já traz `images/zeny-server-images.tar`, gerado em 2026-11-26 com `tools/server-env/save-images.sh`. No Windows, faça o `docker load` dele e a recriação no mesmo dia (`down -v`, `up -d`, o seed; regra 5). No notebook, o clone limpo, o seed (8,6 s), o `smokeTest` e as 7 verificações ao vivo do M5 já passaram (handoff da M5 E05). A aprovação fecha a M5 E05, a M4 E05 e a M0 E04 `#concluida` e conclui o M5; uma reprovação reabre a etapa de origem do defeito com uma rodada de correção. **Adiada em 2026-11-26 por decisão do usuário:** por padrão, a execução vai para o gate do M6, e o `roteiro-m6.md` acumula este.

8. **M0 E05** (servidor em `c942a356df5f`, entrou em 2026-11-26): a mesma execução das entradas 5 a 7, com o `roteiro-m6.md`, no gate do M6 (M6 E07), e o pacote dele, que roda neste servidor. Até lá, o pacote de referência é o de `build/demo-package/` regenerado no fechamento da E05. Antes, faça o `docker load` de `images/zeny-server-images.tar` e a recriação do zero (`down -v`, `up -d`, o seed): o servidor mudou, e os volumes antigos não servem. No notebook, o seed (9,0 s), o `smokeTest`, todas as verificações ao vivo (com a nova `LiveExpectedArrivalCheck`) e a queda do servidor já passaram (handoff da M0 E05). Esse pacote substitui o da M5 E05 em `build/demo-package/` e leva também o `roteiro-m5.md`: as entradas 5 a 7 passam a ser validadas em `c942a356df5f`. A aprovação fecha a M0 E05 `#concluida`; uma reprovação a reabre com uma rodada de correção.

## Pendências do usuário antes da primeira execução

Estão no design, §10:

1. Commitar estes documentos na `main`, porque o repositório ainda não tem commit e o orquestrador cria o worktree a partir do `HEAD`.
2. Registrar o projeto no brain como `ZenyHotelManager-DesktopFront`.
3. Trocar o casamento do `load-brain.py` para casar pelo prefixo.
4. Acrescentar ao servidor a regra dos pedidos `PF-NN`.
5. Instalar o JDK 25 no Windows e liberar a porta 8088 no firewall de lá.

## Histórico de revisões

- 2026-11-10 — marcos definidos e roadmaps criados (`claude --agent arquiteto`).
- 2026-11-13 — análise da rodada 2 do M0 (`claude --agent arquiteto`), contra o servidor em `57eb5fac5b8a`. Entraram a M0 E02 (sincronização), a M2 E07 (ficha de registro), a M6 E08 (fechamento do dia, `#bloqueada`) e a M7 E12 (impressão), e cresceram a M3 E03, a M4 E02, a M5 E01 e a M7 E10. Decisões no [ADR 0009](../adr/0009-documentos-pdf-e-impressao.md). O M2 passa a exigir a M0 E02 concluída.
- 2026-11-13 — regra 7 e a lista "Validações acumuladas no Windows", por decisão do usuário: sem acesso ao Windows até 2026-11-15 pelo menos, a validação lá é acumulada e não para o lote. A M0 E02 é a primeira da lista (`claude --agent orquestrador`).
- 2026-11-15 — a M2 E06 (gate do M2) entra na lista "Validações acumuladas no Windows", e a entrada 1 passa a pedir o `roteiro-m2.md`, que acumula o do M1 (`claude --agent orquestrador`).
- 2026-11-15 — por decisão do usuário, a validação no Windows (regra 7) fica para o fim do M3: a lista acumulada é executada no gate do M3, e o M3 começa sem esperar o Windows (`claude --agent orquestrador`).
- 2026-11-15 — análise da rodada 3 do M0 (`claude --agent arquiteto`), contra o servidor em `5e06f16d51ff`. Entra a M0 E03 (sincronização), que vem antes da M3 E01 (regra 3). A M6 E08 sai de `#bloqueada`, porque as etapas do fechamento (M6 E11 do servidor) chegaram. A regra 5 foi revista para o fechamento automático das 03:00. O tratamento do primeiro `oneOf` do contrato ficou no [ADR 0010](../adr/0010-resposta-que-varia-com-a-permissao.md), decidido pelo usuário em entrevista. Notas novas na M3 E04, na M3 E05, na M5 E02 e na M7 E10.
- 2026-11-16 — a M0 E03 entra na lista "Validações acumuladas no Windows" (item 3), aguardando o Windows pela regra 7; o M3 pode começar (`claude --agent orquestrador`).
- 2026-11-16 — regra 8 (processo acelerado) e a lista "Revisões de segurança adiadas", por decisão do usuário ([ADR 0011](../adr/0011-processo-acelerado-ate-a-demo.md)). Cada roadmap ganhou um "Prompt acelerado" logo abaixo do "Prompt de execução" (`claude --agent arquiteto`).
- 2026-11-16 — a M3 E02 entra na lista "Revisões de segurança adiadas" (`claude --agent orquestrador`).
- 2026-11-16 — a M3 E03 entra na lista "Revisões de segurança adiadas" (`claude --agent orquestrador`).
- 2026-11-17 — a M3 E04 entra na lista "Revisões de segurança adiadas" (`claude --agent orquestrador`).
- 2026-11-17 — regra 8 encerrada: o processo acelerado foi revogado pelo [ADR 0012](../adr/0012-revoga-o-processo-acelerado.md), por decisão do usuário, depois da mudança das souls. Os roadmaps perderam o "Prompt acelerado". A M3 E05, iniciada no processo acelerado, segue o processo normal, e o trecho já commitado dela entrou na lista "Revisões de segurança adiadas" (item 4). Por entrevista, o usuário decidiu pagar a dívida antes do M4: entra a M3 E06, e o M4 passa a exigi-la. Notas de partes independentes, para as ondas dos planos, em etapas pendentes do M4 ao M7 (`claude --agent arquiteto`).
- 2026-11-17 — a M3 E05 entra na lista "Validações acumuladas no Windows" (item 4), aguardando o Windows pela regra 7, e as entradas 1 a 3 passam a pedir o `roteiro-m3.md` (`claude --agent orquestrador`).
- 2026-11-17 — o pacote da entrada 4 de "Validações acumuladas no Windows" passa a ser o de `a800b25`, gerado na M3 E06 com as correções da revisão adiada. A E06 segue `#em-andamento` (falta a revisão final), e a lista "Revisões de segurança adiadas" ainda não tem a marca de paga (`claude --agent orquestrador`).
- 2026-11-17 — o usuário aprovou a execução no Windows do `roteiro-m3.md` com o pacote de `a800b25`: as quatro entradas de "Validações acumuladas no Windows" fecharam `#concluida` (M0 E02, M2 E06, M0 E03 e M3 E05), e a lista ficou sem pendência (`claude --agent orquestrador`).
- 2026-11-17 — a M3 E06 fecha `#concluida`: a lista "Revisões de segurança adiadas" está paga, e o M3 está concluído. O servidor continua em `5e06f16d51ff` (local e remoto), então não há rodada do M0 antes do M4, e o próximo orquestrador começa pela M4 E01 (`claude --agent orquestrador`).
- 2026-11-17 — as decisões D4 e D5 do fim do M3 foram levadas ao roadmap do M4 (`claude --agent arquiteto`, `development-roadmap` em modo atualização). O desenho da fonte única de permissões foi fechado com o usuário por entrevista e registrado no [ADR 0013](../adr/0013-fonte-unica-de-permissoes-por-sessao.md). O M4 ganha a **E06, "Fonte única de permissões"**, que vem antes da E01: **o próximo orquestrador começa pela M4 E06**, e não mais pela E01. A E01 abre com a regra única do resultado desconhecido no `core`. Os achados da M3 E06 destinados ao M4 e as notas de máquina e de processo do handoff dela estão nas etapas e numa seção própria do roadmap do M4. Nenhuma tag mudou.
- 2026-11-19 — lote do M4 (`claude --agent orquestrador`). A E03 foi dividida em E03 e E09, a E09 em E09 e E10, e a duplicação da E04 virou a E11, e o M4 passou a ter 11 etapas. A E03 (pagamentos), a E09 (cauções) e a E04 (check-out) estão com código, testador de etapa e revisão final limpos e ficam `#em-andamento` **aguardando a verificação ao vivo** do usuário: `LivePaymentCheck`, `LivePreAuthorizationCheck` e `LiveCheckOutCheck`, nessa ordem, com os comandos nos handoffs. Por instrução do usuário neste lote, a espera não travou a escolha das etapas seguintes. A próxima elegível é a E08.
- 2026-11-19 — segundo lote do M4 (`claude --agent orquestrador`). A E08 foi dividida em E08 (correções da conta), E12 (pagador, limite de crédito e multa de cancelamento) e E13 (reabrir conta encerrada), e o M4 passou a ter 13 etapas. A E11 (duplicação entre o painel do dia e a busca) fechou `#concluida`. A E08, a E10 (cauções a vencer) e a E12 estão com código, testador de etapa e revisão final limpos e ficam `#em-andamento` **aguardando a verificação ao vivo** do usuário: `LiveFolioCorrectionCheck`, `LiveExpiringPreAuthorizationCheck` e `LiveReservationLifecycleCheck`, com os comandos nos handoffs; continuam pendentes as da E03, E09 e E04. A próxima elegível é a E13; a E05 (gate) espera também por ela.
- 2026-11-19 — continuação do segundo lote do M4, depois da instrução do usuário de avançar substituindo a revisão humana pela opção recomendada (`claude --agent orquestrador`). A E13 (reabrir conta encerrada; passou a depender da E12) e a E05 (gate do marco) foram executadas. A E13 fica aguardando a inspeção ao vivo da reabertura. **A E05 fica aguardando a revisão humana:** o seed agora lança consumos nas contas dos hospedados, o `roteiro-m4.md` existe e entra no pacote, e o clone limpo está verde; falta o usuário recriar a demo, medir o seed, rodar o `smokeTest` e as verificações ao vivo pendentes do marco (E03, E09, E04, E08, E10, E12 e E13) e executar o `roteiro-m4.md` no Windows. A aprovação fecha o M4.
- 2026-11-19 — terceiro lote do M4 (`claude --agent orquestrador`): as verificações ao vivo do marco rodaram no notebook com as credenciais do usuário, e a E03, a E09, a E04, a E08, a E10, a E12 e a E13 fecharam `#concluida`. A M4 E05 entra na lista "Validações acumuladas no Windows" (item 5), aguardando o Windows pela regra 7, com o pacote de `b3e9b37`. O pré-voo deu aditivo: a `main` do servidor avançou para `8c563cda0575`, então a rodada do M0 vem antes do M5 (regra 3).
- 2026-11-20 — por decisão do usuário, a validação no Windows do M4 (item 5 de "Validações acumuladas no Windows") fica para o gate do M5 (M5 E05), acumulada com a do M5, e a regra 7 passa a dizer isso. A M4 E05 continua `#em-andamento`, aguardando o Windows, e conta como concluída para a regra 1: o M5 pode começar, depois da rodada do M0 (a `main` do servidor avançou para `8c563cda0575`; regra 3) (`claude --agent orquestrador`).
- 2026-11-20 — análise da rodada 4 do M0 (`claude --agent arquiteto`), contra o servidor em `8c563cda0575`: 174 commits à frente, pré-voo aditivo (código 11).
  - Entra a M0 E04 (sincronização), que vem antes da M5 E01 (regra 3). Ela entra na lista do Windows como item 6, com a execução do gate do M5.
  - O contrato passa de 335 para 376 operações, as 41 novas na governança.
  - 34 campos de requisição deixaram de ser obrigatórios, e o [ADR 0014](../adr/0014-campos-com-padrao-sempre-explicitos.md) manda o `core` enviá-los sempre explícitos.
  - A entrada estrita e o `409 CONCURRENT_UPDATE` do servidor entram pela regressão ao vivo da E04.
  - A governança entra no M6 (E09 a E11, 11 etapas) e no M7 (E13, 13 etapas). Pelo [ADR 0015](../adr/0015-tarefas-de-governanca-sem-a-camareira-no-desktop.md), a Camareira fica no mobile, como exceção ao superconjunto do design §1.
  - Os dois ADRs foram decididos pelo usuário em entrevista.
  - A regra 5 ganhou a geração das tarefas no fechamento.
  - O M5 ganhou notas e um critério.
  - De PF-01 a PF-06, todos seguem abertos, e nenhuma captura "atende PF-NN" foi achada.
  - Nenhuma tag mudou. **O próximo orquestrador começa pela M0 E04** e depois segue para o M5.
- 2026-11-20 — lote da M0 E04 (`claude --agent orquestrador`), retomado pela Task 3 depois da interrupção da madrugada. O `zeny-front` foi recriado em `8c563cda0575` e semeado, e o `smokeTest`, todas as verificações ao vivo e a queda do servidor passaram, sem nenhuma escrita recusada pela entrada estrita. A revisão final, depois de uma rodada de correção (três mensagens `*_LOCATION_INVALID` que invertiam a regra do contrato), saiu limpa, e a branch foi integrada na `main`, levando junto a análise da rodada 4. A E04 fica `#em-andamento`, aguardando o Windows, como item 6 de "Validações acumuladas no Windows", e o pacote foi regenerado. Conta como concluída para a regra 1: **o próximo orquestrador começa pela M5 E01**. O pré-voo deu aditivo de novo: a `main` do servidor está em `6f8d3866036b`, e o pin fica em `8c563cda0575` até a próxima rodada do M0.
- 2026-11-21 — primeiro lote do M5 (`claude --agent orquestrador`), interrompido a pedido do usuário. Pré-voo aditivo (código 11): a `main` do servidor está em `1001da7ab562`, e o pin segue em `8c563cda0575` até o fim do marco. A E01 foi dividida em E01 (busca, perfil, dados e documentos) e E06 (dados sensíveis, anexos e consentimentos), e o M5 passou a ter 6 etapas. A E01 está `#em-andamento`: construída, revisada por fatia, com gate verde e verificação ao vivo, falta a revisão final. Nada foi integrado na `main`; o trabalho está na branch `roadmap/m5-hospedes-empresas`, e o próximo orquestrador retoma pelo handoff da E01.
- 2026-11-23 — segundo lote do M5 (`claude --agent orquestrador`): a E01, a E06, a E07 (anexos, criada pela divisão da E06) e a E02 (duplicados e mesclagem; a restrição na tela e o "Ver perfil" da recepção viraram a E08) fecharam `#concluida`. O M5 passou a ter 8 etapas. Pré-voo aditivo (a `main` do servidor em `2e610c7e81e3`); o pin fica em `8c563cda0575`. Por instrução do usuário, as decisões que esperariam a revisão humana foram tomadas pela opção recomendada e estão nos handoffs. A próxima elegível é a M5 E08.
- 2026-11-26 — quarto lote do M5 (`claude --agent orquestrador`): a M5 E05 (gate do M5) fechou a construção e a revisão e entra na lista "Validações acumuladas no Windows" (item 7), aguardando o Windows pela regra 7, junto com os itens 5 e 6. A branch `roadmap/m5-hospedes-empresas` foi integrada na `main` com a E08, a E03, a E04 e a E05. Pré-voo sem o oasdiff, com o Docker desligado: o diff do contrato foi classificado à mão como aditivo, e a `main` do servidor está em `c942a356df5f`. A rodada do M0 vem antes do M6 (regra 3); rode antes o pré-voo com o Docker ligado.
- 2026-11-26 — por decisão do usuário ("podemos pular o windows agora para avançar nos marcos e testar depois"), a validação no Windows do M5 (item 7, com os itens 5 e 6) fica para depois, e a regra 7 passa a dizer isso. O momento padrão, fixado pelo orquestrador, é o gate do M6 (M6 E07). A M5 E05 continua `#em-andamento`, aguardando o Windows, e conta como concluída para a regra 1: o M6 pode começar depois da rodada do M0. O pré-voo, rodado de novo com o Docker ligado, deu **aditivo (código 11)**, pin `8c563cda0575` × `main` do servidor `c942a356df5f`. A `main` do servidor avançou, então pela regra 3 a rodada do M0 (análise com `claude --agent arquiteto`) vem antes do M6. O pacote da M5 E05 ganhou as imagens do servidor (`claude --agent orquestrador`).
- 2026-11-26 — análise da rodada 5 do M0 (`claude --agent arquiteto`), contra o servidor em `c942a356df5f`: 184 commits à frente, pré-voo aditivo (código 11), oasdiff com 56 mudanças, todas `info`, e `docker/gate/` mudado.
  - Entra a M0 E05 (sincronização), que vem antes da M6 E01 (regra 3). Ela depende da M0 E04, que conta como concluída pela regra 7, e entra na lista do Windows como item 8, com a execução do gate do M6.
  - O contrato passa de 376 para 415 operações. Nenhuma existente mudou. As 39 novas são do resto do M6 do servidor (`maintenance` e `reporting`) e do Pix da M7 dele (`payments` e os `receipt-requests` do `billing`), com o campo obrigatório `receiptRequests` nas pendências do fechamento.
  - A reserva ganhou a hora prevista de chegada, que a alteração por substituição apagaria. O [ADR 0016](../adr/0016-alteracao-reenvia-o-valor-lido.md), decidido pelo usuário em entrevista, manda o `core` reenviar o valor lido de todo campo que a tela não edita, e a M0 E05 o aplica.
  - O M6 ganhou a E12 (ordens de serviço), a E13 (relatórios e arquivo do fechamento) e a E14 (hora prevista) e passou a 14 etapas. A E08 ganhou as pendências antes de fechar, com o Pix a alocar, e as 11 etapas do fechamento.
  - O M7 ganhou a E14 (provedores de pagamento) e a E15 (Pix na conta) e passou a 15 etapas. Ruling: o `zeny-front` não liga o `FAKE_PSP` nem cria mock do provedor (H4 do M7).
  - O M6 e o M7 passaram de 12 etapas. A divisão de cada um em dois arquivos fica para o usuário decidir.
  - A regra 5 ganhou o snapshot e o PDF do dia.
  - De PF-01 a PF-06, todos seguem abertos, e nenhuma captura "atende PF-NN" foi achada.
  - Nenhuma tag mudou. **O próximo orquestrador começa pela M0 E05** (`docs/roadmaps/roadmap-m0-sincronizacao.md`) **e depois segue para a M6 E01.**
- 2026-11-27 — primeiro lote do M6 (`claude --agent orquestrador`), com o limite de 6 etapas. A E01 (governança no mapa de UHs), a E02 (OOO e OOS), a E03 (execução de checklists), a E04 (relatórios de checklist), a E05 (notificações) e a E06 (escala do dia) fecharam `#concluida`, cada uma com testador de etapa, revisão final aprovada (com ressalvas na E02 a E06), 0 Críticos e 0 Importantes em aberto, e verificação ao vivo contra o `zeny-front`. Pré-voo igual (código 0), pin `c942a356df5f`. Por instrução do usuário ("pode substituir a revisão humana pela opção recomendada"), as decisões que esperariam o usuário foram tomadas pela opção recomendada e estão nas "Decisões para o usuário" de cada etapa, revisáveis. O seed passou a criar o modelo de checklist "Vistoria da UH" (E03) e o pessoal com 14 dias de escala (E06). A branch `roadmap/m6-governanca-operacao` foi integrada na `main`. **O próximo orquestrador começa pela M6 E08** (fechamento do dia) e depois segue para a E09, a E12, a E13 e a E14; a E10 e a E11 dependem da E09.
- 2026-11-27 — segundo lote do M6 (`claude --agent orquestrador`), com o limite de 6 etapas, retomado depois de a sessão anterior ser fechada no meio da Task 1 da E09 (o trabalho não commitado foi conferido e completado por um desenvolvedor novo). A E08 (fechamento do dia), a E09 (tarefas do dia e distribuição) e a E11 (achados e perdidos e danos) fecharam `#concluida`, cada uma com testador de etapa, revisão final aprovada com ressalvas, 0 Críticos e 0 Importantes em aberto e verificação ao vivo contra o `zeny-front`. A E10 (execução e inspeção) ficou `#bloqueada` antes da execução: a revisão de arquitetura do plano ainda bloqueava depois de 2 rodadas (um Importante pequeno, de dependência entre fatias), e a decisão foi ao usuário. Pedido novo ao servidor: PF-08 (a inspeção aberta legível na leitura da tarefa). Pré-voo aditivo (código 11), pin `c942a356df5f` mantido. O lote parou depois da E11, a pedido do usuário, para conter o uso; a E12 é a próxima elegível.
- 2026-11-27 — **inauguração em 03/12/2026** (decisão de prazo do usuário; skill `development-roadmap` no modo atualização). Nova regra 9, com as exceções às regras 1 (o M7 começa pelo recorte do M6, sem o gate E07) e 3 (a rodada 6 do M0 fica para depois; o front segue em `c942a356df5f`, com o pré-voo valendo), e o fim da regra 7 no roteiro de inauguração da M7 E16, executado pelo usuário em 02/12. O M6 ganhou o recorte de inauguração (encerra com E01 a E06, E08, E09 e E11; o próximo passo é só o merge da branch) e o M7, o recorte (ordem E16, E06, E01, E02, E03, E17, E05, E07) e as etapas novas E16 e E17; o M7 tem agora 17 etapas. Protocolo e prompt dos dois roadmaps alinhados ao novo ciclo das souls, com uma etapa por sessão. **O próximo orquestrador integra a branch do M6 na `main` e depois segue para a M7 E16.**
- 2026-11-27 — **prazo da build** (correção do usuário no mesmo dia): a implantação na VPS começa em qui 03/12, com a build entregue até as 12:00. A execução vai até qua 02/12, e a linha de corte passa para a noite de qua 02/12. A manhã de 03/12 fica só para integrar o lote em andamento e gerar a build. A implantação, o smoke test, o cadastro dos dados reais, a validação no Windows e o ensaio geral ficam com o usuário, a partir das 12:00 de 03/12. Tags inalteradas.
