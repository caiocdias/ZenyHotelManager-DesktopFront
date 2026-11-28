#!/usr/bin/env bash
# Testes de tools/prod-package/package.sh: pacote de produção (JAR do app, LEIA-ME, Zeny.cmd, roteiro, VERSAO.txt).
# Front falso em diretório temporário, JAR falso válido; sem servidor nem Docker.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"

# prod_front DIR : front falso com pin, JAR e o roteiro de inauguração falsos.
prod_front() {
  make_fake_front "$1"
  write_fake_pin "$1" "$srv" "$FAKE_C1"
  _fgit "$1" add -A >/dev/null
  _fgit "$1" commit -q --allow-empty -m pin
  make_fake_jars "$1"
  printf '# Roteiro de inauguração falso\n\nTexto de teste.\n' >"$1/docs/demo/roteiro-inauguracao.md"
}
same_file() { cmp -s -- "$1" "$2" && echo 1 || echo 0; }
# versao KEY : valor de "KEY=" no VERSAO.txt do pacote $pkg.
versao() { grep -m1 "^$1=" "$pkg/VERSAO.txt" | cut -d= -f2-; }

front="$tmp/front"
prod_front "$front"
pkg="$front/build/prod-package"
script="$front/tools/prod-package/package.sh"

# --- uso ---
assert_exit 0 "--help sai com 0" -- bash "$script" --help
assert_contains "$ASSERT_OUT" "package.sh" "--help mostra o uso"
assert_exit 0 "-h sai com 0" -- bash "$script" -h
assert_exit 2 "argumento extra sai com 2" -- bash "$script" extra
assert_eq "0" "$([[ -e "$pkg" ]] && echo 1 || echo 0)" "uso inválido não cria o pacote"

# --- pacote completo ---
mkdir -p "$front/build/outro"
echo preservar >"$front/build/outro/arquivo.txt"
assert_exit 0 "package.sh sai com 0" -- bash "$script"
assert_contains "$ASSERT_OUT" "$pkg" "imprime o caminho do pacote"
assert_eq "LEIA-ME.md
VERSAO.txt
Zeny.cmd
app/zeny-desktop.jar
roteiro-inauguracao.md" "$(cd "$pkg" && find . -type f | sed 's|^\./||' | LC_ALL=C sort)" "pacote tem exatamente os cinco arquivos"
assert_eq "1" "$(same_file "$front/app/build/libs/zeny-desktop.jar" "$pkg/app/zeny-desktop.jar")" "JAR igual ao do checkout"
assert_eq "1" "$(same_file "$front/docs/demo/roteiro-inauguracao.md" "$pkg/roteiro-inauguracao.md")" "roteiro igual ao docs/demo"
assert_eq "1" "$(same_file "$front/tools/prod-package/LEIA-ME.md" "$pkg/LEIA-ME.md")" "LEIA-ME.md igual ao de tools/prod-package"
assert_file "$front/build/outro/arquivo.txt" "build/outro intacto"
assert_file "$front/build/.gitignore" "build autoignorado"
assert_eq "" "$(git -C "$front" status --porcelain -- build)" "git status do front limpo"

# Zeny.cmd: CRLF em toda linha, javaw sem console, JAR relativo à pasta do .cmd
assert_eq "0" "$(grep -vc $'\r$' "$pkg/Zeny.cmd")" "Zeny.cmd com CRLF em toda linha"
assert_contains "$(cat "$pkg/Zeny.cmd")" 'javaw' "Zeny.cmd usa javaw"
assert_contains "$(cat "$pkg/Zeny.cmd")" '%~dp0app\zeny-desktop.jar' "Zeny.cmd aponta o JAR relativo ao .cmd"
# ordem da busca do javaw: o JDK 25 do Temurin, o JAVA_HOME e, por último, o PATH
cmd_text="$(tr -d '\r' <"$pkg/Zeny.cmd")"
# linha_de TEXTO : número da primeira linha do Zeny.cmd que contém TEXTO (vazio se nenhuma).
linha_de() { grep -nF -- "$1" <<<"$cmd_text" | head -1 | cut -d: -f1; }
temurin="$(linha_de '%ProgramFiles%\Eclipse Adoptium\jdk-25*')"
java_home="$(linha_de '%JAVA_HOME%\bin\javaw.exe')"
no_path="$(linha_de 'where javaw')"
for v in temurin java_home no_path; do
  [[ -n "${!v}" ]] || _assert_fail "Zeny.cmd procura o javaw em $v"
