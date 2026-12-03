#!/usr/bin/env bash
# Testes do provedor falso do zeny-front (M8 E01, Task 1): o override (serviços fake-psp e fake-psp-acao, ambiente da
# api, marcador @FAKE_PSP_DIR@), os stubs (mappings.json) e a ação do operador (fake-psp.py) contra uma API de
# administração simulada. O caso dos caminhos lê o FakePspPaymentProvider.kt do pin por `git show` e se pula sem o
# servidor real.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"
source "$ROOT/tests/lib/pin_env.sh"
source "$ROOT/tools/lib/common.sh"

tmp="$(mktemp -d)"
server_pid=""
cleanup() {
  [[ -z "$server_pid" ]] || kill "$server_pid" 2>/dev/null
  rm -rf "$tmp"
}
trap cleanup EXIT

dir="$ROOT/tools/server-env/fake-psp"
override_src="$ROOT/tools/server-env/compose.override.yaml"
mappings="$dir/mappings.json"
action="$dir/fake-psp.py"

# Servidor real (só leitura), se existir: resolvido antes de apontar ZENY_SERVER_REPO para o falso.
real_srv="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && server_repo' _ "$ROOT" 2>/dev/null)"
real_commit="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && pin_get commit' _ "$ROOT" 2>/dev/null)"

make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT

# --- o override renderizado ---
front="$tmp/front"
make_fake_front "$front"
write_fake_pin "$front" "$srv" "$FAKE_C1"
_fgit "$front" add -A >/dev/null
_fgit "$front" commit -q --allow-empty -m "pin"

fe() {
  (cd / && bash -c 'source "$1/tools/server-env/lib.sh" && shift && "$@"' _ "$front" "$@")
}

# block TEXTO SERVIÇO : o bloco do serviço (de "  SERVIÇO:" até o próximo serviço) no override.
block() {
  awk -v s="  $2:" '
    $0 == s { on = 1; print; next }
    on && /^  [a-z]/ { exit }
    on { print }
  ' <<<"$1"
}

fe render_override "$tmp/o.yaml" 0.0.0.0 /abs/fake-psp
o="$(cat "$tmp/o.yaml")"
[[ "$o" =~ @[A-Z_]+@ ]] && _assert_fail "override renderizado sem marcador"
assert_contains "$o" "/abs/fake-psp:" "@FAKE_PSP_DIR@ trocado pelo caminho dado"
fe render_override "$tmp/o2.yaml" 127.0.0.1
assert_contains "$(cat "$tmp/o2.yaml")" "$front/tools/server-env/fake-psp:" "sem o caminho, @FAKE_PSP_DIR@ é a pasta fake-psp/ de tools/server-env"
assert_contains "$(<"$override_src")" "@FAKE_PSP_DIR@" "o override de origem traz o marcador"

psp="$(block "$o" fake-psp)"
act="$(block "$o" fake-psp-acao)"
assert_contains "$psp" "image: wiremock/wiremock:" "fake-psp é o WireMock"
[[ "$psp" =~ image:\ wiremock/wiremock:3\.[0-9.]+@sha256:[0-9a-f]{64} ]] || _assert_fail "fake-psp com imagem 3.x fixada por digest"
[[ "$act" =~ image:\ python:3\.[0-9]+-slim@sha256:[0-9a-f]{64} ]] || _assert_fail "fake-psp-acao com imagem python:3.x-slim fixada por digest"
assert_contains "$psp" "--global-response-templating" "fake-psp com response templating global"
assert_contains "$psp" "--max-request-journal-entries" "fake-psp com o diário limitado"
assert_contains "$psp" ":/home/wiremock/mappings/mappings.json:ro" "fake-psp monta o mappings.json só leitura"
assert_not_contains "$psp" "ports:" "fake-psp sem porta publicada"
assert_not_contains "$act" "ports:" "fake-psp-acao sem porta publicada"
assert_contains "$act" "zeny-front-acoes" "fake-psp-acao atrás do profile zeny-front-acoes"
assert_contains "$act" "python" "fake-psp-acao roda o Python"
assert_contains "$act" "/acao/fake-psp.py" "fake-psp-acao roda o fake-psp.py da pasta montada"
assert_contains "$act" ":/acao:ro" "fake-psp-acao monta fake-psp/ só leitura em /acao"
assert_contains "$(grep -c 'ports:' <<<"$o")" "1" "só o proxy declara ports no override"

