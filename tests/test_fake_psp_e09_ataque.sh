#!/usr/bin/env bash
# Ataque da etapa M8 E09 à ação do provedor falso (Riscos: dado pessoal ou segredo), contra a API de administração
# simulada: (1) capturado + liberado = pré-autorizado na resposta calculada (parcial, total, centavos, formatos
# diferentes); (2) nenhum stub nem saída leva o Authorization, o segredo ou dado de cartão que o diário traga além
# de bandeira e 4 últimos; (3) id hostil (argumento ou referência/valor do diário) não vira caminho nem padrão de
# stub, sai ≠ 0 em pt-BR, sem rastreio; (4) decisão repetida ou oposta, e pedidos de outro tipo, são recusados.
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
SECRET="SEGREDO-do-bearer-9911"
CARDNUM="4111111111111111"
HOLDER="JOAOTITULARREAL"
NSU="NSU987654321"
TERMINAL="demo-terminal-01"

entry() { # METHOD URL BODY
  jq -n --arg m "$1" --arg u "$2" --arg b "$3" --arg s "Bearer $SECRET" \
    '{method: $m, url: $u, body: $b, loggedDate: 1796000100000, loggedDateString: "2026-12-01T10:00:00Z",
      headers: {Authorization: $s, "Content-Type": "application/json"}}'
}
# Corpo com dado pessoal e de cartão que o provedor real nunca devolveria ao front: nada disso pode ser copiado.
order_body() { # REF VALOR [manual]
  local mode=""
  [[ "${3:-}" == manual ]] && mode=',"capture_mode":"manual"'
  printf '{"type":"point","external_reference":"%s","transactions":{"payments":[{"amount":"%s","card_number":"%s","cardholder":"%s","nsu":"%s"}]},"payer":{"name":"%s"},"config":{"point":{"terminal_id":"%s"}}%s}' \
    "$1" "$2" "$CARDNUM" "$HOLDER" "$NSU" "$HOLDER" "$TERMINAL" "$mode"
}
capture_body() { printf '{"transactions":{"payments":[{"amount":"%s","card_number":"%s","cardholder":"%s"}]}}' "$1" "$CARDNUM" "$HOLDER"; }
upper() { printf '%s' "${1^^}"; }

# Casos de captura: REF PRÉ-AUTORIZADO CAPTURADO LIBERADO_ESPERADO
cases=(
  "partial1aaaaaaaaaaaaaaaaaaaaaaaaaaa 500.00 123.45 376.55"
  "total1aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa 500.00 500.00 0.00"
  "cents1aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa 1000.10 0.05 1000.05"
  "intfmt1aaaaaaaaaaaaaaaaaaaaaaaaaaaaa 500.00 500 0.00"
  "intcap1aaaaaaaaaaaaaaaaaaaaaaaaaaaaa 500.00 300 200.00"
  "zerocap1aaaaaaaaaaaaaaaaaaaaaaaaaaaa 80.00 0.00 80.00"
)
# Referências hostis do diário (não podem virar id, caminho nem padrão de stub) e capturas com valor hostil.
LONGREF="$(printf 'L%.0s' $(seq 1 100))"
hostile_refs=('a.*b' '../x' 'a/b' "a'b" 'a"b' 'a b' '(a|b)' '[a-z]+' "$LONGREF")
bad_amounts=('1e3' '-5' '300.001' '{{request.body}}' '300 ' '1,5' '0x10' '')

{
  for c in "${cases[@]}"; do
    read -r ref pre cap _ <<<"$c"
    entry POST "/v1/orders" "$(order_body "$ref" "$pre" manual)"
    entry POST "/v1/orders/ORD$(upper "$ref")/capture" "$(capture_body "$cap")"
  done
  for ref in "${hostile_refs[@]}"; do
    entry POST "/v1/orders" "$(order_body "$ref" 10.00 manual)"
    entry POST "/v1/orders" "$(order_body "$ref" 11.00)"
  done
  entry POST "/v1/orders" "$(order_body badamtaaaaaaaaaaaaaaaaaaaaaaaaaaaa 100.00 manual)"
  for amt in "${bad_amounts[@]}"; do
    entry POST "/v1/orders/ORDBADAMTAAAAAAAAAAAAAAAAAAAAAAAAAAAA/capture" "$(capture_body "$amt")"
  done
  entry POST "/v1/orders/ORD..%2f..%2fx/capture" "$(capture_body 1.00)"
  entry POST "/v1/orders/ORD.*/refund" ""
  entry POST "/v1/orders/$LONGREF$LONGREF/capture" "$(capture_body 1.00)"
  entry POST "/v1/orders" "$(order_body salecccccccccccccccccccccccccccc 42.42)"
  entry POST "/v1/orders/ORDSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC/refund" ""
  entry POST "/v1/orders/ORDSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC/capture" "$(capture_body 1.00)"
  entry POST "/v1/orders/ORDPARTIAL1AAAAAAAAAAAAAAAAAAAAAAAAAAA/refund" ""
} | jq -s '.' >"$tmp/journal.json"

