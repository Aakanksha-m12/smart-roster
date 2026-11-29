-- ============================================================
--  V2__seed.sql  |  demo dataset
--  34 employees - 6 pods - 20 brands - 5 processes - 61 brand-processes
-- ============================================================

INSERT INTO pod (id, name, description) VALUES
 (1,'Alpha Support','High-touch D2C support pod'),
 (2,'Beta Growth','Growth and retention pod'),
 (3,'Gamma Retention','Retention and lifecycle pod'),
 (4,'Delta NDR','Delivery-experience pod'),
 (5,'Epsilon Enterprise','Enterprise and catalog pod'),
 (6,'Zeta Flex','Floating and bench capacity');

INSERT INTO process (id, code, name, description) VALUES
 (1,'CS','Customer Support','Inbound queries across email and chat'),
 (2,'ACC','Abandoned Cart Conversions','Recover abandoned checkouts'),
 (3,'NDR','Non-Delivery Report','Failed delivery follow-up'),
 (4,'RETENTION','Retention','Win-back and lifecycle campaigns'),
 (5,'CATALOG','Catalog','Product listing and enrichment');

INSERT INTO operating_calendar (id, code, name, weekday_mask, works_on_public_holiday) VALUES
 (1,'ALWAYS_365','Always open (365 days)',127,TRUE),
 (2,'ALL_BUT_PH','Every day except public holidays',127,FALSE),
 (3,'MON_SAT','Monday to Saturday',63,FALSE),
 (4,'WEEKDAYS','Monday to Friday',31,FALSE),
 (5,'MON_SAT_PH','Monday to Saturday, works holidays',63,TRUE);

INSERT INTO brand (id, code, name, owning_pod_id, status) VALUES
 (1,'AURELIA','Aurelia Skincare',1,'LIVE'),
 (2,'BLOOM','Bloom & Co',1,'LIVE'),
 (3,'KETTLE','Kettle & Kin',1,'LIVE'),
 (4,'LUMIERE','Lumiere Beauty',1,'LIVE'),
 (5,'NORDIC','Nordic Home',2,'LIVE'),
 (6,'TERRA','Terra Organics',2,'LIVE'),
 (7,'URBAN','Urban Threads',2,'LIVE'),
 (8,'VELVET','Velvet Row',3,'LIVE'),
 (9,'HARVEST','Harvest Pantry',3,'LIVE'),
 (10,'OAKLANE','Oak & Lane',3,'LIVE'),
 (11,'PURELEAF','Pureleaf Wellness',3,'LIVE'),
 (12,'COPPER','Copper Studio',4,'LIVE'),
 (13,'SOLACE','Solace Living',4,'LIVE'),
 (14,'MINTRA','Mintra Sports',4,'LIVE'),
 (15,'NOVA','Nova Petcare',4,'LIVE'),
 (16,'ATLAS','Atlas Gear',5,'LIVE'),
 (17,'EMBER','Ember Candle Co',5,'LIVE'),
 (18,'WILDFLOWER','Wildflower Kids',5,'LIVE'),
 (19,'SABLE','Sable & Stone',6,'LIVE'),
 (20,'TIDELINE','Tideline Coffee',6,'LIVE');

