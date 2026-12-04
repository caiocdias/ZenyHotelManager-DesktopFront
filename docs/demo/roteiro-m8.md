# Roteiro de demonstração do M8 — pagamentos e fiscal (levas das rodadas 6 e 7)

Este roteiro mostra o que as levas das rodadas 6 e 7 do M8 entregam na recepção, no app desktop, contra o servidor da demo: o Pix pedido pelo app e aprovado pelo provedor falso, o cartão na maquininha Smart POS (um aprovado e um recusado), o cartão no terminal TEF simulado (aprovado e recusado, com o pagamento "não verificado"), a devolução de um Pix pelo provedor com a aprovação do Gerente, a garantia com cartão numa reserva futura (com a remoção) e a simulação do expurgo dos dados sensíveis, que o Gerente lê na "Gestão". Da leva da rodada 7: a caução por cartão no terminal (a pré-autorização) na conta, na maquininha Smart POS e no TEF, com a captura, a recusa e a liberação; o estorno das vendas de cartão pelo provedor; a caução no check-in e no walk-in; o acerto da caução antes do check-out; e os pedidos ao provedor das pré-autorizações, que o Gerente trata na aba "Pré-autorizações" da "Gestão". Ele **não** acumula os roteiros anteriores: a demo acumulada do M1 ao M5 (a hospedagem de ponta a ponta, do mapa de UHs aos hóspedes e empresas) está em `roteiro-m5.md`, neste pacote.

Ele vai do zero até o fim da demo, num arquivo só: começa sem nenhum container do Zeny, numa pasta nova, e termina com a demo rodando. Siga os passos na ordem. Cada passo diz o que fazer e o **Resultado esperado**. Nos passos que mexem nos dados da demo (8 a 18, 20 e 21), cada passo diz também o que conta como **Reprovação**: se acontecer, anote o passo e o que apareceu na tela. Se o resultado não bater, pare e veja "Erros comuns", no passo 23.

**O provedor e o terminal são de mentira.** O servidor desta demo cobra Pix, devolução e cartão por um provedor falso (o "banco" é um mock, `fake-psp`, que roda junto do servidor), e o terminal TEF é um simulador do app. Ninguém paga nada de verdade: **quem decide** se a cobrança, a devolução ou a venda da maquininha foi aprovada ou recusada é você, por um comando no PowerShell (as ações do mock) ou pelos botões do simulador. O pacote de produção não leva o mock nem os comandos, e nunca liga o simulador do TEF. Depois de cada ação do mock, a tela muda em **até cerca de 40 segundos**: o servidor consulta o mock a cada 10 segundos e cada pedido só é reconsultado a cada 30. Não repita o comando por causa da espera.

Os passos 8 a 18, 20 e 21 mudam os dados da demo (abrem um turno de caixa, lançam um Pix, dois cartões na maquininha e dois no TEF na conta, devolvem parte de um Pix, removem o token de cartão de uma reserva, pedem, capturam e liberam cauções no terminal, estornam vendas de cartão, fazem um check-in, um walk-in e um check-out, gravam a consulta do expurgo na trilha de auditoria e reenviam e encerram pedidos ao provedor), e rodar o seed de novo não os desfaz (o passo 23 diz as duas exceções). Se você parar e voltar depois, o passo 7 pode ser repetido; os passos 8 a 21 rodam uma vez por servidor: para repeti-los, ou se você parou no meio deles, faça o "Recomeçar do zero", no passo 23, e siga do passo 3.

Os passos 8 a 18 contam com o que o seed cria: os hospedados da demo (cada um com a conta aberta e os consumos de exemplo), a chegada do `Hóspede Demonstração Três` e a saída do `Hóspede Demonstração Dez` no dia, o provedor falso ligado, os terminais `RECEPCAO_01` e `RECEPCAO_02` e, para o passo 13, a reserva futura confirmada do `Hóspede Demonstração Doze` com um token de cartão de garantia fictício. O passo 13 também conta com a demo recriada no mesmo dia, como diz o passo 0.

Como rodar os comandos:

- Todos os comandos são do **Windows PowerShell 5.1**, o que vem com o Windows.
- Cada bloco de código é um comando (ou um grupo de comandos) para copiar e colar no PowerShell, seguido de Enter.
- Onde o bloco abre uma janela ou pede um valor, o texto diz: "cole, Enter, responda a janela". Rode esse bloco sozinho e responda antes de seguir.
- Nenhuma senha e nenhum PIN são digitados numa linha do PowerShell. Eles vão só nas janelas de credencial, no prompt sem eco e na tela do app. O PowerShell grava em texto puro cada linha digitada no histórico.
- Nenhum passo pede número de cartão, validade ou código de segurança: o app não tem esses campos (ADR 0017), e o token do provedor não aparece em lugar nenhum.

## 0. Antes de começar

Você precisa de:

- Windows com o **Docker Desktop** instalado e aberto (o ícone da baleia na bandeja diz "Engine running").
- **JDK 25** instalado. Com um Java mais antigo, o app e o seed não abrem.
- Internet, na primeira vez, só para o passo 2 baixar a imagem Alpine que gera o `.env`.
- As imagens do servidor e do provedor falso, num arquivo só: `images\zeny-server-images.tar`, que vem pronto na pasta `images` do pacote (gerado no notebook, depois do `package.sh`, pelo `save-images.sh`). O passo 3 as carrega com `docker load` e sobe o servidor sem baixar nada. Sem esse arquivo, veja "Erros comuns", no passo 23.
- A pasta do pacote da demo (`demo-package`), copiada do notebook. Ela tem as pastas `app`, `fake-psp`, `images` e `server` e os arquivos `roteiro-m1.md`, `roteiro-m2.md`, `roteiro-m3.md`, `roteiro-m4.md`, `roteiro-m5.md` (a demo acumulada do M1 ao M5), `roteiro-m6.md` (a do M1 ao M6), `roteiro-m8.md` (este), `LEIA-ME.md`, `gen-env.sh`, `.env.example`, `compose.override.yaml`, `server-pin.properties` e `VERSAO.txt`. Você não precisa abrir o `LEIA-ME.md` para seguir este roteiro.

Abra o Windows PowerShell (menu Iniciar, digite `PowerShell`, clique em "Windows PowerShell") e confira as versões. Primeiro, o Docker Compose:

```powershell
docker compose version
```

**Resultado esperado:** uma linha `Docker Compose version v2.…`, com versão 2.24.4 ou mais nova (por exemplo, `v2.29.1`). Mais antiga que isso, atualize o Docker Desktop.

Depois, o Java:

```powershell
java -version
```

**Resultado esperado:** a primeira linha diz versão `25` (por exemplo, `openjdk version "25.0.1"`). Outra versão, ou `java` não reconhecido: instale o JDK 25.

**A recriação vale só para o dia em que é feita.** O servidor fecha o dia sozinho às 03:00 do dia seguinte: as chegadas confirmadas sem check-in viram "Não compareceu", com multa, as diárias são lançadas e a data operacional passa ao dia seguinte. Recrie a demo (`down -v`, `docker load`, `up -d --pull never` e o seed) no mesmo dia do roteiro ou da demo, depois das 03:00, e nunca use no dia seguinte um ambiente recriado na véspera. A garantia com cartão do passo 13 também depende disso: a reserva dela chega na data operacional mais 14 dias.

### Folha de senhas

Antes de qualquer outro passo, escolha os valores abaixo e **anote** cada um fora da pasta do pacote: num gerenciador de senhas ou no papel. Não os grave num arquivo dentro da pasta. Você vai precisar deles nos passos 5, 7, 12, 16 e 19, e de novo se rodar o seed outra vez.

| Item | Para quê | Regra |
|---|---|---|
| 1 | senha nova do administrador | de 12 a 128 caracteres |
| 2 | senha do Gerente (login `gerente`) | de 12 a 128 caracteres |
| 3 | senha da Recepção (login `recepcao`) | de 12 a 128 caracteres |
| 4 | senha da Governança (login `governanta`) | de 12 a 128 caracteres |
| 5 | PIN do Gerente | de 4 a 8 dígitos |

A senha **inicial** do administrador não entra na folha: ela vem do arquivo `.env` (passo 4) e só é usada uma vez, no passo 5, que a troca pela do item 1.

**Resultado esperado:** os 5 itens anotados fora da pasta.

## 1. Pasta nova e nada do projeto no Docker

A demo usa uma pasta só: `C:\zeny-demo`. Todos os comandos deste roteiro usam esse nome.

**Se `C:\zeny-demo` já existe** de uma tentativa anterior, renomeie a antiga, sem apagar nada: ela guarda o `.env` daquela tentativa. Feche o app, as janelas do Explorador de Arquivos e os PowerShell abertos dentro dela. Depois, num PowerShell, rode o bloco abaixo; a primeira linha sai da pasta, porque não dá para renomear a pasta em que o PowerShell está.

```powershell
Set-Location C:\
Rename-Item C:\zeny-demo zeny-demo-antiga
```

**Resultado esperado:** o prompt volta a `PS C:\>` sem mensagem em vermelho, e a pasta antiga passa a se chamar `C:\zeny-demo-antiga`. Uma mensagem em vermelho dizendo que a pasta está em uso quer dizer que algo ainda está aberto nela: feche e rode de novo. Se `C:\zeny-demo-antiga` também já existe, renomeie-a antes no Explorador de Arquivos, com qualquer outro nome. Se `C:\zeny-demo` não existe, pule este bloco.

Crie a pasta nova e vazia `C:\zeny-demo` e copie para dentro dela **todo o conteúdo** da pasta do pacote (a que veio do notebook, não a `zeny-demo-antiga`): as pastas `app`, `fake-psp`, `images` e `server` e os arquivos.

No PowerShell, entre na pasta:

```powershell
Set-Location C:\zeny-demo
```

