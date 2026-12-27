ALTER TABLE tickets
    ADD COLUMN stop_id UUID,
    ADD COLUMN valid_from TIMESTAMPTZ,
    ADD COLUMN valid_until TIMESTAMPTZ,
    ADD CONSTRAINT ticket_validity_order CHECK (valid_until > valid_from);

-- A removed traveler loses access, while their holder label stays with the pass.
CREATE OR REPLACE FUNCTION revoke_trip_ticket_grants() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM trips WHERE id = OLD.trip_id AND owner_id <> OLD.user_id) THEN
        UPDATE tickets
        SET recipient_ids = array_remove(recipient_ids, OLD.user_id)
        WHERE trip_id = OLD.trip_id AND OLD.user_id = ANY(recipient_ids);
    END IF;
    RETURN NULL;
END;
$$;
