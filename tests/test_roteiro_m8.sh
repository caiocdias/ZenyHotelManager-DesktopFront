#!/usr/bin/env bash
# Roteiro do M8 (M8 E08, Task 1): docs/demo/roteiro-m8.md, a demo da leva da rodada 6 (Pix pelo provedor falso, Smart
# POS, TEF simulado, devolução Pix, garantia com cartão e simulação do expurgo), do zero e sem acumular os roteiros do
# M1 ao M5. Confere a estrutura (passos em sequência, "Resultado esperado" e "Reprovação"), a ordem das etapas, as
# ações do mock copiadas do LEIA-ME, a recriação no dia, a ausência de segredo e de dado de cartão, cada texto entre
# aspas contra app/src/main, e o pacote de demonstração (roteiro-m8.md no pacote montado com o front falso, erro sem
# o arquivo versionado, LEIA-ME e README apontando-o). Estático: sem pwsh, Docker nem Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"
source "$ROOT/tests/lib/roteiro_checks.sh"

rot="$ROOT/docs/demo/roteiro-m8.md"
leia_f="$ROOT/tools/server-env/LEIA-ME.md"
readme_f="$ROOT/README.md"
pkg_script="$ROOT/tools/server-env/package.sh"

for f in "$rot" "$leia_f" "$readme_f" "$pkg_script"; do
  if [[ ! -s "$f" ]]; then
    _assert_fail "arquivo lido pelo teste existe: ${f#"$ROOT"/}"
    finish
  fi
done

rot_text="$(cat "$rot")"
step() { rc_step "$rot" "$1"; }

# step_by_title REGEX : o texto do passo cujo título (## N. Título) casa com REGEX.
step_by_title() {
  local n
  n="$(grep -E "^## [0-9]+\. .*($1)" "$rot" | head -1 | grep -oE '^## [0-9]+' | grep -oE '[0-9]+')"
  [[ -n "$n" ]] && step "$n"
}
title_ln() { grep -nE "^## [0-9]+\. .*($1)" "$rot" | head -1 | cut -d: -f1; }

# =============================================================================================================
# 1. Travas genéricas dos roteiros (tests/lib/roteiro_checks.sh)
# =============================================================================================================
roteiro_check_seed_secrets "$rot" "$leia_f" "$readme_f"
# (roteiro_check_password_sheet é do M1: conta a janela da Governanta do passo ao vivo, que este roteiro não tem.)
assert_eq "5" "$(rc_folha_rows "$rot" | grep -c .)" "roteiro: a folha de senhas tem os 5 itens (4 senhas e o PIN)"
assert_eq "" "$(rc_folha "$rot" | grep -E '^\| [0-9] \|' | awk -F'|' '{print $4}' | grep -viE 'de 12 a 128 caracteres|de 4 a 8 dígitos')" "roteiro: cada item da folha só traz a regra, nunca um valor"
roteiro_check_folha_before_secrets "$rot"
roteiro_check_seed_order "$rot"
roteiro_check_seed_secret_values "$rot"
roteiro_check_md_refs "$rot"

# =============================================================================================================
# 2. Estrutura: passos em sequência, "Resultado esperado" em todos, "Reprovação" nos que mudam dados
# =============================================================================================================
rot_nums="$(grep -E '^## ' "$rot" | grep -oE '^## [0-9]+\.' | grep -oE '[0-9]+' | tr '\n' ' ')"
assert_eq "$(seq 0 $(($(grep -cE '^## ' "$rot") - 1)) | tr '\n' ' ')" "$rot_nums" \
  "roteiro: todo título ## é um passo numerado em sequência a partir do 0"
while IFS= read -r h; do
  [[ -n "$h" ]] || continue
  case "$h" in
    "## "[0-9]*". No fim") continue ;; # o "No fim" tem os próprios Resultados esperados por subseção
  esac
  assert_contains "$(rc_section "$rot" "$h")" "**Resultado esperado" "${h#\#\# }: tem resultado esperado"
done < <(grep -E '^## ' "$rot")