**Resultado esperado:** o prompt passa a mostrar `PS C:\zeny-demo>`. Todos os comandos dos passos 1 a 6 rodam a partir desta pasta.

Confira o conteúdo:

```powershell
Get-ChildItem -Name
```

**Resultado esperado:** a lista tem `app`, `fake-psp`, `images`, `server`, `.env.example`, `compose.override.yaml`, `gen-env.sh`, `LEIA-ME.md`, `roteiro-m1.md`, `roteiro-m2.md`, `roteiro-m3.md`, `roteiro-m4.md`, `roteiro-m5.md`, `roteiro-m6.md`, `roteiro-m8.md`, `server-pin.properties` e `VERSAO.txt`. Não pode ter `.env` (sem `.example`): se tiver, a pasta não é nova. Nesse caso, volte ao começo deste passo: o bloco que renomeia a pasta para `zeny-demo-antiga` sai dela antes, e depois você cria a `C:\zeny-demo` de novo.

Agora confira que o Docker não tem nada do projeto `zeny-front`. Primeiro, os projetos:

```powershell
docker compose ls -a
```

**Resultado esperado:** só o cabeçalho `NAME   STATUS   CONFIG FILES`, ou linhas de outros projetos, mas **nenhuma** linha `zeny-front`.

Depois, os volumes (onde ficam o banco e os arquivos da demo):

```powershell
docker volume ls --filter label=com.docker.compose.project=zeny-front
```

**Resultado esperado:** só o cabeçalho `DRIVER    VOLUME NAME`, sem nenhum volume.

**Se sobrou algo de uma tentativa anterior** (uma linha `zeny-front` em `docker compose ls -a`, ou só volumes `zeny-front_…`), limpe pelo nome do projeto. Este comando funciona sem o `.env` e sem os arquivos do compose, e **apaga os dados da demo anterior** (banco e arquivos):

```powershell
docker compose -p zeny-front down -v
```

**Resultado esperado:** linhas `Container zeny-front-…  Removed`, `Volume zeny-front_…  Removed` e `Network zeny-front_default  Removed` (só as do que existia). Rode de novo as duas conferências acima: as duas têm de vir vazias. Se nada sobrou, pule este comando.

## 2. Gerar o `.env`

O `.env` guarda os segredos do servidor: chaves de cifragem, a senha inicial do administrador e as senhas internas. O comando abaixo o gera dentro de um container Alpine, sem precisar de bash no Windows. Ele usa o endereço `http://localhost:8088`, para a demo nesta máquina.

```powershell
docker run --rm -v "${PWD}:/w" -w /w alpine:3.22@sha256:49340b346798875b5592e5d420241f2f9cfba5f47e62ebb1446a1b34734e898f sh -c "apk add --no-cache bash openssl >/dev/null && bash gen-env.sh --public-endpoint http://localhost:8088 .env"
```

**Resultado esperado:** na primeira vez, o Docker baixa a imagem do Alpine (linhas `Pulling from library/alpine` e `Downloaded newer image`). Depois aparecem duas linhas longas de pontos e `+`: é o progresso da geração da chave, não é erro. No fim, aparece `Gerado .env (segredos: ZENY_ENCRYPTION_KEYS, ZENY_JWT_KEYS, ZENY_ADMIN_PASSWORD, ZENY_STORAGE_ROOT_PASSWORD, ZENY_STORAGE_SECRET_KEY, ZENY_DB_ADMIN_PASSWORD, ZENY_BACKUP_CIPHER_PASS, ZENY_BACKUP_S3_SECRET_KEY, ZENY_BACKUP_TARGET_ROOT_PASSWORD, ZENY_STORAGE_MIRROR_SECRET_KEY)`: só os nomes, os valores não são impressos. Se aparecer também `gen-env: aviso: não foi possível aplicar chmod 600`, não é erro no Windows.

Guarde uma cópia do `.env` fora da pasta (num pendrive ou no gerenciador de senhas). A chave de cifragem e as senhas internas valem enquanto os volumes existirem; perder o `.env` inutiliza os dados da demo.

Para acessar o servidor de outra máquina da rede (não é preciso nesta demo): abra o `.env` no Bloco de Notas, troque só a linha `ZENY_STORAGE_PUBLIC_ENDPOINT` para o IP desta máquina (`http://<IP do Windows>:8088`), salve, rode de novo o `up -d` do passo 3 e libere a porta 8088 no firewall do Windows. **Nunca** gere o `.env` de novo com `--force` com os volumes existentes: as chaves novas não abrem os dados antigos. O `--force` só vale depois do `down -v` (o "Recomeçar do zero", no passo 23, diz como).

## 3. Carregar as imagens e subir o servidor

Antes, apague do PowerShell a variável de perfis do Compose: uma variável de ambiente do processo vale mais que o `.env` e, se vier herdada, ligaria serviços de operação (backup, monitoramento) que esta demo não usa.

```powershell
$env:COMPOSE_PROFILES = $null
```

**Resultado esperado:** nenhuma saída; o prompt volta.

Carregue as imagens do servidor e do provedor falso (o servidor, o banco, o armazenamento, o proxy, o mock e a ação do operador):

```powershell
docker load -i images\zeny-server-images.tar
```

**Resultado esperado:** várias linhas `Loaded image: …` (as do `zeny-hotel-manager`, do `zeny-postgres`, do `minio`, do `caddy`, do `wiremock` e do `python`), sem erro. Leva alguns minutos, conforme o disco.

Suba o servidor sem baixar nada (o `--pull never` impede qualquer tentativa de baixar imagem: o `up` usa só as que você carregou):

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env up -d --pull never
```

**Resultado esperado:** linhas `Network zeny-front_default  Created`, `Volume zeny-front_…  Created` e `Container zeny-front-…` com `Started` ou `Healthy`, sem `Error`; entre elas, o `fake-psp`, o mock do provedor, também `Started`. Aparece também `Container zeny-front-storage-init-1  Exited`, que não é erro: esse container cria o espaço dos arquivos da demo e termina. O mesmo vale para `Container zeny-front-migrate-1  Exited`: ele aplica as migrações do banco e termina. O prompt volta.

Espere o servidor ficar pronto. Rode o comando abaixo e repita a cada 15 segundos até aparecer `{"status":"UP"}`. É `curl.exe`, com `.exe`: no Windows PowerShell 5.1, `curl` sozinho é outro comando.

```powershell
curl.exe -fsS http://localhost:8088/actuator/health/readiness
```

**Resultado esperado:** enquanto o servidor sobe, aparece uma mensagem de falha do `curl`, como `curl: (56) Recv failure: Connection reset by peer`, `curl: (7) Failed to connect …` ou `curl: (22) The requested URL returned error: 502` (ou `503`); isso é normal. Em 1 a 3 minutos (o tempo varia), aparece `{"status":"UP"}`.

## 4. Login e senha inicial do administrador

Mostre só as duas linhas do administrador do `.env`:

```powershell
Select-String -Path .env -Pattern "^ZENY_ADMIN_(LOGIN|PASSWORD)="
```

**Resultado esperado:** duas linhas (os números depois de `.env:` podem variar):

```text
.env:50:ZENY_ADMIN_LOGIN=admin
.env:51:ZENY_ADMIN_PASSWORD=<senha inicial, 24 caracteres>
```

O login do administrador é o que vem depois do sinal de igual na linha `ZENY_ADMIN_LOGIN` (normalmente `admin`). A senha inicial é tudo o que vem depois do sinal de igual na linha `ZENY_ADMIN_PASSWORD`. Ela vai na primeira janela do passo 5; deixe esta tela à vista até lá. Para copiá-la, selecione com o mouse só o valor e clique com o botão direito (isso copia).

## 5. Popular a demo

O `demo-seed.jar` cria o hotel, as UHs, os usuários `gerente`, `recepcao` e `governanta`, as reservas, os check-ins, os recados e os consumos de exemplo nas contas dos hospedados da demo. Ele lê as senhas de variáveis de ambiente deste PowerShell, que você define pelas janelas abaixo, uma por vez.

Em cada janela, o nome do usuário já vem preenchido e é só um rótulo: só a senha importa. Se você cancelar uma janela, aparece um erro em vermelho; rode de novo só aquela linha.

**5.1. Senha atual do administrador.** Rode a linha abaixo sozinha (cole, Enter, responda a janela). Na janela "Senha atual do administrador", cole a senha inicial do passo 4.

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_ADMIN_PASSWORD", (Get-Credential -UserName administrador -Message "Senha atual do administrador").GetNetworkCredential().Password, "Process")
```

**Resultado esperado:** abre a janela de credencial do Windows PowerShell com o usuário `administrador`. Depois de colar a senha e clicar em OK, a janela fecha e o prompt volta sem mensagem em vermelho.

**5.2. Senha nova do administrador.** Rode a linha abaixo sozinha (cole, Enter, responda a janela). Na janela "Senha nova do administrador", digite o item 1 da folha.

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_ADMIN_NEW_PASSWORD", (Get-Credential -UserName administrador -Message "Senha nova do administrador").GetNetworkCredential().Password, "Process")
```

**Resultado esperado:** a janela fecha e o prompt volta sem mensagem em vermelho.

**5.3. Senha do Gerente.** Rode a linha abaixo sozinha (cole, Enter, responda a janela). Na janela "Senha do Gerente", digite o item 2 da folha.

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_MANAGER_PASSWORD", (Get-Credential -UserName gerente -Message "Senha do Gerente").GetNetworkCredential().Password, "Process")
```

**Resultado esperado:** a janela fecha e o prompt volta sem mensagem em vermelho.

