#!/usr/bin/env bash
# Roteiro de inauguração (M7 E16): docs/demo/roteiro-inauguracao.md, do pacote de produção ao fechamento do dia,
# no Windows e contra a VPS por HTTPS. Confere as seções na ordem, as frases-chave e os termos proibidos.
# Estático: sem pwsh, Docker nem Gradle.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

rot="$ROOT/docs/demo/roteiro-inauguracao.md"
assert_file "$rot" "docs/demo/roteiro-inauguracao.md existe"

# As seções "## N. Título", nesta ordem.
titles=("Pré-requisitos" "Instalação do pacote de produção" "Login" "Cadastros iniciais" "Mapa de UHs ao vivo"
  "Reserva manual" "Check-in com ficha de registro" "Lançamento na conta" "Pagamento manual" "Check-out"
  "Fechamento do dia" "Problemas comuns")
prev=0
n=0
for t in "${titles[@]}"; do
  n=$((n + 1))
  line="$(grep -nE "^## $n\. $t\$" "$rot" 2>/dev/null | head -1 | cut -d: -f1)"
  if [[ -z "$line" ]]; then
    _assert_fail "roteiro tem a seção: ## $n. $t"
  elif ((line <= prev)); then
    _assert_fail "roteiro: seção fora de ordem: ## $n. $t"
  else
    prev="$line"
  fi
done
assert_eq "${#titles[@]}" "$(grep -cE '^## ' "$rot" 2>/dev/null)" "roteiro: só as ${#titles[@]} seções são títulos ##"

section() { awk -v h="## $1. " 'index($0, h) == 1 {on = 1; print; next} on && /^## / {exit} on' "$rot"; }

# Pré-requisitos.
s="$(section 1)"
for w in "java -version" "JDK 25" "data, hora e fuso" "automáticos" 'https://<endereço da VPS>'; do
  assert_contains "$s" "$w" "roteiro, pré-requisitos: cita $w"
done

# Instalação.
s="$(section 2)"
for w in 'C:\Zeny' 'Zeny.cmd' 'Enviar para > Área de trabalho (criar atalho)' 'app\zeny-desktop.jar' 'LEIA-ME.md'; do
  assert_contains "$s" "$w" "roteiro, instalação: cita $w"
done

# Login.
s="$(section 3)"
for w in 'Servidor' 'https://' 'Testar' 'Servidor encontrado' 'senha inicial' 'Troque sua senha' 'Trocar senha' 'logotipo do hotel'; do
  assert_contains "$s" "$w" "roteiro, login: cita $w"
done

# Cadastros iniciais: tabela "o que cadastrar / como".
s="$(section 4)"
assert_contains "$s" '| O que cadastrar | Como |' "roteiro, cadastros: tabela o que cadastrar / como"
for w in "Dados do hotel" "UHs e tipos" "Temporadas e planos" "Preços e políticas" "Usuários e roles" "Caixas e códigos"; do
  assert_contains "$s" "| $w |" "roteiro, cadastros: linha $w"
done
assert_contains "$s" "| Dados do hotel | Gestão → Hotel (dados, logotipo, políticas, parâmetros e taxas) |" \
  "roteiro, cadastros: a linha Dados do hotel aponta a tela real de Gestão → Hotel"
assert_contains "$s" "| UHs e tipos | Gestão → UHs (características, áreas, tipos e UHs, nessa ordem) |" \
  "roteiro, cadastros: a linha UHs e tipos aponta a tela real de Gestão → UHs"
assert_contains "$s" "| Temporadas e planos | Gestão → Tarifas (temporadas e planos; a derivação na aba Planos) |" \
  "roteiro, cadastros: a linha Temporadas e planos aponta a tela real de Gestão → Tarifas"
assert_contains "$s" "| Preços e políticas | Gestão → Tarifas (Cancelamento, Garantia, Pacotes, Preços e Restrições) |" \
  "roteiro, cadastros: a linha Preços e políticas aponta a tela real de Gestão → Tarifas"
assert_contains "$s" "cada etapa do recorte atualiza a sua linha" "roteiro, cadastros: nota de atualização por etapa"
assert_contains "$s" "| Usuários e roles | Gestão → Perfis de acesso e Gestão → Usuários (perfis primeiro) |" \
  "roteiro, cadastros: a linha Usuários e roles aponta a tela real de Gestão"
assert_contains "$s" "| Caixas e códigos | Gestão → Financeiro (Caixas e Códigos) |" \
  "roteiro, cadastros: a linha Caixas e códigos aponta a tela real de Gestão → Financeiro"
assert_contains "$s" "| Bloqueios de grupo e overbooking (se houver grupo) | Gestão → Grupos (Bloqueios e Inventário) |" \
  "roteiro, cadastros: a linha Bloqueios de grupo e overbooking aponta a tela real de Gestão → Grupos"
assert_contains "$s" "**Plano B se E05, E07 ou E17 não fecharem.**" "roteiro, cadastros: linha própria do plano B"
assert_contains "$s" "login próprio de gerente, nunca com o do administrador" \
  "roteiro, cadastros: no plano B, o gerente usa o login próprio, não o do administrador"
