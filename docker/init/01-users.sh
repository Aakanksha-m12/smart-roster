#!/bin/bash
# Runs once, on first container start, as root.
# Two users: DDL (Flyway) and DML (runtime). Passwords come from the Compose
# environment (ROSTER_MIGRATOR_PASSWORD / ROSTER_APP_PASSWORD), never from source.

: "${ROSTER_MIGRATOR_PASSWORD:?ROSTER_MIGRATOR_PASSWORD is required}"
: "${ROSTER_APP_PASSWORD:?ROSTER_APP_PASSWORD is required}"

mysql -uroot -p"$MYSQL_ROOT_PASSWORD" <<-EOSQL
CREATE USER IF NOT EXISTS 'roster_migrator'@'%' IDENTIFIED BY '${ROSTER_MIGRATOR_PASSWORD}';
GRANT ALL PRIVILEGES ON rosterdb.* TO 'roster_migrator'@'%';

CREATE USER IF NOT EXISTS 'roster_app'@'%' IDENTIFIED BY '${ROSTER_APP_PASSWORD}';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.* TO 'roster_app'@'%';

FLUSH PRIVILEGES;
EOSQL
