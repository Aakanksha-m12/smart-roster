-- ============================================================
--  V10__seed_inactive_brand_process.sql
--  A brand that does not buy a process must not create demand.
-- ============================================================
-- The flag is not just an API capability: the demo dataset needs one real example so a
-- reviewer can see the difference. Wildflower Kids buys Customer Support but not
-- Abandoned Cart Conversions. The brand_process row is kept (and its assignment history)
-- so the decision is reversible; it is simply inactive, which means:
--
--   * DemandGrid creates no required headcount for it.
--   * EngineInputAssembler drops its assignments from the engine snapshot.
--   * Coverage and conflict reports do not show it.
--
-- Turn the Demand toggle back on in Master Data to make it live again.
UPDATE brand_process bp
JOIN brand b ON b.id = bp.brand_id
JOIN process p ON p.id = bp.process_id
SET bp.active = FALSE
WHERE b.code = 'WILDFLOWER' AND p.code = 'ACC';

-- The 40% share that sat on the unbought process is still real capacity. Move it to
-- the same brand's remaining active process so the person's *active* allocation stays
-- 100%. The inactive assignment row is kept for history and is ignored by the engine.
UPDATE assignment cs
JOIN brand_process cs_bp ON cs_bp.id = cs.brand_process_id
JOIN brand b ON b.id = cs_bp.brand_id
JOIN process cs_process ON cs_process.id = cs_bp.process_id
JOIN assignment dropped ON dropped.employee_id = cs.employee_id
JOIN brand_process dropped_bp ON dropped_bp.id = dropped.brand_process_id
SET cs.allocation_pct = 100
WHERE b.code = 'WILDFLOWER'
  AND cs_process.code = 'CS'
  AND dropped_bp.brand_id = b.id
  AND dropped_bp.active = FALSE;
