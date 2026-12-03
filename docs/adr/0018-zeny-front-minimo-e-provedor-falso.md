# 0018 — O `zeny-front` sobe o mínimo do servidor novo e liga o provedor falso de pagamentos

- Estado: aceita · 2026-11-30 · tomada pelo arquiteto pela opção recomendada, na análise automática da rodada 6 do M0 (sem usuário; regra 10 do [README dos roadmaps](../roadmaps/README.md)); confirmada pelo usuário em entrevista em 2026-12-03 (opção recomendada)
- Design: [spec](../superpowers/specs/2026-11-10-front-desktop-design.md) §5 e §6.4 · estende: [ADR 0003](0003-ambiente-do-servidor-isolado.md) · relacionadas: [ADR 0017](0017-cartao-no-desktop-sem-numero-do-cartao.md), hipótese H4 do [M7](../roadmaps/roadmap-m7-gestao-cadastros.md)
- Etapas que aplicam: M0 E06 (item 1) e M8 E01 (item 2)

## Contexto

O ambiente `zeny-front` (ADR 0003) sobe o `docker/compose.yaml` do servidor com um override do front: projeto `zeny-front`, imagem pelo commit, porta 8088. Entre `c942a356df5f` e `db424c51c752`, esse compose passou a ser o de produção (M8 E10, E11, E14 e E18 do servidor):

- serviço `migrate` de uso único, do qual a `api` depende, e três papéis de banco (`ZENY_DB_ADMIN_*`, `ZENY_DB_MIGRATION_*`, `ZENY_DB_*`);
- o `db` construído (`zeny-postgres:dev`), com `archive_command` do pgBackRest, e dependente do `backup-target-certs` do profile `backup-target-local`;
- `backup`, `storage-mirror`, `prometheus` e `alertmanager`, e o destino simulado do backup (`backup-target`, `backup-target-init`) no profile `backup-target-local`;
- cerca de vinte variáveis novas no `docker/.env.example`, várias delas segredos que o compose exige ("Vazia, o compose não sobe").

O notebook tem 14 GB e pouca memória livre, e o pacote do Windows leva as imagens salvas.

Na mesma faixa, o servidor ganhou o cartão Smart POS, a devolução Pix e o token de cartão, todos dependentes de um provedor. O único é o `FAKE_PSP`, um adaptador de verdade que fala por HTTP com um protocolo mínimo (`FakePspWire` e `FakePspTerminalWire`) contra um WireMock nos testes do servidor. Ele só existe com `zeny.payments.allow-fake-provider=true`, recusa o ambiente de produção e precisa da URL de homologação. O `docker/gate/` do servidor ainda não traz esse mock: o gate do M7 dele (E12) está pendente. Na rodada 5, a ruling H4 deixou o `FAKE_PSP` desligado no `zeny-front` e mandou reavaliar nesta rodada. O prompt da rodada automática (decisão do usuário em 2026-11-28) pede que as etapas que dependem de fornecedor usem o provedor falso do servidor.

## Decisão

1. **Serviços:** o `zeny-front` sobe só o que a `api` precisa para responder e o que o `db` exige para subir. Os serviços de operação (backup, espelho dos anexos, Prometheus e Alertmanager) ficam fora quando o override consegue tirá-los sem editar o compose do servidor. Quando o `db` não sobe sem a cadeia do backup, ela sobe com o destino simulado do profile `backup-target-local` e os padrões de desenvolvimento. Os segredos novos são gerados pelo `gen-env.sh`, como os antigos (H4 do M0). A M0 E06 aplica a regra e registra no handoff, serviço por serviço, o que subiu e por quê. As imagens salvas para o Windows acompanham o que sobe.
2. **Provedor falso:** o `zeny-front` liga o `FAKE_PSP` como provedor Pix e de cartão, com terminais Smart POS de demonstração e o TEF habilitado. O mock HTTP do protocolo do `FAKE_PSP` (WireMock, imagem fixada por digest) entra em `tools/server-env/`, só no projeto `zeny-front`. Ele tem ações documentadas para aprovar ou recusar uma cobrança, uma devolução e uma order. A M8 E01 aplica.
   - O pacote de produção (`tools/prod-package/`) nunca leva o mock nem a configuração do `FAKE_PSP`, e um teste do pacote prova isso. O próprio servidor recusa o `FAKE_PSP` no ambiente de produção.
   - Os stubs seguem o protocolo do commit fixado. Cada rodada do M0 compara `FakePspWire` e `FakePspTerminalWire` entre os pins e acerta o mock na etapa mecânica.
   - Quando o servidor publicar um mock reaproveitável no `docker/gate/` dele (pedido PF-13), o `zeny-front` passa a usá-lo, e o mock do front sai.

## Alternativas descartadas

- **Subir o compose inteiro do servidor no `zeny-front`.** Funciona sem pensar, mas põe no notebook e no Windows backup, espelho, métricas e alertas que a demonstração não usa, com mais imagens no pacote e mais memória.
- **Manter a H4 (sem provedor no `zeny-front`).** As telas de cartão Smart POS, devolução e token só seriam provadas com repositório falso, e a demonstração mostraria só recusas. Vai contra o pedido do usuário para estas etapas.
- **Esperar o mock do servidor (PF-13) antes das telas.** Sem data: o gate do M7 do servidor depende de fornecedores ainda em aberto. Todas as telas do M8 ficariam paradas.
- **Um provedor falso dentro do desktop**, simulando as respostas da API. Não testaria o servidor de verdade, e o código de simulação ficaria no app.

## Consequências

- O `tools/server-env/` ganha uma peça de runtime, o mock, que o front mantém até o PF-13. Copiar um protocolo interno do servidor tem custo: se o `FakePspWire` mudar, as verificações ao vivo quebram até a próxima rodada acertar os stubs.
- O roteiro de demonstração passa a mostrar o caminho feliz do Pix (M7 E15), do Smart POS, da devolução e da lista de tokens. A aprovação vem de uma ação explícita no mock, e não do hóspede.
- O `zeny-front` deixa de ser igual à produção em pagamentos: lá não há provedor até o fornecedor. As telas tratam os dois casos, e os roteiros dizem o que só aparece na demonstração.
- **Confirmada pelo usuário** em 2026-12-03, por entrevista, pela opção recomendada. Antes disso, era revisável por ter sido tomada sem ele.