# Os passos de etapa, na ordem das verificações ao vivo do fechamento (E01, E02, E03, E04, E05, E07).
titles=('Pix pelo provedor' 'Smart POS' 'TEF' 'Devolver um Pix pelo provedor' 'Garantia com cartão' 'Expurgo')
prev=0
for t in "${titles[@]}"; do
  ln="$(title_ln "$t")"
  if [[ -z "$ln" ]]; then
    _assert_fail "roteiro tem o passo de etapa: $t"
    continue
  fi
  ((ln > prev)) || _assert_fail "roteiro: o passo '$t' está fora da ordem E01, E02, E03, E04, E05, E07"
  prev="$ln"
  assert_contains "$(step_by_title "$t")" "**Reprovação" "passo '$t': diz o que conta como Reprovação"
  assert_contains "$(step_by_title "$t")" "**Resultado esperado" "passo '$t': tem resultado esperado"
done

# O primeiro passo é a preparação e a recriação no dia (regra 5); a recriação vale só para o dia em que é feita.
assert_eq "Antes de começar" "$(sed -n 's/^## 0\. //p' "$rot")" "roteiro: o passo 0 é 'Antes de começar'"
s0="$(step 0)"
assert_contains "$s0" "A recriação vale só para o dia em que é feita" "passo 0: a recriação vale só para o dia"
assert_contains "$s0" "03:00" "passo 0: o aviso do fechamento das 03:00"
for w in 'roteiro-m8.md' 'roteiro-m5.md' 'LEIA-ME.md' 'VERSAO.txt' 'compose.override.yaml' 'gen-env.sh' '.env.example' \
  'server-pin.properties' 'zeny-server-images.tar'; do
  assert_contains "$s0" "$w" "passo 0: lista $w"
done
for d in app fake-psp images server; do
  assert_contains "$s0" "\`$d\`" "passo 0: lista a pasta $d"
done

# A recriação: down -v, depois (no mesmo roteiro) docker load, o .env, o up -d --pull never e o seed.
code="$(rc_ps_code_any "$rot")"
assert_contains "$code" 'docker compose -p zeny-front down -v' "roteiro: down -v pelo nome do projeto"
assert_contains "$code" '$env:COMPOSE_PROFILES = $null' "roteiro: zera COMPOSE_PROFILES"
assert_contains "$code" 'docker load -i images\zeny-server-images.tar' "roteiro: docker load das imagens"
assert_contains "$code" '--env-file .env up -d --pull never' "roteiro: up -d --pull never depois do docker load"
assert_contains "$code" 'java -jar app\demo-seed.jar --server http://localhost:8088 --admin-login admin' "roteiro: roda o seed"
assert_contains "$code" '"-Dzeny.tef.simulator=true"' "roteiro: abre o app com o simulador do TEF"
assert_contains "$code" '"-Dzeny.devShell=true"' "roteiro: abre o app no modo da demo"
assert_eq "" "$(grep -nE -e '-p zeny( |$|`)' "$rot")" "roteiro: nunca o projeto zeny (só zeny-front)"
assert_eq "" "$(grep -nE '(^|[^.A-Za-z0-9_-])curl([[:space:]]|$)' <<<"$code")" "roteiro: bloco PowerShell sem curl (alias), só curl.exe"
codeln() { rc_ps_code_n "$rot" | grep -F -- "$1" | head -1 | cut -f1; }
ln_down="$(codeln 'docker compose -p zeny-front down -v')"
ln_load="$(codeln 'docker load -i images')"
ln_up="$(codeln '--env-file .env up -d --pull never')"
ln_seed="$(codeln 'java -jar app\demo-seed.jar')"
ln_comp="$(codeln '$env:COMPOSE_PROFILES = $null')"
if [[ -n "$ln_down" && -n "$ln_load" && -n "$ln_up" && -n "$ln_seed" && -n "$ln_comp" ]]; then
  ((ln_down < ln_load && ln_load < ln_up && ln_up < ln_seed)) ||
    _assert_fail "roteiro: ordem down -v, docker load, up -d --pull never, seed"
  ((ln_comp < ln_up)) || _assert_fail "roteiro: COMPOSE_PROFILES zerado antes do up -d"
