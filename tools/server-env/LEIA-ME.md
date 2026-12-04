# Zeny Hotel Manager: servidor do ambiente de demonstração (Windows)

Este pacote sobe o servidor do Zeny (commit `@SERVER_COMMIT@`, imagem `zeny-hotel-manager:@SERVER_TAG@`) no Docker Desktop, como o projeto compose `zeny-front`. Todos os comandos são PowerShell, a partir da pasta deste pacote.

Para a demo atual (M8, leva da rodada 6), siga `roteiro-m8.md` do início ao fim; a demo acumulada do M1 ao M6 está em `roteiro-m6.md` (e a do M1 ao M5, em `roteiro-m5.md`); este arquivo é a referência de operação.

O compose do servidor tem serviços de operação (backup, espelho dos anexos, monitoramento). Este pacote sobe só o que o app precisa: banco (`db`), `migrate`, `storage`, `storage-init`, `api` e `proxy`. `migrate` e `storage-init` são de uso único: aplicam as migrações e criam o espaço dos arquivos e terminam com `Exited`, o que não é erro. As imagens são `zeny-hotel-manager:@SERVER_TAG@` (api e migrate), `zeny-postgres:@SERVER_TAG@` (banco), mais `pgsty/minio` e `caddy`.

Atenção: o servidor fala HTTP puro. Use apenas em rede confiável. Nunca use `-p zeny` nos comandos (esse é o projeto de desenvolvimento do servidor); use sempre `-p zeny-front`.

## 0. Pré-requisitos

- Docker Desktop com Compose v2.24.4 ou mais novo (`docker compose version`), por causa do `!override` do arquivo `compose.override.yaml`.
- JDK 25, obrigatório para o app e para o `demo-seed` (com um Java mais antigo eles não abrem). Confira com `java -version`.

## 1. Primeira vez (com internet)

Comece numa pasta nova, com o conteúdo deste pacote, e confira que o Docker não tem nada do projeto `zeny-front`: nenhuma linha `zeny-front` no primeiro comando e nenhum volume no segundo.

```powershell
docker compose ls -a
docker volume ls --filter label=com.docker.compose.project=zeny-front
```

Se sobrou algo de uma tentativa anterior (inclusive só volumes), limpe só pelo nome do projeto. O comando funciona sem o `.env` e sem os arquivos do compose, e apaga os dados da demo anterior. Depois, confira de novo:

```powershell
docker compose -p zeny-front down -v
```

Gere o `.env` sem precisar de bash no Windows. O endereço de escuta `0.0.0.0` já é o padrão do `compose.override.yaml` deste pacote:

```powershell
docker run --rm -v "${PWD}:/w" -w /w alpine:3.22@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f sh -c "apk add --no-cache bash openssl >/dev/null && bash gen-env.sh --public-endpoint http://localhost:8088 .env"
```

O `gen-env.sh` gera dez segredos, entre eles os do banco (`ZENY_DB_ADMIN_PASSWORD`), do backup e do espelho dos anexos que o compose do servidor exige mesmo sem esses serviços no ar; ele não imprime os valores, só os nomes. Um `.env` de uma versão anterior do pacote não os tem: não adianta reaproveitá-lo.

O endereço `http://localhost:8088` serve para o app nesta máquina. Para acessar de outra máquina da rede, edite só a linha `ZENY_STORAGE_PUBLIC_ENDPOINT` do `.env` (`http://<IP do Windows>:8088`) e rode o `up -d` de novo. Só use `--force` depois do `down -v` (seção 3): com os volumes existentes, as chaves novas não abrem os dados antigos.

Guarde uma cópia do `.env` fora da pasta do pacote: a chave de cifragem e a senha root do MinIO valem enquanto o volume existir, e perdê-las inutiliza os dados.

Antes, apague do PowerShell a variável de perfis do Compose: uma variável de ambiente do processo vale mais que o `.env` e, se vier herdada, ligaria serviços de operação (backup, monitoramento) que esta demo não usa.

