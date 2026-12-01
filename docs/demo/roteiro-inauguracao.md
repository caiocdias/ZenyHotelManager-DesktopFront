# Roteiro de inauguração

Este roteiro leva você, no Windows e contra o servidor do hotel (a VPS) por HTTPS, da instalação do pacote de produção ao fechamento do dia: instalar, entrar, conferir os cadastros iniciais, ver o mapa de UHs ao vivo e fazer uma hospedagem de ponta a ponta (reserva, check-in com a ficha de registro, lançamento, pagamento, check-out). Siga as seções na ordem. Cada passo diz o que fazer e o **Resultado esperado**. Se o resultado não bater, pare, anote o passo e o que apareceu na tela e veja "Problemas comuns", na seção 12.

Este é o ensaio geral da inauguração: as seções 6 a 10 criam uma reserva, um check-in, um lançamento e um pagamento no servidor. Faça o ensaio com dados de ensaio, antes da carga real dos cadastros do hotel (veja a seção 11).

## 1. Pré-requisitos

Você precisa de:

- **JDK 25** instalado. Com um Java mais antigo, o app não abre. Abra o Windows PowerShell (menu Iniciar, digite `PowerShell`) e confira:

```powershell
java -version
```

**Resultado esperado:** a primeira linha diz versão `25` (por exemplo, `openjdk version "25.0.1"`). Outra versão, ou `java` não reconhecido: instale o JDK 25.

- **Windows com data, hora e fuso automáticos.** Em Configurações, Hora e idioma, Data e hora, deixe ligados "Definir a hora automaticamente" e "Definir o fuso horário automaticamente". O certificado do servidor só vale na data certa: um relógio errado faz o app recusá-lo.
- **O endereço `https://` da VPS**, que o responsável pelo servidor lhe dá, escrito como `https://<endereço da VPS>` (o nome do servidor, como foi emitido o certificado, e não o número IP).
- O **pacote de produção** (a pasta com `app\zeny-desktop.jar`, `LEIA-ME.md`, `Zeny.cmd`, `roteiro-inauguracao.md` e `VERSAO.txt`), copiado do notebook.
- Um login e a senha inicial desse login, que o responsável pelo servidor lhe dá. Não escreva a senha neste arquivo nem numa linha do PowerShell.

**Resultado esperado:** o `java -version` mostra a versão 25, o relógio do Windows está certo e você tem o endereço da VPS, o login e a senha inicial.

## 2. Instalação do pacote de produção

1. No Explorador de Arquivos, crie a pasta `C:\Zeny` e copie para dentro dela **todo o conteúdo** da pasta do pacote.
2. Confira que `C:\Zeny` tem o arquivo `app\zeny-desktop.jar` e os arquivos `LEIA-ME.md`, `Zeny.cmd`, `roteiro-inauguracao.md` e `VERSAO.txt`.
3. Dê um clique com o botão direito em `Zeny.cmd`, escolha **Enviar para > Área de trabalho (criar atalho)**.
4. Dê um duplo clique no atalho da área de trabalho.

**Resultado esperado:** abre a janela "Zeny Hotel Manager" com a tela "Entrar no Zeny Hotel Manager" (campos Servidor, Login e Senha, botões "Testar" e "Entrar"). Se o app não abrir, veja "Problemas comuns".

## 3. Login

No campo **Servidor**, digite o endereço da VPS, com `https://` na frente (por exemplo, `https://<endereço da VPS>`), sem barra nem caminho no fim. Clique em **Testar**.

**Resultado esperado:** aparece "Servidor encontrado (versão …)." abaixo do campo. Se aparecer a mensagem do certificado ou "Não foi possível falar com o servidor", veja "Problemas comuns".

Digite o seu **Login** e a **Senha** (a senha inicial) e clique em **Entrar**.

**Resultado esperado:** abre a tela "Troque sua senha", com "Senha atual", "Nova senha" e "Confirme a nova senha". Em **Senha atual**, digite a senha inicial; em **Nova senha** e na confirmação, uma senha nova de 12 a 128 caracteres, que só você sabe. Anote a senha nova num gerenciador de senhas ou no papel, fora da pasta `C:\Zeny`. Clique em **Trocar senha**.

