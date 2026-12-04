# Roteiro de demonstração do M6 — governança e operação

Este roteiro mostra o que o M6 entrega: a governança e a operação do hotel no app desktop, contra o servidor da demo, na manhã da governanta. O Gerente lê as notificações; a Governanta confere a escala do dia, limpa uma UH e registra uma divergência no mapa, bloqueia e libera uma UH com a aprovação do Gerente, vê as tarefas do dia, pede uma avulsa, sugere, ajusta e publica o plano do dia, executa uma tarefa com o checklist, reprova a inspeção e a refaz, conclui um checklist avulso e lê os relatórios de checklist, registra e devolve achados; a Recepcionista revisa e cobra na conta o dano do seed, abre uma ordem de serviço e altera a hora prevista de chegada de uma reserva; e o Gerente trata a ordem de serviço com o bloqueio da UH, lê o painel do dia e os relatórios, salva um relatório em CSV e em XLSX, confere as pendências e fecha o dia, com o PDF do dia arquivado. Ele acumula o roteiro do M5 (o cuidado com o cadastro dos hóspedes e as empresas), o do M4 (a hospedagem de ponta a ponta, do turno de caixa ao check-out), o do M3 (as reservas do começo ao fim), o do M2 (um dia na recepção) e o do M1 (o app, os perfis e o mapa de UHs ao vivo). Os pagamentos integrados do M8 ficam no `roteiro-m8.md`, deste pacote, que se executa depois deste, numa recriação nova.

Ele vai do zero até o fim da demo, num arquivo só: começa sem nenhum container do Zeny, numa pasta nova, e termina com a demo rodando. Siga os passos na ordem. Cada passo diz o que fazer e o **Resultado esperado**. Do passo 11 ao 63, cada passo diz também o que conta como **Reprovação**: se acontecer, anote o passo e o que apareceu na tela. Se o resultado não bater, pare e veja "Erros comuns", no passo 65.

Os passos 11 a 63 mudam os dados da demo (fazem check-in, trocam UH, criam recados, criam, alteram, cancelam e reativam reservas, confirmam a pré-reserva do seed, abrem e fecham um turno de caixa, lançam, corrigem, recebem e reembolsam nas contas, fazem um check-out, editam perfis, mesclam o par de duplicados, anonimizam um hóspede, cadastram uma empresa, mudam a governança das UHs, bloqueiam UHs, publicam o plano do dia, executam e inspecionam tarefas, concluem checklists, devolvem achados, cobram um dano, abrem e concluem uma ordem de serviço e fecham o dia), e rodar o seed de novo não os desfaz. Se você parar e voltar depois, os passos 6 a 10 podem ser repetidos; os passos 11 a 63 rodam uma vez por servidor: para repeti-los, ou se você parou no meio deles, faça o "Recomeçar do zero", no passo 65, e siga do passo 3.

Os passos do M3 (do 19 ao 26) contam com as reservas que o seed cria a partir da data operacional e com a demo recriada no mesmo dia, como diz o aviso das 03:00 no passo 0: num ambiente recriado na véspera, as chegadas de ontem já viraram "Não compareceu" e as datas deste roteiro não batem. O fora de ordem da UH 208, que o passo 26 mostra em "Realocação necessária", também depende da data operacional do dia da recriação: o seed o marca da data operacional mais 5 dias à mais 7 dias, e uma demo recriada noutro dia o tem noutras datas.

Os passos do M4 (do 27 ao 39) contam com os consumos que o seed lança nas contas dos hospedados e com os passos anteriores feitos na ordem: o passo 38 reativa e cancela de novo a reserva cancelada no passo 24.

Os passos do M5 (do 40 ao 47) contam com o que o seed cria para eles: o par de duplicados, o "Hóspede Fictício Restrito", na lista de restrição e com um anexo, e o "Hóspede Fictício Para Anonimizar". Dois deles não têm volta: a mesclagem do passo 44 (o par mesclado só volta recriando a demo) e a anonimização do passo 46 (rodar o seed de novo cria outro hóspede para anonimizar).

Os passos do M6 (do 48 ao 63) contam com o que o seed cria para eles: os modelos de checklist publicados (`Vistoria da UH`, `Limpeza da UH (demo)` e `Inspeção da UH (demo)`), a escala com as camareiras na data operacional, as três tarefas avulsas do dia, o achado e o dano de demonstração e a hora prevista de chegada da reserva do `Hóspede Demonstração Dois`. O fechamento do dia, no passo 63, fica por último: ele avança a data operacional e não pode ser desfeito.

Como rodar os comandos:

- Todos os comandos são do **Windows PowerShell 5.1**, o que vem com o Windows.
- Cada bloco de código é um comando (ou um grupo de comandos) para copiar e colar no PowerShell, seguido de Enter.
- Onde o bloco abre uma janela ou pede um valor, o texto diz: "cole, Enter, responda a janela". Rode esse bloco sozinho e responda antes de seguir.
- Nenhuma senha e nenhum PIN são digitados numa linha do PowerShell. Eles vão só nas janelas de credencial, no prompt sem eco e na tela do app. O PowerShell grava em texto puro cada linha digitada no histórico.

## 0. Antes de começar

Você precisa de:

- Windows com o **Docker Desktop** instalado e aberto (o ícone da baleia na bandeja diz "Engine running").
- **JDK 25** instalado. Com um Java mais antigo, o app e o seed não abrem.
- Internet, na primeira vez, só para o passo 2 baixar a imagem Alpine que gera o `.env`.
- As imagens do servidor e do provedor falso, num arquivo só: `images\zeny-server-images.tar`, que vem pronto na pasta `images` do pacote (gerado no notebook, depois do `package.sh`, pelo `save-images.sh`). O passo 3 as carrega com `docker load` e sobe o servidor sem baixar nada. Sem esse arquivo, veja "Erros comuns", no passo 65.
- A pasta do pacote da demo (`demo-package`), copiada do notebook. Ela tem as pastas `app`, `fake-psp`, `images` e `server` e os arquivos `roteiro-m1.md`, `roteiro-m2.md`, `roteiro-m3.md`, `roteiro-m4.md`, `roteiro-m5.md`, `roteiro-m6.md` (este, a demo acumulada do M1 ao M6), `roteiro-m8.md` (os pagamentos do M8), `LEIA-ME.md`, `gen-env.sh`, `.env.example`, `compose.override.yaml`, `server-pin.properties` e `VERSAO.txt`. Você não precisa abrir o `LEIA-ME.md` para seguir este roteiro.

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

**A recriação vale só para o dia em que é feita.** O servidor fecha o dia sozinho às 03:00 do dia seguinte: as chegadas confirmadas sem check-in viram "Não compareceu", com multa, as diárias são lançadas e a data operacional passa ao dia seguinte. Recrie a demo (`down -v`, `docker load`, `up -d --pull never` e o seed) no mesmo dia do roteiro ou da demo, depois das 03:00, e nunca use no dia seguinte um ambiente recriado na véspera.

### Folha de senhas

Antes de qualquer outro passo, escolha os valores abaixo e **anote** cada um fora da pasta do pacote: num gerenciador de senhas ou no papel. Não os grave num arquivo dentro da pasta. Você vai precisar deles nos passos 5, 7, 8, 10, 11, 16, 18, 22, 25, 29, 31, 34, 37, 38, 44, 46, 47, 49, 52, 58, 61 e 63, e de novo se rodar o seed outra vez.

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

Para acessar o servidor de outra máquina da rede (não é preciso nesta demo): abra o `.env` no Bloco de Notas, troque só a linha `ZENY_STORAGE_PUBLIC_ENDPOINT` para o IP desta máquina (`http://<IP do Windows>:8088`), salve, rode de novo o `up -d` do passo 3 e libere a porta 8088 no firewall do Windows. **Nunca** gere o `.env` de novo com `--force` com os volumes existentes: as chaves novas não abrem os dados antigos. O `--force` só vale depois do `down -v` (o "Recomeçar do zero", no passo 65, diz como).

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

- A saída traz só contagens, uma linha por tipo de item, e termina em `Concluído em N s.` (cerca de 25 s; o tempo varia). Num servidor recém-criado:

  ```text
  hotel: 1 criados, 0 já existiam
  taxa de serviço: 10% (definida)
  políticas: 2 criados, 0 já existiam
  tipos de UH: 3 criados, 0 já existiam
  áreas: 3 criados, 0 já existiam
  UHs: 20 criados, 0 já existiam
  status de UH: 16 criados, 4 já existiam
  bloqueios OOO: 1 criados, 0 já existiam
  temporadas: 2 criados, 0 já existiam
  planos: 1 criados, 0 já existiam
  tabelas de preço: 6 criados, 0 já existiam
  pontos de caixa: 1 criados, 0 já existiam
  perfis: 2 criados, 0 já existiam
  usuários: 3 criados, 0 já existiam
  empresas: 2 criados, 0 já existiam
  hóspedes: 16 criados, 0 já existiam
  reservas: 12 criados, 0 já existiam
  alocações: 9 criados, 0 já existiam
  check-ins: 7 criados, 0 já existiam
  recados: 3 criados, 0 já existiam
  consumos: 14 criados, 0 já existiam
  par de duplicados: criado
  hóspede para anonimizar: criado
  hóspede na lista de restrição: criado
  anexo de hóspede: criado
  Modelo de checklist: criado e publicado
  Modelo de checklist "Limpeza da UH (demo)": criado e publicado
  Modelo de checklist "Inspeção da UH (demo)": criado e publicado
  Escala: 5 turnos, 7 colaboradores, 84 entradas
  Tarefas de governança: 3 avulsas criadas, 0 já existiam
  Achados e danos: 2 criados, 0 já existiam
  FAKE_PSP ligado (homologação)
  token de cartão de garantia: criado
  Concluído em 23,5 s.
  ```

- Avisos que começam com `SLF4J` antes dessas linhas não são erro.
- As reservas futuras, a cancelada e as pendentes que o seed cria para o M3 não aparecem nesta saída: elas são vistas na área Reservas, nos passos 19 e 26.
- A linha `consumos` conta os dois consumos de exemplo, `Seed M4: Jantar no restaurante` e `Seed M4: Frigobar`, lançados na conta de cada um dos 7 hospedados, com a taxa de serviço; o passo 28 os mostra.
- As quatro linhas depois dos consumos são do M5: o par de duplicados, com a reserva futura dele (passo 44), o hóspede para anonimizar (passo 46), o hóspede na lista de restrição (passo 45) e o anexo desse hóspede (passo 43). Os 16 hóspedes são os 12 da demo, os 2 do par e esses 2; as 12 reservas são as 11 de hoje e a do par.
- As seis linhas seguintes são do M6: o modelo `Vistoria da UH` (passo 56), os modelos da limpeza e da inspeção das tarefas (passo 55), a escala de hoje e das duas semanas seguintes (passos 50 e 54), as três tarefas avulsas do dia (passo 53) e o achado e o dano de demonstração (passos 57 e 58). A reserva do `Hóspede Demonstração Dois` vai com a hora prevista de chegada 15:00 (passo 60).
- As duas últimas linhas, o provedor falso e o token de cartão, são do `roteiro-m8.md`; este roteiro não as usa.
- Rodar o seed de novo é seguro. Antes da demo, nada é criado de novo e as linhas passam a dizer `0 criados, N já existiam`, com duas diferenças: as reservas que já fizeram check-in não contam mais nas alocações, que ficam em `alocações: 0 criados, 2 já existiam`, e a linha `check-ins` não aparece. Os recados de exemplo ficam em `recados: 0 criados, 3 já existiam`, a taxa em `taxa de serviço: 10% (já configurada)`, os consumos em `consumos: 0 criados, 14 já existiam`, as linhas do M5 passam a `par de duplicados: já existia`, `hóspede para anonimizar: já existia`, `hóspede na lista de restrição: já existia` e `anexo de hóspede: já existia`, e as do M6 a `Modelo de checklist: já existia` (e o mesmo nos dois modelos das tarefas), `Tarefas de governança: 0 avulsas criadas, 3 já existiam` e `Achados e danos: 0 criados, 2 já existiam`; a escala é regravada e continua `Escala: 5 turnos, 7 colaboradores, 84 entradas`. Depois da demo, o passo 65 diz o que muda.
- Se aparecer uma linha `aviso: o anexo do hóspede restrito não foi enviado (sem permissão ou envio recusado).` (ou `… não foi gerado nesta máquina.`) no lugar de `anexo de hóspede`, o seed terminou o resto: o passo 43 fica sem o anexo do seed, e a aba Anexos mostra "Nenhum anexo registrado.".
- Se a saída for uma linha só, com uma mensagem de falha, veja "Erros comuns" no passo 65 antes de repetir.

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

## 6. Abrir o app

No mesmo PowerShell, na pasta `C:\zeny-demo`, abra o app no modo da demo:

```powershell
java "-Dzeny.devShell=true" -jar app\zeny-desktop.jar
```

As aspas em `"-Dzeny.devShell=true"` são obrigatórias: sem elas, o PowerShell parte o argumento no ponto e o Java responde que não encontra a classe `.devShell=true`. Esse modo mostra no menu todas as áreas que o perfil pode ver, com "(em breve)" nas que ainda não têm tela. Sem ele, o menu mostra só as áreas com tela (hoje, a Recepção, as Reservas, as Contas e caixa, os Hóspedes e a Governança), e os perfis não se distinguiriam.

**Resultado esperado:** abre a janela "Zeny Hotel Manager" com a tela "Entrar no Zeny Hotel Manager" (campos Servidor, Login e Senha, botões "Testar" e "Entrar"). Este PowerShell fica ocupado enquanto a janela estiver aberta; deixe-o assim.

No campo **Servidor**, digite:

```text
http://localhost:8088
```

Clique em **Testar**.

**Resultado esperado:** aparece "Servidor encontrado (versão …)." abaixo do campo, sem travar a tela. O endereço fica salvo depois do primeiro login aceito; nas próximas aberturas ele já vem preenchido.

## 7. Entrar como Recepcionista

Em **Login**, digite `recepcao`; em **Senha**, a senha da Recepção (item 3 da folha). Clique em **Entrar**.

**Resultado esperado:**

- No topo: "Pousada Zeny Demonstração", "Data operacional: dd/mm/aaaa" (a data operacional do servidor, a de hoje num servidor recém-criado), o usuário "Recepção da Demo", o sino "Notificações" e o botão "Sair".
- No topo, o indicador do caixa: "Sem turno aberto" (ou "Turno <número> aberto · <ponto>", se a Recepção já tiver um turno aberto).
- No menu lateral, exatamente estas áreas, nesta ordem:
  1. Recepção
  2. Reservas
  3. Contas e caixa
  4. Hóspedes
  5. Governança
  6. Fechamento do dia
  7. Manutenção
  8. Relatórios
  9. Gestão
- Não aparecem "Checklists" nem "Escala". Na "Gestão", a Recepcionista vê só as seções do perfil dela.
- No centro: "Selecione uma área no menu."

Clique em **Sair**. A tela volta ao login.

## 8. Entrar como Gerente

Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha). Clique em **Entrar**.

**Resultado esperado:**

- No topo: "Pousada Zeny Demonstração", a mesma data operacional, o usuário "Gerente da Demo" e "Sair".
- No topo, o indicador do caixa: "Sem turno aberto" (ou "Turno <número> aberto · <ponto>", se o Gerente tiver um turno aberto).
- No menu lateral, exatamente estas áreas, nesta ordem:
  1. Recepção
  2. Reservas
  3. Contas e caixa
  4. Hóspedes
  5. Governança
  6. Checklists
  7. Escala
  8. Fechamento do dia
  9. Manutenção
  10. Relatórios
  11. Gestão
- A diferença para a Recepcionista são as áreas "Checklists" e "Escala".

Continue logado como Gerente para os passos 9 e 10.

## 9. Mapa de UHs

Clique em **Governança** no menu.

**Resultado esperado:**

- O título "Mapa de UHs" com o selo "Ao vivo" ao lado (antes dele pode aparecer "Conectando…" por um instante).
- Os filtros por tipo: "Luxo", "Standard" e "Suíte".
- A legenda de status, com o contador de cada um. Num servidor recém-criado: "Fora de ordem: 1", "Fora de serviço: 0", "Ocupada: 7", "Suja: 3", "Limpa, aguardando inspeção: 2", "Limpa: 2" e "Inspecionada: 5".
- O quadro com "Andar 1" (UHs 101 a 110) e "Andar 2" (UHs 201 a 210), 20 UHs ao todo. Cada ladrilho mostra o número e o status; as ocupadas levam a governança junto (por exemplo, "Ocupada · Inspecionada"). As UHs 106, 107 e 108 aparecem como "Suja"; a 210, como "Fora de ordem".

Agora:

1. Clique na UH **106**. Abre à direita o painel com "UH 106", "Andar: 1", "Tipo: Standard", "Ocupação: Vaga", "Governança: Suja" e "Sinalização: Nenhuma". Clique em **Fechar**.
2. Clique no filtro **Suja: 3** da legenda. Ficam só as UHs sujas: 106, 107, 108 e a 210 (fora de ordem, mas suja). Clique de novo em **Suja: 3** para tirar o filtro.
3. Clique no filtro de tipo **Suíte**. Ficam só a 209 e a 210, e os contadores passam a contar só as suítes. Clique de novo em **Suíte** para tirar o filtro.

Deixe o mapa aberto, sem filtros, com a UH 106 à vista.

## 10. Mudança de status ao vivo

Com o mapa aberto, a Governanta marca a UH 106 (vaga e suja) como limpa a partir de outro cliente: uma **segunda janela do PowerShell**. O app não recarrega nada; o mapa recebe a mudança do servidor em tempo real.

Abra uma segunda janela do PowerShell (pode ser em qualquer pasta) e rode os blocos abaixo em ordem, na mesma janela. Nos blocos, `curl` não é usado: no Windows PowerShell 5.1, `curl` é outro nome do `Invoke-WebRequest`. Os comandos usam `Invoke-RestMethod` e `Invoke-WebRequest -UseBasicParsing`.

**10.1. Login da Governanta.** Primeiro, a senha. Rode a linha abaixo sozinha (cole, Enter, responda a janela): o `Get-Credential` abre uma janela de credencial com o usuário `governanta` já preenchido; digite ali a senha da Governança (item 4 da folha). Ela fica num bloco próprio porque, colada junto com outras linhas, o `Get-Credential` lê a linha seguinte como resposta. Se você cancelar a janela, aparece um erro em vermelho e `$cred` fica vazio: rode esta linha de novo.

```powershell
$cred = Get-Credential governanta
```

**Resultado esperado:** a janela fecha e o prompt volta sem mensagem em vermelho.

Depois, cole o bloco abaixo inteiro e tecle Enter. Ao ler o `@{` sem o `}`, o PowerShell passa a mostrar `>>` no começo das linhas seguintes: é o esperado, porque o comando continua na linha seguinte. Nesse modo, ele só roda o que recebeu quando chega uma linha vazia; se, depois de colar, o cursor ficar parado num `>>`, tecle Enter mais uma vez.

```powershell
$base = "http://localhost:8088"
$loginBody = @{
    login    = "governanta"
    password = $cred.GetNetworkCredential().Password
    device   = @{ id = [guid]::NewGuid().ToString(); name = "Roteiro M2" }
} | ConvertTo-Json
$session = Invoke-RestMethod -Method Post -Uri "$base/api/v1/auth/login" -ContentType "application/json; charset=utf-8" -Body $loginBody
Remove-Variable loginBody
$auth = @{ Authorization = "Bearer $($session.accessToken)" }
$session.passwordChangeRequired
```

**Resultado esperado:** a última linha mostra `False`. Uma mensagem de erro em vermelho com `INVALID_CREDENTIALS` quer dizer senha errada: confira e repita os dois blocos do 10.1, com cuidado, porque erros seguidos bloqueiam o usuário (`ACCOUNT_LOCKED`).

**10.2. Achar a UH 106 e ler a versão dela.** O `ETag` da resposta é a versão atual da UH; ele vai intacto, com as aspas, no `If-Match` da mudança. O `[string]` garante um texto só (no PowerShell 7 o cabeçalho vem como lista); não corte nem tire as aspas do valor.

