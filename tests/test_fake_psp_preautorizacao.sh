#!/usr/bin/env bash
# Ação do operador do provedor falso para a pré-autorização Smart POS (M8 E09, Task 1) contra uma API de
# administração simulada: lista as pré-autorizações e as capturas pendentes, aprova ou recusa cada uma pelo id, e
# registra os stubs do fio do pin (order autorizada e capturada pela consulta, captura e cancelamento na hora). Id
# inexistente, já decidido, de outro tipo ou hostil sai ≠ 0 sem registrar stub.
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
REF_C="cbcdefghijklmnopqrstuvwxyzabcdef"
REF_S="sbcdefghijklmnopqrstuvwxyzabcdef"
LIB_A="LIB${REF_A^^}"
ORD_A="ORD${REF_A^^}"
ORD_B="ORD${REF_B^^}"
ORD_C="ORD${REF_C^^}"
ORD_S="ORD${REF_S^^}"
CAP_A="CAP${REF_A^^}"
PAY_A="PAY${REF_A^^}"
TERMINAL="demo-terminal-01"

entry() { # METHOD URL BODY DATE_MS
  jq -n --arg m "$1" --arg u "$2" --arg b "$3" --argjson t "$4" --arg s "Bearer $SECRET" \
    '{method: $m, url: $u, body: $b, loggedDate: $t, loggedDateString: "2026-12-01T10:00:00Z",
      headers: {Authorization: $s, "Content-Type": "application/json"}}'
}
order_body() { # REF VALOR [manual]
  local mode=""
  [[ "${3:-}" == manual ]] && mode=',"capture_mode":"manual"'
  printf '{"type":"point","external_reference":"%s","transactions":{"payments":[{"amount":"%s"}]},"config":{"point":{"terminal_id":"%s"}}%s}' \
    "$1" "$2" "$TERMINAL" "$mode"
}
capture_body() { printf '{"transactions":{"payments":[{"amount":"%s"}]}}' "$1"; }

jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 500.00 manual)" 1796000100000
  entry POST "/v1/orders" "$(order_body "$REF_B" 120.00 manual)" 1796000200000
  entry POST "/v1/orders" "$(order_body "$REF_C" 80.00 manual)" 1796000250000
  entry POST "/v1/orders" "$(order_body "$REF_S" 33.00)" 1796000300000
  entry POST "/v1/orders/$ORD_A/capture" "$(capture_body 300.00)" 1796000400000
  entry POST "/v1/orders/$ORD_B/capture" "$(capture_body 50.00)" 1796000500000
  entry POST "/v1/orders/$ORD_A/cancel" "" 1796000600000
  entry POST "/v1/orders/$ORD_B/cancel" "" 1796000650000
) >"$tmp/journal.json"

decided_c="$(jq -n --arg id "$ORD_C" '{priority: 1, metadata: {"zeny-fake-psp": {tipo: "preautorizacao", id: $id, decisao: "aprovar"}},
  request: {method: "GET", urlPath: "/v1/orders/\($id)"}, response: {status: 200, jsonBody: {}}}')"
reset_registered() { jq -n --argjson d "$decided_c" '[$d]' >"$tmp/registered.json"; }
reset_registered

python3 -I "$ROOT/tests/lib/fake_admin_server.py" "$tmp/journal.json" "$tmp/registered.json" "$tmp/port" &
server_pid=$!
for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"

act() { timeout 30 python3 -I "$action" "$@" 2>&1; }
registered_count() { jq 'length' "$tmp/registered.json"; }
# stub METHOD CAMINHO : o último stub registrado para o método e o caminho.
stub() { jq -c --arg m "$1" --arg p "$2" '[.[] | select(.request.method == $m and .request.urlPath == $p)] | last' "$tmp/registered.json"; }

# listar: as pré-autorizações e as capturas pendentes, a venda só entre as orders do terminal
assert_exit 0 "listar sai com 0" -- act listar
out="$ASSERT_OUT"
assert_contains "$out" "Pré-autorizações pendentes: 2" "listar conta as pré-autorizações pendentes (a decidida não entra)"
assert_contains "$out" "Capturas pendentes: 0" "listar não mostra captura de pré-autorização ainda não aprovada"
assert_contains "$out" "Orders do terminal pendentes: 1" "a venda comum segue em orders do terminal, só ela"
for needle in "$ORD_A" "500.00" "$ORD_B" "120.00" "$ORD_S" "33.00"; do
  assert_contains "$out" "$needle" "listar mostra $needle"
