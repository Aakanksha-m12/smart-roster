-- ============================================================
--  V1__schema.sql  |  Smart Roster Management System
--  MySQL 8.0 / 8.4  -  InnoDB  -  utf8mb4
-- ============================================================

SET NAMES utf8mb4;

-- ---------- 1. Organisation ----------
CREATE TABLE pod (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  name             VARCHAR(60)  NOT NULL,
  description      VARCHAR(255) NULL,
  lead_employee_id BIGINT       NULL,
  created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_pod_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE employee (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  code            VARCHAR(16)  NOT NULL,
  full_name       VARCHAR(120) NOT NULL,
  email           VARCHAR(160) NOT NULL,
  pod_id          BIGINT       NOT NULL,
  role_title      VARCHAR(60)  NULL,
  employment_type ENUM('FULL_TIME','PART_TIME','CONTRACT') NOT NULL DEFAULT 'FULL_TIME',
  status          ENUM('ACTIVE','INACTIVE','BENCH') NOT NULL DEFAULT 'ACTIVE',
  joined_on       DATE         NULL,
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_emp_code (code),
  UNIQUE KEY uq_emp_email (email),
  KEY idx_emp_pod (pod_id),
  CONSTRAINT fk_emp_pod FOREIGN KEY (pod_id) REFERENCES pod (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE app_user (
  id                   BIGINT       NOT NULL AUTO_INCREMENT,
  email                VARCHAR(160) NOT NULL,
  password_hash        VARCHAR(100) NOT NULL,
  display_name         VARCHAR(120) NOT NULL,
  role                 ENUM('ADMIN','POD_LEAD','EMPLOYEE') NOT NULL DEFAULT 'EMPLOYEE',
  employee_id          BIGINT       NULL,
  pod_id               BIGINT       NULL,
  enabled              BOOLEAN      NOT NULL DEFAULT TRUE,
  must_change_password BOOLEAN      NOT NULL DEFAULT FALSE,
  last_login_at        DATETIME     NULL,
  created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_user_email (email),
  UNIQUE KEY uq_user_employee (employee_id),
  CONSTRAINT fk_user_emp FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE SET NULL,
  CONSTRAINT fk_user_pod FOREIGN KEY (pod_id) REFERENCES pod (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE brand (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  code          VARCHAR(12)  NOT NULL,
  name          VARCHAR(120) NOT NULL,
  owning_pod_id BIGINT       NULL,
  timezone      VARCHAR(40)  NOT NULL DEFAULT 'Asia/Kolkata',
  status        ENUM('LIVE','ONBOARDING','PAUSED') NOT NULL DEFAULT 'LIVE',
  PRIMARY KEY (id),
  UNIQUE KEY uq_brand_code (code),
  UNIQUE KEY uq_brand_name (name),
  CONSTRAINT fk_brand_pod FOREIGN KEY (owning_pod_id) REFERENCES pod (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE process (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  code        VARCHAR(16)  NOT NULL,
  name        VARCHAR(60)  NOT NULL,
  description VARCHAR(255) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_process_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE operating_calendar (
  id                      BIGINT      NOT NULL AUTO_INCREMENT,
  code                    VARCHAR(24) NOT NULL,
  name                    VARCHAR(60) NOT NULL,
  weekday_mask            TINYINT UNSIGNED NOT NULL DEFAULT 127,
  works_on_public_holiday BOOLEAN     NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  UNIQUE KEY uq_cal_code (code),
  CONSTRAINT ck_cal_mask CHECK (weekday_mask BETWEEN 1 AND 127)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------- 2. Demand ----------
CREATE TABLE brand_process (
  id                    BIGINT NOT NULL AUTO_INCREMENT,
  brand_id              BIGINT NOT NULL,
  process_id            BIGINT NOT NULL,
  operating_calendar_id BIGINT NOT NULL,
  min_headcount         INT    NOT NULL DEFAULT 1,
  priority              INT    NOT NULL DEFAULT 100,
  created_at            DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_bp (brand_id, process_id),
  KEY idx_bp_process (process_id),
  CONSTRAINT fk_bp_brand   FOREIGN KEY (brand_id) REFERENCES brand (id),
  CONSTRAINT fk_bp_process FOREIGN KEY (process_id) REFERENCES process (id),
  CONSTRAINT fk_bp_cal     FOREIGN KEY (operating_calendar_id) REFERENCES operating_calendar (id),
  CONSTRAINT ck_bp_min CHECK (min_headcount >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE coverage_override (
  id                  BIGINT       NOT NULL AUTO_INCREMENT,
  brand_process_id    BIGINT       NOT NULL,
  day                 DATE         NOT NULL,
  required_headcount  INT          NOT NULL,
  reason              VARCHAR(255) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_override (brand_process_id, day),
  CONSTRAINT fk_cov_bp FOREIGN KEY (brand_process_id) REFERENCES brand_process (id) ON DELETE CASCADE,
  CONSTRAINT ck_cov_req CHECK (required_headcount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE public_holiday (
  id       BIGINT      NOT NULL AUTO_INCREMENT,
  day      DATE        NOT NULL,
  name     VARCHAR(80) NOT NULL,
  brand_id BIGINT      NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_holiday (day, brand_id),
  CONSTRAINT fk_holiday_brand FOREIGN KEY (brand_id) REFERENCES brand (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------- 3. Supply ----------
CREATE TABLE assignment (
  id               BIGINT   NOT NULL AUTO_INCREMENT,
  employee_id      BIGINT   NOT NULL,
  brand_process_id BIGINT   NOT NULL,
  allocation_pct   INT      NOT NULL DEFAULT 100,
  is_primary       BOOLEAN  NOT NULL DEFAULT FALSE,
  effective_from   DATE     NOT NULL,
  effective_to     DATE     NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_asg (employee_id, brand_process_id, effective_from),
  KEY idx_asg_emp (employee_id, effective_from, effective_to),
  KEY idx_asg_bp (brand_process_id),
  CONSTRAINT fk_asg_emp FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE CASCADE,
  CONSTRAINT fk_asg_bp  FOREIGN KEY (brand_process_id) REFERENCES brand_process (id) ON DELETE CASCADE,
  CONSTRAINT ck_asg_pct CHECK (allocation_pct BETWEEN 1 AND 100),
  CONSTRAINT ck_asg_dates CHECK (effective_to IS NULL OR effective_to >= effective_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE employee_eligibility (
  id          BIGINT NOT NULL AUTO_INCREMENT,
  employee_id BIGINT NOT NULL,
  process_id  BIGINT NOT NULL,
  level       ENUM('PRIMARY','TRAINED','SHADOW') NOT NULL DEFAULT 'TRAINED',
  PRIMARY KEY (id),
  UNIQUE KEY uq_elig (employee_id, process_id),
  CONSTRAINT fk_elig_emp FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE CASCADE,
  CONSTRAINT fk_elig_proc FOREIGN KEY (process_id) REFERENCES process (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE weekly_off_policy (
  employee_id    BIGINT      NOT NULL,
  rule           ENUM('ROLLING_7','ONE_PER_ISO_WEEK') NOT NULL DEFAULT 'ROLLING_7',
  offs_per_week  INT         NOT NULL DEFAULT 1,
  preferred_days VARCHAR(20) NOT NULL DEFAULT 'SUN',
  flexible       BOOLEAN     NOT NULL DEFAULT TRUE,
  PRIMARY KEY (employee_id),
  CONSTRAINT fk_wop_emp FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE CASCADE,
  CONSTRAINT ck_wop_offs CHECK (offs_per_week BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE leave_request (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  employee_id      BIGINT       NOT NULL,
  leave_type       ENUM('ANNUAL','SICK','UNPAID','COMP_OFF') NOT NULL DEFAULT 'ANNUAL',
  from_date        DATE         NOT NULL,
  to_date          DATE         NOT NULL,
  reason           VARCHAR(255) NULL,
  status           ENUM('PENDING','APPROVED','REJECTED','CANCELLED','ESCALATED') NOT NULL DEFAULT 'PENDING',
  requested_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  decided_by       BIGINT       NULL,
  decided_at       DATETIME     NULL,
  decision_note    VARCHAR(255) NULL,
  override_blocker BOOLEAN      NOT NULL DEFAULT FALSE,
  PRIMARY KEY (id),
  KEY idx_leave_emp (employee_id, from_date, to_date, status),
  KEY idx_leave_status (status),
  CONSTRAINT fk_leave_emp     FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE CASCADE,
  CONSTRAINT fk_leave_decider FOREIGN KEY (decided_by) REFERENCES app_user (id),
  CONSTRAINT ck_leave_dates CHECK (to_date >= from_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE availability_block (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  employee_id BIGINT       NOT NULL,
  from_date   DATE         NOT NULL,
  to_date     DATE         NOT NULL,
  kind        ENUM('TRAINING','MEETING','PERSONAL','OTHER') NOT NULL DEFAULT 'OTHER',
  note        VARCHAR(255) NULL,
  PRIMARY KEY (id),
  KEY idx_avail_emp (employee_id, from_date, to_date),
  CONSTRAINT fk_avail_emp FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE CASCADE,
  CONSTRAINT ck_avail_dates CHECK (to_date >= from_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE comp_off_policy (
  id                       BIGINT  NOT NULL AUTO_INCREMENT,
  earns_on_weekly_off      BOOLEAN NOT NULL DEFAULT TRUE,
  earns_on_public_holiday  BOOLEAN NOT NULL DEFAULT TRUE,
  expiry_days              INT     NOT NULL DEFAULT 90,
  active                   BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------- 4. Roster ----------
CREATE TABLE roster (
  id               BIGINT     NOT NULL AUTO_INCREMENT,
  roster_month       CHAR(7)    NOT NULL,
  version          INT        NOT NULL DEFAULT 1,
  parent_roster_id BIGINT     NULL,
  status           ENUM('DRAFT','PUBLISHED','ARCHIVED') NOT NULL DEFAULT 'DRAFT',
  config_hash      CHAR(64)   NOT NULL,
  seed             BIGINT     NOT NULL,
  scoring_version  INT        NOT NULL DEFAULT 1,
  score            BIGINT     NULL,
  gap_lower_bound  INT        NULL,
  generated_at     DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  published_at     DATETIME   NULL,
  published_by     BIGINT     NULL,
  row_version      INT        NOT NULL DEFAULT 0,
  PRIMARY KEY (id),
  UNIQUE KEY uq_roster (roster_month, version),
  KEY idx_roster_status (roster_month, status),
  CONSTRAINT fk_roster_parent FOREIGN KEY (parent_roster_id) REFERENCES roster (id),
  CONSTRAINT fk_roster_pub    FOREIGN KEY (published_by) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE roster_day (
  id          BIGINT NOT NULL AUTO_INCREMENT,
  roster_id   BIGINT NOT NULL,
  employee_id BIGINT NOT NULL,
  day         DATE   NOT NULL,
  status      ENUM('WORKING','WEEKLY_OFF','PUBLIC_HOLIDAY','LEAVE','COMP_OFF','UNAVAILABLE') NOT NULL,
  brand_id    BIGINT NULL,
  is_manual   BOOLEAN NOT NULL DEFAULT FALSE,
  note        VARCHAR(255) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_rd (roster_id, employee_id, day),
  KEY idx_rd_cov (roster_id, day, brand_id, status),
  KEY idx_rd_emp (employee_id, day),
  CONSTRAINT fk_rd_roster FOREIGN KEY (roster_id) REFERENCES roster (id) ON DELETE CASCADE,
  CONSTRAINT fk_rd_emp    FOREIGN KEY (employee_id) REFERENCES employee (id),
  CONSTRAINT fk_rd_brand  FOREIGN KEY (brand_id) REFERENCES brand (id),
  CONSTRAINT ck_rd_brand  CHECK ((status = 'WORKING' AND brand_id IS NOT NULL) OR (status <> 'WORKING'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE roster_coverage (
  roster_id        BIGINT NOT NULL,
  brand_process_id BIGINT NOT NULL,
  day              DATE   NOT NULL,
  required_headcount INT  NOT NULL,
  covered            INT  NOT NULL,
  PRIMARY KEY (roster_id, brand_process_id, day),
  CONSTRAINT fk_rc_roster FOREIGN KEY (roster_id) REFERENCES roster (id) ON DELETE CASCADE,
  CONSTRAINT fk_rc_bp     FOREIGN KEY (brand_process_id) REFERENCES brand_process (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE roster_job (
  id          BIGINT     NOT NULL AUTO_INCREMENT,
  roster_month  CHAR(7)    NOT NULL,
  status      ENUM('RUNNING','DONE','FAILED') NOT NULL DEFAULT 'RUNNING',
  started_by  BIGINT     NOT NULL,
  started_at  DATETIME   NOT NULL DEFAULT CURRENT_TIMESTAMP,
  finished_at DATETIME   NULL,
  message     VARCHAR(500) NULL,
  running_key VARCHAR(7) GENERATED ALWAYS AS (IF(status = 'RUNNING', roster_month, NULL)) STORED,
  PRIMARY KEY (id),
  UNIQUE KEY uq_running (running_key),
  CONSTRAINT fk_job_user FOREIGN KEY (started_by) REFERENCES app_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE conflict (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  roster_id        BIGINT       NOT NULL,
  type             VARCHAR(40)  NOT NULL,
  severity         ENUM('BLOCKER','WARNING','INFO') NOT NULL,
  employee_id      BIGINT       NULL,
  brand_process_id BIGINT       NULL,
  day              DATE         NULL,
  message          VARCHAR(500) NOT NULL,
  resolution_state ENUM('OPEN','ACKNOWLEDGED','RESOLVED','ACCEPTED') NOT NULL DEFAULT 'OPEN',
  detected_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  KEY idx_conflict_roster (roster_id, severity, type),
  CONSTRAINT fk_conf_roster FOREIGN KEY (roster_id) REFERENCES roster (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------- 5. Audit, comp-off, auth ----------
CREATE TABLE audit_log (
  id            BIGINT       NOT NULL AUTO_INCREMENT,
  actor_user_id BIGINT       NULL,
  actor_label   VARCHAR(120) NOT NULL,
  action        VARCHAR(60)  NOT NULL,
  entity_type   VARCHAR(40)  NOT NULL,
  entity_id     VARCHAR(40)  NULL,
  detail        JSON         NULL,
  ip_address    VARCHAR(45)  NULL,
  created_at    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_audit_entity (entity_type, entity_id),
  KEY idx_audit_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;



CREATE TABLE comp_off_ledger (
  id               BIGINT       NOT NULL AUTO_INCREMENT,
  employee_id      BIGINT       NOT NULL,
  earned_on        DATE         NOT NULL,
  source_roster_id BIGINT       NULL,
  status           ENUM('EARNED','AVAILED','EXPIRED','REVOKED') NOT NULL DEFAULT 'EARNED',
  availed_on       DATE         NULL,
  expires_on       DATE         NULL,
  note             VARCHAR(255) NULL,
  created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_comp_credit (employee_id, earned_on, source_roster_id),
  KEY idx_comp_emp (employee_id, status),
  CONSTRAINT fk_comp_emp    FOREIGN KEY (employee_id) REFERENCES employee (id) ON DELETE CASCADE,
  CONSTRAINT fk_comp_roster FOREIGN KEY (source_roster_id) REFERENCES roster (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE login_attempt (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  username     VARCHAR(160) NOT NULL,
  ip_address   VARCHAR(45)  NULL,
  success      BOOLEAN      NOT NULL,
  attempted_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (id),
  KEY idx_login_user (username, attempted_at),
  KEY idx_login_ip (ip_address, attempted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------- 6. Spring Session (JDBC) ----------
CREATE TABLE SPRING_SESSION (
  PRIMARY_ID            CHAR(36) NOT NULL,
  SESSION_ID            CHAR(36) NOT NULL,
  CREATION_TIME         BIGINT   NOT NULL,
  LAST_ACCESS_TIME      BIGINT   NOT NULL,
  MAX_INACTIVE_INTERVAL INT      NOT NULL,
  EXPIRY_TIME           BIGINT   NOT NULL,
  PRINCIPAL_NAME        VARCHAR(100) NULL,
  CONSTRAINT SPRING_SESSION_PK PRIMARY KEY (PRIMARY_ID)
) ENGINE=InnoDB ROW_FORMAT=DYNAMIC;

CREATE UNIQUE INDEX SPRING_SESSION_IX1 ON SPRING_SESSION (SESSION_ID);
CREATE INDEX SPRING_SESSION_IX2 ON SPRING_SESSION (EXPIRY_TIME);
CREATE INDEX SPRING_SESSION_IX3 ON SPRING_SESSION (PRINCIPAL_NAME);

CREATE TABLE SPRING_SESSION_ATTRIBUTES (
  SESSION_PRIMARY_ID CHAR(36)     NOT NULL,
  ATTRIBUTE_NAME     VARCHAR(200) NOT NULL,
  ATTRIBUTE_BYTES    BLOB         NOT NULL,
  CONSTRAINT SPRING_SESSION_ATTRIBUTES_PK PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
  CONSTRAINT SPRING_SESSION_ATTRIBUTES_FK FOREIGN KEY (SESSION_PRIMARY_ID)
    REFERENCES SPRING_SESSION (PRIMARY_ID) ON DELETE CASCADE
) ENGINE=InnoDB ROW_FORMAT=DYNAMIC;

-- ---------- 7. Circular foreign keys ----------
ALTER TABLE pod
  ADD CONSTRAINT fk_pod_lead FOREIGN KEY (lead_employee_id)
  REFERENCES employee (id) ON DELETE SET NULL;

-- append-only: roster_app has SELECT and INSERT only on audit_log.
-- Enforced by grant, applied after migration: docker/hardening/10-app-grants.sql