```powershell
$rooms = Invoke-RestMethod -Uri "$base/api/v1/rooms/status?limit=200" -Headers $auth
$id = ($rooms.items | Where-Object { $_.number -eq "106" }).roomId
$id
$status = Invoke-WebRequest -UseBasicParsing -Uri "$base/api/v1/rooms/$id/status" -Headers $auth
$etag = [string]$status.Headers["ETag"]
$etag
($status.Content | ConvertFrom-Json).housekeepingStatus
```

**Resultado esperado:** três linhas: o id da UH (um UUID, como `0199d6b8-1f2e-7a3b-8c4d-5e6f7a8b9c0d`), o `ETag` entre aspas (um número, como `"7"`; o valor varia) e `DIRTY`.

**10.3. Marcar a UH como limpa.** Olhe para o mapa no app ao rodar este bloco.

```powershell
$change = @{ transition = "MARK_CLEAN" } | ConvertTo-Json
$result = Invoke-RestMethod -Method Post -Uri "$base/api/v1/rooms/$id/housekeeping-status" -Headers @{ Authorization = $auth.Authorization; "If-Match" = $etag } -ContentType "application/json; charset=utf-8" -Body $change
$result | Select-Object number, housekeepingStatus, inspectionPending, version
```

**Resultado esperado:**

- No PowerShell: `106`, `CLEAN`, `False` e uma versão maior que a do `ETag` do bloco 10.2.
- No app, em até 2 segundos e sem recarregar nada: o ladrilho da UH 106 muda de "Suja" para "Limpa"; a legenda passa a "Suja: 2" e "Limpa: 3"; o selo continua "Ao vivo".

**10.4. Voltar a UH para suja (para ensaiar de novo).** Cada mudança muda a versão da UH, e o `ETag` lido antes dela deixa de valer: qualquer mudança nova precisa do `ETag` relido (bloco 10.2), ou o servidor responde `412`. Mesmo com o `ETag` relido, repetir o `MARK_CLEAN` numa UH já limpa não muda nada (o servidor responde sem erro e o mapa fica igual). Para mostrar a mudança outra vez, volte a UH para suja com `MARK_DIRTY`; o bloco abaixo relê o `ETag` antes:

```powershell
$status = Invoke-WebRequest -UseBasicParsing -Uri "$base/api/v1/rooms/$id/status" -Headers $auth
$etag = [string]$status.Headers["ETag"]
$change = @{ transition = "MARK_DIRTY" } | ConvertTo-Json
$result = Invoke-RestMethod -Method Post -Uri "$base/api/v1/rooms/$id/housekeeping-status" -Headers @{ Authorization = $auth.Authorization; "If-Match" = $etag } -ContentType "application/json; charset=utf-8" -Body $change
$result | Select-Object number, housekeepingStatus, inspectionPending, version
```

**Resultado esperado:** no PowerShell, `106`, `DIRTY`, `False` e uma versão maior; no app, em até 2 segundos, o ladrilho volta a "Suja" e a legenda a "Suja: 3" e "Limpa: 2". Para ensaiar de novo, rode o bloco 10.2 (que relê o `ETag`) e só depois o 10.3; sem reler, o 10.3 recebe `412`.

**10.5. Sair da sessão da Governanta.**

```powershell
(Invoke-WebRequest -UseBasicParsing -Method Post -Uri "$base/api/v1/auth/logout" -Headers $auth).StatusCode
```

**Resultado esperado:** `204`. Feche esta segunda janela do PowerShell.

**Se der erro.** O `Invoke-RestMethod` e o `Invoke-WebRequest` lançam exceção em qualquer resposta de erro: aparece uma mensagem em vermelho com o corpo do problema (o `code`), e a variável `$result` fica com o valor anterior. Para ver o código HTTP do último erro:

```powershell
$Error[0].Exception.Response.StatusCode.value__
```

| Código | O que quer dizer | O que fazer |
|---|---|---|
| `412` | A versão do `If-Match` não é mais a da UH: ela mudou depois do bloco 10.2, ou o `ETag` é de antes da mudança anterior. | Rode o bloco 10.2 de novo e repita a mudança. |
| `403` | O usuário não pode mudar o status da UH: falta a permissão `rooms.status.manage` (por exemplo, o login do bloco 10.1 foi trocado para `recepcao`, que só lê o mapa). | Rode o bloco 10.5 para sair, depois os dois blocos do 10.1 de novo com `governanta`, e então o 10.2. |
| `428` | Faltou o `If-Match` (`$etag` vazio). | Rode o bloco 10.2 de novo e confira que `$etag` mostra um valor entre aspas. |
| `422` | A transição não vale no status atual da UH (`HOUSEKEEPING_TRANSITION_NOT_ALLOWED`); por exemplo, `MARK_CLEAN` numa UH inspecionada. | Confira o status na última linha do bloco 10.2 e use uma UH vaga e suja (106, 107 ou 108). |
| `401` | A sessão venceu (o acesso dura 15 minutos) ou a senha está errada. | Rode os dois blocos do 10.1 de novo e, depois, o 10.2. |

## 11. Painel do dia

Do passo 11 ao 39, quem trabalha é a Recepcionista. O Gerente só aprova o desfazer do check-in, no passo 16, a diária negociada, no passo 22, a reativação, no passo 25, o estorno, no passo 29, o ajuste, no passo 31, o reembolso, no passo 34, a reabertura da conta, no passo 37, e a reativação e a isenção, no passo 38, e entra numa segunda janela no passo 18.

No app, clique em **Sair**. Em **Login**, digite `recepcao`; em **Senha**, a senha da Recepção (item 3 da folha). Clique em **Entrar** e, no menu, em **Recepção**.

**Resultado esperado:**

- No alto da área: "Recepção", "Data operacional: dd/mm/aaaa" e os botões "Atualizar" e "Walk-in".
- As abas "Chegadas (11)", "Saídas (2)", "Hospedados (7)" e "Recados", com "Chegadas" aberta. Logo depois do login, as contagens podem levar um instante para aparecer.
- A tabela de chegadas tem as colunas "Reserva", "Titular", "UH", "Tipo", "Chegada", "Saída", "Hóspedes" e "Situação". Todas as reservas do seed chegam na data operacional: 4 estão "Confirmada" e 7 "Hospedada" (duas delas "Hospedada · Day use", que saem hoje e por isso também estão em "Saídas"). Duas das confirmadas não têm UH, e a coluna "UH" mostra "—".

Clique na aba **Hospedados** e, nela, na linha de "Hóspede Demonstração Cinco" (UH 103).

**Resultado esperado:** abre à direita o detalhe da reserva, com:

- o código da reserva (`R-` seguido do ano e de um número) e a situação "Hospedada";
- "Titular", o nome do hóspede, e "Documento", o CPF mascarado: asteriscos no lugar dos primeiros dígitos, nunca o número inteiro;
- "Período" (a data operacional e a do dia seguinte, "1 noite"), "Tipo" (Standard), "UH 103", "Hóspedes", "Plano" e "Total";
- as seções "Hóspedes da estadia", "Alocações" e "Histórico" ("Reserva criada" e "Check-in", com data e hora) e a seção "Recados", com o recado de exemplo "Verificar o ar-condicionado, reclamação do hóspede." (Manutenção, "Aberto").

Nenhum texto técnico aparece: nenhum UUID (como `0199d6b8-1f2e-…`), nenhum código em maiúsculas com sublinhado. Clique em **Fechar** no detalhe.

**Reprovação:** num servidor recém-criado, contagens diferentes das acima; o documento por extenso; um UUID ou um código técnico na tela; uma mensagem de erro no painel ou no detalhe.

## 12. Check-in de uma chegada sem UH

Na aba **Chegadas**, clique na linha de "Hóspede Demonstração Três": tipo Luxo, "Confirmada" e sem UH.

**Resultado esperado:** o detalhe mostra "Confirmada", "UH Sem UH" e, no alto, os botões "Fazer check-in" e "Ficha de registro".

Clique em **Fazer check-in**.

**Resultado esperado:** abre o diálogo "Check-in", com três seções:

- "UH": "Sem UH" e a lista das UHs do tipo Luxo sugeridas pelo servidor, cada uma com o andar, a prontidão ("Pronta" ou o status da UH) e o botão "Alocar";
- "Early check-in": "Sem early check-in agora." ou, conforme a hora, "Entrada a partir de HH:MM · R$ …", com a caixa "Cobrar early check-in" desmarcada;
- "Hóspede principal": "Hóspede Demonstração Três", com o CPF mascarado.

Clique em **Alocar** numa UH marcada "Pronta" (num servidor recém-criado, a 208). Anote o número dela: é a UH do check-in nos passos seguintes, que este roteiro chama de "UH do passo 12". Se o early check-in aparecer, deixe "Cobrar early check-in" desmarcado.

**Resultado esperado:** a seção "UH" passa a mostrar "UH atual: 208" (o número escolhido), e o botão "Fazer check-in" do diálogo fica habilitado.

Clique em **Fazer check-in**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra "Check-in feito na UH 208." e o botão "Abrir ficha de registro" (a ficha fica para o passo 13). Clique em **Fechar**. O detalhe passa a "Hospedada", com a UH do passo 12, e a aba passa a "Hospedados (8)"; se a contagem não mudar em alguns segundos, clique em **Atualizar**. A reserva continua em "Chegadas", agora como "Hospedada".

**Reprovação:** o check-in falha numa UH "Pronta"; a reserva continua "Confirmada" depois de "Check-in feito na UH"; o hóspede aparece com o documento por extenso; uma mensagem com código técnico. Escolher uma UH que não está pronta mostra "A UH ainda não está pronta. …" e não faz o check-in: isso é o esperado, não é reprovação.

## 13. Ficha de registro

No detalhe da reserva de "Hóspede Demonstração Três", agora "Hospedada", clique em **Ficha de registro**.

**Resultado esperado:** abre, sobre a janela, o visualizador da ficha: no alto, "Ficha de registro — R-…" (o código da reserva), "Página 1 de N", os botões "Anterior", "Próxima", "−", "100%", "+", "Salvar como…", "Imprimir" e "Fechar"; embaixo, a página. Na página, confira:

- o código da reserva, o mesmo do detalhe;
- a UH do passo 12;
- o nome "Hóspede Demonstração Três";
- o documento mascarado, com asteriscos no lugar dos primeiros dígitos do CPF; o número inteiro não aparece.

Os rótulos de motivo da viagem e de meio de transporte saem com o texto do catálogo da FNRH. Só um código fora do catálogo sai como "(código FNRH)": é do servidor, não é reprovação.

**Defeitos conhecidos, aceitos no gate (não é reprovação):**

- com a escala de tela do Windows em 125% ou 150% (Configurações > Sistema > Tela > Escala), o "100%" do visualizador mostra a página menor que a folha real;
- o diálogo de impressão pode abrir atrás da janela do app: se, depois de clicar em **Imprimir**, nada aparecer, use Alt+Tab ou clique no ícone do Java na barra de tarefas;
- a janela que pede o nome do arquivo do Microsoft Print to PDF pode abrir atrás da janela do app: se, depois de clicar em **Imprimir**, o Windows não pedir o nome do arquivo, use Alt+Tab ou clique no ícone do Java na barra de tarefas. Isso não é reprovação.

**13.1. Salvar como… e cancelar.** Clique em **Salvar como…**.

**Resultado esperado:** abre a janela do Windows "Salvar ficha de registro", com o nome do arquivo já sugerido, terminado em `.pdf`. Clique em **Cancelar**: a janela fecha, o visualizador não mostra mensagem nenhuma e nenhum arquivo é gravado.

**13.2. Salvar.** Clique em **Salvar como…** de novo, escolha a pasta Documentos, mantenha o nome sugerido e clique em **Salvar**.

**Resultado esperado:** abaixo da barra do visualizador aparece "Arquivo salvo.".

**13.3. Salvar sobre um arquivo que já existe.** Clique em **Salvar como…** mais uma vez, na mesma pasta e com o mesmo nome, e clique em **Salvar**.

**Resultado esperado:** o Windows avisa que o arquivo já existe e pergunta se quer substituir. Responda **Sim**: aparece de novo "Arquivo salvo.".

**13.4. Conferir o PDF salvo.** No Explorador de Arquivos, abra a pasta Documentos e dê dois cliques no arquivo salvo.

**Resultado esperado:** o PDF abre no leitor do Windows (por exemplo, o Edge) com a mesma ficha: código, UH, nome e documento mascarado. Feche o leitor.

**13.5. Imprimir e cancelar.** No visualizador, clique em **Imprimir**.

**Resultado esperado:** abre o diálogo de impressão do Windows (se não aparecer, veja os defeitos conhecidos acima). Clique em **Cancelar**: o diálogo fecha e o visualizador não mostra mensagem nenhuma.

**13.6. Imprimir para PDF.** Clique em **Imprimir**, escolha a impressora "Microsoft Print to PDF" e clique em **Imprimir** (ou **OK**). O Windows pede o nome do arquivo (se a janela não aparecer, veja os defeitos conhecidos acima): salve na pasta Documentos como `ficha-impressa.pdf`.

**Resultado esperado:** o visualizador mostra "Enviado para a impressora.". Abra o `ficha-impressa.pdf` (dois cliques): é a mesma ficha, numa folha inteira. Feche o leitor e clique em **Fechar** no visualizador. Os dois PDFs têm só dados fictícios; apague-os quando quiser.

**Reprovação:** a ficha é de outra reserva, ou falta o código, a UH ou o nome; o documento aparece por extenso; "Não foi possível salvar o arquivo." ou "Não foi possível imprimir."; cancelar grava um arquivo ou mostra uma mensagem; o PDF salvo ou o impresso não abre ou é diferente da ficha da tela.

## 14. Walk-in

Um hóspede sem reserva chega ao balcão para 2 noites. Na Recepção, clique em **Walk-in**, no alto da área.

**Resultado esperado:** abre o diálogo "Walk-in", com a seção "Estadia": "Chegada: dd/mm/aaaa" (a data operacional), os campos "Saída (dd/mm/aaaa)", "Adultos" (com 1) e "Crianças (idades separadas por vírgula)", o "Segmento" ("Lazer" marcado) e o botão "Cotar".

Em **Saída (dd/mm/aaaa)**, digite a data operacional mais 2 dias (por exemplo, com a data operacional 15/11/2026, digite `17/11/2026`). Deixe "Adultos" com 1 e clique em **Cotar**.

**Resultado esperado:** a seção "Ofertas" mostra uma linha por tipo de UH livre nas 2 noites, com o plano e o total, como "Standard · Tarifa balcão · R$ 560,00", cada uma com o botão "Escolher". Num servidor recém-criado são duas, Standard e Luxo: as suítes estão ocupadas ou fora de ordem.

Clique em **Escolher** na oferta Standard.

**Resultado esperado:** a seção "UH" lista as UHs Standard prontas e livres nas 2 noites (num servidor recém-criado, da 201 à 204), cada uma com "Escolher".

Clique em **Escolher** na primeira UH da lista e anote o número. Na seção "Hóspede principal", clique em **Escolher hóspede**. Em **Por nome**, no campo **Nome**, digite `Doze` e clique em **Buscar**.

**Resultado esperado:** aparece "Hóspede Demonstração Doze", com o CPF mascarado e o botão "Escolher". Esse hóspede do seed é o titular das reservas futuras e pendentes do seed, nenhuma delas de hoje: o walk-in com ele vale do mesmo jeito.

Clique em **Escolher** ao lado dele e depois em **Concluir walk-in**.

**Resultado esperado:** o diálogo mostra "Walk-in concluído: reserva R-…, UH 201, …, total R$ 560,00." (com a UH escolhida e o período das 2 noites). Clique em **Fechar**: a aba passa a "Hospedados (9)", com a reserva nova como "Hospedada"; se a contagem não mudar em alguns segundos, clique em **Atualizar**.

**Reprovação:** não há oferta nem UH para 2 noites num servidor recém-criado; o walk-in não conclui, ou a reserva nova não aparece como "Hospedada"; o documento aparece por extenso; uma mensagem com código técnico.

## 15. Troca de UH

O hóspede da UH 103 pede outra UH. Na aba **Hospedados**, clique na linha de "Hóspede Demonstração Cinco" (UH 103) e, no detalhe, em **Trocar UH**.

**Resultado esperado:** abre o diálogo "Trocar UH", com "UH atual: 103", a lista das UHs Standard prontas e livres, cada uma com "Escolher", o "Motivo" ("Pedido do hóspede" marcado, "UH fora de ordem", "Problema na UH" e "Operacional") e a "Tarifa das noites restantes" ("Manter a tarifa" marcado e "Recalcular pela tarifa atual").

Clique em **Escolher** na primeira UH da lista e anote o número. Deixe "Pedido do hóspede" e "Manter a tarifa" marcados e clique em **Trocar UH**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra "Troca feita para a UH nnn. Noites restantes: R$ 320,00 → R$ 320,00 (diferença R$ 0,00).", com a UH escolhida no lugar de nnn. Clique em **Fechar**: o detalhe mostra a UH nova, e o "Histórico" ganha "Troca de UH".

No menu, clique em **Governança**.

**Resultado esperado:** o "Mapa de UHs", com o selo "Ao vivo", mostra a UH 103 como "Suja" (vaga, porque o hóspede saiu dela) e a UH nova como ocupada ("Ocupada · …"). A UH do passo 12 e a do walk-in também aparecem ocupadas. Volte a **Recepção** no menu.

**Reprovação:** a troca falha com uma UH da lista; o mapa não mostra a UH 103 vaga e a nova ocupada; o "Histórico" não registra "Troca de UH"; uma mensagem com código técnico.

## 16. Desfazer o check-in com a aprovação do Gerente

O check-in do passo 12 foi feito por engano. Desfazer um check-in só vale na mesma data operacional e precisa da aprovação de um superior, no próprio balcão. Desfaça só esse check-in: os hospedados do seed ficam como estão (o passo 65 diz por quê).

Na aba **Hospedados**, clique na linha de "Hóspede Demonstração Três" (a UH do passo 12) e, no detalhe, em **Desfazer check-in**.

**Resultado esperado:** abre o diálogo "Desfazer check-in", com "Desfazer o check-in da reserva R-…? A reserva volta a confirmada e a UH fica vaga.", a linha "A caução e o early lançados ficam na conta: libere e estorne pela conta da reserva." e os botões "Fechar" e "Desfazer".

Clique em **Desfazer**.

**Resultado esperado:** abre o diálogo "Aprovação de superior", com "Esta ação precisa da aprovação de um superior." e os campos "Login de quem aprova", "PIN" e "Motivo", e os botões "Cancelar" e "Aprovar".

**16.1. Uma tentativa com PIN errado.** Em **Login de quem aprova**, digite `gerente`; em **PIN**, um PIN diferente do item 5 da folha, com 4 a 8 dígitos; em **Motivo**, digite `Check-in feito por engano`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo continua aberto e mostra, em vermelho, "Login ou senha do aprovador incorretos."; o campo "PIN" fica vazio e nada muda na reserva. Essa tentativa gasta uma tentativa do `gerente`: a partir da 3ª falha seguida, as aprovações dele ficam bloqueadas por um tempo (de 1 minuto a 1 hora). Não erre de novo.

**16.2. A aprovação do Gerente.** Em **Login de quem aprova**, digite `gerente` (se o campo ainda o mostra, deixe como está); em **PIN**, o PIN do Gerente (item 5 da folha); o **Motivo** continua o mesmo. Clique em **Aprovar**.

**Resultado esperado:** o diálogo de aprovação fecha e o "Desfazer check-in" mostra "Check-in desfeito.". Clique em **Fechar**: o detalhe volta a "Confirmada" (a UH do passo 12 continua alocada à reserva, agora vaga), e o "Histórico" ganha "Check-in desfeito", com "Situação: Hospedada → Confirmada". A aba volta a "Hospedados (8)"; se não mudar em alguns segundos, clique em **Atualizar**.

**Reprovação:** o desfazer conclui sem a aprovação, ou com o PIN errado; o PIN aparece na tela ou numa mensagem; a mensagem do PIN errado mostra um código técnico; a reserva continua "Hospedada" depois de "Check-in desfeito.".

## 17. Recados

Clique na aba **Recados**.

**Resultado esperado:**

