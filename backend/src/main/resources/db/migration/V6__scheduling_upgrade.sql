-- ============================================================
--  V6__scheduling_upgrade.sql
--  Status split, off preference policy, relief and cell locks.
-- ============================================================
-- NOT_SCHEDULED meant two different things: "the client is closed" and "there was
-- capacity but nobody used it". The first is CLOSED and credits weekly rest for that
-- person; the second is IDLE_AVAILABLE and does not. Existing rows are migrated to
-- CLOSED because that was the only meaning the old engine ever wrote.
ALTER TABLE roster_day
    MODIFY COLUMN status
        ENUM('WORKING','WEEKLY_OFF','PUBLIC_HOLIDAY','LEAVE','COMP_OFF','UNAVAILABLE',
             'NOT_SCHEDULED','CLOSED','IDLE_AVAILABLE')
        NOT NULL;

UPDATE roster_day SET status = 'CLOSED' WHERE status = 'NOT_SCHEDULED';

-- Relief is a temporary assignment: the person helps a brand today without changing
-- their master-data assignment. Locks protect a manual edit from a later repair.
-- Split into one statement per column: TiDB resolves each ADD COLUMN before the
-- columns introduced earlier in the same ALTER exist.
ALTER TABLE roster_day ADD COLUMN is_relief BOOLEAN NOT NULL DEFAULT FALSE AFTER note;
ALTER TABLE roster_day ADD COLUMN relief_reason VARCHAR(255) NULL AFTER is_relief;
ALTER TABLE roster_day ADD COLUMN is_locked BOOLEAN NOT NULL DEFAULT FALSE AFTER relief_reason;
ALTER TABLE roster_day ADD COLUMN locked_by BIGINT NULL AFTER is_locked;
ALTER TABLE roster_day ADD COLUMN locked_at DATETIME NULL AFTER locked_by;
ALTER TABLE roster_day ADD COLUMN lock_reason VARCHAR(255) NULL AFTER locked_at;
ALTER TABLE roster_day ADD CONSTRAINT fk_rd_locked_by FOREIGN KEY (locked_by) REFERENCES app_user (id);

-- One preference model instead of the flexible boolean. Backfill is deliberately
-- lossless: flexible staff were ignored by the placer, everyone else counted as a
-- soft preference. FIXED is opt-in through the admin screen.
ALTER TABLE weekly_off_policy
    ADD COLUMN policy ENUM('FIXED','PREFERRED','FLEXIBLE') NOT NULL DEFAULT 'FLEXIBLE'
        AFTER flexible;

UPDATE weekly_off_policy
SET policy = CASE WHEN flexible THEN 'FLEXIBLE' ELSE 'PREFERRED' END;

-- A repair version points at the version it was derived from, so the diff view can
-- explain what changed and why.
ALTER TABLE roster ADD COLUMN repair_of_id BIGINT NULL AFTER parent_roster_id;
ALTER TABLE roster ADD CONSTRAINT fk_roster_repair FOREIGN KEY (repair_of_id) REFERENCES roster (id);