echo '[]' >"$tmp/registered.json"
python3 -I "$ROOT/tests/lib/fake_admin_server.py" "$tmp/journal.json" "$tmp/registered.json" "$tmp/port" &
server_pid=$!
for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"

act() { timeout 30 python3 -I "$action" "$@" 2>&1; }
registered_count() { jq 'length' "$tmp/registered.json"; }
stub() { jq -c --arg m "$1" --arg p "$2" '[.[] | select(.request.method == $m and .request.urlPath == $p)] | last' "$tmp/registered.json"; }

# listar: só ids de referências boas; nada hostil, nada de segredo ou cartão
assert_exit 0 "listar sai com 0" -- act listar
out="$ASSERT_OUT"
for proibido in "$SECRET" "Bearer" "Authorization" "$CARDNUM" "$HOLDER" "$NSU" "Traceback" "a.*b" "../x" "a/b" "(a|b)" "$LONGREF"; do
  assert_not_contains "$out" "$proibido" "listar não mostra '${proibido:0:12}'"
done
assert_contains "$out" "Pré-autorizações pendentes: 7" "listar só conta as 6 casos e a dos valores hostis (referências hostis fora)"

# (1) capturado + liberado = pré-autorizado, em cada caso, na saída e no stub
for c in "${cases[@]}"; do
  read -r ref pre cap rel <<<"$c"
  ord="ORD$(upper "$ref")"
  cid="CAP$(upper "$ref")"
  assert_exit 0 "aprovar a pré-autorização $ref" -- act aprovar preautorizacao "$ord"
  assert_exit 0 "aprovar a captura $ref ($cap de $pre)" -- act aprovar captura "$cid"
  assert_contains "$ASSERT_OUT" "liberado $rel" "[$ref] a saída diz liberado $rel"
  assert_contains "$ASSERT_OUT" "Capturado $cap;" "[$ref] a saída diz capturado $cap"
  sum="$(python3 -I -c 'import sys; from decimal import Decimal as D; print(D(sys.argv[1]) + D(sys.argv[2]) == D(sys.argv[3]))' "$cap" "$rel" "$pre")"
  assert_eq "True" "$sum" "[$ref] capturado + liberado = pré-autorizado"
  get="$(stub GET "/v1/orders/$ord")"
  assert_eq "processed" "$(jq -r .response.jsonBody.status <<<"$get")" "[$ref] order processed"
  assert_eq "$cap" "$(jq -r '.response.jsonBody.transactions.payments[0].amount' <<<"$get")" "[$ref] o capturado no pagamento é o do corpo"
  assert_eq "$pre" "$(jq -r '.response.jsonBody.total_amount' <<<"$get")" "[$ref] o pré-autorizado na order"
done

# captura com valor hostil no corpo: nunca listada nem decidível
assert_exit 0 "aprovar a pré-autorização dos valores hostis" -- act aprovar preautorizacao ORDBADAMTAAAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_exit 0 "listar com valores de captura hostis" -- act listar
assert_not_contains "$ASSERT_OUT" "CAPBADAMT" "captura com valor fora do formato não é listada"
before="$(registered_count)"
assert_exit 1 "aprovar captura de valor hostil" -- act aprovar captura CAPBADAMTAAAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_not_contains "$ASSERT_OUT" "Traceback" "captura de valor hostil sem rastreio"
assert_eq "$before" "$(registered_count)" "captura de valor hostil não registra stub"