- No alto, o botão "Novo recado" e os filtros: "Todos os setores" e um por setor (entre eles "Recepção", "Governança" e "Manutenção"), "Situação" ("Abertos" marcado, "Resolvidos" e "Todos") e "Vencimento" ("Todos" e "Hoje").
- A tabela, com as colunas "Vencimento", "Setor", "Vínculo", "Recado", "Responsável" e "Situação", mostra os três recados de exemplo do seed, todos "Aberto" e vencendo na data operacional, cada um com os botões "Resolver" e "Editar":
  - Governança, vínculo "UH 101": "Trocar o enxoval extra da UH antes da chegada.";
  - Manutenção, vínculo "Reserva R-…" (a de "Hóspede Demonstração Cinco"): "Verificar o ar-condicionado, reclamação do hóspede.";
  - Recepção, vínculo "Reserva R-…" (a de "Hóspede Demonstração Um"): "Confirmar o horário de chegada por telefone.".

Não resolva nem edite os recados do seed: o passo 65 conta com eles. Os passos abaixo só mexem nos recados que você criar.

**17.1. Um recado no detalhe da reserva.** Na aba **Chegadas**, clique na linha de "Hóspede Demonstração Três" (a reserva do passo 16). No detalhe, desça até a seção "Recados" e clique em **Novo recado**.

**Resultado esperado:** abre o formulário "Novo recado", com "Reserva R-…" (o código da reserva), o "Setor", o "Vencimento" já com a data operacional, o campo "Recado" e o aviso "Não escreva dados pessoais do hóspede no recado.".

Escolha o setor **Recepção**, em **Recado** digite `Teste do roteiro: recado no detalhe.` e clique em **Salvar**.

**Resultado esperado:** o formulário fecha, e a seção "Recados" do detalhe mostra o recado novo, "Aberto", com "Resolver" e "Editar". Na aba **Recados** ele também aparece, com o vínculo "Reserva R-…".

**17.2. Um recado na aba.** Na aba **Recados**, clique em **Novo recado**.

**Resultado esperado:** abre o formulário "Novo recado", agora com a escolha da UH (um botão por UH), o "Setor", o "Vencimento" e o "Recado".

Escolha a UH **102**, o setor **Governança**, em **Recado** digite `Teste do roteiro: recado na aba.` e clique em **Salvar**.

**Resultado esperado:** o formulário fecha e a tabela mostra o recado novo, com o vínculo "UH 102", o setor "Governança" e a situação "Aberto".

**17.3. Resolver um recado criado por você.** Na aba **Recados**, na linha "Teste do roteiro: recado no detalhe.", clique em **Resolver**.

**Resultado esperado:** a linha sai da lista dos abertos. Clique no filtro **Resolvidos**: ela aparece lá, como "Resolvido", sem "Resolver" nem "Editar". Clique em **Abertos** para voltar.

**Aviso: a Recepcionista sem a consulta de setores.** O seed dá ao usuário `recepcao`, além do perfil padrão de Recepcionista, o perfil "Consulta de setores (demo)", que deixa ler os setores do hotel. Uma Recepcionista só com o perfil padrão não vê o botão "Novo recado" e, no lugar dele, a aba mostra `Sem permissão para ver os setores. Peça ao administrador a permissão "Consultar setores, colaboradores e turnos".` Para esse perfil, isso é o esperado; nesta demo, a mensagem não aparece.

**Reprovação:** a aba não mostra os três recados do seed; o recado criado não aparece no detalhe ou na aba; resolver não muda a situação; a mensagem de falta de permissão aparece para a Recepcionista desta demo; uma mensagem com código técnico.

## 18. Edição concorrente de um recado em dois apps

Dois apps abertos ao mesmo tempo alteram o mesmo recado: o que salva depois não grava por cima, sem antes conferir. A segunda janela entra com o Gerente, porque o mesmo usuário entrando de novo no mesmo computador encerra a sessão da primeira janela.

**18.1. Abrir o segundo app.** Deixe a primeira janela do app aberta, como está. Abra um novo Windows PowerShell e entre na pasta:

```powershell
Set-Location C:\zeny-demo
```

**Resultado esperado:** o prompt passa a mostrar `PS C:\zeny-demo>`.

Nesse PowerShell, rode o comando de abrir o app do passo 6: copie a linha do bloco do passo 6, com as aspas, e cole aqui.

**Resultado esperado:** abre uma segunda janela "Zeny Hotel Manager", na tela "Entrar no Zeny Hotel Manager", com o servidor `http://localhost:8088` já preenchido. A primeira janela continua como estava, e este segundo PowerShell fica ocupado enquanto a janela nova estiver aberta.

Na segunda janela, entre como Gerente. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha). Clique em **Entrar**, depois em **Recepção** no menu e na aba **Recados**.

**Resultado esperado:** a mesma lista do passo 17, com "Teste do roteiro: recado na aba." aberto.

**18.2. A primeira janela começa a editar.** Na primeira janela (a da Recepcionista), na aba **Recados**, na linha "Teste do roteiro: recado na aba.", clique em **Editar**. No formulário, troque o texto do campo "Recado" por `Teste do roteiro: alterado na janela 1.` e **não salve** ainda.

**Resultado esperado:** o formulário "Editar recado" mostra "UH 102", o setor, o vencimento e o texto novo, ainda sem salvar.

**18.3. A segunda janela salva antes.** Na segunda janela (a do Gerente), na mesma linha, clique em **Editar**, troque o texto por `Teste do roteiro: alterado pelo Gerente.` e clique em **Salvar**.

**Resultado esperado:** o formulário da segunda janela fecha, e a linha passa a mostrar "Teste do roteiro: alterado pelo Gerente.".

**18.4. A primeira janela tenta salvar.** Volte à primeira janela e clique em **Salvar** no formulário que ficou aberto.

**Resultado esperado:** o formulário continua aberto e mostra "Alguém alterou este recado. Confira e salve de novo.", e o campo "Recado" passa a mostrar o texto que o Gerente salvou. Nada foi gravado por cima da mudança do Gerente. Confira e clique em **Salvar** de novo: o formulário fecha e a linha mostra o texto conferido.

Na segunda janela, clique em **Sair** e feche-a; o segundo PowerShell volta ao prompt, e você pode fechá-lo.

**Reprovação:** o primeiro "Salvar" grava por cima da mudança do Gerente, sem a mensagem; a mensagem aparece com um código técnico; a primeira janela mostra "Sua sessão foi encerrada. Entre novamente." com o Gerente na segunda.

## 19. Buscar reservas

Do passo 19 ao 26, a Recepcionista trabalha na área Reservas, na primeira janela do app (a que ficou aberta no passo 18). As datas destes passos contam a partir da data operacional, a do topo da tela: "mais 30 dias" é a data operacional mais 30 dias. Os exemplos usam a data operacional 15/11/2026; use as do seu dia.

No menu, clique em **Reservas**.

**Resultado esperado:**

- No alto da área: "Reservas" e "Data operacional: dd/mm/aaaa"; embaixo, as abas "Busca", "Disponibilidade e cotação" e "Pendências", com "Busca" aberta.
- Os filtros: "Número", "Nome do titular ou hóspede", "De" (já com a data operacional), "Até" (já com a data operacional mais 30 dias), uma escolha por situação ("Pré-reserva", "Confirmada", "Hospedada", "Saída registrada", "Cancelada" e "Não compareceu", nenhuma marcada) e o botão "Buscar".
- Embaixo deles, a busca por documento: os tipos ("CPF" marcado), o campo "Número do documento" e o botão "Buscar por documento".
- A tabela, com as colunas "Reserva", "Titular", "UH", "Tipo", "Chegada", "Saída", "Hóspedes" e "Situação", já com as reservas que tocam o período do "De" ao "Até".

**19.1. Filtrar por período e por situação.** Em **De**, apague a data e digite a data operacional; em **Até**, também a data operacional (por exemplo, `15/11/2026` nos dois). Clique na situação **Hospedada** e em **Buscar**.

**Resultado esperado:** a tabela mostra só reservas hospedadas: a situação de toda linha começa por "Hospedada", e algumas trazem um alerta depois, separado por " · " (por exemplo, "Hospedada · Day use"); isso não é reprovação. Elas são as mesmas da aba "Hospedados" da Recepção: o mesmo número de linhas e os mesmos titulares, inclusive "Hóspede Demonstração Cinco" na UH nova do passo 15 e "Hóspede Demonstração Doze", do walk-in do passo 14.

Clique de novo em **Hospedada**, para desmarcar. Nenhuma situação pode ficar marcada para o 19.2: a busca por documento também filtra pelas situações marcadas.

**19.2. Buscar pelo documento.** Na linha da busca por documento, com **CPF** marcado, digite em **Número do documento** o CPF fictício do "Hóspede Demonstração Doze", criado pelo seed: `20260011207`. Clique em **Buscar por documento**.

**Resultado esperado:** o campo "Número do documento" fica vazio, aparece a linha "Reservas do documento CPF ***1207" (só os quatro últimos dígitos) e a tabela mostra seis reservas, todas de "Hóspede Demonstração Doze", em ordem de chegada:

| Situação | Tipo | Chegada | Saída | O que é |
|---|---|---|---|---|
| Hospedada | Standard | a data operacional | mais 2 dias | o walk-in do passo 14 |
| Confirmada | Luxo | mais 5 dias | mais 7 dias | do seed, na UH 208 |
| Pré-reserva | Standard | mais 10 dias | mais 12 dias | do seed |
| Confirmada | Standard | mais 14 dias | mais 17 dias | do seed |
| Confirmada | Luxo | mais 21 dias | mais 23 dias | do seed |
| Cancelada | Standard | mais 28 dias | mais 30 dias | do seed, cancelada sem multa |

A busca por documento não usa o período: as reservas do seed aparecem mesmo fora do "De" e do "Até". Elas são as que não apareciam na saída do seed, no passo 5. A linha "Pré-reserva" só aparece numa demo recriada no dia (o aviso do passo 0): a pré-reserva do seed vence 48 h depois de criada.

**19.3. Abrir uma reserva.** Clique na linha da reserva "Cancelada" (chegada na data operacional mais 28 dias; no exemplo, 13/12/2026).

**Resultado esperado:** abre à direita o detalhe da reserva: o código (`R-` seguido do ano e de um número) e a situação "Cancelada"; "Titular", "Hóspede Demonstração Doze"; "Documento", o CPF mascarado; "Período", da chegada à saída, com "2 noites"; "Tipo", Standard; e as seções "Alocações" e "Histórico". No alto do detalhe, o botão "Reativar", que fica para o passo 25. Clique em **Fechar** no detalhe.

**Reprovação:** os 11 dígitos do CPF aparecem em algum lugar da tela; a busca por documento não acha as seis reservas ou acha reserva de outro titular; o filtro "Hospedada" mostra linha cuja situação não começa por "Hospedada" (um alerta depois de " · " é normal) ou deixa de fora um hospedado da Recepção; um UUID ou um código técnico na tela. Se a reserva com chegada mais 28 dias aparecer como "Confirmada", e não como "Cancelada", o seed foi interrompido no meio: veja "Rodar o seed de novo depois da demo", no passo 65.

## 20. Disponibilidade e cotação

Clique na aba **Disponibilidade e cotação**.

**Resultado esperado:**

- No alto, os botões "Anterior", "Próximo" e "Recarregar".
- O calendário: uma linha por tipo de UH ("Luxo", "Standard" e "Suíte") e 30 colunas, da data operacional em diante, cada uma com o dia da semana e a data (como "dom 15/11"). Cada célula mostra quantas UHs do tipo estão disponíveis no dia. Os números de hoje já contam o que os passos 11 a 18 fizeram: não precisam bater com um valor fixo.
- Embaixo do calendário, a cotação: os campos "Chegada", "Saída", "Adultos" (com 2) e "Idades das crianças" e o botão "Cotar".

Clique na célula de hoje da linha **Standard**.

**Resultado esperado:** abaixo do calendário aparecem "Standard", a data operacional, a linha "Total … · Vendidas … · Bloqueadas … · Fora de ordem … · Limite de overbooking … · Disponíveis …", com o mesmo número da célula em "Disponíveis", e o botão "Cotar a partir deste dia".

**20.1. Uma cotação que não cabe.** Na cotação, em **Chegada**, digite a data operacional mais 30 dias (no exemplo, `15/12/2026`); em **Saída**, a data operacional mais 33 dias (`18/12/2026`). Em **Adultos**, troque o 2 por `4`. Clique em **Cotar**.

**Resultado esperado:** aparece a seção "Indisponíveis", com duas linhas que começam por "Standard ·" e uma que começa por "Luxo ·", cada uma com o motivo em português: o tipo de UH recebe até 3 adultos. Uma das linhas Standard é "Standard · GARANTIDA" (o plano com garantia por cartão que o seed vende só no site, mostrado pelo código), que traz também o motivo "O plano não é vendido neste canal.": isso é o esperado, não é reprovação. Nenhum código em maiúsculas com sublinhado. A Suíte pode aparecer como oferta, acima da seção.

**20.2. A cotação de 3 noites para 2 adultos.** Em **Adultos**, volte a `2`, com as mesmas datas, e clique em **Cotar**.

**Resultado esperado:** uma oferta por tipo de UH e plano à venda nessas datas, entre elas "Standard · Tarifa balcão · Café da manhã". Cada oferta mostra as UHs disponíveis ("… UHs disponíveis"), o "Total R$ …" e uma linha por noite, três ao todo, com o dia e o valor em reais (como "15/12 R$ …"), e o botão "Reservar". A seção "Indisponíveis" também aparece, com a linha "Standard · GARANTIDA" (o plano com garantia por cartão que o seed vende só no site, mostrado pelo código) e o motivo "O plano não é vendido neste canal.": isso é o esperado, não é reprovação. Deixe esta cotação na tela: o passo 21 começa por ela.

**Reprovação:** o calendário não tem os três tipos ou as 30 datas; uma célula vazia ou com erro; a cotação de 4 adultos não mostra "Indisponíveis" para a Standard e a Luxo, ou mostra o motivo com um código técnico; a cotação de 2 adultos não tem a oferta Standard, o total ou as três noites; uma mensagem de erro no lugar do resultado.

## 21. Nova reserva

Um hóspede no balcão reserva 3 noites. Na cotação do 20.2, clique em **Reservar** na oferta "Standard · Tarifa balcão · Café da manhã".

**Resultado esperado:** abre o diálogo "Nova reserva", com o resumo da oferta ("Standard · Tarifa balcão · Café da manhã", o período da chegada à saída, "3 noites", e o mesmo "Total R$ …" da oferta) e as seções "Titular" ("Escolha o titular"), "Origem" ("Balcão" marcado), "Segmento" ("Lazer" marcado), os campos "Pedidos especiais" e "Diária negociada (opcional)" e os botões "Cancelar" e "Criar reserva".

Na seção "Titular", em **Por nome**, no campo **Nome**, digite `Um` e clique em **Buscar**.

**Resultado esperado:** aparece "Hóspede Demonstração Um", com o CPF mascarado e o botão "Escolher".

Clique em **Escolher**. Deixe a origem, o segmento e os outros campos como estão e clique em **Criar reserva**.

**Resultado esperado:** o diálogo mostra "Reserva R-… criada.", a situação "Confirmada", o período, o "Total R$ …" (o mesmo da oferta) e os termos de cancelamento, "Cancelamento sem multa até 24 h antes do check-in; depois, multa de 1 diária(s).", e os botões "Fechar" e "Ver confirmação". **Anote o código da reserva**: é a "reserva do passo 21", que o passo 23 altera.

Clique em **Ver confirmação**.

**Resultado esperado:** o diálogo da nova reserva fecha e abre o visualizador "Confirmação da reserva — R-…" (o código anotado), com "Página 1 de N", os botões "Salvar como…", "Imprimir" e "Fechar" e, na página, o código da reserva, as datas de chegada e de saída e o total. Clique em **Fechar**.

**Reprovação:** a criação falha com a oferta da cotação; a reserva nasce em outra situação que não "Confirmada"; o total da reserva é diferente do da oferta; o diálogo pede aprovação de superior sem diária negociada; a confirmação não abre ou é de outra reserva; o documento do titular aparece por extenso; uma mensagem com código técnico.

## 22. Desconto com a aprovação do Gerente

A Recepcionista combina com o hóspede uma diária de R$ 1,00, abaixo do que ela pode dar sozinha. Na aba **Disponibilidade e cotação**, em **Chegada**, digite a data operacional mais 35 dias (no exemplo, `20/12/2026`); em **Saída**, mais 36 dias (`21/12/2026`); deixe **Adultos** com 2 e clique em **Cotar**. Clique em **Reservar** na oferta "Standard · Tarifa balcão · Café da manhã".

**Resultado esperado:** abre o diálogo "Nova reserva", com o período de "1 noite".

Escolha o titular como no passo 21: em **Por nome**, no campo **Nome**, digite `Um`, clique em **Buscar** e em **Escolher** ao lado de "Hóspede Demonstração Um". Em **Diária negociada (opcional)**, digite `1,00`. Clique em **Criar reserva**.

**Resultado esperado:** abre, sobre a nova reserva, o diálogo "Aprovação de superior", com os campos "Login de quem aprova", "PIN" e "Motivo" e os botões "Cancelar" e "Aprovar". A reserva ainda não foi criada.

Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha), o mesmo do passo 16; em **Motivo**, digite `Diária negociada com o hóspede`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo de aprovação fecha e a nova reserva mostra "Reserva R-… criada.", com a situação "Confirmada". Clique em **Fechar**.

Confira que ela foi criada uma vez só. Na aba **Busca**, apague o **Número**, deixe as situações desmarcadas, em **Nome do titular ou hóspede** digite `Um`, em **De** a data operacional mais 35 dias e em **Até** mais 36 dias, e clique em **Buscar**.

**Resultado esperado:** uma linha só: a reserva criada agora, de "Hóspede Demonstração Um", "Confirmada", com a chegada e a saída digitadas.

**Reprovação:** a reserva com a diária de R$ 1,00 é criada sem pedir a aprovação; a aprovação com o PIN do Gerente é recusada; o PIN aparece na tela ou numa mensagem; a busca mostra duas reservas novas no período, ou nenhuma; uma mensagem com código técnico.

## 23. Alterar uma reserva e estender um hospedado

**23.1. Alterar a reserva do passo 21.** O hóspede do passo 21 quer sair um dia depois. Na aba **Busca**, apague o **Nome do titular ou hóspede**, o **De** e o **Até**, deixe as situações desmarcadas, digite em **Número** o código anotado no passo 21 e clique em **Buscar**. Clique na linha e, no detalhe, em **Alterar**.

**Resultado esperado:** abre o diálogo "Alterar reserva R-…" (o código anotado), com os campos "Chegada", "Saída", "Adultos" e "Idades das crianças" já com os dados da reserva, o botão "Ver opções", o "Segmento", os "Pedidos especiais" e os botões "Fechar" e "Salvar alteração".

Em **Saída**, troque a data pela data operacional mais 34 dias (no exemplo, `19/12/2026`) e clique em **Salvar alteração**.

**Resultado esperado:** o diálogo mostra "Reserva R-… alterada. Novo total: R$ ….", com o total calculado pelo servidor para as 4 noites, maior que o do passo 21. Clique em **Fechar**: o detalhe mostra o "Período" com "4 noites" e o "Total" novo, e o "Histórico" ganha a linha "Reserva alterada".

**23.2. Estender um hospedado.** O hóspede da UH 104, que os passos 11 a 18 não tocaram, pede mais um dia. Na aba **Busca**, apague o **Número**, digite em **De** e em **Até** a data operacional, clique na situação **Hospedada** e em **Buscar**. Clique na linha de "Hóspede Demonstração Seis" (UH 104) e, no detalhe, em **Alterar**.

**Resultado esperado:** abre o diálogo "Alterar reserva R-…", com "Hóspede em casa: só a saída, o segmento, os pedidos e a hora prevista de chegada podem mudar.", a "Chegada" travada e a "Saída" na data operacional mais 2 dias.

Em **Saída**, troque a data pela data operacional mais 3 dias (no exemplo, `18/11/2026`) e clique em **Salvar alteração**.

**Resultado esperado:** o diálogo mostra "Reserva R-… alterada. Novo total: R$ ….". Clique em **Fechar**: o detalhe continua "Hospedada", na UH 104, com o "Período" até a saída nova, e o "Histórico" ganha a linha "Reserva alterada", com "Alterou:" citando a saída.

Clique de novo em **Hospedada**, para desmarcar.

