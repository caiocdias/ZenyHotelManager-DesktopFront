# Atualização do hotel com a leva da rodada 6 (M8)

Este documento diz a quem implanta o que conferir e conceder antes de levar ao hotel em produção a build com a leva da rodada 6 do M8 (etapas E01 a E05 e E07 do roadmap `docs/roadmaps/roadmap-m8-pagamentos-fiscal-restaurante.md`). Quem decide a atualização e a faz é o usuário; este texto não implanta nada. A demonstração do que a leva entrega está em `docs/demo/roteiro-m8.md`.

**Decisão do usuário (2026-12-03):** esta leva não vai ao hotel sozinha. A atualização é uma só, com as levas das rodadas 6 e 7 (até a E16), depois de o `roteiro-m8.md` da E16 ser aprovado no Windows. O servidor da VPS é atualizado antes do front.

## 1. Condições

- **Servidor antes do front.** O servidor da VPS precisa estar em `28e69a9fb17e` ou depois. Esse é o `commit` de `api/server-pin.properties`. A tag `inauguracao-2026-12-03` do servidor ainda não o contém (resultado abaixo): atualize o servidor da VPS antes de instalar o front. A build da `main` fixa o servidor nesse commit e gera o SDK do contrato dele (o pin anterior era o da rodada 6 do M0).
- **O commit já está na tag do servidor?** Conferido só com leitura, no checkout do servidor:

  ```
  git -C <checkout do servidor> merge-base --is-ancestor 28e69a9fb17e inauguracao-2026-12-03
  ```

  Na atualização, substitua `inauguracao-2026-12-03` pela tag ou pelo commit que a VPS vai rodar.

  Resultado em 2026-12-03: saída 1, ou seja, `28e69a9fb17e` ainda não está dentro da tag `inauguracao-2026-12-03` do servidor, e o servidor da VPS precisa ser atualizado antes do front. Em 2026-12-02, na conferência anterior, o pin da rodada 6 do M0 já estava dentro da tag. Repita a conferência no dia da atualização: se a tag mudar, o resultado pode mudar. Se a saída for 1, o servidor da VPS ainda não tem o commit e precisa ser atualizado primeiro.
- O `VERSAO.txt` do pacote de produção diz o servidor fixado da build. Confira-o contra o servidor da VPS antes de instalar o front.

## 2. Permissões a conceder por papel

Os papéis do hotel são criados pela carga inicial ou pela tela, contra o servidor que a VPS já roda. Um papel criado à mão ou editado não recebe sozinho a permissão nova (`docs/operacao/implantacao.md`, linha 309, no repositório do servidor, só leitura). Conceda no editor de perfis do app (M7 E05). A coluna dos papéis é a sugestão da demonstração; quem decide é o hotel.

| Permissão | Para que serve nesta leva | Papel sugerido | Situação (desde `c942a356df5f`) |
|---|---|---|---|
| `billing.payments.receive` | pedir cartão no terminal (Smart POS e TEF) e reportar o resultado | Recepcionista | Já existia |
| `billing.payments.refund` | pedir a devolução Pix pelo provedor e alocar o pedido "a alocar" | Gerente (quem não a tem pede a aprovação de um superior) | Já existia |
| `reservations.reservations.read` | ver a "Garantia com cartão" no detalhe da reserva | Recepcionista | Já existia |
| `reservations.reservations.manage` | remover o cartão de garantia | Recepcionista | Já existia |
| `guests.purge.simulate` | abrir "Expurgo de dados sensíveis" na "Gestão" | Gerente | Nova desde `c942a356df5f` |

Como foi conferido (só leitura, no servidor): as quatro primeiras já constam no código do servidor em `c942a356df5f` (`BillingPermissions.kt` e `ReservationsPermissions.kt`); `guests.purge.simulate` não aparece em nenhum arquivo dele nesse commit e aparece no servidor desde o pin da rodada 6 do M0 e continua no pin atual, na documentação de implantação e no contrato. Todas as cinco constam em `api/openapi.yaml` deste repositório. O Administrador recebe `guests.purge.simulate` sozinho quando o servidor sobe; os demais papéis a recebem só se forem criados do modelo Gerente sem edição. Os papéis do hotel precisam dela por concessão.

## 3. Sem fornecedor

Sem terminal configurado, sem provedor ligado e sem a permissão nova, a tela do hotel fica como antes. Na VPS, as integrações não homologadas ficam desligadas. Por etapa:

- **E01 (provedor falso):** nada. O provedor falso só existe no `zeny-front` (item 5).
- **E02 (cartão Smart POS):** sem terminal na lista do servidor, a conta não mostra "Cartão no terminal", e o recebimento manual fica igual. Os dados do cartão (modo, terminal, verificação) nos pagamentos só aparecem se existir venda com cartão integrado; pagamento sem esses dados aparece como antes.
- **E03 (cartão TEF):** na produção a ação nunca aparece: sem o simulador (que o pacote de produção nunca liga), o app não abre a mesa do TEF, e configurar um terminal na estação não a liga. Só com um TEF real, que ainda depende da escolha do fornecedor (D1).
- **E04 (devolução Pix pelo provedor):** sem provedor, nenhum pagamento existente ganha ação nova. A lista de devoluções "a alocar" nas pendências do fechamento só aparece quando o servidor a manda com itens.
- **E05 (garantia com cartão):** a seção "Garantia com cartão" só aparece na reserva que tem cartão registrado; com a lista vazia, o detalhe da reserva fica como antes. A remoção exige `reservations.reservations.manage`.
- **E07 (simulação do expurgo):** sem `guests.purge.simulate`, a entrada "Expurgo de dados sensíveis" não aparece na "Gestão", e o menu fica como antes até alguém conceder a permissão (seção 2).

## 4. Com fornecedor

Só aparece quando o servidor tem terminal, provedor ou habilitação que a ligue:

- **Smart POS:** terminal de cartão configurado no servidor e provedor ligado (E02).
- **TEF:** TEF habilitado no servidor e terminal TEF configurado na estação. Até a escolha do fornecedor, o app só tem o simulador, que nunca vai à produção (E03).
- **Devolução Pix pelo provedor:** provedor de pagamento ligado, em Pix que entrou por ele (E04).
- **Garantia com cartão:** token de cartão registrado na reserva. O app lista e remove; o registro pelo app é a E06.
- **E06 (registro do token pelo componente do provedor):** continua `#bloqueada` pela escolha do fornecedor (D1 do roadmap). Esta leva não registra cartão pelo app.

A simulação do expurgo (E07) não depende de fornecedor, só da permissão.

## 5. Pacote de produção

O pacote de produção (`tools/prod-package/`) não leva o provedor falso nem a configuração que o liga, e nunca liga o simulador do TEF (o código do simulador está no JAR, mas nada o ativa). Isso é provado por `tests/test_prod_package_fake_psp.sh` e `tests/test_prod_package_tef.sh`, que rodam no gate do projeto. Esta leva não muda o script do pacote (`tools/prod-package/`) nem a tag `inauguracao-2026-12-03`. Mas levar a leva ao hotel exige regerar o pacote de produção a partir da `main`, depois do merge (`./gradlew :app:desktopJar` e `bash tools/prod-package/package.sh`).

A implantação fica com o usuário: este documento só diz o que conferir e conceder. Rodar o roteiro no Windows e decidir a atualização também ficam com ele.