else
  _assert_fail "roteiro: tem down -v, docker load, up -d --pull never, seed e COMPOSE_PROFILES"
fi
# gen-env.sh --force só depois de um down -v: nenhum bloco o usa sem um down -v antes na mesma seção.
while IFS=: read -r ln _; do
  [[ -n "$ln" ]] || continue
  sec="$(awk -v n="$ln" 'NR <= n && /^(##|###) / {h = $0} END {print h}' "$rot")"
  assert_contains "$(rc_section "$rot" "$sec")" "down -v" "roteiro: gen-env.sh --force (linha $ln) só depois de um down -v na mesma seção"
done < <(grep -nF 'gen-env.sh --force' "$rot" | grep -vE '^[0-9]+:(Nunca|\*\*Nunca)' | grep -E '^[0-9]+:(sh|bash|docker|\.\\)' || true)

# "Erros comuns" e "Recomeçar do zero"; o seed de novo não desfaz o que a demo fez.
assert_contains "$rot_text" "### Erros comuns" "roteiro: tem 'Erros comuns'"
assert_contains "$rot_text" "### Recomeçar do zero" "roteiro: tem 'Recomeçar do zero'"
assert_contains "$rot_text" "### Rodar o seed de novo depois da demo" "roteiro: diz o que o seed de novo faz"
assert_contains "$rot_text" "não desfaz" "roteiro: o seed rodado de novo não desfaz o que a demo fez"

# =============================================================================================================
# 3. Ações do mock: copiadas do LEIA-ME §6 (projeto zeny-front, arquivos do pacote), e a espera de até ~40 s
# =============================================================================================================
mock_pre='docker compose -p zeny-front -f server/docker/compose.yaml -f compose.override.yaml --env-file .env --profile zeny-front-acoes run --rm fake-psp-acao'
for a in 'listar' 'aprovar pix' 'aprovar terminal' 'recusar terminal' 'aprovar devolucao' 'recusar devolucao'; do
  assert_eq "1" "$(grep -cxF -- "$mock_pre $a" "$rot" | grep -q '^[1-9]' && echo 1 || echo 0)" \
    "roteiro: a ação do mock '$a' está numa linha só, igual à do roteiro de operação"
  assert_eq "1" "$(grep -cxF -- "$mock_pre $a" "$leia_f" | grep -q '^[1-9]' && echo 1 || echo 0)" \
    "LEIA-ME §6 tem a ação do mock '$a' (a fonte da cópia)"
done
for t in 'Pix pelo provedor' 'Smart POS' 'Devolver um Pix pelo provedor'; do
  assert_contains "$(step_by_title "$t")" "até cerca de 40 segundos" "passo '$t': diz quanto esperar depois da ação do mock"
done
assert_contains "$(step_by_title 'TEF')" "sem ação do mock" "passo do TEF: diz que o simulador decide, sem ação do mock"

# Perfil de cada passo: a Recepcionista nos passos de cobrança e de garantia, o Gerente na aprovação e no expurgo.
assert_contains "$(step_by_title 'Devolver um Pix pelo provedor')" "gerente" "passo da devolução: a aprovação é do Gerente"
assert_contains "$(step_by_title 'Expurgo')" "Gerente" "passo do expurgo: é o Gerente"

# O pacote de produção não leva o mock nem o simulador.
assert_contains "$rot_text" "pacote de produção" "roteiro: diz que o pacote de produção não leva o mock nem o simulador"

# =============================================================================================================
# 4. Sem segredo e sem dado de cartão (ADR 0017)
# =============================================================================================================
assert_eq "" "$(grep -nE '(^|[^0-9])[0-9]{13,19}([^0-9]|$)' "$rot")" "roteiro: nenhuma sequência de 13 a 19 dígitos (número de cartão)"
assert_eq "" "$(grep -niE '(digite|informe|cole|preencha|escaneie)[^.]*(número do cartão|número de cartão|cvv|cvc|código de segurança)' "$rot")" \
  "roteiro: nenhum passo pede número de cartão ou CVV"
