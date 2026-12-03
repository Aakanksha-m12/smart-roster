-- ============================================================
--  V5__seed_alignment.sql  |  bring the demo dataset in line with the brief
-- ============================================================
-- V2 is kept byte-for-byte because Flyway checksums applied migrations. This migration
-- rewrites only the parts of the demo dataset the review found inconsistent:
--
--   * 16 of 20 brands (80%) are now single-resource, 4 are multi-resource;
--   * four senior staff float across two brands, so "one person, one brand" is no
--     longer baked into the seed;
--   * every employee's allocation sums to 100 (Kabir was 50, Manish was 120);
--   * Nordic NDR has three assignees, not one, so its min_headcount of 2 is reachable;
--   * holidays run through 2027 and multi-day festivals carry a festival_group.
--
-- The dataset is demo data: V2 and this migration together describe one deterministic
-- demo tenant. A production deployment would start from an empty schema and load real
-- master data through the admin API instead.

-- ------------------------------------------------------------
-- 1. Festival metadata
-- ------------------------------------------------------------
-- holiday_type is a label for the UI and reporting; it does not change scheduling.
-- festival_group groups the rows of one multi-day festival (DIWALI_2026, ...) so the
-- calendar can render "Diwali (5 days)" instead of five unrelated rows.
-- TiDB cannot resolve a column added earlier in the same ALTER, so add them separately.
ALTER TABLE public_holiday
    ADD COLUMN festival_group VARCHAR(40) NULL AFTER name;

ALTER TABLE public_holiday
    ADD COLUMN holiday_type VARCHAR(20) NOT NULL DEFAULT 'NATIONAL' AFTER festival_group;

-- ------------------------------------------------------------
-- 2. Supply: 16 single-resource brands, 4 multi-resource brands, 4 floaters
-- ------------------------------------------------------------
-- Team brands (multi-resource): AURELIA (1), NORDIC (5), MINTRA (14), TIDELINE (20).
-- Every other brand has exactly one assignee, who is assigned to all of that brand's
-- processes so one brand-day credits the whole brand.
--
-- Floaters: employees 3, 5, 21 and 30 each hold 50% on a process of two team brands.
-- They are the reason the seed can say "some people work more than one brand" without
-- taking the only owner away from a single-resource brand.
DELETE FROM assignment;

