#!/usr/bin/env bash
# Trava do roteiro do M6 (M6 E07): docs/demo/roteiro-m6.md, "governança e operação", do zero e acumulando o roteiro
# do M5 (que acumula os do M4, M3, M2 e M1). Aplica as travas genéricas de tests/lib/roteiro_checks.sh e acrescenta o
# que é do M6: a preparação (passos 1 a 4) igual à do roteiro-m8.md, que carrega as imagens; os passos 6 a 47 iguais
# aos do M5, salvo os menus dos passos 7 e 8 e as remissões ao "No fim"; os passos do M6 (48 a 63), cada um com
# "Resultado esperado" e "Reprovação", com o fechamento do dia por último; a saída do seed lida do SeedReport e do
# código dos seeders; e todo texto entre aspas e todo negrito dos passos do M6 existindo no código. Estático: sem
# pwsh, Docker nem Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/roteiro_checks.sh"

rot="$ROOT/docs/demo/roteiro-m6.md"
rot5="$ROOT/docs/demo/roteiro-m5.md"
rot8="$ROOT/docs/demo/roteiro-m8.md"
leia_f="$ROOT/tools/server-env/LEIA-ME.md"
readme_f="$ROOT/README.md"
docs_test="$ROOT/tests/test_docs.sh"
seed_src="$ROOT/demo-seed/src/main/kotlin/com/zeny/desktop/seed"
report_kt="$seed_src/data/SeedReport.kt"
catalog_kt="$seed_src/data/DemoCatalog.kt"
checklist_kt="$seed_src/checklist/ChecklistSeeder.kt"
occ_kt="$seed_src/housekeeping/OccurrenceSeeder.kt"
hk_kt="$seed_src/housekeeping/HousekeepingSeeder.kt"
areas_kt="$ROOT/app/src/main/kotlin/com/zeny/desktop/app/shell/Areas.kt"

missing=0
for f in "$rot" "$rot5" "$rot8" "$leia_f" "$readme_f" "$docs_test" "$report_kt" "$catalog_kt" "$checklist_kt" "$occ_kt" \
  "$hk_kt" "$areas_kt"; do
  if [[ ! -s "$f" ]]; then
    _assert_fail "arquivo lido pela trava existe: ${f#"$ROOT"/}"
    missing=1
  fi
done
((missing == 0)) || finish

step() { rc_step "$rot" "$1"; }
step_with() { rc_step_with "$rot" "$1"; }
rot_text="$(cat "$rot")"
last_step="$(grep -oE '^## [0-9]+\.' "$rot" | tail -1 | grep -oE '[0-9]+')"
last_step="${last_step:-0}"

# =============================================================================================================
# 1. Travas genéricas de todo roteiro (tests/lib/roteiro_checks.sh)
# =============================================================================================================
roteiro_check_powershell_51 "$rot" "$leia_f"
roteiro_check_seed_secrets "$rot" "$leia_f" "$readme_f"
roteiro_check_leia_app_and_vars "$rot" "$leia_f"
roteiro_check_password_sheet "$rot"
roteiro_check_folha_before_secrets "$rot"
# (As linhas comuns com o LEIA-ME ficam de fora, como no roteiro-m8.md: a preparação deste roteiro é a do M8, que
# carrega as imagens com docker load; a seção 3 confere que os passos 1 a 4 são os do M8.)
roteiro_check_seed_order "$rot"
roteiro_check_ps51_lines "$rot"
roteiro_check_prompt_blocks "$rot"
roteiro_check_no_secret_text "$rot"
roteiro_check_seed_secret_values "$rot"
roteiro_check_md_refs "$rot"

# =============================================================================================================
# 2. Estrutura: passos em sequência, títulos do M6, resultado esperado, reprovação, remissões e a folha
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
assert_eq "$(grep -E '^## ([6-9]|[1-3][0-9]|4[0-7])\. ' "$rot5")" "$(grep -E '^## ([6-9]|[1-3][0-9]|4[0-7])\. ' "$rot")" \
  "os passos 6 a 47 têm os títulos do roteiro do M5"
