#!/usr/bin/env bash
# M8 E01 (ADR 0018, Review Focus 5): o pacote de produção (tools/prod-package/package.sh) não leva o provedor falso de
# pagamentos: nem o mock, nem a ação do operador, nem o fake-psp.sh, nem os stubs, nem a configuração FAKE_PSP, nem
# a trava allow-fake-provider, nem o TEF habilitado. O front falso tem as árvores reais tools/ (com server-env/ e
# fake-psp/) para provar que nada de tools/server-env/ entra por arrasto; sem servidor nem Docker.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"

front="$tmp/front"
make_fake_front "$front"
write_fake_pin "$front" "$srv" "$FAKE_C1"
_fgit "$front" add -A >/dev/null
_fgit "$front" commit -q --allow-empty -m pin
make_fake_jars "$front"
printf '# Roteiro de inauguração falso\n\nTexto de teste.\n' >"$front/docs/demo/roteiro-inauguracao.md"

# O front falso tem mesmo o provedor falso em tools/server-env/ (senão o teste não provaria nada).
assert_file "$front/tools/server-env/fake-psp.sh" "o front falso tem o fake-psp.sh"
assert_file "$front/tools/server-env/fake-psp/mappings.json" "o front falso tem os stubs"
assert_contains "$(cat "$front/tools/server-env/compose.override.yaml")" "FAKE_PSP" "o override do front falso tem o FAKE_PSP"

pkg="$front/build/prod-package"
assert_exit 0 "o prod-package.sh sai com 0" -- bash "$front/tools/prod-package/package.sh"
assert_file "$pkg/app/zeny-desktop.jar" "o pacote de produção tem o JAR"

# Nenhum arquivo ou pasta do provedor falso, pelo nome.
nomes="$(cd "$pkg" && find . | LC_ALL=C sort)"
for nome in fake-psp mappings.json compose.override.yaml wiremock; do
  assert_not_contains "$nomes" "$nome" "o pacote de produção não tem arquivo $nome"
done

# Nenhum texto do provedor falso, do TEF habilitado nem da trava dele em arquivo de texto do pacote (o JAR é binário
# de teste, sem esses textos).
for texto in FAKE_PSP fake-psp FAKEPSP allow-fake-provider ALLOWFAKEPROVIDER allow_fake_provider \
  PAYMENTS_TEF_ENABLED payments.tef zeny-front-acoes wiremock; do
  achados="$(grep -rIil -e "$texto" "$pkg" 2>/dev/null)"
  assert_eq "" "$achados" "nenhum arquivo do pacote de produção cita $texto"
done

# A origem do pacote de produção também não cita o provedor falso (nem o LEIA-ME, nem o script).
for origem in "$ROOT/tools/prod-package/LEIA-ME.md" "$ROOT/tools/prod-package/package.sh" "$ROOT/tools/prod-package/Zeny.cmd"; do
  assert_eq "" "$(grep -il -e 'fake-psp' -e 'FAKE_PSP' -e 'allow-fake-provider' "$origem")" \
    "$(basename "$origem") não cita o provedor falso"
done

finish
