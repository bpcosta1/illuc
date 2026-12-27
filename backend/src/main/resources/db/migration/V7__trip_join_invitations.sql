-- Shareable trip-join invite links for existing Illuc users.
-- Unlike registration invitations in `invitations`, these links never create
-- new user accounts; an existing authenticated user accepts them to join a trip.

CREATE TABLE trip_invitations (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    token_hash CHAR(64) NOT NULL UNIQUE,
    created_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role VARCHAR(16) NOT NULL CHECK (role IN ('editor', 'viewer')),
    note VARCHAR(200),
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    uses_count INT NOT NULL DEFAULT 0,
    last_used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_trip_invitations_trip_id ON trip_invitations (trip_id, created_at DESC);
CREATE INDEX idx_trip_invitations_expires_at ON trip_invitations (expires_at);
