#!/usr/bin/env bash
# Atualização do hotel (M8 E08, Task 2): docs/implantacao/atualizacao-m8.md. Confere as condições (o commit do pin, o
# resultado da conferência contra a tag do servidor e a data), cada código de permissão citado contra api/openapi.yaml,
# os cinco itens exigidos, a ausência de senha, token e segredo, e as remissões a partir do roteiro-m8.md e do README.
# Estático: sem Docker, Gradle nem acesso ao servidor.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

doc="$ROOT/docs/implantacao/atualizacao-m8.md"
rot="$ROOT/docs/demo/roteiro-m8.md"
readme="$ROOT/README.md"
pin_f="$ROOT/api/server-pin.properties"
spec="$ROOT/api/openapi.yaml"

for f in "$doc" "$rot" "$readme" "$pin_f" "$spec"; do
  if [[ ! -s "$f" ]]; then
    _assert_fail "arquivo lido pelo teste existe: ${f#"$ROOT"/}"
    finish
  fi
done

text="$(cat "$doc")"
pin="$(sed -n 's/^commit=//p' "$pin_f")"
pin12="${pin:0:12}"

# 1. Condições: o commit do pin (12 caracteres), a tag, a conferência e a data.
assert_contains "$text" "\`$pin12\`" "a condição cita o commit do pin ($pin12) de api/server-pin.properties"
mapfile -t commits < <(grep -oE '`[0-9a-f]{12}`' "$doc" | tr -d '`' | sort -u)
for c in "${commits[@]}"; do
  [[ "$c" == "c942a356df5f" ]] && continue
  if [[ "$pin" != "$c"* ]]; then
    _assert_fail "todo commit citado é o pin, ou o pin anterior c942a356df5f: $c"
  fi
done
assert_contains "$text" "inauguracao-2026-12-03" "a condição cita a tag do servidor"
assert_contains "$text" "merge-base --is-ancestor $pin12 inauguracao-2026-12-03" "o documento traz o comando da conferência"
assert_contains "$text" "2026-12-02" "o documento traz a data da conferência"
if ! grep -qiE 'resultado[^.]*(dentro|já está|ainda não está|não está)' "$doc"; then
  _assert_fail "o documento diz o resultado da conferência (dentro da tag ou não)"
fi

