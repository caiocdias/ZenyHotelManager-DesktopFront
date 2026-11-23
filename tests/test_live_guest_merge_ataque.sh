#!/usr/bin/env bash
# Ataque à Task 3 da M5 E02: a verificação ao vivo da mesclagem (LiveGuestMergeCheck) acha o par do seed pelas
# constantes que copiou do DuplicatePairCatalog. Esta trava falha se o catálogo do seed mudar o CPF, o passaporte ou
# o país do par sem a verificação acompanhar. Também confere o opt-in e que a saída só leva ids.
# Estático: não chama o Gradle nem o servidor.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

LIVE="$ROOT/app/src/test/kotlin/com/zeny/desktop/app/guests/LiveGuestMergeCheck.kt"
CATALOG="$ROOT/demo-seed/src/main/kotlin/com/zeny/desktop/seed/data/DuplicatePairCatalog.kt"
assert_file "$LIVE"
assert_file "$CATALOG"

# O valor de uma constante `private const val NOME = "valor"` da verificação ao vivo.
live_const() {
  sed -nE "s/^private const val $1 = \"([^\"]*)\"$/\1/p" "$LIVE"
}

# --- 1. As constantes do par do seed batem com o catálogo -------------------------------------------------------
cpf_live="$(live_const SEED_SURVIVOR_CPF_BASE)"
cpf_seed="$(sed -nE 's/.*cpf = FictitiousDocuments\.cpf\("([0-9]+)"\).*/\1/p' "$CATALOG")"
assert_eq "1" "$(grep -c . <<<"$cpf_seed")" "o catálogo do par tem um único CPF fictício"
assert_eq "$cpf_seed" "$cpf_live" "a base do CPF do sobrevivente é a do catálogo do seed"

passport_live="$(live_const SEED_PASSPORT)"
passport_seed="$(sed -nE 's/^ *passport = "([^"]*)",$/\1/p' "$CATALOG")"
assert_eq "1" "$(grep -c . <<<"$passport_seed")" "o catálogo do par tem um único passaporte"
assert_eq "$passport_seed" "$passport_live" "o passaporte do absorvido é o do catálogo do seed"

country_live="$(live_const PASSPORT_COUNTRY)"
country_seed="$(sed -nE 's/^ *country = "([A-Z]{2})",$/\1/p' "$CATALOG")"
assert_eq "1" "$(grep -c . <<<"$country_seed")" "o catálogo do par tem um único país emissor"
assert_eq "$country_seed" "$country_live" "o país do passaporte é o do catálogo do seed"

# --- 2. O par próprio da verificação nunca colide com o do seed -------------------------------------------------
survivor_seed="$(sed -nE 's/^ *fullName = "(Hóspede[^"]*)",$/\1/p' "$CATALOG")"
assert_not_contains "$(live_const SURVIVOR_NAME)" "$survivor_seed" "o par da verificação não usa o nome do seed"

# --- 3. Opt-in e saída só com ids -------------------------------------------------------------------------------
assert_contains "$(cat "$LIVE")" 'assumeTrue(System.getenv("ZENY_LIVE_GUESTS") == "1"' "pulada sem ZENY_LIVE_GUESTS=1"
printlns="$(grep -oE 'println\("[^"]*"\)' "$LIVE")"
assert_not_contains "$printlns" 'NAME' "nenhum println leva o nome do hóspede"
assert_not_contains "$printlns" 'PASSPORT' "nenhum println leva o passaporte"
assert_not_contains "$printlns" 'CPF' "nenhum println leva o CPF"
assert_not_contains "$printlns" 'email' "nenhum println leva o e-mail"

finish
