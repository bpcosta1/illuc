-- Visit planned duration and cross-client travel leg preferences for ordered endpoints.

ALTER TABLE itinerary_stops
    ADD COLUMN duration_minutes INTEGER CHECK (duration_minutes IS NULL OR (duration_minutes >= 1 AND duration_minutes <= 10080));

CREATE TABLE trip_travel_leg_preferences (
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    from_endpoint VARCHAR(160) NOT NULL,
    to_endpoint VARCHAR(160) NOT NULL,
    mode VARCHAR(16) NOT NULL,
    manual_duration_minutes INTEGER,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (trip_id, from_endpoint, to_endpoint),
    CONSTRAINT chk_travel_leg_endpoints_distinct CHECK (from_endpoint <> to_endpoint),
    CONSTRAINT chk_travel_leg_mode CHECK (mode IN ('walking', 'cycling', 'driving', 'transit', 'skip')),
    CONSTRAINT chk_travel_leg_manual_duration CHECK (
        (mode = 'transit' AND manual_duration_minutes IS NOT NULL AND manual_duration_minutes BETWEEN 1 AND 1440)
        OR (mode <> 'transit' AND manual_duration_minutes IS NULL)
    )
);

CREATE INDEX idx_trip_travel_leg_preferences_trip
    ON trip_travel_leg_preferences (trip_id, from_endpoint, to_endpoint);