done
if [[ -n "$temurin" && -n "$java_home" ]] && ((temurin >= java_home)); then
  _assert_fail "Zeny.cmd procura o Temurin 25 antes do JAVA_HOME"
fi
if [[ -n "$java_home" && -n "$no_path" ]] && ((java_home >= no_path)); then
  _assert_fail "Zeny.cmd procura o JAVA_HOME antes do PATH"
fi
assert_contains "$cmd_text" \
  "Java não encontrado. Instale o JDK 25 (Eclipse Temurin 25) conforme o LEIA-ME.md e abra o Zeny de novo." \
  "Zeny.cmd explica em pt-BR quando falta o Java"
assert_contains "$cmd_text" $'\npause\n' "Zeny.cmd espera uma tecla sem o Java"
assert_contains "$cmd_text" 'start "" "%JAVAW%" -jar "%~dp0app\zeny-desktop.jar"' "Zeny.cmd abre o JAR com o javaw achado"
# nenhuma propriedade da JVM (-D) nem trustStore: só a cadeia de confiança padrão do JDK
assert_eq "0" "$(grep -ciE -- '(^|[[:space:]])-D|trustStore' "$pkg/Zeny.cmd" || true)" "Zeny.cmd sem -D nem trustStore"

# LEIA-ME.md: instalação
leia="$(cat "$pkg/LEIA-ME.md")"
for t in "JDK 25" "Temurin" ".msi" "JAVA_HOME" "PATH" "java -version" "C:\\Zeny" "Zeny.cmd" "https://<endereço da VPS>" "roteiro-inauguracao.md"; do
  assert_contains "$leia" "$t" "LEIA-ME.md cita $t"
done
for t in demo-seed docker ".env"; do
  assert_not_contains "$leia" "$t" "LEIA-ME.md sem $t"
done

# VERSAO.txt
assert_eq "4" "$(wc -l <"$pkg/VERSAO.txt")" "VERSAO.txt com quatro linhas"
assert_eq "$(git -C "$front" rev-parse HEAD)" "$(versao front_commit)" "VERSAO.txt: front_commit"
assert_eq "false" "$(versao front_dirty)" "VERSAO.txt: front_dirty=false"
assert_eq "$FAKE_C1" "$(versao server_commit)" "VERSAO.txt: server_commit do pin"
assert_eq "$(sha256sum "$front/app/build/libs/zeny-desktop.jar" | cut -d' ' -f1)" "$(versao 'zeny-desktop.jar sha256')" "VERSAO.txt: sha256 do JAR"
assert_not_contains "$(cat "$pkg/VERSAO.txt")" "$tmp" "VERSAO.txt sem caminho temporário"

# nada de seed, servidor, compose, roteiros de demo, .env
assert_eq "" "$(find "$pkg" \( -iname '*demo-seed*' -o -iname 'server*' -o -iname '*compose*' -o -iname 'roteiro-m*' -o -name '.env*' -o -name '*.env' -o -name 'gen-env.sh' -o -name images \))" "pacote sem seed, servidor, compose, roteiro-m, .env"

# segunda execução recria o pacote
echo lixo >"$pkg/estranho.txt"
assert_exit 0 "segunda execução" -- bash "$script"
assert_eq "0" "$([[ -e "$pkg/estranho.txt" ]] && echo 1 || echo 0)" "arquivo estranho apagado"