**5.4. Senha da Recepção.** Rode a linha abaixo sozinha (cole, Enter, responda a janela). Na janela "Senha da Recepção", digite o item 3 da folha.

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_RECEPTIONIST_PASSWORD", (Get-Credential -UserName recepcao -Message "Senha da Recepção").GetNetworkCredential().Password, "Process")
```

**Resultado esperado:** a janela fecha e o prompt volta sem mensagem em vermelho.

**5.5. Senha da Governança.** Rode a linha abaixo sozinha (cole, Enter, responda a janela). Na janela "Senha da Governança", digite o item 4 da folha.

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_HOUSEKEEPER_PASSWORD", (Get-Credential -UserName governanta -Message "Senha da Governança").GetNetworkCredential().Password, "Process")
```

**Resultado esperado:** a janela fecha e o prompt volta sem mensagem em vermelho.

**5.6. PIN do Gerente.** Rode a linha abaixo sozinha (cole, Enter, responda a janela). Aqui não abre janela: o PowerShell mostra `PIN do Gerente:` e espera. Digite o item 5 da folha e tecle Enter.

```powershell
$pin = Read-Host -AsSecureString "PIN do Gerente"
```

**Resultado esperado:** enquanto você digita, aparecem asteriscos, não os dígitos. Depois do Enter, o prompt volta.

**5.7. Guardar o PIN para o seed.** Este bloco não pede nada; pode colar as duas linhas juntas.

```powershell
[Environment]::SetEnvironmentVariable("ZENY_SEED_MANAGER_PIN", [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($pin)), "Process")
Remove-Variable pin
```

**Resultado esperado:** o prompt volta sem mostrar nada.

**5.8. Rodar o seed.** O `admin` do fim da linha é o login do passo 4; se lá aparecer outro, troque.

```powershell
java -jar app\demo-seed.jar --server http://localhost:8088 --admin-login admin
```

**Resultado esperado:**

- A saída traz só contagens, uma linha por tipo de item (`hotel`, `UHs`, `usuários`, `hóspedes`, `reservas`, `check-ins`, `consumos` e as demais), e termina em `Concluído em N s.` (alguns segundos a algumas dezenas de segundos; o provedor falso e o token deixam o seed um pouco mais lento). Num servidor recém-criado, entre as linhas há as duas da leva do M8:

  ```text
  FAKE_PSP ligado (homologação)
  token de cartão de garantia: criado
  ```

  A primeira diz que o provedor falso está ligado no servidor (a credencial e o segredo fictícios nunca são impressos); a segunda, que a reserva futura do `Hóspede Demonstração Doze` ganhou o token de cartão fictício do passo 13.
- Avisos que começam com `SLF4J` antes dessas linhas não são erro.
- Se a linha for `provedor falso indisponível no servidor: pulado` (e o token, `pulado`), o servidor não tem o provedor falso: os passos 9 a 18 e 21 não funcionam. Veja "Erros comuns", no passo 23.
- Rodar o seed de novo é seguro: nada é criado de novo e as linhas passam a dizer `0 criados, N já existiam` (`token de cartão de garantia: já existia`). Depois da demo, o passo 23 diz o que muda.
- Se a saída for uma linha só, com uma mensagem de falha, veja "Erros comuns" no passo 23 antes de repetir.

**5.9. Conferir o código de saída.** Logo depois do seed:

```powershell
$LASTEXITCODE
```

**Resultado esperado:** `0`.

**5.10. Apagar as senhas do ambiente.** Rode:

```powershell
Remove-Item Env:ZENY_SEED_*
```

**Resultado esperado:** o prompt volta sem mostrar nada. As senhas saem deste PowerShell. Daqui em diante, a senha do administrador é o item 1 da folha; a inicial do `.env` não vale mais.

## 6. Abrir o app com o simulador

No mesmo PowerShell, na pasta `C:\zeny-demo`, abra o app no modo da demo e com o simulador do terminal TEF:

```powershell
java "-Dzeny.devShell=true" "-Dzeny.tef.simulator=true" -jar app\zeny-desktop.jar
```

As aspas em `"-Dzeny.devShell=true"` e em `"-Dzeny.tef.simulator=true"` são obrigatórias: sem elas, o PowerShell parte o argumento no ponto e o Java responde que não encontra a classe. O primeiro modo mostra no menu todas as áreas que o perfil pode ver, com "(em breve)" nas que ainda não têm tela. O segundo liga o simulador do terminal TEF, que aprova ou recusa a venda por dois botões: só ele permite a demo do TEF (passo 11), e o pacote de produção nunca o liga.

**Resultado esperado:** abre a janela "Zeny Hotel Manager" com a tela "Entrar no Zeny Hotel Manager" (campos Servidor, Login e Senha, botões "Testar" e "Entrar"). Este PowerShell fica ocupado enquanto a janela estiver aberta; deixe-o assim e use um **segundo PowerShell**, na mesma pasta `C:\zeny-demo` (`Set-Location C:\zeny-demo`), para as ações do mock, nos passos 9, 10 e 12.

No campo **Servidor**, digite:

```text
http://localhost:8088
```

Clique em **Testar**.

**Resultado esperado:** aparece "Servidor encontrado" abaixo do campo, com a versão do servidor, sem travar a tela. O endereço fica salvo depois do primeiro login aceito; nas próximas aberturas ele já vem preenchido.

## 7. Entrar como Recepcionista

Em **Login**, digite `recepcao`; em **Senha**, a senha da Recepção (item 3 da folha). Clique em **Entrar**.

**Resultado esperado:**

- No topo: `Pousada Zeny Demonstração`, "Data operacional:" com a data de hoje (a data operacional do servidor), o usuário `Recepção da Demo` e o botão "Sair".
- No topo também, o botão "Terminal TEF desta estação", que só existe porque o app abriu com o simulador do passo 6.
- O indicador do caixa: "Sem turno aberto" (ou o turno da Recepcionista, se ela já tiver um aberto).
- No menu lateral, exatamente estas áreas, nesta ordem: "Recepção", "Reservas", "Contas e caixa", "Hóspedes" e "Governança". Não aparece "Gestão".
- No centro: "Selecione uma área no menu."

Continue como Recepcionista até o passo 18.

## 8. Abrir o turno de caixa

**Perfil: Recepcionista.** Receber um pagamento, pedir um Pix ou uma venda no cartão e devolver pedem um turno de caixa aberto. Este passo abre o turno; ele fica aberto até o fim da demo.

No menu, clique em **Contas e caixa**.

**Resultado esperado:** as abas "Caixa", "Contas" e "Cauções a vencer", com "Caixa" aberta. Nela, "Turno de caixa" e, como a Recepcionista ainda não tem turno, a seção "Abrir turno": o "Ponto de caixa", com o ponto `Recepção` que o seed criou, o campo "Fundo de troco" e o botão "Abrir turno".

Clique no ponto `Recepção`. Em **Fundo de troco**, digite `100,00` e clique em **Abrir turno**.

**Resultado esperado:** a aba mostra o turno aberto, com os botões "Sangria", "Suprimento" e "Fechar turno". No topo, o indicador do caixa passa de "Sem turno aberto" para o número do turno aberto e o ponto `Recepção`.

**Reprovação:** o turno não abre; o indicador do topo continua "Sem turno aberto"; uma mensagem com código técnico.

## 9. Pix pelo provedor (E01)

**Perfil: Recepcionista.** O app pede um Pix ao provedor falso; o pagamento só entra na conta quando você o aprova pelo mock.

**9.1. Abrir a conta.** No menu, clique em **Recepção** e na aba **Hospedados**. Clique na linha do `Hóspede Demonstração Sete` (UH 205) e, no detalhe, em **Conta**.

**Resultado esperado:** abre o diálogo "Conta da reserva" com o código da reserva (`R-…`), com os consumos do seed e o "Saldo". Na seção "Pagamentos" estão os botões "Receber", "Pedir Pix" e "Cartão no terminal" (o botão "Cartão TEF" só aparece no passo 11) e a frase "Nenhum pagamento nesta conta.". Anote o "Saldo": os passos 9 a 12 o comparam. Num servidor recém-criado, ele é R$ 130,35, a soma dos dois consumos do seed e das duas taxas de serviço (a conta pode ter também as diárias que o servidor já lançou). Deixe o diálogo aberto.

**9.2. Pedir o Pix.** Clique em **Pedir Pix**. Em **Valor**, digite `20,00`; deixe "Depósito (sinal)" desmarcado e a "Validade (minutos)" como está. Clique em **Pedir Pix**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra a situação "Aguardando pagamento" e a validade. O campo "Copia e cola", com o botão "Copiar", aparece em instantes, junto com o QR Code (por até cerca de 10 segundos a tela diz "O provedor ainda não devolveu o copia e cola. A tela confere de novo em instantes."). Você **não** copia nem cola nada: quem paga é o mock. O "Saldo" da conta ainda não mudou. Deixe o diálogo aberto.

**9.3. Aprovar pelo mock.** No segundo PowerShell, na pasta `C:\zeny-demo`, liste o que espera decisão:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao listar
```

**Resultado esperado:** sete listas (`Cobranças Pix pendentes`, `Devoluções pendentes`, `Orders do terminal pendentes`, `Pré-autorizações pendentes`, `Capturas pendentes`, `Estornos pendentes` e `Liberações pendentes`); a primeira traz o pedido de R$ 20,00. Se ela vier vazia logo depois do passo 9.2, espere cerca de 10 segundos (o pedido leva esse tempo para chegar ao mock) e rode de novo. Aprove o Pix:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar pix
```

**Resultado esperado:** uma linha dizendo que o Pix foi aprovado e o valor, R$ 20,00. **Quanto esperar:** a tela muda em até cerca de 40 segundos depois do comando; não repita o comando por causa da espera.

Depois da espera, o diálogo do Pix mostra "Pagamento confirmado pelo provedor; registrando na conta…" e, em seguida, a situação "Registrado na conta". Clique em **Fechar**.

