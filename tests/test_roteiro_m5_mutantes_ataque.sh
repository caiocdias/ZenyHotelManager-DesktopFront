#!/usr/bin/env bash
# Poder do teste do roteiro do M5 (M5 E05, testador escopado): mutantes do docs/demo/roteiro-m5.md que um defeito
# visível ao usuário produziria, cada um rodado contra o tests/test_roteiro_m5_ataque.sh inteiro, um depois do outro
# (cada rodada leva poucos segundos). As cópias mutadas ficam num diretório temporário; o roteiro nunca é alterado. Cada
# mutante tem de mudar o arquivo, e o teste tem de reprovar citando o que o mutante quebrou.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

rot="$ROOT/docs/demo/roteiro-m5.md"
base_test="$ROOT/tests/test_roteiro_m5_ataque.sh"
for f in "$rot" "$base_test"; do
  [[ -f "$f" ]] || {
    _assert_fail "arquivo lido pelo ataque existe: ${f#"$ROOT"/}"
    exit 1
  }
done
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# O script é copiado com o ROOT fixo e o roteiro trocado por $ROT; a cópia fica fora de tests/.
drv="$tmp/driver.sh"
sed -e "s#^ROOT=.*#ROOT='$ROOT'#" -e 's#^rot="\$ROOT/docs/demo/roteiro-m5.md"#rot="$ROT"#' "$base_test" >"$drv"
grep -q '^rot="\$ROT"$' "$drv" || _assert_fail "o test_roteiro_m5_ataque.sh declara rot=\"\$ROOT/docs/demo/roteiro-m5.md\" (o driver depende disso)"

