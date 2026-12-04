#!/usr/bin/env bash
# Testes adversariais da M8 E08 (testador de etapa, sobre o diff inteiro): complementam test_roteiro_m8.sh e
# test_atualizacao_m8.sh sem os alterar. Cobrem: a ação do mock no passo do tipo certo (pix, terminal, devolucao) e
# nenhuma no passo do TEF; cada linha de ação do roteiro copiada do LEIA-ME; rótulo em negrito do roteiro existente
# no app; dado pessoal (CPF, e-mail, telefone) e dado de cartão nos dois documentos; nenhuma senha em linha do
# PowerShell; permissão citada nos dois documentos existente em api/openapi.yaml; commit citado igual ao do pin; o
# pacote de produção sem o provedor falso nem o simulador do TEF. Estático: sem Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

rot="$ROOT/docs/demo/roteiro-m8.md"
doc="$ROOT/docs/implantacao/atualizacao-m8.md"
leia_f="$ROOT/tools/server-env/LEIA-ME.md"
spec="$ROOT/api/openapi.yaml"
pin_f="$ROOT/api/server-pin.properties"
for f in "$rot" "$doc" "$leia_f" "$spec" "$pin_f"; do
  if [[ ! -s "$f" ]]; then
    _assert_fail "arquivo lido pelo teste existe: ${f#"$ROOT"/}"
    finish
  fi
done

# sec N : o texto do passo "## N. ..." do roteiro, até o próximo "## ".
sec() { awk -v n="$1" '$0 ~ "^## " n "\\. " {on = 1; next} /^## / {on = 0} on' "$rot"; }
acoes() { grep -E 'fake-psp-acao ' <<<"$1" | sed -E 's/.*fake-psp-acao //' | sort | tr '\n' ',' || true; }

# 1. A ação do mock em cada passo: Pix no 9, terminal no 10, devolução no 12; nenhuma nos passos sem provedor nem
# no TEF (15). Os passos da leva da rodada 7 com ação (14, 16, 17, 18 e 21) são conferidos em test_roteiro_m8_rodada7.sh.
assert_eq "aprovar pix,listar," "$(acoes "$(sec 9)")" "passo 9 (Pix): só as ações listar e aprovar pix"
assert_eq "aprovar terminal,recusar terminal," "$(acoes "$(sec 10)")" "passo 10 (Smart POS): só as ações aprovar e recusar terminal"
assert_eq "aprovar devolucao,recusar devolucao," "$(acoes "$(sec 12)")" "passo 12 (devolução): só as ações aprovar e recusar devolucao"
for n in 0 1 2 3 4 5 6 7 8 11 13 15 19 20 22 23; do
  assert_eq "" "$(acoes "$(sec "$n")")" "passo $n não roda ação do mock (o TEF é do simulador; os demais não têm provedor)"
done

# 2. Toda linha de ação do mock do roteiro existe, idêntica, no LEIA-ME §6, no projeto zeny-front.
n_acoes=0
while IFS= read -r l; do
  n_acoes=$((n_acoes + 1))
  grep -qxF -- "$l" "$leia_f" || _assert_fail "linha de ação do mock do roteiro não está no LEIA-ME: $l"
  case "$l" in
    *"-p zeny-front "*"--profile zeny-front-acoes"*) ;;
    *) _assert_fail "ação do mock fora do projeto zeny-front e do profile zeny-front-acoes: $l" ;;
  esac
done < <(grep -E '^docker .*fake-psp-acao' "$rot")
assert_eq "20" "$n_acoes" "roteiro: 20 linhas de ação do mock (6 da leva da rodada 6 e 14 da rodada 7)"
assert_eq "" "$(grep -nE '^(aprovar|recusar|listar)( |$)' "$rot")" "roteiro: nenhuma ação do mock sem o docker compose na frente"