done
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$out" "$secret" "listar não vaza $secret"; done

# a pré-autorização aprovada: a consulta, a busca, a captura na hora e o cancelamento na hora
assert_exit 0 "aprovar preautorizacao com id" -- act aprovar preautorizacao "$ORD_A"
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$ASSERT_OUT" "$secret" "aprovar não vaza $secret"; done
get="$(stub GET "/v1/orders/$ORD_A")"
assert_eq "1" "$(jq .priority <<<"$get")" "a consulta tem a prioridade das decisões"
assert_eq "action_required" "$(jq -r .response.jsonBody.status <<<"$get")" "pré-autorização aprovada: action_required"
assert_eq "waiting_capture" "$(jq -r .response.jsonBody.status_detail <<<"$get")" "pré-autorização aprovada: waiting_capture"
assert_eq "manual" "$(jq -r .response.jsonBody.capture_mode <<<"$get")" "a order ecoa capture_mode manual"
assert_eq "$ORD_A" "$(jq -r .response.jsonBody.id <<<"$get")" "order: id"
assert_eq "$REF_A" "$(jq -r .response.jsonBody.external_reference <<<"$get")" "order: external_reference"
assert_eq "500.00" "$(jq -r .response.jsonBody.total_amount <<<"$get")" "order: o valor pré-autorizado"
assert_eq "$TERMINAL" "$(jq -r .response.jsonBody.config.point.terminal_id <<<"$get")" "order: terminal"
assert_eq "1" "$(jq '.response.jsonBody.transactions.payments | length' <<<"$get")" "um único pagamento"
assert_eq "$PAY_A" "$(jq -r '.response.jsonBody.transactions.payments[0].id' <<<"$get")" "pagamento: id"
assert_eq "action_required" "$(jq -r '.response.jsonBody.transactions.payments[0].status' <<<"$get")" "pagamento: action_required"
assert_eq "waiting_capture" "$(jq -r '.response.jsonBody.transactions.payments[0].status_detail' <<<"$get")" "pagamento: waiting_capture"
assert_eq "500.00" "$(jq -r '.response.jsonBody.transactions.payments[0].amount' <<<"$get")" "pagamento: o valor pré-autorizado"
[[ "$(jq -r '.response.jsonBody.transactions.payments[0].date_approved' <<<"$get")" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z$ ]] || _assert_fail "date_approved em Instant ISO-8601"
assert_eq "4242" "$(jq -r '.response.jsonBody.transactions.payments[0].card.last_digits' <<<"$get")" "cartão fictício: 4 últimos"
assert_not_contains "$get" "first_digits" "order sem número de cartão"
assert_eq "preautorizacao" "$(jq -r '.metadata["zeny-fake-psp"].tipo' <<<"$get")" "stub marcado com o tipo"
assert_eq "aprovar" "$(jq -r '.metadata["zeny-fake-psp"].decisao' <<<"$get")" "stub marcado com a decisão"
by_ref="$(jq -c '[.[] | select(.request.urlPath == "/v1/orders" and .request.queryParameters.external_reference.equalTo == "'"$REF_A"'")] | last' "$tmp/registered.json")"
assert_eq "$ORD_A" "$(jq -r '.response.jsonBody.data[0].id' <<<"$by_ref")" "busca por referência devolve a order"
assert_eq "action_required" "$(jq -r '.response.jsonBody.data[0].status' <<<"$by_ref")" "busca por referência: action_required"

