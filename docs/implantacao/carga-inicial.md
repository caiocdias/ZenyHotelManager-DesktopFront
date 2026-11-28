# Carga inicial de implantação

A carga inicial grava no servidor do hotel, pela API, a configuração que ainda não tem tela no recorte de inauguração: setores, turnos, modelos de checklist, tipos de limpeza com créditos e faxinas programadas, de que a governança automática precisa. Grava também, se as telas da E05 e da E07 não estiverem prontas, roles, usuários, colaboradores, pontos de caixa e códigos de lançamento.

Ela vem depois do cadastro de hotel, UHs e tarifas pelas telas do app (seção 4 de `docs/demo/roteiro-inauguracao.md`) e antes da abertura.

## Antes de começar

- A carga roda do notebook do responsável pelo servidor, contra a VPS por `https://<endereço da VPS>`. Ela não vai no pacote de produção, e o computador da recepção não a recebe.
- Gere o JAR no checkout do front com `./gradlew :demo-seed:loadJar`. O resultado é `demo-seed/build/libs/zeny-load.jar`, que precisa do JDK 25.
- **Não confunda `zeny-load.jar` com `demo-seed.jar`.** O `demo-seed.jar` cria os dados fictícios da demonstração (hóspedes, reservas e usuários de exemplo). Rodado contra a VPS, ele os grava no hotel real. Na implantação, use só o `zeny-load.jar`.

## 1. Gerar o modelo

```
java -jar zeny-load.jar --template carga.json
```

O modelo traz um exemplo de cada seção. A ferramenta nunca sobrescreve um arquivo que já existe.

## 2. Preencher o arquivo

Troque os exemplos pelos dados do hotel e apague as seções que não vai usar (a seção omitida é uma lista vazia). Na linha de corte, preencha `roles` e `users` só se a E05 não estiver concluída, e `cashPoints` e `transactionCodes` só se a E07 não estiver.

| Seção | O que cria | Já existe quando há no servidor |
|---|---|---|
| `departments` | setores | um setor com o mesmo `name`, ou um dos pré-carregados pela `key` (`RECEPTION`, `HOUSEKEEPING`, …) |
| `shifts` | turnos | um turno com o mesmo `name` no mesmo `department` |
| `checklistTemplates` | modelos de checklist, criados e publicados | um modelo com o mesmo `name` |
| `cleaningTypes` | tipos de limpeza com os créditos por tipo de UH | um tipo com o mesmo `code`, inclusive os do sistema (`CHECKOUT`, `STAYOVER`, …) |
| `scheduledCleanings` | faxinas programadas numa UH (`room`) ou numa área (`area`) | uma faxina no mesmo local com o mesmo `cleaningType` |
| `roles` | roles com concessões (`grants`) e limites (`limits`) | uma role com o mesmo `name` |
| `users` | usuários com senha provisória e PIN | um usuário com o mesmo `login` |
| `employees` | colaboradores, exigidos pela distribuição das tarefas entre as camareiras | o colaborador vinculado ao mesmo `userLogin` ou, sem vínculo, com o mesmo `name` no mesmo `department` |
| `cashPoints` | pontos de caixa | um ponto com o mesmo `name` |
| `transactionCodes` | códigos de lançamento | um código com o mesmo `code` |

- As chaves não diferenciam maiúsculas, e o item desativado no servidor conta como existente.
- As referências usam a chave natural: o tipo de UH pelo `code`, a UH pelo `number`, a área pelo `name` e a role, o setor, o modelo e o tipo de limpeza pela chave da tabela.
- Cada referência tem de estar no próprio arquivo ou no servidor. Um nome com mais de um resultado no servidor é erro.
- Os campos com padrão vão sempre explícitos: `blindClose`, `serviceChargeApplies`, `required` dos itens, `context` e `applicability` dos modelos e `limits` de cada concessão (`[]` quando não há limite).
- O arquivo nunca traz senha nem PIN. Em cada usuário, `passwordEnv` e `pinEnv` dão o nome da variável de ambiente com o valor, sempre `ZENY_LOAD_USER_` seguido de maiúsculas, dígitos ou `_`.

## 3. Variáveis de ambiente

| Variável | O que guarda |
|---|---|
| `ZENY_LOAD_SERVER` | o endereço da VPS (`https://<endereço da VPS>`), ou use `--server` |
| `ZENY_LOAD_ADMIN_LOGIN` | o login do administrador, ou use `--admin-login` |
| `ZENY_LOAD_ADMIN_PASSWORD` | a senha do administrador do `.env` do servidor (ou a que a substituiu). Só por esta variável: a ferramenta não aceita senha na linha de comando |
| `ZENY_LOAD_ADMIN_NEW_PASSWORD` | a senha nova do administrador, só se o servidor exigir a troca no primeiro login; omita se não for o caso |
| `ZENY_LOAD_USER_*` | a senha provisória (de 12 a 128 caracteres) e o PIN (de 4 a 8 dígitos) de cada usuário, nos nomes que o arquivo dá. Só são exigidas para o usuário que ainda não existe no servidor: ao rodar de novo, o usuário já criado não precisa delas |

