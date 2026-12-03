#!/usr/bin/env bash
# Estorno da venda Smart POS do provedor falso (M8 E09, Task 2), teste estático: o fio do pin (`POST
# /v1/orders/{id}/refund`, `transactions.refunds[]`, estados do reembolso), a ação sem dado de cartão real e o LEIA-ME
# §6 com o comando do estorno. A conferência da ação contra uma API simulada está em test_fake_psp_estorno.sh.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

script="$(<"$ROOT/tools/server-env/fake-psp/fake-psp.py")"
assert_contains "$script" '/refund' "a ação conhece o estorno /v1/orders/{id}/refund"
assert_contains "$script" '"refunds"' "o reembolso vai em transactions.refunds"
for estado in '"processed"' '"in_process"' '"rejected"' '"refunded"'; do
  assert_contains "$script" "$estado" "a ação usa o estado $estado do fio do pin"
done
code="$(grep -v '^ *#' <<<"$script" | grep -v 'Authorization')"
for proibido in first_digits card_number cardholder "\"nsu\"" "Bearer"; do
  assert_not_contains "$code" "$proibido" "fake-psp.py sem $proibido"
done

leia="$(<"$ROOT/tools/server-env/LEIA-ME.md")"
for acao in "aprovar estorno" "recusar estorno"; do
  assert_contains "$leia" "--profile zeny-front-acoes run --rm fake-psp-acao $acao" "LEIA-ME traz o comando '$acao'"
done
assert_contains "$leia" "Estornos pendentes" "LEIA-ME descreve a lista dos estornos pendentes"

# O fio do pin: a rota, o corpo vazio e os estados do reembolso.
real_srv="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && server_repo' _ "$ROOT" 2>/dev/null)"
real_commit="$(env -u ZENY_SERVER_REPO bash -c 'source "$1/tools/lib/common.sh" && pin_get commit' _ "$ROOT" 2>/dev/null)"
base="src/main/kotlin/com/zeny/hotel/payments/infrastructure/fake"
if [[ -z "$real_srv" || -z "$real_commit" ]] || ! git -C "$real_srv" cat-file -e "$real_commit:$base/FakePspTerminalWire.kt" 2>/dev/null; then
  skip_case "servidor real indisponível: fio do estorno contra o pin"
else
  wire="$(git -C "$real_srv" show "$real_commit:$base/FakePspTerminalWire.kt")"
  prov="$(git -C "$real_srv" show "$real_commit:$base/FakePspPaymentProvider.kt")"
  assert_contains "$prov" '"refund"' "pin: estorno em /v1/orders/{id}/refund"
  assert_contains "$wire" '"processed" -> ProviderRefundState.REFUNDED' "pin: reembolso processed é feito"
  assert_contains "$wire" '"in_process", "pending" -> ProviderRefundState.PROCESSING' "pin: reembolso in_process é pendente"
  assert_contains "$wire" '"failed", "rejected" -> ProviderRefundState.NOT_DONE' "pin: reembolso rejected é não feito"
  assert_contains "$wire" '"refunds"' "pin: transactions.refunds[]"
fi

finish