**Reprovação:** a alteração falha numa data livre; o total novo não muda com a noite a mais; o detalhe ou o histórico não mostram a saída nova; o hospedado deixa de estar "Hospedada" ou muda de UH; a chegada do hospedado pode ser editada; uma mensagem com código técnico.

## 24. Cancelar com a multa

Uma reserva para hoje, cancelada no mesmo dia, cai dentro do prazo da política: o cancelamento cobra a multa. Este passo cria essa reserva e a cancela.

**24.1. Criar a reserva de hoje.** Na aba **Disponibilidade e cotação**, em **Chegada**, digite a data operacional (no exemplo, `15/11/2026`); em **Saída**, mais 1 dia (`16/11/2026`); deixe **Adultos** com 2 e clique em **Cotar**. Clique em **Reservar** na oferta "Standard · Tarifa balcão · Café da manhã", escolha o titular como no passo 21 (`Um`, **Buscar**, **Escolher**) e clique em **Criar reserva**.

**Resultado esperado:** "Reserva R-… criada.", com a situação "Confirmada". **Anote o código** e clique em **Fechar**.

**24.2. Cancelar.** Na aba **Busca**, apague o **De** e o **Até**, deixe as situações desmarcadas, digite em **Número** o código anotado no 24.1 e clique em **Buscar**. Clique na linha e, no detalhe, em **Cancelar reserva**.

**Resultado esperado:** abre o diálogo "Cancelar a reserva R-…", que mostra, antes de cancelar, os termos da política: "Cancelamento sem multa até 24 h antes do check-in; depois, multa de 1 diária(s)." e "A multa é lançada na conta da reserva conforme o prazo da política.". Embaixo, o "Motivo" ("Pedido do hóspede" marcado, "Decisão do hotel", "Reserva duplicada", "Sem garantia" e "Outro motivo"), o campo "Observação", a caixa "Isentar a multa (pode pedir a aprovação de um superior)", desmarcada, e os botões "Voltar" e "Cancelar reserva".

Deixe "Pedido do hóspede" marcado e a caixa desmarcada e clique em **Cancelar reserva**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra "Reserva R-… cancelada. Multa lançada na conta: R$ …." (o valor da multa, maior que zero, calculado pelo servidor). Clique em **Fechar**: o detalhe passa a "Cancelada".

**Reprovação:** o diálogo não mostra os termos antes de cancelar; o cancelamento conclui sem multa, ou com a multa isenta sem marcar a caixa; a reserva continua "Confirmada" depois de "cancelada"; uma mensagem com código técnico.

## 25. Reativar com a aprovação do Gerente

O hóspede da reserva cancelada do seed (a do 19.3) desistiu de cancelar. Na aba **Busca**, apague o **Número**, digite em **De** a data operacional mais 28 dias (no exemplo, `13/12/2026`) e em **Até** mais 30 dias (`15/12/2026`), clique na situação **Cancelada** e em **Buscar**.

**Resultado esperado:** a linha da reserva "Cancelada" de "Hóspede Demonstração Doze", com a chegada na data operacional mais 28 dias.

Clique na linha e, no detalhe, em **Reativar**.

**Resultado esperado:** abre o diálogo "Reativar reserva", com "Reativar a reserva R-…? Ela volta a Confirmada, com o preço que tinha. A ação pode pedir a aprovação de um superior." e os botões "Fechar" e "Reativar".

Clique em **Reativar**, no pé do diálogo.

**Resultado esperado:** abre o diálogo "Aprovação de superior", com os campos "Login de quem aprova", "PIN" e "Motivo": a Recepcionista não reativa sozinha.

Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `O hóspede desistiu de cancelar`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo de aprovação fecha e o diálogo "Reativar reserva" mostra "Reserva R-… reativada.". Clique em **Fechar**: o detalhe passa a "Confirmada". Clique de novo em **Cancelada**, para desmarcar.

**Reprovação:** a reativação conclui sem pedir a aprovação; a aprovação com o PIN do Gerente é recusada; o PIN aparece na tela ou numa mensagem; a reserva continua "Cancelada" depois de "reativada"; uma mensagem com código técnico.

## 26. Pendências

Clique na aba **Pendências**.

**Resultado esperado:** as quatro listas, uma por botão: "Garantias pendentes" (aberta), "Depósitos em falta", "No-shows previstos" e "Realocação necessária", o botão "Atualizar" e a tabela da lista aberta, com as colunas "Reserva", "Titular", "Período", "Situação" e "Prazo". Clique em cada uma e confira o que a demo do dia tem:

- **Garantias pendentes:** a pré-reserva do seed, de "Hóspede Demonstração Doze" (chegada na data operacional mais 10 dias), com a situação "Pré-reserva · Cartão" e, em "Prazo", a data e a hora do vencimento. A pré-reserva vence 48 h depois de criada pelo seed: numa demo recriada no dia, ela está aqui.
- **Depósitos em falta:** vazia, com "Nenhum depósito em falta.". A lista é das reservas com garantia por depósito que ainda não receberam o depósito; a demo não tem nenhuma, e o registro do depósito na conta da reserva só chega no M4.
- **No-shows previstos:** as chegadas de hoje que continuam "Confirmada", sem check-in: as do passo 11 que não fizeram check-in, inclusive a de "Hóspede Demonstração Três", que voltou a confirmada no passo 16. A reserva cancelada no passo 24 não entra. A lista existe só enquanto essas chegadas não fazem check-in: às 03:00 o servidor as marca como "Não compareceu" (o aviso do passo 0).
- **Realocação necessária:** a reserva do seed na UH 208 (a Luxo de "Hóspede Demonstração Doze" no 19.2), achada pelo "Período", da data operacional mais 5 dias à data operacional mais 7 dias, com "2 noites", e pela situação "UH 208 fora de ordem na estadia": a UH alocada a ela entra em fora de ordem nesses dias. Nesta lista a coluna "Titular" mostra "—", porque o servidor não manda o titular nela: isso é o esperado, não é reprovação. O servidor marca a reserva alguns segundos depois do seed: se a lista vier vazia, clique em **Atualizar**.

Volte a **Garantias pendentes** e clique na linha da pré-reserva.

**Resultado esperado:** abre à direita o detalhe dela, com a situação "Pré-reserva" e, no alto, o botão "Confirmar reserva".

Clique em **Confirmar reserva**.

**Resultado esperado:** abre o diálogo "Confirmar reserva R-…", com "Garantia exigida: Cartão", a "Garantia" ("Cartão" marcado e "Depósito") e os botões "Fechar" e "Confirmar reserva".

Deixe "Cartão" marcado e clique em **Confirmar reserva**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra "Reserva R-… confirmada." e os botões "Fechar" e "Ver confirmação". Clique em **Fechar**: o detalhe passa a "Confirmada", e a linha dela sai de "Garantias pendentes" (sem outra pré-reserva, a lista mostra "Nenhuma garantia pendente."); se a linha não sair em alguns segundos, clique em **Atualizar**.

**Reprovação:** uma das quatro listas mostra erro; a pré-reserva do seed não está em "Garantias pendentes" numa demo recriada no dia; a reserva do seed na UH 208 não aparece em "Realocação necessária" depois de **Atualizar**; a confirmação com "Cartão" falha, ou a reserva continua em "Garantias pendentes" depois de "confirmada"; uma mensagem com código técnico.

## 27. Abrir o turno de caixa

Do passo 27 ao 39, a Recepcionista trabalha nas contas da hospedagem, na primeira janela do app. Receber, reembolsar e capturar uma caução pedem um turno de caixa aberto: este passo abre o turno, e o passo 39 o fecha.

No menu, clique em **Contas e caixa**.

**Resultado esperado:** as abas "Caixa", "Contas" e "Cauções a vencer", com "Caixa" aberta. Nela, "Turno de caixa" e, como a Recepcionista ainda não tem turno, a seção "Abrir turno": o "Ponto de caixa", com o ponto Recepção que o seed criou, o campo "Fundo de troco" e o botão "Abrir turno".

Clique no ponto **Recepção**. Em **Fundo de troco**, digite `100,00` e clique em **Abrir turno**.

**Resultado esperado:** a aba mostra o turno aberto: "Turno …" (o número do turno, como `CX-2026-000001`), "Ponto de caixa: …" (Recepção), "Aberto em: …", "Fundo de troco: R$ …" (R$ 100,00), a seção "Movimentos", com "Nenhum movimento no turno.", e os botões "Sangria", "Suprimento" e "Fechar turno". No topo, o indicador do caixa passa de "Sem turno aberto" a "Turno … aberto · …", com o número do turno e o ponto Recepção.

**Reprovação:** o turno não abre; o indicador do topo continua "Sem turno aberto"; aparece "Seu perfil não opera o caixa." para a Recepcionista; uma mensagem com código técnico.

## 28. A conta com os consumos do seed

O seed lançou dois consumos de exemplo na conta de cada hospedado, com a taxa de serviço de 10% que ele mesmo configurou no hotel (a linha `taxa de serviço` da saída do seed). Os passos 28 a 34 usam a conta de "Hóspede Demonstração Sete" (UH 205), e os passos 32 e 33 também a de "Hóspede Demonstração Oito" (UH 206).

**28.1. Anotar a conta do Hóspede Oito.** No menu, clique em **Recepção** e na aba **Hospedados**. Clique na linha de "Hóspede Demonstração Oito" (UH 206) e, no detalhe, em **Conta**.

**Resultado esperado:** abre o diálogo "Conta da reserva R-…", com o painel da conta: "Conta …" (o número da conta, como `C-2026-000008`), "Dono: …" (Reserva), "Situação: …" (Aberta) e "Saldo: R$ …". **Anote o número da conta**: é a conta do Hóspede Oito, destino da transferência e da divisão no passo 32. Clique em **Fechar** no alto do diálogo.

**28.2. Abrir a conta do Hóspede Sete.** Na aba **Hospedados**, clique na linha de "Hóspede Demonstração Sete" (UH 205) e, no detalhe, em **Conta**.

**Resultado esperado:** o diálogo "Conta da reserva R-…", com:

- o cabeçalho: "Conta …", "Dono: …", "Situação: …" (Aberta), "Saldo: R$ …", "Limite: …" ("Sem limite", nesta demo) e os botões "Pagador e limite" e "Lançar";
- a seção "Lançamentos", com os dois consumos do seed, cada um com o dia, a descrição, o tipo "Lançamento", a quantidade, o valor e o botão "Ações": `Seed M4: Jantar no restaurante`, de R$ 86,50, e `Seed M4: Frigobar`, de R$ 32,00; logo abaixo de cada um, recuada, a linha da taxa de serviço dele: R$ 8,65 e R$ 3,20;
- as seções "Pagamentos" (com o botão "Receber" e "Nenhum pagamento nesta conta."), "Cauções" (com "Registrar caução" e "Nenhuma caução nesta conta.") e "Extrato".

Num servidor recém-criado, o saldo é R$ 130,35, a soma dos dois consumos e das duas taxas (a conta pode ter também as diárias que o servidor já lançou). Deixe este diálogo aberto: os passos 28.3 a 32 trabalham nele.

**28.3. Lançar um consumo.** Clique em **Lançar**.

**Resultado esperado:** abre o diálogo "Lançar na conta", com o "Código de lançamento" (um botão por código), a "Quantidade" (com 1), o "Valor unitário" e a "Descrição (opcional)".

Em **Código de lançamento**, clique no código de Alimentos e bebidas, o mesmo dos consumos do seed. Deixe **Quantidade** com 1; em **Valor unitário**, digite `20,00`; em **Descrição (opcional)**, digite `Roteiro: lanche`. Clique em **Lançar**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, a tabela ganha `Roteiro: lanche`, de R$ 20,00, com a taxa de R$ 2,00 recuada embaixo, e o "Saldo" sobe R$ 22,00.

**Reprovação:** a conta não mostra os consumos `Seed M4: …` do seed, ou um deles sem a taxa de serviço; o lançamento sai sem a taxa; o saldo não muda depois de lançar; um clique duplo em **Lançar** cria dois lançamentos; uma mensagem com código técnico.

## 29. Estornar com a aprovação do Gerente

O lanche do passo 28 foi lançado por engano. Na linha `Roteiro: lanche`, clique em **Ações** e, no menu, em **Estornar**.

**Resultado esperado:** abre o diálogo "Estornar lançamento", com o lançamento (dia, descrição e valor), "O estorno entra como um lançamento novo; o original continua na conta." e o campo "Motivo".

Em **Motivo**, digite `Lançado por engano` e clique em **Estornar**, no pé do diálogo.

**Resultado esperado:** abre o diálogo "Aprovação de superior", com os campos "Login de quem aprova", "PIN" e "Motivo": a Recepcionista não estorna sozinha.

Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Lançamento feito por engano`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo de aprovação e o do estorno fecham. A linha `Roteiro: lanche` continua na conta, agora marcada "Estornado", e a tabela ganha uma linha do tipo "Estorno", de -R$ 20,00, com "Corrige: …" e a descrição do original embaixo. O "Saldo" volta ao valor de antes do passo 28.3.

**Reprovação:** o estorno conclui sem a aprovação; o lançamento original some da tabela; o saldo não volta; o PIN aparece na tela ou numa mensagem; uma mensagem com código técnico.

## 30. Extrato na tela e em PDF

Na seção "Extrato" da conta, com "Interno" marcado, clique em **Ver extrato**.

**Resultado esperado:** aparece o extrato interno, com os lançamentos agrupados por dia, a linha "Débitos: … · Créditos: … · Saldo do dia: …" de cada dia e, no fim, "Total de débitos: R$ …", "Total de créditos: R$ …" e "Saldo da conta: R$ …", com o mesmo valor do "Saldo" do cabeçalho. O extrato interno traz também os estornos do passo 29.

Clique em **Para o hóspede** e em **Ver extrato**.

**Resultado esperado:** o extrato para o hóspede, com o mesmo "Saldo da conta: R$ …". Ele mostra só o que o servidor manda ao hóspede.

Clique em **Extrato em PDF (hóspede)**.

**Resultado esperado:** abre o visualizador do extrato, com o número da conta no título, "Página 1 de N" e os botões "Salvar como…", "Imprimir" e "Fechar". Na página, o número da conta e o mesmo saldo da tela. Clique em **Fechar**.

Clique em **Extrato em PDF (interno)**.

**Resultado esperado:** o visualizador do extrato interno, com o número da conta no título e o mesmo saldo. Clique em **Fechar**. Nenhum arquivo é gravado sem **Salvar como…**.

**Reprovação:** o saldo do extrato ou de um PDF é diferente do "Saldo" do cabeçalho; o PDF não abre ou é de outra conta; um UUID ou um código técnico no extrato.

## 31. Ajustar e remover a taxa

**31.1. Ajustar.** Na linha `Seed M4: Frigobar`, clique em **Ações** e em **Ajustar**.

**Resultado esperado:** abre o diálogo "Ajustar lançamento", com o lançamento, "O ajuste entra como um lançamento novo; o original continua na conta.", o "Valor" e o "Motivo".

Em **Valor**, digite `1,00`; em **Motivo**, digite `Correção do frigobar`. Clique em **Ajustar**, no pé do diálogo.

**Resultado esperado:** abre o diálogo "Aprovação de superior": o ajuste passa do que a Recepcionista pode fazer sozinha. Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Ajuste do frigobar`. Clique em **Aprovar**.

**Resultado esperado:** os diálogos fecham, o painel mostra "Ajuste lançado." e a tabela ganha uma linha do tipo "Ajuste", com "Corrige: …" embaixo. A linha `Seed M4: Frigobar` continua como estava.

**31.2. Remover a taxa.** Na linha da taxa de serviço de R$ 8,65, a recuada sob `Seed M4: Jantar no restaurante`, clique em **Ações** e em **Remover a taxa**. A ação só aparece nas linhas de taxa.

**Resultado esperado:** abre o diálogo "Remover a taxa de serviço", com a linha da taxa e "O servidor registra o motivo: pedido do cliente.".

Clique em **Remover**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, o painel mostra "Taxa de serviço removida." e a tabela ganha o estorno da taxa, de -R$ 8,65, com o motivo do servidor. O consumo `Seed M4: Jantar no restaurante` continua na conta, e o "Saldo" cai R$ 8,65.

**Reprovação:** o ajuste conclui sem a aprovação; o lançamento original some ou muda de valor; "Remover a taxa" aparece numa linha que não é de taxa; a taxa removida não gera o estorno; o PIN aparece na tela ou numa mensagem; uma mensagem com código técnico.

## 32. Transferir e dividir

**32.1. Transferir.** Clique em **Lançar**, escolha o código de Alimentos e bebidas, digite `20,00` em **Valor unitário** e `Roteiro: transferência` em **Descrição (opcional)** e clique em **Lançar**. Na linha nova, clique em **Ações** e em **Transferir**.

**Resultado esperado:** abre o diálogo "Transferir lançamentos", com "Lançamentos (a taxa de serviço vai junto do item)", uma caixa por lançamento (a de `Roteiro: transferência` já marcada), a "Conta de destino", com as contas abertas (número, dono e saldo), e o "Motivo (opcional)".

Deixe só a caixa de `Roteiro: transferência` marcada, clique na conta do Hóspede Oito (o número anotado no 28.1) e clique em **Transferir**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha e o painel mostra "Transferido para a conta …." (o número anotado). O item e a taxa dele saem do saldo desta conta.

**32.2. Dividir.** Lance mais um consumo como no 32.1, com `40,00` em **Valor unitário** e `Roteiro: divisão` em **Descrição (opcional)**. Na linha nova, clique em **Ações** e em **Dividir**.

**Resultado esperado:** abre o diálogo "Dividir lançamento", com o lançamento, "Por percentual" marcado e "Por valor", a primeira parte, "Esta conta (fica)", em percentual, o "Acrescentar conta", com as contas abertas, e o "Motivo (opcional)".

Em **Acrescentar conta**, clique na conta do Hóspede Oito. Digite `50` na parte desta conta e `50` na parte da conta do Hóspede Oito. Clique em **Dividir**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha e o painel mostra "Dividido entre … contas." (2 contas).

Clique em **Fechar** no alto do diálogo da conta. Na aba **Hospedados**, abra a **Conta** do Hóspede Oito (UH 206) e confira: ela tem `Roteiro: transferência`, com a taxa junto, e a metade de `Roteiro: divisão`. Clique em **Fechar** e volte à **Conta** do Hóspede Sete (UH 205), que os passos 33 e 34 usam.

**Reprovação:** a transferência deixa a taxa de serviço para trás; o item transferido não aparece na conta do Hóspede Oito; a divisão não aparece nas duas contas; uma mensagem com código técnico.

## 33. Pagador e limite

Na conta do Hóspede Sete, clique em **Pagador e limite**.

**Resultado esperado:** abre o diálogo "Pagador e limite", com "Pagador atual: …" ("Sem pagador"), a busca "Buscar empresa pelo nome", com o botão "Buscar", e o campo "Limite de crédito".

Em **Buscar empresa pelo nome**, digite `Alfa` e clique em **Buscar**. Clique na empresa que aparece, a empresa fictícia Alfa do seed. Em **Limite de crédito**, digite `50,00`. Clique em **Salvar**.

**Resultado esperado:** o diálogo fecha, o painel mostra "Pagador e limite atualizados." e o cabeçalho passa a "Limite: R$ …" (R$ 50,00). O saldo da conta é maior que o limite.

Clique em **Fechar** no diálogo da conta. No menu, clique em **Contas e caixa** e na aba **Contas**.

**Resultado esperado:** a lista "Contas abertas", uma linha por conta, com o número, o dono e o saldo. A linha da conta do Hóspede Sete traz, embaixo, "Limite excedido".

Clique na linha da conta do Hóspede Sete: a conta abre à direita, a mesma do diálogo. O passo 34 trabalha nela, nesta aba.

**Reprovação:** o limite não é salvo; a conta acima do limite não mostra "Limite excedido"; outra estação alterou a conta e o diálogo grava por cima sem dizer "Os valores foram relidos; confira e salve de novo."; uma mensagem com código técnico.

## 34. Receber e reembolsar com a aprovação do Gerente

**34.1. Receber.** Na seção "Pagamentos" da conta, clique em **Receber**.

**Resultado esperado:** abre o diálogo "Receber pagamento", com a "Forma de pagamento" ("Dinheiro" marcado, "Cartão de crédito", "Cartão de débito", "Pix" e "Transferência bancária"), o "Valor", já com o saldo da conta, a caixa "Depósito (sinal)" e o "Valor entregue (opcional)".

