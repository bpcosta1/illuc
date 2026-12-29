-- Allow public transport travel preferences without a manual duration override so
-- live transit previews can supply estimates while preserving optional manual overrides.

ALTER TABLE trip_travel_leg_preferences
    DROP CONSTRAINT chk_travel_leg_manual_duration;

ALTER TABLE trip_travel_leg_preferences
    ADD CONSTRAINT chk_travel_leg_manual_duration CHECK (
        (mode = 'transit' AND (manual_duration_minutes IS NULL OR manual_duration_minutes BETWEEN 1 AND 1440))
        OR (mode <> 'transit' AND manual_duration_minutes IS NULL)
    );
