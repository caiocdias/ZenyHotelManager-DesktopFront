@echo off
rem Abre o Zeny Hotel Manager sem janela de console. Precisa do JDK 25 no PATH (javaw).
start "" javaw -jar "%~dp0app\zeny-desktop.jar"