Em **Valor**, troque o sugerido por `50,00`; em **Valor entregue (opcional)**, digite `100,00`. Clique em **Receber**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, o painel mostra "Pagamento registrado." seguido do troco, R$ 50,00, e a seção "Pagamentos" ganha a linha do recebimento, "Recebimento" em "Dinheiro", de R$ 50,00, com o botão "Reembolsar". O "Saldo" cai R$ 50,00.

**34.2. Reembolsar.** Na linha do recebimento, clique em **Reembolsar**.

**Resultado esperado:** abre o diálogo "Reembolsar pagamento", com o recebimento, "Reembolsável: R$ …" (R$ 50,00), o "Valor", já com o reembolsável, e o "Motivo".

Em **Valor**, troque o sugerido por `10,00`; em **Motivo**, digite `Devolução ao hóspede`. Clique em **Reembolsar**, no pé do diálogo.

**Resultado esperado:** abre o diálogo "Aprovação de superior": a Recepcionista não reembolsa sozinha. Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Devolução combinada`. Clique em **Aprovar**.

**Resultado esperado:** os diálogos fecham, o painel mostra "Reembolso registrado." e a linha do recebimento ganha "Reembolsado" com o valor devolvido. O "Saldo" sobe R$ 10,00.

**Reprovação:** o recebimento entra em dobro com um clique duplo; o troco não aparece; o reembolso conclui sem a aprovação; o PIN aparece na tela ou numa mensagem; uma mensagem com código técnico.

## 35. Caução e cauções a vencer

A caução é a pré-autorização do cartão do hóspede. Este passo usa a reserva de "Hóspede Demonstração Dez" (UH 105), um day use que sai hoje: o passo 36 faz o check-out dela.

**35.1. Registrar a caução.** No menu, clique em **Recepção** e na aba **Saídas**. Clique na linha de "Hóspede Demonstração Dez" (UH 105) e, no detalhe, em **Conta**. Na seção "Cauções", clique em **Registrar caução**.

**Resultado esperado:** abre o diálogo "Registrar caução", com o "Valor autorizado", o "Válida até", a "Autorização" e, opcionais, o NSU, a bandeira e os 4 últimos dígitos do cartão.

Em **Valor autorizado**, digite `100,00`; em **Válida até**, a data operacional mais 3 dias (no exemplo, `18/11/2026`); em **Autorização**, digite `ROTEIRO1`. Clique em **Registrar**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, o painel mostra "Caução registrada." e a seção "Cauções" ganha a linha "Ativa", com "Autorizado: R$ …" (R$ 100,00), "Capturado: R$ …", "Capturável: R$ …", "Validade: …" e os botões "Capturar" e "Liberar". Clique em **Fechar** no alto do diálogo da conta.

**35.2. Cauções a vencer.** No menu, clique em **Contas e caixa** e na aba **Cauções a vencer**.

**Resultado esperado:** o campo "Até", já com a data operacional mais 7 dias, o botão "Buscar" e a tabela das cauções que vencem até essa data, com a validade, a situação, o valor e o capturável. A caução do 35.1 está lá, "Ativa", de R$ 100,00, com o botão "Abrir conta".

Clique em **Abrir conta** na linha dela.

**Resultado esperado:** a aba "Contas" abre, com a conta do Hóspede Dez à direita.

**35.3. Capturar parte.** Na linha da caução, clique em **Capturar**.

**Resultado esperado:** abre o diálogo "Capturar caução", com "Capturável: R$ …" (R$ 100,00) e o "Valor".

Em **Valor**, troque o sugerido por `30,00` e clique em **Capturar**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, o painel mostra "Caução capturada." e a linha passa a "Capturada em parte", com R$ 30,00 capturados. A captura entra como pagamento, e o "Saldo" cai R$ 30,00.

**35.4. Liberar a sobra.** Na linha da caução, clique em **Liberar**.

**Resultado esperado:** abre o diálogo "Liberar caução", com "A sobra de R$ … será liberada na maquininha." (R$ 70,00).

Clique em **Liberar**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, o painel mostra "Sobra liberada." e a linha mostra "Liberado: R$ …" (R$ 70,00), sem os botões "Capturar" e "Liberar".

**Reprovação:** a caução não aparece em "Cauções a vencer"; a captura não reduz o saldo; a liberação oferece mais que a sobra; a linha continua com "Capturar" depois da liberação; uma mensagem com código técnico.

## 36. Check-out até o saldo zero

No menu, clique em **Recepção** e na aba **Saídas**. Clique na linha de "Hóspede Demonstração Dez" (UH 105) e, no detalhe, em **Check-out**.

**Resultado esperado:** abre o diálogo "Check-out", com:

- "Pendências": "Nada pendente nas contas e nas cauções." (a caução do passo 35 já foi capturada e liberada; com uma caução ativa, aparece "Caução a capturar ou liberar" e o check-out não conclui);
- conforme a hora, "Late check-out", com a oferta e a caixa "Cobrar o late check-out", desmarcada: deixe-a desmarcada;
- "Saldo devido": a conta do Hóspede Dez, com "Falta receber R$ …" e o botão "Receber R$ …", e embaixo "Total devido: R$ …".

Clique no botão "Receber R$ …".

**Resultado esperado:** abre o diálogo "Receber pagamento", com o "Valor" já com o devido. Clique em **Cartão de débito** e em **Receber**, no pé do diálogo; a bandeira, os dígitos e a autorização são opcionais.

**Resultado esperado:** o diálogo do pagamento fecha e o check-out mostra "Recebido. Conclua o check-out.", com a conta sem saldo devido.

Clique em **Concluir check-out**.

**Resultado esperado:** o diálogo mostra "Check-out concluído.". Clique em **Fechar**: a reserva sai da aba **Hospedados**, que passa a contar 7; se a contagem não mudar em alguns segundos, clique em **Atualizar**.

No menu, clique em **Governança** e na UH 105.

**Resultado esperado:** o ladrilho da UH 105 mostra "Suja", e o painel mostra "Ocupação: …" (Vaga) e "Governança: …" (Suja). Clique em **Fechar**.

**Reprovação:** o check-out conclui com saldo devido ou com uma caução ativa; o pagamento entra em dobro; a UH 105 continua ocupada no mapa; uma mensagem com código técnico.

## 37. Reabrir a conta encerrada

O hóspede do passo 36 volta ao balcão: faltou lançar um consumo. A conta encerrada no check-out só reabre com a aprovação de um superior.

No menu, clique em **Recepção** e na aba **Saídas**. Clique na linha de "Hóspede Demonstração Dez" (UH 105) e, no detalhe, em **Conta**.

**Resultado esperado:** o painel da conta, com "Situação: …" ("Conta encerrada"), sem "Lançar", e o botão "Reabrir conta".

Clique em **Reabrir conta**.

**Resultado esperado:** abre o diálogo "Reabrir conta", com "A conta volta a ficar aberta. O servidor pode pedir a aprovação de um superior." e o campo "Motivo".

Em **Motivo**, digite `Consumo lançado depois da saída` e clique em **Reabrir**.

**Resultado esperado:** abre o diálogo "Aprovação de superior". Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Reabertura para lançar consumo`. Clique em **Aprovar**.

**Resultado esperado:** os diálogos fecham, o painel mostra "Conta reaberta." e a situação volta a "Aberta", com o botão "Lançar". Clique em **Fechar** no diálogo da conta.

**Reprovação:** a conta reabre sem a aprovação; a situação continua "Conta encerrada" depois de "Conta reaberta."; o PIN aparece na tela ou numa mensagem; uma mensagem com código técnico.

## 38. Recancelar com a multa e cancelar com isenção

**38.1. Reativar a reserva cancelada no passo 24.** No menu, clique em **Reservas**. Na aba **Busca**, apague o **De** e o **Até**, deixe as situações desmarcadas, digite em **Número** o código anotado no 24.1 e clique em **Buscar**. Clique na linha, "Cancelada", e, no detalhe, em **Reativar** e em **Reativar**, no pé do diálogo.

**Resultado esperado:** abre o diálogo "Aprovação de superior". Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `O hóspede voltou atrás`. Clique em **Aprovar**.

**Resultado esperado:** "Reserva R-… reativada.". Clique em **Fechar**: o detalhe passa a "Confirmada".

**38.2. Cancelar de novo.** No detalhe, clique em **Cancelar reserva**.

**Resultado esperado:** o diálogo "Cancelar a reserva R-…", com os termos da política e, a mais, "Esta reserva já tem R$ … de multa de cancelamento na conta.", com a multa do passo 24.

Deixe "Pedido do hóspede" marcado e a caixa de isenção desmarcada e clique em **Cancelar reserva**, no pé do diálogo.

**Resultado esperado:** o diálogo mostra "Reserva R-… cancelada." seguido de "Sem multa nova. A conta já tem R$ … de multa de cancelamento anterior.": o segundo cancelamento não cobra a multa outra vez. Clique em **Fechar**: o detalhe passa a "Cancelada".

**38.3. Cancelar com isenção.** Crie uma reserva para hoje como no 24.1 (na aba **Disponibilidade e cotação**, chegada na data operacional e saída mais 1 dia, **Cotar**, **Reservar** na oferta "Standard · Tarifa balcão · Café da manhã", titular `Um`, **Criar reserva**) e anote o código. Busque-a pelo **Número** na aba **Busca**, abra o detalhe e clique em **Cancelar reserva**. Marque a caixa **Isentar a multa (pode pedir a aprovação de um superior)** e clique em **Cancelar reserva**, no pé do diálogo.

**Resultado esperado:** abre o diálogo "Aprovação de superior": a Recepcionista não isenta a multa sozinha. Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Isenção combinada com o hóspede`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo mostra "Reserva R-… cancelada." seguido de "Multa isenta: R$ …." e nenhum lançamento de multa vai à conta. Clique em **Fechar**.

**Reprovação:** o segundo cancelamento cobra a multa outra vez, ou diz "Sem multa." com a multa do passo 24 na conta; a isenção conclui sem a aprovação, ou lança a multa; o PIN aparece na tela ou numa mensagem; uma mensagem com código técnico.

## 39. Fechar o turno às cegas

No menu, clique em **Contas e caixa** e na aba **Caixa**.

**Resultado esperado:** o turno aberto no passo 27. O fechamento é às cegas: a tela não mostra quanto o sistema espera em cada forma de pagamento.

Clique em **Fechar turno**.

**Resultado esperado:** abre o diálogo "Fechar o turno", com "Informe o valor contado de cada forma de pagamento. Deixe vazia a forma que não houve." e um campo por forma de pagamento, todos vazios, sem nenhum valor esperado.

Em **Dinheiro**, digite `100,00` (só o fundo de troco, de propósito) e deixe as outras formas vazias. Clique em **Fechar turno**, no pé do diálogo.

**Resultado esperado:** a aba mostra o "Relatório do turno …", com "Ponto de caixa: …", "Fechado em: …" e, por forma de pagamento, "Esperado: R$ …", "Declarado: R$ …" e "Diferença: R$ …"; no fim, "Total esperado: R$ …", "Total declarado: R$ …", "Diferença total: R$ …" e "O fechamento tem diferença.": o dinheiro recebido no passo 34 e o cartão do passo 36 não foram declarados. No topo, o indicador volta a "Sem turno aberto". Clique em **Fechar relatório**.

**Reprovação:** o diálogo de fechamento mostra um valor esperado antes de fechar; o relatório não mostra a diferença; o indicador do topo continua com o turno aberto; uma mensagem com código técnico.

## 40. Buscar e abrir o perfil do hóspede

Do passo 40 ao 47, a demo trabalha na área Hóspedes, na primeira janela do app, com o cadastro dos hóspedes e das empresas. Cada passo diz com que usuário: a Recepcionista nos passos 40 a 43 e na anonimização do passo 46; o Gerente na mesclagem (44), na lista de restrição (45), na exportação e na recusa do passo 46 e nas empresas (47), porque só ele mescla, inclui e retira da lista de restrição, exporta e anonimiza sem aprovação e cadastra empresas. Os passos 40 a 42 usam o "Hóspede Demonstração Onze" (UH 207), que os passos anteriores não tocaram.

Continue como Recepcionista. No menu, clique em **Hóspedes**.

**Resultado esperado:**

- No alto da área, as abas "Hóspedes" e "Empresas", com "Hóspedes" aberta, e o botão "Duplicados" (fica para o passo 44).
- A busca por nome: o campo "Nome" e o botão "Buscar".
- A busca por documento: os tipos ("CPF" marcado), os campos "Número do documento" e "País emissor" e o botão "Buscar por documento".

**40.1. Buscar pelo nome.** Em **Nome**, digite `Onze` e clique em **Buscar**.

**Resultado esperado:** uma linha, "Hóspede Demonstração Onze", com o CPF mascarado: asteriscos no lugar dos primeiros dígitos, nunca o número inteiro.

**40.2. Buscar pelo documento.** Com **CPF** marcado, digite em **Número do documento** o CPF fictício do "Hóspede Demonstração Onze", criado pelo seed: `20260011118`. Clique em **Buscar por documento**.

**Resultado esperado:** a mesma linha, só ela, com o CPF mascarado. Os 11 dígitos não aparecem na lista.

**40.3. Abrir o perfil.** Clique na linha.

**Resultado esperado:** abre, sobre a área, o perfil "Hóspede Demonstração Onze", com as abas "Dados", "Documentos", "Dados FNRH", "Consentimentos", "Anexos" e "Direitos do titular", com "Dados" aberta. Ela mostra uma linha por dado, entre elas "Nome completo", "Nacionalidade", "VIP", com "Não", "Observações", "Empresa" e "Situação", com "Ativo". No pé, os botões "Editar" e "Fechar".

**40.4. Marcar como VIP.** Clique em **Editar**.

**Resultado esperado:** a aba "Dados" vira o formulário, com os campos "Nome completo", "Nome social", "E-mail", "Telefone", "Data de nascimento", "Nacionalidade", "País de residência" e "Observações", a caixa "VIP", desmarcada, e os botões "Cancelar" e "Salvar".

Marque a caixa **VIP** e clique em **Salvar**.

**Resultado esperado:** o formulário volta a ser a leitura, com "Perfil salvo." e a linha "VIP" com "Sim".

**40.5. Editar outro dado e ver o VIP preservado.** Clique em **Editar** de novo. A caixa "VIP" já vem marcada. Em **Observações**, digite `Roteiro: observação do M5.` e clique em **Salvar**.

**Resultado esperado:** "Perfil salvo.", a linha "Observações" com o texto digitado e a linha "VIP" ainda com "Sim": salvar um dado não desfaz o VIP. Clique em **Fechar**: a linha do hóspede na busca passa a mostrar "VIP".

**Reprovação:** a busca por nome ou por documento não acha o hóspede, ou acha outro; o CPF aparece por extenso na lista ou no perfil; o VIP volta a "Não" depois de salvar as observações; "Perfil salvo." não aparece; um UUID ou um código técnico na tela.

## 41. Documentos: revelar, acrescentar e retirar

Continue como Recepcionista. Na busca, abra de novo o perfil do "Hóspede Demonstração Onze" e clique na aba **Documentos**.

**Resultado esperado:** o aviso "Este acesso fica registrado na trilha de auditoria", a linha do CPF, mascarado, com o país emissor, e os botões "Revelar" e "Retirar". Embaixo, "Acrescentar documento", com os tipos, o campo "Número" e o botão "Acrescentar".

**41.1. Revelar o número.** Na linha do CPF, clique em **Revelar**.

**Resultado esperado:** logo abaixo da linha aparece "Número: …", com os 11 dígitos, e o botão passa a "Ocultar".

Clique na aba **Dados** e volte à aba **Documentos**.

**Resultado esperado:** o número sumiu: a linha mostra só o CPF mascarado, de novo com "Revelar".

Clique em **Revelar** outra vez e, com o número na tela, clique em **Fechar** no pé do perfil. Abra o perfil de novo e vá à aba **Documentos**.

**Resultado esperado:** o número sumiu também ao fechar: só o CPF mascarado, com "Revelar".

**41.2. Acrescentar um documento.** Em "Acrescentar documento", clique no tipo **Passaporte**. Em **Número**, digite `ZR2026011`; no campo **País emissor**, que aparece para o passaporte, digite `PT`. Clique em **Acrescentar**.

**Resultado esperado:** a lista ganha a linha do passaporte, com o número mascarado e o país emissor PT, e os campos voltam vazios.

**41.3. Retirar o documento acrescentado.** Na linha do passaporte, clique em **Retirar**.

**Resultado esperado:** abre a confirmação "Retirar documento", que diz que o passaporte será retirado do perfil deste hóspede, com os botões "Retirar" e "Cancelar". Clique em **Retirar**: a linha do passaporte sai da lista, e o CPF continua.

**Reprovação:** o número revelado continua na tela depois de trocar de aba ou de fechar o perfil; o número inteiro aparece em outro lugar (na busca, na lista dos documentos); retirar não pede a confirmação, ou retira o CPF; uma mensagem com código técnico.

## 42. Dados FNRH e consentimentos

Continue como Recepcionista, no perfil do "Hóspede Demonstração Onze".

**42.1. Gravar a raça/cor e a deficiência.** Clique na aba **Dados FNRH**.

**Resultado esperado:** "Nenhum dado sensível gravado", a escolha "Raça/cor" ("Em branco", "Branca", "Preta", "Parda", "Amarela", "Indígena" e "Não declarada"), a escolha "Deficiência", com as opções da FNRH que o servidor manda, o aviso "Gravar substitui os dois valores; o que ficar em branco é apagado." e o botão "Gravar".

Clique em **Parda**, clique numa das opções de "Deficiência" e clique em **Gravar**.

**Resultado esperado:** aparecem "Gravação concluída." e "Dados sensíveis gravados", e as escolhas voltam vazias: a tela diz só que há dados gravados, nunca quais.

**42.2. Conceder o consentimento de restrição alimentar.** Clique na aba **Consentimentos**.

**Resultado esperado:** "Nenhum consentimento registrado." e, embaixo, "Conceder consentimento", com a "Finalidade" ("Marketing" e "Restrições alimentares"), a "Origem" ("Presencial", "Formulário em papel", "Telefone", "E-mail" e "Site") e o botão "Conceder".

Clique em **Restrições alimentares**, em **Presencial** e em **Conceder**.

**Resultado esperado:** aparece a linha de "Restrições alimentares", ativa, com a data e a hora da concessão e a origem "Presencial", e o botão "Revogar".

**42.3. Gravar a restrição alimentar.** Clique na aba **Dados** e em **Editar**. Com o consentimento ativo, o campo "Restrição alimentar" pode ser editado: digite `Roteiro: sem glúten` e clique em **Salvar**.

**Resultado esperado:** "Perfil salvo." e a linha "Restrição alimentar" com o texto digitado.

**42.4. Revogar o consentimento.** Clique na aba **Consentimentos** e, na linha de "Restrições alimentares", em **Revogar**.

**Resultado esperado:** abre o diálogo "Revogar …" (com o nome da finalidade), com o aviso "Revogar apaga as restrições alimentares gravadas.", a "Origem da revogação" e os botões "Revogar" e "Cancelar".

Clique em **Presencial** e em **Revogar**.

**Resultado esperado:** a linha passa a dizer que o consentimento foi revogado, com a data, a hora e a origem, e sem o botão "Revogar". Na aba **Dados**, a linha "Restrição alimentar" volta a "—". Clique em **Fechar** no pé do perfil.

**Reprovação:** a aba Dados FNRH mostra a raça/cor ou a deficiência gravadas; gravar falha com as escolhas da FNRH; o campo "Restrição alimentar" pode ser editado sem o consentimento ativo; a revogação não pede a origem, ou a restrição alimentar continua gravada depois dela; uma mensagem com código técnico.

## 43. Anexos

Continue como Recepcionista. O seed criou o "Hóspede Fictício Restrito", com um anexo de exemplo: a foto de um documento fictício, uma imagem lisa com o texto `DOCUMENTO FICTÍCIO`.

Na busca, em **Nome**, digite `Restrito` e clique em **Buscar**. Clique na linha "Hóspede Fictício Restrito" e, no perfil, na aba **Anexos**. O aviso da lista de restrição, no alto do perfil, fica para o passo 45.

**Resultado esperado:** uma linha que começa por "Foto de documento", com o tamanho e a data e a hora do envio, e os botões "Abrir" e "Retirar". Embaixo, "Enviar arquivo", com a "Finalidade" ("Foto de documento", "Foto de autorização de menor" e "Documento em PDF") e o botão "Enviar arquivo".

**43.1. Abrir o anexo.** Na linha "Foto de documento", clique em **Abrir**.

**Resultado esperado:** abre o visualizador "Foto de documento", com a imagem (o retângulo liso com `DOCUMENTO FICTÍCIO`) e os botões "Salvar como…" e "Fechar".

**43.2. Salvar como…, com o aviso.** O aviso que o app mostra a seguir manda guardar o arquivo só em local protegido, e a pasta Documentos do Windows pode estar no OneDrive, que sincroniza com a nuvem. Por isso, antes, no Explorador de Arquivos, crie a pasta `C:\zeny-demo\documentos-da-demo`: é a pasta Documentos da demo, local, fora de qualquer sincronização, e os passos 43 e 46 guardam os arquivos dela. Volte ao app e clique em **Salvar como…**.

**Resultado esperado:** antes de qualquer janela do Windows, o aviso "O arquivo contém dados pessoais do hóspede. Guarde-o só em local protegido.", com os botões "Cancelar" e "Continuar".

Clique em **Continuar**.

**Resultado esperado:** abre a janela do Windows "Salvar anexo", com o nome `anexo-foto-documento.png` já sugerido, sem nada do hóspede no nome. Escolha a pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`) e clique em **Salvar**: o visualizador mostra "Arquivo salvo.". Clique em **Fechar** no visualizador.

