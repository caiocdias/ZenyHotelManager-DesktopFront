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
| UHs e tipos | tela da etapa E01 do recorte (quando concluída) ou carga inicial (E17) |
| Temporadas e planos | tela da etapa E02 do recorte (quando concluída) ou carga inicial (E17) |
| Preços | tela da etapa E03 do recorte (quando concluída) ou carga inicial (E17) |
| Usuários e roles | tela da etapa E05 do recorte (quando concluída) ou carga inicial (E17) |
| Caixas e códigos | tela da etapa E07 do recorte (quando concluída) ou carga inicial (E17) |

Nota: cada etapa do recorte atualiza a sua linha quando é concluída, trocando a carga inicial pela tela dela.

**Resultado esperado:** os cadastros acima existem no servidor antes de seguir (pela tela da etapa ou pela carga inicial). Sem eles, a reserva da seção 6 não encontra UH, preço nem plano.

## 5. Mapa de UHs ao vivo

No menu, clique em **Governança**.

**Resultado esperado:** aparece o Mapa de UHs, com um ladrilho por UH, com o número, o status de ocupação e o de governança.

Peça a outra pessoa (ou abra o app num segundo computador) para mudar o status de uma UH.

**Resultado esperado:** o ladrilho dessa UH muda de cor e de status na sua tela em alguns segundos, sem você clicar em nada.

**Reprovação:** o mapa não muda sem recarregar; a lista de UHs fica vazia com os cadastros feitos.

## 6. Reserva manual

No menu, clique em **Reservas**, na aba **Disponibilidade e cotação**. Digite a **Chegada** (a data operacional de hoje), a **Saída** (dois dias depois), deixe **Adultos** com 2 e clique em **Cotar**. Na oferta que quiser, clique em **Reservar**.

**Resultado esperado:** abre o diálogo "Nova reserva", com o resumo da oferta e o total.

Na seção "Titular", busque o hóspede por nome e clique em **Escolher** (ou cadastre-o). Clique em **Criar reserva**.

**Resultado esperado:** o diálogo mostra "Reserva R-… criada.", a situação "Confirmada" e o total. **Anote o código da reserva.** Clique em **Fechar**.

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

## 12. Problemas comuns

| O que aparece | O que fazer |
|---|---|
| "O certificado do servidor não é válido para este endereço ou não é confiável. Confira o endereço e a data e a hora deste computador." | Confira a data e a hora do Windows (devem estar automáticas e certas) e o endereço digitado: use o nome da VPS, nunca o IP no lugar do nome. Se continuar, avise o responsável pelo servidor: o certificado pode estar vencido ou emitido para outro nome. O app não tem opção de ignorar o certificado, e não deve ter. |
| Ao abrir pelo `Zeny.cmd`, aparece o diálogo "Java Virtual Machine Launcher" / "A Java Exception has occurred" (ou, no PowerShell, `java -jar` mostra `UnsupportedClassVersionError`), ou o comando `java` aparece como "não reconhecido" | O JDK 25 não está instalado ou não é o que o Windows usa (o `javaw` do `Zeny.cmd` mostra o diálogo; o `java -jar` no PowerShell mostra `UnsupportedClassVersionError`). Instale o JDK 25, abra um PowerShell novo e confira com `java -version`. |
| "Não foi possível falar com o servidor. Confira o endereço e a rede." | Confira a rede do computador, o endereço digitado (com `https://`, sem barra nem caminho no fim) e se a VPS está no ar (pergunte ao responsável pelo servidor). |
| "Endereço inválido. Use https://endereço ou http://endereço:porta." | O endereço tem erro de digitação ou não começa com `https://`. Digite só `https://<endereço da VPS>`. |
| "Informe só o endereço e a porta, sem caminho." | O endereço digitado tem um caminho depois do nome (por exemplo `/api`). Digite só `https://<endereço da VPS>`, sem nada depois. |
| Esqueci a senha | Peça ao responsável pelo servidor para redefinir; a troca da senha inicial aparece de novo no próximo login. |