assert_eq "## 48. Notificações
## 49. Entrar como Governanta
## 50. Escala do dia
## 51. Governança no mapa e divergências
## 52. Bloqueio OOO com a aprovação do Gerente
## 53. Tarefas do dia e tarefa avulsa
## 54. Plano do dia
## 55. Execução e inspeção reprovada e refeita
## 56. Checklist avulso e relatórios de checklist
## 57. Achados
## 58. Danos cobrados na conta
## 59. Ordem de serviço aberta pela Recepção
## 60. Hora prevista de chegada
## 61. Ordem de serviço com OOO
## 62. Painel do dia e relatórios em CSV e XLSX
## 63. Pendências e fechamento do dia
## 64. Sair
## 65. No fim" "$(grep -E '^## (4[89]|[5-9][0-9])\. ' "$rot")" "os passos do M6 (48 a 63), Sair (64) e No fim (65), nesta ordem"
n_sair="$(grep -E '^## [0-9]+\. Sair$' "$rot" | grep -oE '[0-9]+' | head -1)"
for ((n = 11; n < ${n_sair:-0}; n++)); do
  assert_contains "$(step "$n")" "**Reprovação" "passo $n: diz o que conta como reprovação"
done
intro="$(awk '/^## / {exit} {print}' "$rot")"
assert_eq "# Roteiro de demonstração do M6 — governança e operação" "$(head -1 "$rot")" "título do roteiro do M6"
assert_contains "$intro" "Do passo 11 ao $((${n_sair:-1} - 1)), cada passo diz também o que conta como **Reprovação**" "introdução: o intervalo dos passos com reprovação"
assert_contains "$intro" "os passos 11 a $((${n_sair:-1} - 1)) rodam uma vez por servidor" "introdução: os passos que rodam uma vez"
assert_contains "$intro" "Os passos do M6 (do 48 ao $((${n_sair:-1} - 1)))" "introdução: o intervalo dos passos do M6"
assert_contains "$intro" "Ele acumula o roteiro do M5" "introdução: acumula o roteiro do M5"
assert_contains "$intro" '`roteiro-m8.md`' "introdução: os pagamentos ficam no roteiro do M8"
for n in $(grep -oE 'passos? [0-9]+((, | e | a )[0-9]+)*' "$rot" | grep -oE '[0-9]+' | sort -un); do
  ((n <= last_step)) || _assert_fail "remissão ao passo $n existe (último: $last_step)"
done
assert_contains "$(step "$last_step")" "### Erros comuns" "os Erros comuns ficam no último passo ($last_step)"
assert_contains "$rot_text" "\"Erros comuns\", no passo $last_step" "a remissão a Erros comuns aponta o passo $last_step"
assert_eq "" "$(grep -nE 'passo (23|49)([^0-9]|$)' "$rot" | grep -vF 'Alterar a reserva do passo 21' | grep -E 'Erros comuns|No fim|Recomeçar|diz o que muda|diz como parar')" \
  "nenhuma remissão ao No fim antigo (23 do M8, 49 do M5)"
# A folha cita exatamente os passos que pedem um item dela (fora o No fim).
said="$(grep -oE 'precisar deles nos passos [0-9]+((, | e )[0-9]+)*' "$rot" | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')"
need="$(for ((n = 1; n < last_step; n++)); do step "$n" | grep -qE 'item [0-9]+ da folha' && printf '%s ' "$n"; done)"
assert_eq "$need" "$said" "folha: cita os passos que pedem um item dela"
# O pacote: o passo 0 lista o roteiro-m6.md como "(este)", uma vez.
assert_contains "$(grep -F 'Ela tem as pastas' "$rot")" '`roteiro-m6.md` (este' "passo 0: \"(este)\" ao lado do roteiro-m6.md"
assert_eq "1" "$(grep -oF '(este' "$rot" | grep -c .)" "passo 0: um só \"(este\""

