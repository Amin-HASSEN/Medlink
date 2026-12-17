#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
[ ! -e .env ] || { echo ".env existe déjà" >&2; exit 1; }
umask 077
awk '!/^(MYSQL_ROOT_PASSWORD|AUTH_DB_PASSWORD|APPOINTMENT_DB_PASSWORD|RECORD_DB_PASSWORD|NOTIFICATION_DB_PASSWORD|RABBITMQ_PASSWORD|BOOTSTRAP_ADMIN_PASSWORD|RECORD_KEYS)=/' .env.example > .env
for key in MYSQL_ROOT_PASSWORD AUTH_DB_PASSWORD APPOINTMENT_DB_PASSWORD RECORD_DB_PASSWORD NOTIFICATION_DB_PASSWORD RABBITMQ_PASSWORD BOOTSTRAP_ADMIN_PASSWORD; do
  printf '%s=%s\n' "$key" "$(openssl rand -hex 32)" >> .env
done
printf 'RECORD_KEYS=local-v1:%s\n' "$(openssl rand -base64 32)" >> .env
