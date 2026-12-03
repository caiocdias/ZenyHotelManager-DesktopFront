#!/usr/bin/env bash
# save-images.sh e package.sh com um servidor no formato do pin db424c51c752: o compose tem serviços de
# operação (backup, prometheus, alertmanager, espelho, destino simulado) e pastas docker/ novas.
# O pacote salva só as imagens dos serviços que sobem e nunca referencia gate, prod nem backup do servidor.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

# A M8 E08 acrescentou o roteiro-m8.md ao pacote (o package.sh o exige); o fixtures.sh é congelado, então o roteiro
# falso da M8 entra aqui, depois do make_fake_jars.
make_fake_jars_m8() {
  make_fake_jars "$1" && printf '# Roteiro falso da M8\n\nTexto de teste.\n' >"$1/docs/demo/roteiro-m8.md"
}

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

srv="$tmp/ZenyHotelManager"
make_fake_server "$srv"
cat >"$srv/docker/compose.yaml" <<'YAML'
name: zeny
services:
  api:
    build:
      context: ..
    image: zeny-hotel-manager:dev
  migrate:
    image: zeny-hotel-manager:dev
  db:
    build:
      context: ..
    image: zeny-postgres:dev
  storage:
    image: pgsty/minio:RELEASE.2026-08-04T00-00-00Z
  storage-init:
    image: pgsty/minio:RELEASE.2026-08-04T00-00-00Z
  proxy:
    image: caddy:2.11-alpine
  backup:
    image: zeny-postgres:dev
  storage-mirror:
    image: pgsty/minio:RELEASE.2026-08-04T00-00-00Z
  prometheus:
    image: prom/prometheus:v3.16.0
  alertmanager:
    image: prom/alertmanager:v0.35.1
  backup-target-certs:
    image: zeny-postgres:dev
    profiles: [backup-target-local]
  backup-target:
    image: quay.io/minio/minio:destino-simulado
    profiles: [backup-target-local]
volumes:
  db-data:
YAML
for d in prod backup alertmanager prometheus postgres gate; do mkdir -p "$srv/docker/$d"; done
printf '#!/usr/bin/env bash\n' >"$srv/docker/prod/preflight.sh"
printf '#!/usr/bin/env bash\n' >"$srv/docker/backup/backup-roteiro.sh"
printf 'FROM scratch\n' >"$srv/docker/postgres/Dockerfile"
printf 'global:\n' >"$srv/docker/prometheus/prometheus.yml"
printf 'route:\n' >"$srv/docker/alertmanager/alertmanager.yml"
printf 'image: so-do-readme:1\n' >"$srv/docker/gate/README.md"
_fgit "$srv" add -A >/dev/null
_fgit "$srv" commit -q -m "compose do pin com serviços de operação"
commit="$(_fgit "$srv" rev-parse HEAD)"
tag="${commit:0:12}"
export ZENY_SERVER_REPO="$srv"
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT STUB_IMAGE_PRESENT STUB_DOCKER_EXIT

stubpath="$(install_docker_stub "$tmp/stub")"
dlog="$tmp/stub/docker.log"
front="$tmp/front"
make_fake_front "$front"
write_fake_pin "$front" "$srv" "$commit"
_fgit "$front" add -A >/dev/null
_fgit "$front" commit -q --allow-empty -m "pin"
make_fake_jars_m8 "$front"

# --- save-images: só os serviços que sobem ---
: >"$dlog"
assert_exit 0 "save-images sai com 0" -- \
  env PATH="$stubpath" STUB_IMAGE_PRESENT=1 STUB_ABSENT="wiremock/wiremock:3.13.2 python:3.13-slim" \
  bash "$front/tools/server-env/save-images.sh" "$tmp/i.tar"
saveline="$(grep ' save -o ' "$dlog")"
for img in "zeny-hotel-manager:$tag" "zeny-postgres:$tag" pgsty/minio:RELEASE.2026-08-04T00-00-00Z caddy:2.11-alpine; do
  assert_contains "$saveline" "$img" "save inclui $img"
done
for img in prom/prometheus prom/alertmanager destino-simulado ':dev'; do
  assert_not_contains "$saveline" "$img" "save não inclui $img"
done
# O mock e a ação do provedor falso (M8 E01) vêm do override do front, por digest. O tar leva cada uma com o nome
# `repo:tag` (um `docker tag` antes do save): sem nome, o `docker load` não devolve a referência `repo:tag@sha256:...` e
# o `up --pull never` sem internet não acharia a imagem.
for img in wiremock/wiremock:3.13.2 python:3.13-slim; do
  assert_contains "$saveline" " $img" "save inclui $img (provedor falso)"
done
assert_not_contains "$saveline" "@sha256" "save leva as imagens do provedor falso pelo nome, sem o digest"
for ref in wiremock/wiremock:3.13.2 python:3.13-slim; do
  assert_contains "$(grep ' tag ' "$dlog")" " tag $ref@sha256:" "docker tag parte do digest de $ref"
  assert_contains "$(grep ' tag ' "$dlog")" "$ref" "docker tag nomeia $ref"