**Resultado esperado:** o app entra e mostra o menu do seu perfil e, no topo, o nome e o logotipo do hotel (o logotipo aparece depois de enviado em Gestão → Hotel). O endereço do servidor fica salvo e já vem preenchido na próxima abertura.

**Reprovação:** a senha aparece na tela em texto claro; o app entra sem pedir a troca da senha inicial; uma mensagem com código técnico.

## 4. Cadastros iniciais

Antes da primeira reserva, o hotel precisa dos cadastros abaixo. Cada linha diz onde fazê-lo.

| O que cadastrar | Como |
|---|---|
| Dados do hotel | Gestão → Hotel (dados, logotipo, políticas, parâmetros e taxas) |
| UHs e tipos | Gestão → UHs (características, áreas, tipos e UHs, nessa ordem) |
| Temporadas e planos | Gestão → Tarifas (temporadas e planos; a derivação na aba Planos) |
| Preços e políticas | Gestão → Tarifas (Cancelamento, Garantia, Pacotes, Preços e Restrições) |
| Governança (setores, turnos, checklists, tipos de limpeza e faxinas) | carga inicial (E17), depois das quatro linhas acima |
| Usuários e roles | Gestão → Perfis de acesso e Gestão → Usuários (perfis primeiro) |
| Caixas e códigos | Gestão → Financeiro (Caixas e Códigos) |
| Bloqueios de grupo e overbooking (se houver grupo) | Gestão → Grupos (Bloqueios e Inventário) |

Nota: cada etapa do recorte atualiza a sua linha quando é concluída, trocando a carga inicial pela tela dela.

**Carga inicial (E17).** Depois de cadastrar hotel, UHs e tarifas pelas telas, o responsável pelo servidor roda a carga do notebook dele, contra `https://<endereço da VPS>`. O `zeny-load.jar` não vem neste pacote. Ele gera o modelo com `--template`, preenche o arquivo, confere com `--check` (nada é gravado) e carrega. O passo a passo, as variáveis com as senhas e onde guardar o arquivo estão em `docs/implantacao/carga-inicial.md`, no repositório do front.

**Plano B se E05, E07 ou E17 não fecharem.** Se no dia da abertura faltar a tela e também a carga inicial de uma linha da tabela, o hotel abre assim, até a tela ou a carga chegar:

- **Sem usuários e roles** (se a tela Gestão → Usuários não estiver disponível e sem essa parte da carga): antes da abertura, o responsável pelo servidor cria o login de gerente. O gerente entra com o login próprio de gerente, nunca com o do administrador, faz as reservas e os check-ins, e a equipe anota o resto no papel. O login do administrador fica só com o responsável pelo servidor: não passe a senha dele a outra pessoa.
- **Sem caixas e códigos** (sem a tela da E07 e sem essa parte da carga): não há ponto de caixa para abrir o turno (seção 9) nem código para lançar (seção 8). Anote os consumos e os pagamentos no papel (comanda e recibo, com o código da reserva) e lance-os na conta, com a data operacional do dia, quando a tela ou a carga entrar. Não conclua o check-out de quem tem consumo ou pagamento só no papel antes disso.
- **Sem a carga inicial (E17)** (tipos de limpeza, modelos de checklist, setores e turnos): a governança automática não gera as tarefas do dia. A governanta distribui as UHs no papel e marca a situação de cada uma no Mapa de UHs, como na seção 5.

**Resultado esperado:** os cadastros acima existem no servidor antes de seguir (pela tela da etapa ou pela carga inicial). Sem eles, a reserva da seção 6 não encontra UH, preço nem plano.

### Entrou depois da base