**Resultado esperado:** na conta, a seção "Pagamentos" ganha o Pix de R$ 20,00 e o "Saldo" cai R$ 20,00. Em "Pedidos de recebimento", o pedido aparece com a "Forma:" `Pix` e a "Situação:" "Registrado na conta". Deixe a conta aberta.

**Reprovação:** o Pix entra na conta antes de você aprová-lo no mock; passados 2 minutos da aprovação, nada mudou na tela (veja `Erros comuns`, no passo 23); um clique duplo em **Pedir Pix** cria dois pedidos; o "Saldo" não cai; o copia e cola, o token do provedor ou uma credencial aparecem na tela fora do campo "Copia e cola"; uma mensagem com código técnico.

## 10. Cartão na maquininha Smart POS (E02)

**Perfil: Recepcionista.** Dois pedidos de cartão no terminal Smart POS: um que o mock aprova e outro que ele recusa. A venda da maquininha é confirmada pelo provedor, nunca pelo app.

**10.1. Pedir e aprovar.** Na conta aberta do passo 9, clique em **Cartão no terminal**.

**Resultado esperado:** abre o diálogo "Cartão no terminal", com o "Valor", a escolha "Crédito" ou "Débito", o "Terminal" (com `RECEPCAO_01` e `RECEPCAO_02`, o apelido que o servidor devolveu) e "Depósito (sinal)". O único campo de texto é o valor: não há campo de número de cartão, de validade nem de código de segurança.

Em **Valor**, digite `30,00`; escolha **Crédito** e o terminal `RECEPCAO_01`. Clique em **Pedir**.

**Resultado esperado:** o diálogo diz que espera a venda no terminal (a frase termina em "Passe o cartão no terminal."). Aprove a venda no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar terminal
```

**Resultado esperado:** uma linha dizendo que a order do terminal foi aprovada e o valor, R$ 30,00. **Quanto esperar:** a tela muda em até cerca de 40 segundos depois do comando.

Depois da espera, o diálogo diz "Pagamento registrado na conta.". Clique em **Fechar**. Na conta, a seção "Pagamentos" ganha o cartão de R$ 30,00 com a linha `Smart POS · RECEPCAO_01 · confirmado pelo provedor` (o app mostra só o modo, o terminal e a verificação, nunca dados do cartão) e o "Saldo" cai R$ 30,00.

**10.2. Pedir e recusar.** Clique em **Cartão no terminal** de novo. Em **Valor**, digite `15,00`; escolha **Débito** e o terminal `RECEPCAO_02`. Clique em **Pedir**. Quando o diálogo esperar a venda, recuse no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar terminal
```

**Resultado esperado:** uma linha dizendo que a order do terminal foi recusada e o valor, R$ 15,00. **Quanto esperar:** a tela muda em até cerca de 40 segundos depois do comando. Depois da espera, o diálogo diz "A venda foi recusada no terminal. O saldo não mudou; peça de novo se o hóspede quiser." e oferece "Pedir de novo". O "Saldo" é o mesmo de antes da recusa. Clique em **Fechar**.

**Reprovação:** o cartão entra na conta antes da decisão do mock; o aprovado não aparece na conta depois da espera; o recusado mexe no "Saldo" ou aparece em "Pagamentos"; o diálogo pede número de cartão, validade ou código de segurança; o terminal da linha do pagamento é outro; uma mensagem com código técnico.

## 11. Cartão no terminal TEF simulado (E03)

**Perfil: Recepcionista.** No TEF, o simulador do app faz o papel do terminal: você escolhe "Aprovar" ou "Recusar", sem ação do mock e sem esperar os 40 segundos. O app registra a venda no servidor; a venda TEF fica "não verificado" até a conciliação.

**11.1. O terminal da estação.** Feche a conta (**Fechar**, no alto do diálogo). No topo, clique em **Terminal TEF desta estação**.

**Resultado esperado:** abre o diálogo "Terminal TEF desta estação", com o campo "Identificador do terminal", o texto "Nenhum terminal configurado." e os botões "Fechar", "Remover" e "Salvar".

Em **Identificador do terminal**, digite `RECEPCAO_01` e clique em **Salvar**. Clique em **Fechar**.

**Resultado esperado:** o diálogo mostra "Terminal atual:" com `RECEPCAO_01`. Um identificador fora da regra (de 1 a 32 letras, dígitos, `_` ou `-`) é recusado com uma mensagem em português.

**11.2. Venda aprovada.** Reabra a conta do `Hóspede Demonstração Sete` (como no 9.1). Na seção "Pagamentos", agora existe o botão "Cartão TEF". Clique nele.

**Resultado esperado:** abre o diálogo "Cartão TEF", com o "Valor", "Crédito" ou "Débito" e "Depósito (sinal)"; o único campo de texto é o valor.

Em **Valor**, digite `25,00`; escolha **Crédito**. Clique em **Pedir**.

**Resultado esperado:** o diálogo mostra "Aguardando o terminal…" e, em seguida, o simulador: "Simulador do terminal TEF", com o valor de R$ 25,00 e os botões "Aprovar" e "Recusar". Clique em **Aprovar**.

**Resultado esperado:** o diálogo mostra "Registrando a venda na conta…" e, logo depois, "Venda aprovada e registrada. Confirmada no terminal.". Clique em **Fechar**. Na conta, a seção "Pagamentos" ganha o cartão de R$ 25,00, com a linha do cartão no modo `TEF` e "não verificado" (e não "confirmado pelo provedor", que é só da maquininha), e o "Saldo" cai R$ 25,00.

**11.3. Venda recusada.** Clique em **Cartão TEF** de novo. Em **Valor**, digite `12,00`; escolha **Débito** e clique em **Pedir**. No simulador, clique em **Recusar**.

**Resultado esperado:** o diálogo diz "A venda foi recusada no terminal. O saldo não mudou.". Clique em **Fechar**: não há pagamento novo e o "Saldo" é o mesmo de antes. Deixe a conta aberta.

**Reprovação:** o TEF aparece sem o passo 11.1 ou sem o simulador do passo 6; a venda aprovada fica "confirmado pelo provedor"; a recusada mexe no "Saldo"; um clique duplo em **Aprovar** registra duas vendas; o diálogo pede número de cartão, validade ou código de segurança; uma mensagem com código técnico.

## 12. Devolver um Pix pelo provedor (E04)

**Perfil: Recepcionista, com a aprovação do Gerente.** A devolução parcial do Pix do passo 9: o app pede ao provedor, o Gerente aprova no diálogo e você decide pelo mock. A Recepcionista não devolve sozinha.

**12.1. Pedir a devolução.** Na conta aberta, na seção "Pagamentos", na linha do Pix de R$ 20,00, clique em **Devolver pelo provedor**. O botão só existe nos pagamentos que entraram pelo provedor: o Pix e as vendas de cartão integradas (o passo 16 estorna as vendas); nos pagamentos manuais, não.

**Resultado esperado:** abre o diálogo "Devolver pelo provedor", com o pagamento, "Reembolsável:" com R$ 20,00, o "Valor" já com o reembolsável e o "Motivo".

Em **Valor**, troque o sugerido por `5,00`; em **Motivo**, digite `Roteiro: devolução de teste`. Clique em **Pedir devolução**.

**Resultado esperado:** abre o diálogo "Aprovação de superior", com os campos "Login de quem aprova", "PIN" e "Motivo". Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Devolução combinada`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo da aprovação fecha e o da devolução diz "Aguardando o provedor confirmar a devolução. A situação é relida a cada 5 segundos.". O "Saldo" ainda não mudou. Em "Pedidos de devolução", na conta, o pedido aparece como "Aguardando o provedor".

**12.2. Aprovar pelo mock.** No segundo PowerShell, aprove a devolução:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar devolucao
```

**Resultado esperado:** uma linha dizendo que a devolução foi aprovada e o valor, R$ 5,00. **Quanto esperar:** a tela muda em até cerca de 40 segundos depois do comando. Depois da espera, o diálogo diz "Devolução registrada na conta.". Clique em **Fechar**. Em "Pedidos de devolução", o pedido passa a "Devolvida"; o Pix ganha "Reembolsado", com o valor devolvido, e o "Saldo" sobe R$ 5,00.