# NOME|EXPRESSÃO SED|TEXTO QUE A FALHA CITA
mutants=(
  # textos entre aspas e negritos que não existem no código
  'aspas-inventada|s/"Perfil anonimizado\."/"Perfil anonimizado com sucesso."/|entre aspas'
  'aspas-anexos|s/"O conteúdo dos anexos não vai no arquivo: abra-os na aba Anexos\."/"O conteúdo dos anexos não vão no arquivo: abra-os na aba Anexos."/|entre aspas'
  'aspas-aviso-restricao|s/"Hóspede na lista de restrição"/"Hóspede em lista de restrição"/g|entre aspas'
  'negrito-inventado|s/\*\*Anonimizar o perfil\*\*/**Anonimizar perfil**/g|negrito'
  'negrito-empresa|s/\*\*Nova empresa\*\*/**Cadastrar empresa**/|negrito'
  'crase-desc-aspas|s/`Seed M4: Frigobar`, de R/"Seed M4: Frigobar", de R/|crases'
  # dados fictícios: CPF e CNPJ
  'cnpj-dv-errado|s#44\.550\.004/0001-19#44.550.004/0001-29#g|CNPJ'
  'cnpj-invalido-igual|s#44\.550\.004/0001-18#44.550.004/0001-19#g|CNPJ'
  'cnpj-de-empresa-do-seed|s#44\.550\.004/0001-19#44.550.002/0001-20#g|CNPJ'
  'cpf-dv-errado|s/`20260011118`/`20260011119`/|CPF'
  'cpf-real|s/`20260011118`/`12345678909`/|CPF'
  'cpf-formatado|s/(\*\*40\.1\. Buscar pelo nome\.\*\*)/\1 Exemplo: 123.456.789-09./|CPF formatado'
  'email-real|s/(\*\*40\.1\. Buscar pelo nome\.\*\*)/\1 Pode ser maria@gmail.com./|e-mail'
  # senha e PIN impressos, e o item da folha
  'pin-digitado-46|/^## 46\./,/^## 47\./s/em \*\*PIN\*\*, o PIN do Gerente \(item 5 da folha\)/em **PIN**, digite `4821`/|PIN'
  'pin-item-errado-46|s/o PIN do Gerente \(item 5 da folha\); em \*\*Motivo\*\*, digite `Pedido do titular`/o PIN do Gerente (item 4 da folha); em **Motivo**, digite `Pedido do titular`/|item do PIN'
  'senha-item-errado-46|s/a senha da Recepção \(item 3 da folha\)\. Clique em \*\*Entrar\*\* e, no menu, em \*\*Hóspedes\*\*/a senha da Recepção (item 2 da folha). Clique em **Entrar** e, no menu, em **Hóspedes**/|senha'
  'senha-impressa-47|/^## 47\./,/^## 48\./s/a senha do Gerente \(item 2 da folha\)/a senha do Gerente, `Gerente#2026x`/|senha'
  'aprovador-recepcao-46|/^## 46\./,/^## 47\./s/Em \*\*Login de quem aprova\*\*, digite `gerente`/Em **Login de quem aprova**, digite `recepcao`/|aprova'
  'sem-aprovacao-46|s/Em \*\*Login de quem aprova\*\*, digite `gerente`; em \*\*PIN\*\*, o PIN do Gerente \(item 5 da folha\); em \*\*Motivo\*\*, digite `Pedido do titular`\. Clique em \*\*Aprovar\*\*\.//|Gerente aprova'
  'folha-sem-47|s/, 44, 46 e 47,/, 44 e 46,/|folha'
  'usuario-errado-43|/^## 43\./,/^## 44\./s/^Continue como Recepcionista\./Continue como Gerente./|Recepcionista'
  # o que não tem volta
  'sem-aviso-mescla|s/Atenção: a mesclagem não tem volta/Atenção: a mesclagem tem volta/|não tem volta'
  'sem-volta-anonimizar|s/Atenção: a anonimização não tem volta/Atenção: a anonimização é revertida pelo Gerente/|não tem volta'
  'sem-recriar-46|s/Rodar o seed de novo cria outro/Rodar o seed de novo apaga o/|seed repetido'
  'cabecalho-sem-volta|s/Dois deles não têm volta: a mesclagem do passo 44/Dois deles não têm volta: a mesclagem do passo 45/|cabeçalho'
  # regra 5 e B-M8
  'sem-regra5|/^\*\*A recriação vale só para o dia em que é feita\.\*\*/d|regra 5'
  'bm8-periodo|s/da data operacional mais 5 dias à mais 7 dias/da data operacional mais 5 dias à mais 8 dias/|B-M8'
  # pacote
  'pacote-sem-m5|s/`roteiro-m4\.md`, `roteiro-m5\.md` \(este\), /`roteiro-m4.md` (este), /|passo 0'
  'passo1-sem-m5|/a lista tem `app`/s/`roteiro-m4\.md`, `roteiro-m5\.md`, /`roteiro-m4.md`, /|passo 1'
  # estrutura e herança do M4
  'titulo-43|s/^## 43\. Anexos$/## 43. Anexo/|passos do M5'
  'sem-reprovacao-45|/^## 45\./,/^## 46\./{/^\*\*Reprovação/d}|reprovação'
  'sem-resultado-47-2|/^\*\*47\.2\./,/^\*\*47\.3\./{/Resultado esperado/d}|resultado esperado'
  'intervalo-reprovacao|s/Do passo 11 ao 47, cada passo/Do passo 11 ao 39, cada passo/|intervalo'
  'remissao-inexistente|s/o passo 44 \(o par mesclado/o passo 54 (o par mesclado/|remissão'
  'herdado-muda|/^## 9\./,/^## 10\./s/"Ocupada: 7"/"Ocupada: 8"/|passos 0 a 39'
  'herdado-m4-muda|/^## 36\./,/^## 37\./s/"Suja"/"Limpa"/|passos 0 a 39'
  'passo11-ate-47|s/Do passo 11 ao 39, quem trabalha/Do passo 11 ao 47, quem trabalha/|passo 11'
  'remissao-no-fim-velha|s/veja "Erros comuns" no passo 49 antes de repetir/veja "Erros comuns" no passo 41 antes de repetir/|5.8'
  # seed e contagens
  'seed-hospedes|s/^  hóspedes: 16 criados, 0 já existiam$/  hóspedes: 15 criados, 0 já existiam/|hóspedes'
  'seed-reservas|s/^  reservas: 12 criados, 0 já existiam$/  reservas: 11 criados, 0 já existiam/|reservas'
  'seed-linha-faltando|/^  anexo de hóspede: criado$/d|quatro linhas do M5'
  'seed-linha-renomeada|s/^  par de duplicados: criado$/  pares duplicados: criado/|quatro linhas do M5'
  'seed-consumos|s/^  consumos: 14 criados, 0 já existiam$/  consumos: 15 criados, 0 já existiam/|consumos'
  'seed-aviso-texto|s/`aviso: o anexo do hóspede restrito não foi enviado \(sem permissão ou envio recusado\)\.`/`aviso: o anexo não foi enviado.`/|aviso'
  'seed-repetido-par|s/`par de duplicados: já existia`/`par de duplicados: criado`/g|par de duplicados'
  'nofim-hospedes|s/`hóspedes: 1 criados, 15 já existiam`/`hóspedes: 1 criados, 14 já existiam`/|No fim'
  'nofim-reservas|s/`reservas: 0 criados, 12 já existiam`/`reservas: 0 criados, 11 já existiam`/|No fim'
  'nofim-arquivos|s/`dados-do-titular\.json` do passo 46/`dados-do-titular.json` do passo 44/|No fim'
  'nofim-status-uh|/^- `status de UH: 2 criados/s/`status de UH: 2 criados, 18 já existiam`/`status de UH: 1 criados, 19 já existiam`/|No fim'
  # hóspedes, motivo, anexo e datas dos catálogos
  'hospede-uh-errada|s/"Hóspede Demonstração Nove" \(o hospedado da UH 209\)/"Hóspede Demonstração Nove" (o hospedado da UH 208)/|Nove'
  'nome-do-par|s/"Hospede Demonstracao Duplicado"/"Hospede Demonstracao Duplicada"/g|par'
  'motivo-seed|s/Motivo fictício da demonstração: pendência em estadia anterior\./Motivo fictício da demo./|motivo'
  'anexo-nome|s/`anexo-foto-documento\.png`/`anexo-foto.png`/g|anexo-'
  'data-45-4|s/`25\/12\/2026`/`24\/12\/2026`/|45.4'
  'reserva-do-par|s/a chegada na data operacional mais 10 dias e a saída mais 12 dias/a chegada na data operacional mais 10 dias e a saída mais 13 dias/|44.4'
)
fails_of() { grep -E '^FALHOU' <<<"$1"; }
ctl_out="$(ROT="$rot" timeout 150 bash "$drv" 2>&1 </dev/null)"
assert_eq "0" "$?" "controle: o test_roteiro_m5_ataque.sh passa no roteiro intacto"
[[ -z "$ctl_out" ]] || printf '%s\n' "$ctl_out" | head -20
for m in "${mutants[@]}"; do
  name="${m%%|*}"
  want="${m##*|}"
  rest="${m#*|}"
  expr="${rest%|*}"
  sed -E "$expr" "$rot" >"$tmp/s-$name.md"
  if cmp -s "$rot" "$tmp/s-$name.md"; then
    _assert_fail "mutante $name difere do roteiro (a expressão não casou; o teste seria vazio)"
    continue
  fi
  out="$(ROT="$tmp/s-$name.md" timeout 150 bash "$drv" 2>&1 </dev/null)"
  rc=$?
  assert_eq "1" "$rc" "mutante $name: o test_roteiro_m5_ataque.sh reprova"
  assert_contains "$(fails_of "$out")" "$want" "mutante $name: a falha cita [$want]"
done

finish
