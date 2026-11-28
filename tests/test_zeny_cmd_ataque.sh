#!/usr/bin/env bash
# Ataque do testador (M7 E18) ao tools/prod-package/Zeny.cmd, por inspeção do texto (o cmd.exe não roda aqui):
# codificação que o cmd.exe lê, a mensagem pt-BR depois do chcp 65001, o rótulo do salto e o JAR só com o javaw achado.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

cmd_file="$ROOT/tools/prod-package/Zeny.cmd"
text="$(tr -d '\r' <"$cmd_file")"

# Linha da primeira ocorrência de TEXTO (vazio se nenhuma).
line_of() { grep -nF -- "$1" <<<"$text" | head -1 | cut -d: -f1; }

# BOM antes do @echo off faz o cmd.exe ler "﻿@echo" como comando e ecoar o resto.
assert_eq "@echo off" "$(head -1 <<<"$text")" "Zeny.cmd começa em @echo off, sem BOM"

# Só a mensagem pode ter acento, e só depois do chcp 65001 (senão o console mostra "nÃ£o").
non_ascii="$(LC_ALL=C grep -n '[^ -~]' <<<"$text" | cut -d: -f1 | tr '\n' ' ')"
msg="$(line_of 'Java não encontrado')"
chcp="$(line_of 'chcp 65001')"
assert_eq "$msg " "$non_ascii" "Zeny.cmd só tem não-ASCII na linha da mensagem"
if [[ -z "$chcp" || -z "$msg" ]] || ((chcp >= msg)); then
  _assert_fail "Zeny.cmd troca para UTF-8 (chcp 65001) antes da mensagem"
fi

# O salto para o rótulo: um único :abrir, depois do exit /b 1, e o start só depois dele.
assert_eq "1" "$(grep -c '^:abrir$' <<<"$text")" "Zeny.cmd tem um único rótulo :abrir"
label="$(line_of ':abrir')"
exit_line="$(line_of 'exit /b 1')"
start_line="$(line_of 'start "" "%JAVAW%"')"
goto_line="$(line_of 'if defined JAVAW goto abrir')"
for v in label exit_line start_line goto_line; do
  [[ -n "${!v}" ]] || _assert_fail "Zeny.cmd tem $v"
done
if [[ -n "$goto_line" && -n "$exit_line" && -n "$label" && -n "$start_line" ]]; then
  ((goto_line < exit_line && exit_line < label && label < start_line)) ||
    _assert_fail "Zeny.cmd: goto antes da mensagem, exit /b 1 antes do rótulo, start depois dele"
fi

# Nenhum outro javaw é chamado fora do achado, e o JAVAW começa vazio (não herda o do ambiente).
assert_eq "1" "$(grep -c 'start ' <<<"$text")" "Zeny.cmd tem um único start"
assert_eq "0" "$(grep -c 'start "" javaw' <<<"$text")" "Zeny.cmd não chama o javaw do PATH direto"
set_empty="$(line_of 'set "JAVAW="')"
first_use="$(grep -n 'JAVAW=' <<<"$text" | sed -n 2p | cut -d: -f1)"
if [[ -z "$set_empty" || -z "$first_use" ]] || ((set_empty >= first_use)); then
  _assert_fail "Zeny.cmd zera o JAVAW antes de procurar"
fi
assert_contains "$text" "setlocal" "Zeny.cmd não vaza o JAVAW para o console de quem o chamou"

# O PATH não troca um javaw já achado: o for do where para no primeiro.
assert_contains "$text" "if not defined JAVAW for /f" "Zeny.cmd só busca no PATH sem javaw achado"
assert_contains "$text" "do if not defined JAVAW set" "Zeny.cmd fica com o primeiro javaw do PATH"

finish
