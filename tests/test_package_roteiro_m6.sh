#!/usr/bin/env bash
# Trava da M6 E07: o pacote de demonstração exige e leva docs/demo/roteiro-m6.md, byte a byte, sem confundi-lo com o
# roteiro-m5.md e o roteiro-m8.md, que seguem indo no pacote. Fronts e servidores falsos; nenhum Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

tmp="$(mktemp -d)"
trap 'chmod -R u+rwX "$tmp" 2>/dev/null; rm -rf "$tmp"' EXIT

make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT STUB_IMAGE_PRESENT STUB_DOCKER_EXIT \
  COMPOSE_PROJECT_NAME COMPOSE_FILE COMPOSE_PROFILES

new_front() {
  make_fake_front "$1"
  write_fake_pin "$1" "$srv" "$FAKE_C1"
  _fgit "$1" add -A >/dev/null
  _fgit "$1" commit -q --allow-empty -m pin
  make_fake_jars "$1"
}
pkg_sh() { timeout 60 bash "$1/tools/server-env/package.sh"; }
exists() { [[ -e "$1" || -L "$1" ]] && echo 1 || echo 0; }
same() { cmp -s -- "$1" "$2" && echo 1 || echo 0; }
tree_sum() { (cd "$1" && find . -print | sort && find . -type f -print0 | sort -z | xargs -0 sha256sum) 2>&1; }

# --- 1. roteiro-m6 ausente: falha clara, sem pacote pela metade, e só o M6 é culpado ---
f1="$tmp/f1"
new_front "$f1"
rm -f -- "$f1/docs/demo/roteiro-m6.md"
assert_exit 1 "sem roteiro-m6 e sem pacote anterior: sai com 1" -- pkg_sh "$f1"
assert_contains "$ASSERT_OUT" "o roteiro docs/demo/roteiro-m6.md é versionado no front" "sem roteiro-m6: a mensagem cita o arquivo"
assert_not_contains "$ASSERT_OUT" "docs/demo/roteiro-m5.md" "sem roteiro-m6: não culpa o M5"
assert_not_contains "$ASSERT_OUT" "docs/demo/roteiro-m8.md" "sem roteiro-m6: não culpa o M8"
assert_eq "0" "$(exists "$f1/build/demo-package")" "sem roteiro-m6: nenhum build/demo-package criado pela metade"
printf '# Roteiro falso da M6\n\nOutro texto.\n' >"$f1/docs/demo/roteiro-m6.md"
assert_exit 0 "pacote bom (f1)" -- pkg_sh "$f1"
assert_eq "1" "$(same "$f1/docs/demo/roteiro-m6.md" "$f1/build/demo-package/roteiro-m6.md")" "pacote bom: o roteiro-m6.md vai byte a byte"
for m in 5 8; do
  assert_eq "1" "$(same "$f1/docs/demo/roteiro-m$m.md" "$f1/build/demo-package/roteiro-m$m.md")" "pacote bom: o roteiro-m$m.md segue indo, byte a byte"
  assert_eq "0" "$(same "$f1/build/demo-package/roteiro-m6.md" "$f1/build/demo-package/roteiro-m$m.md")" "pacote bom: os conteúdos do m6 e do m$m não se confundem"
done
antes="$(tree_sum "$f1/build/demo-package")"
rm -f -- "$f1/docs/demo/roteiro-m6.md"
assert_exit 1 "roteiro-m6 sumiu depois de um pacote bom: sai com 1" -- pkg_sh "$f1"
assert_eq "$antes" "$(tree_sum "$f1/build/demo-package")" "roteiro-m6 ausente: o pacote anterior fica byte a byte intacto"

# --- 2. roteiro-m6 que é diretório: não vira pacote ---
f2="$tmp/f2"
new_front "$f2"
rm -f -- "$f2/docs/demo/roteiro-m6.md"
mkdir "$f2/docs/demo/roteiro-m6.md"
assert_exit 1 "roteiro-m6 é diretório: sai com 1" -- pkg_sh "$f2"
assert_contains "$ASSERT_OUT" "docs/demo/roteiro-m6.md" "roteiro-m6 diretório: a mensagem cita o arquivo"

finish
