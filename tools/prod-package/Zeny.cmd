@echo off
rem Abre o Zeny Hotel Manager sem janela de console, com o javaw do JDK 25.
rem Ordem da busca: o JDK 25 do Eclipse Temurin, o JAVA_HOME e, por ultimo, o javaw do PATH.
setlocal
set "JAVAW="
for /d %%D in ("%ProgramFiles%\Eclipse Adoptium\jdk-25*") do if exist "%%D\bin\javaw.exe" set "JAVAW=%%D\bin\javaw.exe"
if not defined JAVAW if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javaw.exe" set "JAVAW=%JAVA_HOME%\bin\javaw.exe"
if not defined JAVAW for /f "delims=" %%J in ('where javaw 2^>nul') do if not defined JAVAW set "JAVAW=%%J"
if defined JAVAW goto abrir
chcp 65001 >nul
echo Java não encontrado. Instale o JDK 25 (Eclipse Temurin 25) conforme o LEIA-ME.md e abra o Zeny de novo.
pause
exit /b 1
:abrir
rem Nenhuma opcao de JVM herdada do ambiente (elas ligariam o simulador TEF ou outra propriedade).
set "JAVA_TOOL_OPTIONS="
set "JDK_JAVA_OPTIONS="
set "_JAVA_OPTIONS="
start "" "%JAVAW%" -jar "%~dp0app\zeny-desktop.jar"
