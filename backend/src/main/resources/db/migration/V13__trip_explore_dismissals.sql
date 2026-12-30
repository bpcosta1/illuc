-- Explore hide and restore state is private to one trip member.
CREATE TABLE trip_explore_dismissals (
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    suggestion_key VARCHAR(64) NOT NULL CHECK (suggestion_key ~ '^[A-Za-z0-9_-]{43}$'),
    dismissed BOOLEAN NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (trip_id, user_id, suggestion_key)
);

CREATE INDEX idx_trip_explore_dismissals_user ON trip_explore_dismissals (user_id, trip_id);
