-- ============================================================
--  V3__roster_day_brand_process.sql
--  A persisted roster must be revalidatable.
--
--  roster_day previously stored only brand_id. Aurelia runs CS, ACC and NDR under
--  one brand, so an employee on "Aurelia" could not be mapped back to the process
--  that was actually covered. brand_process_id closes that gap.
-- ============================================================

-- TiDB resolves the foreign key before the new column exists when both are added in
-- one ALTER, so add the column first and the key in a separate statement. MySQL accepts
-- either form; this order works on both.
ALTER TABLE roster_day
  ADD COLUMN brand_process_id BIGINT NULL AFTER brand_id;

ALTER TABLE roster_day
  ADD CONSTRAINT fk_rd_bp FOREIGN KEY (brand_process_id) REFERENCES brand_process (id);

-- Best-effort backfill for any pre-existing rows: the lowest brand-process id for
-- the brand. New rows are always written with the exact process, so this only
-- affects rosters generated before this migration.
UPDATE roster_day rd
SET rd.brand_process_id = (
  SELECT MIN(bp.id) FROM brand_process bp WHERE bp.brand_id = rd.brand_id
)
WHERE rd.status = 'WORKING' AND rd.brand_process_id IS NULL;

ALTER TABLE roster_day
  ADD CONSTRAINT ck_rd_bp CHECK (
    (status = 'WORKING' AND brand_process_id IS NOT NULL)
    OR (status <> 'WORKING' AND brand_process_id IS NULL)
  );
