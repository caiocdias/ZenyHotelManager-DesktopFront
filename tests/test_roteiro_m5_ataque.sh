#!/usr/bin/env bash
# Ataque ao roteiro do M5 (M5 E05, testador escopado): docs/demo/roteiro-m5.md, "hóspedes e empresas", do zero e
# acumulando os roteiros do M4, do M3, do M2 e do M1. Aplica as travas genéricas de tests/lib/roteiro_checks.sh e
# acrescenta o que é do M5: os passos 0 a 39 iguais aos do M4 salvo no (este), na folha, nas remissões ao "No fim", no
# passo 11 e no 5.8 (a saída do seed); a estrutura dos passos 40 a 47, cada um com "Resultado esperado" e "Reprovação";
# a recriação no dia; o que não tem volta (mesclar e anonimizar); a saída do seed lida do SeedReport, do DemoCatalog e
# dos catálogos do M5 (GuestCareCatalog e DuplicatePairCatalog); os hóspedes, CPFs e o CNPJ de exemplo, conferidos pelo
# algoritmo dos dígitos verificadores; as aprovações e senhas contra o item certo da folha; todo texto entre aspas e todo
# negrito dos passos 40 a 47 existindo no código; e o "No fim" com o seed repetido. Estático: sem pwsh, Docker nem Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/roteiro_checks.sh"

rot="$ROOT/docs/demo/roteiro-m5.md"
rot4="$ROOT/docs/demo/roteiro-m4.md"
rot1="$ROOT/docs/demo/roteiro-m1.md"
leia_f="$ROOT/tools/server-env/LEIA-ME.md"
readme_f="$ROOT/README.md"
docs_test="$ROOT/tests/test_docs.sh"
seed_src="$ROOT/demo-seed/src/main/kotlin/com/zeny/desktop/seed"
catalog_kt="$seed_src/data/DemoCatalog.kt"
report_kt="$seed_src/data/SeedReport.kt"
care_kind_kt="$seed_src/data/CareGuestKind.kt"
care_kt="$seed_src/data/GuestCareCatalog.kt"
care_seeder_kt="$seed_src/guestcare/GuestCareSeeder.kt"
pair_kt="$seed_src/data/DuplicatePairCatalog.kt"
pending_kt="$seed_src/pending/PendingSeeder.kt"
folio_seed_kt="$seed_src/folio/FolioSeeder.kt"
guest_text_kt="$ROOT/app/src/main/kotlin/com/zeny/desktop/app/guests/GuestText.kt"
rights_state_kt="$ROOT/app/src/main/kotlin/com/zeny/desktop/app/guests/GuestRightsState.kt"

missing=0
for f in "$rot" "$rot4" "$rot1" "$leia_f" "$readme_f" "$docs_test" "$catalog_kt" "$report_kt" "$care_kind_kt" "$care_kt" \
  "$care_seeder_kt" "$pair_kt" "$pending_kt" "$folio_seed_kt" "$guest_text_kt" "$rights_state_kt"; do
  if [[ ! -s "$f" ]]; then
    _assert_fail "arquivo lido pelo ataque existe: ${f#"$ROOT"/}"
    missing=1
  fi
done
((missing == 0)) || finish

step() { rc_step "$rot" "$1"; }
step_with() { rc_step_with "$rot" "$1"; }
rot_text="$(cat "$rot")"
last_step="$(grep -oE '^## [0-9]+\.' "$rot" | tail -1 | grep -oE '[0-9]+')"
last_step="${last_step:-0}"
last4="$(grep -oE '^## [0-9]+\.' "$rot4" | tail -1 | grep -oE '[0-9]+')"

# =============================================================================================================
# 1. Travas genéricas de todo roteiro (tests/lib/roteiro_checks.sh)
# =============================================================================================================
roteiro_check_powershell_51 "$rot" "$leia_f"
roteiro_check_seed_secrets "$rot" "$leia_f" "$readme_f"
roteiro_check_leia_app_and_vars "$rot" "$leia_f"
roteiro_check_password_sheet "$rot"
roteiro_check_identical_to_leia "$rot" "$leia_f" "$docs_test"
roteiro_check_folha_before_secrets "$rot"
if shared_txt="$(rc_docs_shared_lines "$docs_test")"; then
  mapfile -t shared_lines <<<"$shared_txt"
  roteiro_check_shared_lines "$rot" "$leia_f" "${shared_lines[@]}"
else
  _assert_fail "test_docs.sh: lista de linhas comuns legível" "definição: $shared_txt"
fi
roteiro_check_seed_order "$rot"
roteiro_check_ps51_lines "$rot"
roteiro_check_prompt_blocks "$rot"
roteiro_check_no_secret_text "$rot"
roteiro_check_seed_secret_values "$rot"
roteiro_check_md_refs "$rot"

# =============================================================================================================
# 2. Estrutura: passos em sequência, títulos do M5, resultado esperado, reprovação e remissões
# =============================================================================================================
rot_nums="$(grep -E '^## ' "$rot" | grep -oE '^## [0-9]+\.' | grep -oE '[0-9]+' | tr '\n' ' ')"
assert_eq "$(seq 0 $(($(grep -cE '^## ' "$rot") - 1)) | tr '\n' ' ')" "$rot_nums" "roteiro: todo título ## é um passo numerado em sequência"
while IFS= read -r h; do
  [[ -n "$h" ]] || continue
  assert_contains "$(rc_section "$rot" "$h")" "**Resultado esperado" "${h#\#\# } tem resultado esperado"
done < <(grep -E '^## ' "$rot")
assert_eq "" "$(awk '
  function flush() { if (cur != "" && !ok) print cur; cur = ""; ok = 0 }
  /^## / || /^\*\*[0-9]+\.[0-9]+\. / { flush() }
  /^\*\*[0-9]+\.[0-9]+\. / { cur = substr($0, 1, 40); ok = 0 }
  /\*\*Resultado esperado/ { ok = 1 }
  END { flush() }' "$rot")" "todo subpasso N.M tem resultado esperado"
# Os passos 0 a 39 têm os títulos do M4; os do M5 vêm depois, nesta ordem.
assert_eq "$(grep -E '^## ([0-9]|[12][0-9]|3[0-9])\. ' "$rot4")" "$(grep -E '^## ([0-9]|[12][0-9]|3[0-9])\. ' "$rot")" \
  "os passos 0 a 39 têm os títulos do roteiro do M4"
assert_eq "## 40. Buscar e abrir o perfil do hóspede
## 41. Documentos: revelar, acrescentar e retirar
## 42. Dados FNRH e consentimentos
## 43. Anexos
## 44. Duplicados e mesclagem
## 45. Lista de restrição e o perfil a partir da recepção
## 46. Direitos do titular: exportar e anonimizar
## 47. Empresas
## 48. Sair
## 49. No fim" "$(grep -E '^## (4[0-9]|[5-9][0-9])\. ' "$rot")" "os passos do M5 (40 a 47), Sair (48) e No fim (49), nesta ordem"
n_sair="$(grep -E '^## [0-9]+\. Sair$' "$rot" | grep -oE '[0-9]+' | head -1)"
n_panel="$(step_with '"Chegadas \([0-9]+\)"')"
n_shift="$(step_with 'clique em \*\*Abrir turno\*\*')"
n_close="$(step_with '"O fechamento tem diferença\."')"
assert_eq "27" "${n_shift:-x}" "o turno abre no primeiro passo do M4 (27)"
assert_eq "39" "${n_close:-x}" "o turno fecha no passo 39, o último do M4"
assert_eq "48" "${n_sair:-x}" "Sair é o passo 48, depois dos oito passos do M5"
for ((n = ${n_panel:-11}; n < ${n_sair:-0}; n++)); do
  assert_contains "$(step "$n")" "**Reprovação" "passo $n: diz o que conta como reprovação"
done
intro="$(awk '/^## / {exit} {print}' "$rot")"
assert_contains "$intro" "Do passo ${n_panel:-?} ao $((${n_sair:-1} - 1)), cada passo diz também o que conta como **Reprovação**" \
  "introdução: o intervalo dos passos com reprovação"
assert_contains "$intro" "os passos ${n_panel:-?} a $((${n_sair:-1} - 1)) rodam uma vez por servidor" "introdução: os passos que rodam uma vez"
assert_contains "$intro" "Os passos 11 a $((${n_sair:-1} - 1)) mudam os dados da demo" "introdução: os passos que mudam os dados"
assert_contains "$intro" "Os passos do M4 (do 27 ao 39)" "introdução: o intervalo dos passos do M4"
assert_contains "$intro" "Os passos do M5 (do 40 ao $((${n_sair:-1} - 1)))" "introdução: o intervalo dos passos do M5"
for n in $(grep -oE 'passos? [0-9]+((, | e | a )[0-9]+)*' "$rot" | grep -oE '[0-9]+' | sort -un); do
  ((n <= last_step)) || _assert_fail "remissão ao passo $n existe (último: $last_step)"