**43.3. Enviar um arquivo.** Em "Enviar arquivo", clique na finalidade **Foto de documento** e no botão **Enviar arquivo**.

**Resultado esperado:** abre a janela do Windows "Enviar arquivo", que mostra só arquivos JPG, JPEG e PNG. O campo do nome do arquivo já vem preenchido com `*.jpg;*.jpeg;*.png`, e é ele que filtra a lista: não apague nem troque esse texto, ou a janela passa a mostrar arquivos de outros tipos.

Na pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`), clique no `anexo-foto-documento.png` salvo no 43.2 (com o filtro, só ele aparece) e clique em **Abrir**.

**Resultado esperado:** aparece "Arquivo enviado." e a lista ganha uma segunda linha "Foto de documento", com a data e a hora de agora.

**43.4. Retirar o anexo enviado.** Na linha nova (a da hora de agora), clique em **Retirar**.

**Resultado esperado:** abre a confirmação "Retirar", com "Retirar o anexo? O arquivo é apagado e não pode ser recuperado." e os botões "Retirar" e "Cancelar". Clique em **Retirar**: a linha sai da lista, e fica só a do seed. Clique em **Fechar** no pé do perfil.

O `anexo-foto-documento.png` da pasta Documentos da demo tem só a imagem fictícia; apague-o quando quiser.

**Reprovação:** a aba não mostra o anexo do seed; a imagem não abre; "Salvar como…" abre a janela do Windows sem o aviso antes; o nome sugerido traz o nome do hóspede; a janela "Enviar arquivo" mostra arquivos de outros tipos; o envio falha com o arquivo PNG; o campo do nome do arquivo da janela "Enviar arquivo" não vem com `*.jpg;*.jpeg;*.png`; "Retirar" não pede a confirmação, ou retira o anexo do seed; uma mensagem com código técnico.

## 44. Duplicados e mesclagem

O seed criou um par de duplicados: o mesmo hóspede cadastrado duas vezes, com o mesmo e-mail, uma com o CPF ("Hóspede Demonstração Duplicado") e outra sem acentos e com um passaporte ("Hospede Demonstracao Duplicado"), que é o titular de uma reserva futura do seed. Só o Gerente mescla.

Atenção: a mesclagem não tem volta. O perfil absorvido fica como unificado para sempre, e rodar o seed de novo não recria o par: para mostrar a mesclagem outra vez, só recriando a demo, como diz o passo 65.

No app, clique em **Sair**. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha). Clique em **Entrar**, depois em **Hóspedes** no menu e em **Duplicados**.

**Resultado esperado:** abre o diálogo "Duplicados", com a linha do par: os dois nomes, cada um com o documento mascarado (o CPF de um, o passaporte do outro), o motivo "Mesmo e-mail" e o botão "Comparar".

**44.1. Comparar.** Clique em **Comparar**.

**Resultado esperado:** os dois perfis lado a lado, uma linha por dado, com "Fica" no alto de uma coluna e "Será absorvido" no da outra; o botão "Trocar o perfil que fica"; a seção "Trazer do perfil absorvido", com uma caixa por dado, todas desmarcadas; "Os campos vazios do perfil que fica recebem os do absorvido, mesmo sem marcar."; e os botões "Voltar à lista", "Mesclar" e "Fechar".

O perfil que fica é o "Hóspede Demonstração Duplicado", o do CPF. Se "Fica" estiver na coluna de "Hospede Demonstracao Duplicado", clique em **Trocar o perfil que fica**. Deixe as caixas desmarcadas.

**44.2. Mesclar.** Clique em **Mesclar**.

**Resultado esperado:** abre a confirmação "Mesclar os perfis?", que diz qual perfil fica e qual será absorvido, cada um com a sua coluna e o documento mascarado, e termina com "O perfil absorvido fica como unificado e não volta.". Os botões "Mesclar" e "Cancelar".

Clique em **Mesclar**.

**Resultado esperado:** aparece "Perfis unificados.", e o par sai da lista, que passa a mostrar "Nenhum par de duplicados.". Clique em **Fechar**.

**44.3. O perfil absorvido.** Na busca, em **Nome**, digite `Duplicado` e clique em **Buscar**.

**Resultado esperado:** duas linhas; a do "Hospede Demonstracao Duplicado" traz a marca "Unificado". Clique nela: o perfil mostra "Este perfil foi unificado a outro e não pode ser alterado." e o botão "Abrir o perfil atual", sem "Editar". Clique em **Fechar**.

**44.4. A reserva no perfil que fica.** A reserva do seed era do perfil absorvido e passa ao que fica. No menu, clique em **Reservas**. Na aba **Busca**, deixe as situações desmarcadas e, na busca por documento, com **CPF** marcado, digite em **Número do documento** o CPF fictício do "Hóspede Demonstração Duplicado": `20260020109`. Clique em **Buscar por documento**.

**Resultado esperado:** aparece "Reservas do documento …", com só os quatro últimos dígitos do CPF, e uma reserva, de "Hóspede Demonstração Duplicado", "Confirmada", Standard, com a chegada na data operacional mais 10 dias e a saída mais 12 dias. O servidor passa a reserva alguns segundos depois da mesclagem: se a tabela vier vazia, espere um pouco e clique em **Buscar por documento** de novo.

**Reprovação:** o par do seed não aparece em "Duplicados"; a mesclagem conclui sem a confirmação; o par continua na lista depois de "Perfis unificados."; o perfil absorvido pode ser editado; a reserva não aparece no CPF do perfil que fica depois de buscar de novo; os 11 dígitos do CPF aparecem na tela; uma mensagem com código técnico.

## 45. Lista de restrição e o perfil a partir da recepção

Continue como Gerente: só ele inclui e retira da lista de restrição.

**45.1. O hóspede restrito do seed.** No menu, clique em **Hóspedes**. Na busca, em **Nome**, digite `Restrito`, clique em **Buscar** e na linha "Hóspede Fictício Restrito".

**Resultado esperado:** no alto do perfil, acima das abas, a seção "Lista de restrição", com o aviso "Hóspede na lista de restrição", seguido do motivo do seed, `Motivo fictício da demonstração: pendência em estadia anterior.`, a linha "Desde …", com a data e a hora da inclusão, e os botões "Trocar o motivo" e "Retirar da lista". Clique em **Fechar**.

**45.2. Incluir com motivo.** Na busca, em **Nome**, digite `Onze`, clique em **Buscar** e abra o perfil do "Hóspede Demonstração Onze".

**Resultado esperado:** a seção "Lista de restrição", sem aviso, com o botão "Incluir na lista de restrição".

Clique em **Incluir na lista de restrição**. Deixe o campo **Motivo** vazio e clique em **Confirmar**.

**Resultado esperado:** "Informe o motivo.", e nada muda: o hóspede continua fora da lista.

Em **Motivo**, digite `Roteiro: teste da lista de restrição.` e clique em **Confirmar**.

**Resultado esperado:** a seção mostra o aviso "Hóspede na lista de restrição", seguido do motivo digitado, a linha "Desde …" e os botões "Trocar o motivo" e "Retirar da lista".

**45.3. Retirar da lista.** Clique em **Retirar da lista**.

**Resultado esperado:** abre a pergunta "Retirar o hóspede da lista de restrição?", com os botões "Retirar" e "Cancelar". Clique em **Retirar**: o aviso some, e volta o botão "Incluir na lista de restrição". Clique em **Fechar** no pé do perfil.

**45.4. O aviso no seletor da nova reserva.** No menu, clique em **Reservas** e na aba **Disponibilidade e cotação**. Em **Chegada**, digite a data operacional mais 40 dias (no exemplo, `25/12/2026`); em **Saída**, mais 41 dias (`26/12/2026`); deixe **Adultos** com 2 e clique em **Cotar**. Clique em **Reservar** na oferta "Standard · Tarifa balcão · Café da manhã".

**Resultado esperado:** abre o diálogo "Nova reserva", com "Escolha o titular".

Na seção "Titular", em **Por nome**, no campo **Nome**, digite `Restrito` e clique em **Buscar**.

**Resultado esperado:** a linha "Hóspede Fictício Restrito", com o CPF mascarado, o aviso "Hóspede na lista de restrição", seguido do motivo do seed, e os botões "Escolher" e "Ver perfil".

Clique em **Ver perfil**.

**Resultado esperado:** o perfil do "Hóspede Fictício Restrito" abre por cima da nova reserva, com o mesmo aviso no alto. Clique em **Fechar** no perfil: a nova reserva continua aberta, como estava. Clique em **Cancelar** na nova reserva: nenhuma reserva é criada.

**45.5. Ver perfil no check-in, com Esc e o clique fora.** No menu, clique em **Recepção** e, na aba **Chegadas**, na linha de "Hóspede Demonstração Quatro" ("Confirmada", sem UH). No detalhe, clique em **Fazer check-in**.

**Resultado esperado:** o diálogo "Check-in", com "Hóspede principal": "Hóspede Demonstração Quatro" e o botão "Trocar hóspede".

Clique em **Trocar hóspede**. Em **Por nome**, no campo **Nome**, digite `Restrito` e clique em **Buscar**. Na linha "Hóspede Fictício Restrito", que traz o aviso da lista de restrição, clique em **Ver perfil**. Não clique em **Escolher**.

**Resultado esperado:** o perfil do "Hóspede Fictício Restrito" abre por cima do check-in.

Com o perfil aberto, tecle Esc.

**Resultado esperado:** fecha só o perfil. O check-in continua aberto, como estava, com "Hóspede Demonstração Quatro" em "Hóspede principal".

Clique de novo em **Ver perfil** e, com o perfil aberto, clique fora dele, numa parte do check-in que aparece por trás (por exemplo, sobre o botão "Fechar" do check-in).

**Resultado esperado:** fecha, no máximo, o perfil; nada do check-in reage ao clique: ele continua aberto, com o mesmo hóspede principal, e nenhum check-in é feito.

Clique em **Fechar** no check-in, sem fazer o check-in.

**Reprovação:** o hóspede restrito do seed não mostra o aviso com o motivo; a inclusão vale com o motivo vazio; a retirada não pede a confirmação; o seletor não mostra o aviso ou não tem "Ver perfil"; o Esc ou o clique fora com o perfil aberto fecham também o check-in ou a nova reserva, trocam o hóspede principal ou fazem o check-in; uma mensagem com código técnico.

## 46. Direitos do titular: exportar e anonimizar

Atenção: a anonimização não tem volta. Saem do perfil o nome, os contatos, os documentos, os anexos e o resto dos dados pessoais. Rodar o seed de novo cria outro "Hóspede Fictício Para Anonimizar", com o mesmo nome, para a demo poder repetir este passo (o passo 65 mostra a linha).

**46.1. Exportar os dados do titular.** Continue como Gerente. No menu, clique em **Hóspedes**. Na busca, em **Nome**, digite `Restrito`, clique em **Buscar**, na linha "Hóspede Fictício Restrito" e, no perfil, na aba **Direitos do titular**.

**Resultado esperado:** os botões "Exportar os dados" e "Anonimizar o perfil".

Clique em **Exportar os dados**.

**Resultado esperado:** antes de qualquer janela do Windows, o aviso "O arquivo traz todos os dados pessoais do hóspede guardados no sistema, inclusive os números dos documentos e os dados sensíveis. Guarde-o só em local protegido e entregue-o apenas ao titular.", com os botões "Cancelar" e "Continuar".

Com o aviso aberto, tecle Esc.

**Resultado esperado:** o aviso fecha, o perfil continua aberto e nenhum arquivo é gravado.

Clique em **Exportar os dados** de novo e em **Continuar**.

**Resultado esperado:** abre a janela do Windows "Salvar os dados do titular", com o nome `dados-do-titular.json` já sugerido. Escolha a pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`, a do 43.2, local e fora de sincronização) e clique em **Salvar**.

**Resultado esperado:** a aba mostra "Dados exportados." seguido de "O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos.": o hóspede tem o anexo do seed, e o arquivo lista o anexo, sem a imagem.

No Explorador de Arquivos, abra a pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`).

**Resultado esperado:** o arquivo `dados-do-titular.json` está lá. Ele tem os dados pessoais (fictícios) do hóspede: não o envie a ninguém e apague-o no fim da demo. Volte ao app e clique em **Fechar** no pé do perfil.

**46.2. A recusa com a estadia em andamento.** Ainda como Gerente, na busca, em **Nome**, digite `Nove`, clique em **Buscar** e abra o perfil do "Hóspede Demonstração Nove" (o hospedado da UH 209). Clique na aba **Direitos do titular** e em **Anonimizar o perfil**. O Gerente anonimiza sem pedir aprovação; com a Recepcionista, a aprovação do Gerente seria gasta antes da recusa.

**Resultado esperado:** o primeiro passo, com o aviso "A anonimização não tem volta. Saem o nome, os contatos, o endereço, a data de nascimento, o gênero, os documentos, os anexos, as preferências, as observações, as restrições alimentares, os dados sensíveis, o vínculo com a empresa e a inclusão na lista de restrição. Ficam os consentimentos, a nacionalidade, o país, a UF, o município e a marca VIP. Vale também para os perfis unificados a este." e os botões "Cancelar" e "Continuar".

Clique em **Continuar**.

**Resultado esperado:** o segundo passo, que pede para digitar a palavra `ANONIMIZAR`, com o campo vazio e os botões "Cancelar" e "Anonimizar definitivamente", este desabilitado.

No campo, digite `ANONIMIZAR` e clique em **Anonimizar definitivamente**.

**Resultado esperado:** o servidor recusa, e a aba mostra "O hóspede tem uma estadia em andamento.". O perfil continua com o nome e os dados, "Ativo". Clique em **Fechar** no pé do perfil.

**46.3. Anonimizar o hóspede do seed, com a aprovação do Gerente.** No app, clique em **Sair**. Em **Login**, digite `recepcao`; em **Senha**, a senha da Recepção (item 3 da folha). Clique em **Entrar** e, no menu, em **Hóspedes**. Na busca, em **Nome**, digite `Anonimizar`, clique em **Buscar** e na linha "Hóspede Fictício Para Anonimizar". No perfil, clique na aba **Direitos do titular** e em **Anonimizar o perfil**.

**Resultado esperado:** o primeiro passo, com o mesmo aviso do 46.2 e os botões "Cancelar" e "Continuar".

Com o primeiro passo aberto, tecle Esc.

**Resultado esperado:** o passo fecha, o perfil continua aberto e nada muda.

Clique em **Anonimizar o perfil** de novo e, com o primeiro passo aberto, clique fora dele.

**Resultado esperado:** o passo fecha, o perfil continua aberto e nada muda.

Clique em **Anonimizar o perfil** de novo e em **Continuar**. Com o segundo passo aberto, tecle Esc.

**Resultado esperado:** o passo fecha, o perfil continua aberto e nada muda.

Clique em **Anonimizar o perfil** de novo e em **Continuar**. No campo do segundo passo, digite `anonimizar`, em minúsculas.

**Resultado esperado:** "Anonimizar definitivamente" continua desabilitado: vale só a palavra exata.

Troque o texto do campo por `ANONIMIZAR` e clique em **Anonimizar definitivamente**.

**Resultado esperado:** abre, por cima do perfil, o diálogo "Aprovação de superior", com os campos "Login de quem aprova", "PIN" e "Motivo": a Recepcionista não anonimiza sozinha.

Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Pedido do titular`. Clique em **Aprovar**.

**Resultado esperado:** o diálogo de aprovação fecha, a aba mostra "Perfil anonimizado." e, no alto do perfil, "Os dados deste hóspede foram anonimizados; o perfil não pode ser alterado.". Na aba **Dados**, a linha "Situação" mostra "Anonimizado", o nome deixa de ser "Hóspede Fictício Para Anonimizar" e não há mais "Editar". Clique em **Fechar** no pé do perfil.

**Reprovação:** a exportação abre a janela do Windows sem o aviso antes; o Esc com o aviso aberto grava um arquivo; o arquivo exportado não aparece na pasta escolhida; a mensagem do fim não fala dos anexos; o hospedado é anonimizado, ou a recusa mostra um código técnico; o Esc ou o clique fora num dos passos anonimizam ou fecham o perfil; "Anonimizar definitivamente" habilita com outra palavra; a anonimização da Recepcionista conclui sem a aprovação; o PIN aparece na tela ou numa mensagem; o perfil anonimizado ainda mostra o nome, o documento ou o anexo.

## 47. Empresas

O CNPJ deste passo, `44.550.004/0001-19`, é fictício: os dígitos verificadores estão certos, mas ele não é de nenhuma empresa real. Só o Gerente cadastra empresas.

No app, clique em **Sair**. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha). Clique em **Entrar**, depois em **Hóspedes** no menu e na aba **Empresas**.

**Resultado esperado:** o botão "Nova empresa", os filtros "Ativas" (marcado), "Desativadas" e "Todas", a busca, com os campos "Nome" e "CNPJ" e o botão "Buscar", e a lista das empresas ativas, com as duas do seed, `Alfa Demonstração` e `Beta Demonstração`, cada uma com o CNPJ e o botão "Editar".

**47.1. Cadastrar com um CNPJ inválido.** Clique em **Nova empresa**.

**Resultado esperado:** abre o diálogo "Nova empresa", com os campos "Razão social", "Nome fantasia", "CNPJ", "Inscrição estadual", "Inscrição municipal", "E-mail", "E-mail de cobrança", "Telefone", "Contato" e "Limite de crédito" e os botões "Cancelar" e "Salvar".

Em **Razão social**, digite `Empresa Fictícia Gama Demonstração Ltda`; em **Nome fantasia**, `Gama Demonstração`; em **CNPJ**, `44.550.004/0001-18` (o último dígito errado, de propósito). Clique em **Salvar**.

**Resultado esperado:** o diálogo continua aberto, com "CNPJ inválido." no campo "CNPJ", e nenhuma empresa é cadastrada.

**47.2. Cadastrar com o CNPJ fictício válido.** Em **CNPJ**, troque o texto por `44.550.004/0001-19` e clique em **Salvar**.

**Resultado esperado:** o diálogo fecha, e a lista mostra `Gama Demonstração`, com o CNPJ `44.550.004/0001-19` e o botão "Editar".

**47.3. Editar.** Na linha de `Gama Demonstração`, clique em **Editar**.

**Resultado esperado:** abre o diálogo "Editar empresa", com os dados cadastrados e os botões "Desativar", "Cancelar" e "Salvar".

Em **Contato**, digite `Roteiro: contato de teste` e clique em **Salvar**. Depois, clique em **Editar** de novo na mesma linha.

**Resultado esperado:** o diálogo mostra o "Contato" salvo. Clique em **Cancelar**.

**47.4. Vincular a empresa a um hóspede.** Clique na aba **Hóspedes**. Na busca, em **Nome**, digite `Onze`, clique em **Buscar** e abra o perfil do "Hóspede Demonstração Onze". Clique em **Editar**.

