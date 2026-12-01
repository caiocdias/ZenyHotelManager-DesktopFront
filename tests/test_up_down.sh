#!/usr/bin/env bash
# Testes de tools/server-env/up.sh e down.sh. Só stubs de docker/curl e fronts falsos.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"
source "$ROOT/tests/lib/pin_env.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT ZENY_UP_TIMEOUT STUB_IMAGE_PRESENT STUB_CURL_BODY STUB_DOCKER_EXIT STUB_CURL_EXIT

stubpath="$(install_docker_stub "$tmp/stub")"
dlog="$tmp/stub/docker.log"
clog="$tmp/stub/curl.log"

# new_front DIR : front falso com o pin de FAKE_C1.
new_front() {
  make_fake_front "$1"
  write_fake_pin "$1" "$srv" "$FAKE_C1"
  _fgit "$1" add -A >/dev/null
  _fgit "$1" commit -q --allow-empty -m "pin"
}

# run_script FRONT SCRIPT ARGS... : roda o script do front com o PATH dos stubs, cwd neutro.
run_script() {
  local front="$1" script="$2"
  shift 2
  (cd / && PATH="$stubpath" bash "$front/tools/server-env/$script" "$@")
}

reset_logs() { : >"$dlog"; : >"$clog"; }

front="$tmp/front"
new_front "$front"
envf="$front/.server/zeny-front.env"

# --- sem env file ---
reset_logs
assert_exit 2 "up sem env file sai com 2" -- run_script "$front" up.sh
assert_contains "$ASSERT_OUT" "gen-env.sh" "mensagem cita gen-env.sh"
assert_contains "$ASSERT_OUT" "$envf" "mensagem cita o caminho do env file"
assert_eq "" "$(cat "$dlog")" "nenhuma chamada ao docker sem env file"
assert_file "$front/.server/.gitignore" ".server nasce autoignorado"

# --- .env de um pin anterior (sem os segredos novos): recusa, sem subir nada ---
write_test_env "$envf"
reset_logs
assert_exit 2 "up com .env de pin anterior sai com 2" -- run_script "$front" up.sh
assert_contains "$ASSERT_OUT" "gen-env.sh --force" "mensagem manda rodar o gen-env.sh de novo"
assert_contains "$ASSERT_OUT" "ZENY_DB_ADMIN_PASSWORD" "mensagem nomeia o segredo que falta"
assert_eq "" "$(cat "$dlog")" "nenhuma chamada ao docker com .env de pin anterior"

# --- build conforme a imagem ---
write_pin_env "$envf"
export STUB_CURL_BODY='{"status":"UP"}'

reset_logs
STUB_IMAGE_PRESENT=0 assert_exit 0 "up com imagem ausente" -- run_script "$front" up.sh
log="$(cat "$dlog")"
assert_contains "$log" "image inspect zeny-hotel-manager:${FAKE_C1:0:12}" "inspeciona a imagem do commit fixado"
assert_contains "$log" "image inspect zeny-postgres:${FAKE_C1:0:12}" "inspeciona a imagem do banco do commit fixado"
assert_contains "$log" "build api db" "imagem ausente constrói a api e o db"
b="$(grep -n 'build api db' "$dlog" | head -1 | cut -d: -f1)"
u="$(grep -n 'up -d' "$dlog" | head -1 | cut -d: -f1)"
assert_eq "1" "$((b < u ? 1 : 0))" "build vem antes de up -d"

reset_logs
STUB_IMAGE_PRESENT=1 assert_exit 0 "up com imagem presente" -- run_script "$front" up.sh
log="$(cat "$dlog")"
assert_not_contains "$log" "build" "imagem presente não constrói"
assert_contains "$log" "up -d" "sobe os serviços"

reset_logs
STUB_IMAGE_PRESENT=1 assert_exit 0 "up --build" -- run_script "$front" up.sh --build
assert_contains "$(cat "$dlog")" "build api db" "--build constrói mesmo com imagem"
assert_contains "$ASSERT_OUT" "zeny-front no ar em http://127.0.0.1:8088 (servidor ${FAKE_C1:0:12})" "mensagem de sucesso"

# --- URL de readiness ---
reset_logs
STUB_IMAGE_PRESENT=1 run_script "$front" up.sh >/dev/null 2>&1
assert_contains "$(cat "$clog")" "http://127.0.0.1:8088/actuator/health/readiness" "URL padrão"

write_pin_env "$envf" ZENY_HTTP_PORT=9099
reset_logs
STUB_IMAGE_PRESENT=1 run_script "$front" up.sh >/dev/null 2>&1
assert_contains "$(cat "$clog")" "http://127.0.0.1:9099/actuator/health/readiness" "porta do env"

write_pin_env "$envf" ZENY_HTTP_ADDRESS=0.0.0.0
reset_logs
STUB_IMAGE_PRESENT=1 run_script "$front" up.sh >/dev/null 2>&1
assert_contains "$(cat "$clog")" "http://127.0.0.1:8088/" "0.0.0.0 consulta 127.0.0.1"

write_pin_env "$envf" ZENY_HTTP_ADDRESS=192.168.0.20
reset_logs
STUB_IMAGE_PRESENT=1 run_script "$front" up.sh >/dev/null 2>&1
assert_contains "$(cat "$clog")" "http://192.168.0.20:8088/" "endereço próprio consulta o próprio endereço"