**12.3. Devolução recusada.** Clique em **Devolver pelo provedor** de novo (um pedido por abertura do diálogo). Em **Valor**, digite `3,00`; em **Motivo**, `Roteiro: devolução recusada`. Clique em **Pedir devolução**, aprove com o `gerente`, o PIN do item 5 da folha e o motivo `Devolução combinada`, e recuse no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar devolucao
```

**Resultado esperado:** uma linha dizendo que a devolução foi recusada e o valor, R$ 3,00. **Quanto esperar:** a tela muda em até cerca de 40 segundos depois do comando. Depois da espera, o pedido aparece como "Recusada pelo provedor", o "Saldo" é o mesmo de antes do pedido e o reembolsável do Pix volta ao que era (R$ 15,00). Clique em **Fechar**, e feche a conta.

**Reprovação:** a devolução é pedida sem a aprovação do Gerente; o "Saldo" sobe antes da decisão do mock; a recusada mexe no "Saldo"; o PIN ou o motivo aparecem na tela depois de enviados, fora do diálogo aberto; uma mensagem com código técnico.

## 13. Garantia com cartão na reserva (E05)

**Perfil: Recepcionista.** O seed registrou, pela API, um token de cartão fictício na reserva futura confirmada do `Hóspede Demonstração Doze`. O app mostra só a bandeira, os quatro últimos dígitos, a validade e a situação, nunca o token. A Recepcionista tem a permissão de gerir reservas, então pode removê-lo.

No menu, clique em **Reservas**. Na aba **Busca**, em **Nome do titular ou hóspede**, digite `Hóspede Demonstração Doze`. Deixe o período do "De" e do "Até" como está e clique em **Buscar**.

**Resultado esperado:** a tabela mostra reservas do `Hóspede Demonstração Doze`, entre elas a "Confirmada" de tipo Standard, com a chegada na data operacional mais 14 dias e a saída 3 dias depois (no exemplo da data operacional 02/12/2026, de 16/12 a 19/12). Clique nessa linha.

**Resultado esperado:** abre o detalhe da reserva, com a seção "Garantia com cartão". Nela, uma linha só: `VISA •••• 4242 · 12/2030 · Ativo`, com o nome fictício do titular logo abaixo, e o botão "Remover". Nenhum número de cartão completo, nenhum token e nenhum código de segurança aparecem.

Clique em **Remover**.

**Resultado esperado:** abre o diálogo "Remover cartão", com a pergunta e o aviso "O token é apagado na hora e não pode ser recuperado.", e os botões "Cancelar" e "Confirmar remoção". Clique em **Confirmar remoção**.

**Resultado esperado:** a linha passa a `VISA •••• 4242 · 12/2030 · Removido`, sem o nome do titular e sem o botão "Remover". Se o token tem data de expurgo, a linha mostra também `Expurgo em` seguido da data; isso é esperado. Clique em **Fechar**, no detalhe.

**Reprovação:** a seção "Garantia com cartão" não aparece nessa reserva (veja `Erros comuns`, no passo 23); a remoção acontece sem a confirmação; depois de removido, o nome do titular continua na tela; um número de cartão completo, um token ou um código de segurança aparece; uma mensagem com código técnico.

## 14. Caução no terminal Smart POS na conta (E10)

**Perfil: Recepcionista.** A caução integrada é uma pré-autorização no cartão: o valor fica retido no cartão do hóspede, sem entrar na conta, até a recepção capturar (cobrar) ou liberar. Na maquininha Smart POS, quem confirma cada operação é o provedor, e quem decide é você, pelo mock. A seção "Cauções integradas" fica ao lado das cauções manuais, que não mudam.

**14.1. Pedir e aprovar.** No menu, clique em **Recepção** e na aba **Hospedados**. Abra a conta do `Hóspede Demonstração Sete` (UH 205), como no 9.1.

**Resultado esperado:** além das seções dos passos 9 a 12, a conta mostra a seção "Cauções integradas", com "Nenhuma caução integrada nesta conta." e o botão "Caução no terminal" (e "Caução TEF", porque a estação tem o terminal do passo 11.1). Anote o "Saldo".

Clique em **Caução no terminal**. Em **Valor**, digite `100,00`; escolha o terminal `RECEPCAO_01`. Clique em **Pedir**.

**Resultado esperado:** o diálogo mostra "Aguardando o terminal". O único campo de texto é o valor: não há campo de número de cartão, de validade nem de código de segurança. Aprove a pré-autorização no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar preautorizacao
```

**Resultado esperado:** uma linha dizendo que a pré-autorização foi aprovada e o valor, R$ 100,00. **Quanto esperar:** a tela muda em até cerca de 40 segundos depois do comando. Depois da espera, o diálogo mostra "Autorizada". Clique em **Fechar**. Na seção "Cauções integradas", a linha da caução mostra a situação "Autorizada", o valor de R$ 100,00, a validade, o cartão (só a bandeira e o final), o terminal `RECEPCAO_01` e "Valor retido no cartão até a validade; capture ou libere.", com os botões "Capturar" e "Liberar". O "Saldo" **não muda**: a caução não é pagamento.

**14.2. Capturar parte.** Na linha da caução de R$ 100,00, clique em **Capturar**.

**Resultado esperado:** abre o diálogo "Capturar a caução", com o "Valor a capturar" já preenchido com o valor da caução. Troque-o por `40,00` e clique em **Capturar**, no pé do diálogo. O diálogo diz que espera a captura. Aprove no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar captura
```

**Resultado esperado:** uma linha dizendo que a captura foi aprovada, com o capturado (R$ 40,00) e o liberado (R$ 60,00). **Quanto esperar:** até cerca de 40 segundos. Depois da espera, o diálogo diz "Pagamento registrado na conta.". Clique em **Fechar**. A caução passa à situação "Capturada", com "Capturado:" com R$ 40,00, "Liberado:" com R$ 60,00 e "O valor capturado entrou na conta; a sobra foi liberada.". Em "Pagamentos", entra o cartão de R$ 40,00, e o "Saldo" cai R$ 40,00.

**14.3. Uma caução recusada.** Clique em **Caução no terminal** de novo. Em **Valor**, digite `50,00`; escolha `RECEPCAO_01` e clique em **Pedir**. Recuse no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar preautorizacao
```

**Resultado esperado:** uma linha dizendo que a pré-autorização foi recusada e o valor, R$ 50,00. Até cerca de 40 segundos depois, o diálogo mostra "Recusada". Clique em **Fechar**: a linha nova mostra a situação "Recusada" e "O cartão recusou a caução; peça outra se quiser.", sem "Capturar" nem "Liberar". O "Saldo" não mudou, e "Caução no terminal" continua disponível.

**14.4. Liberar uma caução.** Clique em **Caução no terminal**. Em **Valor**, digite `60,00`; escolha `RECEPCAO_02` e clique em **Pedir**. Aprove com o mesmo comando do 14.1 (`aprovar preautorizacao`) e espere "Autorizada" (até cerca de 40 segundos). Clique em **Fechar**. Na linha da caução de R$ 60,00, clique em **Liberar**.

**Resultado esperado:** abre o diálogo "Liberar a caução", com a pergunta se libera a caução de R$ 60,00, o aviso "O valor deixa de ficar retido no cartão." e os botões "Voltar" e "Liberar". Clique em **Liberar**. A linha mostra "Liberação sendo enviada ao terminal." ou "Liberação enviada; aguardando a confirmação do provedor.". Aprove no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar liberacao
```

**Resultado esperado:** uma linha dizendo que a liberação foi aprovada e o valor, R$ 60,00. Até cerca de 40 segundos depois, a caução passa à situação "Liberada", com "Nada foi cobrado.". O "Saldo" não mudou e nenhum pagamento novo entrou.

**14.5. Duas cauções que não chegam ao provedor (para o passo 21).** O passo 21 mostra ao Gerente os pedidos ao provedor que falharam. Para isso, arme no mock duas falhas: cada comando faz a **próxima** caução Smart POS pedida ser recusada pelo provedor uma vez. Rode no segundo PowerShell, **duas vezes** (uma por caução):

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao falhar preautorizacao
```

**Resultado esperado:** cada execução responde que a falha foi armada. A falha armada não aparece no `listar`. Logo depois, na conta, peça duas cauções: **Caução no terminal**, **Valor** `10,00`, `RECEPCAO_01`, **Pedir**, **Fechar**; e de novo com **Valor** `11,00`. Não peça outra caução Smart POS entre o comando e esses dois pedidos.

**Resultado esperado:** as duas linhas novas mostram a situação "Aguardando o terminal" e, em alguns segundos, "O envio ao terminal falhou; peça outra caução.". O "Saldo" não mudou. Deixe-as assim: o passo 21 volta a elas.

**Reprovação:** o "Saldo" muda com a caução autorizada ou com a recusada ou a liberada; a caução fica "Autorizada" antes da ação do mock; a captura não registra o pagamento do valor capturado, ou registra o valor inteiro da caução; a liberada gera pagamento; o diálogo pede número de cartão, validade ou código de segurança; o número do cartão ou o token aparecem na tela; uma mensagem com código técnico.

## 15. Caução TEF na conta (E11)

**Perfil: Recepcionista.** A mesma caução, no terminal TEF da estação: o simulador do app faz o papel do terminal, e você decide por "Aprovar" ou "Recusar", sem ação do mock e sem esperar os 40 segundos. A captura e a liberação também passam pelo terminal.

**15.1. Pedir e aprovar.** Na conta aberta do `Hóspede Demonstração Sete`, na seção "Cauções integradas", clique em **Caução TEF**. Em **Valor**, digite `80,00` e clique em **Pedir**.

**Resultado esperado:** o diálogo "Caução TEF" mostra "Aguardando o terminal…" e, em seguida, o "Simulador do terminal TEF", com a caução de R$ 80,00 e os botões "Aprovar" e "Recusar". Clique em **Aprovar**.

**Resultado esperado:** o diálogo mostra "Registrando a caução na conta…" e, logo depois, "Caução aprovada e registrada. Confirmada no terminal.". Clique em **Fechar**. A linha nova mostra a situação "Autorizada", o modo TEF e "A captura e a liberação desta caução são feitas no terminal TEF de uma estação configurada.". O "Saldo" não mudou.

**15.2. Capturar no terminal.** Na linha da caução TEF de R$ 80,00, clique em **Capturar**. No diálogo "Capturar a caução", troque o "Valor a capturar" por `30,00` e clique em **Capturar**. No simulador, com a captura de R$ 30,00, clique em **Aprovar**.

**Resultado esperado:** "Registrando a captura na conta…" e, logo depois, "Captura aprovada e registrada. Confirmada no terminal.". Clique em **Fechar**. A caução passa a "Capturada", com "Capturado:" com R$ 30,00; em "Pagamentos", entra o cartão de R$ 30,00 no modo `TEF`, e o "Saldo" cai R$ 30,00.

**15.3. Liberar no terminal.** Clique em **Caução TEF**, digite `40,00` em **Valor**, clique em **Pedir** e **Aprovar** no simulador; clique em **Fechar**. Na linha dessa caução, clique em **Liberar**.

**Resultado esperado:** o diálogo "Liberar a caução" pergunta se libera a caução de R$ 40,00 "no terminal TEF?". Clique em **Liberar** e, no simulador, em **Aprovar**. O diálogo mostra "Registrando a liberação na conta…" e "Liberação registrada. Confirmada no terminal.". Clique em **Fechar**: a caução fica "Liberada", sem pagamento novo, e o "Saldo" não muda.

