#!/usr/bin/env bash
# Atalho do notebook para a ação do operador do provedor falso do zeny-front: repassa os argumentos ao serviço
# fake-psp-acao do override (docker compose run), o mesmo comando que o Windows usa pelo LEIA-ME.
# Uso: fake-psp.sh listar | aprovar <pix|devolucao|terminal|preautorizacao|captura|estorno|liberacao> [id]
#      | recusar <mesmos tipos> [id] | falhar preautorizacao
set -u
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/lib.sh"

compose --profile zeny-front-acoes run --rm fake-psp-acao "$@"