A build de 29/11 (tag `inauguracao-2026-12-03-base`) não tinha as telas abaixo. Elas entraram na build da tag `inauguracao-2026-12-03` em 2026-12-01 (etapas E08, E09, E10, E12, E13, E14 e E15 do M7). No plano B, de volta à base, elas não existem e vale só o que está acima. Com elas, a governança (setores, turnos, checklists, tipos de limpeza e faxinas) também pode ser cadastrada pelas telas, além da carga inicial. Confira cada linha com o login de gerente (a Impressão, com o de administrador) e use dados de ensaio, que a limpeza do banco depois do ensaio apaga (seção 11).

| Onde | O que fazer | Resultado esperado |
|---|---|---|
| Gestão → Checklists (Modelos e Rotinas) | Crie o rascunho de um modelo com uma seção e um item, publique e depois edite o rascunho de novo | A versão publicada não muda com a edição do rascunho, e o modelo publicado aparece para execução nos checklists |
| Gestão → Pessoal (Setores, Turnos, Colaboradores, Padrões e Montar escala) | Cadastre um setor, um turno, um colaborador e um padrão; monte a escala da semana e acrescente uma entrada avulsa | A escala da semana aparece na tela Escala, e a entrada avulsa aparece na data escolhida |
| Gestão → Governança (Tipos de limpeza e Faxinas programadas) | Crie um tipo de limpeza com créditos para dois tipos de UH; programe uma faxina numa UH | O tipo aparece na lista; a faxina mostra a próxima data calculada pelo servidor; repetir um tipo de UH nos créditos mostra a recusa em português, no campo |
| Gestão → FNRH (Configuração, Solicitantes, Domínios e Fila de envio) | Abra o status e a fila de envio depois do check-in da seção 7 | O status aparece em português; sem a credencial da FNRH, o envio do check-in fica pendente na fila. A credencial gravada aparece só como "configurada", nunca em claro |
| Gestão → Auditoria | Consulte as ações do dia | As ações do ensaio aparecem, com os valores sensíveis mascarados como o servidor manda |
| Gestão → Impressão (Agentes, Impressoras e Fila), com o login de administrador | Cadastre um agente e uma impressora para ele; na ficha de registro da seção 7, use **Enviar à impressora do hotel** | O token do agente aparece uma única vez, com "copiar", e some ao fechar o diálogo; sem o agente de impressão instalado na rede do hotel, o job fica pendente na Fila. Desative o agente e a impressora de ensaio no fim |
| Gestão → Pagamentos (Configuração, Status e Pedidos ao provedor) | Só confira a tela; não grave credencial de provedor sem um contrato com ele | O segredo do cliente nunca reaparece em claro, e o segredo do webhook aparece uma única vez, ao ser gerado. **Esta tela tem revisão humana pendente (M7 E14): confira-a antes de implantar** |
| Conta da hospedagem → **Pedir Pix** | Peça um Pix na conta do hóspede da seção 7 | Sem provedor de pagamento configurado na VPS, aparece a recusa em português e nada muda na conta. Receba o Pix como pagamento manual, como na seção 9 |
| Conta da hospedagem → recebimento manual (M0 E06, servidor em `db424c51c752`) | Num recebimento manual, escreva na observação um texto que pareça um número de cartão (por exemplo, `4111 1111 1111 1111`) | Aparece a recusa em português dizendo que o sistema não aceita número de cartão, sem repetir o número, e nada é gravado. Apague o texto e grave de novo |

A M0 E06 entrou na tag em 2026-12-01 e fixa o front no servidor `db424c51c752`: a VPS precisa rodar esse servidor ou um posterior (a build da tag `inauguracao-2026-12-03` do servidor já o contém). Com um servidor anterior, a tela de pendências do fechamento mostra a falha de resposta incompatível.

A M8 E01 (provedor falso de pagamentos) entrou na tag em 2026-12-01 sem passo novo neste roteiro: ela só mexe no ambiente de demonstração, na carga de dados de demonstração e nos testes, e não muda o app nem o pacote de produção. O provedor falso nunca vai à VPS.

## 5. Mapa de UHs ao vivo

No menu, clique em **Governança**.