api="$(block "$o" api)"
for kv in \
  "ZENY_PAYMENTS_ALLOWFAKEPROVIDER: \"true\"" \
  "ZENY_PAYMENTS_PIXPROVIDER: FAKE_PSP" \
  "ZENY_PAYMENTS_CARDPROVIDER: FAKE_PSP" \
  "ZENY_PAYMENTS_TEF_ENABLED: \"true\"" \
  "ZENY_PAYMENTS_PROVIDERS_FAKEPSP_HOMOLOGATIONURL: http://fake-psp:8080"; do
  assert_contains "$api" "$kv" "api com $kv"
done
assert_contains "$api" "SPRING_APPLICATION_JSON" "api com os terminais por SPRING_APPLICATION_JSON"
assert_contains "$api" "RECEPCAO_01" "terminal RECEPCAO_01 em maiúsculas"
assert_contains "$api" "demo-terminal-01" "terminal RECEPCAO_01 aponta para demo-terminal-01"
assert_contains "$api" "RECEPCAO_02" "terminal RECEPCAO_02 em maiúsculas"
assert_contains "$api" "demo-terminal-02" "terminal RECEPCAO_02 aponta para demo-terminal-02"
assert_contains "$api" "fake-psp:" "api depende do fake-psp"
for job in PIX_CHECKS SMARTPOS_CHECKS REFUNDS_CHECKS REQUESTS; do
  assert_contains "$api" "ZENY_PAYMENTS_${job}_INTERVAL: PT10S" "api acelera o intervalo do job $job"
  assert_contains "$api" "ZENY_PAYMENTS_${job}_INITIALDELAY: PT10S" "api acelera o atraso inicial do job $job"
done

# --- o atalho do notebook: repassa os argumentos ao serviço fake-psp-acao do projeto zeny-front ---
write_test_env "$front/.server/zeny-front.env"
stubpath="$(install_docker_stub "$tmp/stub")"
(cd / && PATH="$stubpath" bash "$front/tools/server-env/fake-psp.sh" aprovar pix TXID123 >/dev/null 2>&1)
atalho="$(grep ' compose ' "$tmp/stub/docker.log")"
assert_contains "$atalho" "-p zeny-front " "atalho no projeto zeny-front"
assert_contains "$atalho" "--profile zeny-front-acoes run --rm fake-psp-acao aprovar pix TXID123" "atalho repassa os argumentos ao run --rm"
assert_contains "$atalho" "$front/.server/$FAKE_C1.override.yaml" "atalho usa o override do front"
assert_eq "1" "$(grep -c ' compose ' "$tmp/stub/docker.log")" "atalho chama o compose uma vez"

# --- os stubs: JSON válido, um arquivo, nenhuma credencial ---
assert_file "$mappings" "fake-psp/mappings.json existe"
assert_eq "true" "$(jq -r '.mappings | type == "array" and length > 0' "$mappings" 2>/dev/null)" "mappings.json é {\"mappings\":[…]}"
assert_not_contains "$(<"$mappings")" "Bearer" "mappings.json sem credencial"

# --- os caminhos batem com os segmentos do FakePspPaymentProvider.kt do pin ---
paths="$(jq -r '.mappings[].request | (.urlPath // .urlPathPattern // .url // "")' "$mappings")"
if [[ -z "$real_srv" || -z "$real_commit" ]] || ! git -C "$real_srv" cat-file -e "$real_commit:src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake/FakePspPaymentProvider.kt" 2>/dev/null; then
  skip_case "servidor real indisponível: caminhos dos stubs contra o FakePspPaymentProvider.kt do pin"
else
  kt="$(git -C "$real_srv" show "$real_commit:src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake/FakePspPaymentProvider.kt")"
  segs="$(grep -oE 'segments = listOf\([^)]*\)' <<<"$kt")"
  assert_contains "$segs" 'listOf("cob", charge.txid)' "pin: criar cobrança em /cob/{txid}"
  assert_contains "$segs" 'listOf("pix", refund.endToEndId, "devolucao", refund.refundId)' "pin: devolução em /pix/{e2e}/devolucao/{id}"
  assert_contains "$segs" 'listOf("v1", "orders")' "pin: order em /v1/orders"
  assert_contains "$segs" 'listOf("v1", "orders", orderId)' "pin: consulta da order em /v1/orders/{id}"
  assert_contains "$paths" "/cob/" "stubs: /cob/{txid}"
  assert_contains "$paths" "/pix/" "stubs: /pix/{e2e}/…"
  assert_contains "$paths" "/devolucao/" "stubs: …/devolucao/{id}"
  assert_contains "$paths" "/v1/orders" "stubs: /v1/orders"
