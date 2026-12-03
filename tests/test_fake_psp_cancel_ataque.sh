#!/usr/bin/env bash
# Ataque da M0 E07 (dado pessoal ou segredo): a rota de cancelamento do provedor falso só ecoa id, referência,
# valor e terminal do corpo do pedido; nunca cabeçalhos (Authorization), pagador, e-mail ou documento. E a rota
# nova não é de outro verbo nem solta (sem curinga) e o mapeamento continua JSON válido.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

mappings="$ROOT/tools/server-env/fake-psp/mappings.json"
assert_eq "true" "$(jq -e . "$mappings" >/dev/null 2>&1 && echo true || echo false)" "mappings.json é JSON válido"

stub="$(jq -r '.mappings[] | select(.name == "order-criar") | .serveEventListeners[].parameters.body
  | fromjson | select(.name == "order-cancelada") | tojson' "$mappings" 2>/dev/null)"
assert_eq "1" "$(jq -s 'length' <<<"$stub" 2>/dev/null)" "uma única rota order-cancelada"

# Só o corpo do pedido (originalRequest.body) alimenta a resposta, e só nestes campos.
refs="$(jq -r '.response | tojson' <<<"$stub" | grep -oE "originalRequest\.[a-zA-Z]+( body)? '[^']*'|originalRequest\.[a-zA-Z.]+" | sort -u)"
for proibido in originalRequest.headers Authorization cookies payer email document identification; do
  if grep -qi "$proibido" <<<"$(jq -r '.response | tojson' <<<"$stub")"; then
    assert_eq "ausente" "presente" "a resposta da order cancelada não toca em $proibido"
  else
    assert_eq "ausente" "ausente" "a resposta da order cancelada não toca em $proibido"
  fi
done
campos="$(jq -r '.response | tojson' <<<"$stub" | grep -oE "jsonPath originalRequest\.body '[^']*'" | sed "s/.*'\(.*\)'/\1/" | sort -u | paste -sd,)"
assert_eq '$.config.point.terminal_id,$.external_reference,$.transactions.payments[0].amount' "$campos" \
  "a resposta lê só terminal, referência e valor do corpo"
assert_eq "false" "$(jq -r '.request | has("urlPattern") or has("urlPathPattern") or has("url")' <<<"$stub")" \
  "o caminho é exato (urlPath), sem padrão que capture outras orders"
: "$refs"

finish
