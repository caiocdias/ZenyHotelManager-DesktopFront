#!/usr/bin/env bash
# Ataque da M0 E06 (segredo e escrita destrutiva): o up.sh recusa um .env que não tenha CADA um dos cinco segredos
# novos do pin (ausente, vazio ou só comentado), sem chamar o docker, e a mensagem nomeia a chave sem imprimir
# valor de segredo do arquivo. Só stubs de docker/curl e fronts falsos.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"
source "$ROOT/tests/lib/pin_env.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT ZENY_UP_TIMEOUT STUB_IMAGE_PRESENT STUB_CURL_BODY \
  STUB_DOCKER_EXIT STUB_CURL_EXIT COMPOSE_PROJECT_NAME COMPOSE_FILE COMPOSE_PROFILES
stubpath="$(install_docker_stub "$tmp/stub")"
dlog="$tmp/stub/docker.log"

front="$tmp/front"
make_fake_front "$front"
write_fake_pin "$front" "$srv" "$FAKE_C1"
_fgit "$front" add -A >/dev/null
_fgit "$front" commit -q --allow-empty -m "pin"
envf="$front/.server/zeny-front.env"
mkdir -p "$front/.server"

run_up() { (cd / && PATH="$stubpath" bash "$front/tools/server-env/up.sh" 2>&1); }

for key in ZENY_DB_ADMIN_PASSWORD ZENY_BACKUP_CIPHER_PASS ZENY_BACKUP_S3_SECRET_KEY \
  ZENY_BACKUP_TARGET_ROOT_PASSWORD ZENY_STORAGE_MIRROR_SECRET_KEY; do
  for modo in ausente vazio comentado; do
    write_pin_env "$envf"
    case "$modo" in
      ausente) grep -v "^$key=" "$envf" >"$envf.t" ;;
      vazio) sed "s/^$key=.*/$key=/" "$envf" >"$envf.t" ;;
      comentado) sed "s/^$key=/# $key=/" "$envf" >"$envf.t" ;;
    esac
    mv "$envf.t" "$envf"
    : >"$dlog"
    out="$(run_up)"
    code=$?
    assert_eq "2" "$code" "$key $modo: up sai com 2"
    assert_contains "$out" "$key" "$key $modo: a mensagem nomeia a chave que falta"
    assert_eq "" "$(cat "$dlog")" "$key $modo: nenhuma chamada ao docker"
    for valor in senha-admin-db-teste cifra-teste segredo-backup-teste senha-raiz-teste segredo-espelho-teste \
      senha-db-teste chave-fake-de-teste segredo-teste; do
      assert_not_contains "$out" "$valor" "$key $modo: a mensagem não imprime o valor $valor"
    done
  done
done

finish
