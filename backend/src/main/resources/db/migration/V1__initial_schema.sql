CREATE TABLE sessions (
    id UUID PRIMARY KEY,
    token_hash CHAR(64) NOT NULL UNIQUE,
    device_name VARCHAR(120),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_used_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ
);

CREATE INDEX idx_sessions_expires_at ON sessions (expires_at);
CREATE INDEX idx_sessions_active ON sessions (revoked_at, expires_at);

CREATE TABLE trips (
    id UUID PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    description TEXT,
    start_date DATE,
    end_date DATE,
    home_time_zone VARCHAR(64),
    revision BIGINT NOT NULL DEFAULT 1 CHECK (revision >= 1),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_trips_date_range CHECK (start_date IS NULL OR end_date IS NULL OR end_date >= start_date)
);

CREATE INDEX idx_trips_updated_at ON trips (updated_at DESC);

CREATE TABLE itinerary_stops (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    day_date DATE NOT NULL,
    position INTEGER NOT NULL CHECK (position >= 0),
    category VARCHAR(32) NOT NULL,
    title VARCHAR(200) NOT NULL,
    start_date DATE,
    start_time TIME,
    start_time_zone VARCHAR(64),
    end_date DATE,
    end_time TIME,
    end_time_zone VARCHAR(64),
    location_name VARCHAR(200),
    location_address VARCHAR(500),
    location_latitude DOUBLE PRECISION,
    location_longitude DOUBLE PRECISION,
    arrival_location_name VARCHAR(200),
    arrival_location_address VARCHAR(500),
    arrival_location_latitude DOUBLE PRECISION,
    arrival_location_longitude DOUBLE PRECISION,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_itinerary_stops_order UNIQUE (trip_id, day_date, position) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX idx_itinerary_stops_trip_order ON itinerary_stops (trip_id, day_date, position);

CREATE TABLE stop_bookings (
    id UUID PRIMARY KEY,
    stop_id UUID NOT NULL REFERENCES itinerary_stops(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position >= 0),
    provider VARCHAR(200),
    reference_code VARCHAR(120) NOT NULL,
    url VARCHAR(2048),
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_stop_bookings_order UNIQUE (stop_id, position) DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX idx_stop_bookings_stop_order ON stop_bookings (stop_id, position);