**Reprovação:** "Caução TEF" aparece sem o simulador do passo 6 ou sem o terminal do passo 11.1; o "Saldo" muda com a caução autorizada ou liberada; um clique duplo em **Aprovar** registra duas operações; a captura não registra o valor capturado; o diálogo pede número de cartão, validade ou código de segurança; uma mensagem com código técnico.

## 16. Devolver uma venda de cartão pelo provedor (E14)

**Perfil: Recepcionista, com a aprovação do Gerente.** As vendas de cartão integradas dos passos 10 e 11 são estornadas pelo provedor, sempre pelo valor inteiro. Nelas, "Devolver pelo provedor" toma o lugar do "Reembolsar" manual. Na Smart POS, o provedor confirma o estorno (você decide pelo mock); no TEF, o estorno é feito no terminal da estação, antes de um prazo.

**16.1. Estorno Smart POS recusado.** Na conta aberta, na seção "Pagamentos", na linha do cartão de R$ 30,00 da maquininha (`Smart POS · RECEPCAO_01 · confirmado pelo provedor`, do passo 10.1), clique em **Devolver pelo provedor**.

**Resultado esperado:** abre o diálogo "Devolver pelo provedor", com o pagamento e "Reembolsável:" com R$ 30,00. Em **Motivo**, digite `Roteiro: estorno recusado` e clique em **Pedir devolução**. Abre a "Aprovação de superior": em **Login de quem aprova**, `gerente`; em **PIN**, o item 5 da folha; em **Motivo**, `Estorno combinado`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo diz "Aguardando o provedor confirmar a devolução. A situação é relida a cada 5 segundos.". Recuse no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar estorno
```

**Resultado esperado:** uma linha dizendo que o estorno foi recusado e o valor, R$ 30,00. **Quanto esperar:** até cerca de 40 segundos. Depois da espera, o diálogo diz "O provedor recusou a devolução.". Clique em **Fechar**. Em "Pedidos de devolução", o pedido aparece "Recusada pelo provedor", e o "Saldo" é o mesmo de antes.

**16.2. Estorno Smart POS aprovado.** Na mesma linha, clique em **Devolver pelo provedor** de novo, com o **Motivo** `Roteiro: estorno aprovado`, e aprove com o `gerente`, como no 16.1. Aprove no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar estorno
```

**Resultado esperado:** uma linha dizendo que o estorno foi aprovado e o valor, R$ 30,00. Até cerca de 40 segundos depois, o diálogo diz "Devolução registrada na conta.". Clique em **Fechar**: o pedido aparece "Devolvida" e o "Saldo" sobe R$ 30,00.

**16.3. Estorno no terminal TEF.** Na linha do cartão TEF de R$ 25,00 (do passo 11.2), clique em **Devolver pelo provedor**. Em **Motivo**, digite `Roteiro: estorno TEF`, clique em **Pedir devolução** e aprove com o `gerente`, como no 16.1.

**Resultado esperado:** o diálogo mostra "Prazo do estorno no terminal:" com a data e a hora e, em seguida, o "Simulador do terminal TEF" com o estorno de R$ 25,00. Clique em **Aprovar**. O diálogo mostra "Estorno aprovado e registrado. Confirmado no terminal." e, depois, "Devolução registrada na conta.". Clique em **Fechar**: o "Saldo" sobe R$ 25,00. Feche a conta.

**Reprovação:** "Reembolsar" aparece numa venda de cartão integrada; o estorno é pedido sem a aprovação do Gerente; o "Saldo" sobe antes da decisão do mock ou do simulador; o recusado mexe no "Saldo"; o diálogo deixa escolher outro valor que não o inteiro da venda; o NSU, a autorização ou o PIN aparecem na tela; uma mensagem com código técnico.

## 17. Caução no terminal no check-in e no walk-in (E12)

**Perfil: Recepcionista.** No check-in e no walk-in, a caução por cartão no terminal pode ser pedida junto com a entrada, no lugar da caução manual. Sem terminal, o diálogo fica igual ao de antes.

**17.1. Check-in com caução Smart POS.** Na Recepção, na aba **Chegadas**, clique na linha do `Hóspede Demonstração Três` (tipo Luxo, "Confirmada", sem UH) e, no detalhe, em **Fazer check-in**.

**Resultado esperado:** o diálogo "Check-in", com as seções "UH", "Early check-in" e "Hóspede principal" e, no fim, o bloco "Caução no terminal", com a caixa "Caução no terminal" desmarcada.

Clique em **Alocar** numa UH marcada "Pronta" (num servidor recém-criado, a 208). Se o early check-in aparecer, deixe "Cobrar early check-in" desmarcado. Marque a caixa **Caução no terminal**: aparecem a escolha "Smart POS" ou "TEF", os terminais e o "Valor da caução". Escolha **Smart POS** e o terminal `RECEPCAO_01`; em **Valor da caução**, digite `200,00`. Clique em **Fazer check-in**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra "Check-in feito na UH" seguido da UH escolhida (num servidor recém-criado, 208) e, embaixo, "Caução no terminal" com a situação "Aguardando o terminal". Aprove no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar preautorizacao
```

**Resultado esperado:** uma linha dizendo que a pré-autorização foi aprovada e o valor, R$ 200,00. **Quanto esperar:** até cerca de 40 segundos depois do comando, a situação no diálogo passa a "Autorizada". Clique em **Fechar**. A reserva fica "Hospedada", e a conta dela (botão **Conta**, no detalhe) mostra a caução em "Cauções integradas", "Autorizada".

**17.2. Walk-in com caução TEF.** Na Recepção, clique em **Walk-in**. Em **Saída (dd/mm/aaaa)**, digite a data operacional mais 2 dias e clique em **Cotar**. Clique em **Escolher** na oferta Standard e, na seção "UH", em **Escolher** na primeira UH. Em "Hóspede principal", clique em **Escolher hóspede**, busque `Doze` em **Nome**, clique em **Buscar** e em **Escolher**. Marque **Caução no terminal**, escolha **TEF** e digite `150,00` em **Valor da caução**. Clique em **Concluir walk-in**.

**Resultado esperado:** o diálogo mostra "Walk-in concluído: reserva" com o código, a UH, o período e o total e, embaixo, "Caução no terminal" com o "Simulador do terminal TEF" e a caução de R$ 150,00. Clique em **Aprovar**. Aparece "Caução aprovada e registrada. Confirmada no terminal.". Clique em **Fechar**: a reserva nova aparece "Hospedada" e a conta dela mostra a caução TEF "Autorizada".

**Reprovação:** o bloco "Caução no terminal" falta no check-in ou no walk-in com os terminais da demo; o check-in é feito sem a caução pedida, ou a caução fica "Autorizada" antes da ação do mock; um check-in recusado deixa a reserva "Hospedada"; o diálogo ganha outro campo de texto além do valor; uma mensagem com código técnico.

## 18. Acerto da caução antes do check-out (E13)

**Perfil: Recepcionista.** Com caução integrada na conta, o check-out passa antes pelo acerto: o servidor captura o que o hóspede deve de uma caução (a sobra dessa captura parcial o próprio provedor libera) e libera as outras cauções que ainda seguram valor. Este passo usa duas cauções, para mostrar as duas coisas: uma é capturada e a outra, liberada. Sem caução integrada nem Pix integrado, o check-out fica igual ao de antes.

**18.1. As duas cauções do hóspede que sai hoje.** Na aba **Saídas**, clique na linha do `Hóspede Demonstração Dez` (UH 105) e, no detalhe, em **Conta**. Em "Cauções integradas", clique em **Caução no terminal**; em **Valor**, digite `2000,00`; escolha `RECEPCAO_02` e clique em **Pedir**. Aprove no segundo PowerShell (rode-o uma vez para cada caução, depois de pedi-la):

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar preautorizacao
```

**Resultado esperado:** até cerca de 40 segundos depois, o diálogo mostra "Autorizada". Clique em **Fechar**. Peça a segunda caução do mesmo jeito (**Caução no terminal**, **Valor** `2000,00`, `RECEPCAO_02`, **Pedir**), aprove com o mesmo comando e espere "Autorizada". Clique em **Fechar** e feche a conta. As duas cauções valem mais que o "Saldo" da conta: anote-o.

**18.2. Acertar a caução.** No detalhe do `Hóspede Demonstração Dez`, clique em **Check-out**.

**Resultado esperado:** o diálogo "Check-out" mostra a seção "Acerto da caução", com "Acerte a caução antes de concluir." e o botão "Acertar a caução"; "Concluir check-out" ainda não conclui. Clique em **Acertar a caução**.

