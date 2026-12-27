-- Separate trip-level stays, multi-segment transportation, day-origin overrides,
-- dedicated booking categories, and multi-event ticket associations.

CREATE TABLE trip_stays (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    title VARCHAR(200) NOT NULL,
    check_in_date DATE,
    check_in_time TIME,
    check_out_date DATE,
    check_out_time TIME,
    time_zone VARCHAR(64),
    tentative BOOLEAN NOT NULL DEFAULT FALSE,
    needs_review BOOLEAN NOT NULL DEFAULT FALSE,
    location_name VARCHAR(200),
    location_address VARCHAR(500),
    location_latitude DOUBLE PRECISION,
    location_longitude DOUBLE PRECISION,
    location_metadata JSONB,
    saved_place_id UUID REFERENCES saved_places(id) ON DELETE SET NULL,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_trip_stays_trip_id UNIQUE (trip_id, id),
    CONSTRAINT chk_trip_stays_check_in_time CHECK (check_in_time IS NULL OR check_in_date IS NOT NULL),
    CONSTRAINT chk_trip_stays_check_out_time CHECK (check_out_time IS NULL OR check_out_date IS NOT NULL),
    CONSTRAINT chk_trip_stays_date_order CHECK (check_in_date IS NULL OR check_out_date IS NULL OR check_out_date >= check_in_date)
);

CREATE INDEX idx_trip_stays_trip_dates
    ON trip_stays (trip_id, check_in_date ASC NULLS LAST, check_out_date ASC NULLS LAST, id ASC);

CREATE INDEX idx_trip_stays_saved_place
    ON trip_stays (trip_id, saved_place_id)
    WHERE saved_place_id IS NOT NULL;

CREATE TABLE trip_transports (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    title VARCHAR(200) NOT NULL,
    mode VARCHAR(32) NOT NULL,
    custom_mode_label VARCHAR(80),
    show_on_itinerary BOOLEAN NOT NULL DEFAULT TRUE,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_trip_transports_trip_id UNIQUE (trip_id, id)
);

CREATE INDEX idx_trip_transports_trip_order
    ON trip_transports (trip_id, created_at ASC, id ASC);

