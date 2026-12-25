-- Trip planning enhancements: day metadata, saved-place links, flat collections, and independent trip bookings.

CREATE TABLE trip_days (
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    day_date DATE NOT NULL,
    title VARCHAR(200),
    notes TEXT,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (trip_id, day_date),
    CONSTRAINT chk_trip_days_non_empty CHECK (title IS NOT NULL OR notes IS NOT NULL)
);

CREATE INDEX idx_trip_days_trip_date ON trip_days (trip_id, day_date ASC);

ALTER TABLE itinerary_stops
    ADD COLUMN saved_place_id UUID REFERENCES saved_places(id) ON DELETE SET NULL;

CREATE INDEX idx_itinerary_stops_saved_place_id
    ON itinerary_stops (trip_id, saved_place_id)
    WHERE saved_place_id IS NOT NULL;

CREATE TABLE place_collections (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    name VARCHAR(200) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_place_collections_trip_order ON place_collections (trip_id, created_at ASC, id ASC);

CREATE TABLE place_collection_items (
    collection_id UUID NOT NULL REFERENCES place_collections(id) ON DELETE CASCADE,
    place_id UUID NOT NULL REFERENCES saved_places(id) ON DELETE CASCADE,
    position INTEGER NOT NULL CHECK (position >= 0),
    PRIMARY KEY (collection_id, place_id)
);

CREATE INDEX idx_place_collection_items_order ON place_collection_items (collection_id, position ASC, place_id ASC);
CREATE INDEX idx_place_collection_items_place_id ON place_collection_items (place_id);

CREATE TABLE trip_bookings (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    title VARCHAR(200) NOT NULL,
    category VARCHAR(32) NOT NULL,
    provider VARCHAR(200),
    reference_code VARCHAR(120),
    url VARCHAR(2048),
    notes TEXT,
    start_date DATE,
    start_time TIME,
    start_time_zone VARCHAR(64),
    end_date DATE,
    end_time TIME,
    end_time_zone VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_trip_bookings_trip_id UNIQUE (trip_id, id),
    CONSTRAINT chk_trip_bookings_start_pair CHECK ((start_date IS NULL) = (start_time IS NULL)),
    CONSTRAINT chk_trip_bookings_end_pair CHECK ((end_date IS NULL) = (end_time IS NULL))
);

CREATE INDEX idx_trip_bookings_trip_order ON trip_bookings (trip_id, created_at ASC, id ASC);

CREATE TABLE trip_booking_stops (
    booking_id UUID NOT NULL REFERENCES trip_bookings(id) ON DELETE CASCADE,
    stop_id UUID NOT NULL REFERENCES itinerary_stops(id) ON DELETE CASCADE,
    stop_position INTEGER NOT NULL DEFAULT 0 CHECK (stop_position >= 0),
    booking_position INTEGER NOT NULL DEFAULT 0 CHECK (booking_position >= 0),
    PRIMARY KEY (booking_id, stop_id)
);

CREATE INDEX idx_trip_booking_stops_booking_order
    ON trip_booking_stops (booking_id, stop_position ASC, stop_id ASC);

CREATE INDEX idx_trip_booking_stops_stop_order
    ON trip_booking_stops (stop_id, booking_position ASC, booking_id ASC);

-- Migrate each existing stop_bookings row to its own independent trip_bookings row,
-- preserving the original UUID and linking it to its original stop without merging by code.
INSERT INTO trip_bookings (
    id,
    trip_id,
    title,
    category,
    provider,
    reference_code,
    url,
    notes,
    created_at,
    updated_at
)
SELECT
    sb.id,
    s.trip_id,
    COALESCE(NULLIF(BTRIM(s.title), ''), NULLIF(BTRIM(sb.provider), ''), sb.reference_code),
    s.category,
    sb.provider,
    sb.reference_code,
    sb.url,
    sb.notes,
    sb.created_at,
    sb.created_at
FROM stop_bookings sb
JOIN itinerary_stops s ON s.id = sb.stop_id;

INSERT INTO trip_booking_stops (booking_id, stop_id, stop_position, booking_position)
SELECT
    sb.id,
    sb.stop_id,
    0,
    sb.position
FROM stop_bookings sb
JOIN itinerary_stops s ON s.id = sb.stop_id;

DROP TABLE stop_bookings;