**Resultado esperado:** a seção mostra uma linha da captura Smart POS de uma das cauções, com o valor do saldo da conta e "captura enviada; aguardando a confirmação.", e uma da liberação da outra caução ("liberação pedida; aguardando a confirmação."), e "Aguarde a confirmação das capturas e das liberações antes de concluir.". Liste o que espera decisão no segundo PowerShell:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao listar
```

**Resultado esperado:** a captura aparece em `Capturas pendentes` e a liberação, em `Liberações pendentes`. Aprove as duas:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar captura
```

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao aprovar liberacao
```

**Resultado esperado:** o `aprovar captura` diz o capturado (o saldo) e o liberado (o resto daquela caução); o `aprovar liberacao` diz a liberação da outra caução, de R$ 2.000,00. **Quanto esperar:** até cerca de 40 segundos depois do último comando, a linha da captura passa a "capturada e registrada na conta.", a outra caução fica "Liberada" na conta, e o saldo devido fica zero. Se o `aprovar liberacao` disser que não achou o pedido, espere cerca de 10 segundos e rode o `listar` e o comando de novo.

**18.3. Concluir.** Clique em **Concluir check-out**.

**Resultado esperado:** o diálogo mostra "Check-out concluído.". Clique em **Fechar**: a reserva sai da aba **Hospedados**.

**Reprovação:** o check-out conclui sem o acerto, com uma caução ainda "Autorizada"; o acerto captura das duas cauções; o acerto captura mais que o saldo; o check-out conclui com a captura ou a liberação ainda aguardando; o pagamento entra em dobro; uma mensagem com código técnico.

## 19. Entrar como Gerente

Clique em **Sair**, no topo. A tela volta ao login. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha). Clique em **Entrar**.

**Resultado esperado:**

- No topo: `Pousada Zeny Demonstração`, a mesma data operacional, o usuário `Gerente da Demo` e "Sair".
- No menu lateral, as mesmas cinco áreas da Recepcionista e, por último, "Gestão". A diferença para a Recepcionista é a área "Gestão", que só o Gerente vê.

## 20. Expurgo dos dados sensíveis (E07)

**Perfil: Gerente.** O servidor da demo sobe o expurgo em simulação: ele só conta o que seria apagado, sem apagar nada. O Gerente lê a simulação na "Gestão".

No menu, clique em **Gestão** e, entre as seções, em **Expurgo de dados sensíveis**.

**Resultado esperado:**

- O título "Simulação do expurgo dos dados sensíveis da FNRH" e o aviso "Esta consulta só conta: nenhum dado é apagado. Cada simulação fica registrada na trilha de auditoria.".
- O quadro: "Modo do job" com "Simulação — o job só conta, sem apagar"; "Prazo", com o prazo em dias (30 dias depois do último check-out ou da gravação do dado, no `zeny-front`); "Teto da FNRH", com os dias a mais para uma submissão da FNRH com falha; e "Instante de corte", com a data e a hora.
- Seis contagens, cada uma com o rótulo e a explicação em português. No servidor recém-criado da demo, todas valem 0.
- O botão "Simular de novo" e a nota "Ligar ou mudar o modo é configuração do servidor.".

Clique em **Simular de novo**.

**Resultado esperado:** o quadro é lido de novo e traz o mesmo modo e as mesmas contagens, com o "Instante de corte" mais recente. O botão fica desabilitado enquanto a leitura corre.

Cada leitura grava uma entrada na trilha de auditoria. O Gerente da demo não tem a permissão de ler a trilha, então não vê a própria consulta na "Auditoria".

**Reprovação:** a seção não aparece para o Gerente da demo; o modo aparece como "Expurgo — o job apaga os dados vencidos" (a demo sobe em simulação); algum botão apaga dados; o quadro mostra nomes de campos técnicos, o modo cru em inglês ou uma mensagem com código técnico; a Recepcionista (passo 7) vê a "Gestão".

## 21. Pré-autorizações na Gestão (E15)

**Perfil: Gerente.** Quem acompanha a integração com o provedor vê os pedidos ao provedor das cauções no terminal (o início da pré-autorização e o cancelamento dela) e trata à mão o que falhou. Os dois pedidos que falharam são os das cauções do passo 14.5.

No menu, clique em **Gestão** e, entre as seções, em **Pagamentos**. Clique na aba **Pré-autorizações**.

**Resultado esperado:** a lista dos pedidos ao provedor das pré-autorizações, com o filtro de situação ("Todos") e o botão "Atualizar". Entre as linhas, as duas "Pré-autorização no terminal" das cauções de R$ 10,00 e R$ 11,00 aparecem "Falhou", cada uma com as tentativas e a última falha, e com os botões "Reenviar" e "Encerrar". As linhas que deram certo não têm botão. A aba "Pedidos ao provedor" continua com os pedidos do Pix e das vendas, como antes.

**21.1. Reenviar.** Numa das duas linhas "Falhou", clique em **Reenviar**.

**Resultado esperado:** a linha passa a "Pendente" (ou já "Enviado", se a lista for relida depois do envio), sem os botões. O pedido sai de novo e agora é aceito: a caução volta a esperar o terminal. A aba não mostra o valor: para saber qual das duas cauções foi reenviada, no menu, clique em **Recepção**, na aba **Hospedados**, e abra a conta do `Hóspede Demonstração Sete` (UH 205). Em "Cauções integradas", uma das cauções de R$ 10,00 e R$ 11,00 passou a "Conclua no terminal." (talvez antes "Enviando ao terminal; o servidor repete o envio."); a outra continua com "O envio ao terminal falhou; peça outra caução.". Anote o valor da que passou a "Conclua no terminal.": é a reenviada. Feche a conta e volte a **Gestão**, **Pagamentos**, aba **Pré-autorizações**.

**21.2. Encerrar.** Na outra linha "Falhou", clique em **Encerrar**.

**Resultado esperado:** abre a confirmação "Encerrar", com "O pedido não será mais enviado ao provedor.". Clique em **Encerrar**. A linha passa a "Encerrado", sem os botões. A caução dela fica aguardando até vencer.

**21.3. Arrumar a caução reenviada.** A caução reenviada no 21.1 chegou ao mock e espera decisão. No segundo PowerShell, liste o que espera decisão:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao listar
```

**Resultado esperado:** em `Pré-autorizações pendentes`, as pré-autorizações de R$ 10,00 e de R$ 11,00, cada uma com o id (a que recebeu a falha também fica na lista). Recuse a reenviada, para não deixar valor retido: acrescente ao fim do comando abaixo, depois de um espaço, o id da linha com o valor anotado no 21.1. Não recuse a outra: a encerrada no 21.2 nunca vai ao provedor.

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao recusar preautorizacao
```

**Resultado esperado:** uma linha dizendo que a pré-autorização foi recusada e o valor. Se o comando disser que não achou o pedido, espere cerca de 10 segundos e rode de novo.

**Reprovação:** a aba "Pré-autorizações" não aparece para o Gerente; as duas cauções do passo 14.5 não aparecem "Falhou"; "Reenviar" ou "Encerrar" aparecem numa linha que não falhou; o encerramento acontece sem a confirmação; a tela mostra o identificador da order, a referência enviada ao provedor ou uma mensagem com código técnico.

## 22. Sair

Clique em **Sair**, no topo.

**Resultado esperado:** a tela volta a "Entrar no Zeny Hotel Manager", com o servidor `http://localhost:8088` já preenchido e a senha em branco. Feche a janela do app: o primeiro PowerShell volta ao prompt. A demo terminou; o passo 23 diz como parar o servidor, como recomeçar e o que o seed faz se rodar de novo depois da demo.

## 23. No fim

Os comandos deste passo rodam no PowerShell, na pasta `C:\zeny-demo` (`Set-Location C:\zeny-demo`, se abrir um novo).

### Parar sem apagar