cap="$(stub POST "/v1/orders/$ORD_A/capture")"
assert_eq "200" "$(jq .response.status <<<"$cap")" "a captura é respondida na hora, 200"
assert_eq "response-template" "$(jq -r '.response.transformers[0]' <<<"$cap")" "a captura usa o valor do corpo (template)"
capbody="$(jq -r .response.body <<<"$cap")"
assert_contains "$capbody" "{{jsonPath request.body '\$.transactions.payments[0].amount'}}" "o capturado vem do corpo da captura"
assert_contains "$capbody" '"status":"processed"' "a captura devolve a order processed"
assert_contains "$capbody" '"capture_mode":"manual"' "a captura devolve a captura manual"
assert_contains "$capbody" '"total_amount":"500.00"' "a captura devolve o pré-autorizado na order"
assert_contains "$capbody" "\"id\":\"$PAY_A\"" "a captura usa o pagamento da pré-autorização"

rel="$(stub POST "/v1/orders/$ORD_A/cancel")"
assert_eq "200" "$(jq .response.status <<<"$rel")" "o cancelamento é respondido na hora, 200"
assert_eq "canceled" "$(jq -r .response.jsonBody.status <<<"$rel")" "o cancelamento devolve canceled"
assert_eq "manual" "$(jq -r .response.jsonBody.capture_mode <<<"$rel")" "o cancelamento ecoa capture_mode manual"
assert_eq "500.00" "$(jq -r .response.jsonBody.total_amount <<<"$rel")" "o cancelamento devolve o pré-autorizado"
assert_eq "null" "$(jq -c '.serveEventListeners' <<<"$rel")" "o cancelamento não registra a consulta canceled (é a ação liberacao)"

# decidida: some da lista e não decide de novo
before="$(registered_count)"
assert_exit 1 "aprovar de novo a pré-autorização decidida" -- act aprovar preautorizacao "$ORD_A"
assert_contains "$ASSERT_OUT" "decidid" "mensagem em pt-BR para o id já decidido"
assert_eq "$before" "$(registered_count)" "id já decidido não registra stub"
assert_exit 0 "listar de novo" -- act listar
assert_contains "$ASSERT_OUT" "Pré-autorizações pendentes: 1" "a decidida saiu da lista"
assert_contains "$ASSERT_OUT" "Capturas pendentes: 1" "a captura da aprovada segue pendente"
assert_contains "$ASSERT_OUT" "$CAP_A" "a lista mostra a captura pendente"
assert_contains "$ASSERT_OUT" "300.00" "a lista mostra o capturado pedido"

# a liberação (cancelamento da pré-autorização aprovada): só a consulta decide; o cancelamento já foi respondido
assert_contains "$ASSERT_OUT" "Liberações pendentes: 1" "a liberação da aprovada está pendente (a da não aprovada não entra)"
assert_contains "$ASSERT_OUT" "$LIB_A" "a lista mostra a liberação pendente"
assert_not_contains "$ASSERT_OUT" "LIB${REF_B^^}" "a liberação da pré-autorização não aprovada não aparece"
assert_exit 0 "aprovar liberacao com id" -- act aprovar liberacao "$LIB_A"
get="$(stub GET "/v1/orders/$ORD_A")"
assert_eq "canceled" "$(jq -r .response.jsonBody.status <<<"$get")" "liberação aprovada: a consulta mostra canceled"
assert_eq "manual" "$(jq -r .response.jsonBody.capture_mode <<<"$get")" "liberação aprovada: capture_mode manual"
assert_eq "liberacao" "$(jq -r '.metadata["zeny-fake-psp"].tipo' <<<"$get")" "a decisão da liberação é marcada liberacao"
before="$(registered_count)"
assert_exit 1 "decidir de novo a liberação" -- act recusar liberacao "$LIB_A"
assert_contains "$ASSERT_OUT" "decidid" "liberação decidida diz isso"
assert_eq "$before" "$(registered_count)" "liberação decidida não registra stub"
reset_registered
assert_exit 0 "aprovar a pré-autorização (estado limpo)" -- act aprovar preautorizacao "$ORD_A"
assert_exit 0 "recusar liberacao" -- act recusar liberacao "$LIB_A"
get="$(stub GET "/v1/orders/$ORD_A")"
assert_eq "action_required" "$(jq -r .response.jsonBody.status <<<"$get")" "liberação recusada: a consulta segue autorizada"
assert_eq "waiting_capture" "$(jq -r .response.jsonBody.status_detail <<<"$get")" "liberação recusada: waiting_capture"
assert_exit 1 "liberação de pré-autorização não aprovada" -- act aprovar liberacao "LIB${REF_B^^}"
assert_exit 1 "liberação pedida como captura (outro tipo)" -- act aprovar captura "$LIB_A"