**Resultado esperado:** aparece o Mapa de UHs, com um ladrilho por UH, com o número, o status de ocupação e o de governança.

Peça a outra pessoa (ou abra o app num segundo computador) para mudar o status de uma UH. Ela entra com um login que tenha a permissão `rooms.status.manage` (a da governança), abre **Governança**, clica no ladrilho da UH e, na seção "Situação" do painel que abre, clica em **Marcar suja** (numa UH limpa) ou **Marcar limpa** (numa UH suja).

**Resultado esperado:** o ladrilho dessa UH muda de cor e de status na sua tela em alguns segundos, sem você clicar em nada.

**Reprovação:** o mapa não muda sem recarregar; a lista de UHs fica vazia com os cadastros feitos.

## 6. Reserva manual

No menu, clique em **Reservas**, na aba **Disponibilidade e cotação**. Digite a **Chegada** (a data operacional de hoje), a **Saída** (dois dias depois), deixe **Adultos** com 2 e clique em **Cotar**. Na oferta que quiser, clique em **Reservar**.

**Resultado esperado:** abre o diálogo "Nova reserva", com o resumo da oferta e o total.

Na seção "Titular", busque o hóspede por nome e clique em **Escolher** (ou cadastre-o). Clique em **Criar reserva**.

**Resultado esperado:** o diálogo mostra "Reserva R-… criada.", a situação "Confirmada" e o total. **Anote o código da reserva.** Clique em **Fechar**.

**Roteamento das diárias para a empresa (reserva de empresa).** Em **Contas e caixa → Contas**, ou pelo botão **Conta** da reserva, abra a conta da reserva e clique em **Roteamento** (exige `billing.routing.manage` para alterar). Clique em **Nova regra**. Em "Conta de destino", escolha a conta da empresa; se a reserva ainda não tem uma, busque a empresa em "Abrir conta da empresa" e clique no nome dela (a conta nova vira o destino). Em "Quais lançamentos", clique em **Hospedagem** (o grupo das diárias). Deixe o **Início** na data operacional de hoje e o **Fim** vazio (sem fim) e clique em **Salvar regra**.

**Resultado esperado:** a lista de regras mostra "Regra de roteamento criada.", com o número da conta da empresa como destino, "Hospedagem", "A partir de … , sem fim" e "Ativa". A conferência da diária na conta da empresa é feita no check-out (seção 10).

**Reprovação:** a cotação vem vazia com UHs, tipos e preços cadastrados; a reserva nasce em outra situação que não "Confirmada"; uma mensagem com código técnico.

## 7. Check-in com ficha de registro

No menu, clique em **Recepção**, na aba **Chegadas**, e na linha da reserva do passo 6. No detalhe, clique em **Fazer check-in**.

**Resultado esperado:** abre o diálogo "Check-in", com as UHs sugeridas. Clique em **Alocar** numa UH "Pronta" e, no pé do diálogo, em **Fazer check-in**. O diálogo mostra "Check-in feito na UH …".

Clique em **Abrir ficha de registro**.

**Resultado esperado:** abre o visualizador "Ficha de registro — R-…" com a ficha em PDF, com o código da reserva e a UH. Clique em **Salvar como…** ou em **Imprimir**, se quiser, e em **Fechar**.

**Reprovação:** o check-in falha numa UH "Pronta"; a ficha não abre ou é de outra reserva; o documento do hóspede aparece por extenso; uma mensagem com código técnico.

## 8. Lançamento na conta

Na aba **Hospedados**, clique na linha da reserva e, no detalhe, em **Conta**. Na conta, clique em **Lançar**, escolha o código de Alimentos e bebidas, deixe **Quantidade** com 1, em **Valor unitário** digite `20,00` e clique em **Lançar**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, a tabela ganha o lançamento de R$ 20,00 e o "Saldo" sobe o valor do lançamento (com a taxa de serviço, se o hotel a cobra).

**Reprovação:** o saldo não muda depois de lançar; um clique duplo cria dois lançamentos; uma mensagem com código técnico.

## 9. Pagamento manual