done
for n in $(grep -oE '(Do|do) passo [0-9]+ ao [0-9]+|do [0-9]+ ao [0-9]+' "$rot" | grep -oE '[0-9]+' | sort -un); do
  ((n <= last_step)) || _assert_fail "intervalo cita o passo $n, que existe (último: $last_step)"
done
labels="$(grep -oE '^\*\*[0-9]+\.[0-9]+\. ' "$rot" | tr -d '* ' | sed 's/\.$//')"
for b in $(sed -E 's/PowerShell 5\.1//g' "$rot" | grep -oE '(^|[^0-9.v:$])[0-9]{1,2}\.[0-9]{1,2}([^0-9.%]|\.[^0-9]|$)' |
  grep -oE '[0-9]{1,2}\.[0-9]{1,2}' | sort -u); do
  grep -qxF -- "$b" <<<"$labels" || _assert_fail "remissão ao bloco $b existe (**$b.)"
done
assert_contains "$(step "$last_step")" "### Erros comuns" "os Erros comuns ficam no último passo ($last_step)"
assert_contains "$rot_text" "\"Erros comuns\", no passo $last_step" "a remissão a Erros comuns aponta o passo $last_step"
assert_contains "$(step "${n_sair:-x}")" "o passo $last_step diz como parar o servidor" "Sair remete ao No fim"
assert_eq "" "$(grep -nE 'README' "$rot")" "roteiro não remete ao README"
# As remissões ao "No fim" que o 5.8 refaz apontam o passo 49 (o 41 era o "No fim" do M4).
assert_contains "$(step 5)" 'veja "Erros comuns" no passo 49 antes de repetir' "5.8: a remissão a Erros comuns aponta o passo 49"
assert_contains "$(step 5)" "Depois da demo, o passo 49 diz o que muda." "5.8: o que muda depois da demo está no passo 49"
# O 5.8 remete cada linha nova do M5 ao passo que a usa.
assert_contains "$(step 5)" "o par de duplicados, com a reserva futura dele (passo 44), o hóspede para anonimizar (passo 46), o hóspede na lista de restrição (passo 45) e o anexo desse hóspede (passo 43)" \
  "5.8: cada linha do M5 remete ao passo que a usa"

# =============================================================================================================
# 3. Pacote: os passos 0 e 1 listam o roteiro-m5.md, com o "(este)" nele; o conteúdo é o do roteiro do M1
# =============================================================================================================
names_of() { grep -oE '`[^`]+`' <<<"$1" | tr -d '`' | grep -vE '^(demo-package|\.env|\.example)$' | sort -u; }
list_of() { names_of "$(grep -F "$2" "$1" | sed "s/ $3.*//")"; }
m5_l0="$(list_of "$rot" 'Ela tem as pastas' 'Você não precisa')"
m5_l1="$(list_of "$rot" 'a lista tem `app`' 'Não pode ter')"
assert_contains "$m5_l0" "roteiro-m5.md" "passo 0: o pacote leva o roteiro-m5.md"
assert_contains "$m5_l1" "roteiro-m5.md" "passo 1: o Get-ChildItem espera o roteiro-m5.md"
assert_eq "$m5_l0" "$m5_l1" "passos 0 e 1: a mesma lista do pacote"
assert_eq "$(list_of "$rot1" 'Ela tem as pastas' 'Você não precisa')" "$m5_l0" "passo 0: o conteúdo do pacote é o do roteiro-m1"
assert_eq "$(list_of "$rot1" 'a lista tem `app`' 'Não pode ter')" "$m5_l1" "passo 1: o Get-ChildItem espera o conteúdo do roteiro-m1"
assert_contains "$(grep -F 'Ela tem as pastas' "$rot")" '`roteiro-m5.md` (este)' "passo 0: \"(este)\" ao lado do roteiro-m5.md"
assert_eq "1" "$(grep -oF '(este)' "$rot" | grep -c .)" "passo 0: um só \"(este)\""

# =============================================================================================================
# 4. Os passos 0 a 39 são os do M4, salvo no "(este)", na folha, nas remissões ao "No fim", no passo 11 e no 5.8
# =============================================================================================================
body() { awk '/^## 0\. /{on = 1} /^## 40\. /{exit} on' "$1"; }
m4_folha_said="$(grep -oE 'precisar deles nos passos [0-9]+((, | e )[0-9]+)*' "$rot4" | head -1)"
m5_extra_steps="$(for ((n = 40; n < ${n_sair:-40}; n++)); do step "$n" | grep -qE 'item [0-9]+ da folha' && echo "$n"; done)"
mapfile -t said_nums < <(grep -oE '[0-9]+' <<<"$m4_folha_said"; grep . <<<"$m5_extra_steps")
said_list="$(IFS=,; echo "${said_nums[*]:0:${#said_nums[@]}-1}" | sed 's/,/, /g') e ${said_nums[-1]}"
m5_folha_said="precisar deles nos passos $said_list"
assert_contains "$(rc_folha "$rot")" "$m5_folha_said," "folha: o M4 com os passos do M5 que pedem senha ou PIN ($(tr '\n' ' ' <<<"$m5_extra_steps"))"
assert_eq "44 46 47" "$(tr '\n' ' ' <<<"$m5_extra_steps" | sed 's/ $//')" "os passos do M5 que pedem item da folha: a mesclagem, a anonimização e as empresas"
expected_body="$(body "$rot4" | sed -E \
  -e 's/`roteiro-m4\.md` \(este\), `roteiro-m5\.md`/`roteiro-m4.md`, `roteiro-m5.md` (este)/' \
  -e "s/$m4_folha_said,/$m5_folha_said,/" \
  -e 's/^Do passo 11 ao 40, quem trabalha é a Recepcionista\./Do passo 11 ao 39, quem trabalha é a Recepcionista./' \
  -e "s/passo $last4([^0-9])/passo $last_step\\1/g; s/passo $last4\$/passo $last_step/")"
m5_body="$(body "$rot")"
[[ "$(grep -c . <<<"$expected_body")" -gt 400 ]] || _assert_fail "li os passos 0 a 39 do roteiro-m4.md"
# As linhas que diferem do M4 (já com as trocas previstas): as removidas (%L do M4) e as acrescentadas (%L do M5).
changed_lines() {
  diff --unchanged-line-format= --old-line-format="$1" --new-line-format="$2" \
    <(printf '%s\n' "$expected_body") <(printf '%s\n' "$m5_body") | grep -v '^$'
}
changed_steps() {
  changed_lines "$1" "$2" |
    while IFS= read -r l; do
      T="$l" awk '/^## [0-9]+\. / {s = $2} $0 == ENVIRON["T"] {sub(/\.$/, "", s); print s; exit}' "$3"
    done | sort -un | tr '\n' ' '
}
removed_steps="$(changed_steps '%L' '' <(printf '%s\n' "$expected_body"))"
added_steps="$(changed_steps '' '%L' "$rot")"
for s in $removed_steps $added_steps; do
  case "$s" in
    5) ;;
    *) _assert_fail "passos 0 a 39: o passo $s mudou em relação ao M4 (só o passo 5, a saída do seed, muda)" \
      "passos com linha removida: $removed_steps; com linha acrescentada: $added_steps" ;;
  esac
done
[[ -n "$added_steps" ]] || _assert_fail "passos 0 a 39: li as diferenças em relação ao M4"
assert_eq "5 " "$added_steps" "passos 0 a 39: as linhas novas ficam só no passo 5"
# No passo 5, só o 5.8 muda: as linhas acrescentadas ficam entre o 5.8 e o 5.9.
n58="$(grep -nF '**5.8. Rodar o seed.**' "$rot" | head -1 | cut -d: -f1)"
n59="$(grep -nF '**5.9. Conferir o código de saída.**' "$rot" | head -1 | cut -d: -f1)"
while IFS= read -r l; do
  [[ -n "$l" ]] || continue
  ln="$(grep -nxF -- "$l" "$rot" | head -1 | cut -d: -f1)"
  { [[ -n "$ln" && -n "$n58" && -n "$n59" ]] && ((ln > n58 && ln < n59)); } ||
    _assert_fail "passo 5: linha mudada fora do 5.8 (linha ${ln:-?}): ${l:0:80}"
done < <(changed_lines '' '%L')
ger="$(grep -E '^Do passo 11 ao [0-9]+, quem trabalha é a Recepcionista\.' "$rot")"
assert_eq "11" "$(rc_step_of_line "$rot" "$(grep -nxF -- "$ger" "$rot" | head -1 | cut -d: -f1)")" "a frase do Gerente fica no passo 11"
assert_contains "$ger" "Do passo 11 ao 39," "passo 11: a Recepcionista trabalha até o 39; nos passos 44 a 47 o Gerente trabalha"

# =============================================================================================================
# 5. Cabeçalho: título, abertura, a recriação no dia (regra 5) e o B-M8 (a UH 208 depende da data da recriação)
# =============================================================================================================
assert_eq "# Roteiro de demonstração do M5 — hóspedes e empresas" "$(head -1 "$rot")" "título do roteiro do M5"
opening="$(sed -n 3p "$rot")"
assert_contains "$opening" "Este roteiro mostra o que o M5 entrega" "abertura: o que o M5 entrega"
assert_contains "$opening" "Ele acumula o roteiro do M4" "abertura: acumula o roteiro do M4"
assert_contains "$opening" "o do M3" "abertura: e o do M3"
assert_contains "$opening" "o do M2" "abertura: e o do M2"
assert_contains "$opening" "e o do M1" "abertura: e o do M1"
aviso='**A recriação vale só para o dia em que é feita.**'
assert_eq "1" "$(grep -cF -- "$aviso" "$rot")" "regra 5: o aviso da recriação no dia, uma vez"
assert_eq "0" "$(rc_step_of_line "$rot" "$(grep -nF -- "$aviso" "$rot" | head -1 | cut -d: -f1)")" "regra 5: o aviso fica no passo 0"
day_par="$(grep -F 'como diz o aviso das 03:00 no passo 0' <<<"$intro")"
assert_contains "$day_par" "num ambiente recriado na véspera" "regra 5: o cabeçalho remete ao aviso e diz o que dá errado na véspera"
room208="$(grep -oE 'const val ROOM_NUMBER = "[0-9]+"' "$pending_kt" | grep -oE '[0-9]+')"
ooo_a="$(grep -oE 'const val RESERVATION_ARRIVAL_DAY = [0-9]+' "$pending_kt" | grep -oE '[0-9]+$')"
ooo_d="$(grep -oE 'const val RESERVATION_DEPARTURE_DAY = [0-9]+' "$pending_kt" | grep -oE '[0-9]+$')"
bm8="$(grep -F "O fora de ordem da UH $room208" <<<"$intro")"
[[ -n "$bm8" ]] || _assert_fail "B-M8: o cabeçalho fala do fora de ordem da UH $room208"
assert_contains "$bm8" "depende da data operacional do dia da recriação" "B-M8: o fora de ordem depende da data da recriação"
assert_contains "$bm8" "da data operacional mais $ooo_a dias à mais $ooo_d dias" "B-M8: o período do fora de ordem é o do PendingSeeder (d+$ooo_a a d+$ooo_d)"
assert_contains "$bm8" "uma demo recriada noutro dia o tem noutras datas" "B-M8: noutro dia, noutras datas"
assert_contains "$(grep -F 'Os passos do M4 (do' <<<"$intro")" "o passo 38 reativa e cancela de novo a reserva cancelada no passo 24" \
  "cabeçalho: os passos do M4 dependem da ordem (38 sobre o 24)"
# O que não tem volta: o cabeçalho diz quais passos são (mesclar, 44; anonimizar, 46).
m5_par="$(grep -F 'Os passos do M5 (do' <<<"$intro")"
assert_contains "$m5_par" "Dois deles não têm volta: a mesclagem do passo 44 (o par mesclado só volta recriando a demo)" "cabeçalho: a mesclagem não tem volta (passo 44)"
assert_contains "$m5_par" "a anonimização do passo 46 (rodar o seed de novo cria outro hóspede para anonimizar)" "cabeçalho: a anonimização não tem volta (passo 46)"

# =============================================================================================================
# 6. Seed: a saída lida do SeedReport, do DemoCatalog e dos catálogos do M5, e a repetição
# =============================================================================================================
n_seed="$(step_with 'demo-seed\.jar --server')"
seed_step="$(step "${n_seed:-x}")"
seed_labels="$(grep -oE '^    [A-Z_]+\("[^"]+"\)' "$report_kt" | sed -E 's/.*\("([^"]+)"\)/\1/')"
seed_block="$(awk '/^  ```text$/ {on = 1; next} on && /^  ```$/ {exit} on' <<<"$seed_step" | sed -E 's/^  //')"
seed_out="$(grep -E ': [0-9]+ criados, [0-9]+ já existiam$' <<<"$seed_block")"
assert_eq "$(printf '%s\nconsumos' "$seed_labels")" "$(sed -E 's/: [0-9]+ criados.*//' <<<"$seed_out")" \
  "saída do seed: os rótulos e a ordem do SeedItem, com os consumos por último dos itens (SeedReport.lines)"
