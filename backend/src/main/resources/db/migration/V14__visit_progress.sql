ALTER TABLE itinerary_stops
    ADD COLUMN progress TEXT NOT NULL DEFAULT 'planned'
        CHECK (progress IN ('planned', 'delayed', 'skipped', 'completed')),
    ADD COLUMN departure_time TIME,
    ADD CONSTRAINT delayed_departure CHECK ((progress = 'delayed') = (departure_time IS NOT NULL));
