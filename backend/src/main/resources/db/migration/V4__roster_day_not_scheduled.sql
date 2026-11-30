-- A closed client calendar is not a weekly off. Adding NOT_SCHEDULED lets the engine
-- say "there was nothing to do" instead of labelling every idle day as OFF, which was
-- producing false OFF_COUNT_MISMATCH conflicts for Mon-Sat staff.
ALTER TABLE roster_day
    MODIFY COLUMN status
        ENUM('WORKING','WEEKLY_OFF','PUBLIC_HOLIDAY','LEAVE','COMP_OFF','UNAVAILABLE','NOT_SCHEDULED')
        NOT NULL;
