-- Originals stay inside the PostgreSQL backup and never enter a trip snapshot.

CREATE TABLE tickets (
    id UUID PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    booking_id UUID NOT NULL,
    uploader_id UUID NOT NULL REFERENCES users(id),
    label VARCHAR(200) NOT NULL,
    holder_ids UUID[] NOT NULL,
    recipient_ids UUID[] NOT NULL,
    url VARCHAR(2048),
    media_type TEXT,
    content BYTEA,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- Trip deletion cascades to both tables. A standalone booking deletion must fail.
    FOREIGN KEY (trip_id, booking_id) REFERENCES trip_bookings(trip_id, id) ON DELETE NO ACTION,
    CHECK (
        (url IS NOT NULL AND media_type IS NULL AND content IS NULL)
        OR (url IS NULL AND media_type IS NOT NULL AND media_type IN ('image/jpeg', 'image/png', 'application/pdf')
            AND content IS NOT NULL AND octet_length(content) BETWEEN 1 AND 8388608)
    )
);
CREATE INDEX tickets_by_booking ON tickets(trip_id, booking_id);

-- A member who leaves and later rejoins must be invited to each private file again.
-- Ownership transfer also deletes a membership, so check the final ownership at commit.
CREATE FUNCTION revoke_trip_ticket_grants() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM trips WHERE id = OLD.trip_id AND owner_id <> OLD.user_id) THEN
        UPDATE tickets
        SET recipient_ids = array_remove(recipient_ids, OLD.user_id),
            holder_ids = array_remove(holder_ids, OLD.user_id)
        WHERE trip_id = OLD.trip_id AND (OLD.user_id = ANY(recipient_ids) OR OLD.user_id = ANY(holder_ids));
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER revoke_trip_ticket_grants
    AFTER DELETE ON trip_members DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION revoke_trip_ticket_grants();