rate="$(grep -oE 'const val SERVICE_CHARGE_RATE = "[0-9]+"' "$catalog_kt" | grep -oE '"[0-9]+"' | tr -d '"')"
assert_eq "taxa de serviço: $rate% (definida)" "$(sed -n 2p <<<"$seed_block")" "saída do seed: a taxa ($rate%) logo depois do hotel"
assert_eq "hotel" "$(sed -n 1p <<<"$seed_block" | sed -E 's/:.*//')" "saída do seed: o hotel vem primeiro"
# As quatro linhas do M5, na ordem do SeedReport.lines: o par, os dois hóspedes do cuidado (ordem do enum) e o anexo.
pair_label="$(grep -oE 'duplicatePairLine = "[^:]+' "$report_kt" | sed -E 's/.*"//')"
care_labels="$(grep -oE '^    [A-Z_]+\("[^"]+"\)' "$care_kind_kt" | sed -E 's/.*\("([^"]+)"\)/\1/')"
attach_label="$(grep -oE 'attachmentLine = "[^:]+' "$report_kt" | sed -E 's/.*"//')"
assert_eq "par de duplicados|hóspede para anonimizar|hóspede na lista de restrição|anexo de hóspede" \
  "$pair_label|$(paste -sd'|' <<<"$care_labels")|$attach_label" "código: os rótulos das quatro linhas do M5"
m5_lines="$(
  printf '%s: criado\n' "$pair_label"
  while IFS= read -r c; do printf '%s: criado\n' "$c"; done <<<"$care_labels"
  printf '%s: criado\n' "$attach_label"
)"
after_cons="$(awk '/^consumos: /{on = 1; next} on' <<<"$seed_block")"
assert_eq "$m5_lines
Concluído em 8,6 s." "$after_cons" "saída do seed: as quatro linhas do M5 logo depois dos consumos, e só depois o Concluído"
# A saída do M5 é a do M4, salvo os hóspedes, as reservas, as quatro linhas novas e o tempo.
seed4_block="$(awk '/^  ```text$/ {on = 1; next} on && /^  ```$/ {exit} on' <<<"$(rc_step "$rot4" 5)" | sed -E 's/^  //')"
assert_eq "hóspedes: 12 criados, 0 já existiam
reservas: 11 criados, 0 já existiam" "$(grep -E '^(hóspedes|reservas): ' <<<"$seed4_block")" "saída do seed do M4: 12 hóspedes e 11 reservas (a base da diferença)"
assert_eq "$(grep -vE '^(hóspedes|reservas): |^Concluído' <<<"$seed4_block")" \
  "$(grep -vE '^(hóspedes|reservas): |^Concluído|^(par de duplicados|hóspede para anonimizar|hóspede na lista de restrição|anexo de hóspede): ' <<<"$seed_block")" \
  "saída do seed: as demais linhas são as do M4"
