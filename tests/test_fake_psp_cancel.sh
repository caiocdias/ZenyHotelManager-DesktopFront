#!/usr/bin/env bash
# Rota de cancelamento da order do provedor falso (M0 E07): a intenção Smart POS vencida faz o servidor enviar
# `POST /v1/orders/{id}/cancel` (pedido CANCEL_TERMINAL_OPERATION); sem a rota no mock o pedido terminava FAILED
# (NOT_FOUND). O `order-criar` registra, junto da order pendente, a rota de cancelamento dela, que devolve a order
# `canceled` com os campos que o servidor lê (id, referência externa, valor e terminal).
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

mappings="$ROOT/tools/server-env/fake-psp/mappings.json"

# O corpo de cada registro dinâmico do `order-criar` é um JSON em texto.
stub="$(jq -r '.mappings[] | select(.name == "order-criar") | .serveEventListeners[].parameters.body
  | fromjson | select(.name == "order-cancelada") | tojson' "$mappings" 2>/dev/null)"

assert_eq "1" "$(jq -s 'length' <<<"$stub" 2>/dev/null)" "order-criar registra a rota order-cancelada"
assert_eq "POST" "$(jq -r '.request.method' <<<"$stub")" "o cancelamento é POST"
assert_eq "/v1/orders/ORD{{upper (jsonPath originalRequest.body '\$.external_reference')}}/cancel" \
  "$(jq -r '.request.urlPath' <<<"$stub")" "o caminho é /v1/orders/{id}/cancel, com o id da order criada"
assert_eq "200" "$(jq -r '.response.status' <<<"$stub")" "responde 200"
assert_eq "canceled" "$(jq -r '.response.jsonBody.status' <<<"$stub")" "a order volta canceled"
for campo in id external_reference total_amount; do
  assert_eq "true" "$(jq --arg c "$campo" '.response.jsonBody | has($c)' <<<"$stub")" "a order cancelada traz $campo"
done
assert_eq "true" "$(jq '.response.jsonBody.config.point | has("terminal_id")' <<<"$stub")" "a order cancelada traz o terminal"

finish