# 3. Rótulos em negrito (botões e seções) dos passos do app existem em app/src/main ou design/src/main.
miss=0
while IFS= read -r t; do
  t="${t%:}"
  [[ -n "$t" ]] || continue
  grep -rqF -- "$t" "$ROOT/app/src/main" "$ROOT/design/src/main" || {
    miss=$((miss + 1))
    _assert_fail "rótulo em negrito do roteiro não existe no app: $t"
  }
done < <(awk '/^```/ {f = !f; next} f {next} /^## ([7-9]|1[0-9]|2[0-2])\. / {on = 1; next} /^## / {on = 0} on' "$rot" |
  grep -oE '\*\*[^*]+\*\*' | tr -d '*' | grep -vE '^(Resultado esperado|Reprovação|Nunca|Quanto esperar|Perfil: .*|[0-9]+\.[0-9]+\. )' | sort -u)
assert_eq "0" "$miss" "roteiro: todo rótulo em negrito dos passos do app existe no código"

# 4. Dado pessoal e dado de cartão, nos dois documentos.
for f in "$rot" "$doc"; do
  b="${f#"$ROOT"/}"
  assert_eq "" "$(grep -nE '[0-9]{3}\.[0-9]{3}\.[0-9]{3}-[0-9]{2}|[0-9]{2}\.[0-9]{3}\.[0-9]{3}/[0-9]{4}-[0-9]{2}' "$f")" "$b: sem CPF nem CNPJ"
  assert_eq "" "$(grep -nE '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[a-z]{2,}' "$f")" "$b: sem e-mail"
  assert_eq "" "$(grep -nE '\(?[0-9]{2}\)? ?9?[0-9]{4}-[0-9]{4}' "$f")" "$b: sem telefone"
  assert_eq "" "$(grep -nE '(^|[^0-9])[0-9]{13,19}([^0-9]|$)' "$f")" "$b: sem sequência de 13 a 19 dígitos (cartão)"
  assert_eq "" "$(grep -nE '[0-9]{4}[ -][0-9]{4}[ -][0-9]{4}[ -][0-9]{1,4}' "$f")" "$b: sem número de cartão com separador"
  assert_eq "" "$(grep -nE 'tok_[A-Za-z0-9]|pm_[A-Za-z0-9]{6}|Bearer [A-Za-z0-9]|eyJ[A-Za-z0-9]{10}|BEGIN [A-Z ]*KEY' "$f")" "$b: sem token do provedor, bearer, JWT nem chave"
  assert_eq "" "$(grep -niE '(cvv|cvc|código de segurança)[^.]{0,30}[:=][[:space:]]*[0-9]{3,4}' "$f")" "$b: sem valor de CVV"
done
assert_eq "" "$(grep -niE '(digite|informe|cole|preencha|escaneie|passe)[^.]*(número do cartão|número de cartão|cvv|cvc|código de segurança|validade)' "$doc")" \
  "atualizacao-m8: nenhum passo pede dado de cartão"

# 5. Nenhuma senha, PIN ou segredo numa linha de código PowerShell do roteiro: só janela de credencial e prompt sem eco.
code="$(awk '/^```powershell[[:space:]]*$/ {on = 1; next} /^```/ {on = 0} on' "$rot")"
assert_eq "" "$(grep -iwE '(password|senha|pin|secret|token)' <<<"$code" | grep -vE 'Get-Credential|Read-Host -AsSecureString|SecureStringToBSTR|Remove-Item Env:|Remove-Variable pin|Select-String -Path \.env|^\.env:[0-9]+:ZENY_ADMIN_(LOGIN|PASSWORD)=|^#' || true)" \
  "roteiro: linha de PowerShell com senha, PIN ou segredo só pela janela de credencial, prompt sem eco, remoção ou o Select-String do .env"
