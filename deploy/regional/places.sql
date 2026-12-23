-- Runs once on initialization of the regional database.
\set ON_ERROR_STOP on
\getenv reader_password REGIONAL_READER_PASSWORD
BEGIN;
CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE regional_places (
    id text PRIMARY KEY CHECK (length(id) BETWEEN 1 AND 2048 AND id !~ '[[:cntrl:]]'),
    name text NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 200 AND name !~ '[[:cntrl:]]'),
    address text CHECK (length(address) <= 500 AND address !~ '[[:cntrl:]]'),
    category text NOT NULL CHECK (category IN ('food', 'lodging', 'sights', 'shopping', 'transport', 'outdoors')),
    longitude double precision NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    latitude double precision NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    attribution text NOT NULL CHECK (length(trim(attribution)) BETWEEN 1 AND 300 AND attribution !~ '[[:cntrl:]]'),
    geom geometry(Point, 4326) GENERATED ALWAYS AS (ST_SetSRID(ST_MakePoint(longitude, latitude), 4326)) STORED
);

CREATE INDEX regional_places_geom ON regional_places USING gist (geom);
CREATE INDEX regional_places_geog ON regional_places USING gist ((geom::geography));
CREATE INDEX regional_places_name ON regional_places USING gin (lower(name) gin_trgm_ops);

CREATE ROLE regional_reader LOGIN PASSWORD :'reader_password';
GRANT SELECT ON regional_places TO regional_reader;
COMMIT;