INSERT INTO assignment (employee_id, brand_process_id, allocation_pct, is_primary, effective_from) VALUES
 -- AURELIA (brand 1) - CS 365, ACC all-but-holidays, NDR Mon-Sat
 (1 ,1 ,50 ,TRUE ,'2026-01-01'),(1 ,2 ,25 ,FALSE,'2026-01-01'),(1 ,3 ,25 ,FALSE,'2026-01-01'),
 (7 ,1 ,60 ,TRUE ,'2026-01-01'),(7 ,2 ,20 ,FALSE,'2026-01-01'),(7 ,3 ,20 ,FALSE,'2026-01-01'),
 (8 ,1 ,100,TRUE ,'2026-01-01'),
 (3 ,1 ,50 ,FALSE,'2026-01-01'),(3 ,39,50 ,FALSE,'2026-01-01'),
 (21,1 ,50 ,FALSE,'2026-01-01'),(21,58,50 ,FALSE,'2026-01-01'),

 -- NORDIC (brand 5) - CS and NDR both need two people; three can credit NDR
 (2 ,12,60 ,TRUE ,'2026-01-01'),(2 ,13,40 ,FALSE,'2026-01-01'),
 (12,12,60 ,FALSE,'2026-01-01'),(12,13,40 ,FALSE,'2026-01-01'),
 (13,13,100,TRUE ,'2026-01-01'),
 (5 ,12,50 ,FALSE,'2026-01-01'),(5 ,58,50 ,FALSE,'2026-01-01'),
 (30,12,50 ,FALSE,'2026-01-01'),(30,39,50 ,FALSE,'2026-01-01'),

 -- MINTRA (brand 14) - CS, ACC, NDR, Retention
 (22,39,60 ,TRUE ,'2026-01-01'),(22,40,20 ,FALSE,'2026-01-01'),(22,42,20 ,FALSE,'2026-01-01'),
 (23,39,40 ,FALSE,'2026-01-01'),(23,41,60 ,TRUE ,'2026-01-01'),
 (24,39,80 ,TRUE ,'2026-01-01'),(24,42,20 ,FALSE,'2026-01-01'),

 -- TIDELINE (brand 20) - CS, ACC, NDR, Retention
 (31,58,50 ,TRUE ,'2026-01-01'),(31,59,30 ,FALSE,'2026-01-01'),(31,61,20 ,FALSE,'2026-01-01'),
 (32,58,60 ,TRUE ,'2026-01-01'),(32,60,40 ,FALSE,'2026-01-01'),
 (33,60,100,TRUE ,'2026-01-01'),

 -- BLOOM (brand 2)
 (9 ,4 ,60 ,TRUE ,'2026-01-01'),(9 ,5 ,40 ,FALSE,'2026-01-01'),
 -- KETTLE (brand 3)
 (10,6 ,40 ,TRUE ,'2026-01-01'),(10,7 ,30 ,FALSE,'2026-01-01'),(10,8 ,30 ,FALSE,'2026-01-01'),
 -- LUMIERE (brand 4)
 (11,9 ,40 ,TRUE ,'2026-01-01'),(11,10,30 ,FALSE,'2026-01-01'),(11,11,30 ,FALSE,'2026-01-01'),
 -- TERRA (brand 6)
 (14,14,40 ,TRUE ,'2026-01-01'),(14,15,30 ,FALSE,'2026-01-01'),(14,16,30 ,FALSE,'2026-01-01'),
 -- URBAN (brand 7)
 (15,17,40 ,TRUE ,'2026-01-01'),(15,18,30 ,FALSE,'2026-01-01'),(15,19,30 ,FALSE,'2026-01-01'),
 -- VELVET (brand 8)
 (17,20,50 ,TRUE ,'2026-01-01'),(17,21,30 ,FALSE,'2026-01-01'),(17,22,20 ,FALSE,'2026-01-01'),
 -- HARVEST (brand 9)
 (18,23,50 ,TRUE ,'2026-01-01'),(18,24,30 ,FALSE,'2026-01-01'),(18,25,20 ,FALSE,'2026-01-01'),
 -- OAKLANE (brand 10)
 (19,26,40 ,TRUE ,'2026-01-01'),(19,27,20 ,FALSE,'2026-01-01'),(19,28,20 ,FALSE,'2026-01-01'),(19,29,20 ,FALSE,'2026-01-01'),
 -- PURELEAF (brand 11)
 (20,30,50 ,TRUE ,'2026-01-01'),(20,31,30 ,FALSE,'2026-01-01'),(20,32,20 ,FALSE,'2026-01-01'),
 -- COPPER (brand 12)
 (25,33,50 ,TRUE ,'2026-01-01'),(25,34,30 ,FALSE,'2026-01-01'),(25,35,20 ,FALSE,'2026-01-01'),
 -- SOLACE (brand 13)
 (26,36,50 ,TRUE ,'2026-01-01'),(26,37,30 ,FALSE,'2026-01-01'),(26,38,20 ,FALSE,'2026-01-01'),
 -- NOVA (brand 15)
 (4 ,43,60 ,TRUE ,'2026-01-01'),(4 ,44,20 ,FALSE,'2026-01-01'),(4 ,45,20 ,FALSE,'2026-01-01'),
 -- ATLAS (brand 16)
 (27,46,40 ,TRUE ,'2026-01-01'),(27,47,20 ,FALSE,'2026-01-01'),(27,48,20 ,FALSE,'2026-01-01'),(27,49,20 ,FALSE,'2026-01-01'),
 -- EMBER (brand 17)
 (28,50,60 ,TRUE ,'2026-01-01'),(28,51,20 ,FALSE,'2026-01-01'),(28,52,20 ,FALSE,'2026-01-01'),
 -- WILDFLOWER (brand 18)
 (29,53,60 ,TRUE ,'2026-01-01'),(29,54,40 ,FALSE,'2026-01-01'),
 -- SABLE (brand 19)
 (16,55,50 ,TRUE ,'2026-01-01'),(16,56,30 ,FALSE,'2026-01-01'),(16,57,20 ,FALSE,'2026-01-01');