# Contagens do M5, dos catálogos: hóspedes = os do DemoCatalog + os do par + os do cuidado; reservas = as do DemoCatalog + a do par.
n_demo_guests="$(awk '/val names =/ {on = 1; next} on && /^ +\)$/ {exit} on' "$catalog_kt" | grep -c '"')"
n_pair_guests="$(grep -c 'fullName = "' "$pair_kt")"
n_care_guests="$(grep -c 'fullName = "' "$care_kt")"
n_demo_res="$(grep -cE '^ +r\("[A-Z][0-9]+", [0-9]+,' "$catalog_kt")"
n_pair_res="$(grep -c 'reservation = ReservationSpec(' "$pair_kt")"
n_guests=$((n_demo_guests + n_pair_guests + n_care_guests))
n_res=$((n_demo_res + n_pair_res))
assert_eq "2 2 1" "$n_pair_guests $n_care_guests $n_pair_res" "catálogos: o par tem 2 hóspedes e 1 reserva, e o cuidado tem 2 hóspedes"
assert_contains "$seed_out" "hóspedes: $n_guests criados, 0 já existiam" "saída do seed: $n_guests hóspedes ($n_demo_guests do DemoCatalog, $n_pair_guests do par, $n_care_guests do cuidado)"
assert_contains "$seed_out" "reservas: $n_res criados, 0 já existiam" "saída do seed: $n_res reservas ($n_demo_res do DemoCatalog e a do par)"
assert_contains "$seed_step" "Os $n_guests hóspedes são os $n_demo_guests da demo, os $n_pair_guests do par e esses $n_care_guests" "5.8: a explicação das contagens de hóspedes"
n_ci="$(grep -cE '^ +r\("[A-Z][0-9]+", [0-9]+, "[A-Z]+", [0-9]+, [0-9]+, "[0-9]{3}", true\)' "$catalog_kt")"
n_cons="$(awk '/consumptions =/ {on = 1} on' "$catalog_kt" | grep -m1 -oE 'listOf\(.*\)' | grep -oE 'ConsumptionSpec\(' | grep -c .)"
((n_ci > 0 && n_cons > 0)) || _assert_fail "li os hospedados ($n_ci) e os consumos ($n_cons) do DemoCatalog"
assert_contains "$seed_out" "consumos: $((n_ci * n_cons)) criados, 0 já existiam" "seed: consumos = $n_cons por hospedado × $n_ci hospedados"
assert_contains "$seed_step" "lançados na conta de cada um dos $n_ci hospedados" "seed: a linha dos consumos explica a conta ($n_ci hospedados)"
# A repetição do seed antes da demo: as linhas do M5 passam a "já existia", e os consumos e a taxa como no M4.
assert_contains "$seed_step" "\`consumos: 0 criados, $((n_ci * n_cons)) já existiam\`" "seed repetido: os consumos já existiam"
assert_contains "$seed_step" "\`taxa de serviço: $rate% (já configurada)\`" "seed repetido: a taxa já configurada"
assert_contains "$seed_step" "\`$pair_label: já existia\`" "seed repetido: o par de duplicados já existia"
while IFS= read -r c; do
  assert_contains "$seed_step" "\`$c: já existia\`" "seed repetido: $c já existia"
done <<<"$care_labels"
assert_contains "$seed_step" "\`$attach_label: já existia\`" "seed repetido: o anexo de hóspede já existia"
# Os avisos do anexo são os textos fixos do GuestCareSeeder, impressos com o prefixo "aviso: " (SeedReport.lines).
assert_contains "$(cat "$report_kt")" 'warnings.map { "aviso: $it" }' "código: o SeedReport imprime o aviso com o prefixo \"aviso: \""
for w in "o anexo do hóspede restrito não foi enviado (sem permissão ou envio recusado)." "o anexo do hóspede restrito não foi gerado nesta máquina."; do
  assert_contains "$(cat "$care_seeder_kt")" "report.warn(\"$w\")" "código: o aviso \"$w\" é do GuestCareSeeder"
