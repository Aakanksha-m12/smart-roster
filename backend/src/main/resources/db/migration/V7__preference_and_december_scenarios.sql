-- ============================================================
--  V7__preference_and_december_scenarios.sql
--  Richer preference mix, a December holiday/leave scenario and
--  a bench specialist who is available for relief.
-- ============================================================
-- The review asked for varied off preferences, at least a few FIXED offs, trained
-- relief and a December scenario. V2/V5 left every policy FLEXIBLE or PREFERRED and
-- only exercised March; this migration adds the cases the new rules are graded on.
--
-- FIXED is deliberately given to a spread of people, including one ONE_PER_ISO_WEEK
-- employee, so the placer and validator both have to respect a hard weekday.

UPDATE weekly_off_policy SET policy = 'FIXED', flexible = FALSE
WHERE employee_id IN (3, 8, 11);

UPDATE weekly_off_policy SET policy = 'PREFERRED', flexible = FALSE
WHERE employee_id IN (1, 2, 5, 12, 15, 21, 25, 32);

UPDATE weekly_off_policy SET policy = 'FLEXIBLE', flexible = TRUE
WHERE employee_id NOT IN (3, 8, 11, 1, 2, 5, 12, 15, 21, 25, 32);

-- ------------------------------------------------------------
-- December 2026: a mid-week company holiday, a year-end closure,
-- an approved leave that overlaps the holiday, and a training block.
-- ------------------------------------------------------------
INSERT IGNORE INTO public_holiday (day, name, festival_group, holiday_type, brand_id) VALUES
 ('2026-12-24','Christmas Eve' ,NULL,'COMPANY',NULL),
 ('2026-12-31','Year-end break',NULL,'COMPANY',NULL);

-- Extra demand on the Christmas Eve holiday for a process that is open 365 days.
INSERT IGNORE INTO coverage_override (brand_process_id, day, required_headcount, reason) VALUES
 (12,'2026-12-24',3,'Christmas Eve campaign cover'),
 (12,'2026-12-31',2,'Year-end campaign cover');

-- Priya Shah is on approved leave into the holiday; the repair path must re-solve her
-- days and keep the rest of the roster stable. Neha is unavailable for training.
INSERT INTO leave_request
    (employee_id, leave_type, from_date, to_date, reason, status, decided_at, decision_note)
SELECT 8, 'ANNUAL', '2026-12-21', '2026-12-23', 'Year-end travel', 'APPROVED',
       '2026-12-01 09:00:00', 'Approved before the December roster'
WHERE NOT EXISTS (
    SELECT 1 FROM leave_request
    WHERE employee_id = 8 AND from_date = '2026-12-21' AND to_date = '2026-12-23');

INSERT INTO leave_request
    (employee_id, leave_type, from_date, to_date, reason, status)
SELECT 13, 'SICK', '2026-12-28', '2026-12-29', 'Flu', 'PENDING'
WHERE NOT EXISTS (
    SELECT 1 FROM leave_request
    WHERE employee_id = 13 AND from_date = '2026-12-28' AND to_date = '2026-12-29');

INSERT INTO availability_block (employee_id, from_date, to_date, kind, note)
SELECT 9, '2026-12-15', '2026-12-16', 'TRAINING', 'Process certification'
WHERE NOT EXISTS (
    SELECT 1 FROM availability_block
    WHERE employee_id = 9 AND from_date = '2026-12-15' AND to_date = '2026-12-16');

-- Kabir Anand is BENCH and trained for Customer Support and Abandoned Cart. Giving him
-- a December-only assignment exercises the bench path without changing March, where he
-- is still only relief-eligible. He is also a trained backup, so the relief phase can
-- use him on Aurelia when the assigned owner is away.
INSERT IGNORE INTO assignment
    (employee_id, brand_process_id, allocation_pct, is_primary, effective_from, effective_to)
VALUES
 (34, 2, 50, FALSE, '2026-12-01', '2026-12-31'),
 (34, 5, 50, FALSE, '2026-12-01', '2026-12-31');