```powershell
$env:COMPOSE_PROFILES = $null
```

**Resultado esperado:** nenhuma saída; o prompt volta.

Construa as imagens (`zeny-hotel-manager` e `zeny-postgres`, a partir de `server\`) e suba o servidor:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env build
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env up -d
```

Espere o readiness repetindo o comando abaixo até aparecer `{"status":"UP"}` (o `Invoke-RestMethod` lança exceção no 503 enquanto o servidor sobe, por isso `curl.exe`):

```powershell
curl.exe -fsS http://localhost:8088/actuator/health/readiness
```

Ao terminar o `up -d`, `docker compose -p zeny-front ps -a` mostra `db`, `storage`, `api` e `proxy` rodando e `migrate` e `storage-init` com `Exited (0)`.

Login do admin: usuário `ZENY_ADMIN_LOGIN` e senha `ZENY_ADMIN_PASSWORD`, ambos no `.env`. A troca de senha é obrigatória no primeiro login.

### Sem internet

Só depois de já ter um `.env`. As imagens vêm em `images\zeny-server-images.tar` (gerado no notebook com `tools/server-env/save-images.sh`). Carregue-as e suba sem `build`:

```powershell
docker load -i images\zeny-server-images.tar
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env up -d --pull never
```

O `--pull never` impede qualquer tentativa de baixar imagem: sem internet, o `up` usa só as imagens carregadas (as do servidor, o mock e a ação do provedor falso).

## 2. Atualizar

Trocar o commit do servidor (o `@SERVER_COMMIT@` do início) exige recomeçar do zero: os volumes antigos não servem para o servidor novo e o compose do servidor muda de uma versão para outra.

1. Extraia o pacote novo numa pasta nova.
2. Na pasta antiga, rode `down -v` (seção 3). Isso apaga os dados da demo.
3. Na pasta nova, gere o `.env` (seção 1). Só use `--force` depois do `down -v`; um `.env` do pacote anterior não serve (faltam segredos).
4. Rode `build` e `up -d` (comandos da seção 1) e popule os dados com o seed (seção 3).

## 3. Parar e recriar a demo

Parar sem apagar nada (os dados da demo continuam nos volumes):

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env down
```

Recriar a demo do zero. Atenção: `down -v` apaga banco e arquivos da demo.


```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env down -v
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env up -d
```

**A recriação vale só para o dia em que é feita.** O servidor fecha o dia sozinho às 03:00 do dia seguinte: as chegadas confirmadas sem check-in viram "Não compareceu", com multa, as diárias são lançadas e a data operacional passa ao dia seguinte. Recrie a demo (`down -v`, `up -d` e o seed) no mesmo dia do roteiro ou da demo, depois das 03:00, e nunca use no dia seguinte um ambiente recriado na véspera.

Depois de recriar, popule os dados com o `demo-seed.jar`, que já vem na pasta `app\` deste pacote. Depois do `down -v`, a senha inicial do administrador volta a ser a `ZENY_ADMIN_PASSWORD` do `.env`, mesmo que uma execução anterior a tenha trocado.

O seed lê os segredos de variáveis de ambiente (`$env:ZENY_SEED_ADMIN_PASSWORD` e as demais abaixo), nunca da linha de comando, que fica na lista de processos. O bloco abaixo pede cada valor numa janela de credencial ou num prompt sem eco. Não digite o valor numa linha do PowerShell (por exemplo, `$env:… =` com a senha): o PowerShell 5.1 grava em texto puro cada linha digitada no histórico (`ConsoleHost_history.txt`). Senhas têm de 12 a 128 caracteres; o PIN do Gerente, de 4 a 8 dígitos. Escolha os seus próprios valores; em cada janela, só a senha importa (o nome do usuário é só um rótulo).

Rode uma linha por vez (cole, Enter, responda a janela). Se você colar o bloco inteiro de uma vez, o `Read-Host` e o `Get-Credential` leem a linha seguinte do bloco como resposta:

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_ADMIN_PASSWORD", (Get-Credential -UserName administrador -Message "Senha atual do administrador").GetNetworkCredential().Password, "Process")
[Environment]::SetEnvironmentVariable("ZENY_SEED_ADMIN_NEW_PASSWORD", (Get-Credential -UserName administrador -Message "Senha nova do administrador").GetNetworkCredential().Password, "Process")
[Environment]::SetEnvironmentVariable("ZENY_SEED_MANAGER_PASSWORD", (Get-Credential -UserName gerente -Message "Senha do Gerente").GetNetworkCredential().Password, "Process")
[Environment]::SetEnvironmentVariable("ZENY_SEED_RECEPTIONIST_PASSWORD", (Get-Credential -UserName recepcao -Message "Senha da Recepção").GetNetworkCredential().Password, "Process")
[Environment]::SetEnvironmentVariable("ZENY_SEED_HOUSEKEEPER_PASSWORD", (Get-Credential -UserName governanta -Message "Senha da Governança").GetNetworkCredential().Password, "Process")
$pin = Read-Host -AsSecureString "PIN do Gerente"
[Environment]::SetEnvironmentVariable("ZENY_SEED_MANAGER_PIN", [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($pin)), "Process")
Remove-Variable pin
java -jar app\demo-seed.jar --server http://localhost:8088 --admin-login admin
```

- O `admin` do fim da linha é o `ZENY_ADMIN_LOGIN` do `.env`; se lá estiver outro, troque.
- Se você cancelar uma janela de credencial, aparece um erro em vermelho e aquela variável não é definida (ou fica com o valor da rodada anterior, na mesma janela): rode de novo só a linha dela antes do `java -jar`.
- Ao terminar, feche este PowerShell ou apague as variáveis com `Remove-Item Env:ZENY_SEED_*`.
- A primeira execução troca a senha inicial do administrador (que o servidor marca como provisória) para `ZENY_SEED_ADMIN_NEW_PASSWORD`. Nas seguintes, o programa entra direto com a senha nova.
- Se não houver senha nova a definir, **omita** `ZENY_SEED_ADMIN_NEW_PASSWORD`: pule a linha dela e, se ela já foi definida nesta janela, apague-a com `Remove-Item Env:ZENY_SEED_ADMIN_NEW_PASSWORD`. Um valor vazio dá no mesmo: o `SetEnvironmentVariable` com valor vazio apaga a variável.
- Cuidado com tentativas erradas: senha do administrador errada repetida gasta as tentativas e bloqueia a conta; se a primeira execução falhar por senha, confira os valores antes de repetir.
- Repetir a execução é seguro: o que já existe é conferido e mantido, e a saída traz só contagens (criados e já existentes), sem nomes nem documentos de hóspedes.
- Ajuda: `java -jar app\demo-seed.jar --help`. Códigos de saída: 0 concluído, 1 falha (mensagem em português), 2 argumento inválido.

## 4. Abrir o app

O app (`app\zeny-desktop.jar`) abre com o JDK 25, a partir da pasta deste pacote:

```powershell
java -jar app\zeny-desktop.jar
```

Para a demo, abra no modo que mostra no menu todas as áreas do perfil, com "(em breve)" nas que ainda não têm tela. As aspas são necessárias: sem elas, o PowerShell parte o argumento no ponto e o Java não encontra a classe.

```powershell
java "-Dzeny.devShell=true" -jar app\zeny-desktop.jar
```

Para a demo do cartão no terminal TEF, abra com o simulador, que aprova ou recusa a venda por dois botões, e informe o terminal da estação no app (o pacote de produção nunca liga o simulador): `java "-Dzeny.devShell=true" "-Dzeny.tef.simulator=true" -jar app\zeny-desktop.jar`.

O PowerShell fica ocupado enquanto a janela do app estiver aberta; fechar a janela devolve o prompt. Na tela inicial, informe o servidor (`http://localhost:8088` nesta máquina) e entre com um usuário da demo. Os roteiros da demo estão nesta pasta: `roteiro-m8.md` (o atual, do M8), `roteiro-m5.md` (a demo acumulada do M1 ao M5), `roteiro-m4.md`, `roteiro-m3.md`, `roteiro-m2.md` e `roteiro-m1.md`.

## 5. Firewall

Para outras máquinas da rede acessarem a porta 8088, abra o PowerShell como administrador:

```powershell
New-NetFirewallRule -DisplayName "Zeny front 8088" -Direction Inbound -Protocol TCP -LocalPort 8088 -Action Allow -Profile Private -RemoteAddress LocalSubnet
```

A regra só vale em redes da categoria Private. Confira a categoria da rede com `Get-NetConnectionProfile`; se estiver Public, a regra não se aplica e as outras máquinas não alcançam a porta 8088, sem nenhum aviso. Para mudar para Private:

```powershell
Set-NetConnectionProfile -InterfaceAlias <nome> -NetworkCategory Private
```

Para remover a regra:

```powershell
Remove-NetFirewallRule -DisplayName "Zeny front 8088"
```

## 6. Provedor falso de pagamentos

O servidor desta demonstração cobra Pix, devolução e cartão (maquininha Smart POS) de mentira: o provedor é o `FAKE_PSP` (ADR 0018), ligado pelo seed, e o "banco" é um mock (`fake-psp`) que roda junto do servidor, sem porta aberta. Ninguém paga nada de verdade: **quem decide** se a cobrança, a devolução ou a venda da maquininha foi aprovada ou recusada é o operador da demonstração, por um comando. É só para a demonstração: o pacote de produção não leva o mock, os comandos abaixo nem a configuração do provedor falso.

Depois do seed, o app tem o `FAKE_PSP` ligado e dois terminais de demonstração (`RECEPCAO_01` e `RECEPCAO_02`). Peça a cobrança pelo app (por exemplo, "Pedir Pix" numa conta) e, quando a tela mostrar que espera o pagamento, rode **na pasta deste pacote**, no PowerShell. Cada comando abaixo é uma linha só:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao listar
```

**Resultado esperado:** sete listas ("Cobranças Pix pendentes", "Devoluções pendentes", "Orders do terminal pendentes", "Pré-autorizações pendentes", "Capturas pendentes", "Estornos pendentes" e "Liberações pendentes"), cada uma com o id, o valor e a hora dos pedidos que ainda esperam decisão (a mais recente primeiro).

Aprove ou recuse um pedido pelo tipo (`pix`, `devolucao`, `terminal`, `preautorizacao`, `captura`, `estorno` ou `liberacao`). Sem o id no fim do comando, vale o pedido pendente mais recente do tipo; com o id da lista, vale aquele:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar pix
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar pix
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar devolucao
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar devolucao
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar terminal
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar terminal
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar preautorizacao
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar preautorizacao
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar captura
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar captura
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar estorno
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar estorno
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar liberacao
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar liberacao
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao falhar preautorizacao
```

**Resultado esperado:** uma linha dizendo qual pedido foi aprovado ou recusado e o valor. A última linha não decide pedido: `falhar preautorizacao` arma uma falha para a próxima caução Smart POS (veja "Pedido ao provedor da pré-autorização que falhou", abaixo). Se o id não existe, é de outro tipo ou já foi decidido, o comando diz isso em português, sai com erro e não decide nada.

**Quanto esperar:** o servidor consulta o mock a cada 10 segundos, mas cada pedido só é reconsultado a cada 30 segundos. Depois do comando, a tela muda em **até cerca de 40 segundos** (na verificação, entre 31 e 40 segundos, contando o tempo do próprio comando). Não repita o comando por causa da espera.

- O pedido da cobrança também leva até cerca de 10 segundos para chegar ao mock: se o comando disser que não achou o pedido logo depois de pedi-lo no app, espere um pouco e rode de novo.
- **O mock guarda tudo na memória.** Se o contêiner `fake-psp` reiniciar (ele cai, o Docker é reiniciado ou o servidor é parado com `down` e subido de novo), ele esquece os pedidos pendentes: a devolução pendente é recusada pelo servidor na próxima verificação (o mock responde "não encontrada"), a cobrança Pix e a order do terminal ficam presas, sem decisão possível, e o status do provedor na área de pagamentos do app passa a mostrar falhas. O conserto é recriar a demonstração (seção 3: `down -v`, `up -d` e o seed).
- **O mock lembra só dos últimos 1000 pedidos.** Depois de mais de 1000 chamadas do servidor ao mock (a demonstração normal fica longe disso), o pedido mais antigo some do `listar` e não pode mais ser decidido, sem aviso. Também se resolve recriando a demonstração.
- Sem internet: as imagens do mock (`wiremock`) e da ação (`python`) vêm em `images\zeny-server-images.tar`, junto com as do servidor (seção 1, "Sem internet").
- No notebook de desenvolvimento, `tools/server-env/fake-psp.sh listar|aprovar|recusar <tipo> [id]` faz o mesmo, pelo mesmo serviço.
- **Caução no terminal (pré-autorização, captura e liberação)** (verificação ao vivo da M8 E09, `LiveFakePspPreAuthorizationCheck`): a caução Smart POS pedida na conta gera no mock uma order de captura manual, que aparece em "Pré-autorizações pendentes". `aprovar preautorizacao <id>` deixa a caução `AUTHORIZED`; `recusar preautorizacao <id>`, `DECLINED`. Sobre a aprovada, a captura (total ou parcial) pedida na conta aparece em "Capturas pendentes", com o id `CAP…` (o final do id da order) e o valor capturado: `aprovar captura <id>` leva a caução a `CAPTURED` (o capturado vem do pedido; o que sobra do pré-autorizado é o liberado, e a saída do comando diz os dois) e registra o pagamento do capturado na conta; `recusar captura <id>` faz a captura falhar e a caução fica retida. A liberação sem captura também espera o operador: o mock responde o cancelamento na hora, mas o servidor só dá a caução por liberada quando a consulta mostra a order cancelada, então o pedido aparece em "Liberações pendentes", com o id `LIB…`: `aprovar liberacao <id>` leva a caução a `RELEASED` na verificação seguinte; `recusar liberacao <id>` a mantém autorizada (o servidor a segura depois). A captura de uma caução ainda não aprovada não aparece na lista. Para repetir a verificação: `(set -a; . .server/seed-secrets.env; set +a; ZENY_LIVE_PAYMENTS=1 timeout 900 ./gradlew :demo-seed:test --tests '*LiveFakePspPreAuthorizationCheck*' --rerun)`, com `ZENY_SEED_ADMIN_PASSWORD` igual à senha do administrador (ela lê a fila de pedidos ao provedor e confere que nenhum ficou `FAILED`).
- **Estorno da venda no terminal** (verificação ao vivo da M8 E09, `LiveFakePspCardRefundCheck`): a venda Smart POS aprovada (`aprovar terminal`) passa a aceitar o estorno: o pedido de estorno da conta (`POST /api/v1/folios/{folioId}/refund-requests` com o recebimento Smart POS) chega ao mock como `POST /v1/orders/{id}/refund`, que responde na hora com o reembolso em andamento, e o pedido aparece em "Estornos pendentes", com o id `EST…` (o final do id da order) e o valor inteiro da venda. `aprovar estorno <id>` deixa o reembolso `RECORDED`; `recusar estorno <id>`, `FAILED`. O estorno de uma venda ainda não aprovada não aparece na lista. Recusado, o estorno pode ser pedido de novo: cada pedido à mesma venda tem o próprio id (`EST…`, e `EST…-2`, `EST…-3` nos seguintes) e o próprio reembolso, e a lista mostra o pedido novo. Para repetir a verificação: `(set -a; . .server/seed-secrets.env; set +a; ZENY_LIVE_PAYMENTS=1 timeout 900 ./gradlew :demo-seed:test --tests '*LiveFakePspCardRefundCheck*' --rerun)`, com `ZENY_SEED_ADMIN_PASSWORD` igual à senha do administrador.
- **Pedido ao provedor da pré-autorização que falhou** (verificação ao vivo da M8 E15, `LiveAuthorizationProviderRequestsCheck`): para mostrar a aba "Pré-autorizações" da área "Pagamentos" da Gestão, arme uma falha antes de pedir a caução no terminal:

  ```powershell
  docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao falhar preautorizacao
  ```

  A próxima caução Smart POS pedida na conta recebe 400 do provedor uma vez só, e o pedido ao provedor dela aparece "Falhou" na aba, com "Reenviar" (volta a "Pendente" e sai de novo, agora aceito) e "Encerrar" (fica "Encerrado" e não sai mais; a caução fica pendente até vencer). Cada comando arma uma falha. Para repetir a verificação: `(set -a; . .server/live-secrets.env; set +a; ZENY_LIVE_AUTH_REQUESTS=1 timeout 900 ./gradlew :app:test --tests '*LiveAuthorizationProviderRequestsCheck*' --rerun)`.
- **Devolver um Pix pelo provedor** (verificação ao vivo da M8 E04, `LiveProviderRefundCheck`): no app, num pagamento Pix que entrou pelo provedor, "Devolver pelo provedor" pede a devolução; o pedido fica "Aguardando o provedor" até você decidir: `fake-psp-acao aprovar devolucao <id>` (a conta recebe o reembolso) ou `fake-psp-acao recusar devolucao <id>` (o pedido fica "Recusada pelo provedor" e o valor volta ao reembolsável).
- **Devolver uma venda de cartão pelo provedor** (verificação ao vivo da M8 E14, `LiveCardRefundCheck`): no app, a venda Smart POS ou TEF só tem "Devolver pelo provedor", com o valor total. No Smart POS, o estorno aparece em "Estornos pendentes" e você decide com `fake-psp-acao aprovar estorno <id>` ou `fake-psp-acao recusar estorno <id>`. No TEF, o diálogo mostra o prazo e o simulador do terminal da estação ("Aprovar" ou "Recusar"); o mock não participa. Para repetir a verificação: `(set -a; . .server/live-secrets.env; set +a; ZENY_LIVE_CARD_REFUND=1 timeout 900 ./gradlew :app:test --tests '*LiveCardRefundCheck*' --rerun)`.
- **Cartão de garantia na reserva** (verificação ao vivo da M8 E05, `LiveCardTokenCheck`): o seed registra, pela API, um token de cartão fictício (`VISA` final 4242, validade 12/2030, titular "Titular Demonstracao") na primeira reserva futura confirmada (`DEMO-FUT-F1`), depois de ligar o `FAKE_PSP`. No app, o detalhe da reserva mostra "Garantia com cartão"; quem tem `reservations.reservations.manage` remove o token ativo, depois de confirmar. Para repetir a verificação: `(set -a; . .server/seed-secrets.env; . .server/live-secrets.env; set +a; ZENY_LIVE_CARD_TOKEN=1 timeout 900 ./gradlew :demo-seed:test --tests '*LiveCardTokenCheck*' --rerun)`; ela registra um token extra, o remove e confere que o semeado segue ativo.
- **Simulação do expurgo dos dados sensíveis** (verificação ao vivo da M8 E07, `LivePurgeSimulationCheck`): o `zeny-front` sobe o expurgo em `SIMULATE`. O Gerente semeado (`gerente`, com `guests.purge.simulate`) lê a simulação (modo, prazo e contagens), a Recepcionista é recusada com `403` e a consulta do Gerente aparece na trilha de auditoria. Para repetir: `(set -a; . .server/seed-secrets.env; . .server/live-secrets.env; set +a; ZENY_LIVE_PURGE_SIMULATION=1 timeout 900 ./gradlew :demo-seed:test --tests '*LivePurgeSimulationCheck*' --rerun)`; cada execução grava uma entrada na trilha.
