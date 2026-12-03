#!/usr/bin/env bash
# Ataque da etapa M0 E02 a docker/gate do servidor: save-images.sh e package.sh só podem olhar docker/compose.yaml.
# Complementa tests/test_package.sh com asserções ancoradas (docker/gate, compose.gate, zeny-gate, ...) e outros compose na árvore.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT STUB_IMAGE_PRESENT STUB_DOCKER_EXIT
stubpath="$(install_docker_stub "$tmp/stub")"
dlog="$tmp/stub/docker.log"

# Servidor com: gate cujo image é IDÊNTICO a uma do compose principal, imagens exclusivas do gate, e outros compose
# em docker/ (override, prod) com image: próprias.
srv="$tmp/ZenyHotelManager"
make_fake_server "$srv"
mkdir -p "$srv/docker/gate/fnrh-mock/mappings"
cat >"$srv/docker/gate/compose.gate.yaml" <<'YAML'
name: zeny-gate
services:
  db:
    image: postgres:18
  api:
    image: zeny-hotel-manager:gate
  fnrh-mock:
    image: "wiremock/wiremock:3.13.1"   # mock
YAML
printf 'image: so-do-readme:1\n' >"$srv/docker/gate/README.md"
printf '#!/usr/bin/env bash\necho rodando-gate\n' >"$srv/docker/gate/run-gate.sh"
chmod +x "$srv/docker/gate/run-gate.sh"
printf '{}\n' >"$srv/docker/gate/fnrh-mock/mappings/a.json"
# Arquivos do gate novos no servidor c942a356df5f (E02): nada deles pode vazar para fora de server/.
for g in lib-roteiro.sh lib-selftest.sh m5-roteiro.sh m6-roteiro.sh test/lib-edge-selftest.sh test/run-gate-selftest.sh; do
  mkdir -p "$srv/docker/gate/$(dirname "$g")"
  printf '#!/usr/bin/env bash\necho rodando-%s\n' "$g" >"$srv/docker/gate/$g"
  chmod +x "$srv/docker/gate/$g"
done
printf 'GATE_X=1\n' >"$srv/docker/gate/gate-env.sh"
printf 'services:\n  api:\n    image: override-intruso:1\n' >"$srv/docker/compose.override.yaml"
printf 'services:\n  api:\n    image: prod-intruso:1\n' >"$srv/docker/compose.prod.yaml"
_fgit "$srv" add -A >/dev/null
_fgit "$srv" commit -q -m "gate e outros compose"
cg="$(_fgit "$srv" rev-parse HEAD)"
f="$tmp/front"
make_fake_front "$f"
write_fake_pin "$f" "$srv" "$cg"
_fgit "$f" add -A >/dev/null
_fgit "$f" commit -q --allow-empty -m "pin"
make_fake_jars "$f"
export ZENY_SERVER_REPO="$srv"

# As duas imagens do provedor falso (mock e ação) vêm do override do front (M8 E01), depois das do compose principal.
fake_imgs="$(grep -E '^    image: (wiremock|python)' "$ROOT/tools/server-env/compose.override.yaml" | sed 's/^    image: //; s/@sha256:.*//' | tr '\n' ' ')"
fake_imgs="${fake_imgs% }"

# 1. save-images: as quatro imagens de docker/compose.yaml, na ordem, mais as do provedor falso, sem nada dos outros compose.
: >"$dlog"
assert_exit 0 "save-images com gate e outros compose" -- \
  env PATH="$stubpath" STUB_IMAGE_PRESENT=1 bash "$f/tools/server-env/save-images.sh" "$tmp/o.tar"
saveline="$(grep ' save -o ' "$dlog")"
assert_contains "$saveline" "save -o $tmp/o.tar zeny-hotel-manager:${cg:0:12} postgres:18 pgsty/minio:RELEASE.2026-08-04T00-00-00Z caddy:2.11-alpine $fake_imgs" "as quatro imagens do compose principal, na ordem, e as do provedor falso"
assert_eq "1" "$(grep -o 'postgres:18' <<<"$saveline" | wc -l)" "postgres:18 do gate não duplica a do compose principal"
for bad in zeny-hotel-manager:gate wiremock/wiremock:3.13.1 so-do-readme override-intruso prod-intruso; do
  assert_not_contains "$saveline" "$bad" "save-images não inclui $bad"
