#!/usr/bin/env bash
# Trava da M7 E17: a carga inicial (pacote com.zeny.desktop.seed.load do demo-seed) não usa o catálogo fictício do
# seed, nem por import nem por nome qualificado. Estático; não chama o Gradle. O teste prova que a trava acha uma
# citação plantada numa cópia do pacote.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

load_dir="$ROOT/demo-seed/src/main/kotlin/com/zeny/desktop/seed/load"

# citacoes DIR: as linhas dos .kt de DIR que citam o pacote seed.data ou um dos catálogos fictícios.
citacoes() {
  grep -rnE --include='*.kt' \
    -e 'com\.zeny\.desktop\.seed\.(data|`data`)([^A-Za-z0-9_]|$)' \
    -e '(^|[^A-Za-z0-9_])(DemoCatalog|FictitiousDocuments|GuestCareCatalog)([^A-Za-z0-9_]|$)' \
    "$1"
}

if [[ ! -d "$load_dir" ]]; then
  _assert_fail "pacote da carga inexistente: ${load_dir#"$ROOT"/}"
  finish
fi
kts="$(find "$load_dir" -name '*.kt' -type f | wc -l | tr -d ' ')"
[[ "$kts" -gt 0 ]] || _assert_fail "pacote da carga sem nenhum .kt"

assert_eq "" "$(citacoes "$load_dir")" "a carga não cita o catálogo fictício"

# A trava acha cada forma de citação plantada numa cópia do pacote.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp -R "$load_dir" "$tmp/load"
plantas=(
  'import com.zeny.desktop.seed.data.DemoCatalog'
  'import com.zeny.desktop.seed.data.*'
  'val x = com.zeny.desktop.seed.data.SeedReport()'
  'val x = com.zeny.desktop.seed.`data`.SeedReport()'
  'val x = FictitiousDocuments.cpf(1)'
  'val x = GuestCareCatalog.build()'
  'val x = DemoCatalog.build(date)'
)
for planta in "${plantas[@]}"; do
  printf 'package com.zeny.desktop.seed.load\n\n%s\n' "$planta" >"$tmp/load/Plantado.kt"
  [[ -n "$(citacoes "$tmp/load")" ]] || _assert_fail "a trava não achou a citação plantada: $planta"
  rm -f "$tmp/load/Plantado.kt"
done
# Nomes que só contêm os do catálogo como parte não contam.
printf 'package com.zeny.desktop.seed.load\n\nval x = MyDemoCatalogs\nval y = "com.zeny.desktop.seed.database"\n' \
  >"$tmp/load/Parecido.kt"
assert_eq "" "$(citacoes "$tmp/load")" "nome parecido não é citação"

finish