# (4) decisão repetida, oposta e de outro tipo
before="$(registered_count)"
assert_exit 1 "recusar a pré-autorização já aprovada" -- act recusar preautorizacao ORDPARTIAL1AAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_contains "$ASSERT_OUT" "decidid" "pré-autorização decidida: mensagem em pt-BR"
assert_exit 1 "recusar a captura já aprovada" -- act recusar captura CAPPARTIAL1AAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_exit 1 "aprovar de novo a captura já aprovada" -- act aprovar captura CAPPARTIAL1AAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_exit 1 "pedido de captura para venda comum não vira captura" -- act aprovar captura CAPSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC
assert_exit 1 "pedido de estorno para pré-autorização não vira estorno" -- act aprovar estorno ESTPARTIAL1AAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_exit 1 "pré-autorização pedida como estorno" -- act aprovar estorno ORDPARTIAL1AAAAAAAAAAAAAAAAAAAAAAAAAAA
assert_eq "$before" "$(registered_count)" "decisões recusadas não registram stub"

# estorno: a venda só é estornável depois de aprovada; recusar depois de aprovar não vale
assert_exit 1 "estorno da venda ainda não aprovada" -- act aprovar estorno ESTSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC
assert_exit 0 "aprovar a venda" -- act aprovar terminal ORDSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC
assert_exit 0 "aprovar o estorno" -- act aprovar estorno ESTSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC
assert_eq "42.42" "$(jq -r '.response.jsonBody.transactions.refunds[0].amount' <<<"$(stub GET "/v1/orders/ORDSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC")")" "estorno do valor inteiro da venda"
assert_exit 1 "recusar o estorno já aprovado" -- act recusar estorno ESTSALECCCCCCCCCCCCCCCCCCCCCCCCCCCC

# (3) id hostil nos argumentos de todos os tipos: ≠ 0, pt-BR, sem rastreio, sem stub
before="$(registered_count)"
longarg81="$(printf 'A%.0s' $(seq 1 81))"
longarg300="$(printf 'A%.0s' $(seq 1 300))"
for tipo in pix devolucao terminal preautorizacao captura estorno; do
  for ruim in 'a b' 'x/y' '../etc' '..' '.' "a'b" 'a"b' 'ORD.*' 'CAP.*' 'EST[A-Z]+' '(a|b)' '$(id)' '%2e%2e' 'a\b' "$longarg81" "$longarg300" $'a\nb'; do
    for verbo in aprovar recusar; do
      ASSERT_OUT="$(timeout 30 python3 -I "$action" "$verbo" "$tipo" "$ruim" 2>&1)"
      code=$?
      [[ "$code" == 1 ]] || _assert_fail "$verbo $tipo '${ruim:0:15}' saiu com $code (esperado 1)" "$ASSERT_OUT"
      assert_not_contains "$ASSERT_OUT" "Traceback" "$verbo $tipo id hostil sem rastreio"
      assert_not_contains "$ASSERT_OUT" "$SECRET" "$verbo $tipo id hostil sem segredo"
      [[ "$ASSERT_OUT" == *"Id fora do formato"* || "$ASSERT_OUT" == *"não encontrado"* ]] || _assert_fail "$verbo $tipo '${ruim:0:15}': mensagem em pt-BR" "$ASSERT_OUT"
    done
  done
done
assert_eq "$before" "$(registered_count)" "ids hostis não registram stub"

# nenhum stub registrado leva segredo, cabeçalho, dado pessoal ou de cartão real; só bandeira e 4 últimos fictícios
registered="$(<"$tmp/registered.json")"
for proibido in "$SECRET" "Bearer" "Authorization" "$CARDNUM" "$HOLDER" "$NSU" "first_digits" "card_number" "cardholder" '"number"'; do
  assert_not_contains "$registered" "$proibido" "os stubs registrados não trazem '$proibido'"
done
assert_eq "[]" "$(jq -c '[.. | objects | select(has("card")) | .card | keys] | unique | map(select(. != ["last_digits"]))' <<<"$registered")" "o cartão dos stubs tem só last_digits"
assert_eq '["4242"]' "$(jq -c '[.. | objects | select(has("last_digits")) | .last_digits] | unique' <<<"$registered")" "últimos 4 dígitos fictícios"
assert_eq "[]" "$(jq -c '[.. | objects | select(has("payment_method")) | .payment_method.id] | unique | map(select(. != "visa"))' <<<"$registered")" "só a bandeira fictícia"
assert_eq "[]" "$(jq -c '[.[] | .request | (.urlPath // .urlPattern // .url // "") | select(test("^/v1/orders(/[A-Za-z0-9_-]{1,83}(/(capture|cancel|refund))?)?$") | not)]' <<<"$registered")" "nenhum stub com caminho fora do formato"
assert_eq "0" "$(jq '[.[] | .request | select(has("urlPattern") or has("urlPathPattern") or has("urlPathTemplate"))] | length' <<<"$registered")" "nenhum stub casa por padrão de URL"

finish
