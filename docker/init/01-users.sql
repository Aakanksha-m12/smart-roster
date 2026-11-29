-- Runs once, on first container start, as root.
-- Two users: DDL (Flyway) and DML (runtime).

CREATE USER IF NOT EXISTS 'roster_migrator'@'%' IDENTIFIED BY 'migratorpw';
GRANT ALL PRIVILEGES ON rosterdb.* TO 'roster_migrator'@'%';

CREATE USER IF NOT EXISTS 'roster_app'@'%' IDENTIFIED BY 'apppw';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.* TO 'roster_app'@'%';

FLUSH PRIVILEGES;
