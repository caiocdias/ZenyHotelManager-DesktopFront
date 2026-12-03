#!/usr/bin/env bash
# Stubs da pré-autorização Smart POS do provedor falso (M8 E09, Task 1): a order de captura manual (`capture_mode:
# manual`) tem a rota própria `order-criar-manual`, que ecoa a captura manual (o servidor falha fechado sem o eco) e
# registra a consulta pendente, a por referência e o cancelamento; a venda comum (`order-criar`) não muda. Teste
# estático sobre o mappings.json (e, se o servidor real existir, sobre o fio do pin): sem dado de cartão real.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

mappings="$ROOT/tools/server-env/fake-psp/mappings.json"

manual="$(jq -c '.mappings[] | select(.name == "order-criar-manual")' "$mappings" 2>/dev/null)"
common="$(jq -c '.mappings[] | select(.name == "order-criar")' "$mappings" 2>/dev/null)"

assert_eq "1" "$(jq -s 'length' <<<"$manual" 2>/dev/null)" "existe a rota order-criar-manual"
assert_eq "POST" "$(jq -r '.request.method' <<<"$manual")" "a order manual é POST"
assert_eq "/v1/orders" "$(jq -r '.request.urlPath' <<<"$manual")" "a order manual é /v1/orders"
assert_eq "true" "$(jq '.priority < '"$(jq '.priority' <<<"$common")" <<<"$manual")" "a rota manual vence a da venda comum"
assert_contains "$(jq -r '.request.bodyPatterns[0].matchesJsonPath' <<<"$manual")" "capture_mode" "a rota manual casa o corpo com capture_mode"
assert_contains "$(jq -r '.request.bodyPatterns[0].matchesJsonPath' <<<"$manual")" "manual" "a rota manual casa capture_mode manual"
assert_eq "null" "$(jq -c '.request.bodyPatterns' <<<"$common")" "a venda comum não casa corpo (não regride)"
assert_eq "201" "$(jq -r '.response.status' <<<"$manual")" "a order manual responde 201"
assert_contains "$(jq -r '.response.body' <<<"$manual")" '"capture_mode":"manual"' "a resposta ecoa capture_mode manual"
assert_contains "$(jq -r '.response.body' <<<"$manual")" '"status":"created"' "a resposta é a order created"

# Cada registro dinâmico da order manual (consulta pendente, cancelamento, busca) ecoa a captura manual.
bodies="$(jq -c '.serveEventListeners[].parameters.body | fromjson' <<<"$manual" 2>/dev/null)"
assert_eq "3" "$(wc -l <<<"$bodies" | tr -d ' ')" "a order manual registra três rotas"
for nome in order-pendente order-cancelada order-pendente-por-referencia; do
  rota="$(jq -c --arg n "$nome" 'select(.name == $n)' <<<"$bodies")"
  [[ -n "$rota" ]] || _assert_fail "a order manual registra $nome"
  assert_contains "$rota" '"capture_mode":"manual"' "$nome ecoa capture_mode manual"
done
assert_eq "created" "$(jq -r 'select(.name == "order-pendente") | .response.jsonBody.status' <<<"$bodies")" "a consulta pendente é created"
assert_eq "canceled" "$(jq -r 'select(.name == "order-cancelada") | .response.jsonBody.status' <<<"$bodies")" "o cancelamento devolve canceled"
assert_eq "/v1/orders/ORD{{upper (jsonPath originalRequest.body '\$.external_reference')}}/cancel" \
  "$(jq -r 'select(.name == "order-cancelada") | .request.urlPath' <<<"$bodies")" "o cancelamento é /v1/orders/{id}/cancel"

# A venda comum segue sem o eco (o servidor compara a captura da venda com automatic).
assert_not_contains "$common" "capture_mode" "order-criar (venda) não ecoa capture_mode"

# Nenhum dado de cartão real nos stubs: nada de número, titular, NSU ou first_digits.
tudo="$(<"$mappings")"
for proibido in first_digits card_number cardholder holder nsu "Bearer"; do
  assert_not_contains "$tudo" "$proibido" "mappings.json sem $proibido"
done
# (os zeros do rtrId fictício da devolução não contam)
if grep -Eo '[0-9]{13,19}' <<<"$tudo" | grep -Evq '^0+$'; then _assert_fail "mappings.json com sequência de 13 a 19 dígitos (cara de número de cartão)"; fi

# O LEIA-ME §6 descreve os tipos e as ações novas, com o comando PowerShell (docker compose run).
leia="$(<"$ROOT/tools/server-env/LEIA-ME.md")"
for acao in "aprovar preautorizacao" "recusar preautorizacao" "aprovar captura" "recusar captura" "aprovar liberacao" "recusar liberacao"; do
  assert_contains "$leia" "--profile zeny-front-acoes run --rm fake-psp-acao $acao" "LEIA-ME traz o comando '$acao'"
done
assert_contains "$leia" "Capturas pendentes" "LEIA-ME descreve a lista das capturas pendentes"
assert_contains "$leia" "Liberações pendentes" "LEIA-ME descreve a lista das liberações pendentes"
assert_not_contains "$leia" "A liberação sem captura não tem comando" "LEIA-ME não diz mais que a liberação não tem comando"

# O fio do pin: o corpo manual, a captura e o cancelamento.
real_srv="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && server_repo' _ "$ROOT" 2>/dev/null)"
real_commit="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && pin_get commit' _ "$ROOT" 2>/dev/null)"
base="src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake"
if [[ -z "$real_srv" || -z "$real_commit" ]] || ! git -C "$real_srv" cat-file -e "$real_commit:$base/FakePspWire.kt" 2>/dev/null; then
  skip_case "servidor real indisponível: fio da pré-autorização contra o pin"
else
  wire="$(git -C "$real_srv" show "$real_commit:$base/FakePspWire.kt")"
  prov="$(git -C "$real_srv" show "$real_commit:$base/FakePspPaymentProvider.kt")"
  assert_contains "$wire" '"capture_mode"' "pin: o corpo da order manual traz capture_mode"
  assert_contains "$wire" '"manual".takeIf' "pin: o valor é manual"
  assert_contains "$prov" 'listOf("v1", "orders", capture.orderId, "capture")' "pin: captura em /v1/orders/{id}/capture"
  assert_contains "$prov" 'listOf("v1", "orders", cancel.orderId, "cancel")' "pin: cancelamento em /v1/orders/{id}/cancel"
fi

finish
