# Prompt da rodada automática do M0

Lido por `rodar_lotes.sh` (item `arquiteto:docs/roadmaps/prompt-rodada-m0.md`), numa sessão `claude --agent arquiteto` sem usuário. Decisão do usuário em 2026-11-28: o front avança para os marcos novos do servidor sem que alguém confira a cada vez.

---

Faça a análise da próxima rodada do M0 deste repositório, como manda a regra 3 de `docs/roadmaps/README.md`, com a skill `development-roadmap` no modo atualização.

1. **Há o que sincronizar?** Compare o servidor fixado em `api/server-pin.properties` com a `main` do servidor em `/home/caio/repos/ZenyHotelManager`. Esse repositório é só leitura (regra 4 do README): nada de worktree, checkout ou arquivo novo lá. Use `tools/server-drift.sh` ou o diff do contrato OpenAPI entre os dois commits.
   - Se a `main` do servidor não tem operação nova nem mudança em operação usada pelo front desde o commit fixado, não mude nada e termine com `LOTE: sem-etapa -`.
   - Se uma rodada anterior já está pendente no `docs/roadmaps/roadmap-m0-sincronizacao.md` (etapa mecânica `#pendente`), também termine com `LOTE: sem-etapa -`: ela roda antes.
2. **Se há, escreva a rodada:**
   - **Etapa mecânica:** acrescente ao `docs/roadmaps/roadmap-m0-sincronizacao.md` a etapa da rodada, como nas rodadas anteriores: fixar o HEAD atual da `main` do servidor, regenerar o SDK, consertar o que quebrar e gerar o pacote. A validação no Windows segue a regra 7 e a regra 9 do README e não para o lote.
   - **Etapas das telas novas:** distribua as operações novas em etapas no roadmap do M9, `docs/roadmaps/roadmap-m9-<slug>.md`, na branch `roadmap/m9-<slug>`, com o `<slug>` tirado do conteúdo da primeira leva. O `roadmap-m8-pagamentos-fiscal-restaurante.md` fechou com a E16, na rodada 7 (decisão do usuário em 2026-12-03): não acrescente etapas a ele. Se o M9 não existir, crie-o no formato da skill. Se existir, acrescente etapas com o próximo ID livre. As dependências podem citar etapas do M8 pelo arquivo dele.
     - O pré-requisito do M9 é a etapa mecânica mais recente do M0 `#concluida`, não o gate do M7, como no M8. É uma exceção à regra 1, por decisão do usuário em 2026-11-28; registre-a no README. A primeira etapa do M9 também espera a M8 E16 (`#concluida`, ou `#em-andamento` só "Aguardando o Windows", regra 7).
     - Prioridade:
       1. o que a recepção usa no dia a dia: caução e pagamento integrado, NFS-e no check-out e conciliação;
       2. o restaurante: PDV, comandas, produção, café da manhã e lançamento no quarto, com a NFC-e;
       3. o resto.
     - Cada etapa cabe num plano de 1 a 3 fatias, com critérios de aceite binários.
     - O "Prompt de execução" tem limite de 1 etapa.
     - A tabela de Papéis é a do template atual da skill.
     - As etapas que dependem de fornecedor ainda não escolhido usam o provedor falso do servidor e dizem isso.
   - **Pedidos ao servidor:** atualize `docs/pedidos-servidor.md` com o que faltar na API.
   - **Decisões de arquitetura:** viram ADR, pela opção recomendada, como decisão revisável.
3. **Produção:** desde 03/12/2026 o hotel usa a build da tag `inauguracao-2026-12-03`. O que estas etapas entregam vai à produção numa atualização posterior. Nenhuma etapa muda comportamento que o hotel já usa sem necessidade, e as que mudam dizem isso nos critérios.
4. **Validação:** rode o `check_roadmap.py` da skill em cada roadmap alterado e corrija os erros.
5. **Commit:** commite só os documentos na `main`, com o trailer `Soul: arquiteto`.
