# Zeny Hotel Manager: instalação no Windows

Esta pasta é o pacote de produção do Zeny Hotel Manager. Ela tem o app (`app\zeny-desktop.jar`), o atalho `Zeny.cmd`, o roteiro `roteiro-inauguracao.md` e o `VERSAO.txt`, que diz de qual versão o pacote saiu. O app fala com o servidor do hotel (a VPS) por HTTPS; não há servidor nem banco de dados neste computador.

## 1. Instalar o JDK 25

1. Baixe o **Eclipse Temurin 25** (JDK 25), instalador `.msi` para Windows x64, no site do Adoptium (adoptium.net).
2. Execute o instalador. Na tela de recursos, ative **Set JAVA_HOME variable** e **Add to PATH**.
3. Feche todas as janelas do PowerShell e abra um **Windows PowerShell novo** (menu Iniciar, digite `PowerShell`). Confira:

```powershell
java -version
```

**Resultado esperado:** a primeira linha diz versão `25` (por exemplo, `openjdk version "25.0.1"`). Outra versão, ou `java` não reconhecido: refaça a instalação marcando as duas opções acima e abra outro PowerShell.

## 2. Conferir data, hora e fuso

Em Configurações, Hora e idioma, Data e hora, deixe ligados **Definir a hora automaticamente** e **Definir o fuso horário automaticamente**. O certificado do servidor só vale na data certa: com o relógio errado, o app recusa a conexão.

## 3. Copiar a pasta e criar o atalho

1. Crie a pasta `C:\Zeny` e copie para dentro dela todo o conteúdo desta pasta.
2. Dê um clique com o botão direito em `Zeny.cmd`, escolha **Enviar para > Área de trabalho (criar atalho)**.
3. Dê um duplo clique no atalho. O app abre sem janela preta. O `Zeny.cmd` usa o JDK 25 do Temurin instalado no passo 1 mesmo que outro Java venha antes no `PATH`; sem nenhum Java, ele mostra "Java não encontrado." e espera uma tecla.

## 4. Primeiro login

Na tela de entrada, no campo **Servidor**, digite `https://<endereço da VPS>`, o endereço que o responsável pelo servidor lhe deu, sem barra nem caminho no fim. Clique em **Testar**, depois entre com o seu login e a senha inicial. O app pede a troca da senha na primeira entrada.

## 5. Roteiro de inauguração

O passo a passo da inauguração, com o resultado esperado de cada passo e os problemas comuns, está em `roteiro-inauguracao.md`, nesta pasta.