done
assert_contains "$seed_step" '`aviso: o anexo do hóspede restrito não foi enviado (sem permissão ou envio recusado).`' "5.8: o aviso do envio recusado, igual ao do código"
assert_contains "$seed_step" '`… não foi gerado nesta máquina.`' "5.8: o aviso do anexo não gerado, igual ao do código"
assert_contains "$seed_step" 'a aba Anexos mostra "Nenhum anexo registrado."' "5.8: sem o anexo, a aba mostra o texto do app"
mark="$(grep -oE 'private const val MARK = "[^"]+"' "$folio_seed_kt" | sed -E 's/.*= "([^"]+)"/\1/')"
cons_desc="$(awk '/consumptions =/ {on = 1} on' "$catalog_kt" | grep -m1 -oE 'listOf\(.*\)' | grep -oE 'ConsumptionSpec\("[^"]+", "[0-9.]+"\)')"
while IFS= read -r c; do
  [[ -n "$c" ]] || continue
  d="$(sed -E 's/ConsumptionSpec\("([^"]+)".*/\1/' <<<"$c")"
  assert_contains "$seed_step" "\`$mark$d\`" "seed: o consumo $d com a marca do FolioSeeder ($mark)"
done <<<"$cons_desc"

# =============================================================================================================
# 7. Hóspedes, documentos e empresas dos passos 27 a 47, dos catálogos; CPFs e CNPJ pelos dígitos verificadores
# =============================================================================================================
name_prefix="$(grep -oE 'fullName = "[^$"]*' "$catalog_kt" | sed 's/^fullName = "//')"
guest_words="$(awk '/val names =/ {on = 1; next} on && /^ +\)$/ {exit} on' "$catalog_kt" | grep -oE '"[^"]+"' | tr -d '"')"
guest_name() { printf '%s%s' "$name_prefix" "$(sed -n "${1}p" <<<"$guest_words")"; }
all_names="$(for ((i = 1; i <= $(grep -c . <<<"$guest_words"); i++)); do guest_name "$i"; echo; done)"
pair_names="$(grep -oE 'fullName = "[^"]+"' "$pair_kt" | sed -E 's/fullName = "([^"]+)"/\1/')"
care_names="$(grep -oE 'fullName = "[^"]+"' "$care_kt" | sed -E 's/fullName = "([^"]+)"/\1/')"
res="$(grep -E '^ +r\("[A-Z][0-9]+",' "$catalog_kt" | sed -E 's/, null, /, "-", /' |
  sed -E 's/^ +r\("([A-Z][0-9]+)", ([0-9]+), "([A-Z]+)", ([0-9]+), ([0-9]+), "([0-9]{3}|-)", (true|false)\),?$/\1 \2 \3 \4 \5 \6 \7/')"
# guest_of_room UH : "índice noites hospedado" do titular da reserva do catálogo na UH.
guest_of_room() { awk -v r="$1" '$6 == r {print $2, $4, $7}' <<<"$res"; }
m4_text="$(for ((n = 27; n < 40; n++)); do step "$n"; done)"
m5_text="$(for ((n = 40; n < ${n_sair:-40}; n++)); do step "$n"; done)"
new_text="$m4_text"$'\n'"$m5_text"
# Cada "Hóspede Demonstração X" (UH NNN) citado nos passos 27 a 47 é o titular hospedado do catálogo nessa UH.
pairs="$(grep -oE "\"$name_prefix[[:alpha:]]+\" \\(UH [0-9]{3}\\)" <<<"$new_text" | sort -u)"
(($(grep -c . <<<"$pairs") >= 4)) || _assert_fail "li os hóspedes citados com a UH nos passos 27 a 47" "$pairs"
while IFS= read -r p; do
  [[ -n "$p" ]] || continue
  nm="$(sed -E 's/^"([^"]+)".*/\1/' <<<"$p")"
  uh="$(grep -oE '[0-9]{3}\)$' <<<"$p" | tr -d ')')"
  read -r g nights ci <<<"$(guest_of_room "$uh")"
  assert_eq "$nm" "$(guest_name "${g:-0}")" "$p: o titular da UH $uh no DemoCatalog"
  assert_eq "true" "${ci:-}" "$p: a UH $uh está hospedada no seed"
done <<<"$pairs"
# Os hóspedes dos passos do M5, por UH: o Onze na 207 (passos 40 a 42), o Nove na 209 (46.2), o Seis na 104 (47.5).
for pr in "Onze|207|(UH 207)" "Nove|209|(o hospedado da UH 209)" "Seis|104|(UH 104)"; do
  IFS='|' read -r nm uh cit <<<"$pr"
  assert_contains "$m5_text" "\"$name_prefix$nm\" $cit" "passos do M5: o $nm, citado como $cit"
  read -r g _ ci <<<"$(guest_of_room "$uh")"
  assert_eq "$name_prefix$nm" "$(guest_name "${g:-0}")" "catálogo: o titular da UH $uh é o $nm"
  assert_eq "true" "${ci:-}" "catálogo: o $nm está hospedado na UH $uh"
done
# O Quatro, "Confirmada, sem UH" (45.5), é uma chegada do catálogo sem UH e sem check-in.
g4="$(awk '$6 == "-" && $7 == "false" {print $2}' <<<"$res" | while read -r i; do [[ "$(guest_name "$i")" == "${name_prefix}Quatro" ]] && echo "$i"; done)"
assert_eq "4" "${g4:-x}" "45.5: o Hóspede Demonstração Quatro tem reserva sem UH e sem check-in no DemoCatalog"
assert_contains "$(step 45)" "\"${name_prefix}Quatro\" (\"Confirmada\", sem UH)" "45.5: a linha do Quatro, Confirmada e sem UH"
# Os nomes dos hóspedes do M5 vêm dos catálogos (o par, o restrito, o para anonimizar).
survivor="$(sed -n 1p <<<"$pair_names")"
absorbed="$(sed -n 2p <<<"$pair_names")"
anon_name="$(sed -n 1p <<<"$care_names")"
restr_name="$(sed -n 2p <<<"$care_names")"
assert_eq "Hóspede Fictício Para Anonimizar|Hóspede Fictício Restrito" "$anon_name|$restr_name" "catálogo do cuidado: os nomes (anonimizar e restrito)"
for nm in "$survivor" "$absorbed" "$anon_name" "$restr_name"; do
  assert_contains "$m5_text" "\"$nm\"" "passos do M5: o hóspede \"$nm\" do catálogo"
done
assert_contains "$(step 44)" "uma com o CPF (\"$survivor\") e outra sem acentos e com um passaporte (\"$absorbed\")" "44: o par é o do DuplicatePairCatalog (CPF e passaporte)"
assert_contains "$(step 44)" "com o mesmo e-mail" "44: o par tem o mesmo e-mail (o motivo \"Mesmo e-mail\")"
assert_eq "2" "$(grep -c 'email = email' "$pair_kt")" "catálogo do par: os dois perfis têm o mesmo e-mail"
assert_eq "1" "$(grep -c 'cpf = FictitiousDocuments.cpf' "$pair_kt")" "catálogo do par: só o sobrevivente tem CPF"
assert_contains "$(grep -E 'passport = ' "$pair_kt" | head -1)" "ZD2026001" "catálogo do par: o absorvido tem passaporte"
# A reserva do par: chegada +10 e saída +12, Standard; o roteiro diz o mesmo.
pair_res="$(grep -oE 'ReservationSpec\("DUP1", "D2", "STD", d\.plusDays\([0-9]+\), d\.plusDays\([0-9]+\)' "$pair_kt")"
pa="$(grep -oE 'plusDays\([0-9]+\)' <<<"$pair_res" | sed -n 1p | grep -oE '[0-9]+')"
pd="$(grep -oE 'plusDays\([0-9]+\)' <<<"$pair_res" | sed -n 2p | grep -oE '[0-9]+')"
assert_eq "10 12" "${pa:-x} ${pd:-x}" "catálogo do par: a reserva é de d+10 a d+12"
assert_contains "$(step 44)" "a chegada na data operacional mais $pa dias e a saída mais $pd dias" "44.4: as datas da reserva do par são as do catálogo"
assert_contains "$(step 44)" "Standard" "44.4: a reserva do par é Standard (STD)"
# CPFs e CNPJ pelos dígitos verificadores (algoritmo independente do FictitiousDocuments).
cpf_of() {
  awk -v b="$1" 'BEGIN {
    s = 0; for (i = 1; i <= 9; i++) s += substr(b, i, 1) * (11 - i); r = s % 11; d1 = (r < 2) ? 0 : 11 - r
    b = b d1; s = 0; for (i = 1; i <= 10; i++) s += substr(b, i, 1) * (12 - i); r = s % 11; d2 = (r < 2) ? 0 : 11 - r
    print b d2 }'
}
cnpj_of() {
  awk -v b="$1" 'BEGIN {
    split("6 5 4 3 2 9 8 7 6 5 4 3 2", w, " ")
    s = 0; for (i = 1; i <= 12; i++) s += substr(b, i, 1) * w[i + 1]; r = s % 11; d1 = (r < 2) ? 0 : 11 - r
    b = b d1; s = 0; for (i = 1; i <= 13; i++) s += substr(b, i, 1) * w[i]; r = s % 11; d2 = (r < 2) ? 0 : 11 - r
    print b d2 }'
}
cpf_prefix="$(grep -oE 'FictitiousDocuments\.cpf\("[0-9]+\$' "$catalog_kt" | grep -oE '[0-9]+')"
assert_eq "2026001" "${cpf_prefix:-x}" "DemoCatalog: a base dos CPFs dos hóspedes (2026001 + o número do hóspede)"
onze_cpf="$(cpf_of "${cpf_prefix}11")"
pair_base="$(grep -oE 'FictitiousDocuments\.cpf\("[0-9]{9}"\)' "$pair_kt" | grep -oE '[0-9]{9}')"
pair_cpf="$(cpf_of "${pair_base:-x}")"
assert_contains "$(step 40)" "\`$onze_cpf\`" "40.2: o CPF do Hóspede Demonstração Onze (G11) pelo algoritmo ($onze_cpf)"
assert_contains "$(step 44)" "\`$pair_cpf\`" "44.4: o CPF do sobrevivente do par pelo algoritmo ($pair_cpf)"
cpf_tokens="$(grep -oE '(^|[^0-9])[0-9]{11}([^0-9]|$)' <<<"$m5_text" | grep -oE '[0-9]{11}' | sort -u)"
assert_eq "$(printf '%s\n%s\n' "$onze_cpf" "$pair_cpf" | sort -u)" "$cpf_tokens" "passos do M5: os únicos CPFs são o do Onze e o do par, ambos do seed (fictícios)"
assert_eq "" "$(grep -oE '[0-9]{3}\.[0-9]{3}\.[0-9]{3}-[0-9]{2}' <<<"$m5_text")" "passos do M5: nenhum CPF formatado (dado real)"
assert_eq "" "$(grep -oE '[A-Za-z0-9._-]+@[A-Za-z0-9.-]+' <<<"$m5_text" | grep -vE '@demo\.zeny\.invalid$')" "passos do M5: nenhum e-mail fora do domínio inválido da demo"
cnpj_tokens="$(grep -oE '[0-9]{2}\.[0-9]{3}\.[0-9]{3}/[0-9]{4}-[0-9]{2}' <<<"$m5_text" | sort -u)"
cnpj_ok="44.550.004/0001-19"
cnpj_bad="44.550.004/0001-18"
assert_eq "$(printf '%s\n%s\n' "$cnpj_bad" "$cnpj_ok" | sort -u)" "$cnpj_tokens" "passos do M5: só o CNPJ de exemplo e a variação inválida"
digits_ok="$(tr -dc '0-9' <<<"$cnpj_ok")"
assert_eq "$digits_ok" "$(cnpj_of "${digits_ok:0:12}")" "47: o CNPJ de exemplo tem os dígitos verificadores válidos"
digits_bad="$(tr -dc '0-9' <<<"$cnpj_bad")"
assert_eq "${digits_ok:0:13}" "${digits_bad:0:13}" "47: o CNPJ inválido é o válido com o último dígito trocado"
[[ "$digits_bad" != "$(cnpj_of "${digits_bad:0:12}")" ]] || _assert_fail "47: o CNPJ \"inválido\" do roteiro é de fato inválido (dígitos verificadores)"
# Fictício: série dos CNPJs fictícios do seed (4455...), e não é o de nenhuma empresa do seed (daria "já cadastrado").
seed_cnpj_bases="$(grep -oE 'FictitiousDocuments\.cnpj\("[0-9]{12}"\)' "$catalog_kt" | grep -oE '[0-9]{12}')"
assert_eq "3" "$(grep -c . <<<"$seed_cnpj_bases")" "DemoCatalog: o hotel e duas empresas têm CNPJ fictício"
for b in $seed_cnpj_bases; do
  assert_eq "4455" "${b:0:4}" "CNPJ fictício do seed $b: na série 4455"
  [[ "${digits_ok:0:12}" != "$b" ]] || _assert_fail "47: o CNPJ de exemplo não pode ser o de uma empresa do seed ($b)"
done
assert_eq "4455" "${digits_ok:0:4}" "47: o CNPJ de exemplo é da série fictícia 4455 dos CNPJs do seed"
# As empresas do seed (47, lista): os nomes do catálogo.
for en in "Alfa Demonstração" "Beta Demonstração"; do
  assert_contains "$(cat "$catalog_kt")" "\"$en" "47: a empresa do seed \`$en\` existe no DemoCatalog"
  assert_contains "$(step 47)" "\`$en\`" "47: a lista cita a empresa do seed \`$en\`"
