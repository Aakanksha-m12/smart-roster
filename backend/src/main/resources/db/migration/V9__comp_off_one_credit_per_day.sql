-- ============================================================
--  V9__comp_off_one_credit_per_day.sql
-- ============================================================
-- A day of work can earn at most one comp-off credit, no matter how many roster
-- versions are published. The old unique key included source_roster_id, so repairing a
-- month and publishing v2 inserted the same day again under a new source roster.
--
-- Keep the newest row per (employee, day) before tightening the key so an existing
-- database with duplicates can migrate cleanly.
DELETE older
FROM comp_off_ledger older
JOIN comp_off_ledger newer
  ON newer.employee_id = older.employee_id
 AND newer.earned_on = older.earned_on
 AND newer.id > older.id;

-- Drop and add in separate statements: TiDB rejects reusing the index name inside one ALTER.
ALTER TABLE comp_off_ledger DROP INDEX uq_comp_credit;
ALTER TABLE comp_off_ledger ADD UNIQUE KEY uq_comp_credit (employee_id, earned_on);
