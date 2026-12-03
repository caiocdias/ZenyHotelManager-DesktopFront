#!/usr/bin/env bash
# Ataque da E09 por campo do diário (Riscos: parsing de entrada externa não confiável, cálculo de valor monetário),
# contra a API de administração simulada: valor e terminal hostis da pré-autorização, valor de captura hostil,
# estorno de order desconhecida e de segundo pedido (EST…-2), liberação (LIB…). Em cada caso: nenhum stub com valor
# ou terminal hostil, saída ≠ 0 nas recusas, mensagem em pt-BR, sem Traceback, sem Authorization nem Bearer.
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
SECRET="SEGREDO-campos-5512"
TERMINAL="demo-terminal-01"
LONGTERM="$(printf 'T%.0s' $(seq 1 65))"

entry() { # METHOD URL BODY [DATE_MS]
  jq -n --arg m "$1" --arg u "$2" --arg b "$3" --argjson t "${4:-1796000100000}" --arg s "Bearer $SECRET" \
    '{method: $m, url: $u, body: $b, loggedDate: $t, loggedDateString: "2026-12-01T10:00:00Z",
      headers: {Authorization: $s, "Content-Type": "application/json"}}'
}
# order_json REF AMOUNT_JSON TERMINAL_JSON [manual]: o valor e o terminal já em JSON (para poder ser número, etc.)
order_json() {
  local mode=""
  [[ "${4:-}" == manual ]] && mode=',"capture_mode":"manual"'
  printf '{"type":"point","external_reference":"%s","transactions":{"payments":[{"amount":%s}]},"config":{"point":{"terminal_id":%s}}%s}' \
    "$1" "$2" "$3" "$mode"
}
good() { order_json "$1" "\"${2:-500.00}\"" "\"$TERMINAL\"" "${3:-}"; }
capture_body() { printf '{"transactions":{"payments":[{"amount":%s}]}}' "$1"; }
pad() { local s="$1"; while ((${#s} < 40)); do s+=A; done; printf '%s' "$s"; }
q() { jq -n --arg v "$1" '$v'; } # texto -> literal JSON

# pré-autorizações com campo hostil (referências distintas, formato válido)
amount_bad=('500' '"{{x}}"' '"1e3"' '"5{{a}}"' 'null' '["5"]' '"-5"' '""')
terminal_bad=('"{{x}}"' "$(q 'a"b')" "$(q "$LONGTERM")" '"a b"' '5' 'null' '""')
{
  i=0
  for a in "${amount_bad[@]}"; do
    i=$((i + 1))
    entry POST "/v1/orders" "$(order_json "$(pad "HOSTAMT$i")" "$a" "\"$TERMINAL\"" manual)"
    entry POST "/v1/orders" "$(order_json "$(pad "SALAMT$i")" "$a" "\"$TERMINAL\"")"
  done
  i=0
  for t in "${terminal_bad[@]}"; do
    i=$((i + 1))
    entry POST "/v1/orders" "$(order_json "$(pad "HOSTTER$i")" '"10.00"' "$t" manual)"
    entry POST "/v1/orders" "$(order_json "$(pad "SALTER$i")" '"10.00"' "$t")"
  done
  # terminal no limite (64) vale
  entry POST "/v1/orders" "$(order_json "$(pad EDGETERM1)" '"10.00"' "$(q "${LONGTERM:0:64}")" manual)"

  # capturas: uma pré-autorização de 500.00 por caso
  for caso in exp:5e2 neg:-1 zero:0.00 igual:500.00 acima:500.01 acimaq:900; do
    nome="${caso%%:*}"
    valor="${caso#*:}"
    entry POST "/v1/orders" "$(good "$(pad "CAP${nome^^}")" 500.00 manual)"
    entry POST "/v1/orders/ORD$(pad "CAP${nome^^}")/capture" "$(capture_body "\"$valor\"")"
  done
  # captura com valor número JSON e com marcador
  entry POST "/v1/orders" "$(good "$(pad CAPNUM)" 500.00 manual)"
  entry POST "/v1/orders/ORD$(pad CAPNUM)/capture" "$(capture_body 300)"
  entry POST "/v1/orders" "$(good "$(pad CAPMRK)" 500.00 manual)"
  entry POST "/v1/orders/ORD$(pad CAPMRK)/capture" "$(capture_body '"{{request.body}}"')"

  # estorno: order desconhecida; venda com dois pedidos
  entry POST "/v1/orders/ORD$(pad DESCONHECIDA)/refund" "" 1796000300000
  entry POST "/v1/orders" "$(good "$(pad REFSALE)" 70.00)"
  entry POST "/v1/orders/ORD$(pad REFSALE)/refund" "" 1796000400000
  entry POST "/v1/orders/ORD$(pad REFSALE)/refund" "" 1796000500000

  # liberação: pré-autorização aprovada com pedido de cancelamento; outra sem aprovação
  entry POST "/v1/orders" "$(good "$(pad LIBOK)" 250.00 manual)"
  entry POST "/v1/orders/ORD$(pad LIBOK)/cancel" ""
  entry POST "/v1/orders" "$(good "$(pad LIBNAO)" 250.00 manual)"
  entry POST "/v1/orders/ORD$(pad LIBNAO)/cancel" ""
  entry POST "/v1/orders" "$(good "$(pad LIBSAL)" 60.00)"
  entry POST "/v1/orders/ORD$(pad LIBSAL)/cancel" ""
} | jq -s '.' >"$tmp/journal.json"

echo '[]' >"$tmp/registered.json"
python3 -I "$ROOT/tests/lib/fake_admin_server.py" "$tmp/journal.json" "$tmp/registered.json" "$tmp/port" &
server_pid=$!
for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$(<"$tmp/port")"

act() { timeout 30 python3 -I "$action" "$@" 2>&1; }
registered_count() { jq 'length' "$tmp/registered.json"; }
stub() { jq -c --arg m "$1" --arg p "$2" '[.[] | select(.request.method == $m and .request.urlPath == $p)] | last' "$tmp/registered.json"; }
clean() { # SAÍDA ROTULO
  for proibido in "$SECRET" "Bearer" "Authorization" "Traceback"; do
    assert_not_contains "$1" "$proibido" "$2 não imprime $proibido"
  done
}

# listar: nada de campo hostil
assert_exit 0 "listar sai com 0" -- act listar
out="$ASSERT_OUT"
clean "$out" "listar"
assert_not_contains "$out" "HOSTAMT" "listar não mostra pré-autorização de valor hostil"
assert_not_contains "$out" "SALAMT" "listar não mostra venda de valor hostil"
assert_not_contains "$out" "HOSTTER" "listar não mostra pré-autorização de terminal hostil"
assert_not_contains "$out" "SALTER" "listar não mostra venda de terminal hostil"
assert_not_contains "$out" "{{" "listar não mostra marcador de template"
assert_contains "$out" "EDGETERM1" "terminal de 64 caracteres vale"

# valor e terminal hostis: não decidíveis, sem stub, mensagem em pt-BR
before="$(registered_count)"
for prefixo in HOSTAMT SALAMT HOSTTER SALTER; do
  tipo=preautorizacao
  [[ "$prefixo" == SAL* ]] && tipo=terminal
  for n in 1 2 3 4 5 6 7 8; do
    for verbo in aprovar recusar; do
      assert_exit 1 "$verbo $tipo $prefixo$n" -- act "$verbo" "$tipo" "ORD$(pad "$prefixo$n")"
      clean "$ASSERT_OUT" "$verbo $tipo $prefixo$n"
      assert_contains "$ASSERT_OUT" "não encontrad" "$verbo $tipo $prefixo$n: mensagem em pt-BR"
    done
  done
done
assert_eq "$before" "$(registered_count)" "campo hostil da order não registra stub"

# captura: expoente, negativa, número JSON e marcador nunca viram captura; zero, igual e acima, a conta
assert_exit 0 "aprovar a pré-autorização edgeterm" -- act aprovar preautorizacao "ORD$(pad EDGETERM1)"
for nome in exp neg zero igual acima acimaq num mrk; do
  assert_exit 0 "aprovar a pré-autorização cap$nome" -- act aprovar preautorizacao "ORD$(pad "CAP${nome^^}")"
done
assert_exit 0 "listar as capturas" -- act listar
out="$ASSERT_OUT"
for nome in EXP NEG NUM MRK; do
  assert_not_contains "$out" "CAPCAP${nome}A" "a captura de valor hostil (cap$nome) não é listada"
done
before="$(registered_count)"
for nome in EXP NEG NUM MRK; do
  cid="CAP$(pad "CAP$nome")"
  assert_exit 1 "aprovar captura hostil $nome" -- act aprovar captura "$cid"
  clean "$ASSERT_OUT" "captura hostil $nome"
done
assert_eq "$before" "$(registered_count)" "captura de valor hostil não registra stub"
assert_not_contains "$(<"$tmp/registered.json")" "{{request.body}}" "o valor com marcador não vai para stub algum"

cid() { printf "CAP%s" "$(pad "CAP$1")"; }
assert_exit 0 "captura de zero" -- act aprovar captura "$(cid ZERO)"
assert_contains "$ASSERT_OUT" "liberado 500.00" "captura zero: libera os 500.00"
assert_exit 0 "captura igual ao pré-autorizado" -- act aprovar captura "$(cid IGUAL)"
assert_contains "$ASSERT_OUT" "liberado 0.00" "captura total: liberado 0.00"
before="$(registered_count)"
for nome in ACIMA ACIMAQ; do
  assert_exit 1 "captura acima do pré-autorizado ($nome)" -- act aprovar captura "$(cid "$nome")"
  assert_contains "$ASSERT_OUT" "pré-autorizado" "$nome: mensagem pt-BR"
  clean "$ASSERT_OUT" "captura acima $nome"
done
assert_eq "$before" "$(registered_count)" "captura acima do pré-autorizado não registra stub"

# estorno: order desconhecida e segundo pedido depois de recusa
assert_exit 1 "estorno de order desconhecida" -- act aprovar estorno "EST$(pad DESCONHECIDA)"
assert_contains "$ASSERT_OUT" "não encontrad" "estorno desconhecido: pt-BR"
clean "$ASSERT_OUT" "estorno desconhecido"
S="$(pad REFSALE)"
assert_exit 1 "estorno da venda ainda não aprovada" -- act aprovar estorno "EST$S"
assert_exit 0 "aprovar a venda" -- act aprovar terminal "ORD$S"
assert_exit 0 "listar os dois estornos" -- act listar
assert_contains "$ASSERT_OUT" "Estornos pendentes: 2" "dois pedidos de estorno, dois pendentes"
assert_exit 0 "recusar o primeiro estorno" -- act recusar estorno "EST$S"
assert_exit 1 "decidir de novo o primeiro estorno" -- act aprovar estorno "EST$S"
assert_contains "$ASSERT_OUT" "decidid" "estorno repetido: pt-BR"
assert_exit 0 "o segundo pedido abre EST...-2 decidível" -- act aprovar estorno "EST$S-2"
assert_exit 1 "decidir de novo o segundo estorno" -- act recusar estorno "EST$S-2"
assert_exit 1 "terceiro estorno inexistente" -- act aprovar estorno "EST$S-3"
assert_exit 1 "estorno -1 não existe" -- act aprovar estorno "EST$S-1"
assert_exit 1 "estorno -0 não existe" -- act aprovar estorno "EST$S-0"
assert_exit 0 "listar sem estornos pendentes" -- act listar
assert_contains "$ASSERT_OUT" "Estornos pendentes: 0" "os dois estornos decididos saem da lista"

# liberação
L="LIB$(pad LIBOK)"
assert_exit 0 "listar" -- act listar
assert_contains "$ASSERT_OUT" "Liberações pendentes: 0" "liberação só de pré-autorização aprovada"
assert_exit 1 "liberação de pré-autorização não aprovada" -- act aprovar liberacao "LIB$(pad LIBNAO)"
assert_exit 0 "aprovar a pré-autorização da liberação" -- act aprovar preautorizacao "ORD${L:3}"
assert_exit 0 "listar a liberação" -- act listar
assert_contains "$ASSERT_OUT" "$L" "a liberação aprovada a montante aparece"
clean "$ASSERT_OUT" "listar"
assert_exit 0 "aprovar liberação" -- act aprovar liberacao "$L"
clean "$ASSERT_OUT" "aprovar liberação"
assert_eq "canceled" "$(jq -r .response.jsonBody.status <<<"$(stub GET "/v1/orders/ORD${L:3}")")" "liberação aprovada: order canceled"
before="$(registered_count)"
assert_exit 1 "aprovar de novo a liberação" -- act aprovar liberacao "$L"
assert_exit 1 "recusar a liberação já aprovada" -- act recusar liberacao "$L"
assert_contains "$ASSERT_OUT" "decidid" "liberação repetida: pt-BR"
assert_exit 1 "liberação pedida como pré-autorização (outro tipo)" -- act aprovar preautorizacao "$L"
assert_exit 1 "liberação pedida como estorno (outro tipo)" -- act aprovar estorno "$L"
assert_exit 1 "ORD pedida como liberação" -- act aprovar liberacao "ORD${L:3}"
assert_exit 1 "pedido de cancelamento de venda comum" -- act aprovar liberacao "LIB$(pad LIBSAL)"
longarg="$(printf 'A%.0s' $(seq 1 300))"
for ruim in 'a b' 'x/y' '../etc' '..' '.' "a'b" 'a"b' 'LIB.*' '(a|b)' '$(id)' "$longarg" $'a\nb'; do
  for verbo in aprovar recusar; do
    assert_exit 1 "$verbo liberacao hostil '${ruim:0:12}'" -- act "$verbo" liberacao "$ruim"
    clean "$ASSERT_OUT" "$verbo liberacao hostil"
  done
done
assert_eq "$before" "$(registered_count)" "recusas da liberação não registram stub"


# nenhum stub traz valor ou terminal hostil, marcador, segredo ou cabeçalho
registered="$(<"$tmp/registered.json")"
for proibido in "$SECRET" "Bearer" "Authorization" "{{x}}" "{{a}}" '"1e3"' '5e2' "$LONGTERM" 'a\"b'; do
  assert_not_contains "$registered" "$proibido" "os stubs registrados não trazem '${proibido:0:15}'"
done
assert_eq "[]" "$(jq -c '[.[] | .response.jsonBody? // empty | .total_amount? // empty | select(test("^[0-9]{1,12}(\\.[0-9]{1,2})?$") | not)]' <<<"$registered")" "todo valor de stub tem o formato monetário"
assert_eq "[]" "$(jq -c '[.. | objects | select(has("terminal_id")) | .terminal_id | select(test("^[A-Za-z0-9_-]{1,64}$") | not)]' <<<"$registered")" "todo terminal de stub tem o formato esperado"

finish