done
# O motivo da restrição, a finalidade e o anexo, do GuestCareCatalog.
reason="$(grep -oE 'restrictionReason = "[^"]+"' "$care_kt" | sed -E 's/^[^"]*"(.*)"$/\1/')"
assert_contains "$(step 45)" "\`$reason\`" "45.1: o motivo do seed é o do GuestCareCatalog (entre crases)"
doc_text="$(grep -oE 'drawString\("[^"]+"' "$care_kt" | sed -E 's/drawString\("(.*)"/\1/')"
assert_eq "DOCUMENTO FICTÍCIO" "$doc_text" "catálogo do cuidado: o texto da imagem do anexo"
assert_contains "$(step 43)" "\`$doc_text\`" "43: a imagem do anexo mostra o texto do catálogo"
ext="$(grep -oE 'ATTACHMENT_EXTENSION = "[a-z]+"' "$care_kt" | grep -oE '"[a-z]+"' | tr -d '"')"
short="$(awk '/val attachmentShortNames =/ {on = 1} on' "$guest_text_kt" | grep -m1 -oE '"guests\.id-document-photo" to "[^"]+"' | sed -E 's/.* to "([^"]+)"/\1/')"
assert_contains "$(step 43)" "\`anexo-$short.$ext\`" "43.2: o nome sugerido do anexo é o do GuestText para a finalidade do seed (anexo-$short.$ext)"
assert_contains "$(cat "$guest_text_kt")" '"anexo-$it.$extension"' "código: o nome sugerido é anexo-<finalidade>.<extensão>"
assert_contains "$(step 46)" '`dados-do-titular.json`' "46.1: o nome sugerido da exportação"
assert_contains "$(cat "$rights_state_kt")" 'SUGGESTED_NAME = "dados-do-titular.json"' "código: o nome sugerido da exportação é dados-do-titular.json"
# O literal dos anexos da exportação começa com espaço (a frase vem depois de "Dados exportados."): o roteiro cita sem o espaço.
assert_contains "$(cat "$guest_text_kt")" 'EXPORTED_ATTACHMENTS = " O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos."' "código: o literal dos anexos da exportação (começa com espaço)"
assert_contains "$(step 46)" '"Dados exportados." seguido de "O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos."' "46.1: o roteiro cita a frase dos anexos como o código a monta"
# A data de 45.4: o exemplo parte da data operacional de exemplo dos outros passos mais 40 e 41 dias.
base_day="$(grep -oE 'a data operacional \(no exemplo, `[0-9/]+`\)' "$rot" | head -1 | grep -oE '[0-9]{2}/[0-9]{2}/[0-9]{4}')"
plus() { date -d "$(awk -F/ '{printf "%s-%s-%s", $3, $2, $1}' <<<"$1") + $2 days" +%d/%m/%Y; }
assert_eq "15/11/2026" "${base_day:-x}" "a data operacional de exemplo do roteiro"
s454="$(grep -F '**45.4.' "$rot")"
assert_contains "$s454" "a data operacional mais 40 dias (no exemplo, \`$(plus "${base_day:-15/11/2026}" 40)\`)" "45.4: a chegada (+40 dias) do exemplo"
assert_contains "$s454" "mais 41 dias (\`$(plus "${base_day:-15/11/2026}" 41)\`)" "45.4: a saída (+41 dias) do exemplo"
# O check-out (36) é do day use que sai hoje, o hóspede da caução (35); os valores da conta (28), como no M4.
n_ck="$(step_with 'Clique em \*\*Concluir check-out\*\*')"
ck_room="$(grep -oE "\"$name_prefix[[:alpha:]]+\" \\(UH [0-9]{3}\\)" <<<"$(step "${n_ck:-x}")" | head -1 | grep -oE '[0-9]{3}')"
read -r _ ck_nights _ <<<"$(guest_of_room "${ck_room:-x}")"
assert_eq "0" "${ck_nights:-x}" "36: o check-out é de um day use do seed (sai hoje)"
assert_contains "$(step 35)" "(UH $ck_room), um day use que sai hoje" "35: a caução é na conta do hóspede do check-out"
assert_contains "$(step "${n_ck:-x}")" "que passa a contar $n_ci" "36: os hospedados voltam a $n_ci (o walk-in entra e o check-out sai)"
money() { awk -v v="$1" 'BEGIN { s = sprintf("%.2f", v); sub(/\./, ",", s); print "R$ " s }'; }
s28="$(step 28)"
total=0
while IFS= read -r c; do
  [[ -n "$c" ]] || continue
  d="$(sed -E 's/ConsumptionSpec\("([^"]+)".*/\1/' <<<"$c")"
  v="$(sed -E 's/.*"([0-9.]+)"\)$/\1/' <<<"$c")"
  tax="$(awk -v v="$v" -v r="$rate" 'BEGIN { printf "%.2f", v * r / 100 }')"
  assert_contains "$s28" "\`$mark$d\`, de $(money "$v")" "28: o consumo $d com o valor do catálogo"
  assert_contains "$(grep -F 'a linha da taxa de serviço dele' <<<"$s28")" "$(money "$tax" | sed 's/^R\$ //')" "28: a taxa de $d ($rate%)"
  total="$(awk -v t="$total" -v v="$v" -v x="$tax" 'BEGIN { printf "%.2f", t + v + x }')"
done <<<"$cons_desc"
assert_contains "$s28" "o saldo é $(money "$total"), a soma dos dois consumos e das duas taxas" "28: o saldo inicial (consumos e taxas do catálogo)"

# =============================================================================================================
# 8. Quem faz cada passo, senhas e PIN pelo item certo da folha; o que não tem volta vem avisado antes
# =============================================================================================================
rows="$(rc_folha_rows "$rot")"
i_pin="$(rc_folha_item "$rows" 'PIN do Gerente')"
i_ger="$(rc_folha_item "$rows" 'senha do Gerente')"
i_rec="$(rc_folha_item "$rows" 'senha da Recepção')"
assert_eq "5 2 3" "$i_pin $i_ger $i_rec" "folha: o PIN do Gerente é o item 5, a senha do Gerente o 2 e a da Recepção o 3"
appr_steps="$(for ((n = 0; n <= last_step; n++)); do step "$n" | grep -qF 'Em **Login de quem aprova**, digite `gerente`' && echo "$n"; done | tr '\n' ' ')"
assert_eq "16 22 25 29 31 34 37 38 46 " "$appr_steps" "o Gerente aprova no desfazer, na diária, na reativação, no estorno, no ajuste, no reembolso, na reabertura, no 38 e na anonimização (46)"
for n in 29 31 34 37 38 46; do
  s="$(step "$n")"
  l="$(grep -E 'Em \*\*Login de quem aprova\*\*, digite' <<<"$s")"
  assert_eq "" "$(grep -vF 'digite `gerente`' <<<"$l")" "passo $n: quem aprova é sempre o gerente"
  assert_eq "$i_pin" "$(grep -oE 'item [0-9]+ da folha' <<<"$l" | grep -oE '[0-9]+' | sort -u | tr '\n' ' ' | sed 's/ $//')" \
    "passo $n: a aprovação aponta o item do PIN ($i_pin), e só ele"
  assert_contains "$s" '"Aprovação de superior"' "passo $n: o diálogo de aprovação"
  assert_contains "$s" "o PIN aparece na tela ou numa mensagem" "passo $n: o PIN na tela é reprovação"
done
assert_eq "2" "$(step 38 | grep -cF 'Em **Login de quem aprova**, digite `gerente`')" "38: duas aprovações (a reativação e a isenção)"
assert_eq "1" "$(step 46 | grep -cF 'Em **Login de quem aprova**, digite `gerente`')" "46: uma aprovação, a da anonimização da Recepcionista (46.3)"
# Cada senha dos passos do M5 aponta a linha certa da folha: o Gerente no 44 e no 47 (item 2), a Recepção no 46 (item 3).
assert_eq "44|a senha do Gerente|2
46|a senha da Recepção|3
47|a senha do Gerente|2" "$(for n in 44 46 47; do grep -oE 'a senha d[oa] [A-Za-zçãõ]+ \(item [0-9]+ da folha\)' <<<"$(step "$n")" | sed -E "s/^(a senha d[oa] [A-Za-zçãõ]+) \(item ([0-9]+) da folha\)/$n|\1|\2/"; done)" \
  "senhas dos passos do M5: o Gerente no 44 e no 47 (item 2) e a Recepção no 46 (item 3)"
while IFS= read -r m; do
  [[ -n "$m" ]] || continue
  who="$(sed -E 's/^a senha d[oa] ([A-Za-zçãõ]+) .*/\1/' <<<"$m")"
  n="$(grep -oE 'item [0-9]+' <<<"$m" | grep -oE '[0-9]+')"
  assert_contains "$(grep -E "^\| $n \|" <<<"$rows")" "senha d" "folha: o item $n (\"$m\") é uma senha"
  assert_contains "$(grep -E "^\| $n \|" <<<"$rows")" "$who" "folha: o item $n é a senha de quem o passo diz ($who)"
done < <(grep -oE 'a senha d[oa] [A-Za-zçãõ]+ \(item [0-9]+ da folha\)' <<<"$m5_text")
# Quem faz cada passo: a Recepcionista nos passos 40 a 43 (sem trocar de usuário), o Gerente no 44, 45 e 47, e o 46 troca
# para a Recepção só no 46.3 (depois da exportação e da recusa do Gerente).
for n in 40 41 42 43; do
  assert_not_contains "$(step "$n")" 'digite `gerente`' "passo $n: continua como Recepcionista (sem entrar como gerente)"
  assert_contains "$(step "$n")" "Continue como Recepcionista" "passo $n: diz que continua como Recepcionista"
done
assert_contains "$(step 44)" 'clique em **Sair**. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha)' "44: entra como gerente com o item 2"
assert_contains "$(step 45)" "Continue como Gerente" "45: continua como Gerente"
assert_contains "$(step 46)" "Continue como Gerente" "46.1: continua como Gerente (a exportação e a recusa)"
assert_contains "$(step 46)" 'clique em **Sair**. Em **Login**, digite `recepcao`; em **Senha**, a senha da Recepção (item 3 da folha)' "46.3: entra como recepcao com o item 3"
assert_contains "$(step 47)" 'clique em **Sair**. Em **Login**, digite `gerente`; em **Senha**, a senha do Gerente (item 2 da folha)' "47: entra como gerente com o item 2"
n_rec46="$(grep -nF 'digite `recepcao`' "$rot" | awk -F: -v a="$(grep -n '^## 46\. ' "$rot" | cut -d: -f1)" '$1 > a {print $1; exit}')"
n_anon46="$(grep -nF '**46.3.' "$rot" | cut -d: -f1)"
assert_eq "1" "$([[ -n "$n_rec46" && -n "$n_anon46" ]] && ((n_rec46 == n_anon46)) && echo 1 || echo 0)" "46: a Recepcionista só entra no 46.3 (linha $n_anon46), não antes (linha ${n_rec46:-?})"
# O que não tem volta vem avisado ANTES da primeira ação do passo, com o caminho de volta (recriar a demo).
s44="$(step 44)"
s46="$(step 46)"
ln_of() { grep -nF -- "$2" <<<"$1" | head -1 | cut -d: -f1; }
l_volta44="$(ln_of "$s44" 'a mesclagem não tem volta')"
l_acao44="$(ln_of "$s44" 'clique em **Sair**')"
l_volta46="$(ln_of "$s46" 'a anonimização não tem volta')"
l_acao46="$(ln_of "$s46" '**46.1.')"
((${l_volta44:-999} < ${l_acao44:-0})) || _assert_fail "44: o aviso \"a mesclagem não tem volta\" vem antes da primeira ação" "aviso: ${l_volta44:-sem}; ação: ${l_acao44:-sem}"
((${l_volta46:-999} < ${l_acao46:-0})) || _assert_fail "46: o aviso \"a anonimização não tem volta\" vem antes da primeira ação" "aviso: ${l_volta46:-sem}; ação: ${l_acao46:-sem}"
assert_contains "$s44" "Atenção: a mesclagem não tem volta" "44: o aviso começa por Atenção"
assert_contains "$s44" "só recriando a demo, como diz o passo 49" "44: o único caminho de volta é recriar a demo (passo 49)"
assert_contains "$s44" "rodar o seed de novo não recria o par" "44: o seed repetido não recria o par"
assert_contains "$s46" "Atenção: a anonimização não tem volta" "46: o aviso começa por Atenção"
assert_contains "$s46" "Rodar o seed de novo cria outro \"$anon_name\"" "46: o seed repetido recria o hóspede para anonimizar"
# A anonimização exige a palavra exata, e a Recepcionista nunca anonimiza sem a aprovação do Gerente.
assert_contains "$s46" 'digitar a palavra `ANONIMIZAR`' "46.2: a palavra exata é ANONIMIZAR"
assert_contains "$s46" '`anonimizar`, em minúsculas' "46.3: a minúscula não habilita"
assert_contains "$(cat "$guest_text_kt" "$rights_state_kt")" 'ANONIMIZAR' "código: a palavra de confirmação ANONIMIZAR existe no app"
l_apr="$(ln_of "$s46" 'Em **Login de quem aprova**')"
l_def="$(ln_of "$s46" 'e clique em **Anonimizar definitivamente**.')"
((${l_def:-999} < ${l_apr:-0})) || _assert_fail "46.3: a aprovação vem depois de Anonimizar definitivamente" "definitivamente: ${l_def:-sem}; aprovação: ${l_apr:-sem}"
# Nenhum dígito de PIN ou senha nos passos novos: o único valor digitado no PIN é o item da folha.
assert_eq "" "$(grep -E 'em \*\*PIN\*\*, (digite|`)' <<<"$new_text")" "passos 27 a 47: nenhum PIN digitado por extenso"
assert_eq "" "$(grep -iE 'senha[^.]*`[^`]+`' <<<"$new_text")" "passos 27 a 47: nenhuma senha impressa"
assert_eq "" "$(grep -oE '(PIN|pin)[^.]{0,40}[0-9]{4,8}' <<<"$m5_text")" "passos do M5: nenhum número ao lado de PIN"
assert_contains "$s44" '"Mesclar os perfis?"' "44.2: a confirmação da mesclagem"

# =============================================================================================================
# 9. Rótulos e textos citados nos passos do M5 existem no código do app, do design ou do core
# =============================================================================================================
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
code_f="$tmp/code.kt"
find "$ROOT/app/src/main" "$ROOT/design/src/main" "$ROOT/core/src/main" -name '*.kt' -print0 | xargs -0 cat |
  perl -0pe 's/"\s*\+\s*\n\s*"//g' >"$code_f"
tpl='\$(\{[^}]*\}|[A-Za-z_][A-Za-z0-9_]*)'
# tpl_in_code TEXTO : o texto, com "…", "R-…", "R$ …" e "dd/mm/aaaa" no lugar de interpolações, casa um literal do código.
tpl_in_code() {
  local re
  re="$(sed -E 's/[][\.*^$+?(){}|]/\\&/g' <<<"$1" | sed -E 's/R-…|R\\\$ …|…|dd\/mm\/aaaa/@T@/g')"
  re="${re//@T@/$tpl}"
  grep -qE -- "\"$re\"" "$code_f"
}
type_names="$(grep -oE 'RoomTypeSpec\("[A-Z]+", "[^"]+"' "$catalog_kt" | sed -E 's/.*, "([^"]+)"$/\1/')"
plan_name="$(awk '/ratePlan =/{on = 1} on' "$catalog_kt" | grep -oE 'name = "[^"]+"' | head -1 | sed -E 's/name = "([^"]+)"/\1/')"
meal="$(awk '/ratePlan =/{on = 1} on' "$catalog_kt" | grep -oE 'mealPlan = "[A-Z_]+"' | head -1 | grep -oE '"[A-Z_]+"' | tr -d '"')"
meal_label="$(grep -rhoE "\"$meal\" to \"[^\"]+\"" "$ROOT/app/src/main" | head -1 | sed -E 's/.* to "([^"]+)"/\1/')"
std_name="$(grep -oE 'RoomTypeSpec\("STD", "[^"]+"' "$catalog_kt" | sed -E 's/.*, "([^"]+)"$/\1/')"
offer="$std_name · $plan_name · $meal_label"
known_names="$all_names"$'\n'"$pair_names"$'\n'"$care_names"
# check_quotes TEXTO : os textos entre aspas do TEXTO que não são literal do código (nem nome ou oferta do seed).
check_quotes() {
  local q p out=""
  while IFS= read -r q; do
    [[ -n "$q" ]] || continue
    p="${q:1:${#q}-2}"
    if grep -qF -- "\"$p\"" "$code_f" || tpl_in_code "$p"; then continue; fi
    # Um pedaço de mensagem citado na prosa: está dentro de um literal.
    if [[ "$p" != *[[:space:]]* ]] && grep -qE -- "\"([^\"]*[ (])?$p[ .$][^\"]*\"" "$code_f"; then
      continue
    fi
    case "$p" in
      "$name_prefix"* | "Hóspede Fictício "* | "Hospede "*) grep -qxF -- "$p" <<<"$known_names" && continue ;;
      "$offer") continue ;;
      "Página 1 de N") grep -qF 'Text("Página ${document.page + 1} de ${document.pageCount}")' "$code_f" && continue ;;
      # O literal do código começa com espaço (EXPORTED_ATTACHMENTS): a frase vem logo depois de "Dados exportados.".
      "O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos.") grep -qF -- '" O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos."' "$code_f" && continue ;;
    esac
    out+="$p"$'\n'
  done < <(grep -oE '"[^"]+"' <<<"$1" | sort -u)
  printf '%s' "$out"
}
assert_eq "" "$(check_quotes "$m5_text")" "todo texto entre aspas dos passos do M5 existe no código (ou é nome ou oferta do seed)"
assert_eq "" "$(check_quotes "$m4_text")" "todo texto entre aspas dos passos do M4 (27 a 39) existe no código"
check_bold() {
  local b out=""
  while IFS= read -r b; do
    [[ -n "$b" ]] || continue
    case "$b" in
      [0-9]*. | "Resultado esperado:" | "Reprovação:" | "Anote o número da conta") continue ;;
    esac
    b="${b%:}"
    grep -qF -- "\"$b\"" "$code_f" && continue
    grep -qxF -- "$b" <<<"$type_names" && continue
    out+="$b"$'\n'
  done < <(grep -oE '\*\*[^*]+\*\*' <<<"$1" | tr -d '*' | sed -E 's/^([0-9]+\.[0-9]+\.).*/\1/' | sort -u)
  printf '%s' "$out"
}
assert_eq "" "$(check_bold "$m5_text")" "todo rótulo em negrito dos passos do M5 é um literal do código"
assert_eq "" "$(check_bold "$m4_text")" "todo rótulo em negrito dos passos do M4 (27 a 39) é um literal do código"
(($(grep -oE '"[^"]+"' <<<"$m5_text" | sort -u | grep -c .) >= 150)) || _assert_fail "li os textos entre aspas dos passos do M5"
(($(grep -oE '\*\*[^*]+\*\*' <<<"$m5_text" | sort -u | grep -c .) >= 80)) || _assert_fail "li os negritos dos passos do M5"
# As travas mordem: um literal ou rótulo inexistente é acusado.
assert_eq "Texto inventado do roteiro" "$(check_quotes '"Texto inventado do roteiro" e "Mesclar os perfis?"' | sed '/^$/d')" "a trava de aspas acusa um literal que o código não tem"
assert_eq "Botão Inventado" "$(check_bold '**Botão Inventado** e **Mesclar**' | sed '/^$/d')" "a trava de negrito acusa um rótulo que o código não tem"
# Valores de dados que não são literais do app ficam entre crases: nenhuma descrição "Seed M4: …" entre aspas.
assert_eq "" "$(grep -oE "\"$mark[^\"]*\"" "$rot")" "as descrições dos consumos do seed vão entre crases, não entre aspas"