# 2. Permissões: as cinco da tabela, cada código citado existe no contrato, e cada uma é dita nova ou já existente.
for p in billing.payments.receive billing.payments.refund reservations.reservations.read \
  reservations.reservations.manage guests.purge.simulate; do
  assert_contains "$text" "\`$p\`" "a tabela de permissões cita $p"
  line="$(grep -F "\`$p\`" "$doc" | grep -E '^\|' | head -1)"
  if [[ "$line" != *"Nova"* && "$line" != *"Já existia"* ]]; then
    _assert_fail "a linha de $p diz se a permissão é nova ou já existia" "$line"
  fi
done
mapfile -t perms < <(grep -oE '`[a-z]+\.[a-z]+\.[a-z]+`' "$doc" | tr -d '`' | sort -u)
if ((${#perms[@]} < 5)); then _assert_fail "o documento cita ao menos 5 códigos de permissão (achou ${#perms[@]})"; fi
for p in "${perms[@]}"; do
  if ! grep -qF "$p" "$spec"; then _assert_fail "o código de permissão citado existe em api/openapi.yaml: $p"; fi
done
# A única nova é a da simulação do expurgo.
assert_contains "$(grep -F '`guests.purge.simulate`' "$doc" | grep -E '^\|' | head -1)" "Nova" "guests.purge.simulate é nova"

# 3 a 5. Os itens: sem fornecedor, com fornecedor, pacote de produção e implantação.
for h in "Sem fornecedor" "Com fornecedor" "Pacote de produção"; do
  if ! grep -qE "^#+ .*$h" "$doc"; then _assert_fail "o documento tem a seção \"$h\""; fi
done
for e in E01 E02 E03 E04 E05 E06 E07; do
  assert_contains "$text" "$e" "o documento cita a etapa $e"
done
assert_contains "$text" "D1" "a E06 aparece bloqueada pela escolha do fornecedor (D1)"
assert_contains "$text" "tests/test_prod_package_fake_psp.sh" "cita a trava do provedor falso no pacote de produção"
assert_contains "$text" "tests/test_prod_package_tef.sh" "cita a trava do TEF no pacote de produção"
assert_contains "$text" "Smart POS" "o que só aparece com fornecedor cita o Smart POS"
assert_contains "$text" "TEF" "o que só aparece com fornecedor cita o TEF"
assert_contains "$text" "Garantia com cartão" "cita a garantia com cartão"
assert_contains "$text" "Expurgo de dados sensíveis" "cita a simulação do expurgo"
assert_contains "$text" "fica com o usuário" "diz que a implantação fica com o usuário"

# Segredos: nada atribuído, nenhum token, nenhuma variável do seed com valor.
if grep -qiE '(senha|password|pin|token|secret|segredo)[a-z_]*[[:space:]]*[:=][[:space:]]*[^[:space:]`]{4,}' "$doc"; then
  _assert_fail "o documento não atribui senha, PIN, token nem segredo"
fi
if grep -qE 'ZENY_[A-Z_]+=[^[:space:]]' "$doc"; then _assert_fail "o documento não atribui variável ZENY_*"; fi
if grep -qE '(ghp_|sk-[A-Za-z0-9]{8}|eyJ[A-Za-z0-9]{10})' "$doc"; then _assert_fail "o documento não traz token"; fi
if grep -q '\.superpowers' "$doc"; then _assert_fail "o documento não cita o workspace .superpowers"; fi

# Leva da rodada 7 (M8 E16): as duas levas, as etapas E09 a E15, a permissão da aba "Pré-autorizações", a tag do
# servidor ainda sem o pin e o que só aparece com fornecedor.
assert_contains "$(head -1 "$doc")" "rodadas 6 e 7" "título: as duas levas (rodadas 6 e 7)"
for e in E09 E10 E11 E12 E13 E14 E15; do
  assert_contains "$text" "**$e" "o documento diz o que a $e muda sem fornecedor"
done
assert_contains "$text" "\`payments.integration.manage\`" "a tabela cita payments.integration.manage (aba Pré-autorizações)"
assert_contains "$(grep -F '`payments.integration.manage`' "$doc" | grep -E '^\|' | head -1)" "Já existia" "payments.integration.manage já existia"
assert_contains "$(grep -F '`billing.payments.receive`' "$doc" | grep -E '^\|' | head -1)" "caução" "billing.payments.receive serve também à caução no terminal"
for w in "Cauções integradas" "Caução no terminal" "Acerto da caução" "Pré-autorizações" "Devolver pelo provedor" "2026-12-03"; do
  assert_contains "$text" "$w" "o documento cita $w"
done
assert_contains "$text" "Reembolsar" "o documento diz que o Reembolsar manual sai das vendas integradas"
if ! grep -qiE 'sem caução integrada[^.]*check-out[^.]*(igual|como antes)|check-out[^.]*(igual|como antes)[^.]*sem caução integrada' "$doc"; then
  _assert_fail "o documento diz que, sem caução integrada nem Pix integrado, o check-out fica igual"
fi

# Remissões: o fim do roteiro-m8.md e o README apontam o documento.
# Sem a extensão: o roteiro só pode citar LEIA-ME.md e roteiro-mN.md (roteiro_check_md_refs).
assert_contains "$(tail -n 12 "$rot")" "docs/implantacao/atualizacao-m8\`" "o fim do roteiro-m8.md remete à atualização do hotel"
assert_contains "$(cat "$readme")" "docs/implantacao/atualizacao-m8.md" "o README remete à atualização do hotel"

finish