-- 61 brand-processes: the unit of demand
INSERT INTO brand_process (id, brand_id, process_id, operating_calendar_id, min_headcount, priority) VALUES
 (1 ,1 ,1,1,1,10),
 (2 ,1 ,2,2,1,20),
 (3 ,1 ,3,3,1,30),
 (4 ,2 ,1,1,1,10),
 (5 ,2 ,2,2,1,20),
 (6 ,3 ,1,1,1,10),
 (7 ,3 ,2,2,1,20),
 (8 ,3 ,3,3,1,30),
 (9 ,4 ,1,1,1,10),
 (10,4 ,2,2,1,20),
 (11,4 ,3,3,1,30),
 (12,5 ,1,1,2,10),
 (13,5 ,3,3,2,30),
 (14,6 ,1,1,1,10),
 (15,6 ,2,2,1,20),
 (16,6 ,3,3,1,30),
 (17,7 ,1,1,1,10),
 (18,7 ,2,2,1,20),
 (19,7 ,3,3,1,30),
 (20,8 ,1,1,1,10),
 (21,8 ,2,2,1,20),
 (22,8 ,4,4,1,40),
 (23,9 ,1,1,1,10),
 (24,9 ,2,2,1,20),
 (25,9 ,4,4,1,40),
 (26,10,1,1,1,10),
 (27,10,2,2,1,20),
 (28,10,3,3,1,30),
 (29,10,4,4,1,40),
 (30,11,1,1,1,10),
 (31,11,2,2,1,20),
 (32,11,4,4,1,40),
 (33,12,1,1,1,10),
 (34,12,2,2,1,20),
 (35,12,5,4,1,50),
 (36,13,1,1,1,10),
 (37,13,2,2,1,20),
 (38,13,4,4,1,40),
 (39,14,1,1,1,10),
 (40,14,2,2,1,20),
 (41,14,3,3,1,30),
 (42,14,4,4,1,40),
 (43,15,1,1,1,10),
 (44,15,2,2,1,20),
 (45,15,5,4,1,50),
 (46,16,1,1,1,10),
 (47,16,2,2,1,20),
 (48,16,3,3,1,30),
 (49,16,5,4,1,50),
 (50,17,1,1,1,10),
 (51,17,2,2,1,20),
 (52,17,5,4,1,50),
 (53,18,1,1,1,10),
 (54,18,2,2,1,20),
 (55,19,1,1,1,10),
 (56,19,2,2,1,20),
 (57,19,4,4,1,40),
 (58,20,1,1,1,10),
 (59,20,2,2,1,20),
 (60,20,3,3,1,30),
 (61,20,4,4,1,40);