assert_eq "" "$(grep -nE 'tok_[A-Za-z0-9]|NSU[[:space:]]*[:=]|[Aa]utorização[[:space:]]*[:=]' "$rot")" "roteiro: sem token, NSU nem autorização"
assert_eq "" "$(grep -niE '(senha|password|pin)[[:space:]]*(:|=)[[:space:]]*[^<[:space:]*`]' "$rot" | grep -vE 'Senha (atual|nova) do administrador|Senha do|PIN do Gerente|item [0-9]')" \
  "roteiro: nenhuma senha ou PIN atribuída a um valor"
assert_eq "" "$(grep -niE '(senha|password|pin)[^.|]{0,40}[:=][[:space:]]*[A-Za-z0-9!@#%&*_-]{6,}' "$rot" | grep -viE 'ZENY_[A-Z_]*(PASSWORD|PIN)[A-Z_]*[=:][[:space:]]*<|Read-Host -AsSecureString')" \
  "roteiro: nenhuma senha ou PIN escrita depois de 'senha:' ou 'PIN:'"
assert_eq "" "$(grep -nE 'Select-String.*ZENY_.*(SECRET|KEY|TOKEN)' "$rot")" "roteiro: não mostra segredo do .env além da senha inicial do administrador"

# =============================================================================================================
# 5. Cada texto entre aspas dos passos do app (do 6 ao anterior ao "No fim") existe em app/src/main (ou em design/src/main, onde moram os diálogos comuns)
# =============================================================================================================
quotes="$(awk '
  /^```/ {fence = !fence; next}
  fence {next}
  /^## [0-9]+\. / {n = $2; sub(/\.$/, "", n); on = (n + 0 >= 6)}
  /^## [0-9]+\. No fim/ {on = 0}
  on {print}
' "$rot" | sed -E 's/`[^`]*`//g' | grep -oE '"[^"]+"' | sort -u)"
# Os rótulos em negrito (**Remover**, **Pedir Pix**…) também são texto da tela, salvo os de estrutura do roteiro
# (termina em ":" ou ".", como "Resultado esperado:" e "Perfil: Gerente.") e as duas ênfases do texto corrido.
bolds="$(awk '
  /^```/ {fence = !fence; next}
  fence {next}
  /^## [0-9]+\. / {n = $2; sub(/\.$/, "", n); on = (n + 0 >= 6)}
  /^## [0-9]+\. No fim/ {on = 0}
  on {print}
' "$rot" | sed -E 's/`[^`]*`//g' | grep -oE '\*\*[^*]+\*\*' | sed -E 's/^\*\*(.*)\*\*$/"\1"/' |
  grep -vE '[:.]"$|^"(segundo PowerShell|não)"$' | sort -u)"
quotes="$(printf '%s\n%s\n' "$quotes" "$bolds" | sort -u)"
nq=0
while IFS= read -r q; do
  [[ -n "$q" ]] || continue
  nq=$((nq + 1))
  txt="${q#\"}"
  txt="${txt%\"}"
  if ! grep -rqF -- "$txt" "$ROOT/app/src/main" "$ROOT/design/src/main"; then
    _assert_fail "texto entre aspas do roteiro não existe em app/src/main nem em design/src/main: $q"
  fi
done <<<"$quotes"
((nq >= 40)) || _assert_fail "roteiro: ao menos 40 textos entre aspas conferidos nos passos do app (achou $nq)"

# =============================================================================================================
# 6. O pacote de demonstração leva o roteiro do M8 (front falso) e a documentação o aponta
# =============================================================================================================
assert_contains "$(grep -E '^roteiro_m8=' "$pkg_script")" '"$root/docs/demo/roteiro-m8.md"' "package.sh: define o roteiro do M8"
assert_contains "$(grep -E '^require_artifact ' "$pkg_script")" 'docs/demo/roteiro-m8.md' "package.sh: exige o roteiro do M8"
assert_contains "$(cat "$pkg_script")" '"$pkg/roteiro-m8.md"' "package.sh: copia o roteiro do M8 para o pacote"

tmp="$(mktemp -d)"
trap 'chmod -R u+rwX "$tmp" 2>/dev/null; rm -rf "$tmp"' EXIT
make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"
unset ZENY_FRONT_ENV_FILE ZENY_HTTP_ADDRESS ZENY_HTTP_PORT STUB_IMAGE_PRESENT STUB_DOCKER_EXIT \
  COMPOSE_PROJECT_NAME COMPOSE_FILE COMPOSE_PROFILES
front="$tmp/front"
make_fake_front "$front"
write_fake_pin "$front" "$srv" "$FAKE_C1"
_fgit "$front" add -A >/dev/null
_fgit "$front" commit -q --allow-empty -m "pin"
make_fake_jars "$front"
pkg="$front/build/demo-package"
pkg_sh() { timeout 60 bash "$front/tools/server-env/package.sh"; }

# Sem o roteiro-m8.md versionado: sai com erro claro e não monta o pacote.
rm -f -- "$front/docs/demo/roteiro-m8.md"
assert_exit 1 "sem roteiro-m8.md versionado, o package.sh sai com 1" -- pkg_sh
assert_contains "$ASSERT_OUT" "docs/demo/roteiro-m8.md" "sem roteiro-m8.md: a mensagem cita o arquivo"
assert_eq "0" "$([[ -e "$pkg" ]] && echo 1 || echo 0)" "sem roteiro-m8.md: nenhum pacote montado"

# Com o roteiro (o real, byte a byte): o pacote o leva, junto com o roteiro do M5.
cp -- "$rot" "$front/docs/demo/roteiro-m8.md"
assert_exit 0 "com o roteiro-m8.md, o package.sh sai com 0" -- pkg_sh
assert_file "$pkg/roteiro-m8.md" "o pacote tem roteiro-m8.md"
assert_file "$pkg/roteiro-m5.md" "o pacote segue levando o roteiro-m5.md"
assert_eq "1" "$(cmp -s -- "$rot" "$pkg/roteiro-m8.md" && echo 1 || echo 0)" "o roteiro-m8.md do pacote é o versionado, byte a byte"
assert_eq "" "$(find "$pkg" \( -name '.env' -o -name '*.env' \) -print)" "o pacote não leva .env"

# O pacote de demonstração é o único que leva o roteiro: o de produção não muda (nenhum roteiro-m8 nele).
assert_eq "" "$(grep -rn 'roteiro-m8' "$ROOT/tools/prod-package" 2>/dev/null)" "o pacote de produção não cita o roteiro-m8"

# LEIA-ME (linha 5 e a lista dos roteiros) e README apontam o roteiro do M8 como o da leva atual.
leia_head="$(sed -n 1,8p "$leia_f")"
assert_contains "$leia_head" 'siga `roteiro-m8.md` do início ao fim' "LEIA-ME: no topo, manda seguir o roteiro do M8"
assert_contains "$leia_head" '`roteiro-m5.md`' "LEIA-ME: no topo, o roteiro-m5.md segue citado"
assert_contains "$leia_head" 'M1 ao M5' "LEIA-ME: no topo, o roteiro-m5.md é a demo acumulada do M1 ao M5"
assert_contains "$(grep -F 'Os roteiros da demo estão nesta pasta' "$leia_f")" '`roteiro-m8.md` (o atual' "LEIA-ME: a lista põe o roteiro-m8.md como o atual"
assert_contains "$(cat "$pkg/LEIA-ME.md")" '`roteiro-m8.md`' "o LEIA-ME do pacote cita o roteiro-m8.md"
readme_text="$(cat "$readme_f")"
assert_contains "$readme_text" "(docs/demo/roteiro-m8.md)" "README: liga o roteiro do M8"
assert_contains "$(grep -F 'docs/demo/roteiro-m8.md' "$readme_f")" "vai no pacote como \`roteiro-m8.md\`" "README: diz que o roteiro do M8 vai no pacote"
assert_contains "$(grep -F 'docs/demo/roteiro-m5.md' "$readme_f")" "M1 ao M5" "README: o roteiro do M5 é a demo acumulada do M1 ao M5"

finish
