#!/usr/bin/env bash
# Lê demo-seed/build/libs/zeny-load.jar já gerado (M7 E17). Não chama o Gradle; sem JAR, sai com 77. Nenhum caso fala
# com servidor: todos param antes da sessão.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/tests/lib/assert.sh"

jar="$ROOT/demo-seed/build/libs/zeny-load.jar"
if [[ ! -f "$jar" ]]; then
  skip_case "zeny-load.jar inexistente (rode ./gradlew :demo-seed:loadJar)"
  exit 77
fi
for t in unzip zipinfo java timeout; do
  command -v "$t" >/dev/null || { skip_case "falta $t"; exit 77; }
done

# O build liga o loadJar ao assemble por uma linha própria, sem tocar a do seedJar.
kts="$(sed -E 's@^\s*//.*$@@' "$ROOT/demo-seed/build.gradle.kts")"
assert_contains "$kts" 'tasks.assemble { dependsOn(loadJar) }' "assemble depende do loadJar"
assert_contains "$kts" 'tasks.assemble { dependsOn(seedJar) }' "assemble continua dependendo do seedJar"
assert_contains "$kts" 'archiveFileName = "zeny-load.jar"' "o loadJar se chama zeny-load.jar"
assert_contains "$kts" 'tasks.register<JavaExec>("load")' "load é uma JavaExec"

names="$(zipinfo -1 "$jar")"
assert_eq "" "$(sort <<<"$names" | uniq -d)" "sem entradas duplicadas"
assert_eq "" "$(grep -Ei -e 'module-info\.class$' -e '^META-INF/[^/]+\.(SF|DSA|RSA|EC)$' <<<"$names")" "sem module-info nem assinaturas"
mf="$(unzip -p "$jar" META-INF/MANIFEST.MF | tr -d '\r')"
assert_contains "$mf" "Main-Class: com.zeny.desktop.seed.load.LoadMainKt" "manifesto com a Main-Class da carga"
assert_contains "$mf" "Multi-Release: true" "manifesto Multi-Release (dependências multi-release)"
assert_contains "$names" "com/zeny/desktop/seed/load/LoadMainKt.class" "LoadMainKt no JAR"
assert_contains "$names" "com/zeny/desktop/core/ZenyCore.class" "classes do core no JAR"
assert_contains "$names" "kotlinx/serialization/json/Json.class" "serialização kotlinx no JAR"
assert_contains "$names" "io/ktor/client/HttpClient.class" "classes do Ktor no JAR"
eng="$(unzip -p "$jar" META-INF/services/io.ktor.client.HttpClientEngineContainer 2>/dev/null | tr -d '\r')"
assert_contains "$eng" "io.ktor.client.engine.java.JavaHttpEngineContainer" "serviço do engine Java do Ktor"

sem_slf4j() { grep -v '^SLF4J' <<<"$1"; }

# --help: stdout com o uso, nada no stderr.
out="$(timeout 30 java -jar "$jar" --help 2>/dev/null)"
assert_eq "0" "$?" "--help sai com 0"
assert_contains "$out" "--template" "--help lista --template"
assert_contains "$out" "ZENY_LOAD_ADMIN_PASSWORD" "--help cita a variável da senha"
assert_eq "" "$(sem_slf4j "$(timeout 30 java -jar "$jar" --help 2>&1 >/dev/null)")" "--help sem nada no stderr"

# --template grava o modelo e não sobrescreve.
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
timeout 30 java -jar "$jar" --template "$tmp/carga.json" >/dev/null 2>&1
assert_eq "0" "$?" "--template sai com 0"
assert_file "$tmp/carga.json" "--template grava o modelo"
assert_contains "$(cat "$tmp/carga.json" 2>/dev/null)" '"version": 1' "o modelo traz a versão"
printf 'meu arquivo' >"$tmp/meu.json"
timeout 30 java -jar "$jar" --template "$tmp/meu.json" >/dev/null 2>&1
assert_eq "1" "$?" "--template sobre arquivo existente sai com 1"
assert_eq "meu arquivo" "$(cat "$tmp/meu.json")" "--template não sobrescreve"

# Uso inválido: 2, sem ecoar a senha passada como argumento.
secret="FAKE-SENHA-$(head -c 9 /dev/urandom | base64 | tr -dc 'A-Za-z0-9')"
err="$(timeout 30 java -jar "$jar" --file "$tmp/carga.json" --admin-password "$secret" 2>&1 >/dev/null)"
assert_eq "2" "$?" "senha na linha de comando sai com 2"
assert_not_contains "$err" "$secret" "senha na linha de comando não é ecoada"
assert_contains "$err" "Senhas só por variável de ambiente" "senha na linha de comando recusada em pt-BR"
err="$(
  export "ZENY_LOAD_ADMIN_PASSWORD=$secret"
  timeout 30 java -jar "$jar" --file "$tmp/carga.json" --server http://hotel.exemplo.com --admin-login admin 2>&1 >/dev/null
)"
assert_eq "2" "$?" "http:// fora da rede local sai com 2"
assert_contains "$err" "Endereço sem criptografia fora da rede local" "http:// fora da rede local recusado"
assert_not_contains "$err" "$secret" "endereço recusado sem ecoar a senha"

# Arquivo recusado: 1, todos os erros com o caminho, sem pilha e sem falar com o servidor.
printf '{ "version": 2, "departments": [ { "nome": "X" } ] }' >"$tmp/ruim.json"
err="$(
  export "ZENY_LOAD_ADMIN_PASSWORD=$secret"
  timeout 30 java -jar "$jar" --file "$tmp/ruim.json" --server http://127.0.0.1:1 --admin-login admin 2>&1 >/dev/null
)"
assert_eq "1" "$?" "arquivo recusado sai com 1"
assert_contains "$err" "nada foi gravado" "arquivo recusado avisa que nada foi gravado"
assert_contains "$err" '$.version: Versão não suportada; use 1.' "erro da versão com o caminho"
assert_contains "$err" '$.departments[0].nome: Chave desconhecida.' "erro da chave com o caminho"
assert_not_contains "$err" "Exception" "sem nome de exceção"
assert_not_contains "$err" "$secret" "arquivo recusado sem ecoar a senha"

finish
