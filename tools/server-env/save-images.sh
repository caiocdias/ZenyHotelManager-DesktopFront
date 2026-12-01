#!/usr/bin/env bash
# Grava num único tar as imagens dos serviços que o front sobe (zeny-hotel-manager:<tag> e zeny-postgres:<tag> no
# lugar de :dev, mais as de terceiros e as do provedor falso da demonstração), sem as dos serviços de operação.
# Uso: save-images.sh [OUT]   (padrão: build/demo-package/images/zeny-server-images.tar)
set -u
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

(($# <= 1)) || die 2 "uso: save-images.sh [OUT]"
tag="$(server_tag)" || exit "$?"
tree="$(ensure_server_tree)" || exit "$?"
out="${1:-}"
if [[ -z "$out" ]]; then
  main="$(front_main_checkout)" || exit "$?"
  out="$main/build/demo-package/images/zeny-server-images.tar"
fi

# Só as imagens dos serviços que o up.sh sobe (ZENY_FRONT_SERVICES); as dos serviços de operação (backup,
# espelho, prometheus, alertmanager, destino simulado) ficam fora. As do próprio servidor trocam :dev pela tag.
images=()
while IFS= read -r img; do
  case "$img" in
    zeny-hotel-manager:dev) img="zeny-hotel-manager:$tag" ;;
    zeny-postgres:dev) img="zeny-postgres:$tag" ;;
  esac
  dup=0
  for seen in "${images[@]+"${images[@]}"}"; do [[ "$seen" == "$img" ]] && dup=1; done
  ((dup)) || images+=("$img")
done < <(awk -v services="${ZENY_FRONT_SERVICES[*]}" '
  BEGIN { n = split(services, a, " "); for (i = 1; i <= n; i++) want[a[i]] = 1 }
  /^services:/ { in_services = 1; next }
  /^[^ #]/ { in_services = 0 }
  in_services && /^  [A-Za-z0-9_.-]+:[[:space:]]*$/ { svc = $1; sub(/:$/, "", svc); next }
  in_services && /^    image:/ && (svc in want) {
    img = $0; sub(/^    image:/, "", img); sub(/#.*/, "", img); gsub(/[[:space:]"\047]/, "", img)
    if (img != "") print img
  }
' "$tree/docker/compose.yaml")
# O provedor falso (M8 E01) vem do override do front, não do compose do servidor: o mock (fake-psp) e a ação do
# operador (fake-psp-acao, de um profile que o up não liga) também entram no tar, para o uso sem internet.
while IFS= read -r img; do
  dup=0
  for seen in "${images[@]+"${images[@]}"}"; do [[ "$seen" == "$img" ]] && dup=1; done
  ((dup)) || images+=("$img")
done < <(awk '
  /^services:/ { in_services = 1; next }
  /^[^ #]/ { in_services = 0 }
  in_services && /^  [A-Za-z0-9_.-]+:[[:space:]]*$/ { svc = $1; sub(/:$/, "", svc); next }
  in_services && /^    image:/ && (svc == "fake-psp" || svc == "fake-psp-acao") {
    img = $0; sub(/^    image:/, "", img); sub(/#.*/, "", img); gsub(/[[:space:]"\047]/, "", img)
    if (img != "") print img
  }
' "$_SERVER_ENV_DIR/compose.override.yaml")
((${#images[@]} > 0)) || die 2 "nenhuma imagem encontrada em $tree/docker/compose.yaml"

missing=()
for img in "${images[@]}"; do
  docker image inspect "$img" >/dev/null 2>&1 || missing+=("$img")
done
if ((${#missing[@]} > 0)); then
  printf 'erro: imagens ausentes:\n' >&2
  printf '  %s\n' "${missing[@]}" >&2
  printf 'rode tools/server-env/up.sh --build (zeny-hotel-manager) ou docker pull <imagem> e tente de novo\n' >&2
  exit 2
fi

# Imagem fixada por digest (repo:tag@sha256:...): o `docker save` a grava sem nome, e o `docker load` sem internet não
# devolve a referência `repo:tag@sha256:...` do compose (o `up --pull never` não acharia a imagem). Um `docker tag`
# local para `repo:tag` dá o nome ao que vai no tar. O daemon é compartilhado (servidor, outros projetos): a tag global
# só é criada se estiver ausente; se já existe e aponta para o mesmo ID, nada a fazer; se aponta para outra imagem,
# avisa, não a troca e grava a referência com digest (o tar fica sem nome para ela).
names=()
for img in "${images[@]}"; do
  if [[ "$img" == *@sha256:* ]]; then
    name="${img%@*}"
    if ! docker image inspect "$name" >/dev/null 2>&1; then
      docker tag "$img" "$name" || die 1 "falha ao nomear a imagem $name (digest ${img#*@})"
      names+=("$name")
    elif [[ "$(docker image inspect --format '{{.Id}}' "$name" 2>/dev/null)" == "$(docker image inspect --format '{{.Id}}' "$img" 2>/dev/null)" ]]; then
      names+=("$name")
    else
      printf 'aviso: a tag %s já aponta para outra imagem; não foi trocada. O tar leva %s sem nome: sem internet, o docker load não a devolve ao compose (rode docker pull %s antes, ou apague a tag local).\n' \
        "$name" "$img" "$img" >&2
      names+=("$img")
    fi
  else
    names+=("$img")
  fi
done

mkdir -p "$(dirname "$out")" || die 1 "não foi possível criar o diretório de $out"
docker save -o "$out" "${names[@]}" || die 1 "falha ao gravar $out"
printf 'imagens gravadas em %s\n' "$out"