# árvore suja
fd="$tmp/front-sujo"
prod_front "$fd"
echo nota >"$fd/notas.txt"
_fgit "$fd" add notas.txt >/dev/null
_fgit "$fd" commit -q -m notas
echo mudou >>"$fd/notas.txt"
assert_exit 0 "árvore suja" -- bash "$fd/tools/prod-package/package.sh"
pkg="$fd/build/prod-package"
assert_eq "true" "$(versao front_dirty)" "VERSAO.txt: front_dirty=true"

# --- JAR ausente ou truncado: código 1 e pacote anterior intacto ---
fa="$tmp/front-artefatos"
prod_front "$fa"
assert_exit 0 "package.sh inicial" -- bash "$fa/tools/prod-package/package.sh"
echo marcador >"$fa/build/prod-package/marcador.txt"
app_jar="$fa/app/build/libs/zeny-desktop.jar"
cp "$app_jar" "$tmp/valido.jar"
# falha_preserva DESCRIÇÃO: package.sh sai com 1, cita o hint do Gradle e deixa o pacote anterior intacto; restaura o JAR.
falha_preserva() {
  assert_exit 1 "$1: sai com 1" -- bash "$fa/tools/prod-package/package.sh"
  assert_contains "$ASSERT_OUT" "./gradlew :app:desktopJar" "$1: mensagem cita o comando do Gradle"
  assert_file "$fa/build/prod-package/marcador.txt" "$1: pacote anterior intacto"
  rm -rf -- "$app_jar"
  cp "$tmp/valido.jar" "$app_jar"
}
rm -f "$app_jar"
falha_preserva "JAR ausente"
head -c 30 -- "$tmp/valido.jar" >"$app_jar"
falha_preserva "JAR truncado"
rm -f "$app_jar"
ln -s "$tmp/valido.jar" "$app_jar"
falha_preserva "JAR symlink"

# arquivos de origem ausentes ou symlink
printf 'ZENY_SEGREDO=nao-pode-sair\n' >"$tmp/segredo.env"
for origem in docs/demo/roteiro-inauguracao.md tools/prod-package/LEIA-ME.md tools/prod-package/Zeny.cmd; do
  arq="$fa/$origem"
  mv -- "$arq" "$arq.orig"
  assert_exit 1 "$origem ausente: sai com 1" -- bash "$fa/tools/prod-package/package.sh"
  assert_file "$fa/build/prod-package/marcador.txt" "$origem ausente: pacote anterior intacto"
  ln -s -- "$tmp/segredo.env" "$arq"
  assert_exit 1 "$origem symlink: sai com 1" -- bash "$fa/tools/prod-package/package.sh"
  assert_contains "$ASSERT_OUT" "$origem" "$origem symlink: mensagem cita o arquivo"
  assert_file "$fa/build/prod-package/marcador.txt" "$origem symlink: pacote anterior intacto"
  rm -f -- "$arq"
  mv -- "$arq.orig" "$arq"
done
assert_exit 0 "origens restauradas: sai com 0" -- bash "$fa/tools/prod-package/package.sh"

# --- symlink em build/prod-package ou em build: recusado sem apagar ---
fl="$tmp/front-link"
prod_front "$fl"
mkdir -p "$fl/build" "$tmp/alvo"
echo precioso >"$tmp/alvo/precioso.txt"
ln -s "$tmp/alvo" "$fl/build/prod-package"
assert_exit 2 "build/prod-package symlink: recusado com 2" -- bash "$fl/tools/prod-package/package.sh"
assert_file "$tmp/alvo/precioso.txt" "symlink: destino intacto"
assert_eq "1" "$([[ -L "$fl/build/prod-package" ]] && echo 1 || echo 0)" "symlink: link preservado"
fb="$tmp/front-build-link"
prod_front "$fb"
ln -s "$tmp/alvo" "$fb/build"
assert_exit 2 "build symlink: recusado com 2" -- bash "$fb/tools/prod-package/package.sh"
assert_file "$tmp/alvo/precioso.txt" "build symlink: destino intacto"

