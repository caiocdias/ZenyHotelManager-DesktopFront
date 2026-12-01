#!/usr/bin/env bash
# Env falso do compose do servidor em db424c51c752: o write_test_env mais as variáveis novas do pin
# (superusuário do banco, backup e espelho). Valores fictícios. Para `source` depois de fixtures.sh.

# write_pin_env FILE [KEY=VALUE...]
write_pin_env() {
  local file="$1"
  shift
  write_test_env "$file" \
    ZENY_DB_ADMIN_USERNAME=zeny_admin_test \
    ZENY_DB_ADMIN_PASSWORD=senha-admin-db-teste \
    ZENY_BACKUP_CIPHER_PASS=cifra-teste \
    ZENY_BACKUP_S3_ACCESS_KEY=backup-teste \
    ZENY_BACKUP_S3_SECRET_KEY=segredo-backup-teste \
    ZENY_STORAGE_MIRROR_ACCESS_KEY=espelho-teste \
    ZENY_STORAGE_MIRROR_SECRET_KEY=segredo-espelho-teste \
    ZENY_BACKUP_TARGET_ROOT_USER=raiz-teste \
    ZENY_BACKUP_TARGET_ROOT_PASSWORD=senha-raiz-teste \
    "$@"
}
