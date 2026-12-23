ALTER TABLE itinerary_stops
    ADD COLUMN location_metadata jsonb,
    ADD COLUMN arrival_location_metadata jsonb;

CREATE TABLE saved_places (
    id uuid PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    payload jsonb NOT NULL CHECK (jsonb_typeof(payload) = 'object')
);

CREATE INDEX saved_places_trip_order_idx ON saved_places (trip_id, created_at, id);

CREATE TABLE saved_routes (
    id uuid PRIMARY KEY,
    trip_id uuid NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL,
    payload jsonb NOT NULL CHECK (jsonb_typeof(payload) = 'object')
);

CREATE INDEX saved_routes_trip_order_idx ON saved_routes (trip_id, created_at, id);