# =============================================================================================================
# 3. Preparação igual à do M8 (passos 1 a 4); passos 6 a 47 iguais aos do M5, salvo os menus e as remissões
# =============================================================================================================
fim_of() { sed -E "s/passo $1([^0-9]|$)/passo $last_step\\1/g"; }
for n in 1 2 3 4; do
  assert_eq "$(rc_step "$rot8" "$n" | fim_of 23)" "$(step "$n")" "passo $n: igual ao do roteiro-m8.md (carrega as imagens)"
done
for n in $(seq 6 47); do
  case "$n" in 7 | 8) continue ;; esac
  assert_eq "$(rc_step "$rot5" "$n" | fim_of 49)" "$(step "$n")" "passo $n: igual ao do roteiro-m5.md"
done
# Passo 5: só o 5.8 muda em relação ao M5.
strip58() { awk '/^\*\*5\.8\. /{skip = 1} /^\*\*5\.9\. /{skip = 0} !skip'; }
assert_eq "$(rc_step "$rot5" 5 | strip58 | fim_of 49)" "$(step 5 | strip58)" "passo 5: igual ao do M5, salvo o 5.8"
# Menus dos passos 7 e 8: as áreas existem no Areas.kt e vêm na ordem do enum.
area_labels="$(perl -0ne 'print "$1\n" while /^    [A-Z_]+\(\s*"[a-z]+",\s*"([^"]+)"/mg' "$areas_kt")"
menu_of() { step "$1" | grep -E '^  [0-9]+\. ' | sed -E 's/^  [0-9]+\. //'; }
for n in 7 8 49; do
  m="$(menu_of "$n")"
  [[ -n "$m" ]] || _assert_fail "passo $n: lista o menu"
  assert_eq "$m" "$(grep -xF -f <(printf '%s\n' "$m") <<<"$area_labels")" "passo $n: as áreas do menu existem e vêm na ordem do enum Area"
done
assert_eq "9" "$(menu_of 7 | grep -c .)" "passo 7: o menu da Recepcionista tem 9 áreas"
assert_eq "11" "$(menu_of 8 | grep -c .)" "passo 8: o menu do Gerente tem 11 áreas"
assert_eq "6" "$(menu_of 49 | grep -c .)" "passo 49: o menu da Governanta tem 6 áreas"

# =============================================================================================================
# 4. Seed: a saída do 5.8 lida do código
# =============================================================================================================
seed_step="$(step 5)"
seed_block="$(awk '/^  ```text$/ {on = 1; next} on && /^  ```$/ {exit} on' <<<"$seed_step" | sed -E 's/^  //')"
seed_labels="$(grep -oE '^    [A-Z_]+\("[^"]+"\)' "$report_kt" | sed -E 's/.*\("([^"]+)"\)/\1/')"
assert_eq "$(printf '%s\nconsumos' "$seed_labels")" "$(grep -E ': [0-9]+ criados, [0-9]+ já existiam$' <<<"$seed_block" | grep -v '^Achados e danos: ' | sed -E 's/: [0-9]+ criados.*//')" \
  "saída do seed: os rótulos e a ordem do SeedItem, com os consumos por último"
for tpl in "Limpeza da UH (demo)" "Inspeção da UH (demo)" "Vistoria da UH"; do
  assert_contains "$(cat "$checklist_kt")" "name = \"$tpl\"" "código: o modelo $tpl é do ChecklistSeeder"
  assert_contains "$rot_text" "\`$tpl\`" "roteiro: cita o modelo $tpl entre crases"
done
for l in 'Modelo de checklist "Limpeza da UH (demo)": criado e publicado' 'Modelo de checklist "Inspeção da UH (demo)": criado e publicado' \
  'Modelo de checklist: criado e publicado' 'Escala: 5 turnos, 7 colaboradores, 84 entradas' \
  'Tarefas de governança: 3 avulsas criadas, 0 já existiam' 'Achados e danos: 2 criados, 0 já existiam'; do
  grep -qxF -- "$l" <<<"$seed_block" || _assert_fail "saída do seed: a linha do M6 \"$l\""
done
assert_contains "$(cat "$report_kt")" '"Achados e danos: $created criados, $kept já existiam"' "código: a linha dos achados e danos é do SeedReport"
assert_contains "$(cat "$report_kt")" '"Tarefas de governança: $created avulsas criadas, $kept já existiam"' "código: a linha das avulsas é do SeedReport"
for c in FOUND_DESCRIPTION DAMAGE_DESCRIPTION FOUND_STORAGE; do
  v="$(grep -oE "const val $c = \"[^\"]+\"" "$occ_kt" | sed -E 's/.*= "([^"]+)"/\1/')"
  [[ -n "$v" ]] || _assert_fail "li $c do OccurrenceSeeder"
  assert_contains "$rot_text" "\`$v\`" "roteiro: cita $c do seed ($v)"
