-- Individual user accounts, per-user sessions, trip ownership & membership, and registration invitations.
-- Safe migration from legacy shared-password installations:
-- 1. Legacy sessions (which had no user identity) are deleted immediately.
-- 2. Existing trips remain intact with owner_id = NULL until the first administrator completes
--    one-time setup (using a fresh setup token, never the old shared password), at which point
--    all unowned trips are atomically assigned to that initial administrator.

CREATE TABLE users (
    id UUID PRIMARY KEY,
    username VARCHAR(32) NOT NULL UNIQUE,
    display_name VARCHAR(80) NOT NULL,
    password_hash TEXT NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('admin', 'user')),
    status VARCHAR(16) NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'disabled')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    disabled_at TIMESTAMPTZ,
    CONSTRAINT chk_users_username_lower CHECK (username = LOWER(username))
);

CREATE INDEX idx_users_role_status ON users (role, status);

DELETE FROM sessions;

ALTER TABLE sessions
    ADD COLUMN user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE;

CREATE INDEX idx_sessions_user_active ON sessions (user_id, revoked_at, expires_at);

ALTER TABLE trips
    ADD COLUMN owner_id UUID REFERENCES users(id) ON DELETE RESTRICT;

CREATE INDEX idx_trips_owner_id ON trips (owner_id);

CREATE TABLE trip_members (
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role VARCHAR(16) NOT NULL CHECK (role IN ('editor', 'viewer')),
    added_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (trip_id, user_id)
);

CREATE INDEX idx_trip_members_user_id ON trip_members (user_id, trip_id);

CREATE TABLE invitations (
    id UUID PRIMARY KEY,
    token_hash CHAR(64) NOT NULL UNIQUE,
    created_by_user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    trip_id UUID REFERENCES trips(id) ON DELETE CASCADE,
    trip_role VARCHAR(16) CHECK (trip_role IN ('editor', 'viewer')),
    note VARCHAR(200),
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    accepted_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_invitations_trip_role CHECK (
        (trip_id IS NULL AND trip_role IS NULL) OR
        (trip_id IS NOT NULL AND trip_role IS NOT NULL)
    )
);

CREATE INDEX idx_invitations_trip_id ON invitations (trip_id, created_at DESC);
CREATE INDEX idx_invitations_created_by ON invitations (created_by_user_id, created_at DESC);
CREATE INDEX idx_invitations_expires_at ON invitations (expires_at);
