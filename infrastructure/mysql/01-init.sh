#!/bin/sh
set -eu

mysql --protocol=socket -uroot -p"$MYSQL_ROOT_PASSWORD" <<'SQL'
CREATE DATABASE IF NOT EXISTS medilink_auth_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS medilink_appointments_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS medilink_records_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS medilink_notifications_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
SQL

create_user() {
  case "$3" in
    ''|*[!a-zA-Z0-9_-]*) echo "Invalid database password format for $1" >&2; exit 1 ;;
  esac
  mysql --protocol=socket -uroot -p"$MYSQL_ROOT_PASSWORD" <<SQL
CREATE USER IF NOT EXISTS '$1'@'%' IDENTIFIED BY '$3';
GRANT ALL PRIVILEGES ON \`$2\`.* TO '$1'@'%';
SQL
}
create_user medilink_auth medilink_auth_db "$AUTH_DB_PASSWORD"
create_user medilink_appointments medilink_appointments_db "$APPOINTMENT_DB_PASSWORD"
create_user medilink_records medilink_records_db "$RECORD_DB_PASSWORD"
create_user medilink_notifications medilink_notifications_db "$NOTIFICATION_DB_PASSWORD"