CREATE TABLE trip_transport_segments (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL,
    transport_id UUID NOT NULL,
    position INTEGER NOT NULL CHECK (position >= 0),
    mode VARCHAR(32),
    custom_mode_label VARCHAR(80),
    carrier VARCHAR(200),
    service_number VARCHAR(64),
    departure_date DATE,
    departure_time TIME,
    departure_time_zone VARCHAR(64),
    arrival_date DATE,
    arrival_time TIME,
    arrival_time_zone VARCHAR(64),
    departure_location_name VARCHAR(200),
    departure_location_address VARCHAR(500),
    departure_location_latitude DOUBLE PRECISION,
    departure_location_longitude DOUBLE PRECISION,
    departure_location_metadata JSONB,
    arrival_location_name VARCHAR(200),
    arrival_location_address VARCHAR(500),
    arrival_location_latitude DOUBLE PRECISION,
    arrival_location_longitude DOUBLE PRECISION,
    arrival_location_metadata JSONB,
    notes TEXT,
    FOREIGN KEY (trip_id, transport_id) REFERENCES trip_transports(trip_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_trip_transport_segments_trip_id UNIQUE (trip_id, id),
    CONSTRAINT uq_trip_transport_segments_order UNIQUE (transport_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT chk_segment_dep_time CHECK (departure_time IS NULL OR departure_date IS NOT NULL),
    CONSTRAINT chk_segment_arr_time CHECK (arrival_time IS NULL OR arrival_date IS NOT NULL)
);

CREATE INDEX idx_trip_transport_segments_transport
    ON trip_transport_segments (transport_id, position ASC);

CREATE INDEX idx_trip_transport_segments_trip_dates
    ON trip_transport_segments (trip_id, departure_date ASC NULLS LAST, arrival_date ASC NULLS LAST);

ALTER TABLE trip_days
    DROP CONSTRAINT chk_trip_days_non_empty,
    ADD COLUMN origin_mode VARCHAR(32),
    ADD COLUMN origin_stay_id UUID REFERENCES trip_stays(id) ON DELETE SET NULL,
    ADD COLUMN origin_location JSONB,
    ADD CONSTRAINT chk_trip_days_origin_mode CHECK (
        origin_mode IS NULL OR origin_mode IN ('stay', 'custom', 'none')
    ),
    ADD CONSTRAINT chk_trip_days_non_empty CHECK (
        title IS NOT NULL OR notes IS NOT NULL OR origin_mode IS NOT NULL
    );

CREATE TABLE trip_booking_stays (
    booking_id UUID NOT NULL REFERENCES trip_bookings(id) ON DELETE CASCADE,
    stay_id UUID NOT NULL REFERENCES trip_stays(id) ON DELETE CASCADE,
    stay_position INTEGER NOT NULL DEFAULT 0 CHECK (stay_position >= 0),
    booking_position INTEGER NOT NULL DEFAULT 0 CHECK (booking_position >= 0),
    PRIMARY KEY (booking_id, stay_id)
);

CREATE INDEX idx_trip_booking_stays_booking
    ON trip_booking_stays (booking_id, stay_position ASC, stay_id ASC);

CREATE INDEX idx_trip_booking_stays_stay
    ON trip_booking_stays (stay_id, booking_position ASC, booking_id ASC);

CREATE TABLE trip_booking_transports (
    booking_id UUID NOT NULL REFERENCES trip_bookings(id) ON DELETE CASCADE,
    transport_id UUID NOT NULL REFERENCES trip_transports(id) ON DELETE CASCADE,
    transport_position INTEGER NOT NULL DEFAULT 0 CHECK (transport_position >= 0),
    booking_position INTEGER NOT NULL DEFAULT 0 CHECK (booking_position >= 0),
    PRIMARY KEY (booking_id, transport_id)
);

CREATE INDEX idx_trip_booking_transports_booking
    ON trip_booking_transports (booking_id, transport_position ASC, transport_id ASC);

CREATE INDEX idx_trip_booking_transports_transport
    ON trip_booking_transports (transport_id, booking_position ASC, booking_id ASC);

ALTER TABLE tickets
    ADD COLUMN stay_id UUID REFERENCES trip_stays(id) ON DELETE SET NULL,
    ADD COLUMN transport_id UUID REFERENCES trip_transports(id) ON DELETE SET NULL,
    ADD COLUMN transport_segment_id UUID REFERENCES trip_transport_segments(id) ON DELETE SET NULL;

-- Track trips affected by the data migration so client caches refresh cleanly.
CREATE TEMP TABLE _v9_touched_trips (
    trip_id UUID PRIMARY KEY
) ON COMMIT DROP;

INSERT INTO _v9_touched_trips (trip_id)
SELECT DISTINCT trip_id
FROM itinerary_stops
WHERE category IN ('other', 'lodging', 'flight', 'transit')
UNION
SELECT DISTINCT trip_id
FROM trip_bookings
WHERE category IN ('lodging', 'flight', 'transit');

-- 1. Map legacy 'other' visits to 'activity'.
UPDATE itinerary_stops
SET category = 'activity'
WHERE category = 'other';

-- 2. Migrate legacy 'lodging' stops to trip_stays without inventing checkout dates or times.
INSERT INTO trip_stays (
    id,
    trip_id,
    title,
    check_in_date,
    check_in_time,
    check_out_date,
    check_out_time,
    time_zone,
    tentative,
    needs_review,
    location_name,
    location_address,
    location_latitude,
    location_longitude,
    location_metadata,
    saved_place_id,
    notes,
    created_at,
    updated_at
)
SELECT
    s.id,
    s.trip_id,
    s.title,
    COALESCE(s.start_date, s.day_date),
    s.start_time,
    CASE
        WHEN s.end_date IS NOT NULL AND s.end_date >= COALESCE(s.start_date, s.day_date) THEN s.end_date
        ELSE NULL
    END,
    CASE
        WHEN s.end_date IS NOT NULL AND s.end_date >= COALESCE(s.start_date, s.day_date) THEN s.end_time
        ELSE NULL
    END,
    COALESCE(s.start_time_zone, s.end_time_zone),
    FALSE,
    (s.end_date IS NULL OR s.end_date < COALESCE(s.start_date, s.day_date)),
    s.location_name,
    s.location_address,
    s.location_latitude,
    s.location_longitude,
    s.location_metadata,
    s.saved_place_id,
    s.notes,
    s.created_at,
    s.updated_at
FROM itinerary_stops s
WHERE s.category = 'lodging';

INSERT INTO trip_booking_stays (booking_id, stay_id, stay_position, booking_position)
SELECT tbs.booking_id, tbs.stop_id, tbs.stop_position, tbs.booking_position
FROM trip_booking_stops tbs
JOIN itinerary_stops s ON s.id = tbs.stop_id
WHERE s.category = 'lodging';

UPDATE tickets t
SET stay_id = s.id,
    stop_id = NULL
FROM itinerary_stops s
WHERE t.stop_id = s.id
  AND t.trip_id = s.trip_id
  AND s.category = 'lodging';

-- 3. Migrate legacy 'flight' and 'transit' stops to trip_transports + trip_transport_segments.
--    Map flight -> plane, transit -> unspecified, and keep existing journeys visible on itinerary.
INSERT INTO trip_transports (
    id,
    trip_id,
    title,
    mode,
    custom_mode_label,
    show_on_itinerary,
    notes,
    created_at,
    updated_at
)
SELECT
    s.id,
    s.trip_id,
    s.title,
    CASE WHEN s.category = 'flight' THEN 'plane' ELSE 'unspecified' END,
    NULL,
    TRUE,
    s.notes,
    s.created_at,
    s.updated_at
FROM itinerary_stops s
WHERE s.category IN ('flight', 'transit');

INSERT INTO trip_transport_segments (
    id,
    trip_id,
    transport_id,
    position,
    mode,
    custom_mode_label,
    carrier,
    service_number,
    departure_date,
    departure_time,
    departure_time_zone,
    arrival_date,
    arrival_time,
    arrival_time_zone,
    departure_location_name,
    departure_location_address,
    departure_location_latitude,
    departure_location_longitude,
    departure_location_metadata,
    arrival_location_name,
    arrival_location_address,
    arrival_location_latitude,
    arrival_location_longitude,
    arrival_location_metadata,
    notes
)
SELECT
    s.id,
    s.trip_id,
    s.id,
    0,
    CASE WHEN s.category = 'flight' THEN 'plane' ELSE 'unspecified' END,
    NULL,
    NULL,
    NULL,
    COALESCE(s.start_date, s.day_date),
    s.start_time,
    s.start_time_zone,
    s.end_date,
    s.end_time,
    s.end_time_zone,
    s.location_name,
    s.location_address,
    s.location_latitude,
    s.location_longitude,
    s.location_metadata,
    s.arrival_location_name,
    s.arrival_location_address,
    s.arrival_location_latitude,
    s.arrival_location_longitude,
    s.arrival_location_metadata,
    NULL
FROM itinerary_stops s
WHERE s.category IN ('flight', 'transit');

INSERT INTO trip_booking_transports (booking_id, transport_id, transport_position, booking_position)
SELECT tbs.booking_id, tbs.stop_id, tbs.stop_position, tbs.booking_position
FROM trip_booking_stops tbs
JOIN itinerary_stops s ON s.id = tbs.stop_id
WHERE s.category IN ('flight', 'transit');

UPDATE tickets t
SET transport_id = s.id,
    transport_segment_id = s.id,
    stop_id = NULL
FROM itinerary_stops s
WHERE t.stop_id = s.id
  AND t.trip_id = s.trip_id
  AND s.category IN ('flight', 'transit');

-- Remove migrated lodging, flight, and transit rows from itinerary_stops.
-- Deleting stops cascades only to trip_booking_stops; trip_bookings and tickets remain intact.
DELETE FROM itinerary_stops
WHERE category IN ('lodging', 'flight', 'transit');

-- Re-compact remaining stop positions per (trip_id, day_date).
WITH ranked AS (
    SELECT
        id,
        ROW_NUMBER() OVER (PARTITION BY trip_id, day_date ORDER BY position ASC, id ASC) - 1 AS new_pos
    FROM itinerary_stops
)
UPDATE itinerary_stops s
SET position = ranked.new_pos
FROM ranked
WHERE s.id = ranked.id
  AND s.position <> ranked.new_pos;

-- 4. Migrate trip_bookings.category to separate booking categories.
UPDATE trip_bookings
SET category = CASE category
    WHEN 'lodging' THEN 'stay'
    WHEN 'flight' THEN 'transport'
    WHEN 'transit' THEN 'transport'
    WHEN 'activity' THEN 'activity'
    WHEN 'food' THEN 'food'
    ELSE 'other'
END;

-- 5. Bump revision on migrated trips so cached ETag snapshots refresh cleanly.
UPDATE trips t
SET revision = t.revision + 1,
    updated_at = NOW()
FROM _v9_touched_trips touched
WHERE t.id = touched.trip_id;