**Resultado esperado:** no formulário, o campo da empresa com "Sem empresa" e os botões "Escolher empresa" e "Sem empresa".

Clique em **Escolher empresa**. Em **Buscar empresa pelo nome**, digite `Gama` e clique em **Buscar**. Clique em `Gama Demonstração` e em **Salvar**.

**Resultado esperado:** "Perfil salvo." e, na aba "Dados", a linha "Empresa" com `Gama Demonstração`. Clique em **Fechar** no pé do perfil.

**47.5. A empresa ativa como pagadora.** No menu, clique em **Recepção** e na aba **Hospedados**. Clique na linha de "Hóspede Demonstração Seis" (UH 104) e, no detalhe, em **Conta**. Clique em **Pagador e limite**. Em **Buscar empresa pelo nome**, digite `Gama` e clique em **Buscar**.

**Resultado esperado:** `Gama Demonstração` aparece entre as empresas que podem ser pagadoras. Não a escolha: clique em **Voltar** e em **Fechar** no alto do diálogo da conta.

**47.6. Desativar.** No menu, clique em **Hóspedes** e na aba **Empresas**. Na linha de `Gama Demonstração`, clique em **Editar** e em **Desativar**.

**Resultado esperado:** o diálogo pergunta "Desativar a empresa? Ela deixa de aparecer como pagadora e não pode ser vinculada a novos perfis.", com os botões "Desativar" e "Cancelar".

Clique em **Desativar**, logo abaixo da pergunta.

**Resultado esperado:** "Empresa desativada." e, no pé do diálogo, o botão "Reativar" no lugar de "Desativar". Clique em **Cancelar** para fechar o diálogo: com o filtro "Ativas", `Gama Demonstração` sai da lista. Clique no filtro **Desativadas**: ela aparece, marcada "Desativada".

**47.7. A empresa desativada não é pagadora.** Repita o 47.5: a **Conta** do "Hóspede Demonstração Seis" (UH 104), **Pagador e limite**, `Gama` em **Buscar empresa pelo nome** e **Buscar**.

**Resultado esperado:** "Nenhuma empresa ativa encontrada.": a empresa desativada não aparece como pagadora. Clique em **Voltar** e em **Fechar** no alto do diálogo da conta.

**47.8. Reativar.** No menu, clique em **Hóspedes**, na aba **Empresas** e no filtro **Desativadas**. Na linha de `Gama Demonstração`, clique em **Editar** e em **Reativar**.

**Resultado esperado:** "Empresa reativada." e o botão "Desativar" de volta. Clique em **Cancelar** e no filtro **Ativas**: `Gama Demonstração` volta à lista das ativas.

**Reprovação:** o CNPJ com o dígito errado é aceito, ou o erro não aparece no campo "CNPJ"; o CNPJ fictício válido é recusado; a edição não guarda o contato; o vínculo com o hóspede não aparece na aba "Dados"; a empresa desativada aparece como pagadora na conta; a desativação ou a reativação não pedem a confirmação ou não mudam a empresa de filtro; uma mensagem com código técnico.

## 48. Notificações

Continue como Gerente. No topo, ao lado do usuário, fica o sino "Notificações", com o número de avisos não lidos.

**Resultado esperado:** o sino mostra um número (pelo menos 1: o aviso do turno fechado com diferença no passo 39 vai a quem cuida do caixa). Clique no sino.

**Resultado esperado:** abre o painel "Notificações", com os filtros "Não lidas" e "Todas", os botões "Marcar todas como lidas" e "Preferências" e, em cada aviso novo, o selo "Nova" e o botão "Marcar como lida". Se o painel mostrar "Nenhuma notificação.", anote: não é reprovação, mas o passo 39 deveria ter gerado o aviso.

Clique em **Marcar como lida** num aviso.

**Resultado esperado:** o aviso perde o selo "Nova" e o número do sino diminui em 1, sem recarregar a tela.

Clique em **Preferências**.

**Resultado esperado:** abre o diálogo "Preferências de notificação", com uma linha por tipo de aviso e as colunas "No painel" e "Push"; os tipos que o hotel exige aparecem como "Obrigatório", sem caixa para desmarcar. Clique em **Cancelar** e, no painel, em **Fechar**.

**Reprovação:** o sino não aparece; o número não muda ao marcar como lida; o painel mostra avisos de outro usuário; uma mensagem com código técnico.

## 49. Entrar como Governanta

No topo, clique em **Sair**. Em **Login**, digite `governanta`; em **Senha**, a senha da Governança (item 4 da folha). Clique em **Entrar**.

**Resultado esperado:**

- No topo: o nome do hotel, a mesma data operacional, o usuário da Governança, o sino "Notificações" e "Sair".
- No menu lateral, exatamente estas áreas, nesta ordem:
  1. Governança
  2. Checklists
  3. Escala
  4. Manutenção
  5. Relatórios
  6. Gestão
- Não aparecem "Recepção", "Reservas" nem "Contas e caixa".

Do passo 49 ao 57, quem trabalha é a Governanta.

**Reprovação:** o login falha com a senha do item 4; o menu mostra a Recepção ou as contas; uma mensagem com código técnico.

## 50. Escala do dia

No menu, clique em **Escala**.

**Resultado esperado:** a tela "Escala" mostra a data operacional e os botões "Dia anterior", "Hoje" e "Próximo dia". A escala aparece por "Setor", com uma linha por pessoa no formato "<nome> · <início>–<fim>": a Recepção, a Governança e as camareiras fictícias do seed, em turnos de manhã, tarde e noite. Um turno que passa da meia-noite traz "(até o dia seguinte)". O Gerente não aparece: ele não tem escala.

Clique em **Próximo dia** e depois em **Hoje**.

**Resultado esperado:** o próximo dia também tem escala (o seed escala duas semanas); "Hoje" volta à data operacional.

**Reprovação:** "Ninguém escalado nesta data." na data operacional; nenhuma camareira escalada; uma mensagem com código técnico.

## 51. Governança no mapa e divergências

No menu, clique em **Governança**. A área abre na aba **Mapa**, com o "Mapa de UHs". Clique na UH 108, que o seed deixa vaga e "Suja". Se a 108 foi usada no walk-in (passo 14) ou na troca de UH (passo 15), use outra UH vaga e suja, como a 107, e troque o número nos passos 51 e 52.

**Resultado esperado:** abre o painel da UH com "Governança: …" (Suja), "Sinalização: …" (Nenhuma) e as seções "Situação", "Ocupação encontrada" e "Sinalização", e os botões "Marcar limpa", "Inspecionar UH" e "Bloquear UH".

**51.1. Limpar a UH.** Na seção **Situação**, deixe desmarcada a caixa "Deixar a inspeção pendente" e clique em **Marcar limpa**.

**Resultado esperado:** o painel passa a "Governança: …" (Limpa), e o ladrilho da UH 108 no mapa mostra "Limpa" sem recarregar.

**51.2. Uma divergência.** Na seção **Ocupação encontrada**, clique em **Ocupada**, digite `1` em **Pessoas** e clique em **Registrar**. Feche o painel e clique na aba **Divergências**.

**Resultado esperado:** a lista mostra a UH 108 com "Vaga na recepção, ocupada na governança": a recepção a tem vaga, e a governança achou gente nela.

**51.3. Desfazer a divergência e sinalizar.** Volte à aba **Mapa** e clique na UH 108. Em **Ocupação encontrada**, clique em **Vaga** e em **Registrar**. Em **Sinalização**, clique em **Arrumar o quarto**.

**Resultado esperado:** o painel mostra "Sinalização: …" (Arrumar o quarto). Na aba **Divergências**, a UH 108 sai da lista (se não houver outra, aparece "Nenhuma divergência entre a governança e a recepção."). Volte ao painel da UH 108 e, em **Sinalização**, clique em **Nenhuma**.

**51.4. O histórico.** No painel da UH 108, clique em **Histórico**.

**Resultado esperado:** o histórico mostra, da mais nova para a mais antiga, as mudanças deste passo: a sinalização, a ocupação encontrada e a situação "Suja" → "Limpa", cada uma com a data, a hora e quem fez. Feche o histórico.

**Reprovação:** "Marcar limpa" falha; o mapa não muda sozinho; a divergência não aparece ou não some; o histórico não registra as mudanças; uma mensagem com código técnico.

## 52. Bloqueio OOO com a aprovação do Gerente

A Governanta pode pedir o bloqueio de uma UH, mas abrir e liberar um "Fora de ordem" precisa da aprovação de um superior.

No painel da UH 108, clique em **Bloquear UH**.

**Resultado esperado:** abre o formulário "Novo bloqueio", com "Tipo", "Motivo", "Início", "Fim", "Responsável" e os botões "Cancelar" e "Salvar".

Em **Tipo**, deixe "Fora de ordem"; em **Motivo**, digite `Troca do chuveiro`; em **Início**, a data operacional; em **Fim**, a data operacional mais 1 dia. Clique em **Salvar**.

**Resultado esperado:** abre o diálogo "Aprovação de superior". Em **Login de quem aprova**, digite `gerente`; em **PIN**, o PIN do Gerente (item 5 da folha); em **Motivo**, digite `Chuveiro queimado`. Clique em **Aprovar**.

**Resultado esperado:** o formulário fecha, e o ladrilho da UH 108 passa a "Fora de ordem" sem recarregar.

**52.1. Liberar.** Clique na aba **Bloqueios**.

**Resultado esperado:** a lista do "Período" mostra a linha da UH 108, com o "Tipo" "Fora de ordem", o "Motivo" `Troca do chuveiro` e os botões "Editar" e "Liberar".

Clique em **Liberar** na linha da UH 108. No diálogo "Liberar bloqueio", em **Situação na liberação**, deixe "Suja" e clique em **Liberar**. No diálogo "Aprovação de superior", aprove de novo como o `gerente`, com o PIN do Gerente (item 5 da folha) e o motivo `Chuveiro trocado`.

**Resultado esperado:** a linha sai da lista (ou passa a liberada), e no **Mapa** a UH 108 volta a vaga e "Suja".

**Reprovação:** o bloqueio é aberto sem pedir aprovação à Governanta; a aprovação com o PIN certo falha; o mapa não mostra a UH fora de ordem; a liberação não devolve a UH; uma mensagem com código técnico.

## 53. Tarefas do dia e tarefa avulsa

Clique na aba **Tarefas**.

**Resultado esperado:** a lista mostra a data operacional, com "Dia anterior", "Hoje", "Próximo dia", "Atualizar" e "Nova tarefa avulsa", e uma linha por tarefa com o local, a situação, o tipo, a camareira, a prioridade e os créditos. Entre elas, as três avulsas do seed, do tipo "Avulsa", situação "Pendente" e "Sem camareira": a da UH 106 (com as observações `Avulsa de demonstração`), a da UH 107 e a da UH 101, a da chegada do `Hóspede Demonstração Um`, que traz "Chegada prevista". Outras tarefas (de saída, pelo check-out do passo 36) também podem aparecer.

**53.1. Pedir uma avulsa.** Clique em **Nova tarefa avulsa**.

**Resultado esperado:** abre o diálogo "Nova tarefa avulsa", com "Data", "Tipo de limpeza", "UH", "Área", "Observações" (com o aviso "Não escreva dado do hóspede (nome, documento, contato).") e os botões "Cancelar" e "Pedir".

Em **Tipo de limpeza**, escolha "Saída"; em **UH**, a 202; em **Observações**, digite `Conferir as cortinas`. Clique em **Pedir**.

**Resultado esperado:** o diálogo fecha, e a lista ganha a linha da UH 202, "Pendente", "Sem camareira".

**Reprovação:** a lista não traz as avulsas do seed; a avulsa nova não aparece ou aparece duas vezes; uma mensagem com código técnico.

## 54. Plano do dia

Clique na aba **Plano do dia**.

**Resultado esperado:** "Sem plano para esta data.", com os botões "Atualizar", "Sugerir" e "Publicar".

Clique em **Sugerir**.

**Resultado esperado:** o plano aparece em "Rascunho", com uma coluna por camareira escalada hoje (as do passo 50), as tarefas distribuídas entre elas e, se sobrar, as colunas "Sem camareira" e "Fora do plano". Cada tarefa mostra o local, a situação, o tipo e os créditos.

**54.1. Ajustar.** Numa tarefa de uma camareira, clique em **Mover**. Em "Mover para", escolha outra camareira.

**Resultado esperado:** a tarefa passa para a coluna da outra camareira.

**54.2. Publicar.** Clique em **Publicar**.

**Resultado esperado:** o plano passa a "Publicado", com a contagem de camareiras avisadas ("N camareiras avisadas", com o número delas). Na aba **Tarefas**, as tarefas do plano passam a "Atribuída", com o nome da camareira.

**Reprovação:** "Sugerir" deixa todas as tarefas "Sem camareira" com camareiras escaladas; "Mover" não muda a tarefa de coluna; "Publicar" falha; as tarefas não ficam atribuídas na lista; uma mensagem com código técnico.

## 55. Execução e inspeção reprovada e refeita

A camareira trabalha no celular. No desktop, a Governanta executa e inspeciona a tarefa por ela. **Faça o passo inteiro sem sair do app:** a inspeção aberta só se conclui na mesma sessão que a abriu.

Na aba **Tarefas**, clique na linha da UH 106.

**Resultado esperado:** abre o detalhe da tarefa, com a situação "Atribuída" e o botão "Iniciar".

**55.1. Executar.** Clique em **Iniciar**, depois em **Pausar** e em **Retomar**.

**Resultado esperado:** a situação passa a "Em andamento", "Pausada" e de novo "Em andamento".

Clique em **Concluir**.

**Resultado esperado:** aparece o checklist `Limpeza da UH (demo)`, do seed, com os itens `Cama arrumada`, `Banheiro limpo`, `Toalhas repostas` e `Foto do banheiro` (opcional: deixe sem foto). Marque "OK" nos três primeiros e clique em **Concluir**.

**Resultado esperado:** a tarefa passa a "Aguardando inspeção" (o tipo "Saída" exige inspeção), com o botão "Iniciar inspeção".

**55.2. Inspecionar e reprovar.** Clique em **Iniciar inspeção**.

**Resultado esperado:** aparece a "Inspeção", com o checklist `Inspeção da UH (demo)`: `Cama arrumada`, `Banheiro limpo` e `Frigobar conferido`, e os botões "Aprovar" e "Reprovar".

Marque "OK" em `Cama arrumada` e em `Banheiro limpo` e "Não OK" em `Frigobar conferido`. Clique em **Reprovar**. Em "Itens reprovados", marque `Frigobar conferido` e clique em **Confirmar reprovação**.

**Resultado esperado:** a tarefa passa a "Reprovada", e o detalhe mostra os "Itens reprovados", com `Frigobar conferido`. O botão "Iniciar" volta.

**55.3. Refazer e aprovar.** Clique em **Iniciar** e em **Concluir**, marque "OK" nos três itens da limpeza e clique em **Concluir**. Depois, em **Iniciar inspeção**, marque "OK" nos três itens da inspeção e clique em **Aprovar**.

**Resultado esperado:** a tarefa passa a "Concluída". No **Mapa**, a UH 106 fica inspecionada.

**Reprovação:** "Concluir" passa sem as respostas obrigatórias; a reprovação não volta a tarefa para a camareira; a inspeção aprovada não conclui a tarefa; "A inspeção desta tarefa já está aberta e não pode ser concluída por aqui. Conclua-a na sessão que a abriu." aparece sem você ter saído do app; uma mensagem com código técnico.

## 56. Checklist avulso e relatórios de checklist

No menu, clique em **Checklists**.

**Resultado esperado:** a aba **Execuções**, com os filtros "Pendentes", "Em andamento" e "Concluídas" e os botões "Atualizar" e "Nova execução". As execuções do passo 55 aparecem em "Concluídas".

Clique em **Nova execução**, escolha o modelo `Vistoria da UH` e a UH 203 e clique em **Iniciar**.

**Resultado esperado:** abre o formulário com os itens do modelo (`Cama arrumada`, `Itens do frigobar` e `Foto do quarto`) e os botões "Salvar", "Concluir" e "Voltar". `Cama arrumada` e `Foto do quarto` são obrigatórios.