done
notes="$(grep -oE 'const val DEMO_NOTES = "[^"]+"' "$hk_kt" | sed -E 's/.*= "([^"]+)"/\1/')"
assert_contains "$(step 53)" "\`$notes\`" "53: as observações da avulsa do seed ($notes)"
slot="$(grep -oE 'const val EXPECTED_ARRIVAL_SLOT = "[A-Z][0-9]+"' "$catalog_kt" | grep -oE '"[A-Z][0-9]+"' | tr -d '"')"
hh="$(grep -oE 'EXPECTED_ARRIVAL: LocalTime = LocalTime\.of\([0-9]+, [0-9]+\)' "$catalog_kt" | grep -oE '[0-9]+, [0-9]+' | awk -F', ' '{printf "%02d:%02d", $1, $2}')"
assert_eq "A2 15:00" "$slot $hh" "código: a hora prevista do seed é a da A2, às 15:00"
assert_contains "$(step 60)" "com \`$hh\`, que o seed gravou" "60: o detalhe mostra a hora do seed"
assert_contains "$(grep -E '^ +r\("A2",' "$catalog_kt")" '2, "STD"' "código: a A2 é do Hóspede Demonstração Dois (G2)"
assert_contains "$(step 60)" '`Hóspede Demonstração Dois`' "60: a reserva é a do Hóspede Demonstração Dois"
assert_contains "$(step 55)" "Faça o passo inteiro sem sair do app" "55: a inspeção se conclui na mesma sessão (PF-08)"
# Item de foto obrigatório num modelo usado pelo roteiro: o passo manda escolher a foto salva no passo 43.
vist="$(awk '/name = "Vistoria da UH"/ {on = 1} on' "$checklist_kt")"
photo_req="$(grep -A4 'ChecklistItemKind.PHOTO' <<<"$vist" | grep -m1 -oE 'required = (true|false)')"
assert_eq "required = true" "$photo_req" "código: a foto da Vistoria da UH é obrigatória"
assert_contains "$(step 56)" "clique em **Escolher foto**" "56: a foto obrigatória é escolhida"
assert_contains "$(step 56)" "\`anexo-foto-documento.png\` salvo no passo 43" "56: a foto vem do arquivo salvo no passo 43"
assert_contains "$(step 43)" "\`anexo-foto-documento.png\`" "43: o passo 43 salva a foto que o 56 usa"

# =============================================================================================================
# 5. O fechamento do dia é o último passo da demo, e o No fim manda recriar depois dele
# =============================================================================================================
n_close="$(step_with 'Clique na aba \*\*Execuções\*\* e em \*\*Fechar o dia\*\*')"
assert_eq "$((${n_sair:-1} - 1))" "${n_close:-x}" "o fechamento do dia é o último passo antes de Sair"
assert_eq "" "$(for ((n = 0; n < ${n_close:-0}; n++)); do step "$n"; done | grep -F 'Fechar o dia')" "nenhum passo antes do fechamento clica em Fechar o dia"
fim="$(step "$last_step")"
assert_contains "$fim" "Depois do fechamento do passo ${n_close:-?}, não rode o seed de novo nesta demo" "No fim: depois do fechamento, recriar em vez do seed"
assert_contains "$fim" "os relatórios \`.csv\` e \`.xlsx\` do passo 62" "No fim: os arquivos salvos do passo 62"
assert_contains "$fim" "\`status de UH: 4 criados, 16 já existiam\`" "No fim: o seed repetido conta também a 106 (passo 55) e a 204 (passo 61)"
assert_not_contains "$fim" "status de UH: 2 criados, 18 já existiam" "No fim: sem a contagem antiga do M5"
assert_contains "$fim" "os passos 11 a $((${n_sair:-1} - 1)) rodam uma vez por servidor" "No fim: os passos que rodam uma vez"

