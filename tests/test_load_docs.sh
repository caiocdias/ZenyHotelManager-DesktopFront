#!/usr/bin/env bash
# Guia da carga inicial (M7 E17): docs/implantacao/carga-inicial.md cita cada seção do arquivo de carga e cada
# variável ZENY_LOAD_*, e nenhum documento atribui valor literal a senha ou PIN da carga (no padrão de
# tests/test_seed_jar_ataque.sh). Estático; não chama o Gradle. O teste prova que a busca acha um valor plantado.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

guide="$ROOT/docs/implantacao/carga-inicial.md"
load_dir="$ROOT/demo-seed/src/main/kotlin/com/zeny/desktop/seed/load"
assert_file "$guide" "docs/implantacao/carga-inicial.md existe"
text="$(cat "$guide" 2>/dev/null)"

# As seções do arquivo, como o leitor as conhece (o mapa SECTIONS do LoadFileReader).
sections="$(awk '/val SECTIONS =/ {on = 1} on && /^        \)$/ {exit} on' "$load_dir/LoadFileReader.kt" |
  grep -oE '^            "[A-Za-z]+" to' | grep -oE '[A-Za-z]+' | grep -vx to)"
assert_eq "10" "$(grep -c . <<<"$sections")" "as dez seções lidas do LoadFileReader"
for s in $sections; do
  assert_contains "$text" "\`$s\`" "guia cita a seção $s"
done

# As variáveis que a linha de comando lê (LoadArgs) e o prefixo das dos usuários.
vars="$(grep -ohE 'ZENY_LOAD_[A-Z_]+' "$load_dir/LoadArgs.kt" | sort -u)"
assert_contains "$vars" "ZENY_LOAD_ADMIN_PASSWORD" "LoadArgs lê ZENY_LOAD_ADMIN_PASSWORD"
for v in $vars; do
  assert_contains "$text" "$v" "guia cita a variável $v"
done

# O que o operador precisa saber antes de rodar.
for w in "--template" "--check" "https://" "zeny-load.jar" "demo-seed.jar" "dados fictícios" "pacote de produção" \
  "não apaga" "desativa" "reativa" "mescla" "mesmo arquivo" "apague o arquivo" ".env"; do
  assert_contains "$text" "$w" "guia cita: $w"
done

# O guia diz quais campos o "diferente do arquivo" compara, inclusive os que não compara.
for w in "Campos comparados" "Não comparados" "lastDoneOn" "as seções, os itens e a aplicabilidade" \
  "\`position\`, \`email\` e \`phone\`" "GET /permissions"; do
  assert_contains "$text" "$w" "guia, comparação no relatório: $w"
done

# literal ARQUIVO: as linhas que atribuem valor a uma senha ou PIN da carga ou passam segredo como argumento.
# O valor lido sem eco no PowerShell (Read-Host ou a conversão do SecureString) não é literal.
literal() {
  grep -nE -e 'ZENY_LOAD_[A-Z0-9_]*(PASSWORD|PIN)[A-Z0-9_]*\s*=\s*"?[^<"[:space:]]' \
    -e '--(admin-|admin-new-)?(password|pin)[ =]+[^<[:space:]`"]' "$1" |
    grep -vE 'ZENY_LOAD_[A-Z0-9_]*\s*=\s*(Read-Host |\[(System\.)?Net\.NetworkCredential\])'
}
# ps_literal ARQUIVO: as linhas do PowerShell que atribuem texto literal (mesmo o marcador) a uma ZENY_LOAD_*; o
# valor digitado no comando fica no histórico do PSReadLine, que fechar a janela não apaga.
ps_literal() {
  grep -nE '\$env:ZENY_LOAD_[A-Z0-9_]*\s*=\s*["'"'"']' "$1"
}
for d in "$guide" "$ROOT/README.md" "$ROOT/CLAUDE.md"; do
  nome="${d#"$ROOT"/}"
  achado="$(literal "$d")"
  [[ -z "$achado" ]] || _assert_fail "$nome atribui valor literal a senha ou PIN da carga" "$achado"
  achado="$(ps_literal "$d")"
  [[ -z "$achado" ]] || _assert_fail "$nome atribui texto literal a \$env:ZENY_LOAD_* no PowerShell" "$achado"
done

# O PowerShell lê o segredo sem eco e sem histórico; fechar a janela não é a garantia.
for w in "Read-Host -MaskInput" "Read-Host -AsSecureString" "NetworkCredential"; do
  assert_contains "$text" "$w" "guia ensina no PowerShell: $w"
done
assert_not_contains "$text" "feche a janela ao terminar" "guia não promete que fechar a janela basta"

# A busca acha o valor plantado e deixa passar o marcador <senha>.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
printf 'export ZENY_LOAD_USER_GOV_PIN=1234\n' >"$tmp/pin.md"
printf '$env:ZENY_LOAD_ADMIN_PASSWORD = "abc"\n' >"$tmp/ps.md"
printf 'zeny-load --admin-password segredo\n' >"$tmp/arg.md"
for f in pin ps arg; do
  [[ -n "$(literal "$tmp/$f.md")" ]] || _assert_fail "a busca não achou o valor plantado em $f.md"
done
printf '$env:ZENY_LOAD_ADMIN_PASSWORD = "<senha>"\n' >"$tmp/ps-marker.md"
printf "\$env:ZENY_LOAD_USER_GOV_PIN='1234'\n" >"$tmp/ps-single.md"
for f in ps ps-marker ps-single; do
  [[ -n "$(ps_literal "$tmp/$f.md")" ]] || _assert_fail "a busca do PowerShell não achou o literal em $f.md"
done
printf '$env:ZENY_LOAD_ADMIN_PASSWORD = Read-Host -MaskInput\nread -rs ZENY_LOAD_USER_GOV_PASSWORD\n' >"$tmp/ok.md"
assert_eq "" "$(literal "$tmp/ok.md")" "Read-Host e read -rs não contam como valor"
assert_eq "" "$(ps_literal "$tmp/ok.md")" "Read-Host não conta como literal do PowerShell"

# README, design e roteiro apontam a carga.
readme="$(cat "$ROOT/README.md")"
for w in ":demo-seed:load " ":demo-seed:loadJar" "demo-seed/build/libs/zeny-load.jar" "docs/implantacao/carga-inicial.md"; do
  assert_contains "$readme" "$w" "README cita $w"
done
assert_contains "$(cat "$ROOT/docs/superpowers/specs/2026-11-10-front-desktop-design.md")" \
  "e a carga inicial de implantação (\`seed.load\`), sem dado fictício" "design §6.1 cita a carga na linha do demo-seed"
rot="$(awk '/^## 4\. / {on = 1; next} on && /^## / {exit} on' "$ROOT/docs/demo/roteiro-inauguracao.md")"
for w in "zeny-load.jar" "--check" "carga-inicial.md"; do
  assert_contains "$rot" "$w" "roteiro, cadastros iniciais: cita $w"
done

finish