# =============================================================================================================
# 10. No fim: o seed repetido com as linhas do M5, o que fica e o que o seed recria; os arquivos salvos
# =============================================================================================================
fim="$(step "$last_step")"
fim_rerun="$(awk '/^### Rodar o seed de novo depois da demo$/ {on = 1; next} on && /^###? / {exit} on' <<<"$fim")"
[[ -n "$fim_rerun" ]] || _assert_fail "No fim: tem \"### Rodar o seed de novo depois da demo\""
assert_contains "$fim_rerun" "\`consumos: 0 criados, $((n_ci * n_cons)) já existiam\`" "No fim: os consumos já existiam"
assert_contains "$fim_rerun" "\`taxa de serviço: $rate% (já configurada)\`" "No fim: a taxa já configurada"
assert_contains "$fim_rerun" "a UH $ck_room, vaga e suja depois do check-out do passo ${n_ck:-?}, voltam a inspecionadas" \
  "No fim: a UH do check-out volta a inspecionada"
assert_contains "$fim_rerun" "\`status de UH: 2 criados, 18 já existiam\`" "No fim: duas UHs voltam a inspecionadas (103 e a do check-out)"
assert_contains "$fim_rerun" "reaberta no passo 37, continua aberta" "No fim: a conta reaberta continua aberta"
assert_contains "$fim_rerun" "nos passos 28 a 38 fica como está" "No fim: o que se fez nas contas fica"
assert_contains "$fim_rerun" "\`reservas: 0 criados, $n_res já existiam\`" "No fim: as reservas ($n_res, com a do par) já existiam"
assert_contains "$fim_rerun" "\`$pair_label: já existia\`" "No fim: o par de duplicados já existia (não é recriado depois da mesclagem)"
assert_contains "$fim_rerun" "\`hóspede para anonimizar: criado\`" "No fim: o seed cria outro hóspede para anonimizar"
assert_contains "$fim_rerun" "\`hóspedes: 1 criados, $((n_guests - 1)) já existiam\`" "No fim: 1 hóspede criado (o para anonimizar) e os $((n_guests - 1)) outros já existiam"
assert_contains "$fim_rerun" "\`hóspede na lista de restrição: já existia\`" "No fim: o restrito já existia"
assert_contains "$fim_rerun" "\`anexo de hóspede: já existia\`" "No fim: o anexo já existia"
assert_contains "$fim_rerun" "nada do seed é criado de novo, salvo o hóspede para anonimizar" "No fim: a única exceção é o hóspede para anonimizar"
assert_eq "" "$(rc_ps_code <<<"$fim" | grep -E 'demo-seed|SetEnvironmentVariable|Read-Host|Get-Credential')" \
  "No fim: sem bloco do seed nem de segredo (remete ao passo do seed)"
