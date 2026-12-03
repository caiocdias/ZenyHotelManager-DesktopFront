#!/usr/bin/env bash
# Ação do operador do provedor falso para o estorno da venda Smart POS (M8 E09, Task 2) contra uma API de
# administração simulada: ao aprovar a venda, o mock passa a atender `POST /v1/orders/{id}/refund` (reembolso em
# andamento); a ação lista os estornos pendentes, aprova (order `refunded`, reembolso `processed`) ou recusa
# (order `processed`, reembolso `rejected`) cada um pelo id. Id inexistente, já decidido, de outro tipo, de venda ainda
# não aprovada ou hostil sai ≠ 0 sem registrar stub.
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
SECRET="SEGREDO-do-bearer-7731"
REF_A="abcdefghijklmnopqrstuvwxyzabcdef"
REF_B="bbcdefghijklmnopqrstuvwxyzabcdef"
REF_N="nbcdefghijklmnopqrstuvwxyzabcdef"
ORD_A="ORD${REF_A^^}"
ORD_B="ORD${REF_B^^}"
ORD_N="ORD${REF_N^^}"
EST_A="EST${REF_A^^}"
EST_B="EST${REF_B^^}"
EST_N="EST${REF_N^^}"
REF_ID_A="REF${REF_A^^}"
PAY_A="PAY${REF_A^^}"
TERMINAL="demo-terminal-01"

entry() { # METHOD URL BODY DATE_MS
  jq -n --arg m "$1" --arg u "$2" --arg b "$3" --argjson t "$4" --arg s "Bearer $SECRET" \
    '{method: $m, url: $u, body: $b, loggedDate: $t, loggedDateString: "2026-12-01T10:00:00Z",
      headers: {Authorization: $s, "Content-Type": "application/json"}}'
}
order_body() { # REF VALOR
  printf '{"type":"point","external_reference":"%s","transactions":{"payments":[{"amount":"%s"}]},"config":{"point":{"terminal_id":"%s"}}}' \
    "$1" "$2" "$TERMINAL"
}

# A venda A e a B foram aprovadas (decididas); a N foi recusada. As três têm pedido de estorno no diário.
jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 150.00)" 1796000100000
  entry POST "/v1/orders" "$(order_body "$REF_B" 80.50)" 1796000200000
  entry POST "/v1/orders" "$(order_body "$REF_N" 20.00)" 1796000250000
  entry POST "/v1/orders/$ORD_A/refund" "" 1796000400000
  entry POST "/v1/orders/$ORD_B/refund" "" 1796000500000
  entry POST "/v1/orders/$ORD_N/refund" "" 1796000550000
) >"$tmp/journal.json"

sale_decision() { # ID DECISAO
  jq -n --arg id "$1" --arg d "$2" '{priority: 1, metadata: {"zeny-fake-psp": {tipo: "terminal", id: $id, decisao: $d}},
    request: {method: "GET", urlPath: "/v1/orders/\($id)"}, response: {status: 200, jsonBody: {}}}'
}
reset_registered() {
  jq -n --argjson a "$(sale_decision "$ORD_A" aprovar)" --argjson b "$(sale_decision "$ORD_B" aprovar)" \
    --argjson n "$(sale_decision "$ORD_N" recusar)" '[$a, $b, $n]' >"$tmp/registered.json"
}
reset_registered

python3 -I "$ROOT/tests/lib/fake_admin_server.py" "$tmp/journal.json" "$tmp/registered.json" "$tmp/port" &
server_pid=$!
for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"

act() { timeout 30 python3 -I "$action" "$@" 2>&1; }
registered_count() { jq 'length' "$tmp/registered.json"; }
# stub METHOD CAMINHO : o último stub registrado para o método e o caminho.
stub() { jq -c --arg m "$1" --arg p "$2" '[.[] | select(.request.method == $m and .request.urlPath == $p)] | last' "$tmp/registered.json"; }

# listar: só o estorno de venda aprovada
assert_exit 0 "listar sai com 0" -- act listar
out="$ASSERT_OUT"
assert_contains "$out" "Estornos pendentes: 2" "listar conta os estornos pendentes (a venda não aprovada não entra)"
for needle in "$EST_A" "150.00" "$EST_B" "80.50"; do assert_contains "$out" "$needle" "listar mostra $needle"; done
assert_not_contains "$out" "$EST_N" "listar não mostra o estorno da venda não aprovada"
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$out" "$secret" "listar não vaza $secret"; done

