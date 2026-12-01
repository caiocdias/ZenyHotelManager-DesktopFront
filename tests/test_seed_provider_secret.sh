#!/usr/bin/env bash
# M8 E01, Task 2: nenhum arquivo versionado carrega `clientSecret` com valor literal fora de teste.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

cd "$ROOT" || exit 1
# Atribuição ou argumento nomeado de `clientSecret` com texto entre aspas, só em código de produção.
hits="$(git grep -nE 'clientSecret[[:space:]]*(=|:)[[:space:]]*"[^"$]+"' -- 'demo-seed/src/main' 'core/src/main' 'app/src/main' 'tools' || true)"
assert_eq "" "$hits" "sem clientSecret literal em código de produção"

seeder="$ROOT/demo-seed/src/main/kotlin/com/zeny/desktop/seed/payments/PaymentProviderSeeder.kt"
assert_contains "$(cat "$seeder" 2>/dev/null)" "SecureRandom" "o segredo vem de SecureRandom"

finish
