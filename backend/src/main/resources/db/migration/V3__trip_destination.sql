ALTER TABLE trips
    ADD COLUMN destination jsonb
    CHECK (destination IS NULL OR jsonb_typeof(destination) = 'object');