Receber pede um turno de caixa aberto. No menu, clique em **Contas e caixa**; na aba **Caixa**, escolha o ponto de caixa, digite o **Fundo de troco** e clique em **Abrir turno**. Volte à conta da reserva (seção 8) e, em "Pagamentos", clique em **Receber**.

**Resultado esperado:** abre o diálogo "Receber pagamento", com a "Forma de pagamento" ("Dinheiro" marcado), o "Valor" já com o saldo da conta e o "Valor entregue (opcional)".

Deixe o valor sugerido, escolha a forma e clique em **Receber**, no pé do diálogo.

**Resultado esperado:** o diálogo fecha, o painel mostra "Pagamento registrado." e a seção "Pagamentos" ganha a linha do recebimento. O "Saldo" fica em zero.

**Reprovação:** o pagamento entra em dobro com um clique duplo; o saldo não cai; uma mensagem com código técnico.

## 10. Check-out

No menu, clique em **Recepção**, na aba **Saídas**, na linha da reserva e, no detalhe, em **Check-out**.

**Resultado esperado:** abre o diálogo "Check-out", com "Nada pendente nas contas e nas cauções." e a conta sem saldo devido.

**Se você criou a regra de roteamento (seção 6):** a diária da noite da chegada é lançada pelo próprio check-out, já roteada, e o check-out só conclui com saldo zero em todas as contas da reserva. Clique em **Concluir check-out**: o servidor recusa e o diálogo mostra o saldo devido, com o número da conta da empresa e "Falta receber" no valor da diária, e a conta do hóspede sem saldo. É a conferência de que a diária está na conta da empresa, e não na do hóspede. Até o M10 não há contas a receber: receba também o saldo da conta da empresa (abra a conta da empresa no diálogo **Conta** da reserva e use **Receber**, como na seção 9) e volte ao check-out.

Clique em **Concluir check-out**.

**Resultado esperado:** o diálogo mostra "Check-out concluído.". Clique em **Fechar**: a reserva sai da aba **Hospedados**. No menu **Governança**, o ladrilho da UH passa a "Suja".

**Reprovação:** o check-out conclui com saldo devido; a UH continua ocupada no mapa; uma mensagem com código técnico.

## 11. Fechamento do dia

**Antes de clicar no botão:** o fechamento manual avança a data operacional da VPS. Ele lança as diárias, marca os não comparecimentos e muda a data de trabalho do hotel; não pode ser desfeito. No ensaio geral, só se fecha o dia com dados de ensaio, antes da carga real. Com os dados reais do hotel no servidor, não faça este passo como teste.

No menu, clique em **Fechamento do dia**.

**Resultado esperado:** aparecem as abas "Pendências" e "Execuções". Em "Pendências": "Contas com saldo", "Turnos de caixa abertos", "Envios à FNRH pendentes" e "Pix a alocar". Feche antes o turno de caixa da seção 9, em **Contas e caixa**, se ele ainda estiver aberto.

Confira que as pendências estão resolvidas e clique em **Fechar o dia**. O app pergunta "Fechar o dia …?" com a data operacional; confirme só se for um ensaio com dados de ensaio.

**Resultado esperado:** a aba "Execuções" mostra o fechamento registrado, com as etapas e sem pendências abertas, e a data operacional avança um dia.

**Reprovação:** o fechamento roda com pendências abertas sem avisar; a data operacional não avança; uma mensagem com código técnico.

**Pendência da FNRH que não se resolve.** Na abertura, a integração com a FNRH não está configurada no servidor: os envios ficam em "Envios à FNRH pendentes" e não saem dali, por mais que se tente. Eles não impedem o fechamento. Para cada um, registre o hóspede à mão no sistema da FNRH, como o hotel já faz, anote o código da reserva e feche o dia. A lista é tratada quando o responsável pelo servidor configurar a integração.