# o estorno aprovado: order refunded, um reembolso processed do valor inteiro
assert_exit 0 "aprovar estorno com id" -- act aprovar estorno "$EST_A"
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$ASSERT_OUT" "$secret" "aprovar não vaza $secret"; done
get="$(stub GET "/v1/orders/$ORD_A")"
assert_eq "1" "$(jq .priority <<<"$get")" "a consulta tem a prioridade das decisões"
assert_eq "refunded" "$(jq -r .response.jsonBody.status <<<"$get")" "estorno aprovado: order refunded"
assert_eq "$ORD_A" "$(jq -r .response.jsonBody.id <<<"$get")" "order: id"
assert_eq "$REF_A" "$(jq -r .response.jsonBody.external_reference <<<"$get")" "order: external_reference"
assert_eq "150.00" "$(jq -r .response.jsonBody.total_amount <<<"$get")" "order: total_amount"
assert_eq "$TERMINAL" "$(jq -r .response.jsonBody.config.point.terminal_id <<<"$get")" "order: terminal"
assert_eq "null" "$(jq -c .response.jsonBody.capture_mode <<<"$get")" "a venda comum não tem capture_mode"
assert_eq "1" "$(jq '.response.jsonBody.transactions.payments | length' <<<"$get")" "um único pagamento"
assert_eq "refunded" "$(jq -r '.response.jsonBody.transactions.payments[0].status' <<<"$get")" "pagamento: refunded"
assert_eq "150.00" "$(jq -r '.response.jsonBody.transactions.payments[0].amount' <<<"$get")" "pagamento: o valor da venda"
assert_eq "$PAY_A" "$(jq -r '.response.jsonBody.transactions.payments[0].id' <<<"$get")" "pagamento: id da venda"
assert_eq "1" "$(jq '.response.jsonBody.transactions.refunds | length' <<<"$get")" "um único reembolso"
assert_eq "$REF_ID_A" "$(jq -r '.response.jsonBody.transactions.refunds[0].id' <<<"$get")" "reembolso: id"
assert_eq "$PAY_A" "$(jq -r '.response.jsonBody.transactions.refunds[0].transaction_id' <<<"$get")" "reembolso: do pagamento da venda"
assert_eq "150.00" "$(jq -r '.response.jsonBody.transactions.refunds[0].amount' <<<"$get")" "reembolso: o valor inteiro"
assert_eq "processed" "$(jq -r '.response.jsonBody.transactions.refunds[0].status' <<<"$get")" "reembolso: processed"
assert_not_contains "$get" "first_digits" "order sem número de cartão"
assert_eq "estorno" "$(jq -r '.metadata["zeny-fake-psp"].tipo' <<<"$get")" "stub marcado com o tipo"
assert_eq "aprovar" "$(jq -r '.metadata["zeny-fake-psp"].decisao' <<<"$get")" "stub marcado com a decisão"
by_ref="$(jq -c '[.[] | select(.request.urlPath == "/v1/orders" and .request.queryParameters.external_reference.equalTo == "'"$REF_A"'")] | last' "$tmp/registered.json")"
assert_eq "refunded" "$(jq -r '.response.jsonBody.data[0].status' <<<"$by_ref")" "busca por referência: refunded"

# decidido: some da lista e não decide de novo
before="$(registered_count)"
assert_exit 1 "aprovar de novo o estorno decidido" -- act aprovar estorno "$EST_A"
assert_contains "$ASSERT_OUT" "decidid" "mensagem em pt-BR para o id já decidido"
assert_exit 1 "recusar o estorno já aprovado" -- act recusar estorno "$EST_A"
assert_eq "$before" "$(registered_count)" "id já decidido não registra stub"
assert_exit 0 "listar de novo" -- act listar
assert_contains "$ASSERT_OUT" "Estornos pendentes: 1" "o decidido saiu da lista"

