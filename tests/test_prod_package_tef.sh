#!/usr/bin/env bash
# M8 E03 (ADR 0017 e ADR 0018, Global Constraints "Simulador"): o pacote de produção (tools/prod-package/package.sh)
# nunca liga o simulador TEF. Nenhum arquivo de texto do pacote (Zeny.cmd, LEIA-ME.md e os demais) nem da origem em
# tools/prod-package/ cita a propriedade zeny.tef.simulator. O JAR falso leva a propriedade numa entrada, como o JAR
# real (o código a lê), para provar que a varredura olha só os textos; sem servidor nem Docker.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"
source "$ROOT/tests/lib/fixtures.sh"

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

make_fake_server "$tmp/ZenyHotelManager"
srv="$tmp/ZenyHotelManager"
export ZENY_SERVER_REPO="$srv"

front="$tmp/front"
make_fake_front "$front"
write_fake_pin "$front" "$srv" "$FAKE_C1"
_fgit "$front" add -A >/dev/null
_fgit "$front" commit -q --allow-empty -m pin
make_fake_jars "$front"
printf '# Roteiro de inauguração falso\n\nTexto de teste.\n' >"$front/docs/demo/roteiro-inauguracao.md"

# O JAR falso cita a propriedade, como o real.
python3 -I -c '
import sys, zipfile
with zipfile.ZipFile(sys.argv[1], "a") as z:
    z.writestr("com/zeny/desktop/app/tef/TefStation.txt", "zeny.tef.simulator\n")
' "$front/app/build/libs/zeny-desktop.jar"
assert_eq "1" "$(grep -ac 'zeny.tef.simulator' "$front/app/build/libs/zeny-desktop.jar")" "o JAR falso cita a propriedade"

pkg="$front/build/prod-package"
assert_exit 0 "o prod-package.sh sai com 0" -- bash "$front/tools/prod-package/package.sh"
assert_file "$pkg/app/zeny-desktop.jar" "o pacote de produção tem o JAR"
assert_file "$pkg/Zeny.cmd" "o pacote de produção tem o Zeny.cmd"
assert_file "$pkg/LEIA-ME.md" "o pacote de produção tem o LEIA-ME.md"

# Nenhum arquivo de texto do pacote cita o simulador (grep -I pula o JAR, binário).
for texto in zeny.tef.simulator 'tef[._-]simulator'; do
  achados="$(grep -rIil -e "$texto" "$pkg" 2>/dev/null)"
  assert_eq "" "$achados" "nenhum arquivo de texto do pacote de produção cita $texto"
done
assert_eq "" "$(grep -il 'zeny.tef.simulator' "$pkg/Zeny.cmd" "$pkg/LEIA-ME.md")" "Zeny.cmd e LEIA-ME.md não ligam o simulador"

# As variáveis que toda JVM lê (JAVA_TOOL_OPTIONS, JDK_JAVA_OPTIONS e _JAVA_OPTIONS) passariam
# -Dzeny.tef.simulator=true ao app: o Zeny.cmd do pacote as zera antes do start.
cmd_text="$(tr -d '\r' <"$pkg/Zeny.cmd")"
start_line="$(grep -n '^start ' <<<"$cmd_text" | head -1 | cut -d: -f1)"
for var in JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS; do
  set_line="$(grep -nxF "set \"$var=\"" <<<"$cmd_text" | head -1 | cut -d: -f1)"
  if [[ -z "$set_line" || -z "$start_line" ]] || ((set_line >= start_line)); then
    _assert_fail "o Zeny.cmd do pacote zera $var antes de abrir o app"
  fi
done

# A origem do pacote de produção também não cita o simulador.
achados="$(grep -ril -e 'zeny.tef.simulator' -e 'tef[._-]simulator' "$ROOT/tools/prod-package" 2>/dev/null)"
assert_eq "" "$achados" "tools/prod-package/ não cita o simulador"

finish