# a pré-autorização recusada: a order failed, sem captura nem cancelamento
reset_registered
assert_exit 0 "recusar preautorizacao sem id (a mais recente pendente)" -- act recusar preautorizacao
get="$(stub GET "/v1/orders/$ORD_B")"
assert_eq "failed" "$(jq -r .response.jsonBody.status <<<"$get")" "pré-autorização recusada: failed"
assert_eq "manual" "$(jq -r .response.jsonBody.capture_mode <<<"$get")" "a recusada ecoa capture_mode manual"
assert_eq "0" "$(jq '[.response.jsonBody.transactions.payments[]? | select(.status == "processed" or .status == "action_required")] | length' <<<"$get")" "recusada sem pagamento válido"
assert_eq "null" "$(stub POST "/v1/orders/$ORD_B/capture")" "recusada não registra captura"
assert_eq "null" "$(stub POST "/v1/orders/$ORD_B/cancel")" "recusada não registra cancelamento"

# a captura pendente (a pré-autorização foi aprovada): aprovar calcula o capturado e a sobra
reset_registered
assert_exit 0 "aprovar a pré-autorização para decidir a captura" -- act aprovar preautorizacao "$ORD_A"
assert_exit 0 "aprovar captura com id" -- act aprovar captura "$CAP_A"
assert_contains "$ASSERT_OUT" "300.00" "a saída diz o capturado"
assert_contains "$ASSERT_OUT" "200.00" "a saída diz a sobra liberada"
get="$(stub GET "/v1/orders/$ORD_A")"
assert_eq "processed" "$(jq -r .response.jsonBody.status <<<"$get")" "captura aprovada: order processed"
assert_eq "manual" "$(jq -r .response.jsonBody.capture_mode <<<"$get")" "captura aprovada: capture_mode manual"
assert_eq "500.00" "$(jq -r .response.jsonBody.total_amount <<<"$get")" "captura aprovada: o pré-autorizado na order"
assert_eq "1" "$(jq '[.response.jsonBody.transactions.payments[] | select(.status == "processed")] | length' <<<"$get")" "captura aprovada: um pagamento processed"
assert_eq "300.00" "$(jq -r '.response.jsonBody.transactions.payments[0].amount' <<<"$get")" "captura aprovada: o capturado no pagamento"
assert_eq "$PAY_A" "$(jq -r '.response.jsonBody.transactions.payments[0].id' <<<"$get")" "captura aprovada: o pagamento da pré-autorização"
assert_eq "captura" "$(jq -r '.metadata["zeny-fake-psp"].tipo' <<<"$get")" "a decisão da captura é marcada captura"
assert_eq "$CAP_A" "$(jq -r '.metadata["zeny-fake-psp"].id' <<<"$get")" "a decisão da captura é marcada com o id da captura"
before="$(registered_count)"
assert_exit 1 "decidir de novo a captura decidida" -- act recusar captura "$CAP_A"
assert_contains "$ASSERT_OUT" "decidid" "captura decidida diz isso"
assert_eq "$before" "$(registered_count)" "captura decidida não registra stub"

# a captura recusada: a consulta volta failed (a intenção de captura falha no servidor)
reset_registered
assert_exit 0 "aprovar a pré-autorização (de novo, estado limpo)" -- act aprovar preautorizacao "$ORD_A"
assert_exit 0 "recusar captura" -- act recusar captura "$CAP_A"
assert_eq "failed" "$(jq -r .response.jsonBody.status <<<"$(stub GET "/v1/orders/$ORD_A")")" "captura recusada: order failed"

