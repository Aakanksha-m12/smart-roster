-- ============================================================
--  V8__brand_process_active_and_off_caps.sql
--  Demand is opt-in per brand-process, and off caps can differ on weekends.
-- ============================================================
-- A brand does not always buy every process. Marking a brand-process inactive is
-- different from deleting it: assignments, coverage history and past rosters stay
-- intact, but the scheduler stops creating new demand for it. This is what lets an
-- operations manager say "this brand does not take Abandoned Cart Conversions" without
-- losing the people or the audit trail.
ALTER TABLE brand_process
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE AFTER priority;

CREATE INDEX idx_bp_active ON brand_process (active);

-- The company-wide and pod caps stay configurable through application.yml. The
-- weekend share is a separate, lower default because Saturday and Sunday usually carry
-- the highest customer volume, so fewer people should be released on those days.
-- Example: roster.off-caps.weekend-share=0.20
-- No schema is required for the caps themselves; they are configuration.