fi

# --- a ação do operador contra uma API de administração simulada ---
SECRET="SEGREDO-do-bearer-7731"
PIX_OLD="TXIDPIX00000000000000000001"
PIX_NEW="TXIDPIX00000000000000000002"
PIX_DONE="TXIDPIX00000000000000000003"
E2E="E00000000202601011200ABCDEFGHIJK"
REFUND_ID="devref0001"
REF="abcdefghijklmnopqrstuvwxyzabcdef"
ORDER_ID="ORD${REF^^}"

entry() { # METHOD URL BODY DATE_MS
  jq -n --arg m "$1" --arg u "$2" --arg b "$3" --argjson t "$4" --arg s "Bearer $SECRET" \
    '{method: $m, url: $u, body: $b, loggedDate: $t, loggedDateString: "2026-12-01T10:00:00Z",
      headers: {Authorization: $s, "Content-Type": "application/json"}}'
}
jq -s '.' <(
  entry PUT "/cob/$PIX_OLD" '{"calendario":{"expiracao":3600},"valor":{"original":"150.00"}}' 1796000000000
  entry PUT "/cob/$PIX_NEW" '{"calendario":{"expiracao":3600},"valor":{"original":"75.50"}}' 1796000100000
  entry PUT "/cob/$PIX_DONE" '{"calendario":{"expiracao":3600},"valor":{"original":"10.00"}}' 1796000200000
  entry PUT "/pix/$E2E/devolucao/$REFUND_ID" '{"valor":"20.00"}' 1796000300000
  entry POST "/v1/orders" "{\"type\":\"point\",\"external_reference\":\"$REF\",\"transactions\":{\"payments\":[{\"amount\":\"50.00\"}]},\"config\":{\"point\":{\"terminal_id\":\"demo-terminal-01\"}}}" 1796000400000
) >"$tmp/journal.json"

decided_pix="$(jq -n --arg id "$PIX_DONE" '{priority: 1, metadata: {"zeny-fake-psp": {tipo: "pix", id: $id, decisao: "aprovar"}},
  request: {method: "GET", urlPath: "/cob/\($id)"}, response: {status: 200, jsonBody: {}}}')"

reset_registered() { jq -n --argjson d "$decided_pix" '[$d]' >"$tmp/registered.json"; }
reset_registered

python3 -I "$ROOT/tests/lib/fake_admin_server.py" "$tmp/journal.json" "$tmp/registered.json" "$tmp/port" &
server_pid=$!
for _ in $(seq 1 50); do [[ -s "$tmp/port" ]] && break; sleep 0.1; done
port="$(<"$tmp/port")"
export ZENY_FAKE_PSP_ADMIN="http://127.0.0.1:$port"

act() { timeout 30 python3 -I "$action" "$@" 2>&1; }
registered_count() { jq 'length' "$tmp/registered.json"; }
last_stub() { jq -c '.[-1]' "$tmp/registered.json"; }
J() { jq -r "$1" <<<"$(last_stub)"; }

# listar: os pendentes por tipo, sem o já decidido e sem cabeçalhos
assert_exit 0 "listar sai com 0" -- act listar
out="$ASSERT_OUT"
for needle in "$PIX_OLD" "$PIX_NEW" "150.00" "75.50" "$REFUND_ID" "20.00" "$ORDER_ID" "50.00"; do
  assert_contains "$out" "$needle" "listar mostra $needle"
done
assert_not_contains "$out" "$PIX_DONE" "listar não mostra a cobrança já decidida"
for secret in "$SECRET" "Authorization" "Bearer"; do
  assert_not_contains "$out" "$secret" "listar não vaza $secret"
done

