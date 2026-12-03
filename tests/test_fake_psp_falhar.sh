#!/usr/bin/env bash
# Ação "falhar preautorizacao" do provedor falso (M8 E15) contra uma API de administração simulada: arma um stub de
# prioridade 1 e uso único (cenário próprio) que responde 400 à próxima order de captura manual, para o servidor
# deixar o pedido ao provedor da pré-autorização FAILED. A venda comum não casa; cada armação tem o próprio cenário;
# outro tipo ou argumento a mais sai 2 sem registrar stub.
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
echo '[]' >"$tmp/journal.json"
echo '[]' >"$tmp/registered.json"

python3 -I "$ROOT/tests/lib/fake_admin_server.py" "$tmp/journal.json" "$tmp/registered.json" "$tmp/port" &
server_pid=$!
for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"

act() { timeout 30 python3 -I "$action" "$@" 2>&1; }

assert_exit 0 "falhar preautorizacao sai com 0" -- act falhar preautorizacao
assert_contains "$ASSERT_OUT" "próxima pré-autorização" "a saída diz o que foi armado"
assert_eq "1" "$(jq 'length' "$tmp/registered.json")" "um stub registrado"
stub="$(jq -c '.[0]' "$tmp/registered.json")"
assert_eq "1" "$(jq '.priority' <<<"$stub")" "prioridade 1 (vence a order-criar-manual)"
assert_eq "POST" "$(jq -r '.request.method' <<<"$stub")" "casa POST"
assert_eq "/v1/orders" "$(jq -r '.request.urlPath' <<<"$stub")" "casa /v1/orders"
assert_contains "$(jq -r '.request.bodyPatterns[0].matchesJsonPath' <<<"$stub")" "capture_mode == 'manual'" \
  "só a order de captura manual (a venda comum não casa)"
assert_eq "400" "$(jq -r '.response.status' <<<"$stub")" "responde 400 (VALIDATION, falha permanente no servidor)"
assert_eq "Started" "$(jq -r '.requiredScenarioState' <<<"$stub")" "vale só no estado inicial do cenário"
assert_not_contains "$(jq -r '.newScenarioState' <<<"$stub")" "Started" "o uso muda o estado: uso único"
assert_eq "falhar" "$(jq -r '.metadata["zeny-fake-psp"].decisao' <<<"$stub")" "marcado no metadata como falha"

assert_exit 0 "falhar de novo sai com 0" -- act falhar preautorizacao
assert_eq "2" "$(jq 'length' "$tmp/registered.json")" "a segunda armação registra outro stub"
assert_eq "2" "$(jq '[.[].scenarioName] | unique | length' "$tmp/registered.json")" "cada armação tem o próprio cenário"

# A falha armada não é pedido pendente nem decisão de outro tipo: listar segue igual.
assert_exit 0 "listar sai com 0" -- act listar
assert_contains "$ASSERT_OUT" "Pré-autorizações pendentes: 0" "listar não conta a falha armada"

for args in "falhar pix" "falhar terminal" "falhar preautorizacao ORDX" "falhar"; do
  # shellcheck disable=SC2086
  assert_exit 2 "'$args' sai com 2" -- act $args
done
assert_eq "2" "$(jq 'length' "$tmp/registered.json")" "uso incorreto não registra stub"

# O LEIA-ME §6 traz o comando PowerShell da ação.
leia="$(<"$ROOT/tools/server-env/LEIA-ME.md")"
assert_contains "$leia" "--profile zeny-front-acoes run --rm fake-psp-acao falhar preautorizacao" \
  "LEIA-ME traz o comando 'falhar preautorizacao'"

finish