Para o servidor e mantém os dados da demo nos volumes:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env down
```

**Resultado esperado:** linhas `Container zeny-front-…  Removed` e `Network zeny-front_default  Removed`, sem nenhuma linha `Volume`. Para voltar depois, rode o `up -d --pull never` e o `curl.exe` do passo 3 (as imagens continuam carregadas) e siga do passo 6; as senhas são as da folha. **O mock guarda tudo na memória:** parar o servidor com `down` e subi-lo de novo faz o mock esquecer os pedidos que esperavam decisão, e o servidor passa a recusar a devolução pendente e a deixar o Pix e a order do terminal sem decisão possível. Ao voltar, o passo 7 pode ser repetido; os passos 8 a 21 rodam uma vez por servidor: para repeti-los, ou se você parou no meio deles, faça o "Recomeçar do zero", abaixo.

### Recomeçar do zero

Apaga o banco e os arquivos da demo e volta ao servidor recém-criado. O comando funciona mesmo sem o `.env` e sem os arquivos do compose:

```powershell
docker compose -p zeny-front down -v
```

**Resultado esperado:** linhas `Container zeny-front-…  Removed`, `Volume zeny-front_…  Removed` e `Network zeny-front_default  Removed`. As duas conferências do passo 1 (`docker compose ls -a` e `docker volume ls …`) voltam vazias.

Depois, siga do passo 3 em diante, na mesma pasta e com o mesmo `.env` (não rode o passo 2 de novo): como as imagens já estão carregadas, o `docker load` do passo 3 só é preciso se você as removeu. Se o `.env` se perdeu, gere um novo **só depois do `down -v`**, com `--force`, e nunca com os volumes existentes. A senha inicial do administrador volta a ser a `ZENY_ADMIN_PASSWORD` do `.env`: é ela que vai na janela "Senha atual do administrador" no passo 5. A senha nova da rodada anterior não vale mais; usá-la ali gasta tentativas e pode bloquear o administrador. Você pode reusar a mesma folha ou escolher valores novos. A recriação vale só para o dia em que é feita (passo 0).

### Rodar o seed de novo depois da demo

Rodar o seed de novo é seguro também depois da demo. Rode o passo 5 de novo, num PowerShell na pasta `C:\zeny-demo`, como em "Esqueci uma senha", abaixo: na janela "Senha atual do administrador" (5.1), a senha atual do administrador, que é o item 1 da folha; **pule** o 5.2; nas outras janelas e no PIN, os valores da folha.

**Resultado esperado:** o seed **não desfaz** o que a demo fez: o turno do passo 8, o Pix, os cartões da maquininha e do TEF e as devoluções dos passos 9 a 12 continuam na conta do `Hóspede Demonstração Sete`, com o mesmo "Saldo", junto com as cauções e os estornos dos passos 14 a 16; o check-in, o walk-in e o check-out dos passos 17 e 18 continuam como ficaram; e o que o Gerente leu e tratou nos passos 20 e 21 não muda. A saída traz `0 criados, N já existiam` nas linhas de sempre, mais `FAKE_PSP ligado (homologação)`. Há uma exceção: `token de cartão de garantia: criado`. A reserva do `Hóspede Demonstração Doze` ficou sem token ativo depois da remoção do passo 13, e o seed registra outro token fictício nela (o passo 13 pode ser repetido; se você não removeu o token, a linha diz `já existia`).

### O que a demo deixa na máquina

O terminal da estação do passo 11.1 fica salvo no perfil do Windows. Para tirá-lo, abra o app (com o simulador do passo 6), clique em "Terminal TEF desta estação" e em "Remover". Nenhum dado de cartão é gravado na máquina.

### Esqueci uma senha

**Senha de um usuário (`gerente`, `recepcao` ou `governanta`) ou o PIN do Gerente:** escolha um valor novo, anote na folha e rode o passo 5 de novo, num PowerShell na pasta `C:\zeny-demo`, com duas diferenças:

- na janela "Senha atual do administrador" (5.1), digite a senha atual do administrador, que é o item 1 da folha (a inicial do `.env` já foi trocada);
- **pule** o 5.2 (a senha nova do administrador). Se a variável dela ficou definida neste PowerShell, apague-a antes com `Remove-Item Env:ZENY_SEED_ADMIN_NEW_PASSWORD`.

Nas janelas dos usuários e no PIN, use os valores da folha, com o novo no lugar do esquecido. O seed redefine as senhas dos três usuários e o PIN do Gerente para os valores dados.

**Senha do administrador:** o seed não recupera a senha do administrador, porque precisa dela para entrar. O caminho é "Recomeçar do zero", acima, que apaga os dados da demo. Não fique tentando senhas: cada execução com a senha atual do admin errada gasta até duas tentativas (o seed tenta primeiro a senha nova), e falhas seguidas bloqueiam a conta: a partir da 5ª falha seguida, o bloqueio começa em 1 minuto e cresce a cada nova falha, até 1 hora.

### Erros comuns

| O que aparece | Por quê | O que fazer |
|---|---|---|
| `docker` não é reconhecido, ou `error during connect` | O Docker Desktop está fechado ou ainda iniciando. | Abra o Docker Desktop, espere "Engine running" e repita o comando. |
| `gen-env: .env já existe (use --force para sobrescrever)` | A pasta não é nova: já tem um `.env`. | Volte ao começo do passo 1: renomeie a pasta e crie a `C:\zeny-demo` de novo. Não use `--force` com os volumes existentes. |
| `docker load` diz que não acha `images\zeny-server-images.tar` | O pacote veio sem o arquivo das imagens (ele é gerado no notebook pelo `save-images.sh`, depois do `package.sh`). | Peça o arquivo, ou, com internet, rode no lugar do `docker load` e do `up -d --pull never` o `build` e o `up -d` do `LEIA-ME.md` (seção 1), que constroem as imagens do servidor e baixam as do provedor falso. |
| `port is already allocated` no `up -d` | Outro programa usa a porta 8088. | Feche o outro programa (ou pare o outro projeto do Docker) e repita o `up -d`. |
| O `curl.exe` do passo 3 não chega a `{"status":"UP"}` em 5 minutos | O servidor não subiu. | No Docker Desktop, em Containers, abra `zeny-front` e veja o log do container `api`. |
| `java` não é reconhecido, ou `UnsupportedClassVersionError` | Falta o JDK 25, ou o `java` do PowerShell é de outra versão. | Instale o JDK 25 e abra um PowerShell novo. |
| No seed: `Falta --… (ou ZENY_SEED_…).` | Uma janela do passo 5 foi cancelada, ou o PowerShell é outro. | No mesmo PowerShell, rode de novo só a linha que falta e depois o 5.8. |
| No seed: `Valor inválido em --…: a senha deve ter de 12 a 128 caracteres.` (ou o PIN, de 4 a 8 dígitos) | Um valor da folha não segue a regra. | Ajuste o valor na folha, rode de novo a linha dele e depois o 5.8. |
| No seed: `Login ou senha do administrador recusados.` | A "Senha atual do administrador" (5.1) está errada: na primeira vez é a do `.env` (passo 4); depois, o item 1 da folha. | Confira com calma antes de repetir o 5.1 e o 5.8: cada execução com a senha atual do admin errada gasta até duas tentativas, e o servidor bloqueia a conta a partir da 5ª falha seguida. Sem a senha, "Recomeçar do zero". |
| No seed: `A conta do administrador está bloqueada por tentativas; espere e tente de novo.` | Senhas erradas seguidas. | Espere alguns minutos (o bloqueio vai de 1 minuto até 1 hora) e repita com a senha certa, ou "Recomeçar do zero". |
| No seed: `provedor falso indisponível no servidor: pulado` | O servidor não tem o provedor falso (o servidor subiu sem o `compose.override.yaml` do pacote, ou é outro servidor). | Os passos 9 a 18 e 21 não funcionam sem ele: faça o "Recomeçar do zero" com os arquivos do pacote. |
| No app, o login recusa a senha | A senha não é a da folha para aquele login. | Confira o item da folha; erros seguidos bloqueiam o usuário. Se esqueceu, veja "Esqueci uma senha". |
| No app, ao aprovar: `A conta do aprovador está bloqueada. Aguarde e tente de novo.` | O PIN do `gerente` foi errado 3 vezes seguidas. | Espere alguns minutos (o bloqueio vai de 1 minuto até 1 hora) e aprove com o PIN da folha. |
| O comando do mock diz que não achou o pedido, logo depois de pedi-lo no app | O pedido da cobrança leva até cerca de 10 segundos para chegar ao mock. | Espere um pouco e rode o `listar` e o comando de novo. |
| Passaram de 2 minutos da ação do mock e a tela não mudou | O pedido já tinha sido decidido ou de outro tipo, o mock reiniciou (ele guarda tudo na memória e esquece os pedidos pendentes) ou o servidor está parado. | Rode o `listar`: se o pedido não está mais lá, ele já foi decidido; veja a conta. Se o `listar` falha, ou o mock reiniciou, faça o "Recomeçar do zero". |
| Depois de reiniciar o Docker Desktop, o app não alcança o servidor | O `proxy` e o `fake-psp` do `zeny-front` ficam `Exited` depois do reinício. | Rode o `up -d --pull never` do passo 3, sem recriar nada e sem rodar o seed de novo. |
| Não aparece "Pedir Pix" na conta | A conta não está aberta, ou o perfil não tem a permissão de receber pagamentos. | Abra a conta da hospedagem certa (passo 9) e entre como Recepcionista (passo 7). Sem o turno de caixa (passo 8), o pedido é recusado com mensagem. |
| Não aparece "Cartão no terminal" na conta | O servidor não devolveu nenhum terminal na lista (o seed pulou o provedor falso, a linha do seed acima, ou o servidor subiu sem o `compose.override.yaml` do pacote). | Faça o "Recomeçar do zero" com os arquivos do pacote. |
| Não aparece "Cartão TEF" | O app abriu sem `"-Dzeny.tef.simulator=true"`, ou a estação não tem o terminal do passo 11.1. | Feche o app, abra com o comando do passo 6 e configure o terminal no passo 11.1. |
| Não aparece "Devolver pelo provedor" | O pagamento não entrou pelo provedor (o botão só existe no Pix do passo 9 e nas vendas de cartão dos passos 10 e 11), ou a conta é outra. | Use as linhas do Pix de R$ 20,00 e dos cartões da conta do `Hóspede Demonstração Sete`. |
| Não aparece "Caução no terminal" na conta ou no check-in | O servidor não devolveu nenhum terminal na lista (o seed pulou o provedor falso) ou o perfil não tem a permissão de receber pagamentos. | Entre como Recepcionista (passo 7); sem terminal, faça o "Recomeçar do zero" com os arquivos do pacote. |
| Não aparece "Caução TEF" | O app abriu sem `"-Dzeny.tef.simulator=true"`, ou a estação não tem o terminal do passo 11.1. | Feche o app, abra com o comando do passo 6 e configure o terminal no passo 11.1. |
| A caução Smart POS fica "Aguardando o terminal" com "O envio ao terminal falhou; peça outra caução." fora do 14.5 | Uma falha armada pelo `falhar preautorizacao` sobrou e pegou esta caução (cada comando arma uma falha para a próxima caução Smart POS). | Peça outra caução. No passo 21, o pedido dela aparece "Falhou" junto com os do 14.5. |
| A aba "Pré-autorizações" não mostra nenhum "Falhou" | As falhas não foram armadas antes dos dois pedidos do 14.5, ou outra caução as consumiu. | Como Recepcionista, arme a falha e peça uma caução de novo, como no 14.5; depois volte ao passo 21. |
| O check-out não conclui depois de "Acertar a caução" | A captura ou a liberação ainda esperam a decisão do mock (aparece "Aguarde a confirmação das capturas e das liberações antes de concluir."). | Rode o `listar` e aprove o que estiver em `Capturas pendentes` e `Liberações pendentes`; espere até cerca de 40 segundos. |
| Não aparece "Garantia com cartão" na reserva | A reserva não é a "Confirmada" de tipo Standard com a chegada na data operacional mais 14 dias (a demo recriada na véspera tem outras datas), o seed pulou o token (a linha do provedor acima) ou o token já foi removido. | Confira a reserva; sem o token, rode o seed de novo (ele registra outro) ou faça o "Recomeçar do zero". |
| Não aparece "Expurgo de dados sensíveis" na "Gestão" | O usuário não é o Gerente da demo, ou o perfil dele não tem a permissão da simulação. | Entre como `gerente` (passo 19). |

**Atualização do hotel.** O que conferir e conceder para levar as levas ao hotel em produção (condições, permissões, o que muda sem e com fornecedor) está no documento `docs/implantacao/atualizacao-m8`, no repositório do front (ele não vai no pacote da demonstração). A decisão e a implantação ficam com o usuário.