Defina as variáveis sem deixar o valor no histórico do terminal. No bash, por exemplo:

```
read -rs ZENY_LOAD_ADMIN_PASSWORD && export ZENY_LOAD_ADMIN_PASSWORD
read -rs ZENY_LOAD_USER_GOVERNANTA_PASSWORD && export ZENY_LOAD_USER_GOVERNANTA_PASSWORD
```

No PowerShell, leia o valor com `Read-Host`, que não o mostra na tela nem o grava no histórico. No PowerShell 7.1 ou mais novo:

```
$env:ZENY_LOAD_ADMIN_PASSWORD = Read-Host -MaskInput "Senha do administrador"
```

No Windows PowerShell 5.1, que não tem `-MaskInput`, use `Read-Host -AsSecureString` e converta com `NetworkCredential`:

```
$s = Read-Host -AsSecureString "Senha do administrador"
$env:ZENY_LOAD_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new("", $s).Password
Remove-Variable s
```

Repita para cada variável `ZENY_LOAD_USER_*`. Nunca escreva a senha no próprio comando: o PowerShell grava cada comando digitado no histórico do PSReadLine, num arquivo em disco, e fechar a janela não apaga esse histórico. A ferramenta nunca mostra esses valores, nem nas mensagens de erro.

## 4. Conferir com `--check`

```
java -jar zeny-load.jar --file carga.json --check --server https://<endereço da VPS> --admin-login <login>
```

O `--check` valida o arquivo inteiro e confere as referências no servidor, sem gravar nada: entre outras, que cada concessão cita uma permissão do catálogo do servidor (`GET /permissions`) com as chaves de limite que ela aceita, e que o usuário novo não recebe role desativada. Se houver erros, a ferramenta lista todos, cada um com o caminho no arquivo (como `$.users[0].roles[1]`), e nada é gravado. Corrija o arquivo e repita até sair `Arquivo de carga válido`.

## 5. Carregar

Rode o mesmo comando sem `--check`. O relatório traz uma linha por item, pelo caminho no arquivo: `criado`, `já existia`, `já existia (inativo)`, `já existia (diferente do arquivo, não alterado)`, `atualizado` ou `publicado`. O relatório não cita nome de pessoa, login nem senha.

O "diferente do arquivo" compara só estes campos do item que já existia; o que não está na lista não é comparado, e o item aparece como `já existia` mesmo que o campo divirja. Confira esses campos no app.

| Item | Campos comparados | Não comparados |
|---|---|---|
| turno | `start` e `end` | |
| modelo de checklist | `context` | as seções, os itens e a aplicabilidade (a listagem do servidor não traz o conteúdo) |
| tipo de limpeza | `name`, `defaultPriority`, `requiresInspection` e `linenChangeEveryNights` (citados no relatório); os créditos e o modelo são mesclados | |
| faxina programada | `frequencyDays` | `lastDoneOn`, que é só o ponto de partida: o servidor o avança a cada faxina feita |
| role | as concessões e os limites, sem contar a ordem | `description` |
| usuário | nada | o nome, a senha, o PIN e as roles |
| colaborador | o usuário vinculado (`userLogin`) | `position`, `email` e `phone` |
| ponto de caixa | `blindClose` | |
| código de lançamento | todos os campos do arquivo | |

O setor só é procurado pelo nome; não há outro campo a comparar.

**Se falhar no meio,** o relatório mostra o que já foi gravado e a linha `Falha em <caminho>: …`. Corrija a causa e rode de novo com o mesmo arquivo: a carga completa o que faltou sem duplicar nada. Se o servidor recusar uma concessão (por exemplo, acima das permissões do administrador), a linha cita o caminho da role: ajuste as concessões no arquivo, porque quem decide a delegação é o servidor.

## O que a carga não faz

- A carga não apaga, não desativa e não reativa nada. Um item desativado no servidor continua desativado.
- Só o tipo de limpeza existente é atualizado. A carga mescla os créditos (nenhum crédito que o servidor já tem sai) e troca o modelo de checklist quando o arquivo o define. Os outros campos ficam com o valor do servidor, e o relatório cita os que divergem.
- Role, usuário (senha, PIN e roles), colaborador, setor, turno, modelo, faxina, ponto de caixa e código que já existem não são alterados. A divergência só aparece no relatório.

## Onde guardar e quando apagar o arquivo

O arquivo traz nomes de colaboradores e logins, que são dados pessoais. Guarde-o só no notebook, fora de pasta sincronizada e fora do repositório, e não o envie por e-mail nem por mensagem. Quando a carga terminar e você conferir os cadastros no app, apague o arquivo. Apague também as variáveis com as senhas (`Remove-Item Env:ZENY_LOAD_*` no PowerShell; `unset` de cada uma no bash) e feche o terminal.