# ids que não valem: código 1, mensagem pt-BR, nenhum stub
reset_registered
before="$(registered_count)"
assert_exit 1 "id inexistente" -- act aprovar preautorizacao "ORDINEXISTENTE"
assert_contains "$ASSERT_OUT" "não encontrad" "mensagem em pt-BR para o id inexistente"
assert_exit 1 "venda comum pedida como pré-autorização (outro tipo)" -- act aprovar preautorizacao "$ORD_S"
assert_contains "$ASSERT_OUT" "outro tipo" "mensagem para o id de outro tipo"
assert_exit 1 "pré-autorização pedida como venda (outro tipo)" -- act aprovar terminal "$ORD_B"
assert_contains "$ASSERT_OUT" "outro tipo" "mensagem para a pré-autorização pedida como venda"
assert_exit 1 "pré-autorização pedida como captura" -- act aprovar captura "$ORD_B"
assert_exit 1 "captura pedida como pré-autorização (outro tipo)" -- act recusar preautorizacao "$CAP_A"
assert_exit 1 "captura de pré-autorização não aprovada" -- act aprovar captura "CAP${REF_B^^}"
assert_exit 1 "captura sem pendente, com a pré-autorização ainda não aprovada" -- act aprovar captura
for ruim in 'a b' 'x/y' '../etc' "ORD'" 'ORD"X' 'ORD.*' '$(id)'; do
  assert_exit 1 "id hostil '$ruim'" -- act aprovar preautorizacao "$ruim"
  assert_not_contains "$ASSERT_OUT" "Traceback" "id hostil sem rastreio"
done
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$ASSERT_OUT" "$secret" "erro não vaza $secret"; done
assert_eq "$before" "$(registered_count)" "ids inválidos não registram stub"

# a captura com valor acima do pré-autorizado não vira stub
jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 500.00 manual)" 1796000100000
  entry POST "/v1/orders/$ORD_A/capture" "$(capture_body 900.00)" 1796000400000
) >"$tmp/journal.json"
reset_registered
assert_exit 0 "aprovar a pré-autorização do valor excedido" -- act aprovar preautorizacao "$ORD_A"
before="$(registered_count)"
assert_exit 1 "capturar acima do pré-autorizado" -- act aprovar captura "$CAP_A"
assert_contains "$ASSERT_OUT" "pré-autorizado" "mensagem diz o limite do pré-autorizado"
assert_eq "$before" "$(registered_count)" "captura acima do pré-autorizado não registra stub"

# terminal e valor do pedido entram em corpos com template: formato fora do esperado nunca é listado nem decidível
jq -s '.' <(
  entry POST "/v1/orders" "$(order_body "$REF_A" 500.00 manual)" 1796000100000
  entry POST "/v1/orders" "$(order_body "$REF_B" '{{request.body}}' manual)" 1796000200000
  entry POST "/v1/orders" "$(order_body "$REF_C" 80.00 manual | sed "s/$TERMINAL/{{now}}/")" 1796000250000
) >"$tmp/journal.json"
reset_registered
assert_exit 0 "listar com valor e terminal hostis" -- act listar
assert_contains "$ASSERT_OUT" "$ORD_A" "a pré-autorização boa segue listada"
assert_not_contains "$ASSERT_OUT" "$ORD_B" "valor fora do formato não é listado"
assert_not_contains "$ASSERT_OUT" "$ORD_C" "terminal fora do formato não é listado"
before="$(registered_count)"
assert_exit 1 "aprovar pré-autorização de valor hostil" -- act aprovar preautorizacao "$ORD_B"
assert_exit 1 "aprovar pré-autorização de terminal hostil" -- act aprovar preautorizacao "$ORD_C"
assert_eq "$before" "$(registered_count)" "pedido de valor ou terminal hostil não registra stub"

# respostas hostis do /__admin (com o segredo e o Authorization): os tipos novos não os imprimem nem soltam rastreio
kill "$server_pid" 2>/dev/null
server_pid=""
for modo in erro500 naojson corpolista lista semurl datatexto; do
  rm -f "$tmp/port"
  python3 -I "$ROOT/tests/lib/fake_admin_hostile.py" "$modo" "$tmp/port" "$SECRET" &
  server_pid=$!
  for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
  export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"
  for args in "listar" "aprovar preautorizacao" "recusar preautorizacao $ORD_A" "aprovar captura" "recusar captura $CAP_A" "aprovar liberacao" "recusar liberacao $LIB_A"; do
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