done
assert_eq "2" "$(grep -c ' tag ' "$dlog")" "dois docker tag (mock e ação), antes do save"
assert_eq "6" "$(tr ' ' '\n' <<<"${saveline#*save -o $tmp/i.tar}" | grep -c .)" "save leva exatamente 6 imagens"

# O daemon é compartilhado: a tag global só é criada se estiver ausente ou já apontar para o mesmo ID.
: >"$dlog"
assert_exit 0 "tag já existente e igual: save sai com 0" -- \
  env PATH="$stubpath" STUB_IMAGE_PRESENT=1 STUB_NAME_ID=sha256:aa STUB_REF_ID=sha256:aa \
  bash "$front/tools/server-env/save-images.sh" "$tmp/i3.tar"
assert_eq "0" "$(grep -c ' tag ' "$dlog")" "tag já aponta para o mesmo ID: nenhum docker tag"
saveline="$(grep ' save -o ' "$dlog")"
assert_contains "$saveline" " wiremock/wiremock:3.13.2" "tag igual: o save usa o nome"
assert_not_contains "$saveline" "@sha256" "tag igual: o save usa o nome, sem o digest"

: >"$dlog"
assert_exit 0 "tag existente e diferente: save sai com 0" -- \
  env PATH="$stubpath" STUB_IMAGE_PRESENT=1 STUB_NAME_ID=sha256:aa STUB_REF_ID=sha256:bb \
  bash "$front/tools/server-env/save-images.sh" "$tmp/i4.tar"
assert_eq "0" "$(grep -c ' tag ' "$dlog")" "tag aponta para outra imagem: o docker tag não troca"
assert_contains "$ASSERT_OUT" "não foi trocada" "tag diferente: avisa que a tag global não foi trocada"
saveline="$(grep ' save -o ' "$dlog")"
assert_contains "$saveline" "wiremock/wiremock:3.13.2@sha256:" "tag diferente: o save usa a referência com digest"

# Uma imagem de um serviço que sobe ausente (zeny-postgres) falha, mesmo com as outras presentes.
: >"$dlog"
assert_exit 2 "save-images com a imagem do db ausente sai com 2" -- \
  env PATH="$stubpath" STUB_IMAGE_PRESENT=0 bash "$front/tools/server-env/save-images.sh" "$tmp/i2.tar"
assert_contains "$ASSERT_OUT" "zeny-postgres:$tag" "a mensagem nomeia zeny-postgres:$tag"

# --- package.sh: leva o que o up.sh precisa ---
assert_exit 0 "package.sh sai com 0" -- bash "$front/tools/server-env/package.sh"
pkg="$front/build/demo-package"
assert_file "$pkg/server/docker/postgres/Dockerfile" "o build do db tem o Dockerfile no pacote"
assert_file "$pkg/server/docker/compose.yaml" "compose do servidor no pacote"
assert_file "$pkg/compose.override.yaml" "override no pacote"
assert_contains "$(cat "$pkg/compose.override.yaml")" "zeny-postgres:$tag" "override com a imagem do db"
assert_contains "$(cat "$pkg/images/LEIA-ME.txt")" "zeny-postgres" "images/LEIA-ME.txt cita as duas imagens"
assert_contains "$(cat "$pkg/images/LEIA-ME.txt")" "wiremock" "images/LEIA-ME.txt cita o mock do provedor falso"
assert_contains "$(cat "$pkg/images/LEIA-ME.txt")" "python" "images/LEIA-ME.txt cita a imagem da ação do provedor falso"

# --- LEIA-ME e roteiros reais nunca mandam rodar gate, prod nem backup do servidor ---
for f in "$ROOT/tools/server-env/LEIA-ME.md" "$ROOT"/docs/demo/roteiro-m*.md; do
  assert_eq "0" "$(grep -cE 'docker/gate|docker/prod|backup-roteiro' "$f")" "$(basename "$f") sem docker/gate, docker/prod nem backup-roteiro"
done
assert_eq "0" "$(grep -cE 'docker/gate|docker/prod|backup-roteiro' "$pkg/LEIA-ME.md")" "LEIA-ME do pacote sem docker/gate, docker/prod nem backup-roteiro"
assert_eq "0" "$(grep -cE 'docker/(gate|prod|backup|alertmanager|prometheus)|compose\.prod|compose\.restore' "$pkg/compose.override.yaml")" "override sem as pastas de operação do servidor"

# LEIA-ME do pacote: fluxo do compose novo (docker load, down -v ao trocar de pin, --force só depois dele).
leia="$(cat "$pkg/LEIA-ME.md")"
for word in 'docker load -i images\zeny-server-images.tar' 'Exited' 'migrate' "zeny-postgres:$tag" 'readiness' 'down -v'; do
  assert_contains "$leia" "$word" "LEIA-ME do pacote cita $word"
done
assert_contains "$leia" 'Só use `--force` depois do `down -v`' "LEIA-ME: --force só depois do down -v"

finish
