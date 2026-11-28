#!/usr/bin/env bash
# Monta o pacote de produção em <checkout principal>/build/prod-package/ (nunca copia .env).
# O JAR, o roteiro e os arquivos de instalação vêm do checkout onde o script está (pode ser um worktree).
# O shell não chama o Gradle nem o Docker e não lê a árvore do servidor.
# Uso: package.sh [-h|--help]
set -u
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/../lib/common.sh"

if (($# == 1)) && [[ "$1" == -h || "$1" == --help ]]; then
  printf 'uso: package.sh\nMonta build/prod-package/ no checkout principal (gere antes o JAR com ./gradlew :app:desktopJar).\n'
  exit 0
fi
(($# == 0)) || die 2 "uso: package.sh"

main="$(front_main_checkout)" || exit "$?"
root="$(front_root)" || die 2 "não foi possível localizar o checkout do front"
commit="$(pin_get commit)" || exit "$?"
src_dir="$root/tools/prod-package"

pkg="$main/build/prod-package"

# Antes de criar ou apagar qualquer coisa: build e build/prod-package, se existirem, são diretórios reais
# (symlink é recusado) e o caminho físico fica dentro do checkout principal.
for p in "$main/build" "$pkg"; do
  if [[ -e "$p" || -L "$p" ]]; then
    { [[ -d "$p" && ! -L "$p" ]] && [[ "$(cd "$p" && pwd -P)" == "$(cd "$main" && pwd -P)"/* ]]; } ||
      die 2 "caminho do pacote inseguro (não é um diretório real dentro do checkout): $p"
  fi
done
mkdir -p "$main/build" || die 1 "não foi possível criar $main/build"
[[ -e "$main/build/.gitignore" ]] || printf '*\n' >"$main/build/.gitignore"

# O único rm -rf do script: só o diretório do pacote, dentro do checkout principal.
if [[ "$pkg" != "$main"/build/prod-package || -L "$pkg" ]]; then
  die 1 "caminho do pacote inesperado: $pkg"
fi

app_jar="$root/app/build/libs/zeny-desktop.jar"
roteiro="$root/docs/demo/roteiro-inauguracao.md"
leia="$src_dir/LEIA-ME.md"
atalho="$src_dir/Zeny.cmd"

# require_artifact FILE HINT [zip] : arquivo regular (não symlink), legível, não vazio e, com zip, assinatura PK\x03\x04
# e ZIP íntegro (diretório central e CRC de cada entrada, pelo zipfile do python3; um build interrompido falha).
require_artifact() {
  local file="$1" hint="$2" magic
  [[ -f "$file" && ! -L "$file" && -r "$file" && -s "$file" ]] ||
    die 1 "artefato ausente ou inválido (precisa ser arquivo regular, legível e não vazio): $file; $hint"
  if [[ "${3:-}" == zip ]]; then
    magic="$(head -c 4 -- "$file" | od -An -tx1 | tr -d ' \n')"
    [[ "$magic" == 504b0304 ]] || die 1 "artefato não é um JAR (ZIP) válido: $file; $hint"
    command -v python3 >/dev/null 2>&1 ||
      die 1 "python3 não encontrado: é necessário para validar o JAR antes de montar o pacote"
    python3 -I -c '
import sys, zipfile
try:
    with zipfile.ZipFile(sys.argv[1]) as z:
        ok = zipfile.is_zipfile(sys.argv[1]) and z.testzip() is None
except Exception:
    ok = False
sys.exit(0 if ok else 1)
' "$file" || die 1 "artefato não é um JAR (ZIP) válido (truncado ou corrompido): $file; $hint"
  fi
}

# Antes do rm -rf: um artefato ausente ou inválido deixa o pacote anterior intacto.
require_artifact "$app_jar" "gere com ./gradlew :app:desktopJar" zip
require_artifact "$roteiro" "o roteiro docs/demo/roteiro-inauguracao.md é versionado no front"
require_artifact "$leia" "tools/prod-package/LEIA-ME.md é versionado no front"
require_artifact "$atalho" "tools/prod-package/Zeny.cmd é versionado no front"

rm -rf -- "$pkg"
mkdir -p "$pkg/app" || die 1 "não foi possível criar $pkg"

cp -- "$app_jar" "$pkg/app/zeny-desktop.jar" || die 1 "falha ao copiar zeny-desktop.jar"
cp -- "$leia" "$pkg/LEIA-ME.md" || die 1 "falha ao copiar o LEIA-ME.md"
cp -- "$roteiro" "$pkg/roteiro-inauguracao.md" || die 1 "falha ao copiar o roteiro de inauguração"
# O .cmd do Windows precisa de CRLF; no repositório ele fica em LF (a política de .gitattributes é uma lista fechada).
cp -- "$atalho" "$pkg/Zeny.cmd" || die 1 "falha ao copiar o Zeny.cmd"
sed -i 's/\r$//; s/$/\r/' "$pkg/Zeny.cmd" || die 1 "falha ao converter o Zeny.cmd para CRLF"

# Origem do pacote, sem caminho absoluto. O sha256 é do JAR copiado; não prova que saiu de front_commit.
front_commit="$(git -C "$root" rev-parse HEAD)" || die 1 "não foi possível ler o HEAD do front"
status="$(git -C "$root" status --porcelain --untracked-files=no)" || die 1 "não foi possível ler o git status do front"
front_dirty=false
[[ -z "$status" ]] || front_dirty=true
{
  printf 'front_commit=%s\n' "$front_commit"
  printf 'front_dirty=%s\n' "$front_dirty"
  printf 'server_commit=%s\n' "$commit"
  printf 'zeny-desktop.jar sha256=%s\n' "$(sha256sum <"$pkg/app/zeny-desktop.jar" | cut -d' ' -f1)"
} >"$pkg/VERSAO.txt"

# Salvaguarda: segredos nunca entram no pacote.
if [[ -n "$(find "$pkg" \( -name '.env' -o -name '.env.*' -o -name '*.env' \) -print -quit)" ]]; then
  rm -rf -- "$pkg"
  die 1 "o pacote continha um arquivo .env; removido"
fi

size="$(du -sh "$pkg" | cut -f1)"
printf 'pacote: %s (%s)\n' "$pkg" "$size"
