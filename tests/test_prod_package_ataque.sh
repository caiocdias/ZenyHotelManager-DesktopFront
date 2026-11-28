#!/usr/bin/env bash
# Ataque do testador (M7 E16) a tools/prod-package/package.sh: escrita destrutiva e segredo no pacote.
# Só checkouts falsos em diretório temporário; nunca o checkout principal.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"

prod_front() {
  make_fake_front "$1"
  write_fake_pin "$1" "$srv" "$FAKE_C1"
  _fgit "$1" add -A >/dev/null
  _fgit "$1" commit -q --allow-empty -m pin
  make_fake_jars "$1"
  printf '# Roteiro falso\n' >"$1/docs/demo/roteiro-inauguracao.md"
}

# cp falso que planta $2 (relativo ao pacote) depois de copiar o Zeny.cmd.
plant_with_cp() {
  local bin="$1" rel="$2"
  mkdir -p "$bin"
  cat >"$bin/cp" <<SH
#!/usr/bin/env bash
/bin/cp "\$@" || exit \$?
for a in "\$@"; do
  case "\$a" in */build/prod-package/Zeny.cmd)
    d="\$(dirname "\$a")"; mkdir -p "\$d/\$(dirname '$rel')"; printf 'SEGREDO=x\n' >"\$d/$rel" ;;
  esac
done
SH
  chmod +x "$bin/cp"
}

# --- .env em subpasta, com outro nome, ou escondido: pacote removido ---
for rel in app/.env app/deep/er/.env prod.env; do
  f="$tmp/front-plant-$(echo "$rel" | tr '/.' '__')"
  prod_front "$f"
  plant_with_cp "$tmp/bin-$(echo "$rel" | tr '/.' '__')" "$rel"
  bin="$tmp/bin-$(echo "$rel" | tr '/.' '__')"
  assert_exit 1 "$rel plantado: sai com 1" -- env PATH="$bin:$PATH" bash "$f/tools/prod-package/package.sh"
  assert_eq "0" "$([[ -e "$f/build/prod-package" ]] && echo 1 || echo 0)" "$rel plantado: pacote removido"
done

# --- caminho com espaço no checkout ---
fs="$tmp/front com espaço"
prod_front "$fs"
assert_exit 0 "checkout com espaço: sai com 0" -- bash "$fs/tools/prod-package/package.sh"
assert_file "$fs/build/prod-package/app/zeny-desktop.jar" "espaço: JAR no pacote"
assert_eq "5" "$(find "$fs/build/prod-package" -type f | wc -l)" "espaço: cinco arquivos"

# --- VERSAO.txt sem dado da máquina ---
v="$(cat "$fs/build/prod-package/VERSAO.txt")"
assert_not_contains "$v" "$HOME" "VERSAO.txt sem HOME"
assert_not_contains "$v" "$(id -un)" "VERSAO.txt sem o usuário"
assert_not_contains "$v" "$(hostname)" "VERSAO.txt sem o hostname"
assert_not_contains "$v" "/home/" "VERSAO.txt sem caminho absoluto"
assert_eq "0" "$(grep -c '^/' "$fs/build/prod-package/VERSAO.txt")" "VERSAO.txt sem linha de caminho"

# --- JAR de origem symlink para um .env: recusado, nada do segredo no pacote ---
fj="$tmp/front-jar-env"
prod_front "$fj"
printf 'ZENY_SEGREDO=nao-pode-sair\n' >"$tmp/.env"
rm -f "$fj/app/build/libs/zeny-desktop.jar"
ln -s "$tmp/.env" "$fj/app/build/libs/zeny-desktop.jar"
assert_exit 1 "JAR symlink para .env: recusado" -- bash "$fj/tools/prod-package/package.sh"
assert_eq "0" "$([[ -e "$fj/build/prod-package" ]] && echo 1 || echo 0)" "JAR symlink: sem pacote"