done
assert_eq "6" "$(wc -w <<<"${saveline#*save -o $tmp/o.tar }")" "seis imagens no save (quatro do compose, mock e ação)"

# 2. Imagem ausente: o erro lista só imagens do compose principal; nenhuma consulta (inspect) às do gate.
: >"$dlog"
assert_exit 2 "save-images com imagens ausentes e gate na árvore" -- \
  env PATH="$stubpath" STUB_IMAGE_PRESENT=0 bash "$f/tools/server-env/save-images.sh" "$tmp/o2.tar"
for bad in zeny-hotel-manager:gate wiremock/wiremock:3.13.1 override-intruso prod-intruso; do
  assert_not_contains "$ASSERT_OUT" "$bad" "erro de imagem ausente não cita $bad"
  assert_not_contains "$(cat "$dlog")" "$bad" "docker não é consultado sobre $bad"
done
assert_contains "$ASSERT_OUT" "zeny-hotel-manager:${cg:0:12}" "erro cita a imagem do servidor fixado"

# 3. package.sh: gate vem do git archive, mas nada fora de server/ o referencia nem o torna executável pelo fluxo.
assert_exit 0 "package.sh com gate e outros compose" -- bash "$f/tools/server-env/package.sh"
pkg="$f/build/demo-package"
assert_file "$pkg/server/docker/gate/compose.gate.yaml" "gate no pacote só dentro de server/"
# Os arquivos novos do gate (c942a356df5f) vão no pacote, e só dentro de server/docker/gate/ (inclusive test/).
for g in lib-roteiro.sh lib-selftest.sh m5-roteiro.sh m6-roteiro.sh gate-env.sh test/lib-edge-selftest.sh test/run-gate-selftest.sh; do
  assert_file "$pkg/server/docker/gate/$g" "$g do gate no pacote, em server/docker/gate/"
  assert_eq "" "$(find "$pkg" -name "$(basename "$g")" -not -path "$pkg/server/docker/gate/*" -print)" "$g só em server/docker/gate/"
done
anchored='docker/gate|compose\.gate|zeny-gate|run-gate|gate-env|m5-roteiro|m6-roteiro|lib-roteiro|lib-selftest|lib-edge-selftest|run-gate-selftest|fnrh-mock|wiremock/wiremock'
# O wiremock do provedor falso do front (M8 E01) está no override: some só a referência exata dele (com o digest, e a
# forma sem digest do tar), qualquer outro wiremock fora de server/ continua sendo do gate.
override_ref="$(grep -E '^    image: wiremock' "$ROOT/tools/server-env/compose.override.yaml" | sed 's/^    image: //')"
hits=""
while IFS= read -r f; do
  if sed -e "s|${override_ref}||g" -e "s|${override_ref%@*}||g" "$pkg/$f" | grep -qE "$anchored"; then hits+="$f "; fi
done < <(cd "$pkg" && grep -rIlE "$anchored" . --exclude-dir=server | sed 's|^\./||' || true)
assert_eq "" "$hits" "nenhum arquivo do pacote fora de server/ referencia o gate"
assert_not_contains "$(cat "$pkg/compose.override.yaml")" "gate" "override sem gate"
assert_not_contains "$(cat "$pkg/server-pin.properties" "$pkg/VERSAO.txt")" "gate" "pin e VERSAO sem gate"
svc="$(grep -E '^  [a-z-]+:$' "$pkg/compose.override.yaml" | tr -d ' :' | tr '\n' ' ')"
# O override declara só serviços do próprio servidor (api, migrate, db, proxy), o provedor falso do front (fake-psp e
# fake-psp-acao) e os de operação que ele desliga por profile; nunca um serviço de gate.
assert_eq "api fake-psp fake-psp-acao migrate db proxy backup backup-target-certs storage-mirror prometheus alertmanager " "$svc" "override só declara serviços do servidor (nenhum de gate)"
assert_not_contains "$svc" "gate" "override sem serviço de gate"
assert_not_contains "$svc" "fnrh" "override sem mock do FNRH"
assert_eq "0" "$(grep -cE 'docker/gate|run-gate|compose\.gate|-f [^ ]*gate' "$pkg/LEIA-ME.md")" "LEIA-ME sem comando que rode o gate"
leia_gate='docker/gate|run-gate|compose\.gate|-f [^ ]*gate|m[0-9]+-roteiro|lib-roteiro|gate-env|selftest'
assert_eq "0" "$(grep -cE "$leia_gate" "$pkg/LEIA-ME.md")" "LEIA-ME sem roteiro, selftest nem gate-env do gate"
assert_eq "" "$(find "$pkg" \( -name '.env' -o -name '*.env' \) -print)" "pacote sem .env"

# 4. Compose REAL do pin (o de api/server-pin.properties, só leitura) e as pastas novas do servidor: nada de docker/gate, prod,
#    backup, alertmanager, prometheus nem postgres fora de server/, nem no LEIA-ME, no override ou no VERSAO.
real_srv="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && server_repo' _ "$ROOT" 2>/dev/null)"
pin_c="$(sed -n 's/^commit=//p' "$ROOT/api/server-pin.properties" 2>/dev/null)"
if [[ -z "$real_srv" || -z "$pin_c" ]] || ! git -C "$real_srv" cat-file -e "$pin_c:docker/compose.yaml" 2>/dev/null; then
  skip_case "pin real: compose do servidor fixado ausente"
else
  srv4="$tmp/srv4"
  make_fake_server "$srv4"
  git -C "$real_srv" show "$pin_c:docker/compose.yaml" >"$srv4/docker/compose.yaml"
  for d in prod backup alertmanager prometheus postgres gate; do
    mkdir -p "$srv4/docker/$d"
    printf 'image: intruso-%s:1\n# docker/%s docker/gate docker/prod backup-roteiro\n' "$d" "$d" >"$srv4/docker/$d/arquivo.txt"
  done
  printf '#!/usr/bin/env bash\necho ops\n' >"$srv4/docker/prod/preflight.sh"
  printf '#!/usr/bin/env bash\necho ops\n' >"$srv4/docker/backup/backup-roteiro.sh"
  _fgit "$srv4" add -A >/dev/null
  _fgit "$srv4" commit -q -m "compose real do pin"
  c4="$(_fgit "$srv4" rev-parse HEAD)"
  f4="$tmp/front4"
  make_fake_front "$f4"
  write_fake_pin "$f4" "$srv4" "$c4"
  _fgit "$f4" add -A >/dev/null
  _fgit "$f4" commit -q --allow-empty -m "pin"
  make_fake_jars "$f4"
  export ZENY_SERVER_REPO="$srv4"

  : >"$dlog"
  assert_exit 0 "save-images com o compose real do pin" -- \
    env PATH="$stubpath" STUB_IMAGE_PRESENT=1 bash "$f4/tools/server-env/save-images.sh" "$tmp/o4.tar"
  saveline4="$(grep ' save -o ' "$dlog")"
  for bad in intruso prom/prometheus prom/alertmanager ':dev'; do
    assert_not_contains "$saveline4" "$bad" "pin real: save-images não inclui $bad"
  done
  assert_contains "$saveline4" "zeny-postgres:${c4:0:12}" "pin real: save-images inclui o zeny-postgres do commit"

  assert_exit 0 "package.sh com o compose real do pin" -- bash "$f4/tools/server-env/package.sh"
  pkg4="$f4/build/demo-package"
  ops='docker/(gate|prod|backup|alertmanager|prometheus)|compose\.prod|compose\.restore|backup-roteiro|preflight|intruso'
  hits4="$(cd "$pkg4" && grep -rIlE "$ops" . --exclude-dir=server || true)"
  assert_eq "" "$hits4" "pin real: nenhum arquivo do pacote fora de server/ cita gate, prod nem operação"
  for d in prod backup alertmanager prometheus gate; do
    assert_eq "" "$(find "$pkg4" -path "*/docker/$d" -not -path "$pkg4/server/*" -print)" "pin real: docker/$d só dentro de server/"
  done
  assert_eq "0" "$(grep -cE "$ops" "$pkg4/LEIA-ME.md")" "pin real: LEIA-ME do pacote sem gate, prod nem operação"
  assert_eq "" "$(find "$pkg4" \( -name '.env' -o -name '*.env' \) -print)" "pin real: pacote sem .env"
  export ZENY_SERVER_REPO="$srv"
fi

finish