# aprovar pix sem id: a pendente mais recente (a decidida não conta)
assert_exit 0 "aprovar pix sem id" -- act aprovar pix
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$ASSERT_OUT" "$secret" "aprovar pix não vaza $secret"; done
assert_eq "2" "$(registered_count)" "aprovar pix registra um stub"
assert_eq "1" "$(J .priority)" "stub do Pix com prioridade maior que a dos padrões"
assert_eq "GET" "$(J .request.method)" "stub do Pix responde à consulta"
assert_eq "/cob/$PIX_NEW" "$(J .request.urlPath)" "stub do Pix para a cobrança mais recente"
assert_eq "CONCLUIDA" "$(J .response.jsonBody.status)" "Pix aprovado: CONCLUIDA"
assert_eq "$PIX_NEW" "$(J .response.jsonBody.txid)" "Pix aprovado: txid"
assert_eq "75.50" "$(J .response.jsonBody.valor.original)" "Pix aprovado: valor da cobrança"
assert_eq "1" "$(J '.response.jsonBody.pix | length')" "Pix aprovado: um item em pix"
assert_eq "$PIX_NEW" "$(J '.response.jsonBody.pix[0].txid')" "item do Pix com o txid"
assert_eq "75.50" "$(J '.response.jsonBody.pix[0].valor')" "item do Pix com o valor"
[[ "$(J '.response.jsonBody.pix[0].endToEndId')" =~ ^E[0-9]{8}[0-9]{12}[A-Za-z0-9]{11}$ ]] || _assert_fail "endToEndId no formato do BCB (32 caracteres)"
[[ "$(J '.response.jsonBody.pix[0].horario')" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9:.]+Z$ ]] || _assert_fail "horario em Instant ISO-8601"
assert_eq "pix" "$(J '.metadata["zeny-fake-psp"].tipo')" "stub marcado com o tipo"
assert_eq "$PIX_NEW" "$(J '.metadata["zeny-fake-psp"].id')" "stub marcado com o id"
assert_eq "aprovar" "$(J '.metadata["zeny-fake-psp"].decisao')" "stub marcado com a decisão"

# depois de decidida, a cobrança some da lista e não decide de novo
assert_exit 1 "aprovar de novo a cobrança já decidida" -- act aprovar pix "$PIX_NEW"
assert_contains "$ASSERT_OUT" "decidid" "mensagem em pt-BR para o id já decidido"
assert_eq "2" "$(registered_count)" "id já decidido não registra stub"

# recusar pix com id explícito
assert_exit 0 "recusar pix com id" -- act recusar pix "$PIX_OLD"
assert_eq "/cob/$PIX_OLD" "$(J .request.urlPath)" "recusa do Pix no id pedido"
assert_eq "REMOVIDA_PELO_PSP" "$(J .response.jsonBody.status)" "Pix recusado: REMOVIDA_PELO_PSP"
assert_eq "0" "$(J '(.response.jsonBody.pix // []) | length')" "Pix recusado sem itens em pix"
assert_eq "150.00" "$(J .response.jsonBody.valor.original)" "Pix recusado: valor da cobrança"

# devolução
assert_exit 0 "aprovar devolucao sem id" -- act aprovar devolucao
assert_eq "/pix/$E2E/devolucao/$REFUND_ID" "$(J .request.urlPath)" "stub da devolução no caminho do pin"
assert_eq "DEVOLVIDO" "$(J .response.jsonBody.status)" "devolução aprovada: DEVOLVIDO"
assert_eq "$REFUND_ID" "$(J .response.jsonBody.id)" "devolução: id"
assert_eq "20.00" "$(J .response.jsonBody.valor)" "devolução: valor"
[[ "$(J .response.jsonBody.rtrId)" =~ ^D[0-9]{8}[0-9]{12}[A-Za-z0-9]{11}$ ]] || _assert_fail "rtrId no formato do BCB"
before="$(registered_count)"
assert_exit 1 "devolução já decidida" -- act recusar devolucao "$REFUND_ID"
assert_eq "$before" "$(registered_count)" "devolução já decidida não registra stub"
reset_registered
assert_exit 0 "recusar devolucao" -- act recusar devolucao "$REFUND_ID"
assert_eq "NAO_REALIZADO" "$(J .response.jsonBody.status)" "devolução recusada: NAO_REALIZADO"