**Depois do ensaio geral: limpar o banco da VPS.** O ensaio deixa no servidor a reserva, o check-in, o lançamento, o pagamento e a data operacional avançada pelo fechamento. Antes da carga real dos cadastros do hotel, o responsável pelo servidor limpa ou recria o banco da VPS, pelo procedimento do servidor (`docs/operacao/implantacao.md`, no repositório do servidor), na seção "Depois do ensaio geral: limpar o banco e a data operacional da abertura". Essa seção atende o pedido `PF-09` do front e está na build do servidor da inauguração. Na abertura real, a VPS tem de estar com a data operacional do dia da abertura. Antes do primeiro check-in, confira a data no topo do app: se for outra, não lance nada e avise o responsável pelo servidor.

## 12. Problemas comuns

| O que aparece | O que fazer |
|---|---|
| "O certificado do servidor não é válido para este endereço ou não é confiável. Confira o endereço e a data e a hora deste computador." | Confira a data e a hora do Windows (devem estar automáticas e certas) e o endereço digitado: use o nome da VPS, nunca o IP no lugar do nome. Se continuar, avise o responsável pelo servidor: o certificado pode estar vencido ou emitido para outro nome. O app não tem opção de ignorar o certificado, e não deve ter. |
| Ao abrir pelo `Zeny.cmd`, aparece o diálogo "Java Virtual Machine Launcher" / "A Java Exception has occurred" (ou, no PowerShell, `java -jar` mostra `UnsupportedClassVersionError`), ou o comando `java` aparece como "não reconhecido" | O JDK 25 não está instalado ou não é o que o Windows usa (o `javaw` do `Zeny.cmd` mostra o diálogo; o `java -jar` no PowerShell mostra `UnsupportedClassVersionError`). Instale o JDK 25, abra um PowerShell novo e confira com `java -version`. |
| "Não foi possível falar com o servidor. Confira o endereço e a rede." | Confira a rede do computador, o endereço digitado (com `https://`, sem barra nem caminho no fim) e se a VPS está no ar (pergunte ao responsável pelo servidor). |
| "Endereço inválido. Use https://endereço ou http://endereço:porta." | O endereço tem erro de digitação ou não começa com `https://`. Digite só `https://<endereço da VPS>`. |
| "Endereço sem criptografia fora da rede local. Use https://endereço." | O endereço digitado não começa com `https://` e não é da rede local do hotel. Sem criptografia, a senha iria aberta pela internet, e o app recusa. Digite `https://<endereço da VPS>`. |
| "Informe só o endereço e a porta, sem caminho." | O endereço digitado tem um caminho depois do nome (por exemplo `/api`). Digite só `https://<endereço da VPS>`, sem nada depois. |
| Ao abrir pelo `Zeny.cmd`, uma janela mostra "Java não encontrado." e pede para apertar uma tecla | O `Zeny.cmd` não achou o JDK 25 do Temurin, nem o `JAVA_HOME`, nem um `javaw` no `PATH`. Instale o JDK 25 como no `LEIA-ME.md` e abra o Zeny de novo. |
| O Mapa de UHs não muda sozinho: a barra do mapa fica em "Conectando…", "Reconectando…" ou "Desconectado", ou a mudança de outra pessoa não aparece | Clique em **Tentar de novo**, se aparecer, e confira a rede. Se continuar, o tempo real (SSE) não está passando pelo proxy da VPS: avise o responsável pelo servidor, que confere o teste do proxy (evento `ready` e heartbeat) em `docs/operacao/implantacao.md` do servidor. |
| Chegou uma versão nova do Zeny (um pacote de produção novo) | Feche o app. Troque `C:\Zeny\app\zeny-desktop.jar` e os arquivos `Zeny.cmd`, `LEIA-ME.md`, `roteiro-inauguracao.md` e `VERSAO.txt` pelos do pacote novo, sem apagar a pasta `C:\Zeny`. O atalho da área de trabalho continua valendo, e o endereço do servidor salvo também. Abra o app e confira, no `VERSAO.txt`, que é a versão nova. |
| Esqueci a senha | Peça ao responsável pelo servidor para redefinir; a troca da senha inicial aparece de novo no próximo login. |