INSERT INTO employee (id, code, full_name, email, pod_id, role_title, employment_type, status, joined_on) VALUES
 (1 ,'EMP001','Rhea Nair'       ,'rhea.nair@datastraw.in'      ,1,'Pod Lead'            ,'FULL_TIME','ACTIVE','2023-04-03'),
 (2 ,'EMP002','Kabir Menon'     ,'kabir.menon@datastraw.in'    ,2,'Pod Lead'            ,'FULL_TIME','ACTIVE','2023-06-12'),
 (3 ,'EMP003','Ananya Iyer'     ,'ananya.iyer@datastraw.in'    ,3,'Pod Lead'            ,'FULL_TIME','ACTIVE','2023-07-24'),
 (4 ,'EMP004','Devansh Patel'   ,'devansh.patel@datastraw.in'  ,4,'Pod Lead'            ,'FULL_TIME','ACTIVE','2023-08-07'),
 (5 ,'EMP005','Meera Krishnan'  ,'meera.krishnan@datastraw.in' ,5,'Pod Lead'            ,'FULL_TIME','ACTIVE','2023-09-18'),
 (6 ,'EMP006','Farhan Qureshi'  ,'farhan.qureshi@datastraw.in' ,6,'Pod Lead - Flex'     ,'FULL_TIME','ACTIVE','2024-01-08'),
 (7 ,'EMP007','Arjun Rao'       ,'arjun.rao@datastraw.in'      ,1,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2023-05-15'),
 (8 ,'EMP008','Priya Shah'      ,'priya.shah@datastraw.in'     ,1,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2023-05-22'),
 (9 ,'EMP009','Neha Verma'      ,'neha.verma@datastraw.in'     ,1,'Specialist'          ,'FULL_TIME','ACTIVE','2024-02-05'),
 (10,'EMP010','Vikram Singh'    ,'vikram.singh@datastraw.in'   ,1,'Specialist'          ,'FULL_TIME','ACTIVE','2024-02-19'),
 (11,'EMP011','Sneha Kulkarni'  ,'sneha.kulkarni@datastraw.in' ,1,'Specialist'          ,'FULL_TIME','ACTIVE','2024-03-04'),
 (12,'EMP012','Aditya Bose'     ,'aditya.bose@datastraw.in'    ,2,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2023-10-02'),
 (13,'EMP013','Ishita Roy'      ,'ishita.roy@datastraw.in'     ,2,'Specialist'          ,'FULL_TIME','ACTIVE','2024-04-15'),
 (14,'EMP014','Rahul Desai'     ,'rahul.desai@datastraw.in'    ,2,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2023-11-13'),
 (15,'EMP015','Tanvi Joshi'     ,'tanvi.joshi@datastraw.in'    ,2,'Specialist'          ,'FULL_TIME','ACTIVE','2024-05-06'),
 (16,'EMP016','Karan Malhotra'  ,'karan.malhotra@datastraw.in' ,2,'Specialist'          ,'FULL_TIME','ACTIVE','2024-05-20'),
 (17,'EMP017','Divya Menon'     ,'divya.menon@datastraw.in'    ,3,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2023-12-11'),
 (18,'EMP018','Siddharth Nair'  ,'siddharth.nair@datastraw.in' ,3,'Specialist'          ,'FULL_TIME','ACTIVE','2024-06-03'),
 (19,'EMP019','Pooja Reddy'     ,'pooja.reddy@datastraw.in'    ,3,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2024-01-22'),
 (20,'EMP020','Nikhil Sharma'   ,'nikhil.sharma@datastraw.in'  ,3,'Specialist'          ,'FULL_TIME','ACTIVE','2024-06-17'),
 (21,'EMP021','Aisha Khan'      ,'aisha.khan@datastraw.in'     ,3,'Specialist'          ,'FULL_TIME','ACTIVE','2024-07-01'),
 (22,'EMP022','Rohan Gupta'     ,'rohan.gupta@datastraw.in'    ,4,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2024-02-12'),
 (23,'EMP023','Kavya Pillai'    ,'kavya.pillai@datastraw.in'   ,4,'Specialist'          ,'FULL_TIME','ACTIVE','2024-07-15'),
 (24,'EMP024','Manish Tiwari'   ,'manish.tiwari@datastraw.in'  ,4,'Specialist'          ,'FULL_TIME','ACTIVE','2024-08-05'),
 (25,'EMP025','Shreya Ghosh'    ,'shreya.ghosh@datastraw.in'   ,4,'Specialist'          ,'FULL_TIME','ACTIVE','2024-08-19'),
 (26,'EMP026','Yash Agarwal'    ,'yash.agarwal@datastraw.in'   ,4,'Specialist'          ,'FULL_TIME','ACTIVE','2024-09-02'),
 (27,'EMP027','Nandini Rao'     ,'nandini.rao@datastraw.in'    ,5,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2024-03-11'),
 (28,'EMP028','Harsh Vardhan'   ,'harsh.vardhan@datastraw.in'  ,5,'Specialist'          ,'FULL_TIME','ACTIVE','2024-09-16'),
 (29,'EMP029','Ritu Bansal'     ,'ritu.bansal@datastraw.in'    ,5,'Specialist'          ,'FULL_TIME','ACTIVE','2024-10-07'),
 (30,'EMP030','Sameer Joshi'    ,'sameer.joshi@datastraw.in'   ,5,'Specialist'          ,'FULL_TIME','ACTIVE','2024-10-21'),
 (31,'EMP031','Aarav Mehta'     ,'aarav.mehta@datastraw.in'    ,6,'Senior Specialist'   ,'FULL_TIME','ACTIVE','2024-04-08'),
 (32,'EMP032','Diya Kapoor'     ,'diya.kapoor@datastraw.in'    ,6,'Specialist'          ,'FULL_TIME','ACTIVE','2024-11-04'),
 (33,'EMP033','Zoya Sheikh'     ,'zoya.sheikh@datastraw.in'    ,6,'Specialist'          ,'FULL_TIME','ACTIVE','2024-11-18'),
 (34,'EMP034','Kabir Anand'     ,'kabir.anand@datastraw.in'    ,6,'Associate'           ,'FULL_TIME','BENCH' ,'2025-01-06');

UPDATE pod SET lead_employee_id = 1 WHERE id = 1;
UPDATE pod SET lead_employee_id = 2 WHERE id = 2;
UPDATE pod SET lead_employee_id = 3 WHERE id = 3;
UPDATE pod SET lead_employee_id = 4 WHERE id = 4;
UPDATE pod SET lead_employee_id = 5 WHERE id = 5;
UPDATE pod SET lead_employee_id = 6 WHERE id = 6;

-- allocation_pct = share of the employee's capacity, so the sum per person is ~100
INSERT INTO assignment (employee_id, brand_process_id, allocation_pct, is_primary, effective_from) VALUES
 (1 ,1 ,50 ,TRUE ,'2026-01-01'),(1 ,2 ,25 ,FALSE,'2026-01-01'),(1 ,3 ,25 ,FALSE,'2026-01-01'),
 (2 ,12,50 ,TRUE ,'2026-01-01'),
 (3 ,20,50 ,TRUE ,'2026-01-01'),(3 ,22,50 ,FALSE,'2026-01-01'),
 (4 ,33,50 ,TRUE ,'2026-01-01'),(4 ,34,30 ,FALSE,'2026-01-01'),(4 ,35,20 ,FALSE,'2026-01-01'),
 (5 ,46,50 ,TRUE ,'2026-01-01'),(5 ,49,50 ,FALSE,'2026-01-01'),
 (7 ,4 ,60 ,TRUE ,'2026-01-01'),(7 ,5 ,40 ,FALSE,'2026-01-01'),
 (8 ,9 ,100,TRUE ,'2026-01-01'),
 (9 ,10,100,TRUE ,'2026-01-01'),
 (10,11,100,TRUE ,'2026-01-01'),
 (11,6 ,50 ,TRUE ,'2026-01-01'),(11,7 ,25 ,FALSE,'2026-01-01'),(11,8 ,25 ,FALSE,'2026-01-01'),
 (12,12,100,FALSE,'2026-01-01'),
 (13,13,100,TRUE ,'2026-01-01'),
 (14,14,60 ,TRUE ,'2026-01-01'),(14,15,40 ,FALSE,'2026-01-01'),
 (15,16,100,TRUE ,'2026-01-01'),
 (16,17,100,TRUE ,'2026-01-01'),
 (17,18,50 ,TRUE ,'2026-01-01'),(17,19,50 ,FALSE,'2026-01-01'),
 (18,21,100,TRUE ,'2026-01-01'),
 (19,23,50 ,TRUE ,'2026-01-01'),(19,24,30 ,FALSE,'2026-01-01'),(19,25,20 ,FALSE,'2026-01-01'),
 (20,26,50 ,TRUE ,'2026-01-01'),(20,27,30 ,FALSE,'2026-01-01'),(20,29,20 ,FALSE,'2026-01-01'),
 (21,28,100,TRUE ,'2026-01-01'),
 (22,30,60 ,TRUE ,'2026-01-01'),(22,31,20 ,FALSE,'2026-01-01'),(22,32,20 ,FALSE,'2026-01-01'),
 (23,36,50 ,TRUE ,'2026-01-01'),(23,37,30 ,FALSE,'2026-01-01'),(23,38,20 ,FALSE,'2026-01-01'),
 (24,39,100,TRUE ,'2026-01-01'),(24,42,20 ,FALSE,'2026-01-01'),
 (25,40,50 ,FALSE,'2026-01-01'),(25,41,50 ,TRUE ,'2026-01-01'),
 (26,43,60 ,TRUE ,'2026-01-01'),(26,44,20 ,FALSE,'2026-01-01'),(26,45,20 ,FALSE,'2026-01-01'),
 (27,47,100,TRUE ,'2026-01-01'),
 (28,48,100,TRUE ,'2026-01-01'),
 (29,50,60 ,TRUE ,'2026-01-01'),(29,51,20 ,FALSE,'2026-01-01'),(29,52,20 ,FALSE,'2026-01-01'),
 (30,53,60 ,TRUE ,'2026-01-01'),(30,54,40 ,FALSE,'2026-01-01'),
 (31,55,50 ,TRUE ,'2026-01-01'),(31,56,30 ,FALSE,'2026-01-01'),(31,57,20 ,FALSE,'2026-01-01'),
 (32,58,60 ,TRUE ,'2026-01-01'),(32,59,20 ,FALSE,'2026-01-01'),(32,61,20 ,FALSE,'2026-01-01'),
 (33,60,100,TRUE ,'2026-01-01');

-- cross-training: this is what makes the suggestion engine possible
INSERT INTO employee_eligibility (employee_id, process_id, level) VALUES
 (1,1,'PRIMARY'),(2,1,'PRIMARY'),(3,4,'PRIMARY'),(4,1,'PRIMARY'),(5,1,'PRIMARY'),
 (7,1,'PRIMARY'),(8,1,'PRIMARY'),(9,2,'PRIMARY'),(10,3,'PRIMARY'),(11,1,'PRIMARY'),
 (12,1,'PRIMARY'),(13,3,'PRIMARY'),(14,1,'PRIMARY'),(15,3,'PRIMARY'),(16,1,'PRIMARY'),
 (17,2,'PRIMARY'),(18,2,'PRIMARY'),(19,1,'PRIMARY'),(20,1,'PRIMARY'),(21,3,'PRIMARY'),
 (22,1,'PRIMARY'),(23,1,'PRIMARY'),(24,1,'PRIMARY'),(25,3,'PRIMARY'),(26,1,'PRIMARY'),
 (27,2,'PRIMARY'),(28,3,'PRIMARY'),(29,1,'PRIMARY'),(30,1,'PRIMARY'),(31,1,'PRIMARY'),
 (32,1,'PRIMARY'),(33,3,'PRIMARY'),
 (8,2,'TRAINED'),(8,3,'TRAINED'),
 (6,1,'TRAINED'),(6,2,'TRAINED'),(6,3,'TRAINED'),(6,4,'TRAINED'),
 (34,1,'TRAINED'),(34,2,'TRAINED'),(34,4,'TRAINED'),
 (22,3,'TRAINED'),(13,1,'TRAINED'),(19,2,'TRAINED'),(7,3,'TRAINED');

INSERT INTO weekly_off_policy (employee_id, rule, offs_per_week, preferred_days, flexible) VALUES
 (1 ,'ROLLING_7',1,'SUN',TRUE ),(2 ,'ROLLING_7',1,'SUN',TRUE ),(3 ,'ONE_PER_ISO_WEEK',1,'SAT',TRUE ),
 (4 ,'ROLLING_7',1,'SUN',TRUE ),(5 ,'ROLLING_7',1,'SUN',TRUE ),(6 ,'ROLLING_7',1,'SUN',TRUE ),
 (7 ,'ROLLING_7',1,'SUN',TRUE ),(8 ,'ROLLING_7',1,'SAT',TRUE ),(9 ,'ROLLING_7',1,'SUN',TRUE ),
 (10,'ROLLING_7',1,'SUN',TRUE ),(11,'ROLLING_7',1,'SUN',FALSE),(12,'ROLLING_7',1,'SAT',TRUE ),
 (13,'ROLLING_7',1,'SUN',TRUE ),(14,'ROLLING_7',1,'SUN',TRUE ),(15,'ROLLING_7',1,'SAT',TRUE ),
 (16,'ROLLING_7',1,'SUN',TRUE ),(17,'ROLLING_7',1,'SUN',TRUE ),(18,'ROLLING_7',2,'WED,THU',TRUE),
 (19,'ROLLING_7',1,'SUN',TRUE ),(20,'ROLLING_7',1,'SUN',TRUE ),(21,'ROLLING_7',1,'SAT',TRUE ),
 (22,'ROLLING_7',1,'SUN',TRUE ),(23,'ROLLING_7',1,'SUN',TRUE ),(24,'ROLLING_7',1,'SUN',TRUE ),
 (25,'ROLLING_7',1,'SAT',TRUE ),(26,'ROLLING_7',1,'SUN',TRUE ),(27,'ROLLING_7',1,'SUN',TRUE ),
 (28,'ROLLING_7',1,'SUN',TRUE ),(29,'ROLLING_7',1,'SUN',TRUE ),(30,'ROLLING_7',1,'SUN',TRUE ),
 (31,'ROLLING_7',1,'SUN',TRUE ),(32,'ROLLING_7',1,'SAT',TRUE ),(33,'ROLLING_7',1,'SUN',TRUE ),
 (34,'ROLLING_7',1,'SUN',TRUE );

INSERT INTO public_holiday (day, name, brand_id) VALUES
 ('2026-01-26','Republic Day',NULL),
 ('2026-03-04','Holi',NULL),
 ('2026-04-03','Good Friday',NULL),
 ('2026-05-01','Maharashtra Day',NULL),
 ('2026-08-15','Independence Day',NULL),
 ('2026-10-02','Gandhi Jayanti',NULL),
 ('2026-11-08','Diwali',NULL),
 ('2026-12-25','Christmas',NULL),
 ('2026-03-19','Aurelia founder day',1);

INSERT INTO coverage_override (brand_process_id, day, required_headcount, reason) VALUES
 (12,'2026-03-16',3,'Nordic campaign launch'),
 (1 ,'2026-03-21',2,'Aurelia spring sale');

INSERT INTO comp_off_policy (earns_on_weekly_off, earns_on_public_holiday, expiry_days, active) VALUES
 (TRUE, TRUE, 90, TRUE);

INSERT INTO leave_request (employee_id, leave_type, from_date, to_date, reason, status, decided_at, decision_note) VALUES
 (23,'ANNUAL','2026-02-10','2026-02-12','Family function','APPROVED','2026-02-02 10:15:00','Approved, cover arranged'),
 (13,'SICK'  ,'2026-03-20','2026-03-21','Fever','PENDING',NULL,NULL);