# --- .env plantado: pacote removido e código 1 ---
# Um cp falso no PATH deixa um .env no pacote depois de copiar o Zeny.cmd.
fe="$tmp/front-env"
prod_front "$fe"
mkdir -p "$tmp/fakebin"
cat >"$tmp/fakebin/cp" <<'SH'
#!/usr/bin/env bash
/bin/cp "$@" || exit $?
for a in "$@"; do
  case "$a" in */build/prod-package/Zeny.cmd) printf 'SEGREDO=x\n' >"$(dirname "$a")/.env" ;; esac
done
SH
chmod +x "$tmp/fakebin/cp"
assert_exit 1 ".env plantado: sai com 1" -- env PATH="$tmp/fakebin:$PATH" bash "$fe/tools/prod-package/package.sh"
assert_contains "$ASSERT_OUT" ".env" ".env plantado: mensagem cita .env"
assert_eq "0" "$([[ -e "$fe/build/prod-package" ]] && echo 1 || echo 0)" ".env plantado: pacote removido"

# --- .env.local plantado (variante .env.*): pacote removido e código 1 ---
fl="$tmp/front-envlocal"
prod_front "$fl"
mkdir -p "$tmp/fakebin2"
sed 's|/\.env"|/.env.local"|' "$tmp/fakebin/cp" >"$tmp/fakebin2/cp"
chmod +x "$tmp/fakebin2/cp"
assert_exit 1 ".env.local plantado: sai com 1" -- env PATH="$tmp/fakebin2:$PATH" bash "$fl/tools/prod-package/package.sh"
assert_eq "0" "$([[ -e "$fl/build/prod-package" ]] && echo 1 || echo 0)" ".env.local plantado: pacote removido"

# --- de um worktree: JAR e commit do worktree, pacote no checkout principal ---
fw="$tmp/front-wt"
prod_front "$fw"
_fgit "$fw" worktree add -q "$tmp/front-wt-arvore" -b wt >/dev/null 2>&1
wt="$tmp/front-wt-arvore"
make_fake_jars "$wt"
printf '# Roteiro do worktree\n' >"$wt/docs/demo/roteiro-inauguracao.md"
_fgit "$wt" commit -q --allow-empty -m "commit do worktree"
assert_exit 0 "package.sh de um worktree" -- bash "$wt/tools/prod-package/package.sh"
pkg="$fw/build/prod-package"
assert_eq "1" "$(same_file "$wt/app/build/libs/zeny-desktop.jar" "$pkg/app/zeny-desktop.jar")" "worktree: JAR do worktree"
assert_eq "1" "$(same_file "$wt/docs/demo/roteiro-inauguracao.md" "$pkg/roteiro-inauguracao.md")" "worktree: roteiro do worktree"
assert_eq "$(git -C "$wt" rev-parse HEAD)" "$(versao front_commit)" "worktree: front_commit do worktree"
assert_eq "0" "$([[ -e "$wt/build" ]] && echo 1 || echo 0)" "worktree sem build/"

# --- sem Docker nem Gradle ---
sem="$tmp/sem-docker"
mkdir -p "$sem"
for exe in docker gradle gradlew; do
  printf '#!/bin/sh\necho chamou %s >>"%s/chamadas"\nexit 9\n' "$exe" "$sem" >"$sem/$exe"
  chmod +x "$sem/$exe"
done
assert_exit 0 "com docker e gradle falsos no PATH" -- env PATH="$sem:$PATH" bash "$front/tools/prod-package/package.sh"
assert_eq "0" "$([[ -e "$sem/chamadas" ]] && echo 1 || echo 0)" "package.sh não chama docker nem gradle"

finish
