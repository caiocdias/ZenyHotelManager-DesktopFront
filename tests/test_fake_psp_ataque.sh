#!/usr/bin/env bash
# Ataque à ação do operador do provedor falso (M8 E01, Riscos: dado pessoal ou segredo): respostas hostis do /__admin
# (erro, não JSON, lista, entradas malformadas) carregam o segredo e o "Authorization: Bearer"; nenhum caminho da
# ação (listar, aprovar, recusar, id inválido) pode imprimi-los nem soltar rastreio de exceção.
# (Os modos lista, semurl e datatexto, hoje vermelhos por defeito do código, estão descritos no relatório da etapa.)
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

for modo in erro500 naojson corpolista; do
  rm -f "$tmp/port"
  python3 -I "$ROOT/tests/lib/fake_admin_hostile.py" "$modo" "$tmp/port" "$SECRET" &
  server_pid=$!
  for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
  export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"
  for args in "listar" "aprovar pix" "recusar pix" "aprovar pix TXID0123456789012345678901234" \
    "aprovar devolucao" "recusar terminal" "aprovar terminal ORDXYZ"; do
    # shellcheck disable=SC2086
    ASSERT_OUT="$(timeout 30 python3 -I "$action" $args 2>&1)"
    code=$?
    for proibido in "$SECRET" "Bearer" "Authorization" "clientSecret"; do
      assert_not_contains "$ASSERT_OUT" "$proibido" "[$modo] '$args' não imprime $proibido"
    done
    assert_not_contains "$ASSERT_OUT" "Traceback" "[$modo] '$args' sem rastreio de exceção"
    [[ "$code" != 0 || "$args" == "listar" ]] || _assert_fail "[$modo] '$args' não pode sair com 0 sem pendente real" "saída: $ASSERT_OUT"
  done
  kill "$server_pid" 2>/dev/null
  server_pid=""
done

# Id fora do formato: recusado sem sequer falar com o /__admin, e sem ecoar o id inteiro (pode ser qualquer coisa).
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:9"
for ruim in 'a b' 'x/y' '../etc' "$(printf 'A%.0s' $(seq 1 200))" '$(id)' 'Bearer abc'; do
  ASSERT_OUT="$(timeout 30 python3 -I "$action" aprovar pix "$ruim" 2>&1)"
  code=$?
  assert_eq "1" "$code" "id inválido '${ruim:0:20}' sai com 1"
  assert_not_contains "$ASSERT_OUT" "Traceback" "id inválido sem rastreio"
  assert_not_contains "$ASSERT_OUT" "127.0.0.1" "id inválido não chega ao /__admin"
done

finish
