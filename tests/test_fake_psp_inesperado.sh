#!/usr/bin/env bash
# Ação do operador do provedor falso (M8 E01): resposta inesperada do /__admin (raiz em lista, entrada do diário sem
# url, loggedDate em texto) sai com 1 e uma mensagem fixa em pt-BR, sem Traceback e sem ecoar valor (o diário tem o
# Authorization). Reusa o /__admin hostil de tests/lib/fake_admin_hostile.py (modos lista, semurl e datatexto).
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

tmp="$(mktemp -d)"
server_pid=""
cleanup() {
  [[ -z "$server_pid" ]] || kill "$server_pid" 2>/dev/null
  rm -rf "$tmp"
}
trap cleanup EXIT

action="$ROOT/tools/server-env/fake-psp/fake-psp.py"
SECRET="s3gredo-FICTICIO-do-psp-0123456789abcdefghij"

# start_hostile MODO : sobe o /__admin hostil e aponta a ação para ele.
start_hostile() {
  rm -f "$tmp/port"
  python3 -I "$ROOT/tests/lib/fake_admin_hostile.py" "$1" "$tmp/port" "$SECRET" &
  server_pid=$!
  for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
  export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"
}
stop_hostile() {
  kill "$server_pid" 2>/dev/null
  server_pid=""
}

for modo in lista semurl datatexto; do
  start_hostile "$modo"
  for args in "listar" "aprovar pix" "recusar pix" "aprovar devolucao" "recusar terminal" "aprovar terminal ORDXYZ"; do
    # shellcheck disable=SC2086
    ASSERT_OUT="$(timeout 30 python3 -I "$action" $args 2>&1)"
    code=$?
    for proibido in "$SECRET" "Bearer" "Authorization" "Traceback" "Error:"; do
      assert_not_contains "$ASSERT_OUT" "$proibido" "[$modo] '$args' não imprime $proibido"
    done
    [[ "$code" == 0 || "$code" == 1 ]] || _assert_fail "[$modo] '$args' saiu com $code (esperado 0 ou 1)"
  done
  stop_hostile
done

# Raiz em lista: a ação não entende a resposta, diz isso com a mensagem fixa e sai com 1.
start_hostile lista
assert_exit 1 "listar com a raiz em lista sai com 1" -- timeout 30 python3 -I "$action" listar
assert_contains "$ASSERT_OUT" "Resposta inesperada da API de administração do provedor falso." "mensagem fixa"
stop_hostile

finish