# o estorno recusado: order processed, reembolso rejected (o pagamento segue processed)
reset_registered
assert_exit 0 "recusar estorno sem id (o mais recente pendente)" -- act recusar estorno
assert_contains "$ASSERT_OUT" "$EST_B" "sem id decide o pendente mais recente"
get="$(stub GET "/v1/orders/$ORD_B")"
assert_eq "processed" "$(jq -r .response.jsonBody.status <<<"$get")" "estorno recusado: order processed"
assert_eq "processed" "$(jq -r '.response.jsonBody.transactions.payments[0].status' <<<"$get")" "estorno recusado: pagamento processed"
assert_eq "80.50" "$(jq -r '.response.jsonBody.transactions.payments[0].amount' <<<"$get")" "estorno recusado: valor do pagamento"
assert_eq "1" "$(jq '.response.jsonBody.transactions.refunds | length' <<<"$get")" "estorno recusado: um reembolso"
assert_eq "rejected" "$(jq -r '.response.jsonBody.transactions.refunds[0].status' <<<"$get")" "reembolso: rejected"
assert_eq "80.50" "$(jq -r '.response.jsonBody.transactions.refunds[0].amount' <<<"$get")" "reembolso: o valor inteiro"
assert_eq "recusar" "$(jq -r '.metadata["zeny-fake-psp"].decisao' <<<"$get")" "stub marcado com a recusa"

# ids que não valem: código 1, mensagem pt-BR, nenhum stub
reset_registered
before="$(registered_count)"
assert_exit 1 "id inexistente" -- act aprovar estorno "ESTINEXISTENTE"
assert_contains "$ASSERT_OUT" "não encontrad" "mensagem em pt-BR para o id inexistente"
assert_exit 1 "estorno da venda não aprovada" -- act aprovar estorno "$EST_N"
assert_exit 1 "order pedida como estorno (outro tipo)" -- act aprovar estorno "$ORD_A"
assert_contains "$ASSERT_OUT" "outro tipo" "mensagem para o id de outro tipo"
assert_exit 1 "estorno pedido como venda (outro tipo)" -- act aprovar terminal "$EST_A"
assert_contains "$ASSERT_OUT" "outro tipo" "mensagem para o estorno pedido como venda"
assert_exit 1 "estorno pedido como captura (outro tipo)" -- act aprovar captura "$EST_A"
for ruim in 'a b' 'x/y' '../etc' "EST'" 'EST"X' 'EST.*' '$(id)'; do
  assert_exit 1 "id hostil '$ruim'" -- act aprovar estorno "$ruim"
  assert_not_contains "$ASSERT_OUT" "Traceback" "id hostil sem rastreio"
done
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$ASSERT_OUT" "$secret" "erro não vaza $secret"; done
assert_eq "$before" "$(registered_count)" "ids inválidos não registram stub"

# aprovar a venda comum registra também o estorno (POST /refund, reembolso em andamento) e a consulta pendente dele
jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 150.00)" 1796000100000
) >"$tmp/journal.json"
echo '[]' >"$tmp/registered.json"
assert_exit 0 "aprovar a venda comum" -- act aprovar terminal "$ORD_A"
refund="$(stub POST "/v1/orders/$ORD_A/refund")"
assert_eq "201" "$(jq .response.status <<<"$refund")" "o estorno pedido é respondido na hora, 201"
rbody="$(jq -c '.response.body | fromjson' <<<"$refund")"
assert_eq "processed" "$(jq -r .status <<<"$rbody")" "a resposta é a order processed"
assert_eq "in_process" "$(jq -r '.transactions.refunds[0].status' <<<"$rbody")" "a resposta traz o reembolso in_process"
assert_eq "$REF_ID_A" "$(jq -r '.transactions.refunds[0].id' <<<"$rbody")" "a resposta traz o id do reembolso"
assert_eq "150.00" "$(jq -r '.transactions.refunds[0].amount' <<<"$rbody")" "a resposta traz o valor inteiro"
assert_eq "150.00" "$(jq -r '.transactions.payments[0].amount' <<<"$rbody")" "a resposta traz o pagamento processado"
assert_eq "2" "$(jq '.serveEventListeners | length' <<<"$refund")" "o estorno registra a consulta e a busca pendentes"
listener="$(jq -c '.serveEventListeners[0].parameters.body | fromjson' <<<"$refund")"
assert_eq "1" "$(jq .priority <<<"$listener")" "a consulta pendente vence a da venda aprovada (a mais nova)"
assert_eq "/v1/orders/$ORD_A" "$(jq -r .request.urlPath <<<"$listener")" "a consulta pendente é a da order"
assert_eq "in_process" "$(jq -r '.response.jsonBody.transactions.refunds[0].status' <<<"$listener")" "a consulta pendente: reembolso in_process"
assert_eq "processed" "$(jq -r '.response.jsonBody.status' <<<"$listener")" "a consulta pendente: order processed"
assert_eq "null" "$(jq -c '.metadata' <<<"$listener")" "a consulta pendente não é uma decisão (sem marca)"
assert_eq "null" "$(stub POST "/v1/orders/$ORD_A/cancel")" "a venda comum não registra cancelamento"