for w in "Sem usuários e roles" "Sem caixas e códigos" "Sem a carga inicial (E17)"; do
  assert_contains "$s" "$w" "roteiro, cadastros: o plano B cobre: $w"
done

# Passos de recepção: nomes reais das telas e botões.
assert_contains "$(section 5)" "Mapa de UHs" "roteiro, mapa: cita o Mapa de UHs"
for w in '`rooms.status.manage`' "clica no ladrilho da UH" '"Situação"' "**Marcar suja**"; do
  assert_contains "$(section 5)" "$w" "roteiro, mapa: diz como outra pessoa muda o status da UH: $w"
done
assert_contains "$(section 6)" "Nova reserva" "roteiro, reserva: cita Nova reserva"
for w in "Roteamento" "Nova regra" "Abrir conta da empresa" "Hospedagem" "Salvar regra" "sem fim" "billing.routing.manage"; do
  assert_contains "$(section 6)" "$w" "roteiro, reserva: o roteamento das diárias cita $w"
done
s="$(section 10)"
assert_contains "$s" "a diária está na conta da empresa" "roteiro, check-out: confere a diária na conta da empresa"
assert_contains "$s" "receba também o saldo da conta da empresa" "roteiro, check-out: quita a conta da empresa antes de concluir"
if grep -qF "a diária do dia fechado" <<<"$(section 11)"; then _assert_fail "roteiro, fechamento: sem a conferência da conta da empresa"; fi
assert_contains "$(section 7)" "Fazer check-in" "roteiro, check-in: cita Fazer check-in"
assert_contains "$(section 7)" "Ficha de registro" "roteiro, check-in: cita a ficha de registro"
assert_contains "$(section 8)" "Lançar" "roteiro, lançamento: cita Lançar"
assert_contains "$(section 9)" "Receber" "roteiro, pagamento: cita Receber"
assert_contains "$(section 10)" "Concluir check-out" "roteiro, check-out: cita Concluir check-out"

# Fechamento do dia: o aviso vem antes do botão.
s="$(section 11)"
warn="$(grep -nF 'avança a data operacional da VPS' <<<"$s" | head -1 | cut -d: -f1)"
btn="$(grep -nF '**Fechar o dia**' <<<"$s" | head -1 | cut -d: -f1)"
[[ -n "$warn" ]] || _assert_fail "roteiro, fechamento: avisa que o fechamento manual avança a data operacional da VPS"
[[ -n "$btn" ]] || _assert_fail "roteiro, fechamento: cita o botão **Fechar o dia**"
if [[ -n "$warn" && -n "$btn" ]] && ((warn >= btn)); then _assert_fail "roteiro, fechamento: o aviso vem antes do botão"; fi
assert_contains "$s" "dados de ensaio" "roteiro, fechamento: só se fecha o dia com dados de ensaio"
assert_contains "$s" "antes da carga real" "roteiro, fechamento: no ensaio geral, antes da carga real"
assert_contains "$s" "**Pendência da FNRH que não se resolve.**" "roteiro, fechamento: linha própria da pendência da FNRH"
assert_contains "$s" "registre o hóspede à mão no sistema da FNRH" "roteiro, fechamento: o que fazer com a pendência da FNRH"
assert_contains "$s" "**Depois do ensaio geral: limpar o banco da VPS.**" "roteiro, fechamento: linha própria da limpeza do banco"
for w in '`docs/operacao/implantacao.md`' "PF-09" "data operacional do dia da abertura"; do
  assert_contains "$s" "$w" "roteiro, fechamento: a limpeza do banco cita $w"
done

# Problemas comuns.
s="$(section 12)"
for w in "O certificado do servidor não é válido para este endereço ou não é confiável." "data e a hora" "nunca o IP" \
  "UnsupportedClassVersionError" "Java Virtual Machine Launcher" "A Java Exception has occurred" "Informe só o endereço e a porta, sem caminho." "não reconhecido" "JDK 25" "Não foi possível falar com o servidor"; do
  assert_contains "$s" "$w" "roteiro, problemas: cita $w"
done
for w in "Endereço sem criptografia fora da rede local. Use https://endereço." "O Mapa de UHs não muda sozinho" "SSE" \
  "Chegou uma versão nova do Zeny" 'C:\Zeny\app\zeny-desktop.jar' "Java não encontrado."; do
  assert_contains "$s" "$w" "roteiro, problemas: cita $w"
done

# Termos proibidos e segredos.
# A mensagem fixa de endereço inválido cita http://endereço:porta; fora ela, http:// não aparece.
invalid_msg='Endereço inválido. Use https://endereço ou http://endereço:porta.'
body="$(grep -vF -- "$invalid_msg" "$rot" 2>/dev/null)"
for w in "demo-seed" "docker" "down -v" "localhost" "http://"; do
  if grep -qiF -- "$w" <<<"$body"; then _assert_fail "roteiro não cita: $w"; fi
done
if grep -qiE '(senha|password|token)[^|]*[:=] *[A-Za-z0-9+/_-]{16,}' "$rot" 2>/dev/null; then
  _assert_fail "roteiro não traz senha nem token real"
fi

finish