# =============================================================================================================
# 6. Rótulos e textos citados nos passos do M6 (e nos menus) existem no código do app, do design ou do core
# =============================================================================================================
m6_text="$(for ((n = 48; n < ${n_sair:-48}; n++)); do step "$n"; done)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
code_f="$tmp/code.kt"
find "$ROOT/app/src/main" "$ROOT/design/src/main" "$ROOT/core/src/main" -name '*.kt' -print0 | xargs -0 cat |
  perl -0pe 's/"\s*\+\s*\n\s*"//g' >"$code_f"
tpl='\$(\{[^}]*\}|[A-Za-z_][A-Za-z0-9_]*)'
tpl_in_code() {
  local re
  re="$(sed -E 's/[][\.*^$+?(){}|]/\\&/g' <<<"$1" | sed -E 's/R-…|R\\\$ …|…|dd\/mm\/aaaa/@T@/g')"
  re="${re//@T@/$tpl}"
  grep -qE -- "\"$re\"" "$code_f"
}
check_quotes() {
  local q p out=""
  while IFS= read -r q; do
    [[ -n "$q" ]] || continue
    p="${q:1:${#q}-2}"
    if grep -qF -- "\"$p\"" "$code_f" || tpl_in_code "$p"; then continue; fi
    if [[ "$p" != *[[:space:]]* ]] && grep -qE -- "\"([^\"]*[ (])?$p[ .$][^\"]*\"" "$code_f"; then continue; fi
    out+="$p"$'\n'
  done < <(grep -oE '"[^"]+"' <<<"$1" | sort -u)
  printf '%s' "$out"
}
check_bold() {
  local b out=""
  while IFS= read -r b; do
    [[ -n "$b" ]] || continue
    case "$b" in
      [0-9]*. | "Resultado esperado:" | "Reprovação:" | "Faça o passo inteiro sem sair do app:") continue ;;
    esac
    b="${b%:}"
    grep -qF -- "\"$b\"" "$code_f" && continue
    out+="$b"$'\n'
  done < <(grep -oE '\*\*[^*]+\*\*' <<<"$1" | tr -d '*' | sed -E 's/^([0-9]+\.[0-9]+\.).*/\1/' | sort -u)
  printf '%s' "$out"
}
assert_eq "" "$(check_quotes "$m6_text")" "todo texto entre aspas dos passos do M6 existe no código"
assert_eq "" "$(check_bold "$m6_text")" "todo rótulo em negrito dos passos do M6 é um literal do código"
(($(grep -oE '"[^"]+"' <<<"$m6_text" | sort -u | grep -c .) >= 100)) || _assert_fail "li os textos entre aspas dos passos do M6"
(($(grep -oE '\*\*[^*]+\*\*' <<<"$m6_text" | sort -u | grep -c .) >= 60)) || _assert_fail "li os negritos dos passos do M6"
# As travas mordem: um literal ou rótulo inexistente é acusado.
assert_eq "Texto inventado do roteiro" "$(check_quotes '"Texto inventado do roteiro" e "Plano do dia"' | sed '/^$/d')" "a trava de aspas acusa um literal que o código não tem"
assert_eq "Botão Inventado" "$(check_bold '**Botão Inventado** e **Sugerir**' | sed '/^$/d')" "a trava de negrito acusa um rótulo que o código não tem"
# Valores do seed vão entre crases, não entre aspas.
assert_eq "" "$(grep -oE '"(Guarda-chuva|Mancha no carpete|Avulsa de demonstração|Cama arrumada|Frigobar conferido)[^"]*"' <<<"$m6_text")" \
  "valores do seed vão entre crases nos passos do M6"

finish