# recusar a venda não registra estorno
echo '[]' >"$tmp/registered.json"
assert_exit 0 "recusar a venda comum" -- act recusar terminal "$ORD_A"
assert_eq "null" "$(stub POST "/v1/orders/$ORD_A/refund")" "venda recusada não registra estorno"

# o estorno recusado pode ser pedido de novo: o segundo pedido tem id e reembolso próprios e reabre a decisão
reset_registered
jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 150.00)" 1796000100000
  entry POST "/v1/orders/$ORD_A/refund" "" 1796000400000
) >"$tmp/journal.json"
assert_exit 0 "recusar o primeiro estorno" -- act recusar estorno "$EST_A"
again="$(stub POST "/v1/orders/$ORD_A/refund")"
assert_eq "201" "$(jq .response.status <<<"$again")" "a recusa re-registra o pedido de estorno (201)"
abody="$(jq -c '.response.body | fromjson' <<<"$again")"
second="$(jq -r '.transactions.refunds[0].id' <<<"$abody")"
assert_eq "in_process" "$(jq -r '.transactions.refunds[0].status' <<<"$abody")" "o novo pedido responde o reembolso em andamento"
[[ "$second" != "$REF_ID_A" && "$second" =~ ^[A-Za-z0-9_-]{1,35}$ ]] || _assert_fail "o reembolso do segundo pedido é distinto e no formato do pin" "$second"
assert_eq "$second" "$(jq -r '.serveEventListeners[0].parameters.body | fromjson | .response.jsonBody.transactions.refunds[0].id' <<<"$again")" "a consulta pendente traz o mesmo reembolso"
jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 150.00)" 1796000100000
  entry POST "/v1/orders/$ORD_A/refund" "" 1796000400000
  entry POST "/v1/orders/$ORD_A/refund" "" 1796000900000
) >"$tmp/journal.json"
assert_exit 0 "listar com o segundo pedido" -- act listar
assert_contains "$ASSERT_OUT" "Estornos pendentes: 1" "só o segundo pedido está pendente"
assert_contains "$ASSERT_OUT" "${EST_A}-2" "o segundo pedido tem o id com o ordinal"
assert_exit 0 "aprovar o segundo estorno" -- act aprovar estorno "${EST_A}-2"
get="$(stub GET "/v1/orders/$ORD_A")"
assert_eq "refunded" "$(jq -r .response.jsonBody.status <<<"$get")" "o segundo estorno aprovado: order refunded"
assert_eq "$second" "$(jq -r '.response.jsonBody.transactions.refunds[0].id' <<<"$get")" "o reembolso aprovado é o do segundo pedido"

# respostas hostis do /__admin (com o segredo e o Authorization): o tipo novo não os imprime nem solta rastreio
kill "$server_pid" 2>/dev/null
server_pid=""
for modo in erro500 naojson corpolista lista semurl datatexto; do
  rm -f "$tmp/port"
  python3 -I "$ROOT/tests/lib/fake_admin_hostile.py" "$modo" "$tmp/port" "$SECRET" &
  server_pid=$!
  for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
  export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"
  for args in "listar" "aprovar estorno" "recusar estorno $EST_A"; do
    # shellcheck disable=SC2086
    ASSERT_OUT="$(timeout 30 python3 -I "$action" $args 2>&1)"
    code=$?
    for proibido in "$SECRET" "Bearer" "Authorization" "Traceback"; do
      assert_not_contains "$ASSERT_OUT" "$proibido" "[$modo] '$args' não imprime $proibido"
    done
    [[ "$code" == 0 || "$code" == 1 ]] || _assert_fail "[$modo] '$args' saiu com $code (esperado 0 ou 1)"
  done
  kill "$server_pid" 2>/dev/null
  server_pid=""
done

finish