# --- timeout ---
write_pin_env "$envf"
reset_logs
STUB_IMAGE_PRESENT=1 STUB_CURL_BODY='{"status":"DOWN"}' ZENY_UP_TIMEOUT=1 \
  assert_exit 1 "readiness DOWN estoura o tempo" -- run_script "$front" up.sh
assert_contains "$ASSERT_OUT" '"status":"DOWN"' "mostra a última resposta"
assert_contains "$ASSERT_OUT" "docker compose -p zeny-front logs api" "dica de logs"

# --- conjunto fixo de serviços, com COMPOSE_PROFILES no ambiente e no .env ---
mkdir -p "$tmp/envstub/bin"
cat >"$tmp/envstub/bin/docker" <<'STUB'
#!/usr/bin/env bash
printf 'profiles=[%s] %s\n' "${COMPOSE_PROFILES-unset}" "$*" >>"$STUB_ENV_LOG"
[[ "${1:-}" == image && "${2:-}" == inspect ]] && exit 0
exit 0
STUB
cp "$tmp/stub/bin/curl" "$tmp/envstub/bin/curl"
chmod +x "$tmp/envstub/bin/docker"
export STUB_ENV_LOG="$tmp/envstub/docker.log"
want_up="up -d db migrate storage storage-init fake-psp api proxy"
for caso in ambiente env; do
  : >"$STUB_ENV_LOG"
  if [[ "$caso" == env ]]; then write_pin_env "$envf" COMPOSE_PROFILES=backup-target-local; else write_pin_env "$envf"; fi
  (cd / && if [[ "$caso" == ambiente ]]; then export COMPOSE_PROFILES=backup-target-local,zeny-front-operacao; fi
    PATH="$tmp/envstub/bin:$PATH" bash "$front/tools/server-env/up.sh" >/dev/null 2>&1)
  l="$(grep '\] compose ' "$STUB_ENV_LOG" | sed 's/^profiles=\[[^]]*\] //')"
  assert_contains "$l" "$want_up" "COMPOSE_PROFILES no $caso: up pede só os sete serviços do front"
  assert_not_contains "$l" "backup" "COMPOSE_PROFILES no $caso: nenhum serviço de operação pedido"
  assert_eq "0" "$(grep '\] compose ' "$STUB_ENV_LOG" | grep -vc '^profiles=\[\] ')" "COMPOSE_PROFILES no $caso: sempre vazio nas chamadas compose"
done
write_pin_env "$envf"

# --- down ---
reset_logs
assert_exit 0 "down" -- run_script "$front" down.sh
log="$(cat "$dlog")"
assert_contains "$log" " down" "down chama compose down"
assert_not_contains "$log" "down -v" "down sem -v"
reset_logs
assert_exit 0 "down -v" -- run_script "$front" down.sh -v
assert_contains "$(cat "$dlog")" "down -v" "down -v"

# --- down sem árvore extraída ---
front2="$tmp/front2"
new_front "$front2"
reset_logs
assert_exit 0 "down sem árvore" -- run_script "$front2" down.sh
log="$(cat "$dlog")"
assert_contains "$log" "-p zeny-front down" "sem árvore usa -p zeny-front down"
assert_not_contains "$log" "cwd=$front2 " "cwd não é o do front"
assert_eq "no" "$([[ -d "$front2/.server/$FAKE_C1" ]] && echo yes || echo no)" "down não extrai a árvore"
reset_logs
assert_exit 0 "down -v sem árvore" -- run_script "$front2" down.sh --volumes
assert_contains "$(cat "$dlog")" "-p zeny-front down -v" "sem árvore -v"

# --- isolamento: só zeny-front ---
reset_logs
STUB_IMAGE_PRESENT=0 run_script "$front" up.sh >/dev/null 2>&1
run_script "$front" down.sh -v >/dev/null 2>&1
bad=0
while IFS= read -r l; do
  if [[ "$l" == *" compose "* ]]; then
    [[ "$l" == *"-p zeny-front "* ]] || bad=1
    [[ "$l" == *"-p zeny "* ]] && bad=1
  fi
  [[ "$l" == *":dev"* ]] && bad=1
done <"$dlog"
assert_eq "0" "$bad" "toda chamada compose usa -p zeny-front; nada de -p zeny nem :dev"

# --- ZENY_UP_TIMEOUT validado (nunca avaliado como expressão aritmética) ---
mkdir -p "$tmp/cwdt"
for bad in 'a[$(touch pwned)]' 1.5 abc -3 ''; do
  [[ -n "$bad" ]] || continue
  reset_logs
  assert_exit 2 "ZENY_UP_TIMEOUT inválido ($bad) sai com 2" -- \
    bash -c 'cd "$1" && PATH="$2" ZENY_UP_TIMEOUT="$3" bash "$4/tools/server-env/up.sh"' _ "$tmp/cwdt" "$stubpath" "$bad" "$front"
  assert_contains "$ASSERT_OUT" "ZENY_UP_TIMEOUT deve ser um número inteiro de segundos" "mensagem de timeout inválido ($bad)"
  assert_eq "" "$(cat "$dlog")" "timeout inválido não chama o docker ($bad)"
done
assert_eq "" "$(ls -A "$tmp/cwdt")" "timeout malicioso não cria nada"
assert_eq "no" "$([[ -e "$front/pwned" || -e /pwned ]] && echo yes || echo no)" "nenhum arquivo pwned"

finish