-- Eligibility is derived from the assignments, then a few trained backups are added.
-- Deriving it keeps the master-data screen from contradicting the roster.
DELETE FROM employee_eligibility;

INSERT INTO employee_eligibility (employee_id, process_id, level)
SELECT DISTINCT a.employee_id, bp.process_id, 'PRIMARY'
FROM assignment a
JOIN brand_process bp ON bp.id = a.brand_process_id;

INSERT IGNORE INTO employee_eligibility (employee_id, process_id, level) VALUES
 (6 ,1,'TRAINED'),(6 ,2,'TRAINED'),(6 ,3,'TRAINED'),
 (34,1,'TRAINED'),(34,2,'TRAINED'),
 (9 ,1,'TRAINED'),(9 ,2,'TRAINED'),
 (17,2,'TRAINED'),(17,3,'TRAINED'),
 (22,1,'TRAINED'),(22,2,'TRAINED'),
 (31,4,'TRAINED'),(31,5,'TRAINED');

-- ------------------------------------------------------------
-- 3. Holidays: 2026-2027, with multi-day festivals grouped
-- ------------------------------------------------------------
DELETE FROM public_holiday;

INSERT INTO public_holiday (day, name, festival_group, holiday_type, brand_id) VALUES
 ('2026-01-26','Republic Day'          ,NULL             ,'NATIONAL',NULL),
 ('2026-03-04','Holi'                  ,'HOLI_2026'      ,'FESTIVAL',NULL),
 ('2026-04-03','Good Friday'           ,NULL             ,'FESTIVAL',NULL),
 ('2026-05-01','Maharashtra Day'       ,NULL             ,'REGIONAL',NULL),
 ('2026-08-15','Independence Day'      ,NULL             ,'NATIONAL',NULL),
 ('2026-10-02','Gandhi Jayanti'        ,NULL             ,'NATIONAL',NULL),
 ('2026-11-06','Dhanteras'             ,'DIWALI_2026'    ,'FESTIVAL',NULL),
 ('2026-11-07','Naraka Chaturdashi'    ,'DIWALI_2026'    ,'FESTIVAL',NULL),
 ('2026-11-08','Diwali (Lakshmi Puja)' ,'DIWALI_2026'    ,'FESTIVAL',NULL),
 ('2026-11-09','Govardhan Puja'        ,'DIWALI_2026'    ,'FESTIVAL',NULL),
 ('2026-11-10','Bhai Dooj'             ,'DIWALI_2026'    ,'FESTIVAL',NULL),
 ('2026-12-25','Christmas'             ,NULL             ,'FESTIVAL',NULL),
 ('2026-03-19','Aurelia founder day'   ,'AURELIA_2026'   ,'COMPANY' ,1),

 ('2027-01-26','Republic Day'          ,NULL             ,'NATIONAL',NULL),
 ('2027-03-22','Holi'                  ,'HOLI_2027'      ,'FESTIVAL',NULL),
 ('2027-03-26','Good Friday'           ,NULL             ,'FESTIVAL',NULL),
 ('2027-05-01','Maharashtra Day'       ,NULL             ,'REGIONAL',NULL),
 ('2027-08-15','Independence Day'      ,NULL             ,'NATIONAL',NULL),
 ('2027-10-02','Gandhi Jayanti'        ,NULL             ,'NATIONAL',NULL),
 ('2027-10-27','Dhanteras'             ,'DIWALI_2027'    ,'FESTIVAL',NULL),
 ('2027-10-28','Naraka Chaturdashi'    ,'DIWALI_2027'    ,'FESTIVAL',NULL),
 ('2027-10-29','Diwali (Lakshmi Puja)' ,'DIWALI_2027'    ,'FESTIVAL',NULL),
 ('2027-10-30','Govardhan Puja'        ,'DIWALI_2027'    ,'FESTIVAL',NULL),
 ('2027-10-31','Bhai Dooj'             ,'DIWALI_2027'    ,'FESTIVAL',NULL),
 ('2027-12-25','Christmas'             ,NULL             ,'FESTIVAL',NULL),
 ('2027-03-19','Aurelia founder day'   ,'AURELIA_2027'   ,'COMPANY' ,1);
