#!/usr/bin/env bash
# Roteiro do M8, leva da rodada 7 (M8 E16): docs/demo/roteiro-m8.md ganha a caução Smart POS e TEF na conta (E10 e
# E11), o estorno de cartão (E14), a caução no check-in e no walk-in (E12), o acerto antes do check-out (E13) e os
# pedidos ao provedor das pré-autorizações na Gestão (E15). Confere a ordem dos passos (a da verificação ao vivo), a
# ação do mock de cada passo (copiada do LEIA-ME §6), nenhuma ação nos passos do TEF, a falha armada antes do pedido
# que falha, o perfil de cada passo e as correções da leva 6 que a leva 7 mudou. Estático: sem pwsh, Docker nem Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

rot="$ROOT/docs/demo/roteiro-m8.md"
leia_f="$ROOT/tools/server-env/LEIA-ME.md"
for f in "$rot" "$leia_f"; do
  if [[ ! -s "$f" ]]; then
    _assert_fail "arquivo lido pelo teste existe: ${f#"$ROOT"/}"
    finish
  fi
done

# num REGEX : o número do primeiro passo (## N. Título) cujo título casa com REGEX.
num() { grep -E "^## [0-9]+\. .*($1)" "$rot" | head -1 | grep -oE '^## [0-9]+' | grep -oE '[0-9]+'; }
# sec N : o texto do passo N, até o próximo "## ".
sec() { awk -v n="$1" '$0 ~ "^## " n "\\. " {on = 1; next} /^## / {on = 0} on' "$rot"; }
# acoes TEXTO : as ações do mock do texto, sem repetição, em ordem alfabética, separadas por vírgula.
acoes() { grep -E '^docker .*fake-psp-acao ' <<<"$1" | sed -E 's/.*fake-psp-acao //' | sort -u | tr '\n' ',' || true; }

# 1. Título e introdução falam das duas levas.
assert_contains "$(head -1 "$rot")" "rodadas 6 e 7" "título: as duas levas (rodadas 6 e 7)"
intro="$(sed -n '2,/^## 0\./p' "$rot")"
for w in "caução" "check-in" "acerto" "estorno" "Pré-autorizações"; do
  assert_contains "$intro" "$w" "introdução: cita $w"
done

# 2. Os passos da leva 7, depois da garantia (E05) e na ordem da verificação ao vivo: E10, E11, E14, E12, E13; a E15
# depois do expurgo (E07), já como Gerente.
declare -A n
n[E05]="$(num 'Garantia com cartão')"
n[E10]="$(num 'Caução no terminal Smart POS')"
n[E11]="$(num 'Caução TEF')"
n[E14]="$(num 'venda de cartão')"
n[E12]="$(num 'check-in e no walk-in')"
n[E13]="$(num 'Acerto da caução')"
n[GER]="$(num 'Entrar como Gerente')"
n[E07]="$(num 'Expurgo')"
n[E15]="$(num 'Pré-autorizações')"
n[FIM]="$(num 'No fim')"
prev=0
for k in E05 E10 E11 E14 E12 E13 GER E07 E15 FIM; do
  if [[ -z "${n[$k]}" ]]; then
    _assert_fail "roteiro tem o passo $k"
    continue
  fi
  ((n[$k] > prev)) || _assert_fail "roteiro: o passo $k (${n[$k]}) está fora da ordem E05, E10, E11, E14, E12, E13, Gerente, E07, E15, No fim"
  prev="${n[$k]}"
done
for k in E10 E11 E14 E12 E13 E15; do
  [[ -n "${n[$k]}" ]] || continue
  s="$(sec "${n[$k]}")"
  assert_contains "$s" "**Resultado esperado" "passo $k: tem resultado esperado"
  assert_contains "$s" "**Reprovação" "passo $k: diz o que conta como Reprovação"
done
for k in E10 E11 E14 E12 E13 E15; do
  [[ -n "${n[$k]}" ]] || continue
  assert_contains "$(grep -E "^## ${n[$k]}\. " "$rot")" "($k)" "o título do passo ${n[$k]} cita a $k"
done

# 3. A ação do mock de cada passo; nenhuma no passo do TEF; cada linha igual à do LEIA-ME §6.
[[ -n "${n[E10]}" ]] && assert_eq "aprovar captura,aprovar liberacao,aprovar preautorizacao,falhar preautorizacao,recusar preautorizacao," \
  "$(acoes "$(sec "${n[E10]}")")" "passo E10: pré-autorização aprovada e recusada, captura, liberação e a falha armada"