# --- arquivo de texto com assinatura PK mas corrompido (CRC) não vira JAR ---
fc="$tmp/front-crc"
prod_front "$fc"
assert_exit 0 "pacote inicial" -- bash "$fc/tools/prod-package/package.sh"
echo marcador >"$fc/build/prod-package/marcador.txt"
printf 'PK\003\004 lixo que nao e zip' >"$fc/app/build/libs/zeny-desktop.jar"
assert_exit 1 "JAR com PK e lixo: sai com 1" -- bash "$fc/tools/prod-package/package.sh"
assert_file "$fc/build/prod-package/marcador.txt" "JAR com PK e lixo: pacote anterior intacto"

# --- build/ apontando para dentro do próprio checkout (symlink relativo): recusado ---
fr="$tmp/front-build-rel"
prod_front "$fr"
mkdir -p "$fr/outro-dir"
ln -s outro-dir "$fr/build"
assert_exit 2 "build symlink relativo: recusado com 2" -- bash "$fr/tools/prod-package/package.sh"
assert_eq "0" "$(find "$fr/outro-dir" -mindepth 1 | wc -l)" "build symlink relativo: nada criado no destino"

# --- build é arquivo regular: recusado sem apagar ---
ff="$tmp/front-build-file"
prod_front "$ff"
echo importante >"$ff/build"
assert_exit 2 "build arquivo regular: recusado com 2" -- bash "$ff/tools/prod-package/package.sh"
assert_eq "importante" "$(cat "$ff/build")" "build arquivo regular: intacto"

# --- build/prod-package é arquivo regular: recusado ---
fp="$tmp/front-pkg-file"
prod_front "$fp"
mkdir -p "$fp/build"
echo importante >"$fp/build/prod-package"
assert_exit 2 "prod-package arquivo regular: recusado com 2" -- bash "$fp/tools/prod-package/package.sh"
assert_eq "importante" "$(cat "$fp/build/prod-package")" "prod-package arquivo regular: intacto"

# --- symlink DENTRO do pacote anterior: o rm -rf apaga o link, não o destino ---
fi="$tmp/front-inner-link"
prod_front "$fi"
mkdir -p "$fi/build/prod-package" "$tmp/alvo-interno"
echo precioso >"$tmp/alvo-interno/precioso.txt"
ln -s "$tmp/alvo-interno" "$fi/build/prod-package/link"
assert_exit 0 "link dentro do pacote antigo: sai com 0" -- bash "$fi/tools/prod-package/package.sh"
assert_file "$tmp/alvo-interno/precioso.txt" "link interno: destino intacto"
assert_eq "0" "$([[ -e "$fi/build/prod-package/link" || -L "$fi/build/prod-package/link" ]] && echo 1 || echo 0)" "link interno removido"

# --- pacote só com os cinco arquivos mesmo com lixo em build/ ao lado ---
mkdir -p "$fi/build/prod-package-irmao"
echo x >"$fi/build/prod-package-irmao/x"
assert_exit 0 "segunda execução com irmão" -- bash "$fi/tools/prod-package/package.sh"
assert_file "$fi/build/prod-package-irmao/x" "pasta irmã intacta"
assert_eq "5" "$(find "$fi/build/prod-package" -type f | wc -l)" "cinco arquivos"

# --- Zeny.cmd com CRLF mesmo se a origem já vier em CRLF (sem CR duplicado) ---
fz="$tmp/front-crlf"
prod_front "$fz"
sed -i 's/$/\r/' "$fz/tools/prod-package/Zeny.cmd"
assert_exit 0 "origem em CRLF" -- bash "$fz/tools/prod-package/package.sh"
assert_eq "0" "$(grep -c $'\r\r' "$fz/build/prod-package/Zeny.cmd")" "Zeny.cmd sem CR duplicado"
assert_eq "0" "$(grep -vc $'\r$' "$fz/build/prod-package/Zeny.cmd")" "Zeny.cmd com CRLF em toda linha"

# --- roteiro de inauguração real: sem demo-seed, docker, localhost ---
roteiro="$ROOT/docs/demo/roteiro-inauguracao.md"
for t in demo-seed docker localhost 127.0.0.1; do
  assert_eq "0" "$(grep -ci -- "$t" "$roteiro")" "roteiro sem $t"
done
for t in '\.env' 'ZENY_SEED' 'senha=' 'password='; do
  assert_eq "0" "$(grep -cE -- "$t" "$ROOT/tools/prod-package/LEIA-ME.md")" "LEIA-ME sem $t"
done

finish