parar="$(awk '/^### Parar sem apagar$/ {on = 1; next} on && /^###? / {exit} on' <<<"$fim")"
assert_contains "$parar" "os passos ${n_panel:-?} a $((${n_sair:-1} - 1)) rodam uma vez por servidor" "Parar sem apagar: os passos que rodam uma vez"
arqs="$(awk '/^### Os arquivos salvos na demo$/ {on = 1; next} on && /^###? / {exit} on' <<<"$fim")"
[[ -n "$arqs" ]] || _assert_fail "No fim: tem \"### Os arquivos salvos na demo\""
assert_contains "$arqs" "\`anexo-$short.$ext\` do passo 43" "No fim: o PNG salvo no passo 43"
assert_contains "$arqs" '`dados-do-titular.json` do passo 46' "No fim: o JSON exportado no passo 46"
assert_contains "$arqs" "esvazie a Lixeira" "No fim: a Lixeira também"
assert_contains "$(step 43)" "O \`anexo-$short.$ext\` da pasta Documentos da demo" "43: o PNG salvo é lembrado no passo"
# A pasta local da demo (fora do OneDrive): criada no 43.2, usada no 43, no 46 e no fim, com o caminho certo e o filtro do envio.
demo_dir='C:\zeny-demo\documentos-da-demo'
assert_contains "$(step 43)" "crie a pasta \`$demo_dir\`" "43.2: o roteiro manda criar a pasta local da demo antes do Salvar como"
assert_contains "$(step 43)" "fora de qualquer sincronização" "43.2: a pasta da demo é local, fora de sincronização"
assert_contains "$(step 43)" "Escolha a pasta Documentos da demo (\`$demo_dir\`)" "43.2: o Salvar como guarda na pasta da demo"
assert_contains "$(step 43)" "Na pasta Documentos da demo (\`$demo_dir\`), clique no \`anexo-$short.$ext\`" "43.3: o envio parte da pasta da demo"
assert_contains "$(step 46)" "Escolha a pasta Documentos da demo (\`$demo_dir\`" "46.1: a exportação guarda na pasta da demo"
assert_contains "$arqs" "na pasta Documentos da demo (\`$demo_dir\`), o \`anexo-$short.$ext\`" "No fim: o PNG e o JSON estão na pasta da demo"
assert_contains "$arqs" "os PDFs do passo 13, na pasta Documentos," "No fim: os PDFs do 13 continuam na pasta Documentos do Windows"
# Nenhum "pasta Documentos" solto nos passos 43 e 46: é a pasta da demo, e a do Windows só aparece para explicar o OneDrive.
assert_eq "" "$(for n in 43 46; do step "$n"; done | grep -oE 'pasta Documentos( da demo| do Windows)?' | grep -vxF -e 'pasta Documentos da demo' -e 'pasta Documentos do Windows')" "43 e 46: nenhuma \"pasta Documentos\" solta (a da demo, ou a do Windows só como motivo)"
assert_eq "" "$(for n in 43 46; do step "$n"; done | grep -F 'OneDrive' | grep -vF 'sincroniza com a nuvem')" "43 e 46: o OneDrive só aparece como o motivo da pasta da demo"
# O filtro da janela "Enviar arquivo" é o padrão que o app pré-preenche (FileDialogOpenChooser): as extensões de foto, nesta ordem.
open_kt="$ROOT/design/src/main/kotlin/com/zeny/desktop/design/pdf/OpenFileChooser.kt"
att_kt="$ROOT/app/src/main/kotlin/com/zeny/desktop/app/guests/GuestAttachmentsState.kt"
assert_contains "$(cat "$open_kt")" 'extensions.joinToString(";") { "*.$it" }' "o filtro do envio é o das extensões unidas por ponto e vírgula (FileDialogOpenChooser)"
photo_ext="$(grep -m1 'PHOTO_EXTENSIONS = setOf' "$att_kt" | grep -oE '"[a-z]+"' | tr -d '"' | sed 's/^/*./' | paste -sd';')"
assert_eq '*.jpg;*.jpeg;*.png' "$photo_ext" "as extensões de foto do app são as do filtro que o roteiro cita"
assert_contains "$(step 43)" "\`$photo_ext\`" "43.3: o roteiro cita o filtro pré-preenchido pelo app"
assert_eq "2" "$(step 43 | grep -cF "\`$photo_ext\`")" "43: o filtro está no resultado esperado e na reprovação"
assert_contains "$(step 46)" "apague-o no fim da demo" "46.1: o JSON exportado é para apagar no fim"
# Se o seed parou no meio: o restrito sem a restrição só se corrige recriando a demo, e o sintoma é o do 45.1.
assert_contains "$fim" "rodá-lo de novo não restringe um hóspede que já existe" "No fim: o seed interrompido no restrito não se corrige rodando de novo"
assert_contains "$fim" "O sintoma está no 45.1" "No fim: o sintoma do restrito está no 45.1"
assert_contains "$(step 45)" "**45.1. O hóspede restrito do seed.**" "o 45.1 existe (o sintoma do No fim aponta para ele)"

finish