Marque "Não OK" em `Cama arrumada`: aparece o item `Descreva o dano` (opcional); digite nele `Lençol rasgado`. Em `Foto do quarto`, clique em **Escolher foto**, escolha na pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`) o `anexo-foto-documento.png` salvo no passo 43 e clique em **Abrir**. Espere a foto aparecer no item e clique em **Concluir**.

**Resultado esperado:** "Checklist concluído.", e a execução aparece em "Concluídas".

**56.1. Relatórios.** Clique na aba **Relatórios**. Em **De** e **Até**, deixe a data operacional e clique em **Aplicar**.

**Resultado esperado:** a "Conformidade por modelo" traz as execuções concluídas hoje, com a "Taxa de reprovação"; os "Itens mais reprovados" trazem `Cama arrumada` (de `Vistoria da UH`) e `Frigobar conferido` (da inspeção reprovada do passo 55); o "Histórico por UH", com a UH 203, mostra a execução deste passo.

**Reprovação:** a execução não começa ou não conclui com a foto enviada; os relatórios ficam vazios com execuções concluídas no período; uma mensagem com código técnico.

## 57. Achados

No menu, clique em **Governança** e na aba **Achados**.

**Resultado esperado:** a lista traz o achado do seed, `Guarda-chuva preto (demonstração)`, na UH 106, "Guardado" em `Recepção, armário 1`, "No prazo", com os botões "Devolver", "Descartar" e "Doar".

**57.1. Registrar um achado.** Clique em **Registrar achado**. Escolha a UH 108, em **Descrição** digite `Carregador de celular (demonstração)` e em **Local de guarda**, `Recepção, armário 2`. Clique em **Registrar**.

**Resultado esperado:** o achado novo aparece na lista, "Guardado".

**57.2. Descartar antes do prazo.** Na linha do carregador, clique em **Descartar**, digite em **Motivo** `Teste` e clique em **Confirmar**.

**Resultado esperado:** o servidor recusa, com uma mensagem em português de que o prazo de guarda ainda não venceu, e o achado continua "Guardado".

**57.3. Devolver.** Na linha do guarda-chuva, clique em **Devolver**. Em **A quem**, digite `Hóspede da UH 106` e clique em **Confirmar**.

**Resultado esperado:** o guarda-chuva passa a "Devolvido".

**Reprovação:** o achado do seed não aparece; o descarte antes do prazo é aceito; a devolução não muda a situação; uma mensagem com código técnico.

## 58. Danos cobrados na conta

No topo, clique em **Sair**. Em **Login**, digite `recepcao`; em **Senha**, a senha da Recepção (item 3 da folha). Clique em **Entrar**.

Do passo 58 ao 60, quem trabalha é a Recepcionista. No menu, clique em **Governança** e na aba **Danos**.

**Resultado esperado:** a lista traz o dano do seed, `Mancha no carpete (demonstração)`, "Registrado", com a "Reserva vinculada" do `Hóspede Demonstração Cinco` (a da UH 103 do seed, que trocou de UH no passo 15) e o "Custo estimado" de R$ 150,00.

**58.1. Revisar.** Clique em **Revisar**. Em **Valor final**, deixe `150,00` e clique em **Confirmar**.

**Resultado esperado:** o dano passa a "Revisado", com o botão "Cobrar".

**58.2. Cobrar.** Clique em **Cobrar**. Em **Conta**, escolha a "Conta da reserva"; em **Código de lançamento**, o primeiro código da lista. Clique em **Confirmar**.

**Resultado esperado:** "Lançamento feito na conta.", e o dano passa a "Cobrado". Na área **Contas e caixa**, a conta do `Hóspede Demonstração Cinco` ganha o lançamento de R$ 150,00.

**Reprovação:** o dano do seed não aparece; a cobrança vai a outra conta ou entra em dobro; o dano continua "Revisado" depois do lançamento; uma mensagem com código técnico.

## 59. Ordem de serviço aberta pela Recepção

No menu, clique em **Manutenção**.

**Resultado esperado:** a lista de ordens de serviço ("Nenhuma ordem de serviço.", num servidor novo), com "Todas", "Atualizar" e "Nova OS".

Clique em **Nova OS**. Em **Local**, escolha a UH 204; em **Categoria**, "Hidráulica"; em **Prioridade**, "Alta"; em **Descrição**, digite `Vazamento na pia do banheiro`. Clique em **Abrir**.

**Resultado esperado:** a lista ganha a OS, "Aberta", com o número `OS-AAAA-NNNNNN`. No detalhe, a Recepcionista vê a OS, mas não as ações de gestão ("Iniciar", "Bloquear UH", "Concluir").

**Reprovação:** a OS não abre; a Recepcionista vê as ações de gestão; uma mensagem com código técnico.

## 60. Hora prevista de chegada

No menu, clique em **Recepção** e na aba **Chegadas**. Clique na linha do `Hóspede Demonstração Dois` (UH 102).

**Resultado esperado:** o detalhe da reserva mostra "Hora prevista de chegada" com `15:00`, que o seed gravou.

Clique em **Alterar**. No diálogo "Alterar reserva R-…", em **Hora prevista de chegada**, troque para `16:30` e clique em **Salvar alteração**. Clique em **Fechar**.

**Resultado esperado:** o detalhe mostra `16:30`, e o "Histórico" ganha a linha `Hora prevista de chegada: 15:00 → 16:30`.

Clique de novo em **Alterar**, em **Retirar** ao lado da hora e em **Salvar alteração**; depois, em **Fechar**.

**Resultado esperado:** o detalhe mostra "Não informada", e o "Histórico" ganha `Hora prevista de chegada: 16:30 → —`.

**Reprovação:** o detalhe não mostra a hora do seed; a alteração apaga a hora sem pedir; uma hora como `24:00` é aceita; uma mensagem com código técnico.

## 61. Ordem de serviço com OOO

No topo, clique em **Sair**. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha). Clique em **Entrar**.

Do passo 61 ao 63, quem trabalha é o Gerente (no hotel, o técnico da Manutenção faz o mesmo, com a aprovação do Gerente no bloqueio da UH). No menu, clique em **Manutenção** e na OS do passo 59.

**Resultado esperado:** o detalhe da OS, "Aberta", com "Iniciar", "Editar", "Bloquear UH", "Registrar observação" e "Cancelar OS".

**61.1. Iniciar, pausar e retomar.** Clique em **Iniciar**: a OS passa a "Em andamento". Clique em **Pausar**, digite em **Motivo da pausa** `Aguardando a peça` e clique em **Confirmar**: a OS passa a "Em espera". Clique em **Retomar**: volta a "Em andamento".

**Resultado esperado:** cada clique muda a situação da OS na lista e no detalhe, sem recarregar.

**61.2. Bloquear a UH.** Clique em **Bloquear UH**. Em **Tipo do bloqueio**, escolha "Fora de ordem"; em **Início (dd/mm/aaaa)**, a data operacional; em **Fim (dd/mm/aaaa)**, a data operacional mais 1 dia; em **Motivo**, digite `Pia desmontada`. Clique em **Confirmar**.

**Resultado esperado:** o Gerente não precisa de aprovação. Em **Governança**, o mapa mostra a UH 204 "Fora de ordem". Volte à **Manutenção** e à OS.

**61.3. Concluir com custos.** Clique em **Concluir**. Em **Custo de mão de obra**, digite `80,00`; em **Custo de peças**, `45,50`; em **Custo do terceiro**, `0,00`; em **Notas da conclusão**, `Sifão trocado`. Clique em **Confirmar**.

**Resultado esperado:** a OS passa a "Concluída". No mapa da **Governança**, a UH 204 volta vaga e "Suja", sem o fora de ordem.

**Reprovação:** uma transição falha na ordem certa; o bloqueio não aparece no mapa; a UH continua fora de ordem depois da conclusão; uma mensagem com código técnico.

## 62. Painel do dia e relatórios em CSV e XLSX

No menu, clique em **Relatórios**.

**Resultado esperado:** as abas "Painel do dia", "Governança", "Manutenção" e "Arquivo do fechamento". O "Painel do dia" mostra as "UHs de hoje" e os números do dia (chegadas, saídas, hospedados e a governança), lidos do servidor.

**62.1. Governança do período.** Clique na aba **Governança**. Em **De** e **Até**, deixe a data operacional e clique em **Aplicar**.

**Resultado esperado:** "Por camareira" (as tarefas do plano do passo 54), "Por dia" e "Por tipo de limpeza e tipo de UH".

**62.2. Manutenção do período e o arquivo.** Clique na aba **Manutenção** e em **Aplicar**.

**Resultado esperado:** "Por status", "Por categoria" (com "Hidráulica") e "Concluídas e custos", com a OS do passo 61 e os custos dela.

Clique em **Salvar CSV**. Na janela de salvar, escolha a pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`), deixe o nome proposto e clique em **Salvar**. Depois, faça o mesmo com **Salvar XLSX**.

**Resultado esperado:** os dois arquivos aparecem na pasta. O `.csv` abre no Bloco de Notas, e o `.xlsx` no Excel (ou no LibreOffice), com as mesmas linhas da tela.

**Reprovação:** um relatório fica vazio com dados no período; os arquivos não são gravados ou saem vazios; o app grava algum arquivo sem a janela de salvar; uma mensagem com código técnico.

## 63. Pendências e fechamento do dia

O fechamento avança a data operacional e não tem volta: por isso ele é o último passo da demo.

No menu, clique em **Fechamento do dia**.

**Resultado esperado:** a aba **Pendências**, com "Contas com saldo" (as contas dos hospedados), "Turnos de caixa abertos" ("Nenhum turno de caixa aberto.", porque o passo 39 fechou o turno), "Envios à FNRH pendentes", "Pix a alocar" e "Devoluções a alocar", cada uma com "Salvar CSV" e "Salvar XLSX".

**63.1. Fechar o dia.** Clique na aba **Execuções** e em **Fechar o dia**.

**Resultado esperado:** a confirmação "Fechar o dia …? O fechamento lança as diárias, marca os não comparecimentos e avança a data operacional. Não pode ser desfeito.", com a data operacional. Confirme. Se abrir a "Aprovação de superior", aprove com o `gerente` e o PIN do Gerente (item 5 da folha).

**Resultado esperado:** a execução aparece "Em andamento", com as "Etapas" avançando ao vivo, e termina "Concluída" em alguns segundos a poucos minutos. No topo, a data operacional passa ao dia seguinte.

**63.2. As tarefas do novo dia.** No menu, clique em **Governança** e na aba **Tarefas**, com "Hoje".

**Resultado esperado:** a lista da nova data já tem tarefas de "Permanência" para os hospedados, geradas pelo fechamento.

**63.3. O PDF do dia arquivado.** No menu, clique em **Relatórios** e na aba **Arquivo do fechamento**. Em **Data do fechamento**, digite a data que acabou de fechar e clique em **Buscar**.

**Resultado esperado:** a lista traz o "Relatório do dia". Clique em **Abrir**: o PDF do dia fechado abre no visualizador do app.

**Reprovação:** o fechamento termina "Com falha"; a data operacional não avança; a nova data fica sem tarefas de permanência; o arquivo não traz o PDF do dia fechado; uma mensagem com código técnico.

## 64. Sair

Na janela do app que ficou aberta, clique em **Sair**, no topo.

**Resultado esperado:** a tela volta a "Entrar no Zeny Hotel Manager", com o servidor `http://localhost:8088` já preenchido e a senha em branco. Feche a janela do app: o primeiro PowerShell volta ao prompt. A demo terminou; o passo 65 diz como parar o servidor, como recomeçar e o que o seed faz se rodar de novo depois da demo.

## 65. No fim

Os comandos deste passo rodam no PowerShell, na pasta `C:\zeny-demo` (`Set-Location C:\zeny-demo`, se abrir um novo).

### Parar sem apagar

Para o servidor e mantém os dados da demo nos volumes:

```powershell
docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env down
```

**Resultado esperado:** linhas `Container zeny-front-…  Removed` e `Network zeny-front_default  Removed`, sem nenhuma linha `Volume`. Para voltar depois, rode o `up -d --pull never` e o `curl.exe` do passo 3 (sem o `docker load`) e siga do passo 6; as senhas são as da folha. Ao voltar, os passos 6 a 10 podem ser repetidos; os passos 11 a 63 rodam uma vez por servidor: para repeti-los, ou se você parou no meio deles, faça o "Recomeçar do zero", abaixo, e siga do passo 3.

### Recomeçar do zero

Apaga o banco e os arquivos da demo e volta ao servidor recém-criado. O comando funciona mesmo sem o `.env` e sem os arquivos do compose:

```powershell
docker compose -p zeny-front down -v
```

**Resultado esperado:** linhas `Container zeny-front-…  Removed`, `Volume zeny-front_…  Removed` e `Network zeny-front_default  Removed`. As duas conferências do passo 1 (`docker compose ls -a` e `docker volume ls …`) voltam vazias.

Depois, siga do passo 3 em diante, na mesma pasta e com o mesmo `.env` (não rode o passo 2 de novo). A senha inicial do administrador volta a ser a `ZENY_ADMIN_PASSWORD` do `.env`: é ela que vai na janela "Senha atual do administrador" no passo 5. A senha nova da rodada anterior não vale mais; usá-la ali gasta tentativas e pode bloquear o administrador. Você pode reusar a mesma folha ou escolher valores novos.

### Rodar o seed de novo depois da demo

**Depois do fechamento do passo 63, não rode o seed de novo nesta demo:** a data operacional avançou, e as chegadas do seed viraram não comparecimentos. Para outra demonstração, faça o "Recomeçar do zero", acima, no dia dela. O que vem abaixo vale para quem parou antes do passo 63.

Rodar o seed de novo é seguro também depois dos passos 11 a 62. Rode o passo 5 de novo, num PowerShell na pasta `C:\zeny-demo`, como em "Esqueci uma senha", abaixo: na janela "Senha atual do administrador" (5.1), a senha atual do administrador, que é o item 1 da folha; **pule** o 5.2; nas outras janelas e no PIN, os valores da folha.

**Resultado esperado:** nada do seed é criado de novo, salvo o hóspede para anonimizar, e nada do que você fez na demo é desfeito:

- `reservas: 0 criados, 12 já existiam`: a reserva do walk-in não é do seed e continua hospedada; a do par de duplicados, agora do perfil que ficou na mesclagem do passo 44, continua contada.
- `alocações: 0 criados, 2 já existiam`, e a linha `check-ins` não aparece: a reserva do check-in desfeito no passo 16 continua confirmada, com a UH do passo 12 alocada, porque no seed ela não tem UH; os hospedados do seed continuam hospedados, inclusive o da troca de UH, na UH nova, e o do check-out do passo 36 continua com a saída registrada. Se você tivesse desfeito o check-in de um hospedado do seed, o seed o refaria, e a linha `check-ins: 1 criados, 0 já existiam` apareceria: por isso o passo 16 desfaz só o check-in do passo 12.
- `recados: 0 criados, 3 já existiam`: o seed reconhece os recados de exemplo pela reserva ou UH e pelo setor, e os recados criados por você continuam como estão.
- `status de UH: 4 criados, 16 já existiam`: a UH 103, que ficou vaga e suja com a troca de UH, e a UH 105, vaga e suja depois do check-out do passo 36, voltam a inspecionadas; a UH 204, suja depois da OS do passo 61, também volta a inspecionada; e a UH 106, inspecionada no passo 55, volta a suja, o estado dela no seed. Se você parou antes do passo 55, a contagem é menor.
- As demais linhas dizem `0 criados, N já existiam`, e `usuários: 0 criados, 3 já existiam`: o seed redefine as senhas dos três usuários e o PIN do Gerente para os valores dados.
- As reservas do M3 não aparecem na saída, e o seed não toca nas que já existem: a reserva do seed reativada no passo 25 continua "Confirmada", a pré-reserva confirmada no passo 26 continua confirmada, o hospedado estendido no passo 23 fica com a saída nova, e as reservas criadas, alterada e cancelada nos passos 21 a 24 (e as do passo 38) ficam como você as deixou.
- `consumos: 0 criados, 14 já existiam`: o seed reconhece os consumos de exemplo pela descrição `Seed M4: …` em cada conta e não os lança de novo; o que você lançou, corrigiu, recebeu e reembolsou nos passos 28 a 38 fica como está. A reserva do check-out do passo 36 não volta a ser hospedada, e a conta dela, reaberta no passo 37, continua aberta.
- `taxa de serviço: 10% (já configurada)`: o seed só define a taxa quando ela está em 0%.
- `par de duplicados: já existia`: o seed reconhece o par pela reserva dele e não o recria depois da mesclagem do passo 44. Para mostrar a mesclagem de novo, só recriando a demo ("Recomeçar do zero", acima).
- `hóspede para anonimizar: criado` e `hóspedes: 1 criados, 15 já existiam`: o hóspede anonimizado no passo 46 perdeu o CPF, e o seed cria outro "Hóspede Fictício Para Anonimizar", para a demo poder repetir o passo 46. O anonimizado continua anonimizado.
- `hóspede na lista de restrição: já existia` e `anexo de hóspede: já existia`: o seed não toca no hóspede restrito que já existe. Se você o tivesse retirado da lista, o seed não o recolocaria; e o anexo enviado e retirado no passo 43 não muda a contagem.
- `Modelo de checklist: já existia` (e o mesmo nos dois modelos das tarefas): as execuções dos passos 55 e 56 ficam como estão.
- `Escala: 5 turnos, 7 colaboradores, 84 entradas`: o seed regrava a escala de hoje e das duas semanas seguintes; o plano publicado no passo 54 fica como está.
- `Tarefas de governança: 0 avulsas criadas, 3 já existiam`: o seed reconhece as avulsas pela UH, pela data e pelo tipo, mesmo concluídas, e a avulsa do passo 53 continua como você a deixou.
- `Achados e danos: 0 criados, 2 já existiam`: o seed reconhece o achado e o dano pela descrição; o guarda-chuva devolvido e o dano cobrado nos passos 57 e 58 não voltam.

**Se o seed foi interrompido no meio** (a janela do PowerShell fechada, a rede caiu, uma falha no meio da saída): o seed cria a reserva cancelada do "Hóspede Demonstração Doze" e só depois a cancela, e, se parou entre as duas coisas, rodá-lo de novo não a cancela, porque ele não toca numa reserva que já existe. O sintoma está no 19.2: nenhuma reserva "Cancelada" do "Hóspede Demonstração Doze" com a chegada na data operacional mais 28 dias (ela aparece "Confirmada"). Nesse caso, faça o "Recomeçar do zero", acima, e siga do passo 3.

O mesmo vale para o hóspede restrito do M5: o seed cria o "Hóspede Fictício Restrito" e só depois o inclui na lista de restrição, e rodá-lo de novo não restringe um hóspede que já existe. O sintoma está no 45.1: o perfil do "Hóspede Fictício Restrito" sem o aviso da lista de restrição. Nesse caso, também faça o "Recomeçar do zero" e siga do passo 3.

### Os arquivos salvos na demo

Ficaram arquivos salvos na demo: os PDFs do passo 13, na pasta Documentos, e, na pasta Documentos da demo (`C:\zeny-demo\documentos-da-demo`), o `anexo-foto-documento.png` do passo 43 e o `dados-do-titular.json` do passo 46, e os relatórios `.csv` e `.xlsx` do passo 62. Eles têm só dados fictícios, mas o JSON é um pacote de dados pessoais: apague-os no Explorador de Arquivos e esvazie a Lixeira.

**Resultado esperado:** a pasta Documentos e a pasta Documentos da demo sem esses arquivos.

### Esqueci uma senha

**Senha de um usuário (`gerente`, `recepcao` ou `governanta`) ou o PIN do Gerente:** escolha um valor novo, anote na folha e rode o passo 5 de novo, num PowerShell na pasta `C:\zeny-demo`, com duas diferenças:

- na janela "Senha atual do administrador" (5.1), digite a senha atual do administrador, que é o item 1 da folha (a inicial do `.env` já foi trocada);
- **pule** o 5.2 (a senha nova do administrador). Se a variável dela ficou definida neste PowerShell, apague-a antes com `Remove-Item Env:ZENY_SEED_ADMIN_NEW_PASSWORD`.

Nas janelas dos usuários e no PIN, use os valores da folha, com o novo no lugar do esquecido. O seed redefine as senhas dos três usuários e o PIN do Gerente para os valores dados. A saída mostra `usuários: 0 criados, 3 já existiam` e o resto como em "Rodar o seed de novo", no 5.8.

**Senha do administrador:** o seed não recupera a senha do administrador, porque precisa dela para entrar. O caminho é "Recomeçar do zero", acima, que apaga os dados da demo. Não fique tentando senhas: cada execução com a senha atual do admin errada gasta até duas tentativas (o seed tenta primeiro a senha nova), e falhas seguidas bloqueiam a conta: a partir da 5ª falha seguida, o bloqueio começa em 1 minuto e cresce a cada nova falha, até 1 hora.

### Erros comuns

| O que aparece | Por quê | O que fazer |
|---|---|---|
| `docker` não é reconhecido, ou `error during connect` | O Docker Desktop está fechado ou ainda iniciando. | Abra o Docker Desktop, espere "Engine running" e repita o comando. |
| `gen-env: .env já existe (use --force para sobrescrever)` | A pasta não é nova: já tem um `.env`. | Volte ao começo do passo 1: renomeie a pasta e crie a `C:\zeny-demo` de novo. Não use `--force`. |
| `port is already allocated` no `up -d` | Outro programa usa a porta 8088. | Feche o outro programa (ou pare o outro projeto do Docker) e repita o `up -d`. |
| O `curl.exe` do passo 3 não chega a `{"status":"UP"}` em 5 minutos | O servidor não subiu. | No Docker Desktop, em Containers, abra `zeny-front` e veja o log do container `api`. |
| `java` não é reconhecido, ou `UnsupportedClassVersionError` | Falta o JDK 25, ou o `java` do PowerShell é de outra versão. | Instale o JDK 25 e abra um PowerShell novo. |
| No seed: `Falta --… (ou ZENY_SEED_…).` | Uma janela do passo 5 foi cancelada, ou o PowerShell é outro. | No mesmo PowerShell, rode de novo só a linha que falta e depois o 5.8. |
| No seed: `Valor inválido em --…: a senha deve ter de 12 a 128 caracteres.` (ou o PIN, de 4 a 8 dígitos) | Um valor da folha não segue a regra. | Ajuste o valor na folha, rode de novo a linha dele e depois o 5.8. |
| No seed: `Login ou senha do administrador recusados.` | A "Senha atual do administrador" (5.1) está errada: na primeira vez é a do `.env` (passo 4); depois, o item 1 da folha. | Confira com calma antes de repetir o 5.1 e o 5.8: cada execução com a senha atual do admin errada gasta até duas tentativas (o seed tenta primeiro a senha nova), e o servidor bloqueia a conta a partir da 5ª falha seguida. Sem a senha, "Recomeçar do zero". |
| No seed: `A conta do administrador está bloqueada por tentativas; espere e tente de novo.` | Senhas erradas seguidas. | Espere alguns minutos (o bloqueio vai de 1 minuto até 1 hora) e repita com a senha certa, ou "Recomeçar do zero". |
| No app, o login recusa a senha | A senha não é a da folha para aquele login. | Confira o item da folha; erros seguidos bloqueiam o usuário. Se esqueceu, veja "Esqueci uma senha". |
| No app, ao aprovar: `A conta do aprovador está bloqueada. Aguarde e tente de novo.` | O PIN do `gerente` foi errado 3 vezes seguidas. | Espere alguns minutos (o bloqueio vai de 1 minuto até 1 hora) e aprove com o PIN da folha. |
| No passo 13, depois de clicar em **Imprimir**, nada aparece | O diálogo de impressão abriu atrás da janela do app (defeito conhecido). | Use Alt+Tab ou clique no ícone do Java na barra de tarefas. |
| No passo 13, depois de **Imprimir**, o Windows não pede o nome do arquivo | A janela que pede o nome do arquivo da impressão em PDF (passo 13.6) abriu atrás da janela do app (defeito conhecido). | Use Alt+Tab ou clique no ícone do Java na barra de tarefas. |
| No passo 18, a primeira janela mostra `Sua sessão foi encerrada. Entre novamente.` | A segunda janela entrou com o mesmo usuário da primeira. | Feche a segunda janela, entre de novo na primeira com `recepcao` e repita o passo 18 com `gerente` na segunda. |