[[ -n "${n[E11]}" ]] && assert_eq "" "$(acoes "$(sec "${n[E11]}")")" "passo E11 (TEF): nenhuma ação do mock, só o simulador"
[[ -n "${n[E14]}" ]] && assert_eq "aprovar estorno,recusar estorno," "$(acoes "$(sec "${n[E14]}")")" "passo E14: estorno recusado e aprovado"
[[ -n "${n[E12]}" ]] && assert_eq "aprovar preautorizacao," "$(acoes "$(sec "${n[E12]}")")" "passo E12: a caução do check-in aprovada pelo mock"
[[ -n "${n[E13]}" ]] && assert_eq "aprovar captura,aprovar liberacao,aprovar preautorizacao,listar," "$(acoes "$(sec "${n[E13]}")")" "passo E13: caução, captura e liberação do acerto"
[[ -n "${n[E15]}" ]] && assert_eq "listar,recusar preautorizacao," "$(acoes "$(sec "${n[E15]}")")" "passo E15: lista e recusa a caução reenviada no fim"
# O acerto só pede liberação de uma caução que não foi capturada (FolioDepositSettlementRules.plan no servidor): com
# uma caução só, não há liberação. O passo da E13 pede duas cauções, cada uma maior que o saldo.
[[ -n "${n[E13]}" ]] && assert_contains "$(sec "${n[E13]}")" "duas cauções" "passo E13: duas cauções, uma capturada e outra liberada"
if [[ -n "${n[E13]}" ]]; then
  (($(grep -oF '2000,00' <<<"$(sec "${n[E13]}")" | wc -l) >= 2)) || _assert_fail "passo E13: as duas cauções são de R\$ 2.000,00 (cada uma maior que o saldo)"
fi
for k in E11 E14 E12; do
  [[ -n "${n[$k]}" ]] && assert_contains "$(sec "${n[$k]}")" "Simulador do terminal TEF" "passo $k: usa o simulador do TEF"
done
while IFS= read -r l; do
  grep -qxF -- "$l" "$leia_f" || _assert_fail "linha de ação do mock do roteiro não está no LEIA-ME §6: $l"
done < <(grep -E '^docker .*fake-psp-acao' "$rot")
for k in E10 E14 E12 E13; do
  [[ -n "${n[$k]}" ]] || continue
  assert_contains "$(sec "${n[$k]}")" "até cerca de 40 segundos" "passo $k: diz quanto esperar depois da ação do mock"
done

# 4. A falha armada vem antes do pedido que falha, e o passo da Gestão volta a ela.
if [[ -n "${n[E10]}" ]]; then
  s10="$(sec "${n[E10]}")"
  lf="$(grep -nF 'fake-psp-acao falhar preautorizacao' <<<"$s10" | head -1 | cut -d: -f1)"
  lp="$(grep -nE 'Pedir' <<<"$s10" | awk -F: -v f="${lf:-0}" '$1 > f {print $1; exit}')"
  [[ -n "$lf" && -n "$lp" ]] || _assert_fail "passo E10: a falha é armada e depois a caução é pedida"
  assert_contains "$s10" "duas vezes" "passo E10: a falha é armada duas vezes (uma para Reenviar, outra para Encerrar)"
fi
[[ -n "${n[E15]}" ]] && for w in '"Falhou"' '**Reenviar**' '**Encerrar**' '"Encerrado"' '"Pré-autorização no terminal"'; do
  assert_contains "$(sec "${n[E15]}")" "$w" "passo E15: $w"
done

# 5. Perfis: a Recepcionista da E10 à E13, com a aprovação do Gerente no estorno; o Gerente na E15.
for k in E10 E11 E14 E12 E13; do
  [[ -n "${n[$k]}" ]] && assert_contains "$(sec "${n[$k]}")" "**Perfil: Recepcionista" "passo $k: perfil Recepcionista"
done
[[ -n "${n[E14]}" ]] && assert_contains "$(sec "${n[E14]}")" '`gerente`' "passo E14: a aprovação é do gerente"
[[ -n "${n[E15]}" ]] && assert_contains "$(sec "${n[E15]}")" "**Perfil: Gerente" "passo E15: perfil Gerente"
[[ -n "${n[E13]}" ]] && assert_contains "$(sec "${n[E13]}")" "**Concluir check-out**" "passo E13: conclui o check-out"
[[ -n "${n[E13]}" ]] && assert_contains "$(sec "${n[E13]}")" "**Acertar a caução**" "passo E13: acerta a caução"

# 6. Correções da leva 6 que a leva 7 mudou: o listar tem sete listas; "Devolver pelo provedor" também nos cartões.
s9="$(sec "$(num 'Pix pelo provedor')")"
assert_contains "$s9" "sete listas" "passo do Pix: o listar mostra sete listas"
assert_not_contains "$s9" "três listas" "passo do Pix: não fala mais em três listas"
assert_not_contains "$(cat "$rot")" "nas linhas dos cartões ele não aparece" "o roteiro não diz mais que os cartões não têm 'Devolver pelo provedor'"
assert_not_contains "$(cat "$rot")" "o botão aparece nas linhas dos cartões" "a reprovação da devolução Pix não conta o botão nos cartões"

# 7. Erros comuns cobrem a leva 7.
erros="$(awk '/^### Erros comuns/ {on = 1; next} /^#/ {on = 0} on' "$rot")"
for w in "Caução no terminal" "Caução TEF" "Pré-autorizações" "Acertar a caução"; do
  assert_contains "$erros" "$w" "Erros comuns: cita $w"
done

finish
