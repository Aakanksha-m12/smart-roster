-- Run ONCE as root, after Flyway has created every table.
-- Replaces the broad schema grant with per-table grants, so roster_app
-- has no UPDATE or DELETE privilege on audit_log.
--
-- If your runtime user is not named roster_app (many managed MySQL providers create a
-- different user), replace every roster_app below with that username before running.
--
--   docker exec -i roster-mysql mysql -uroot -prootpw < docker/hardening/10-app-grants.sql

REVOKE IF EXISTS ALL PRIVILEGES ON rosterdb.* FROM 'roster_app'@'%';

-- business tables: full DML
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.pod                     TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.employee                TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.app_user                TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.brand                   TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.process                 TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.operating_calendar      TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.brand_process           TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.coverage_override       TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.public_holiday          TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.assignment              TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.employee_eligibility    TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.weekly_off_policy       TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.leave_request           TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.availability_block      TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.comp_off_policy         TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.comp_off_ledger         TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.roster                  TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.roster_day              TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.roster_coverage         TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.roster_job              TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.conflict                TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.login_attempt           TO 'roster_app'@'%';

-- sessions
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.SPRING_SESSION            TO 'roster_app'@'%';
GRANT SELECT, INSERT, UPDATE, DELETE ON rosterdb.SPRING_SESSION_ATTRIBUTES TO 'roster_app'@'%';

-- append-only: no UPDATE, no DELETE, ever
GRANT SELECT, INSERT ON rosterdb.audit_log TO 'roster_app'@'%';

FLUSH PRIVILEGES;