# terminal: a order por id e a busca por referência
reset_registered
assert_exit 0 "aprovar terminal sem id" -- act aprovar terminal
assert_eq "4" "$(registered_count)" "order aprovada registra o stub por id, o da busca por referência e o estorno"
by_id="$(jq -c '[.[] | select(.request.urlPath == "/v1/orders/'"$ORDER_ID"'")][0]' "$tmp/registered.json")"
by_ref="$(jq -c '[.[] | select(.request.urlPath == "/v1/orders")][0]' "$tmp/registered.json")"
assert_eq "processed" "$(jq -r .response.jsonBody.status <<<"$by_id")" "order aprovada: processed"
assert_eq "$ORDER_ID" "$(jq -r .response.jsonBody.id <<<"$by_id")" "order: id"
assert_eq "$REF" "$(jq -r .response.jsonBody.external_reference <<<"$by_id")" "order: external_reference"
assert_eq "50.00" "$(jq -r .response.jsonBody.total_amount <<<"$by_id")" "order: total_amount"
assert_eq "demo-terminal-01" "$(jq -r .response.jsonBody.config.point.terminal_id <<<"$by_id")" "order: terminal"
assert_eq "1" "$(jq -r '[.response.jsonBody.transactions.payments[] | select(.status == "processed")] | length' <<<"$by_id")" "order aprovada: um pagamento processed"
assert_eq "50.00" "$(jq -r '.response.jsonBody.transactions.payments[0].amount' <<<"$by_id")" "pagamento com o valor da order"
[[ "$(jq -r '.response.jsonBody.transactions.payments[0].id' <<<"$by_id")" =~ ^[A-Z0-9]{1,40}$ ]] || _assert_fail "id do pagamento em maiúsculas e dígitos"
assert_not_contains "$by_id" "first_digits" "order sem número de cartão"
assert_eq "$REF" "$(jq -r '.request.queryParameters.external_reference.equalTo' <<<"$by_ref")" "busca por referência casa a nossa referência"
assert_eq "$ORDER_ID" "$(jq -r '.response.jsonBody.data[0].id' <<<"$by_ref")" "busca por referência devolve a order"
reset_registered
assert_exit 0 "recusar terminal com id" -- act recusar terminal "$ORDER_ID"
assert_eq "failed" "$(jq -r '[.[] | select(.request.urlPath == "/v1/orders/'"$ORDER_ID"'")][0].response.jsonBody.status' "$tmp/registered.json")" "order recusada: failed"
assert_eq "0" "$(jq -r '[.[-1].response.jsonBody.data[0].transactions.payments[]? | select(.status == "processed")] | length' "$tmp/registered.json")" "order recusada sem pagamento processed"

# ids que não valem: código 1, mensagem pt-BR, nenhum stub
reset_registered
before="$(registered_count)"
assert_exit 1 "id inexistente" -- act aprovar pix "TXIDINEXISTENTE000000000000000"
assert_contains "$ASSERT_OUT" "não encontrad" "mensagem em pt-BR para o id inexistente"
assert_exit 1 "id decidido" -- act recusar pix "$PIX_DONE"
assert_contains "$ASSERT_OUT" "decidid" "mensagem para o id decidido"
assert_exit 1 "id de outro tipo (txid pedido como devolução)" -- act aprovar devolucao "$PIX_NEW"
assert_contains "$ASSERT_OUT" "outro tipo" "mensagem para o id de outro tipo"
assert_exit 1 "id de outro tipo (devolução pedida como Pix)" -- act aprovar pix "$REFUND_ID"
assert_exit 1 "id de outro tipo (order pedida como devolução)" -- act recusar devolucao "$ORDER_ID"
for secret in "$SECRET" "Authorization" "Bearer"; do assert_not_contains "$ASSERT_OUT" "$secret" "erro não vaza $secret"; done
assert_eq "$before" "$(registered_count)" "ids inválidos não registram stub"

# uso incorreto e tipo inválido: código ≠ 0, nenhum stub
assert_exit 2 "tipo inválido" -- act aprovar cartao
assert_exit 2 "sem comando" -- act
assert_eq "$before" "$(registered_count)" "uso incorreto não registra stub"

# sem pendente do tipo: código 1
jq -n '[]' >"$tmp/journal.json"
assert_exit 0 "listar sem pendentes" -- act listar
assert_exit 1 "aprovar sem pendente do tipo" -- act aprovar terminal
assert_contains "$ASSERT_OUT" "pendente" "mensagem para nenhum pendente"

# API de administração fora do ar: código ≠ 0, sem rastreio de exceção
assert_exit 1 "administração indisponível" -- env ZENY_FAKE_PSP_ADMIN=http://127.0.0.1:9 timeout 30 python3 -I "$action" listar
assert_not_contains "$ASSERT_OUT" "Traceback" "administração indisponível sem rastreio de exceção"

finish