assert_eq "" "$(grep -nE -- '--[a-z-]*(password|pin)[ =]' <<<"$code" || true)" "roteiro: nenhum argumento --...-password ou --...-pin na linha de comando"
assert_eq "" "$(grep -nE 'ZENY_SEED_[A-Z_]+[[:space:]]*=[[:space:]]*["'\'']?[A-Za-z0-9]' <<<"$code" || true)" "roteiro: nenhuma ZENY_SEED_* atribuída a valor"
assert_eq "" "$(grep -nE '\$env:ZENY_[A-Z_]+[[:space:]]*=' <<<"$code" || true)" "roteiro: nenhuma variável de ambiente ZENY_* atribuída direto no PowerShell"
assert_eq "" "$(grep -nE 'ConvertTo-SecureString|-AsPlainText' <<<"$code" || true)" "roteiro: nenhuma senha em texto claro convertida em SecureString"

# 6. Permissões citadas (em qualquer dos dois documentos) existem no contrato, como palavra inteira.
mapfile -t perms < <(cat "$rot" "$doc" | grep -oE '`(billing|reservations|guests|cashier|users|roles|inventory|restaurant|fiscal|housekeeping|management|reports)\.[a-z_]+\.[a-z_]+`' | tr -d '`' | sort -u)
((${#perms[@]} >= 5)) || _assert_fail "os documentos citam ao menos 5 permissões (achou ${#perms[@]})"
for p in "${perms[@]}"; do
  grep -qE "(^|[^A-Za-z0-9_.])${p//./\\.}([^A-Za-z0-9_.]|\$)" "$spec" || _assert_fail "permissão citada não existe em api/openapi.yaml (palavra inteira): $p"
done

# 7. Todo commit de 12 hex citado nos documentos é o do pin (o anterior c942a356df5f só no documento da atualização).
pin="$(sed -n 's/^commit=//p' "$pin_f")"
while IFS= read -r c; do
  [[ -n "$c" ]] || continue
  [[ "$pin" == "$c"* ]] || _assert_fail "roteiro-m8: commit citado não é o do pin: $c"
done < <(grep -oE '(^|[^0-9a-f])[0-9a-f]{12}([^0-9a-f]|$)' "$rot" | grep -oE '[0-9a-f]{12}' | grep -E '[a-f]' | sort -u || true)
while IFS= read -r c; do
  [[ -n "$c" ]] || continue
  [[ "$pin" == "$c"* || "$c" == "c942a356df5f" ]] || _assert_fail "atualizacao-m8: commit citado (com ou sem crase) não é o do pin: $c"
done < <(grep -oE '(^|[^0-9a-f])[0-9a-f]{12}([^0-9a-f]|$)' "$doc" | grep -oE '[0-9a-f]{12}' | grep -E '[a-f]' | sort -u || true)
assert_eq "" "$(grep -nE '[0-9a-f]{40}' "$doc" || true)" "atualizacao-m8: nenhum hash de 40 caracteres (o pin é citado pelo prefixo)"

# 8. O pacote de produção (tools/prod-package/) não leva o provedor falso nem o simulador do TEF (ADR 0018).
pp="$ROOT/tools/prod-package"
assert_eq "" "$(grep -rnIiE 'fake-psp|zeny-front-acoes|zeny\.tef\.simulator|tef[._-]simulator|roteiro-m8|compose\.override' "$pp" || true)" \
  "tools/prod-package: nenhum arquivo cita o provedor falso, as ações do mock, o simulador do TEF nem o roteiro da demo"
assert_eq "" "$(grep -rnIE 'devShell' "$pp" | grep -vE ':[0-9]+:[[:space:]]*(rem|#)' || true)" "tools/prod-package: nenhuma linha ativa liga o modo da demo (devShell)"
assert_eq "" "$(grep -nE 'Dzeny\.' "$pp/Zeny.cmd" | grep -viE ':[0-9]+:[[:space:]]*rem' || true)" "Zeny.cmd de produção: nenhuma propriedade -Dzeny.* ligada"

finish
